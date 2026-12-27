package com.controlithos.app

import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.res.painterResource
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

@Composable
fun SettingsScreen(
    store: ProfileStore,
    themeKey: String,
    onThemeChange: (String) -> Unit,
    onBack: () -> Unit,
    initialUpdate: ReleaseInfo? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val mainHandler = remember { Handler(Looper.getMainLooper()) }
    val currentVersion = remember { UpdateManager.currentVersion(context) }
    var updateInfo by remember { mutableStateOf(initialUpdate) }
    var checking by remember { mutableStateOf(false) }
    var checkMessage by remember { mutableStateOf<String?>(null) }
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(0) }
    var downloadedFile by remember { mutableStateOf<File?>(null) }
    var installMessage by remember { mutableStateOf<String?>(null) }
    var canInstall by remember { mutableStateOf(UpdateManager.canInstallPackages(context)) }

    val checkForUpdates: () -> Unit = {
        if (!checking) {
            scope.launch {
                checking = true
                checkMessage = null
                installMessage = null
                try {
                    val info = withContext(Dispatchers.IO) { UpdateManager.checkLatest() }
                    if (UpdateManager.isNewer(info.tag, currentVersion)) {
                        updateInfo = info
                        checkMessage = null
                    } else {
                        updateInfo = null
                        checkMessage = "Estás al día · v$currentVersion"
                    }
                } catch (e: Exception) {
                    checkMessage = e.message ?: "No se pudo consultar GitHub"
                } finally {
                    checking = false
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        if (initialUpdate == null) checkForUpdates()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver", tint = MythCyan)
            }
            Spacer(Modifier.width(4.dp))
            Text("Ajustes", style = MythTitle)
        }
        Text("Apariencia, actualizaciones y datos de la app", style = MythSmall)

        MythPanel(modifier = Modifier.fillMaxWidth()) {
            Text("Tema de la app", style = MythSection)
            Spacer(Modifier.height(3.dp))
            Text("Elige el aspecto general. El predeterminado es Abismo.", style = MythSmall)
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (theme in AppTheme.entries) {
                    ThemePreviewCard(
                        theme = theme,
                        selected = theme.key == themeKey,
                        onClick = { onThemeChange(theme.key) },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Text(AppTheme.fromKey(themeKey).description, style = MythSmall)
        }

        MythPanel(modifier = Modifier.fillMaxWidth(), accent = MythCyan.copy(alpha = 0.45f)) {
            Text("Actualizaciones", style = MythSection)
            Spacer(Modifier.height(3.dp))
            Text("Versión instalada: v$currentVersion", style = MythSmall)
            Spacer(Modifier.height(8.dp))
            if (checking) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        color = MythCyan,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Consultando GitHub…", style = MythSmall)
                }
            } else {
                OutlinedButton(
                    onClick = checkForUpdates,
                    border = BorderStroke(1.dp, MythLine),
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, tint = MythCyan, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Buscar actualización", style = MythSmall.copy(color = MythCyan))
                }
            }
            if (checkMessage != null) {
                Spacer(Modifier.height(6.dp))
                Text(checkMessage ?: "", style = MythSmall.copy(color = MythCyan))
            }
            val info = updateInfo
            if (info != null) {
                Spacer(Modifier.height(8.dp))
                Text("Nueva versión ${info.tag} disponible", style = MythBody.copy(color = MythCyan))
                if (info.name.isNotBlank()) {
                    Text(info.name, style = MythSmall)
                }
                if (info.notes.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        info.notes.trim(),
                        style = MythSmall,
                        maxLines = 7,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(10.dp))
                if (downloading) {
                    val frac = (progress / 100f).coerceIn(0.02f, 1f)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .background(MythLine, RoundedCornerShape(4.dp)),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(frac)
                                .height(8.dp)
                                .background(MythCyan, RoundedCornerShape(4.dp)),
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("Descargando… $progress%", style = MythSmall)
                } else {
                    val file = downloadedFile
                    MythPrimaryButton(
                        onClick = {
                            if (file == null) {
                                scope.launch {
                                    downloading = true
                                    progress = 0
                                    installMessage = null
                                    try {
                                        val downloaded = withContext(Dispatchers.IO) {
                                            UpdateManager.downloadApk(context, info) { pct ->
                                                mainHandler.post { progress = pct }
                                            }
                                        }
                                        downloadedFile = downloaded
                                        downloading = false
                                        canInstall = UpdateManager.canInstallPackages(context)
                                        if (canInstall) {
                                            UpdateManager.installApk(context, downloaded)
                                        } else {
                                            installMessage = "Permite instalar apps desconocidas para Controlithos y vuelve a pulsar Instalar."
                                        }
                                    } catch (e: Exception) {
                                        downloading = false
                                        installMessage = e.message ?: "No se pudo descargar el APK"
                                    }
                                }
                            } else {
                                canInstall = UpdateManager.canInstallPackages(context)
                                if (canInstall) {
                                    UpdateManager.installApk(context, file)
                                } else {
                                    UpdateManager.openInstallPermissionSettings(context)
                                    installMessage = "Activa \"Permitir desde esta fuente\" y vuelve a pulsar Instalar actualización."
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            painter = painterResource(if (file == null) R.drawable.ic_download else R.drawable.ic_stat_controlithos),
                            contentDescription = null,
                            tint = MythOnAccent,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (file == null) "Descargar e instalar" else "Instalar actualización",
                            style = MythBody.copy(color = MythOnAccent, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
                        )
                    }
                    if (file != null && !canInstall) {
                        Spacer(Modifier.height(6.dp))
                        OutlinedButton(
                            onClick = {
                                UpdateManager.openInstallPermissionSettings(context)
                            },
                            border = BorderStroke(1.dp, MythLine),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Permitir instalar apps desconocidas", style = MythSmall.copy(color = MythCyan))
                        }
                    }
                }
                if (installMessage != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(installMessage ?: "", style = MythSmall.copy(color = MythAmber))
                }
            }
        }

        MythPanel(modifier = Modifier.fillMaxWidth()) {
            Text("Segundo plano", style = MythSection)
            Spacer(Modifier.height(4.dp))
            Text(
                "Las alertas nativas se reciben con un servicio en primer plano conectado por SSE a cada servidor. " +
                    "Necesita Tailscale activo; si Android restringe la batería, desactiva la optimización para Controlithos.",
                style = MythSmall,
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = {
                    val intent = Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:${context.packageName}"),
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                },
                border = BorderStroke(1.dp, MythLine),
            ) {
                Icon(Icons.Default.Settings, contentDescription = null, tint = MythCyan, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text("Abrir ajustes de la app", style = MythSmall.copy(color = MythCyan))
            }
        }

        MythPanel(modifier = Modifier.fillMaxWidth()) {
            Text("Datos en el teléfono", style = MythSection)
            Spacer(Modifier.height(4.dp))
            Text(
                "Perfiles, tema y ajustes se guardan en SQLite (controlithos.db). " +
                    "Los tokens siguen cifrados con AES-256-GCM y AndroidKeyStore; los GIFs son archivos privados. " +
                    "El historial y las alertas viven en el servidor.",
                style = MythSmall,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Tema guardado: ${AppTheme.fromKey(store.getSetting("theme", AppTheme.ABYSS.key)).label}",
                style = MythSmall.copy(fontSize = 11.sp),
            )
        }
    }
}

@Composable
private fun ThemePreviewCard(
    theme: AppTheme,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = themePalette(theme)
    val outerShape = RoundedCornerShape(20.dp)
    val innerCorner = when (theme) {
        AppTheme.GLASS -> 14.dp
        AppTheme.AERO -> 10.dp
        AppTheme.ABYSS -> 7.dp
    }
    Column(
        modifier = modifier
            .clip(outerShape)
            .background(if (selected) MythCyan.copy(alpha = 0.12f) else Color.Transparent)
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) MythCyan else MythLine.copy(alpha = 0.55f),
                shape = outerShape,
            )
            .clickable { onClick() }
            .padding(7.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(96.dp)
                .clip(RoundedCornerShape(15.dp))
                .background(Brush.linearGradient(p.gradient)),
        ) {
            if (p.decor == 2) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp)
                        .size(22.dp)
                        .background(Color.White.copy(alpha = 0.35f), CircleShape),
                )
            }
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(horizontal = 11.dp)
                    .fillMaxWidth()
                    .height(42.dp)
                    .clip(RoundedCornerShape(innerCorner))
                    .background(Brush.verticalGradient(p.panelGradient))
                    .border(1.dp, p.panelBorder.copy(alpha = 0.75f), RoundedCornerShape(innerCorner)),
            ) {
                Column(
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(horizontal = 8.dp),
                ) {
                    Box(
                        Modifier
                            .width(28.dp)
                            .height(4.dp)
                            .background(p.text.copy(alpha = 0.88f), RoundedCornerShape(2.dp)),
                    )
                    Spacer(Modifier.height(5.dp))
                    Box(
                        Modifier
                            .width(18.dp)
                            .height(3.dp)
                            .background(p.accent, RoundedCornerShape(2.dp)),
                    )
                }
            }
            if (selected) {
                Box(
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp)
                        .size(22.dp)
                        .background(MythCyan, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Default.Check,
                        contentDescription = "Tema seleccionado",
                        tint = MythOnAccent,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
        }
        Spacer(Modifier.height(7.dp))
        Text(
            theme.label,
            style = MythSmall.copy(color = MythSeafoam, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold),
            maxLines = 1,
        )
        Text(
            when (theme) {
                AppTheme.ABYSS -> "Predeterminado"
                AppTheme.GLASS -> "Liquid glass"
                AppTheme.AERO -> "Frutiger"
            },
            style = MythSmall.copy(fontSize = 9.sp),
            maxLines = 1,
        )
    }
}
