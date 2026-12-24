# ML Kit finds its parts by class name and creates them by reflection. Its own rule keeps the classes
# but not their constructors, and R8 no longer keeps those by itself. Without this line the debug
# build works and the release build crashes on the first scan.
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
