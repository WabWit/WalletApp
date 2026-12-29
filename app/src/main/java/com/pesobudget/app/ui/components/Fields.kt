package com.pesobudget.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import com.pesobudget.app.domain.money.Money
import com.pesobudget.app.domain.money.MoneyExpression
import com.pesobudget.app.domain.money.MoneyExpressionResult
import com.pesobudget.app.ui.theme.tabularFigures

/** The signs a [MoneyField] accepts. */
enum class MoneyRule { ANY, NOT_NEGATIVE, POSITIVE }

/**
 * Peso input with a numeric keypad. Holds the text as typed, which may be quick arithmetic such
 * as `1000+250` or `(2+3)*4`; callers read it with [MoneyExpression.centavos]. A row of
 * operator buttons shows while the field has focus, a chip previews what an expression comes to,
 * and when focus leaves the field its text becomes the evaluated amount.
 *
 * It emits the field followed by those helpers, so call it inside a column. [modifier] applies
 * to the text field itself. [rule] says which signs are acceptable. With [showQuickAmounts],
 * a row of fixed amounts follows the operators; tapping one replaces the whole text, unless the
 * text ends in an operator, when it is the number that comes next.
 */
@Composable
fun MoneyField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    error: String? = null,
    enabled: Boolean = true,
    textStyle: TextStyle = LocalTextStyle.current,
    supportingText: String? = null,
    rule: MoneyRule = MoneyRule.ANY,
    showQuickAmounts: Boolean = false,
) {
    // The cursor lives here so an operator button can insert at it; the caller holds only text.
    var typed by remember { mutableStateOf(TextFieldValue(value)) }
    val shown = if (typed.text == value) typed else TextFieldValue(value, TextRange(value.length))
    var focused by remember { mutableStateOf(false) }

    val result = remember(value) { MoneyExpression.evaluate(value) }
    val evaluated = (result as? MoneyExpressionResult.Valid)?.centavos
    // What the text would be as a plain number; an expression is anything that differs.
    val isExpression = evaluated != null && Money.parse(value) != evaluated
    val ownError = when {
        result is MoneyExpressionResult.Invalid ->
            if (result.reason == MoneyExpression.TOO_LARGE) result.reason else MoneyExpression.INVALID
        // A lone "0" is only the start of "0.5", so wait for focus to leave before objecting.
        rule == MoneyRule.POSITIVE && evaluated != null && evaluated <= 0 &&
            (!focused || isExpression) -> "Amount must be greater than zero"
        rule == MoneyRule.NOT_NEGATIVE && evaluated != null && evaluated < 0 ->
            "Amount can't be negative"
        else -> null
    }
    val message = ownError ?: error ?: supportingText

    fun change(next: TextFieldValue) {
        val clean = MoneyExpression.sanitizeInput(next.text)
        fun kept(upTo: Int) = MoneyExpression.sanitizeInput(next.text.take(upTo)).length.coerceAtMost(clean.length)
        typed = TextFieldValue(clean, TextRange(kept(next.selection.start), kept(next.selection.end)))
        onValueChange(clean)
    }

    fun insert(symbol: String) {
        val selection = shown.selection
        change(
            TextFieldValue(
                shown.text.replaceRange(selection.min, selection.max, symbol),
                TextRange(selection.min + symbol.length),
            ),
        )
    }

    OutlinedTextField(
        value = shown,
        onValueChange = { change(it) },
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { state ->
                if (focused && !state.isFocused) {
                    MoneyExpression.centavos(value)?.let { centavos ->
                        val plain = Money.toPlain(centavos)
                        if (plain != value) {
                            typed = TextFieldValue(plain, TextRange(plain.length))
                            onValueChange(plain)
                        }
                    }
                }
                focused = state.isFocused
            },
        enabled = enabled,
        label = { Text(label) },
        prefix = { Text("₱", style = textStyle) },
        textStyle = textStyle.tabularFigures(),
        singleLine = true,
        isError = ownError != null || error != null,
        supportingText = message?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Decimal,
            imeAction = ImeAction.Next,
        ),
    )
    if (enabled && focused) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((symbol, name, inserted) in OPERATORS) {
                // Grows with large text instead of cutting the symbol off.
                FilledTonalButton(
                    onClick = { insert(inserted) },
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .semantics { contentDescription = name },
                    contentPadding = PaddingValues(horizontal = 8.dp),
                ) { Text(symbol, style = MaterialTheme.typography.titleMedium) }
            }
        }
    }
    if (enabled && focused && showQuickAmounts) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (pesos in QUICK_AMOUNTS) {
                FilledTonalButton(
                    onClick = {
                        // The number replaces what is there, as if it had been typed alone, so
                        // no expression and no preview. Straight after an operator it is the
                        // next number of that expression instead: 250+ then ₱100 is 250+100.
                        val text = pesos.toString()
                        val next = if (shown.text.lastOrNull()?.let { it in OPERATOR_ENDINGS } == true) {
                            shown.text + text
                        } else {
                            text
                        }
                        change(TextFieldValue(next, TextRange(next.length)))
                    },
                    modifier = Modifier
                        .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                        .testTag("quick_amount_$pesos"),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                ) {
                    Text(
                        Money.formatVisible(pesos * 100L).removeSuffix(".00"),
                        style = MaterialTheme.typography.titleMedium.tabularFigures(),
                    )
                }
            }
        }
    }
    if (enabled && isExpression && evaluated != null) {
        Surface(
            shape = RoundedCornerShape(8.dp),
            color = MaterialTheme.colorScheme.secondaryContainer,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        ) {
            Text(
                "= ${Money.formatVisible(evaluated)}",
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                style = MaterialTheme.typography.labelLarge.tabularFigures(),
                color = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
    }
}

/** The whole-peso amounts of the quick buttons: ₱50, ₱100, ₱500 and ₱1,000. */
private val QUICK_AMOUNTS = listOf(50, 100, 500, 1000)

/** What an expression can end with while it is waiting for its next number. */
private const val OPERATOR_ENDINGS = "+-*/("

/** What each operator button shows, how a screen reader names it, and what it types. */
private val OPERATORS = listOf(
    Triple("+", "Plus", "+"),
    Triple("−", "Minus", "-"),
    Triple("×", "Times", "*"),
    Triple("÷", "Divided by", "/"),
    Triple("(", "Open parenthesis", "("),
    Triple(")", "Close parenthesis", ")"),
)

@Composable
fun <T> DropdownField(
    label: String,
    selected: T?,
    options: List<T>,
    optionText: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    error: String? = null,
    placeholder: String = "Choose",
    leadingIcon: (@Composable (T) -> Unit)? = null,
    /** Replaces [optionText] where part of an option needs its own styling. */
    optionStyled: ((T) -> AnnotatedString)? = null,
) {
    var expanded by remember { mutableStateOf(false) }
    val display: (T) -> AnnotatedString = optionStyled ?: { AnnotatedString(optionText(it)) }
    val shown = selected?.let(display)
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it },
        modifier = modifier,
    ) {
        OutlinedTextField(
            value = shown?.text.orEmpty(),
            onValueChange = {},
            readOnly = true,
            visualTransformation = VisualTransformation { text ->
                TransformedText(shown?.takeIf { it.text == text.text } ?: text, OffsetMapping.Identity)
            },
            label = { Text(label) },
            placeholder = { Text(placeholder) },
            leadingIcon = if (selected != null && leadingIcon != null) {
                { leadingIcon(selected) }
            } else {
                null
            },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
            isError = error != null,
            supportingText = error?.let { { Text(it) } },
            modifier = Modifier
                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            if (options.isEmpty()) {
                DropdownMenuItem(text = { Text("Nothing to choose yet") }, onClick = {}, enabled = false)
            }
            for (option in options) {
                DropdownMenuItem(
                    text = { Text(display(option)) },
                    leadingIcon = leadingIcon?.let { { it(option) } },
                    onClick = {
                        onSelect(option)
                        expanded = false
                    },
                )
            }
        }
    }
}
