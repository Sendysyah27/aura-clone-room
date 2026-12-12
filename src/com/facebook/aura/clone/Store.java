package com.facebook.aura.clone;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;

/** SQLite storage: 5 account slots, agents, rooms, members, transcript messages. */
public class Store extends SQLiteOpenHelper {

    public static final int MAX_SLOTS = 5;

    public static class Slot {
        public int idx;          // 1..5
        public String label = "";
        public boolean logged = false;
    }

    public static class Agent {
        public long id = 0;
        public String name = "";
        public String task = "";
        public int slotIdx = 1;
    }

    public static class Room {
        public long id = 0;
        public String title = "";
        public String mainTask = "";
        public int maxRounds = 3;
        public String mode = "auto"; // auto | pilot
        public long moderatorId = 0; // 0 = none
        public String status = "draft"; // draft | live | paused | done
        public long created = 0;
    }

    public static class Msg {
        public long id;
        public int seq;
        public String speaker = "";
        public String kind = "agent"; // pilot | agent | moderator | system
        public String body = "";
        public long ts = 0;
    }

    public Store(Context ctx) {
        super(ctx, "muse_room.db", null, 1);
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE slots(slot_idx INTEGER PRIMARY KEY, label TEXT, logged INTEGER)");
        db.execSQL("CREATE TABLE agents(id INTEGER PRIMARY KEY AUTOINCREMENT, name TEXT, task TEXT, slot_idx INTEGER)");
        db.execSQL("CREATE TABLE rooms(id INTEGER PRIMARY KEY AUTOINCREMENT, title TEXT, main_task TEXT,"
                + " max_rounds INTEGER, mode TEXT, moderator_id INTEGER, status TEXT, created INTEGER)");
        db.execSQL("CREATE TABLE room_members(room_id INTEGER, agent_id INTEGER, ord INTEGER,"
                + " PRIMARY KEY(room_id, agent_id))");
        db.execSQL("CREATE TABLE messages(id INTEGER PRIMARY KEY AUTOINCREMENT, room_id INTEGER, seq INTEGER,"
                + " speaker TEXT, kind TEXT, body TEXT, ts INTEGER)");
        db.execSQL("CREATE INDEX idx_msg_room ON messages(room_id, seq)");
        for (int i = 1; i <= MAX_SLOTS; i++) {
            ContentValues v = new ContentValues();
            v.put("slot_idx", i);
            v.put("label", "");
            v.put("logged", 0);
            db.insert("slots", null, v);
        }
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldV, int newV) { /* v1 only */ }

    // ---- slots ----

    public List<Slot> slots() {
        List<Slot> out = new ArrayList<>();
        SQLiteDatabase db = getReadableDatabase();
        Cursor c = db.query("slots", null, null, null, null, null, "slot_idx");
        while (c.moveToNext()) {
            Slot s = new Slot();
            s.idx = c.getInt(c.getColumnIndexOrThrow("slot_idx"));
            String l = c.getString(c.getColumnIndexOrThrow("label"));
            s.label = l == null ? "" : l;
            s.logged = c.getInt(c.getColumnIndexOrThrow("logged")) != 0;
            out.add(s);
        }
        c.close();
        while (out.size() < MAX_SLOTS) {
            Slot s = new Slot();
            s.idx = out.size() + 1;
            out.add(s);
        }
        return out;
    }

    public void saveSlotLabel(int idx, String label) {
        ContentValues v = new ContentValues();
        v.put("label", label);
        getWritableDatabase().update("slots", v, "slot_idx=?", new String[]{String.valueOf(idx)});
    }

    public void setSlotLogged(int idx, boolean logged) {
        ContentValues v = new ContentValues();
        v.put("logged", logged ? 1 : 0);
        getWritableDatabase().update("slots", v, "slot_idx=?", new String[]{String.valueOf(idx)});
    }

    public void resetSlot(int idx) {
        ContentValues v = new ContentValues();
        v.put("label", "");
        v.put("logged", 0);
        getWritableDatabase().update("slots", v, "slot_idx=?", new String[]{String.valueOf(idx)});
    }

    public int loggedSlotCount() {
        int n = 0;
        for (Slot s : slots()) if (s.logged) n++;
        return n;
    }

    public boolean isSlotLogged(int idx) {
        for (Slot s : slots()) if (s.idx == idx) return s.logged;
        return false;
    }

    // ---- agents ----

    private Agent readAgent(Cursor c) {
        Agent a = new Agent();
        a.id = c.getLong(c.getColumnIndexOrThrow("id"));
        a.name = c.getString(c.getColumnIndexOrThrow("name"));
        a.task = c.getString(c.getColumnIndexOrThrow("task"));
        a.slotIdx = c.getInt(c.getColumnIndexOrThrow("slot_idx"));
        if (a.name == null) a.name = "";
        if (a.task == null) a.task = "";
        return a;
    }

    public List<Agent> agents() {
        List<Agent> out = new ArrayList<>();
        Cursor c = getReadableDatabase().query("agents", null, null, null, null, null, "id");
        while (c.moveToNext()) out.add(readAgent(c));
        c.close();
        return out;
    }

    public Agent agent(long id) {
        Cursor c = getReadableDatabase().query("agents", null, "id=?",
                new String[]{String.valueOf(id)}, null, null, null);
        Agent a = null;
        if (c.moveToFirst()) a = readAgent(c);
        c.close();
        return a;
    }

    public long saveAgent(Agent a) {
        ContentValues v = new ContentValues();
        v.put("name", a.name);
        v.put("task", a.task);
        v.put("slot_idx", a.slotIdx);
        SQLiteDatabase db = getWritableDatabase();
        if (a.id > 0) {
            db.update("agents", v, "id=?", new String[]{String.valueOf(a.id)});
            return a.id;
        }
        a.id = db.insert("agents", null, v);
        return a.id;
    }

    public void deleteAgent(long id) {
        getWritableDatabase().delete("agents", "id=?", new String[]{String.valueOf(id)});
    }

    // ---- rooms ----

    private Room readRoom(Cursor c) {
        Room r = new Room();
        r.id = c.getLong(c.getColumnIndexOrThrow("id"));
        r.title = c.getString(c.getColumnIndexOrThrow("title"));
        r.mainTask = c.getString(c.getColumnIndexOrThrow("main_task"));
        r.maxRounds = c.getInt(c.getColumnIndexOrThrow("max_rounds"));
        r.mode = c.getString(c.getColumnIndexOrThrow("mode"));
        r.moderatorId = c.getLong(c.getColumnIndexOrThrow("moderator_id"));
        r.status = c.getString(c.getColumnIndexOrThrow("status"));
        r.created = c.getLong(c.getColumnIndexOrThrow("created"));
        if (r.title == null) r.title = "";
        if (r.mainTask == null) r.mainTask = "";
        if (r.mode == null) r.mode = "auto";
        if (r.status == null) r.status = "draft";
        return r;
    }

    public List<Room> rooms() {
        List<Room> out = new ArrayList<>();
        Cursor c = getReadableDatabase().query("rooms", null, null, null, null, null, "id DESC");
        while (c.moveToNext()) out.add(readRoom(c));
        c.close();
        return out;
    }

    public Room room(long id) {
        Cursor c = getReadableDatabase().query("rooms", null, "id=?",
                new String[]{String.valueOf(id)}, null, null, null);
        Room r = null;
        if (c.moveToFirst()) r = readRoom(c);
        c.close();
        return r;
    }

    public long createRoom(Room r, List<Long> memberAgentIds) {
        ContentValues v = new ContentValues();
        v.put("title", r.title);
        v.put("main_task", r.mainTask);
        v.put("max_rounds", r.maxRounds);
        v.put("mode", r.mode);
        v.put("moderator_id", r.moderatorId);
        v.put("status", "draft");
        v.put("created", System.currentTimeMillis());
        SQLiteDatabase db = getWritableDatabase();
        r.id = db.insert("rooms", null, v);
        int ord = 0;
        for (long aid : memberAgentIds) {
            ContentValues m = new ContentValues();
            m.put("room_id", r.id);
            m.put("agent_id", aid);
            m.put("ord", ord++);
            db.insert("room_members", null, m);
        }
        return r.id;
    }

    public void updateRoom(Room r) {
        ContentValues v = new ContentValues();
        v.put("title", r.title);
        v.put("main_task", r.mainTask);
        v.put("max_rounds", r.maxRounds);
        v.put("mode", r.mode);
        v.put("moderator_id", r.moderatorId);
        v.put("status", r.status);
        getWritableDatabase().update("rooms", v, "id=?", new String[]{String.valueOf(r.id)});
    }

    public void setRoomStatus(long roomId, String status) {
        ContentValues v = new ContentValues();
        v.put("status", status);
        getWritableDatabase().update("rooms", v, "id=?", new String[]{String.valueOf(roomId)});
    }

    public void setMainTask(long roomId, String task) {
        ContentValues v = new ContentValues();
        v.put("main_task", task);
        getWritableDatabase().update("rooms", v, "id=?", new String[]{String.valueOf(roomId)});
    }

    public List<Agent> members(long roomId) {
        List<Agent> out = new ArrayList<>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT a.* FROM agents a JOIN room_members m ON m.agent_id=a.id"
                        + " WHERE m.room_id=? ORDER BY m.ord", new String[]{String.valueOf(roomId)});
        while (c.moveToNext()) out.add(readAgent(c));
        c.close();
        return out;
    }

    // ---- messages ----

    public long addMessage(long roomId, String speaker, String kind, String body) {
        SQLiteDatabase db = getWritableDatabase();
        Cursor c = db.rawQuery("SELECT COALESCE(MAX(seq),0)+1 FROM messages WHERE room_id=?",
                new String[]{String.valueOf(roomId)});
        int seq = 1;
        if (c.moveToFirst()) seq = c.getInt(0);
        c.close();
        ContentValues v = new ContentValues();
        v.put("room_id", roomId);
        v.put("seq", seq);
        v.put("speaker", speaker);
        v.put("kind", kind);
        v.put("body", body);
        v.put("ts", System.currentTimeMillis());
        return db.insert("messages", null, v);
    }

    public List<Msg> messages(long roomId) {
        List<Msg> out = new ArrayList<>();
        Cursor c = getReadableDatabase().query("messages", null, "room_id=?",
                new String[]{String.valueOf(roomId)}, null, null, "seq");
        while (c.moveToNext()) {
            Msg m = new Msg();
            m.id = c.getLong(c.getColumnIndexOrThrow("id"));
            m.seq = c.getInt(c.getColumnIndexOrThrow("seq"));
            m.speaker = c.getString(c.getColumnIndexOrThrow("speaker"));
            m.kind = c.getString(c.getColumnIndexOrThrow("kind"));
            m.body = c.getString(c.getColumnIndexOrThrow("body"));
            m.ts = c.getLong(c.getColumnIndexOrThrow("ts"));
            if (m.speaker == null) m.speaker = "";
            if (m.kind == null) m.kind = "agent";
            if (m.body == null) m.body = "";
            out.add(m);
        }
        c.close();
        return out;
    }

    public int agentCount() { return agents().size(); }

    public int roomCount() { return rooms().size(); }

    public void closeQuietly() {
        try { close(); } catch (Exception ignored) { }
    }
}
