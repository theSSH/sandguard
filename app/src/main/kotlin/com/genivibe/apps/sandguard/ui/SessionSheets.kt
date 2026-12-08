package com.genivibe.apps.sandguard.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.genivibe.apps.sandguard.R
import com.genivibe.apps.sandguard.core.SiteCredential
import com.genivibe.apps.sandguard.core.Totp
import kotlinx.coroutines.delay

/**
 * The sheet that comes up when a page turns out to have somewhere to sign in.
 *
 * The code is not shown until the user has authenticated in this screen-on
 * period: the sheet raises itself, so a phone lying unlocked on a desk must not
 * be enough to read a one-time code off it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AutofillSheet(
    candidates: List<SiteCredential>,
    unlocked: Boolean,
    onDismiss: () -> Unit,
    onFill: (SiteCredential) -> Unit,
) {
    var selected by remember(candidates) { mutableStateOf(candidates.firstOrNull()) }
    val sheetState = rememberModalBottomSheetState()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
    ) {
        Column(
            modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 30.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                IconTile(
                    icon = if (unlocked) Icons.Filled.Key else Icons.Filled.Fingerprint,
                    size = 42.dp,
                    corner = 14.dp,
                    background = MaterialTheme.colorScheme.primaryContainer,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(stringOf(R.string.fill_sheet_title), style = MaterialTheme.typography.titleMedium)
                    // Nothing about fingerprints once this screen-on period is
                    // already unlocked: the sheet would be promising a step it
                    // is not going to take.
                    Text(
                        text = stringOf(
                            if (unlocked) R.string.fill_sheet_subtitle_unlocked else R.string.fill_sheet_subtitle,
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                for (candidate in candidates) {
                    CandidateRow(
                        credential = candidate,
                        selected = candidate.id == selected?.id,
                        revealCode = unlocked,
                        onClick = { selected = candidate },
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onDismiss,
                    modifier = Modifier.height(SandGuardSpec.buttonHeight),
                    shape = RoundedCornerShape(SandGuardSpec.buttonShape),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    Text(
                        text = stringOf(R.string.fill_sheet_skip),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
                PrimaryButton(
                    text = stringOf(if (unlocked) R.string.fill_sheet_go_unlocked else R.string.fill_sheet_go),
                    icon = if (unlocked) Icons.Filled.Key else Icons.Filled.Fingerprint,
                    enabled = selected != null,
                    onClick = { selected?.let(onFill) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun CandidateRow(
    credential: SiteCredential,
    selected: Boolean,
    revealCode: Boolean,
    onClick: () -> Unit,
) {
    val anyUsername = credential.appliesToAnyUsername
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(14.dp))
            .border(
                1.dp,
                if (selected) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent,
                RoundedCornerShape(14.dp),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = if (anyUsername) Icons.Filled.Person else Icons.Filled.Key,
            contentDescription = null,
            tint = if (selected) MaterialTheme.colorScheme.primary else sandGuardColors.faint,
            modifier = Modifier.size(20.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = credential.host,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium,
            )
            MonoLine(
                text = buildList {
                    add(
                        if (anyUsername) {
                            stringOf(R.string.fill_sheet_any_username)
                        } else {
                            credential.displayName()
                        },
                    )
                    if (credential.password.isNotBlank()) add(stringOf(R.string.session_field_password))
                    if (credential.hasTotp) add(stringOf(R.string.session_field_otp))
                }.joinToString(" · "),
            )
        }
        if (credential.hasTotp) {
            SheetCode(secret = credential.totpSecret, reveal = revealCode)
        } else if (!selected) {
            Icon(
                imageVector = Icons.Filled.ChevronRight,
                contentDescription = null,
                tint = sandGuardColors.disabled,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/** The code, or dots and a countdown until this screen-on period is unlocked. */
@Composable
private fun SheetCode(secret: String, reveal: Boolean) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(secret) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }
    val code = remember(secret, reveal, now / 1000 / Totp.PERIOD_SECONDS) {
        if (!reveal) null else runCatching { Totp.code(secret, now) }.getOrNull()
    }

    Column(horizontalAlignment = Alignment.End) {
        Text(
            text = code?.chunked(3)?.joinToString(" ") ?: stringOf(R.string.fill_sheet_hidden_code),
            style = monoStyle(MaterialTheme.typography.bodyLarge),
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.End,
        )
        MonoLine(stringOf(R.string.fill_seconds, Totp.secondsRemaining(now)))
    }
}

/**
 * What the session says when the tunnel goes away under it.
 *
 * A sheet rather than a dialog: the page behind it is still there, and the
 * point of the wording is that nothing has been thrown away.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun SessionEndedSheet(
    onClose: () -> Unit,
    onReconnect: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = { },
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        properties = androidx.compose.material3.ModalBottomSheetDefaults.properties(
            shouldDismissOnBackPress = false,
        ),
    ) {
        Column(
            modifier = Modifier.padding(start = 18.dp, end = 18.dp, bottom = 30.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                IconTile(
                    icon = Icons.Filled.LinkOff,
                    size = 42.dp,
                    corner = 14.dp,
                    background = MaterialTheme.colorScheme.errorContainer,
                    tint = MaterialTheme.colorScheme.error,
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringOf(R.string.session_lost_title),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        text = stringOf(R.string.session_lost_body),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = onClose,
                    modifier = Modifier
                        .width(120.dp)
                        .height(SandGuardSpec.buttonHeight),
                    shape = RoundedCornerShape(SandGuardSpec.buttonShape),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                ) {
                    Text(
                        text = stringOf(R.string.session_close),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                PrimaryButton(
                    text = stringOf(R.string.session_reconnect),
                    icon = Icons.Filled.Autorenew,
                    onClick = onReconnect,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
