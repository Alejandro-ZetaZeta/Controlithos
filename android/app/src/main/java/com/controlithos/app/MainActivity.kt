package com.controlithos.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) AlertService.reload(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent {
            ControlithosRoot()
        }
    }

    override fun onStart() {
        super.onStart()
        AlertService.start(this)
    }
}

@Composable
private fun ControlithosRoot() {
    val context = LocalContext.current.applicationContext
    val store = remember { ProfileStore(context) }
    var themeKey by remember { mutableStateOf(store.getSetting("theme", AppTheme.ABYSS.key)) }

    MythosTheme(themeKey) {
        MythSystemBars()
        MythBackdrop {
            ControlithosApp(
                store = store,
                themeKey = themeKey,
                onThemeChange = { key ->
                    store.setSetting("theme", key)
                    themeKey = key
                },
            )
        }
    }
}

@Composable
private fun SplashScreen() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Image(
                painter = painterResource(R.drawable.controlithos_logo),
                contentDescription = "Controlithos",
                modifier = Modifier.size(178.dp),
            )
            Spacer(Modifier.height(22.dp))
            Text("Controlithos", style = MythTitle.copy(fontSize = 34.sp))
            Spacer(Modifier.height(4.dp))
            Text(
                "Vigilancia de servidores",
                style = MythSmall.copy(color = MythMuted),
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(30.dp))
            CircularProgressIndicator(
                color = MythCyan,
                strokeWidth = 2.5.dp,
                modifier = Modifier.size(28.dp),
            )
            Spacer(Modifier.height(10.dp))
            Text("Cargando perfiles…", style = MythSmall.copy(fontSize = 11.sp))
        }
    }
}

@Composable
private fun ControlithosApp(
    store: ProfileStore,
    themeKey: String,
    onThemeChange: (String) -> Unit,
) {
    val context = LocalContext.current.applicationContext
    var profiles by remember { mutableStateOf(store.loadAll()) }
    var selected by remember { mutableStateOf<ServerProfile?>(null) }
    var adding by remember { mutableStateOf(false) }
    var settingsOpen by remember { mutableStateOf(false) }
    var showSplash by rememberSaveable { mutableStateOf(true) }
    var latestRelease by remember { mutableStateOf<ReleaseInfo?>(null) }

    LaunchedEffect(Unit) {
        delay(1200)
        showSplash = false
    }

    LaunchedEffect(showSplash) {
        if (!showSplash) {
            val current = UpdateManager.currentVersion(context)
            latestRelease = withContext(Dispatchers.IO) {
                runCatching { UpdateManager.checkLatest() }
                    .getOrNull()
                    ?.takeIf { UpdateManager.isNewer(it.tag, current) }
            }
        }
    }

    if (showSplash) {
        SplashScreen()
        return
    }

    BackHandler(enabled = selected != null || adding || settingsOpen) {
        when {
            adding -> adding = false
            settingsOpen -> settingsOpen = false
            selected != null -> selected = null
        }
    }

    when {
        settingsOpen -> {
            SettingsScreen(
                store = store,
                themeKey = themeKey,
                onThemeChange = onThemeChange,
                onBack = { settingsOpen = false },
                initialUpdate = latestRelease,
            )
        }
        selected != null -> {
            val p = selected!!
            DashboardScreen(
                profile = p,
                onBack = { selected = null },
            )
        }
        adding -> {
            AddProfileScreen(
                store = store,
                onSave = { profile ->
                    val updated = profiles + profile
                    store.saveAll(updated)
                    profiles = updated
                    adding = false
                    selected = profile
                    AlertService.reload(context)
                },
                onCancel = { adding = false },
            )
        }
        else -> {
            ProfileListScreen(
                profiles = profiles,
                onOpen = { selected = it },
                onAdd = { adding = true },
                onDelete = { p ->
                    store.deleteAvatar(p.gifPath)
                    val updated = profiles.filterNot { it.id == p.id }
                    store.saveAll(updated)
                    profiles = updated
                    AlertService.reload(context)
                },
                onSettings = { settingsOpen = true },
                updateTag = latestRelease?.tag,
            )
        }
    }
}
