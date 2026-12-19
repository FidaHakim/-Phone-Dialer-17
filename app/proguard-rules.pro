# Keep Telecom services, local call IPC process, Room entities/DAOs, OkHttp, and libphonenumber safe under R8
-keep class com.example.telecom.** { *; }
-keep class com.example.localcall.** { *; }
-keep class com.example.data.local.** { *; }
-keep class com.example.data.preferences.** { *; }
-keep class com.example.ai.** { *; }
-keep class com.example.MainActivity { *; }
-keep class com.example.ui.CallSessionActivity { *; }

-keepclassmembers class * extends androidx.room.RoomDatabase {
    public <methods>;
}

-keepclassmembers enum com.example.** {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

-keepattributes *Annotation*,Signature,InnerClasses,EnclosingMethod

-dontwarn okio.**
-dontwarn okhttp3.**
-dontwarn javax.annotation.**
-dontwarn org.codehaus.mojo.animal_sniffer.**

-keep class com.google.i18n.phonenumbers.** { *; }
-keepclassmembers class kotlinx.coroutines.** {
    volatile <fields>;
}
-keepclassmembers class androidx.camera.** { *; }
-dontwarn androidx.camera.**
