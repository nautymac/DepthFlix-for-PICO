package com.nauty.p3d.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.pico.spatial.ui.design.Button
import com.pico.spatial.ui.design.ButtonDefaults
import com.pico.spatial.ui.design.ListItem
import com.pico.spatial.ui.design.PicoTheme
import com.pico.spatial.ui.design.Switch
import com.pico.spatial.ui.design.Text
import com.pico.spatial.ui.design.TextField
import com.pico.spatial.ui.design.windows.AlertDialog

/** Whatever the app has to ask: one of a list, a few lines to fill in, or a yes. */
@Composable
internal fun HomeDialogWindow(dialog: HomeDialog, dismiss: () -> Unit) {
    val values = remember(dialog) { mutableStateListOf(*dialog.fields.map { it.value }.toTypedArray()) }
    var checked by remember(dialog) { mutableStateOf(dialog.switchOn) }
    AlertDialog(
        properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = true),
        onDismissRequest = dismiss,
        title = { Text(dialog.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        content = {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (dialog.message.isNotEmpty()) {
                    Text(dialog.message, style = PicoTheme.typography.bodyMediumMultiline)
                }
                if (dialog.options.isNotEmpty()) {
                    LazyColumn(
                        Modifier.fillMaxWidth().heightIn(max = 420.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        itemsIndexed(dialog.options) { index, option ->
                            ListItem(
                                modifier =
                                    Modifier.fillMaxWidth().clickable {
                                        // Closed first: choosing often opens the next question.
                                        dismiss()
                                        dialog.choice?.onChosen(index)
                                    },
                                headlineContent = {
                                    Text(option, maxLines = 1, overflow = TextOverflow.MiddleEllipsis)
                                },
                            )
                        }
                    }
                }
                dialog.fields.forEachIndexed { index, field ->
                    TextField(
                        value = values[index],
                        onValueChange = { values[index] = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text(field.hint) },
                        visualTransformation =
                            if (field.secret) PasswordVisualTransformation() else VisualTransformation.None,
                        keyboardOptions =
                            when {
                                field.secret -> KeyboardOptions(keyboardType = KeyboardType.Password)
                                // The keyboard would come up in the language typed last.
                                field.address ->
                                    KeyboardOptions(
                                        keyboardType = KeyboardType.Uri,
                                        hintLocales = LocaleList("en"),
                                    )
                                else -> KeyboardOptions.Default
                            },
                    )
                }
                dialog.switchLabel?.let { label ->
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(label, style = PicoTheme.typography.bodyLarge)
                        Switch(checked = checked, onCheckedChange = { checked = it })
                    }
                }
            }
        },
        buttons = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = dismiss,
                    modifier = Modifier.weight(1f),
                    size = ButtonDefaults.Regular,
                    colors =
                        ButtonDefaults.buttonColors(
                            containerColor = PicoTheme.colorScheme.fillSecondary,
                            contentColor = PicoTheme.colorScheme.labelPrimary,
                        ),
                ) {
                    Text(stringResource(R.string.home_cancel))
                }
                dialog.confirm?.let { label ->
                    Button(
                        onClick = {
                            dismiss()
                            dialog.answer?.onAnswered(values.toTypedArray(), checked)
                        },
                        modifier = Modifier.weight(1f),
                        size = ButtonDefaults.Regular,
                    ) {
                        Text(label)
                    }
                }
            }
        },
    )
}
