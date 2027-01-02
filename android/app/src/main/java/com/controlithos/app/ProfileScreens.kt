package com.controlithos.app

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID

fun fmt(v: Double?, decimals: Int = 1, suffix: String = ""): String {
    if (v == null) return "n/d"
    return String.format(Locale.US, "%.${decimals}f%s", v, suffix)
}

private data class CardStatus(
    val loading: Boolean = false,
    val status: StatusData? = null,
    val error: String? = null,
)

@Composable
fun ProfileListScreen(
    profiles: List<ServerProfile>,
    onOpen: (ServerProfile) -> Unit,
    onAdd: () -> Unit,
    onEdit: (ServerProfile) -> Unit,
    onDelete: (ServerProfile) -> Unit,
    onSettings: () -> Unit,
    updateTag: String? = null,
) {
    val statuses = remember { mutableStateMapOf<String, CardStatus>() }
    var pendingDelete by remember { mutableStateOf<ServerProfile?>(null) }
    var reloadKey by remember { mutableStateOf(0) }

    LaunchedEffect(profiles, reloadKey) {
        statuses.clear()
        coroutineScope {
            for (p in profiles) {
                statuses[p.id] = CardStatus(loading = true)
                launch {
                    val result = withContext(Dispatchers.IO) {
                        runCatching {
                            parseStatus(ApiClient(p.baseUrl, p.token).getObject("/api/v1/status"))
                        }
                    }
                    statuses[p.id] = result.fold(
                        onSuccess = { CardStatus(status = it) },
                        onFailure = { CardStatus(error = it.message ?: "sin conexión") },
                    )
                }
            }
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding(),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Controlithos", style = MythTitle)
                    Spacer(Modifier.height(2.dp))
                    Text("Tus servidores, en calma y a la vista.", style = MythSmall)
                }
                IconButton(onClick = { reloadKey++ }) {
                    Icon(Icons.Default.Refresh, contentDescription = "Actualizar servidores", tint = MythMuted)
                }
                IconButton(onClick = onSettings) {
                    Icon(Icons.Default.Settings, contentDescription = "Ajustes", tint = MythCyan)
                }
            }
            Spacer(Modifier.height(6.dp))
        }
        if (updateTag != null) {
            item {
                MythPanel(
                    modifier = Modifier.fillMaxWidth(),
                    accent = MythCyan.copy(alpha = 0.65f),
                    contentPadding = 12.dp,
                    onClick = onSettings,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Info, contentDescription = null, tint = MythCyan, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "Actualización $updateTag disponible",
                            style = MythBody.copy(color = MythCyan, fontWeight = FontWeight.SemiBold),
                            modifier = Modifier.weight(1f),
                        )
                        Text("Abrir Ajustes", style = MythSmall.copy(color = MythCyan))
                    }
                }
            }
        }
        item {
            MythPrimaryButton(
                onClick = onAdd,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Default.Add, contentDescription = null, tint = MythOnAccent, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Añadir servidor", style = MythBody.copy(color = MythOnAccent, fontWeight = FontWeight.SemiBold))
            }
        }
        if (profiles.isEmpty()) {
            item {
                MythPanel(modifier = Modifier.fillMaxWidth()) {
                    Text("Aún no hay servidores", style = MythSection)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Añade tu primer servidor con su URL de Tailscale y su token. " +
                            "Cada perfil puede tener su propio GIF y guarda sus métricas por separado. " +
                            "Las alertas se reciben de forma nativa con la vigilancia en segundo plano.",
                        style = MythSmall,
                    )
                }
            }
        }
        items(profiles, key = { it.id }) { p ->
            val st = statuses[p.id]
            MythPanel(
                modifier = Modifier.fillMaxWidth(),
                accent = if (st?.error != null) MythCoral.copy(alpha = 0.65f) else null,
                contentPadding = 14.dp,
                onClick = { onOpen(p) },
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    GifAvatar(p.gifPath, p.name, 72.dp, ringColor = if (st?.error != null) MythCoral else null)
                    Spacer(Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(p.name, style = MythSection, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(3.dp))
                        when {
                            st == null || st.loading -> Text("Consultando…", style = MythSmall)
                            st.error != null -> Text(
                                "Sin conexión: ${st.error}",
                                style = MythSmall.copy(color = MythCoral),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            else -> {
                                val info = st.status?.info
                                val live = st.status?.latest
                                Text(
                                    listOfNotNull(info?.model, info?.os).filter { it.isNotBlank() }.joinToString(" · ")
                                        .ifBlank { "En línea" },
                                    style = MythSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "CPU ${fmt(live?.cpuPct)}% · ${fmt(live?.maxTempC, 1, " °C")} · RAM ${fmt(live?.memUsedPct)}%",
                                    style = MythDataSmall.copy(color = MythCyan, fontSize = 12.sp),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            p.baseUrl.removePrefix("https://"),
                            style = MythSmall.copy(fontSize = 11.sp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    IconButton(onClick = { onEdit(p) }) {
                        Icon(Icons.Default.Edit, contentDescription = "Editar servidor", tint = MythCyan)
                    }
                    IconButton(onClick = { pendingDelete = p }) {
                        Icon(Icons.Default.Delete, contentDescription = "Quitar servidor", tint = MythMuted)
                    }
                }
            }
        }
    }

    pendingDelete?.let { p ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("¿Quitar ${p.name}?", style = MythSection) },
            text = { Text("Se borrarán el perfil y su GIF de este teléfono. El servidor no se toca.", style = MythSmall) },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    onDelete(p)
                }) {
                    Icon(Icons.Default.Delete, contentDescription = null, tint = MythCoral, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Quitar", color = MythCoral)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("Cancelar") }
            },
            containerColor = LocalPalette.current.panel,
            titleContentColor = MythSeafoam,
            textContentColor = MythMuted,
        )
    }
}

@Composable
fun ProfileFormScreen(
    store: ProfileStore,
    initial: ServerProfile?,
    onSave: (ServerProfile) -> Unit,
    onCancel: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val editing = initial != null
    val originalGif = remember(initial?.id) { initial?.gifPath }
    var name by remember(initial?.id) { mutableStateOf(initial?.name ?: "") }
    var baseUrl by remember(initial?.id) { mutableStateOf(initial?.baseUrl ?: "") }
    var token by remember(initial?.id) { mutableStateOf(initial?.token ?: "") }
    var showToken by remember { mutableStateOf(false) }
    var gifPath by remember(initial?.id) { mutableStateOf(initial?.gifPath) }
    var tempGif by remember { mutableStateOf<String?>(null) }
    var saved by remember { mutableStateOf(false) }
    var gifBusy by remember { mutableStateOf(false) }
    var formError by remember { mutableStateOf<String?>(null) }
    var testMessage by remember { mutableStateOf<String?>(null) }
    var testOk by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }

    // Si se sale sin guardar, se borra solo el GIF nuevo temporal; el original no se toca.
    DisposableEffect(Unit) {
        onDispose {
            if (!saved) {
                tempGif?.let { store.deleteAvatar(it) }
            }
        }
    }

    val gifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                gifBusy = true
                formError = null
                try {
                    val newPath = withContext(Dispatchers.IO) { store.copyAvatarFromUri(uri) }
                    val previousTemp = tempGif
                    if (previousTemp != null && previousTemp != originalGif) {
                        store.deleteAvatar(previousTemp)
                    }
                    tempGif = newPath
                    gifPath = newPath
                } catch (e: Exception) {
                    formError = e.message ?: "No se pudo cargar el GIF"
                } finally {
                    gifBusy = false
                }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onCancel) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver", tint = MythCyan)
            }
            Spacer(Modifier.width(4.dp))
            Text(if (editing) "Editar servidor" else "Nuevo servidor", style = MythTitle)
        }
        Spacer(Modifier.height(4.dp))
        Text(
            if (editing) "Cambia el GIF, el nombre o la conexión sin borrar el perfil."
            else "Conéctate por Tailscale. El token se guarda cifrado en el teléfono.",
            style = MythSmall,
        )
        Spacer(Modifier.height(18.dp))

        MythPanel(modifier = Modifier.fillMaxWidth()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                GifAvatar(gifPath, name.ifBlank { "M" }, 84.dp)
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    OutlinedButton(
                        onClick = { gifLauncher.launch("image/*") },
                        enabled = !gifBusy,
                        border = BorderStroke(1.dp, MythLine),
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null, tint = MythCyan, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            when {
                                gifBusy -> "Cargando…"
                                gifPath != null -> "Cambiar GIF del perfil"
                                else -> "Elegir GIF del perfil"
                            },
                            style = MythSmall.copy(color = MythCyan),
                        )
                    }
                    if (gifPath != null) {
                        TextButton(onClick = {
                            val pending = tempGif
                            if (pending != null && pending != originalGif) {
                                store.deleteAvatar(pending)
                            }
                            tempGif = null
                            gifPath = null
                        }) {
                            Icon(Icons.Default.Close, contentDescription = null, tint = MythMuted, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Quitar GIF", style = MythSmall)
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))

        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("Nombre del servidor") },
            placeholder = { Text("Mi servidor") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = baseUrl,
            onValueChange = { baseUrl = it; testMessage = null },
            label = { Text("URL de la API") },
            placeholder = { Text("https://servidor.tailnet.ts.net:8443") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = token,
            onValueChange = { token = it; testMessage = null },
            label = { Text("Token") },
            singleLine = true,
            visualTransformation = if (showToken) VisualTransformation.None else PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )
        TextButton(onClick = { showToken = !showToken }) {
            Text(if (showToken) "Ocultar token" else "Mostrar token", style = MythSmall)
        }

        if (testMessage != null) {
            Text(
                testMessage!!,
                style = MythSmall.copy(color = if (testOk) MythCyan else MythCoral),
                modifier = Modifier.padding(vertical = 4.dp),
            )
        }
        if (formError != null) {
            Text(formError!!, style = MythSmall.copy(color = MythCoral))
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(
                onClick = {
                    val url = baseUrl.trim().trimEnd('/')
                    val tok = token.trim()
                    if (!url.startsWith("https://")) {
                        testOk = false
                        testMessage = "La URL debe empezar con https://"
                        return@OutlinedButton
                    }
                    if (tok.isBlank()) {
                        testOk = false
                        testMessage = "Falta el token"
                        return@OutlinedButton
                    }
                    scope.launch {
                        testing = true
                        testMessage = null
                        val result = withContext(Dispatchers.IO) {
                            runCatching { parseInfo(ApiClient(url, tok).getObject("/api/v1/info")) }
                        }
                        testing = false
                        result.fold(
                            onSuccess = { info ->
                                if (name.isBlank()) name = info.name.ifBlank { "Servidor" }
                                testOk = true
                                testMessage = "Conexión correcta: ${info.name} · ${info.model}"
                            },
                            onFailure = { e ->
                                testOk = false
                                testMessage = e.message ?: "No se pudo conectar"
                            },
                        )
                    }
                },
                enabled = !testing,
                modifier = Modifier.weight(1f),
                border = BorderStroke(1.dp, MythLine),
            ) {
                Icon(Icons.Default.Search, contentDescription = null, tint = MythSeafoam, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (testing) "Probando…" else "Probar", style = MythSmall.copy(color = MythSeafoam))
            }
            MythPrimaryButton(
                onClick = {
                    val url = baseUrl.trim().trimEnd('/')
                    val tok = token.trim()
                    if (!url.startsWith("https://")) {
                        formError = "La URL debe empezar con https://"
                        return@MythPrimaryButton
                    }
                    if (tok.isBlank()) {
                        formError = "Falta el token"
                        return@MythPrimaryButton
                    }
                    val finalGif = gifPath
                    if (originalGif != null && originalGif != finalGif) {
                        store.deleteAvatar(originalGif)
                    }
                    saved = true
                    tempGif = null
                    onSave(
                        ServerProfile(
                            id = initial?.id ?: UUID.randomUUID().toString(),
                            name = name.trim().ifBlank { "Servidor" },
                            baseUrl = url,
                            token = tok,
                            gifPath = finalGif,
                        )
                    )
                },
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Default.Check, contentDescription = null, tint = MythOnAccent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (editing) "Guardar cambios" else "Guardar", style = MythBody.copy(color = MythOnAccent, fontWeight = FontWeight.SemiBold))
            }
        }
    }
}
