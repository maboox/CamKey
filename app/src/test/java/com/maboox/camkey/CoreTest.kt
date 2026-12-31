package com.maboox.camkey

import com.maboox.camkey.core.CamKeyEngine
import com.maboox.camkey.core.Calibration
import com.maboox.camkey.core.Finger
import com.maboox.camkey.core.Hand
import com.maboox.camkey.core.Hid
import com.maboox.camkey.core.Homography
import com.maboox.camkey.core.Key
import com.maboox.camkey.core.KeyboardLayout
import com.maboox.camkey.core.Mode
import com.maboox.camkey.core.Settings
import com.maboox.camkey.core.TapDetector
import com.maboox.camkey.core.Vec2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreTest {

    @Test fun homographyRoundTrip() {
        val src = listOf(Vec2(0f, 0f), Vec2(14f, 0f), Vec2(11.75f, 3f), Vec2(2.75f, 3f))
        val dst = listOf(Vec2(100f, 400f), Vec2(540f, 410f), Vec2(470f, 250f), Vec2(170f, 245f))
        val h = Homography.fromPoints(src, dst)!!
        for (i in 0 until 4) {
            val p = h.map(src[i])
            assertEquals(dst[i].x, p.x, 0.01f); assertEquals(dst[i].y, p.y, 0.01f)
        }
        val back = h.inverse().map(dst[2])
        assertEquals(11.75f, back.x, 0.01f); assertEquals(3f, back.y, 0.01f)
    }

    @Test fun layoutHomeKeys() {
        assertEquals("f", KeyboardLayout.keyAt(5.25f, 2f, null)!!.id)
        assertEquals("j", KeyboardLayout.keyAt(8.25f, 2f, null)!!.id)
        assertEquals("q", KeyboardLayout.keyAt(2f, 1f, null)!!.id)
        assertEquals("space", KeyboardLayout.keyAt(7f, 4f, null)!!.id)
        assertNull(KeyboardLayout.keyAt(30f, 2f, null))
    }

    @Test fun fingerBiasFixesBorderTaps() {
        // Just inside G but tapped with the right index finger -> H
        assertEquals("h", KeyboardLayout.keyAt(6.70f, 2f, Finger.R_INDEX)!!.id)
        // Deep inside G stays G even with the wrong finger
        assertEquals("g", KeyboardLayout.keyAt(6.25f, 2f, Finger.R_INDEX)!!.id)
    }

    @Test fun hidCharMapping() {
        assertEquals('a', Hid.toChar(0x04, false))
        assertEquals('A', Hid.toChar(0x04, true))
        assertEquals(0x1E to true, Hid.forChar('!'))
        assertEquals(0x2C to false, Hid.forChar(' '))
        assertEquals('ش', KeyboardLayout.faChar(0x04))
    }

    private fun handAt(dx: Float = 0f, tipY: Float = 250f): FloatArray {
        val lm = FloatArray(63)
        for (i in 0 until 21) { lm[3 * i] = 100f + dx + i; lm[3 * i + 1] = 200f }
        lm[1] = 300f              // wrist below knuckles -> hand size 100 px
        lm[8 * 3 + 1] = tipY      // index tip
        return lm
    }

    @Test fun tapDetectedOnce() {
        val d = TapDetector()
        val ys = floatArrayOf(250f, 250f, 250f, 255f, 260f, 265f, 265f, 265f, 265f, 265f)
        var taps = 0
        ys.forEachIndexed { i, y -> taps += d.update(handAt(tipY = y), 1000L + i * 33, 0f).count { it.finger == 1 } }
        assertEquals(1, taps)
    }

    @Test fun slowDriftIsNotATap() {
        val d = TapDetector()
        var taps = 0
        for (i in 0 until 40) taps += d.update(handAt(tipY = 250f + i * 0.5f), 1000L + i * 33, 0f).size
        assertEquals(0, taps)
    }

    @Test fun calibrationFromHomeRow() {
        // Camera facing the user: user's left hand appears on the image right, keyboard rows run towards the camera (down).
        fun hand(indexTipX: Float): Hand {
            val lm = FloatArray(63)
            for (i in 0 until 21) { lm[3 * i] = indexTipX; lm[3 * i + 1] = 300f }
            lm[0 * 3 + 1] = 200f  // wrist farther from camera -> higher in image
            lm[9 * 3 + 1] = 300f
            lm[8 * 3] = indexTipX; lm[8 * 3 + 1] = 330f
            return Hand(lm)
        }
        val left = hand(400f)   // user's left index (F) on image right
        val right = hand(250f)  // user's right index (J)
        val c = Calibration.fromHomeRow(left, right, 1f)
        assertNotNull(c)
        val inv = c!!.h.inverse()
        val f = inv.map(Vec2(400f, 330f)); val j = inv.map(Vec2(250f, 330f))
        assertEquals(5.25f, f.x, 0.01f); assertEquals(8.25f, j.x, 0.01f)
        assertTrue(c.uDir.x < 0)  // user's right is image left
    }

    @Test fun engineStickyShift() {
        val sent = ArrayList<Pair<Int, Int>>()
        val e = CamKeyEngine(Settings(), object : CamKeyEngine.Callbacks {
            override fun sendKey(usage: Int, mods: Int) { sent.add(usage to mods) }
            override fun sendMouse(dx: Int, dy: Int, buttons: Int, wheel: Int) {}
            override fun onKeyFeedback(key: Key?) {}
            override fun onModeChanged(mode: Mode) {}
            override fun onCalibrated(cal: Calibration) {}
        })
        e.toggleSticky(Hid.MOD_SHIFT)
        e.virtualKey(0x04)
        e.virtualKey(0x05)
        assertEquals(listOf(0x04 to Hid.MOD_SHIFT, 0x05 to 0), sent)
    }
}
