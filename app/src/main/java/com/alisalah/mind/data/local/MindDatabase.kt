package com.alisalah.mind.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        CollectionEntity::class,
        KnowledgeItemEntity::class,
        KnowledgeChunkEntity::class,
        ChatSessionEntity::class,
        ChatMessageEntity::class,
        PersonProfileEntity::class,
        CapturedEventEntity::class,
        FileCatalogEntity::class
    ],
    version = 3,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class MindDatabase : RoomDatabase() {
    abstract fun mindDao(): MindDao

    companion object {
        @Volatile
        private var INSTANCE: MindDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `person_profiles` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `phone` TEXT NOT NULL,
                        `relationship` TEXT NOT NULL,
                        `preferredTone` TEXT NOT NULL,
                        `notes` TEXT NOT NULL,
                        `styleSamples` TEXT NOT NULL,
                        `channel` TEXT NOT NULL,
                        `interactionCount` INTEGER NOT NULL,
                        `lastMessagePreview` TEXT NOT NULL,
                        `lastContactedAt` INTEGER NOT NULL,
                        `autoCreated` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_person_profiles_name` ON `person_profiles` (`name`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_person_profiles_phone` ON `person_profiles` (`phone`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_person_profiles_lastContactedAt` ON `person_profiles` (`lastContactedAt`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `captured_events` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `packageName` TEXT NOT NULL,
                        `appLabel` TEXT NOT NULL,
                        `senderName` TEXT NOT NULL,
                        `messageText` TEXT NOT NULL,
                        `timestamp` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_captured_events_packageName` ON `captured_events` (`packageName`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_captured_events_senderName` ON `captured_events` (`senderName`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_captured_events_timestamp` ON `captured_events` (`timestamp`)")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `file_catalog` (
                        `path` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `normalizedName` TEXT NOT NULL,
                        `ext` TEXT NOT NULL,
                        `parentDir` TEXT NOT NULL,
                        `sizeBytes` INTEGER NOT NULL,
                        `modifiedEpochMs` INTEGER NOT NULL,
                        PRIMARY KEY(`path`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_file_catalog_normalizedName` ON `file_catalog` (`normalizedName`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_file_catalog_ext` ON `file_catalog` (`ext`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_file_catalog_modifiedEpochMs` ON `file_catalog` (`modifiedEpochMs`)")
            }
        }

        fun getInstance(context: Context): MindDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    MindDatabase::class.java,
                    "alisalah_mind.db"
                )
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .addCallback(object : Callback() {
                        override fun onCreate(db: SupportSQLiteDatabase) {
                            super.onCreate(db)
                            val now = System.currentTimeMillis()
                            db.execSQL(
                                "INSERT INTO collections (id, name, description, iconName, colorHex, isDefault, createdAt) " +
                                    "VALUES (1, 'عام', 'المعلومات والملاحظات العامة', 'sparkles', '#0381FE', 1, $now)"
                            )
                            db.execSQL(
                                "INSERT INTO collections (id, name, description, iconName, colorHex, isDefault, createdAt) " +
                                    "VALUES (2, 'شخصي', 'بياناتك وتفاصيلك اليومية', 'person', '#7C4DFF', 0, $now)"
                            )
                            db.execSQL(
                                "INSERT INTO collections (id, name, description, iconName, colorHex, isDefault, createdAt) " +
                                    "VALUES (3, 'العمل', 'مشاريع، عملاء، وإجراءات العمل', 'work', '#13A55A', 0, $now)"
                            )
                            db.execSQL(
                                "INSERT INTO collections (id, name, description, iconName, colorHex, isDefault, createdAt) " +
                                    "VALUES (4, 'دراسة ومراجع', 'كتب، ملخصات، ومقالات مفيدة', 'book', '#FF8F1F', 0, $now)"
                            )
                        }
                    })
                    .fallbackToDestructiveMigration(dropAllTables = true)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}
