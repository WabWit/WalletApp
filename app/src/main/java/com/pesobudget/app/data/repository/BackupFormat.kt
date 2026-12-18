package com.pesobudget.app.data.repository

import com.pesobudget.app.data.entity.AttachmentEntity
import com.pesobudget.app.data.entity.BudgetEntity
import com.pesobudget.app.data.entity.CategoryEntity
import com.pesobudget.app.data.entity.CustomTotalEntity
import com.pesobudget.app.data.entity.PresetEntity
import com.pesobudget.app.data.entity.PresetSplitEntity
import com.pesobudget.app.data.entity.SplitEntity
import com.pesobudget.app.data.entity.SplitTagCrossRef
import com.pesobudget.app.data.entity.TagEntity
import com.pesobudget.app.data.entity.TransactionEntity
import com.pesobudget.app.data.entity.WalletEntity
import com.pesobudget.app.domain.csv.CsvImportPlanner.nameKey
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.CustomTotalMode
import com.pesobudget.app.domain.model.FeePayer
import com.pesobudget.app.domain.model.PeriodType
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.model.WalletType
import com.pesobudget.app.domain.money.Money
import com.pesobudget.app.domain.usecase.CustomTotalRules
import com.pesobudget.app.domain.usecase.PresetRules
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeParseException

/** Every row of every table. */
data class BackupData(
    val wallets: List<WalletEntity>,
    val categories: List<CategoryEntity>,
    val tags: List<TagEntity>,
    val transactions: List<TransactionEntity>,
    val splits: List<SplitEntity>,
    val splitTags: List<SplitTagCrossRef>,
    val attachments: List<AttachmentEntity>,
    val budgets: List<BudgetEntity>,
    val customTotals: List<CustomTotalBackup> = emptyList(),
    val presets: List<PresetBackup> = emptyList(),
)

/** A custom total with the wallet types and wallets its rule names. */
data class CustomTotalBackup(
    val total: CustomTotalEntity,
    val types: List<WalletType>,
    val walletIds: List<Long>,
)

/** A transaction preset with its splits. */
data class PresetBackup(
    val preset: PresetEntity,
    val splits: List<PresetSplitBackup>,
)

/** A preset split with the ids of its tags. */
data class PresetSplitBackup(
    val split: PresetSplitEntity,
    val tagIds: List<Long>,
)

class BackupException(message: String) : Exception(message)

/** The `backup.json` document inside a backup archive. */
object BackupFormat {
    const val FORMAT = "pesobudget-backup"
    /**
     * Written by this app. Version 3 added `excludedFromStatistics` to each transaction,
     * version 4 the `customTotals` array, and version 5 moved the flag from the transaction to
     * each of its splits, and version 6 the `presets` array: each preset with its `splits`, and
     * each split with the ids of its `tags`. Version 7 gave each split, and each preset split, a
     * `walletId`, and left the `walletId` of an expense or income `null`: only a transfer has
     * one. Restoring an older version gives every split the flag its transaction had, the wallet
     * its transaction (or, for a preset split, its preset) had, and no presets before 6.
     * Arrays that a document has and this build does not know, such as the `savingsBuckets` of
     * a version 2 document, are ignored on restore.
     */
    const val VERSION = 7

    /** The oldest version that can still be restored. */
    private const val OLDEST_VERSION = 1
    private const val HIDDEN_SINCE = 3
    private const val CUSTOM_TOTALS_SINCE = 4
    private const val PER_SPLIT_SINCE = 5
    private const val PRESETS_SINCE = 6
    private const val SPLIT_WALLETS_SINCE = 7
    const val JSON_ENTRY = "backup.json"

    /** What a split's wallet is when an old document names a transaction that is not there. */
    private const val NO_WALLET = -1L

    /** Receipt files sit directly in `receipts/`; nothing else is accepted. */
    val RECEIPT_PATH = Regex("""receipts/[A-Za-z0-9_-][A-Za-z0-9._-]*""")

    fun encode(data: BackupData, createdAt: Long): String = JSONObject()
        .put("format", FORMAT)
        .put("version", VERSION)
        .put("createdAt", createdAt)
        .put("wallets", array(data.wallets) {
            row(
                "id" to it.id, "name" to it.name, "type" to it.type.name,
                "initialBalance" to it.initialBalance, "color" to it.color, "icon" to it.icon,
                "isArchived" to it.isArchived, "sortOrder" to it.sortOrder,
                "createdAt" to it.createdAt,
            )
        })
        .put("categories", array(data.categories) {
            row(
                "id" to it.id, "name" to it.name, "type" to it.type.name, "icon" to it.icon,
                "color" to it.color, "isArchived" to it.isArchived, "sortOrder" to it.sortOrder,
            )
        })
        .put("tags", array(data.tags) {
            row("id" to it.id, "categoryId" to it.categoryId, "name" to it.name)
        })
        .put("transactions", array(data.transactions) {
            row(
                "id" to it.id, "type" to it.type.name, "dateTime" to it.dateTime,
                "walletId" to it.walletId, "toWalletId" to it.toWalletId, "amount" to it.amount,
                "feeAmount" to it.feeAmount, "feePayer" to it.feePayer.name, "note" to it.note,
                "createdAt" to it.createdAt, "updatedAt" to it.updatedAt,
            )
        })
        .put("splits", array(data.splits) {
            row(
                "id" to it.id, "transactionId" to it.transactionId,
                "categoryId" to it.categoryId, "walletId" to it.walletId,
                "amount" to it.amount, "note" to it.note,
                "sortOrder" to it.sortOrder,
                "excludedFromStatistics" to it.excludedFromStatistics,
            )
        })
        .put("splitTags", array(data.splitTags) {
            row("splitId" to it.splitId, "tagId" to it.tagId)
        })
        .put("attachments", array(data.attachments) {
            row(
                "id" to it.id, "transactionId" to it.transactionId, "localPath" to it.localPath,
                "mimeType" to it.mimeType, "createdAt" to it.createdAt,
            )
        })
        .put("budgets", array(data.budgets) {
            row(
                "id" to it.id, "categoryId" to it.categoryId, "amount" to it.amount,
                "periodType" to it.periodType.name, "periodLengthDays" to it.periodLengthDays,
                "startDate" to it.startDate.toString(), "isActive" to it.isActive,
                "createdAt" to it.createdAt,
            )
        })
        .put("customTotals", array(data.customTotals) {
            row(
                "id" to it.total.id, "name" to it.total.name, "mode" to it.total.mode.name,
                "sortOrder" to it.total.sortOrder, "isVisible" to it.total.isVisible,
                "createdAt" to it.total.createdAt, "updatedAt" to it.total.updatedAt,
                "types" to JSONArray(it.types.map { type -> type.name }),
                "walletIds" to JSONArray(it.walletIds),
            )
        })
        .put("presets", array(data.presets) {
            row(
                "id" to it.preset.id, "name" to it.preset.name, "type" to it.preset.type.name,
                "walletId" to it.preset.walletId, "toWalletId" to it.preset.toWalletId,
                "amount" to it.preset.amount, "feeAmount" to it.preset.feeAmount,
                "feePayer" to it.preset.feePayer.name, "note" to it.preset.note,
                "sortOrder" to it.preset.sortOrder, "createdAt" to it.preset.createdAt,
                "updatedAt" to it.preset.updatedAt,
                "splits" to array(it.splits) { s ->
                    row(
                        "id" to s.split.id, "categoryId" to s.split.categoryId,
                        "walletId" to s.split.walletId,
                        "amount" to s.split.amount, "note" to s.split.note,
                        "excludedFromStatistics" to s.split.excludedFromStatistics,
                        "sortOrder" to s.split.sortOrder,
                        "tags" to JSONArray(s.tagIds),
                    )
                },
            )
        })
        .toString()

    /** Parses and fully validates a document. Returns the data and when it was written. */
    fun decode(text: String): Pair<BackupData, Long> {
        try {
            val root = JSONObject(text)
            if (root.optString("format") != FORMAT) {
                throw BackupException("This is not a PesoBudget backup.")
            }
            val version = root.long("version")
            if (version !in OLDEST_VERSION.toLong()..VERSION.toLong()) {
                throw BackupException("This backup was made by a different version of the app.")
            }
            val hiddenTransactions = mutableSetOf<Long>()
            // Before version 7 the wallet belonged to the transaction; it moves down to its splits.
            val oldWallets = mutableMapOf<Long, Long>()
            val data = BackupData(
                wallets = root.rows("wallets") {
                    WalletEntity(
                        id = it.long("id"),
                        name = it.string("name"),
                        type = it.enum<WalletType>("type"),
                        initialBalance = it.long("initialBalance"),
                        color = it.long("color"),
                        icon = it.string("icon"),
                        isArchived = it.boolean("isArchived"),
                        sortOrder = it.int("sortOrder"),
                        createdAt = it.long("createdAt"),
                    )
                },
                categories = root.rows("categories") {
                    CategoryEntity(
                        id = it.long("id"),
                        name = it.string("name"),
                        type = it.enum<CategoryType>("type"),
                        icon = it.string("icon"),
                        color = it.long("color"),
                        isArchived = it.boolean("isArchived"),
                        sortOrder = it.int("sortOrder"),
                    )
                },
                tags = root.rows("tags") {
                    TagEntity(it.long("id"), it.long("categoryId"), it.string("name"))
                },
                transactions = root.rows("transactions") {
                    val type = it.enum<TransactionType>("type")
                    // Before version 5 the flag belonged to the transaction; it moves down
                    // to its splits below. A backup before version 3 has none: all shown.
                    if (version in HIDDEN_SINCE until PER_SPLIT_SINCE &&
                        type != TransactionType.TRANSFER && it.boolean("excludedFromStatistics")
                    ) {
                        hiddenTransactions += it.long("id")
                    }
                    // An expense or income has no wallet of its own from version 7 on.
                    val walletId = if (version >= SPLIT_WALLETS_SINCE) {
                        if (it.isNull("walletId")) null else it.long("walletId")
                    } else {
                        it.long("walletId").also { old ->
                            if (type != TransactionType.TRANSFER) {
                                oldWallets[it.long("id")] = old
                            }
                        }.takeIf { type == TransactionType.TRANSFER }
                    }
                    TransactionEntity(
                        id = it.long("id"),
                        type = type,
                        dateTime = it.long("dateTime"),
                        walletId = walletId,
                        toWalletId = if (it.isNull("toWalletId")) null else it.long("toWalletId"),
                        amount = it.long("amount"),
                        feeAmount = it.long("feeAmount"),
                        feePayer = it.enum<FeePayer>("feePayer"),
                        note = if (it.isNull("note")) null else it.string("note"),
                        createdAt = it.long("createdAt"),
                        updatedAt = it.long("updatedAt"),
                    )
                },
                splits = root.rows("splits") {
                    SplitEntity(
                        id = it.long("id"),
                        transactionId = it.long("transactionId"),
                        categoryId = it.long("categoryId"),
                        walletId = if (version >= SPLIT_WALLETS_SINCE) {
                            it.long("walletId")
                        } else {
                            oldWallets[it.long("transactionId")] ?: NO_WALLET
                        },
                        amount = it.long("amount"),
                        note = if (it.isNull("note")) null else it.string("note"),
                        sortOrder = it.int("sortOrder"),
                        excludedFromStatistics = if (version >= PER_SPLIT_SINCE) {
                            it.boolean("excludedFromStatistics")
                        } else {
                            it.long("transactionId") in hiddenTransactions
                        },
                    )
                },
                splitTags = root.rows("splitTags") {
                    SplitTagCrossRef(it.long("splitId"), it.long("tagId"))
                },
                attachments = root.rows("attachments") {
                    AttachmentEntity(
                        id = it.long("id"),
                        transactionId = it.long("transactionId"),
                        localPath = it.string("localPath"),
                        mimeType = it.string("mimeType"),
                        createdAt = it.long("createdAt"),
                    )
                },
                budgets = root.rows("budgets") {
                    BudgetEntity(
                        id = it.long("id"),
                        categoryId = it.long("categoryId"),
                        amount = it.long("amount"),
                        periodType = it.enum<PeriodType>("periodType"),
                        periodLengthDays = if (it.isNull("periodLengthDays")) {
                            null
                        } else {
                            it.int("periodLengthDays")
                        },
                        startDate = LocalDate.parse(it.string("startDate")),
                        isActive = it.boolean("isActive"),
                        createdAt = it.long("createdAt"),
                    )
                },
                // Versions before 4 had none; any other array they carry is not read.
                customTotals = if (version < CUSTOM_TOTALS_SINCE) {
                    emptyList()
                } else {
                    root.rows("customTotals") {
                        CustomTotalBackup(
                            total = CustomTotalEntity(
                                id = it.long("id"),
                                name = it.string("name"),
                                mode = it.enum<CustomTotalMode>("mode"),
                                sortOrder = it.int("sortOrder"),
                                isVisible = it.boolean("isVisible"),
                                createdAt = it.long("createdAt"),
                                updatedAt = it.long("updatedAt"),
                            ),
                            types = it.enums<WalletType>("types"),
                            walletIds = it.longs("walletIds"),
                        )
                    }
                },
                // Versions before 6 had none.
                presets = if (version < PRESETS_SINCE) {
                    emptyList()
                } else {
                    root.rows("presets") { preset ->
                        val presetId = preset.long("id")
                        val presetWalletId = preset.long("walletId")
                        PresetBackup(
                            preset = PresetEntity(
                                id = presetId,
                                name = preset.string("name"),
                                type = preset.enum<TransactionType>("type"),
                                walletId = preset.long("walletId"),
                                toWalletId = if (preset.isNull("toWalletId")) {
                                    null
                                } else {
                                    preset.long("toWalletId")
                                },
                                amount = preset.long("amount"),
                                feeAmount = preset.long("feeAmount"),
                                feePayer = preset.enum<FeePayer>("feePayer"),
                                note = if (preset.isNull("note")) null else preset.string("note"),
                                sortOrder = preset.int("sortOrder"),
                                createdAt = preset.long("createdAt"),
                                updatedAt = preset.long("updatedAt"),
                            ),
                            splits = preset.rows("splits") {
                                PresetSplitBackup(
                                    split = PresetSplitEntity(
                                        id = it.long("id"),
                                        presetId = presetId,
                                        categoryId = it.long("categoryId"),
                                        walletId = if (version >= SPLIT_WALLETS_SINCE) {
                                            it.long("walletId")
                                        } else {
                                            presetWalletId
                                        },
                                        amount = it.long("amount"),
                                        note = if (it.isNull("note")) null else it.string("note"),
                                        excludedFromStatistics = it.boolean("excludedFromStatistics"),
                                        sortOrder = it.int("sortOrder"),
                                    ),
                                    tagIds = it.longs("tags"),
                                )
                            },
                        )
                    }
                },
            )
            validate(data)
            return data to root.long("createdAt")
        } catch (_: JSONException) {
            throw BackupException("The backup is damaged: its data cannot be read.")
        } catch (_: DateTimeParseException) {
            throw BackupException("The backup is damaged: it contains an invalid date.")
        }
    }

    /** Rejects data that would break the app's rules, before anything is replaced. */
    private fun validate(data: BackupData) {
        fun check(ok: Boolean, what: String) {
            if (!ok) throw BackupException("The backup is damaged: $what.")
        }
        fun <T> unique(rows: List<T>, what: String, key: (T) -> Any) =
            check(rows.map(key).toSet().size == rows.size, "duplicate $what")
        fun ids(values: List<Long>, what: String) {
            check(values.all { it > 0 } && values.toSet().size == values.size, "bad $what ids")
        }
        val money = 1..Money.MAX_CENTAVOS

        ids(data.wallets.map { it.id }, "wallet")
        ids(data.categories.map { it.id }, "category")
        ids(data.tags.map { it.id }, "tag")
        ids(data.transactions.map { it.id }, "transaction")
        ids(data.splits.map { it.id }, "split")
        ids(data.attachments.map { it.id }, "attachment")
        ids(data.budgets.map { it.id }, "budget")
        ids(data.customTotals.map { it.total.id }, "custom total")
        ids(data.presets.map { it.preset.id }, "preset")
        ids(data.presets.flatMap { p -> p.splits.map { it.split.id } }, "preset split")
        unique(data.wallets, "wallet names") { nameKey(it.name) }
        unique(data.categories, "category names") { it.type to nameKey(it.name) }
        unique(data.tags, "tag names") { it.categoryId to nameKey(it.name) }
        unique(data.splitTags, "split tags") { it }
        unique(data.budgets, "budgets for one category") { it.categoryId }
        unique(data.customTotals, "custom total names") { CustomTotalRules.nameKey(it.total.name) }
        unique(data.presets, "preset names") { PresetRules.nameKey(it.preset.name) }

        val wallets = data.wallets.map { it.id }.toSet()
        val categories = data.categories.associateBy { it.id }
        val tags = data.tags.associateBy { it.id }
        val splits = data.splits.associateBy { it.id }
        val transactions = data.transactions.associateBy { it.id }
        val splitsByTransaction = data.splits.groupBy { it.transactionId }

        check(
            data.wallets.all {
                it.name.isNotBlank() &&
                    it.initialBalance in -Money.MAX_CENTAVOS..Money.MAX_CENTAVOS
            },
            "an invalid wallet",
        )
        check(data.tags.all { it.categoryId in categories }, "a tag without a category")
        check(data.splits.all { it.transactionId in transactions }, "a stray split")
        for (t in data.transactions) {
            // Only a transfer has a wallet of its own; the others have them on their splits.
            check(
                if (t.type == TransactionType.TRANSFER) t.walletId in wallets else t.walletId == null,
                "a transaction without a wallet",
            )
            check(t.amount in money && t.feeAmount in 0..Money.MAX_CENTAVOS, "an invalid amount")
            val own = splitsByTransaction[t.id].orEmpty()
            if (t.type == TransactionType.TRANSFER) {
                check(
                    t.toWalletId in wallets && t.toWalletId != t.walletId && own.isEmpty(),
                    "an invalid transfer",
                )
            } else {
                val expected = if (t.type == TransactionType.INCOME) {
                    CategoryType.INCOME
                } else {
                    CategoryType.EXPENSE
                }
                check(t.toWalletId == null && t.feeAmount == 0L, "an invalid transaction")
                check(
                    own.isNotEmpty() && own.all {
                        it.amount in money && categories[it.categoryId]?.type == expected &&
                            it.walletId in wallets
                    },
                    "an invalid split",
                )
                check(own.sumOf { it.amount } == t.amount, "splits that do not add up")
            }
        }
        check(
            data.splitTags.all {
                val split = splits[it.splitId]
                split != null && tags[it.tagId]?.categoryId == split.categoryId
            },
            "a tag on the wrong category",
        )
        check(
            data.attachments.all {
                it.transactionId in transactions && RECEIPT_PATH.matches(it.localPath)
            },
            "an invalid receipt",
        )
        check(
            data.budgets.all {
                categories[it.categoryId]?.type == CategoryType.EXPENSE &&
                    it.amount in money &&
                    (it.periodType != PeriodType.CUSTOM ||
                        (it.periodLengthDays ?: 0) in 1..BudgetRepository.MAX_DAYS)
            },
            "an invalid budget",
        )
        check(
            data.customTotals.all {
                val name = it.total.name
                name == CustomTotalRules.normalize(name) &&
                    CustomTotalRules.nameError(name) == null &&
                    it.types.toSet().size == it.types.size &&
                    it.walletIds.toSet().size == it.walletIds.size &&
                    when (it.total.mode) {
                        CustomTotalMode.BY_TYPE -> it.types.isNotEmpty() && it.walletIds.isEmpty()
                        CustomTotalMode.BY_WALLET ->
                            it.walletIds.isNotEmpty() && it.types.isEmpty() &&
                                it.walletIds.all { id -> id in wallets }
                    }
            },
            "an invalid custom total",
        )
        for (p in data.presets) {
            val preset = p.preset
            val name = preset.name
            check(
                name == PresetRules.normalize(name) && PresetRules.nameError(name) == null,
                "an invalid preset name",
            )
            check(
                preset.walletId in wallets && preset.amount in money &&
                    preset.feeAmount in 0..Money.MAX_CENTAVOS,
                "an invalid preset",
            )
            if (preset.type == TransactionType.TRANSFER) {
                check(
                    preset.toWalletId in wallets && preset.toWalletId != preset.walletId &&
                        p.splits.isEmpty(),
                    "an invalid transfer preset",
                )
            } else {
                val expected = if (preset.type == TransactionType.INCOME) {
                    CategoryType.INCOME
                } else {
                    CategoryType.EXPENSE
                }
                check(
                    preset.toWalletId == null && preset.feeAmount == 0L &&
                        preset.feePayer == FeePayer.SOURCE,
                    "an invalid preset",
                )
                check(
                    p.splits.isNotEmpty() && p.splits.all {
                        it.split.amount in money && it.split.walletId in wallets &&
                            categories[it.split.categoryId]?.type == expected &&
                            it.tagIds.toSet().size == it.tagIds.size &&
                            it.tagIds.all { id -> tags[id]?.categoryId == it.split.categoryId }
                    },
                    "an invalid preset split",
                )
                check(p.splits.sumOf { it.split.amount } == preset.amount, "preset splits that do not add up")
            }
        }
    }

    private fun <T> array(rows: List<T>, encode: (T) -> JSONObject) =
        JSONArray().apply { rows.forEach { put(encode(it)) } }

    private fun row(vararg fields: Pair<String, Any?>) = JSONObject().apply {
        for ((key, value) in fields) put(key, value ?: JSONObject.NULL)
    }

    private fun <T> JSONObject.rows(key: String, decode: (JSONObject) -> T): List<T> {
        val array = getJSONArray(key)
        return List(array.length()) { decode(array.getJSONObject(it)) }
    }

    private fun invalid(key: String): Nothing = throw JSONException("Invalid value for $key")

    private fun JSONObject.long(key: String): Long = when (val value = opt(key)) {
        is Int -> value.toLong()
        is Long -> value
        else -> invalid(key)
    }

    private fun JSONObject.int(key: String): Int {
        val value = long(key)
        return if (value in Int.MIN_VALUE..Int.MAX_VALUE) value.toInt() else invalid(key)
    }

    private fun JSONObject.string(key: String): String = opt(key) as? String ?: invalid(key)

    private fun JSONObject.boolean(key: String): Boolean = opt(key) as? Boolean ?: invalid(key)

    private inline fun <reified E : Enum<E>> JSONObject.enums(key: String): List<E> {
        val array = getJSONArray(key)
        return List(array.length()) { index ->
            val name = array.opt(index) as? String
            enumValues<E>().find { it.name == name } ?: invalid(key)
        }
    }

    private fun JSONObject.longs(key: String): List<Long> {
        val array = getJSONArray(key)
        return List(array.length()) { index ->
            when (val value = array.opt(index)) {
                is Int -> value.toLong()
                is Long -> value
                else -> invalid(key)
            }
        }
    }

    private inline fun <reified E : Enum<E>> JSONObject.enum(key: String): E {
        val name = opt(key) as? String
        return enumValues<E>().find { it.name == name }
            ?: throw JSONException("Invalid value for $key")
    }
}
