package com.facebook.aura.clone;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Live agent room. Pilot commands (main order, inject, pause/stop/approve) stay
 * in the pilot's hands; in auto mode agents discuss by themselves turn by turn
 * through their slot drivers until max rounds / moderator conclusion.
 */
public class RoomActivity extends Activity {

    public static final String EXTRA_ROOM_ID = "room_id";
    private static final int REQ_TURN = 42;

    private Store store;
    private long roomId;
    private Store.Room room;
    private List<Store.Agent> members = new ArrayList<>();
    private Store.Agent moderator;

    private TextView titleView;
    private TextView statusView;
    private TextView readyView;
    private TextView transcriptView;
    private ScrollView transcriptScroll;
    private EditText mainTaskField;
    private EditText pilotField;
    private Button startBtn;
    private Button pauseBtn;
    private Button approveBtn;
    private Button skipBtn;
    private Button stopBtn;

    private final Handler main = new Handler(Looper.getMainLooper());

    // Orchestrator state (written on UI thread, polled by worker thread).
    private volatile boolean running = false;
    private volatile boolean paused = false;
    private volatile boolean stopped = false;
    private volatile boolean waitingApprove = false;
    private volatile boolean approved = false;
    private volatile boolean skipTurn = false;
    private volatile boolean waitingPilot = false;
    private volatile boolean waitingError = false;
    private volatile boolean concludeRequested = false;
    private volatile boolean finished = false;
    private volatile String mainTaskLive = "";
    private volatile String roomMode = "auto";
    private volatile long forcedAgentId = 0;

    private volatile CountDownLatch driverLatch;
    private volatile String driverReply;
    private volatile String driverError;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = new Store(this);
        roomId = getIntent().getLongExtra(EXTRA_ROOM_ID, 0);
        room = store.room(roomId);
        if (room == null) { finish(); return; }
        members = store.members(roomId);
        moderator = room.moderatorId > 0 ? store.agent(room.moderatorId) : null;
        mainTaskLive = room.mainTask;
        roomMode = room.mode;
        finished = "done".equals(room.status);

        LinearLayout root = Ui.screen(this);
        titleView = Ui.title(this, "Room: " + room.title);
        root.addView(titleView);
        statusView = Ui.dim(this, "");
        root.addView(statusView);
        readyView = Ui.dim(this, "");
        root.addView(readyView);

        // Pilot panel
        LinearLayout pilot = Ui.card(this);
        pilot.addView(Ui.body(this, "PILOT — Perintah Utama"));
        mainTaskField = Ui.field(this, "Perintah utama room (ganti kapan saja, live)", true);
        mainTaskField.setText(room.mainTask);
        pilot.addView(mainTaskField);
        Button applyMain = Ui.primary(this, "Terapkan Perintah Utama");
        applyMain.setOnClickListener(v -> {
            String t = mainTaskField.getText().toString().trim();
            if (t.isEmpty()) { Toast.makeText(this, "Perintah utama kosong", Toast.LENGTH_SHORT).show(); return; }
            mainTaskLive = t;
            store.setMainTask(roomId, t);
            store.addMessage(roomId, "PILOT", "pilot", "PERINTAH UTAMA BARU: " + t);
            refreshTranscript();
            toast("Perintah utama diterapkan");
        });
        pilot.addView(applyMain);

        startBtn = Ui.primary(this, "Mulai / Lanjut");
        startBtn.setOnClickListener(v -> startOrResume());
        pilot.addView(startBtn);
        pauseBtn = Ui.ghost(this, "Jeda");
        pauseBtn.setOnClickListener(v -> { paused = true; setStatus("Dijeda pilot. Tekan Lanjut untuk jalan lagi."); });
        pilot.addView(pauseBtn);
        approveBtn = Ui.ghost(this, "Agent Bicara Sekarang (mode Pilot)");
        approveBtn.setOnClickListener(v -> { approved = true; waitingApprove = false; });
        pilot.addView(approveBtn);
        skipBtn = Ui.ghost(this, "Skip Giliran Ini (mode Pilot)");
        skipBtn.setOnClickListener(v -> { skipTurn = true; waitingApprove = false; });
        pilot.addView(skipBtn);
        stopBtn = Ui.danger(this, "Stop Diskusi");
        stopBtn.setOnClickListener(v -> { stopped = true; approved = true; waitingApprove = false; paused = false; setStatus("Stop diminta pilot..."); });
        pilot.addView(stopBtn);
        Button concludeBtn = Ui.ghost(this, "Simpulkan Sekarang (Moderator)");
        concludeBtn.setOnClickListener(v -> requestConclude());
        pilot.addView(concludeBtn);
        Button modeBtn = Ui.ghost(this, "Ganti Mode Auto/Pilot");
        modeBtn.setOnClickListener(v -> {
            roomMode = "auto".equals(roomMode) ? "pilot" : "auto";
            room.mode = roomMode;
            store.updateRoom(room);
            setStatus("Mode: " + roomMode);
            approved = true;
        });
        pilot.addView(modeBtn);
        root.addView(pilot);

        // Force-speaker shortcuts
        if (!members.isEmpty()) {
            LinearLayout forceCard = Ui.card(this);
            forceCard.addView(Ui.dim(this, "Suruh bicara sekarang:"));
            for (Store.Agent a : members) {
                Button b = Ui.ghost(this, a.name);
                b.setOnClickListener(v -> {
                    forcedAgentId = a.id;
                    approved = true;
                    waitingApprove = false;
                    setStatus("Pilot menyuruh " + a.name + " bicara berikutnya.");
                });
                forceCard.addView(b);
            }
            root.addView(forceCard);
        }

        // Transcript
        LinearLayout tCard = Ui.card(this);
        tCard.addView(Ui.body(this, "Transkrip"));
        transcriptView = Ui.body(this, "");
        transcriptScroll = new ScrollView(this);
        transcriptScroll.addView(transcriptView);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 320));
        tlp.setMargins(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
        transcriptScroll.setLayoutParams(tlp);
        tCard.addView(transcriptScroll);
        root.addView(tCard);

        // Pilot inject + export
        LinearLayout inject = Ui.card(this);
        pilotField = Ui.field(this, "Tulis pesan pilot / jawaban untuk agent...", false);
        inject.addView(pilotField);
        Button sendPilot = Ui.primary(this, "Kirim sebagai Pilot");
        sendPilot.setOnClickListener(v -> injectPilot());
        inject.addView(sendPilot);
        Button exportBtn = Ui.ghost(this, "Export Transkrip (.txt ke Download/MuseRoom)");
        exportBtn.setOnClickListener(v -> exportTranscript());
        inject.addView(exportBtn);
        root.addView(inject);

        setContentView(Ui.scrollWith(this, root));
        refreshAll();
    }

    // ---------- pilot actions ----------

    private void injectPilot() {
        String t = pilotField.getText().toString().trim();
        if (t.isEmpty()) return;
        pilotField.setText("");
        store.addMessage(roomId, "PILOT", "pilot", t);
        waitingPilot = false;
        waitingError = false;
        paused = false;
        approved = true;
        refreshTranscript();
    }

    private void startOrResume() {
        String missing = readinessMissing();
        if (!missing.isEmpty()) {
            toast("Setup belum lengkap: " + missing);
            setStatus("Belum bisa LIVE: " + missing);
            return;
        }
        if (finished) { toast("Room sudah selesai. Buat room baru untuk sesi baru."); return; }
        paused = false;
        waitingPilot = false;
        waitingError = false;
        approved = true;
        waitingApprove = false;
        stopped = false;
        if (running) { setStatus("Diskusi jalan. Mode: " + roomMode); return; }
        Thread t = new Thread(this::runLoop, "room-orchestrator");
        t.start();
        setStatus("Diskusi dimulai (mode " + roomMode + ")...");
    }

    private void requestConclude() {
        concludeRequested = true;
        approved = true;
        waitingApprove = false;
        paused = false;
        if (!running && !finished) {
            Thread t = new Thread(() -> {
                running = true;
                conclude();
                running = false;
            }, "room-conclude");
            t.start();
        } else {
            setStatus("Menyimpulkan setelah giliran ini...");
        }
    }

    private String readinessMissing() {
        if (members.isEmpty()) return "room belum punya anggota agent";
        List<String> miss = new ArrayList<>();
        for (Store.Agent a : members) {
            if (!store.isSlotLogged(a.slotIdx)) miss.add("slot " + a.slotIdx + " (" + a.name + ") belum login");
        }
        if (moderator != null && !store.isSlotLogged(moderator.slotIdx)) {
            miss.add("slot moderator " + moderator.slotIdx + " belum login");
        }
        return String.join("; ", miss);
    }

    // ---------- orchestrator (worker thread) ----------

    private void runLoop() {
        running = true;
        store.setRoomStatus(roomId, "live");
        try {
            int round = 1;
            int turnsInRound = 0;
            int nextIdx = 0;
            while (!stopped && !concludeRequested && round <= room.maxRounds && !members.isEmpty()) {
                Store.Agent speaker = pickSpeaker(nextIdx);
                if (speaker == null) break;

                if (forcedAgentId != 0) {
                    Store.Agent f = findAgent(forcedAgentId);
                    if (f != null) speaker = f;
                    forcedAgentId = 0;
                }

                // Pilot gate per turn.
                if ("pilot".equals(roomMode)) {
                    approved = false;
                    skipTurn = false;
                    waitingApprove = true;
                    postStatus("Mode Pilot: menunggu aba-aba untuk " + speaker.name);
                    while (waitingApprove && !approved && !skipTurn && !stopped) sleepPoll();
                    waitingApprove = false;
                    if (stopped) break;
                    if (skipTurn) {
                        postStatus("Pilot skip giliran " + speaker.name);
                        nextIdx = indexOf(speaker) + 1;
                        turnsInRound++;
                        if (turnsInRound >= members.size()) { turnsInRound = 0; round++; }
                        continue;
                    }
                }

                while (paused && !stopped) sleepPoll();
                if (stopped) break;

                String reply = turnWithRetry(speaker);
                if (stopped) break;
                if (reply == null) break; // stopped/error loop exited

                String kind = (moderator != null && speaker.id == moderator.id) ? "moderator" : "agent";
                store.addMessage(roomId, speaker.name, kind, reply);
                main.post(this::refreshTranscript);

                // @pilot -> diskusi berhenti sampai pilot menjawab.
                if (containsMention(reply, "pilot")) {
                    waitingPilot = true;
                    postStatus(speaker.name + " memanggil pilot. Room menunggu jawabanmu (Kirim sebagai Pilot / Lanjut).");
                    while (waitingPilot && !stopped && !concludeRequested) sleepPoll();
                    if (stopped) break;
                }

                // @agent -> giliran berikutnya.
                Store.Agent mentioned = firstMentioned(reply, speaker);
                if (mentioned != null) {
                    forcedAgentId = mentioned.id;
                    nextIdx = indexOf(mentioned);
                } else {
                    nextIdx = indexOf(speaker) + 1;
                }
                turnsInRound++;
                if (turnsInRound >= members.size()) { turnsInRound = 0; round++; }
                postStatus("Ronde " + Math.min(round, room.maxRounds) + "/" + room.maxRounds
                        + " • giliran berikutnya: " + (forcedAgentId != 0 ? findAgent(forcedAgentId).name : pickName(nextIdx)));
            }
            if (!stopped) conclude();
        } finally {
            running = false;
            if (stopped) {
                store.setRoomStatus(roomId, finished ? "done" : "draft");
                postStatus("Diskusi dihentikan pilot.");
            }
            main.post(this::refreshControls);
        }
    }

    /** One speaker turn with pilot-resume retry on driver error. Returns null only when stopped. */
    private String turnWithRetry(Store.Agent speaker) {
        while (!stopped && !concludeRequested) {
            while (paused && !stopped) sleepPoll();
            if (stopped || concludeRequested) return null;
            postStatus(speaker.name + " (slot " + speaker.slotIdx + ") sedang berpikir...");
            String prompt = buildPrompt(speaker);
            String err = callDriver(speaker, prompt);
            if (stopped) return null;
            if (err == null) {
                return driverReply == null ? "" : driverReply.trim();
            }
            store.addMessage(roomId, "SISTEM", "system", "Gagal mengambil balasan " + speaker.name + ": " + err);
            main.post(this::refreshTranscript);
            waitingError = true;
            paused = true;
            postStatus("Error pada " + speaker.name + ". Perbaiki (mis. login ulang slot), lalu tekan Lanjut.");
            while ((waitingError || paused) && !stopped && !concludeRequested) sleepPoll();
        }
        return null;
    }

    private void conclude() {
        if (finished) return;
        finished = true;
        concludeRequested = false;
        postStatus("Menyimpulkan diskusi...");
        if (moderator != null && store.isSlotLogged(moderator.slotIdx)) {
            String prompt = "Anda adalah moderator room diskusi (tugas tetap Anda: " + moderator.task + ").\n"
                    + "Tugas utama room: " + mainTaskLive + "\n\n"
                    + "Transkrip penuh:\n" + transcriptTail(12000)
                    + "\n\nTulis simpulan akhir: hasil utama, keputusan, dan langkah berikutnya. "
                    + "Ringkas dan jelas (maks ~4 paragraf).";
            String err = callDriver(moderator, prompt);
            if (err == null && driverReply != null && !driverReply.trim().isEmpty()) {
                store.addMessage(roomId, moderator.name, "moderator", driverReply.trim());
            } else {
                store.addMessage(roomId, "SISTEM", "system",
                        "Moderator gagal menyimpulkan" + (err == null ? "" : ": " + err)
                                + ". Transkrip penuh tetap tersimpan dan bisa di-export.");
            }
        } else {
            store.addMessage(roomId, "SISTEM", "system",
                    "Diskusi selesai. Tugas utama: " + mainTaskLive
                            + " • Transkrip " + store.messages(roomId).size() + " pesan tersimpan (export .txt di bawah).");
        }
        store.setRoomStatus(roomId, "done");
        main.post(this::refreshTranscript);
        main.post(() -> setStatus("Selesai. Simpulan & transkrip tersimpan."));
        notifyDone();
        main.post(this::refreshControls);
    }

    private String buildPrompt(Store.Agent speaker) {
        return "Anda adalah " + speaker.name + ", anggota room diskusi. Tugas tetap Anda: " + speaker.task + "\n"
                + "Tugas utama room (perintah pilot): " + mainTaskLive + "\n\n"
                + "Transkrip diskusi sejauh ini:\n" + transcriptTail(6000) + "\n\n"
                + "Berikan kontribusi berikutnya sekarang, fokus pada tugas Anda dan tugas utama room. "
                + "Balas singkat dan jelas (maksimal ~3 paragraf). Jangan mengulang pesan orang lain. "
                + "Anda boleh menulis @NamaAgentLain untuk menyerahkan giliran kepadanya, "
                + "atau @pilot jika membutuhkan keputusan pilot.";
    }

    /** Returns null on success (driverReply set), error text on failure. Call on worker thread. */
    private String callDriver(Store.Agent agent, String prompt) {
        driverReply = null;
        driverError = null;
        CountDownLatch latch = new CountDownLatch(1);
        driverLatch = latch;
        main.post(() -> {
            Intent i = new Intent(RoomActivity.this, AccountActivity.driverClass(agent.slotIdx));
            i.putExtra(DriverActivity.EXTRA_PROMPT, prompt);
            i.putExtra(DriverActivity.EXTRA_AGENT, agent.name);
            try {
                startActivityForResult(i, REQ_TURN);
            } catch (Exception e) {
                driverError = "Tidak bisa membuka driver: " + e.getMessage();
                latch.countDown();
            }
        });
        try {
            if (!latch.await(185, TimeUnit.SECONDS)) {
                return "driver timeout (185 detik)";
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return "orkestrasi terinterupsi";
        }
        return driverError;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_TURN) return;
        if (resultCode == RESULT_OK && data != null) {
            driverReply = data.getStringExtra(DriverActivity.EXTRA_REPLY);
            driverError = null;
        } else {
            driverError = data != null ? data.getStringExtra(DriverActivity.EXTRA_ERROR) : null;
            if (driverError == null || driverError.isEmpty()) driverError = "driver gagal tanpa pesan";
            driverReply = null;
        }
        CountDownLatch l = driverLatch;
        if (l != null) l.countDown();
    }

    // ---------- helpers ----------

    private Store.Agent pickSpeaker(int idx) {
        if (members.isEmpty()) return null;
        int i = ((idx % members.size()) + members.size()) % members.size();
        return members.get(i);
    }

    private String pickName(int idx) {
        Store.Agent a = pickSpeaker(idx);
        return a == null ? "-" : a.name;
    }

    private int indexOf(Store.Agent a) {
        for (int i = 0; i < members.size(); i++) if (members.get(i).id == a.id) return i;
        return 0;
    }

    private Store.Agent findAgent(long id) {
        for (Store.Agent a : members) if (a.id == id) return a;
        return moderator != null && moderator.id == id ? moderator : null;
    }

    private boolean containsMention(String body, String word) {
        return body != null && body.toLowerCase().contains("@" + word.toLowerCase());
    }

    private Store.Agent firstMentioned(String body, Store.Agent except) {
        if (body == null) return null;
        String low = body.toLowerCase();
        Store.Agent best = null;
        int bestPos = Integer.MAX_VALUE;
        for (Store.Agent a : members) {
            if (except != null && a.id == except.id) continue;
            int p = low.indexOf("@" + a.name.toLowerCase());
            if (p >= 0 && p < bestPos) { bestPos = p; best = a; }
        }
        return best;
    }

    private String transcriptTail(int maxChars) {
        List<Store.Msg> msgs = store.messages(roomId);
        StringBuilder sb = new StringBuilder();
        int from = Math.max(0, msgs.size() - 14);
        for (int i = from; i < msgs.size(); i++) sb.append(formatMsg(msgs.get(i))).append("\n");
        String s = sb.toString();
        if (s.length() > maxChars) s = s.substring(s.length() - maxChars);
        return s.isEmpty() ? "(belum ada pesan)" : s;
    }

    private String formatMsg(Store.Msg m) {
        String who = "pilot".equals(m.kind) ? "PILOT" : m.speaker;
        return "[" + who + "] " + m.body;
    }

    private void sleepPoll() {
        try { Thread.sleep(250); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    private void postStatus(String s) {
        main.post(() -> setStatus(s));
    }

    private void setStatus(String s) {
        if (statusView != null) statusView.setText(s);
        refreshControls();
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    private void refreshControls() {
        if (startBtn == null) return;
        startBtn.setEnabled(!finished);
        String ready = readinessMissing();
        readyView.setText(ready.isEmpty()
                ? "Setup lengkap — semua slot anggota sudah login ✓"
                : "Belum lengkap: " + ready);
        readyView.setTextColor(ready.isEmpty() ? Ui.GOOD : Ui.WARN);
        statusView.setText(statusView.getText().toString().isEmpty() ? defaultStatus() : statusView.getText());
    }

    private String defaultStatus() {
        return "Status: " + room.status + " • Mode: " + roomMode + " • Ronde maks: " + room.maxRounds
                + (moderator != null ? " • Moderator: " + moderator.name : "");
    }

    private void refreshAll() {
        Store.Room fresh = store.room(roomId);
        if (fresh != null) room = fresh;
        members = store.members(roomId);
        moderator = room.moderatorId > 0 ? store.agent(room.moderatorId) : null;
        titleView.setText("Room: " + room.title);
        if (statusView.getText().length() == 0) statusView.setText(defaultStatus());
        refreshTranscript();
        refreshControls();
    }

    private void refreshTranscript() {
        List<Store.Msg> msgs = store.messages(roomId);
        StringBuilder sb = new StringBuilder();
        if (msgs.isEmpty()) sb.append("(belum ada pesan — tekan Mulai)");
        for (Store.Msg m : msgs) {
            sb.append("[").append("pilot".equals(m.kind) ? "PILOT" : m.speaker.toUpperCase()).append("]\n");
            sb.append(m.body).append("\n\n");
        }
        transcriptView.setText(sb.toString());
        if (transcriptScroll != null) {
            transcriptScroll.post(() -> transcriptScroll.fullScroll(android.view.View.FOCUS_DOWN));
        }
    }

    private void exportTranscript() {
        List<Store.Msg> msgs = store.messages(roomId);
        if (msgs.isEmpty()) { toast("Transkrip masih kosong"); return; }
        StringBuilder sb = new StringBuilder();
        sb.append("MUSE ROOM — ").append(room.title).append("\n");
        sb.append("Tugas utama: ").append(room.mainTask).append("\n");
        sb.append("Mode: ").append(room.mode).append(" • Status: ").append(room.status).append("\n\n");
        for (Store.Msg m : msgs) {
            sb.append("[").append("pilot".equals(m.kind) ? "PILOT" : m.speaker).append("] ");
            sb.append(m.body).append("\n\n");
        }
        String name = "muse-room-" + roomId + "-" + System.currentTimeMillis() + ".txt";
        try {
            ContentValues v = new ContentValues();
            v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            v.put(MediaStore.MediaColumns.MIME_TYPE, "text/plain");
            v.put(MediaStore.MediaColumns.RELATIVE_PATH,
                    Environment.DIRECTORY_DOWNLOADS + "/MuseRoom");
            Uri uri = getContentResolver().insert(
                    MediaStore.Files.getContentUri("external_primary"), v);
            if (uri == null) throw new IllegalStateException("MediaStore gagal");
            OutputStream out = getContentResolver().openOutputStream(uri);
            if (out == null) throw new IllegalStateException("OutputStream gagal");
            out.write(sb.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            out.close();
            toast("Transkrip tersimpan: Download/MuseRoom/" + name);
        } catch (Exception e) {
            toast("Export gagal: " + e.getMessage());
        }
    }

    private void notifyDone() {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (Build.VERSION.SDK_INT >= 33
                    && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED) return;
            String chId = "room_done";
            if (Build.VERSION.SDK_INT >= 26) {
                nm.createNotificationChannel(new NotificationChannel(
                        chId, "Room selesai", NotificationManager.IMPORTANCE_DEFAULT));
            }
            Notification n = new Notification.Builder(this, chId)
                    .setSmallIcon(android.R.drawable.stat_sys_upload_done)
                    .setContentTitle("Room selesai: " + room.title)
                    .setContentText("Simpulan moderator & transkrip siap di-export.")
                    .build();
            nm.notify((int) roomId, n);
        } catch (Exception ignored) { }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (store != null && room != null) refreshAll();
    }

    @Override
    protected void onDestroy() {
        stopped = true;
        approved = true;
        waitingApprove = false;
        // Deliberately not closing store: orchestrator thread may still read it briefly.
        super.onDestroy();
    }
}
