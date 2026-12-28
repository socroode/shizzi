package dev.shizzi.conso

import org.json.JSONObject
import java.net.URI

internal object LocalMediaWebSupport {
    const val MEDIA_SCRIPT_ASSET = "shizzi-media.js"

    fun shouldKeepNetworkAvailable(hasWifiTransport: Boolean): Boolean =
        hasWifiTransport

    private fun portalPath(url: String?, routerHost: String): String? {
        val page = url?.let { runCatching { URI(it) }.getOrNull() } ?: return null
        if (page.scheme != "https" || page.host != routerHost || page.userInfo != null ||
            (page.port != -1 && page.port != 443)
        ) return null
        return page.rawPath
    }

    fun isPlayerPage(url: String?, routerHost: String): Boolean =
        portalPath(url, routerHost) == "/media/play"

    fun isMediaPage(url: String?, routerHost: String): Boolean =
        when (portalPath(url, routerHost)) {
            "/media", "/media/", "/media/index.html", "/media/library", "/media/play" -> true
            else -> false
        }

    fun scriptForPage(
        url: String?,
        routerHost: String,
        routerPin: String,
        mediaScript: () -> String,
    ): String? {
        if (!isMediaPage(url, routerHost)) return null
        val origin = JSONObject.quote("https://$routerHost")
        val routerId = JSONObject.quote(routerPin)
        return """
            (function () {
                if (location.origin !== $origin) return;
                function installMedia() {
                    try {
                        ${mediaScript().trimEnd()}($routerId, $origin);
                    } finally {
                        $fullscreenScript
                    }
                }
                if (document.readyState === 'loading') {
                    document.addEventListener('DOMContentLoaded', installMedia, { once: true });
                } else {
                    installMedia();
                }
            })();
        """.trimIndent()
    }

    val fullscreenScript: String = """
        (function(){
          if(window.__shizziFullscreenInstalled)return;
          window.__shizziFullscreenInstalled=true;

          function enterFullscreen(video){
            try{
              if(video.requestFullscreen){
                var result=video.requestFullscreen();
                if(result&&result.catch)result.catch(function(){});
                return;
              }
              if(video.webkitRequestFullscreen){
                video.webkitRequestFullscreen();
                return;
              }
              if(video.webkitEnterFullscreen){
                video.webkitEnterFullscreen();
              }
            }catch(_){}
          }

          function install(){
            var videos=document.querySelectorAll('video');
            videos.forEach(function(video){
              if(video.dataset.shizziFullscreenReady==='1')return;
              video.dataset.shizziFullscreenReady='1';

              var parent=video.parentElement||document.body;
              var button=document.createElement('button');
              button.type='button';
              button.textContent='⛶ Plein écran';
              button.className='shizzi-fullscreen-button';
              button.setAttribute('aria-label','Plein écran');
              button.style.cssText='display:block;width:100%;margin:10px 0 0;padding:13px 16px;border:0;border-radius:14px;background:#2563eb;color:#fff;font:700 16px system-ui,sans-serif;';
              button.addEventListener('click',function(){enterFullscreen(video)});
              parent.appendChild(button);
            });
          }

          install();
          new MutationObserver(install).observe(document.documentElement,{childList:true,subtree:true});
        })();
    """.trimIndent()
}
