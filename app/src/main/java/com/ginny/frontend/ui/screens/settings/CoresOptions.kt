package com.ginny.frontend.ui.screens.settings

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ginny.frontend.emulation.CoreOrigin
import com.ginny.frontend.emulation.CoreScanResult
import com.ginny.frontend.emulation.InternalCores
import com.ginny.frontend.ui.components.settings.GinnyButton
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
 * Sección Cores: los cores de la emulación integrada (de qué origen es cada uno) y la importación de cores más nuevos
 * desde una carpeta, sin esperar una versión nueva de Ginny. Importar **copia** los archivos a la carpeta privada de la
 * app (Android no deja cargar código nativo desde el almacenamiento compartido); la carpeta elegida no se vuelve a leer.
 * «Volver al incluido» borra la copia importada.
 */
@Composable
fun CoresOptions(viewModel: SettingsViewModel) {
    val repo = viewModel.coreRepository
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    var scanning by remember { mutableStateOf(false) }
    var scan by remember { mutableStateOf<CoreScanResult?>(null) }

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

    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        SettingsGroup("Cores integrados") {
            InternalCores.all.forEachIndexed { index, core ->
                if (index > 0) SettingsDivider()
                val origin = remember(refresh) { repo.origin(core) }
                SettingsRow(
                    title = core.displayName,
                    subtitle = when (origin) {
                        CoreOrigin.Bundled -> "Incluido en Ginny"
                        is CoreOrigin.Imported ->
                            "Importado el ${DateFormat.getDateInstance(DateFormat.SHORT).format(Date(origin.importedAtMillis))} · " +
                                "SHA ${origin.sha256.take(8)} · ${origin.sourceName}"
                    },
                ) {
                    if (origin is CoreOrigin.Imported) {
                        GinnyButton("Volver al incluido", onClick = { repo.revertToBundled(core); refresh++ })
                    }
                }
            }
        }

        SettingsGroup("Actualizar cores") {
            SettingsStackedRow(
                title = "Importar cores desde carpeta",
                subtitle = "Elige una carpeta con cores del buildbot de libretro (archivos .so o .so.zip para Android arm64). " +
                    "Se copian a Ginny: después puedes borrar o desconectar esa carpeta.",
            ) {
                GinnyButton(
                    text = if (scanning) "Revisando…" else "Importar cores desde carpeta…",
                    enabled = !scanning,
                    onClick = { pickFolder.launch(null) },
                )
            }
        }

        scan?.let { result ->
            SettingsGroup("Resultado") {
                ScanResult(result)
                SettingsDivider()
                SettingsStackedRow(title = "¿Importar?") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GinnyButton("Cancelar", onClick = { repo.discard(); scan = null })
                        GinnyButton(
                            text = "Importar ${result.found.size}",
                            primary = true,
                            enabled = result.found.isNotEmpty(),
                            onClick = {
                                scope.launch {
                                    withContext(Dispatchers.IO) { repo.import(result.found) }
                                    scan = null
                                    refresh++
                                }
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ScanResult(result: CoreScanResult) {
    val palette = GinnyThemes.current
    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        val foundText = if (result.found.isEmpty()) {
            "No se encontró ningún core compatible."
        } else {
            "Encontrados: " + result.found.joinToString(", ") { candidate ->
                candidate.core.displayName + if (candidate.replacesImported) " (reemplaza al importado)" else " (nuevo)"
            }
        }
        Text(text = foundText, fontFamily = GinnyFont, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = palette.ink)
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
                    text = "… y ${result.ignored.size - MAX_IGNORED_SHOWN} más",
                    fontFamily = GinnyFont, fontWeight = FontWeight.Medium, fontSize = 12.sp, color = palette.muted,
                )
            }
        }
    }
}

private const val MAX_IGNORED_SHOWN = 6
