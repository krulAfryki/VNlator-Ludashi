package com.winlator.cmod.ui.theme

import com.winlator.cmod.ui.uiOptionLabel
import com.winlator.cmod.ui.uiStr
import android.R as AndroidR
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.ColorStateList
import android.view.View
import androidx.appcompat.widget.Toolbar
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.ui.graphics.luminance
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.AbstractComposeView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.drawerlayout.widget.DrawerLayout
import androidx.preference.PreferenceManager
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.navigation.NavigationView
import com.winlator.cmod.R

enum class WinlatorThemeType(
    val id: String,
    private val nameKey: String,
    private val descriptionId: Int
) {
    WHITE("white", "White", R.string.ui_bright_surfaces_with_dark_text),
    BLACK("black", "Black", R.string.ui_balanced_dark_theme_default),
    AMOLED("amoled", "AMOLED", R.string.ui_pure_black_background_for_oled_displays),
    BLUE("blue", "Blue", R.string.ui_dark_interface_with_cool_blue_accents),
    RED("red", "Red", R.string.ui_dark_interface_with_warm_red_accents),
    PURPLE("purple", "Purple", R.string.ui_dark_interface_with_rich_purple_accents),
    // Material You: follows the wallpaper colours and the system light/dark setting (Android 12+).
    DYNAMIC("dynamic", "System colors", R.string.ui_theme_system_colors_desc),
    DYNAMIC_LIGHT("dynamic_light", "System colors (light)", R.string.ui_theme_system_colors_light_desc),
    DYNAMIC_DARK("dynamic_dark", "System colors (dark)", R.string.ui_theme_system_colors_dark_desc);

    /** Material You variants (wallpaper colours). */
    val isDynamic: Boolean get() = this == DYNAMIC || this == DYNAMIC_LIGHT || this == DYNAMIC_DARK

    val displayName: String get() = uiOptionLabel(nameKey)
    val description: String get() = uiStr(descriptionId)

    companion object {
        /** System colours need Android 12; older devices don't offer (or keep) that choice. */
        val dynamicSupported: Boolean get() = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S

        fun available(): List<WinlatorThemeType> = values().filter { !it.isDynamic || dynamicSupported }

        fun fromId(id: String?): WinlatorThemeType =
            values().firstOrNull { it.id == id && (!it.isDynamic || dynamicSupported) } ?: BLACK
    }
}

object WinlatorThemeManager {
    private const val PREF_KEY = "winlator_ui_theme"
    private val currentState = mutableStateOf(WinlatorThemeType.BLACK)
    private var initialized = false
    private var appContext: Context? = null
    // The Application context keeps the system palette it was created with, so after a wallpaper or
    // palette change Compose read stale Material You colours while the Views (activity theme) were current.
    // Always prefer the newest Activity context for system colours.
    private var liveContext: java.lang.ref.WeakReference<Context>? = null
    private fun colorContext(): Context? = liveContext?.get() ?: appContext

    private fun systemIsNight(context: Context): Boolean =
        context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES

    /**
     * The Material You scheme for [theme]: light or dark as forced by the variant, or following the system for
     * [WinlatorThemeType.DYNAMIC]. Null before the first theme read or below Android 12.
     */
    internal fun dynamicScheme(theme: WinlatorThemeType = WinlatorThemeType.DYNAMIC): ColorScheme? {
        val context = colorContext() ?: return null
        if (!WinlatorThemeType.dynamicSupported) return null
        return if (isLight(theme)) dynamicLightColorScheme(context) else dynamicDarkColorScheme(context)
    }

    /** Whether [theme] has light surfaces (dark status bar icons, light dialogs). */
    fun isLight(theme: WinlatorThemeType): Boolean = when (theme) {
        WinlatorThemeType.WHITE, WinlatorThemeType.DYNAMIC_LIGHT -> true
        WinlatorThemeType.DYNAMIC -> colorContext()?.let { !systemIsNight(it) } ?: false
        else -> false
    }

    /** For the legacy View UI: whether the chosen theme is light. */
    @JvmStatic
    fun isLightTheme(context: Context): Boolean = isLight(currentTheme(context))

    /** For the legacy View UI: whether the chosen theme uses the Material You system colours. */
    @JvmStatic
    fun isDynamicTheme(context: Context): Boolean = currentTheme(context).isDynamic

    /**
     * Colours of the chosen theme as ARGB ints for the legacy View UI:
     * [background, surface, surfaceVariant, onSurface, onSurfaceVariant, primary, primaryContainer, outlineVariant].
     */
    @JvmStatic
    fun legacyColors(context: Context): IntArray {
        val theme = currentTheme(context)
        val c = winlatorColorScheme(theme)
        // Only the Material You schemes fill the surface container roles; the static ones use surface/surfaceVariant.
        val surface = if (theme.isDynamic) c.surfaceContainer else c.surface
        val surfaceVariant = if (theme.isDynamic) c.surfaceContainerHighest else c.surfaceVariant
        return intArrayOf(
            c.background.toArgb(), surface.toArgb(), surfaceVariant.toArgb(), c.onSurface.toArgb(),
            c.onSurfaceVariant.toArgb(), c.primary.toArgb(), c.primaryContainer.toArgb(), c.outlineVariant.toArgb()
        )
    }

    private fun ensureInitialized(context: Context) {
        if (appContext == null) appContext = context.applicationContext
        if (context !is android.app.Application && context.applicationContext !== context) liveContext = java.lang.ref.WeakReference(context)
        if (initialized) return
        val prefs = PreferenceManager.getDefaultSharedPreferences(context.applicationContext)
        currentState.value = WinlatorThemeType.fromId(prefs.getString(PREF_KEY, WinlatorThemeType.BLACK.id))
        initialized = true
    }

    @Composable
    fun currentTheme(): WinlatorThemeType {
        val context = LocalContext.current
        ensureInitialized(context)
        return currentState.value
    }

    fun currentTheme(context: Context): WinlatorThemeType {
        ensureInitialized(context)
        return currentState.value
    }

    fun setTheme(context: Context, theme: WinlatorThemeType) {
        ensureInitialized(context)
        if (currentState.value == theme) return
        PreferenceManager.getDefaultSharedPreferences(context.applicationContext)
            .edit()
            .putString(PREF_KEY, theme.id)
            .apply()
        currentState.value = theme
    }
}

private val BlackColors = darkColorScheme(
    primary = Color(0xFFF4F4F6), onPrimary = Color(0xFF090A0D),
    primaryContainer = Color(0xFF303138), onPrimaryContainer = Color(0xFFF7F7F8),
    secondary = Color(0xFFC7C8CF), onSecondary = Color(0xFF111217),
    secondaryContainer = Color(0xFF24252B), onSecondaryContainer = Color(0xFFE7E7EA),
    background = Color(0xFF06070A), onBackground = Color(0xFFF5F5F7),
    surface = Color(0xFF101116), onSurface = Color(0xFFF5F5F7),
    surfaceVariant = Color(0xFF1C1D23), onSurfaceVariant = Color(0xFFA8A9B1),
    outline = Color(0xFF41434D), outlineVariant = Color(0xFF2A2B32),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005)
)

private val AmoledColors = darkColorScheme(
    primary = Color.White, onPrimary = Color.Black,
    primaryContainer = Color(0xFF191919), onPrimaryContainer = Color.White,
    secondary = Color(0xFFD0D0D0), onSecondary = Color.Black,
    secondaryContainer = Color(0xFF101010), onSecondaryContainer = Color(0xFFECECEC),
    background = Color.Black, onBackground = Color(0xFFF7F7F7),
    surface = Color(0xFF050505), onSurface = Color(0xFFF7F7F7),
    surfaceVariant = Color(0xFF0D0D0D), onSurfaceVariant = Color(0xFFAAAAAA),
    outline = Color(0xFF383838), outlineVariant = Color(0xFF202020),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005)
)

private val WhiteColors = lightColorScheme(
    primary = Color(0xFF23252B), onPrimary = Color.White,
    primaryContainer = Color(0xFFE1E3E8), onPrimaryContainer = Color(0xFF17191E),
    secondary = Color(0xFF555861), onSecondary = Color.White,
    secondaryContainer = Color(0xFFE7E8EC), onSecondaryContainer = Color(0xFF26282E),
    background = Color(0xFFF5F6F8), onBackground = Color(0xFF18191D),
    surface = Color.White, onSurface = Color(0xFF18191D),
    surfaceVariant = Color(0xFFE8E9ED), onSurfaceVariant = Color(0xFF60636B),
    outline = Color(0xFF92959D), outlineVariant = Color(0xFFD1D3D8),
    error = Color(0xFFBA1A1A), onError = Color.White
)

private val BlueColors = darkColorScheme(
    primary = Color(0xFF82B8FF), onPrimary = Color(0xFF001B3A),
    primaryContainer = Color(0xFF173A63), onPrimaryContainer = Color(0xFFD5E7FF),
    secondary = Color(0xFFAFC9EA), onSecondary = Color(0xFF102033),
    secondaryContainer = Color(0xFF17283D), onSecondaryContainer = Color(0xFFD3E5FF),
    background = Color(0xFF050A12), onBackground = Color(0xFFF2F6FC),
    surface = Color(0xFF0C1320), onSurface = Color(0xFFF2F6FC),
    surfaceVariant = Color(0xFF121D2D), onSurfaceVariant = Color(0xFFA9B9CD),
    outline = Color(0xFF45617F), outlineVariant = Color(0xFF25384F),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005)
)

private val RedColors = darkColorScheme(
    primary = Color(0xFFFF8A8F), onPrimary = Color(0xFF3C0006),
    primaryContainer = Color(0xFF662128), onPrimaryContainer = Color(0xFFFFDADB),
    secondary = Color(0xFFE7B7BA), onSecondary = Color(0xFF301416),
    secondaryContainer = Color(0xFF432326), onSecondaryContainer = Color(0xFFFFDADB),
    background = Color(0xFF0C0607), onBackground = Color(0xFFFFF2F2),
    surface = Color(0xFF160B0D), onSurface = Color(0xFFFFF2F2),
    surfaceVariant = Color(0xFF241214), onSurfaceVariant = Color(0xFFCDB0B2),
    outline = Color(0xFF74454A), outlineVariant = Color(0xFF45292C),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005)
)

private val PurpleColors = darkColorScheme(
    primary = Color(0xFFD0BCFF), onPrimary = Color(0xFF381E72),
    primaryContainer = Color(0xFF4F378B), onPrimaryContainer = Color(0xFFEADDFF),
    secondary = Color(0xFFCCC2DC), onSecondary = Color(0xFF332D41),
    secondaryContainer = Color(0xFF4A4458), onSecondaryContainer = Color(0xFFE8DEF8),
    background = Color(0xFF0E0A13), onBackground = Color(0xFFE9E1EC),
    surface = Color(0xFF17111E), onSurface = Color(0xFFE9E1EC),
    surfaceVariant = Color(0xFF241C2D), onSurfaceVariant = Color(0xFFCCC2DC),
    outline = Color(0xFF958DA0), outlineVariant = Color(0xFF494151),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005)
)

internal fun winlatorColorScheme(theme: WinlatorThemeType): ColorScheme = when (theme) {
    WinlatorThemeType.WHITE -> WhiteColors
    WinlatorThemeType.BLACK -> BlackColors
    WinlatorThemeType.AMOLED -> AmoledColors
    WinlatorThemeType.BLUE -> BlueColors
    WinlatorThemeType.RED -> RedColors
    WinlatorThemeType.PURPLE -> PurpleColors
    WinlatorThemeType.DYNAMIC, WinlatorThemeType.DYNAMIC_LIGHT, WinlatorThemeType.DYNAMIC_DARK ->
        WinlatorThemeManager.dynamicScheme(theme) ?: if (WinlatorThemeManager.isLight(theme)) WhiteColors else BlackColors
}

internal val WinlatorTypography = Typography(
    displaySmall = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 38.sp, lineHeight = 44.sp, letterSpacing = (-0.6).sp),
    headlineLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 34.sp, lineHeight = 40.sp),
    headlineMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 28.sp, lineHeight = 34.sp),
    titleLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 22.sp, lineHeight = 28.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 23.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 16.sp, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Normal, fontSize = 14.sp, lineHeight = 20.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Medium, fontSize = 15.sp, lineHeight = 20.sp)
)

internal val WinlatorShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp), small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp), large = RoundedCornerShape(18.dp),
    extraLarge = RoundedCornerShape(22.dp)
)

@Composable
fun WinlatorTheme(content: @Composable () -> Unit) {
    com.winlator.cmod.ui.UiStrings.install(LocalContext.current)
    val theme = WinlatorThemeManager.currentTheme()
    // Reading uiMode makes the whole UI recompose when the system switches between light and dark.
    LocalConfiguration.current.uiMode
    val colors = winlatorColorScheme(theme)
    ConfigureComposeHostFocus()
    HideSystemBars(theme)
    ApplyLegacyChrome(colors)
    MaterialTheme(colorScheme = colors, typography = WinlatorTypography, shapes = WinlatorShapes) {
        Surface(
            color = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground
        ) {
            key(LocalConfiguration.current.locales.toLanguageTags()) { content() }
        }
    }
}

@Composable
fun WinZTheme(content: @Composable () -> Unit) = WinlatorTheme(content)

@Composable
private fun ConfigureComposeHostFocus() {
    val owner = LocalView.current
    DisposableEffect(owner) {
        val previousHighlight = owner.defaultFocusHighlightEnabled
        owner.defaultFocusHighlightEnabled = false
        val host = owner.parent as? AbstractComposeView
        val previousHostFocusable = host?.focusable
        val previousHostTouchFocus = host?.isFocusableInTouchMode
        val previousHostHighlight = host?.defaultFocusHighlightEnabled
        val previousDescendantFocus = host?.descendantFocusability
        val previousAccessibility = host?.importantForAccessibility
        host?.apply {
            isFocusableInTouchMode = false
            isFocusable = false
            descendantFocusability = android.view.ViewGroup.FOCUS_AFTER_DESCENDANTS
            defaultFocusHighlightEnabled = false
            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
        }
        onDispose {
            owner.defaultFocusHighlightEnabled = previousHighlight
            host?.apply {
                isFocusableInTouchMode = previousHostTouchFocus!!
                focusable = previousHostFocusable!!
                descendantFocusability = previousDescendantFocus!!
                defaultFocusHighlightEnabled = previousHostHighlight!!
                importantForAccessibility = previousAccessibility!!
            }
        }
    }
}

@Composable
private fun HideSystemBars(theme: WinlatorThemeType) {
    val activity = LocalContext.current.findActivity()
    val colors = winlatorColorScheme(theme)
    DisposableEffect(activity, theme) {
        val window = activity?.window
        if (window != null) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            window.statusBarColor = colors.background.toArgb()
            window.navigationBarColor = colors.background.toArgb()
            val controller = WindowInsetsControllerCompat(window, window.decorView)
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            val light = WinlatorThemeManager.isLight(theme)
            controller.isAppearanceLightStatusBars = light
            controller.isAppearanceLightNavigationBars = light
        }
        onDispose { }
    }
}

@Composable
private fun ApplyLegacyChrome(colors: ColorScheme) {
    val activity = LocalContext.current.findActivity()
    DisposableEffect(activity, colors) {
        activity?.let { host ->
            val background = colors.background.toArgb()
            val surface = colors.surface.toArgb()
            val onSurface = colors.onSurface.toArgb()

            host.window.decorView.setBackgroundColor(background)
            host.findViewById<DrawerLayout>(R.id.DrawerLayout)?.let { drawerLayout ->
                drawerLayout.setBackgroundColor(background)
                if (drawerLayout.childCount > 0) {
                    drawerLayout.getChildAt(0)?.setBackgroundColor(background)
                }
            }
            host.findViewById<View>(R.id.FLFragmentContainer)?.setBackgroundColor(background)

            val toolbar = host.findViewById<Toolbar>(R.id.Toolbar)
            toolbar?.setBackgroundColor(surface)
            toolbar?.setTitleTextColor(onSurface)
            toolbar?.navigationIcon = toolbar?.navigationIcon?.mutate()?.apply { setTint(onSurface) }
            toolbar?.menu?.let { menu ->
                for (i in 0 until menu.size()) {
                    menu.getItem(i).icon?.mutate()?.setTint(onSurface)
                }
            }

            val selectedStates = arrayOf(
                intArrayOf(AndroidR.attr.state_checked),
                intArrayOf()
            )
            val navColors = intArrayOf(colors.primary.toArgb(), colors.onSurfaceVariant.toArgb())
            val tint = ColorStateList(selectedStates, navColors)

            host.findViewById<BottomNavigationView>(R.id.BottomNavigation)?.let { bottom ->
                ViewCompat.setBackgroundTintList(bottom, ColorStateList.valueOf(surface))
                bottom.itemIconTintList = tint
                bottom.itemTextColor = tint
                bottom.itemRippleColor = ColorStateList.valueOf(colors.primary.copy(alpha = 0.14f).toArgb())
            }

            host.findViewById<NavigationView>(R.id.NavigationView)?.let { drawer ->
                drawer.setBackgroundColor(surface)
                drawer.itemIconTintList = tint
                drawer.itemTextColor = ColorStateList.valueOf(onSurface)
            }
        }
        onDispose { }
    }
}

tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
