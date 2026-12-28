# StokOpname Web Admin

Versi Web Admin pendamping yang terhubung **real-time** ke proyek Firebase dan named database Firestore yang **sama persis** dengan aplikasi Android **StokOpname**.

## Fitur Utama
- **Dashboard Monitoring Live**: Pantau sesi `DRAFT` & `SELESAI`, jumlah item unik, sesuai, selisih, barang temuan (`TEMUAN`), serta baris yang baru masuk dari perangkat Android (dengan indikator highlight kuning).
- **Tutup Sesi (`DRAFT → SELESAI`)**: Admin Utama maupun Co-Admin dapat menutup sesi opname mana pun langsung dari browser.
- **Impor / Ekspor Excel (`.xlsx` / `.csv`)**:
  - Ekspor sesi aktif (3 sheet: `Ringkasan Opname`, `Rekap Per Item`, `Detail Stok Aktual`).
  - Ekspor gabungan semua sesi (2 sheet: `Ringkasan Sesi`, `Semua Item Aktual`).
  - Unduh template Master Data 6 kolom & impor `.xlsx`/`.xls`/`.csv`/`.tsv` (mendukung angka desimal).
- **Kelola Master Data**: Cari (mendukung wildcard `*`), filter Gudang & Location, tambah/edit/hapus barang, serta hapus massal (khusus Admin Utama).
- **Kelola Akun Tim (Admin & PIC)**: Tambah, ubah role, atau hapus akses akun Google (otomatis sinkron dengan undangan login Android).

## Cara Deploy ke Web (Paling Mudah — Firebase Hosting)
1. Login Firebase CLI:
   ```bash
   firebase login
   ```
2. Deploy folder `web-admin` (sudah terdaftar di `firebase.json`):
   ```bash
   firebase deploy --only hosting --project gen-lang-client-0930168401
   ```
3. Buka URL yang diberikan (mis. `https://gen-lang-client-0930168401.web.app`).
   Saat di-host di Firebase Hosting, konfigurasi otomatis dimuat dari `/__/firebase/init.json` tanpa perlu mengisi `apiKey` manual.

## Cara Deploy via GitHub Pages (Gratis & Otomatis)
Workflow otomatis sudah tersedia di `.github/workflows/deploy-web-admin.yml`.
1. Push proyek ini ke repository GitHub Anda (untuk akun Free, GitHub Pages memerlukan repo **Public**).
2. Di GitHub, buka **Settings → Pages → Build and deployment → Source**, pilih **GitHub Actions**.
3. Buka tab **Actions → Deploy Web Admin to GitHub Pages → Run workflow** (selanjutnya akan otomatis deploy setiap ada push ke `web-admin/`).
4. Buka URL yang muncul (`https://<username>.github.io/<nama-repo>/`).

## Checklist Firebase Console (Sekali Saja)
- **Authentication → Settings → Authorized domains**: Tambahkan domain hosting Anda (mis. `<username>.github.io`; default `.web.app` & `.firebaseapp.com` sudah otomatis aktif).
- **Authentication → Sign-in method**: Pastikan **Google** aktif.
- Jika memakai GitHub Pages, localhost (`npx serve web-admin`), atau hosting lain, daftarkan satu **Web App** (`</>`) di *Project Settings → Your apps*, lalu tempel konfigurasi JSON melalui tombol **Atur Konfigurasi Firebase Web** di halaman login (atau isi di `firebase-config.js`).
