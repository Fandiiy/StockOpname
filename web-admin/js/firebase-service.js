/**
 * Real-time Firebase Auth & Firestore service for StokOpname Web Admin.
 * Connects to the EXACT SAME Firebase project and named Firestore database as the Android app.
 */
import { initializeApp, getApps } from "https://www.gstatic.com/firebasejs/11.6.0/firebase-app.js";
import {
  getAuth,
  GoogleAuthProvider,
  signInWithPopup,
  signOut,
  onAuthStateChanged,
  setPersistence,
  inMemoryPersistence
} from "https://www.gstatic.com/firebasejs/11.6.0/firebase-auth.js";
import {
  getFirestore,
  initializeFirestore,
  persistentLocalCache,
  persistentMultipleTabManager,
  collection,
  doc,
  getDoc,
  getDocs,
  setDoc,
  updateDoc,
  deleteDoc,
  onSnapshot,
  writeBatch,
  serverTimestamp,
  query,
  orderBy,
  limit,
  Timestamp
} from "https://www.gstatic.com/firebasejs/11.6.0/firebase-firestore.js";
import { DEFAULT_FIREBASE_META } from "../firebase-config.js";
import {
  clampQty,
  computeSessionCounts,
  computeVariance,
  generateUnlistedItemCode,
  isValidEmail,
  masterItemKey,
  normalizeCustomerForItem,
  todayIsoDate,
  toMillis,
  unlistedMasterItemId
} from "./utils.js?v=2.2.8";

const CONFIG_STORAGE_KEY = "stokopname_firebase_web_config";
const MAX_BATCH_OPS = 400;

let app = null;
let auth = null;
let db = null;
let activeDatabaseId = DEFAULT_FIREBASE_META.databaseId;

export function getStoredWebConfig() {
  try {
    const raw = localStorage.getItem(CONFIG_STORAGE_KEY);
    return raw ? JSON.parse(raw) : null;
  } catch {
    return null;
  }
}

export function saveWebConfig(cfg) {
  localStorage.setItem(CONFIG_STORAGE_KEY, JSON.stringify(cfg));
}

export function clearWebConfig() {
  localStorage.removeItem(CONFIG_STORAGE_KEY);
}

function isValidStoredConfig(stored) {
  if (!stored || typeof stored !== "object") return false;
  const apiKey = String(stored.apiKey || "").trim();
  const projectId = String(stored.projectId || "").trim();
  const appId = String(stored.appId || "").trim();
  if (!apiKey || !projectId || !appId) return false;
  if (!/^[a-z0-9-]+$/i.test(projectId)) return false;
  if (stored.authDomain && !/^[a-z0-9.-]+$/i.test(String(stored.authDomain).trim())) return false;
  return true;
}

export async function resolveFirebaseConfig() {
  // 1. Konfigurasi produksi di firebase-config.js SELALU menjadi prioritas utama
  //    agar browser bersama tidak bisa dialihkan melalui modifikasi localStorage.
  if (DEFAULT_FIREBASE_META.apiKey && DEFAULT_FIREBASE_META.appId) {
    return { ...DEFAULT_FIREBASE_META, source: "firebase-config.js" };
  }
  // 2. Konfigurasi otomatis dari Firebase Hosting
  try {
    const res = await fetch("/__/firebase/init.json", { cache: "no-store" });
    if (res.ok) {
      const json = await res.json();
      if (json?.apiKey && json?.projectId) {
        return {
          ...DEFAULT_FIREBASE_META,
          ...json,
          databaseId: DEFAULT_FIREBASE_META.databaseId,
          source: "hosting"
        };
      }
    }
  } catch {
    // Not on Firebase Hosting — fall through
  }
  // 3. Cadangan localStorage HANYA jika konfigurasi utama & Hosting tidak tersedia
  const stored = getStoredWebConfig();
  if (isValidStoredConfig(stored)) {
    return {
      ...DEFAULT_FIREBASE_META,
      ...stored,
      databaseId: stored.databaseId || DEFAULT_FIREBASE_META.databaseId,
      source: "localStorage"
    };
  }
  return null;
}

export async function initFirebase(config) {
  activeDatabaseId = config.databaseId || DEFAULT_FIREBASE_META.databaseId;
  app = getApps().length > 0
    ? getApps()[0]
    : initializeApp({
        apiKey: config.apiKey,
        authDomain: config.authDomain || `${config.projectId}.firebaseapp.com`,
        projectId: config.projectId,
        storageBucket: config.storageBucket || `${config.projectId}.firebasestorage.app`,
        messagingSenderId: config.messagingSenderId || "",
        appId: config.appId
      });
  auth = getAuth(app);
  // Force login ulang setiap kali halaman web diakses:
  // 1. Bersihkan sesi lama yang mungkin masih tersimpan di IndexedDB/localStorage.
  // 2. Gunakan inMemoryPersistence agar sesi baru tidak pernah disimpan permanen di browser.
  try {
    if (typeof auth.authStateReady === "function") {
      await auth.authStateReady();
    }
    await signOut(auth);
  } catch (err) {
    console.warn("Gagal membersihkan sesi auth lama:", err?.message || err);
  }
  try {
    await setPersistence(auth, inMemoryPersistence);
  } catch (err) {
    console.warn("Gagal mengatur persistence auth ke memory:", err?.message || err);
  }

  // Optional App Check (activates automatically once a reCAPTCHA v3 site key is configured)
  const siteKey = String(config.recaptchaSiteKey || "").trim();
  let appCheckEnabled = false;
  if (siteKey) {
    try {
      const { initializeAppCheck, ReCaptchaV3Provider } = await import(
        "https://www.gstatic.com/firebasejs/11.6.0/firebase-app-check.js"
      );
      initializeAppCheck(app, {
        provider: new ReCaptchaV3Provider(siteKey),
        isTokenAutoRefreshEnabled: true
      });
      appCheckEnabled = true;
    } catch (err) {
      console.warn("Firebase App Check dilewati:", err?.message || err);
    }
  }

  try {
    db = initializeFirestore(
      app,
      {
        localCache: persistentLocalCache({
          tabManager: persistentMultipleTabManager()
        })
      },
      activeDatabaseId
    );
  } catch {
    // Fallback cleanly if IndexedDB is blocked or Firestore was already initialized
    db = getFirestore(app, activeDatabaseId);
  }
  return { app, auth, db, databaseId: activeDatabaseId, appCheckEnabled };
}

export function subscribeAuth(cb) {
  return onAuthStateChanged(auth, cb);
}

export async function signInWithGoogle() {
  const provider = new GoogleAuthProvider();
  provider.setCustomParameters({ prompt: "select_account" });
  const cred = await signInWithPopup(auth, provider);
  return cred.user;
}

export async function signOutUser() {
  if (auth) await signOut(auth);
}

export function isDefaultAdminEmail(email) {
  return String(email || "").trim().toLowerCase() === DEFAULT_FIREBASE_META.defaultAdminEmail.toLowerCase();
}

/**
 * Resolves the shared primary workspace and verifies Admin authority.
 * Returns { allowed, role, workspaceId, workspaceTitle, isDefaultAdmin, reason }.
 */
export async function resolveAdminWorkspace(user) {
  const email = String(user?.email || "").trim().toLowerCase();
  const isDefault = isDefaultAdminEmail(email);

  const primaryRef = doc(db, "app_config", "primary_workspace");
  const primarySnap = await getDoc(primaryRef);

  if (isDefault) {
    if (!primarySnap.exists()) {
      await setDoc(primaryRef, {
        workspaceId: user.uid,
        workspaceTitle: "Gudang Utama",
        updatedAt: serverTimestamp()
      });
      return {
        allowed: true,
        role: "ADMIN",
        isDefaultAdmin: true,
        workspaceId: user.uid,
        workspaceTitle: "Gudang Utama"
      };
    }
    const data = primarySnap.data();
    return {
      allowed: true,
      role: "ADMIN",
      isDefaultAdmin: true,
      workspaceId: data.workspaceId,
      workspaceTitle: data.workspaceTitle || "Gudang Utama"
    };
  }

  // Non-default account: check primary workspace membership first
  let workspaceId = primarySnap.exists() ? primarySnap.data().workspaceId : null;
  let workspaceTitle = primarySnap.exists() ? (primarySnap.data().workspaceTitle || "Gudang Utama") : "Gudang Utama";

  if (!workspaceId) {
    // Fallback to member_invites lookup
    const invitesSnap = await getDocs(collection(db, "member_invites", email, "workspaces"));
    const adminInvite = invitesSnap.docs
      .map((d) => ({ id: d.id, ...d.data() }))
      .find((inv) => inv.role === "ADMIN");
    if (!adminInvite) {
      return {
        allowed: false,
        role: invitesSnap.empty ? "NONE" : "PIC",
        reason: invitesSnap.empty
          ? "Akun Google ini belum terdaftar sebagai anggota workspace. Minta Admin Utama menambahkan email Anda."
          : "Akun ini terdaftar sebagai PIC. Dashboard Web hanya dapat diakses oleh akun Admin; silakan gunakan aplikasi Android untuk input opname."
      };
    }
    workspaceId = adminInvite.workspaceId;
    workspaceTitle = adminInvite.workspaceTitle || "Gudang Utama";
  }

  const memberSnap = await getDoc(doc(db, "users", workspaceId, "members", email));
  if (!memberSnap.exists()) {
    return {
      allowed: false,
      role: "NONE",
      reason: "Akun Google ini belum terdaftar pada workspace utama. Minta Admin Utama menambahkan email Anda di menu Akun Tim."
    };
  }
  const member = memberSnap.data();
  if (member.role !== "ADMIN") {
    return {
      allowed: false,
      role: "PIC",
      reason: "Akun ini terdaftar sebagai PIC. Dashboard Web Admin hanya untuk akun Admin; silakan gunakan aplikasi Android untuk proses opname."
    };
  }
  return {
    allowed: true,
    role: "ADMIN",
    isDefaultAdmin: false,
    workspaceId,
    workspaceTitle: member.workspaceTitle || workspaceTitle
  };
}

// --- Real-time Subscriptions ---

export function subscribeMasterItems(workspaceId, onData, onError) {
  const q = query(collection(db, "users", workspaceId, "master_items"), orderBy("itemCode", "asc"));
  return onSnapshot(
    q,
    (snap) => {
      const items = snap.docs.map((d) => ({ id: d.id, ...d.data() }));
      onData(items, snap.metadata.fromCache);
    },
    onError
  );
}

export function subscribeSessions(workspaceId, onData, onError, maxSessions = 0) {
  const baseCol = collection(db, "users", workspaceId, "opname_sessions");
  const q = maxSessions > 0
    ? query(baseCol, orderBy("createdAt", "desc"), limit(maxSessions))
    : query(baseCol, orderBy("createdAt", "desc"));
  return onSnapshot(
    q,
    (snap) => {
      const items = snap.docs.map((d) => ({ id: d.id, ...d.data() }));
      onData(items, snap.metadata.fromCache);
    },
    onError
  );
}

export function subscribeSessionEntries(workspaceId, sessionId, onData, onError) {
  const q = query(
    collection(db, "users", workspaceId, "opname_sessions", sessionId, "entries"),
    orderBy("updatedAt", "desc")
  );
  return onSnapshot(
    q,
    (snap) => {
      const items = snap.docs.map((d) => ({ id: d.id, ...d.data() }));
      const changedIds = new Set();
      snap.docChanges().forEach((ch) => {
        if (ch.type === "added" || ch.type === "modified") changedIds.add(ch.doc.id);
      });
      onData(items, changedIds, snap.metadata.fromCache);
    },
    onError
  );
}

export function subscribeMembers(workspaceId, onData, onError) {
  const q = query(collection(db, "users", workspaceId, "members"), orderBy("email", "asc"));
  return onSnapshot(
    q,
    (snap) => {
      const items = snap.docs.map((d) => ({ id: d.id, ...d.data() }));
      onData(items);
    },
    onError
  );
}

export async function fetchEntriesForSession(workspaceId, sessionId) {
  const snap = await getDocs(collection(db, "users", workspaceId, "opname_sessions", sessionId, "entries"));
  return snap.docs.map((d) => ({ id: d.id, ...d.data() }));
}

export function subscribeAuditLogs(workspaceId, onData, onError) {
  const q = query(
    collection(db, "users", workspaceId, "audit_logs"),
    orderBy("createdAt", "desc"),
    limit(200)
  );
  return onSnapshot(
    q,
    (snap) => {
      onData(snap.docs.map((d) => ({ id: d.id, ...d.data() })));
    },
    onError
  );
}

export function subscribeArchivedSessions(workspaceId, onData, onError) {
  const q = query(
    collection(db, "users", workspaceId, "archived_sessions"),
    orderBy("archivedAt", "desc"),
    limit(100)
  );
  return onSnapshot(
    q,
    (snap) => {
      onData(snap.docs.map((d) => ({ id: d.id, ...d.data() })));
    },
    onError
  );
}

export async function recordAuditLog(workspaceId, currentUser, isDefaultAdmin, { action, category, target = "", detail = "" }) {
  try {
    const actorEmail = String(currentUser?.email || "").trim().toLowerCase();
    if (!workspaceId || !actorEmail) return;
    const logRef = doc(db, "users", workspaceId, "audit_logs", buildSafeId("log"));
    await setDoc(logRef, {
      action: String(action || "ACTION").trim().slice(0, 60),
      category: String(category || "SESSION").trim().slice(0, 20),
      target: String(target || "").trim().slice(0, 160),
      detail: String(detail || "").trim().slice(0, 400),
      actorEmail,
      actorRole: isDefaultAdmin ? "ADMIN_UTAMA" : "CO_ADMIN",
      createdAt: serverTimestamp()
    });
  } catch (err) {
    console.warn("Gagal mencatat audit log:", err?.message || err);
  }
}

// --- Workspace Config ---

export async function updateWorkspaceTitle(workspaceId, newTitle) {
  const cleanTitle = String(newTitle || "").trim().slice(0, 100);
  if (!cleanTitle) throw new Error("Nama workspace wajib diisi.");
  await setDoc(doc(db, "app_config", "primary_workspace"), {
    workspaceId,
    workspaceTitle: cleanTitle,
    updatedAt: serverTimestamp()
  });
  return cleanTitle;
}

// --- Session Actions (matching firestore.rules 1:1) ---

function sanitizeSessionDraft(draft) {
  const dateRaw = String(draft.sessionDate || todayIsoDate()).trim();
  const sessionDate = /^\d{4}-\d{2}-\d{2}$/.test(dateRaw) ? dateRaw : todayIsoDate();
  const title = String(draft.title || "").trim().slice(0, 100);
  const warehouse = String(draft.warehouse || "").trim().slice(0, 80);
  const picCounter = String(draft.picCounter || "").trim().slice(0, 80);
  const picChecker = String(draft.picChecker || "").trim().slice(0, 80);
  const notes = String(draft.notes || "").trim().slice(0, 400);

  if (!title) throw new Error("Judul sesi opname wajib diisi.");
  if (!picCounter) throw new Error("Nama PIC Counter wajib diisi.");
  if (!picChecker) throw new Error("Nama PIC Checker wajib diisi.");
  return { sessionDate, title, warehouse, picCounter, picChecker, notes };
}

export async function createOpnameSession(workspaceId, currentUser, draft) {
  const clean = sanitizeSessionDraft(draft);
  const email = String(currentUser?.email || "").trim().toLowerCase();
  if (!email) throw new Error("Email pengguna tidak valid.");

  const sessionId = buildSafeId("se");
  const ref = doc(db, "users", workspaceId, "opname_sessions", sessionId);
  await setDoc(ref, {
    ...clean,
    status: "DRAFT",
    totalItems: 0,
    matchedItems: 0,
    varianceItems: 0,
    createdByRole: "ADMIN",
    createdByEmail: email,
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp()
  });
  return sessionId;
}

export async function updateOpnameSession(workspaceId, sessionId, draft) {
  const clean = sanitizeSessionDraft(draft);
  await updateDoc(doc(db, "users", workspaceId, "opname_sessions", sessionId), {
    ...clean,
    updatedAt: serverTimestamp()
  });
}

export async function addMasterEntry(
  workspaceId,
  sessionId,
  masterItem,
  actualQty,
  note,
  currentEntries = [],
  customer = masterItem.customer
) {
  const systemQty = clampQty(masterItem.qty);
  const clampedActual = clampQty(actualQty);
  const variance = computeVariance(clampedActual, systemQty);
  const entryId = buildSafeId("en");
  const cleanNote = String(note || "").trim().slice(0, 240);
  const location = String(masterItem.location || "").trim().slice(0, 60);
  const gudang = String(masterItem.gudang || "").trim().slice(0, 80);

  const entryPayload = {
    masterItemId: String(masterItem.id || "").trim(),
    itemCode: String(masterItem.itemCode || "").trim().slice(0, 64),
    description: String(masterItem.description || "").trim().slice(0, 160),
    um: String(masterItem.um || "Pcs").trim().slice(0, 24) || "Pcs",
    location,
    gudang,
    customer: normalizeCustomerForItem(gudang, location, customer),
    systemQty,
    actualQty: clampedActual,
    variance,
    note: cleanNote
  };

  if (!entryPayload.masterItemId || !entryPayload.itemCode || !entryPayload.description) {
    throw new Error("Data master barang tidak lengkap.");
  }

  const now = new Date();
  const nextEntries = [
    ...currentEntries,
    { ...entryPayload, id: entryId, countedAt: now, updatedAt: now }
  ];
  const counts = computeSessionCounts(nextEntries);

  const batch = writeBatch(db);
  batch.set(doc(db, "users", workspaceId, "opname_sessions", sessionId, "entries", entryId), {
    ...entryPayload,
    countedAt: serverTimestamp(),
    updatedAt: serverTimestamp()
  });
  batch.update(doc(db, "users", workspaceId, "opname_sessions", sessionId), {
    totalItems: counts.totalItems,
    matchedItems: counts.matchedItems,
    varianceItems: counts.varianceItems,
    updatedAt: serverTimestamp()
  });
  await batch.commit();
  return entryId;
}

export async function addUnlistedEntry(workspaceId, sessionId, draft, currentEntries = []) {
  const description = String(draft.description || "").trim().slice(0, 160);
  if (!description) throw new Error("Deskripsi barang temuan wajib diisi.");

  const rawCode = String(draft.itemCode || "").trim();
  const itemCode = (rawCode || generateUnlistedItemCode(description)).slice(0, 64);
  const um = String(draft.um || "Pcs").trim().slice(0, 24) || "Pcs";
  const gudang = String(draft.gudang || "").trim().slice(0, 80);
  const location = String(draft.location || "").trim().slice(0, 60);
  const actualQty = clampQty(draft.actualQty);
  const note = String(draft.note || "").trim().slice(0, 240);

  const masterItemId = await unlistedMasterItemId(itemCode, gudang, location);
  const entryId = buildSafeId("en");

  const entryPayload = {
    masterItemId,
    itemCode,
    description,
    um,
    location,
    gudang,
    customer: normalizeCustomerForItem(gudang, location, draft.customer),
    systemQty: 0,
    actualQty,
    variance: computeVariance(actualQty, 0),
    note,
    unlisted: true
  };

  const now = new Date();
  const nextEntries = [
    ...currentEntries,
    { ...entryPayload, id: entryId, countedAt: now, updatedAt: now }
  ];
  const counts = computeSessionCounts(nextEntries);

  const batch = writeBatch(db);
  batch.set(doc(db, "users", workspaceId, "opname_sessions", sessionId, "entries", entryId), {
    ...entryPayload,
    countedAt: serverTimestamp(),
    updatedAt: serverTimestamp()
  });
  batch.update(doc(db, "users", workspaceId, "opname_sessions", sessionId), {
    totalItems: counts.totalItems,
    matchedItems: counts.matchedItems,
    varianceItems: counts.varianceItems,
    updatedAt: serverTimestamp()
  });
  await batch.commit();
  return { entryId, itemCode };
}

export async function updateOpnameEntry(
  workspaceId,
  sessionId,
  entry,
  newActualQty,
  newNote,
  currentEntries = [],
  newCustomer = entry.customer
) {
  const clampedActual = clampQty(newActualQty);
  const sysQty = entry.unlisted ? 0 : clampQty(entry.systemQty);
  const variance = computeVariance(clampedActual, sysQty);
  const cleanNote = String(newNote ?? entry.note ?? "").trim().slice(0, 240);
  const cleanCustomer = normalizeCustomerForItem(entry.gudang, entry.location, newCustomer);

  const now = new Date();
  const nextEntries = currentEntries.map((e) =>
    e.id === entry.id
      ? { ...e, actualQty: clampedActual, variance, note: cleanNote, customer: cleanCustomer, updatedAt: now }
      : e
  );
  const counts = computeSessionCounts(nextEntries);

  const batch = writeBatch(db);
  batch.update(doc(db, "users", workspaceId, "opname_sessions", sessionId, "entries", entry.id), {
    actualQty: clampedActual,
    variance,
    note: cleanNote,
    customer: cleanCustomer,
    updatedAt: serverTimestamp()
  });
  batch.update(doc(db, "users", workspaceId, "opname_sessions", sessionId), {
    totalItems: counts.totalItems,
    matchedItems: counts.matchedItems,
    varianceItems: counts.varianceItems,
    updatedAt: serverTimestamp()
  });
  await batch.commit();
}

export async function deleteOpnameEntry(workspaceId, sessionId, entryId, currentEntries = []) {
  const nextEntries = currentEntries.filter((e) => e.id !== entryId);
  const counts = computeSessionCounts(nextEntries);

  const batch = writeBatch(db);
  batch.delete(doc(db, "users", workspaceId, "opname_sessions", sessionId, "entries", entryId));
  batch.update(doc(db, "users", workspaceId, "opname_sessions", sessionId), {
    totalItems: counts.totalItems,
    matchedItems: counts.matchedItems,
    varianceItems: counts.varianceItems,
    updatedAt: serverTimestamp()
  });
  await batch.commit();
}

export async function finishSession(workspaceId, sessionId) {
  await updateDoc(doc(db, "users", workspaceId, "opname_sessions", sessionId), {
    status: "SELESAI",
    updatedAt: serverTimestamp()
  });
}

export async function reopenSession(workspaceId, sessionId) {
  await updateDoc(doc(db, "users", workspaceId, "opname_sessions", sessionId), {
    status: "DRAFT",
    updatedAt: serverTimestamp()
  });
}

export async function deleteSessionWithEntries(workspaceId, sessionId) {
  const entriesSnap = await getDocs(collection(db, "users", workspaceId, "opname_sessions", sessionId, "entries"));
  const refs = entriesSnap.docs.map((d) => d.ref);
  refs.push(doc(db, "users", workspaceId, "opname_sessions", sessionId));
  await commitDeletesInChunks(refs);
}

export async function deleteAllSessions(workspaceId, sessionIds, onProgress) {
  let done = 0;
  for (const sid of sessionIds) {
    await deleteSessionWithEntries(workspaceId, sid);
    done++;
    onProgress?.(done, sessionIds.length);
  }
}

// --- Soft Delete / Arsip Sesi (30 Hari) ---

function buildArchivedEntryPayload(raw) {
  const sysQty = raw.unlisted ? 0 : clampQty(raw.systemQty);
  const actQty = clampQty(raw.actualQty);
  const payload = {
    masterItemId: String(raw.masterItemId || buildSafeId("mi")).trim().slice(0, 128),
    itemCode: String(raw.itemCode || "-").trim().slice(0, 64),
    description: String(raw.description || "-").trim().slice(0, 160),
    um: String(raw.um || "Pcs").trim().slice(0, 24) || "Pcs",
    location: String(raw.location || "").trim().slice(0, 60),
    gudang: String(raw.gudang || "").trim().slice(0, 80),
    customer: normalizeCustomerForItem(raw.gudang, raw.location, raw.customer),
    systemQty: sysQty,
    actualQty: actQty,
    variance: computeVariance(actQty, sysQty),
    note: String(raw.note || "").trim().slice(0, 240),
    countedAt: raw.countedAt || serverTimestamp(),
    updatedAt: raw.updatedAt || serverTimestamp()
  };
  if (typeof raw.unlisted === "boolean") {
    payload.unlisted = raw.unlisted;
  }
  return payload;
}

export async function archiveSessionWithEntries(workspaceId, session, currentUser) {
  const entriesSnap = await getDocs(collection(db, "users", workspaceId, "opname_sessions", session.id, "entries"));
  const entries = entriesSnap.docs.map((d) => ({ id: d.id, ...d.data() }));
  const archiveId = buildSafeId("arc");
  const archivedByEmail = String(currentUser?.email || "").trim().toLowerCase().slice(0, 120);
  const expiresAt = Timestamp.fromMillis(Date.now() + 30 * 24 * 60 * 60 * 1000);
  const counts = computeSessionCounts(entries);

  const archiveRef = doc(db, "users", workspaceId, "archived_sessions", archiveId);
  await setDoc(archiveRef, {
    originalSessionId: String(session.id || buildSafeId("se")).slice(0, 128),
    sessionDate: /^\d{4}-\d{2}-\d{2}$/.test(String(session.sessionDate || "")) ? session.sessionDate : todayIsoDate(),
    title: String(session.title || "Sesi Opname").trim().slice(0, 100),
    warehouse: String(session.warehouse || "").trim().slice(0, 80),
    picCounter: String(session.picCounter || "-").trim().slice(0, 80),
    picChecker: String(session.picChecker || "-").trim().slice(0, 80),
    notes: String(session.notes || "").trim().slice(0, 400),
    status: session.status === "SELESAI" ? "SELESAI" : "DRAFT",
    totalItems: Math.max(0, Math.round(counts.totalItems)),
    matchedItems: Math.max(0, Math.round(counts.matchedItems)),
    varianceItems: Math.max(0, Math.round(counts.varianceItems)),
    createdByRole: session.createdByRole === "PIC" ? "PIC" : "ADMIN",
    createdByEmail: String(session.createdByEmail || archivedByEmail).trim().toLowerCase().slice(0, 120),
    entryCount: entries.length,
    archivedByEmail,
    archivedAt: serverTimestamp(),
    expiresAt
  });

  // Copy entries in safe batches
  for (let i = 0; i < entries.length; i += MAX_BATCH_OPS) {
    const chunk = entries.slice(i, i + MAX_BATCH_OPS);
    const batch = writeBatch(db);
    chunk.forEach((entry) => {
      const eRef = doc(db, "users", workspaceId, "archived_sessions", archiveId, "entries", String(entry.id || buildSafeId("en")));
      batch.set(eRef, buildArchivedEntryPayload(entry));
    });
    await batch.commit();
  }

  // Delete original entries + session
  const refsToDelete = entriesSnap.docs.map((d) => d.ref);
  refsToDelete.push(doc(db, "users", workspaceId, "opname_sessions", session.id));
  await commitDeletesInChunks(refsToDelete);
  return { archiveId, entryCount: entries.length };
}

export async function restoreArchivedSession(workspaceId, archiveDoc, currentUser) {
  const email = String(currentUser?.email || "").trim().toLowerCase();
  const entriesSnap = await getDocs(collection(db, "users", workspaceId, "archived_sessions", archiveDoc.id, "entries"));
  const entries = entriesSnap.docs.map((d) => ({ id: d.id, ...d.data() }));
  const counts = computeSessionCounts(entries);

  const newSessionId = buildSafeId("se");
  const noteBase = String(archiveDoc.notes || "").trim();
  const origCreator = String(archiveDoc.createdByEmail || "").trim().toLowerCase();
  const restoredNote = origCreator && origCreator !== email
    ? `${noteBase ? noteBase + " | " : ""}[Dipulihkan — pembuat asli: ${origCreator}]`.slice(0, 400)
    : noteBase.slice(0, 400);

  await setDoc(doc(db, "users", workspaceId, "opname_sessions", newSessionId), {
    sessionDate: /^\d{4}-\d{2}-\d{2}$/.test(String(archiveDoc.sessionDate || "")) ? archiveDoc.sessionDate : todayIsoDate(),
    title: String(archiveDoc.title || "Sesi Dipulihkan").trim().slice(0, 100),
    warehouse: String(archiveDoc.warehouse || "").trim().slice(0, 80),
    picCounter: String(archiveDoc.picCounter || "-").trim().slice(0, 80),
    picChecker: String(archiveDoc.picChecker || "-").trim().slice(0, 80),
    notes: restoredNote,
    status: "DRAFT",
    totalItems: Math.max(0, Math.round(counts.totalItems)),
    matchedItems: Math.max(0, Math.round(counts.matchedItems)),
    varianceItems: Math.max(0, Math.round(counts.varianceItems)),
    createdByRole: "ADMIN",
    createdByEmail: email,
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp()
  });

  for (let i = 0; i < entries.length; i += MAX_BATCH_OPS) {
    const chunk = entries.slice(i, i + MAX_BATCH_OPS);
    const batch = writeBatch(db);
    chunk.forEach((entry) => {
      const targetRef = doc(db, "users", workspaceId, "opname_sessions", newSessionId, "entries", String(entry.id || buildSafeId("en")));
      batch.set(targetRef, {
        ...buildArchivedEntryPayload(entry),
        countedAt: serverTimestamp(),
        updatedAt: serverTimestamp()
      });
    });
    await batch.commit();
  }

  // Delete archived snapshot
  const refsToDelete = entriesSnap.docs.map((d) => d.ref);
  refsToDelete.push(doc(db, "users", workspaceId, "archived_sessions", archiveDoc.id));
  await commitDeletesInChunks(refsToDelete);
  return { sessionId: newSessionId, entryCount: entries.length };
}

export async function permanentlyDeleteArchivedSession(workspaceId, archiveId) {
  const entriesSnap = await getDocs(collection(db, "users", workspaceId, "archived_sessions", archiveId, "entries"));
  const refs = entriesSnap.docs.map((d) => d.ref);
  refs.push(doc(db, "users", workspaceId, "archived_sessions", archiveId));
  await commitDeletesInChunks(refs);
}

export async function cleanupExpiredArchives(workspaceId, archivedSessions) {
  const nowMs = Date.now();
  const expired = (archivedSessions || []).filter((a) => {
    const expMs = toMillis(a.expiresAt);
    return expMs > 0 && expMs <= nowMs;
  });
  const deletedTitles = [];
  for (const arc of expired) {
    await permanentlyDeleteArchivedSession(workspaceId, arc.id);
    deletedTitles.push(arc.title || arc.id);
  }
  return { deletedCount: deletedTitles.length, deletedTitles };
}

// --- Master Data CRUD & Batch Import ---

function buildSafeId(prefix = "m") {
  const rand = Math.random().toString(36).slice(2, 10);
  return `${prefix}_${Date.now().toString(36)}_${rand}`;
}

export async function saveMasterItem(workspaceId, draft, existingId = null) {
  const gudang = String(draft.gudang || "").trim().slice(0, 80);
  const location = String(draft.location || "").trim().slice(0, 60);
  const clean = {
    itemCode: String(draft.itemCode || "").trim().slice(0, 64),
    description: String(draft.description || "").trim().slice(0, 160),
    um: String(draft.um || "Pcs").trim().slice(0, 24) || "Pcs",
    gudang,
    location,
    customer: normalizeCustomerForItem(gudang, location, draft.customer),
    qty: clampQty(draft.qty)
  };
  if (!clean.itemCode || !clean.description) {
    throw new Error("Item Code dan Description wajib diisi.");
  }
  if (existingId) {
    await updateDoc(doc(db, "users", workspaceId, "master_items", existingId), {
      ...clean,
      updatedAt: serverTimestamp()
    });
    return existingId;
  }
  const ref = doc(db, "users", workspaceId, "master_items", buildSafeId("mi"));
  await setDoc(ref, {
    ...clean,
    createdAt: serverTimestamp(),
    updatedAt: serverTimestamp()
  });
  return ref.id;
}

export async function deleteMasterItem(workspaceId, itemId) {
  await deleteDoc(doc(db, "users", workspaceId, "master_items", itemId));
}

export async function deleteAllMasterItems(workspaceId, itemIds, onProgress) {
  const refs = itemIds.map((id) => doc(db, "users", workspaceId, "master_items", id));
  await commitDeletesInChunks(refs, onProgress);
}

export async function importMasterItemsBatch(workspaceId, importedItems, existingItems, onProgress) {
  const existingByKey = new Map();
  existingItems.forEach((m) => {
    existingByKey.set(masterItemKey(m.itemCode, m.gudang, m.location), m.id);
  });

  let created = 0;
  let updated = 0;
  let processed = 0;

  for (let i = 0; i < importedItems.length; i += MAX_BATCH_OPS) {
    const chunk = importedItems.slice(i, i + MAX_BATCH_OPS);
    const batch = writeBatch(db);
    chunk.forEach((item) => {
      const gudang = String(item.gudang || "").trim().slice(0, 80);
      const location = String(item.location || "").trim().slice(0, 60);
      const clean = {
        itemCode: String(item.itemCode || "").trim().slice(0, 64),
        description: String(item.description || "").trim().slice(0, 160),
        um: String(item.um || "Pcs").trim().slice(0, 24) || "Pcs",
        gudang,
        location,
        customer: normalizeCustomerForItem(gudang, location, item.customer),
        qty: clampQty(item.qty)
      };
      const key = masterItemKey(clean.itemCode, clean.gudang, clean.location);
      const existingId = existingByKey.get(key);
      if (existingId) {
        batch.update(doc(db, "users", workspaceId, "master_items", existingId), {
          ...clean,
          updatedAt: serverTimestamp()
        });
        updated++;
      } else {
        const newRef = doc(db, "users", workspaceId, "master_items", buildSafeId("mi"));
        batch.set(newRef, {
          ...clean,
          createdAt: serverTimestamp(),
          updatedAt: serverTimestamp()
        });
        created++;
      }
    });
    await batch.commit();
    processed += chunk.length;
    onProgress?.(processed, importedItems.length);
  }
  return { created, updated };
}

// --- Members Management (Admin & PIC) ---

export async function saveWorkspaceMember(workspaceId, workspaceTitle, currentUser, draft, isEdit = false) {
  const email = String(draft.email || "").trim().toLowerCase();
  const displayName = String(draft.displayName || "").trim().slice(0, 80);
  const role = draft.role === "ADMIN" ? "ADMIN" : "PIC";
  const safeTitle = String(workspaceTitle || "Gudang Utama").trim().slice(0, 100);

  if (!isValidEmail(email)) throw new Error("Format email Google tidak valid.");
  if (!displayName) throw new Error("Nama / label akun wajib diisi.");
  if (isDefaultAdminEmail(email) && role !== "ADMIN") {
    throw new Error("Role Admin Utama tidak dapat diturunkan.");
  }

  const batch = writeBatch(db);
  const memberRef = doc(db, "users", workspaceId, "members", email);
  const inviteRef = doc(db, "member_invites", email, "workspaces", workspaceId);

  if (isEdit) {
    batch.update(memberRef, {
      displayName,
      role,
      workspaceTitle: safeTitle,
      updatedAt: serverTimestamp()
    });
    const invSnap = await getDoc(inviteRef);
    if (invSnap.exists()) {
      batch.update(inviteRef, {
        workspaceTitle: safeTitle,
        ownerEmail: DEFAULT_FIREBASE_META.defaultAdminEmail,
        role,
        updatedAt: serverTimestamp()
      });
    } else {
      batch.set(inviteRef, {
        workspaceId,
        workspaceTitle: safeTitle,
        ownerEmail: DEFAULT_FIREBASE_META.defaultAdminEmail,
        role,
        createdAt: serverTimestamp(),
        updatedAt: serverTimestamp()
      });
    }
  } else {
    batch.set(memberRef, {
      email,
      displayName,
      role,
      workspaceTitle: safeTitle,
      addedByUid: currentUser.uid,
      addedByEmail: String(currentUser.email || "").trim().toLowerCase(),
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp()
    });
    batch.set(inviteRef, {
      workspaceId,
      workspaceTitle: safeTitle,
      ownerEmail: DEFAULT_FIREBASE_META.defaultAdminEmail,
      role,
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp()
    });
  }
  await batch.commit();
}

export async function removeWorkspaceMember(workspaceId, email) {
  const cleanEmail = String(email || "").trim().toLowerCase();
  if (isDefaultAdminEmail(cleanEmail)) {
    throw new Error("Akun Admin Utama tidak dapat dihapus.");
  }
  const batch = writeBatch(db);
  batch.delete(doc(db, "users", workspaceId, "members", cleanEmail));
  batch.delete(doc(db, "member_invites", cleanEmail, "workspaces", workspaceId));
  await batch.commit();
}

async function commitDeletesInChunks(refs, onProgress) {
  let done = 0;
  for (let i = 0; i < refs.length; i += MAX_BATCH_OPS) {
    const chunk = refs.slice(i, i + MAX_BATCH_OPS);
    const batch = writeBatch(db);
    chunk.forEach((r) => batch.delete(r));
    await batch.commit();
    done += chunk.length;
    onProgress?.(done, refs.length);
  }
}

export async function restoreWorkspaceBackup(
  workspaceId,
  currentUser,
  payload,
  existingMasterItems = [],
  onProgress
) {
  const actorEmail = String(currentUser?.email || "").trim().toLowerCase();
  if (!workspaceId || !actorEmail) {
    throw new Error("Sesi Admin tidak valid.");
  }

  let masterCreated = 0;
  let masterUpdated = 0;
  let sessionsRestored = 0;
  let entriesRestored = 0;
  const totalSteps =
    (payload.masterItems?.length || 0) +
    (payload.sessions?.reduce((acc, s) => acc + 1 + (s.entries?.length || 0), 0) || 0);
  let completedSteps = 0;

  if (payload.masterItems && payload.masterItems.length > 0) {
    const res = await importMasterItemsBatch(
      workspaceId,
      payload.masterItems,
      existingMasterItems,
      (done) => {
        onProgress?.(
          Math.min(totalSteps, completedSteps + done),
          totalSteps,
          `Memulihkan Master Data (${done}/${payload.masterItems.length})…`
        );
      }
    );
    masterCreated = res.created || 0;
    masterUpdated = res.updated || 0;
    completedSteps += payload.masterItems.length;
  }

  for (const s of payload.sessions || []) {
    const entries = s.entries || [];
    const counts = computeSessionCounts(entries);
    const origNote =
      s.createdByEmail && s.createdByEmail.toLowerCase() !== actorEmail
        ? ` [Dipulihkan dari backup; pembuat awal: ${s.createdByEmail}]`
        : " [Dipulihkan dari backup]";
    const notes = (String(s.notes || "").trim() + origNote).trim().slice(0, 400);

    const sessionRef = doc(collection(db, "users", workspaceId, "opname_sessions"));
    await setDoc(sessionRef, {
      sessionDate: s.sessionDate,
      title: String(s.title || "Sesi Backup").trim().slice(0, 100),
      warehouse: String(s.warehouse || "").trim().slice(0, 80),
      picCounter: String(s.picCounter || "-").trim().slice(0, 80) || "-",
      picChecker: String(s.picChecker || "-").trim().slice(0, 80) || "-",
      notes,
      status: "DRAFT",
      totalItems: counts.totalItems,
      matchedItems: counts.matchedItems,
      varianceItems: counts.varianceItems,
      createdByRole: "ADMIN",
      createdByEmail: actorEmail,
      createdAt: serverTimestamp(),
      updatedAt: serverTimestamp()
    });
    completedSteps += 1;
    onProgress?.(completedSteps, totalSteps, `Memulihkan sesi "${s.title}"…`);

    for (let i = 0; i < entries.length; i += 350) {
      const chunk = entries.slice(i, i + 350);
      const batch = writeBatch(db);
      chunk.forEach((e) => {
        const entryRef = doc(collection(db, "users", workspaceId, "opname_sessions", sessionRef.id, "entries"));
        const systemQty = e.unlisted ? 0 : clampQty(e.systemQty);
        const actualQty = clampQty(e.actualQty);
        batch.set(entryRef, {
          masterItemId: String(e.masterItemId || entryRef.id).replace(/[^a-zA-Z0-9_-]/g, "_").slice(0, 128),
          itemCode: String(e.itemCode || "ITEM").trim().slice(0, 64),
          description: String(e.description || "-").trim().slice(0, 160),
          um: String(e.um || "Pcs").trim().slice(0, 24) || "Pcs",
          location: String(e.location || "").trim().slice(0, 60),
          gudang: String(e.gudang || "").trim().slice(0, 80),
          customer: normalizeCustomerForItem(e.gudang, e.location, e.customer),
          systemQty,
          actualQty,
          variance: computeVariance(actualQty, systemQty),
          note: String(e.note || "").trim().slice(0, 240),
          unlisted: Boolean(e.unlisted),
          countedAt: serverTimestamp(),
          updatedAt: serverTimestamp()
        });
      });
      await batch.commit();
      entriesRestored += chunk.length;
      completedSteps += chunk.length;
      onProgress?.(completedSteps, totalSteps, `Memulihkan baris hitungan "${s.title}"…`);
    }

    if (s.status === "SELESAI") {
      await updateDoc(sessionRef, {
        status: "SELESAI",
        updatedAt: serverTimestamp()
      });
    }
    sessionsRestored += 1;
  }

  return { masterCreated, masterUpdated, sessionsRestored, entriesRestored };
}

