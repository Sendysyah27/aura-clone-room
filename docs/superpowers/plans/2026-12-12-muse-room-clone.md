# Muse Room Clone Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:executing-plans (inline, HP Termux). Steps in checkbox syntax.

**Goal:** App clone com.facebook.aura.clone ("Muse Room"): maks 5 slot akun Muse (login web meta.ai terisolasi per proses), profil agent per slot, room diskusi agent yang dikendalikan pilot (auto/pilot mode), setup lengkap dulu baru live.

**Architecture:** Java framework-only (tanpa AndroidX/dependensi eksternal). Driver per-slot = Activity dalam `android:process=":slotN"` yang mengisolasi WebView via `setDataDirectorySuffix` dan mengotomasi chat meta.ai via JS. RoomActivity orchestrator thread memanggil driver bergiliran via startActivityForResult.

**Tech Stack:** Java 17, android.jar API 34, aapt2+d8+apksigner (build.sh manual), SQLite framework, GitHub Actions.

## Global Constraints
- applicationId: `com.facebook.aura.clone` (diganti dari com.facebook.aura; bisa berdampingan dengan asli)
- Maks akun/slot: 5 (Slot 1..5)
- Login dilakukan user sendiri di halaman resmi meta.ai; app tidak menyimpan password
- minSdk 29, targetSdk 34
- Final APK disalin ke /sdcard/Download/aura-clone/

## Tasks
1. Scaffold: build.sh, AndroidManifest.xml, res (ikon adaptif, tema), workflow GH Actions, README
2. Store.java — SQLite: slot(1-5), agent, room, room_members, messages
3. Ui.java + MainActivity (hub+readiness), AccountActivity, AgentActivity, RoomListActivity
4. SlotActivity (viewer/login) + DriverActivity (otomasi) + subclass Slot0-4/Driver0-4 per proses
5. RoomActivity — orchestrator: auto loop, pilot gate, @mention/@pilot, moderator simpulan, notif, export MediaStore
6. Build lokal, verifikasi badging+signature, repo publik gh, CI build, tarik APK ke Download
