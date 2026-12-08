package com.genivibe.apps.sandguard.ui

import android.app.Activity
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.genivibe.apps.sandguard.R
import com.genivibe.apps.sandguard.SandGuardApp
import com.genivibe.apps.sandguard.data.SessionDefaults
import com.genivibe.apps.sandguard.data.SettingsRepository

@Composable
internal fun SettingsTab(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val app = remember(context) { SandGuardApp.from(context) }
    val defaults by app.settings.defaults.collectAsStateWithLifecycle()

    Column(modifier = modifier.fillMaxSize()) {
        ScreenHeader(stringOf(R.string.settings_session_defaults))

        LazyColumn(
            contentPadding = PaddingValues(
                start = SandGuardSpec.screenPadding,
                end = SandGuardSpec.screenPadding,
                top = 8.dp,
                bottom = 16.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {

            item {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    ToggleRow(
                        label = stringOf(R.string.clear_on_exit),
                        checked = defaults.clearBrowsingDataOnExit,
                        onChange = app.settings::setClearBrowsingDataOnExit,
                    )
                    ToggleRow(
                        label = stringOf(R.string.autofill_sheet_label),
                        help = stringOf(R.string.autofill_sheet_help),
                        checked = defaults.autofillSheetOnDetect,
                        onChange = app.settings::setAutofillSheetOnDetect,
                    )
                    ToggleRow(
                        label = stringOf(R.string.auto_submit_label),
                        help = stringOf(R.string.auto_submit_help),
                        checked = defaults.autoSubmitAfterPick,
                        onChange = app.settings::setAutoSubmitAfterPick,
                    )
                    ToggleRow(
                        label = stringOf(R.string.verbose_log),
                        checked = defaults.verboseLog,
                        onChange = app.settings::setVerboseLog,
                    )
                }
            }

            item { MtuPicker(defaults.tunnelMtu) { app.settings.setTunnelMtu(it) } }

            item {
                LanguagePicker(defaults.appLanguage) { tag ->
                    app.settings.setAppLanguage(tag)
                    // Resources are read at attach time, so the screen has to be
                    // built again for the new language to appear.
                    (context as? Activity)?.recreate()
                }
            }

            item { CrashReportField(defaults.crashReportDsn, app.settings::setCrashReportDsn) }

            item { LogPanel() }
        }
    }
}

/** What the tunnel has been saying, in the settings screen rather than behind it. */
@Composable
private fun LogPanel() {
    val context = LocalContext.current
    val app = remember(context) { SandGuardApp.from(context) }
    val entries by app.log.entries.collectAsStateWithLifecycle()

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = stringOf(R.string.log_section),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            HeaderAction(stringOf(R.string.log_copy)) {
                context.copyToClipboard("sandguard-log", app.log.asText())
                Toast.makeText(context, R.string.log_copied, Toast.LENGTH_SHORT).show()
            }
            HeaderAction(stringOf(R.string.log_clear), app.log::clear)
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    MaterialTheme.colorScheme.surfaceContainerLow,
                    RoundedCornerShape(SandGuardSpec.fieldShape),
                )
                .border(
                    1.dp,
                    MaterialTheme.colorScheme.outlineVariant,
                    RoundedCornerShape(SandGuardSpec.fieldShape),
                )
                .heightIn(min = 60.dp)
                .padding(12.dp),
        ) {
            if (entries.isEmpty()) {
                Text(
                    text = stringOf(R.string.log_empty),
                    style = monoStyle(MaterialTheme.typography.labelSmall),
                    color = sandGuardColors.faint,
                )
            }
            // Newest first, and the newest line brighter than the ones above it.
            entries.asReversed().forEachIndexed { index, line ->
                Text(
                    text = line,
                    style = monoStyle(MaterialTheme.typography.labelSmall),
                    lineHeight = MaterialTheme.typography.labelSmall.fontSize * 1.9f,
                    color = when {
                        line.contains("failed") || line.contains("error") -> MaterialTheme.colorScheme.error
                        index == 0 -> MaterialTheme.colorScheme.onSurface
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                )
            }
        }
    }
}

/** Auto, or one of the values worth trying when a page stalls mid-load. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MtuPicker(selected: Int, onPick: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = stringOf(R.string.mtu_label),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SandChip(
                label = stringOf(R.string.mtu_auto),
                selected = selected == 0,
                onClick = { onPick(0) },
            )
            for (mtu in listOf(1280, 1220, 1180, 1100)) {
                SandChip(
                    label = stringOf(R.string.mtu_value, mtu),
                    selected = selected == mtu,
                    mono = true,
                    onClick = { onPick(mtu) },
                )
            }
        }
        Text(
            text = stringOf(R.string.mtu_help),
            style = MaterialTheme.typography.bodySmall,
            color = sandGuardColors.faint,
        )
    }
}

/** The app's language, independent of the phone's. */
@Composable
private fun LanguagePicker(selected: String, onPick: (String) -> Unit) {
    val options = listOf(
        SettingsRepository.LANGUAGE_SYSTEM to stringOf(R.string.language_system),
        "ko" to stringOf(R.string.language_korean),
        "en" to stringOf(R.string.language_english),
    )

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = stringOf(R.string.language_label),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for ((tag, label) in options) {
                SandChip(label = label, selected = selected == tag, onClick = { onPick(tag) })
            }
        }
    }
}

/**
 * Where crash reports go, or nowhere.
 *
 * Committed on Done rather than per keystroke: half a DSN is not a DSN, and
 * restarting the reporter on every character would be pointless work. Empty
 * turns it off.
 */
@Composable
private fun CrashReportField(dsn: String, onSet: (String) -> Unit) {
    var draft by remember(dsn) { mutableStateOf(dsn) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = stringOf(R.string.crash_reports),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = draft,
            onValueChange = { draft = it },
            label = { Text(stringOf(R.string.crash_dsn)) },
            placeholder = { Text(stringOf(R.string.crash_dsn_hint)) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Done,
            ),
            keyboardActions = KeyboardActions(onDone = { onSet(draft) }),
            shape = RoundedCornerShape(SandGuardSpec.fieldShape),
            modifier = Modifier.fillMaxWidth(),
        )
        Text(
            text = stringOf(
                if (dsn.isBlank()) R.string.crash_dsn_off else R.string.crash_dsn_help,
            ),
            style = MaterialTheme.typography.bodySmall,
            color = sandGuardColors.faint,
        )
    }
}
