package com.facebook.aura.clone;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.HashMap;
import java.util.Map;

public class AccountActivity extends Activity {

    private Store store;
    private LinearLayout list;
    private final Map<Integer, EditText> labelFields = new HashMap<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = new Store(this);
        LinearLayout root = Ui.screen(this);
        root.addView(Ui.title(this, "Akun Muse — maks 5"));
        root.addView(Ui.dim(this, "Login dilakukan sendiri di halaman resmi meta.ai pada tiap slot. "
                + "Sesi tiap slot terisolasi; aplikasi tidak menyimpan password."));
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        root.addView(list);
        setContentView(Ui.scrollWith(this, root));
    }

    @Override
    protected void onResume() {
        super.onResume();
        rebuild();
    }

    private void rebuild() {
        list.removeAllViews();
        labelFields.clear();
        for (Store.Slot s : store.slots()) {
            LinearLayout card = Ui.card(this);
            String head = "Slot " + s.idx + (s.label == null || s.label.isEmpty()
                    ? "" : " — " + s.label);
            TextView t = Ui.body(this, head);
            t.setTextColor(s.logged ? Ui.GOOD : Ui.TEXT);
            card.addView(t);
            card.addView(Ui.dim(this, s.logged ? "✓ Sudah login" : "○ Belum login"));

            EditText label = Ui.field(this, "Nama akun slot ini (bebas, mis. email/Gmail)", false);
            label.setText(s.label);
            labelFields.put(s.idx, label);
            card.addView(label);

            Button save = Ui.ghost(this, "Simpan Nama");
            save.setOnClickListener(v -> {
                store.saveSlotLabel(s.idx, label.getText().toString().trim());
                Toast.makeText(this, "Nama slot " + s.idx + " disimpan", Toast.LENGTH_SHORT).show();
            });
            card.addView(save);

            Button open = Ui.primary(this, s.logged ? "Buka Slot " + s.idx : "Login Slot " + s.idx);
            open.setOnClickListener(v -> startActivity(new Intent(this, slotClass(s.idx))));
            card.addView(open);

            if (s.logged) {
                Button un = Ui.danger(this, "Tandai Belum Login");
                un.setOnClickListener(v -> {
                    store.setSlotLogged(s.idx, false);
                    rebuild();
                });
                card.addView(un);
            }
            list.addView(card);
        }
    }

    static Class<?> slotClass(int idx1to5) {
        switch (idx1to5) {
            case 1: return Slot0.class;
            case 2: return Slot1.class;
            case 3: return Slot2.class;
            case 4: return Slot3.class;
            default: return Slot4.class;
        }
    }

    static Class<?> driverClass(int idx1to5) {
        switch (idx1to5) {
            case 1: return Driver0.class;
            case 2: return Driver1.class;
            case 3: return Driver2.class;
            case 4: return Driver3.class;
            default: return Driver4.class;
        }
    }

    @Override
    protected void onDestroy() {
        if (store != null) store.closeQuietly();
        super.onDestroy();
    }
}
