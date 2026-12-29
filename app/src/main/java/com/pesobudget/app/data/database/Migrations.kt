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

/**
 * Moves "hide from statistics" from the transaction to each of its splits. Every split starts
 * with the flag its transaction had, so nothing visible changes. A transfer has no splits and
 * so was never hidden. Wallets, categories, budgets and the rows of every other table are kept.
 *
 * SQLite cannot drop a column in place on every supported Android version, so `transactions`
 * is rebuilt. Splits, split tags and receipts are children of it with ON DELETE CASCADE, so
 * they are set aside first and put back afterwards: this holds whether or not foreign keys
 * are being enforced while the migration runs.
 */
val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "ALTER TABLE `transaction_splits` " +
                "ADD COLUMN `excludedFromStatistics` INTEGER NOT NULL DEFAULT 0",
        )
        db.execSQL(
            "UPDATE `transaction_splits` SET `excludedFromStatistics` = COALESCE(" +
                "(SELECT `excludedFromStatistics` FROM `transactions` " +
                "WHERE `transactions`.`id` = `transaction_splits`.`transactionId`), 0)",
        )

        val sequence = db.query("SELECT `seq` FROM `sqlite_sequence` WHERE `name` = 'transactions'")
            .use { if (it.moveToFirst()) it.getLong(0) else null }

        db.execSQL("CREATE TABLE `_keep_splits` AS SELECT * FROM `transaction_splits`")
        db.execSQL("CREATE TABLE `_keep_split_tags` AS SELECT * FROM `split_tag_cross_ref`")
        db.execSQL("CREATE TABLE `_keep_attachments` AS SELECT * FROM `attachments`")

        db.execSQL(
            "CREATE TABLE `_new_transactions` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `type` TEXT NOT NULL, " +
                "`dateTime` INTEGER NOT NULL, `walletId` INTEGER NOT NULL, " +
                "`toWalletId` INTEGER, `amount` INTEGER NOT NULL, " +
                "`feeAmount` INTEGER NOT NULL DEFAULT 0, " +
                "`feePayer` TEXT NOT NULL DEFAULT 'SOURCE', `note` TEXT, " +
                "`createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, " +
                "FOREIGN KEY(`walletId`) REFERENCES `wallets`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE RESTRICT , " +
                "FOREIGN KEY(`toWalletId`) REFERENCES `wallets`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE RESTRICT )",
        )
        db.execSQL(
            "INSERT INTO `_new_transactions` (`id`, `type`, `dateTime`, `walletId`, " +
                "`toWalletId`, `amount`, `feeAmount`, `feePayer`, `note`, `createdAt`, " +
                "`updatedAt`) SELECT `id`, `type`, `dateTime`, `walletId`, `toWalletId`, " +
                "`amount`, `feeAmount`, `feePayer`, `note`, `createdAt`, `updatedAt` " +
                "FROM `transactions`",
        )
        db.execSQL("DROP TABLE `transactions`")
        db.execSQL("ALTER TABLE `_new_transactions` RENAME TO `transactions`")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_dateTime` ON `transactions` (`dateTime`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_walletId` ON `transactions` (`walletId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_toWalletId` ON `transactions` (`toWalletId`)")
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_transactions_type_dateTime` " +
                "ON `transactions` (`type`, `dateTime`)",
        )

        // Rows the cascade removed come back; rows it did not touch are left as they are.
        db.execSQL(
            "INSERT OR IGNORE INTO `transaction_splits` (`id`, `transactionId`, `categoryId`, " +
                "`amount`, `note`, `sortOrder`, `excludedFromStatistics`) " +
                "SELECT `id`, `transactionId`, `categoryId`, `amount`, `note`, `sortOrder`, " +
                "`excludedFromStatistics` FROM `_keep_splits`",
        )
        db.execSQL(
            "INSERT OR IGNORE INTO `split_tag_cross_ref` (`splitId`, `tagId`) " +
                "SELECT `splitId`, `tagId` FROM `_keep_split_tags`",
        )
        db.execSQL(
            "INSERT OR IGNORE INTO `attachments` (`id`, `transactionId`, `localPath`, " +
                "`mimeType`, `createdAt`) SELECT `id`, `transactionId`, `localPath`, " +
                "`mimeType`, `createdAt` FROM `_keep_attachments`",
        )
        db.execSQL("DROP TABLE `_keep_attachments`")
        db.execSQL("DROP TABLE `_keep_split_tags`")
        db.execSQL("DROP TABLE `_keep_splits`")

        // New ids keep counting from where they were, so a deleted id is never handed out again.
        if (sequence != null) {
            db.execSQL("DELETE FROM `sqlite_sequence` WHERE `name` = 'transactions'")
            db.execSQL(
                "INSERT INTO `sqlite_sequence` (`name`, `seq`) VALUES ('transactions', " +
                    "MAX($sequence, COALESCE((SELECT MAX(`id`) FROM `transactions`), 0)))",
            )
        }
    }
}

/**
 * Adds transaction presets: three new tables and their indices. Nothing that exists is read,
 * changed or removed.
 */
val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `transaction_presets` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`name` TEXT NOT NULL COLLATE NOCASE, `type` TEXT NOT NULL, " +
                "`walletId` INTEGER NOT NULL, `toWalletId` INTEGER, " +
                "`amount` INTEGER NOT NULL, `feeAmount` INTEGER NOT NULL DEFAULT 0, " +
                "`feePayer` TEXT NOT NULL DEFAULT 'SOURCE', `note` TEXT, " +
                "`sortOrder` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, " +
                "`updatedAt` INTEGER NOT NULL, " +
                "FOREIGN KEY(`walletId`) REFERENCES `wallets`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE RESTRICT, " +
                "FOREIGN KEY(`toWalletId`) REFERENCES `wallets`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE RESTRICT)",
        )
        db.execSQL(
            "CREATE UNIQUE INDEX IF NOT EXISTS `index_transaction_presets_name` " +
                "ON `transaction_presets` (`name`)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_transaction_presets_walletId` " +
                "ON `transaction_presets` (`walletId`)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_transaction_presets_toWalletId` " +
                "ON `transaction_presets` (`toWalletId`)",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `preset_splits` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`presetId` INTEGER NOT NULL, `categoryId` INTEGER NOT NULL, " +
                "`amount` INTEGER NOT NULL, `note` TEXT, " +
                "`excludedFromStatistics` INTEGER NOT NULL DEFAULT 0, " +
                "`sortOrder` INTEGER NOT NULL, " +
                "FOREIGN KEY(`presetId`) REFERENCES `transaction_presets`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE, " +
                "FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE RESTRICT)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_preset_splits_presetId` " +
                "ON `preset_splits` (`presetId`)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_preset_splits_categoryId` " +
                "ON `preset_splits` (`categoryId`)",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `preset_split_tag_cross_ref` (" +
                "`presetSplitId` INTEGER NOT NULL, `tagId` INTEGER NOT NULL, " +
                "PRIMARY KEY(`presetSplitId`, `tagId`), " +
                "FOREIGN KEY(`presetSplitId`) REFERENCES `preset_splits`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE, " +
                "FOREIGN KEY(`tagId`) REFERENCES `tags`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_preset_split_tag_cross_ref_tagId` " +
                "ON `preset_split_tag_cross_ref` (`tagId`)",
        )
    }
}

/**
 * Gives every split its own wallet. `transaction_splits.walletId` and `preset_splits.walletId`
 * start as the wallet of the transaction or preset the split belongs to, so every balance and
 * every statistic stays exactly what it was. Then `transactions.walletId` becomes optional and
 * is cleared on expenses and income, whose wallets now live on their splits; a transfer keeps
 * its source there.
 *
 * Adding a column cannot add a foreign key, and a nullable column needs a new table, so
 * `transactions`, `transaction_splits` and `preset_splits` are rebuilt, keeping their rows and
 * ids. Their children have ON DELETE CASCADE, so those rows (splits, split tags, receipts,
 * preset split tags) are set aside first and put back afterwards. That holds whether or not
 * foreign keys are being enforced while the migration runs, which cannot be switched inside
 * the transaction Room runs it in.
 */
val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        // 1 and 2: the column, filled from the transaction.
        db.execSQL(
            "ALTER TABLE `transaction_splits` ADD COLUMN `walletId` INTEGER NOT NULL DEFAULT 0",
        )
        db.execSQL(
            "UPDATE `transaction_splits` SET `walletId` = (SELECT `walletId` FROM " +
                "`transactions` WHERE `transactions`.`id` = `transaction_splits`.`transactionId`)",
        )
        db.execSQL("ALTER TABLE `preset_splits` ADD COLUMN `walletId` INTEGER NOT NULL DEFAULT 0")
        db.execSQL(
            "UPDATE `preset_splits` SET `walletId` = (SELECT `walletId` FROM " +
                "`transaction_presets` WHERE `transaction_presets`.`id` = `preset_splits`.`presetId`)",
        )

        val transactionSequence = currentSequence(db, "transactions")
        val splitSequence = currentSequence(db, "transaction_splits")
        val presetSplitSequence = currentSequence(db, "preset_splits")

        db.execSQL("CREATE TABLE `_keep_splits` AS SELECT * FROM `transaction_splits`")
        db.execSQL("CREATE TABLE `_keep_split_tags` AS SELECT * FROM `split_tag_cross_ref`")
        db.execSQL("CREATE TABLE `_keep_attachments` AS SELECT * FROM `attachments`")
        db.execSQL("CREATE TABLE `_keep_preset_splits` AS SELECT * FROM `preset_splits`")
        db.execSQL(
            "CREATE TABLE `_keep_preset_split_tags` AS SELECT * FROM `preset_split_tag_cross_ref`",
        )

        // 3: transactions, with a walletId that may be empty.
        db.execSQL(
            "CREATE TABLE `_new_transactions` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `type` TEXT NOT NULL, " +
                "`dateTime` INTEGER NOT NULL, `walletId` INTEGER, " +
                "`toWalletId` INTEGER, `amount` INTEGER NOT NULL, " +
                "`feeAmount` INTEGER NOT NULL DEFAULT 0, " +
                "`feePayer` TEXT NOT NULL DEFAULT 'SOURCE', `note` TEXT, " +
                "`createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, " +
                "FOREIGN KEY(`walletId`) REFERENCES `wallets`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE RESTRICT , " +
                "FOREIGN KEY(`toWalletId`) REFERENCES `wallets`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE RESTRICT )",
        )
        db.execSQL(
            "INSERT INTO `_new_transactions` (`id`, `type`, `dateTime`, `walletId`, " +
                "`toWalletId`, `amount`, `feeAmount`, `feePayer`, `note`, `createdAt`, " +
                "`updatedAt`) SELECT `id`, `type`, `dateTime`, `walletId`, `toWalletId`, " +
                "`amount`, `feeAmount`, `feePayer`, `note`, `createdAt`, `updatedAt` " +
                "FROM `transactions`",
        )
        db.execSQL("DROP TABLE `transactions`")
        db.execSQL("ALTER TABLE `_new_transactions` RENAME TO `transactions`")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_dateTime` ON `transactions` (`dateTime`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_walletId` ON `transactions` (`walletId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_transactions_toWalletId` ON `transactions` (`toWalletId`)")
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_transactions_type_dateTime` " +
                "ON `transactions` (`type`, `dateTime`)",
        )
        // 4: an expense or income has its wallets on its splits; a transfer keeps its source.
        db.execSQL("UPDATE `transactions` SET `walletId` = NULL WHERE `type` IN ('EXPENSE', 'INCOME')")

        // Splits, now with a wallet and its foreign key.
        db.execSQL("DROP TABLE `transaction_splits`")
        db.execSQL(
            "CREATE TABLE `transaction_splits` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`transactionId` INTEGER NOT NULL, `categoryId` INTEGER NOT NULL, " +
                "`walletId` INTEGER NOT NULL, `amount` INTEGER NOT NULL, `note` TEXT, " +
                "`sortOrder` INTEGER NOT NULL, " +
                "`excludedFromStatistics` INTEGER NOT NULL DEFAULT 0, " +
                "FOREIGN KEY(`transactionId`) REFERENCES `transactions`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE , " +
                "FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE RESTRICT , " +
                "FOREIGN KEY(`walletId`) REFERENCES `wallets`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE RESTRICT )",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_transaction_splits_transactionId` " +
                "ON `transaction_splits` (`transactionId`)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_transaction_splits_categoryId` " +
                "ON `transaction_splits` (`categoryId`)",
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_transaction_splits_walletId` " +
                "ON `transaction_splits` (`walletId`)",
        )
        db.execSQL(
            "INSERT INTO `transaction_splits` (`id`, `transactionId`, `categoryId`, `walletId`, " +
                "`amount`, `note`, `sortOrder`, `excludedFromStatistics`) " +
                "SELECT `id`, `transactionId`, `categoryId`, `walletId`, `amount`, `note`, " +
                "`sortOrder`, `excludedFromStatistics` FROM `_keep_splits`",
        )
        // Rows the cascade removed come back; rows it did not touch are left as they are.
        db.execSQL(
            "INSERT OR IGNORE INTO `split_tag_cross_ref` (`splitId`, `tagId`) " +
                "SELECT `splitId`, `tagId` FROM `_keep_split_tags`",
        )
        db.execSQL(
            "INSERT OR IGNORE INTO `attachments` (`id`, `transactionId`, `localPath`, " +
                "`mimeType`, `createdAt`) SELECT `id`, `transactionId`, `localPath`, " +
                "`mimeType`, `createdAt` FROM `_keep_attachments`",
        )

        // Preset splits, likewise.
        db.execSQL("DROP TABLE `preset_splits`")
        db.execSQL(
            "CREATE TABLE `preset_splits` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`presetId` INTEGER NOT NULL, `categoryId` INTEGER NOT NULL, " +
                "`walletId` INTEGER NOT NULL, `amount` INTEGER NOT NULL, `note` TEXT, " +
                "`excludedFromStatistics` INTEGER NOT NULL DEFAULT 0, " +
                "`sortOrder` INTEGER NOT NULL, " +
                "FOREIGN KEY(`presetId`) REFERENCES `transaction_presets`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE CASCADE , " +
                "FOREIGN KEY(`categoryId`) REFERENCES `categories`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE RESTRICT , " +
                "FOREIGN KEY(`walletId`) REFERENCES `wallets`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE RESTRICT )",
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_preset_splits_presetId` ON `preset_splits` (`presetId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_preset_splits_categoryId` ON `preset_splits` (`categoryId`)")
        db.execSQL("CREATE INDEX IF NOT EXISTS `index_preset_splits_walletId` ON `preset_splits` (`walletId`)")
        db.execSQL(
            "INSERT INTO `preset_splits` (`id`, `presetId`, `categoryId`, `walletId`, `amount`, " +
                "`note`, `excludedFromStatistics`, `sortOrder`) " +
                "SELECT `id`, `presetId`, `categoryId`, `walletId`, `amount`, `note`, " +
                "`excludedFromStatistics`, `sortOrder` FROM `_keep_preset_splits`",
        )
        db.execSQL(
            "INSERT OR IGNORE INTO `preset_split_tag_cross_ref` (`presetSplitId`, `tagId`) " +
                "SELECT `presetSplitId`, `tagId` FROM `_keep_preset_split_tags`",
        )

        db.execSQL("DROP TABLE `_keep_preset_split_tags`")
        db.execSQL("DROP TABLE `_keep_preset_splits`")
        db.execSQL("DROP TABLE `_keep_attachments`")
        db.execSQL("DROP TABLE `_keep_split_tags`")
        db.execSQL("DROP TABLE `_keep_splits`")

        // New ids keep counting from where they were, so a deleted id is never handed out again.
        restoreSequence(db, "transactions", transactionSequence)
        restoreSequence(db, "transaction_splits", splitSequence)
        restoreSequence(db, "preset_splits", presetSplitSequence)
    }

    private fun currentSequence(db: SupportSQLiteDatabase, table: String): Long? =
        db.query("SELECT `seq` FROM `sqlite_sequence` WHERE `name` = '$table'")
            .use { if (it.moveToFirst()) it.getLong(0) else null }

    private fun restoreSequence(db: SupportSQLiteDatabase, table: String, sequence: Long?) {
        if (sequence == null) return
        db.execSQL("DELETE FROM `sqlite_sequence` WHERE `name` = '$table'")
        db.execSQL(
            "INSERT INTO `sqlite_sequence` (`name`, `seq`) VALUES ('$table', " +
                "MAX($sequence, COALESCE((SELECT MAX(`id`) FROM `$table`), 0)))",
        )
    }
}

/**
 * Version 8 remembers when each wallet, category, tag and preset was last used, so that pickers can
 * put the recent ones first. A nullable column added in place; nothing is rebuilt or filled in,
 * so everything starts as never used.
 */
val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        for (table in listOf("wallets", "categories", "tags", "transaction_presets")) {
            db.execSQL("ALTER TABLE `$table` ADD COLUMN `lastUsedAt` INTEGER")
        }
    }
}
