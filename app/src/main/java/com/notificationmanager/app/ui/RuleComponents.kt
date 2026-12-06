package com.notificationmanager.app.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import com.notificationmanager.app.R
import com.notificationmanager.app.model.CombineMode
import com.notificationmanager.app.model.RuleAction

fun insertRegexTokenAtCursor(current: TextFieldValue, token: String): TextFieldValue {
    val text = current.text
    val start = current.selection.start.coerceIn(0, text.length)
    val end = current.selection.end.coerceIn(0, text.length)
    val minPos = minOf(start, end)
    val maxPos = maxOf(start, end)
    val newText = text.substring(0, minPos) + token + text.substring(maxPos)
    val cursorOffset = if (token == "()") minPos + 1 else minPos + token.length
    return TextFieldValue(
        text = newText,
        selection = TextRange(cursorOffset)
    )
}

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
    blackRegex: TextFieldValue,
    onBlackRegexChange: (TextFieldValue) -> Unit,
    titleRegex: TextFieldValue,
    onTitleRegexChange: (TextFieldValue) -> Unit,
    textRegex: TextFieldValue,
    onTextRegexChange: (TextFieldValue) -> Unit,
    combineMode: CombineMode,
    onCombineModeChange: (CombineMode) -> Unit,
    action: RuleAction,
    onActionChange: (RuleAction) -> Unit,
    snoozeDurationText: String,
    channelRegex: String = "",
    onClearChannelRegex: (() -> Unit)? = null,
    keyRegex: String = "",
    onClearKeyRegex: (() -> Unit)? = null,
    categoryRegex: String = "",
    onClearCategoryRegex: (() -> Unit)? = null,
    onRegexInserterChanged: (((String) -> Unit)?) -> Unit = {}
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (channelRegex.isNotBlank()) {
            InputChip(
                selected = true,
                onClick = { onClearChannelRegex?.invoke() },
                label = {
                    Text(
                        text = stringResource(R.string.channel_filter_chip, channelRegex),
                        style = MaterialTheme.typography.labelSmall
                    )
                },
                trailingIcon = if (onClearChannelRegex != null) {
                    { Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(14.dp)) }
                } else null
            )
        }
        if (keyRegex.isNotBlank()) {
            InputChip(
                selected = true,
                onClick = { onClearKeyRegex?.invoke() },
                label = {
                    Text(
                        text = stringResource(R.string.key_filter_chip, keyRegex),
                        style = MaterialTheme.typography.labelSmall
                    )
                },
                trailingIcon = if (onClearKeyRegex != null) {
                    { Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(14.dp)) }
                } else null
            )
        }
        if (categoryRegex.isNotBlank()) {
            InputChip(
                selected = true,
                onClick = { onClearCategoryRegex?.invoke() },
                label = {
                    Text(
                        text = stringResource(R.string.category_filter_chip, categoryRegex),
                        style = MaterialTheme.typography.labelSmall
                    )
                },
                trailingIcon = if (onClearCategoryRegex != null) {
                    { Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(14.dp)) }
                } else null
            )
        }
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
            val latestBlack by rememberUpdatedState(blackRegex)
            val latestOnBlack by rememberUpdatedState(onBlackRegexChange)
            OutlinedTextField(
                value = blackRegex,
                onValueChange = onBlackRegexChange,
                label = { Text(stringResource(R.string.label_blacklist), style = MaterialTheme.typography.labelSmall) },
                placeholder = {
                    Text(stringResource(R.string.hint_blacklist), style = MaterialTheme.typography.bodySmall)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { state ->
                        if (state.isFocused) {
                            onRegexInserterChanged { tok ->
                                latestOnBlack(insertRegexTokenAtCursor(latestBlack, tok))
                            }
                        }
                    },
                textStyle = MaterialTheme.typography.bodySmall
            )
        } else {
            val latestTitle by rememberUpdatedState(titleRegex)
            val latestOnTitle by rememberUpdatedState(onTitleRegexChange)
            val latestText by rememberUpdatedState(textRegex)
            val latestOnText by rememberUpdatedState(onTextRegexChange)

            OutlinedTextField(
                value = titleRegex,
                onValueChange = onTitleRegexChange,
                label = { Text(stringResource(R.string.label_title_regex), style = MaterialTheme.typography.labelSmall) },
                placeholder = {
                    Text(stringResource(R.string.hint_title_regex), style = MaterialTheme.typography.bodySmall)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { state ->
                        if (state.isFocused) {
                            onRegexInserterChanged { tok ->
                                latestOnTitle(insertRegexTokenAtCursor(latestTitle, tok))
                            }
                        }
                    },
                textStyle = MaterialTheme.typography.bodySmall
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.combine_switch_title),
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = stringResource(
                            if (combineMode == CombineMode.AND) R.string.combine_and else R.string.combine_or
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = combineMode == CombineMode.AND,
                    onCheckedChange = { checked ->
                        onCombineModeChange(if (checked) CombineMode.AND else CombineMode.OR)
                    }
                )
            }

            OutlinedTextField(
                value = textRegex,
                onValueChange = onTextRegexChange,
                label = { Text(stringResource(R.string.label_text_regex), style = MaterialTheme.typography.labelSmall) },
                placeholder = {
                    Text(stringResource(R.string.hint_text_regex), style = MaterialTheme.typography.bodySmall)
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .onFocusChanged { state ->
                        if (state.isFocused) {
                            onRegexInserterChanged { tok ->
                                latestOnText(insertRegexTokenAtCursor(latestText, tok))
                            }
                        }
                    },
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
@Composable
fun RegexQuickKeyboardRow(onInsertToken: (String) -> Unit) {
    val keys = remember {
        listOf(
            R.string.qkey_or to "|",
            R.string.qkey_number to """\d+""",
            R.string.qkey_decimal to """\d+([.,]\d+)?""",
            R.string.qkey_any_text to ".*",
            R.string.qkey_space to """\s+""",
            R.string.qkey_group to "()"
        )
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        keys.forEach { (labelRes, token) ->
            SuggestionChip(
                onClick = { onInsertToken(token) },
                label = {
                    Text(
                        text = stringResource(labelRes),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium
                    )
                },
                modifier = Modifier.defaultMinSize(minHeight = 28.dp)
            )
        }
    }
}