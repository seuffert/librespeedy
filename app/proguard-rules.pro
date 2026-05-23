# Add project specific ProGuard rules here.
# You can control the set of applied configuration files using the
# proguardFiles setting in build.gradle.
#
# For more details, see
#   http://developer.android.com/guide/developing/tools/proguard.html
# Uncomment this to preserve the line number information for
# debugging stack traces.
#-keepattributes SourceFile,LineNumberTable
# If you keep the line number information, uncomment this to
# hide the original source file name.
#-renamesourcefileattribute SourceFile
# ---------------------------------------------------------------------------
# MaxMind DB Reader (com.maxmind.db:maxmind-db)
# ---------------------------------------------------------------------------
# Pure-Java server library that ships WITHOUT consumer ProGuard rules.
# R8 renames/strips its internal Decoder, NodeCache, and type-dispatch
# classes, causing Reader initialisation to throw silently (caught in
# CountryLookupRepository's lazy block) and every lookupCountry() call to
# return null — which shows up as missing country flags in the UI.
-keep class com.maxmind.db.** { *; }
-keepclassmembers class com.maxmind.db.** { *; }
