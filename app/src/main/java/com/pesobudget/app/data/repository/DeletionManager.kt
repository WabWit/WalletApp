package com.pesobudget.app.data.repository

import com.pesobudget.app.domain.model.Outcome
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch

/** Hands deletions to whichever screen is visible so it can offer to undo them. */
class DeletionManager(
    private val repository: TransactionRepository,
    private val scope: CoroutineScope,
) {
    private val channel = Channel<DeletedTransaction>(Channel.UNLIMITED)
    val deletions: Flow<DeletedTransaction> = channel.receiveAsFlow()

    suspend fun delete(id: Long): Outcome<Unit> = when (val result = repository.delete(id)) {
        is Outcome.Success -> {
            channel.send(result.value)
            Outcome.Success(Unit)
        }
        is Outcome.Failure -> result
    }

    suspend fun undo(deleted: DeletedTransaction): Outcome<Unit> = repository.restore(deleted)

    /** Called once the chance to undo has passed. */
    fun confirm(deleted: DeletedTransaction) {
        scope.launch { repository.purgeFiles(deleted) }
    }
}
