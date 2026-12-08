package com.genivibe.apps.sandguard.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.LockOpen
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.genivibe.apps.sandguard.R
import com.genivibe.apps.sandguard.core.CredentialMatcher

/**
 * The session's whole chrome: one 48dp row and a 2dp line.
 *
 * The address is a pill rather than a text field, because a session spends its
 * life showing one page - but tapping it turns it into a field in place, so
 * changing the address never costs a second row.
 */
@Composable
internal fun SessionBar(
    url: String,
    enabled: Boolean,
    onNavigate: (String) -> Unit,
    onFill: () -> Unit,
    onMenu: () -> Unit,
    onClose: () -> Unit,
    menu: @Composable () -> Unit,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    var editing by remember { mutableStateOf(false) }
    // Not keyed on the url: a page that navigates while the address is being
    // typed into must not wipe what has been typed. Chrome keeps your text.
    var draft by remember { mutableStateOf(TextFieldValue()) }
    val focus = remember { FocusRequester() }

    // Tapping the address selects all of it, the way an omnibox does: the next
    // keystroke replaces the address rather than landing in the middle of it.
    fun beginEditing() {
        draft = TextFieldValue(text = url, selection = TextRange(0, url.length))
        editing = true
    }

    val accent = sandGuardColors.session

    LaunchedEffect(editing) {
        if (editing) focus.requestFocus() else keyboard?.hide()
    }

    // Back leaves the address alone and puts the page's own address back, rather
    // than closing the session - the same thing back does in a browser's omnibox.
    BackHandler(enabled = editing) { editing = false }

    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .height(SandGuardSpec.sessionBarHeight)
                .padding(start = 6.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .height(SandGuardSpec.sessionPillHeight)
                    .background(
                        MaterialTheme.colorScheme.surfaceVariant,
                        RoundedCornerShape(11.dp),
                    )
                    .clickable(enabled = !editing, onClick = ::beginEditing)
                    .padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Lock,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(15.dp),
                )
                if (editing) {
                    BasicTextField(
                        value = draft,
                        onValueChange = { draft = it },
                        singleLine = true,
                        textStyle = monoStyle(MaterialTheme.typography.labelMedium)
                            .copy(color = MaterialTheme.colorScheme.onSurface),
                        cursorBrush = SolidColor(accent),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Go,
                            autoCorrect = false,
                        ),
                        keyboardActions = KeyboardActions(onGo = {
                            editing = false
                            onNavigate(draft.text)
                        }),
                        modifier = Modifier
                            .weight(1f)
                            .focusRequester(focus),
                    )
                    // Clear, then keep the field open to type into - an omnibox
                    // does not close when you empty it.
                    if (draft.text.isNotEmpty()) {
                        Icon(
                            imageVector = Icons.Filled.Close,
                            contentDescription = stringOf(R.string.session_clear_address),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .size(16.dp)
                                .clickable { draft = TextFieldValue() },
                        )
                    }
                } else {
                    Text(
                        text = CredentialMatcher.hostOf(url) ?: url,
                        style = monoStyle(MaterialTheme.typography.labelMedium),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            BarIcon(
                icon = Icons.Filled.Key,
                description = stringOf(R.string.session_fill),
                tint = if (enabled) accent else sandGuardColors.disabled,
                enabled = enabled,
                onClick = onFill,
            )
            Box {
                BarIcon(
                    icon = Icons.Filled.MoreVert,
                    description = stringOf(R.string.menu),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    onClick = onMenu,
                )
                menu()
            }
            BarIcon(
                icon = Icons.Filled.Close,
                description = stringOf(R.string.session_close),
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                onClick = onClose,
            )
        }

        // The one line of the page's chrome: the tunnel's own colour, so a
        // session always says which it is without saying anything else.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(2.dp)
                .background(accent),
        )
    }
}

@Composable
private fun BarIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    tint: Color,
    onClick: () -> Unit,
    enabled: Boolean = true,
) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(38.dp)) {
        Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(20.dp))
    }
}

/**
 * The row of one-tap controls at the top of the ⋮ menu: everything a thumb
 * reaches for while reading, without a bar taking a strip of the page.
 */
@Composable
internal fun MenuControlRow(
    canGoBack: Boolean,
    canGoForward: Boolean,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onReload: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        MenuIcon(Icons.Filled.ArrowBack, stringOf(R.string.session_back), canGoBack, onBack)
        MenuIcon(Icons.Filled.ArrowForward, stringOf(R.string.session_forward), canGoForward, onForward)
        MenuIcon(Icons.Filled.Refresh, stringOf(R.string.session_reload), true, onReload)
    }
}

@Composable
private fun MenuIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(40.dp)) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = if (enabled) MaterialTheme.colorScheme.onSurfaceVariant else sandGuardColors.disabled,
            modifier = Modifier.size(20.dp),
        )
    }
}

/** A menu item's icon, in the muted tint every item but the star uses. */
@Composable
internal fun MenuGlyph(icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Icon(
        imageVector = icon,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(19.dp),
    )
}

/** The amber strip over a tunnel that is up and carrying nothing. */
@Composable
internal fun StallBanner(modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(sandGuardColors.warningContainer, RoundedCornerShape(14.dp))
            .border(1.dp, sandGuardColors.warningOutline, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Icon(
            imageVector = Icons.Filled.Warning,
            contentDescription = null,
            tint = sandGuardColors.warning,
            modifier = Modifier.size(18.dp),
        )
        Text(
            text = stringOf(R.string.session_no_receive),
            style = MaterialTheme.typography.labelMedium,
            color = sandGuardColors.onWarningContainer,
        )
    }
}

/**
 * A note over the page that does not take its taps.
 *
 * The exit address arrives while the user is reading; a Snackbar would sit on
 * the page and swallow the next tap, and a Toast cannot be styled. This is
 * neither: it is drawn over the page and passes every touch through.
 */
@Composable
internal fun PageNote(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(sandGuardColors.toast, RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = sandGuardColors.onToastIcon,
            modifier = Modifier.size(17.dp),
        )
        Text(
            text = text,
            style = monoStyle(MaterialTheme.typography.labelMedium),
            color = sandGuardColors.onToast,
        )
    }
}
