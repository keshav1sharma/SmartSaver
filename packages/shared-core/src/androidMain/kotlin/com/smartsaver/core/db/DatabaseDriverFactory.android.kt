package com.smartsaver.core.db

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.android.AndroidSqliteDriver

class AndroidDatabaseDriverFactory(
    private val context: Context,
) : DatabaseDriverFactory {
    override fun createDriver(name: String): SqlDriver =
        AndroidSqliteDriver(
            schema = SmartSaverDatabase.Schema,
            context = context,
            name = name,
            callback = object : AndroidSqliteDriver.Callback(SmartSaverDatabase.Schema) {
                override fun onOpen(db: SupportSQLiteDatabase) {
                    db.setForeignKeyConstraintsEnabled(true)
                }
            },
        )
}
