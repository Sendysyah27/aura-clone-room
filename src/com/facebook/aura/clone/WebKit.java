package com.facebook.aura.clone;

import android.content.Context;
import android.webkit.CookieManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

/** Per-slot WebView isolation. Must run in the slot's own process (see manifest). */
final class WebKit {
    private static boolean suffixApplied = false;

    private WebKit() { }

    static void applySuffix(int slotIdx) {
        if (suffixApplied) return;
        try {
            WebView.setDataDirectorySuffix("slot" + slotIdx);
        } catch (Exception ignored) {
            // Already set in this process (same slot) — fine.
        }
        suffixApplied = true;
    }

    static WebView create(Context ctx, int slotIdx) {
        applySuffix(slotIdx);
        WebView w = new WebView(ctx);
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, true);
        w.setWebViewClient(new WebViewClient());
        return w;
    }

    static final String META_AI_URL = "https://www.meta.ai/";
}
