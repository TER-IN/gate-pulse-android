package com.terin.gatepulse.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

class Converters {
    @TypeConverter fun toStatus(value: String): AnalysisStatus = AnalysisStatus.valueOf(value)
    @TypeConverter fun fromStatus(value: AnalysisStatus): String = value.name
}

@Database(entities = [AnalysisEntity::class, EventEntity::class], version = 2)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun analysisDao(): AnalysisDao
    abstract fun eventDao(): EventDao

    companion object {
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE analyses ADD COLUMN statusMessage TEXT")
            }
        }

        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "gate-pulse.db")
                .addMigrations(MIGRATION_1_2)
                .build()
    }
}
