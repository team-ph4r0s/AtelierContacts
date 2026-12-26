package team.pharos.sync.hlc

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import java.util.Locale

data class HlcTimestamp(
    val physicalMillis: Long,
    val counter: Int,
    val nodeId: String
) : Comparable<HlcTimestamp> {

    init {
        require(physicalMillis in 0L..MAX_PHYSICAL_MILLIS) {
            "physicalMillis out of range: $physicalMillis"
        }
        require(counter in 0..MAX_COUNTER) {
            "counter out of range: $counter"
        }
    }

    override fun compareTo(other: HlcTimestamp): Int =
        compareValuesBy(
            this,
            other,
            HlcTimestamp::physicalMillis,
            HlcTimestamp::counter,
            HlcTimestamp::nodeId
        )

    override fun toString(): String =
        String.format(
            Locale.US,
            "%016d-%06d-%s",
            physicalMillis,
            counter,
            sanitizeNodeId(nodeId)
        )

    companion object {
        const val PHYSICAL_WIDTH = 16
        const val COUNTER_WIDTH = 6
        const val MAX_PHYSICAL_MILLIS = 9_999_999_999_999_999L
        const val MAX_COUNTER = 999_999
        const val MAX_NODE_ID_LENGTH = 64
        const val FALLBACK_NODE_ID = "local"

        private const val MAX_ENCODED_LENGTH =
            PHYSICAL_WIDTH + 1 + COUNTER_WIDTH + 1 + MAX_NODE_ID_LENGTH

        private val VALID_NODE_ID_REGEX = Regex("^[A-Za-z0-9_.-]{1,$MAX_NODE_ID_LENGTH}$")
        private val INVALID_NODE_CHAR_REGEX = Regex("[^A-Za-z0-9_.-]")

        fun sanitizeNodeId(raw: String): String {
            val cleaned = raw
                .trim()
                .replace(INVALID_NODE_CHAR_REGEX, "_")
                .take(MAX_NODE_ID_LENGTH)
            return if (cleaned.isEmpty()) FALLBACK_NODE_ID else cleaned
        }

        fun parse(raw: String): HlcTimestamp? {
            if (raw.isEmpty() || raw.length > MAX_ENCODED_LENGTH) return null
            val parts = raw.split('-', limit = 3)
            if (parts.size != 3) return null

            val physicalPart = parts[0]
            val counterPart = parts[1]
            val nodePart = parts[2]

            if (physicalPart.length != PHYSICAL_WIDTH || !physicalPart.all { it in '0'..'9' }) {
                return null
            }
            if (counterPart.length != COUNTER_WIDTH || !counterPart.all { it in '0'..'9' }) {
                return null
            }
            if (!VALID_NODE_ID_REGEX.matches(nodePart)) {
                return null
            }

            val physical = physicalPart.toLongOrNull() ?: return null
            val counter = counterPart.toIntOrNull() ?: return null
            return HlcTimestamp(
                physicalMillis = physical,
                counter = counter,
                nodeId = nodePart
            )
        }
    }
}

class HybridLogicalClock(
    nodeId: String,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val maxFutureSkewMillis: Long = DEFAULT_MAX_FUTURE_SKEW_MILLIS
) {
    init {
        require(maxFutureSkewMillis >= 0L) { "maxFutureSkewMillis must be non-negative" }
    }

    private val sanitizedNodeId: String = HlcTimestamp.sanitizeNodeId(nodeId)
    private val lock = Any()

    private var lastPhysical: Long = 0L
    private var lastCounter: Int = 0

    fun tick(): HlcTimestamp = synchronized(lock) {
        val wall = currentWallMillis()
        if (wall > lastPhysical) {
            lastPhysical = wall
            lastCounter = 0
        } else {
            advanceLogicalLocked()
        }
        HlcTimestamp(lastPhysical, lastCounter, sanitizedNodeId)
    }

    fun receive(remote: HlcTimestamp): HlcTimestamp = synchronized(lock) {
        val wall = currentWallMillis()
        if (remote.physicalMillis > wall && (remote.physicalMillis - wall) > maxFutureSkewMillis) {
            throw IllegalArgumentException(
                "Remote HLC timestamp exceeds maximum allowed future clock skew"
            )
        }
        val prevPhysical = lastPhysical
        val remotePhysical = remote.physicalMillis
        val maxPhysical = maxOf(prevPhysical, remotePhysical, wall)

        when {
            maxPhysical > prevPhysical && maxPhysical > remotePhysical -> {
                lastPhysical = maxPhysical
                lastCounter = 0
            }
            prevPhysical == remotePhysical -> {
                lastPhysical = prevPhysical
                lastCounter = maxOf(lastCounter, remote.counter)
                advanceLogicalLocked()
            }
            maxPhysical == prevPhysical -> {
                advanceLogicalLocked()
            }
            else -> {
                lastPhysical = remotePhysical
                lastCounter = remote.counter
                advanceLogicalLocked()
            }
        }
        HlcTimestamp(lastPhysical, lastCounter, sanitizedNodeId)
    }

    fun seed(persisted: HlcTimestamp) = synchronized(lock) {
        if (persisted.physicalMillis > lastPhysical) {
            lastPhysical = persisted.physicalMillis
            lastCounter = persisted.counter
        } else if (persisted.physicalMillis == lastPhysical && persisted.counter > lastCounter) {
            lastCounter = persisted.counter
        }
    }

    fun current(): HlcTimestamp = synchronized(lock) {
        HlcTimestamp(lastPhysical, lastCounter, sanitizedNodeId)
    }

    internal fun fork(): HybridLogicalClock {
        val copy = HybridLogicalClock(
            nodeId = sanitizedNodeId,
            nowMillis = nowMillis,
            maxFutureSkewMillis = maxFutureSkewMillis
        )
        copy.seed(current())
        return copy
    }

    private fun currentWallMillis(): Long =
        nowMillis().coerceIn(0L, HlcTimestamp.MAX_PHYSICAL_MILLIS)

    private fun advanceLogicalLocked() {
        if (lastCounter < HlcTimestamp.MAX_COUNTER) {
            lastCounter += 1
        } else {
            check(lastPhysical < HlcTimestamp.MAX_PHYSICAL_MILLIS) {
                "HLC physical timestamp exhausted"
            }
            lastPhysical += 1L
            lastCounter = 0
        }
    }

    companion object {
        const val DEFAULT_MAX_FUTURE_SKEW_MILLIS: Long = 24L * 60L * 60L * 1_000L
    }
}

interface HlcStore {
    fun load(appId: String): HlcTimestamp?
    fun save(appId: String, timestamp: HlcTimestamp)
}

class SharedPrefsHlcStore(context: Context) : HlcStore {
    private val preferences: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun load(appId: String): HlcTimestamp? {
        require(appId.isNotBlank()) { "appId must not be blank" }
        val raw = preferences.getString(keyFor(appId), null) ?: return null
        return HlcTimestamp.parse(raw)
    }

    override fun save(appId: String, timestamp: HlcTimestamp) {
        require(appId.isNotBlank()) { "appId must not be blank" }
        val key = keyFor(appId)
        synchronized(SAVE_LOCK) {
            val existing = preferences.getString(key, null)?.let(HlcTimestamp::parse)
            val shouldWrite = existing == null ||
                timestamp.physicalMillis > existing.physicalMillis ||
                (timestamp.physicalMillis == existing.physicalMillis && timestamp.counter > existing.counter)
            if (shouldWrite) {
                preferences.edit {
                    putString(key, timestamp.toString())
                }
            }
        }
    }

    private fun keyFor(appId: String): String = "$KEY_PREFIX$appId"

    companion object {
        private const val PREFS_NAME = "pharos_sync_hlc"
        private const val KEY_PREFIX = "hlc_"
        private val SAVE_LOCK = Any()
    }
}
