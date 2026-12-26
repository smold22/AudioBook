# Правила R8 для release-сборки.

# Gson сериализует модели по именам полей через рефлексию
# (бэкапы, синхронизация Firebase, настройки).
-keep class com.yourapp.audiobook.source.api.** { *; }
-keep class com.yourapp.audiobook.data.Bookmark { *; }
-keep class com.yourapp.audiobook.data.HistoryEntry { *; }
-keep class com.yourapp.audiobook.data.LibraryEntry { *; }
-keep class com.yourapp.audiobook.data.UserLibraryCollection { *; }
-keep class com.yourapp.audiobook.data.HomeGenre { *; }
-keep class com.yourapp.audiobook.data.BackupData { *; }
-keep class com.yourapp.audiobook.data.LibraryUpdatesState { *; }
-keep class com.yourapp.audiobook.data.SeriesSubscription { *; }
-keep class com.yourapp.audiobook.data.AuthorSubscription { *; }
-keep class com.yourapp.audiobook.data.BookSubscription { *; }
-keep class com.yourapp.audiobook.data.LibraryUpdateEvent { *; }
-keep class com.yourapp.audiobook.data.UpdateTargetType { *; }
-keep class com.yourapp.audiobook.data.sync.SyncData { *; }

# libtorrent4j вызывает Java-классы и native-методы из JNI по именам.
-keep class org.libtorrent4j.** { *; }
-keepclasseswithmembernames class * {
    native <methods>;
}

# Rhino (JsRuntime) ссылается на java.beans, которого нет в Android.
-dontwarn java.beans.**
