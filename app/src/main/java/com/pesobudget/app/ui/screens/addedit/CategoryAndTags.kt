package com.pesobudget.app.ui.screens.addedit

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.pesobudget.app.data.entity.CategoryWithTags
import com.pesobudget.app.domain.usecase.Recency
import com.pesobudget.app.ui.components.DropdownField
import com.pesobudget.app.ui.components.IconBadge
import com.pesobudget.app.ui.components.IconCatalog

/** A category picker followed by that category's own tags. */
@Composable
fun CategoryAndTags(
    choices: List<CategoryWithTags>,
    categoryId: Long?,
    tagIds: List<Long>,
    error: String?,
    onCategory: (Long) -> Unit,
    onTags: (List<Long>) -> Unit,
    onCreateCategory: () -> Unit,
    tag: String = "category",
) {
    if (choices.isEmpty()) {
        Text(
            error ?: "There are no categories for this type yet.",
            color = if (error != null) {
                MaterialTheme.colorScheme.error
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
        OutlinedButton(onClick = onCreateCategory, modifier = Modifier.heightIn(min = 48.dp)) {
            Text("Create a category")
        }
        return
    }
    val selected = choices.find { it.category.id == categoryId }
    DropdownField(
        label = "Category",
        selected = selected,
        options = choices,
        optionText = { it.category.name },
        onSelect = { onCategory(it.category.id) },
        error = error,
        leadingIcon = {
            IconBadge(IconCatalog.icon(it.category.icon), it.category.color, size = 28.dp)
        },
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag),
    )
    val tags = Recency.order(selected?.tags.orEmpty(), { it.lastUsedAt }, { it.name })
    if (tags.isNotEmpty()) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (tag in tags) {
                val isOn = tag.id in tagIds
                FilterChip(
                    selected = isOn,
                    onClick = { onTags(if (isOn) tagIds - tag.id else tagIds + tag.id) },
                    label = { Text(tag.name) },
                    leadingIcon = if (isOn) {
                        { Icon(Icons.Outlined.Check, contentDescription = null) }
                    } else {
                        null
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }
    }
}
