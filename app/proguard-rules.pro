# Keep ONNX Runtime and Vosk JNA classes
-keep class ai.onnxruntime.** { *; }
-keep class org.vosk.** { *; }
-keep class com.sun.jna.** { *; }
-keepclassmembers class * extends com.sun.jna.Structure { *; }
