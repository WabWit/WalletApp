package com.pesobudget.app.data.repository

import com.pesobudget.app.data.entity.AttachmentEntity
import com.pesobudget.app.data.entity.BudgetEntity
import com.pesobudget.app.data.entity.CategoryEntity
import com.pesobudget.app.data.entity.SavingsBucketEntity
import com.pesobudget.app.data.entity.SplitEntity
import com.pesobudget.app.data.entity.SplitTagCrossRef
import com.pesobudget.app.data.entity.TagEntity
import com.pesobudget.app.data.entity.TransactionEntity
import com.pesobudget.app.data.entity.WalletEntity
import com.pesobudget.app.domain.csv.CsvImportPlanner.nameKey
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.FeePayer
import com.pesobudget.app.domain.model.PeriodType
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.model.WalletType
import com.pesobudget.app.domain.model.canBeHidden
import com.pesobudget.app.domain.money.Earmark
import com.pesobudget.app.domain.money.Money
import com.pesobudget.app.domain.usecase.BucketRules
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
    val savingsBuckets: List<SavingsBucketEntity> = emptyList(),
)

class BackupException(message: String) : Exception(message)

/** The `backup.json` document inside a backup archive. */
object BackupFormat {
    const val FORMAT = "pesobudget-backup"
    /**
     * Written by this app. Version 2 added `savingsBuckets`, version 3 added
     * `excludedFromStatistics` to each transaction.
     */
    const val VERSION = 3

    /** The oldest version that can still be restored. */
    private const val OLDEST_VERSION = 1
    private const val BUCKETS_SINCE = 2
    private const val HIDDEN_SINCE = 3
    const val JSON_ENTRY = "backup.json"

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
                "excludedFromStatistics" to it.excludedFromStatistics,
            )
        })
        .put("splits", array(data.splits) {
            row(
                "id" to it.id, "transactionId" to it.transactionId,
                "categoryId" to it.categoryId, "amount" to it.amount, "note" to it.note,
                "sortOrder" to it.sortOrder,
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
        .put("savingsBuckets", array(data.savingsBuckets) {
            row(
                "id" to it.id, "walletId" to it.walletId, "name" to it.name,
                "amount" to it.amount, "createdAt" to it.createdAt, "updatedAt" to it.updatedAt,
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
                    // An older backup has no flag: everything in it is shown.
                    val excluded =
                        version >= HIDDEN_SINCE && it.boolean("excludedFromStatistics")
                    TransactionEntity(
                        id = it.long("id"),
                        type = type,
                        dateTime = it.long("dateTime"),
                        walletId = it.long("walletId"),
                        toWalletId = if (it.isNull("toWalletId")) null else it.long("toWalletId"),
                        amount = it.long("amount"),
                        feeAmount = it.long("feeAmount"),
                        feePayer = it.enum<FeePayer>("feePayer"),
                        note = if (it.isNull("note")) null else it.string("note"),
                        createdAt = it.long("createdAt"),
                        updatedAt = it.long("updatedAt"),
                        excludedFromStatistics = excluded && type.canBeHidden,
                    )
                },
                splits = root.rows("splits") {
                    SplitEntity(
                        id = it.long("id"),
                        transactionId = it.long("transactionId"),
                        categoryId = it.long("categoryId"),
                        amount = it.long("amount"),
                        note = if (it.isNull("note")) null else it.string("note"),
                        sortOrder = it.int("sortOrder"),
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
                savingsBuckets = if (version < BUCKETS_SINCE) {
                    emptyList()
                } else {
                    root.rows("savingsBuckets") {
                        SavingsBucketEntity(
                            id = it.long("id"),
                            walletId = it.long("walletId"),
                            name = it.string("name"),
                            amount = it.long("amount"),
                            createdAt = it.long("createdAt"),
                            updatedAt = it.long("updatedAt"),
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
        ids(data.savingsBuckets.map { it.id }, "savings bucket")
        unique(data.wallets, "wallet names") { nameKey(it.name) }
        unique(data.categories, "category names") { it.type to nameKey(it.name) }
        unique(data.tags, "tag names") { it.categoryId to nameKey(it.name) }
        unique(data.splitTags, "split tags") { it }
        unique(data.budgets, "budgets for one category") { it.categoryId }
        unique(data.savingsBuckets, "savings bucket names") {
            it.walletId to BucketRules.nameKey(it.name)
        }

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
            check(t.walletId in wallets, "a transaction without a wallet")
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
                        it.amount in money && categories[it.categoryId]?.type == expected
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
        // The total is not compared with the balance: spending may have gone below it since.
        val walletTypes = data.wallets.associate { it.id to it.type }
        check(
            data.savingsBuckets.all { bucket ->
                val type = walletTypes[bucket.walletId]
                type != null && Earmark.mayHold(type) && bucket.amount in money &&
                    bucket.name == BucketRules.normalize(bucket.name) &&
                    BucketRules.nameError(bucket.name) == null
            },
            "an invalid savings bucket",
        )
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

    private inline fun <reified E : Enum<E>> JSONObject.enum(key: String): E {
        val name = opt(key) as? String
        return enumValues<E>().find { it.name == name }
            ?: throw JSONException("Invalid value for $key")
    }
}
