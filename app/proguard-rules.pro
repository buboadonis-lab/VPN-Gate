# Keep OpenVPN (BongoVpn / ics-openvpn) JNI & AIDL/IPC classes intact
-keep class ai.bongotech.bongovpn.** { *; }
-keep class de.blinkt.openvpn.** { *; }
-keepclassmembers class * implements android.os.Parcelable {
    public static final android.os.Parcelable$Creator *;
}

# Keep Android manifest components
-keep public class com.vpngate.android.MainActivity
-keep public class com.vpngate.android.sstp.service.SstpVpnService
-keep public class com.vpngate.android.vpn.VpnControlReceiver

# General R8 optimization / obfuscation safety
-keepattributes Signature,InnerClasses,EnclosingMethod,SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
-dontwarn javax.naming.**
-dontwarn org.bouncycastle.**
-dontwarn org.spongycastle.**
-dontwarn java.awt.**
