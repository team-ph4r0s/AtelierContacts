package team.pharos.sync.model

import java.security.MessageDigest

data class SyncSnapshot(
    val appId: String,
    val schemaVersion: Int,
    val deviceId: String,
    val hlcTimestamp: String,
    val entities: List<SyncEntity>,
    val sha256: String
) {
    fun toJsonBytes(): ByteArray = SyncSnapshotCodec.encode(this)

    companion object {
        const val CURRENT_SCHEMA_VERSION: Int = 1

        fun fromJsonBytes(bytes: ByteArray): SyncSnapshot = SyncSnapshotCodec.decode(bytes)

        fun computeSha256Hex(bytes: ByteArray): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
            val out = StringBuilder(digest.size * 2)
            for (b in digest) {
                val v = b.toInt() and 0xFF
                out.append(HEX_CHARS[v ushr 4])
                out.append(HEX_CHARS[v and 0x0F])
            }
            return out.toString()
        }

        private const val HEX_CHARS = "0123456789abcdef"
    }
}
