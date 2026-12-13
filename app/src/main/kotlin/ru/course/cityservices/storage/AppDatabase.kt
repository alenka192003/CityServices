package ru.course.cityservices.storage

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [RequestEntity::class], version = 2, exportSchema = true)
@TypeConverters(InstantConverter::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun requestDao(): RequestDao

    companion object {
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE requests_new (
                    localId TEXT NOT NULL PRIMARY KEY, serverId INTEGER,
                    userId INTEGER NOT NULL, serviceId INTEGER NOT NULL,
                    comment TEXT NOT NULL, address TEXT NOT NULL, createdAt INTEGER NOT NULL,
                    statusValue TEXT, deliveryCode TEXT NOT NULL, legacyId INTEGER)""")
                db.execSQL("""INSERT INTO requests_new
                    SELECT 'legacy:' || userId || ':' || id, NULL, userId, serviceId,
                    comment, address, createdAt,
                    CASE status WHEN 'Создана' THEN 'K:CREATED'
                        WHEN 'Принята' THEN 'K:ACCEPTED' WHEN 'В работе' THEN 'K:IN_PROGRESS'
                        WHEN 'Выполнена' THEN 'K:DONE' ELSE 'U:' || status END,
                    'LEGACY_UNVERIFIED', id FROM requests""")
                db.execSQL("DROP TABLE requests")
                db.execSQL("ALTER TABLE requests_new RENAME TO requests")
                db.execSQL("CREATE INDEX index_requests_userId ON requests(userId)")
                db.execSQL("CREATE UNIQUE INDEX index_requests_userId_serverId ON requests(userId, serverId)")
            }
        }
    }
}
