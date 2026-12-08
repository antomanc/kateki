# ML Kit's barcode scanner finds its parts by reflection (component registrars, the bundled
# detector behind the shared Play Services classes). R8 full mode renames or strips them, and
# BarcodeScanning.getClient then crashes on a null field in release builds only.
-keep class com.google.mlkit.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_barcode.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_barcode_bundled.** { *; }
-keep class com.google.android.gms.internal.mlkit_vision_common.** { *; }
-keep class com.google.android.gms.internal.mlkit_common.** { *; }
