# Lattice Files keeps release builds unminified by default. Rules kept here for future shrinking.
-keep class org.apache.commons.compress.** { *; }
-keep class com.hierynomus.** { *; }
-keep class net.schmizz.** { *; }
-dontwarn org.slf4j.**
-dontwarn org.bouncycastle.**
