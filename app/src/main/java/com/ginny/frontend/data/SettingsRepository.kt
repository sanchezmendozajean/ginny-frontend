package com.ginny.frontend.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.ginny.frontend.data.model.EmulatorTarget
import com.ginny.frontend.data.model.GameEntry
import com.ginny.frontend.data.model.SystemCatalog
import com.ginny.frontend.data.model.SystemId
import com.ginny.frontend.data.model.favoriteKey
import com.ginny.frontend.data.model.ButtonLayout
import com.ginny.frontend.emulation.GameShader
import com.ginny.frontend.emulation.InternalCore
import com.ginny.frontend.emulation.InternalCores
import com.ginny.frontend.emulation.PauseHotkeyPreset
import com.ginny.frontend.emulation.RetroPadMapping
import com.ginny.frontend.ui.theme.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore(name = "ginny_settings")

/** Prefijo de la clave de los controles del juego de cada sistema (`emulation_retropad_<SISTEMA>`). */
private const val RETROPAD_KEY_PREFIX = "emulation_retropad_"

/** App-wide user preferences, persisted with Jetpack DataStore. */
class SettingsRepository(private val context: Context) {

    private object Keys {
        val GRID_ROWS = intPreferencesKey("grid_rows")
        val USER_FOLDER_URI = stringPreferencesKey("user_folder_uri")
        val ROM_FOLDER_URI = stringPreferencesKey("rom_folder_uri")
        val MUSIC_VOLUME = floatPreferencesKey("music_volume")
        val MUSIC_TRACK = stringPreferencesKey("background_music_track")
        val UI_SOUND_VOLUME = floatPreferencesKey("ui_sound_volume")
        val VIDEO_VOLUME = floatPreferencesKey("video_volume")
        val ONBOARDING_DONE = booleanPreferencesKey("onboarding_done")
        val WELCOME_PENDING = booleanPreferencesKey("welcome_pending")
        val LAST_SCAN_AT = longPreferencesKey("last_scan_at")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val FAVORITE_GAMES = stringSetPreferencesKey("favorite_games")
        val BUTTON_LAYOUT = stringPreferencesKey("button_layout")
        val SWAP_DISPLAYS = booleanPreferencesKey("swap_displays")
        val EMULATION_HOTKEY = stringPreferencesKey("emulation_pause_hotkey")
        val GAMES_WITH_PANEL = stringSetPreferencesKey("games_with_side_panel")

        fun emulatorFor(systemId: SystemId) = stringPreferencesKey("emulator_${systemId.name}")
        fun coreFor(systemId: SystemId) = stringPreferencesKey("core_${systemId.name}")
        fun internalCoreFor(systemId: SystemId) = stringPreferencesKey("internal_core_${systemId.name}")
        fun shaderFor(systemId: SystemId) = stringPreferencesKey("emulation_shader_${systemId.name}")
        fun retroPadFor(systemId: SystemId) = stringPreferencesKey("$RETROPAD_KEY_PREFIX${systemId.name}")
        fun buttonFor(button: LogicalButton) = intPreferencesKey("button_${button.name}")
        fun packageOverrideFor(systemId: SystemId) = stringPreferencesKey("package_override_${systemId.name}")
        fun romFolderFor(systemId: SystemId) = stringPreferencesKey("rom_folder_${systemId.name}")
    }

    val gridRows: Flow<Int> = context.dataStore.data.map { it[Keys.GRID_ROWS]?.coerceIn(1, 4) ?: 2 }

    val userFolderUri: Flow<String?> = context.dataStore.data.map { it[Keys.USER_FOLDER_URI] }
    val romFolderUri: Flow<String?> = context.dataStore.data.map { it[Keys.ROM_FOLDER_URI] }

    /**
     * Carpeta de ROMs propia de un sistema (URI de SAF), elegida en Configuración > Sistemas.
     * null = la de siempre: `<carpeta de ROMs>/<SystemId.folderName>`.
     */
    fun romFolderOverrideFor(systemId: SystemId): Flow<String?> =
        context.dataStore.data.map { it[Keys.romFolderFor(systemId)] }

    /** Todas las carpetas propias, por sistema (solo los que tienen una). Para el escaneo completo. */
    val romFolderOverrides: Flow<Map<SystemId, String>> = context.dataStore.data.map { prefs ->
        SystemId.entries.mapNotNull { id -> prefs[Keys.romFolderFor(id)]?.let { id to it } }.toMap()
    }

    suspend fun setRomFolderOverride(systemId: SystemId, uri: String?) {
        context.dataStore.edit { prefs ->
            if (uri == null) prefs.remove(Keys.romFolderFor(systemId)) else prefs[Keys.romFolderFor(systemId)] = uri
        }
    }

    /** Manual package-name override for systems with more than one real-world app/fork (see
     * [com.ginny.frontend.data.model.SystemDefinition.supportsPackageOverride]). */
    fun packageOverrideFor(systemId: SystemId): Flow<String?> =
        context.dataStore.data.map { it[Keys.packageOverrideFor(systemId)] }

    suspend fun setPackageOverride(systemId: SystemId, packageName: String?) {
        context.dataStore.edit { prefs ->
            if (packageName.isNullOrBlank()) {
                prefs.remove(Keys.packageOverrideFor(systemId))
            } else {
                prefs[Keys.packageOverrideFor(systemId)] = packageName
            }
        }
    }

    val musicVolume: Flow<Float> = context.dataStore.data.map { it[Keys.MUSIC_VOLUME] ?: 0.5f }
    val uiSoundVolume: Flow<Float> = context.dataStore.data.map { it[Keys.UI_SOUND_VOLUME] ?: 0.7f }

    /** Volumen de los videos de los juegos (el del modal del juego). */
    val videoVolume: Flow<Float> = context.dataStore.data.map { it[Keys.VIDEO_VOLUME] ?: 0.5f }

    /** Encoded [com.ginny.frontend.data.model.MusicSelection] — null means "use the default bundled track". */
    val backgroundMusicTrack: Flow<String?> = context.dataStore.data.map { it[Keys.MUSIC_TRACK] }

    suspend fun setBackgroundMusicTrack(encoded: String) {
        context.dataStore.edit { it[Keys.MUSIC_TRACK] = encoded }
    }

    val onboardingDone: Flow<Boolean> = context.dataStore.data.map { it[Keys.ONBOARDING_DONE] ?: false }

    /**
     * La bienvenida del primer arranque sigue en curso (se eligieron o faltan carpetas y aún no se escaneó). Es **local**
     * al dispositivo: no pasa por `ginny.cfg` (a diferencia de [onboardingDone]), porque el escaneo depende de cada
     * instalación. Quien ya tenía todo configurado antes de la bienvenida nunca lo tiene activo.
     */
    val welcomePending: Flow<Boolean> = context.dataStore.data.map { it[Keys.WELCOME_PENDING] ?: false }

    /** Timestamp (epoch millis) of the last completed "Escanear biblioteca" run, null if never run. */
    val lastScanAt: Flow<Long?> = context.dataStore.data.map { it[Keys.LAST_SCAN_AT] }

    suspend fun setLastScanAt(epochMillis: Long) {
        context.dataStore.edit { it[Keys.LAST_SCAN_AT] = epochMillis }
    }

    /** Distribución de los botones frontales: solo afecta los íconos de la leyenda. */
    val buttonLayout: Flow<ButtonLayout> = context.dataStore.data.map { prefs -> layoutOf(prefs) }

    private fun layoutOf(prefs: androidx.datastore.preferences.core.Preferences): ButtonLayout =
        prefs[Keys.BUTTON_LAYOUT]?.let { name -> runCatching { ButtonLayout.valueOf(name) }.getOrNull() }
            ?: ButtonLayout.YX_BA

    /**
     * Cambia la distribución del mando. Los controles del juego que el usuario personalizó se conservan **por posición**
     * ([RetroPadMapping.rebased]): al pasar de Xbox a Nintendo, el botón de la derecha cambia de letra y la asignación
     * que tenía sigue en él.
     */
    suspend fun setButtonLayout(layout: ButtonLayout) {
        context.dataStore.edit { prefs ->
            val old = layoutOf(prefs)
            if (old != layout) {
                prefs.asMap().keys.filter { it.name.startsWith(RETROPAD_KEY_PREFIX) }.forEach { key ->
                    val typed = stringPreferencesKey(key.name)
                    val stored = prefs[typed] ?: return@forEach
                    val system = SystemId.entries.firstOrNull { it.name == key.name.removePrefix(RETROPAD_KEY_PREFIX) }
                    val encoded = RetroPadMapping.decode(stored, old, system).rebased(layout).encode()
                    if (encoded.isEmpty()) prefs.remove(typed) else prefs[typed] = encoded
                }
            }
            prefs[Keys.BUTTON_LAYOUT] = layout.name
        }
    }

    /**
     * Doble pantalla: false = la interfaz va en la pantalla principal del dispositivo y la caja / el video del juego en
     * la secundaria; true = al revés. Sin pantalla secundaria no tiene efecto.
     */
    val swapDisplays: Flow<Boolean> = context.dataStore.data.map { it[Keys.SWAP_DISPLAYS] ?: false }

    suspend fun setSwapDisplays(swap: Boolean) {
        context.dataStore.edit { it[Keys.SWAP_DISPLAYS] = swap }
    }

    suspend fun setGridRows(rows: Int) {
        context.dataStore.edit { it[Keys.GRID_ROWS] = rows.coerceIn(1, 4) }
    }

    val themeMode: Flow<ThemeMode> = context.dataStore.data.map { prefs ->
        prefs[Keys.THEME_MODE]?.let { name -> runCatching { ThemeMode.valueOf(name) }.getOrNull() }
            ?: ThemeMode.MENTA
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.dataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    val favoriteGameKeys: Flow<Set<String>> = context.dataStore.data.map { it[Keys.FAVORITE_GAMES].orEmpty() }

    suspend fun setFavorite(game: GameEntry, favorite: Boolean) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.FAVORITE_GAMES].orEmpty()
            prefs[Keys.FAVORITE_GAMES] = if (favorite) current + game.favoriteKey() else current - game.favoriteKey()
        }
    }

    /**
     * Juegos que la última vez que se abrió su modal tenían caja o video guardados (clave = [favoriteKey]). Es una
     * pista local, no se sincroniza: el modal reserva desde el primer cuadro el espacio de la columna de la caja,
     * porque leer lo guardado (SAF) tarda y, sin la pista, el contenido saltaba al llegar la caja.
     */
    val gamesWithPanelKeys: Flow<Set<String>> = context.dataStore.data.map { it[Keys.GAMES_WITH_PANEL].orEmpty() }

    suspend fun setHasPanel(game: GameEntry, hasPanel: Boolean) {
        context.dataStore.edit { prefs ->
            val current = prefs[Keys.GAMES_WITH_PANEL].orEmpty()
            val key = game.favoriteKey()
            if ((key in current) != hasPanel) prefs[Keys.GAMES_WITH_PANEL] = if (hasPanel) current + key else current - key
        }
    }

    /** Reemplaza todos los favoritos (al aplicar un `ginny.cfg`). */
    suspend fun setFavoriteKeys(keys: Set<String>) {
        context.dataStore.edit { it[Keys.FAVORITE_GAMES] = keys }
    }

    suspend fun setUserFolderUri(uri: String?) {
        context.dataStore.edit { prefs ->
            if (uri == null) prefs.remove(Keys.USER_FOLDER_URI) else prefs[Keys.USER_FOLDER_URI] = uri
        }
    }

    suspend fun setRomFolderUri(uri: String?) {
        context.dataStore.edit { prefs ->
            if (uri == null) prefs.remove(Keys.ROM_FOLDER_URI) else prefs[Keys.ROM_FOLDER_URI] = uri
        }
    }


    suspend fun setMusicVolume(volume: Float) {
        context.dataStore.edit { it[Keys.MUSIC_VOLUME] = volume.coerceIn(0f, 1f) }
    }

    suspend fun setUiSoundVolume(volume: Float) {
        context.dataStore.edit { it[Keys.UI_SOUND_VOLUME] = volume.coerceIn(0f, 1f) }
    }

    suspend fun setVideoVolume(volume: Float) {
        context.dataStore.edit { it[Keys.VIDEO_VOLUME] = volume.coerceIn(0f, 1f) }
    }

    suspend fun setOnboardingDone(done: Boolean) {
        context.dataStore.edit { it[Keys.ONBOARDING_DONE] = done }
    }

    suspend fun setWelcomePending(pending: Boolean) {
        context.dataStore.edit { it[Keys.WELCOME_PENDING] = pending }
    }

    fun emulatorFor(systemId: SystemId): Flow<EmulatorTarget> = context.dataStore.data.map { prefs ->
        val definition = SystemCatalog.byId.getValue(systemId)
        val stored = prefs[Keys.emulatorFor(systemId)]?.let { name ->
            runCatching { EmulatorTarget.valueOf(name) }.getOrNull()
        }
        stored?.takeIf { it in definition.availableEmulators } ?: definition.defaultEmulator
    }

    suspend fun setEmulatorFor(systemId: SystemId, emulator: EmulatorTarget) {
        context.dataStore.edit { it[Keys.emulatorFor(systemId)] = emulator.name }
    }

    fun retroArchCoreFor(systemId: SystemId): Flow<String?> = context.dataStore.data.map { prefs ->
        val definition = SystemCatalog.byId.getValue(systemId)
        val stored = prefs[Keys.coreFor(systemId)]
        val valid = definition.retroArchCores.any { it.id == stored }
        if (valid) stored else definition.defaultRetroArchCoreId
    }

    suspend fun setRetroArchCoreFor(systemId: SystemId, coreId: String) {
        context.dataStore.edit { it[Keys.coreFor(systemId)] = coreId }
    }

    val buttonMapping: Flow<ButtonMapping> = context.dataStore.data.map { prefs ->
        ButtonMapping(
            LogicalButton.values().associateWith { button ->
                prefs[Keys.buttonFor(button)] ?: button.defaultKeyCode
            }
        )
    }

    suspend fun setButtonKeyCode(button: LogicalButton, keyCode: Int) {
        context.dataStore.edit { it[Keys.buttonFor(button)] = keyCode }
    }

    suspend fun resetButtonMapping() {
        context.dataStore.edit { prefs ->
            LogicalButton.values().forEach { prefs.remove(Keys.buttonFor(it)) }
        }
    }

    suspend fun currentButtonMapping(): ButtonMapping = buttonMapping.first()

    // --- Emulación integrada (ver docs/plan-emulacion-integrada.md) ---

    /** Combinación que pausa el juego integrado. */
    val emulationHotkey: Flow<PauseHotkeyPreset> = context.dataStore.data.map { prefs ->
        prefs[Keys.EMULATION_HOTKEY]?.let { name -> runCatching { PauseHotkeyPreset.valueOf(name) }.getOrNull() }
            ?: PauseHotkeyPreset.NONE
    }

    suspend fun setEmulationHotkey(preset: PauseHotkeyPreset) {
        context.dataStore.edit { it[Keys.EMULATION_HOTKEY] = preset.name }
    }

    /** Core integrado elegido para un sistema; si el guardado ya no existe o no sirve para él, el de por defecto. */
    fun internalCoreFor(systemId: SystemId): Flow<InternalCore?> = context.dataStore.data.map { prefs ->
        val stored = prefs[Keys.internalCoreFor(systemId)]?.let(InternalCores::byId)
        stored?.takeIf { systemId in it.systems } ?: InternalCores.defaultFor(systemId)
    }

    suspend fun setInternalCoreFor(systemId: SystemId, coreId: String) {
        context.dataStore.edit { it[Keys.internalCoreFor(systemId)] = coreId }
    }

    /** Shader elegido para un sistema en el menú de pausa del juego integrado. */
    fun emulationShaderFor(systemId: SystemId): Flow<GameShader> = context.dataStore.data.map { prefs ->
        GameShader.byId(prefs[Keys.shaderFor(systemId)])
    }

    suspend fun setEmulationShaderFor(systemId: SystemId, shader: GameShader) {
        context.dataStore.edit { it[Keys.shaderFor(systemId)] = shader.id }
    }

    /** Controles del juego integrado de un sistema (qué tecla física activa cada botón del RetroPad). */
    fun retroPadMappingFor(systemId: SystemId): Flow<RetroPadMapping> = context.dataStore.data.map { prefs ->
        RetroPadMapping.decode(prefs[Keys.retroPadFor(systemId)], layoutOf(prefs), systemId)
    }

    suspend fun setRetroPadMappingFor(systemId: SystemId, mapping: RetroPadMapping) {
        context.dataStore.edit { prefs ->
            val encoded = mapping.encode()
            if (encoded.isEmpty()) prefs.remove(Keys.retroPadFor(systemId)) else prefs[Keys.retroPadFor(systemId)] = encoded
        }
    }
}
