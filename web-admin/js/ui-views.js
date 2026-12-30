/**
 * Pure HTML view renderers for StokOpname Web Admin.
 * All dynamic strings are strictly escaped with `esc()`.
 */
import { isDefaultAdminEmail } from "./firebase-service.js?v=2.2.7";
import {
  APP_VERSION,
  EPSILON,
  computePeriodComparison,
  esc,
  formatDateTime,
  formatIsoDate,
  formatQty,
  formatSignedQty,
  formatTime,
  isZeroQty,
  lineIndexMap,
  matchesWildcardQuery,
  normalizeCustomerForItem,
  summarizeByItem,
  summarizeProgressByLocation,
  toMillis
} from "./utils.js?v=2.2.7";

const PAGE_SIZE = 100;
const DAY_MS = 24 * 60 * 60 * 1000;

function matchesCustomerFilter(filterVal, gudang, location, customer) {
  if (!filterVal) return true;
  const norm = normalizeCustomerForItem(gudang, location, customer);
  if (filterVal === "__EMPTY__") return !norm;
  return norm.toLowerCase() === filterVal.toLowerCase();
}

function renderLoadMoreBar(shown, total, moreAction, allAction, label = "baris") {
  if (total <= shown) return "";
  const remain = total - shown;
  return `
    <div class="pager">
      <span>Menampilkan <strong>${shown}</strong> dari <strong>${total}</strong> ${esc(label)}</span>
      <div class="toolbar">
        <button class="btn btn-sm" data-action="${esc(moreAction)}">Muat +${Math.min(100, remain)} lagi</button>
        <button class="btn btn-sm" data-action="${esc(allAction)}">Tampilkan Semua (${total})</button>
      </div>
    </div>
  `;
}

function varianceBadge(variance, unlisted = false) {
  if (unlisted) return `<span class="badge badge-warning">TEMUAN</span>`;
  if (isZeroQty(variance)) return `<span class="badge badge-success">SESUAI</span>`;
  if (variance > 0) return `<span class="badge badge-warning">+${formatQty(variance)} Lebih</span>`;
  return `<span class="badge badge-danger">${formatSignedQty(variance)} Kurang</span>`;
}

function uniqueSorted(values) {
  const seen = new Map();
  values.forEach((v) => {
    const clean = String(v || "").trim();
    if (!clean) return;
    const key = clean.toLowerCase();
    if (!seen.has(key)) seen.set(key, clean);
  });
  return Array.from(seen.values()).sort((a, b) => a.localeCompare(b, "id"));
}

const AUTH_ICONS = {
  qr: `<svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M4 8V6a2 2 0 0 1 2-2h2"/><path d="M4 16v2a2 2 0 0 0 2 2h2"/><path d="M16 4h2a2 2 0 0 1 2 2v2"/><path d="M16 20h2a2 2 0 0 0 2-2v-2"/><path d="M7 12h10"/><rect x="8" y="8" width="2" height="2" fill="currentColor" stroke="none"/><rect x="14" y="8" width="2" height="2" fill="currentColor" stroke="none"/><rect x="8" y="14" width="2" height="2" fill="currentColor" stroke="none"/><rect x="14" y="14" width="2" height="2" fill="currentColor" stroke="none"/></svg>`,
  cloud: `<svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M17.5 19H9a7 7 0 1 1 6.71-9h1.79a4.5 4.5 0 1 1 0 9Z"/><path d="m9.5 14 2 2 4-4"/></svg>`,
  table: `<svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect x="3" y="4" width="18" height="16" rx="2"/><path d="M3 10h18"/><path d="M9 10v10"/><path d="M15 10v10"/></svg>`,
  account: `<svg viewBox="0 0 24 24" width="22" height="22" fill="currentColor" aria-hidden="true"><path d="M12 2C6.48 2 2 6.48 2 12s4.48 10 10 10 10-4.48 10-10S17.52 2 12 2zm0 4a3.5 3.5 0 1 1 0 7 3.5 3.5 0 0 1 0-7zm0 14a8.2 8.2 0 0 1-6.5-3.2c.03-2.16 4.33-3.35 6.5-3.35s6.47 1.19 6.5 3.35A8.2 8.2 0 0 1 12 20z"/></svg>`,
  settings: `<svg viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M12 15a3 3 0 1 0 0-6 3 3 0 0 0 0 6Z"/><path d="M19.4 15a1.65 1.65 0 0 0 .33 1.82l.06.06a2 2 0 1 1-2.83 2.83l-.06-.06a1.65 1.65 0 0 0-1.82-.33 1.65 1.65 0 0 0-1 1.51V21a2 2 0 1 1-4 0v-.09a1.65 1.65 0 0 0-1-1.51 1.65 1.65 0 0 0-1.82.33l-.06.06a2 2 0 1 1-2.83-2.83l.06-.06a1.65 1.65 0 0 0 .33-1.82 1.65 1.65 0 0 0-1.51-1H3a2 2 0 1 1 0-4h.09a1.65 1.65 0 0 0 1.51-1 1.65 1.65 0 0 0-.33-1.82l-.06-.06a2 2 0 1 1 2.83-2.83l.06.06a1.65 1.65 0 0 0 1.82.33h.01a1.65 1.65 0 0 0 1-1.51V3a2 2 0 1 1 4 0v.09a1.65 1.65 0 0 0 1 1.51h.01a1.65 1.65 0 0 0 1.82-.33l.06-.06a2 2 0 1 1 2.83 2.83l-.06.06a1.65 1.65 0 0 0-.33 1.82v.01a1.65 1.65 0 0 0 1.51 1H21a2 2 0 1 1 0 4h-.09a1.65 1.65 0 0 0-1.51 1Z"/></svg>`
};

function renderAuthFeatureRow({ iconHtml, tone, title, subtitle }) {
  return `
    <div class="auth-feature-row">
      <div class="auth-feature-icon auth-feature-icon--${tone}">${iconHtml}</div>
      <div class="auth-feature-copy">
        <div class="auth-feature-title">${title}</div>
        <div class="auth-feature-subtitle">${subtitle}</div>
      </div>
    </div>
  `;
}

export function renderAuthScreen({ configMeta, errorMsg, loadingConfig, needsConfig }) {
  const isProdConfig = configMeta?.source === "firebase-config.js";
  return `
    <div class="auth-screen">
      <div class="auth-shell">
        <div class="auth-top">
          <div class="auth-pill">
            <span class="auth-pill-dot" aria-hidden="true"></span>
            <span>STOK OPNAME GUDANG</span>
          </div>

          <div class="auth-hero-card">
            <img
              src="./auth-hero.jpg"
              alt="Ilustrasi gudang modern StokOpname"
              class="auth-hero-img"
              decoding="async"
            />
          </div>

          <div class="auth-heading">
            <h1>${needsConfig ? "Hubungkan ke Firebase" : "StokOpname"}</h1>
            <p class="auth-subtitle">
              ${
                needsConfig
                  ? "Masukkan konfigurasi Web App dari proyek Firebase yang sama dengan aplikasi Android untuk mengaktifkan dashboard Web Admin."
                  : "Catat stok aktual lengkap dengan tanggal, PIC Counter &amp; Checker langsung dari master data."
              }
            </p>
          </div>

          ${
            needsConfig
              ? `
                <div class="auth-meta auth-meta--card">
                  <div>Proyek: <strong class="mono">${esc(configMeta.projectId)}</strong></div>
                  <div>Database: <strong class="mono">${esc(configMeta.databaseId)}</strong></div>
                </div>
              `
              : `
                <div class="auth-features">
                  ${renderAuthFeatureRow({
                    iconHtml: AUTH_ICONS.qr,
                    tone: "primary",
                    title: "Scan Barcode Cepat",
                    subtitle: "Kamera real-time + mode tambah otomatis (+1) atau ketik manual."
                  })}
                  ${renderAuthFeatureRow({
                    iconHtml: AUTH_ICONS.cloud,
                    tone: "success",
                    title: "Siap Offline &amp; Sinkron Cloud",
                    subtitle: "Tetap input tanpa sinyal, otomatis sinkron saat terhubung kembali."
                  })}
                  ${renderAuthFeatureRow({
                    iconHtml: AUTH_ICONS.table,
                    tone: "warning",
                    title: "Ekspor Laporan Excel (.xlsx)",
                    subtitle: "Ringkasan &amp; detail selisih otomatis lengkap dengan rumus Excel."
                  })}
                </div>
              `
          }
        </div>

        <div class="auth-bottom">
          ${errorMsg ? `<div class="auth-error-banner" role="alert">${esc(errorMsg)}</div>` : ""}

          ${
            needsConfig
              ? `
                <button class="btn auth-cta-btn" data-action="open-config">
                  ${AUTH_ICONS.settings}
                  <span>Atur Konfigurasi Firebase Web</span>
                </button>
                <p class="auth-footnote">
                  Atau deploy folder <code>web-admin/</code> dengan <code>firebase deploy --only hosting</code> agar konfigurasi terisi otomatis.
                </p>
              `
              : `
                <button class="btn auth-cta-btn" data-action="sign-in" ${loadingConfig ? "disabled" : ""}>
                  ${
                    loadingConfig
                      ? `<span class="auth-btn-spinner" aria-hidden="true"></span><span>Memverifikasi akses…</span>`
                      : `${AUTH_ICONS.account}<span>Masuk dengan Google</span>`
                  }
                </button>
                <p class="auth-footnote">
                  Hanya akun Admin Utama atau akun Admin/PIC yang telah didaftarkan Admin yang dapat masuk.
                </p>
                <div class="auth-web-meta">
                  <span>Web Admin v${esc(APP_VERSION)} • <span class="mono">${esc(configMeta.projectId)}</span></span>
                  ${
                    isProdConfig
                      ? `<span class="auth-status-chip">Terkoneksi Aman</span>`
                      : `<button class="btn btn-sm" data-action="open-config">Ubah Config</button>`
                  }
                </div>
              `
          }
        </div>
      </div>
    </div>
  `;
}

export function renderDeniedScreen(user, reason) {
  return `
    <div class="auth-screen">
      <div class="auth-shell auth-shell--compact">
        <div class="auth-top">
          <div class="auth-pill">
            <span class="auth-pill-dot" aria-hidden="true"></span>
            <span>STOK OPNAME GUDANG</span>
          </div>

          <div class="auth-hero-card auth-hero-card--compact">
            <img
              src="./auth-hero.jpg"
              alt="Ilustrasi gudang modern StokOpname"
              class="auth-hero-img"
              decoding="async"
            />
          </div>

          <div class="auth-heading">
            <h1>Akses Ditolak</h1>
            <p class="auth-subtitle">Login sebagai: <strong>${esc(user?.email || "-")}</strong></p>
          </div>
        </div>

        <div class="auth-bottom">
          <div class="auth-error-banner" role="alert">${esc(reason)}</div>
          <button class="btn auth-cta-btn" data-action="sign-out">
            ${AUTH_ICONS.account}
            <span>Ganti Akun Google</span>
          </button>
          <p class="auth-footnote">
            Hubungi Admin Utama agar email Anda didaftarkan sebagai Admin pada workspace ini.
          </p>
        </div>
      </div>
    </div>
  `;
}

export function renderAppShell(state, bodyHtml) {
  const draftCount = state.sessions.filter((s) => s.status === "DRAFT").length;
  const tabMeta = {
    dashboard: {
      title: "Dashboard Monitoring & Opname",
      sub: "Buat sesi, input/scan fisik, dan pantau input Android secara real-time"
    },
    master: {
      title: "Kelola Master Data",
      sub: "Impor/ekspor Excel, cetak label barcode Code 128 & kelola barang gudang"
    },
    members: {
      title: "Kelola Akun Tim (Admin & PIC)",
      sub: "Atur akun Google yang dapat login di Web Admin & aplikasi Android"
    },
    reports: {
      title: "Ekspor Laporan & Sinkronisasi",
      sub: "Unduh laporan Excel, backup JSON, cetak label massal & kelola workspace"
    },
    audit: {
      title: "Audit Log & Arsip Sesi",
      sub: "Riwayat aktivitas keamanan (immutable) dan pemulihan sesi yang diarsipkan (30 hari)"
    }
  }[state.activeTab] || {
    title: "StokOpname Web Admin",
    sub: ""
  };

  const liveClass = state.isFromCache ? "live-pill offline" : "live-pill";
  const liveLabel = state.isFromCache
    ? "Cache / Reconnecting…"
    : state.lastSyncAt
    ? `LIVE • ${formatTime(state.lastSyncAt)}`
    : "LIVE • Terhubung";

  const collapsed = Boolean(state.sidebarCollapsed);
  const userName = state.user?.displayName || "Admin";
  const userInitials = userName
    .split(/\s+/)
    .filter(Boolean)
    .slice(0, 2)
    .map((p) => p[0].toUpperCase())
    .join("") || "AD";

  const icons = {
    dashboard: `<svg class="nav-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><rect x="3" y="3" width="7" height="9" rx="1.5"/><rect x="14" y="3" width="7" height="5" rx="1.5"/><rect x="14" y="12" width="7" height="9" rx="1.5"/><rect x="3" y="16" width="7" height="5" rx="1.5"/></svg>`,
    master: `<svg class="nav-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M21 8a2 2 0 0 0-1-1.73l-7-4a2 2 0 0 0-2 0l-7 4A2 2 0 0 0 3 8v8a2 2 0 0 0 1 1.73l7 4a2 2 0 0 0 2 0l7-4A2 2 0 0 0 21 16Z"/><path d="m3.3 7 8.7 5 8.7-5"/><path d="M12 22V12"/></svg>`,
    reports: `<svg class="nav-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M14 2H6a2 2 0 0 0-2 2v16a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V8Z"/><path d="M14 2v6h6"/><path d="M12 18v-6"/><path d="m9 15 3 3 3-3"/></svg>`,
    members: `<svg class="nav-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M16 21v-2a4 4 0 0 0-4-4H6a4 4 0 0 0-4 4v2"/><circle cx="9" cy="7" r="4"/><path d="M22 21v-2a4 4 0 0 0-3-3.87"/><path d="M16 3.13a4 4 0 0 1 0 7.75"/></svg>`,
    audit: `<svg class="nav-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M12 22s8-4 8-10V5l-8-3-8 3v7c0 6 8 10 8 10Z"/><path d="m9 12 2 2 4-4"/></svg>`,
    collapse: collapsed
      ? `<svg class="nav-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="m9 18 6-6-6-6"/></svg>`
      : `<svg class="nav-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="m15 18-6-6 6-6"/></svg>`,
    logout: `<svg class="nav-icon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M9 21H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2h4"/><polyline points="16 17 21 12 16 7"/><line x1="21" y1="12" x2="9" y2="12"/></svg>`
  };

  return `
    <div class="shell ${collapsed ? "sidebar-collapsed" : ""}">
      <aside class="sidebar" aria-label="Sidebar navigasi">
        <div class="sidebar-top">
          <div class="sidebar-brand">
            <div class="brand-mark">
              <div class="brand-icon" title="StokOpname - ${esc(state.workspaceTitle)}">SO</div>
              <div class="sidebar-text">
                <div>StokOpname</div>
                <div class="sidebar-sub">${esc(state.workspaceTitle)}</div>
              </div>
            </div>
          </div>
          <button
            class="sidebar-toggle"
            type="button"
            data-action="toggle-sidebar"
            aria-label="${collapsed ? "Perluas sidebar" : "Minimize sidebar"}"
            aria-expanded="${!collapsed}"
            title="${collapsed ? "Perluas sidebar" : "Minimize sidebar"}"
          >
            ${icons.collapse}
          </button>
        </div>
        <nav class="nav-list" aria-label="Menu utama">
          <button class="nav-btn ${state.activeTab === "dashboard" ? "active" : ""}" data-tab="dashboard" title="Dashboard & Sesi (${draftCount} Draft)" aria-label="Dashboard & Sesi">
            <span class="nav-btn-left">${icons.dashboard}<span class="nav-label">Dashboard &amp; Sesi</span></span>
            <span class="nav-count">${draftCount} Draft</span>
            <span class="nav-dot-badge" aria-hidden="true">${draftCount}</span>
          </button>
          <button class="nav-btn ${state.activeTab === "master" ? "active" : ""}" data-tab="master" title="Master Data (${state.masterItems.length})" aria-label="Master Data">
            <span class="nav-btn-left">${icons.master}<span class="nav-label">Master Data</span></span>
            <span class="nav-count">${state.masterItems.length}</span>
          </button>
          <button class="nav-btn ${state.activeTab === "reports" ? "active" : ""}" data-tab="reports" title="Ekspor & Sinkron (${state.sessions.length})" aria-label="Ekspor & Sinkron">
            <span class="nav-btn-left">${icons.reports}<span class="nav-label">Ekspor &amp; Sinkron</span></span>
            <span class="nav-count">${state.sessions.length}</span>
          </button>
          <button class="nav-btn ${state.activeTab === "members" ? "active" : ""}" data-tab="members" title="Akun Tim (${state.members.length})" aria-label="Akun Tim">
            <span class="nav-btn-left">${icons.members}<span class="nav-label">Akun Tim</span></span>
            <span class="nav-count">${state.members.length}</span>
          </button>
          <button class="nav-btn ${state.activeTab === "audit" ? "active" : ""}" data-tab="audit" title="Audit & Arsip (${state.archivedSessions.length} arsip)" aria-label="Audit & Arsip">
            <span class="nav-btn-left">${icons.audit}<span class="nav-label">Audit &amp; Arsip</span></span>
            <span class="nav-count">${state.archivedSessions.length > 0 ? `${state.archivedSessions.length} Arsip` : state.auditLogs.length}</span>
          </button>
        </nav>
        <div class="user-box">
          <div class="user-summary" title="${esc(userName)} (${esc(state.user?.email || "")})">
            <div class="user-avatar" aria-hidden="true">${esc(userInitials)}</div>
            <div class="sidebar-text">
              <div class="user-name">${esc(userName)}</div>
              <div class="user-email">${esc(state.user?.email || "")}</div>
              <div style="margin-top:4px;">
                <span class="badge ${state.isDefaultAdmin ? "badge-info" : "badge-neutral"}">
                  ${state.isDefaultAdmin ? "ADMIN UTAMA" : "CO-ADMIN"}
                </span>
              </div>
            </div>
          </div>
          <button class="btn btn-sm logout-btn" data-action="sign-out" title="Keluar" aria-label="Keluar">
            ${icons.logout}
            <span class="sidebar-text">Keluar</span>
          </button>
        </div>
      </aside>

      <div class="main">
        <header class="topbar">
          <div class="topbar-title">
            <h1>${esc(tabMeta.title)}</h1>
            <span>${esc(tabMeta.sub)}</span>
          </div>
          <div class="topbar-actions">
            <span class="${liveClass}" title="Sinkronisasi real-time dengan Firestore">
              <span class="live-dot"></span>${esc(liveLabel)}
            </span>
            ${
              state.activeTab === "dashboard" && state.sessions.length > 0
                ? `<button class="btn btn-sm" data-action="export-all-sessions">Ekspor Semua Excel</button>`
                : ""
            }
          </div>
        </header>
        <main class="content" tabindex="-1">${bodyHtml}</main>
        <footer class="app-footer">
          <div class="footer-left">
            <strong>StokOpname Web Admin</strong>
            <span class="footer-sep">•</span>
            <span>${esc(state.workspaceTitle)}</span>
          </div>
          <div class="footer-right">
            <span>Proyek: <span class="mono">${esc(state.configMeta.projectId)}</span></span>
            <span class="footer-sep">•</span>
            <span class="mono">v${esc(APP_VERSION)}</span>
            <span class="footer-sep">•</span>
            <span>${state.isFromCache ? "Mode Cache Lokal" : "Tersinkronisasi Real-Time"}</span>
          </div>
        </footer>
      </div>
    </div>
  `;
}

export function renderDashboardView(state) {
  const draftSessions = state.sessions.filter((s) => s.status === "DRAFT");
  const doneSessions = state.sessions.filter((s) => s.status === "SELESAI");
  const activeSummaries = summarizeByItem(state.activeEntries);
  const activeUnlisted = activeSummaries.filter((s) => s.unlisted).length;
  const activeMatched = activeSummaries.filter((s) => !s.unlisted && isZeroQty(s.netVariance)).length;
  const activeVariance = activeSummaries.filter((s) => !s.unlisted && !isZeroQty(s.netVariance)).length;

  const filteredSessions = state.sessions
    .filter((s) => {
      if (state.sessionStatusFilter !== "ALL" && s.status !== state.sessionStatusFilter) return false;
      const d = String(s.sessionDate || "");
      if (state.sessionDateFrom && (!d || d < state.sessionDateFrom)) return false;
      if (state.sessionDateTo && (!d || d > state.sessionDateTo)) return false;
      return matchesWildcardQuery(
        state.sessionSearch,
        s.title,
        s.warehouse,
        s.picCounter,
        s.picChecker,
        s.createdByEmail,
        s.sessionDate
      );
    })
    .sort((a, b) => {
      const sort = state.sessionSort || "created_desc";
      if (sort === "created_asc") return toMillis(a.createdAt) - toMillis(b.createdAt);
      if (sort === "date_desc") return String(b.sessionDate || "").localeCompare(String(a.sessionDate || ""));
      if (sort === "date_asc") return String(a.sessionDate || "").localeCompare(String(b.sessionDate || ""));
      if (sort === "title_asc") return String(a.title || "").localeCompare(String(b.title || ""), "id");
      if (sort === "variance_desc") return (b.varianceItems || 0) - (a.varianceItems || 0);
      return toMillis(b.createdAt) - toMillis(a.createdAt);
    });

  const selectedSession = state.sessions.find((s) => s.id === state.selectedSessionId) || null;

  return `
    <section class="kpi-grid">
      <div class="kpi-card primary">
        <div class="kpi-label">Sesi Aktif (DRAFT)</div>
        <div class="kpi-value">${draftSessions.length}</div>
        <div class="kpi-sub">Menerima input real-time dari Android</div>
      </div>
      <div class="kpi-card success">
        <div class="kpi-label">Sesi Selesai</div>
        <div class="kpi-value">${doneSessions.length}</div>
        <div class="kpi-sub">Terkunci &amp; siap ekspor laporan</div>
      </div>
      <div class="kpi-card">
        <div class="kpi-label">Master Data Barang</div>
        <div class="kpi-value">${state.masterItems.length}</div>
        <div class="kpi-sub">Referensi stok sistem</div>
      </div>
      <div class="kpi-card warning">
        <div class="kpi-label">Akun Tim Terdaftar</div>
        <div class="kpi-value">${state.members.length}</div>
        <div class="kpi-sub">${state.members.filter((m) => m.role === "ADMIN").length} Admin • ${state.members.filter((m) => m.role === "PIC").length} PIC</div>
      </div>
    </section>

    <section class="split-grid">
      <div class="card">
        <div class="card-header">
          <h3>Daftar Sesi Opname</h3>
          <div class="toolbar">
            <button class="btn btn-sm btn-primary" data-action="add-session">+ Buat Sesi</button>
            ${
              state.sessions.length > 0
                ? `<button class="btn btn-sm btn-danger-outline" data-action="delete-all-sessions">Hapus Semua</button>`
                : ""
            }
          </div>
        </div>
        <div class="card-body" style="padding-bottom:10px;border-bottom:1px solid var(--border);display:flex;flex-direction:column;gap:8px;">
          <input class="input" type="search" placeholder="Cari sesi (pakai *)…" value="${esc(state.sessionSearch)}" data-bind="sessionSearch" />
          <div class="date-filter-row">
            <input class="input input-compact" type="date" value="${esc(state.sessionDateFrom || "")}" data-bind="sessionDateFrom" title="Dari tanggal opname" aria-label="Dari tanggal opname" />
            <span class="helper-text">s/d</span>
            <input class="input input-compact" type="date" value="${esc(state.sessionDateTo || "")}" data-bind="sessionDateTo" title="Sampai tanggal opname" aria-label="Sampai tanggal opname" />
          </div>
          <div class="toolbar" style="justify-content:space-between;">
            <select class="select input-compact" data-bind="sessionSort" aria-label="Urutkan sesi" style="flex:1;">
              <option value="created_desc" ${!state.sessionSort || state.sessionSort === "created_desc" ? "selected" : ""}>Urut: Terbaru dibuat</option>
              <option value="created_asc" ${state.sessionSort === "created_asc" ? "selected" : ""}>Urut: Terlama dibuat</option>
              <option value="date_desc" ${state.sessionSort === "date_desc" ? "selected" : ""}>Urut: Tanggal terbaru</option>
              <option value="date_asc" ${state.sessionSort === "date_asc" ? "selected" : ""}>Urut: Tanggal terlama</option>
              <option value="title_asc" ${state.sessionSort === "title_asc" ? "selected" : ""}>Urut: Judul A–Z</option>
              <option value="variance_desc" ${state.sessionSort === "variance_desc" ? "selected" : ""}>Urut: Selisih terbanyak</option>
            </select>
            ${
              state.sessionSearch || state.sessionDateFrom || state.sessionDateTo || (state.sessionSort && state.sessionSort !== "created_desc")
                ? `<button class="btn btn-sm" data-action="reset-session-filters">Reset</button>`
                : ""
            }
          </div>
          <div class="tabs">
            <button class="tab-btn ${state.sessionStatusFilter === "ALL" ? "active" : ""}" data-session-filter="ALL">Semua (${state.sessions.length})</button>
            <button class="tab-btn ${state.sessionStatusFilter === "DRAFT" ? "active" : ""}" data-session-filter="DRAFT">Draft (${draftSessions.length})</button>
            <button class="tab-btn ${state.sessionStatusFilter === "SELESAI" ? "active" : ""}" data-session-filter="SELESAI">Selesai (${doneSessions.length})</button>
          </div>
        </div>
        <div class="session-list">
          ${
            filteredSessions.length === 0
              ? `<div class="empty-state"><strong>Belum ada sesi</strong><span>Buat sesi opname dari aplikasi Android atau ubah filter pencarian.</span></div>`
              : filteredSessions
                  .map((s) => {
                    const isDraft = s.status === "DRAFT";
                    const isActive = s.id === state.selectedSessionId;
                    return `
                      <button class="session-row ${isActive ? "active" : ""}" data-select-session="${esc(s.id)}">
                        <div class="session-row-top">
                          <span class="session-title">${esc(s.title)}</span>
                          <span class="badge ${isDraft ? "badge-info" : "badge-success"}">${esc(s.status)}</span>
                        </div>
                        <div class="session-meta">
                          <span>${esc(formatIsoDate(s.sessionDate))}</span>
                          ${s.warehouse ? `<span>• ${esc(s.warehouse)}</span>` : ""}
                          <span class="badge ${s.createdByRole === "PIC" ? "badge-warning" : "badge-neutral"}">${esc(s.createdByRole || "ADMIN")}</span>
                        </div>
                        <div class="session-meta">
                          <span>Counter: ${esc(s.picCounter)}</span>
                          <span>• ${s.totalItems ?? 0} item unik (${s.matchedItems ?? 0} sesuai, ${s.varianceItems ?? 0} selisih)</span>
                        </div>
                      </button>
                    `;
                  })
                  .join("")
          }
        </div>
        ${
          state.sessionFetchLimit > 0 && state.sessions.length >= state.sessionFetchLimit
            ? `
              <div class="pager" style="border-top:1px solid var(--border);padding:10px 12px;">
                <span class="helper-text">Menampilkan ${state.sessions.length} sesi terbaru</span>
                <div class="toolbar">
                  <button class="btn btn-sm" data-action="load-more-sessions">Muat +50</button>
                  <button class="btn btn-sm" data-action="load-all-sessions">Semua</button>
                </div>
              </div>
            `
            : ""
        }
      </div>

      <div>
        ${
          selectedSession
            ? renderSessionDetailCard(state, selectedSession, activeSummaries, activeMatched, activeVariance, activeUnlisted)
            : `<div class="card"><div class="empty-state" style="padding:56px 24px;"><strong>Pilih Sesi untuk Monitoring Live</strong><span>Klik salah satu sesi di sebelah kiri untuk memantau input fisik dari perangkat Android secara real-time.</span></div></div>`
        }
      </div>
    </section>
  `;
}

function renderSessionDetailCard(state, session, summaries, matchedCount, varianceCount, unlistedCount) {
  const isDraft = session.status === "DRAFT";
  const isCreator =
    String(session.createdByEmail || "").trim().toLowerCase() ===
    String(state.user?.email || "").trim().toLowerCase();
  const canEdit = isDraft && isCreator;
  const canReopen = !isDraft;

  const availableGudang = uniqueSorted([
    ...state.activeEntries.map((e) => e.gudang),
    ...state.masterItems.map((m) => m.gudang)
  ]);
  const availableLocations = uniqueSorted([
    ...state.activeEntries
      .filter((e) => !state.entryGudang || String(e.gudang || "").trim().toLowerCase() === state.entryGudang.toLowerCase())
      .map((e) => e.location),
    ...state.masterItems
      .filter((m) => !state.entryGudang || String(m.gudang || "").trim().toLowerCase() === state.entryGudang.toLowerCase())
      .map((m) => m.location)
  ]);

  const availableCustomers = uniqueSorted([
    ...state.activeEntries.map((e) => normalizeCustomerForItem(e.gudang, e.location, e.customer)),
    ...state.masterItems.map((m) => normalizeCustomerForItem(m.gudang, m.location, m.customer))
  ]);
  const hasCustomerFilter = availableCustomers.length > 0 || Boolean(state.entryCustomer);

  const countedMasterIds = new Set(state.activeEntries.map((e) => e.masterItemId).filter(Boolean));
  const uncountedMaster = state.masterItems.filter((m) => {
    if (countedMasterIds.has(m.id)) return false;
    if (state.entryGudang && String(m.gudang || "").trim().toLowerCase() !== state.entryGudang.toLowerCase()) return false;
    if (state.entryLocation && String(m.location || "").trim().toLowerCase() !== state.entryLocation.toLowerCase()) return false;
    if (!matchesCustomerFilter(state.entryCustomer, m.gudang, m.location, m.customer)) return false;
    return matchesWildcardQuery(state.entrySearch, m.itemCode, m.description, m.gudang, m.location, m.customer);
  });

  const lineIdx = lineIndexMap(state.activeEntries);
  const summaryByKey = new Map(summaries.map((s) => [s.masterKey, s]));

  const filteredEntries = state.activeEntries.filter((e) => {
    if (state.entryGudang && String(e.gudang || "").trim().toLowerCase() !== state.entryGudang.toLowerCase()) return false;
    if (state.entryLocation && String(e.location || "").trim().toLowerCase() !== state.entryLocation.toLowerCase()) return false;
    if (!matchesCustomerFilter(state.entryCustomer, e.gudang, e.location, e.customer)) return false;
    if (!matchesWildcardQuery(state.entrySearch, e.itemCode, e.description, e.gudang, e.location, e.customer, e.note)) return false;
    const sum = summaryByKey.get((e.masterItemId || "").trim() || e.id);
    const netVar = sum ? sum.netVariance : e.variance;
    if (state.entryStatusFilter === "TEMUAN") return Boolean(e.unlisted);
    if (state.entryStatusFilter === "SESUAI") return !e.unlisted && isZeroQty(netVar);
    if (state.entryStatusFilter === "SELISIH") return !e.unlisted && !isZeroQty(netVar);
    return true;
  });

  const filteredSummaries = summaries.filter((s) => {
    if (state.entryGudang && String(s.gudang || "").trim().toLowerCase() !== state.entryGudang.toLowerCase()) return false;
    if (state.entryLocation && String(s.location || "").trim().toLowerCase() !== state.entryLocation.toLowerCase()) return false;
    if (!matchesCustomerFilter(state.entryCustomer, s.gudang, s.location, s.customer)) return false;
    if (!matchesWildcardQuery(state.entrySearch, s.itemCode, s.description, s.gudang, s.location, s.customer)) return false;
    if (state.entryStatusFilter === "TEMUAN") return s.unlisted;
    if (state.entryStatusFilter === "SESUAI") return !s.unlisted && isZeroQty(s.netVariance);
    if (state.entryStatusFilter === "SELISIH") return !s.unlisted && !isZeroQty(s.netVariance);
    return true;
  });

  const totalCountedUnique = state.masterItems.length > 0
    ? state.masterItems.filter((m) => countedMasterIds.has(m.id)).length
    : summaries.length;
  const pct = state.masterItems.length > 0
    ? Math.min(100, Math.round((totalCountedUnique / state.masterItems.length) * 100))
    : 0;

  return `
    <div class="card">
      <div class="card-header">
        <div>
          <div style="display:flex;align-items:center;gap:8px;flex-wrap:wrap;">
            <h3>${esc(session.title)}</h3>
            <span class="badge ${isDraft ? "badge-info" : "badge-success"}">${isDraft ? "DRAFT (LIVE)" : "SELESAI"}</span>
            ${unlistedCount > 0 ? `<span class="badge badge-warning">${unlistedCount} Temuan</span>` : ""}
          </div>
          <div class="helper-text" style="margin-top:3px;">
            ${esc(formatIsoDate(session.sessionDate))} • Gudang: ${esc(session.warehouse || "-")} • Counter: ${esc(session.picCounter)} • Checker: ${esc(session.picChecker)} • Dibuat: ${esc(session.createdByEmail || "-")}
          </div>
        </div>
        <div class="toolbar">
          ${canEdit ? `<button class="btn btn-sm" data-action="edit-session" data-id="${esc(session.id)}">Edit Sesi</button>` : ""}
          <button class="btn btn-sm" data-action="print-berita-acara" data-id="${esc(session.id)}">Berita Acara / PDF</button>
          <button class="btn btn-sm" data-action="export-active-session">Ekspor Excel (.xlsx)</button>
          ${
            isDraft
              ? `<button class="btn btn-sm btn-success" data-action="finish-session" data-id="${esc(session.id)}">Tutup Sesi (SELESAI)</button>`
              : canReopen
              ? `<button class="btn btn-sm" data-action="reopen-session" data-id="${esc(session.id)}">Buka Kembali</button>`
              : ""
          }
          <button class="btn btn-sm btn-danger-outline" data-action="delete-session" data-id="${esc(session.id)}">Arsip / Hapus</button>
        </div>
      </div>

      <div class="card-body" style="border-bottom:1px solid var(--border);display:flex;flex-direction:column;gap:12px;">
        ${
          canEdit
            ? `
              <div class="toolbar" style="background:var(--primary-soft);border:1px solid var(--info-border);padding:10px 12px;border-radius:var(--radius-sm);justify-content:space-between;">
                <span style="font-size:12px;font-weight:700;color:var(--primary);">Input Hitungan Fisik Langsung (Sesi Anda)</span>
                <div class="toolbar">
                  <button class="btn btn-sm btn-primary" data-action="open-scanner">Scan / Input Kode</button>
                  <button class="btn btn-sm" data-action="open-master-picker">+ Pilih Master</button>
                  <button class="btn btn-sm" data-action="open-unlisted-item">+ Barang Temuan</button>
                </div>
              </div>
            `
            : isDraft
            ? `
              <div class="hint-box">
                Sesi DRAFT ini dibuat oleh <strong>${esc(session.createdByEmail || "-")}</strong>. Anda dapat memantau live, ekspor Excel, atau menutup sesi ini — penambahan/ubah baris hanya oleh pembuat sesi.
              </div>
            `
            : ""
        }
        <div class="kpi-grid" style="grid-template-columns:repeat(auto-fit,minmax(130px,1fr));">
          <div class="kpi-card" style="padding:12px;">
            <div class="kpi-label">Item Unik</div>
            <div class="kpi-value" style="font-size:20px;">${summaries.length}</div>
            <div class="kpi-sub">${state.activeEntries.length} baris input</div>
          </div>
          <div class="kpi-card success" style="padding:12px;">
            <div class="kpi-label">Sesuai</div>
            <div class="kpi-value" style="font-size:20px;">${matchedCount}</div>
            <div class="kpi-sub">Selisih 0</div>
          </div>
          <div class="kpi-card danger" style="padding:12px;">
            <div class="kpi-label">Selisih</div>
            <div class="kpi-value" style="font-size:20px;">${varianceCount}</div>
            <div class="kpi-sub">Perlu cek ulang</div>
          </div>
          <div class="kpi-card warning" style="padding:12px;">
            <div class="kpi-label">Barang Temuan</div>
            <div class="kpi-value" style="font-size:20px;">${unlistedCount}</div>
            <div class="kpi-sub">Tidak di Master Data</div>
          </div>
        </div>

        ${
          state.masterItems.length > 0
            ? (() => {
                const locRows = summarizeProgressByLocation(state.masterItems, state.activeEntries);
                const shownLocs = state.showAllLocProgress ? locRows : locRows.slice(0, 6);
                return `
                  <div style="display:flex;flex-direction:column;gap:8px;">
                    <div style="display:flex;flex-direction:column;gap:4px;">
                      <div style="display:flex;justify-content:space-between;font-size:12px;color:var(--text-muted);">
                        <span>Progress Cakupan Master Data</span>
                        <strong class="mono">${totalCountedUnique} / ${state.masterItems.length} item (${pct}%)</strong>
                      </div>
                      <div class="progress"><div class="progress-fill" style="width:${pct}%;"></div></div>
                    </div>
                    ${
                      locRows.length > 0
                        ? `
                          <div class="loc-progress-section">
                            <div style="display:flex;justify-content:space-between;align-items:center;gap:8px;margin-bottom:6px;">
                              <span style="font-size:12px;font-weight:700;color:var(--text);">Progres per Gudang / Location (${locRows.length})</span>
                              ${
                                locRows.length > 6
                                  ? `<button class="btn btn-sm" type="button" data-action="toggle-loc-progress">${state.showAllLocProgress ? "Ringkas" : `Lihat Semua (${locRows.length})`}</button>`
                                  : ""
                              }
                            </div>
                            <div class="loc-progress-grid">
                              ${shownLocs
                                .map((lp) => {
                                  const whLabel = lp.gudang || "(Tanpa Gudang)";
                                  const locLabel = lp.location || "(Tanpa Lokasi)";
                                  const isSelected = state.entryGudang === lp.gudang && state.entryLocation === lp.location && (lp.gudang || lp.location);
                                  const barTone = lp.percent >= 100 ? "is-done" : lp.percent >= 50 ? "is-mid" : "";
                                  return `
                                    <button
                                      type="button"
                                      class="loc-progress-card ${isSelected ? "is-active" : ""}"
                                      data-action="filter-loc-progress"
                                      data-gudang="${esc(lp.gudang)}"
                                      data-location="${esc(lp.location)}"
                                      title="Klik untuk memfilter ${esc(whLabel)} / ${esc(locLabel)}"
                                    >
                                      <div class="loc-progress-head">
                                        <span class="loc-progress-name">${esc(whLabel)} • ${esc(locLabel)}</span>
                                        <strong class="mono">${lp.percent}%</strong>
                                      </div>
                                      <div class="progress progress--sm"><div class="progress-fill ${barTone}" style="width:${lp.percent}%;"></div></div>
                                      <div class="loc-progress-meta">
                                        <span>${lp.countedMaster}/${lp.totalMaster} item</span>
                                        <span>${lp.matchedItems} sesuai • ${lp.varianceItems} selisih</span>
                                      </div>
                                    </button>
                                  `;
                                })
                                .join("")}
                            </div>
                          </div>
                        `
                        : ""
                    }
                  </div>
                `;
              })()
            : ""
        }

        <div class="toolbar">
          <div class="tabs">
            <button class="tab-btn ${state.entryViewMode === "lines" ? "active" : ""}" data-entry-view="lines">Detail Baris (${state.activeEntries.length})</button>
            <button class="tab-btn ${state.entryViewMode === "summary" ? "active" : ""}" data-entry-view="summary">Rekap Per Item (${summaries.length})</button>
            <button class="tab-btn ${state.entryViewMode === "uncounted" ? "active" : ""}" data-entry-view="uncounted">Belum Dihitung (${state.masterItems.filter((m) => !countedMasterIds.has(m.id)).length})</button>
          </div>
        </div>

        <div class="toolbar">
          <input class="input input-search" type="search" placeholder="Cari kode (pakai *), deskripsi, lokasi, customer…" value="${esc(state.entrySearch)}" data-bind="entrySearch" />
          <select class="select" data-bind="entryGudang">
            <option value="">Semua Gudang</option>
            ${availableGudang.map((g) => `<option value="${esc(g)}" ${state.entryGudang === g ? "selected" : ""}>${esc(g)}</option>`).join("")}
          </select>
          <select class="select" data-bind="entryLocation">
            <option value="">Semua Location</option>
            ${availableLocations.map((l) => `<option value="${esc(l)}" ${state.entryLocation === l ? "selected" : ""}>${esc(l)}</option>`).join("")}
          </select>
          ${
            hasCustomerFilter
              ? `
                <select class="select" data-bind="entryCustomer" aria-label="Filter Customer">
                  <option value="">Semua Customer</option>
                  ${availableCustomers.map((c) => `<option value="${esc(c)}" ${state.entryCustomer === c ? "selected" : ""}>${esc(c)}</option>`).join("")}
                  <option value="__EMPTY__" ${state.entryCustomer === "__EMPTY__" ? "selected" : ""}>Tanpa Customer</option>
                </select>
              `
              : ""
          }
          ${
            state.entryViewMode !== "uncounted"
              ? `
                <select class="select" data-bind="entryStatusFilter">
                  <option value="ALL" ${state.entryStatusFilter === "ALL" ? "selected" : ""}>Semua Status</option>
                  <option value="SESUAI" ${state.entryStatusFilter === "SESUAI" ? "selected" : ""}>Sesuai</option>
                  <option value="SELISIH" ${state.entryStatusFilter === "SELISIH" ? "selected" : ""}>Selisih</option>
                  <option value="TEMUAN" ${state.entryStatusFilter === "TEMUAN" ? "selected" : ""}>Temuan</option>
                </select>
              `
              : ""
          }
          ${
            state.entrySearch || state.entryGudang || state.entryLocation || state.entryCustomer || state.entryStatusFilter !== "ALL"
              ? `<button class="btn btn-sm" data-action="reset-entry-filters">Reset</button>`
              : ""
          }
        </div>
      </div>

      <div class="table-wrap">
        ${
          state.entriesLoading
            ? `<div class="empty-state"><div class="spinner"></div><span>Menghubungkan stream data real-time…</span></div>`
            : state.entryViewMode === "uncounted"
            ? renderUncountedTable(uncountedMaster, canEdit, state.entryUncountedLimit || 100)
            : state.entryViewMode === "summary"
            ? renderSummaryTable(filteredSummaries, state.entrySummaryLimit || 100)
            : renderEntriesTable(filteredEntries, lineIdx, state.flashEntryIds, canEdit, state.entryLinesLimit || 100)
        }
      </div>
    </div>
  `;
}

function renderEntriesTable(entries, lineIdx, flashIds, canEdit = false, rowLimit = 100) {
  if (entries.length === 0) {
    return `<div class="empty-state"><strong>Belum ada baris input</strong><span>${canEdit ? "Klik Scan / Input Kode, Pilih Master, atau Barang Temuan untuk mulai menghitung." : "Data akan muncul otomatis begitu PIC menginput/scan barang di Android."}</span></div>`;
  }
  const visible = entries.slice(0, rowLimit);
  return `
    <table>
      <thead>
        <tr>
          <th>Kode &amp; Baris</th>
          <th>Deskripsi</th>
          <th>Gudang / Loc</th>
          <th>Customer</th>
          <th class="num">Sistem</th>
          <th class="num">Aktual</th>
          <th class="num">Selisih</th>
          <th>Status</th>
          <th>Update</th>
          ${canEdit ? `<th style="text-align:right;">Aksi</th>` : ""}
        </tr>
      </thead>
      <tbody>
        ${visible
          .map((e) => {
            const lno = lineIdx.get(e.id);
            const isFlash = flashIds.has(e.id);
            const customer = normalizeCustomerForItem(e.gudang, e.location, e.customer);
            return `
              <tr class="${isFlash ? "live-flash" : ""}">
                <td>
                  <div class="mono" style="font-weight:700;color:${e.unlisted ? "var(--warning)" : "var(--primary)"};">${esc(e.itemCode)}</div>
                  <div style="display:flex;gap:4px;margin-top:2px;">
                    ${lno ? `<span class="badge badge-neutral">#${lno}</span>` : ""}
                    ${e.unlisted ? `<span class="badge badge-warning">TEMUAN</span>` : ""}
                  </div>
                </td>
                <td>
                  <div style="font-weight:600;">${esc(e.description)}</div>
                  ${e.note ? `<div class="helper-text">${esc(e.note)}</div>` : ""}
                </td>
                <td>
                  <div>${esc(e.gudang || "-")}</div>
                  <div class="helper-text">${esc(e.location || "-")}</div>
                </td>
                <td>${customer ? `<span style="font-weight:600;color:var(--primary);">${esc(customer)}</span>` : `<span class="helper-text">-</span>`}</td>
                <td class="num">${e.unlisted ? "-" : formatQty(e.systemQty)} <span class="helper-text">${esc(e.um)}</span></td>
                <td class="num" style="font-weight:700;white-space:nowrap;">
                  ${
                    canEdit
                      ? `
                        <div class="stepper-inline">
                          <button class="btn btn-sm btn-icon" data-action="entry-minus" data-id="${esc(e.id)}" title="Kurangi 1">−</button>
                          <span class="mono" style="min-width:34px;text-align:center;">${formatQty(e.actualQty)}</span>
                          <button class="btn btn-sm btn-icon" data-action="entry-plus" data-id="${esc(e.id)}" title="Tambah 1">+</button>
                        </div>
                        <span class="helper-text" style="margin-left:3px;">${esc(e.um)}</span>
                      `
                      : `${formatQty(e.actualQty)} <span class="helper-text">${esc(e.um)}</span>`
                  }
                </td>
                <td class="num">${e.unlisted ? "-" : formatSignedQty(e.variance)}</td>
                <td>${varianceBadge(e.variance, e.unlisted)}</td>
                <td class="helper-text">${esc(formatTime(e.updatedAt || e.countedAt))}</td>
                ${
                  canEdit
                    ? `
                      <td style="text-align:right;white-space:nowrap;">
                        <button class="btn btn-sm" data-action="edit-entry" data-id="${esc(e.id)}">Edit</button>
                        <button class="btn btn-sm btn-danger-outline" data-action="delete-entry" data-id="${esc(e.id)}">Hapus</button>
                      </td>
                    `
                    : ""
                }
              </tr>
            `;
          })
          .join("")}
      </tbody>
    </table>
    ${renderLoadMoreBar(visible.length, entries.length, "entry-lines-more", "entry-lines-all", "baris")}
  `;
}

function renderSummaryTable(summaries, rowLimit = 100) {
  if (summaries.length === 0) {
    return `<div class="empty-state"><strong>Belum ada rekap item</strong><span>Tidak ada data yang cocok dengan filter saat ini.</span></div>`;
  }
  const visible = summaries.slice(0, rowLimit);
  return `
    <table>
      <thead>
        <tr>
          <th>Kode</th>
          <th>Deskripsi</th>
          <th>Gudang / Loc</th>
          <th>Customer</th>
          <th class="num">Baris</th>
          <th class="num">Sistem</th>
          <th class="num">Total Aktual</th>
          <th class="num">Selisih Akhir</th>
          <th>Status</th>
        </tr>
      </thead>
      <tbody>
        ${visible
          .map(
            (s) => {
              const customer = normalizeCustomerForItem(s.gudang, s.location, s.customer);
              return `
            <tr>
              <td class="mono" style="font-weight:700;color:${s.unlisted ? "var(--warning)" : "var(--primary)"};">${esc(s.itemCode)}</td>
              <td style="font-weight:600;">${esc(s.description)}</td>
              <td>
                <div>${esc(s.gudang || "-")}</div>
                <div class="helper-text">${esc(s.location || "-")}</div>
              </td>
              <td>${customer ? `<span style="font-weight:600;color:var(--primary);">${esc(customer)}</span>` : `<span class="helper-text">-</span>`}</td>
              <td class="num">${s.lineCount}</td>
              <td class="num">${s.unlisted ? "-" : formatQty(s.systemQty)} <span class="helper-text">${esc(s.um)}</span></td>
              <td class="num" style="font-weight:700;">${formatQty(s.totalActualQty)} <span class="helper-text">${esc(s.um)}</span></td>
              <td class="num">${s.unlisted ? "-" : formatSignedQty(s.netVariance)}</td>
              <td>${varianceBadge(s.netVariance, s.unlisted)}</td>
            </tr>
          `;
            }
          )
          .join("")}
      </tbody>
    </table>
    ${renderLoadMoreBar(visible.length, summaries.length, "entry-summary-more", "entry-summary-all", "item unik")}
  `;
}

function renderUncountedTable(items, canEdit = false, rowLimit = 100) {
  if (items.length === 0) {
    return `<div class="empty-state"><strong>Semua item cocok telah dihitung</strong><span>Tidak ada barang belum dihitung pada filter ini.</span></div>`;
  }
  const visible = items.slice(0, rowLimit);
  return `
    <table>
      <thead>
        <tr>
          <th>Kode</th>
          <th>Deskripsi</th>
          <th>Gudang</th>
          <th>Location</th>
          <th>Customer</th>
          <th class="num">Qty Sistem</th>
          ${canEdit ? `<th style="text-align:right;">Aksi</th>` : ""}
        </tr>
      </thead>
      <tbody>
        ${visible
          .map(
            (m) => {
              const customer = normalizeCustomerForItem(m.gudang, m.location, m.customer);
              return `
            <tr class="${canEdit ? "row-clickable" : ""}" ${canEdit ? `data-pick-master="${esc(m.id)}"` : ""}>
              <td class="mono" style="font-weight:700;color:var(--primary);">${esc(m.itemCode)}</td>
              <td>${esc(m.description)}</td>
              <td>${esc(m.gudang || "-")}</td>
              <td>${esc(m.location || "-")}</td>
              <td>${customer ? `<span style="font-weight:600;color:var(--primary);">${esc(customer)}</span>` : `<span class="helper-text">-</span>`}</td>
              <td class="num">${formatQty(m.qty)} <span class="helper-text">${esc(m.um)}</span></td>
              ${
                canEdit
                  ? `<td style="text-align:right;"><button class="btn btn-sm btn-primary" data-pick-master="${esc(m.id)}">Hitung</button></td>`
                  : ""
              }
            </tr>
          `;
            }
          )
          .join("")}
      </tbody>
    </table>
    ${renderLoadMoreBar(visible.length, items.length, "entry-uncounted-more", "entry-uncounted-all", "item belum dihitung")}
  `;
}

export function getSortedFilteredMasterItems(state) {
  const filtered = state.masterItems.filter((m) => {
    if (state.masterGudang && String(m.gudang || "").trim().toLowerCase() !== state.masterGudang.toLowerCase()) return false;
    if (state.masterLocation && String(m.location || "").trim().toLowerCase() !== state.masterLocation.toLowerCase()) return false;
    if (!matchesCustomerFilter(state.masterCustomer, m.gudang, m.location, m.customer)) return false;
    return matchesWildcardQuery(state.masterSearch, m.itemCode, m.description, m.gudang, m.location, m.customer, m.um);
  });
  const sort = state.masterSort || "code_asc";
  return [...filtered].sort((a, b) => {
    if (sort === "code_desc") return String(b.itemCode || "").localeCompare(String(a.itemCode || ""), "id");
    if (sort === "desc_asc") return String(a.description || "").localeCompare(String(b.description || ""), "id");
    if (sort === "gudang_asc") return String(a.gudang || "").localeCompare(String(b.gudang || ""), "id");
    if (sort === "location_asc") return String(a.location || "").localeCompare(String(b.location || ""), "id");
    if (sort === "qty_desc") return Number(b.qty || 0) - Number(a.qty || 0);
    if (sort === "qty_asc") return Number(a.qty || 0) - Number(b.qty || 0);
    return String(a.itemCode || "").localeCompare(String(b.itemCode || ""), "id");
  });
}

export function renderMasterView(state) {
  const availableGudang = uniqueSorted(state.masterItems.map((m) => m.gudang));
  const availableLocations = uniqueSorted(
    state.masterItems
      .filter((m) => !state.masterGudang || String(m.gudang || "").trim().toLowerCase() === state.masterGudang.toLowerCase())
      .map((m) => m.location)
  );
  const availableCustomers = uniqueSorted(
    state.masterItems.map((m) => normalizeCustomerForItem(m.gudang, m.location, m.customer))
  );
  const hasCustomerFilter = availableCustomers.length > 0 || Boolean(state.masterCustomer);

  const filtered = getSortedFilteredMasterItems(state);

  const totalPages = Math.max(1, Math.ceil(filtered.length / PAGE_SIZE));
  const page = Math.min(Math.max(1, state.masterPage), totalPages);
  const start = (page - 1) * PAGE_SIZE;
  const pageItems = filtered.slice(start, start + PAGE_SIZE);

  const canSelect = true;
  const canDeleteAllMaster = true;
  const selectedIds = state.selectedMasterIds || new Set();
  const selectedCount = selectedIds.size;
  const pageSelectedCount = pageItems.filter((m) => selectedIds.has(m.id)).length;
  const allPageSelected = pageItems.length > 0 && pageSelectedCount === pageItems.length;
  const somePageSelected = pageSelectedCount > 0 && !allPageSelected;
  const filteredSelectedCount = filtered.filter((m) => selectedIds.has(m.id)).length;
  const allFilteredSelected = filtered.length > 0 && filteredSelectedCount === filtered.length;

  return `
    <div class="card">
      <div class="card-header">
        <div>
          <h3>Daftar Master Barang (${state.masterItems.length})</h3>
          <div class="helper-text">Perubahan langsung tersinkronisasi ke aplikasi Android.</div>
        </div>
        <div class="toolbar">
          <button class="btn btn-sm" data-action="download-master-template">Template Excel</button>
          <button class="btn btn-sm" data-action="export-master" ${state.masterItems.length === 0 ? "disabled" : ""}>Ekspor Excel</button>
          <button class="btn btn-sm" data-action="print-filtered-labels" ${filtered.length === 0 ? "disabled" : ""}>Cetak Label (${filtered.length})</button>
          <button class="btn btn-sm" data-action="open-import-master">Impor Excel / CSV</button>
          <button class="btn btn-sm btn-primary" data-action="add-master">+ Tambah Barang</button>
          ${
            canDeleteAllMaster && state.masterItems.length > 0
              ? `<button class="btn btn-sm btn-danger-outline" data-action="delete-all-master">Hapus Semua</button>`
              : ""
          }
        </div>
      </div>

      <div class="card-body" style="border-bottom:1px solid var(--border);display:flex;flex-direction:column;gap:10px;">
        <div class="toolbar">
          <input class="input input-search" type="search" placeholder="Cari Item Code (pakai *), deskripsi, lokasi, customer…" value="${esc(state.masterSearch)}" data-bind="masterSearch" />
          <select class="select" data-bind="masterGudang">
            <option value="">Semua Gudang</option>
            ${availableGudang.map((g) => `<option value="${esc(g)}" ${state.masterGudang === g ? "selected" : ""}>${esc(g)}</option>`).join("")}
          </select>
          <select class="select" data-bind="masterLocation">
            <option value="">Semua Location</option>
            ${availableLocations.map((l) => `<option value="${esc(l)}" ${state.masterLocation === l ? "selected" : ""}>${esc(l)}</option>`).join("")}
          </select>
          ${
            hasCustomerFilter
              ? `
                <select class="select" data-bind="masterCustomer" aria-label="Filter Customer Master">
                  <option value="">Semua Customer</option>
                  ${availableCustomers.map((c) => `<option value="${esc(c)}" ${state.masterCustomer === c ? "selected" : ""}>${esc(c)}</option>`).join("")}
                  <option value="__EMPTY__" ${state.masterCustomer === "__EMPTY__" ? "selected" : ""}>Tanpa Customer</option>
                </select>
              `
              : ""
          }
          <select class="select" data-bind="masterSort" aria-label="Urutkan master barang">
            <option value="code_asc" ${!state.masterSort || state.masterSort === "code_asc" ? "selected" : ""}>Urut: Item Code A–Z</option>
            <option value="code_desc" ${state.masterSort === "code_desc" ? "selected" : ""}>Urut: Item Code Z–A</option>
            <option value="desc_asc" ${state.masterSort === "desc_asc" ? "selected" : ""}>Urut: Deskripsi A–Z</option>
            <option value="gudang_asc" ${state.masterSort === "gudang_asc" ? "selected" : ""}>Urut: Gudang A–Z</option>
            <option value="location_asc" ${state.masterSort === "location_asc" ? "selected" : ""}>Urut: Location A–Z</option>
            <option value="qty_desc" ${state.masterSort === "qty_desc" ? "selected" : ""}>Urut: Qty Terbesar</option>
            <option value="qty_asc" ${state.masterSort === "qty_asc" ? "selected" : ""}>Urut: Qty Terkecil</option>
          </select>
          ${
            state.masterSearch || state.masterGudang || state.masterLocation || state.masterCustomer || (state.masterSort && state.masterSort !== "code_asc")
              ? `<button class="btn btn-sm" data-action="reset-master-filters">Reset</button>`
              : ""
          }
        </div>
        ${
          canSelect && selectedCount > 0
            ? `
              <div class="selection-bar">
                <span><strong>${selectedCount}</strong> item dipilih</span>
                <div class="toolbar">
                  ${
                    !allFilteredSelected && filtered.length > pageItems.length
                      ? `<button class="btn btn-sm" data-action="select-all-filtered-master">Pilih Semua Filter (${filtered.length})</button>`
                      : ""
                  }
                  <button class="btn btn-sm" data-action="clear-master-selection">Batal Pilih</button>
                  <button class="btn btn-sm btn-danger" data-action="delete-selected-master">Hapus Terpilih (${selectedCount})</button>
                </div>
              </div>
            `
            : ""
        }
      </div>

      <div class="table-wrap">
        ${
          pageItems.length === 0
            ? `<div class="empty-state"><strong>Master Data kosong atau tidak ditemukan</strong><span>Tambahkan barang secara manual atau impor file Excel/CSV.</span></div>`
            : `
              <table>
                <thead>
                  <tr>
                    ${
                      canSelect
                        ? `<th class="col-check"><input type="checkbox" class="master-checkbox" id="master-select-all" data-select-master-page="1" ${allPageSelected ? "checked" : ""} ${somePageSelected ? 'data-indeterminate="1"' : ""} aria-label="Pilih semua item di halaman ini" title="Pilih semua item di halaman ini" /></th>`
                        : ""
                    }
                    <th class="num" style="width:52px;">No</th>
                    <th>Item Code</th>
                    <th>Description</th>
                    <th>U/M</th>
                    <th>Gudang</th>
                    <th>Location</th>
                    <th>Customer</th>
                    <th class="num">Qty Sistem</th>
                    <th style="text-align:center;">Aksi</th>
                  </tr>
                </thead>
                <tbody>
                  ${pageItems
                    .map(
                      (m, idx) => {
                        const isSelected = canSelect && selectedIds.has(m.id);
                        const customer = normalizeCustomerForItem(m.gudang, m.location, m.customer);
                        return `
                      <tr class="${isSelected ? "row-selected" : ""}">
                        ${
                          canSelect
                            ? `<td class="col-check"><input type="checkbox" class="master-checkbox" data-select-master-id="${esc(m.id)}" ${isSelected ? "checked" : ""} aria-label="Pilih ${esc(m.itemCode)}" /></td>`
                            : ""
                        }
                        <td class="num helper-text">${start + idx + 1}</td>
                        <td class="mono" style="font-weight:700;color:var(--primary);">${esc(m.itemCode)}</td>
                        <td style="font-weight:600;">${esc(m.description)}</td>
                        <td>${esc(m.um || "Pcs")}</td>
                        <td>${esc(m.gudang || "-")}</td>
                        <td>${esc(m.location || "-")}</td>
                        <td>${customer ? `<span style="font-weight:600;color:var(--primary);">${esc(customer)}</span>` : `<span class="helper-text">-</span>`}</td>
                        <td class="num">${formatQty(m.qty)}</td>
                        <td style="text-align:right;white-space:nowrap;">
                          <button class="btn btn-sm" data-action="label-master" data-id="${esc(m.id)}">Label</button>
                          <button class="btn btn-sm" data-action="edit-master" data-id="${esc(m.id)}">Edit</button>
                          ${
                            canSelect
                              ? `<button class="btn btn-sm btn-danger-outline" data-action="delete-master" data-id="${esc(m.id)}">Hapus</button>`
                              : ""
                          }
                        </td>
                      </tr>
                    `;
                      }
                    )
                    .join("")}
                </tbody>
              </table>
            `
        }
      </div>

      <div class="pager">
        <span>Menampilkan ${filtered.length === 0 ? 0 : start + 1}–${Math.min(start + PAGE_SIZE, filtered.length)} dari ${filtered.length} barang${canSelect && selectedCount > 0 ? ` • ${selectedCount} dipilih` : ""}</span>
        <div class="toolbar">
          <button class="btn btn-sm" data-action="master-prev" ${page <= 1 ? "disabled" : ""}>Sebelumnya</button>
          <span class="mono">Hal ${page}/${totalPages}</span>
          <button class="btn btn-sm" data-action="master-next" ${page >= totalPages ? "disabled" : ""}>Berikutnya</button>
        </div>
      </div>
    </div>
  `;
}

export function renderMembersView(state) {
  const admins = state.members.filter((m) => m.role === "ADMIN").length;
  const pics = state.members.filter((m) => m.role === "PIC").length;
  return `
    <div class="kpi-grid" style="grid-template-columns:repeat(auto-fit,minmax(190px,1fr));">
      <div class="kpi-card primary">
        <div class="kpi-label">Total Akun Terdaftar</div>
        <div class="kpi-value">${state.members.length}</div>
        <div class="kpi-sub">Otomatis aktif di Android &amp; Web</div>
      </div>
      <div class="kpi-card success">
        <div class="kpi-label">Akun Admin</div>
        <div class="kpi-value">${admins}</div>
        <div class="kpi-sub">Akses penuh &amp; tutup sesi</div>
      </div>
      <div class="kpi-card warning">
        <div class="kpi-label">Akun PIC</div>
        <div class="kpi-value">${pics}</div>
        <div class="kpi-sub">Hitung fisik di aplikasi Android</div>
      </div>
    </div>

    <div class="card">
      <div class="card-header">
        <div>
          <h3>Daftar Akun Admin &amp; PIC</h3>
          <div class="helper-text">Menambahkan akun otomatis membuat undangan agar langsung bisa login di aplikasi Android.</div>
        </div>
        <button class="btn btn-sm btn-primary" data-action="add-member">+ Tambah Akun</button>
      </div>
      <div class="table-wrap">
        ${
          state.members.length === 0
            ? `<div class="empty-state"><strong>Belum ada anggota tambahan</strong><span>Tambahkan email Google tim PIC atau Co-Admin Anda.</span></div>`
            : `
              <table>
                <thead>
                  <tr>
                    <th>Nama / Label</th>
                    <th>Email Google</th>
                    <th>Role</th>
                    <th>Ditambahkan</th>
                    <th style="text-align:right;">Aksi</th>
                  </tr>
                </thead>
                <tbody>
                  ${state.members
                    .map((m) => {
                      const isOwner = isDefaultAdminEmail(m.email);
                      return `
                        <tr>
                          <td style="font-weight:600;">${esc(m.displayName)}</td>
                          <td class="mono">${esc(m.email)}</td>
                          <td>
                            <span class="badge ${isOwner ? "badge-info" : m.role === "ADMIN" ? "badge-success" : "badge-warning"}">
                              ${isOwner ? "ADMIN UTAMA" : esc(m.role)}
                            </span>
                          </td>
                          <td class="helper-text">${esc(formatDateTime(m.createdAt))}</td>
                          <td style="text-align:right;white-space:nowrap;">
                            ${
                              isOwner
                                ? `<span class="helper-text">Dilindungi</span>`
                                : `
                                  <button class="btn btn-sm" data-action="edit-member" data-id="${esc(m.email)}">Edit</button>
                                  <button class="btn btn-sm btn-danger-outline" data-action="delete-member" data-id="${esc(m.email)}">Hapus</button>
                                `
                            }
                          </td>
                        </tr>
                      `;
                    })
                    .join("")}
                </tbody>
              </table>
            `
        }
      </div>
    </div>
  `;
}

export function renderReportsSyncView(state) {
  const draftCount = state.sessions.filter((s) => s.status === "DRAFT").length;
  const doneCount = state.sessions.filter((s) => s.status === "SELESAI").length;
  const syncLabel = state.isFromCache
    ? "Menunggu Koneksi (Cache Lokal)"
    : state.lastSyncAt
    ? `Tersinkronisasi • ${formatDateTime(state.lastSyncAt)}`
    : "Terhubung Real-Time";

  return `
    <div class="card">
      <div class="card-header">
        <div>
          <h3>Status Sinkronisasi Cloud</h3>
          <div class="helper-text">Workspace: <strong>${esc(state.workspaceTitle)}</strong> • Database: <span class="mono">${esc(state.configMeta.databaseId)}</span></div>
        </div>
        <div class="toolbar">
          <button class="btn btn-sm" data-action="edit-workspace-title">Ubah Nama Workspace</button>
          <button class="btn btn-sm btn-primary" data-action="sync-now">Sinkronkan Ulang</button>
        </div>
      </div>
      <div class="card-body">
        <div class="kpi-grid" style="grid-template-columns:repeat(auto-fit,minmax(170px,1fr));">
          <div class="kpi-card ${state.isFromCache ? "warning" : "success"}">
            <div class="kpi-label">Status Koneksi</div>
            <div style="font-size:15px;font-weight:700;margin-top:4px;">${esc(syncLabel)}</div>
            <div class="kpi-sub">Stream otomatis aktif</div>
          </div>
          <div class="kpi-card primary">
            <div class="kpi-label">Total Sesi Opname</div>
            <div class="kpi-value">${state.sessions.length}</div>
            <div class="kpi-sub">${draftCount} Draft • ${doneCount} Selesai</div>
          </div>
          <div class="kpi-card">
            <div class="kpi-label">Master Barang</div>
            <div class="kpi-value">${state.masterItems.length}</div>
            <div class="kpi-sub">Siap dipakai &amp; dicetak label</div>
          </div>
          <div class="kpi-card">
            <div class="kpi-label">Akun Tim</div>
            <div class="kpi-value">${state.members.length}</div>
            <div class="kpi-sub">${state.members.filter((m) => m.role === "ADMIN").length} Admin • ${state.members.filter((m) => m.role === "PIC").length} PIC</div>
          </div>
          <div class="kpi-card ${state.appCheckEnabled ? "success" : "warning"}">
            <div class="kpi-label">Keamanan Web</div>
            <div style="font-size:15px;font-weight:700;margin-top:4px;">${state.appCheckEnabled ? "App Check Aktif" : "App Check Belum Diisi"}</div>
            <div class="kpi-sub">${state.appCheckEnabled ? "Dilindungi reCAPTCHA v3" : "Isi recaptchaSiteKey di config"} • Auto-logout 15 mnt</div>
          </div>
        </div>
      </div>
    </div>

    <div class="report-grid">
      <div class="card">
        <div class="card-header"><h3>Laporan Excel Sesi Opname</h3></div>
        <div class="card-body" style="display:flex;flex-direction:column;gap:8px;">
          <p class="helper-text" style="margin:0;">Unduh laporan gabungan seluruh sesi (Detail Baris, Rekap Per Item, Barang Temuan) dalam satu file Excel.</p>
          <button class="btn btn-primary" data-action="export-all-sessions" ${state.sessions.length === 0 ? "disabled" : ""}>Ekspor Semua Sesi (.xlsx)</button>
        </div>
      </div>
      <div class="card">
        <div class="card-header"><h3>Master Data &amp; Template</h3></div>
        <div class="card-body" style="display:flex;flex-direction:column;gap:8px;">
          <button class="btn" data-action="export-master" ${state.masterItems.length === 0 ? "disabled" : ""}>Ekspor Master Barang (.xlsx)</button>
          <div class="toolbar">
            <button class="btn btn-sm" style="flex:1;" data-action="download-master-template">Unduh Template</button>
            <button class="btn btn-sm" style="flex:1;" data-action="open-import-master">Impor Master</button>
          </div>
        </div>
      </div>
      <div class="card">
        <div class="card-header"><h3>Label Barcode Code 128</h3></div>
        <div class="card-body" style="display:flex;flex-direction:column;gap:8px;">
          <p class="helper-text" style="margin:0;">Cetak lembaran label barcode Code 128B siap scan untuk seluruh Master Barang (atau sesuai filter di tab Master Data).</p>
          <button class="btn" data-action="print-all-labels" ${state.masterItems.length === 0 ? "disabled" : ""}>Cetak Semua Label (${state.masterItems.length})</button>
        </div>
      </div>
      <div class="card">
        <div class="card-header"><h3>Backup &amp; Restore Workspace</h3></div>
        <div class="card-body" style="display:flex;flex-direction:column;gap:8px;">
          <p class="helper-text" style="margin:0;">Unduh cadangan lengkap atau pulihkan Master Data &amp; Sesi Opname dari file Backup JSON (aman, tidak menghapus data baru).</p>
          <button class="btn" data-action="backup-workspace-json">Unduh Backup Lengkap (.json)</button>
          <button class="btn btn-sm" data-action="open-restore-backup">Restore dari Backup (.json)</button>
        </div>
      </div>
    </div>

    ${(() => {
      const comparisonRows = computePeriodComparison(state.sessions);
      if (comparisonRows.length === 0) return "";
      const avgAcc =
        comparisonRows.filter((r) => r.totalItems > 0).length > 0
          ? comparisonRows
              .filter((r) => r.totalItems > 0)
              .reduce((acc, r) => acc + r.accuracyPercent, 0) /
            comparisonRows.filter((r) => r.totalItems > 0).length
          : 0;
      return `
        <div class="card">
          <div class="card-header">
            <div>
              <h3>Perbandingan Akurasi Antar Periode</h3>
              <div class="helper-text">Rata-rata akurasi sesi terhitung: <strong>${avgAcc.toFixed(1)}%</strong> (${comparisonRows.length} sesi)</div>
            </div>
          </div>
          <div class="table-wrap">
            <table>
              <thead>
                <tr>
                  <th>Tanggal</th>
                  <th>Sesi / Periode</th>
                  <th>Status</th>
                  <th class="num">Item Unik</th>
                  <th class="num">Sesuai / Selisih</th>
                  <th style="min-width:170px;">Akurasi Stok</th>
                  <th class="num">Tren vs Sebelumnya</th>
                </tr>
              </thead>
              <tbody>
                ${comparisonRows
                  .slice(0, 12)
                  .map((r) => {
                    const accPct = Math.round(r.accuracyPercent);
                    const tone = accPct >= 95 ? "is-done" : accPct >= 80 ? "is-mid" : "is-low";
                    const deltaHtml =
                      r.accuracyDeltaPercent === null
                        ? `<span class="helper-text">—</span>`
                        : r.accuracyDeltaPercent > 0.05
                        ? `<span class="badge badge-success">▲ +${r.accuracyDeltaPercent.toFixed(1)}%</span>`
                        : r.accuracyDeltaPercent < -0.05
                        ? `<span class="badge badge-danger">▼ ${r.accuracyDeltaPercent.toFixed(1)}%</span>`
                        : `<span class="badge">0.0%</span>`;
                    return `
                      <tr>
                        <td class="mono">${esc(formatIsoDate(r.sessionDate))}</td>
                        <td>
                          <strong>${esc(r.title)}</strong>
                          ${r.warehouse ? `<div class="helper-text">${esc(r.warehouse)}</div>` : ""}
                        </td>
                        <td><span class="badge ${r.status === "SELESAI" ? "badge-success" : "badge-warning"}">${esc(r.status)}</span></td>
                        <td class="num">${r.totalItems}</td>
                        <td class="num">${r.matchedItems} / ${r.varianceItems}</td>
                        <td>
                          <div style="display:flex;align-items:center;gap:8px;">
                            <div class="progress progress--sm" style="flex:1;"><div class="progress-fill ${tone}" style="width:${accPct}%;"></div></div>
                            <strong class="mono" style="font-size:12px;min-width:44px;text-align:right;">${r.totalItems > 0 ? `${r.accuracyPercent.toFixed(1)}%` : "-"}</strong>
                          </div>
                        </td>
                        <td class="num">${deltaHtml}</td>
                      </tr>
                    `;
                  })
                  .join("")}
              </tbody>
            </table>
          </div>
        </div>
      `;
    })()}

    <div class="card">
      <div class="card-header">
        <h3>Ekspor Excel Per Sesi</h3>
        <span class="helper-text">${state.sessions.length} sesi tersimpan</span>
      </div>
      <div class="table-wrap">
        ${
          state.sessions.length === 0
            ? `<div class="empty-state"><strong>Belum ada sesi opname</strong><span>Buat sesi baru di tab Dashboard &amp; Sesi.</span></div>`
            : `
              <table>
                <thead>
                  <tr>
                    <th>Tanggal</th>
                    <th>Judul Sesi</th>
                    <th>Gudang</th>
                    <th>PIC Counter / Checker</th>
                    <th>Status</th>
                    <th class="num">Ringkasan</th>
                    <th style="text-align:right;">Ekspor</th>
                  </tr>
                </thead>
                <tbody>
                  ${state.sessions
                    .map(
                      (s) => `
                      <tr>
                        <td class="mono">${esc(formatIsoDate(s.sessionDate))}</td>
                        <td style="font-weight:600;">${esc(s.title)}</td>
                        <td>${esc(s.warehouse || "-")}</td>
                        <td>
                          <div>${esc(s.picCounter)}</div>
                          <div class="helper-text">Checker: ${esc(s.picChecker)}</div>
                        </td>
                        <td><span class="badge ${s.status === "DRAFT" ? "badge-info" : "badge-success"}">${esc(s.status)}</span></td>
                        <td class="num">${s.totalItems ?? 0} item <div class="helper-text">${s.matchedItems ?? 0} sesuai • ${s.varianceItems ?? 0} selisih</div></td>
                        <td style="text-align:right;">
                          <button class="btn btn-sm" data-action="export-session-by-id" data-id="${esc(s.id)}">Unduh .xlsx</button>
                        </td>
                      </tr>
                    `
                    )
                    .join("")}
                </tbody>
              </table>
            `
        }
      </div>
    </div>

    <div class="card danger-card">
      <div class="card-header">
        <div>
          <h3 style="color:var(--danger);">Zona Bahaya (Admin)</h3>
          <div class="helper-text">Tindakan penghapusan massal bersifat permanen di server Firestore dan seluruh perangkat Android.</div>
        </div>
      </div>
      <div class="card-body">
        <div class="toolbar">
          <button class="btn btn-danger-outline" data-action="delete-all-sessions" ${state.sessions.length === 0 ? "disabled" : ""}>Hapus Semua Sesi Opname (${state.sessions.length})</button>
          <button class="btn btn-danger-outline" data-action="delete-all-master" ${state.masterItems.length === 0 ? "disabled" : ""}>Hapus Semua Master Barang (${state.masterItems.length})</button>
        </div>
      </div>
    </div>
  `;
}

export function renderAuditArchiveView(state) {
  const subTab = state.auditSubTab || "audit";
  const category = state.auditCategoryFilter || "ALL";
  const filteredLogs = state.auditLogs.filter((l) => {
    if (category !== "ALL" && l.category !== category) return false;
    return matchesWildcardQuery(state.auditSearch || "", l.action, l.target, l.detail, l.actorEmail, l.category);
  });

  const catBadge = (cat) => {
    if (cat === "ARCHIVE") return "badge-warning";
    if (cat === "SESSION") return "badge-info";
    if (cat === "MASTER") return "badge-success";
    if (cat === "MEMBER") return "badge-neutral";
    if (cat === "BACKUP") return "badge-success";
    return "badge-neutral";
  };

  return `
    <div class="card">
      <div class="card-header">
        <div>
          <h3>Keamanan, Audit &amp; Arsip</h3>
          <div class="helper-text">Semua log bersifat immutable (tidak dapat diubah atau dihapus) • Arsip sesi disimpan 30 hari sebelum dibersihkan.</div>
        </div>
        <div class="tabs">
          <button class="tab-btn ${subTab === "audit" ? "active" : ""}" data-audit-tab="audit">Audit Log (${state.auditLogs.length})</button>
          <button class="tab-btn ${subTab === "archive" ? "active" : ""}" data-audit-tab="archive">Arsip Sesi (${state.archivedSessions.length})</button>
        </div>
      </div>
      ${
        subTab === "audit"
          ? `
            <div class="card-body" style="border-bottom:1px solid var(--border);">
              <div class="toolbar">
                <input class="input input-search" type="search" placeholder="Cari aktor, target, atau aktivitas…" value="${esc(state.auditSearch || "")}" data-bind="auditSearch" />
                <select class="select" data-bind="auditCategoryFilter" aria-label="Filter kategori log">
                  <option value="ALL" ${category === "ALL" ? "selected" : ""}>Semua Kategori</option>
                  <option value="SESSION" ${category === "SESSION" ? "selected" : ""}>Sesi Opname</option>
                  <option value="ARCHIVE" ${category === "ARCHIVE" ? "selected" : ""}>Arsip / Sampah</option>
                  <option value="MASTER" ${category === "MASTER" ? "selected" : ""}>Master Data</option>
                  <option value="MEMBER" ${category === "MEMBER" ? "selected" : ""}>Akun Tim</option>
                  <option value="WORKSPACE" ${category === "WORKSPACE" ? "selected" : ""}>Workspace</option>
                  <option value="BACKUP" ${category === "BACKUP" ? "selected" : ""}>Backup</option>
                </select>
              </div>
            </div>
            <div class="table-wrap">
              ${
                filteredLogs.length === 0
                  ? `<div class="empty-state"><strong>Belum ada riwayat aktivitas</strong><span>Aktivitas penting seperti hapus, arsip, impor master, ubah tim, dan backup akan otomatis tercatat di sini.</span></div>`
                  : `
                    <table>
                      <thead>
                        <tr>
                          <th>Waktu</th>
                          <th>Aktor</th>
                          <th>Kategori</th>
                          <th>Aksi</th>
                          <th>Target</th>
                          <th>Detail</th>
                        </tr>
                      </thead>
                      <tbody>
                        ${filteredLogs
                          .map(
                            (l) => `
                            <tr>
                              <td class="mono" style="white-space:nowrap;">${esc(formatDateTime(l.createdAt))}</td>
                              <td>
                                <div style="font-weight:600;">${esc(l.actorEmail || "-")}</div>
                                <div class="helper-text">${l.actorRole === "ADMIN_UTAMA" ? "Admin Utama" : "Co-Admin"}</div>
                              </td>
                              <td><span class="badge ${catBadge(l.category)}">${esc(l.category || "-")}</span></td>
                              <td class="mono" style="font-weight:600;">${esc(l.action || "-")}</td>
                              <td>${esc(l.target || "-")}</td>
                              <td class="helper-text">${esc(l.detail || "-")}</td>
                            </tr>
                          `
                          )
                          .join("")}
                      </tbody>
                    </table>
                  `
              }
            </div>
          `
          : `
            ${(() => {
              const nowMs = Date.now();
              const expiredCount = state.archivedSessions.filter((a) => {
                const expMs = toMillis(a.expiresAt);
                return expMs > 0 && expMs <= nowMs;
              }).length;
              return expiredCount > 0
                ? `
                  <div class="card-body" style="border-bottom:1px solid var(--border);display:flex;justify-content:space-between;align-items:center;gap:8px;flex-wrap:wrap;">
                    <span class="helper-text">Ditemukan <strong>${expiredCount}</strong> arsip yang sudah melewati masa simpan 30 hari.</span>
                    <button class="btn btn-sm btn-danger-outline" data-action="cleanup-expired-archives">Bersihkan Kedaluwarsa (${expiredCount})</button>
                  </div>
                `
                : "";
            })()}
            <div class="table-wrap">
              ${
                state.archivedSessions.length === 0
                  ? `<div class="empty-state"><strong>Arsip sesi kosong</strong><span>Sesi yang diarsipkan akan tersimpan aman di sini dan dapat dipulihkan kembali.</span></div>`
                  : `
                    <table>
                      <thead>
                        <tr>
                          <th>Judul Sesi</th>
                          <th>Tanggal</th>
                          <th>Gudang</th>
                          <th>Counter / Checker</th>
                          <th class="num">Baris</th>
                          <th>Diarsipkan Oleh</th>
                          <th>Masa Simpan</th>
                          <th style="text-align:center;">Aksi</th>
                        </tr>
                      </thead>
                      <tbody>
                        ${state.archivedSessions
                          .map(
                            (a) => {
                              const expMs = toMillis(a.expiresAt);
                              const diffDays = expMs > 0 ? Math.ceil((expMs - Date.now()) / DAY_MS) : null;
                              const expBadge =
                                diffDays === null
                                  ? ""
                                  : diffDays <= 0
                                  ? `<span class="badge badge-danger" style="margin-top:3px;">Kedaluwarsa</span>`
                                  : diffDays <= 5
                                  ? `<span class="badge badge-warning" style="margin-top:3px;">Sisa ${diffDays} hari</span>`
                                  : `<span class="badge badge-neutral" style="margin-top:3px;">Sisa ${diffDays} hari</span>`;
                              return `
                            <tr>
                              <td>
                                <div style="font-weight:700;">${esc(a.title)}</div>
                                <div class="helper-text">Status awal: ${esc(a.status)} • Pembuat: ${esc(a.createdByEmail || "-")}</div>
                              </td>
                              <td class="mono">${esc(formatIsoDate(a.sessionDate))}</td>
                              <td>${esc(a.warehouse || "-")}</td>
                              <td>
                                <div>${esc(a.picCounter || "-")}</div>
                                <div class="helper-text">Checker: ${esc(a.picChecker || "-")}</div>
                              </td>
                              <td class="num mono">${a.entryCount ?? 0}</td>
                              <td>
                                <div>${esc(a.archivedByEmail || "-")}</div>
                                <div class="helper-text">${esc(formatDateTime(a.archivedAt))}</div>
                              </td>
                              <td>
                                <div class="helper-text">s/d ${esc(formatDateTime(a.expiresAt))}</div>
                                ${expBadge}
                              </td>
                              <td style="text-align:center;white-space:nowrap;">
                                <button class="btn btn-sm btn-primary" data-action="restore-archived-session" data-id="${esc(a.id)}">Pulihkan</button>
                                <button class="btn btn-sm btn-danger-outline" data-action="delete-archived-session" data-id="${esc(a.id)}">Hapus Permanen</button>
                              </td>
                            </tr>
                          `;
                            }
                          )
                          .join("")}
                      </tbody>
                    </table>
                  `
              }
            </div>
          `
      }
    </div>
  `;
}

export function sortEntriesLatestFirst(entries) {
  return [...entries].sort((a, b) => (toMillis(b.updatedAt) || toMillis(b.countedAt)) - (toMillis(a.updatedAt) || toMillis(a.countedAt)));
}
