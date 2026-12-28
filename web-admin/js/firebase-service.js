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
  onAuthStateChanged
} from "https://www.gstatic.com/firebasejs/11.6.0/firebase-auth.js";
import {
  getFirestore,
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
  orderBy
} from "https://www.gstatic.com/firebasejs/11.6.0/firebase-firestore.js";
import { DEFAULT_FIREBASE_META } from "../firebase-config.js";
import { clampQty, isValidEmail, masterItemKey } from "./utils.js";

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

export async function resolveFirebaseConfig() {
  // 1. User-supplied config saved in browser localStorage
  const stored = getStoredWebConfig();
  if (stored?.apiKey && stored?.projectId && stored?.appId) {
    return {
      ...DEFAULT_FIREBASE_META,
      ...stored,
      databaseId: stored.databaseId || DEFAULT_FIREBASE_META.databaseId,
      source: "localStorage"
    };
  }
  // 2. Config edited directly in firebase-config.js
  if (DEFAULT_FIREBASE_META.apiKey && DEFAULT_FIREBASE_META.appId) {
    return { ...DEFAULT_FIREBASE_META, source: "firebase-config.js" };
  }
  // 3. Auto-config served by Firebase Hosting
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
  db = getFirestore(app, activeDatabaseId);
  return { app, auth, db, databaseId: activeDatabaseId };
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

export function subscribeSessions(workspaceId, onData, onError) {
  const q = query(collection(db, "users", workspaceId, "opname_sessions"), orderBy("createdAt", "desc"));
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

// --- Session Actions (matching firestore.rules 1:1) ---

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

// --- Master Data CRUD & Batch Import ---

function buildSafeId(prefix = "m") {
  const rand = Math.random().toString(36).slice(2, 10);
  return `${prefix}_${Date.now().toString(36)}_${rand}`;
}

export async function saveMasterItem(workspaceId, draft, existingId = null) {
  const clean = {
    itemCode: String(draft.itemCode || "").trim().slice(0, 64),
    description: String(draft.description || "").trim().slice(0, 160),
    um: String(draft.um || "Pcs").trim().slice(0, 24) || "Pcs",
    gudang: String(draft.gudang || "").trim().slice(0, 80),
    location: String(draft.location || "").trim().slice(0, 60),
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
      const clean = {
        itemCode: String(item.itemCode || "").trim().slice(0, 64),
        description: String(item.description || "").trim().slice(0, 160),
        um: String(item.um || "Pcs").trim().slice(0, 24) || "Pcs",
        gudang: String(item.gudang || "").trim().slice(0, 80),
        location: String(item.location || "").trim().slice(0, 60),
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
