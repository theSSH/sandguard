package com.genivibe.apps.sandguard.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.genivibe.apps.sandguard.R
import com.genivibe.apps.sandguard.SandGuardApp
import com.genivibe.apps.sandguard.core.SiteCredential
import com.genivibe.apps.sandguard.core.Totp
import com.genivibe.apps.sandguard.security.BiometricGate
import kotlinx.coroutines.delay

/**
 * The saved-login shelf: one entry per site, each holding an ID, a password and
 * optionally a TOTP secret. Nothing is shown until the user has authenticated.
 */
@Composable
internal fun CredentialsTab(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val activity = context as FragmentActivity
    val app = remember(context) { SandGuardApp.from(context) }
    val credentials by app.credentials.credentials.collectAsStateWithLifecycle()

    var unlocked by remember { mutableStateOf(BiometricGate.isUnlocked()) }
    var denied by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<SiteCredential?>(null) }
    var pendingDelete by remember { mutableStateOf<SiteCredential?>(null) }

    fun unlock() {
        BiometricGate.require(
            activity = activity,
            reason = context.getString(R.string.unlock_reason_view),
            onUnlocked = { unlocked = true; denied = null },
            onDenied = { denied = context.getString(R.string.unlock_denied, it) },
        )
    }

    if (!unlocked) {
        Column(
            modifier = modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(stringOf(R.string.unlock_reason_view), style = MaterialTheme.typography.bodyLarge)
            denied?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            Button(onClick = ::unlock, modifier = Modifier.padding(top = 16.dp)) {
                Text(stringOf(R.string.unlock_title))
            }
        }
        return
    }

    Column(modifier = modifier.fillMaxSize()) {
        ScreenHeader(stringOf(R.string.logins_title))

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(
                start = SandGuardSpec.screenPadding,
                end = SandGuardSpec.screenPadding,
                top = 8.dp,
                bottom = 8.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (credentials.isEmpty()) {
                item {
                    Text(
                        text = stringOf(R.string.logins_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(credentials, key = SiteCredential::id) { credential ->
                CredentialCard(
                    credential = credential,
                    onEdit = { editing = credential },
                    onDelete = { pendingDelete = credential },
                )
            }
            item {
                Text(
                    text = stringOf(R.string.logins_help),
                    style = MaterialTheme.typography.labelMedium,
                    color = sandGuardColors.faint,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                )
            }
        }

        PrimaryButton(
            text = stringOf(R.string.login_add),
            icon = Icons.Filled.Add,
            onClick = { editing = SiteCredential(id = "", host = "") },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = SandGuardSpec.screenPadding, vertical = 12.dp),
        )
    }

    editing?.let { credential ->
        CredentialEditor(
            credential = credential,
            onDismiss = { editing = null },
            onSave = {
                app.credentials.upsert(it)
                editing = null
            },
        )
    }

    pendingDelete?.let { credential ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringOf(R.string.login_delete_title)) },
            text = { Text(stringOf(R.string.login_delete_message)) },
            confirmButton = {
                TextButton(onClick = {
                    app.credentials.delete(credential.id)
                    pendingDelete = null
                }) { Text(stringOf(R.string.delete)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text(stringOf(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun CredentialCard(credential: SiteCredential, onEdit: () -> Unit, onDelete: () -> Unit) {
    val context = LocalContext.current
    var revealed by remember(credential.id) { mutableStateOf(false) }
    var menuOpen by remember(credential.id) { mutableStateOf(false) }

    SandCard(shape = RoundedCornerShape(SandGuardSpec.panelShape)) {
        Column(
            modifier = Modifier.padding(SandGuardSpec.cardPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                IconTile(
                    icon = Icons.Filled.Key,
                    tint = if (credential.hasTotp) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        sandGuardColors.faint
                    },
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(credential.host, style = MaterialTheme.typography.titleMedium)
                    MonoLine(
                        text = if (credential.appliesToAnyUsername) {
                            stringOf(R.string.login_any_username)
                        } else {
                            credential.displayName()
                        },
                    )
                }
                Box {
                    IconButton(onClick = { menuOpen = true }) {
                        Icon(
                            imageVector = Icons.Filled.MoreHoriz,
                            contentDescription = stringOf(R.string.menu),
                            tint = sandGuardColors.faint,
                        )
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(stringOf(R.string.login_edit)) },
                            onClick = { menuOpen = false; onEdit() },
                        )
                        DropdownMenuItem(
                            text = { Text(stringOf(R.string.delete)) },
                            onClick = { menuOpen = false; onDelete() },
                        )
                    }
                }
            }

            if (credential.hasTotp) {
                LiveTotp(credential.totpSecret) { code ->
                    context.copyToClipboard("sandguard-otp", code)
                    Toast.makeText(context, R.string.login_code_copied, Toast.LENGTH_SHORT).show()
                }
            }

            if (credential.password.isNotBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = if (revealed) {
                            credential.password
                        } else {
                            "\u2022".repeat(credential.password.length.coerceAtMost(12))
                        },
                        style = if (revealed) {
                            monoStyle(MaterialTheme.typography.bodySmall)
                        } else {
                            MaterialTheme.typography.bodySmall
                        },
                        color = sandGuardColors.faint,
                        modifier = Modifier.weight(1f),
                    )
                    HeaderAction(stringOf(if (revealed) R.string.login_hide else R.string.login_reveal)) {
                        revealed = !revealed
                    }
                }
            }
        }
    }
}

/** The current code and how long it lasts, refreshed every second. */
@Composable
private fun LiveTotp(secret: String, onCopy: (String) -> Unit) {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(secret) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }

    val code = remember(secret, now / 1000 / Totp.PERIOD_SECONDS) {
        runCatching { Totp.code(secret, now) }.getOrDefault("------")
    }
    val remaining = Totp.secondsRemaining(now)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(
                MaterialTheme.colorScheme.surfaceVariant,
                RoundedCornerShape(SandGuardSpec.fieldShape),
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = code.chunked(3).joinToString(" "),
            style = monoStyle(MaterialTheme.typography.titleMedium).copy(letterSpacing = 0.12.em),
            modifier = Modifier.weight(1f),
        )
        CountdownRing(remaining)
        IconButton(onClick = { onCopy(code) }, modifier = Modifier.size(24.dp)) {
            Icon(
                imageVector = Icons.Filled.ContentCopy,
                contentDescription = stringOf(R.string.login_code_copied),
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

/** Seconds left on the code, drawn as the ring the design asks for. */
@Composable
private fun CountdownRing(seconds: Int) {
    val colour = MaterialTheme.colorScheme.primary
    Box(
        modifier = Modifier
            .size(26.dp)
            .border(2.dp, colour, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = seconds.toString(),
            style = monoStyle(MaterialTheme.typography.labelSmall).copy(fontSize = 9.sp),
            color = colour,
        )
    }
}

@Composable
private fun CredentialEditor(
    credential: SiteCredential,
    onDismiss: () -> Unit,
    onSave: (SiteCredential) -> Unit,
) {
    var host by remember { mutableStateOf(credential.host) }
    var label by remember { mutableStateOf(credential.label) }
    var username by remember { mutableStateOf(credential.username) }
    var password by remember { mutableStateOf(credential.password) }
    var secret by remember { mutableStateOf(credential.totpSecret) }
    var revealed by remember { mutableStateOf(false) }

    val secretIsValid = secret.isBlank() || Totp.isValidSecret(secret)
    val canSave = host.isNotBlank() && secretIsValid

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringOf(if (credential.id.isBlank()) R.string.login_add else R.string.login_edit)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it },
                    label = { Text(stringOf(R.string.login_site)) },
                    placeholder = { Text(stringOf(R.string.login_site_hint)) },
                    isError = host.isBlank(),
                    supportingText = { if (host.isBlank()) Text(stringOf(R.string.login_site_required)) },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = label,
                    onValueChange = { label = it },
                    label = { Text(stringOf(R.string.login_label)) },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = username,
                    onValueChange = { username = it },
                    label = { Text(stringOf(R.string.login_username)) },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { password = it },
                    label = { Text(stringOf(R.string.login_password)) },
                    singleLine = true,
                    visualTransformation = if (revealed) {
                        VisualTransformation.None
                    } else {
                        PasswordVisualTransformation()
                    },
                    trailingIcon = {
                        TextButton(onClick = { revealed = !revealed }) {
                            Text(stringOf(if (revealed) R.string.login_hide else R.string.login_reveal))
                        }
                    },
                )
                OutlinedTextField(
                    value = secret,
                    onValueChange = { entered ->
                        // Accept a pasted otpauth:// URI as readily as a bare secret.
                        secret = Totp.secretFromUri(entered.trim()) ?: entered
                    },
                    label = { Text(stringOf(R.string.login_totp)) },
                    isError = !secretIsValid,
                    supportingText = {
                        Text(
                            if (secretIsValid) {
                                stringOf(R.string.login_totp_badge)
                            } else {
                                stringOf(R.string.login_totp_invalid)
                            },
                        )
                    },
                    singleLine = true,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = canSave,
                onClick = {
                    onSave(
                        credential.copy(
                            host = host,
                            label = label.trim(),
                            username = username.trim(),
                            password = password,
                            totpSecret = secret.trim(),
                        ),
                    )
                },
            ) { Text(stringOf(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringOf(R.string.cancel)) } },
    )
}
