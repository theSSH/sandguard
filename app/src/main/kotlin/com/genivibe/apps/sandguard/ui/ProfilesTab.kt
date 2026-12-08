package com.genivibe.apps.sandguard.ui

import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.RadioButtonChecked
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tab
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.genivibe.apps.sandguard.R
import com.genivibe.apps.sandguard.OpenWindow
import com.genivibe.apps.sandguard.OpenWindows
import com.genivibe.apps.sandguard.SandGuardApp
import com.genivibe.apps.sandguard.core.Bookmark
import com.genivibe.apps.sandguard.core.Bookmarks
import com.genivibe.apps.sandguard.core.SandGuardLinkBuilder
import com.genivibe.apps.sandguard.data.SessionDefaults
import com.genivibe.apps.sandguard.data.StoredProfile
import com.genivibe.apps.sandguard.tunnel.NativeTunnelBridge

/**
 * Home: an address, a profile, and a way to start. Everything needed to open a
 * page is on one screen, and a saved page is one tap away.
 */
@Composable
internal fun ProfilesTab(
    onImportUri: (Uri) -> Unit,
    onImportText: (String, String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val app = remember(context) { SandGuardApp.from(context) }
    val profiles by app.profiles.profiles.collectAsStateWithLifecycle()
    val defaults by app.settings.defaults.collectAsStateWithLifecycle()
    val bookmarks by app.bookmarks.bookmarks.collectAsStateWithLifecycle()
    val openWindows by OpenWindows.windows.collectAsStateWithLifecycle()

    var pasteVisible by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<StoredProfile?>(null) }
    var url by remember { mutableStateOf("") }

    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let(onImportUri)
    }

    val profile = remember(defaults.defaultProfileId, profiles) {
        profiles.firstOrNull { it.id == defaults.defaultProfileId } ?: profiles.firstOrNull()
    }
    val recent = remember(bookmarks) {
        bookmarks.filter { it.lastUsedAt > 0 }.sortedByDescending { it.lastUsedAt }.take(2)
    }
    val target = Bookmarks.normaliseUrl(url)
    val canOpen = Bookmarks.isUsable(target) && profile != null

    // A saved page can be pinned to a profile; a typed address uses the default.
    fun open(address: String, profileId: String? = null) {
        val chosen = profileId?.let { id -> profiles.firstOrNull { it.id == id } } ?: profile ?: return
        app.bookmarks.markUsed(address)
        context.startActivity(SessionActivity.intent(context, address, chosen.id))
    }

    Column(modifier = modifier.fillMaxSize()) {
        ScreenHeader(
            title = stringOf(R.string.app_name),
            leading = {
                Icon(
                    imageVector = Icons.Filled.Shield,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp),
                )
            },
        )

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(
                start = SandGuardSpec.screenPadding,
                end = SandGuardSpec.screenPadding,
                top = 8.dp,
                bottom = 8.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            if (!NativeTunnelBridge.isAvailable) {
                item {
                    SandCard {
                        Text(
                            text = stringOf(R.string.error_native_missing),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(SandGuardSpec.cardPadding),
                        )
                    }
                }
            }

            // Windows are tasks of their own, so recents is otherwise the only
            // way back to one - and recents buries them after a few app
            // switches. They go first: getting back to a page already open
            // beats opening it again.
            if (openWindows.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionHeader(stringOf(R.string.home_open_windows))
                        for (open in openWindows) {
                            OpenWindowRow(
                                window = open,
                                onSwitch = { OpenWindows.bringToFront(context, open.id) },
                            )
                        }
                    }
                }
            }

            item {
                QuickOpenCard(
                    url = url,
                    onUrlChange = { url = it },
                    defaults = defaults,
                    onToggleClear = { app.settings.setClearBrowsingDataOnExit(!defaults.clearBrowsingDataOnExit) },
                    onGo = { if (canOpen) open(target) },
                )
            }

            if (recent.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        SectionHeader(stringOf(R.string.home_recent_favourites))
                        for (bookmark in recent) {
                            BookmarkRow(
                                bookmark = bookmark,
                                hasLogin = app.credentials.candidatesFor(bookmark.url).isNotEmpty(),
                                profileName = profiles.firstOrNull { it.id == bookmark.profileId }?.name,
                                onOpen = { open(bookmark.url, bookmark.profileId) },
                            )
                        }
                    }
                }
            }

            item {
                SectionHeader(
                    title = stringOf(R.string.home_profiles),
                    action = {
                        Row {
                            HeaderAction(stringOf(R.string.home_import)) { filePicker.launch(arrayOf("*/*")) }
                            HeaderAction(stringOf(R.string.import_from_text)) { pasteVisible = true }
                        }
                    },
                )
            }

            if (profiles.isEmpty()) {
                item {
                    Text(
                        text = stringOf(R.string.home_no_profile_yet),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            items(profiles, key = StoredProfile::id) { entry ->
                ProfileCard(
                    profile = entry,
                    isDefault = entry.id == profile?.id,
                    onMakeDefault = { app.settings.setDefaultProfile(entry.id) },
                    onDelete = { pendingDelete = entry },
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = SandGuardSpec.screenPadding, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            PrimaryButton(
                text = stringOf(R.string.home_open),
                icon = Icons.Filled.Bolt,
                enabled = canOpen,
                onClick = { open(target) },
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(
                enabled = Bookmarks.isUsable(target),
                onClick = {
                    val link = SandGuardLinkBuilder.openLink(
                        url = target,
                        profileRef = profile?.name,
                        clearBrowsingDataOnExit = defaults.clearBrowsingDataOnExit,
                    )
                    context.copyToClipboard("sandguard", link)
                    Toast.makeText(context, R.string.link_copied, Toast.LENGTH_SHORT).show()
                },
                shape = RoundedCornerShape(SandGuardSpec.buttonShape),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier.size(SandGuardSpec.buttonHeight),
            ) {
                Icon(
                    imageVector = Icons.Filled.ContentCopy,
                    contentDescription = stringOf(R.string.copy_link),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }

    if (pasteVisible) {
        PasteProfileDialog(
            onDismiss = { pasteVisible = false },
            onAdd = { name, text ->
                pasteVisible = false
                onImportText(text, name.ifBlank { null })
            },
        )
    }

    pendingDelete?.let { entry ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringOf(R.string.delete_profile_title, entry.name)) },
            text = { Text(stringOf(R.string.delete_profile_message)) },
            confirmButton = {
                TextButton(onClick = {
                    app.profiles.delete(entry)
                    if (defaults.defaultProfileId == entry.id) app.settings.setDefaultProfile(null)
                    pendingDelete = null
                }) { Text(stringOf(R.string.delete)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text(stringOf(R.string.cancel)) }
            },
        )
    }
}

/** Address, timer and clear-on-exit: everything a session needs, in one card. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuickOpenCard(
    url: String,
    onUrlChange: (String) -> Unit,
    defaults: SessionDefaults,
    onToggleClear: () -> Unit,
    onGo: () -> Unit,
) {
    val context = LocalContext.current
    val keyboard = LocalSoftwareKeyboardController.current

    SandCard(shape = RoundedCornerShape(SandGuardSpec.panelShape)) {
        Column(
            modifier = Modifier.padding(SandGuardSpec.cardPadding),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        MaterialTheme.colorScheme.surfaceContainerLowest,
                        RoundedCornerShape(SandGuardSpec.fieldShape),
                    )
                    .padding(horizontal = 12.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Link,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                Box(modifier = Modifier.weight(1f)) {
                    if (url.isEmpty()) {
                        Text(
                            text = stringOf(R.string.url_hint),
                            style = monoStyle(MaterialTheme.typography.bodyMedium),
                            color = sandGuardColors.faint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    BasicTextField(
                        value = url,
                        onValueChange = onUrlChange,
                        singleLine = true,
                        textStyle = monoStyle(MaterialTheme.typography.bodyMedium)
                            .copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Go,
                        ),
                        keyboardActions = KeyboardActions(onGo = { keyboard?.hide(); onGo() }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Icon(
                    imageVector = Icons.Filled.ContentPaste,
                    contentDescription = stringOf(R.string.home_paste),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .size(18.dp)
                        .clickable { context.pasteInto(onUrlChange) },
                )
            }

            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SandChip(
                    label = stringOf(R.string.clear_on_exit_chip),
                    selected = defaults.clearBrowsingDataOnExit,
                    icon = Icons.Filled.DeleteSweep,
                    onClick = onToggleClear,
                )
            }
        }
    }
}

/**
 * A window that is open right now: what it is showing, and which tunnel it is
 * showing it through. Tapping it hands that window back.
 */
@Composable
private fun OpenWindowRow(window: OpenWindow, onSwitch: () -> Unit) {
    SandCard {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onSwitch)
                .padding(horizontal = SandGuardSpec.cardPadding, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.Tab,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = Bookmarks.titleFor(window.title, window.url),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                MonoLine(Bookmarks.shorten(window.url), color = sandGuardColors.faint)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.padding(top = 2.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Shield,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(12.dp),
                    )
                    Text(
                        text = window.profileName,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/** A saved page as the home and bookmark screens both draw it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun BookmarkRow(
    bookmark: Bookmark,
    hasLogin: Boolean,
    onOpen: () -> Unit,
    profileName: String? = null,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    onLongPress: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    SandCard(modifier = modifier, selected = selected) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(onClick = onOpen, onLongClick = onLongPress)
                .padding(horizontal = SandGuardSpec.cardPadding, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.Star,
                contentDescription = null,
                tint = sandGuardColors.star,
                modifier = Modifier.size(20.dp),
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = bookmark.displayName(),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                MonoLine(Bookmarks.shorten(bookmark.url), color = sandGuardColors.faint)
                if (profileName != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(top = 2.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Shield,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(12.dp),
                        )
                        Text(
                            text = profileName,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            if (hasLogin) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Key,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = stringOf(R.string.home_login_saved),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            if (trailing != null) {
                trailing()
            } else {
                Icon(
                    imageVector = Icons.Filled.PlayArrow,
                    contentDescription = stringOf(R.string.bookmark_open),
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

@Composable
private fun ProfileCard(
    profile: StoredProfile,
    isDefault: Boolean,
    onMakeDefault: () -> Unit,
    onDelete: () -> Unit,
) {
    val context = LocalContext.current
    val facts = remember(profile.id) { SandGuardApp.from(context).profiles.factsOf(profile) }
    var menuOpen by remember { mutableStateOf(false) }

    SandCard(selected = isDefault) {
        Column(
            modifier = Modifier
                .clickable(onClick = onMakeDefault)
                .padding(horizontal = SandGuardSpec.cardPadding, vertical = 13.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = if (isDefault) Icons.Filled.RadioButtonChecked else Icons.Filled.RadioButtonUnchecked,
                    contentDescription = null,
                    tint = if (isDefault) MaterialTheme.colorScheme.primary else sandGuardColors.disabled,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = profile.name,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    modifier = Modifier.weight(1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (isDefault) {
                    Text(
                        text = stringOf(R.string.default_profile),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier
                            .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(5.dp))
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                    )
                }
                Box {
                    IconButton(onClick = { menuOpen = true }, modifier = Modifier.size(24.dp)) {
                        Icon(
                            imageVector = Icons.Filled.ExpandMore,
                            contentDescription = null,
                            tint = sandGuardColors.faint,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                    DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                        DropdownMenuItem(
                            text = { Text(stringOf(R.string.make_default)) },
                            onClick = { menuOpen = false; onMakeDefault() },
                        )
                        DropdownMenuItem(
                            text = { Text(stringOf(R.string.delete)) },
                            onClick = { menuOpen = false; onDelete() },
                        )
                    }
                }
            }
            facts?.let {
                MonoLine(
                    text = stringOf(
                        R.string.profile_details,
                        it.peerCount,
                        it.mtu?.toString() ?: "-",
                        it.dnsServers.joinToString(", ").ifEmpty { "-" },
                    ),
                    color = sandGuardColors.faint,
                    modifier = Modifier.padding(start = 28.dp),
                )
                if (!it.routesEverything) {
                    Text(
                        text = stringOf(R.string.profile_split_tunnel),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(start = 28.dp),
                    )
                }
            }
        }
    }
}

private fun Context.pasteInto(onText: (String) -> Unit) {
    val clip = getSystemService(ClipboardManager::class.java)?.primaryClip ?: return
    if (clip.itemCount == 0) return
    val text = clip.getItemAt(0).coerceToText(this).toString().trim()
    if (text.isNotEmpty()) onText(text)
}

@Composable
private fun PasteProfileDialog(onDismiss: () -> Unit, onAdd: (String, String) -> Unit) {
    var name by remember { mutableStateOf("") }
    var text by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringOf(R.string.import_dialog_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringOf(R.string.import_dialog_name)) },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    label = { Text(stringOf(R.string.import_dialog_hint)) },
                    minLines = 6,
                )
            }
        },
        confirmButton = {
            TextButton(enabled = text.isNotBlank(), onClick = { onAdd(name, text) }) {
                Text(stringOf(R.string.add))
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringOf(R.string.cancel)) } },
    )
}
