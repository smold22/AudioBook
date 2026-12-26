package com.yourapp.audiobook.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import com.yourapp.audiobook.source.api.AudiobookSource
import com.yourapp.audiobook.ui.normalizeSourceSelection

/**
 * Поле с выпадающим списком источников и чекбоксами. Используется на всех
 * экранах поиска, чтобы выбор источников выглядел и работал одинаково.
 *
 * [selected] == null означает «все источники», иначе — явно выбранные id.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SourceFilterField(
    sources: List<AudiobookSource>,
    selected: Set<String>?,
    onSelectionChange: (Set<String>?) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "Источники поиска",
) {
    val allIds = remember(sources) { sources.mapTo(linkedSetOf()) { it.id } }
    var expanded by remember { mutableStateOf(false) }

    val selectedCount = selected?.size ?: sources.size
    val allSelected = selected == null || selected.containsAll(allIds)
    val summary = when {
        allSelected -> "Все источники (${sources.size})"
        selectedCount == 0 -> "Источники не выбраны"
        selectedCount == 1 ->
            sources.firstOrNull { it.id in (selected ?: emptySet()) }?.name ?: "1 источник"
        else -> "Выбрано источников: $selectedCount из ${sources.size}"
    }

    fun apply(ids: Set<String>) {
        onSelectionChange(normalizeSourceSelection(ids, allIds))
    }

    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = it },
        modifier = modifier,
    ) {
        OutlinedTextField(
            value = summary,
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth(),
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false },
        ) {
            DropdownMenuItem(
                text = { Text("Все источники") },
                leadingIcon = {
                    Checkbox(
                        checked = allSelected,
                        onCheckedChange = null,
                    )
                },
                onClick = { apply(if (allSelected) emptySet() else allIds) },
            )
            sources.forEach { source ->
                val checked = allSelected || source.id in (selected ?: emptySet())
                DropdownMenuItem(
                    text = {
                        Column {
                            Text(source.name)
                            Text(
                                source.displayBaseUrl,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    leadingIcon = {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = null,
                        )
                    },
                    onClick = {
                        val current = selected ?: allIds
                        apply(if (source.id in current) current - source.id else current + source.id)
                    },
                )
            }
        }
    }
}
