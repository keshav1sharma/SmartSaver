package com.smartsaver.core.db

import app.cash.sqldelight.db.SqlDriver
import app.cash.sqldelight.driver.native.NativeSqliteDriver
import co.touchlab.sqliter.DatabaseConfiguration

class IosDatabaseDriverFactory : DatabaseDriverFactory {
    override fun createDriver(name: String): SqlDriver =
        NativeSqliteDriver(
            schema = SmartSaverDatabase.Schema,
            name = name,
            onConfiguration = { config: DatabaseConfiguration ->
                config.copy(
                    extendedConfig = config.extendedConfig.copy(
                        foreignKeyConstraints = true,
                    ),
                )
            },
        )
}
