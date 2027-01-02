package com.controlithos.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    private val pendingProfileId = mutableStateOf<String?>(null)

    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) AlertService.reload(this)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingProfileId.value = intent?.getStringExtra(EXTRA_PROFILE_ID)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent {
            ControlithosRoot(
                openProfileId = pendingProfileId.value,
                onOpenProfileConsumed = { pendingProfileId.value = null },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val id = intent.getStringExtra(EXTRA_PROFILE_ID) ?: return
        pendingProfileId.value = id
    }

    override fun onStart() {
        super.onStart()
        AlertService.start(this)
    }

    companion object {
        const val EXTRA_PROFILE_ID = "com.controlithos.app.extra.PROFILE_ID"
    }
}

@Composable
private fun ControlithosRoot(
    openProfileId: String? = null,
    onOpenProfileConsumed: () -> Unit = {},
) {
    val context = LocalContext.current.applicationContext
    val store = remember { ProfileStore(context) }
    var themeKey by remember { mutableStateOf(store.getSetting("theme", AppTheme.ABYSS.key)) }

    MythosTheme(themeKey) {
        MythSystemBars()
        MythBackdrop {
            ControlithosApp(
                store = store,
                themeKey = themeKey,
                openProfileId = openProfileId,
                onOpenProfileConsumed = onOpenProfileConsumed,
                onThemeChange = { key ->
                    store.setSetting("theme", key)
                    themeKey = key
                    WidgetUpdater.requestRedraw(context)
                },
            )
        }
    }
}

@Composable
private fun SplashScreen(ready: Boolean, onFinished: () -> Unit) {
    val brand = "Controlithos"
    val iconReveal = remember { Animatable(0f) }
    val titleReveal = remember { Animatable(0f) }
    val taglineReveal = remember { Animatable(0f) }
    var animationDone by remember { mutableStateOf(false) }

    // Orden: icono -> titulo letra por letra -> (spinner solo si aun falta cargar).
    LaunchedEffect(Unit) {
        iconReveal.animateTo(1f, animationSpec = tween(durationMillis = 280, easing = FastOutSlowInEasing))
        titleReveal.animateTo(1f, animationSpec = tween(durationMillis = 920, easing = FastOutSlowInEasing))
        taglineReveal.animateTo(1f, animationSpec = tween(durationMillis = 300, easing = FastOutSlowInEasing))
        animationDone = true
    }

    LaunchedEffect(animationDone, ready) {
        if (animationDone && ready) onFinished()
    }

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
                modifier = Modifier
                    .size(178.dp)
                    .graphicsLayer {
                        alpha = iconReveal.value
                        val scale = 0.82f + 0.18f * iconReveal.value
                        scaleX = scale
                        scaleY = scale
                        translationY = (1f - iconReveal.value) * 18f
                    },
            )
            Spacer(Modifier.height(22.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                brand.forEachIndexed { index, char ->
                    val charProgress = ((titleReveal.value * brand.length) - index).coerceIn(0f, 1f)
                    Text(
                        text = char.toString(),
                        style = MythTitle.copy(fontSize = 34.sp),
                        modifier = Modifier.graphicsLayer {
                            alpha = charProgress
                            translationY = (1f - charProgress) * 26f
                        },
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "Vigilancia de servidores",
                style = MythSmall.copy(color = MythMuted),
                textAlign = TextAlign.Center,
                modifier = Modifier.graphicsLayer { alpha = taglineReveal.value },
            )
            if (animationDone && !ready) {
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
}

@Composable
private fun ControlithosApp(
    store: ProfileStore,
    themeKey: String,
    openProfileId: String?,
    onOpenProfileConsumed: () -> Unit,
    onThemeChange: (String) -> Unit,
) {
    val context = LocalContext.current.applicationContext
    var profiles by remember { mutableStateOf<List<ServerProfile>?>(null) }
    var selected by remember { mutableStateOf<ServerProfile?>(null) }
    var adding by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<ServerProfile?>(null) }
    var settingsOpen by remember { mutableStateOf(false) }
    var showSplash by rememberSaveable { mutableStateOf(true) }
    var latestRelease by remember { mutableStateOf<ReleaseInfo?>(null) }

    LaunchedEffect(Unit) {
        profiles = withContext(Dispatchers.IO) { store.loadAll() }
    }

    LaunchedEffect(profiles, openProfileId) {
        val id = openProfileId ?: return@LaunchedEffect
        val loaded = profiles ?: return@LaunchedEffect
        val target = loaded.firstOrNull { it.id == id }
        if (target != null) {
            settingsOpen = false
            adding = false
            editing = null
            selected = target
        }
        onOpenProfileConsumed()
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

    val loadedProfiles = profiles
    if (showSplash || loadedProfiles == null) {
        SplashScreen(
            ready = loadedProfiles != null,
            onFinished = { showSplash = false },
        )
        return
    }

    BackHandler(enabled = selected != null || adding || editing != null || settingsOpen) {
        when {
            editing != null -> editing = null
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
            ProfileFormScreen(
                store = store,
                initial = null,
                onSave = { profile ->
                    val updated = loadedProfiles + profile
                    store.saveAll(updated)
                    profiles = updated
                    adding = false
                    selected = profile
                    AlertService.reload(context)
                    WidgetUpdater.requestRefresh(context)
                },
                onCancel = { adding = false },
            )
        }
        editing != null -> {
            val current = editing!!
            ProfileFormScreen(
                store = store,
                initial = current,
                onSave = { updatedProfile ->
                    val updated = loadedProfiles.map {
                        if (it.id == updatedProfile.id) updatedProfile else it
                    }
                    store.saveAll(updated)
                    profiles = updated
                    editing = null
                    AlertService.reload(context)
                    WidgetUpdater.requestRedraw(context)
                },
                onCancel = { editing = null },
            )
        }
        else -> {
            ProfileListScreen(
                profiles = loadedProfiles,
                onOpen = { selected = it },
                onAdd = { adding = true },
                onEdit = {
                    editing = it
                    adding = false
                },
                onDelete = { p ->
                    store.deleteAvatar(p.gifPath)
                    val updated = loadedProfiles.filterNot { it.id == p.id }
                    store.saveAll(updated)
                    profiles = updated
                    AlertService.reload(context)
                    WidgetUpdater.requestRedraw(context)
                },
                onSettings = { settingsOpen = true },
                updateTag = latestRelease?.tag,
            )
        }
    }
}
