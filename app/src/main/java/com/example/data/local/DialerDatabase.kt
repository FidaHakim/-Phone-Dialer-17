package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        CallLogEntity::class,
        ContactEntity::class,
        BlockedNumberEntity::class,
        BlockedHistoryEntity::class,
        CallSummaryEntity::class
    ],
    version = 7,
    exportSchema = false
)
abstract class DialerDatabase : RoomDatabase() {
    abstract fun dialerDao(): DialerDao

    companion object {
        @Volatile
        private var INSTANCE: DialerDatabase? = null

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE INDEX IF NOT EXISTS index_call_logs_timestampMillis ON call_logs(timestampMillis)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_contacts_name ON contacts(name)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_contacts_phoneNumber ON contacts(phoneNumber)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_contacts_speedDialDigit ON contacts(speedDialDigit)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_blocked_numbers_phoneNumber ON blocked_numbers(phoneNumber)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_blocked_history_timestampMillis ON blocked_history(timestampMillis)")
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS call_summaries (
                        id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        contactName TEXT NOT NULL,
                        phoneNumber TEXT NOT NULL,
                        direction TEXT NOT NULL,
                        durationSeconds INTEGER NOT NULL,
                        headline TEXT NOT NULL,
                        highlights TEXT NOT NULL,
                        actionItems TEXT NOT NULL,
                        userNote TEXT NOT NULL,
                        recordingFileName TEXT NOT NULL,
                        isSamplePlaceholder INTEGER NOT NULL,
                        createdAtMillis INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS index_call_summaries_createdAtMillis ON call_summaries(createdAtMillis)"
                )
            }
        }

        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE call_summaries ADD COLUMN providerLabel TEXT NOT NULL DEFAULT 'Free Public AI'"
                )
            }
        }

        fun getInstance(context: Context): DialerDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    DialerDatabase::class.java,
                    "ai_dialer_db"
                )
                    .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                    .addCallback(object : Callback() {
                        override fun onOpen(db: SupportSQLiteDatabase) {
                            super.onOpen(db)
                            // Reduce blocking eMMC fsync stalls and cap RAM cache for 2 GB RAM devices
                            runCatching { db.execSQL("PRAGMA synchronous = NORMAL") }
                            runCatching { db.execSQL("PRAGMA temp_store = MEMORY") }
                            runCatching { db.execSQL("PRAGMA cache_size = -2000") }
                            runCatching { db.execSQL("PRAGMA mmap_size = 0") }
                        }
                    })
                    .addMigrations(MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7)
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
