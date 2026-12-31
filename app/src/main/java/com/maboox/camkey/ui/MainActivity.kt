package com.maboox.camkey.ui

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.RecognizerIntent
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.maboox.camkey.R
import com.maboox.camkey.core.Calibration
import com.maboox.camkey.core.CamKeyEngine
import com.maboox.camkey.core.Hid
import com.maboox.camkey.core.Key
import com.maboox.camkey.core.KeyboardLayout
import com.maboox.camkey.core.Mode
import com.maboox.camkey.core.Settings
import com.maboox.camkey.sink.BluetoothHidSink
import com.maboox.camkey.sink.Discovery
import com.maboox.camkey.sink.InputSink
import com.maboox.camkey.sink.LocalSink
import com.maboox.camkey.sink.NetworkSink
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import kotlin.math.roundToInt

class MainActivity : AppCompatActivity(), CamKeyEngine.Callbacks {
    private lateinit var preview: PreviewView
    private lateinit var overlay: OverlayView
    private lateinit var statusText: TextView
    private lateinit var modeBtn: Button
    private lateinit var typedText: TextView
    private lateinit var practicePanel: View
    private lateinit var practiceTarget: TextView
    private lateinit var practiceStats: TextView

    private val settings = Settings()
    private lateinit var engine: CamKeyEngine
    private var tracker: HandTracker? = null
    @Volatile private var sink: InputSink = LocalSink()
    private lateinit var cameraExecutor: ExecutorService
    private val ui = Handler(Looper.getMainLooper())
    private val echo = StringBuilder()
    private var vibrator: Vibrator? = null
    private lateinit var audio: AudioManager
    private var cameraFront = true
    private var cameraGpu = true

    // practice
    private var practiceOn = false
    private var target = ""
    private val practiceTyped = StringBuilder()
    private var practiceStart = 0L

    private val camPerm = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) startCamera() else status(getString(R.string.need_camera))
    }
    private val btPerms = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { res ->
        if (res.values.all { it }) startBluetooth() else toast(getString(R.string.bt_perm))
    }
    private val dictate = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        r.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { sendText("$it ") }
    }
    private val discoverable = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { }
    private val settingsLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { reloadSettings() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_main)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        preview = findViewById(R.id.preview)
        overlay = findViewById(R.id.overlay)
        statusText = findViewById(R.id.status)
        modeBtn = findViewById(R.id.btnMode)
        typedText = findViewById(R.id.typed)
        practicePanel = findViewById(R.id.practicePanel)
        practiceTarget = findViewById(R.id.practiceTarget)
        practiceStats = findViewById(R.id.practiceStats)
        cameraExecutor = Executors.newSingleThreadExecutor()
        vibrator = getSystemService(Vibrator::class.java)
        audio = getSystemService(AudioManager::class.java)

        Prefs.load(this, settings)
        engine = CamKeyEngine(settings, this)
        Prefs.loadCalibration(this)?.let { engine.restoreCalibration(it) }

        findViewById<Button>(R.id.btnConnect).setOnClickListener { showConnectDialog() }
        findViewById<Button>(R.id.btnCalibrate).setOnClickListener { showCalibrateDialog() }
        modeBtn.setOnClickListener { engine.toggleMode() }
        findViewById<Button>(R.id.btnPractice).setOnClickListener { togglePractice() }
        findViewById<Button>(R.id.btnSettings).setOnClickListener {
            settingsLauncher.launch(Intent(this, SettingsActivity::class.java))
        }
        buildSpecialKeys()
        status(getString(R.string.status_local))

        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera()
        else camPerm.launch(Manifest.permission.CAMERA)
    }

    // ------------------------------------------------------------------ camera

    private fun startCamera() {
        cameraFront = settings.useFrontCamera
        cameraGpu = settings.useGpu
        val old = tracker
        tracker = null
        cameraExecutor.execute { old?.close() }
        val t = HandTracker(applicationContext, settings.useGpu) { hands, ts, w, h ->
            val snap = engine.process(hands, ts, w, h)
            overlay.post { overlay.update(snap, cameraFront) }
        }
        if (!t.ready) { status(getString(R.string.model_failed)); return }
        tracker = t

        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({
            val provider = future.get()
            @Suppress("DEPRECATION")
            val prev = Preview.Builder().setTargetAspectRatio(androidx.camera.core.AspectRatio.RATIO_4_3).build()
            prev.setSurfaceProvider(preview.surfaceProvider)
            @Suppress("DEPRECATION")
            val analysis = ImageAnalysis.Builder()
                .setTargetAspectRatio(androidx.camera.core.AspectRatio.RATIO_4_3)
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
                .build()
            analysis.setAnalyzer(cameraExecutor) { proxy ->
                val tr = tracker
                if (tr == null) proxy.close() else tr.analyze(proxy)
            }
            var selector = if (cameraFront) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
            if (!provider.hasCamera(selector)) {
                selector = if (cameraFront) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
                cameraFront = !cameraFront
            }
            try {
                provider.unbindAll()
                provider.bindToLifecycle(this, selector, prev, analysis)
            } catch (e: Exception) {
                status("Camera error: ${e.message}")
            }
        }, ContextCompat.getMainExecutor(this))
    }

    private fun reloadSettings() {
        Prefs.load(this, settings)
        if (settings.useFrontCamera != cameraFront || settings.useGpu != cameraGpu) startCamera()
    }

    // ------------------------------------------------------------------ engine callbacks (tracker thread)

    override fun sendKey(usage: Int, mods: Int) {
        sink.keyTap(usage, mods)
        ui.post { applyEcho(usage, mods) }
    }

    override fun sendMouse(dx: Int, dy: Int, buttons: Int, wheel: Int) = sink.mouse(dx, dy, buttons, wheel)

    override fun onKeyFeedback(key: Key?) { ui.post { feedback() } }

    override fun onModeChanged(mode: Mode) {
        ui.post {
            modeBtn.text = getString(if (mode == Mode.KEYBOARD) R.string.mode_keyboard else R.string.mode_mouse)
            feedback()
        }
    }

    override fun onCalibrated(cal: Calibration) {
        Prefs.saveCalibration(this, cal)
        ui.post { toast(getString(R.string.calibrated)); feedback() }
    }

    private fun feedback() {
        if (settings.haptics) try { vibrator?.vibrate(VibrationEffect.createOneShot(12, VibrationEffect.DEFAULT_AMPLITUDE)) } catch (_: Exception) {}
        if (settings.sound) audio.playSoundEffect(AudioManager.FX_KEY_CLICK, 0.6f)
    }

    // ------------------------------------------------------------------ typed text echo + practice

    private fun charFor(usage: Int, mods: Int): Char? {
        if (usage == Hid.ENTER) return '\n'
        if (mods and (Hid.MOD_CTRL or Hid.MOD_ALT or Hid.MOD_GUI) != 0) return null
        val shift = mods and Hid.MOD_SHIFT != 0
        if (settings.persianLabels && !shift) KeyboardLayout.faChar(usage)?.let { return it }
        return Hid.toChar(usage, shift)
    }

    private fun applyEcho(usage: Int, mods: Int) {
        if (usage == Hid.BKSP) {
            if (echo.isNotEmpty()) echo.setLength(echo.length - 1)
            if (practiceOn && practiceTyped.isNotEmpty()) practiceTyped.setLength(practiceTyped.length - 1)
        } else {
            val ch = charFor(usage, mods) ?: return refreshTyped()
            echo.append(ch)
            if (echo.length > 400) echo.delete(0, echo.length - 400)
            if (practiceOn) {
                if (practiceStart == 0L) practiceStart = System.currentTimeMillis()
                practiceTyped.append(ch)
            }
        }
        refreshTyped()
        if (practiceOn) updatePractice()
    }

    private fun appendEchoText(s: String) {
        echo.append(s)
        if (practiceOn) { if (practiceStart == 0L) practiceStart = System.currentTimeMillis(); practiceTyped.append(s); updatePractice() }
        refreshTyped()
    }

    private fun refreshTyped() {
        val src = if (practiceOn) practiceTyped else echo
        typedText.text = if (src.length > 90) src.substring(src.length - 90) else src.toString()
    }

    private fun togglePractice() {
        practiceOn = !practiceOn
        practicePanel.visibility = if (practiceOn) View.VISIBLE else View.GONE
        if (practiceOn) nextSentence() else refreshTyped()
    }

    private fun nextSentence() {
        val list = if (settings.persianLabels) FA_SENTENCES else EN_SENTENCES
        var s = list.random()
        if (list.size > 1) while (s == target) s = list.random()
        target = s
        practiceTyped.clear()
        practiceStart = 0L
        practiceTarget.text = target
        updatePractice()
        refreshTyped()
    }

    private fun stats(): Pair<Int, Int> {
        val typed = practiceTyped.toString()
        val mins = if (practiceStart == 0L) 0.0 else (System.currentTimeMillis() - practiceStart) / 60000.0
        val wpm = if (mins > 0.01) ((typed.length / 5.0) / mins).roundToInt() else 0
        var ok = 0
        for (i in typed.indices) if (i < target.length && typed[i] == target[i]) ok++
        val acc = if (typed.isEmpty()) 100 else (ok * 100 / typed.length)
        return wpm to acc
    }

    private fun updatePractice() {
        val (wpm, acc) = stats()
        if (practiceTyped.length >= target.length && target.isNotEmpty()) {
            practiceStats.text = getString(R.string.practice_done, wpm, acc)
            ui.postDelayed({ if (practiceOn) nextSentence() }, 1800)
        } else {
            practiceStats.text = getString(R.string.practice_stats, wpm, acc, practiceTyped.length, target.length)
        }
    }

    // ------------------------------------------------------------------ special keys strip

    private fun buildSpecialKeys() {
        val row = findViewById<LinearLayout>(R.id.specialKeys)
        fun add(label: String, action: () -> Unit) {
            val b = Button(this, null, 0, R.style.TopButton)
            b.text = label
            b.setOnClickListener { action(); feedback() }
            row.addView(b)
        }
        add("Esc") { engine.virtualKey(Hid.ESC) }
        add("Tab") { engine.virtualKey(Hid.TAB) }
        add("Ctrl") { engine.toggleSticky(Hid.MOD_CTRL) }
        add("Alt") { engine.toggleSticky(Hid.MOD_ALT) }
        add("Shift") { engine.toggleSticky(Hid.MOD_SHIFT) }
        add("Win") { engine.toggleSticky(Hid.MOD_GUI) }
        add("←") { engine.virtualKey(Hid.LEFT) }
        add("↑") { engine.virtualKey(Hid.UP) }
        add("↓") { engine.virtualKey(Hid.DOWN) }
        add("→") { engine.virtualKey(Hid.RIGHT) }
        add("⌫") { engine.virtualKey(Hid.BKSP) }
        add("Del") { engine.virtualKey(Hid.DELETE) }
        add("⏎") { engine.virtualKey(Hid.ENTER) }
        add("Home") { engine.virtualKey(Hid.HOME) }
        add("End") { engine.virtualKey(Hid.END) }
        add("Alt+Shift") { sendKeyDirect(0, Hid.MOD_ALT or Hid.MOD_SHIFT) }
        add("Ctrl+Z") { sendKeyDirect(0x1D, Hid.MOD_CTRL) }
        add("Ctrl+C") { sendKeyDirect(0x06, Hid.MOD_CTRL) }
        add("Ctrl+V") { sendKeyDirect(0x19, Hid.MOD_CTRL) }
        add(getString(R.string.dictate)) { startDictation() }
        add(getString(R.string.clipboard)) { sendClipboard() }
        for (i in 0 until 12) add("F${i + 1}") { engine.virtualKey(Hid.F1 + i) }
    }

    private fun sendKeyDirect(usage: Int, mods: Int) { sink.keyTap(usage, mods) }

    private fun sendText(s: String) {
        val sk = sink
        Thread { sk.text(s) }.start()
        appendEchoText(s)
    }

    private fun startDictation() {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, settings.dictationLang)
        try { dictate.launch(i) } catch (e: Exception) { toast("Speech recognition not available") }
    }

    private fun sendClipboard() {
        val cm = getSystemService(ClipboardManager::class.java)
        val text = cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString()
        if (text.isNullOrEmpty()) toast(getString(R.string.no_clip)) else sendText(text)
    }

    // ------------------------------------------------------------------ calibration

    private fun showCalibrateDialog() {
        val items = arrayOf(getString(R.string.calib_homerow), getString(R.string.calib_corners))
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.calib_title)
            .setItems(items) { _, i ->
                if (engine.mode != Mode.KEYBOARD) engine.toggleMode()
                if (i == 0) engine.startHomeRowCalibration() else engine.startCornerCalibration()
            }
            .setNegativeButton(R.string.cancel) { _, _ -> engine.cancelCalibration() }
            .show()
    }

    // ------------------------------------------------------------------ connections

    private fun showConnectDialog() {
        val items = arrayOf(
            getString(R.string.conn_local), getString(R.string.conn_bt), getString(R.string.conn_wifi_auto),
            getString(R.string.conn_wifi_ip), getString(R.string.conn_usb)
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.conn_title)
            .setItems(items) { _, i ->
                when (i) {
                    0 -> { setSink(LocalSink()); status(getString(R.string.status_local)) }
                    1 -> ensureBtPermsThenStart()
                    2 -> wifiAuto()
                    3 -> wifiManual()
                    4 -> {
                        setSink(NetworkSink("127.0.0.1", NetworkSink.PORT, "USB", ::status))
                        MaterialAlertDialogBuilder(this).setTitle(R.string.conn_usb).setMessage(R.string.usb_help)
                            .setPositiveButton(R.string.ok, null).show()
                    }
                }
            }
            .show()
    }

    private fun setSink(s: InputSink) {
        val old = sink
        sink = s
        if (old !== s) Thread { old.close() }.start()
    }

    private fun ensureBtPermsThenStart() {
        val perms = if (Build.VERSION.SDK_INT >= 31) arrayOf(
            Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_ADVERTISE, Manifest.permission.BLUETOOTH_SCAN
        ) else emptyArray()
        if (perms.all { ContextCompat.checkSelfPermission(this, it) == PackageManager.PERMISSION_GRANTED }) startBluetooth()
        else btPerms.launch(perms)
    }

    private fun startBluetooth() {
        var bt = sink as? BluetoothHidSink
        if (bt == null) {
            val created = BluetoothHidSink(applicationContext, ::status)
            if (!created.start()) return
            setSink(created)
            bt = created
        }
        showBtDialog(bt)
    }

    @SuppressLint("MissingPermission")
    private fun showBtDialog(bt: BluetoothHidSink) {
        val devs = bt.bondedDevices()
        val b = MaterialAlertDialogBuilder(this).setTitle(R.string.bt_title)
        if (devs.isEmpty()) b.setMessage(R.string.bt_help)
        else b.setItems(devs.map { it.name ?: it.address }.toTypedArray()) { _, i -> bt.connect(devs[i]) }
        b.setNeutralButton(R.string.bt_discoverable) { _, _ ->
            try {
                discoverable.launch(Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 180))
            } catch (e: Exception) { toast(e.message ?: "error") }
        }
        b.setPositiveButton(R.string.ok, null)
        b.show()
    }

    private fun wifiAuto() {
        status(getString(R.string.searching))
        Thread {
            val found = Discovery.scan(applicationContext)
            ui.post {
                when {
                    found.isEmpty() -> { toast(getString(R.string.not_found)); wifiManual() }
                    found.size == 1 -> connectNet(found[0].host, found[0].port, found[0].name)
                    else -> MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.conn_wifi_auto)
                        .setItems(found.map { "${it.name} (${it.host})" }.toTypedArray()) { _, i ->
                            connectNet(found[i].host, found[i].port, found[i].name)
                        }.show()
                }
            }
        }.start()
    }

    private fun wifiManual() {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT
            hint = "192.168.1.10"
            setText(Prefs.lastHost(this@MainActivity))
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.enter_ip)
            .setView(input)
            .setPositiveButton(R.string.ok) { _, _ ->
                val txt = input.text.toString().trim()
                if (txt.isNotEmpty()) {
                    val host = txt.substringBefore(":")
                    val port = txt.substringAfter(":", "").toIntOrNull() ?: NetworkSink.PORT
                    connectNet(host, port, host)
                }
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun connectNet(host: String, port: Int, label: String) {
        Prefs.saveHost(this, if (port == NetworkSink.PORT) host else "$host:$port")
        setSink(NetworkSink(host, port, "Wi-Fi ($label)", ::status))
    }

    // ------------------------------------------------------------------ misc

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_DOWN -> { if (event.repeatCount == 0) engine.toggleMode(); return true }
            KeyEvent.KEYCODE_VOLUME_UP -> { engine.virtualKey(Hid.BKSP); return true }
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun status(msg: String) { ui.post { statusText.text = msg } }
    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    override fun onDestroy() {
        super.onDestroy()
        val t = tracker
        tracker = null
        cameraExecutor.execute { t?.close() }
        cameraExecutor.shutdown()
        sink.close()
    }

    companion object {
        private val EN_SENTENCES = listOf(
            "the quick brown fox jumps over the lazy dog",
            "pack my box with five dozen liquor jugs",
            "how vexingly quick daft zebras jump",
            "typing on a table feels like magic",
            "sphinx of black quartz judge my vow",
            "camkey turns any desk into a keyboard",
        )
        private val FA_SENTENCES = listOf(
            "سلام دنیا",
            "امروز هوا خیلی خوب است",
            "کیبورد من روی میز است",
            "با دوربین گوشی تایپ می کنم",
            "تمرین باعث سرعت بیشتر می شود",
        )
    }
}
