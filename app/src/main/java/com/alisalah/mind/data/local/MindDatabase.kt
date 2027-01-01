package com.alisalah.mind.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        CollectionEntity::class,
        KnowledgeItemEntity::class,
        KnowledgeChunkEntity::class,
        ChatSessionEntity::class,
        ChatMessageEntity::class
    ],
    version = 1,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class MindDatabase : RoomDatabase() {
    abstract fun mindDao(): MindDao

    companion object {
        @Volatile
        private var INSTANCE: MindDatabase? = null

        fun getInstance(context: Context): MindDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    MindDatabase::class.java,
                    "alisalah_mind.db"
                )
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
                                    "VALUES (2, 'شخصي', 'بياناتك وتفاصيلك اليومية', 'person', '#8B5CF6', 0, $now)"
                            )
                            db.execSQL(
                                "INSERT INTO collections (id, name, description, iconName, colorHex, isDefault, createdAt) " +
                                    "VALUES (3, 'العمل', 'مشاريع، عملاء، وإجراءات العمل', 'work', '#10B981', 0, $now)"
                            )
                            db.execSQL(
                                "INSERT INTO collections (id, name, description, iconName, colorHex, isDefault, createdAt) " +
                                    "VALUES (4, 'دراسة ومراجع', 'كتب، ملخصات، ومقالات مفيدة', 'book', '#F59E0B', 0, $now)"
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
