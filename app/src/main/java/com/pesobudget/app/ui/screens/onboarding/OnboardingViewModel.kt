package com.pesobudget.app.ui.screens.onboarding

import android.os.Parcelable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pesobudget.app.data.repository.CategoryInput
import com.pesobudget.app.data.repository.PreferencesRepository
import com.pesobudget.app.data.repository.SetupRepository
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.Outcome
import com.pesobudget.app.domain.model.SuggestedCategories
import com.pesobudget.app.domain.model.SuggestedCategory
import com.pesobudget.app.domain.usecase.NameRules
import com.pesobudget.app.ui.components.WalletForm
import kotlinx.coroutines.launch
import kotlinx.parcelize.Parcelize

enum class OnboardingStep { WELCOME, WALLET, CATEGORIES }

@Parcelize
data class CustomCategory(val name: String, val type: CategoryType) : Parcelable

@Parcelize
data class OnboardingUiState(
    val step: OnboardingStep = OnboardingStep.WELCOME,
    val wallet: WalletForm = WalletForm(),
    /** Names of the suggestions the user has tapped. Nothing is preselected. */
    val selected: List<String> = emptyList(),
    val custom: List<CustomCategory> = emptyList(),
    val customName: String = "",
    val customType: CategoryType = CategoryType.EXPENSE,
    val error: String? = null,
    val saving: Boolean = false,
    val finished: Boolean = false,
) : Parcelable

class OnboardingViewModel(
    private val handle: SavedStateHandle,
    private val setup: SetupRepository,
    private val preferences: PreferencesRepository,
) : ViewModel() {

    val state = handle.getStateFlow(KEY, OnboardingUiState())

    private fun update(change: (OnboardingUiState) -> OnboardingUiState) {
        handle[KEY] = change(state.value)
    }

    fun start() = update { it.copy(step = OnboardingStep.WALLET) }

    fun back() = update {
        val previous = OnboardingStep.entries[(it.step.ordinal - 1).coerceAtLeast(0)]
        it.copy(step = previous, error = null)
    }

    fun setWallet(form: WalletForm) = update { it.copy(wallet = form, error = null) }

    fun confirmWallet() = update {
        when {
            NameRules.normalize(it.wallet.name).isEmpty() -> it.copy(error = "Enter a wallet name.")
            it.wallet.toInput() == null -> it.copy(error = "Enter a valid balance.")
            else -> it.copy(step = OnboardingStep.CATEGORIES, error = null)
        }
    }

    fun toggle(suggestion: SuggestedCategory) = update {
        val key = suggestion.key()
        it.copy(selected = if (key in it.selected) it.selected - key else it.selected + key)
    }

    fun setCustomName(name: String) = update {
        it.copy(customName = name.take(NameRules.MAX_LENGTH), error = null)
    }

    fun setCustomType(type: CategoryType) = update { it.copy(customType = type) }

    fun addCustom() = update { current ->
        val name = NameRules.normalize(current.customName)
        val type = current.customType
        val taken = current.custom.any { it.type == type && it.name.equals(name, true) } ||
            SuggestedCategories.all.any {
                it.type == type && it.name.equals(name, true) && it.key() in current.selected
            }
        when {
            name.isEmpty() -> current.copy(error = "Enter a category name.")
            taken -> current.copy(error = "“$name” is already in your list.")
            else -> current.copy(
                custom = current.custom + CustomCategory(name, type),
                customName = "",
                error = null,
            )
        }
    }

    fun removeCustom(category: CustomCategory) = update { it.copy(custom = it.custom - category) }

    /** The only point at which onboarding writes anything. */
    fun finish() {
        val current = state.value
        val wallet = current.wallet.toInput() ?: return
        if (current.saving) return
        update { it.copy(saving = true, error = null) }
        viewModelScope.launch {
            val suggested = SuggestedCategories.all
                .filter { it.key() in current.selected }
                .map { CategoryInput(it.name, it.type, it.icon, it.color) }
            val custom = current.custom.map {
                CategoryInput(it.name, it.type, "category", CUSTOM_COLOR)
            }
            when (val result = setup.create(wallet, suggested + custom)) {
                is Outcome.Success -> complete()
                is Outcome.Failure -> update {
                    it.copy(saving = false, error = result.error.message)
                }
            }
        }
    }

    fun skip() {
        viewModelScope.launch { complete() }
    }

    private suspend fun complete() {
        update { it.copy(saving = false, finished = true) }
        preferences.setOnboardingDone(true)
    }

    private companion object {
        const val KEY = "onboarding"
        const val CUSTOM_COLOR = 0xFF90A4AE
    }
}

fun SuggestedCategory.key(): String = "${type.name}:$name"
