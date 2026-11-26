# R8 rules for release builds. Libraries ship their own consumer rules; only gaps are listed here.

# BouncyCastle (used only for AES-GCM in :core) references JCA classes that Android lacks.
-dontwarn org.bouncycastle.**

# libphonenumber deserializes its metadata (Java resources in its jar) into these classes;
# kept as a precaution so that shrinking never breaks phone-number matching.
-keep class com.google.i18n.phonenumbers.Phonemetadata** { *; }

# SQLCipher: native code calls back into these classes by name.
-keep class net.zetetic.database.** { *; }
-dontwarn net.zetetic.database.**

# Keep line numbers for readable crash reports that users choose to share. No reports are sent.
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
