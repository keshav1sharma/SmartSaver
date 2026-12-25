package com.smartsaver.core.db

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import java.util.Properties

class JvmDatabaseDriverFactory(
    private val inMemory: Boolean = false,
) : DatabaseDriverFactory {
    override fun createDriver(name: String): SqlDriver {
        val url = if (inMemory) JdbcSqliteDriver.IN_MEMORY else "jdbc:sqlite:$name"
        val properties = Properties().apply {
            put("foreign_keys", "true")
        }
        return JdbcSqliteDriver(url = url, properties = properties).also { driver ->
            if (inMemory) {
                SmartSaverDatabase.Schema.create(driver)
            }
        }
    }
}
