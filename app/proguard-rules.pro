# R8 rules for Muse Multi release builds (referenced from app/build.gradle.kts).
# Keep this file minimal but conservative: the release build enables minify + resource shrinking.

# ---- kotlinx.serialization (UpdateManifest & friends) ----------------------
-keepattributes *Annotation*, InnerClasses, Signature
-dontnote kotlinx.serialization.**
-keepclassmembers class id.musemulti.app.update.** {
    *** Companion;
}
-keepclasseswithmembers class id.musemulti.app.update.** {
    kotlinx.serialization.KSerializer serializer(...);
}
-keep,includedescriptorclasses class id.musemulti.app.update.**$$serializer { *; }

# ---- BouncyCastle (Ed25519 via JCA provider, resolved reflectively) --------
# The provider registers algorithm implementations by class name, so R8 must not rename or remove them.
-keep class org.bouncycastle.jce.provider.BouncyCastleProvider { *; }
-keep class org.bouncycastle.jcajce.provider.** { *; }
-keep class org.bouncycastle.crypto.** { *; }
-keep class org.bouncycastle.math.** { *; }
-keep class org.bouncycastle.asn1.** { *; }
-keep class org.bouncycastle.util.** { *; }
-dontwarn org.bouncycastle.**
-dontwarn javax.naming.**

# ---- Room / AndroidX -------------------------------------------------------
# Room and AndroidX ship their own consumer rules; nothing extra is required here.
# The app has no @JavascriptInterface, no reflection-based DI and no other dynamic lookups.
