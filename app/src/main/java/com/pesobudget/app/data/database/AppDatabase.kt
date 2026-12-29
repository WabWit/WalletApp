package com.pesobudget.app.data.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import com.pesobudget.app.data.dao.AttachmentDao
import com.pesobudget.app.data.dao.BackupDao
import com.pesobudget.app.data.dao.BudgetDao
import com.pesobudget.app.data.dao.CategoryDao
import com.pesobudget.app.data.dao.CustomTotalDao
import com.pesobudget.app.data.dao.PresetDao
import com.pesobudget.app.data.dao.StatsDao
import com.pesobudget.app.data.dao.TagDao
import com.pesobudget.app.data.dao.TransactionDao
import com.pesobudget.app.data.dao.WalletDao
import com.pesobudget.app.data.entity.AttachmentEntity
import com.pesobudget.app.data.entity.BudgetEntity
import com.pesobudget.app.data.entity.CategoryEntity
import com.pesobudget.app.data.entity.CustomTotalEntity
import com.pesobudget.app.data.entity.CustomTotalTypeCrossRef
import com.pesobudget.app.data.entity.CustomTotalWalletCrossRef
import com.pesobudget.app.data.entity.PresetEntity
import com.pesobudget.app.data.entity.PresetSplitEntity
import com.pesobudget.app.data.entity.PresetSplitTagCrossRef
import com.pesobudget.app.data.entity.SplitEntity
import com.pesobudget.app.data.entity.SplitTagCrossRef
import com.pesobudget.app.data.entity.TagEntity
import com.pesobudget.app.data.entity.TransactionEntity
import com.pesobudget.app.data.entity.WalletEntity

/** The database ships empty: nothing is seeded on creation. */
@Database(
    entities = [
        WalletEntity::class,
        CategoryEntity::class,
        TagEntity::class,
        TransactionEntity::class,
        SplitEntity::class,
        SplitTagCrossRef::class,
        AttachmentEntity::class,
        BudgetEntity::class,
        CustomTotalEntity::class,
        CustomTotalTypeCrossRef::class,
        CustomTotalWalletCrossRef::class,
        PresetEntity::class,
        PresetSplitEntity::class,
        PresetSplitTagCrossRef::class,
    ],
    version = 8,
    exportSchema = true,
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {
    abstract fun walletDao(): WalletDao
    abstract fun categoryDao(): CategoryDao
    abstract fun tagDao(): TagDao
    abstract fun transactionDao(): TransactionDao
    abstract fun attachmentDao(): AttachmentDao
    abstract fun budgetDao(): BudgetDao
    abstract fun statsDao(): StatsDao
    abstract fun backupDao(): BackupDao
    abstract fun customTotalDao(): CustomTotalDao
    abstract fun presetDao(): PresetDao

    companion object {
        const val NAME = "pesobudget.db"

        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, NAME)
                .addMigrations(
                    MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6,
                    MIGRATION_6_7, MIGRATION_7_8,
                )
                .build()
    }
}
