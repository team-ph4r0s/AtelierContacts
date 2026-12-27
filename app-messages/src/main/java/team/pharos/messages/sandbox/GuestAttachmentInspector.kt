package team.pharos.messages.sandbox

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Client-side controller that binds [GuestAttachmentSandboxService] in a throwaway
 * `isolatedProcess="true"` UID, passes a read-only [ParcelFileDescriptor], waits up to
 * [timeoutMs], unbinds in `finally` so the OS reaps the isolated process immediately,
 * and deletes the staged temporary file.
 */
object GuestAttachmentInspector {

    const val DEFAULT_TIMEOUT_MS: Long = 5_000L

    suspend fun inspect(
        context: Context,
        stagedFile: File,
        declaredMime: String,
        displayName: String,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    ): GuestInspectionReport = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext ?: context
        var pfd: ParcelFileDescriptor? = null
        var connection: ServiceConnection? = null
        var replyThread: HandlerThread? = null
        val bound = AtomicBoolean(false)

        try {
            val canonicalFile = runCatching {
                if (Files.isSymbolicLink(stagedFile.toPath())) return@runCatching null
                stagedFile.canonicalFile.takeIf { it.isFile }
            }.getOrNull() ?: return@withContext failureReport(
                declaredMime = declaredMime,
                warning = "Staged attachment file is missing or invalid",
            )

            pfd = runCatching {
                ParcelFileDescriptor.open(canonicalFile, ParcelFileDescriptor.MODE_READ_ONLY)
            }.getOrNull() ?: return@withContext failureReport(
                declaredMime = declaredMime,
                warning = "Unable to open staged attachment for isolated inspection",
            )

            val activePfd = pfd
            val thread = HandlerThread("GuestInspectorReply").apply { start() }
            replyThread = thread

            val result = withTimeoutOrNull(timeoutMs) {
                suspendCancellableCoroutine<GuestInspectionReport> { continuation ->
                    val completed = AtomicBoolean(false)
                    val replyMessenger = Messenger(
                        object : Handler(thread.looper) {
                            override fun handleMessage(msg: Message) {
                                if (msg.what != GuestAttachmentSandboxService.MSG_INSPECT_RESULT) return
                                if (!completed.compareAndSet(false, true)) return
                                val report = parseReportBundle(msg.data, declaredMime)
                                if (continuation.isActive) {
                                    continuation.resume(report)
                                }
                            }
                        }
                    )

                    val serviceConnection = object : ServiceConnection {
                        override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                            if (service == null) {
                                if (completed.compareAndSet(false, true) && continuation.isActive) {
                                    continuation.resume(
                                        failureReport(declaredMime, "Sandbox service binder was null"),
                                    )
                                }
                                return
                            }
                            val remote = Messenger(service)
                            val request = Message.obtain(
                                null,
                                GuestAttachmentSandboxService.MSG_INSPECT_REQUEST,
                            ).apply {
                                replyTo = replyMessenger
                                data = Bundle().apply {
                                    putParcelable(GuestAttachmentSandboxService.KEY_PFD, activePfd)
                                    putString(GuestAttachmentSandboxService.KEY_DECLARED_MIME, declaredMime)
                                    putString(GuestAttachmentSandboxService.KEY_DISPLAY_NAME, displayName)
                                }
                            }
                            runCatching {
                                remote.send(request)
                            }.onFailure {
                                if (completed.compareAndSet(false, true) && continuation.isActive) {
                                    continuation.resume(
                                        failureReport(declaredMime, "Failed to send attachment to sandbox"),
                                    )
                                }
                            }
                        }

                        override fun onServiceDisconnected(name: ComponentName?) {
                            if (completed.compareAndSet(false, true) && continuation.isActive) {
                                continuation.resume(
                                    failureReport(declaredMime, "Sandbox process terminated during inspection"),
                                )
                            }
                        }

                        override fun onBindingDied(name: ComponentName?) {
                            if (completed.compareAndSet(false, true) && continuation.isActive) {
                                continuation.resume(
                                    failureReport(declaredMime, "Sandbox binding died"),
                                )
                            }
                        }
                    }

                    connection = serviceConnection
                    val intent = Intent(appContext, GuestAttachmentSandboxService::class.java)
                    val didBind = runCatching {
                        appContext.bindService(intent, serviceConnection, Context.BIND_AUTO_CREATE)
                    }.getOrDefault(false)
                    bound.set(didBind)

                    if (!didBind && completed.compareAndSet(false, true) && continuation.isActive) {
                        continuation.resume(
                            failureReport(declaredMime, "Failed to bind isolated sandbox service"),
                        )
                    }
                }
            }

            result ?: failureReport(
                declaredMime = declaredMime,
                warning = "Isolated sandbox inspection timed out",
            )
        } finally {
            runCatching { pfd?.close() }
            val activeConnection = connection
            if (activeConnection != null && bound.compareAndSet(true, false)) {
                runCatching { appContext.unbindService(activeConnection) }
            }
            replyThread?.quitSafely()
            runCatching {
                if (!Files.isSymbolicLink(stagedFile.toPath())) {
                    stagedFile.delete()
                }
            }
        }
    }

    private fun parseReportBundle(bundle: Bundle?, fallbackMime: String): GuestInspectionReport {
        if (bundle == null) {
            return failureReport(fallbackMime, "Sandbox returned an empty report")
        }
        val levelName = bundle.getString(GuestAttachmentSandboxService.KEY_LEVEL)
        val level = runCatching {
            if (levelName != null) GuestSafetyLevel.valueOf(levelName) else GuestSafetyLevel.SUSPICIOUS
        }.getOrDefault(GuestSafetyLevel.SUSPICIOUS)

        val warnings = bundle.getStringArrayList(GuestAttachmentSandboxService.KEY_WARNINGS)
            ?.filterNotNull()
            .orEmpty()

        return GuestInspectionReport(
            level = level,
            detectedFormat = bundle.getString(GuestAttachmentSandboxService.KEY_DETECTED_FORMAT).orEmpty()
                .ifBlank { "UNKNOWN" },
            declaredMime = bundle.getString(GuestAttachmentSandboxService.KEY_DECLARED_MIME).orEmpty()
                .ifBlank { fallbackMime },
            sizeBytes = bundle.getLong(GuestAttachmentSandboxService.KEY_SIZE_BYTES, 0L).coerceAtLeast(0L),
            sha256Hex = bundle.getString(GuestAttachmentSandboxService.KEY_SHA256_HEX).orEmpty(),
            warnings = warnings,
            sanitizedTextPreview = bundle.getString(GuestAttachmentSandboxService.KEY_SANITIZED_TEXT),
            reencodedPngBytes = bundle.getByteArray(GuestAttachmentSandboxService.KEY_REENCODED_PNG),
            ranInIsolatedProcess = bundle.getBoolean(GuestAttachmentSandboxService.KEY_RAN_ISOLATED, false),
        )
    }

    private fun failureReport(declaredMime: String, warning: String): GuestInspectionReport =
        GuestInspectionReport(
            level = GuestSafetyLevel.SUSPICIOUS,
            detectedFormat = "UNKNOWN",
            declaredMime = declaredMime,
            sizeBytes = 0L,
            sha256Hex = "",
            warnings = listOf(warning),
            sanitizedTextPreview = null,
            reencodedPngBytes = null,
            ranInIsolatedProcess = false,
        )
}
