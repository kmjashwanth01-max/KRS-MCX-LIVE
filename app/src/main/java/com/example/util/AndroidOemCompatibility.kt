package com.example.util

import android.app.Activity
import android.app.ActivityManager
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.graphics.Color
import android.os.Build
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.core.view.WindowCompat
import java.util.Locale

/**
 * Universal Android OEM & OS compatibility layer supporting:
 * - Google Pixel OS / Stock AOSP
 * - Samsung One UI
 * - Xiaomi MIUI / HyperOS (Redmi, POCO)
 * - Vivo / iQOO OriginOS & Funtouch OS
 * - OnePlus OxygenOS / OPPO ColorOS / Realme UI
 * - Nothing OS, Motorola MyUX, Asus ZenUI, Sony, etc.
 */
enum class AndroidOemOsFamily(val displayName: String) {
    PIXEL_OS("Pixel OS"),
    ONE_UI("One UI"),
    MIUI_HYPER_OS("MIUI / HyperOS"),
    ORIGIN_OS("OriginOS"),
    FUNTOUCH_OS("Funtouch OS"),
    OXYGEN_OS("OxygenOS"),
    COLOR_OS("ColorOS / Realme UI"),
    NOTHING_OS("Nothing OS"),
    ANDROID_AOSP("Android")
}

object AndroidOemCompatibility {

    @Volatile
    private var cachedFamily: AndroidOemOsFamily? = null

    fun detectOemOsFamily(): AndroidOemOsFamily {
        cachedFamily?.let { return it }
        val resolved = classifyOemOsFamily(
            manufacturer = Build.MANUFACTURER.orEmpty(),
            brand = Build.BRAND.orEmpty(),
            display = Build.DISPLAY.orEmpty(),
            fingerprint = Build.FINGERPRINT.orEmpty(),
            miuiVersion = readSystemProperty("ro.miui.ui.version.name"),
            hyperOsVersion = readSystemProperty("ro.mi.os.version.name"),
            vivoOsName = readSystemProperty("ro.vivo.os.name"),
            vivoOsVersion = readSystemProperty("ro.vivo.os.build.display.id"),
            oxygenVersion = readSystemProperty("ro.oxygen.version"),
            colorOsVersion = readSystemProperty("ro.build.version.oplusrom")
        )
        cachedFamily = resolved
        return resolved
    }

    internal fun classifyOemOsFamily(
        manufacturer: String,
        brand: String,
        display: String,
        fingerprint: String,
        miuiVersion: String = "",
        hyperOsVersion: String = "",
        vivoOsName: String = "",
        vivoOsVersion: String = "",
        oxygenVersion: String = "",
        colorOsVersion: String = ""
    ): AndroidOemOsFamily {
        val m = manufacturer.lowercase(Locale.US)
        val b = brand.lowercase(Locale.US)
        val d = display.lowercase(Locale.US)
        val f = fingerprint.lowercase(Locale.US)
        val combined = "$m $b $d $f"

        return when {
            hyperOsVersion.isNotBlank() || miuiVersion.isNotBlank() ||
                m.contains("xiaomi") || b.contains("xiaomi") || b.contains("redmi") || b.contains("poco") ->
                AndroidOemOsFamily.MIUI_HYPER_OS

            m.contains("samsung") || b.contains("samsung") ->
                AndroidOemOsFamily.ONE_UI

            m.contains("vivo") || b.contains("vivo") || b.contains("iqoo") || vivoOsName.isNotBlank() -> {
                val vivoDesc = "${vivoOsName.lowercase(Locale.US)} ${vivoOsVersion.lowercase(Locale.US)} $d"
                if (vivoDesc.contains("origin")) AndroidOemOsFamily.ORIGIN_OS else AndroidOemOsFamily.FUNTOUCH_OS
            }

            m.contains("oneplus") || b.contains("oneplus") || oxygenVersion.isNotBlank() ->
                AndroidOemOsFamily.OXYGEN_OS

            m.contains("oppo") || b.contains("oppo") || b.contains("realme") || colorOsVersion.isNotBlank() ->
                AndroidOemOsFamily.COLOR_OS

            m.contains("nothing") || b.contains("nothing") ->
                AndroidOemOsFamily.NOTHING_OS

            m.contains("google") || b.contains("google") || combined.contains("pixel") ->
                AndroidOemOsFamily.PIXEL_OS

            else -> AndroidOemOsFamily.ANDROID_AOSP
        }
    }

    /**
     * Enables true RenderEffect backdrop blur on Android 12+ (API 31+) capable GPUs across all OEMs
     * (Pixel OS, One UI, HyperOS/MIUI, OriginOS, Funtouch OS, OxygenOS, ColorOS), while seamlessly
     * using zero-lag translucent frosted optical glass on Android 9-11 or low-RAM OEM devices.
     */
    fun isHardwareBlurSupported(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return false
        return runCatching {
            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            val isLowRam = am?.isLowRamDevice == true
            !isLowRam
        }.getOrDefault(true)
    }

    /**
     * Applies consistent edge-to-edge system bars, punch-hole display cutout coverage, and
     * light/dark status & navigation bar contrast across MIUI/HyperOS, Pixel OS, One UI,
     * OriginOS, Funtouch OS, OxygenOS, and ColorOS.
     */
    fun applyUniversalEdgeToEdge(activity: ComponentActivity, isDarkMode: Boolean) {
        runCatching {
            val barStyle = if (isDarkMode) {
                SystemBarStyle.dark(Color.TRANSPARENT)
            } else {
                SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
            }
            activity.enableEdgeToEdge(
                statusBarStyle = barStyle,
                navigationBarStyle = barStyle
            )
            applyWindowCutoutAndContrast(activity, isDarkMode)
        }
    }

    fun applyWindowCutoutAndContrast(activity: Activity, isDarkMode: Boolean) {
        runCatching {
            val window = activity.window ?: return
            WindowCompat.setDecorFitsSystemWindows(window, false)
            val insetsController = WindowCompat.getInsetsController(window, window.decorView)
            insetsController.isAppearanceLightStatusBars = !isDarkMode
            insetsController.isAppearanceLightNavigationBars = !isDarkMode

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isNavigationBarContrastEnforced = false
                window.isStatusBarContrastEnforced = false
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val attrs = window.attributes
                attrs.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                window.attributes = attrs
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val attrs = window.attributes
                attrs.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                window.attributes = attrs
            }
        }
    }

    /**
     * Safely pins a Home Screen Widget across all OEM launchers (Pixel Launcher, One UI Home,
     * MIUI/HyperOS Launcher, OriginOS/Funtouch Launcher, OxygenOS/ColorOS Launcher), gracefully
     * handling OEM launcher security exceptions or unsupported pin flows.
     */
    fun pinWidgetSafely(
        context: Context,
        providerClass: Class<*>,
        widgetTitle: String
    ): Boolean {
        val osFamily = detectOemOsFamily()
        val manualHint = when (osFamily) {
            AndroidOemOsFamily.MIUI_HYPER_OS ->
                "Pinch your Home Screen, tap 'Widgets', and add $widgetTitle (enable Home screen shortcuts in App Info if prompted)"
            AndroidOemOsFamily.ORIGIN_OS, AndroidOemOsFamily.FUNTOUCH_OS ->
                "Long press your Home Screen, open 'Widgets / Kits', and select $widgetTitle"
            AndroidOemOsFamily.OXYGEN_OS, AndroidOemOsFamily.COLOR_OS ->
                "Pinch your Home Screen, tap 'Widgets', and add $widgetTitle"
            else ->
                "Long press your Home Screen, tap 'Widgets', and add $widgetTitle"
        }

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            Toast.makeText(context, manualHint, Toast.LENGTH_LONG).show()
            return false
        }

        val pinned = runCatching {
            val appWidgetManager = context.getSystemService(AppWidgetManager::class.java)
            val provider = ComponentName(context, providerClass)
            if (appWidgetManager != null && appWidgetManager.isRequestPinAppWidgetSupported) {
                appWidgetManager.requestPinAppWidget(provider, null, null)
            } else {
                false
            }
        }.getOrDefault(false)

        if (!pinned) {
            Toast.makeText(context, manualHint, Toast.LENGTH_LONG).show()
        }
        return pinned
    }

    private fun readSystemProperty(key: String): String {
        return runCatching {
            val cls = Class.forName("android.os.SystemProperties")
            val get = cls.getMethod("get", String::class.java, String::class.java)
            (get.invoke(null, key, "") as? String).orEmpty().trim()
        }.getOrDefault("")
    }
}
