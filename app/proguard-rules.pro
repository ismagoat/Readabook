# PDFBox charge ses ressources et certaines classes par réflexion.
-keep class com.tom_roush.** { *; }
-dontwarn com.gemalto.jp2.**
-dontwarn org.bouncycastle.**
-dontwarn javax.**
-dontwarn java.awt.**
