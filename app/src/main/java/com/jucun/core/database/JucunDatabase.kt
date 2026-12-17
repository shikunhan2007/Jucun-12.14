
package com.jucun.core.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase


@Database(
    entities = [
        ScanSession::class,
        ScannedFile::class,
        ClassificationFeedback::class,
        UserProfile::class,
        CleanupRecord::class,
        ArchiveRecord::class
    ],
    version = 8,
    exportSchema = false
)
abstract class JucunDatabase : RoomDatabase() {

    abstract fun jucunDao(): JucunDao

    companion object {

        @Volatile
        private var INSTANCE: JucunDatabase? = null

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `user_profile` (
                        `id` INTEGER NOT NULL,
                        `identities` TEXT NOT NULL,
                        `majors` TEXT NOT NULL,
                        `occupations` TEXT NOT NULL,
                        `lifeAreas` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE scanned_file ADD COLUMN sha256 TEXT"
                )
            }
        }
        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
            CREATE TABLE IF NOT EXISTS `cleanup_record` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `fileUri` TEXT NOT NULL,
                `fileName` TEXT NOT NULL,
                `fileSize` INTEGER NOT NULL,
                `operationTime` INTEGER NOT NULL,
                `operationType` TEXT NOT NULL,
                `result` TEXT NOT NULL
            )
            """.trimIndent()
                )
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
            CREATE TABLE IF NOT EXISTS `archive_record` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `fileName` TEXT NOT NULL,
                `originalUri` TEXT NOT NULL,
                `targetUri` TEXT,
                `originalParentUri` TEXT,
                `targetParentUri` TEXT,
                `operationTime` INTEGER NOT NULL,
                `operationType` TEXT NOT NULL,
                `result` TEXT NOT NULL
            )
            """.trimIndent()
                )
            }
        }
        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {

                // 新增子类别字段
                db.execSQL(
                    """
            ALTER TABLE scanned_file
            ADD COLUMN subCategory TEXT NOT NULL DEFAULT '未分类'
            """.trimIndent()
                )

                // 新增规则命中关键词字段
                db.execSQL(
                    """
            ALTER TABLE scanned_file
            ADD COLUMN matchedKeyword TEXT NOT NULL DEFAULT ''
            """.trimIndent()
                )
            }
        }
        private val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
            ALTER TABLE classification_feedback
            ADD COLUMN predictedSubCategory TEXT NOT NULL DEFAULT '未分类'
        """.trimIndent())

                db.execSQL("""
            ALTER TABLE classification_feedback
            ADD COLUMN finalSubCategory TEXT NOT NULL DEFAULT '未分类'
        """.trimIndent())
            }
        }
        private val MIGRATION_7_8 = object : Migration(7,8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE archive_record ADD COLUMN batchId TEXT")
                db.execSQL("ALTER TABLE archive_record ADD COLUMN moveDetails TEXT")
            }
        }
        fun getDatabase(context: Context): JucunDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    JucunDatabase::class.java,
                    "jucun_database"
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7, MIGRATION_7_8
                    )
                    .build()

                INSTANCE = instance
                instance
            }
        }
    }
}
