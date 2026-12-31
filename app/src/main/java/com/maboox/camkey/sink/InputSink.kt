package com.maboox.camkey.sink

/** Where key presses and mouse movement go. */
interface InputSink {
    val name: String
    fun isReady(): Boolean
    fun keyTap(usage: Int, mods: Int)
    fun mouse(dx: Int, dy: Int, buttons: Int, wheel: Int)
    fun text(s: String)
    fun close()
}

/** Test mode: nothing leaves the phone, typed text is shown on screen. */
class LocalSink : InputSink {
    override val name = "local"
    override fun isReady() = true
    override fun keyTap(usage: Int, mods: Int) {}
    override fun mouse(dx: Int, dy: Int, buttons: Int, wheel: Int) {}
    override fun text(s: String) {}
    override fun close() {}
}
