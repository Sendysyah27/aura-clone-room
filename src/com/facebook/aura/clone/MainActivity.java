package com.facebook.aura.clone;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

public class MainActivity extends Activity {

    private Store store;
    private TextView readyText;
    private TextView countsText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = new Store(this);
        requestNotifPermission();

        LinearLayout root = Ui.screen(this);
        root.addView(Ui.title(this, "Muse Room"));
        root.addView(Ui.dim(this, "Clone com.facebook.aura — maks 5 akun Muse, agent room dikendalikan pilot."));
        Ui.space(this, root, 8);

        LinearLayout readyCard = Ui.card(this);
        readyCard.addView(Ui.body(this, "SETUP AWAL"));
        readyText = Ui.body(this, "");
        readyCard.addView(readyText);
        countsText = Ui.dim(this, "");
        readyCard.addView(countsText);
        root.addView(readyCard);

        Button accounts = Ui.primary(this, "Akun Muse (slot 1-5)");
        accounts.setOnClickListener(v -> startActivity(new Intent(this, AccountActivity.class)));
        root.addView(accounts);

        Button agents = Ui.primary(this, "Agent");
        agents.setOnClickListener(v -> startActivity(new Intent(this, AgentActivity.class)));
        root.addView(agents);

        Button rooms = Ui.primary(this, "Room Diskusi");
        rooms.setOnClickListener(v -> startActivity(new Intent(this, RoomListActivity.class)));
        root.addView(rooms);

        Button perm = Ui.ghost(this, "Izinkan Notifikasi");
        perm.setOnClickListener(v -> requestNotifPermission());
        root.addView(perm);

        root.addView(Ui.dim(this, "Alur: login slot -> buat agent -> buat room -> LIVE. "
                + "Di room, lu pilotnya: Perintah Utama, jeda/lanjut/stop, inject pesan, mode Auto/Pilot."));
        setContentView(Ui.scrollWith(this, root));
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void refresh() {
        boolean notif = notifGranted();
        int logged = store.loggedSlotCount();
        int agents = store.agentCount();
        int rooms = store.roomCount();
        int done = (notif ? 1 : 0) + (logged >= 1 ? 1 : 0) + (agents >= 1 ? 1 : 0) + (rooms >= 1 ? 1 : 0);
        int pct = done * 100 / 4;
        StringBuilder sb = new StringBuilder();
        sb.append(pct).append("% lengkap\n");
        sb.append(notif ? "✓" : "○").append(" Izin notifikasi\n");
        sb.append(logged >= 1 ? "✓" : "○").append(" Slot Muse login (").append(logged).append("/5)\n");
        sb.append(agents >= 1 ? "✓" : "○").append(" Agent dibuat (").append(agents).append(")\n");
        sb.append(rooms >= 1 ? "✓" : "○").append(" Room dibuat (").append(rooms).append(")");
        readyText.setText(sb.toString());
        readyText.setTextColor(done == 4 ? Ui.GOOD : Ui.TEXT);
        countsText.setText("Slot login " + logged + "/5 • Agent " + agents + " • Room " + rooms);
    }

    private boolean notifGranted() {
        if (Build.VERSION.SDK_INT < 33) return true;
        return checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED;
    }

    private void requestNotifPermission() {
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 7);
        }
    }

    @Override
    protected void onDestroy() {
        if (store != null) store.closeQuietly();
        super.onDestroy();
    }
}
