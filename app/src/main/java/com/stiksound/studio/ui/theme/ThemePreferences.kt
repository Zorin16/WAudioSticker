package com.stiksound.studio.ui.theme

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

enum class AppThemeMode(val labelEs: String, val labelEn: String, val subEs: String, val subEn: String) {
    SYSTEM("Automático (Sistema)", "System Default", "Sigue el tema claro u oscuro del teléfono", "Matches your phone light or dark mode"),
    LIGHT("Blanco", "Light", "Estilo claro limpio tipo iOS", "Clean iOS-style light mode"),
    DARK("Oscuro", "Dark", "Gris oscuro elevado", "Elevated dark grey"),
    AMOLED("Oscuro AMOLED", "AMOLED Dark", "Negro puro #000000", "Pure #000000 black")
}

enum class AccentPreset(val label: String, val colorHex: Long) {
    STUDIO_LIME("Studio Lime", 0xFFC8F53B),
    IOS_BLUE("iOS Blue", 0xFF0A84FF),
    EMERALD("Mint", 0xFF30D158),
    INDIGO("Violet", 0xFF7C6BFF),
    ROSE("Coral", 0xFFFF453A),
    ORANGE("Amber", 0xFFFF9F0A)
}

enum class FloatingBarLabelMode(val labelEs: String, val labelEn: String) {
    ICONS_ONLY("Solo íconos", "Icons only"),
    ICONS_AND_TEXT("Íconos y texto", "Icons & text")
}

enum class TabTransitionStyle(
    val labelEs: String,
    val labelEn: String,
    val descEs: String,
    val descEn: String
) {
    PARALLAX_DEPTH("Profundidad", "Depth", "Paralaje horizontal con profundidad suave", "Horizontal parallax with subtle depth"),
    LIQUID_ZOOM("Líquido", "Liquid", "Zoom elástico ligado a la cápsula flotante", "Elastic zoom synced with the floating pill"),
    PERSPECTIVE_3D("3D", "3D", "Giro sutil de cámara 3D acelerado por GPU", "Subtle GPU-accelerated 3D camera glide"),
    ELEVATION_LIFT("Elevación", "Lift", "Despliegue vertical minimalista y liviano", "Minimalist lightweight vertical lift"),
    NONE("Ninguna", "None", "Cambio instantáneo sin transición", "Instant switch with no transition")
}

enum class AppLanguage(val code: String, val label: String) {
    ES("es", "Español"),
    EN("en", "English")
}

data class StickerMetadata(
    val packName: String = "WAudioSticker",
    val author: String = "WAudioSticker",
    val emojis: String = ""
)

data class ThemeSettings(
    val mode: AppThemeMode = AppThemeMode.SYSTEM,
    val accent: AccentPreset = AccentPreset.IOS_BLUE,
    val material3Expressive: Boolean = true,
    val dynamicColor: Boolean = false,
    val language: AppLanguage = AppLanguage.ES,
    val sendToSelfChat: Boolean = true,
    val floatingNavBar: Boolean = true,
    val navLabelMode: FloatingBarLabelMode = FloatingBarLabelMode.ICONS_ONLY,
    val tabTransition: TabTransitionStyle = TabTransitionStyle.PARALLAX_DEPTH,
    val navBarAlpha: Float = 0.94f,
    val navBarWidthFraction: Float = 0.86f,
    val navBarHeightDp: Float = 56f,
    val useMotorV2App: Boolean = false,
    val useMotorV2Bot: Boolean = false,
    val metadata: StickerMetadata = StickerMetadata()
)

private val Context.themeDataStore by preferencesDataStore(name = "stiksound_theme_v5")

class ThemePreferencesRepository(private val context: Context) {
    private val KEY_MODE = stringPreferencesKey("theme_mode")
    private val KEY_ACCENT = stringPreferencesKey("accent_preset")
    private val KEY_EXPRESSIVE = booleanPreferencesKey("m3_expressive")
    private val KEY_DYNAMIC = booleanPreferencesKey("dynamic_color")
    private val KEY_LANG = stringPreferencesKey("app_language")
    private val KEY_PACK_NAME = stringPreferencesKey("sticker_pack_name")
    private val KEY_AUTHOR = stringPreferencesKey("sticker_author")
    private val KEY_EMOJIS = stringPreferencesKey("sticker_emojis")
    private val KEY_SELF_CHAT = booleanPreferencesKey("send_to_self_chat")
    private val KEY_FLOATING_NAV = booleanPreferencesKey("floating_nav_bar")
    private val KEY_NAV_LABEL = stringPreferencesKey("nav_label_mode")
    private val KEY_TAB_TRANSITION = stringPreferencesKey("tab_transition_style")
    private val KEY_NAV_ALPHA = androidx.datastore.preferences.core.floatPreferencesKey("nav_bar_alpha")
    private val KEY_NAV_WIDTH = androidx.datastore.preferences.core.floatPreferencesKey("nav_bar_width")
    private val KEY_NAV_HEIGHT = androidx.datastore.preferences.core.floatPreferencesKey("nav_bar_height")
    private val KEY_MOTOR_V2_APP = booleanPreferencesKey("use_motor_v2_app")
    private val KEY_MOTOR_V2_BOT = booleanPreferencesKey("use_motor_v2_bot")

    val settingsFlow: Flow<ThemeSettings> = context.themeDataStore.data.map { prefs ->
        val mode = runCatching { AppThemeMode.valueOf(prefs[KEY_MODE] ?: AppThemeMode.SYSTEM.name) }.getOrDefault(AppThemeMode.SYSTEM)
        val accent = runCatching { AccentPreset.valueOf(prefs[KEY_ACCENT] ?: AccentPreset.IOS_BLUE.name) }.getOrDefault(AccentPreset.IOS_BLUE)
        val lang = runCatching { AppLanguage.valueOf(prefs[KEY_LANG] ?: AppLanguage.ES.name) }.getOrDefault(AppLanguage.ES)
        ThemeSettings(
            mode = mode,
            accent = accent,
            material3Expressive = prefs[KEY_EXPRESSIVE] ?: true,
            dynamicColor = prefs[KEY_DYNAMIC] ?: false,
            language = lang,
            sendToSelfChat = prefs[KEY_SELF_CHAT] ?: true,
            floatingNavBar = prefs[KEY_FLOATING_NAV] ?: true,
            navLabelMode = runCatching { FloatingBarLabelMode.valueOf(prefs[KEY_NAV_LABEL] ?: FloatingBarLabelMode.ICONS_ONLY.name) }.getOrDefault(FloatingBarLabelMode.ICONS_ONLY),
            tabTransition = runCatching { TabTransitionStyle.valueOf(prefs[KEY_TAB_TRANSITION] ?: TabTransitionStyle.PARALLAX_DEPTH.name) }.getOrDefault(TabTransitionStyle.PARALLAX_DEPTH),
            navBarAlpha = prefs[KEY_NAV_ALPHA] ?: 0.94f,
            navBarWidthFraction = prefs[KEY_NAV_WIDTH] ?: 0.86f,
            navBarHeightDp = prefs[KEY_NAV_HEIGHT] ?: 56f,
            useMotorV2App = prefs[KEY_MOTOR_V2_APP] ?: false,
            useMotorV2Bot = prefs[KEY_MOTOR_V2_BOT] ?: false,
            metadata = StickerMetadata(
                packName = prefs[KEY_PACK_NAME] ?: "WAudioSticker",
                author = prefs[KEY_AUTHOR] ?: "WAudioSticker",
                emojis = prefs[KEY_EMOJIS] ?: ""
            )
        )
    }

    suspend fun setThemeMode(mode: AppThemeMode) { context.themeDataStore.edit { it[KEY_MODE] = mode.name } }
    suspend fun setAccent(accent: AccentPreset) { context.themeDataStore.edit { it[KEY_ACCENT] = accent.name } }
    suspend fun setExpressiveEnabled(enabled: Boolean) { context.themeDataStore.edit { it[KEY_EXPRESSIVE] = enabled } }
    suspend fun setDynamicColor(enabled: Boolean) { context.themeDataStore.edit { it[KEY_DYNAMIC] = enabled } }
    suspend fun setLanguage(lang: AppLanguage) { context.themeDataStore.edit { it[KEY_LANG] = lang.name } }
    suspend fun setSendToSelfChat(enabled: Boolean) { context.themeDataStore.edit { it[KEY_SELF_CHAT] = enabled } }
    suspend fun setFloatingNavBar(enabled: Boolean) { context.themeDataStore.edit { it[KEY_FLOATING_NAV] = enabled } }
    suspend fun setNavLabelMode(m: FloatingBarLabelMode) { context.themeDataStore.edit { it[KEY_NAV_LABEL] = m.name } }
    suspend fun setTabTransition(t: TabTransitionStyle) { context.themeDataStore.edit { it[KEY_TAB_TRANSITION] = t.name } }
    suspend fun setNavBarAlpha(a: Float) { context.themeDataStore.edit { it[KEY_NAV_ALPHA] = a } }
    suspend fun setNavBarWidth(w: Float) { context.themeDataStore.edit { it[KEY_NAV_WIDTH] = w } }
    suspend fun setNavBarHeight(h: Float) { context.themeDataStore.edit { it[KEY_NAV_HEIGHT] = h } }
    suspend fun setUseMotorV2App(enabled: Boolean) { context.themeDataStore.edit { it[KEY_MOTOR_V2_APP] = enabled } }
    suspend fun setUseMotorV2Bot(enabled: Boolean) {
        context.themeDataStore.edit { it[KEY_MOTOR_V2_BOT] = enabled }
        runCatching { java.io.File(context.filesDir, "bot_motor_v2.flag").writeText(if (enabled) "1" else "0") }
    }
    suspend fun setStickerMetadata(meta: StickerMetadata) {
        context.themeDataStore.edit {
            it[KEY_PACK_NAME] = meta.packName
            it[KEY_AUTHOR] = meta.author
            it[KEY_EMOJIS] = meta.emojis
        }
    }
}
