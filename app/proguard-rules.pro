-dontobfuscate

-keepattributes RuntimeVisibleAnnotations,AnnotationDefault
-if @kotlinx.serialization.Serializable class **
-keepclassmembers class <1> {
    static <1>$Companion Companion;
}
-if @kotlinx.serialization.Serializable class ** {
    static **$* *;
}
-keepclassmembers class <2>$<3> {
    kotlinx.serialization.KSerializer serializer(...);
}
-keepclasseswithmembers class ** {
    kotlinx.serialization.KSerializer serializer(...);
}

-keep class hev.htproxy.TProxyService { *; }
-keepclasseswithmembers,includedescriptorclasses class hev.htproxy.TProxyService {
    native <methods>;
}
-keep class dev.amirzr.flutter_v2ray_client.v2ray.core.HevTunCore { *; }

-keep class dev.zeptun.Zeptun { *; }
-keepclasseswithmembers,includedescriptorclasses class dev.zeptun.Zeptun {
    native <methods>;
}
-keep class libv2ray.** { *; }
-keep class go.** { *; }

-keep class org.bouncycastle.crypto.** { *; }
-dontwarn org.bouncycastle.**
-dontwarn javax.naming.**

-keepclassmembers class dev.valid7996.narcicgeteway.** {
    *** Companion;
}
-keep @kotlinx.serialization.Serializable class dev.valid7996.narcicgeteway.** { *; }

-allowaccessmodification

-keep class ca.psiphon.** { *; }
-keep class psi.** { *; }

# Lantern (Radiance) gomobile packages, bound into nrgcore.aar alongside Psiphon.
# TODO: confirm these package names after the first gomobile bind that includes
# github.com/getlantern/lantern/lantern-core/mobile (and its utils dependency);
# gomobile derives the Java package from the Go package name, so `mobile` and
# `utils` are the expected names, but they are generic enough that the bind may
# need -javapkg to namespace them. Keep in sync with LanternCoreBridge imports.
-keep class mobile.** { *; }
-keep class utils.** { *; }

-keep class zeddns.** { *; }

-keep class libbox.** { *; }

-keep class masterdns.** { *; }

-keep class com.jcraft.jsch.** { *; }
-dontwarn com.jcraft.jsch.**

-keep class org.infradead.libopenconnect.** { *; }
-keep class dev.valid7996.narcicgeteway.core.OpenConnectController { *; }
-keep class dev.valid7996.narcicgeteway.core.OpenConnectController$* { *; }

-dontwarn com.google.zxing.**
-keep class com.google.zxing.qrcode.** { *; }
-keep class com.google.zxing.MultiFormatReader { *; }
-keep class com.google.zxing.PlanarYUVLuminanceSource { *; }
-keep class com.google.zxing.RGBLuminanceSource { *; }
-keep class com.google.zxing.common.HybridBinarizer { *; }

# The Rsta SNI-spoof engine (no root): its JNI functions are bound to this class by name.
-keep class com.rstagit.androidasdd.** { *; }
-keepclasseswithmembers,includedescriptorclasses class com.rstagit.androidasdd.core.protocol.GoNativeBridge {
    native <methods>;
}

-keepclasseswithmembers,includedescriptorclasses class dev.valid7996.narcicgeteway.vault.NarcicVaultBridge {
    native <methods>;
    *;
}

-keep class com.therealaleph.mhrv.Native { *; }

-keep class org.torproject.jni.** { *; }
-keepclasseswithmembers,includedescriptorclasses class org.torproject.jni.TorService {
    native <methods>;
    *;
}

-keepclassmembers class * {
    @android.webkit.JavascriptInterface <methods>;
}
