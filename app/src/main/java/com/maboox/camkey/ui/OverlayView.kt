package com.maboox.camkey.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.View
import com.maboox.camkey.R
import com.maboox.camkey.core.Hand
import com.maboox.camkey.core.Homography
import com.maboox.camkey.core.KeyboardLayout
import com.maboox.camkey.core.Mode
import com.maboox.camkey.core.Msg
import com.maboox.camkey.core.Snapshot
import com.maboox.camkey.core.Vec2
import kotlin.math.max

/** Draws the virtual keyboard projected onto the desk, the hands and hints on top of the camera preview. */
class OverlayView(ctx: Context, attrs: AttributeSet?) : View(ctx, attrs) {
    private var snap: Snapshot? = null
    private var mirror = true

    private val keyStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f; color = 0x99FFFFFF.toInt() }
    private val keyFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = 0x33000000 }
    private val hiFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = 0xDD00E5FF.toInt() }
    private val modFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL; color = 0xAAFFC400.toInt() }
    private val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE; textAlign = Paint.Align.CENTER; setShadowLayer(3f, 0f, 0f, Color.BLACK) }
    private val bone = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xAA76FF03.toInt(); strokeWidth = 4f; style = Paint.Style.STROKE }
    private val tip = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFF4081.toInt(); style = Paint.Style.FILL }
    private val msgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE; textAlign = Paint.Align.CENTER; textSize = 42f; setShadowLayer(6f, 0f, 0f, Color.BLACK)
    }
    private val small = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCCFFFFFF.toInt(); textSize = 26f; setShadowLayer(3f, 0f, 0f, Color.BLACK) }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 10f; color = 0xFF00E5FF.toInt(); strokeCap = Paint.Cap.ROUND }
    private val mouseDot = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val path = Path()
    private val arc = RectF()

    private var sc = 1f
    private var ox = 0f
    private var oy = 0f

    fun update(s: Snapshot, mirror: Boolean) {
        snap = s
        this.mirror = mirror
        invalidate()
    }

    private fun vx(p: Vec2): Float { val x = p.x * sc + ox; return if (mirror) width - x else x }
    private fun vy(p: Vec2): Float = p.y * sc + oy

    override fun onDraw(c: Canvas) {
        super.onDraw(c)
        val s = snap ?: return
        if (s.imgW == 0 || s.imgH == 0) return
        sc = max(width.toFloat() / s.imgW, height.toFloat() / s.imgH)
        ox = (width - s.imgW * sc) / 2f
        oy = (height - s.imgH * sc) / 2f

        val kb = s.kbToImg
        if (kb != null && s.mode == Mode.KEYBOARD) drawKeyboard(c, s, kb)
        if (s.showSkeleton) for (h in s.hands) drawHand(c, h)

        if (s.mode == Mode.MOUSE) {
            s.mouseAnchor?.let { a ->
                mouseDot.color = when {
                    s.mouseLeft -> 0xFF00E676.toInt()
                    s.mouseRight -> 0xFFFF9100.toInt()
                    s.scrolling -> 0xFF2979FF.toInt()
                    else -> 0xCCFFFFFF.toInt()
                }
                c.drawCircle(vx(a), vy(a), 22f, mouseDot)
            }
        }

        val text = when (s.msg) {
            Msg.NONE -> null
            Msg.NO_HANDS -> context.getString(R.string.msg_no_hands)
            Msg.NOT_CALIBRATED -> context.getString(R.string.msg_not_calibrated)
            Msg.CALIB_HOMEROW -> context.getString(R.string.msg_calib_homerow)
            Msg.CALIB_MOVE_AWAY -> context.getString(R.string.msg_calib_move)
            Msg.CALIB_CORNER -> {
                val names = context.resources.getStringArray(R.array.corner_names)
                context.getString(R.string.msg_calib_corner, names[s.msgArg.coerceIn(0, 3)], s.msgArg + 1)
            }
        }
        if (text != null) c.drawText(text, width / 2f, height * 0.42f, msgPaint)
        if (s.progress > 0f) {
            val r = 60f
            arc.set(width / 2f - r, height * 0.52f - r, width / 2f + r, height * 0.52f + r)
            c.drawArc(arc, -90f, 360f * s.progress, false, ring)
        }
        c.drawText(String.format("%.0f fps", s.fps), 16f, height - 16f, small)
    }

    private fun drawKeyboard(c: Canvas, s: Snapshot, h: Homography) {
        val inset = 0.06f
        for (k in KeyboardLayout.keys) {
            val l = k.cx - k.w / 2f + inset
            val r = k.cx + k.w / 2f - inset
            val t = k.cy - 0.5f + inset
            val b = k.cy + 0.5f - inset
            val p0 = h.map(l.toDouble(), t.toDouble())
            val p1 = h.map(r.toDouble(), t.toDouble())
            val p2 = h.map(r.toDouble(), b.toDouble())
            val p3 = h.map(l.toDouble(), b.toDouble())
            path.reset()
            path.moveTo(vx(p0), vy(p0)); path.lineTo(vx(p1), vy(p1)); path.lineTo(vx(p2), vy(p2)); path.lineTo(vx(p3), vy(p3)); path.close()
            val fill = when {
                k.id == s.highlightId && s.highlightAgeMs < 200 -> hiFill
                k.modifier != 0 && (s.mods and k.modifier) != 0 -> modFill
                else -> keyFill
            }
            c.drawPath(path, fill)
            c.drawPath(path, keyStroke)
            val ctr = h.map(k.cx.toDouble(), k.cy.toDouble())
            val keyH = Vec2(vx(p0), vy(p0)).dist(Vec2(vx(p3), vy(p3)))
            label.textSize = (keyH * 0.5f).coerceIn(9f, 34f)
            val txt = if (s.persian) k.fa else k.label
            c.drawText(txt, vx(ctr), vy(ctr) + label.textSize / 3f, label)
        }
    }

    private fun drawHand(c: Canvas, h: Hand) {
        for ((a, b) in Hand.BONES) {
            val pa = h.p(a); val pb = h.p(b)
            c.drawLine(vx(pa), vy(pa), vx(pb), vy(pb), bone)
        }
        for (i in Hand.TIPS) { val p = h.p(i); c.drawCircle(vx(p), vy(p), 8f, tip) }
    }
}
