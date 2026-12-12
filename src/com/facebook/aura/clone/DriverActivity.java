package com.facebook.aura.clone;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.ViewGroup;
import android.webkit.ValueCallback;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONObject;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;

/**
 * Automates one chat turn on meta.ai inside the agent's slot process:
 * open chat -> send prompt -> wait for Muse reply -> return it to the room.
 * Best-effort selectors; failures exit with a clear error instead of hanging.
 */
public abstract class DriverActivity extends Activity {

    public static final String EXTRA_PROMPT = "prompt";
    public static final String EXTRA_AGENT = "agent_name";
    public static final String EXTRA_REPLY = "reply";
    public static final String EXTRA_ERROR = "error";

    protected abstract int slotIndex(); // 1..5

    private final Handler handler = new Handler(Looper.getMainLooper());
    private WebView web;
    private TextView status;
    private String prompt = "";
    private boolean started = false;
    private boolean finished = false;
    private long composerDeadline = 0;
    private long replyDeadline = 0;
    private String lastStableText = "";
    private int stableCount = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prompt = getIntent().getStringExtra(EXTRA_PROMPT);
        if (prompt == null) prompt = "";
        String agent = getIntent().getStringExtra(EXTRA_AGENT);

        LinearLayout root = Ui.screen(this);
        root.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));
        status = Ui.body(this, "Menyiapkan sesi " + (agent == null ? "agent" : agent)
                + " (slot " + slotIndex() + ")...");
        root.addView(status);

        web = WebKit.create(this, slotIndex());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        lp.setMargins(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
        web.setLayoutParams(lp);
        root.addView(web);
        setContentView(root);
        web.loadUrl(WebKit.META_AI_URL);
        // No anonymous WebViewClient: begin after page has had time to load;
        // the composer poll below tolerates slow loads and times out cleanly.
        handler.postDelayed(this::beginAutomation, 4000);
    }

    private void setStatus(String t) {
        if (status != null) status.setText(t);
    }

    private void beginAutomation() {
        if (finished) return;
        setStatus("Mengecek sesi slot " + slotIndex() + "...");
        js(JS_LOGIN, v -> {
            if (finished) return;
            if ("login".equals(plain(v))) {
                finishErr("Slot " + slotIndex() + " belum login. Login dulu di menu Akun, lalu lanjutkan room.");
                return;
            }
            setStatus("Membuka chat baru...");
            js(JS_NEW_CHAT, v2 -> {
                composerDeadline = System.currentTimeMillis() + 45_000L;
                handler.postDelayed(this::findComposerTick, 1200);
            });
        });
    }

    private void findComposerTick() {
        if (finished) return;
        if (System.currentTimeMillis() > composerDeadline) {
            finishErr("Kotak chat meta.ai tidak ditemukan dalam 45 detik. "
                    + "Tampilan web mungkin berubah atau sesi belum login sempurna. "
                    + "Buka slot ini manual sekali, lalu Lanjut di room.");
            return;
        }
        js(JS_FIND_COMPOSER, v -> {
            if (finished) return;
            if ("ok".equals(plain(v))) {
                setStatus("Menangkap konteks halaman, lalu mengirim prompt...");
                js(JS_BASELINE, v2 -> sendPrompt());
            } else {
                handler.postDelayed(this::findComposerTick, 1500);
            }
        });
    }

    private void sendPrompt() {
        if (finished) return;
        String script = JS_SEND_PREFIX + JSONObject.quote(prompt) + JS_SEND_SUFFIX;
        js(script, v -> {
            if (finished) return;
            String r = plain(v);
            if (r.startsWith("no-composer")) {
                finishErr("Kotak chat hilang saat mengirim. Coba Lanjut di room.");
                return;
            }
            setStatus("Prompt terkirim. Menunggu balasan Muse (" + r + ")...");
            replyDeadline = System.currentTimeMillis() + 150_000L;
            handler.postDelayed(this::pollReplyTick, 2500);
        });
    }

    private void pollReplyTick() {
        if (finished) return;
        if (System.currentTimeMillis() > replyDeadline) {
            finishErr("Balasan Muse tidak selesai dalam 150 detik. Prompt mungkin besar / jaringan lambat. Coba Lanjut di room.");
            return;
        }
        js(JS_GET_REPLY, v -> {
            if (finished) return;
            String r = plain(v);
            boolean generating = r.startsWith("GEN:");
            String payload = r.length() > 4 ? r.substring(4) : r;
            String text = uriDecode(payload).trim();
            if (generating) {
                stableCount = 0;
                setStatus("Muse sedang mengetik... (" + text.length() + " karakter)");
                handler.postDelayed(this::pollReplyTick, 2000);
                return;
            }
            if (text.isEmpty()) {
                handler.postDelayed(this::pollReplyTick, 2000);
                return;
            }
            if (text.equals(lastStableText)) {
                stableCount++;
            } else {
                lastStableText = text;
                stableCount = 0;
            }
            if (stableCount >= 1) {
                finishOk(text);
            } else {
                setStatus("Balasan masuk, memastikan selesai...");
                handler.postDelayed(this::pollReplyTick, 2000);
            }
        });
    }

    private void finishOk(String reply) {
        if (finished) return;
        finished = true;
        Intent i = new Intent();
        i.putExtra(EXTRA_REPLY, reply);
        setResult(RESULT_OK, i);
        finish();
    }

    private void finishErr(String msg) {
        if (finished) return;
        finished = true;
        setStatus("Error: " + msg);
        Intent i = new Intent();
        i.putExtra(EXTRA_ERROR, msg);
        setResult(RESULT_CANCELED, i);
        // Give the pilot a beat to see the reason, then return.
        handler.postDelayed(this::finish, 1200);
    }

    private void js(String script, ValueCallback<String> cb) {
        if (web == null || finished) return;
        try {
            web.evaluateJavascript(script, cb);
        } catch (Exception e) {
            if (cb != null) cb.onReceiveValue("\"\"");
        }
    }

    /** evaluateJavascript gives a JSON-encoded string; unwrap to raw JS return value. */
    private static String plain(String jsonValue) {
        if (jsonValue == null) return "";
        try {
            return new JSONObject("{\"v\":" + jsonValue + "}").getString("v");
        } catch (Exception e) {
            return jsonValue.replaceAll("^\"|\"$", "");
        }
    }

    private static String uriDecode(String s) {
        try {
            return URLDecoder.decode(s, StandardCharsets.UTF_8.name());
        } catch (Exception e) {
            return s;
        }
    }

    @Override
    protected void onDestroy() {
        finished = true;
        handler.removeCallbacksAndMessages(null);
        if (web != null) {
            web.loadUrl("about:blank");
            web.destroy();
        }
        super.onDestroy();
    }

    // ---- JS snippets (best-effort selectors for meta.ai chat) ----

    private static final String JS_LOGIN =
            "(function(){return document.querySelector('input[type=\"password\"]')?'login':'ok';})()";

    private static final String JS_NEW_CHAT =
            "(function(){var b=[].slice.call(document.querySelectorAll('button,a'))"
                    + ".find(function(x){return /new chat|chat baru/i.test((x.getAttribute('aria-label')||'')+' '+(x.innerText||''));});"
                    + "if(b){b.click();return 'clicked';}return 'none';})()";

    private static final String JS_FIND_COMPOSER =
            "(function(){var t=document.querySelector('textarea');"
                    + "if(t&&t.offsetParent!==null)return 'ok';"
                    + "var e=document.querySelector('[contenteditable=\"true\"],div[role=\"textbox\"]');"
                    + "return e?'ok':'no';})()";

    private static final String JS_BASELINE =
            "(function(){window.__mrBase=document.body?document.body.innerText:'';return 'ok';})()";

    private static final String JS_SEND_PREFIX =
            "(function(){var p=";
    private static final String JS_SEND_SUFFIX =
            ";function findC(){return document.querySelector('textarea')"
                    + "||document.querySelector('[contenteditable=\"true\"]')"
                    + "||document.querySelector('div[role=\"textbox\"]');}"
                    + "var c=findC();if(!c)return 'no-composer';c.focus();"
                    + "if(c.tagName==='TEXTAREA'||c.tagName==='INPUT'){"
                    + "var d=Object.getOwnPropertyDescriptor(window.HTMLTextAreaElement.prototype,'value');"
                    + "if(d&&d.set){d.set.call(c,p);}else{c.value=p;}"
                    + "c.dispatchEvent(new Event('input',{bubbles:true}));"
                    + "c.dispatchEvent(new Event('change',{bubbles:true}));}"
                    + "else{document.execCommand('selectAll',false,null);"
                    + "var ok=document.execCommand('insertText',false,p);"
                    + "if(!ok){c.textContent=p;}c.dispatchEvent(new Event('input',{bubbles:true}));}"
                    + "function findSend(){var bs=[].slice.call(document.querySelectorAll('button'));"
                    + "var b=bs.find(function(x){return /send|kirim/i.test(x.getAttribute('aria-label')||'');});"
                    + "if(b)return b;var sc=c.parentElement;for(var i=0;i<6&&sc;i++){"
                    + "var cand=[].slice.call(sc.querySelectorAll('button')).filter(function(x){return x.offsetParent!==null;});"
                    + "if(cand.length)return cand[cand.length-1];sc=sc.parentElement;}return null;}"
                    + "var b=findSend();if(b){b.click();return 'sent-btn';}"
                    + "c.dispatchEvent(new KeyboardEvent('keydown',{key:'Enter',code:'Enter',keyCode:13,which:13,bubbles:true}));"
                    + "return 'sent-enter';})()";

    private static final String JS_GET_REPLY =
            "(function(){"
                    + "var stop=[].slice.call(document.querySelectorAll('button')).some(function(x){"
                    + "return /stop generating|stop responding|berhenti/i.test(x.getAttribute('aria-label')||'');});"
                    + "var nodes=[].slice.call(document.querySelectorAll('[data-message-author-role=\"assistant\"],article'));"
                    + "var txt='';for(var i=nodes.length-1;i>=0;i--){var t=(nodes[i].innerText||'').trim();if(t){txt=t;break;}}"
                    + "if(!txt){var now=document.body?document.body.innerText:'';var base=window.__mrBase||'';"
                    + "txt=(now.indexOf(base)===0?now.slice(base.length):now).trim();}"
                    + "return (stop?'GEN:':'DONE:')+encodeURIComponent(txt||'');})()";
}
