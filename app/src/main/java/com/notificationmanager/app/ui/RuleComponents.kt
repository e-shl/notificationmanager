package com.notificationmanager.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.notificationmanager.app.R
import com.notificationmanager.app.model.CombineMode
import com.notificationmanager.app.model.RuleAction

@Composable
fun BackupOverflowMenu(
    onExportFile: () -> Unit,
    onImportFile: () -> Unit,
    onCopyClipboard: () -> Unit,
    onPasteClipboard: () -> Unit
) {
    var expanded by remember { mutableStateOf(false) }

    Box {
        FilledTonalIconButton(
            onClick = { expanded = true },
            modifier = Modifier.size(34.dp)
        ) {
            Icon(
                imageVector = Icons.Default.MoreVert,
                contentDescription = stringResource(R.string.backup_menu_desc),
                modifier = Modifier.size(18.dp)
            )
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.backup_export_file)) },
                leadingIcon = { Icon(Icons.Default.UploadFile, contentDescription = null) },
                onClick = {
                    expanded = false
                    onExportFile()
                }
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.backup_import_file)) },
                leadingIcon = { Icon(Icons.Default.FileOpen, contentDescription = null) },
                onClick = {
                    expanded = false
                    onImportFile()
                }
            )
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text(stringResource(R.string.backup_copy_clipboard)) },
                leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null) },
                onClick = {
                    expanded = false
                    onCopyClipboard()
                }
            )
            DropdownMenuItem(
                text = { Text(stringResource(R.string.backup_paste_clipboard)) },
                leadingIcon = { Icon(Icons.Default.ContentPaste, contentDescription = null) },
                onClick = {
                    expanded = false
                    onPasteClipboard()
                }
            )
        }
    }
}

@Composable
fun RuleFieldsSection(
    useSingleField: Boolean,
    onUseSingleFieldChange: (Boolean) -> Unit,
    blackRegex: String,
    onBlackRegexChange: (String) -> Unit,
    titleRegex: String,
    onTitleRegexChange: (String) -> Unit,
    textRegex: String,
    onTextRegexChange: (String) -> Unit,
    combineMode: CombineMode,
    onCombineModeChange: (CombineMode) -> Unit,
    action: RuleAction,
    onActionChange: (RuleAction) -> Unit,
    snoozeDurationText: String
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = stringResource(R.string.single_field_toggle),
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.weight(1f)
            )
            Switch(
                checked = useSingleField,
                onCheckedChange = onUseSingleFieldChange
            )
        }

        if (useSingleField) {
            OutlinedTextField(
                value = blackRegex,
                onValueChange = onBlackRegexChange,
                label = { Text(stringResource(R.string.label_blacklist), style = MaterialTheme.typography.labelSmall) },
                placeholder = {
                    Text(stringResource(R.string.hint_blacklist), style = MaterialTheme.typography.bodySmall)
                },
                modifier = Modifier.fillMaxWidth(),
                textStyle = MaterialTheme.typography.bodySmall
            )
        } else {
            OutlinedTextField(
                value = titleRegex,
                onValueChange = onTitleRegexChange,
                label = { Text(stringResource(R.string.label_title_regex), style = MaterialTheme.typography.labelSmall) },
                placeholder = {
                    Text(stringResource(R.string.hint_title_regex), style = MaterialTheme.typography.bodySmall)
                },
                modifier = Modifier.fillMaxWidth(),
                textStyle = MaterialTheme.typography.bodySmall
            )

            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                FilterChip(
                    selected = combineMode == CombineMode.AND,
                    onClick = { onCombineModeChange(CombineMode.AND) },
                    label = { Text(stringResource(R.string.combine_and), style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.fillMaxWidth()
                )
                FilterChip(
                    selected = combineMode == CombineMode.OR,
                    onClick = { onCombineModeChange(CombineMode.OR) },
                    label = { Text(stringResource(R.string.combine_or), style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            OutlinedTextField(
                value = textRegex,
                onValueChange = onTextRegexChange,
                label = { Text(stringResource(R.string.label_text_regex), style = MaterialTheme.typography.labelSmall) },
                placeholder = {
                    Text(stringResource(R.string.hint_text_regex), style = MaterialTheme.typography.bodySmall)
                },
                modifier = Modifier.fillMaxWidth(),
                textStyle = MaterialTheme.typography.bodySmall
            )
        }

        Text(
            text = stringResource(R.string.rule_action_label),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            FilterChip(
                selected = action == RuleAction.DISMISS,
                onClick = { onActionChange(RuleAction.DISMISS) },
                label = { Text(stringResource(R.string.rule_action_dismiss), style = MaterialTheme.typography.labelSmall) },
                modifier = Modifier.fillMaxWidth()
            )
            FilterChip(
                selected = action == RuleAction.SNOOZE_100Y,
                onClick = { onActionChange(RuleAction.SNOOZE_100Y) },
                label = {
                    Text(
                        stringResource(R.string.rule_action_snooze, snoozeDurationText),
                        style = MaterialTheme.typography.labelSmall
                    )
                },
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}