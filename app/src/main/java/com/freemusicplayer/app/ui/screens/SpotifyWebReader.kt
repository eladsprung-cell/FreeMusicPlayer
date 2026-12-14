package com.freemusicplayer.app.ui.screens

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.requiredHeight
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.freemusicplayer.app.data.ImportItem
import com.freemusicplayer.app.data.SpotifyWebParser
import kotlinx.coroutines.delay
import java.util.TreeMap

/**
 * Reads a whole public Spotify playlist (any length) by opening its web page in an invisible
 * WebView: Spotify's own page loads the songs, and the script below collects their names.
 * Two methods: repeat the page's own "load more songs" request, or scroll the list and read rows.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun SpotifyWebReader(
    type: String, id: String,
    onProgress: (Int, Int) -> Unit,
    onDone: (name: String?, items: List<ImportItem>) -> Unit,
) {
    val st = remember { ReaderState() }
    val progress = androidx.compose.runtime.rememberUpdatedState(onProgress)
    val done = androidx.compose.runtime.rememberUpdatedState(onDone)
    val main = remember { Handler(Looper.getMainLooper()) }

    fun finish() {
        if (st.finished) return
        st.finished = true
        done.value(st.name, st.collected())
    }

    val bridge = remember {
        object {
            @JavascriptInterface fun page(offset: Int, json: String) {
                val parsed = SpotifyWebParser.parsePage(json)
                main.post {
                    if (parsed.name != null && st.name == null) st.name = parsed.name
                    if (parsed.items.isNotEmpty()) st.pages[offset] = parsed.items
                    progress.value(st.collected().size, parsed.total)
                }
            }
            @JavascriptInterface fun row(index: Int, title: String, artist: String) {
                main.post {
                    if (title.isNotBlank()) st.rows[index] = ImportItem(title.trim(), artist.trim())
                    progress.value(st.collected().size, 0)
                }
            }
            @JavascriptInterface fun title(t: String) { main.post { if (st.name == null && t.isNotBlank()) st.name = t } }
            @JavascriptInterface fun done() { main.post { finish() } }
        }
    }

    // Give up after 3 minutes with whatever was read.
    LaunchedEffect(Unit) { delay(180_000); finish() }

    AndroidView(
        modifier = Modifier.fillMaxWidth().requiredHeight(700.dp).alpha(0f),
        factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                settings.userAgentString = DESKTOP_UA
                settings.blockNetworkImage = true
                addJavascriptInterface(bridge, "FMP")
                val script = HOOK_JS
                val early = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
                if (early) WebViewCompat.addDocumentStartJavaScript(this, script, setOf("https://open.spotify.com"))
                webViewClient = object : WebViewClient() {
                    override fun onPageStarted(view: WebView, url: String?, favicon: android.graphics.Bitmap?) {
                        if (!early) view.evaluateJavascript(script, null)
                    }
                    override fun onPageFinished(view: WebView, url: String?) {
                        // If the page's own request wasn't seen, fall back to scrolling the list.
                        view.postDelayed({ if (!st.finished) view.evaluateJavascript("window.__fmpFallback && window.__fmpFallback()", null) }, 12_000)
                    }
                }
                loadUrl("https://open.spotify.com/$type/$id")
            }
        },
    )
    DisposableEffect(Unit) { onDispose { st.finished = true } }
}

private class ReaderState {
    val pages = TreeMap<Int, List<ImportItem>>()
    val rows = TreeMap<Int, ImportItem>()
    var name: String? = null
    var finished = false
    fun collected(): List<ImportItem> =
        if (pages.values.sumOf { it.size } >= rows.size) pages.values.flatten() else rows.values.toList()
}

private const val DESKTOP_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

/** Runs inside the Spotify page. */
private val HOOK_JS = """
(function () {
  if (window.__fmpHooked) return; window.__fmpHooked = true;
  var origFetch = window.fetch.bind(window);
  var started = false;
  function findTotal(o, depth) {
    if (!o || typeof o !== 'object' || depth > 12) return 0;
    if (typeof o.totalCount === 'number' && (o.items || o.__typename)) return o.totalCount;
    for (var k in o) { var t = findTotal(o[k], depth + 1); if (t) return t; }
    return 0;
  }
  function headersOf(h) {
    var out = {};
    if (!h) return out;
    if (typeof Headers !== 'undefined' && h instanceof Headers) { h.forEach(function (v, k) { out[k] = v; }); return out; }
    if (Array.isArray(h)) { h.forEach(function (p) { out[p[0]] = p[1]; }); return out; }
    for (var k in h) out[k] = h[k];
    return out;
  }
  async function loadAll(url, init, total) {
    var isPost = init.body && String(init.body).indexOf('fetchPlaylist') >= 0;
    for (var offset = 0; offset < Math.max(total, 1) && offset < 10000; offset += 100) {
      var u = url, body = init.body;
      try {
        if (isPost) {
          var b = JSON.parse(String(init.body)); b.variables.offset = offset; b.variables.limit = 100; body = JSON.stringify(b);
        } else {
          var parsed = new URL(url); var v = JSON.parse(parsed.searchParams.get('variables'));
          v.offset = offset; v.limit = 100; parsed.searchParams.set('variables', JSON.stringify(v)); u = parsed.toString();
        }
        var r = await origFetch(u, { method: init.method || (isPost ? 'POST' : 'GET'), headers: headersOf(init.headers), body: isPost ? body : undefined, credentials: 'include' });
        var t = await r.text();
        FMP.page(offset, t);
        if (!total) { try { total = findTotal(JSON.parse(t), 0); } catch (e) {} }
      } catch (e) { break; }
    }
    FMP.done();
  }
  window.fetch = async function (input, init) {
    var url = (typeof input === 'string') ? input : (input && input.url) || '';
    var res = await origFetch(input, init);
    try {
      var body = init && init.body ? String(init.body) : '';
      if (!started && url.indexOf('pathfinder') >= 0 && (body.indexOf('fetchPlaylist') >= 0 || url.indexOf('fetchPlaylist') >= 0)) {
        started = true;
        var copy = await res.clone().text();
        var total = 0; try { total = findTotal(JSON.parse(copy), 0); } catch (e) {}
        var initCopy = { method: init ? init.method : 'GET', headers: init ? init.headers : {}, body: init ? init.body : undefined };
        if (!initCopy.headers || Object.keys(headersOf(initCopy.headers)).length === 0) {
          if (input && input.headers) initCopy.headers = input.headers;
        }
        loadAll(url, initCopy, total);
      }
    } catch (e) {}
    return res;
  };
  // Fallback: scroll the song list and read each row.
  window.__fmpFallback = async function () {
    if (started) return; started = true;
    var h1 = document.querySelector('h1'); if (h1) FMP.title(h1.innerText);
    var seen = 0, still = 0;
    for (var round = 0; round < 400 && still < 6; round++) {
      var list = document.querySelectorAll('[data-testid="tracklist-row"]');
      var before = seen;
      list.forEach(function (row) {
        var holder = row.closest('[aria-rowindex]');
        var idx = holder ? parseInt(holder.getAttribute('aria-rowindex')) : -1;
        var link = row.querySelector('[data-testid="internal-track-link"]') || row.querySelector('a[href*="/track/"]');
        var artist = row.querySelector('a[href*="/artist/"]');
        if (link && idx >= 0) { FMP.row(idx, link.innerText, artist ? artist.innerText : ''); if (idx > seen) seen = idx; }
      });
      still = (seen === before) ? still + 1 : 0;
      var last = list[list.length - 1];
      if (last) last.scrollIntoView();
      var scroller = document.querySelector('[data-overlayscrollbars-viewport]') || document.scrollingElement;
      if (scroller) scroller.scrollTop = scroller.scrollTop + 1200;
      await new Promise(function (r) { setTimeout(r, 700); });
    }
    FMP.done();
  };
})();
""".trimIndent()
