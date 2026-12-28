package dev.shizzi.conso

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalMediaWebSupportTest {

    @Test
    fun onlyThePairedPlayerCanReportScreenState() {
        val router = "192.0.2.1"
        assertTrue(LocalMediaWebSupport.isPlayerPage("https://$router:443/media/play?id=7#liste=x", router))
        listOf(
            null, "https://$router/media/library", "https://$router/media/playback",
            "https://$router/media/stream?id=7", "https://$router/media/%70lay",
            "http://$router/media/play", "https://$router:8443/media/play",
            "https://other.example/media/play", "https://user@$router/media/play",
        ).forEach { url ->
            assertFalse(url, LocalMediaWebSupport.isPlayerPage(url, router))
        }
    }

    @Test
    fun onlyHtmlPagesOnThePairedMediaPortalReceiveEnhancements() {
        val router = "192.0.2.1"
        listOf(
            "https://192.0.2.1/media",
            "https://192.0.2.1/media/",
            "https://192.0.2.1:443/media/index.html",
            "https://192.0.2.1/media/library?folder=series",
            "https://192.0.2.1/media/play?id=episode#liste=folder",
        ).forEach { url ->
            assertTrue(url, LocalMediaWebSupport.isMediaPage(url, router))
        }
        listOf(
            null,
            "https://192.0.2.1/",
            "https://192.0.2.1/media/health",
            "https://192.0.2.1/media/stream?id=episode",
            "https://192.0.2.1/media-other",
            "https://192.0.2.1.evil.example/media/",
            "https://other.example/media/",
            "https://192.0.2.1:8443/media/",
            "https://unknown@192.0.2.1/media/",
            "http://192.0.2.1/media/",
        ).forEach { url ->
            assertFalse(url, LocalMediaWebSupport.isMediaPage(url, router))
        }
    }

    @Test
    fun wifiWithoutInternetStillCountsAsLocalNetworkAvailable() {
        assertTrue(LocalMediaWebSupport.shouldKeepNetworkAvailable(true))
        assertFalse(LocalMediaWebSupport.shouldKeepNetworkAvailable(false))
    }

    @Test
    fun fullscreenFallbackDoesNotDependOnInternet() {
        val script = LocalMediaWebSupport.fullscreenScript

        listOf(
            "requestFullscreen",
            "webkitRequestFullscreen",
            "webkitEnterFullscreen",
            "Plein écran",
            "MutationObserver",
            "querySelectorAll('video')",
        ).forEach { expected ->
            assertTrue("missing $expected", script.contains(expected))
        }

        assertFalse(script.contains("fetch("))
        assertFalse(script.contains("http://"))
        assertFalse(script.contains("https://"))
        assertFalse(script.contains("navigator.onLine"))
    }
}
