# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-keepclassmembers @kotlinx.serialization.Serializable class ** { *** Companion; }
-keepclasseswithmembers class ** { kotlinx.serialization.KSerializer serializer(...); }

# Glance creates widget tap handlers (eye toggle, quick add) by reflection from their class name,
# so their no-argument constructors must survive shrinking.
-keep class * implements androidx.glance.appwidget.action.ActionCallback { <init>(); }
