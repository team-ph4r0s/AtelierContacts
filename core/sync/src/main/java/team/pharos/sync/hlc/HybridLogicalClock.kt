package team.pharos.sync.hlc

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
    private val nowMillis: () -> Long = System::currentTimeMillis
) {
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

    fun current(): HlcTimestamp = synchronized(lock) {
        HlcTimestamp(lastPhysical, lastCounter, sanitizedNodeId)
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
}
