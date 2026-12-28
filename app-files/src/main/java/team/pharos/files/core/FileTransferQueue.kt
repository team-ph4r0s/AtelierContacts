package team.pharos.files.core

import java.io.FileNotFoundException
import java.io.IOException
import java.security.GeneralSecurityException
import java.util.Collections
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class TransferKind {
    COPY,
    MOVE,
    DELETE,
    TRASH,
    RESTORE,
    ARCHIVE,
    EXTRACT,
    VAULT
}

enum class TransferStatus {
    RUNNING,
    COMPLETED,
    CANCELLED,
    FAILED
}

data class FileTransferTask(
    val id: String,
    val kind: TransferKind,
    val title: String,
    val completedItems: Int = 0,
    val totalItems: Int = 0,
    val bytesDone: Long = 0L,
    val bytesTotal: Long = 0L,
    val isCancellable: Boolean = true,
    val status: TransferStatus = TransferStatus.RUNNING,
    val errorMessage: String? = null,
    val createdAtMillis: Long = System.currentTimeMillis()
) {
    val progressFraction: Float
        get() = when {
            bytesTotal > 0L -> (bytesDone.toDouble() / bytesTotal.toDouble()).toFloat().coerceIn(0f, 1f)
            totalItems > 0 -> (completedItems.toDouble() / totalItems.toDouble()).toFloat().coerceIn(0f, 1f)
            else -> 0f
        }
}

interface TransferReporter {
    fun reportProgress(
        completedItems: Int,
        totalItems: Int = -1,
        bytesDone: Long = -1L,
        bytesTotal: Long = -1L
    )
}

class FileTransferQueue(private val scope: CoroutineScope) {
    private val stateLock = Any()
    private val activeJobs = HashMap<String, Job>()
    private val _tasks = MutableStateFlow<List<FileTransferTask>>(emptyList())

    val tasks: StateFlow<List<FileTransferTask>> = _tasks.asStateFlow()

    fun enqueue(
        kind: TransferKind,
        title: String,
        totalItems: Int = 0,
        bytesTotal: Long = 0L,
        isCancellable: Boolean = true,
        block: suspend (TransferReporter) -> Unit
    ): String {
        val taskId = UUID.randomUUID().toString()
        val initialTask = FileTransferTask(
            id = taskId,
            kind = kind,
            title = title,
            completedItems = 0,
            totalItems = totalItems.coerceAtLeast(0),
            bytesDone = 0L,
            bytesTotal = bytesTotal.coerceAtLeast(0L),
            isCancellable = isCancellable,
            status = TransferStatus.RUNNING,
            errorMessage = null,
            createdAtMillis = System.currentTimeMillis()
        )
        val reporter = createReporter(taskId)
        val job = scope.launch(start = CoroutineStart.LAZY) {
            runTask(taskId, reporter, block)
        }

        val alreadyCancelled: Boolean
        synchronized(stateLock) {
            appendTaskLocked(initialTask)
            if (job.isCancelled) {
                alreadyCancelled = true
            } else {
                activeJobs[taskId] = job
                alreadyCancelled = false
            }
        }

        if (alreadyCancelled) {
            transitionFromRunning(taskId, TransferStatus.CANCELLED, errorMessage = null)
            return taskId
        }

        job.invokeOnCompletion { cause ->
            synchronized(stateLock) {
                if (activeJobs[taskId] === job) {
                    activeJobs.remove(taskId)
                }
            }
            when {
                cause is CancellationException ->
                    transitionFromRunning(taskId, TransferStatus.CANCELLED, errorMessage = null)
                cause != null ->
                    transitionFromRunning(taskId, TransferStatus.FAILED, errorMessage = ERROR_OPERATION_FAILED)
            }
        }

        job.start()
        return taskId
    }

    fun cancel(taskId: String) {
        var jobToCancel: Job? = null
        synchronized(stateLock) {
            val existing = _tasks.value.firstOrNull { it.id == taskId } ?: return
            if (existing.status != TransferStatus.RUNNING || !existing.isCancellable) {
                return
            }
            updateTaskLocked(taskId) { task ->
                task.copy(status = TransferStatus.CANCELLED, errorMessage = null)
            }
            jobToCancel = activeJobs.remove(taskId)
        }
        jobToCancel?.cancel(CancellationException(CANCELLED_REASON))
    }

    fun dismiss(taskId: String) {
        synchronized(stateLock) {
            val current = _tasks.value
            val existing = current.firstOrNull { it.id == taskId } ?: return
            if (existing.status == TransferStatus.RUNNING) {
                return
            }
            setTasksLocked(current.filterNot { it.id == taskId })
        }
    }

    fun clearFinished() {
        synchronized(stateLock) {
            val current = _tasks.value
            val remaining = current.filter { it.status == TransferStatus.RUNNING }
            if (remaining.size != current.size) {
                setTasksLocked(remaining)
            }
        }
    }

    private suspend fun CoroutineScope.runTask(
        taskId: String,
        reporter: TransferReporter,
        block: suspend (TransferReporter) -> Unit
    ) {
        try {
            ensureActive()
            block(reporter)
            if (isActive) {
                transitionFromRunning(taskId, TransferStatus.COMPLETED, errorMessage = null)
            } else {
                transitionFromRunning(taskId, TransferStatus.CANCELLED, errorMessage = null)
            }
        } catch (e: CancellationException) {
            transitionFromRunning(taskId, TransferStatus.CANCELLED, errorMessage = null)
            throw e
        } catch (e: Exception) {
            if (!isActive) {
                transitionFromRunning(taskId, TransferStatus.CANCELLED, errorMessage = null)
            } else {
                transitionFromRunning(taskId, TransferStatus.FAILED, errorMessage = sanitizeErrorMessage(e))
            }
        }
    }

    private fun createReporter(taskId: String): TransferReporter = object : TransferReporter {
        override fun reportProgress(
            completedItems: Int,
            totalItems: Int,
            bytesDone: Long,
            bytesTotal: Long
        ) {
            var cancelled = false
            synchronized(stateLock) {
                val current = _tasks.value
                val index = current.indexOfFirst { it.id == taskId }
                if (index < 0) return
                val existing = current[index]
                val jobCancelled = activeJobs[taskId]?.isCancelled == true
                if (existing.status == TransferStatus.CANCELLED || jobCancelled) {
                    if (existing.status == TransferStatus.RUNNING) {
                        val updated = current.toMutableList()
                        updated[index] = existing.copy(status = TransferStatus.CANCELLED, errorMessage = null)
                        setTasksLocked(updated)
                    }
                    cancelled = true
                } else if (existing.status == TransferStatus.RUNNING) {
                    val nextTask = existing.copy(
                        completedItems = completedItems.coerceAtLeast(0),
                        totalItems = if (totalItems >= 0) totalItems else existing.totalItems,
                        bytesDone = if (bytesDone >= 0L) bytesDone else existing.bytesDone,
                        bytesTotal = if (bytesTotal >= 0L) bytesTotal else existing.bytesTotal
                    )
                    if (nextTask != existing) {
                        val updated = current.toMutableList()
                        updated[index] = nextTask
                        setTasksLocked(updated)
                    }
                }
            }
            if (cancelled) {
                throw CancellationException(CANCELLED_REASON)
            }
        }
    }

    private fun transitionFromRunning(
        taskId: String,
        targetStatus: TransferStatus,
        errorMessage: String?
    ) {
        synchronized(stateLock) {
            updateTaskLocked(taskId) { task ->
                if (task.status == TransferStatus.RUNNING) {
                    task.copy(status = targetStatus, errorMessage = errorMessage)
                } else {
                    task
                }
            }
        }
    }

    private fun appendTaskLocked(task: FileTransferTask) {
        val current = _tasks.value
        val next = ArrayList<FileTransferTask>(current.size + 1)
        next.addAll(current)
        next.add(task)
        _tasks.value = Collections.unmodifiableList(next)
    }

    private fun updateTaskLocked(
        taskId: String,
        transform: (FileTransferTask) -> FileTransferTask
    ) {
        val current = _tasks.value
        val index = current.indexOfFirst { it.id == taskId }
        if (index < 0) return
        val existing = current[index]
        val updatedTask = transform(existing)
        if (updatedTask == existing) return
        val next = ArrayList<FileTransferTask>(current)
        next[index] = updatedTask
        _tasks.value = Collections.unmodifiableList(next)
    }

    private fun setTasksLocked(next: List<FileTransferTask>) {
        _tasks.value = if (next.isEmpty()) {
            emptyList()
        } else {
            Collections.unmodifiableList(ArrayList(next))
        }
    }

    companion object {
        private const val CANCELLED_REASON = "Transfer cancelled"
        private const val MAX_ERROR_MESSAGE_LENGTH = 140
        private const val ERROR_PERMISSION_DENIED = "Permission denied"
        private const val ERROR_FILE_NOT_FOUND = "File not found"
        private const val ERROR_ALREADY_EXISTS = "Target already exists"
        private const val ERROR_STORAGE_FAILED = "Storage operation failed"
        private const val ERROR_CRYPTO_FAILED = "Cryptographic operation failed"
        private const val ERROR_INVALID_INPUT = "Invalid operation input"
        private const val ERROR_OPERATION_FAILED = "Operation failed"

        private val WHITESPACE_REGEX = Regex("""\s+""")
        private val URI_SCHEME_REGEX = Regex("""[A-Za-z][A-Za-z0-9+.-]*://""")
        private val WINDOWS_PATH_REGEX = Regex("""(?<![A-Za-z0-9])[A-Za-z]:[/\\]""")
        private val UNIX_PATH_REGEX = Regex("""(?:^|[\s('"\[=,:])/[A-Za-z0-9._~-]+""")
        private val MULTI_SEGMENT_PATH_REGEX = Regex("""[A-Za-z0-9._-]+/[A-Za-z0-9._-]+/[A-Za-z0-9._-]+""")
        private val TRAVERSAL_REGEX = Regex("""\.\.[/\\]""")
        private val SENSITIVE_KEYWORD_REGEX = Regex(
            """\b(?:password|passphrase|secret|token|credential|authorization|bearer|keystore|private\s*key|api\s*key)\b""",
            RegexOption.IGNORE_CASE
        )

        private fun sanitizeErrorMessage(throwable: Throwable): String {
            return when (throwable) {
                is SecurityException,
                is java.nio.file.AccessDeniedException,
                is kotlin.io.AccessDeniedException -> ERROR_PERMISSION_DENIED

                is FileNotFoundException,
                is java.nio.file.NoSuchFileException,
                is kotlin.io.NoSuchFileException -> ERROR_FILE_NOT_FOUND

                is java.nio.file.FileAlreadyExistsException,
                is kotlin.io.FileAlreadyExistsException -> ERROR_ALREADY_EXISTS

                is java.nio.file.FileSystemException,
                is kotlin.io.FileSystemException -> ERROR_STORAGE_FAILED

                is GeneralSecurityException -> ERROR_CRYPTO_FAILED

                else -> sanitizeRawMessage(throwable)
            }
        }

        private fun sanitizeRawMessage(throwable: Throwable): String {
            val fallback = when (throwable) {
                is IOException -> ERROR_STORAGE_FAILED
                is IllegalArgumentException -> ERROR_INVALID_INPUT
                else -> ERROR_OPERATION_FAILED
            }
            val raw = throwable.message
                ?.replace(WHITESPACE_REGEX, " ")
                ?.trim()
                .orEmpty()
            if (raw.isEmpty() || containsUnsafeErrorDetail(raw)) {
                return fallback
            }
            return if (raw.length <= MAX_ERROR_MESSAGE_LENGTH) {
                raw
            } else {
                raw.substring(0, MAX_ERROR_MESSAGE_LENGTH).trimEnd()
            }
        }

        private fun containsUnsafeErrorDetail(message: String): Boolean {
            if (message.indexOf('\\') >= 0) return true
            if (URI_SCHEME_REGEX.containsMatchIn(message)) return true
            if (WINDOWS_PATH_REGEX.containsMatchIn(message)) return true
            if (UNIX_PATH_REGEX.containsMatchIn(message)) return true
            if (MULTI_SEGMENT_PATH_REGEX.containsMatchIn(message)) return true
            if (TRAVERSAL_REGEX.containsMatchIn(message)) return true
            if (SENSITIVE_KEYWORD_REGEX.containsMatchIn(message)) return true
            return false
        }
    }
}
