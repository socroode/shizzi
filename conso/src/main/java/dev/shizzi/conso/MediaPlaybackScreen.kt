package dev.shizzi.conso

import android.net.Uri
import android.view.Window
import android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
import android.webkit.WebMessage
import android.webkit.WebMessagePort
import android.webkit.WebView

/** UI-thread only. The same window hosts the inline and fullscreen video views. */
internal class MediaPlaybackScreen(private val window: Window, private val routerHost: String) {
    private val origin = Uri.parse("https://$routerHost")
    private var generation = 0L
    private var receiver: WebMessagePort? = null
    private var resumed = false
    private var playing = false
    private var applied = false

    fun install(view: WebView, script: String) {
        if (!LocalMediaWebSupport.isPlayerPage(view.url, routerHost)) {
            view.evaluateJavascript(script, null)
            return
        }
        val page = generation
        view.evaluateJavascript(script) {
            if (page != generation || !LocalMediaWebSupport.isPlayerPage(view.url, routerHost)) {
                return@evaluateJavascript
            }
            // Both commit-visible and page-finished can inject the script. The latter
            // also covers a first injection before DOMContentLoaded.
            receiver?.close()
            val (local, remote) = view.createWebMessageChannel()
            receiver = local
            local.setWebMessageCallback(object : WebMessagePort.WebMessageCallback() {
                override fun onMessage(port: WebMessagePort, message: WebMessage) {
                    if (receiver !== local) return
                    playing = message.data == "playing" &&
                        LocalMediaWebSupport.isPlayerPage(view.url, routerHost)
                    updateWindow()
                }
            })
            view.postWebMessage(WebMessage("shizzi-video-screen", arrayOf(remote)), origin)
        }
    }

    fun setResumed(value: Boolean) {
        resumed = value
        updateWindow()
    }

    fun reset() {
        generation++
        receiver?.close()
        receiver = null
        playing = false
        updateWindow()
    }

    private fun updateWindow() {
        val keepOn = resumed && playing
        if (applied == keepOn) return
        applied = keepOn
        if (keepOn) window.addFlags(FLAG_KEEP_SCREEN_ON) else window.clearFlags(FLAG_KEEP_SCREEN_ON)
    }
}
