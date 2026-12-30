/**
 * Shared math, wildcard search, composite keys, and aggregation helpers
 * mirroring the Android app (QtyUtils, SearchMatcher, MasterItemKey, OpnameAggregations).
 */

export const APP_VERSION = "2.2.2";
export const MAX_QTY = 1_000_000_000;
export const EPSILON = 1e-4;
export const DECIMAL_SCALE = 4;

/**
 * Neutralize Excel/CSV formula injection on string cells starting with =, +, -, @, tab, or CR.
 * Leaves numeric values (including negative variances) untouched.
 */
export function sanitizeSpreadsheetCell(value) {
  if (typeof value !== "string") return value;
  if (!value) return value;
  const first = value[0];
  if (first === "=" || first === "+" || first === "-" || first === "@" || first === "\t" || first === "\r") {
    return `'${value}`;
  }
  return value;
}

export function sanitizeRowsForExcel(rows) {
  return rows.map((row) => (Array.isArray(row) ? row.map(sanitizeSpreadsheetCell) : row));
}

export function roundQty(value) {
  const n = Number(value);
  if (!Number.isFinite(n)) return 0;
  const factor = 10 ** DECIMAL_SCALE;
  const rounded = Math.round((n + Number.EPSILON) * factor) / factor;
  return Object.is(rounded, -0) ? 0 : rounded;
}

export function clampQty(value) {
  const rounded = roundQty(value);
  if (rounded < 0) return 0;
  if (rounded > MAX_QTY) return MAX_QTY;
  return rounded;
}

export function computeVariance(actualQty, systemQty) {
  return roundQty(Number(actualQty || 0) - Number(systemQty || 0));
}

export function isZeroQty(value) {
  return Math.abs(Number(value || 0)) < EPSILON;
}

export function formatQty(value) {
  const n = roundQty(value);
  if (Number.isInteger(n)) return String(n);
  return n.toFixed(DECIMAL_SCALE).replace(/\.?0+$/, "");
}

export function formatSignedQty(value) {
  const n = roundQty(value);
  if (Math.abs(n) < EPSILON) return "0";
  return n > 0 ? `+${formatQty(n)}` : formatQty(n);
}

export function parseInputQty(raw) {
  if (typeof raw === "number") {
    return Number.isFinite(raw) ? clampQty(raw) : null;
  }
  const s = String(raw ?? "").trim().replace(/\s+/g, "").replace(",", ".");
  if (!s) return null;
  const n = Number(s);
  if (!Number.isFinite(n) || n < 0) return null;
  return clampQty(n);
}

export function parseSpreadsheetQty(raw) {
  if (typeof raw === "number") {
    return Number.isFinite(raw) && raw >= 0 ? clampQty(raw) : 0;
  }
  let s = String(raw ?? "").trim().replace(/\s+/g, "");
  if (!s) return 0;
  const hasComma = s.includes(",");
  const hasDot = s.includes(".");
  if (hasComma && hasDot) {
    if (s.lastIndexOf(",") > s.lastIndexOf(".")) {
      // Indonesian/EU format: 1.234,56
      s = s.replace(/\./g, "").replace(",", ".");
    } else {
      // US format: 1,234.56
      s = s.replace(/,/g, "");
    }
  } else if (hasComma) {
    const parts = s.split(",");
    if (parts.length === 2 && parts[1].length <= 4) {
      s = s.replace(",", ".");
    } else {
      s = s.replace(/,/g, "");
    }
  }
  const n = Number(s);
  if (!Number.isFinite(n) || n < 0) return 0;
  return clampQty(n);
}

export function masterItemKey(itemCode, gudang, location) {
  const norm = (v) => String(v ?? "").trim().toLowerCase();
  return `${norm(itemCode)}||${norm(gudang)}||${norm(location)}`;
}

export function isDpilMfg(gudang, location) {
  return (
    String(gudang ?? "").trim().toUpperCase() === "DPIL" &&
    String(location ?? "").trim().toUpperCase() === "MFG"
  );
}

export function normalizeCustomerForItem(gudang, location, customer) {
  return isDpilMfg(gudang, location)
    ? String(customer ?? "").trim().slice(0, 120)
    : "";
}

export function matchesWildcardQuery(query, ...fields) {
  const cleanQuery = String(query ?? "").trim().toLowerCase();
  if (!cleanQuery) return true;
  if (!cleanQuery.includes("*")) {
    return fields.some((f) => String(f ?? "").toLowerCase().includes(cleanQuery));
  }
  const parts = cleanQuery.split("*").filter(Boolean);
  if (parts.length === 0) return true;
  const combined = fields.map((f) => String(f ?? "").toLowerCase()).join(" | ");
  const escaped = parts.map((p) => p.replace(/[.*+?^${}()|[\]\\]/g, "\\$&"));
  const re = new RegExp(escaped.join(".*"));
  return re.test(combined);
}

export function toMillis(ts) {
  if (!ts) return 0;
  if (typeof ts.toMillis === "function") return ts.toMillis();
  if (typeof ts.toDate === "function") return ts.toDate().getTime();
  if (ts.seconds) return ts.seconds * 1000;
  if (ts instanceof Date) return ts.getTime();
  return 0;
}

export function formatTime(ts) {
  const ms = toMillis(ts);
  if (!ms) return "-";
  return new Intl.DateTimeFormat("id-ID", {
    hour: "2-digit",
    minute: "2-digit",
    second: "2-digit"
  }).format(new Date(ms));
}

export function formatDateTime(ts) {
  const ms = toMillis(ts);
  if (!ms) return "-";
  return new Intl.DateTimeFormat("id-ID", {
    day: "2-digit",
    month: "short",
    year: "numeric",
    hour: "2-digit",
    minute: "2-digit"
  }).format(new Date(ms));
}

export function formatIsoDate(iso) {
  if (!iso || !/^\d{4}-\d{2}-\d{2}$/.test(iso)) return iso || "-";
  const [y, m, d] = iso.split("-").map(Number);
  return new Intl.DateTimeFormat("id-ID", {
    day: "2-digit",
    month: "short",
    year: "numeric"
  }).format(new Date(y, m - 1, d));
}

export function summarizeByItem(entries) {
  const groups = new Map();
  for (const e of entries) {
    const key = (e.masterItemId || "").trim() || e.id;
    if (!groups.has(key)) groups.set(key, []);
    groups.get(key).push(e);
  }
  const summaries = [];
  for (const [masterKey, group] of groups.entries()) {
    const sorted = [...group].sort(
      (a, b) => (toMillis(a.updatedAt) || toMillis(a.countedAt)) - (toMillis(b.updatedAt) || toMillis(b.countedAt))
    );
    const latest = sorted[sorted.length - 1];
    const isUnlisted = group.some((x) => Boolean(x.unlisted));
    const systemQty = isUnlisted ? 0 : roundQty(latest.systemQty);
    const totalActualQty = roundQty(group.reduce((acc, x) => acc + Number(x.actualQty || 0), 0));
    summaries.push({
      masterKey,
      itemCode: latest.itemCode || "",
      description: latest.description || "",
      um: latest.um || "Pcs",
      location: latest.location || "",
      gudang: latest.gudang || "",
      customer: normalizeCustomerForItem(latest.gudang, latest.location, latest.customer),
      systemQty,
      totalActualQty,
      netVariance: computeVariance(totalActualQty, systemQty),
      lineCount: group.length,
      unlisted: isUnlisted
    });
  }
  return summaries.sort((a, b) => a.itemCode.localeCompare(b.itemCode, "id"));
}

export function lineIndexMap(entries) {
  const groups = new Map();
  for (const e of entries) {
    const key = (e.masterItemId || "").trim() || e.id;
    if (!groups.has(key)) groups.set(key, []);
    groups.get(key).push(e);
  }
  const map = new Map();
  for (const group of groups.values()) {
    if (group.length <= 1) continue;
    const chronological = [...group].sort(
      (a, b) => (toMillis(a.countedAt) || toMillis(a.updatedAt)) - (toMillis(b.countedAt) || toMillis(b.updatedAt))
    );
    chronological.forEach((e, idx) => map.set(e.id, idx + 1));
  }
  return map;
}

export function computeSessionCounts(entries) {
  const summaries = summarizeByItem(entries);
  const totalItems = summaries.length;
  const matchedItems = summaries.filter((s) => !s.unlisted && isZeroQty(s.netVariance)).length;
  const unlistedItems = summaries.filter((s) => s.unlisted).length;
  return {
    totalItems,
    matchedItems,
    varianceItems: totalItems - matchedItems,
    unlistedItems
  };
}

/**
 * Aggregates item summaries by Customer for DPIL + MFG items only.
 * Groups case-insensitively while preserving first-seen display casing.
 */
export function summarizeByCustomer(summaries) {
  const groups = new Map();
  for (const s of summaries || []) {
    if (!isDpilMfg(s.gudang, s.location)) continue;
    const rawCust = normalizeCustomerForItem(s.gudang, s.location, s.customer);
    const label = rawCust || "(Tanpa Customer)";
    const key = rawCust ? rawCust.toLowerCase() : "__none__";
    if (!groups.has(key)) {
      groups.set(key, {
        key,
        customer: label,
        itemCount: 0,
        lineCount: 0,
        totalSystemQty: 0,
        totalActualQty: 0,
        netVariance: 0,
        matchedCount: 0,
        varianceCount: 0,
        unlistedCount: 0
      });
    }
    const g = groups.get(key);
    g.itemCount += 1;
    g.lineCount += Number(s.lineCount || 0);
    g.totalSystemQty = roundQty(g.totalSystemQty + Number(s.systemQty || 0));
    g.totalActualQty = roundQty(g.totalActualQty + Number(s.totalActualQty || 0));
    g.netVariance = computeVariance(g.totalActualQty, g.totalSystemQty);
    if (s.unlisted) g.unlistedCount += 1;
    else if (isZeroQty(s.netVariance)) g.matchedCount += 1;
    else g.varianceCount += 1;
  }
  return Array.from(groups.values()).sort((a, b) => {
    if (a.key === "__none__") return 1;
    if (b.key === "__none__") return -1;
    return a.customer.localeCompare(b.customer, "id");
  });
}

export function debounce(fn, waitMs = 180) {
  let timer = null;
  const wrapped = (...args) => {
    if (timer) clearTimeout(timer);
    timer = setTimeout(() => {
      timer = null;
      fn(...args);
    }, waitMs);
  };
  wrapped.cancel = () => {
    if (timer) {
      clearTimeout(timer);
      timer = null;
    }
  };
  return wrapped;
}

export async function runWithConcurrency(items, concurrency, worker) {
  const list = Array.from(items || []);
  const results = new Array(list.length);
  const limitCount = Math.max(1, Math.min(concurrency || 4, list.length || 1));
  let nextIdx = 0;

  async function runWorker() {
    while (nextIdx < list.length) {
      const idx = nextIdx++;
      results[idx] = await worker(list[idx], idx);
    }
  }

  await Promise.all(Array.from({ length: limitCount }, () => runWorker()));
  return results;
}

export function esc(str) {
  return String(str ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;")
    .replace(/"/g, "&quot;")
    .replace(/'/g, "&#39;");
}

export function safeFileName(str) {
  return String(str ?? "stok_opname")
    .trim()
    .replace(/[^a-zA-Z0-9_\-]+/g, "_")
    .replace(/^_+|_+$/g, "")
    .slice(0, 60) || "stok_opname";
}

export function isValidEmail(email) {
  const e = String(email ?? "").trim().toLowerCase();
  return e.length >= 3 && e.length <= 120 && /^[a-z0-9_.+-]+@[a-z0-9-]+(\.[a-z0-9-]+)+$/.test(e);
}

export function todayIsoDate() {
  const d = new Date();
  const y = d.getFullYear();
  const m = String(d.getMonth() + 1).padStart(2, "0");
  const day = String(d.getDate()).padStart(2, "0");
  return `${y}-${m}-${day}`;
}

export function generateUnlistedItemCode(description) {
  const clean = String(description ?? "")
    .toUpperCase()
    .replace(/[^A-Z0-9]+/g, "")
    .slice(0, 6) || "ITEM";
  const rand = Math.floor(100 + Math.random() * 900);
  return `TMN-${clean}-${rand}`;
}

export async function unlistedMasterItemId(itemCode, gudang, location) {
  const norm = (v) => String(v ?? "").trim().toLowerCase();
  const source = `${norm(itemCode)}||${norm(gudang)}||${norm(location)}`;
  if (globalThis.crypto?.subtle) {
    const buf = new TextEncoder().encode(source);
    const hash = await globalThis.crypto.subtle.digest("SHA-256", buf);
    const hex = Array.from(new Uint8Array(hash))
      .map((b) => b.toString(16).padStart(2, "0"))
      .join("")
      .slice(0, 24);
    return `unlisted_${hex}`;
  }
  // Safe deterministic fallback if subtle crypto is unavailable
  const slug = source.replace(/[^a-z0-9]+/g, "_").replace(/^_+|_+$/g, "").slice(0, 40) || "item";
  return `unlisted_${slug}`;
}

function sanitizeBackupEntry(eObj, sIdx, eIdx) {
  if (!eObj || typeof eObj !== "object") return null;
  const itemCode = String(eObj.itemCode || "").trim().slice(0, 64);
  const description = String(eObj.description || "").trim().slice(0, 160);
  if (!itemCode || !description) return null;
  const gudang = String(eObj.gudang || "").trim().slice(0, 80);
  const location = String(eObj.location || "").trim().slice(0, 60);
  const unlisted = Boolean(eObj.unlisted);
  const rawSys = Number(eObj.systemQty);
  const rawAct = Number(eObj.actualQty);
  const systemQty = unlisted ? 0 : clampQty(Number.isFinite(rawSys) ? rawSys : 0);
  const actualQty = clampQty(Number.isFinite(rawAct) ? rawAct : 0);
  const rawMasterId = String(eObj.masterItemId || "")
    .trim()
    .replace(/[^a-zA-Z0-9_-]/g, "_")
    .slice(0, 128) || `restored_${sIdx}_${eIdx}`;
  return {
    masterItemId: rawMasterId,
    itemCode,
    description,
    um: String(eObj.um || "Pcs").trim().slice(0, 24) || "Pcs",
    location,
    gudang,
    customer: normalizeCustomerForItem(gudang, location, eObj.customer),
    systemQty,
    actualQty,
    variance: computeVariance(actualQty, systemQty),
    note: String(eObj.note || "").trim().slice(0, 240),
    unlisted
  };
}

export const MAX_BACKUP_FILE_BYTES = 10 * 1024 * 1024;
export const MAX_BACKUP_MASTER_ITEMS = 50000;
export const MAX_BACKUP_SESSIONS = 500;
export const MAX_BACKUP_TOTAL_ENTRIES = 50000;

export function parseAndValidateBackupJson(rawText, byteSize = 0) {
  const actualBytes = byteSize > 0 ? byteSize : String(rawText || "").length;
  if (actualBytes <= 0) {
    throw new Error("File backup kosong.");
  }
  if (actualBytes > MAX_BACKUP_FILE_BYTES) {
    throw new Error(`Ukuran file backup melebihi batas maksimal ${MAX_BACKUP_FILE_BYTES / (1024 * 1024)} MB.`);
  }
  let root;
  try {
    root = JSON.parse(String(rawText || "").replace(/^\uFEFF/, ""));
  } catch {
    throw new Error("Isi file bukan format JSON yang valid.");
  }
  if (!root || typeof root !== "object" || Array.isArray(root)) {
    throw new Error("Format JSON tidak dikenali.");
  }
  const hasMaster = Array.isArray(root.masterItems);
  const hasSessions = Array.isArray(root.sessions);
  if (!hasMaster && !hasSessions) {
    throw new Error("Format JSON tidak dikenali. Pastikan file berasal dari Backup Lengkap StokOpname.");
  }

  const fallbackDate = todayIsoDate();
  const masterItems = [];
  if (hasMaster) {
    if (root.masterItems.length > MAX_BACKUP_MASTER_ITEMS) {
      throw new Error(`Jumlah Master Data melebihi batas aman (${MAX_BACKUP_MASTER_ITEMS} item).`);
    }
    for (const obj of root.masterItems) {
      if (!obj || typeof obj !== "object") continue;
      const itemCode = String(obj.itemCode || "").trim().slice(0, 64);
      const description = String(obj.description || "").trim().slice(0, 160);
      if (!itemCode || !description) continue;
      const gudang = String(obj.gudang || "").trim().slice(0, 80);
      const location = String(obj.location || "").trim().slice(0, 60);
      const customer = normalizeCustomerForItem(gudang, location, obj.customer);
      const um = String(obj.um || "Pcs").trim().slice(0, 24) || "Pcs";
      const rawQty = Number(obj.qty);
      const qty = clampQty(Number.isFinite(rawQty) ? rawQty : 0);
      masterItems.push({ itemCode, description, um, gudang, location, customer, qty });
    }
  }

  const sessions = [];
  let totalEntryCount = 0;
  if (hasSessions) {
    if (root.sessions.length > MAX_BACKUP_SESSIONS) {
      throw new Error(`Jumlah sesi melebihi batas aman (${MAX_BACKUP_SESSIONS} sesi).`);
    }
    root.sessions.forEach((sObj, sIdx) => {
      if (!sObj || typeof sObj !== "object") return;
      const title = String(sObj.title || "").trim().slice(0, 100);
      if (!title) return;
      const rawDate = String(sObj.sessionDate || "").trim();
      const sessionDate = /^\d{4}-\d{2}-\d{2}$/.test(rawDate) ? rawDate : fallbackDate;
      const status = String(sObj.status || "DRAFT").trim().toUpperCase() === "SELESAI" ? "SELESAI" : "DRAFT";
      const entries = [];
      if (Array.isArray(sObj.entries)) {
        totalEntryCount += sObj.entries.length;
        if (totalEntryCount > MAX_BACKUP_TOTAL_ENTRIES) {
          throw new Error(`Total baris hitungan melebihi batas aman (${MAX_BACKUP_TOTAL_ENTRIES} baris).`);
        }
        sObj.entries.forEach((eObj, eIdx) => {
          const sanitized = sanitizeBackupEntry(eObj, sIdx, eIdx);
          if (sanitized) entries.push(sanitized);
        });
      }
      sessions.push({
        sessionDate,
        title,
        warehouse: String(sObj.warehouse || "").trim().slice(0, 80),
        picCounter: String(sObj.picCounter || "-").trim().slice(0, 80) || "-",
        picChecker: String(sObj.picChecker || "-").trim().slice(0, 80) || "-",
        notes: String(sObj.notes || "").trim().slice(0, 400),
        status,
        createdByEmail: String(sObj.createdByEmail || "").trim().toLowerCase().slice(0, 120),
        entries
      });
    });
  }

  if (masterItems.length === 0 && sessions.length === 0) {
    throw new Error("File backup tidak berisi Master Data maupun Sesi Opname yang valid.");
  }

  return {
    workspaceTitle: String(root.workspaceTitle || "").trim().slice(0, 100),
    exportedAt: String(root.exportedAt || "").trim().slice(0, 40),
    masterItems,
    sessions,
    totalEntryCount
  };
}

/**
 * Progress coverage & accuracy rollup grouped by (gudang, location).
 */
export function summarizeProgressByLocation(masterItems, entries) {
  if (!Array.isArray(masterItems) || masterItems.length === 0) return [];
  const countedMap = new Map();
  for (const s of summarizeByItem((entries || []).filter((e) => !e.unlisted))) {
    countedMap.set(s.masterKey, s);
  }
  const groups = new Map();
  for (const item of masterItems) {
    const gudang = String(item.gudang || "").trim();
    const location = String(item.location || "").trim();
    const key = `${gudang.toLowerCase()}||${location.toLowerCase()}`;
    if (!groups.has(key)) {
      groups.set(key, {
        key,
        gudang,
        location,
        totalMaster: 0,
        countedMaster: 0,
        matchedItems: 0,
        varianceItems: 0
      });
    }
    const g = groups.get(key);
    g.totalMaster += 1;
    const summary = countedMap.get(item.id);
    if (summary) {
      g.countedMaster += 1;
      if (isZeroQty(summary.netVariance)) g.matchedItems += 1;
      else g.varianceItems += 1;
    }
  }
  return Array.from(groups.values())
    .map((g) => {
      const percent = g.totalMaster > 0 ? Math.min(100, Math.round((g.countedMaster / g.totalMaster) * 100)) : 0;
      return {
        ...g,
        remainingMaster: Math.max(0, g.totalMaster - g.countedMaster),
        percent
      };
    })
    .sort((a, b) => a.gudang.localeCompare(b.gudang, "id") || a.location.localeCompare(b.location, "id"));
}

/**
 * Builds period-over-period accuracy comparison rows (newest first).
 */
export function computePeriodComparison(sessions) {
  if (!Array.isArray(sessions) || sessions.length === 0) return [];
  const chronological = [...sessions].sort(
    (a, b) => String(a.sessionDate || "").localeCompare(String(b.sessionDate || "")) ||
      String(a.title || "").localeCompare(String(b.title || ""), "id")
  );
  let prevAccuracy = null;
  const rows = chronological.map((s) => {
    const totalItems = Math.max(0, Number(s.totalItems || 0));
    const matchedItems = Math.min(totalItems, Math.max(0, Number(s.matchedItems || 0)));
    const varianceItems = Math.max(0, Number(s.varianceItems || 0));
    const accuracyPercent = totalItems > 0 ? (matchedItems * 100) / totalItems : 0;
    const accuracyDeltaPercent = totalItems > 0 && prevAccuracy !== null ? accuracyPercent - prevAccuracy : null;
    if (totalItems > 0) prevAccuracy = accuracyPercent;
    return {
      sessionId: s.id,
      sessionDate: s.sessionDate || "",
      title: s.title || "",
      warehouse: s.warehouse || "",
      status: s.status || "DRAFT",
      totalItems,
      matchedItems,
      varianceItems,
      accuracyPercent,
      accuracyDeltaPercent
    };
  });
  return rows.reverse();
}
