package id.musemulti.app.session

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

/** Helpers to decode values returned from `WebView.evaluateJavascript` (JSON-encoded results). */
object JsResults {
    private val NUMBER_RE = Regex("^-?(0|[1-9]\\d*)(\\.\\d+)?([eE][+-]?\\d+)?$")

    /**
     * Unwraps the JavaScript string result from the JSON literal delivered to the callback.
     * Only real JSON literals are accepted: quoted strings, numbers, booleans, objects and arrays.
     * Bare identifiers such as `undefined` or `garbage` are treated as null.
     */
    fun unwrap(raw: String?): String? {
        if (raw == null) return null
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed == "null") return null
        return try {
            when {
                trimmed.startsWith("{") || trimmed.startsWith("[") -> {
                    // Object/array literal: validate it parses, then pass it through unchanged.
                    Json.parseToJsonElement(trimmed)
                    trimmed
                }
                else -> {
                    val el = Json.parseToJsonElement(trimmed)
                    if (el !is JsonPrimitive) return null
                    when {
                        el.isString -> el.content
                        el.content == "true" || el.content == "false" -> el.content
                        NUMBER_RE.matches(el.content) -> el.content
                        else -> null
                    }
                }
            }
        } catch (e: Exception) {
            null
        }
    }
}

enum class Ack { OK, NOT_FOUND, ERROR, INVALID }

enum class PermissionDecision { ALLOW, DENY }

object PermissionScripts {
    private val ID_RE = Regex("^[A-Za-z0-9._:-]{1,64}$")

    fun isValidId(id: String): Boolean = ID_RE.matches(id)

    /** Builds the click script. The permission id is embedded via JSON-encoding and matched with CSS.escape. */
    fun build(permissionId: String, decision: PermissionDecision): String? {
        if (!isValidId(permissionId)) return null
        val idJs = JsonPrimitive(permissionId).toString()
        val action = if (decision == PermissionDecision.ALLOW) "allow" else "deny"
        val actionJs = JsonPrimitive(action).toString()
        return """
(function(){
  try {
    var id = $idJs;
    var decision = $actionJs;
    var esc = (window.CSS && CSS.escape) ? CSS.escape(id) : id.replace(/[^A-Za-z0-9._:-]/g, '');
    var card = document.querySelector('[data-permission-id="' + esc + '"]');
    if (!card) { return JSON.stringify({ ack: 'notFound' }); }
    var btn = card.querySelector('[data-muse-action="' + decision + '"]') || card.querySelector('[data-action="' + decision + '"]');
    if (!btn) { return JSON.stringify({ ack: 'notFound' }); }
    if (btn.disabled) { return JSON.stringify({ ack: 'error' }); }
    btn.click();
    return JSON.stringify({ ack: 'ok' });
  } catch (e) {
    return JSON.stringify({ ack: 'error' });
  }
})()
        """.trimIndent()
    }

    fun parseAck(raw: String?): Ack {
        val inner = JsResults.unwrap(raw) ?: return Ack.INVALID
        return try {
            val obj = Json.parseToJsonElement(inner) as? kotlinx.serialization.json.JsonObject ?: return Ack.INVALID
            when (obj["ack"]?.jsonPrimitive?.contentOrNull) {
                "ok" -> Ack.OK
                "notFound" -> Ack.NOT_FOUND
                "error" -> Ack.ERROR
                else -> Ack.INVALID
            }
        } catch (e: Exception) {
            Ack.INVALID
        }
    }
}

object ChatScripts {
    const val MAX_LENGTH = 2000

    /** Builds the composer script: text is JSON-encoded so quotes/newlines/tags cannot break out. */
    fun build(text: String): String {
        val textJs = JsonPrimitive(text).toString()
        return """
(function(){
  try {
    var text = $textJs;
    var input = document.querySelector('[data-testid="chat-composer"]') || document.querySelector('textarea[data-chat-input]') || document.querySelector('textarea');
    if (!input) { return JSON.stringify({ ack: 'notFound' }); }
    var proto = (input.tagName === 'TEXTAREA' || input.tagName === 'INPUT') ? window.HTMLTextAreaElement.prototype : window.HTMLElement.prototype;
    var desc = Object.getOwnPropertyDescriptor(proto, 'value');
    if (desc && desc.set) { desc.set.call(input, text); } else if (input.isContentEditable) { input.textContent = text; } else { input.value = text; }
    input.dispatchEvent(new Event('input', { bubbles: true }));
    input.dispatchEvent(new Event('change', { bubbles: true }));
    var submit = document.querySelector('[data-testid="chat-send"]') || document.querySelector('button[data-chat-send]');
    if (submit) { submit.click(); }
    else {
      var ev = new KeyboardEvent('keydown', { key: 'Enter', code: 'Enter', keyCode: 13, which: 13, bubbles: true });
      input.dispatchEvent(ev);
    }
    return JSON.stringify({ ack: 'ok' });
  } catch (e) {
    return JSON.stringify({ ack: 'error' });
  }
})()
        """.trimIndent()
    }

    fun parseAck(raw: String?): Ack = PermissionScripts.parseAck(raw)
}

/** Versioned extraction + probe scripts. Keep [MuseSelectors.VERSION] in sync when DOM assumptions change. */
object MuseScripts {
    const val VERSION = MuseSelectors.VERSION

    private fun jsArray(list: List<String>): String = list.joinToString(",", "[", "]") { JsonPrimitive(it).toString() }

    fun probeScript(): String {
        val login = jsArray(MuseSelectors.LOGIN_FORM)
        val marker = jsArray(MuseSelectors.LOGGED_IN_MARKER)
        return """
(function(){
  try {
    var exists = function(sels){ for (var i=0;i<sels.length;i++){ try { if (document.querySelector(sels[i])) return true; } catch(e){} } return false; };
    return JSON.stringify({
      selectorVersion: $VERSION,
      title: document.title || '',
      hasLoginForm: exists($login),
      hasLoggedInMarker: exists($marker)
    });
  } catch (e) { return JSON.stringify({ selectorVersion: $VERSION, title: '', hasLoginForm: false, hasLoggedInMarker: false }); }
})()
        """.trimIndent()
    }

    /** Best-effort identity extraction (display name / email hint) from the logged-in Muse page. */
    val identityScript: String = """
(function(){
  try {
    var txt = function(el){ return el ? String(el.innerText || el.textContent || '').replace(/\s+/g,' ').trim() : ''; };
    var q = function(sels){ for (var i=0;i<sels.length;i++){ try { var e=document.querySelector(sels[i]); if (e) return e; } catch(e){} } return null; };
    var nameEl = q(['[data-testid="account-name"]','[data-testid="profile-name"]','[data-account-name]','[data-muse-user-name]']);
    var hintEl = q(['[data-testid="account-email"]','[data-testid="profile-email"]','[data-account-email]','[data-muse-user-email]']);
    var name = nameEl ? (nameEl.getAttribute('data-account-name') || txt(nameEl)) : '';
    var hint = hintEl ? (hintEl.getAttribute('data-account-email') || txt(hintEl)) : '';
    if (!name) { var meta = q(['meta[name="user-name"]','meta[property="profile:username"]']); if (meta) name = meta.getAttribute('content') || ''; }
    if (!hint) { var meta2 = q(['meta[name="user-email"]']); if (meta2) hint = meta2.getAttribute('content') || ''; }
    return JSON.stringify({ name: name, hint: hint });
  } catch (e) { return JSON.stringify({ name: '', hint: '' }); }
})()
    """.trimIndent()

    val extractScript: String = """
(function(){
  try {
    var pick = function(sels){ for (var i=0;i<sels.length;i++){ try { var els=document.querySelectorAll(sels[i]); if (els && els.length) return els[0]; } catch(e){} } return null; };
    var txt = function(el){ if(!el) return ''; return (el.innerText || el.textContent || '').replace(/\s+/g,' ').trim(); };
    var loginForm = pick(['input[type="password"]', '[data-testid="login-form"]', 'form[action*="login" i]']);
    var marker = pick(['[data-testid="account-menu"]', '[data-testid="user-avatar"]', '[data-muse-logged-in="true"]', 'nav [aria-label*="account" i]', 'a[href*="/account"]']);
    var path = (location.pathname || '').toLowerCase();
    var onLoginPath = (path === '/login' || path.indexOf('/login/') === 0 || path === '/signin' || path === '/signup' || path === '/auth' || path.indexOf('/auth/') === 0);
    var loggedIn = (!!marker && !loginForm && !onLoginPath) || (!loginForm && !onLoginPath && (document.cookie || '').length > 0 && !!(marker || document.querySelector('main')));
    var tokens = null;
    var tokenEl = pick(['[data-testid="token-balance"]', '[data-tokens]', '.token-balance']);
    var tokenStr = tokenEl ? (tokenEl.getAttribute('data-tokens') || txt(tokenEl)) : '';
    if (!tokenStr) { var m = ((document.body && document.body.innerText) || '').match(/([0-9][0-9.,]{0,12})\s*tokens?\b/i); if (m) tokenStr = m[1]; }
    if (tokenStr) { var tn = parseInt(String(tokenStr).replace(/[^0-9]/g,''), 10); if (!isNaN(tn)) tokens = tn; }
    var unread = 0;
    var unreadEl = pick(['[data-testid="unread-count"]', '[data-unread-count]', '[aria-label*="unread" i]']);
    if (unreadEl) { var us = String(unreadEl.getAttribute('data-unread-count') || txt(unreadEl)).replace(/[^0-9]/g,''); if (us) unread = parseInt(us, 10) || 0; }
    var permission = null;
    var card = pick(['[data-permission-id]', '[data-testid="permission-request"]', '.permission-request']);
    if (card) {
      var action = card.getAttribute('data-action-label') || txt(card.querySelector('[data-field="action"], .permission-action'));
      var summary = card.getAttribute('data-summary') || txt(card.querySelector('[data-field="summary"], .permission-summary'));
      var recipient = card.getAttribute('data-recipient') || txt(card.querySelector('[data-field="recipient"], .permission-recipient'));
      var subject = card.getAttribute('data-subject') || txt(card.querySelector('[data-field="subject"], .permission-subject'));
      var bodyEl = card.querySelector('[data-field="body"], .permission-body');
      var bodyText = bodyEl ? (bodyEl.textContent || '') : '';
      var permId = card.getAttribute('data-permission-id') || '';
      var reqAt = parseInt(card.getAttribute('data-requested-at') || '', 10);
      if (action) {
        permission = { id: permId, action: action, summary: summary, recipient: recipient, subject: subject, bodyPreview: bodyText, requestedAt: isNaN(reqAt) ? 0 : reqAt };
      }
    }
    var preview = null;
    var prevEl = pick(['[data-testid="last-message"]', '[data-preview-text]', '.last-message']);
    if (prevEl) {
      var pt = txt(prevEl);
      var pat = parseInt(prevEl.getAttribute('data-preview-at') || '', 10);
      if (pt) preview = { text: pt, at: isNaN(pat) ? 0 : pat };
    }
    return JSON.stringify({ schema: 1, loggedIn: loggedIn, tokens: tokens, unread: unread, permission: permission, preview: preview });
  } catch (e) {
    return JSON.stringify({ schema: 1, loggedIn: false });
  }
})()
    """.trimIndent()
}
