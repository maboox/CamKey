package com.maboox.camkey.sink

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import com.maboox.camkey.core.Hid
import java.util.concurrent.Executors

/**
 * Makes the phone a real Bluetooth keyboard + mouse (HID device profile, Android 9+).
 * The computer needs no software: just pair it like any Bluetooth keyboard.
 */
@SuppressLint("MissingPermission")
class BluetoothHidSink(private val ctx: Context, private val status: (String) -> Unit) : InputSink {
    override val name = "Bluetooth"
    private val adapter = ctx.getSystemService(BluetoothManager::class.java)?.adapter
    @Volatile private var hid: BluetoothHidDevice? = null
    @Volatile private var host: BluetoothDevice? = null
    private val sendExec = Executors.newSingleThreadExecutor()
    private val cbExec = Executors.newSingleThreadExecutor()

    private val callback = object : BluetoothHidDevice.Callback() {
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
            status(if (registered) "Bluetooth ✓ – pair / connect from your computer" else "Bluetooth: not registered")
            if (registered && pluggedDevice != null) hid?.connect(pluggedDevice)
        }

        override fun onConnectionStateChanged(device: BluetoothDevice, state: Int) {
            when (state) {
                BluetoothProfile.STATE_CONNECTED -> { host = device; status("✓ Bluetooth → ${device.name ?: device.address}") }
                BluetoothProfile.STATE_CONNECTING -> status("Bluetooth: connecting…")
                BluetoothProfile.STATE_DISCONNECTED -> { if (host == device) host = null; status("Bluetooth: disconnected") }
            }
        }

        override fun onGetReport(device: BluetoothDevice, type: Byte, id: Byte, bufferSize: Int) {
            hid?.replyReport(device, type, id, if (id.toInt() == 2) ByteArray(4) else ByteArray(8))
        }
    }

    private val listener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            if (profile != BluetoothProfile.HID_DEVICE) return
            val h = proxy as BluetoothHidDevice
            hid = h
            val sdp = BluetoothHidDeviceAppSdpSettings(
                "CamKey", "CamKey camera keyboard & mouse", "CamKey",
                BluetoothHidDevice.SUBCLASS1_COMBO, DESCRIPTOR
            )
            val ok = try { h.registerApp(sdp, null, null, cbExec, callback) } catch (e: Exception) { false }
            if (!ok) status("Bluetooth keyboard mode is not supported on this phone")
        }

        override fun onServiceDisconnected(profile: Int) { hid = null; host = null }
    }

    fun start(): Boolean {
        val a = adapter
        if (a == null || !a.isEnabled) { status("Bluetooth is off"); return false }
        return a.getProfileProxy(ctx, listener, BluetoothProfile.HID_DEVICE)
    }

    fun bondedDevices(): List<BluetoothDevice> = try { adapter?.bondedDevices?.toList() ?: emptyList() } catch (e: Exception) { emptyList() }

    fun connect(d: BluetoothDevice) {
        status("Bluetooth: connecting to ${d.name ?: d.address}…")
        hid?.connect(d)
    }

    override fun isReady() = host != null

    private fun send(id: Int, data: ByteArray) {
        val h = host ?: return
        try { hid?.sendReport(h, id, data) } catch (e: Exception) {}
    }

    override fun keyTap(usage: Int, mods: Int) {
        if (host == null) return
        sendExec.execute {
            send(1, byteArrayOf(mods.toByte(), 0, usage.toByte(), 0, 0, 0, 0, 0))
            try { Thread.sleep(8) } catch (e: InterruptedException) {}
            send(1, ByteArray(8))
        }
    }

    override fun mouse(dx: Int, dy: Int, buttons: Int, wheel: Int) {
        if (host == null) return
        sendExec.execute { send(2, byteArrayOf(buttons.toByte(), dx.toByte(), dy.toByte(), wheel.toByte())) }
    }

    override fun text(s: String) {
        for (c in s) {
            val (u, shift) = Hid.forChar(c) ?: continue
            keyTap(u, if (shift) Hid.MOD_SHIFT else 0)
        }
    }

    override fun close() {
        try {
            host?.let { hid?.disconnect(it) }
            hid?.unregisterApp()
            adapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, hid)
        } catch (e: Exception) {}
        host = null
        sendExec.shutdown()
    }

    companion object {
        private val DESCRIPTOR: ByteArray = intArrayOf(
            // Keyboard, report id 1: modifiers, reserved, 6 keys
            0x05, 0x01, 0x09, 0x06, 0xA1, 0x01, 0x85, 0x01,
            0x05, 0x07, 0x19, 0xE0, 0x29, 0xE7, 0x15, 0x00, 0x25, 0x01, 0x75, 0x01, 0x95, 0x08, 0x81, 0x02,
            0x95, 0x01, 0x75, 0x08, 0x81, 0x01,
            0x95, 0x05, 0x75, 0x01, 0x05, 0x08, 0x19, 0x01, 0x29, 0x05, 0x91, 0x02,
            0x95, 0x01, 0x75, 0x03, 0x91, 0x01,
            0x95, 0x06, 0x75, 0x08, 0x15, 0x00, 0x25, 0x65, 0x05, 0x07, 0x19, 0x00, 0x29, 0x65, 0x81, 0x00,
            0xC0,
            // Mouse, report id 2: buttons, x, y, wheel
            0x05, 0x01, 0x09, 0x02, 0xA1, 0x01, 0x85, 0x02, 0x09, 0x01, 0xA1, 0x00,
            0x05, 0x09, 0x19, 0x01, 0x29, 0x03, 0x15, 0x00, 0x25, 0x01, 0x95, 0x03, 0x75, 0x01, 0x81, 0x02,
            0x95, 0x01, 0x75, 0x05, 0x81, 0x01,
            0x05, 0x01, 0x09, 0x30, 0x09, 0x31, 0x09, 0x38, 0x15, 0x81, 0x25, 0x7F, 0x75, 0x08, 0x95, 0x03, 0x81, 0x06,
            0xC0, 0xC0,
        ).map { it.toByte() }.toByteArray()
    }
}
