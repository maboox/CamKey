package com.maboox.camkey.ui

import android.content.Context
import com.maboox.camkey.core.Calibration
import com.maboox.camkey.core.Settings

object Prefs {
    private fun sp(c: Context) = c.getSharedPreferences("camkey", Context.MODE_PRIVATE)

    fun load(c: Context, s: Settings) {
        val p = sp(c)
        s.useFrontCamera = p.getBoolean("front", true)
        s.overheadCamera = p.getBoolean("overhead", false)
        s.tapSensitivity = p.getFloat("tapSens", 1f)
        s.suppressWindowMs = p.getInt("suppress", 40)
        s.rowSpacing = p.getFloat("rowSpacing", 1f)
        s.fingerBias = p.getBoolean("fingerBias", true)
        s.leftThumbBackspace = p.getBoolean("leftThumbBksp", false)
        s.autoReanchor = p.getBoolean("reanchor", true)
        s.mouseSpeed = p.getFloat("mouseSpeed", 1f)
        s.mouseAccel = p.getFloat("mouseAccel", 0.8f)
        s.scrollSpeed = p.getFloat("scrollSpeed", 1f)
        s.invertX = p.getBoolean("invX", false)
        s.invertY = p.getBoolean("invY", false)
        s.autoMode = p.getBoolean("autoMode", false)
        s.palmGesture = p.getBoolean("palm", true)
        s.haptics = p.getBoolean("haptics", true)
        s.sound = p.getBoolean("sound", true)
        s.persianLabels = p.getBoolean("persian", false)
        s.dictationLang = p.getString("dictLang", "fa-IR") ?: "fa-IR"
        s.showSkeleton = p.getBoolean("skeleton", true)
        s.useGpu = p.getBoolean("gpu", true)
    }

    fun save(c: Context, s: Settings) {
        sp(c).edit()
            .putBoolean("front", s.useFrontCamera)
            .putBoolean("overhead", s.overheadCamera)
            .putFloat("tapSens", s.tapSensitivity)
            .putInt("suppress", s.suppressWindowMs)
            .putFloat("rowSpacing", s.rowSpacing)
            .putBoolean("fingerBias", s.fingerBias)
            .putBoolean("leftThumbBksp", s.leftThumbBackspace)
            .putBoolean("reanchor", s.autoReanchor)
            .putFloat("mouseSpeed", s.mouseSpeed)
            .putFloat("mouseAccel", s.mouseAccel)
            .putFloat("scrollSpeed", s.scrollSpeed)
            .putBoolean("invX", s.invertX)
            .putBoolean("invY", s.invertY)
            .putBoolean("autoMode", s.autoMode)
            .putBoolean("palm", s.palmGesture)
            .putBoolean("haptics", s.haptics)
            .putBoolean("sound", s.sound)
            .putBoolean("persian", s.persianLabels)
            .putString("dictLang", s.dictationLang)
            .putBoolean("skeleton", s.showSkeleton)
            .putBoolean("gpu", s.useGpu)
            .apply()
    }

    fun saveCalibration(c: Context, cal: Calibration) = sp(c).edit().putString("calib", cal.serialize()).apply()
    fun loadCalibration(c: Context): Calibration? = Calibration.deserialize(sp(c).getString("calib", null))
    fun lastHost(c: Context): String = sp(c).getString("host", "") ?: ""
    fun saveHost(c: Context, h: String) = sp(c).edit().putString("host", h).apply()
}
