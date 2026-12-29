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

    /**
     * Builds the click script. The permission id is embedded via JSON-encoding and matched with
     * CSS.escape. Two DOM contracts are supported:
     * 1. Versioned fixture markup: `[data-permission-id]` card with `[data-muse-action]` /
     *    `[data-action]` buttons.
     * 2. Live muse.ai approval card (2026-12): `[data-testid="hatch-inline-approval-card"]` with
     *    primary action buttons marked `data-hatch-approval-primary-action="true"`; the allow
     *    button is labelled "Allow" / "Allow once" / "Allow always" / "Allow for this task" and
     *    the deny button is labelled "Deny" / "Deny always". Only decision labels are clicked, so
     *    "Review details" / "More allow options" controls are never pressed by accident.
     */
    fun build(permissionId: String, decision: PermissionDecision): String? {
        if (!isValidId(permissionId)) return null
        val idJs = JsonPrimitive(permissionId).toString()
        val action = if (decision == PermissionDecision.ALLOW) "allow" else "deny"
        val actionJs = JsonPrimitive(action).toString()
        // Patterns are JSON-encoded per decision so the deny script never contains allow labels.
        val patternsJs = if (decision == PermissionDecision.ALLOW) {
            "[\"^(allow|always allow)\\\\b\"]"
        } else {
            "[\"^deny\\\\b\"]"
        }
        val preferPrimaryJs = if (decision == PermissionDecision.ALLOW) "true" else "false"
        return """
(function(){
  try {
    var id = $idJs;
    var decision = $actionJs;
    var patterns = $patternsJs;
    var preferPrimary = $preferPrimaryJs;
    var ack = function(btn) {
      if (!btn) { return JSON.stringify({ ack: 'notFound' }); }
      if (btn.disabled || btn.getAttribute('aria-disabled') === 'true') { return JSON.stringify({ ack: 'error' }); }
      btn.click();
      return JSON.stringify({ ack: 'ok' });
    };
    var esc = (window.CSS && CSS.escape) ? CSS.escape(id) : id.replace(/[^A-Za-z0-9._:-]/g, '');
    var card = document.querySelector('[data-permission-id="' + esc + '"]');
    if (card) {
      var legacy = card.querySelector('[data-muse-action="' + decision + '"]') || card.querySelector('[data-action="' + decision + '"]');
      return ack(legacy);
    }
    var live = document.querySelectorAll('[data-testid="hatch-inline-approval-card"]');
    if (!live || !live.length) { return JSON.stringify({ ack: 'notFound' }); }
    var target = null;
    for (var c = 0; c < live.length; c++) {
      var rect = live[c].getBoundingClientRect();
      if (rect.width > 0 && rect.height > 0) { target = live[c]; break; }
    }
    if (!target) { target = live[0]; }
    var labelOf = function(el) { return String(el.innerText || el.textContent || '').replace(/\s+/g, ' ').trim(); };
    var buttons = target.querySelectorAll('button, [role="button"]');
    var primary = null;
    var fallback = null;
    for (var i = 0; i < buttons.length; i++) {
      var b = buttons[i];
      var txt = labelOf(b);
      if (!txt) { txt = String(b.getAttribute('aria-label') || '').replace(/\s+/g, ' ').trim(); }
      if (!txt || /options?$/i.test(txt)) { continue; }
      var hit = false;
      for (var p = 0; p < patterns.length; p++) {
        if (new RegExp(patterns[p], 'i').test(txt)) { hit = true; break; }
      }
      if (!hit) { continue; }
      if (b.getAttribute('data-hatch-approval-primary-action') === 'true') { primary = b; break; }
      if (!fallback) { fallback = b; }
    }
    return ack(preferPrimary ? (primary || fallback) : (fallback || primary));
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

    /**
     * Builds the composer script: text is JSON-encoded so quotes/newlines/tags cannot break out.
     * Live muse.ai (2026-12) renders the composer inside `[data-hatch-composer-root="true"]` as a
     * React-controlled `textarea[aria-label="Message"]`; once text is set through the native value
     * setter + `input` event, React synchronously swaps the dictation button for
     * `[data-hatch-composer-action="send"] button[aria-label="Send"]`.
     */
    fun build(text: String): String {
        val textJs = JsonPrimitive(text).toString()
        return """
(function(){
  try {
    var text = $textJs;
    var input = document.querySelector('[data-hatch-composer-root="true"] textarea') || document.querySelector('textarea[aria-label="Message"]') || document.querySelector('textarea[placeholder="Message"]') || document.querySelector('[data-testid="chat-composer"]') || document.querySelector('textarea[data-chat-input]') || document.querySelector('textarea');
    if (!input) { return JSON.stringify({ ack: 'notFound' }); }
    try { input.focus(); } catch (e) {}
    var proto = (input.tagName === 'TEXTAREA' || input.tagName === 'INPUT') ? window.HTMLTextAreaElement.prototype : window.HTMLElement.prototype;
    var desc = Object.getOwnPropertyDescriptor(proto, 'value');
    if (desc && desc.set) { desc.set.call(input, text); } else if (input.isContentEditable) { input.textContent = text; } else { input.value = text; }
    input.dispatchEvent(new Event('input', { bubbles: true }));
    input.dispatchEvent(new Event('change', { bubbles: true }));
    var submit = document.querySelector('[data-hatch-composer-root="true"] [data-hatch-composer-action="send"] button') || document.querySelector('[data-hatch-composer-root="true"] button[aria-label="Send"]') || document.querySelector('[data-hatch-composer-root="true"] [data-pel-click="chat_send_message"]') || document.querySelector('[data-testid="chat-send"]') || document.querySelector('button[data-chat-send]');
    if (submit && !submit.disabled && submit.getAttribute('aria-disabled') !== 'true') { submit.click(); }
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

    /**
     * Activity extraction. Live muse.ai (2026-12) has no visible token balance or unread badge on
     * the chat page, so those stay null/0 unless a dedicated element exists. What IS available:
     * - login marker: the "hatch" app shell (same selectors as [MuseSelectors.LOGGED_IN_MARKER]);
     * - pending approval: `[data-testid="hatch-inline-approval-card"]` (role=group, aria-label
     *   "Approval request for ..."), whose visible lines are the request title/summary plus
     *   "See details"/"Allow"/"Deny" buttons (filtered out here);
     * - preview: last message in the chat log `[aria-label="Chat messages"]`; screen readers get a
     *   `.sr-only` "Assistant message: ..."/"User message: ..." line per message.
     * The legacy fixture selectors remain first so existing contracts keep working.
     */
    val extractScript: String = """
(function(){
  try {
    var pick = function(sels){ for (var i=0;i<sels.length;i++){ try { var els=document.querySelectorAll(sels[i]); if (els && els.length) return els[0]; } catch(e){} } return null; };
    var txt = function(el){ if(!el) return ''; return (el.innerText || el.textContent || '').replace(/\s+/g,' ').trim(); };
    var loginForm = pick(${jsArray(MuseSelectors.LOGIN_FORM)});
    var marker = pick(${jsArray(MuseSelectors.LOGGED_IN_MARKER)});
    var path = (location.pathname || '').toLowerCase();
    var onLoginPath = (path === '/login' || path.indexOf('/login/') === 0 || path === '/signin' || path === '/signup' || path === '/auth' || path.indexOf('/auth/') === 0);
    var loggedIn = !!marker && !loginForm && !onLoginPath;
    var tokens = null;
    var tokenEl = pick(['[data-testid="token-balance"]', '[data-tokens]', '[data-hatch-token-balance]', '.token-balance']);
    var tokenStr = tokenEl ? (tokenEl.getAttribute('data-tokens') || txt(tokenEl)) : '';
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
    if (!permission && loggedIn) {
      var live = document.querySelectorAll('[data-testid="hatch-inline-approval-card"]');
      if (live && live.length) {
        var lc = null;
        for (var li = 0; li < live.length; li++) { var lr = live[li].getBoundingClientRect(); if (lr.width > 0 && lr.height > 0) { lc = live[li]; break; } }
        if (!lc) { lc = live[0]; }
        var aria = String(lc.getAttribute('aria-label') || '').replace(/\s+/g, ' ').trim();
        var reqName = '';
        var rm = aria.match(/^Approval requests? (?:for|including) (.+)$/i);
        if (rm) { reqName = rm[1].trim().slice(0, 120); }
        // Button labels can bleed into a neighbouring text line in innerText when rendered inline
        // (e.g. "...accountReview detailsAllowDeny"), so strip every button label before parsing.
        var btnLabels = [];
        var bNodes = lc.querySelectorAll('button');
        for (var bi = 0; bi < bNodes.length; bi++) {
          var bl = txt(bNodes[bi]);
          if (bl && bl.length <= 60 && btnLabels.indexOf(bl) === -1) { btnLabels.push(bl); }
        }
        btnLabels.sort(function(a, b) { return b.length - a.length; });
        var rawText = String(lc.innerText || lc.textContent || '').replace(/\r/g, '');
        var rawLines = rawText.split('\n');
        var skip = /^(see details|hide details|review details|show details|review in details|allow|allow once|allow always|allow for this (chat|task)|allow all|allow all once|allow all always|allow all web access for this task|allow web access for this task|always allow|deny|deny all|deny always|more allow options|allow options|options|cancel|continue|the agent needs approval to continue\.?|.{1,60} needs approval to continue\.?|\d+\s+of\s+\d+)$/i;
        var lines = [];
        for (var k = 0; k < rawLines.length; k++) {
          var line = rawLines[k].replace(/\u200b/g, '').replace(/\s+/g, ' ').trim();
          for (var lb = 0; lb < btnLabels.length; lb++) {
            if (line.indexOf(btnLabels[lb]) !== -1) { line = line.split(btnLabels[lb]).join(' '); }
          }
          line = line.replace(/\s+/g, ' ').trim();
          if (!line || skip.test(line)) { continue; }
          if (lines.indexOf(line) === -1) { lines.push(line); }
          if (lines.length >= 6) { break; }
        }
        var first = lines.length ? lines[0] : (reqName || aria || 'Approval request');
        var second = lines.length > 1 ? lines[1] : first;
        permission = { id: '', action: first.slice(0, 80), summary: second.slice(0, 80), recipient: reqName, subject: first.slice(0, 160), bodyPreview: lines.join(' | ').slice(0, 400), requestedAt: Date.now() };
      }
    }
    var preview = null;
    var prevEl = pick(['[data-testid="last-message"]', '[data-preview-text]', '.last-message']);
    if (prevEl) {
      var pt = txt(prevEl);
      var pat = parseInt(prevEl.getAttribute('data-preview-at') || '', 10);
      if (pt) preview = { text: pt, at: isNaN(pat) ? 0 : pat };
    }
    if (!preview) {
      var log = pick(['[aria-label="Chat messages"]']);
      if (log) {
        var hidden = log.querySelectorAll('.sr-only');
        for (var hi = hidden.length - 1; hi >= 0; hi--) {
          var ht = txt(hidden[hi]).replace(/^(Assistant|User)\s+message:\s*/i, '');
          if (!ht || ht.indexOf('[[hatch_widget:') === 0) { continue; }
          preview = { text: ht.slice(0, 400), at: Date.now() };
          break;
        }
      }
    }
    return JSON.stringify({ schema: 1, loggedIn: loggedIn, tokens: tokens, unread: unread, permission: permission, preview: preview });
  } catch (e) {
    return JSON.stringify({ schema: 1, loggedIn: false });
  }
})()
    """.trimIndent()
}
