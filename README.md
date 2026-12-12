# Muse Room (Aura Clone)

Clone aplikasi `com.facebook.aura` dengan package diganti `com.facebook.aura.clone`,
label **Muse Room** — bisa berdampingan dengan Muse asli.

## Fitur
- **Maks 5 akun Muse** (slot 1-5): login web meta.ai per slot, cookies/sesi terisolasi
  per proses Android. User login sendiri di halaman resmi Meta; aplikasi tidak
  pernah menyimpan password.
- **Agent**: tiap agent = nama + tugas/role + akun slot yang dipakai.
- **Room diskusi**: agent saling diskusi sesuai tugasnya sampai max ronde.
  Reply Agent A dilempar jadi konteks prompt Agent B (orchestrator otomatis).
  Bisa `@mention` agent lain untuk rebut giliran, `@pilot` untuk memanggil pilot.
- **Pilot control**: Perintah Utama bisa diganti kapan saja saat live, inject pesan,
  jeda/lanjut/stop, suruh agent bicara sekarang, skip giliran.
  - Mode **Auto**: jalan sendiri tanpa pilot menyentuh.
  - Mode **Pilot**: tiap giliran nunggu aba-aba pilot.
- **Setup lengkap dulu**: izin notifikasi, login slot, agent, room — tombol live
  terkunci sampai konfigurasi member room lengkap.
- Moderator menyimpulkan di akhir, notifikasi selesai, export transkrip `.txt`
  ke Download/MuseRoom.

## Build
Tanpa dependensi eksternal (Java framework-only):

```bash
bash build.sh   # javac -> d8 -> aapt2 -> zipalign -> apksigner => dist/muse-room-clone.apk
```

Butuh Android SDK (`platforms;android-34`, `build-tools;34.0.0`) — di Termux
biasanya di `~/android-sdk`, di GitHub Actions workflow yang menyediakannya.

CI: `.github/workflows/build.yml` (push ke main / `workflow_dispatch` ->
artifact; tag `v*` -> GitHub Release).

## Catatan jujur
- Otomasi chat meta.ai dilakukan driver WebView per slot dengan JS injection
  best-effort (cari composer, klik kirim, ekstrak reply baru). Kalau Meta
  mengubah tampilan web / sesi habis / muncul captcha, room berhenti dengan
  pesan error jelas — pilot bisa login ulang di slot tsb lalu Lanjut.
- Login native app Meta tidak bisa ditiru di clone (signature Meta), karena
  itu jalurnya login web resmi per slot.
