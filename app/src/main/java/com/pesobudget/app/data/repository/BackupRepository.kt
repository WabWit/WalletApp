package com.pesobudget.app.data.repository

import androidx.room.withTransaction
import com.pesobudget.app.data.dao.BackupDao
import com.pesobudget.app.data.database.AppDatabase
import com.pesobudget.app.data.entity.CustomTotalTypeCrossRef
import com.pesobudget.app.data.entity.CustomTotalWalletCrossRef
import com.pesobudget.app.data.entity.PresetSplitTagCrossRef
import com.pesobudget.app.domain.model.AppError
import com.pesobudget.app.domain.model.Outcome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipException
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class BackupSummary(
    val createdAt: Long,
    val wallets: Int,
    val categories: Int,
    val transactions: Int,
    val budgets: Int,
    val receipts: Int,
    /** Receipts that are recorded but whose image file is not there. */
    val missingReceipts: Int,
)

/** A backup that was read and validated and is waiting for confirmation. */
class PreparedRestore internal constructor(
    internal val staging: File,
    internal val data: BackupData,
    val summary: BackupSummary,
)

/**
 * A backup is a zip archive holding `backup.json` with all tables and the receipt images
 * under `receipts/`.
 */
class BackupRepository(
    private val db: AppDatabase,
    private val store: AttachmentStore,
    private val time: TimeSource,
    /** Scratch space where an archive is unpacked before it is restored. */
    private val workDir: File,
) {

    suspend fun write(output: OutputStream): BackupSummary = withContext(Dispatchers.IO) {
        val data = db.withTransaction { readAll() }
        val createdAt = time.nowMillis()
        val paths = data.attachments.map { it.localPath }.distinct()
        var missing = 0
        ZipOutputStream(output.buffered()).use { zip ->
            zip.putNextEntry(ZipEntry(BackupFormat.JSON_ENTRY))
            zip.write(BackupFormat.encode(data, createdAt).toByteArray(Charsets.UTF_8))
            zip.closeEntry()
            for (path in paths) {
                val file = store.file(path)
                if (!file.isFile) {
                    missing++
                    continue
                }
                zip.putNextEntry(ZipEntry(path))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
            }
        }
        summary(data, createdAt, paths.size - missing, missing)
    }

    /** Unpacks and checks an archive. Nothing on the device changes yet. */
    suspend fun prepare(input: InputStream): Outcome<PreparedRestore> =
        withContext(Dispatchers.IO) {
            val staging = File(workDir, "restore-${UUID.randomUUID()}")
            try {
                staging.mkdirs()
                val (data, createdAt) = BackupFormat.decode(unpack(input, staging))
                val paths = data.attachments.map { it.localPath }.distinct()
                val present = paths.count { File(staging, it).isFile }
                val summary = summary(data, createdAt, present, paths.size - present)
                Outcome.Success(PreparedRestore(staging, data, summary))
            } catch (e: BackupException) {
                staging.deleteRecursively()
                failure(e.message.orEmpty())
            } catch (_: ZipException) {
                staging.deleteRecursively()
                failure("The backup archive is damaged.")
            } catch (e: IOException) {
                staging.deleteRecursively()
                failure("The backup could not be read: ${e.message}")
            }
        }

    /**
     * Replaces all data with the prepared backup. The database changes in one transaction,
     * and existing receipt files are only touched after it has committed.
     */
    suspend fun restore(prepared: PreparedRestore): Outcome<Unit> =
        withContext(NonCancellable + Dispatchers.IO) {
            val referenced = prepared.data.attachments.map { it.localPath }.toSet()
            val added = mutableListOf<File>()
            val changed = mutableListOf<Pair<File, File>>()
            var committed = false
            try {
                for (path in referenced) {
                    val source = File(prepared.staging, path)
                    if (!source.isFile) continue
                    val target = store.file(path)
                    if (!target.exists()) {
                        target.parentFile?.mkdirs()
                        added += target
                        source.copyTo(target)
                    } else if (!source.readBytes().contentEquals(target.readBytes())) {
                        changed += source to target
                    }
                }
                db.withTransaction { replaceAll(prepared.data) }
                committed = true
                for ((source, target) in changed) source.copyTo(target, overwrite = true)
                val unused = store.receiptsDir.listFiles().orEmpty()
                    .filter { it.isFile }
                    .map { "${AttachmentStore.RECEIPTS}/${it.name}" }
                    .filter { it !in referenced }
                store.delete(unused)
                // Thumbnails are not part of the archive.
                for (path in referenced.filter { store.file(it).isFile }) {
                    runCatching { store.createThumbnail(path) }
                }
                Outcome.Success(Unit)
            } catch (e: Exception) {
                if (committed) {
                    failure("Data was restored, but some receipt images failed: ${e.message}")
                } else {
                    added.forEach { it.delete() }
                    failure("Nothing was changed. The restore failed: ${e.message}")
                }
            } finally {
                discard(prepared)
            }
        }

    fun discard(prepared: PreparedRestore) {
        prepared.staging.deleteRecursively()
    }

    /** Extracts receipts into [staging] and returns the JSON document. */
    private fun unpack(input: InputStream, staging: File): String {
        var json: String? = null
        ZipInputStream(input.buffered()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.isDirectory) continue
                when {
                    entry.name == BackupFormat.JSON_ENTRY -> {
                        val bytes = zip.readAtMost(MAX_JSON_BYTES)
                            ?: throw BackupException("The backup data is too large.")
                        json = bytes.toString(Charsets.UTF_8)
                    }
                    // The pattern allows no folders, so entries cannot escape the staging area.
                    BackupFormat.RECEIPT_PATH.matches(entry.name) -> {
                        val target = File(staging, entry.name)
                        target.parentFile?.mkdirs()
                        target.outputStream().use { zip.copyTo(it) }
                    }
                    else -> throw BackupException("This is not a PesoBudget backup.")
                }
            }
        }
        return json ?: throw BackupException("This is not a PesoBudget backup.")
    }

    private suspend fun readAll(): BackupData {
        val dao = db.backupDao()
        return BackupData(
            wallets = dao.wallets(),
            categories = dao.categories(),
            tags = dao.tags(),
            transactions = dao.transactions(),
            splits = dao.splits(),
            splitTags = dao.splitTags(),
            attachments = dao.attachments(),
            budgets = dao.budgets(),
            customTotals = dao.customTotalTypes().groupBy({ it.totalId }, { it.walletType })
                .let { types ->
                    val wallets = dao.customTotalWallets().groupBy({ it.totalId }, { it.walletId })
                    dao.customTotals().map {
                        CustomTotalBackup(
                            total = it,
                            types = types[it.id].orEmpty(),
                            walletIds = wallets[it.id].orEmpty(),
                        )
                    }
                },
            presets = readPresets(dao),
        )
    }

    private suspend fun readPresets(dao: BackupDao): List<PresetBackup> {
        val tagsBySplit = dao.presetSplitTags().groupBy({ it.presetSplitId }, { it.tagId })
        val splitsByPreset = dao.presetSplits().groupBy { it.presetId }
        return dao.presets().map { preset ->
            PresetBackup(
                preset = preset,
                splits = splitsByPreset[preset.id].orEmpty().map {
                    PresetSplitBackup(it, tagsBySplit[it.id].orEmpty())
                },
            )
        }
    }

    private suspend fun replaceAll(data: BackupData) {
        val dao = db.backupDao()
        dao.deletePresets()
        dao.deleteCustomTotals()
        dao.deleteTransactions()
        dao.deleteBudgets()
        dao.deleteCategories()
        dao.deleteWallets()
        dao.insertWallets(data.wallets)
        dao.insertCategories(data.categories)
        dao.insertTags(data.tags)
        dao.insertTransactions(data.transactions)
        dao.insertSplits(data.splits)
        dao.insertSplitTags(data.splitTags)
        dao.insertAttachments(data.attachments)
        dao.insertBudgets(data.budgets)
        dao.insertCustomTotals(data.customTotals.map { it.total })
        dao.insertCustomTotalTypes(
            data.customTotals.flatMap { c -> c.types.map { CustomTotalTypeCrossRef(c.total.id, it) } },
        )
        dao.insertCustomTotalWallets(
            data.customTotals.flatMap { c -> c.walletIds.map { CustomTotalWalletCrossRef(c.total.id, it) } },
        )
        dao.insertPresets(data.presets.map { it.preset })
        dao.insertPresetSplits(data.presets.flatMap { p -> p.splits.map { it.split } })
        dao.insertPresetSplitTags(
            data.presets.flatMap { p ->
                p.splits.flatMap { s -> s.tagIds.map { PresetSplitTagCrossRef(s.split.id, it) } }
            },
        )
    }

    private fun summary(data: BackupData, createdAt: Long, receipts: Int, missing: Int) =
        BackupSummary(
            createdAt = createdAt,
            wallets = data.wallets.size,
            categories = data.categories.size,
            transactions = data.transactions.size,
            budgets = data.budgets.size,
            receipts = receipts,
            missingReceipts = missing,
        )

    private fun failure(message: String) = Outcome.Failure(AppError.Invalid(message))

    private companion object {
        const val MAX_JSON_BYTES = 200 * 1024 * 1024
    }
}
