package id.musemulti.app.session

import kotlinx.serialization.json.JsonPrimitive

/**
 * In-page scripts that read the signed-in account's token balance from Muse's own web client.
 *
 * Muse does not render a token balance on the chat page; the value lives behind the Next.js
 * server action `fetchSubscriptionAction` (POST `/`, header `next-action: <id>`, body
 * `[{"includeAgreement":true}]`), which the Settings → General dialog calls. The script replays
 * exactly that same-origin request with the WebView's own cookies (nothing is copied out of the
 * WebView) and stores the compact result on `window.__museMultiUsage` for the Kotlin poller.
 *
 * `evaluateJavascript` does not await promises, so every async step writes its result into a
 * window slot and returns immediately; Kotlin polls a tiny read script until the slot is filled.
 *
 * The action id is tied to Muse's deployment. [DEFAULT_ACTION_ID] was captured from the live
 * bundle on 2026-12-29 (`createServerReference("40c9…", …, "fetchSubscriptionAction")`). If Muse
 * rotates it, [discoveryScript] re-scans the already loaded same-origin JS chunks for the
 * current id (`next-action` not found → discovery → retry).
 */
object UsageScripts {
    const val DEFAULT_ACTION_ID = "40c985ea28ddf1a46e03882544f090568fddef8571"
    private val ACTION_ID_RE = Regex("^[0-9a-f]{40,64}$")

    fun isValidActionId(id: String): Boolean = ACTION_ID_RE.matches(id)

    private const val STATE_SLOT = "__museMultiUsage"
    private const val DISCOVERY_SLOT = "__museMultiUsageDiscovery"
    private const val SCANNED_SLOT = "__museMultiScanned"

    fun buildFetchScript(actionId: String): String? {
        if (!isValidActionId(actionId)) return null
        val idJs = JsonPrimitive(actionId).toString()
        return """
(function(){
  try {
    window.$STATE_SLOT = null;
    if (location.origin !== 'https://muse.ai') {
      window.$STATE_SLOT = { schema: 1, ok: false, error: 'origin' };
      return JSON.stringify({ ack: 'done' });
    }
    var ctrl = null;
    var timer = null;
    try {
      ctrl = new AbortController();
      timer = setTimeout(function(){ try { ctrl.abort(); } catch (e) {} }, 6500);
    } catch (e) {}
    var opts = {
      method: 'POST',
      credentials: 'same-origin',
      cache: 'no-store',
      redirect: 'error',
      headers: {
        'accept': 'text/x-component',
        'next-action': $idJs,
        'content-type': 'text/plain;charset=UTF-8'
      },
      body: '[{"includeAgreement":true}]'
    };
    if (ctrl) { opts.signal = ctrl.signal; }
    fetch('/', opts).then(function(r){
      if (!r.ok) {
        var notFound = false;
        try { notFound = r.headers.get('x-nextjs-action-not-found') === '1'; } catch (e) {}
        return { schema: 1, ok: false, error: notFound ? 'action_not_found' : ('http_' + r.status) };
      }
      return r.text().then(function(t){
        var lines = String(t || '').split('\n');
        for (var i = lines.length - 1; i >= 0; i--) {
          var line = lines[i];
          var p = line.indexOf(':');
          if (p < 0) { continue; }
          var body = line.slice(p + 1).trim();
          if (body.charAt(0) !== '{') { continue; }
          try {
            var obj = JSON.parse(body);
            if (obj && obj.subscription && typeof obj.subscription === 'object') {
              return { schema: 1, ok: true, subscription: obj.subscription };
            }
          } catch (e) {}
        }
        return { schema: 1, ok: false, error: 'bad_response' };
      });
    }).catch(function(e){
      var aborted = false;
      try { aborted = !!(e && (e.name === 'AbortError' || String(e).toLowerCase().indexOf('abort') >= 0)); } catch (x) {}
      return { schema: 1, ok: false, error: aborted ? 'timeout' : 'network' };
    }).then(function(res){
      if (timer) { try { clearTimeout(timer); } catch (e) {} }
      window.$STATE_SLOT = res;
    });
    return JSON.stringify({ ack: 'started' });
  } catch (e) {
    try { window.$STATE_SLOT = { schema: 1, ok: false, error: 'exception' }; } catch (x) {}
    return JSON.stringify({ ack: 'failed' });
  }
})()
        """.trimIndent()
    }

    val readScript: String = """
(function(){
  try {
    var v = window.$STATE_SLOT;
    if (v === undefined || v === null) { return JSON.stringify({ schema: 1, pending: true }); }
    window.$STATE_SLOT = null;
    return JSON.stringify(v);
  } catch (e) {
    return JSON.stringify({ schema: 1, ok: false, error: 'exception' });
  }
})()
    """.trimIndent()

    /**
     * Scans same-origin `/_next/static/**/*.js` resources already known to the page (resource
     * timing + `<script src>`) for `createServerReference("<id>", …, "fetchSubscriptionAction")`.
     * Uses the WebView HTTP cache first (`force-cache`) and remembers scanned URLs in a page
     * global so repeated attempts only look at newly loaded chunks.
     */
    val discoveryScript: String = """
(function(){
  try {
    window.$DISCOVERY_SLOT = null;
    if (location.origin !== 'https://muse.ai') {
      window.$DISCOVERY_SLOT = { schema: 1, ok: false, error: 'origin' };
      return JSON.stringify({ ack: 'done' });
    }
    var seen = window.$SCANNED_SLOT;
    if (!seen) { seen = {}; window.$SCANNED_SLOT = seen; }
    var urls = [];
    var add = function(u) {
      try {
        if (!u) { return; }
        var abs = new URL(String(u), location.href).href;
        if (abs.indexOf(location.origin + '/') !== 0) { return; }
        var path = abs.split('?')[0].split('#')[0];
        if (path.indexOf('/_next/static/') < 0) { return; }
        if (path.slice(-3) !== '.js') { return; }
        if (seen[abs] || urls.indexOf(abs) !== -1) { return; }
        if (urls.length < 400) { urls.push(abs); }
      } catch (e) {}
    };
    try {
      var entries = (window.performance && performance.getEntriesByType) ? performance.getEntriesByType('resource') : [];
      for (var i = 0; i < entries.length; i++) { add(entries[i].name); }
      var scripts = document.querySelectorAll('script[src]');
      for (var j = 0; j < scripts.length; j++) { add(scripts[j].src || scripts[j].getAttribute('src')); }
    } catch (e) {}
    var found = null;
    var pat = /createServerReference\)?\(\s*["']([0-9a-f]{40,64})["'][^)]{0,400}?["']fetchSubscriptionAction["']/;
    var idx = 0;
    var worker = function() {
      if (found || idx >= urls.length) { return Promise.resolve(); }
      var u = urls[idx++];
      return fetch(u, { credentials: 'omit', cache: 'force-cache' }).then(function(r){
        return r.ok ? r.text() : '';
      }).then(function(t){
        if (!found && t) {
          var m = pat.exec(t);
          if (m) { found = m[1]; }
        }
      }).catch(function(){}).then(function(){
        seen[u] = true;
      }).then(worker);
    };
    var workers = [];
    for (var w = 0; w < 6; w++) { workers.push(worker()); }
    Promise.all(workers).then(function(){
      window.$DISCOVERY_SLOT = found
        ? { schema: 1, ok: true, actionId: found }
        : { schema: 1, ok: false, error: 'not_found' };
    }).catch(function(){
      window.$DISCOVERY_SLOT = { schema: 1, ok: false, error: 'exception' };
    });
    return JSON.stringify({ ack: 'started' });
  } catch (e) {
    try { window.$DISCOVERY_SLOT = { schema: 1, ok: false, error: 'exception' }; } catch (x) {}
    return JSON.stringify({ ack: 'failed' });
  }
})()
    """.trimIndent()

    val readDiscoveryScript: String = """
(function(){
  try {
    var v = window.$DISCOVERY_SLOT;
    if (v === undefined || v === null) { return JSON.stringify({ schema: 1, pending: true }); }
    window.$DISCOVERY_SLOT = null;
    return JSON.stringify(v);
  } catch (e) {
    return JSON.stringify({ schema: 1, ok: false, error: 'exception' });
  }
})()
    """.trimIndent()
}
