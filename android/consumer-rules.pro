# WorkManager creates its database by reflection. Release builds remove constructors that nothing
# seems to call, and then the app crashes at launch.
-keep class * extends androidx.room.RoomDatabase { void <init>(); }
