/**
 * Application controller for StokOpname Web Admin.
 * Manages state, real-time Firestore subscriptions, user events, modals, and live toasts.
 */
import { DEFAULT_FIREBASE_META } from "../firebase-config.js";
import {
  exportAllSessionsExcel,
  exportMasterDataExcel,
  exportMasterTemplateExcel,
  exportSessionExcel,
  parseMasterFile
} from "./excel.js";
import {
  clearWebConfig,
  deleteAllMasterItems,
  deleteAllSessions,
  deleteMasterItem,
  deleteSessionWithEntries,
  fetchEntriesForSession,
  finishSession,
  getStoredWebConfig,
  importMasterItemsBatch,
  initFirebase,
  removeWorkspaceMember,
  reopenSession,
  resolveAdminWorkspace,
  resolveFirebaseConfig,
  saveMasterItem,
  saveWebConfig,
  saveWorkspaceMember,
  signInWithGoogle,
  signOutUser,
  subscribeAuth,
  subscribeMasterItems,
  subscribeMembers,
  subscribeSessionEntries,
  subscribeSessions
} from "./firebase-service.js";
import {
  renderAppShell,
  renderAuthScreen,
  renderDashboardView,
  renderDeniedScreen,
  renderMasterView,
  renderMembersView
} from "./ui-views.js";
import { esc, formatQty, parseInputQty } from "./utils.js";

const appRoot = document.getElementById("app");
const modalRoot = document.getElementById("modal-root");
const toastRoot = document.getElementById("toast-root");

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
  isFromCache: false,
  lastSyncAt: null,

  masterItems: [],
  sessions: [],
  members: [],

  selectedSessionId: null,
  activeEntries: [],
  entriesLoading: false,
  flashEntryIds: new Set(),

  sessionSearch: "",
  sessionStatusFilter: "ALL",
  entryViewMode: "lines",
  entrySearch: "",
  entryGudang: "",
  entryLocation: "",
  entryStatusFilter: "ALL",

  masterSearch: "",
  masterGudang: "",
  masterLocation: "",
  masterPage: 1
};

let unsubs = [];
let entriesUnsub = null;
let initialEntriesLoaded = false;

function cleanupSubscriptions() {
  unsubs.forEach((fn) => {
    try { fn(); } catch { /* noop */ }
  });
  unsubs = [];
  if (entriesUnsub) {
    try { entriesUnsub(); } catch { /* noop */ }
    entriesUnsub = null;
  }
}

function toast(message, type = "info") {
  const el = document.createElement("div");
  el.className = `toast ${type}`;
  el.textContent = message;
  toastRoot.appendChild(el);
  setTimeout(() => {
    el.remove();
  }, 4000);
}

function closeModal() {
  modalRoot.innerHTML = "";
}

function openModal({ title, bodyHtml, footerHtml, large = false }) {
  modalRoot.innerHTML = `
    <div class="modal-backdrop" data-modal-backdrop>
      <div class="modal ${large ? "modal-lg" : ""}" role="dialog" aria-modal="true">
        <div class="modal-header">
          <h3>${esc(title)}</h3>
          <button class="btn btn-sm" data-modal-close>Tutup</button>
        </div>
        <div class="modal-body">${bodyHtml}</div>
        ${footerHtml ? `<div class="modal-footer">${footerHtml}</div>` : ""}
      </div>
    </div>
  `;
}

function openConfirmModal({ title, message, confirmLabel = "Lanjutkan", danger = false, onConfirm }) {
  openModal({
    title,
    bodyHtml: `<p style="margin:0;color:var(--text-muted);">${esc(message)}</p>`,
    footerHtml: `
      <button class="btn" data-modal-close>Batal</button>
      <button class="btn ${danger ? "btn-danger" : "btn-primary"}" id="modal-confirm-btn">${esc(confirmLabel)}</button>
    `
  });
  document.getElementById("modal-confirm-btn")?.addEventListener("click", async () => {
    const btn = document.getElementById("modal-confirm-btn");
    if (btn) btn.disabled = true;
    try {
      await onConfirm();
      closeModal();
    } catch (err) {
      toast(err.message || "Gagal memproses tindakan.", "error");
      if (btn) btn.disabled = false;
    }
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
      : state.activeTab === "members"
      ? renderMembersView(state)
      : renderDashboardView(state);

  appRoot.innerHTML = renderAppShell(state, bodyHtml);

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
        state.isFromCache = fromCache;
        state.lastSyncAt = new Date();
        render();
      },
      (err) => toast(`Error Master Data: ${err.message}`, "error")
    )
  );

  unsubs.push(
    subscribeSessions(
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
      (err) => toast(`Error Sesi Opname: ${err.message}`, "error")
    )
  );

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
      <div class="field">
        <label>Messaging Sender ID</label>
        <input class="input mono" id="cfg-sender" value="${esc(existing.messagingSenderId || DEFAULT_FIREBASE_META.messagingSenderId)}" />
      </div>
    `,
    footerHtml: `
      <button class="btn btn-danger-outline" id="cfg-reset">Reset</button>
      <button class="btn" data-modal-close>Batal</button>
      <button class="btn btn-primary" id="cfg-save">Simpan &amp; Muat Ulang</button>
    `
  });

  document.getElementById("cfg-json")?.addEventListener("input", (e) => {
    try {
      const raw = e.target.value.trim();
      if (!raw.startsWith("{")) return;
      const parsed = JSON.parse(raw);
      if (parsed.apiKey) document.getElementById("cfg-apikey").value = parsed.apiKey;
      if (parsed.appId) document.getElementById("cfg-appid").value = parsed.appId;
      if (parsed.projectId) document.getElementById("cfg-project").value = parsed.projectId;
      if (parsed.authDomain) document.getElementById("cfg-auth").value = parsed.authDomain;
      if (parsed.messagingSenderId) document.getElementById("cfg-sender").value = parsed.messagingSenderId;
      if (parsed.databaseId) document.getElementById("cfg-db").value = parsed.databaseId;
    } catch { /* wait until valid JSON */ }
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
      messagingSenderId: document.getElementById("cfg-sender").value.trim()
    });
    window.location.reload();
  });
}

function openMasterFormModal(existing = null) {
  openModal({
    title: existing ? "Edit Master Barang" : "Tambah Master Barang",
    bodyHtml: `
      <div class="field-row">
        <div class="field">
          <label>Item Code *</label>
          <input class="input mono" id="m-code" maxlength="64" value="${esc(existing?.itemCode || "")}" />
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

  document.getElementById("m-save")?.addEventListener("click", async () => {
    const qtyVal = parseInputQty(document.getElementById("m-qty").value);
    if (qtyVal === null) {
      toast("Qty Sistem tidak valid.", "error");
      return;
    }
    const btn = document.getElementById("m-save");
    btn.disabled = true;
    try {
      await saveMasterItem(
        state.workspaceId,
        {
          itemCode: document.getElementById("m-code").value,
          description: document.getElementById("m-desc").value,
          um: document.getElementById("m-um").value,
          gudang: document.getElementById("m-gudang").value,
          location: document.getElementById("m-loc").value,
          qty: qtyVal
        },
        existing?.id || null
      );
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
        <code>Warehouse</code>, <code>Item</code>, <code>Description</code>, <code>U/M</code>, <code>Location</code>, <code>Location On Hand</code>.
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
  const target = e.target.closest("button, [data-modal-backdrop]");
  if (!target) return;

  if (target.hasAttribute("data-modal-backdrop") && e.target === target) {
    closeModal();
    return;
  }
  if (target.hasAttribute("data-modal-close")) {
    closeModal();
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

  if (target.dataset.selectSession) {
    state.selectedSessionId = target.dataset.selectSession;
    state.entryGudang = "";
    state.entryLocation = "";
    state.entrySearch = "";
    state.entryStatusFilter = "ALL";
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
        cleanupSubscriptions();
        await signOutUser();
        state.accessDenied = null;
        state.workspaceId = null;
        state.selectedSessionId = null;
        state.activeEntries = [];
        render();
        break;
      case "reset-entry-filters":
        state.entrySearch = "";
        state.entryGudang = "";
        state.entryLocation = "";
        state.entryStatusFilter = "ALL";
        render();
        break;
      case "reset-master-filters":
        state.masterSearch = "";
        state.masterGudang = "";
        state.masterLocation = "";
        state.masterPage = 1;
        render();
        break;
      case "master-prev":
        state.masterPage = Math.max(1, state.masterPage - 1);
        render();
        break;
      case "master-next":
        state.masterPage += 1;
        render();
        break;
      case "export-active-session": {
        const s = state.sessions.find((x) => x.id === state.selectedSessionId);
        if (!s) return;
        const fname = exportSessionExcel(s, state.activeEntries);
        toast(`Excel diunduh: ${fname}`, "success");
        break;
      }
      case "export-all-sessions": {
        toast("Menyiapkan laporan Excel seluruh sesi…");
        const map = new Map();
        for (const s of state.sessions) {
          map.set(s.id, await fetchEntriesForSession(state.workspaceId, s.id));
        }
        const fname = exportAllSessionsExcel(state.sessions, map);
        toast(`Excel gabungan diunduh: ${fname}`, "success");
        break;
      }
      case "download-master-template": {
        const fname = exportMasterTemplateExcel();
        toast(`Template diunduh: ${fname}`, "success");
        break;
      }
      case "export-master": {
        const fname = exportMasterDataExcel(state.masterItems);
        toast(`Master Data diunduh: ${fname}`, "success");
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
            toast(`Sesi "${s.title}" berhasil ditutup (SELESAI).`, "success");
          }
        });
        break;
      }
      case "reopen-session": {
        const s = state.sessions.find((x) => x.id === target.dataset.id);
        if (!s) return;
        openConfirmModal({
          title: "Buka Kembali Sesi?",
          message: `Sesi "${s.title}" akan dikembalikan ke status DRAFT agar dapat diedit kembali.`,
          confirmLabel: "Buka Kembali",
          onConfirm: async () => {
            await reopenSession(state.workspaceId, s.id);
            toast(`Sesi "${s.title}" kembali menjadi DRAFT.`, "success");
          }
        });
        break;
      }
      case "delete-session": {
        const s = state.sessions.find((x) => x.id === target.dataset.id);
        if (!s) return;
        openConfirmModal({
          title: "Hapus Sesi Opname?",
          message: `Sesi "${s.title}" beserta seluruh data hitungan di dalamnya akan dihapus permanen. Master Data dan akun tim tetap aman.`,
          confirmLabel: "Hapus Permanen",
          danger: true,
          onConfirm: async () => {
            await deleteSessionWithEntries(state.workspaceId, s.id);
            toast(`Sesi "${s.title}" dihapus.`, "success");
          }
        });
        break;
      }
      case "delete-all-sessions":
        openConfirmModal({
          title: "Hapus SEMUA Sesi Opname?",
          message: `Seluruh ${state.sessions.length} sesi opname beserta seluruh baris hitungannya akan dihapus permanen. Akun pengguna dan Master Data tidak terhapus.`,
          confirmLabel: "Hapus Semua Sesi",
          danger: true,
          onConfirm: async () => {
            await deleteAllSessions(state.workspaceId, state.sessions.map((s) => s.id));
            toast("Seluruh sesi opname berhasil dihapus.", "success");
          }
        });
        break;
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
            toast("Barang dihapus dari Master Data.", "success");
          }
        });
        break;
      }
      case "delete-all-master":
        openConfirmModal({
          title: "Hapus SEMUA Master Barang?",
          message: `Seluruh ${state.masterItems.length} item di Master Data akan dihapus permanen. Sesi opname yang sudah tersimpan tetap aman.`,
          confirmLabel: "Hapus Semua Master",
          danger: true,
          onConfirm: async () => {
            await deleteAllMasterItems(state.workspaceId, state.masterItems.map((m) => m.id));
            toast("Seluruh Master Data berhasil dihapus.", "success");
          }
        });
        break;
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
  render();
});

document.addEventListener("change", (e) => {
  const bind = e.target.dataset?.bind;
  if (!bind) return;
  state[bind] = e.target.value;
  if (bind === "entryGudang") state.entryLocation = "";
  if (bind === "masterGudang") {
    state.masterLocation = "";
    state.masterPage = 1;
  }
  if (bind === "masterLocation") state.masterPage = 1;
  render();
});

// --- Boot ---

async function boot() {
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
    await initFirebase(cfg);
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
      render();
      return;
    }

    try {
      const access = await resolveAdminWorkspace(user);
      if (!access.allowed) {
        state.accessDenied = access.reason;
        render();
        return;
      }
      state.workspaceId = access.workspaceId;
      state.workspaceTitle = access.workspaceTitle;
      state.isDefaultAdmin = access.isDefaultAdmin;
      startWorkspaceStreams();
      render();
    } catch (err) {
      state.accessDenied = `Gagal memverifikasi akses workspace: ${err.message}`;
      render();
    }
  });
}

boot();
