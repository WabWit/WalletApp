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

    data class EarmarkTooHigh(val ceiling: Long) : AppError {
        override val message: String
            get() = "You can earmark at most ${Money.format(ceiling)} of this wallet."
    }

    data object WalletHasBuckets : AppError {
        override val message: String get() = "Clear this wallet's savings buckets first."
    }

    data class DuplicateBudget(val existingId: Long) : AppError {
        override val message: String get() = "This category already has a budget."
    }

    data object CategoryInUse : AppError {
        override val message: String
            get() = "This category has transactions, so it cannot be deleted. Archive it instead."
    }

    data class Invalid(override val message: String) : AppError
}

sealed interface Outcome<out T> {
    data class Success<T>(val value: T) : Outcome<T>
    data class Failure(val error: AppError) : Outcome<Nothing>
}
