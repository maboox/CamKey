package com.maboox.camkey.core

import kotlin.math.abs
import kotlin.math.max

enum class Mode { KEYBOARD, MOUSE }
enum class Msg { NONE, NO_HANDS, NOT_CALIBRATED, CALIB_HOMEROW, CALIB_CORNER, CALIB_MOVE_AWAY }

/** Keyboard placement: [h] maps keyboard units -> image pixels. uDir points to the user's right, vDir towards the user. */
data class Calibration(val h: Homography, val uDir: Vec2, val vDir: Vec2, val fromHomeRow: Boolean) {
    fun serialize() = "${h.serialize()};${uDir.x},${uDir.y};${vDir.x},${vDir.y};$fromHomeRow"

    companion object {
        fun deserialize(s: String?): Calibration? = try {
            val p = s!!.split(";")
            val hh = Homography.deserialize(p[0])!!
            val u = p[1].split(",").map { it.toFloat() }
            val v = p[2].split(",").map { it.toFloat() }
            Calibration(hh, Vec2(u[0], u[1]), Vec2(v[0], v[1]), p[3].toBoolean())
        } catch (e: Exception) { null }

        /** Builds the keyboard from two resting hands: index fingers on F and J. */
        fun fromHomeRow(a: Hand, b: Hand, rowMul: Float): Calibration? {
            val vHand = ((a.p(0) - a.p(9)).norm() + (b.p(0) - b.p(9)).norm()).norm()
            if (vHand.len() < 0.5f) return null
            val uExp = Vec2(vHand.y, -vHand.x)
            var f = a.p(8); var j = b.p(8)
            var ha = a; var hb = b
            if ((j - f).dot(uExp) < 0) { val t = f; f = j; j = t; ha = b; hb = a }
            val uDir = (j - f).norm()
            val vDir = Vec2(-uDir.y, uDir.x)
            val pitch = f.dist(j) / (KeyboardLayout.J.x - KeyboardLayout.F.x)
            if (pitch < 4f) return null
            val handLen = (abs((ha.p(0) - ha.p(9)).dot(vDir)) + abs((hb.p(0) - hb.p(9)).dot(vDir))) / 2f
            val auto = (handLen / (4.5f * pitch)).coerceIn(0.3f, 1.2f)
            val uu = uDir * pitch
            val vv = vDir * (pitch * auto * rowMul)
            val t = f - uu * KeyboardLayout.F.x - vv * KeyboardLayout.F.y
            return Calibration(Homography.affine(uu.x, uu.y, vv.x, vv.y, t.x, t.y), uDir, vDir, true)
        }
    }
}

class Snapshot(
    val imgW: Int, val imgH: Int,
    val hands: List<Hand>,
    val kbToImg: Homography?,
    val mode: Mode,
    val highlightId: String?, val highlightAgeMs: Long,
    val msg: Msg, val msgArg: Int, val progress: Float,
    val mods: Int,
    val fps: Float,
    val mouseLeft: Boolean, val mouseRight: Boolean, val scrolling: Boolean, val mouseAnchor: Vec2?,
    val persian: Boolean, val showSkeleton: Boolean,
)

/**
 * The brain: takes tracked hands each frame and turns them into key presses / mouse reports.
 * Pure Kotlin (no Android) so it can be unit tested.
 */
class CamKeyEngine(private val s: Settings, private val cb: Callbacks) {
    interface Callbacks {
        fun sendKey(usage: Int, mods: Int)
        fun sendMouse(dx: Int, dy: Int, buttons: Int, wheel: Int)
        fun onKeyFeedback(key: Key?)
        fun onModeChanged(mode: Mode)
        fun onCalibrated(cal: Calibration)
    }

    var mode = Mode.KEYBOARD; private set
    var calibration: Calibration? = null; private set
    private var kbFromImg: Homography? = null

    private enum class CalState { OFF, HOMEROW, CORNERS }
    private var calState = CalState.OFF
    private var calRef: FloatArray? = null
    private var calStableSince = 0L
    private var cornerIdx = 0
    private val cornerImg = ArrayList<Vec2>()
    private var cornerNeedMoveFrom: Vec2? = null

    private class Slot {
        var wrist: Vec2? = null; var lastT = 0L; var lastAnchor: Vec2? = null
        val tap = TapDetector(); var speed = 0f
    }
    private val slots = arrayOf(Slot(), Slot())

    private class Pending(val key: Key, val score: Float, val deadline: Long)
    private val pending = arrayOfNulls<Pending>(2)

    var stickyMods = 0; private set
    var lockedMods = 0; private set

    private var lastKeyId: String? = null
    private var lastKeyT = 0L
    private var lastTapT = 0L

    private var palmSince = 0L
    private var palmLatched = false
    private var gestureProgress = 0f
    private var handCountSince = 0L
    private var lastHandCount = -1
    private var fps = 0f
    private var lastFrameT = 0L
    private var stillRef: FloatArray? = null
    private var stillSince = 0L

    private val mouse = MouseController(s)
    private val emitMouse: (Int, Int, Int, Int) -> Unit = { dx, dy, b, w -> cb.sendMouse(dx, dy, b, w) }

    // ---------------------------------------------------------------- public API

    @Synchronized fun restoreCalibration(c: Calibration) = applyCalibration(c)
    @Synchronized fun startHomeRowCalibration() { calState = CalState.HOMEROW; calRef = null }
    @Synchronized fun startCornerCalibration() {
        calState = CalState.CORNERS; cornerIdx = 0; cornerImg.clear(); cornerNeedMoveFrom = null; calRef = null
    }
    @Synchronized fun cancelCalibration() { calState = CalState.OFF }
    @Synchronized fun toggleMode() = setMode(if (mode == Mode.KEYBOARD) Mode.MOUSE else Mode.KEYBOARD)

    @Synchronized fun toggleSticky(m: Int) {
        when {
            lockedMods and m != 0 -> { lockedMods = lockedMods and m.inv(); stickyMods = stickyMods and m.inv() }
            stickyMods and m != 0 -> { stickyMods = stickyMods and m.inv(); lockedMods = lockedMods or m }
            else -> stickyMods = stickyMods or m
        }
    }

    @Synchronized fun consumeMods(): Int {
        val m = stickyMods or lockedMods
        stickyMods = 0
        return m
    }

    /** A key from the on-screen strip or a volume button. */
    fun virtualKey(usage: Int) {
        val m = consumeMods()
        cb.sendKey(usage, m)
    }

    // ---------------------------------------------------------------- per frame

    @Synchronized fun process(hands: List<Hand>, t: Long, w: Int, h: Int): Snapshot {
        if (lastFrameT != 0L && t > lastFrameT) fps = 0.9f * fps + 0.1f * (1000f / (t - lastFrameT))
        lastFrameT = t
        var msg = Msg.NONE
        var msgArg = 0
        var progress = 0f
        val matched = matchSlots(hands, t)

        when (calState) {
            CalState.HOMEROW -> { progress = calHomeRow(hands, t); msg = Msg.CALIB_HOMEROW }
            CalState.CORNERS -> {
                progress = calCorners(hands, t)
                msg = if (cornerNeedMoveFrom != null) Msg.CALIB_MOVE_AWAY else Msg.CALIB_CORNER
                msgArg = cornerIdx
            }
            CalState.OFF -> {
                checkModeGestures(hands, matched, t)
                if (mode == Mode.KEYBOARD) {
                    if (calibration == null) msg = Msg.NOT_CALIBRATED else keyboardStep(matched, t)
                } else {
                    mouseStep(matched, t)
                }
                if (hands.isEmpty() && msg == Msg.NONE) msg = Msg.NO_HANDS
                progress = gestureProgress
            }
        }
        return Snapshot(
            w, h, hands, calibration?.h, mode,
            lastKeyId, t - lastKeyT, msg, msgArg, progress,
            stickyMods or lockedMods, fps,
            mouse.left, mouse.right, mouse.scrolling, if (mode == Mode.MOUSE) mouse.anchor else null,
            s.persianLabels, s.showSkeleton,
        )
    }

    private fun matchSlots(hands: List<Hand>, t: Long): List<Pair<Hand, Int>> {
        for (sl in slots) if (sl.wrist != null && t - sl.lastT > 300) {
            sl.wrist = null; sl.lastAnchor = null; sl.tap.reset()
        }
        val pairs = ArrayList<Triple<Int, Int, Float>>()
        hands.forEachIndexed { hi, hd ->
            slots.forEachIndexed { si, sl -> sl.wrist?.let { pairs.add(Triple(hi, si, it.dist(hd.p(0)))) } }
        }
        pairs.sortBy { it.third }
        val handDone = BooleanArray(hands.size)
        val used = BooleanArray(2)
        val res = ArrayList<Pair<Hand, Int>>()
        for ((hi, si, d) in pairs) {
            if (handDone[hi] || used[si] || d > hands[hi].size * 2.5f) continue
            handDone[hi] = true; used[si] = true; res.add(hands[hi] to si)
        }
        for (hi in hands.indices) if (!handDone[hi]) {
            val si = (0..1).firstOrNull { !used[it] } ?: continue
            used[si] = true
            slots[si].tap.reset(); slots[si].lastAnchor = null; slots[si].speed = 0f
            res.add(hands[hi] to si)
        }
        for ((hd, si) in res) {
            val sl = slots[si]
            val a = hd.p(9)
            sl.lastAnchor?.let { prev ->
                val dt = (t - sl.lastT).coerceAtLeast(1L) / 1000f
                sl.speed = 0.6f * sl.speed + 0.4f * (prev.dist(a) / hd.size / dt)
            }
            sl.lastAnchor = a; sl.wrist = hd.p(0); sl.lastT = t
        }
        return res
    }

    private fun setMode(m: Mode) {
        if (m == mode) return
        mode = m
        mouse.release(emitMouse)
        pending[0] = null; pending[1] = null
        slots.forEach { it.tap.reset() }
        cb.onModeChanged(m)
    }

    private fun checkModeGestures(hands: List<Hand>, matched: List<Pair<Hand, Int>>, t: Long) {
        if (s.autoMode) {
            val n = hands.size
            if (n != lastHandCount) { lastHandCount = n; handCountSince = t }
            val held = t - handCountSince
            if (n == 2 && mode == Mode.MOUSE && held > 350) setMode(Mode.KEYBOARD)
            else if (n == 1 && mode == Mode.KEYBOARD && held > 800 && t - lastTapT > 800) setMode(Mode.MOUSE)
        }
        if (s.palmGesture) {
            val palm = matched.firstOrNull { (hd, si) -> Gestures.isOpenPalm(hd) && slots[si].speed < 1.0f }
            if (palm != null) {
                if (palmSince == 0L) palmSince = t
                gestureProgress = ((t - palmSince) / 900f).coerceIn(0f, 1f)
                if (!palmLatched && t - palmSince >= 900) {
                    palmLatched = true
                    setMode(if (mode == Mode.KEYBOARD) Mode.MOUSE else Mode.KEYBOARD)
                }
            } else { palmSince = 0L; palmLatched = false; gestureProgress = 0f }
        } else gestureProgress = 0f
    }

    // ---------------------------------------------------------------- keyboard

    private fun keyboardStep(matched: List<Pair<Hand, Int>>, t: Long) {
        val inv = kbFromImg ?: return
        val sens = s.tapSensitivity.coerceIn(0.2f, 3f)
        val tp = TapDetector.Params(
            vDown = 0.9f / sens,
            minTravel = 0.05f / sens,
            yWeight = if (s.overheadCamera) 0.3f else 1f,
            zWeight = if (s.overheadCamera) 1f else 0f,
        )
        val midU = (KeyboardLayout.F.x + KeyboardLayout.J.x) / 2f
        for ((hd, si) in matched) {
            val sl = slots[si]
            sl.tap.params = tp
            val taps = sl.tap.update(hd.lm, t, sl.speed)
            if (taps.isEmpty()) continue
            val isLeft = inv.map(hd.p(9)).x < midU
            for (tap in taps) {
                val key = resolveTap(tap, isLeft, inv) ?: continue
                val p = pending[si]
                if (p == null) pending[si] = Pending(key, tap.strength, t + s.suppressWindowMs)
                else if (tap.strength > p.score) pending[si] = Pending(key, tap.strength, p.deadline)
            }
        }
        for (i in 0..1) {
            val p = pending[i] ?: continue
            if (t >= p.deadline) { pending[i] = null; press(p.key, t) }
        }
        if (s.autoReanchor && calibration?.fromHomeRow == true) reanchor(matched.map { it.first }, t)
    }

    private fun resolveTap(tap: TapDetector.Tap, isLeft: Boolean, inv: Homography): Key? {
        if (tap.finger == 0) {
            return if (isLeft && s.leftThumbBackspace) KeyboardLayout.byId("bksp") else KeyboardLayout.byId("space")
        }
        val finger = when (tap.finger) {
            1 -> if (isLeft) Finger.L_INDEX else Finger.R_INDEX
            2 -> if (isLeft) Finger.L_MIDDLE else Finger.R_MIDDLE
            3 -> if (isLeft) Finger.L_RING else Finger.R_RING
            else -> if (isLeft) Finger.L_PINKY else Finger.R_PINKY
        }
        val kp = inv.map(Vec2(tap.x, tap.y))
        return KeyboardLayout.keyAt(kp.x, kp.y, if (s.fingerBias) finger else null)
    }

    private fun press(key: Key, t: Long) {
        lastKeyId = key.id; lastKeyT = t; lastTapT = t
        if (key.modifier != 0) {
            toggleSticky(key.modifier)
        } else {
            cb.sendKey(key.usage, consumeMods())
        }
        cb.onKeyFeedback(key)
    }

    private fun tipArray(hands: List<Hand>): FloatArray {
        val sorted = hands.sortedBy { it.p(0).x }
        val out = FloatArray(sorted.size * 10)
        sorted.forEachIndexed { i, h ->
            Hand.TIPS.forEachIndexed { j, tip -> out[i * 10 + j * 2] = h.lm[tip * 3]; out[i * 10 + j * 2 + 1] = h.lm[tip * 3 + 1] }
        }
        return out
    }

    private fun maxDev(a: FloatArray, b: FloatArray): Float {
        var m = 0f
        for (i in a.indices) m = max(m, abs(a[i] - b[i]))
        return m
    }

    private fun reanchor(hands: List<Hand>, t: Long) {
        if (hands.size != 2 || t - lastTapT < 1500) { stillRef = null; return }
        val cur = tipArray(hands)
        val scale = hands.map { it.size }.average().toFloat()
        val ref = stillRef
        if (ref == null || ref.size != cur.size || maxDev(ref, cur) > 0.08f * scale) {
            stillRef = cur; stillSince = t; return
        }
        if (t - stillSince < 1500) return
        stillSince = t
        val inv = kbFromImg ?: return
        val tipsKb = hands.map { inv.map(it.p(8)) }.sortedBy { it.x }
        if (tipsKb[0].dist(KeyboardLayout.F) > 1.0f || tipsKb[1].dist(KeyboardLayout.J) > 1.0f) return
        val c = Calibration.fromHomeRow(hands[0], hands[1], s.rowSpacing) ?: return
        val old = calibration ?: return
        applyCalibration(
            Calibration(old.h.blend(c.h, 0.35), (old.uDir * 0.65f + c.uDir * 0.35f).norm(), (old.vDir * 0.65f + c.vDir * 0.35f).norm(), true)
        )
    }

    private fun applyCalibration(c: Calibration) {
        calibration = c
        kbFromImg = c.h.inverse()
    }

    // ---------------------------------------------------------------- calibration

    private fun stableProgress(cur: FloatArray, scale: Float, tol: Float, needMs: Long, t: Long): Float {
        val ref = calRef
        if (ref == null || ref.size != cur.size || maxDev(ref, cur) > tol * scale) {
            calRef = cur; calStableSince = t; return 0f
        }
        return ((t - calStableSince).toFloat() / needMs).coerceIn(0f, 1f)
    }

    private fun calHomeRow(hands: List<Hand>, t: Long): Float {
        if (hands.size < 2) { calRef = null; return 0f }
        val scale = hands.map { it.size }.average().toFloat()
        val pr = stableProgress(tipArray(hands), scale, 0.12f, 1000, t)
        if (pr >= 1f) {
            val c = Calibration.fromHomeRow(hands[0], hands[1], s.rowSpacing)
            if (c != null) {
                applyCalibration(c); calState = CalState.OFF; stillRef = null
                cb.onCalibrated(c)
            } else calRef = null
        }
        return pr
    }

    private fun calCorners(hands: List<Hand>, t: Long): Float {
        val hd = hands.firstOrNull() ?: run { calRef = null; return 0f }
        val tip = hd.p(8)
        val moveFrom = cornerNeedMoveFrom
        if (moveFrom != null) {
            if (tip.dist(moveFrom) > hd.size * 0.5f) { cornerNeedMoveFrom = null; calRef = null }
            return 0f
        }
        val pr = stableProgress(floatArrayOf(tip.x, tip.y), hd.size, 0.05f, 800, t)
        if (pr >= 1f) {
            cornerImg.add(tip); cornerNeedMoveFrom = tip; cornerIdx++; calRef = null
            if (cornerIdx >= 4) {
                val hh = Homography.fromPoints(CORNER_KB, cornerImg)
                if (hh != null) {
                    val o = hh.map(7.0, 2.0)
                    val c = Calibration(hh, (hh.map(8.0, 2.0) - o).norm(), (hh.map(7.0, 3.0) - o).norm(), false)
                    applyCalibration(c)
                    cb.onCalibrated(c)
                }
                calState = CalState.OFF; cornerNeedMoveFrom = null
            }
        }
        return pr
    }

    // ---------------------------------------------------------------- mouse

    private fun axes(): Pair<Vec2, Vec2> = calibration?.let { it.uDir to it.vDir }
        ?: if (s.overheadCamera) Vec2(1f, 0f) to Vec2(0f, 1f) else Vec2(-1f, 0f) to Vec2(0f, -1f)

    private fun mouseStep(matched: List<Pair<Hand, Int>>, t: Long) {
        val (u, v) = axes()
        val hd = matched.maxByOrNull { it.first.p(9).dot(u) }?.first
        if (hd == null) { mouse.release(emitMouse); return }
        mouse.update(hd, t, u, v, emitMouse)
    }

    companion object {
        /** Key centres touched during 4-point calibration: ` , Backspace, /, Z */
        val CORNER_KB = listOf(Vec2(0.5f, 0f), Vec2(14f, 0f), Vec2(11.75f, 3f), Vec2(2.75f, 3f))
    }
}
