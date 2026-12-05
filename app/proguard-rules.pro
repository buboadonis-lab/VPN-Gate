# Keep OpenVPN (BongoVpn / ics-openvpn) JNI, AIDL, IPC, and resource references intact
-keep class ai.bongotech.** { *; }
-keep class de.blinkt.openvpn.** { *; }
-keep class net.openvpn.** { *; }
-keep class kotlin.Metadata { *; }
-keep class kotlinx.** { *; }
-keep class com.google.gson.** { *; }
-keep class okhttp3.** { *; }
-keep class okio.** { *; }
-keep class com.vpngate.android.R { *; }
-keep class com.vpngate.android.R$* { *; }
-keep class ai.bongotech.**.R { *; }
-keep class ai.bongotech.**.R$* { *; }
-keep class de.blinkt.openvpn.R { *; }
-keep class de.blinkt.openvpn.R$* { *; }

-keepclassmembers class * implements android.os.Parcelable {
    public static final android.os.Parcelable$Creator *;
}
-keepclassmembers class * implements java.io.Serializable {
    static final long serialVersionUID;
    private static final java.io.ObjectStreamField[] serialPersistentFields;
    private void writeObject(java.io.ObjectOutputStream);
    private void readObject(java.io.ObjectInputStream);
    java.lang.Object writeReplace();
    java.lang.Object readResolve();
}
-keepclasseswithmembernames,includedescriptorclasses class * {
    native <methods>;
}

# Keep Android manifest components & notification callbacks
-keep public class com.vpngate.android.MainActivity { *; }
-keep public class com.vpngate.android.sstp.service.SstpVpnService { *; }
-keep public class com.vpngate.android.vpn.VpnControlReceiver { *; }
-keep class * extends android.app.Service { *; }
-keep class * extends android.content.BroadcastReceiver { *; }

# Keep @Keep annotated members
-keep class androidx.annotation.Keep
-keep @androidx.annotation.Keep class * { *; }
-keepclasseswithmembers class * {
    @androidx.annotation.Keep <methods>;
}

# General R8 optimization / obfuscation safety
-keepattributes Signature,InnerClasses,EnclosingMethod,SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-dontwarn javax.naming.**
-dontwarn org.bouncycastle.**
-dontwarn org.spongycastle.**
-dontwarn java.awt.**
-dontwarn ai.bongotech.**
-dontwarn de.blinkt.openvpn.**
