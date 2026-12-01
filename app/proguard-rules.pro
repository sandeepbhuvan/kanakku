# kotlinx.serialization
-keepattributes *Annotation*, InnerClasses
-keepclassmembers @kotlinx.serialization.Serializable class ** { *** Companion; }
-keepclasseswithmembers class ** { kotlinx.serialization.KSerializer serializer(...); }

# Glance creates widget tap handlers (eye toggle, quick add) by reflection from their class name,
# so their no-argument constructors must survive shrinking.
-keep class * implements androidx.glance.appwidget.action.ActionCallback { <init>(); }

# Glance remembers which widget class draws which home-screen widget by class name. Renamed classes
# change between builds, so after an update every widget could be redrawn as the wrong one.
-keepnames class * extends androidx.glance.appwidget.GlanceAppWidget
-keepnames class * extends androidx.glance.appwidget.GlanceAppWidgetReceiver
