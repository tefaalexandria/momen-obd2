# التطبيق بيكلم الدنقل بالبلوتوث وبعض النداءات بتحصل بالـ reflection،
# فمنخليش R8 يشيل كلاسات الاتصال.
-keep class com.tefaalexandria.arabeyti.obd.** { *; }
-keepclassmembers class * {
    public *;
}
-keepattributes Signature,*Annotation*,InnerClasses,EnclosingMethod
-dontwarn org.jetbrains.annotations.**
