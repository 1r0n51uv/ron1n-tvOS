# R8 toglie quello che non serve ma non cambia i nomi: i crash nel log restano leggibili e chi cerca una classe per nome la trova.
-dontobfuscate
-keepattributes Signature,*Annotation*,InnerClasses,EnclosingMethod,SourceFile,LineNumberTable

# Codice chiamato dalle librerie native (C++), che R8 non vede: motore torrent, QuickJS, decoder ffmpeg.
-keep class com.nuvio.engine.** { *; }
-keep class com.dokar.quickjs.** { *; }
-keep class androidx.media3.decoder.** { *; }

# I plugin passano dati a Gson, che legge i tipi a runtime.
-keep class it.ron1n.tvos.plugins.** { *; }
# Senza la classe madre R8 toglie il tipo generico anche dalle figlie.
-keep class com.google.gson.reflect.TypeToken { *; }
-keep class * extends com.google.gson.reflect.TypeToken { *; }

# Classi facoltative nominate da OkHttp e Jsoup, che su Android non ci sono.
-dontwarn org.conscrypt.**
-dontwarn org.bouncycastle.**
-dontwarn org.openjsse.**
-dontwarn com.google.re2j.**
-dontwarn org.jspecify.annotations.**
