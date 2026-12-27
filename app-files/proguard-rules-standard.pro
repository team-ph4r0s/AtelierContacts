# R8 / ProGuard rules for PharosFiles `standard` flavor remote dependencies.
# Scoped exclusively to `productFlavors.standard`; never applied to `offline`.

# ---------------------------------------------------------------------------
# JSch (com.github.mwiede:jsch) — reflectively loaded protocol & crypto classes
# ---------------------------------------------------------------------------
-keep class com.jcraft.jsch.jce.** { <init>(...); }
-keep class com.jcraft.jsch.bc.** { <init>(...); }
-keep class com.jcraft.jsch.jbcrypt.** { <init>(...); }
-keep class * implements com.jcraft.jsch.Cipher { <init>(...); }
-keep class * extends com.jcraft.jsch.KeyExchange { <init>(...); }
-keep class * implements com.jcraft.jsch.MAC { <init>(...); }
-keep class * implements com.jcraft.jsch.Compression { <init>(...); }
-keep class * extends com.jcraft.jsch.UserAuth { <init>(...); }
-keep class * implements com.jcraft.jsch.Signature { <init>(...); }
-keep class * implements com.jcraft.jsch.HASH { <init>(...); }
-keep class * implements com.jcraft.jsch.Random { <init>(...); }
-keep class * implements com.jcraft.jsch.KDF { <init>(...); }
-keep class * implements com.jcraft.jsch.PBKDF { <init>(...); }
-keep class * implements com.jcraft.jsch.PBKDF2 { <init>(...); }
-keep class * implements com.jcraft.jsch.SCrypt { <init>(...); }
-keep class * implements com.jcraft.jsch.Argon2 { <init>(...); }
-keep class * extends com.jcraft.jsch.DH { <init>(...); }
-keep class * implements com.jcraft.jsch.ECDH { <init>(...); }
-keep class * implements com.jcraft.jsch.XDH { <init>(...); }
-keep class * extends com.jcraft.jsch.KeyPair { <init>(...); }
-keep class * implements com.jcraft.jsch.KeyPairGenRSA { <init>(...); }
-keep class * implements com.jcraft.jsch.KeyPairGenDSA { <init>(...); }
-keep class * implements com.jcraft.jsch.KeyPairGenECDSA { <init>(...); }
-keep class * implements com.jcraft.jsch.KeyPairGenEdDSA { <init>(...); }
-keep class * extends com.jcraft.jsch.Channel { <init>(...); }

# ---------------------------------------------------------------------------
# SMBJ (com.hierynomus:smbj) & mbassador event bus
# ---------------------------------------------------------------------------
-keep class com.hierynomus.security.** { *; }
-keep class com.hierynomus.smbj.** {
    <init>(...);
}
-keep class com.hierynomus.smbj.event.** { *; }
-keep class com.hierynomus.smbj.auth.** { *; }
-keep class * implements com.hierynomus.protocol.commons.Factory { <init>(...); }
-keep class * implements com.hierynomus.protocol.commons.Factory$Named { <init>(...); }
-keepclassmembers enum com.hierynomus.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

-keep class net.engio.mbassy.** { <init>(...); }
-keep @net.engio.mbassy.listener.Listener class * { *; }
-keepclassmembers class * {
    @net.engio.mbassy.listener.Handler <methods>;
}

# ---------------------------------------------------------------------------
# BouncyCastle (org.bouncycastle:bcprov-jdk18on) — JCA/JCE providers & engines
# ---------------------------------------------------------------------------
-keep class org.bouncycastle.jce.provider.** { *; }
-keep class org.bouncycastle.jcajce.provider.** { *; }
-keep class org.bouncycastle.crypto.** {
    <init>(...);
    public <methods>;
}

# ---------------------------------------------------------------------------
# Optional SLF4J binding and JVM-only security/GSS API warnings
# ---------------------------------------------------------------------------
-dontwarn org.slf4j.impl.**
-dontwarn org.ietf.jgss.**
-dontwarn javax.security.auth.**
-dontwarn javax.el.**
-dontwarn javax.naming.**
