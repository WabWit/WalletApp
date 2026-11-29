package com.pesobudget.app.ui.components

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import com.pesobudget.app.domain.money.Money
import com.pesobudget.app.ui.theme.tabularFigures

/** Peso input with a numeric keypad. Holds plain text such as `1234.50`. */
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
) {
    val message = error ?: supportingText
    OutlinedTextField(
        value = value,
        onValueChange = { onValueChange(Money.sanitizeInput(it)) },
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        label = { Text(label) },
        prefix = { Text("₱", style = textStyle) },
        textStyle = textStyle.tabularFigures(),
        singleLine = true,
        isError = error != null,
        supportingText = message?.let { { Text(it) } },
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Decimal,
            imeAction = ImeAction.Next,
        ),
    )
}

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
