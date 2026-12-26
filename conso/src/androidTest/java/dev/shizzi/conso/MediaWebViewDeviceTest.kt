package dev.shizzi.conso

import android.os.SystemClock
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

@RunWith(AndroidJUnit4::class)
class MediaWebViewDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val router = "192.0.2.1"
    private val libraryUrl = "https://$router/media/library?folder=dossier"

    @Test
    fun packagedMediaScriptSortsTheFolderAndWaitsForTheNextEpisodeChoice() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var mediaView: WebView
            scenario.onActivity { activity ->
                val asset = activity.assets.open(LocalMediaWebSupport.MEDIA_SCRIPT_ASSET)
                    .bufferedReader().use { it.readText() }
                mediaView = WebView(activity).apply {
                    settings.javaScriptEnabled = true
                    webViewClient = object : WebViewClient() {
                        override fun shouldInterceptRequest(
                            view: WebView?,
                            request: WebResourceRequest?,
                        ): WebResourceResponse {
                            val content = when (request?.url?.path) {
                                "/media/library" -> folderPage()
                                "/media/play" -> playerPage()
                                else -> ""
                            }
                            return WebResourceResponse("text/html", "UTF-8", content.byteInputStream())
                        }

                        override fun onPageFinished(view: WebView, url: String) {
                            LocalMediaWebSupport.scriptForPage(url, router, "") { asset }?.let { script ->
                                view.evaluateJavascript(script, null)
                            }
                        }
                    }
                }
                activity.setContentView(mediaView)
                mediaView.loadUrl(libraryUrl)
            }
            try {
                awaitTrue(
                    mediaView,
                    "Array.from(document.querySelectorAll('.poster')).map(a => a.textContent).join('|')" +
                        " === 'Épisode 1|EP2 - Le retour|10 - La suite'",
                )
                evaluate(mediaView, "document.querySelectorAll('.poster')[1].click()")
                awaitTrue(mediaView, "location.search === '?id=2' && Boolean(document.querySelector('dialog'))")
                evaluate(
                    mediaView,
                    """
                    var video = document.querySelector('video');
                    Object.defineProperty(video, 'ended', {value:true});
                    video.dispatchEvent(new Event('ended'));
                    """.trimIndent(),
                )
                awaitTrue(mediaView, "Boolean(document.querySelector('dialog[open] [data-next]:not([hidden])'))")
                assertEquals("\"?id=2\"", evaluate(mediaView, "location.search"))
                assertEquals("\"?id=10\"", evaluate(mediaView, "document.querySelector('[data-next]').search"))
                assertEquals("\"$libraryUrl\"", evaluate(mediaView, "document.querySelector('[data-back]').href"))
            } finally {
                scenario.onActivity {
                    (mediaView.parent as? ViewGroup)?.removeView(mediaView)
                    mediaView.destroy()
                }
            }
        }
    }

    private fun awaitTrue(view: WebView, expression: String) {
        val deadline = SystemClock.elapsedRealtime() + 15_000
        while (SystemClock.elapsedRealtime() < deadline) {
            if (evaluate(view, expression) == "true") return
            SystemClock.sleep(100)
        }
        assertEquals(expression, "true", evaluate(view, expression))
    }

    private fun evaluate(view: WebView, script: String): String {
        val result = AtomicReference<String>()
        val finished = CountDownLatch(1)
        instrumentation.runOnMainSync {
            view.evaluateJavascript(script) { value ->
                result.set(value)
                finished.countDown()
            }
        }
        assertTrue("WebView script did not return", finished.await(8, TimeUnit.SECONDS))
        return result.get()
    }

    private fun folderPage(): String = """
        <!doctype html><html lang="fr"><meta charset="utf-8"><body>
        <div class="poster-grid">
          <a class="poster catalog-card" data-title="10 - La suite" href="play?id=10"><strong>10 - La suite</strong></a>
          <a class="poster catalog-card" data-title="EP2 - Le retour" href="play?id=2"><strong>EP2 - Le retour</strong></a>
          <a class="poster catalog-card" data-title="Épisode 1" href="play?id=1"><strong>Épisode 1</strong></a>
        </div></body></html>
    """.trimIndent()

    private fun playerPage(): String = """
        <!doctype html><html lang="fr"><meta charset="utf-8"><body>
        <a class="back" href="library?folder=dossier">Retour</a>
        <h1>EP2 - Le retour</h1><div class="player"><video controls playsinline></video></div>
        </body></html>
    """.trimIndent()
}
