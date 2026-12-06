# Release builds are not minified by default. Keep serialization metadata if minification is enabled.
-keepattributes *Annotation*, InnerClasses
-keep,includedescriptorclasses class com.nfcattendance.app.**$$serializer { *; }
