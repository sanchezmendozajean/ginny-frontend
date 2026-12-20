package com.ginny.frontend.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ginny.frontend.ui.components.settings.SettingsDivider
import com.ginny.frontend.ui.components.settings.SettingsGroup
import com.ginny.frontend.ui.components.settings.SettingsRow
import com.ginny.frontend.ui.theme.GinnyFont
import com.ginny.frontend.ui.theme.GinnyThemes

/** Una línea de créditos: [title] y su origen a la izquierda, el [author] a la derecha. */
private data class Credit(val title: String, val source: String, val author: String)

private val Music = listOf(
    Credit("Bossa Nova", "opengameart.org · CC0", "Joth"),
)

private val SoundEffects = listOf(
    Credit("Interface Sounds", "kenney.nl · CC0", "Kenney"),
)

private val DataAndArt = listOf(
    Credit("ScreenScraper", "screenscraper.fr · metadatos, wheel, cajas y video", "Comunidad de ScreenScraper"),
    Credit("SteamGridDB", "steamgriddb.com · íconos", "Comunidad de SteamGridDB"),
)

private val Fonts = listOf(
    Credit("M PLUS Rounded 1c", "SIL Open Font License 1.1", "The Rounded M+ Project Authors"),
)

private val Libraries = listOf(
    Credit("Jetpack Compose, Room y DataStore", "Apache License 2.0", "Google / AndroidX"),
    Credit("Coil", "Apache License 2.0", "Coil Contributors"),
    Credit("OkHttp", "Apache License 2.0", "Square"),
    Credit("Haze", "Apache License 2.0", "Chris Banes"),
)

private val Emulation = listOf(
    Credit("LibretroDroid", "GNU GPL-3.0", "Filippo Scognamiglio"),
    Credit("mGBA (core de libretro)", "Mozilla Public License 2.0", "Jeffrey Pfau y colaboradores"),
    Credit("FCEUmm (core de libretro)", "GNU GPL-2.0", "Equipo de FCEUmm y libretro"),
    Credit("Gambatte (core de libretro)", "GNU GPL-2.0", "Sinamas y colaboradores"),
    Credit("Snes9x (core de libretro)", "Licencia de Snes9x · solo uso no comercial", "Equipo de Snes9x"),
    Credit("Genesis Plus GX (core de libretro)", "Licencia propia · solo uso no comercial", "Eke-Eke y Charles MacDonald"),
    Credit("Beetle PCE Fast (core de libretro)", "GNU GPL-2.0", "Equipo de Mednafen y libretro"),
    Credit("Beetle NeoPop (core de libretro)", "GNU GPL-2.0", "Equipo de Mednafen y libretro"),
    Credit("PCSX ReARMed (core de libretro)", "GNU GPL-2.0", "Equipo de PCSX ReARMed y libretro"),
    Credit("Flycast (core de libretro)", "GNU GPL-2.0", "Equipo de Flycast y libretro"),
    Credit("Retro8 (core de libretro)", "GNU GPL-3.0", "Jakz y libretro"),
    Credit("Mupen64Plus-Next (core de libretro)", "GNU GPL-2.0", "Equipo de Mupen64Plus y libretro"),
    Credit("FinalBurn Neo (core de libretro)", "Licencia propia · solo uso no comercial", "Equipo de FinalBurn Neo"),
    Credit("MAME 2010 (core de libretro)", "Licencia de MAME · solo uso no comercial", "Nicola Salmoria y el equipo de MAME"),
)

/**
 * Sección Créditos: a quién se debe la música, los efectos, los datos y el arte descargados, la
 * tipografía y las bibliotecas. Es solo lectura. Al agregar un recurso de terceros, se agrega aquí y
 * en el README.
 */
@Composable
fun CreditosOptions() {
    val palette = GinnyThemes.current
    Column(verticalArrangement = Arrangement.spacedBy(18.dp)) {
        CreditGroup("Música", Music)
        CreditGroup("Efectos de sonido", SoundEffects)
        CreditGroup("Datos y arte de los juegos", DataAndArt)
        CreditGroup("Tipografía", Fonts)
        CreditGroup("Bibliotecas", Libraries)
        CreditGroup("Emulación integrada", Emulation)
        Text(
            text = "Gracias a quienes mantienen estos recursos y servicios abiertos para la comunidad.",
            fontFamily = GinnyFont,
            fontWeight = FontWeight.Medium,
            fontSize = 12.sp,
            color = palette.muted,
        )
    }
}

@Composable
private fun CreditGroup(label: String, credits: List<Credit>) {
    val palette = GinnyThemes.current
    SettingsGroup(label) {
        credits.forEachIndexed { index, credit ->
            if (index > 0) SettingsDivider()
            SettingsRow(title = credit.title, subtitle = credit.source, subtitleMaxLines = 2) {
                Text(
                    text = credit.author,
                    fontFamily = GinnyFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    color = palette.ink,
                )
            }
        }
    }
}
