package com.pesobudget.app.domain.model

import com.pesobudget.app.domain.money.Money
import com.pesobudget.app.domain.usecase.ValidationError

/** Why a change was refused. Nothing is written when one of these is returned. */
sealed interface AppError {
    val message: String

    data class Validation(val errors: List<ValidationError>) : AppError {
        override val message: String get() = "Check the highlighted fields."
    }

    data class ArchivedWallet(val walletName: String) : AppError {
        override val message: String
            get() = "“$walletName” is archived. Unarchive it before changing its balance."
    }

    data class BalanceNotZero(val balance: Long) : AppError {
        override val message: String
            get() = "Only an empty wallet can be archived. Balance: ${Money.format(balance)}."
    }

    data class DuplicateBudget(val existingId: Long) : AppError {
        override val message: String get() = "This category already has a budget."
    }

    data object CategoryInUse : AppError {
        override val message: String
            get() = "This category has transactions, so it cannot be deleted. Archive it instead."
    }

    /** A wallet or category cannot be deleted while a preset uses it. */
    data class UsedByPreset(val presetName: String) : AppError {
        override val message: String get() = "Used by preset '$presetName'"
    }

    data class Invalid(override val message: String) : AppError
}

sealed interface Outcome<out T> {
    data class Success<T>(val value: T) : Outcome<T>
    data class Failure(val error: AppError) : Outcome<Nothing>
}
