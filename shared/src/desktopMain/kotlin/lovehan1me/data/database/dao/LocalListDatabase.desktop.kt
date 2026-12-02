package lovehan1me.data.database.dao

import androidx.room.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver

// Desktop(JVM)：文件路径 + BundledSQLiteDriver
actual fun createLocalListDatabase(filePath: String): LocalListDatabase =
    Room.databaseBuilder<LocalListDatabase>(
        name = filePath,
    ) {
        LocalListDatabaseConstructor.initialize()
    }
        .setDriver(BundledSQLiteDriver())
        .addMigrations(LOCAL_LIST_SOURCE_MIGRATION)
        .build()
