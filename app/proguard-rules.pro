# Reguły R8 dla wersji z Google Play. Komponenty z manifestu, Compose, korutyny i mapa mają własne reguły.

# czytelne numery linii w raportach błędów (nazwy odtwarza plik mapping.txt, który jest w paczce .aab)
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# natywny kod mapy woła te klasy po nazwach
-keep class org.maplibre.android.maps.renderer.** { *; }
-keepclasseswithmembernames class * { native <methods>; }

# opcjonalne biblioteki TLS, których OkHttp szuka tylko, gdy są dołączone
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
