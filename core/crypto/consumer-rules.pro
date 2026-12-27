# Consumer R8 / ProGuard rules for :core:crypto (team.pharos.crypto).
# Uses standard Android Keystore, javax.crypto, platform biometric APIs, and pure-Kotlin
# GOST R 34.12-2015 (KuznyechikEngine) / PHAR03 streaming (PharosVaultStream).

# Preserve VaultCipherSuite enum entries, wire IDs, and lookup methods under R8 optimization.
-keep enum team.pharos.crypto.VaultCipherSuite {
    <fields>;
    public static **[] values();
    public static ** valueOf(java.lang.String);
    public byte getId();
}
-keepclassmembers class team.pharos.crypto.VaultCipherSuite$Companion {
    public team.pharos.crypto.VaultCipherSuite fromId(byte);
}
