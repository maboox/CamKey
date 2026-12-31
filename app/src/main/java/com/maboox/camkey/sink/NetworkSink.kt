package com.maboox.camkey.sink

import android.content.Context
import android.net.wifi.WifiManager
import java.io.BufferedOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.Base64
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * Sends events to CamKey Receiver on the computer over TCP. Used for Wi-Fi and for USB
 * (USB = adb reverse tcp:47820 tcp:47820, then we connect to 127.0.0.1).
 * Protocol, one line per event:  K usage mods | M dx dy buttons wheel | T base64(utf8) | P (ping)
 */
class NetworkSink(
    private val host: String,
    private val port: Int,
    override val name: String,
    private val status: (String) -> Unit,
) : InputSink {
    private val queue = LinkedBlockingQueue<String>(1024)
    @Volatile private var running = true
    @Volatile private var connected = false
    private val thread = Thread({ loop() }, "camkey-net").apply { isDaemon = true; start() }

    private fun loop() {
        while (running) {
            try {
                Socket().use { s ->
                    s.tcpNoDelay = true
                    s.connect(InetSocketAddress(host, port), 3000)
                    queue.clear()
                    connected = true
                    status("✓ $name → $host")
                    val out = BufferedOutputStream(s.getOutputStream())
                    out.write("H CamKey 1\n".toByteArray()); out.flush()
                    while (running) {
                        var msg: String? = queue.poll(1, TimeUnit.SECONDS) ?: "P"
                        while (msg != null) {
                            out.write((msg + "\n").toByteArray(Charsets.UTF_8))
                            msg = queue.poll()
                        }
                        out.flush()
                    }
                }
            } catch (e: Exception) {
                // fall through to retry
            }
            connected = false
            if (running) {
                status("… $name: $host:$port")
                try { Thread.sleep(1500) } catch (e: InterruptedException) { return }
            }
        }
    }

    override fun isReady() = connected
    override fun keyTap(usage: Int, mods: Int) { if (connected) queue.offer("K $usage $mods") }
    override fun mouse(dx: Int, dy: Int, buttons: Int, wheel: Int) { if (connected) queue.offer("M $dx $dy $buttons $wheel") }
    override fun text(s: String) {
        if (connected) queue.offer("T " + Base64.getEncoder().encodeToString(s.toByteArray(Charsets.UTF_8)))
    }
    override fun close() { running = false; connected = false; thread.interrupt() }

    companion object { const val PORT = 47820; const val DISCOVERY_PORT = 47821 }
}

/** Finds CamKey Receivers on the local network (they broadcast "CAMKEY1 <name> <port>" every second). */
object Discovery {
    data class Found(val name: String, val host: String, val port: Int)

    fun scan(ctx: Context, timeoutMs: Long = 2500): List<Found> {
        val wifi = ctx.applicationContext.getSystemService(WifiManager::class.java)
        val lock = wifi?.createMulticastLock("camkey")?.apply { setReferenceCounted(false); acquire() }
        val found = LinkedHashMap<String, Found>()
        try {
            DatagramSocket(null).use { sock ->
                sock.reuseAddress = true
                sock.broadcast = true
                sock.bind(InetSocketAddress(NetworkSink.DISCOVERY_PORT))
                sock.soTimeout = 300
                val buf = ByteArray(512)
                val end = System.currentTimeMillis() + timeoutMs
                while (System.currentTimeMillis() < end) {
                    val p = DatagramPacket(buf, buf.size)
                    try { sock.receive(p) } catch (e: SocketTimeoutException) { continue }
                    val parts = String(p.data, 0, p.length).trim().split(" ")
                    if (parts.size >= 3 && parts[0] == "CAMKEY1") {
                        val h = p.address?.hostAddress ?: continue
                        found[h] = Found(parts[1], h, parts[2].toIntOrNull() ?: NetworkSink.PORT)
                    }
                }
            }
        } catch (e: Exception) {
        } finally {
            try { lock?.release() } catch (e: Exception) {}
        }
        return found.values.toList()
    }
}
