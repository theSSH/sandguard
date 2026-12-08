package com.genivibe.apps.sandguard.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.genivibe.apps.sandguard.R
import com.genivibe.apps.sandguard.SandGuardApp
import com.genivibe.apps.sandguard.core.Bookmark
import com.genivibe.apps.sandguard.core.Bookmarks
import com.genivibe.apps.sandguard.data.StoredProfile

/** Saved pages, so a session starts with a tap instead of a typed URL. */
@Composable
internal fun BookmarksTab(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val app = remember(context) { SandGuardApp.from(context) }
    val bookmarks by app.bookmarks.bookmarks.collectAsStateWithLifecycle()
    val defaults by app.settings.defaults.collectAsStateWithLifecycle()
    val profiles by app.profiles.profiles.collectAsStateWithLifecycle()

    var editing by remember { mutableStateOf<Bookmark?>(null) }
    var pendingDelete by remember { mutableStateOf<Bookmark?>(null) }
    // Long-press turns a row into its edit form rather than opening a menu:
    // the row is a button first, and editing is the rarer thing.
    var expanded by remember { mutableStateOf<String?>(null) }

    fun open(bookmark: Bookmark) {
        // The page's own profile when it has one, else whatever is default.
        val profile = bookmark.profileId?.let { id -> profiles.firstOrNull { it.id == id } }
            ?: profiles.firstOrNull { it.id == defaults.defaultProfileId }
            ?: profiles.firstOrNull()
        if (profile == null) return
        app.bookmarks.markUsed(bookmark.url)
        context.startActivity(SessionActivity.intent(context, bookmark.url, profile.id))
    }

    Column(modifier = modifier.fillMaxSize()) {
        ScreenHeader(stringOf(R.string.bookmarks_title))

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(
                start = SandGuardSpec.screenPadding,
                end = SandGuardSpec.screenPadding,
                top = 8.dp,
                bottom = 8.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (bookmarks.isEmpty()) {
                item {
                    Text(
                        text = stringOf(R.string.bookmarks_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            items(bookmarks, key = Bookmark::id) { bookmark ->
                val editable = expanded == bookmark.id
                BookmarkRow(
                    bookmark = bookmark,
                    hasLogin = app.credentials.candidatesFor(bookmark.url).isNotEmpty(),
                    profileName = profiles.firstOrNull { it.id == bookmark.profileId }?.name,
                    selected = editable,
                    onOpen = { if (editable) expanded = null else open(bookmark) },
                    onLongPress = { expanded = if (editable) null else bookmark.id },
                    trailing = if (!editable) {
                        null
                    } else {
                        {
                            Row {
                                IconButton(onClick = { editing = bookmark }, modifier = Modifier.size(28.dp)) {
                                    Icon(
                                        imageVector = Icons.Filled.Edit,
                                        contentDescription = stringOf(R.string.bookmark_edit),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                                IconButton(onClick = { pendingDelete = bookmark }, modifier = Modifier.size(28.dp)) {
                                    Icon(
                                        imageVector = Icons.Filled.Delete,
                                        contentDescription = stringOf(R.string.delete),
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }
                    },
                )
            }
            item {
                Text(
                    text = stringOf(R.string.bookmarks_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = sandGuardColors.faint,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp),
                )
            }
        }

        PrimaryButton(
            text = stringOf(R.string.bookmark_add),
            icon = Icons.Filled.Add,
            onClick = { editing = Bookmark(id = "", title = "", url = "") },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = SandGuardSpec.screenPadding, vertical = 12.dp),
        )
    }

    editing?.let { bookmark ->
        BookmarkEditor(
            bookmark = bookmark,
            profiles = profiles,
            onDismiss = { editing = null },
            onSave = {
                app.bookmarks.upsert(it)
                editing = null
                expanded = null
            },
        )
    }

    pendingDelete?.let { bookmark ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text(stringOf(R.string.bookmark_delete_title, bookmark.displayName())) },
            confirmButton = {
                TextButton(onClick = {
                    app.bookmarks.delete(bookmark.id)
                    pendingDelete = null
                    expanded = null
                }) { Text(stringOf(R.string.delete)) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text(stringOf(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun BookmarkEditor(
    bookmark: Bookmark,
    profiles: List<StoredProfile>,
    onDismiss: () -> Unit,
    onSave: (Bookmark) -> Unit,
) {
    var title by remember { mutableStateOf(bookmark.title) }
    var url by remember { mutableStateOf(bookmark.url) }
    // null = 기본 프로필을 따라간다. 지정하면 링크로 열려도 이 프로필을 쓴다.
    var profileId by remember { mutableStateOf(bookmark.profileId) }
    var profileMenu by remember { mutableStateOf(false) }
    // null = 설정의 기본값을 따라간다.
    var clearOnExit by remember { mutableStateOf(bookmark.clearOnExit) }
    var clearMenu by remember { mutableStateOf(false) }
    val isUsable = Bookmarks.isUsable(url)
    val chosen = profiles.firstOrNull { it.id == profileId }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringOf(if (bookmark.id.isBlank()) R.string.bookmark_add else R.string.login_edit)) },
        text = {
            // Five fields is more than a dialog is guaranteed to fit on a
            // short screen, and a save button below content that cannot be
            // reached is a dead end.
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it },
                    label = { Text(stringOf(R.string.bookmark_name)) },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text(stringOf(R.string.bookmark_url)) },
                    isError = url.isNotEmpty() && !isUsable,
                    supportingText = { if (url.isNotEmpty() && !isUsable) Text(stringOf(R.string.url_invalid)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    singleLine = true,
                )
                Box {
                    OutlinedTextField(
                        value = chosen?.name ?: stringOf(R.string.bookmark_profile_default),
                        onValueChange = { },
                        label = { Text(stringOf(R.string.bookmark_profile)) },
                        readOnly = true,
                        singleLine = true,
                        trailingIcon = {
                            Icon(Icons.Filled.ExpandMore, contentDescription = null)
                        },
                    )
                    // 읽기 전용 필드는 탭을 먹지 않으므로, 투명한 판을 덮어 메뉴를 연다.
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .clickable { profileMenu = true },
                    )
                    DropdownMenu(expanded = profileMenu, onDismissRequest = { profileMenu = false }) {
                        DropdownMenuItem(
                            text = { Text(stringOf(R.string.bookmark_profile_default)) },
                            onClick = { profileMenu = false; profileId = null },
                        )
                        for (profile in profiles) {
                            DropdownMenuItem(
                                text = { Text(profile.name) },
                                onClick = { profileMenu = false; profileId = profile.id },
                            )
                        }
                    }
                }
                Text(
                    text = stringOf(R.string.bookmark_profile_help),
                    style = MaterialTheme.typography.bodySmall,
                    color = sandGuardColors.faint,
                )
                Box {
                    OutlinedTextField(
                        value = stringOf(
                            when (clearOnExit) {
                                true -> R.string.bookmark_clear_yes
                                false -> R.string.bookmark_clear_no
                                null -> R.string.bookmark_clear_default
                            },
                        ),
                        onValueChange = { },
                        label = { Text(stringOf(R.string.bookmark_clear)) },
                        readOnly = true,
                        singleLine = true,
                        trailingIcon = {
                            Icon(Icons.Filled.ExpandMore, contentDescription = null)
                        },
                    )
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .clickable { clearMenu = true },
                    )
                    DropdownMenu(expanded = clearMenu, onDismissRequest = { clearMenu = false }) {
                        for (choice in listOf(null, true, false)) {
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        stringOf(
                                            when (choice) {
                                                true -> R.string.bookmark_clear_yes
                                                false -> R.string.bookmark_clear_no
                                                null -> R.string.bookmark_clear_default
                                            },
                                        ),
                                    )
                                },
                                onClick = { clearMenu = false; clearOnExit = choice },
                            )
                        }
                    }
                }
                Text(
                    text = stringOf(R.string.bookmark_clear_help),
                    style = MaterialTheme.typography.bodySmall,
                    color = sandGuardColors.faint,
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = isUsable,
                onClick = {
                    onSave(
                        bookmark.copy(
                            title = title.trim(),
                            url = url,
                            profileId = profileId,
                            clearOnExit = clearOnExit,
                        ),
                    )
                },
            ) { Text(stringOf(R.string.save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringOf(R.string.cancel)) } },
    )
}

