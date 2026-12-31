package com.maboox.camkey.ui

import android.os.Bundle
import android.util.TypedValue
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.slider.Slider
import com.maboox.camkey.R
import com.maboox.camkey.core.Settings

class SettingsActivity : AppCompatActivity() {
    private val s = Settings()
    private lateinit var root: LinearLayout

    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = getString(R.string.settings)
        Prefs.load(this, s)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), dp(32))
        }
        setContentView(ScrollView(this).apply { addView(root) })

        header(R.string.s_camera)
        switch(R.string.s_front, { s.useFrontCamera }) { s.useFrontCamera = it }
        switch(R.string.s_overhead, { s.overheadCamera }) { s.overheadCamera = it }
        switch(R.string.s_gpu, { s.useGpu }) { s.useGpu = it }

        header(R.string.s_typing)
        slider(R.string.s_tap_sens, 0.3f, 2.5f, { s.tapSensitivity }) { s.tapSensitivity = it }
        slider(R.string.s_suppress, 0f, 100f, { s.suppressWindowMs.toFloat() }) { s.suppressWindowMs = it.toInt() }
        slider(R.string.s_row, 0.5f, 2.0f, { s.rowSpacing }) { s.rowSpacing = it }
        switch(R.string.s_finger_bias, { s.fingerBias }) { s.fingerBias = it }
        switch(R.string.s_left_thumb, { s.leftThumbBackspace }) { s.leftThumbBackspace = it }
        switch(R.string.s_reanchor, { s.autoReanchor }) { s.autoReanchor = it }
        switch(R.string.s_persian, { s.persianLabels }) { s.persianLabels = it }

        header(R.string.s_mouse)
        slider(R.string.s_mouse_speed, 0.2f, 4f, { s.mouseSpeed }) { s.mouseSpeed = it }
        slider(R.string.s_mouse_accel, 0f, 3f, { s.mouseAccel }) { s.mouseAccel = it }
        slider(R.string.s_scroll, 0.2f, 4f, { s.scrollSpeed }) { s.scrollSpeed = it }
        switch(R.string.s_inv_x, { s.invertX }) { s.invertX = it }
        switch(R.string.s_inv_y, { s.invertY }) { s.invertY = it }

        header(R.string.s_modes)
        switch(R.string.s_auto_mode, { s.autoMode }) { s.autoMode = it }
        switch(R.string.s_palm, { s.palmGesture }) { s.palmGesture = it }

        header(R.string.s_feedback)
        switch(R.string.s_haptics, { s.haptics }) { s.haptics = it }
        switch(R.string.s_sound, { s.sound }) { s.sound = it }
        switch(R.string.s_skeleton, { s.showSkeleton }) { s.showSkeleton = it }
        switch(R.string.s_dict_fa, { s.dictationLang.startsWith("fa") }) { s.dictationLang = if (it) "fa-IR" else "en-US" }

        root.addView(TextView(this).apply {
            text = getString(R.string.s_help)
            setPadding(0, dp(20), 0, 0)
            alpha = 0.8f
        })
    }

    private fun save() = Prefs.save(this, s)

    private fun header(res: Int) {
        root.addView(TextView(this).apply {
            text = getString(res)
            textSize = 18f
            setPadding(0, dp(18), 0, dp(4))
            setTextColor(0xFF00E5FF.toInt())
        })
    }

    private fun switch(res: Int, get: () -> Boolean, set: (Boolean) -> Unit) {
        root.addView(MaterialSwitch(this).apply {
            text = getString(res)
            isChecked = get()
            setOnCheckedChangeListener { _, v -> set(v); save() }
        })
    }

    private fun slider(res: Int, min: Float, max: Float, get: () -> Float, set: (Float) -> Unit) {
        val name = getString(res)
        val label = TextView(this).apply { setPadding(0, dp(8), 0, 0) }
        fun show(v: Float) { label.text = String.format("%s: %.2f", name, v) }
        show(get())
        root.addView(label)
        root.addView(Slider(this).apply {
            valueFrom = min
            valueTo = max
            value = get().coerceIn(min, max)
            addOnChangeListener { _, v, _ -> set(v); show(v); save() }
        })
    }
}
