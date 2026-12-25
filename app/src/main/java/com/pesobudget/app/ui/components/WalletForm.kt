package com.pesobudget.app.ui.components

import android.os.Parcelable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.pesobudget.app.data.entity.WalletEntity
import com.pesobudget.app.data.repository.WalletInput
import com.pesobudget.app.domain.model.WalletType
import com.pesobudget.app.domain.money.Money
import com.pesobudget.app.domain.money.MoneyExpression
import com.pesobudget.app.domain.usecase.NameRules
import kotlinx.parcelize.Parcelize
import kotlin.math.abs

/** Editable text state of a wallet, shared by onboarding and the wallet editor. */
@Parcelize
data class WalletForm(
    val name: String = "",
    val type: WalletType = WalletType.CASH,
    val balance: String = "",
    /** The initial balance is negative, for example money owed on a credit card. */
    val owes: Boolean = false,
    val color: Long = IconCatalog.colors.first(),
    val icon: String = IconCatalog.defaultIcon(WalletType.CASH),
) : Parcelable {

    /**
     * The form with another wallet type. The icon follows the type unless the user picked a
     * different one. A new debt wallet starts as money owed; a saved wallet keeps its sign.
     */
    fun withType(newType: WalletType, isNew: Boolean): WalletForm {
        if (newType == type) return this
        val followsType = icon == IconCatalog.defaultIcon(type)
        return copy(
            type = newType,
            icon = if (followsType) IconCatalog.defaultIcon(newType) else icon,
            owes = when {
                !isNew -> owes
                newType == WalletType.DEBT -> true
                type == WalletType.DEBT -> false
                else -> owes
            },
        )
    }

    /** Null when the balance text is not a number. A blank balance means zero. */
    fun toInput(): WalletInput? {
        val amount = if (balance.isBlank()) 0L else MoneyExpression.centavos(balance) ?: return null
        // The sign comes from the "I owe" switch, so the typed amount is a size, never negative.
        if (amount < 0) return null
        return WalletInput(name, type, if (owes) -amount else amount, color, icon)
    }

    companion object {
        fun from(wallet: WalletEntity) = WalletForm(
            name = wallet.name,
            type = wallet.type,
            balance = Money.toPlain(abs(wallet.initialBalance)),
            owes = wallet.initialBalance < 0,
            color = wallet.color,
            icon = wallet.icon,
        )
    }
}

@Composable
fun WalletFormFields(
    form: WalletForm,
    onChange: (WalletForm) -> Unit,
    modifier: Modifier = Modifier,
    balanceEnabled: Boolean = true,
    /** Whether the wallet has not been saved yet. */
    isNew: Boolean = true,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(
            value = form.name,
            onValueChange = { onChange(form.copy(name = it.take(NameRules.MAX_LENGTH))) },
            label = { Text("Wallet name") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Words,
                imeAction = ImeAction.Next,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        DropdownField(
            label = "Type",
            selected = form.type,
            options = WalletType.entries,
            optionText = { it.label() },
            onSelect = { type -> onChange(form.withType(type, isNew)) },
        )
        if (form.type == WalletType.SAVINGS) {
            Text("Savings are left out of your available balance but count toward net worth.")
        }
        if (form.type == WalletType.DEBT) {
            Text(
                "Money you owe. It is left out of your available balance and lowers your net " +
                    "worth. Record a repayment as a transfer into this wallet.",
            )
        }
        MoneyField(
            value = form.balance,
            onValueChange = { onChange(form.copy(balance = it)) },
            label = "Initial balance",
            rule = MoneyRule.NOT_NEGATIVE,
            enabled = balanceEnabled,
            supportingText = if (balanceEnabled) {
                "What the wallet held before your first transaction here"
            } else {
                "Unarchive this wallet to change its balance"
            },
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .toggleable(form.owes, enabled = balanceEnabled, role = Role.Checkbox) {
                    onChange(form.copy(owes = it))
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Checkbox(checked = form.owes, onCheckedChange = null, enabled = balanceEnabled)
            Text("The initial balance is negative (money owed)", Modifier.padding(start = 12.dp))
        }
        SectionHeader("Color")
        ColorPicker(form.color, { onChange(form.copy(color = it)) })
        SectionHeader("Icon")
        IconPicker(form.icon, { onChange(form.copy(icon = it)) })
    }
}
