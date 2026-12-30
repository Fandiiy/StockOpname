/**
 * Service Worker for StokOpname Web Admin (v2.2.8).
 * Pre-caches same-origin versioned app shell files for fast repeat loads and
 * offline resilience while keeping Firebase Auth/Firestore streams live.
 */
const CACHE_NAME = "stokopname-web-v2.2.8";
const APP_SHELL = [
  "./",
  "./index.html",
  "./auth-hero.jpg",
  "./styles.css?v=2.2.8",
  "./icon.svg",
  "./manifest.webmanifest",
  "./js/app.js?v=2.2.8",
  "./js/barcode.js?v=2.2.8",
  "./js/excel.js?v=2.2.8",
  "./js/firebase-service.js?v=2.2.8",
  "./js/modals.js?v=2.2.8",
  "./js/qrcode.js?v=2.2.8",
  "./js/report-print.js?v=2.2.8",
  "./js/ui-views.js?v=2.2.8",
  "./js/utils.js?v=2.2.8"
];

self.addEventListener("install", (event) => {
  event.waitUntil(
    caches.open(CACHE_NAME).then((cache) => cache.addAll(APP_SHELL)).catch(() => {})
  );
  self.skipWaiting();
});

self.addEventListener("activate", (event) => {
  event.waitUntil(
    caches.keys().then((keys) =>
      Promise.all(keys.filter((k) => k !== CACHE_NAME).map((k) => caches.delete(k)))
    )
  );
  self.clients.claim();
});

self.addEventListener("fetch", (event) => {
  const req = event.request;
  if (req.method !== "GET") return;

  const url = new URL(req.url);
  if (url.origin !== self.location.origin) return;

  // Never serve stale Firebase config or Hosting init.json
  if (url.pathname.endsWith("/firebase-config.js") || url.pathname.includes("/__/firebase/")) {
    return;
  }

  // Network-first for HTML navigation so users always receive latest shell & version query strings
  const isNavigation = req.mode === "navigate" || req.headers.get("accept")?.includes("text/html");
  if (isNavigation) {
    event.respondWith(
      fetch(req)
        .then((res) => {
          if (res.ok) {
            const clone = res.clone();
            caches.open(CACHE_NAME).then((cache) => cache.put(req, clone)).catch(() => {});
          }
          return res;
        })
        .catch(() => caches.match(req).then((cached) => cached || caches.match("./index.html")))
    );
    return;
  }

  // Stale-while-revalidate for versioned static assets (JS, CSS, icon, manifest)
  event.respondWith(
    caches.match(req).then((cached) => {
      const networkFetch = fetch(req)
        .then((res) => {
          if (res.ok) {
            const clone = res.clone();
            caches.open(CACHE_NAME).then((cache) => cache.put(req, clone)).catch(() => {});
          }
          return res;
        })
        .catch(() => cached);
      return cached || networkFetch;
    })
  );
});
