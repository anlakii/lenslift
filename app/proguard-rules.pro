# kotlinx.serialization ships its own rules; keep the catalog model intact.
-keep,includedescriptorclasses class app.lenslift.core.**$$serializer { *; }
-keepclassmembers class app.lenslift.core.** { *** Companion; }
-keepclasseswithmembers class app.lenslift.core.** { kotlinx.serialization.KSerializer serializer(...); }
-dontwarn javax.xml.**
-dontwarn org.w3c.dom.**
-dontwarn com.sun.net.httpserver.**
