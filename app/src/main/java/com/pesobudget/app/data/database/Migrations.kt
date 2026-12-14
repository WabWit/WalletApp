package com.pesobudget.app.data.database

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

/** Adds the savings buckets table. Existing tables and rows are not touched. */
val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `savings_buckets` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`walletId` INTEGER NOT NULL, " +
                "`name` TEXT NOT NULL COLLATE NOCASE, " +
                "`amount` INTEGER NOT NULL, " +
                "`createdAt` INTEGER NOT NULL, " +
                "`updatedAt` INTEGER NOT NULL, " +
                "FOREIGN KEY(`walletId`) REFERENCES `wallets`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE )",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_savings_buckets_walletId` " +
                "ON `savings_buckets` (`walletId`)",
        )
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_savings_buckets_walletId_name` " +
                "ON `savings_buckets` (`walletId`, `name`)",
        )
    }
}

/** Adds the "hide from statistics" flag. Existing transactions stay visible. */
val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "ALTER TABLE `transactions` " +
                "ADD COLUMN `excludedFromStatistics` INTEGER NOT NULL DEFAULT 0",
        )
    }
}

/**
 * Removes the savings buckets table and with it the buckets on the device, and adds the three
 * custom totals tables. Wallets, transactions and every other table are not touched; balances
 * never depended on buckets, and no custom total holds a balance.
 */
val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("DROP TABLE IF EXISTS `savings_buckets`")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `custom_totals` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`name` TEXT NOT NULL COLLATE NOCASE, `mode` TEXT NOT NULL, " +
                "`sortOrder` INTEGER NOT NULL, `isVisible` INTEGER NOT NULL, " +
                "`createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)",
        )
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_custom_totals_name` " +
                "ON `custom_totals` (`name`)",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `custom_total_types` (" +
                "`totalId` INTEGER NOT NULL, `walletType` TEXT NOT NULL, " +
                "PRIMARY KEY(`totalId`, `walletType`), " +
                "FOREIGN KEY(`totalId`) REFERENCES `custom_totals`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE)",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `custom_total_wallets` (" +
                "`totalId` INTEGER NOT NULL, `walletId` INTEGER NOT NULL, " +
                "PRIMARY KEY(`totalId`, `walletId`), " +
                "FOREIGN KEY(`totalId`) REFERENCES `custom_totals`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE, " +
                "FOREIGN KEY(`walletId`) REFERENCES `wallets`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_custom_total_wallets_walletId` " +
                "ON `custom_total_wallets` (`walletId`)",
        )
    }
}
