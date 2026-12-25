package com.smartsaver.core.db

import app.cash.sqldelight.db.SqlDriver

interface DatabaseDriverFactory {
    fun createDriver(name: String = "smartsaver.db"): SqlDriver
}
