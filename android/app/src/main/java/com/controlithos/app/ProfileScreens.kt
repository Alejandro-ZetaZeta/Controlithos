package com.controlithos.app

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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

@Composable
fun MythPanel(
    modifier: Modifier = Modifier,
    accent: Color? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val palette = LocalPalette.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(palette.corner),
        color = palette.panel,
        contentColor = palette.text,
        shadowElevation = palette.shadow,
        border = BorderStroke(palette.borderWidth, accent ?: palette.line),
    ) {
        Column(modifier = Modifier.padding(16.dp), content = content)
    }
}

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
        contentPadding = androidx.compose.foundation.layout.PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Controlithos", style = MythTitle)
                    Spacer(Modifier.height(2.dp))
                    Text("Tus servidores, en calma y a la vista.", style = MythSmall)
                }
                TextButton(onClick = onSettings) {
                    Text("Ajustes", style = MythSmall.copy(color = MythCyan))
                }
                TextButton(onClick = { reloadKey++ }) {
                    Text("Actualizar", style = MythSmall.copy(color = MythMuted))
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        if (updateTag != null) {
            item {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSettings() },
                    shape = RoundedCornerShape(LocalPalette.current.corner),
                    color = MythCyan.copy(alpha = 0.16f),
                    border = BorderStroke(1.dp, MythCyan.copy(alpha = 0.6f)),
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Actualización $updateTag disponible", style = MythBody.copy(color = MythCyan), modifier = Modifier.weight(1f))
                        Text("Abrir Ajustes ›", style = MythSmall.copy(color = MythCyan))
                    }
                }
            }
        }
        item {
            Button(
                onClick = onAdd,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(containerColor = MythCyan, contentColor = MythOnAccent),
                shape = RoundedCornerShape(LocalPalette.current.corner),
            ) {
                Text("Añadir servidor", style = MythBody.copy(color = MythOnAccent))
            }
            Spacer(Modifier.height(6.dp))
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
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpen(p) },
                shape = RoundedCornerShape(18.dp),
                color = MythPanel,
                border = BorderStroke(1.dp, if (st?.error != null) MythCoral.copy(alpha = 0.65f) else MythLine),
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    GifAvatar(p.gifPath, p.name, 76.dp, ringColor = if (st?.error != null) MythCoral else MythAmber)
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
                                    "CPU ${fmt(live?.cpuPct)}%  ·  ${fmt(live?.maxTempC, 1, " °C")}  ·  RAM ${fmt(live?.memUsedPct)}%",
                                    style = MythDataSmall.copy(color = MythCyan),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        Spacer(Modifier.height(2.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                p.baseUrl.removePrefix("https://"),
                                style = MythSmall.copy(fontSize = 11.sp),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = { pendingDelete = p }) {
                                Text("Quitar", style = MythSmall.copy(color = MythMuted))
                            }
                        }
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
                }) { Text("Quitar", color = MythCoral) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("Cancelar") }
            },
            containerColor = MythPanel,
            titleContentColor = MythSeafoam,
            textContentColor = MythMuted,
        )
    }
}

@Composable
fun AddProfileScreen(
    store: ProfileStore,
    onSave: (ServerProfile) -> Unit,
    onCancel: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var baseUrl by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var showToken by remember { mutableStateOf(false) }
    var gifPath by remember { mutableStateOf<String?>(null) }
    var gifBusy by remember { mutableStateOf(false) }
    var formError by remember { mutableStateOf<String?>(null) }
    var testMessage by remember { mutableStateOf<String?>(null) }
    var testOk by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf(false) }

    val gifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                gifBusy = true
                formError = null
                try {
                    val newPath = withContext(Dispatchers.IO) { store.copyAvatarFromUri(uri) }
                    store.deleteAvatar(gifPath)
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
        Text("Nuevo servidor", style = MythTitle)
        Spacer(Modifier.height(4.dp))
        Text("Conéctate por Tailscale. El token se guarda cifrado en el teléfono.", style = MythSmall)
        Spacer(Modifier.height(20.dp))

        Row(verticalAlignment = Alignment.CenterVertically) {
            GifAvatar(gifPath, name.ifBlank { "M" }, 84.dp)
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                OutlinedButton(
                    onClick = { gifLauncher.launch("image/*") },
                    enabled = !gifBusy,
                    border = BorderStroke(1.dp, MythLine),
                ) {
                    Text(if (gifBusy) "Cargando…" else "Elegir GIF del perfil", style = MythSmall.copy(color = MythCyan))
                }
                if (gifPath != null) {
                    TextButton(onClick = {
                        store.deleteAvatar(gifPath)
                        gifPath = null
                    }) { Text("Quitar GIF", style = MythSmall) }
                }
            }
        }
        Spacer(Modifier.height(16.dp))

        OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("Nombre del servidor") },
            placeholder = { Text("MythosMaxims") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = baseUrl,
            onValueChange = { baseUrl = it; testMessage = null },
            label = { Text("URL de la API") },
            placeholder = { Text("https://mythosmaxims.tail2c3e30.ts.net:8443") },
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
                                testMessage = "Conexión correcta: ${info.name} · ${info.model} · API v${1}"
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
            ) { Text(if (testing) "Probando…" else "Probar conexión", style = MythSmall.copy(color = MythSeafoam)) }
            Button(
                onClick = {
                    val url = baseUrl.trim().trimEnd('/')
                    val tok = token.trim()
                    if (!url.startsWith("https://")) {
                        formError = "La URL debe empezar con https://"
                        return@Button
                    }
                    if (tok.isBlank()) {
                        formError = "Falta el token"
                        return@Button
                    }
                    onSave(
                        ServerProfile(
                            id = UUID.randomUUID().toString(),
                            name = name.trim().ifBlank { "Servidor" },
                            baseUrl = url,
                            token = tok,
                            gifPath = gifPath,
                        )
                    )
                },
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.buttonColors(containerColor = MythCyan, contentColor = MythOnAccent),
                shape = RoundedCornerShape(LocalPalette.current.corner),
            ) { Text("Guardar", style = MythBody.copy(color = MythOnAccent)) }
        }
        Spacer(Modifier.height(10.dp))
        TextButton(onClick = onCancel) { Text("Cancelar", style = MythSmall) }
    }
}
