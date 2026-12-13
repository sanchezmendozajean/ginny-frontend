package com.ginny.frontend.ui.screens.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import com.ginny.frontend.ui.screens.games.DialogTitle
import com.ginny.frontend.ui.screens.games.DialogCard
import androidx.compose.ui.Alignment
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.activity.compose.BackHandler
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ginny.frontend.R
import com.ginny.frontend.emulation.CoreScanResult
import com.ginny.frontend.emulation.InternalCores
import com.ginny.frontend.ui.components.settings.GinnyButton
import com.ginny.frontend.ui.components.settings.LocalSettingsNav
import com.ginny.frontend.ui.components.settings.SettingsDivider
import com.ginny.frontend.ui.components.settings.SettingsGroup
import com.ginny.frontend.ui.components.settings.SettingsRow
import com.ginny.frontend.ui.components.settings.SettingsStackedRow
import com.ginny.frontend.ui.theme.GinnyFont
import com.ginny.frontend.ui.theme.GinnyThemes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.util.Date

/**
 * Sección Cores: los cores de la emulación integrada, que **no vienen en el APK**. Cada uno se descarga (del buildbot de
 * libretro) o se importa desde una carpeta, y así se actualiza sin esperar una versión nueva de Ginny. Importar **copia**
 * los archivos a la carpeta privada de la app (Android no deja cargar código nativo desde el almacenamiento compartido);
 * la carpeta elegida no se vuelve a leer. «Quitar» borra el core instalado.
 */
@Composable
fun CoresOptions(viewModel: SettingsViewModel) {
    val repo = viewModel.coreRepository
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    var scanning by remember { mutableStateOf(false) }
    var scan by remember { mutableStateOf<CoreScanResult?>(null) }
    var downloading by remember { mutableStateOf<String?>(null) }
    var exportStatus by remember { mutableStateOf<String?>(null) }
    var importNotice by remember { mutableStateOf<String?>(null) }
    var busyCore by remember { mutableStateOf<String?>(null) }
    // Un fallo (p. ej. sin internet) sale en un diálogo: un texto suelto en la lista pasaría desapercibido.
    var failure by remember { mutableStateOf<Pair<String, String>?>(null) }

    val nav = LocalSettingsNav.current

    // El resultado de revisar o descargar sale en un diálogo encima de todo (si fuera un bloque al final de la lista,
    // pasaría desapercibido).
    val overlayHost = LocalSettingsOverlay.current
    val shownScan = scan
    val shownFailure = failure
    DisposableEffect(shownScan, shownFailure, overlayHost) {
        if (shownFailure != null && overlayHost != null) {
            overlayHost.show {
                CoreMessageDialog(title = shownFailure.first, message = shownFailure.second, onClose = { failure = null })
            }
        } else if (shownScan != null && overlayHost != null) {
            overlayHost.show {
                CoreScanDialog(
                    result = shownScan,
                    onCancel = { repo.discard(); scan = null; importNotice = "Importación cancelada." },
                    onImport = {
                        scope.launch {
                            val count = shownScan.found.size
                            withContext(Dispatchers.IO) { repo.import(shownScan.found) }
                            scan = null
                            refresh++
                            importNotice = "Listo: $count ${if (count == 1) "core importado" else "cores importados"}."
                            nav?.scroll?.animateScrollTo(0) // arriba, donde cada core muestra su fecha de importación
                        }
                    },
                )
            }
        }
        onDispose { overlayHost?.hide() }
    }

    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            scanning = true
            scan = null
            scope.launch {
                scan = withContext(Dispatchers.IO) { repo.scan(context, uri) }
                scanning = false
            }
        }
    }

    val pickExportFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            exportStatus = "Exportando..."
            scope.launch {
                val result = withContext(Dispatchers.IO) { repo.export(context, uri) }
                exportStatus = if (result != null) {
                    "Listo: ${result.first} (${result.second} ${if (result.second == 1) "core" else "cores"})."
                } else {
                    "No se pudo guardar el .zip en esa carpeta. Elige otra."
                }
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        SettingsGroup("Cores integrados") {
            InternalCores.all.forEachIndexed { index, core ->
                if (index > 0) SettingsDivider()
                val origin = remember(refresh) { repo.origin(core) }
                SettingsRow(
                    title = core.displayName,
                    subtitle = if (origin != null) {
                        "Instalado el ${DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(origin.importedAtMillis))} · " +
                            "SHA ${origin.sha256.take(8)} · ${origin.sourceName}"
                    } else {
                        "No instalado · descarga unos ${core.approxSizeMb} MB"
                    },
                ) {
                    if (origin != null) {
                        GinnyButton("Quitar", onClick = { repo.remove(core); refresh++ })
                        Spacer(Modifier.width(12.dp))
                        Icon(
                            painter = painterResource(R.drawable.ic_check),
                            contentDescription = "Instalado",
                            tint = GinnyThemes.current.accent,
                            modifier = Modifier.size(22.dp),
                        )
                    } else {
                        GinnyButton(
                            text = if (busyCore == core.id) "Descargando..." else "Descargar",
                            primary = true,
                            enabled = busyCore == null && downloading == null,
                            onClick = {
                                busyCore = core.id
                                importNotice = null
                                scope.launch {
                                    val error = withContext(Dispatchers.IO) { repo.installFromBuildbot(core) }
                                    busyCore = null
                                    refresh++
                                    if (error != null) failure = "Descarga fallida" to "${core.displayName}: $error"
                                    else importNotice = "${core.displayName} instalado."
                                }
                            },
                        )
                    }
                }
            }
        }

        SettingsGroup("Actualizar cores") {
            importNotice?.let { notice ->
                Text(
                    text = notice,
                    fontFamily = GinnyFont, fontWeight = FontWeight.ExtraBold, fontSize = 13.sp,
                    color = GinnyThemes.current.accent,
                    modifier = Modifier.padding(top = 12.dp),
                )
                SettingsDivider()
            }
            SettingsStackedRow(
                title = "Descargar cores",
                subtitle = "Baja la última versión de cada core del buildbot oficial de libretro (necesita internet). " +
                    "Antes de aplicarla verás qué se encontró.",
            ) {
                GinnyButton(
                    text = downloading ?: "Descargar cores",
                    enabled = downloading == null && !scanning,
                    onClick = {
                        scan = null
                        importNotice = null
                        downloading = "Descargando..."
                        scope.launch {
                            scan = withContext(Dispatchers.IO) {
                                repo.download { core, done, total -> downloading = "Descargando ${core.displayName} (${done + 1}/$total)..." }
                            }
                            downloading = null
                        }
                    },
                )
            }
            SettingsDivider()
            SettingsStackedRow(
                title = "Importar cores desde carpeta",
                subtitle = "Elige una carpeta con cores del buildbot de libretro (archivos .so, .so.zip, o un .zip con varios cores, para Android arm64). " +
                    "Se copian a Ginny: después puedes borrar o desconectar esa carpeta.",
            ) {
                GinnyButton(
                    text = if (scanning) "Revisando..." else "Importar cores desde carpeta...",
                    enabled = !scanning && downloading == null,
                    onClick = { importNotice = null; pickFolder.launch(null) },
                )
            }
            SettingsDivider()
            SettingsStackedRow(
                title = "Exportar cores",
                subtitle = "Elige una carpeta: se guarda un .zip con los cores instalados ahora. " +
                    "Ese mismo .zip se puede importar después.",
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    GinnyButton("Exportar cores a carpeta...", onClick = { pickExportFolder.launch(null) })
                    exportStatus?.let { status ->
                        Text(
                            text = status,
                            fontFamily = GinnyFont, fontWeight = FontWeight.Medium, fontSize = 12.sp,
                            color = GinnyThemes.current.muted,
                        )
                    }
                }
            }
        }
    }
}

/** Diálogo con lo que encontró la revisión (o la descarga): qué cores, qué se ignora y por qué, y si importar. */
@Composable
private fun CoreScanDialog(result: CoreScanResult, onCancel: () -> Unit, onImport: () -> Unit) {
    BackHandler(onBack = onCancel) // B cancela
    DialogCard(onDismiss = onCancel, contentWidth = 520.dp, focusLast = true) {
        DialogTitle(if (result.found.isEmpty()) "No se encontró ningún core" else "Cores encontrados")
        ScanResult(result)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), modifier = Modifier.fillMaxWidth()) {
            GinnyButton("Cancelar", onClick = onCancel)
            GinnyButton(
                text = "Importar ${result.found.size}",
                primary = true,
                enabled = result.found.isNotEmpty(),
                onClick = onImport,
            )
        }
    }
}

/** Aviso con un solo botón, para fallos de descarga. B también lo cierra. */
@Composable
private fun CoreMessageDialog(title: String, message: String, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    DialogCard(onDismiss = onClose, contentWidth = 480.dp, focusLast = true) {
        DialogTitle(title)
        Text(
            text = message,
            fontFamily = GinnyFont, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = GinnyThemes.current.ink,
        )
        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
            GinnyButton("Aceptar", primary = true, onClick = onClose)
        }
    }
}

@Composable
private fun ScanResult(result: CoreScanResult) {
    val palette = GinnyThemes.current
    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState()),
    ) {
        if (result.found.isEmpty()) {
            Text(
                text = "Ningún archivo de la carpeta es un core compatible.",
                fontFamily = GinnyFont, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = palette.ink,
            )
        }
        result.found.forEach { candidate ->
            Text(
                text = "• ${candidate.core.displayName}" + if (candidate.replacesImported) " (reemplaza al instalado)" else " (nuevo)",
                fontFamily = GinnyFont, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = palette.ink,
            )
        }
        if (result.ignored.isNotEmpty()) {
            Text(
                text = "Ignorados: ${result.ignored.size} ${if (result.ignored.size == 1) "archivo" else "archivos"}",
                fontFamily = GinnyFont, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = palette.muted,
            )
            result.ignored.take(MAX_IGNORED_SHOWN).forEach { ignored ->
                Text(
                    text = "• ${ignored.name}: ${ignored.reason}",
                    fontFamily = GinnyFont, fontWeight = FontWeight.Medium, fontSize = 12.sp, color = palette.muted,
                )
            }
            if (result.ignored.size > MAX_IGNORED_SHOWN) {
                Text(
                    text = "... y ${result.ignored.size - MAX_IGNORED_SHOWN} más",
                    fontFamily = GinnyFont, fontWeight = FontWeight.Medium, fontSize = 12.sp, color = palette.muted,
                )
            }
        }
    }
}

private const val MAX_IGNORED_SHOWN = 6
