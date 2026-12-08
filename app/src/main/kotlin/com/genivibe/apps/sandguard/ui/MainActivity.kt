package com.genivibe.apps.sandguard.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.IntentCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.fragment.app.FragmentActivity
import com.genivibe.apps.sandguard.R
import com.genivibe.apps.sandguard.SandGuardApp
import com.genivibe.apps.sandguard.core.SandGuardLink
import com.genivibe.apps.sandguard.core.SandGuardLinkParser
import com.genivibe.apps.sandguard.data.StoredProfile

/**
 * Profiles, saved logins and session defaults - everything a `sandguard://open`
 * link needs to have been set up beforehand.
 *
 * A FragmentActivity rather than a ComponentActivity because BiometricPrompt
 * needs one to attach its dialog to.
 */
class MainActivity : FragmentActivity() {

    /** The session countdown lives in a notification, so ask for it once. */
    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    /** The chosen language has to be in place before any resource is read. */
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(AppLocale.wrap(base))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        requestNotificationPermission()
        setContent {
            SandGuardTheme {
                MainScreen(onImportUri = ::importFromUri, onImportText = ::importFromText)
            }
        }
        // Only on a fresh start: a rotation must not import the same file twice.
        if (savedInstanceState == null) consumeIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeIntent(intent)
    }

    private fun requestNotificationPermission() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
    }

    /** A .conf opened from storage, shared as text, or carried in a link. */
    private fun consumeIntent(intent: Intent) {
        when (intent.action) {
            Intent.ACTION_VIEW -> {
                val data = intent.data
                when {
                    data == null -> Unit
                    data.scheme.equals(SandGuardLinkParser.SCHEME, ignoreCase = true) ->
                        importFromLink(data.toString())
                    else -> importFromUri(data)
                }
            }

            Intent.ACTION_SEND -> {
                val stream = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                val text = intent.getStringExtra(Intent.EXTRA_TEXT)
                when {
                    stream != null -> importFromUri(stream)
                    !text.isNullOrBlank() -> importFromText(text, null)
                }
            }
        }
    }

    private fun importFromUri(uri: Uri) {
        val profiles = SandGuardApp.from(this).profiles
        runCatching {
            profiles.import(profiles.readTextFrom(uri), profiles.displayNameOf(uri))
        }.report()
    }

    private fun importFromText(configText: String, name: String?) {
        val profiles = SandGuardApp.from(this).profiles
        runCatching { profiles.import(configText, name) }.report()
    }

    private fun importFromLink(link: String) {
        runCatching {
            val parsed = SandGuardLinkParser.parse(link) as? SandGuardLink.ImportProfile
                ?: throw IllegalArgumentException(getString(R.string.error_link_unknown_action))
            SandGuardApp.from(this).profiles.import(parsed.configText, parsed.name)
        }.report()
    }

    private fun Result<StoredProfile>.report() {
        val message = fold(
            onSuccess = { getString(R.string.import_added, it.name) },
            onFailure = { messageFor(it) },
        )
        Toast.makeText(this@MainActivity, message, Toast.LENGTH_LONG).show()
    }
}

private enum class MainTab(val labelRes: Int, val icon: ImageVector) {
    PROFILES(R.string.tab_profiles, Icons.Filled.Shield),
    BOOKMARKS(R.string.tab_bookmarks, Icons.Filled.Star),
    LOGINS(R.string.tab_logins, Icons.Filled.Key),
    SETTINGS(R.string.tab_settings, Icons.Filled.Settings),
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainScreen(
    onImportUri: (Uri) -> Unit,
    onImportText: (String, String?) -> Unit,
) {
    var tab by rememberSaveable { mutableStateOf(MainTab.PROFILES) }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        bottomBar = {
            NavigationBar(
                containerColor = sandGuardColors.navigation,
                modifier = Modifier.height(SandGuardSpec.navigationHeight),
            ) {
                for (entry in MainTab.entries) {
                    NavigationBarItem(
                        selected = tab == entry,
                        onClick = { tab = entry },
                        icon = { Icon(entry.icon, contentDescription = null, modifier = Modifier.size(22.dp)) },
                        label = {
                            Text(stringOf(entry.labelRes), style = MaterialTheme.typography.labelSmall)
                        },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.primary,
                            selectedTextColor = MaterialTheme.colorScheme.primary,
                            unselectedIconColor = sandGuardColors.faint,
                            unselectedTextColor = sandGuardColors.faint,
                            indicatorColor = androidx.compose.ui.graphics.Color.Transparent,
                        ),
                    )
                }
            }
        },
    ) { padding ->
        val content = Modifier.fillMaxSize().padding(padding)
        when (tab) {
            MainTab.PROFILES -> ProfilesTab(onImportUri, onImportText, content)
            MainTab.BOOKMARKS -> BookmarksTab(content)
            MainTab.LOGINS -> CredentialsTab(content)
            MainTab.SETTINGS -> SettingsTab(content)
        }
    }
}
