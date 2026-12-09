# jcifs-ng: Protokoll-Klassen werden per Reflexion geladen
-keep class jcifs.** { *; }
-dontwarn jcifs.**
-dontwarn org.bouncycastle.**
-dontwarn org.slf4j.**
-dontwarn javax.servlet.**
# Bouncy Castle: Algorithmen (MD4 für die Windows-Anmeldung, AES/CMAC für SMB 3) werden über ihren Klassennamen geladen
-keep class org.bouncycastle.jcajce.provider.** { *; }
-keep class org.bouncycastle.jce.provider.** { *; }
