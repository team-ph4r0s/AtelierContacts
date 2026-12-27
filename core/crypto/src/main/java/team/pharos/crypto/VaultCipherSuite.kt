package team.pharos.crypto

/**
 * Cipher suite identifiers for `PHAR03` vault containers.
 *
 * Legacy `ATEL01` and `PHAR02` containers always map to [AES_256_GCM].
 */
enum class VaultCipherSuite(val id: Byte) {
    AES_256_GCM(0x01),
    KUZNYECHIK_256(0x02),
    CASCADE_AES_KUZNYECHIK(0x03);

    companion object {
        fun fromId(id: Byte): VaultCipherSuite? =
            values().firstOrNull { it.id == id }
    }
}
