/**
 * Service Worker for StokOpname Web Admin (v2.2.2).
 * Caches only same-origin static app shell files so Firebase Auth/Firestore
 * real-time streams and SheetJS SRI remain untouched and always accurate.
 */
const CACHE_NAME = "stokopname-web-v2.2.2";
const APP_SHELL = [
  "./",
  "./index.html",
  "./styles.css?v=2.2.2",
  "./icon.svg",
  "./manifest.webmanifest"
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
