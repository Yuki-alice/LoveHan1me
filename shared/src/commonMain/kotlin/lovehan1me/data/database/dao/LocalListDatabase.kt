package lovehan1me.data.database.dao

import androidx.room.ConstructedBy
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor
import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL
import lovehan1me.site.javchuUrlSql
import lovehan1me.data.database.entity.LocalListEntity
import lovehan1me.data.database.entity.LocalListItemEntity

/**
 * 本地清单库（P2b：下沉到 KMP 共享层，schema 与版本号保持不变）。
 */
@Database(
    entities = [LocalListEntity::class, LocalListItemEntity::class],
    version = 2,
    exportSchema = false,
)
@ConstructedBy(LocalListDatabaseConstructor::class)
abstract class LocalListDatabase : RoomDatabase() {

    abstract val localListDao: LocalListDao

    // 各端在入口用「对 Companion 的扩展属性」注入懒加载单例（见 :app 的 instance 扩展）
    companion object
}

/** 建库入口（平台 API，见各端 actual）。 */
expect fun createLocalListDatabase(filePath: String): LocalListDatabase

// Room 编译器为每个 target 自动生成 actual object，这里只需声明 expect。
expect object LocalListDatabaseConstructor : RoomDatabaseConstructor<LocalListDatabase> {
    override fun initialize(): LocalListDatabase
}

internal val LOCAL_LIST_SOURCE_MIGRATION = object : Migration(1, 2) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL(
            """
            CREATE TABLE LocalListItemEntity_new (
                listCode TEXT NOT NULL, videoCode TEXT NOT NULL, title TEXT NOT NULL,
                coverUrl TEXT NOT NULL, duration TEXT, views TEXT, uploadTime TEXT,
                genre TEXT, reviews TEXT, currentArtist TEXT, addedAt INTEGER NOT NULL,
                siteId TEXT NOT NULL DEFAULT 'hanime1', PRIMARY KEY(listCode, siteId, videoCode)
            )
            """.trimIndent(),
        )
        connection.execSQL(
            """
            INSERT INTO LocalListItemEntity_new (
                listCode, videoCode, title, coverUrl, duration, views, uploadTime,
                genre, reviews, currentArtist, addedAt, siteId
            )
            SELECT listCode, videoCode, title, coverUrl, duration, views, uploadTime,
                genre, reviews, currentArtist, addedAt,
                CASE WHEN ${javchuUrlSql("coverUrl")} THEN 'javchu' ELSE 'hanime1' END
            FROM LocalListItemEntity
            """.trimIndent(),
        )
        connection.execSQL("DROP TABLE LocalListItemEntity")
        connection.execSQL("ALTER TABLE LocalListItemEntity_new RENAME TO LocalListItemEntity")
        connection.execSQL("CREATE INDEX index_LocalListItemEntity_siteId_videoCode ON LocalListItemEntity(siteId, videoCode)")
    }
}
