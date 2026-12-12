package com.facebook.aura.clone;

import android.app.Activity;
import android.os.Bundle;
import android.view.ViewGroup;
import android.webkit.WebView;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Login/viewer screen for one Meta account slot. Runs in process :slotN. */
public abstract class SlotActivity extends Activity {

    protected abstract int slotIndex(); // 1..5

    private WebView web;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        int idx = slotIndex();

        LinearLayout root = Ui.screen(this);
        root.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));

        TextView head = Ui.body(this,
                "Slot " + idx + " — login Muse/Meta AI di halaman resmi di bawah.\n"
                        + "Setelah masuk, tekan tombol hijau. Password tidak disimpan aplikasi.");
        root.addView(head);

        web = WebKit.create(this, idx);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        lp.setMargins(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
        web.setLayoutParams(lp);
        root.addView(web);
        web.loadUrl(WebKit.META_AI_URL);

        Button done = Ui.primary(this, "Selesai — Tandai Slot " + idx + " Sudah Login");
        done.setOnClickListener(v -> {
            Store st = new Store(this);
            st.setSlotLogged(idx, true);
            st.closeQuietly();
            finish();
        });
        root.addView(done);
        setContentView(root);
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            web.loadUrl("about:blank");
            web.destroy();
        }
        super.onDestroy();
    }
}
