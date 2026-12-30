/**
 * Application controller for StokOpname Web Admin.
 * Manages state, real-time Firestore subscriptions, user events, modals, and live toasts.
 */
import { DEFAULT_FIREBASE_META } from "../firebase-config.js";
import {
  buildLabelCardHtml,
  downloadBarcodeSvg,
  openPrintLabelsWindow
} from "./barcode.js?v=2.2.8";
import {
  downloadWorkspaceBackupJson,
  exportAllSessionsExcel,
  exportMasterDataExcel,
  exportMasterTemplateExcel,
  exportSessionExcel,
  parseMasterFile
} from "./excel.js?v=2.2.8";
import {
  addMasterEntry,
  addUnlistedEntry,
  archiveSessionWithEntries,
  cleanupExpiredArchives,
  clearWebConfig,
  createOpnameSession,
  deleteAllMasterItems,
  deleteAllSessions,
  deleteMasterItem,
  deleteOpnameEntry,
  deleteSessionWithEntries,
  fetchEntriesForSession,
  finishSession,
  getStoredWebConfig,
  importMasterItemsBatch,
  initFirebase,
  permanentlyDeleteArchivedSession,
  recordAuditLog,
  removeWorkspaceMember,
  reopenSession,
  resolveAdminWorkspace,
  resolveFirebaseConfig,
  restoreArchivedSession,
  restoreWorkspaceBackup,
  saveMasterItem,
  saveWebConfig,
  saveWorkspaceMember,
  signInWithGoogle,
  signOutUser,
  subscribeArchivedSessions,
  subscribeAuditLogs,
  subscribeAuth,
  subscribeMasterItems,
  subscribeMembers,
  subscribeSessionEntries,
  subscribeSessions,
  updateOpnameEntry,
  updateOpnameSession,
  updateWorkspaceTitle
} from "./firebase-service.js?v=2.2.8";
import {
  closeModal,
  getModalRoot,
  openConfirmModal,
  openModal,
  openTypedConfirmModal,
  setModalCloseHook,
  toast
} from "./modals.js?v=2.2.8";
import { openBeritaAcaraPrintWindow } from "./report-print.js?v=2.2.8";
import {
  getSortedFilteredMasterItems,
  renderAppShell,
  renderAuditArchiveView,
  renderAuthScreen,
  renderDashboardView,
  renderDeniedScreen,
  renderMasterView,
  renderMembersView,
  renderReportsSyncView
} from "./ui-views.js?v=2.2.8";
import {
  clampQty,
  debounce,
  esc,
  formatQty,
  isDpilMfg,
  masterItemKey,
  matchesWildcardQuery,
  normalizeCustomerForItem,
  parseAndValidateBackupJson,
  parseInputQty,
  runWithConcurrency,
  summarizeByItem,
  todayIsoDate
} from "./utils.js?v=2.2.8";

const appRoot = document.getElementById("app");
const modalRoot = getModalRoot();

const state = {
  booting: true,
  needsConfig: false,
  configMeta: { ...DEFAULT_FIREBASE_META },
  authError: "",
  user: null,
  accessDenied: null,
  workspaceId: null,
  workspaceTitle: "Gudang Utama",
  isDefaultAdmin: false,

  activeTab: "dashboard",
  sidebarCollapsed: (() => {
    try {
      return localStorage.getItem("stokopname_sidebar_collapsed") === "1";
    } catch {
      return false;
    }
  })(),
  isFromCache: false,
  lastSyncAt: null,

  masterItems: [],
  sessions: [],
  members: [],
  auditLogs: [],
  archivedSessions: [],

  selectedSessionId: null,
  activeEntries: [],
  entriesLoading: false,
  flashEntryIds: new Set(),

  sessionSearch: "",
  sessionDateFrom: "",
  sessionDateTo: "",
  sessionSort: "created_desc",
  sessionStatusFilter: "ALL",
  sessionFetchLimit: 50,
  entryViewMode: "lines",
  entrySearch: "",
  entryGudang: "",
  entryLocation: "",
  entryCustomer: "",
  entryStatusFilter: "ALL",
  entryLinesLimit: 100,
  entrySummaryLimit: 100,
  entryUncountedLimit: 100,

  masterSearch: "",
  masterGudang: "",
  masterLocation: "",
  masterCustomer: "",
  masterSort: "code_asc",
  masterPage: 1,
  selectedMasterIds: new Set(),

  auditSubTab: "audit",
  auditSearch: "",
  auditCategoryFilter: "ALL"
};

let unsubs = [];
let sessionsUnsub = null;
let entriesUnsub = null;
let initialEntriesLoaded = false;
let autoCleanupDone = false;
let activeCameraStream = null;
let activeScanLoop = false;

const scheduleSearchRender = debounce(() => render(), 180);

function stopCameraScanner() {
  activeScanLoop = false;
  if (activeCameraStream) {
    activeCameraStream.getTracks().forEach((t) => {
      try { t.stop(); } catch { /* noop */ }
    });
    activeCameraStream = null;
  }
}

setModalCloseHook(stopCameraScanner);

const IDLE_TIMEOUT_MS = 15 * 60 * 1000;
const IDLE_WARNING_MS = 14 * 60 * 1000;
const IDLE_EVENTS = ["mousemove", "mousedown", "keydown", "touchstart", "scroll", "click"];

let idleWarningTimer = null;
let idleLogoutTimer = null;
let idleLastActivityAt = 0;
let idleMonitorActive = false;

function clearIdleTimers() {
  if (idleWarningTimer) {
    clearTimeout(idleWarningTimer);
    idleWarningTimer = null;
  }
  if (idleLogoutTimer) {
    clearTimeout(idleLogoutTimer);
    idleLogoutTimer = null;
  }
}

async function performIdleLogout() {
  stopIdleMonitor();
  cleanupSubscriptions();
  closeModal();
  state.authError = "Sesi berakhir otomatis karena tidak ada aktivitas selama 15 menit. Silakan masuk kembali.";
  state.accessDenied = null;
  state.workspaceId = null;
  state.selectedSessionId = null;
  state.activeEntries = [];
  state.auditLogs = [];
  state.archivedSessions = [];
  try {
    await signOutUser();
  } catch {
    state.user = null;
  }
  render();
}

function scheduleIdleTimers() {
  clearIdleTimers();
  if (!idleMonitorActive || !state.user) return;
  idleWarningTimer = setTimeout(() => {
    if (idleMonitorActive && state.user) {
      toast("Tidak ada aktivitas. Sesi akan otomatis keluar dalam 1 menit.", "warning");
    }
  }, IDLE_WARNING_MS);
  idleLogoutTimer = setTimeout(() => {
    void performIdleLogout();
  }, IDLE_TIMEOUT_MS);
}

function onUserActivity() {
  if (!idleMonitorActive || !state.user) return;
  const now = Date.now();
  if (now - idleLastActivityAt < 5000) return;
  idleLastActivityAt = now;
  scheduleIdleTimers();
}

function startIdleMonitor() {
  if (idleMonitorActive) {
    idleLastActivityAt = Date.now();
    scheduleIdleTimers();
    return;
  }
  idleMonitorActive = true;
  idleLastActivityAt = Date.now();
  IDLE_EVENTS.forEach((evt) => {
    window.addEventListener(evt, onUserActivity, { passive: true });
  });
  scheduleIdleTimers();
}

function stopIdleMonitor() {
  idleMonitorActive = false;
  clearIdleTimers();
  IDLE_EVENTS.forEach((evt) => {
    window.removeEventListener(evt, onUserActivity);
  });
}

function cleanupSubscriptions() {
  unsubs.forEach((fn) => {
    try { fn(); } catch { /* noop */ }
  });
  unsubs = [];
  if (sessionsUnsub) {
    try { sessionsUnsub(); } catch { /* noop */ }
    sessionsUnsub = null;
  }
  if (entriesUnsub) {
    try { entriesUnsub(); } catch { /* noop */ }
    entriesUnsub = null;
  }
}

function logAudit(payload) {
  return recordAuditLog(state.workspaceId, state.user, state.isDefaultAdmin, payload);
}

function getCustomerSuggestions() {
  return uniqueSortedValues([
    ...state.masterItems.map((m) => normalizeCustomerForItem(m.gudang, m.location, m.customer)),
    ...state.activeEntries.map((e) => normalizeCustomerForItem(e.gudang, e.location, e.customer))
  ]);
}

function buildCustomerDatalistHtml(id = "customer-list") {
  const options = getCustomerSuggestions();
  if (options.length === 0) return "";
  return `<datalist id="${esc(id)}">${options.map((c) => `<option value="${esc(c)}"></option>`).join("")}</datalist>`;
}

function attachSessionStream() {
  if (sessionsUnsub) {
    try { sessionsUnsub(); } catch { /* noop */ }
    sessionsUnsub = null;
  }
  if (!state.workspaceId) return;
  sessionsUnsub = subscribeSessions(
    state.workspaceId,
    (items, fromCache) => {
      state.sessions = items;
      state.isFromCache = fromCache;
      state.lastSyncAt = new Date();

      // Keep selected session valid; auto-select newest DRAFT or first session
      if (!state.selectedSessionId || !items.some((s) => s.id === state.selectedSessionId)) {
        const preferred = items.find((s) => s.status === "DRAFT") || items[0] || null;
        state.selectedSessionId = preferred ? preferred.id : null;
        attachEntryListener(state.selectedSessionId);
      }
      render();
    },
    (err) => toast(`Error Sesi Opname: ${err.message}`, "error"),
    state.sessionFetchLimit
  );
}

function openSessionArchiveOrDeleteModal(session) {
  openModal({
    title: "Arsipkan atau Hapus Sesi?",
    bodyHtml: `
      <p style="margin:0;color:var(--text-muted);">
        Pilih tindakan untuk sesi <strong>${esc(session.title)}</strong>:
      </p>
      <div class="hint-box">
        <strong>Arsipkan (Direkomendasikan):</strong> Memindahkan sesi beserta seluruh baris hitungannya ke tab <strong>Audit &amp; Arsip</strong> selama 30 hari dan dapat dipulihkan kapan saja.
      </div>
      <div class="error-box">
        <strong>Hapus Permanen:</strong> Menghapus sesi dan semua barisnya langsung tanpa bisa dipulihkan.
      </div>
    `,
    footerHtml: `
      <button class="btn" data-modal-close>Batal</button>
      <button class="btn btn-danger-outline" id="btn-session-perm-delete">Hapus Permanen</button>
      <button class="btn btn-primary" id="btn-session-archive">Arsipkan (Aman 30 Hari)</button>
    `
  });
  document.getElementById("btn-session-archive")?.addEventListener("click", async () => {
    const btn = document.getElementById("btn-session-archive");
    const permBtn = document.getElementById("btn-session-perm-delete");
    if (btn) btn.disabled = true;
    if (permBtn) permBtn.disabled = true;
    try {
      const res = await archiveSessionWithEntries(state.workspaceId, session, state.user);
      await logAudit({
        action: "SESSION_ARCHIVE",
        category: "ARCHIVE",
        target: session.title,
        detail: `Diarsipkan ke sampah 30 hari (${res.entryCount} baris).`
      });
      closeModal();
      toast(`Sesi "${session.title}" dipindahkan ke Arsip (30 hari).`, "success");
    } catch (err) {
      toast(err.message || "Gagal mengarsipkan sesi.", "error");
      if (btn) btn.disabled = false;
      if (permBtn) permBtn.disabled = false;
    }
  });
  document.getElementById("btn-session-perm-delete")?.addEventListener("click", async () => {
    closeModal();
    openTypedConfirmModal({
      title: "Hapus Permanen Sesi Opname?",
      message: `Sesi "${session.title}" akan dihapus PERMANEN tanpa masuk Arsip dan tidak dapat dipulihkan.`,
      phrase: "HAPUS",
      confirmLabel: "Hapus Permanen",
      onConfirm: async () => {
        await deleteSessionWithEntries(state.workspaceId, session.id);
        await logAudit({
          action: "SESSION_DELETE_PERMANENT",
          category: "SESSION",
          target: session.title,
          detail: "Sesi dihapus permanen tanpa arsip."
        });
        toast(`Sesi "${session.title}" dihapus permanen.`, "success");
      }
    });
  });
}

function render() {
  const activeEl = document.activeElement;
  const focusBind = activeEl?.dataset?.bind || null;
  const selStart = typeof activeEl?.selectionStart === "number" ? activeEl.selectionStart : null;

  if (state.booting) {
    appRoot.innerHTML = `
      <div class="boot-screen">
        <div class="spinner"></div>
        <p>Menyiapkan koneksi real-time ke StokOpname…</p>
      </div>
    `;
    return;
  }

  if (state.needsConfig || !state.user) {
    appRoot.innerHTML = renderAuthScreen({
      configMeta: state.configMeta,
      errorMsg: state.authError,
      loadingConfig: false,
      needsConfig: state.needsConfig
    });
    return;
  }

  if (state.accessDenied) {
    appRoot.innerHTML = renderDeniedScreen(state.user, state.accessDenied);
    return;
  }

  const bodyHtml =
    state.activeTab === "master"
      ? renderMasterView(state)
      : state.activeTab === "reports"
      ? renderReportsSyncView(state)
      : state.activeTab === "members"
      ? renderMembersView(state)
      : state.activeTab === "audit"
      ? renderAuditArchiveView(state)
      : renderDashboardView(state);

  appRoot.innerHTML = renderAppShell(state, bodyHtml);

  // Sync indeterminate state for master select-all checkbox
  const selectAllEl = document.getElementById("master-select-all");
  if (selectAllEl) {
    selectAllEl.indeterminate = selectAllEl.dataset.indeterminate === "1";
  }

  // Restore focus on search input during live background re-renders
  if (focusBind) {
    const next = appRoot.querySelector(`[data-bind="${focusBind}"]`);
    if (next) {
      next.focus();
      if (selStart !== null && typeof next.setSelectionRange === "function") {
        next.setSelectionRange(selStart, selStart);
      }
    }
  }
}

function attachEntryListener(sessionId) {
  if (entriesUnsub) {
    entriesUnsub();
    entriesUnsub = null;
  }
  state.activeEntries = [];
  state.flashEntryIds = new Set();
  initialEntriesLoaded = false;

  if (!sessionId || !state.workspaceId) {
    state.entriesLoading = false;
    return;
  }
  state.entriesLoading = true;
  entriesUnsub = subscribeSessionEntries(
    state.workspaceId,
    sessionId,
    (items, changedIds, fromCache) => {
      state.activeEntries = items;
      state.entriesLoading = false;
      state.isFromCache = fromCache;
      state.lastSyncAt = new Date();
      if (initialEntriesLoaded && changedIds.size > 0) {
        state.flashEntryIds = new Set(changedIds);
        toast(`Update live: ${changedIds.size} baris stok diperbarui dari perangkat.`, "success");
        setTimeout(() => {
          state.flashEntryIds = new Set();
          render();
        }, 2500);
      }
      initialEntriesLoaded = true;
      render();
    },
    (err) => {
      state.entriesLoading = false;
      toast(`Gagal memantau sesi: ${err.message}`, "error");
      render();
    }
  );
}

function startWorkspaceStreams() {
  cleanupSubscriptions();
  if (!state.workspaceId) return;

  unsubs.push(
    subscribeMasterItems(
      state.workspaceId,
      (items, fromCache) => {
        state.masterItems = items;
        const validIds = new Set(items.map((m) => m.id));
        state.selectedMasterIds = new Set([...state.selectedMasterIds].filter((id) => validIds.has(id)));
        state.isFromCache = fromCache;
        state.lastSyncAt = new Date();
        render();
      },
      (err) => toast(`Error Master Data: ${err.message}`, "error")
    )
  );

  attachSessionStream();

  unsubs.push(
    subscribeMembers(
      state.workspaceId,
      (items) => {
        state.members = items;
        render();
      },
      (err) => toast(`Error Akun Tim: ${err.message}`, "error")
    )
  );

  unsubs.push(
    subscribeAuditLogs(
      state.workspaceId,
      (items) => {
        state.auditLogs = items;
        if (state.activeTab === "audit") render();
      },
      (err) => console.warn("Audit log subscription error:", err?.message || err)
    )
  );

  unsubs.push(
    subscribeArchivedSessions(
      state.workspaceId,
      (items) => {
        state.archivedSessions = items;
        render();
        // Run safe auto-cleanup of expired (>30 day) archives once per session
        if (!autoCleanupDone && items.length > 0 && state.workspaceId) {
          autoCleanupDone = true;
          cleanupExpiredArchives(state.workspaceId, items)
            .then((res) => {
              if (res.deletedCount > 0) {
                logAudit({
                  action: "ARCHIVE_AUTO_CLEANUP",
                  category: "ARCHIVE",
                  target: `${res.deletedCount} arsip kedaluwarsa`,
                  detail: `Otomatis membersihkan arsip >30 hari: ${res.deletedTitles.slice(0, 5).join(", ")}.`
                });
                toast(`${res.deletedCount} arsip kedaluwarsa (>30 hari) otomatis dibersihkan.`, "info");
              }
            })
            .catch((err) => console.warn("Auto-cleanup arsip dilewati:", err?.message || err));
        }
      },
      (err) => console.warn("Archive subscription error:", err?.message || err)
    )
  );
}

// --- Modals ---

function openConfigModal() {
  const existing = getStoredWebConfig() || {};
  openModal({
    title: "Konfigurasi Firebase Web",
    bodyHtml: `
      <div class="hint-box">
        Tempel <code>apiKey</code> &amp; <code>appId</code> dari <strong>Firebase Console → Project Settings → Your apps → Web app</strong>.
        Atau tempel seluruh objek JSON <code>firebaseConfig</code>.
      </div>
      <div class="field">
        <label>Tempel JSON Config (Opsional)</label>
        <textarea class="textarea mono" id="cfg-json" placeholder='{"apiKey":"...","authDomain":"...","projectId":"gen-lang-client-0930168401","appId":"..."}'></textarea>
      </div>
      <div class="field-row">
        <div class="field">
          <label>Project ID</label>
          <input class="input mono" id="cfg-project" value="${esc(existing.projectId || DEFAULT_FIREBASE_META.projectId)}" />
        </div>
        <div class="field">
          <label>Auth Domain</label>
          <input class="input mono" id="cfg-auth" value="${esc(existing.authDomain || DEFAULT_FIREBASE_META.authDomain)}" />
        </div>
      </div>
      <div class="field">
        <label>Database ID (Named Firestore)</label>
        <input class="input mono" id="cfg-db" value="${esc(existing.databaseId || DEFAULT_FIREBASE_META.databaseId)}" />
      </div>
      <div class="field-row">
        <div class="field">
          <label>API Key (Web App)</label>
          <input class="input mono" id="cfg-apikey" value="${esc(existing.apiKey || "")}" />
        </div>
        <div class="field">
          <label>App ID (Web App)</label>
          <input class="input mono" id="cfg-appid" value="${esc(existing.appId || "")}" />
        </div>
      </div>
      <div class="field-row">
        <div class="field">
          <label>Messaging Sender ID</label>
          <input class="input mono" id="cfg-sender" value="${esc(existing.messagingSenderId || DEFAULT_FIREBASE_META.messagingSenderId)}" />
        </div>
        <div class="field">
          <label>App Check reCAPTCHA Site Key (Opsional)</label>
          <input class="input mono" id="cfg-recaptcha" value="${esc(existing.recaptchaSiteKey || DEFAULT_FIREBASE_META.recaptchaSiteKey || "")}" placeholder="6Lc…" />
        </div>
      </div>
    `,
    footerHtml: `
      <button class="btn btn-danger-outline" id="cfg-reset">Reset</button>
      <button class="btn" data-modal-close>Batal</button>
      <button class="btn btn-primary" id="cfg-save">Simpan &amp; Muat Ulang</button>
    `
  });

  document.getElementById("cfg-json")?.addEventListener("input", (e) => {
    const raw = e.target.value.trim();
    if (!raw) return;
    let parsed = null;
    try {
      parsed = JSON.parse(raw);
    } catch {
      parsed = {};
      for (const key of ["apiKey", "appId", "projectId", "authDomain", "messagingSenderId", "databaseId", "recaptchaSiteKey"]) {
        const re = new RegExp(`["']?${key}["']?\\s*:\\s*["']([^"']+)["']`);
        const m = raw.match(re);
        if (m) parsed[key] = m[1].trim();
      }
    }
    if (parsed.apiKey) document.getElementById("cfg-apikey").value = parsed.apiKey;
    if (parsed.appId) document.getElementById("cfg-appid").value = parsed.appId;
    if (parsed.projectId) document.getElementById("cfg-project").value = parsed.projectId;
    if (parsed.authDomain) document.getElementById("cfg-auth").value = parsed.authDomain;
    if (parsed.messagingSenderId) document.getElementById("cfg-sender").value = parsed.messagingSenderId;
    if (parsed.databaseId) document.getElementById("cfg-db").value = parsed.databaseId;
    if (parsed.recaptchaSiteKey) document.getElementById("cfg-recaptcha").value = parsed.recaptchaSiteKey;
  });

  document.getElementById("cfg-reset")?.addEventListener("click", () => {
    clearWebConfig();
    window.location.reload();
  });

  document.getElementById("cfg-save")?.addEventListener("click", () => {
    const apiKey = document.getElementById("cfg-apikey").value.trim();
    const appId = document.getElementById("cfg-appid").value.trim();
    const projectId = document.getElementById("cfg-project").value.trim();
    if (!apiKey || !appId || !projectId) {
      toast("API Key, App ID, dan Project ID wajib diisi.", "error");
      return;
    }
    saveWebConfig({
      apiKey,
      appId,
      projectId,
      authDomain: document.getElementById("cfg-auth").value.trim(),
      databaseId: document.getElementById("cfg-db").value.trim(),
      messagingSenderId: document.getElementById("cfg-sender").value.trim(),
      recaptchaSiteKey: document.getElementById("cfg-recaptcha").value.trim()
    });
    window.location.reload();
  });
}

function getFilteredMasterItems() {
  return getSortedFilteredMasterItems(state);
}

function getActiveSession() {
  return state.sessions.find((s) => s.id === state.selectedSessionId) || null;
}

function canEditSession(session) {
  if (!session || session.status !== "DRAFT") return false;
  return (
    String(session.createdByEmail || "").trim().toLowerCase() ===
    String(state.user?.email || "").trim().toLowerCase()
  );
}

function uniqueSortedValues(values) {
  const seen = new Map();
  values.forEach((v) => {
    const clean = String(v || "").trim();
    if (!clean) return;
    const key = clean.toLowerCase();
    if (!seen.has(key)) seen.set(key, clean);
  });
  return Array.from(seen.values()).sort((a, b) => a.localeCompare(b, "id"));
}

function openSessionFormModal(existing = null) {
  const defaultPic = state.user?.displayName || state.user?.email || "Admin";
  const warehouseOptions = uniqueSortedValues(state.masterItems.map((m) => m.gudang));

  openModal({
    title: existing ? "Edit Info Sesi Opname" : "Buat Sesi Opname Baru",
    bodyHtml: `
      <div class="field-row">
        <div class="field">
          <label>Tanggal Sesi *</label>
          <input class="input mono" id="s-date" type="date" value="${esc(existing?.sessionDate || todayIsoDate())}" />
        </div>
        <div class="field">
          <label>Gudang (Warehouse)</label>
          <input class="input" id="s-warehouse" list="warehouse-list" maxlength="80" value="${esc(existing?.warehouse || "")}" placeholder="Contoh: Gudang Utama" />
          <datalist id="warehouse-list">
            ${warehouseOptions.map((g) => `<option value="${esc(g)}"></option>`).join("")}
          </datalist>
        </div>
      </div>
      <div class="field">
        <label>Judul Sesi Opname *</label>
        <input class="input" id="s-title" maxlength="100" value="${esc(existing?.title || "")}" placeholder="Contoh: Opname Bulanan Rak A" />
      </div>
      <div class="field-row">
        <div class="field">
          <label>PIC Counter (Penghitung) *</label>
          <input class="input" id="s-counter" maxlength="80" value="${esc(existing?.picCounter || defaultPic)}" />
        </div>
        <div class="field">
          <label>PIC Checker (Pemeriksa) *</label>
          <input class="input" id="s-checker" maxlength="80" value="${esc(existing?.picChecker || defaultPic)}" />
        </div>
      </div>
      <div class="field">
        <label>Catatan (Opsional)</label>
        <textarea class="textarea" id="s-notes" maxlength="400" placeholder="Area rak, shift, atau instruksi khusus…">${esc(existing?.notes || "")}</textarea>
      </div>
    `,
    footerHtml: `
      <button class="btn" data-modal-close>Batal</button>
      <button class="btn btn-primary" id="s-save">${existing ? "Simpan Perubahan" : "Buat Sesi"}</button>
    `
  });

  document.getElementById("s-title")?.focus();
  document.getElementById("s-save")?.addEventListener("click", async () => {
    const btn = document.getElementById("s-save");
    btn.disabled = true;
    try {
      const draft = {
        sessionDate: document.getElementById("s-date").value,
        warehouse: document.getElementById("s-warehouse").value,
        title: document.getElementById("s-title").value,
        picCounter: document.getElementById("s-counter").value,
        picChecker: document.getElementById("s-checker").value,
        notes: document.getElementById("s-notes").value
      };
      if (existing) {
        await updateOpnameSession(state.workspaceId, existing.id, draft);
        logAudit({
          action: "SESSION_UPDATE",
          category: "SESSION",
          target: draft.title,
          detail: `Metadata sesi diperbarui (${draft.sessionDate}).`
        });
        closeModal();
        toast("Info sesi opname diperbarui.", "success");
      } else {
        const newId = await createOpnameSession(state.workspaceId, state.user, draft);
        logAudit({
          action: "SESSION_CREATE",
          category: "SESSION",
          target: draft.title,
          detail: `Sesi baru dibuat (${draft.sessionDate}, Gudang: ${draft.warehouse || "-"}).`
        });
        state.activeTab = "dashboard";
        state.selectedSessionId = newId;
        state.entryGudang = "";
        state.entryLocation = "";
        state.entrySearch = "";
        state.entryStatusFilter = "ALL";
        attachEntryListener(newId);
        closeModal();
        toast("Sesi opname baru berhasil dibuat (DRAFT).", "success");
        render();
      }
    } catch (err) {
      toast(err.message || "Gagal menyimpan sesi.", "error");
      btn.disabled = false;
    }
  });
}

function getItemEntryStats(masterItemId) {
  const matching = state.activeEntries.filter((e) => e.masterItemId === masterItemId);
  if (matching.length === 0) return { lineCount: 0, latestQty: 0, totalQty: 0 };
  const totalQty = clampQty(matching.reduce((acc, x) => acc + Number(x.actualQty || 0), 0));
  return {
    lineCount: matching.length,
    latestQty: clampQty(matching[0].actualQty),
    totalQty
  };
}

function openCountInputModal({
  title,
  itemCode,
  description,
  um,
  location,
  gudang,
  systemQty,
  initialActual = "",
  initialNote = "",
  initialCustomer = "",
  currentStockQty = 0,
  previousLineCount = 0,
  totalInputtedQty = 0,
  isNewLine = true,
  isUnlisted = false,
  confirmLabel = "Simpan Baris",
  onConfirm
}) {
  const showCustomerField = isDpilMfg(gudang, location);
  const metaParts = [gudang ? `Gdg: ${gudang}` : "", location ? `Loc: ${location}` : "", `U/M: ${um || "Pcs"}`].filter(Boolean);
  openModal({
    title: title || (isNewLine ? "Input Hitungan Fisik (Baris Baru)" : "Edit Baris Hitungan"),
    bodyHtml: `
      <div class="auth-meta">
        <div class="mono" style="font-weight:700;color:${isUnlisted ? "var(--warning)" : "var(--primary)"};">
          ${esc(itemCode)} ${isUnlisted ? `<span class="badge badge-warning" style="margin-left:4px;">TEMUAN</span>` : ""}
        </div>
        <div style="font-weight:700;font-size:14px;">${esc(description)}</div>
        <div class="helper-text">${esc(metaParts.join(" • "))}</div>
        ${!isUnlisted ? `<div style="margin-top:4px;">Qty Sistem: <strong class="mono">${formatQty(systemQty)} ${esc(um || "Pcs")}</strong></div>` : ""}
      </div>
      ${
        previousLineCount > 0 && isNewLine
          ? `
            <div class="current-stock-banner warn">
              <strong>Sudah ada ${previousLineCount} baris sebelumnya untuk item ini</strong>
              <span>Stok terakhir diinput: <strong class="mono">${formatQty(currentStockQty)}</strong> • Total akumulasi: <strong class="mono">${formatQty(totalInputtedQty)} ${esc(um || "Pcs")}</strong></span>
              <span style="font-size:11px;">Menyimpan akan menambahkan baris hitungan baru.</span>
            </div>
          `
          : ""
      }
      <div class="field">
        <label>Qty Aktual (boleh desimal, titik atau koma) *</label>
        <input class="input mono" id="ci-qty" inputmode="decimal" style="font-size:18px;font-weight:700;" value="${esc(initialActual)}" placeholder="0" />
      </div>
      <div class="chip-row">
        ${!isUnlisted ? `<button type="button" class="chip-btn" data-chip-set="${esc(formatQty(systemQty))}">= Sistem (${formatQty(systemQty)})</button>` : ""}
        <button type="button" class="chip-btn" data-chip-add="0.5">+0.5</button>
        <button type="button" class="chip-btn" data-chip-add="1">+1</button>
        <button type="button" class="chip-btn" data-chip-add="5">+5</button>
        <button type="button" class="chip-btn" data-chip-add="10">+10</button>
      </div>
      ${
        showCustomerField
          ? `
            <div class="field">
              <label>Nama Customer (Khusus DPIL + MFG)</label>
              <input class="input" id="ci-customer" list="customer-list" maxlength="120" value="${esc(initialCustomer)}" placeholder="Contoh: PT Contoh Customer" />
              ${buildCustomerDatalistHtml("customer-list")}
            </div>
          `
          : ""
      }
      <div class="field">
        <label>Catatan (Opsional)</label>
        <input class="input" id="ci-note" maxlength="240" value="${esc(initialNote)}" placeholder="Contoh: Dus sobek, rak atas, hasil timbang…" />
      </div>
    `,
    footerHtml: `
      <button class="btn" data-modal-close>Batal</button>
      <button class="btn btn-primary" id="ci-save">${esc(confirmLabel)}</button>
    `
  });

  const qtyEl = document.getElementById("ci-qty");
  qtyEl?.focus();
  qtyEl?.select();

  modalRoot.querySelectorAll("[data-chip-set]").forEach((btn) => {
    btn.addEventListener("click", () => {
      qtyEl.value = btn.dataset.chipSet;
      qtyEl.focus();
    });
  });

  modalRoot.querySelectorAll("[data-chip-add]").forEach((btn) => {
    btn.addEventListener("click", () => {
      const curr = parseInputQty(qtyEl.value) ?? 0;
      const add = Number(btn.dataset.chipAdd || 0);
      qtyEl.value = formatQty(clampQty(curr + add));
      qtyEl.focus();
    });
  });

  const submit = async () => {
    const qtyVal = parseInputQty(qtyEl.value);
    if (qtyVal === null) {
      toast("Masukkan angka Qty Aktual yang valid (≥ 0).", "error");
      qtyEl.focus();
      return;
    }
    const saveBtn = document.getElementById("ci-save");
    saveBtn.disabled = true;
    try {
      const custVal = showCustomerField
        ? normalizeCustomerForItem(gudang, location, document.getElementById("ci-customer")?.value || "")
        : "";
      await onConfirm(qtyVal, document.getElementById("ci-note").value, custVal);
      closeModal();
    } catch (err) {
      toast(err.message || "Gagal menyimpan hitungan.", "error");
      saveBtn.disabled = false;
    }
  };

  document.getElementById("ci-save")?.addEventListener("click", submit);
  qtyEl?.addEventListener("keydown", (ev) => {
    if (ev.key === "Enter") {
      ev.preventDefault();
      submit();
    }
  });
}

function openCountInputForMaster(masterItem) {
  const session = getActiveSession();
  if (!canEditSession(session)) {
    toast("Sesi ini tidak dapat diedit oleh akun Anda.", "warning");
    return;
  }
  const stats = getItemEntryStats(masterItem.id);
  openCountInputModal({
    itemCode: masterItem.itemCode,
    description: masterItem.description,
    um: masterItem.um || "Pcs",
    location: masterItem.location || "",
    gudang: masterItem.gudang || "",
    systemQty: masterItem.qty,
    initialActual: "",
    initialNote: "",
    initialCustomer: normalizeCustomerForItem(masterItem.gudang, masterItem.location, masterItem.customer),
    currentStockQty: stats.latestQty,
    previousLineCount: stats.lineCount,
    totalInputtedQty: stats.totalQty,
    isNewLine: true,
    isUnlisted: false,
    confirmLabel: "Simpan Baris Baru",
    onConfirm: async (qtyVal, note, customer) => {
      await addMasterEntry(state.workspaceId, session.id, masterItem, qtyVal, note, state.activeEntries, customer);
      toast(`Ditambahkan: ${masterItem.itemCode} = ${formatQty(qtyVal)} ${masterItem.um || "Pcs"}.`, "success");
    }
  });
}

function openMasterPickerModal() {
  const session = getActiveSession();
  if (!canEditSession(session)) return;

  const availableGudang = uniqueSortedValues(state.masterItems.map((m) => m.gudang));
  let pickSearch = "";
  let pickGudang = state.entryGudang || "";
  let pickLoc = state.entryLocation || "";
  let pickLimit = 80;

  openModal({
    title: "Pilih Barang dari Master Data",
    large: true,
    bodyHtml: `
      <div class="toolbar">
        <input class="input input-search" id="pk-search" type="search" placeholder="Cari Item Code (pakai *), deskripsi, lokasi, customer…" />
        <select class="select" id="pk-gudang">
          <option value="">Semua Gudang</option>
          ${availableGudang.map((g) => `<option value="${esc(g)}" ${pickGudang === g ? "selected" : ""}>${esc(g)}</option>`).join("")}
        </select>
        <select class="select" id="pk-loc"></select>
      </div>
      <div id="pk-list" class="picker-list"></div>
    `,
    footerHtml: `
      <button class="btn" id="pk-unlisted">+ Catat Barang Temuan</button>
      <button class="btn" data-modal-close>Tutup</button>
    `
  });

  const locSelect = document.getElementById("pk-loc");
  const listEl = document.getElementById("pk-list");
  const searchEl = document.getElementById("pk-search");
  const gudangEl = document.getElementById("pk-gudang");

  const summariesByKey = new Map(summarizeByItem(state.activeEntries).map((s) => [s.masterKey, s]));

  const renderLocations = () => {
    const locs = uniqueSortedValues(
      state.masterItems
        .filter((m) => !pickGudang || String(m.gudang || "").trim().toLowerCase() === pickGudang.toLowerCase())
        .map((m) => m.location)
    );
    if (pickLoc && !locs.some((l) => l.toLowerCase() === pickLoc.toLowerCase())) pickLoc = "";
    locSelect.innerHTML =
      `<option value="">Semua Location</option>` +
      locs.map((l) => `<option value="${esc(l)}" ${pickLoc.toLowerCase() === l.toLowerCase() ? "selected" : ""}>${esc(l)}</option>`).join("");
  };

  const renderList = () => {
    const matches = state.masterItems.filter((m) => {
      if (pickGudang && String(m.gudang || "").trim().toLowerCase() !== pickGudang.toLowerCase()) return false;
      if (pickLoc && String(m.location || "").trim().toLowerCase() !== pickLoc.toLowerCase()) return false;
      return matchesWildcardQuery(pickSearch, m.itemCode, m.description, m.gudang, m.location, m.customer);
    });
    if (matches.length === 0) {
      listEl.innerHTML = `<div class="empty-state" style="padding:24px;"><strong>Tidak ditemukan</strong><span>Coba ubah kata kunci atau catat sebagai Barang Temuan.</span></div>`;
      return;
    }
    const visible = matches.slice(0, pickLimit);
    listEl.innerHTML =
      visible
        .map((m) => {
          const sum = summariesByKey.get(m.id);
          const cust = normalizeCustomerForItem(m.gudang, m.location, m.customer);
          return `
            <button type="button" class="picker-item ${sum ? "counted" : ""}" data-pk-id="${esc(m.id)}">
              <div>
                <div class="mono" style="font-weight:700;color:var(--primary);">${esc(m.itemCode)}</div>
                <div style="font-weight:600;font-size:13px;">${esc(m.description)}</div>
                <div class="helper-text">${esc([m.gudang || "-", m.location || "-"].join(" • "))}</div>
                ${cust ? `<div class="helper-text" style="color:var(--primary);font-weight:600;">Customer: ${esc(cust)}</div>` : ""}
              </div>
              <div style="text-align:right;white-space:nowrap;">
                <div style="font-size:12px;">Sistem: <strong class="mono">${formatQty(m.qty)} ${esc(m.um || "Pcs")}</strong></div>
                ${
                  sum
                    ? `<span class="badge badge-success">${sum.lineCount}x • Total ${formatQty(sum.totalActualQty)}</span>`
                    : `<span class="badge badge-neutral">Belum dihitung</span>`
                }
              </div>
            </button>
          `;
        })
        .join("") +
      (matches.length > visible.length
        ? `<div class="pager" style="margin-top:8px;"><span>Menampilkan ${visible.length} dari ${matches.length} item</span><button type="button" class="btn btn-sm" id="pk-more-btn">Muat +80 lagi</button></div>`
        : "");

    listEl.querySelectorAll("[data-pk-id]").forEach((btn) => {
      btn.addEventListener("click", () => {
        const item = state.masterItems.find((x) => x.id === btn.dataset.pkId);
        if (item) openCountInputForMaster(item);
      });
    });
    document.getElementById("pk-more-btn")?.addEventListener("click", () => {
      pickLimit += 80;
      renderList();
    });
  };

  renderLocations();
  renderList();
  searchEl?.focus();

  const debouncedRenderList = debounce(renderList, 140);
  searchEl?.addEventListener("input", (e) => {
    pickSearch = e.target.value;
    pickLimit = 80;
    debouncedRenderList();
  });
  gudangEl?.addEventListener("change", (e) => {
    pickGudang = e.target.value;
    pickLimit = 80;
    renderLocations();
    renderList();
  });
  locSelect?.addEventListener("change", (e) => {
    pickLoc = e.target.value;
    pickLimit = 80;
    renderList();
  });
  document.getElementById("pk-unlisted")?.addEventListener("click", () => {
    openUnlistedItemModal(pickSearch.replace(/\*/g, "").trim());
  });
}

function openUnlistedItemModal(prefillCode = "") {
  const session = getActiveSession();
  if (!canEditSession(session)) return;

  const umChoices = ["Pcs", "Dus", "Box", "Pack", "RL", "Kg", "Liter", "Meter"];
  const prefillGudang = state.entryGudang || session.warehouse || "";
  const prefillLoc = state.entryLocation || "";

  openModal({
    title: "Catat Barang Temuan (Tidak di Master)",
    bodyHtml: `
      <div class="hint-box">
        Gunakan fitur ini untuk barang fisik yang belum ada di Master Data. Sistem menyimpan otomatis dengan status <strong>TEMUAN</strong> dan <code>Qty Sistem = 0</code>.
      </div>
      <div class="field">
        <label>Kode / Barcode (Opsional — otomatis TMN-... jika kosong)</label>
        <input class="input mono" id="ul-code" maxlength="64" value="${esc(prefillCode)}" placeholder="Scan barcode atau kosongkan…" />
      </div>
      <div class="field">
        <label>Deskripsi / Nama Barang *</label>
        <input class="input" id="ul-desc" maxlength="160" placeholder="Contoh: Baut M8 Stainless (tanpa label)" />
      </div>
      <div class="field">
        <label>Satuan (U/M)</label>
        <input class="input" id="ul-um" maxlength="24" value="Pcs" />
        <div class="chip-row" style="margin-top:4px;">
          ${umChoices.map((u) => `<button type="button" class="chip-btn" data-ul-um="${u}">${u}</button>`).join("")}
        </div>
      </div>
      <div class="field-row">
        <div class="field">
          <label>Gudang</label>
          <input class="input" id="ul-gudang" maxlength="80" value="${esc(prefillGudang)}" />
        </div>
        <div class="field">
          <label>Location / Rak</label>
          <input class="input" id="ul-loc" maxlength="60" value="${esc(prefillLoc)}" />
        </div>
      </div>
      <div class="field" id="ul-customer-wrap" style="display:${isDpilMfg(prefillGudang, prefillLoc) ? "" : "none"};">
        <label>Nama Customer (Khusus DPIL + MFG)</label>
        <input class="input" id="ul-customer" list="customer-list" maxlength="120" placeholder="Contoh: PT Contoh Customer" />
        ${buildCustomerDatalistHtml("customer-list")}
      </div>
      <div class="field-row">
        <div class="field">
          <label>Qty Aktual (boleh desimal) *</label>
          <input class="input mono" id="ul-qty" inputmode="decimal" value="1" />
        </div>
        <div class="field">
          <label>Catatan (Opsional)</label>
          <input class="input" id="ul-note" maxlength="240" placeholder="Kondisi / posisi ditemukan…" />
        </div>
      </div>
    `,
    footerHtml: `
      <button class="btn" data-modal-close>Batal</button>
      <button class="btn btn-primary" id="ul-save">Simpan Temuan</button>
    `
  });

  document.getElementById("ul-desc")?.focus();
  const ulGudangEl = document.getElementById("ul-gudang");
  const ulLocEl = document.getElementById("ul-loc");
  const ulCustWrap = document.getElementById("ul-customer-wrap");
  const syncUlCustomerVisibility = () => {
    if (!ulCustWrap) return;
    ulCustWrap.style.display = isDpilMfg(ulGudangEl?.value, ulLocEl?.value) ? "" : "none";
  };
  ulGudangEl?.addEventListener("input", syncUlCustomerVisibility);
  ulLocEl?.addEventListener("input", syncUlCustomerVisibility);

  modalRoot.querySelectorAll("[data-ul-um]").forEach((btn) => {
    btn.addEventListener("click", () => {
      document.getElementById("ul-um").value = btn.dataset.ulUm;
    });
  });

  document.getElementById("ul-save")?.addEventListener("click", async () => {
    const qtyVal = parseInputQty(document.getElementById("ul-qty").value);
    if (qtyVal === null) {
      toast("Qty Aktual tidak valid.", "error");
      return;
    }
    const gudangVal = document.getElementById("ul-gudang").value;
    const locVal = document.getElementById("ul-loc").value;
    const btn = document.getElementById("ul-save");
    btn.disabled = true;
    try {
      const res = await addUnlistedEntry(
        state.workspaceId,
        session.id,
        {
          itemCode: document.getElementById("ul-code").value,
          description: document.getElementById("ul-desc").value,
          um: document.getElementById("ul-um").value,
          gudang: gudangVal,
          location: locVal,
          customer: normalizeCustomerForItem(gudangVal, locVal, document.getElementById("ul-customer")?.value || ""),
          actualQty: qtyVal,
          note: document.getElementById("ul-note").value
        },
        state.activeEntries
      );
      closeModal();
      toast(`Barang temuan tersimpan: ${res.itemCode} (${formatQty(qtyVal)}).`, "success");
    } catch (err) {
      toast(err.message || "Gagal menyimpan barang temuan.", "error");
      btn.disabled = false;
    }
  });
}

function openUnknownBarcodeModal(code) {
  openModal({
    title: "Kode Tidak Ditemukan di Master",
    bodyHtml: `
      <div class="auth-meta">
        <div>Kode discan / diinput: <strong class="mono">${esc(code)}</strong></div>
        <div class="helper-text" style="margin-top:4px;">Barang ini belum terdaftar pada Master Data. Pilih tindakan selanjutnya:</div>
      </div>
    `,
    footerHtml: `
      <button class="btn" data-modal-close>Batal</button>
      <button class="btn" id="unk-master">Tambah ke Master</button>
      <button class="btn btn-primary" id="unk-unlisted">Catat Temuan</button>
    `
  });
  document.getElementById("unk-unlisted")?.addEventListener("click", () => openUnlistedItemModal(code));
  document.getElementById("unk-master")?.addEventListener("click", () => openMasterFormModal(null, code));
}

function openDisambiguationModal(code, matches, onSelect) {
  openModal({
    title: `Pilih Lokasi untuk "${code}"`,
    bodyHtml: `
      <div class="hint-box">Ditemukan <strong>${matches.length}</strong> barang dengan Item Code yang sama di gudang/lokasi berbeda. Pilih lokasi fisik yang sedang dihitung:</div>
      <div class="picker-list">
        ${matches
          .map((m) => {
            const cust = normalizeCustomerForItem(m.gudang, m.location, m.customer);
            return `
            <button type="button" class="picker-item" data-dis-id="${esc(m.id)}">
              <div>
                <div style="font-weight:700;">${esc(m.gudang || "(Tanpa Gudang)")} • ${esc(m.location || "(Tanpa Lokasi)")}</div>
                <div class="helper-text">${esc(m.description)}</div>
                ${cust ? `<div class="helper-text" style="color:var(--primary);font-weight:600;">Customer: ${esc(cust)}</div>` : ""}
              </div>
              <div class="mono" style="font-weight:700;">${formatQty(m.qty)} ${esc(m.um || "Pcs")}</div>
            </button>
          `;
          })
          .join("")}
      </div>
    `,
    footerHtml: `<button class="btn" data-modal-close>Batal</button>`
  });
  modalRoot.querySelectorAll("[data-dis-id]").forEach((btn) => {
    btn.addEventListener("click", () => {
      const m = matches.find((x) => x.id === btn.dataset.disId);
      if (m) onSelect(m);
    });
  });
}

function openScannerModal() {
  const session = getActiveSession();
  if (!canEditSession(session)) return;

  const hasCameraApi = Boolean(navigator.mediaDevices?.getUserMedia);
  const hasBarcodeDetector = "BarcodeDetector" in window;

  openModal({
    title: "Scan Barcode / Input Kode",
    bodyHtml: `
      <div class="hint-box">
        Arahkan kursor ke kolom di bawah lalu gunakan <strong>scanner USB/Bluetooth</strong> atau ketik Item Code lalu tekan <strong>Enter</strong>.
      </div>
      <div class="field">
        <label>Kode Barcode / Item Code</label>
        <div class="toolbar">
          <input class="input mono" id="sc-input" style="flex:1;font-size:15px;" placeholder="Scan atau ketik kode lalu Enter…" autocomplete="off" />
          <button type="button" class="btn btn-primary" id="sc-submit">Cari</button>
        </div>
      </div>
      <label style="display:flex;align-items:center;gap:8px;font-size:13px;cursor:pointer;">
        <input type="checkbox" id="sc-quick" />
        <span><strong>Mode Scan Cepat</strong> — otomatis tambah <code>+1</code> sebagai baris baru saat kode cocok</span>
      </label>
      <div id="sc-status" class="helper-text"></div>
      ${
        hasCameraApi
          ? `
            <div style="border-top:1px solid var(--border);padding-top:10px;display:flex;flex-direction:column;gap:8px;">
              <div class="toolbar">
                <button type="button" class="btn btn-sm" id="sc-cam-btn">Aktifkan Kamera (HD)</button>
                <button type="button" class="btn btn-sm" id="sc-torch-btn" style="display:none;">Senter</button>
                <select class="select" id="sc-zoom-sel" style="display:none;width:auto;" aria-label="Zoom kamera">
                  <option value="1">Zoom 1×</option>
                  <option value="1.5">Zoom 1.5×</option>
                  <option value="2">Zoom 2×</option>
                </select>
                <span class="helper-text">${hasBarcodeDetector ? "Mendukung QR Code & Code 128 (resolusi HD 720p)." : "Browser ini belum mendukung BarcodeDetector; gunakan scanner USB/ketik manual."}</span>
              </div>
              <video id="sc-video" class="scanner-video" style="display:none;" playsinline muted></video>
            </div>
          `
          : ""
      }
    `,
    footerHtml: `
      <button class="btn" id="sc-unlisted">+ Barang Temuan</button>
      <button class="btn" data-modal-close>Tutup</button>
    `
  });

  const inputEl = document.getElementById("sc-input");
  const quickEl = document.getElementById("sc-quick");
  const statusEl = document.getElementById("sc-status");
  inputEl?.focus();

  const handleMatchItem = async (item) => {
    if (quickEl?.checked) {
      statusEl.textContent = `Menyimpan +1 untuk ${item.itemCode}…`;
      try {
        await addMasterEntry(state.workspaceId, session.id, item, 1, "Scan cepat web", state.activeEntries);
        toast(`+1 baris baru: ${item.itemCode} (${item.location || "-"})`, "success");
        statusEl.textContent = `Tersimpan: ${item.itemCode} (+1). Siap scan berikutnya.`;
        inputEl.value = "";
        inputEl.focus();
      } catch (err) {
        toast(err.message || "Gagal menyimpan scan cepat.", "error");
        statusEl.textContent = err.message || "Gagal menyimpan.";
      }
    } else {
      stopCameraScanner();
      openCountInputForMaster(item);
    }
  };

  const processCode = async (rawCode) => {
    const code = String(rawCode || "").trim();
    if (!code) return;
    const norm = code.toLowerCase();
    const matches = state.masterItems.filter((m) => String(m.itemCode || "").trim().toLowerCase() === norm);
    if (matches.length === 0) {
      stopCameraScanner();
      openUnknownBarcodeModal(code);
      return;
    }
    if (matches.length === 1) {
      await handleMatchItem(matches[0]);
      return;
    }
    // Check if current session filter narrows to exactly 1 match
    if (state.entryGudang || state.entryLocation) {
      const narrowed = matches.filter((m) => {
        if (state.entryGudang && String(m.gudang || "").trim().toLowerCase() !== state.entryGudang.toLowerCase()) return false;
        if (state.entryLocation && String(m.location || "").trim().toLowerCase() !== state.entryLocation.toLowerCase()) return false;
        return true;
      });
      if (narrowed.length === 1) {
        await handleMatchItem(narrowed[0]);
        return;
      }
    }
    stopCameraScanner();
    openDisambiguationModal(code, matches, handleMatchItem);
  };

  document.getElementById("sc-submit")?.addEventListener("click", () => processCode(inputEl.value));
  inputEl?.addEventListener("keydown", (ev) => {
    if (ev.key === "Enter") {
      ev.preventDefault();
      processCode(inputEl.value);
    }
  });
  document.getElementById("sc-unlisted")?.addEventListener("click", () => {
    openUnlistedItemModal(inputEl.value.trim());
  });

  const camBtn = document.getElementById("sc-cam-btn");
  const torchBtn = document.getElementById("sc-torch-btn");
  const zoomSel = document.getElementById("sc-zoom-sel");
  const videoEl = document.getElementById("sc-video");
  let activeTrack = null;
  let torchOn = false;

  torchBtn?.addEventListener("click", async () => {
    if (!activeTrack) return;
    torchOn = !torchOn;
    try {
      await activeTrack.applyConstraints({ advanced: [{ torch: torchOn }] });
      torchBtn.textContent = torchOn ? "Matikan Senter" : "Senter";
    } catch {
      torchOn = !torchOn;
      toast("Senter tidak didukung pada kamera ini.", "warning");
    }
  });

  zoomSel?.addEventListener("change", async (e) => {
    if (!activeTrack) return;
    const desired = Number(e.target.value || 1);
    try {
      const caps = activeTrack.getCapabilities?.() || {};
      const minZ = caps.zoom?.min ?? 1;
      const maxZ = caps.zoom?.max ?? 1;
      const clamped = Math.min(maxZ, Math.max(minZ, desired));
      await activeTrack.applyConstraints({ advanced: [{ zoom: clamped }] });
    } catch {
      toast("Zoom kamera tidak didukung pada perangkat ini.", "warning");
    }
  });

  camBtn?.addEventListener("click", async () => {
    if (activeCameraStream) {
      stopCameraScanner();
      activeTrack = null;
      torchOn = false;
      if (videoEl) {
        videoEl.srcObject = null;
        videoEl.style.display = "none";
      }
      if (torchBtn) {
        torchBtn.style.display = "none";
        torchBtn.textContent = "Senter";
      }
      if (zoomSel) {
        zoomSel.style.display = "none";
        zoomSel.value = "1";
      }
      camBtn.textContent = "Aktifkan Kamera (HD)";
      return;
    }
    if (!hasBarcodeDetector) {
      toast("Browser ini tidak mendukung BarcodeDetector otomatis. Gunakan scanner USB atau ketik manual.", "warning");
      return;
    }
    try {
      const stream = await navigator.mediaDevices.getUserMedia({
        video: {
          facingMode: "environment",
          width: { ideal: 1280 },
          height: { ideal: 720 }
        }
      });
      activeCameraStream = stream;
      activeScanLoop = true;
      activeTrack = stream.getVideoTracks()[0] || null;
      videoEl.srcObject = stream;
      videoEl.style.display = "block";
      await videoEl.play();
      camBtn.textContent = "Matikan Kamera";

      // Enable continuous autofocus, torch & zoom controls when hardware supports them
      if (activeTrack && typeof activeTrack.getCapabilities === "function") {
        const caps = activeTrack.getCapabilities() || {};
        if (Array.isArray(caps.focusMode) && caps.focusMode.includes("continuous")) {
          activeTrack.applyConstraints({ advanced: [{ focusMode: "continuous" }] }).catch(() => {});
        }
        if (caps.torch && torchBtn) torchBtn.style.display = "";
        if (caps.zoom && caps.zoom.max > 1 && zoomSel) zoomSel.style.display = "";
      }

      const detector = new window.BarcodeDetector({
        formats: ["qr_code", "code_128", "code_39", "ean_13", "ean_8", "upc_a", "upc_e", "itf"]
      });
      let lastScanned = "";
      let lastAt = 0;

      const tick = async () => {
        if (!activeScanLoop || !videoEl || !activeCameraStream) return;
        try {
          const barcodes = await detector.detect(videoEl);
          if (barcodes.length > 0 && barcodes[0].rawValue) {
            const val = barcodes[0].rawValue.trim();
            const now = Date.now();
            if (val && (val !== lastScanned || now - lastAt > 1800)) {
              lastScanned = val;
              lastAt = now;
              inputEl.value = val;
              await processCode(val);
            }
          }
        } catch {
          // ignore transient detect errors
        }
        if (activeScanLoop) setTimeout(tick, 220);
      };
      tick();
    } catch (err) {
      toast(`Kamera tidak dapat diakses: ${err.message}`, "error");
    }
  });
}

function openBarcodeLabelModal(item) {
  let showDetails = true;
  let format = "auto";
  const renderPreview = () => {
    const el = document.getElementById("bl-preview");
    if (el) el.innerHTML = buildLabelCardHtml(item, { showDetails, format });
  };
  openModal({
    title: "Label Barcode / QR Code",
    bodyHtml: `
      <div id="bl-preview">${buildLabelCardHtml(item, { showDetails, format })}</div>
      <div class="field-row">
        <div class="field">
          <label>Format Label</label>
          <select class="select" id="bl-format">
            <option value="auto" selected>Otomatis (QR untuk kode ≥15 karakter)</option>
            <option value="qr">QR Code (Paling mudah discan HP)</option>
            <option value="code128">Code 128 (Garis 1D klasik)</option>
          </select>
        </div>
        <div class="field">
          <label>Kolom Cetak</label>
          <select class="select" id="bl-cols">
            <option value="0" selected>Otomatis (2 kolom jika kode panjang)</option>
            <option value="2">2 Kolom (Lebar &amp; tajam)</option>
            <option value="3">3 Kolom (Ringkas)</option>
          </select>
        </div>
      </div>
      <label style="display:flex;align-items:center;gap:8px;font-size:13px;cursor:pointer;">
        <input type="checkbox" id="bl-details" checked />
        <span>Tampilkan deskripsi, U/M, gudang, lokasi &amp; customer (DPIL+MFG)</span>
      </label>
    `,
    footerHtml: `
      <button class="btn" id="bl-svg-btn">Unduh SVG</button>
      <button class="btn btn-primary" id="bl-print-btn">Cetak Label</button>
      <button class="btn" data-modal-close>Tutup</button>
    `
  });

  document.getElementById("bl-format")?.addEventListener("change", (e) => {
    format = e.target.value;
    renderPreview();
  });
  document.getElementById("bl-details")?.addEventListener("change", (e) => {
    showDetails = e.target.checked;
    renderPreview();
  });
  document.getElementById("bl-svg-btn")?.addEventListener("click", () => {
    try {
      downloadBarcodeSvg(item, { showDetails, format });
      toast("File SVG label berhasil diunduh.", "success");
    } catch (err) {
      toast(err.message || "Gagal mengunduh SVG.", "error");
    }
  });
  document.getElementById("bl-print-btn")?.addEventListener("click", () => {
    try {
      const columns = Number(document.getElementById("bl-cols")?.value || 0);
      openPrintLabelsWindow([item], { showDetails, format, columns, title: `Label ${item.itemCode}` });
    } catch (err) {
      toast(err.message || "Gagal membuka jendela cetak.", "error");
    }
  });
}

function openBatchPrintLabelsModal(items, title) {
  openModal({
    title: `Opsi Cetak Label (${items.length} item)`,
    bodyHtml: `
      <div class="hint-box">
        Untuk <strong>Item Code panjang (≥15 karakter)</strong>, gunakan format <strong>Otomatis</strong> atau <strong>QR Code</strong> agar kamera HP &amp; scanner jauh lebih cepat membaca.
      </div>
      <div class="field-row">
        <div class="field">
          <label>Format Label</label>
          <select class="select" id="bpl-format">
            <option value="auto" selected>Otomatis (QR untuk kode ≥15 karakter)</option>
            <option value="qr">QR Code (Semua item)</option>
            <option value="code128">Code 128 (Semua item)</option>
          </select>
        </div>
        <div class="field">
          <label>Kolom per Baris</label>
          <select class="select" id="bpl-cols">
            <option value="0" selected>Otomatis (2 kolom jika kode panjang)</option>
            <option value="2">2 Kolom (Lebar &amp; mudah discan)</option>
            <option value="3">3 Kolom (Lebih hemat kertas)</option>
          </select>
        </div>
      </div>
      <label style="display:flex;align-items:center;gap:8px;font-size:13px;cursor:pointer;">
        <input type="checkbox" id="bpl-details" checked />
        <span>Tampilkan deskripsi, U/M, gudang, lokasi &amp; customer (DPIL+MFG)</span>
      </label>
    `,
    footerHtml: `
      <button class="btn" data-modal-close>Batal</button>
      <button class="btn btn-primary" id="bpl-go-btn">Buka Halaman Cetak</button>
    `
  });

  document.getElementById("bpl-go-btn")?.addEventListener("click", () => {
    const format = document.getElementById("bpl-format")?.value || "auto";
    const columns = Number(document.getElementById("bpl-cols")?.value || 0);
    const showDetails = Boolean(document.getElementById("bpl-details")?.checked);
    try {
      openPrintLabelsWindow(items, { showDetails, format, columns, title });
      closeModal();
    } catch (err) {
      toast(err.message || "Gagal membuka jendela cetak.", "error");
    }
  });
}

function openWorkspaceTitleModal() {
  openModal({
    title: "Ubah Nama Workspace",
    bodyHtml: `
      <div class="field">
        <label>Nama Workspace / Gudang Utama *</label>
        <input class="input" id="ws-title" maxlength="100" value="${esc(state.workspaceTitle)}" />
      </div>
      <div class="helper-text">Nama ini tampil di seluruh perangkat Android dan Web Admin yang terhubung.</div>
    `,
    footerHtml: `
      <button class="btn" data-modal-close>Batal</button>
      <button class="btn btn-primary" id="ws-save">Simpan Nama</button>
    `
  });
  document.getElementById("ws-title")?.focus();
  document.getElementById("ws-save")?.addEventListener("click", async () => {
    const btn = document.getElementById("ws-save");
    btn.disabled = true;
    try {
      const prevTitle = state.workspaceTitle;
      const updated = await updateWorkspaceTitle(state.workspaceId, document.getElementById("ws-title").value);
      state.workspaceTitle = updated;
      logAudit({
        action: "WORKSPACE_RENAME",
        category: "WORKSPACE",
        target: updated,
        detail: `Diubah dari "${prevTitle}" menjadi "${updated}".`
      });
      closeModal();
      toast("Nama workspace berhasil diperbarui.", "success");
      render();
    } catch (err) {
      toast(err.message || "Gagal memperbarui nama workspace.", "error");
      btn.disabled = false;
    }
  });
}

function openMasterFormModal(existing = null, prefillCode = "") {
  openModal({
    title: existing ? "Edit Master Barang" : "Tambah Master Barang",
    bodyHtml: `
      <div class="field-row">
        <div class="field">
          <label>Item Code *</label>
          <input class="input mono" id="m-code" maxlength="64" value="${esc(existing?.itemCode || prefillCode || "")}" />
        </div>
        <div class="field">
          <label>Satuan (U/M)</label>
          <input class="input" id="m-um" maxlength="24" value="${esc(existing?.um || "Pcs")}" placeholder="Pcs, RL, Kg, Liter…" />
        </div>
      </div>
      <div class="field">
        <label>Description / Nama Barang *</label>
        <input class="input" id="m-desc" maxlength="160" value="${esc(existing?.description || "")}" />
      </div>
      <div class="field-row">
        <div class="field">
          <label>Gudang (Warehouse)</label>
          <input class="input" id="m-gudang" maxlength="80" value="${esc(existing?.gudang || "")}" />
        </div>
        <div class="field">
          <label>Location / Rak</label>
          <input class="input" id="m-loc" maxlength="60" value="${esc(existing?.location || "")}" />
        </div>
      </div>
      <div class="field" id="m-customer-wrap" style="display:${isDpilMfg(existing?.gudang, existing?.location) ? "" : "none"};">
        <label>Nama Customer (Khusus DPIL + MFG)</label>
        <input class="input" id="m-customer" list="customer-list" maxlength="120" value="${esc(existing?.customer || "")}" placeholder="Contoh: PT Contoh Customer" />
        ${buildCustomerDatalistHtml("customer-list")}
      </div>
      <div class="field">
        <label>Qty Sistem (boleh desimal, titik atau koma)</label>
        <input class="input mono" id="m-qty" inputmode="decimal" value="${existing ? esc(formatQty(existing.qty)) : "0"}" />
      </div>
    `,
    footerHtml: `
      <button class="btn" data-modal-close>Batal</button>
      <button class="btn btn-primary" id="m-save">${existing ? "Simpan Perubahan" : "Tambahkan"}</button>
    `
  });

  const mGudangEl = document.getElementById("m-gudang");
  const mLocEl = document.getElementById("m-loc");
  const mCustWrap = document.getElementById("m-customer-wrap");
  const syncMasterCustomerVisibility = () => {
    if (!mCustWrap) return;
    mCustWrap.style.display = isDpilMfg(mGudangEl?.value, mLocEl?.value) ? "" : "none";
  };
  mGudangEl?.addEventListener("input", syncMasterCustomerVisibility);
  mLocEl?.addEventListener("input", syncMasterCustomerVisibility);

  document.getElementById("m-save")?.addEventListener("click", async () => {
    const qtyVal = parseInputQty(document.getElementById("m-qty").value);
    if (qtyVal === null) {
      toast("Qty Sistem tidak valid.", "error");
      return;
    }
    const itemCode = document.getElementById("m-code").value.trim();
    const gudang = document.getElementById("m-gudang").value.trim();
    const location = document.getElementById("m-loc").value.trim();
    const customer = normalizeCustomerForItem(gudang, location, document.getElementById("m-customer")?.value || "");
    const key = masterItemKey(itemCode, gudang, location);
    const duplicate = state.masterItems.find(
      (m) => m.id !== existing?.id && masterItemKey(m.itemCode, m.gudang, m.location) === key
    );
    if (duplicate) {
      toast("Duplikat: kombinasi Item Code, Gudang, dan Location sudah ada di Master Data.", "error");
      return;
    }

    const btn = document.getElementById("m-save");
    btn.disabled = true;
    try {
      await saveMasterItem(
        state.workspaceId,
        {
          itemCode,
          description: document.getElementById("m-desc").value,
          um: document.getElementById("m-um").value,
          gudang,
          location,
          customer,
          qty: qtyVal
        },
        existing?.id || null
      );
      logAudit({
        action: existing ? "MASTER_UPDATE" : "MASTER_CREATE",
        category: "MASTER",
        target: itemCode,
        detail: `${document.getElementById("m-desc").value.trim()} (Qty: ${formatQty(qtyVal)}).`
      });
      closeModal();
      toast(existing ? "Master barang diperbarui." : "Master barang ditambahkan.", "success");
    } catch (err) {
      toast(err.message || "Gagal menyimpan barang.", "error");
      btn.disabled = false;
    }
  });
}

function openImportMasterModal() {
  let parsedResult = null;
  openModal({
    title: "Impor Master Data (Excel / CSV)",
    large: true,
    bodyHtml: `
      <div class="hint-box">
        Format yang didukung: <strong>.xlsx, .xls, .csv, .tsv</strong>. Kolom otomatis dikenali:
        <code>Warehouse</code>, <code>Item</code>, <code>Description</code>, <code>U/M</code>, <code>Location</code>, <code>Customer</code> (khusus DPIL + MFG), <code>Location On Hand</code>.
        Angka desimal (titik maupun koma) ikut tersimpan.
      </div>
      <label class="dropzone" for="import-file-input">
        <strong>Klik untuk memilih file Excel / CSV</strong>
        <span class="helper-text">Atau gunakan tombol Template Excel terlebih dahulu</span>
        <input id="import-file-input" type="file" accept=".xlsx,.xls,.csv,.tsv" style="display:none;" />
      </label>
      <div id="import-preview"></div>
      <div id="import-progress" style="display:none;flex-direction:column;gap:6px;">
        <span class="helper-text" id="import-progress-text">Mengimpor…</span>
        <div class="progress"><div class="progress-fill" id="import-progress-fill" style="width:0%;"></div></div>
      </div>
    `,
    footerHtml: `
      <button class="btn" data-action="download-master-template">Unduh Template</button>
      <button class="btn" data-modal-close>Tutup</button>
      <button class="btn btn-primary" id="import-confirm-btn" disabled>Impor ke Master Data</button>
    `
  });

  const fileInput = document.getElementById("import-file-input");
  const preview = document.getElementById("import-preview");
  const confirmBtn = document.getElementById("import-confirm-btn");

  fileInput?.addEventListener("change", async (e) => {
    const file = e.target.files?.[0];
    if (!file) return;
    try {
      preview.innerHTML = `<div class="helper-text">Membaca file…</div>`;
      parsedResult = await parseMasterFile(file, state.masterItems);
      confirmBtn.disabled = parsedResult.items.length === 0;
      preview.innerHTML = `
        <div class="auth-meta">
          <div>File: <strong>${esc(parsedResult.fileName)}</strong></div>
          <div>Kolom cocok: <strong>${esc(parsedResult.matchedColumns.join(", "))}</strong>${parsedResult.ignoredColumnCount > 0 ? ` (${parsedResult.ignoredColumnCount} kolom diabaikan)` : ""}</div>
          <div>Total unik: <strong>${parsedResult.items.length}</strong> barang — <span style="color:var(--success);font-weight:700;">${parsedResult.newCount} baru</span>, <span style="color:var(--warning);font-weight:700;">${parsedResult.updateCount} perbarui</span>${parsedResult.skippedRows > 0 ? `, ${parsedResult.skippedRows} baris dilewati` : ""}</div>
        </div>
      `;
    } catch (err) {
      parsedResult = null;
      confirmBtn.disabled = true;
      preview.innerHTML = `<div class="error-box">${esc(err.message)}</div>`;
    }
  });

  confirmBtn?.addEventListener("click", async () => {
    if (!parsedResult?.items?.length) return;
    confirmBtn.disabled = true;
    const progWrap = document.getElementById("import-progress");
    const progText = document.getElementById("import-progress-text");
    const progFill = document.getElementById("import-progress-fill");
    progWrap.style.display = "flex";
    try {
      const res = await importMasterItemsBatch(
        state.workspaceId,
        parsedResult.items,
        state.masterItems,
        (done, total) => {
          const pct = Math.round((done / total) * 100);
          progText.textContent = `Mengimpor ${done} / ${total} barang (${pct}%)…`;
          progFill.style.width = `${pct}%`;
        }
      );
      logAudit({
        action: "MASTER_IMPORT",
        category: "MASTER",
        target: parsedResult.fileName,
        detail: `${res.created} barang baru, ${res.updated} diperbarui.`
      });
      closeModal();
      toast(`Impor selesai: ${res.created} barang baru, ${res.updated} diperbarui.`, "success");
    } catch (err) {
      toast(err.message || "Gagal mengimpor file.", "error");
      confirmBtn.disabled = false;
    }
  });
}

function openMemberFormModal(existing = null) {
  openModal({
    title: existing ? "Edit Akun Anggota" : "Tambah Akun Admin / PIC",
    bodyHtml: `
      <div class="field">
        <label>Email Google *</label>
        <input class="input mono" id="mem-email" type="email" value="${esc(existing?.email || "")}" ${existing ? "disabled" : ""} placeholder="nama@perusahaan.com" />
      </div>
      <div class="field">
        <label>Nama / Label Akun *</label>
        <input class="input" id="mem-name" maxlength="80" value="${esc(existing?.displayName || "")}" placeholder="Contoh: Budi - PIC Gudang A" />
      </div>
      <div class="field">
        <label>Role / Otoritas</label>
        <select class="select" id="mem-role">
          <option value="PIC" ${!existing || existing.role === "PIC" ? "selected" : ""}>PIC (Hitung fisik di Android, tanpa Qty Sistem)</option>
          <option value="ADMIN" ${existing?.role === "ADMIN" ? "selected" : ""}>ADMIN (Akses penuh Web Admin, ekspor Excel, tutup sesi)</option>
        </select>
      </div>
    `,
    footerHtml: `
      <button class="btn" data-modal-close>Batal</button>
      <button class="btn btn-primary" id="mem-save">${existing ? "Simpan Perubahan" : "Tambahkan Akun"}</button>
    `
  });

  document.getElementById("mem-save")?.addEventListener("click", async () => {
    const btn = document.getElementById("mem-save");
    btn.disabled = true;
    try {
      await saveWorkspaceMember(
        state.workspaceId,
        state.workspaceTitle,
        state.user,
        {
          email: existing ? existing.email : document.getElementById("mem-email").value,
          displayName: document.getElementById("mem-name").value,
          role: document.getElementById("mem-role").value
        },
        Boolean(existing)
      );
      const memEmail = existing ? existing.email : document.getElementById("mem-email").value.trim().toLowerCase();
      const memRole = document.getElementById("mem-role").value;
      logAudit({
        action: existing ? "MEMBER_UPDATE" : "MEMBER_ADD",
        category: "MEMBER",
        target: memEmail,
        detail: `Role: ${memRole}, Nama: ${document.getElementById("mem-name").value.trim()}.`
      });
      closeModal();
      toast(existing ? "Data akun diperbarui." : "Akun berhasil ditambahkan & siap login di Android.", "success");
    } catch (err) {
      toast(err.message || "Gagal menyimpan akun.", "error");
      btn.disabled = false;
    }
  });
}

// --- Event Delegation ---

document.addEventListener("click", async (e) => {
  const target = e.target.closest("button, [data-pick-master], [data-modal-backdrop]");
  if (!target) return;

  if (target.hasAttribute("data-modal-backdrop") && e.target === target) {
    closeModal();
    return;
  }
  if (target.hasAttribute("data-modal-close")) {
    closeModal();
    return;
  }

  if (target.dataset.pickMaster) {
    const item = state.masterItems.find((x) => x.id === target.dataset.pickMaster);
    if (item) openCountInputForMaster(item);
    return;
  }

  if (target.dataset.tab) {
    state.activeTab = target.dataset.tab;
    render();
    return;
  }

  if (target.dataset.sessionFilter) {
    state.sessionStatusFilter = target.dataset.sessionFilter;
    render();
    return;
  }

  if (target.dataset.auditTab) {
    state.auditSubTab = target.dataset.auditTab;
    render();
    return;
  }

  if (target.dataset.selectSession) {
    state.selectedSessionId = target.dataset.selectSession;
    state.entryGudang = "";
    state.entryLocation = "";
    state.entryCustomer = "";
    state.entrySearch = "";
    state.entryStatusFilter = "ALL";
    state.entryLinesLimit = 100;
    state.entrySummaryLimit = 100;
    state.entryUncountedLimit = 100;
    attachEntryListener(state.selectedSessionId);
    render();
    return;
  }

  if (target.dataset.entryView) {
    state.entryViewMode = target.dataset.entryView;
    render();
    return;
  }

  const action = target.dataset.action;
  if (!action) return;

  try {
    switch (action) {
      case "open-config":
        openConfigModal();
        break;
      case "sign-in":
        state.authError = "";
        await signInWithGoogle();
        break;
      case "sign-out":
        stopIdleMonitor();
        cleanupSubscriptions();
        await signOutUser();
        state.accessDenied = null;
        state.workspaceId = null;
        state.selectedSessionId = null;
        state.activeEntries = [];
        state.auditLogs = [];
        state.archivedSessions = [];
        render();
        break;
      case "toggle-sidebar":
        state.sidebarCollapsed = !state.sidebarCollapsed;
        try {
          localStorage.setItem("stokopname_sidebar_collapsed", state.sidebarCollapsed ? "1" : "0");
        } catch { /* noop */ }
        render();
        break;
      case "sync-now":
        startWorkspaceStreams();
        if (state.selectedSessionId) attachEntryListener(state.selectedSessionId);
        toast("Sinkronisasi ulang dijalankan.", "success");
        break;
      case "edit-workspace-title":
        openWorkspaceTitleModal();
        break;
      case "add-session":
        openSessionFormModal(null);
        break;
      case "edit-session": {
        const s = state.sessions.find((x) => x.id === target.dataset.id);
        if (s) openSessionFormModal(s);
        break;
      }
      case "open-scanner":
        openScannerModal();
        break;
      case "open-master-picker":
        openMasterPickerModal();
        break;
      case "open-unlisted-item":
        openUnlistedItemModal("");
        break;
      case "entry-minus":
      case "entry-plus": {
        const session = getActiveSession();
        if (!canEditSession(session)) return;
        const entry = state.activeEntries.find((x) => x.id === target.dataset.id);
        if (!entry) return;
        const delta = action === "entry-plus" ? 1 : -1;
        const nextQty = clampQty(Number(entry.actualQty || 0) + delta);
        await updateOpnameEntry(state.workspaceId, session.id, entry, nextQty, entry.note, state.activeEntries);
        break;
      }
      case "edit-entry": {
        const session = getActiveSession();
        if (!canEditSession(session)) return;
        const entry = state.activeEntries.find((x) => x.id === target.dataset.id);
        if (!entry) return;
        openCountInputModal({
          title: "Edit Baris Hitungan",
          itemCode: entry.itemCode,
          description: entry.description,
          um: entry.um || "Pcs",
          location: entry.location || "",
          gudang: entry.gudang || "",
          systemQty: entry.unlisted ? 0 : entry.systemQty,
          initialActual: formatQty(entry.actualQty),
          initialNote: entry.note || "",
          initialCustomer: normalizeCustomerForItem(entry.gudang, entry.location, entry.customer),
          isNewLine: false,
          isUnlisted: Boolean(entry.unlisted),
          confirmLabel: "Simpan Perubahan",
          onConfirm: async (qtyVal, note, customer) => {
            await updateOpnameEntry(state.workspaceId, session.id, entry, qtyVal, note, state.activeEntries, customer);
            toast(`Baris ${entry.itemCode} diperbarui (${formatQty(qtyVal)}).`, "success");
          }
        });
        break;
      }
      case "delete-entry": {
        const session = getActiveSession();
        if (!canEditSession(session)) return;
        const entry = state.activeEntries.find((x) => x.id === target.dataset.id);
        if (!entry) return;
        openConfirmModal({
          title: "Hapus Baris Hitungan?",
          message: `Hapus baris "${entry.description}" (${entry.itemCode}, Aktual ${formatQty(entry.actualQty)} ${entry.um || "Pcs"}) dari sesi ini?`,
          confirmLabel: "Hapus Baris",
          danger: true,
          onConfirm: async () => {
            await deleteOpnameEntry(state.workspaceId, session.id, entry.id, state.activeEntries);
            toast("Baris hitungan dihapus.", "success");
          }
        });
        break;
      }
      case "reset-session-filters":
        state.sessionSearch = "";
        state.sessionDateFrom = "";
        state.sessionDateTo = "";
        state.sessionSort = "created_desc";
        state.sessionStatusFilter = "ALL";
        render();
        break;
      case "reset-entry-filters":
        state.entrySearch = "";
        state.entryGudang = "";
        state.entryLocation = "";
        state.entryCustomer = "";
        state.entryStatusFilter = "ALL";
        state.entryLinesLimit = 100;
        state.entrySummaryLimit = 100;
        state.entryUncountedLimit = 100;
        render();
        break;
      case "reset-master-filters":
        state.masterSearch = "";
        state.masterGudang = "";
        state.masterLocation = "";
        state.masterCustomer = "";
        state.masterSort = "code_asc";
        state.masterPage = 1;
        render();
        break;
      case "entry-lines-more":
        state.entryLinesLimit += 100;
        render();
        break;
      case "entry-lines-all":
        state.entryLinesLimit = Number.MAX_SAFE_INTEGER;
        render();
        break;
      case "entry-summary-more":
        state.entrySummaryLimit += 100;
        render();
        break;
      case "entry-summary-all":
        state.entrySummaryLimit = Number.MAX_SAFE_INTEGER;
        render();
        break;
      case "entry-uncounted-more":
        state.entryUncountedLimit += 100;
        render();
        break;
      case "entry-uncounted-all":
        state.entryUncountedLimit = Number.MAX_SAFE_INTEGER;
        render();
        break;
      case "load-more-sessions":
        state.sessionFetchLimit = Math.max(50, state.sessionFetchLimit) + 50;
        attachSessionStream();
        toast(`Memuat hingga ${state.sessionFetchLimit} sesi terbaru…`);
        break;
      case "load-all-sessions":
        state.sessionFetchLimit = 0;
        attachSessionStream();
        toast("Memuat seluruh riwayat sesi…");
        break;
      case "cleanup-expired-archives": {
        openConfirmModal({
          title: "Bersihkan Arsip Kedaluwarsa?",
          message: "Seluruh arsip sesi yang telah melewati masa simpan 30 hari akan dihapus permanen.",
          confirmLabel: "Bersihkan Sekarang",
          danger: true,
          onConfirm: async () => {
            const res = await cleanupExpiredArchives(state.workspaceId, state.archivedSessions);
            if (res.deletedCount > 0) {
              await logAudit({
                action: "ARCHIVE_AUTO_CLEANUP",
                category: "ARCHIVE",
                target: `${res.deletedCount} arsip kedaluwarsa`,
                detail: `Dibersihkan manual: ${res.deletedTitles.slice(0, 5).join(", ")}.`
              });
              toast(`${res.deletedCount} arsip kedaluwarsa berhasil dibersihkan.`, "success");
            } else {
              toast("Tidak ada arsip kedaluwarsa.", "info");
            }
          }
        });
        break;
      }
      case "master-prev":
        state.masterPage = Math.max(1, state.masterPage - 1);
        render();
        break;
      case "master-next":
        state.masterPage += 1;
        render();
        break;
      case "print-berita-acara": {
        const s = state.sessions.find((x) => x.id === target.dataset.id) || getActiveSession();
        if (!s) return;
        const entries =
          s.id === state.selectedSessionId
            ? state.activeEntries
            : await fetchEntriesForSession(state.workspaceId, s.id);
        openBeritaAcaraPrintWindow(s, entries, state.workspaceTitle);
        break;
      }
      case "export-active-session": {
        const s = getActiveSession();
        if (!s) return;
        const fname = exportSessionExcel(s, state.activeEntries);
        logAudit({
          action: "EXPORT_EXCEL",
          category: "BACKUP",
          target: fname,
          detail: `Ekspor Excel sesi "${s.title}" (${state.activeEntries.length} baris).`
        });
        toast(`Excel diunduh: ${fname}`, "success");
        break;
      }
      case "export-session-by-id": {
        const s = state.sessions.find((x) => x.id === target.dataset.id);
        if (!s) return;
        toast(`Menyiapkan Excel "${s.title}"…`);
        const entries =
          s.id === state.selectedSessionId
            ? state.activeEntries
            : await fetchEntriesForSession(state.workspaceId, s.id);
        const fname = exportSessionExcel(s, entries);
        logAudit({
          action: "EXPORT_EXCEL",
          category: "BACKUP",
          target: fname,
          detail: `Ekspor Excel sesi "${s.title}" (${entries.length} baris).`
        });
        toast(`Excel diunduh: ${fname}`, "success");
        break;
      }
      case "export-all-sessions": {
        toast(`Menyiapkan laporan Excel ${state.sessions.length} sesi (paralel)…`);
        const map = new Map();
        await runWithConcurrency(state.sessions, 4, async (s) => {
          const rows = s.id === state.selectedSessionId
            ? state.activeEntries
            : await fetchEntriesForSession(state.workspaceId, s.id);
          map.set(s.id, rows);
        });
        const fname = exportAllSessionsExcel(state.sessions, map);
        logAudit({
          action: "EXPORT_EXCEL_ALL",
          category: "BACKUP",
          target: fname,
          detail: `Ekspor gabungan ${state.sessions.length} sesi.`
        });
        toast(`Excel gabungan diunduh: ${fname}`, "success");
        break;
      }
      case "toggle-loc-progress": {
        state.showAllLocProgress = !state.showAllLocProgress;
        render();
        break;
      }
      case "filter-loc-progress": {
        const wh = target.dataset.gudang || "";
        const loc = target.dataset.location || "";
        if (state.entryGudang === wh && state.entryLocation === loc) {
          state.entryGudang = "";
          state.entryLocation = "";
        } else {
          state.entryGudang = wh;
          state.entryLocation = loc;
        }
        state.entryLinesLimit = 100;
        state.entrySummaryLimit = 100;
        state.entryUncountedLimit = 100;
        render();
        break;
      }
      case "open-restore-backup": {
        openRestoreBackupModal();
        break;
      }
      case "backup-workspace-json": {
        toast("Menyiapkan backup lengkap workspace (paralel)…");
        const map = new Map();
        await runWithConcurrency(state.sessions, 4, async (s) => {
          const rows = s.id === state.selectedSessionId
            ? state.activeEntries
            : await fetchEntriesForSession(state.workspaceId, s.id);
          map.set(s.id, rows);
        });
        const fname = downloadWorkspaceBackupJson({
          workspaceTitle: state.workspaceTitle,
          masterItems: state.masterItems,
          sessions: state.sessions,
          entriesBySessionMap: map,
          members: state.members
        });
        logAudit({
          action: "BACKUP_EXPORT",
          category: "BACKUP",
          target: fname,
          detail: `${state.masterItems.length} master, ${state.sessions.length} sesi, ${state.members.length} akun tim.`
        });
        toast(`Backup berhasil diunduh: ${fname}`, "success");
        break;
      }
      case "download-master-template": {
        const fname = exportMasterTemplateExcel();
        toast(`Template diunduh: ${fname}`, "success");
        break;
      }
      case "export-master": {
        const fname = exportMasterDataExcel(state.masterItems);
        logAudit({
          action: "EXPORT_MASTER",
          category: "BACKUP",
          target: fname,
          detail: `Ekspor Master Data (${state.masterItems.length} item).`
        });
        toast(`Master Data diunduh: ${fname}`, "success");
        break;
      }
      case "label-master": {
        const m = state.masterItems.find((x) => x.id === target.dataset.id);
        if (m) openBarcodeLabelModal(m);
        break;
      }
      case "print-filtered-labels": {
        const items = getFilteredMasterItems();
        if (items.length === 0) return;
        openBatchPrintLabelsModal(items, `Label Barcode (${items.length} item filter)`);
        break;
      }
      case "print-all-labels": {
        if (state.masterItems.length === 0) return;
        openBatchPrintLabelsModal(state.masterItems, `Semua Label Barcode (${state.masterItems.length})`);
        break;
      }
      case "finish-session": {
        const s = state.sessions.find((x) => x.id === target.dataset.id);
        if (!s) return;
        openConfirmModal({
          title: "Tutup Sesi Opname?",
          message: `Sesi "${s.title}" akan ditandai SELESAI dan dikunci. Setelah ditutup, akun PIC tidak dapat mengubah atau menambah baris input lagi.`,
          confirmLabel: "Tutup Sesi",
          onConfirm: async () => {
            await finishSession(state.workspaceId, s.id);
            logAudit({
              action: "SESSION_FINISH",
              category: "SESSION",
              target: s.title,
              detail: "Status diubah menjadi SELESAI."
            });
            toast(`Sesi "${s.title}" berhasil ditutup (SELESAI).`, "success");
          }
        });
        break;
      }
      case "reopen-session": {
        const s = state.sessions.find((x) => x.id === target.dataset.id);
        if (!s) return;
        const creator = s.createdByEmail || "-";
        openConfirmModal({
          title: "Buka Kembali Sesi?",
          message: `Sesi "${s.title}" (dibuat oleh ${creator}) akan dikembalikan ke status DRAFT agar pembuat sesi dapat melanjutkan atau mengedit input kembali.`,
          confirmLabel: "Buka Kembali",
          onConfirm: async () => {
            await reopenSession(state.workspaceId, s.id);
            logAudit({
              action: "SESSION_REOPEN",
              category: "SESSION",
              target: s.title,
              detail: `Status dibuka kembali menjadi DRAFT (pembuat: ${creator}).`
            });
            toast(`Sesi "${s.title}" kembali menjadi DRAFT.`, "success");
          }
        });
        break;
      }
      case "delete-session": {
        const s = state.sessions.find((x) => x.id === target.dataset.id);
        if (!s) return;
        openSessionArchiveOrDeleteModal(s);
        break;
      }
      case "restore-archived-session": {
        const arc = state.archivedSessions.find((x) => x.id === target.dataset.id);
        if (!arc) return;
        openConfirmModal({
          title: "Pulihkan Sesi dari Arsip?",
          message: `Sesi "${arc.title}" (${arc.entryCount ?? 0} baris) akan dipulihkan ke Dashboard & Sesi sebagai DRAFT.`,
          confirmLabel: "Pulihkan Sesi",
          onConfirm: async () => {
            const res = await restoreArchivedSession(state.workspaceId, arc, state.user);
            await logAudit({
              action: "SESSION_RESTORE",
              category: "ARCHIVE",
              target: arc.title,
              detail: `Dipulihkan dari arsip (${res.entryCount} baris).`
            });
            state.selectedSessionId = res.sessionId;
            state.activeTab = "dashboard";
            attachEntryListener(res.sessionId);
            toast(`Sesi "${arc.title}" berhasil dipulihkan.`, "success");
          }
        });
        break;
      }
      case "delete-archived-session": {
        const arc = state.archivedSessions.find((x) => x.id === target.dataset.id);
        if (!arc) return;
        openTypedConfirmModal({
          title: "Hapus Permanen dari Arsip?",
          message: `Arsip "${arc.title}" beserta ${arc.entryCount ?? 0} barisnya akan dihapus PERMANEN.`,
          phrase: "HAPUS",
          confirmLabel: "Hapus Permanen",
          onConfirm: async () => {
            await permanentlyDeleteArchivedSession(state.workspaceId, arc.id);
            await logAudit({
              action: "ARCHIVE_DELETE_PERMANENT",
              category: "ARCHIVE",
              target: arc.title,
              detail: "Arsip sesi dihapus permanen."
            });
            toast(`Arsip "${arc.title}" dihapus permanen.`, "success");
          }
        });
        break;
      }
      case "delete-all-sessions": {
        const count = state.sessions.length;
        openTypedConfirmModal({
          title: "Hapus SEMUA Sesi Opname?",
          message: `PERINGATAN: Seluruh ${count} sesi opname beserta seluruh baris hitungannya akan dihapus PERMANEN (tidak masuk arsip).`,
          phrase: "HAPUS",
          confirmLabel: "Hapus Semua Sesi",
          onConfirm: async () => {
            await deleteAllSessions(state.workspaceId, state.sessions.map((s) => s.id));
            await logAudit({
              action: "SESSION_DELETE_ALL",
              category: "SESSION",
              target: `${count} sesi opname`,
              detail: "Penghapusan massal seluruh sesi opname."
            });
            toast("Seluruh sesi opname berhasil dihapus.", "success");
          }
        });
        break;
      }
      case "add-master":
        openMasterFormModal(null);
        break;
      case "edit-master": {
        const m = state.masterItems.find((x) => x.id === target.dataset.id);
        if (m) openMasterFormModal(m);
        break;
      }
      case "delete-master": {
        const m = state.masterItems.find((x) => x.id === target.dataset.id);
        if (!m) return;
        openConfirmModal({
          title: "Hapus Master Barang?",
          message: `Hapus "${m.description}" (${m.itemCode}) dari Master Data?`,
          confirmLabel: "Hapus",
          danger: true,
          onConfirm: async () => {
            await deleteMasterItem(state.workspaceId, m.id);
            state.selectedMasterIds.delete(m.id);
            logAudit({
              action: "MASTER_DELETE",
              category: "MASTER",
              target: m.itemCode,
              detail: `${m.description} dihapus.`
            });
            toast("Barang dihapus dari Master Data.", "success");
          }
        });
        break;
      }
      case "select-all-filtered-master": {
        getFilteredMasterItems().forEach((m) => state.selectedMasterIds.add(m.id));
        render();
        break;
      }
      case "clear-master-selection":
        state.selectedMasterIds.clear();
        render();
        break;
      case "delete-selected-master": {
        const ids = [...state.selectedMasterIds];
        if (ids.length === 0) return;
        openConfirmModal({
          title: `Hapus ${ids.length} Master Barang Terpilih?`,
          message: `Sebanyak ${ids.length} item yang dipilih akan dihapus permanen dari Master Data. Sesi opname yang sudah tersimpan tetap aman.`,
          confirmLabel: `Hapus (${ids.length})`,
          danger: true,
          onConfirm: async () => {
            await deleteAllMasterItems(state.workspaceId, ids);
            state.selectedMasterIds.clear();
            logAudit({
              action: "MASTER_DELETE_SELECTED",
              category: "MASTER",
              target: `${ids.length} item terpilih`,
              detail: `Menghapus ${ids.length} item master terpilih.`
            });
            toast(`${ids.length} barang terpilih berhasil dihapus dari Master Data.`, "success");
          }
        });
        break;
      }
      case "delete-all-master": {
        const count = state.masterItems.length;
        openTypedConfirmModal({
          title: "Hapus SEMUA Master Barang?",
          message: `PERINGATAN: Seluruh ${count} item di Master Data akan dihapus PERMANEN. Sesi opname yang sudah tersimpan tetap aman.`,
          phrase: "HAPUS",
          confirmLabel: "Hapus Semua Master",
          onConfirm: async () => {
            await deleteAllMasterItems(state.workspaceId, state.masterItems.map((m) => m.id));
            state.selectedMasterIds.clear();
            await logAudit({
              action: "MASTER_DELETE_ALL",
              category: "MASTER",
              target: `${count} master barang`,
              detail: "Penghapusan massal seluruh Master Data."
            });
            toast("Seluruh Master Data berhasil dihapus.", "success");
          }
        });
        break;
      }
      case "open-import-master":
        openImportMasterModal();
        break;
      case "add-member":
        openMemberFormModal(null);
        break;
      case "edit-member": {
        const mem = state.members.find((m) => m.email === target.dataset.id);
        if (mem) openMemberFormModal(mem);
        break;
      }
      case "delete-member": {
        const mem = state.members.find((m) => m.email === target.dataset.id);
        if (!mem) return;
        openConfirmModal({
          title: "Hapus Akun Anggota?",
          message: `Hapus akses "${mem.displayName}" (${mem.email}) dari workspace ini?`,
          confirmLabel: "Hapus Akun",
          danger: true,
          onConfirm: async () => {
            await removeWorkspaceMember(state.workspaceId, mem.email);
            logAudit({
              action: "MEMBER_REMOVE",
              category: "MEMBER",
              target: mem.email,
              detail: `Akses ${mem.displayName} (${mem.role}) dihapus.`
            });
            toast(`Akses ${mem.email} dihapus.`, "success");
          }
        });
        break;
      }
    }
  } catch (err) {
    toast(err.message || "Terjadi kesalahan.", "error");
  }
});

document.addEventListener("input", (e) => {
  const bind = e.target.dataset?.bind;
  if (!bind) return;
  state[bind] = e.target.value;
  if (bind === "masterSearch") state.masterPage = 1;
  if (bind === "entrySearch") {
    state.entryLinesLimit = 100;
    state.entrySummaryLimit = 100;
    state.entryUncountedLimit = 100;
  }
  if (bind === "sessionSearch" || bind === "entrySearch" || bind === "masterSearch" || bind === "auditSearch") {
    scheduleSearchRender();
  } else {
    render();
  }
});

document.addEventListener("change", (e) => {
  if (e.target.dataset?.selectMasterId) {
    const id = e.target.dataset.selectMasterId;
    if (e.target.checked) state.selectedMasterIds.add(id);
    else state.selectedMasterIds.delete(id);
    render();
    return;
  }
  if (e.target.dataset?.selectMasterPage) {
    const filtered = getFilteredMasterItems();
    const totalPages = Math.max(1, Math.ceil(filtered.length / 100));
    const page = Math.min(Math.max(1, state.masterPage), totalPages);
    const start = (page - 1) * 100;
    const pageItems = filtered.slice(start, start + 100);
    if (e.target.checked) {
      pageItems.forEach((m) => state.selectedMasterIds.add(m.id));
    } else {
      pageItems.forEach((m) => state.selectedMasterIds.delete(m.id));
    }
    render();
    return;
  }
  const bind = e.target.dataset?.bind;
  if (!bind) return;
  state[bind] = e.target.value;
  if (bind === "entryGudang") {
    state.entryLocation = "";
    state.entryLinesLimit = 100;
    state.entrySummaryLimit = 100;
    state.entryUncountedLimit = 100;
  }
  if (bind === "entryLocation" || bind === "entryCustomer" || bind === "entryStatusFilter") {
    state.entryLinesLimit = 100;
    state.entrySummaryLimit = 100;
    state.entryUncountedLimit = 100;
  }
  if (bind === "masterGudang") {
    state.masterLocation = "";
    state.masterPage = 1;
  }
  if (bind === "masterLocation" || bind === "masterCustomer" || bind === "masterSort") state.masterPage = 1;
  render();
});

// --- Boot ---

function registerServiceWorker() {
  if (!("serviceWorker" in navigator)) return;
  const host = window.location.hostname;
  const isLocal = host === "localhost" || host === "127.0.0.1";
  if (window.location.protocol !== "https:" && !isLocal) return;
  window.addEventListener("load", () => {
    navigator.serviceWorker.register("./sw.js").catch((err) => {
      console.warn("Service Worker dilewati:", err?.message || err);
    });
  });
}

async function boot() {
  registerServiceWorker();
  render();
  const cfg = await resolveFirebaseConfig();
  if (!cfg) {
    state.booting = false;
    state.needsConfig = true;
    render();
    return;
  }
  state.configMeta = cfg;
  try {
    const fb = await initFirebase(cfg);
    state.appCheckEnabled = Boolean(fb?.appCheckEnabled);
  } catch (err) {
    state.booting = false;
    state.needsConfig = true;
    state.authError = `Konfigurasi Firebase gagal dimuat: ${err.message}`;
    render();
    return;
  }

  subscribeAuth(async (user) => {
    cleanupSubscriptions();
    state.user = user;
    state.accessDenied = null;
    state.booting = false;

    if (!user) {
      stopIdleMonitor();
      render();
      return;
    }

    try {
      const access = await resolveAdminWorkspace(user);
      if (!access.allowed) {
        stopIdleMonitor();
        state.accessDenied = access.reason;
        render();
        return;
      }
      state.workspaceId = access.workspaceId;
      state.workspaceTitle = access.workspaceTitle;
      state.isDefaultAdmin = access.isDefaultAdmin;
      startIdleMonitor();
      startWorkspaceStreams();
      render();
    } catch (err) {
      stopIdleMonitor();
      state.accessDenied = `Gagal memverifikasi akses workspace: ${err.message}`;
      render();
    }
  });
}

function openRestoreBackupModal() {
  let parsedPayload = null;
  let selectedFileName = "";

  openModal({
    title: "Restore dari Backup JSON",
    bodyHtml: `
      <div style="display:flex;flex-direction:column;gap:12px;">
        <div class="hint-box">
          Mode aman: <strong>gabung / tambah baru</strong>. Master Data diperbarui berdasarkan kunci (Kode + Gudang + Lokasi), sedangkan Sesi Opname dipulihkan sebagai sesi baru sehingga data yang sudah ada tidak terhapus otomatis.
        </div>
        <div class="form-field">
          <label for="restore-json-input">Pilih File Backup (.json, maks. 10 MB)</label>
          <input class="input" id="restore-json-input" type="file" accept=".json,application/json" />
        </div>
        <div id="restore-json-preview"></div>
        <div id="restore-json-progress" style="display:none;flex-direction:column;gap:6px;">
          <div style="display:flex;justify-content:space-between;font-size:12px;">
            <span id="restore-json-status">Memulihkan data…</span>
            <strong class="mono" id="restore-json-pct">0%</strong>
          </div>
          <div class="progress"><div class="progress-fill" id="restore-json-bar" style="width:0%;"></div></div>
        </div>
      </div>
    `,
    footerHtml: `
      <button class="btn" id="restore-json-cancel" type="button">Batal</button>
      <button class="btn btn-primary" id="restore-json-confirm" type="button" disabled>Pulihkan Data</button>
    `
  });

  const input = document.getElementById("restore-json-input");
  const preview = document.getElementById("restore-json-preview");
  const confirmBtn = document.getElementById("restore-json-confirm");
  const cancelBtn = document.getElementById("restore-json-cancel");
  const progWrap = document.getElementById("restore-json-progress");
  const progStatus = document.getElementById("restore-json-status");
  const progPct = document.getElementById("restore-json-pct");
  const progBar = document.getElementById("restore-json-bar");

  cancelBtn?.addEventListener("click", closeModal);

  input?.addEventListener("change", async () => {
    parsedPayload = null;
    confirmBtn.disabled = true;
    const file = input.files?.[0];
    if (!file) {
      preview.innerHTML = "";
      return;
    }
    selectedFileName = file.name || "backup.json";
    preview.innerHTML = `<div class="helper-text">Memeriksa file backup…</div>`;
    try {
      const text = await file.text();
      parsedPayload = parseAndValidateBackupJson(text, file.size);
      preview.innerHTML = `
        <div class="auth-meta">
          <div>File: <strong>${esc(selectedFileName)}</strong></div>
          <div>Workspace asal: <strong>${esc(parsedPayload.workspaceTitle || "-")}</strong></div>
          <div>Master Data: <strong class="mono">${parsedPayload.masterItems.length} item</strong></div>
          <div>Sesi Opname: <strong class="mono">${parsedPayload.sessions.length} sesi</strong> (${parsedPayload.totalEntryCount} baris hitungan)</div>
        </div>
      `;
      confirmBtn.disabled = false;
    } catch (err) {
      preview.innerHTML = `<div class="error-box">${esc(err.message)}</div>`;
    }
  });

  confirmBtn?.addEventListener("click", async () => {
    if (!parsedPayload) return;
    confirmBtn.disabled = true;
    cancelBtn.disabled = true;
    input.disabled = true;
    progWrap.style.display = "flex";
    try {
      const res = await restoreWorkspaceBackup(
        state.workspaceId,
        state.user,
        parsedPayload,
        state.masterItems,
        (done, total, label) => {
          const pct = total > 0 ? Math.min(100, Math.round((done / total) * 100)) : 100;
          if (progStatus) progStatus.textContent = label || "Memulihkan…";
          if (progPct) progPct.textContent = `${pct}%`;
          if (progBar) progBar.style.width = `${pct}%`;
        }
      );
      logAudit({
        action: "RESTORE_BACKUP",
        category: "BACKUP",
        target: selectedFileName,
        detail: `${res.masterCreated} master baru, ${res.masterUpdated} diperbarui, ${res.sessionsRestored} sesi (${res.entriesRestored} baris) dipulihkan.`
      });
      closeModal();
      toast(
        `Restore selesai: ${res.masterCreated + res.masterUpdated} master & ${res.sessionsRestored} sesi dipulihkan.`,
        "success"
      );
    } catch (err) {
      confirmBtn.disabled = false;
      cancelBtn.disabled = false;
      input.disabled = false;
      toast(`Restore gagal: ${err.message}`, "error");
    }
  });
}

boot();
