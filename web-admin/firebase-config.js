/**
 * Konfigurasi koneksi Web Admin StokOpname ke Firebase yang SAMA dengan aplikasi Android.
 *
 * Cara paling mudah (tanpa mengisi apiKey di file ini):
 *   Deploy via `firebase deploy --only hosting`. Firebase Hosting otomatis menyediakan
 *   konfigurasi proyek di `/__/firebase/init.json`.
 *
 * Untuk menjalankan di localhost / hosting pihak ketiga:
 *   Isi `apiKey` dan `appId` dari Firebase Console -> Project Settings -> Your apps -> Web app,
 *   ATAU langsung tempel JSON konfigurasi melalui tombol "Atur Konfigurasi Firebase" di layar login
 *   (tersimpan di localStorage browser Anda).
 */
export const DEFAULT_FIREBASE_META = {
  projectId: "gen-lang-client-0930168401",
  authDomain: "gen-lang-client-0930168401.firebaseapp.com",
  storageBucket: "gen-lang-client-0930168401.firebasestorage.app",
  messagingSenderId: "548651392281",
  databaseId: "ai-studio-android-stokopna-94d9c0e8-142d-404d-9cc6-7e8c5bb5dbc7",
  defaultAdminEmail: "muhamadirfandi09@gmail.com",
  // Opsional: isi jika tidak deploy di Firebase Hosting
  apiKey: "AIzaSyAeXWQTierwCZYmM0bcxe-4ofemp7WgrH4",
  appId: "1:548651392281:web:822409e96d546c6a7af988",
  // Opsional (sangat disarankan untuk produksi): isi reCAPTCHA v3 Site Key dari Firebase App Check
  recaptchaSiteKey: ""
};
