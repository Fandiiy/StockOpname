/**
 * Excel (.xlsx / .xls / .csv / .tsv) import & export helpers via SheetJS (window.XLSX).
 * Mirrors Android's ExcelExporter (3-sheet session report, 2-sheet all-sessions report)
 * and MasterImportParser (6-column template + smart ERP header detection).
 */
import {
  APP_VERSION,
  computeSessionCounts,
  computeVariance,
  EPSILON,
  formatDateTime,
  isZeroQty,
  masterItemKey,
  normalizeCustomerForItem,
  parseSpreadsheetQty,
  roundQty,
  safeFileName,
  sanitizeRowsForExcel,
  summarizeByCustomer,
  summarizeByItem
} from "./utils.js?v=2.2.2";

function requireXlsx() {
  if (!window.XLSX) {
    throw new Error("Library Excel (SheetJS) belum selesai dimuat. Muat ulang halaman lalu coba lagi.");
  }
  return window.XLSX;
}

function nowStamp() {
  return new Intl.DateTimeFormat("id-ID", {
    day: "2-digit",
    month: "short",
    year: "numeric",
    hour: "2-digit",
    minute: "2-digit"
  }).format(new Date());
}

export function exportSessionExcel(session, entries) {
  const XLSX = requireXlsx();
  const summaries = summarizeByItem(entries);
  const totalSystem = roundQty(summaries.reduce((a, s) => a + s.systemQty, 0));
  const totalActual = roundQty(summaries.reduce((a, s) => a + s.totalActualQty, 0));
  const totalVariance = computeVariance(totalActual, totalSystem);
  const matched = summaries.filter((s) => !s.unlisted && isZeroQty(s.netVariance)).length;
  const surplus = summaries.filter((s) => !s.unlisted && s.netVariance > EPSILON).length;
  const shortage = summaries.filter((s) => !s.unlisted && s.netVariance < -EPSILON).length;
  const unlistedCount = summaries.filter((s) => s.unlisted).length;

  // Sheet 1: Ringkasan Opname
  const sheet1Rows = [
    ["LAPORAN HASIL STOK OPNAME"],
    [`Dicetak pada: ${nowStamp()}`],
    [],
    ["INFORMASI SESI", "NILAI"],
    ["Judul Sesi", session.title || "-"],
    ["Tanggal Opname", session.sessionDate || "-"],
    ["Gudang / Area", session.warehouse || "-"],
    ["PIC Counter", session.picCounter || "-"],
    ["PIC Checker", session.picChecker || "-"],
    ["Status Sesi", session.status === "SELESAI" ? "Selesai" : "Draft"],
    ["Pembuat Sesi", session.createdByEmail || "-"],
    ["Catatan", session.notes || "-"],
    [],
    ["RINGKASAN HASIL (PER ITEM UNIK)", "JUMLAH"],
    ["Total Item Unik", summaries.length],
    ["Total Baris Input", entries.length],
    ["Item Sesuai (Selisih 0)", matched],
    ["Item Selisih Lebih (+)", surplus],
    ["Item Selisih Kurang (-)", shortage],
    ["Item Temuan (Tidak di Master)", unlistedCount],
    ["Total Qty Sistem (Unik)", totalSystem],
    ["Total Qty Aktual", totalActual],
    ["Total Selisih Qty", totalVariance]
  ];

  // Sheet 2: Rekap Per Item
  const sheet2Rows = [
    [`REKAP PER ITEM — ${session.title || ""} (${session.sessionDate || ""})`],
    ["Qty Sistem dihitung 1x per item unik; Total Aktual adalah penjumlahan seluruh baris input."],
    [],
    ["No", "Item Code", "Description", "U/M", "Location", "Gudang", "Customer", "Jml Baris", "Qty Sistem", "Total Aktual", "Selisih Akhir", "Status"]
  ];
  summaries.forEach((s, idx) => {
    const status = s.unlisted
      ? "TEMUAN"
      : isZeroQty(s.netVariance)
      ? "SESUAI"
      : s.netVariance > 0
      ? "LEBIH"
      : "KURANG";
    sheet2Rows.push([
      idx + 1,
      s.itemCode,
      s.description,
      s.um,
      s.location,
      s.gudang,
      normalizeCustomerForItem(s.gudang, s.location, s.customer),
      s.lineCount,
      s.systemQty,
      s.totalActualQty,
      s.netVariance,
      status
    ]);
  });
  if (summaries.length > 0) {
    sheet2Rows.push([
      "",
      "",
      "TOTAL",
      "",
      "",
      "",
      "",
      summaries.reduce((a, s) => a + s.lineCount, 0),
      totalSystem,
      totalActual,
      totalVariance,
      ""
    ]);
  }

  // Sheet 3: Detail Stok Aktual (per baris input)
  const sheet3Rows = [
    [`DETAIL STOK AKTUAL — ${session.title || ""} (${session.sessionDate || ""})`],
    [`Gudang: ${session.warehouse || "-"} | PIC Counter: ${session.picCounter || "-"} | PIC Checker: ${session.picChecker || "-"}`],
    [],
    ["No", "Item Code", "Description", "U/M", "Location", "Gudang", "Customer", "Qty Sistem", "Qty Aktual", "Selisih", "Status", "Catatan", "Waktu Input"]
  ];
  entries.forEach((e, idx) => {
    const status = e.unlisted
      ? "TEMUAN"
      : isZeroQty(e.variance)
      ? "SESUAI"
      : e.variance > 0
      ? "LEBIH"
      : "KURANG";
    sheet3Rows.push([
      idx + 1,
      e.itemCode || "",
      e.description || "",
      e.um || "Pcs",
      e.location || "",
      e.gudang || "",
      normalizeCustomerForItem(e.gudang, e.location, e.customer),
      roundQty(e.systemQty),
      roundQty(e.actualQty),
      roundQty(e.variance),
      status,
      e.note || "",
      formatDateTime(e.updatedAt || e.countedAt)
    ]);
  });

  const wb = XLSX.utils.book_new();
  const ws1 = XLSX.utils.aoa_to_sheet(sanitizeRowsForExcel(sheet1Rows));
  const ws2 = XLSX.utils.aoa_to_sheet(sanitizeRowsForExcel(sheet2Rows));
  const ws3 = XLSX.utils.aoa_to_sheet(sanitizeRowsForExcel(sheet3Rows));
  ws1["!cols"] = [{ wch: 32 }, { wch: 40 }];
  ws2["!cols"] = [
    { wch: 6 }, { wch: 18 }, { wch: 34 }, { wch: 9 }, { wch: 16 },
    { wch: 18 }, { wch: 24 }, { wch: 10 }, { wch: 13 }, { wch: 14 }, { wch: 14 }, { wch: 12 }
  ];
  ws3["!cols"] = [
    { wch: 6 }, { wch: 18 }, { wch: 34 }, { wch: 9 }, { wch: 16 },
    { wch: 18 }, { wch: 24 }, { wch: 13 }, { wch: 13 }, { wch: 13 }, { wch: 12 }, { wch: 28 }, { wch: 18 }
  ];
  XLSX.utils.book_append_sheet(wb, ws1, "Ringkasan Opname");
  XLSX.utils.book_append_sheet(wb, ws2, "Rekap Per Item");
  XLSX.utils.book_append_sheet(wb, ws3, "Detail Stok Aktual");

  // Sheet 4 (opsional): Rekap Per Customer khusus item DPIL + MFG
  const customerSummaries = summarizeByCustomer(summaries);
  if (customerSummaries.length > 0) {
    const sheet4Rows = [
      [`REKAP CUSTOMER (DPIL + MFG) — ${session.title || ""} (${session.sessionDate || ""})`],
      ["Hanya menghitung item dengan gudang DPIL dan location MFG."],
      [],
      ["No", "Customer", "Item Unik", "Jml Baris", "Sesuai", "Selisih", "Temuan", "Total Sistem", "Total Aktual", "Selisih Akhir"]
    ];
    customerSummaries.forEach((c, idx) => {
      sheet4Rows.push([
        idx + 1,
        c.customer,
        c.itemCount,
        c.lineCount,
        c.matchedCount,
        c.varianceCount,
        c.unlistedCount,
        c.totalSystemQty,
        c.totalActualQty,
        c.netVariance
      ]);
    });
    const cSys = roundQty(customerSummaries.reduce((a, c) => a + c.totalSystemQty, 0));
    const cAct = roundQty(customerSummaries.reduce((a, c) => a + c.totalActualQty, 0));
    sheet4Rows.push([
      "",
      "TOTAL DPIL + MFG",
      customerSummaries.reduce((a, c) => a + c.itemCount, 0),
      customerSummaries.reduce((a, c) => a + c.lineCount, 0),
      customerSummaries.reduce((a, c) => a + c.matchedCount, 0),
      customerSummaries.reduce((a, c) => a + c.varianceCount, 0),
      customerSummaries.reduce((a, c) => a + c.unlistedCount, 0),
      cSys,
      cAct,
      computeVariance(cAct, cSys)
    ]);
    const ws4 = XLSX.utils.aoa_to_sheet(sanitizeRowsForExcel(sheet4Rows));
    ws4["!cols"] = [
      { wch: 6 }, { wch: 28 }, { wch: 11 }, { wch: 11 }, { wch: 9 },
      { wch: 9 }, { wch: 9 }, { wch: 14 }, { wch: 14 }, { wch: 14 }
    ];
    XLSX.utils.book_append_sheet(wb, ws4, "Rekap Customer DPIL-MFG");
  }

  const fname = `Opname_${safeFileName(session.title)}_${session.sessionDate || "sesi"}.xlsx`;
  XLSX.writeFile(wb, fname);
  return fname;
}

export function exportAllSessionsExcel(sessions, entriesBySessionMap) {
  const XLSX = requireXlsx();
  const summaryRows = [
    ["LAPORAN GABUNGAN SEMUA SESI STOK OPNAME"],
    [`Dicetak pada: ${nowStamp()}`],
    [],
    ["No", "Tanggal", "Judul Sesi", "Gudang", "PIC Counter", "PIC Checker", "Status", "Pembuat", "Item Unik", "Sesuai", "Selisih", "Temuan", "Jml Baris"]
  ];
  const allEntryRows = [
    ["SEMUA BARIS STOK AKTUAL"],
    [],
    ["Tanggal", "Judul Sesi", "Status Sesi", "PIC Counter", "PIC Checker", "Item Code", "Description", "U/M", "Location", "Gudang", "Customer", "Qty Sistem", "Qty Aktual", "Selisih", "Status", "Catatan"]
  ];

  sessions.forEach((s, idx) => {
    const entries = entriesBySessionMap.get(s.id) || [];
    const counts = computeSessionCounts(entries);
    summaryRows.push([
      idx + 1,
      s.sessionDate || "",
      s.title || "",
      s.warehouse || "",
      s.picCounter || "",
      s.picChecker || "",
      s.status === "SELESAI" ? "Selesai" : "Draft",
      s.createdByEmail || "",
      counts.totalItems,
      counts.matchedItems,
      counts.varianceItems,
      counts.unlistedItems,
      entries.length
    ]);
    entries.forEach((e) => {
      const status = e.unlisted
        ? "TEMUAN"
        : isZeroQty(e.variance)
        ? "SESUAI"
        : e.variance > 0
        ? "LEBIH"
        : "KURANG";
      const note = e.unlisted
        ? (e.note ? `[TEMUAN] ${e.note}` : "[TEMUAN]")
        : (e.note || "");
      allEntryRows.push([
        s.sessionDate || "",
        s.title || "",
        s.status === "SELESAI" ? "Selesai" : "Draft",
        s.picCounter || "",
        s.picChecker || "",
        e.itemCode || "",
        e.description || "",
        e.um || "Pcs",
        e.location || "",
        e.gudang || "",
        normalizeCustomerForItem(e.gudang, e.location, e.customer),
        roundQty(e.systemQty),
        roundQty(e.actualQty),
        roundQty(e.variance),
        status,
        note
      ]);
    });
  });

  const wb = XLSX.utils.book_new();
  const ws1 = XLSX.utils.aoa_to_sheet(sanitizeRowsForExcel(summaryRows));
  const ws2 = XLSX.utils.aoa_to_sheet(sanitizeRowsForExcel(allEntryRows));
  ws1["!cols"] = [
    { wch: 5 }, { wch: 12 }, { wch: 28 }, { wch: 16 }, { wch: 16 }, { wch: 16 },
    { wch: 10 }, { wch: 26 }, { wch: 10 }, { wch: 9 }, { wch: 9 }, { wch: 9 }, { wch: 10 }
  ];
  ws2["!cols"] = [
    { wch: 12 }, { wch: 26 }, { wch: 10 }, { wch: 18 }, { wch: 18 }, { wch: 18 }, { wch: 32 }, { wch: 9 },
    { wch: 15 }, { wch: 16 }, { wch: 24 }, { wch: 12 }, { wch: 12 }, { wch: 12 }, { wch: 11 }, { wch: 28 }
  ];
  XLSX.utils.book_append_sheet(wb, ws1, "Ringkasan Sesi");
  XLSX.utils.book_append_sheet(wb, ws2, "Semua Item Aktual");

  const fname = `StokOpname_Semua_Sesi_${new Date().toISOString().slice(0, 10)}.xlsx`;
  XLSX.writeFile(wb, fname);
  return fname;
}

export function exportMasterTemplateExcel() {
  const XLSX = requireXlsx();
  const rows = [
    ["Warehouse", "Item", "Description", "U/M", "Location", "Customer", "Location On Hand"],
    ["DPIL", "DP-330S-T", "330S 50M", "RL", "PFG", "", 995],
    ["DPIL", "DP-S20MK", "THINNER", "CAN", "PFG", "", 9.5],
    ["DPIL", "DP-MFG-001", "CONTOH BARANG MFG", "PCS", "MFG", "PT Contoh Customer", 10]
  ];
  const wb = XLSX.utils.book_new();
  const ws = XLSX.utils.aoa_to_sheet(rows);
  ws["!cols"] = [{ wch: 14 }, { wch: 18 }, { wch: 30 }, { wch: 10 }, { wch: 14 }, { wch: 24 }, { wch: 18 }];
  XLSX.utils.book_append_sheet(wb, ws, "Master Data");
  const fname = "Template_Master_StokOpname.xlsx";
  XLSX.writeFile(wb, fname);
  return fname;
}

export function exportMasterDataExcel(masterItems) {
  const XLSX = requireXlsx();
  const rows = [["Warehouse", "Item", "Description", "U/M", "Location", "Customer", "Location On Hand"]];
  masterItems.forEach((m) => {
    rows.push([
      m.gudang || "",
      m.itemCode || "",
      m.description || "",
      m.um || "Pcs",
      m.location || "",
      normalizeCustomerForItem(m.gudang, m.location, m.customer),
      roundQty(m.qty)
    ]);
  });
  const wb = XLSX.utils.book_new();
  const ws = XLSX.utils.aoa_to_sheet(sanitizeRowsForExcel(rows));
  ws["!cols"] = [{ wch: 16 }, { wch: 20 }, { wch: 36 }, { wch: 10 }, { wch: 16 }, { wch: 24 }, { wch: 18 }];
  XLSX.utils.book_append_sheet(wb, ws, "Master Data");
  const fname = `MasterData_StokOpname_${new Date().toISOString().slice(0, 10)}.xlsx`;
  XLSX.writeFile(wb, fname);
  return fname;
}

function normHeader(h) {
  return String(h ?? "").trim().toLowerCase().replace(/[^a-z0-9]+/g, " ").trim();
}

function detectColumns(headers) {
  const col = {
    gudang: -1,
    itemCode: -1,
    description: -1,
    um: -1,
    location: -1,
    customer: -1,
    qty: -1
  };
  const used = new Set();

  headers.forEach((raw, idx) => {
    const h = normHeader(raw);
    if (!h) return;
    if (col.gudang === -1 && (h === "warehouse" || h === "gudang" || h === "wh" || h === "site")) {
      col.gudang = idx; used.add(idx);
    } else if (col.itemCode === -1 && (h === "item" || h === "item code" || h === "kode barang" || h === "kode" || h === "sku" || h === "barcode")) {
      col.itemCode = idx; used.add(idx);
    } else if (col.description === -1 && (h === "description" || h === "deskripsi" || h === "nama barang" || h === "nama item" || h === "nama")) {
      col.description = idx; used.add(idx);
    } else if (col.um === -1 && (h === "u m" || h === "um" || h === "uom" || h === "unit" || h === "satuan")) {
      col.um = idx; used.add(idx);
    } else if (col.location === -1 && (h === "location" || h === "lokasi" || h === "loc" || h === "bin" || h === "rak")) {
      col.location = idx; used.add(idx);
    } else if (col.customer === -1 && (h === "customer" || h === "nama customer" || h === "customer name" || h === "pelanggan" || h === "cust")) {
      col.customer = idx; used.add(idx);
    } else if (
      col.qty === -1 &&
      (h === "location on hand" || h === "location o" || h.startsWith("location on") || h === "on hand" || h === "qty" || h === "qty sistem" || h === "stok" || h === "stock")
    ) {
      col.qty = idx; used.add(idx);
    }
  });

  // Fallback for "item on hand" if "location on hand" wasn't present
  if (col.qty === -1) {
    headers.forEach((raw, idx) => {
      if (used.has(idx)) return;
      const h = normHeader(raw);
      if (h === "item on hand" || h.includes("on hand") || h.includes("qty")) {
        col.qty = idx; used.add(idx);
      }
    });
  }

  return col;
}

export const MAX_IMPORT_FILE_BYTES = 10 * 1024 * 1024;
export const MAX_IMPORT_ROWS = 50000;
const ALLOWED_IMPORT_EXT = /\.(xlsx|xls|csv|tsv)$/i;

export function validateImportFileMeta(file) {
  if (!file) {
    throw new Error("File tidak ditemukan.");
  }
  const name = String(file.name || "").trim();
  if (!ALLOWED_IMPORT_EXT.test(name)) {
    throw new Error("Format file tidak didukung. Gunakan .xlsx, .xls, .csv, atau .tsv.");
  }
  const size = Number(file.size || 0);
  if (size <= 0) {
    throw new Error("File kosong atau tidak dapat dibaca.");
  }
  if (size > MAX_IMPORT_FILE_BYTES) {
    throw new Error(`Ukuran file melebihi batas maksimal ${MAX_IMPORT_FILE_BYTES / (1024 * 1024)} MB. Pecah file atau simpan sebagai .csv yang lebih ringkas.`);
  }
}

export async function parseMasterFile(file, existingMasterItems = []) {
  validateImportFileMeta(file);
  const XLSX = requireXlsx();
  const buf = await file.arrayBuffer();
  const wb = XLSX.read(buf, { type: "array" });
  const sheetName = wb.SheetNames[0];
  if (!sheetName) throw new Error("File tidak memiliki sheet yang dapat dibaca.");
  const sheet = wb.Sheets[sheetName];
  const matrix = XLSX.utils.sheet_to_json(sheet, { header: 1, defval: "" });
  if (matrix.length < 2) {
    throw new Error("File kosong atau hanya berisi header tanpa baris data.");
  }

  const headerRowIdx = matrix.findIndex((r) => Array.isArray(r) && r.some((cell) => String(cell).trim() !== ""));
  if (headerRowIdx < 0) throw new Error("Baris header tidak ditemukan.");
  if (matrix.length - (headerRowIdx + 1) > MAX_IMPORT_ROWS) {
    throw new Error(`Jumlah baris data melebihi batas maksimal ${MAX_IMPORT_ROWS.toLocaleString("id-ID")} baris per unggahan.`);
  }
  const headers = matrix[headerRowIdx];
  const col = detectColumns(headers);

  if (col.itemCode === -1 || col.description === -1) {
    throw new Error("Kolom wajib \"Item\" dan \"Description\" tidak ditemukan. Gunakan Template Master Data.");
  }

  const matchedColumns = [];
  if (col.gudang >= 0) matchedColumns.push(String(headers[col.gudang]));
  if (col.itemCode >= 0) matchedColumns.push(String(headers[col.itemCode]));
  if (col.description >= 0) matchedColumns.push(String(headers[col.description]));
  if (col.um >= 0) matchedColumns.push(String(headers[col.um]));
  if (col.location >= 0) matchedColumns.push(String(headers[col.location]));
  if (col.customer >= 0) matchedColumns.push(String(headers[col.customer]));
  if (col.qty >= 0) matchedColumns.push(String(headers[col.qty]));

  const existingKeys = new Set(existingMasterItems.map((m) => masterItemKey(m.itemCode, m.gudang, m.location)));
  const seenInFile = new Map();
  let skippedRows = 0;

  for (let i = headerRowIdx + 1; i < matrix.length; i++) {
    const row = matrix[i];
    if (!Array.isArray(row)) continue;
    const itemCode = String(row[col.itemCode] ?? "").trim().slice(0, 64);
    const description = String(row[col.description] ?? "").trim().slice(0, 160);
    if (!itemCode || !description) {
      if (row.some((c) => String(c).trim() !== "")) skippedRows++;
      continue;
    }
    const gudang = col.gudang >= 0 ? String(row[col.gudang] ?? "").trim().slice(0, 80) : "";
    const location = col.location >= 0 ? String(row[col.location] ?? "").trim().slice(0, 60) : "";
    const rawCustomer = col.customer >= 0 ? String(row[col.customer] ?? "").trim() : "";
    const customer = normalizeCustomerForItem(gudang, location, rawCustomer);
    const um = (col.um >= 0 ? String(row[col.um] ?? "").trim() : "") || "Pcs";
    const qty = col.qty >= 0 ? parseSpreadsheetQty(row[col.qty]) : 0;

    const key = masterItemKey(itemCode, gudang, location);
    seenInFile.set(key, {
      itemCode,
      description,
      um: um.slice(0, 24),
      gudang,
      location,
      customer,
      qty
    });
  }

  const items = Array.from(seenInFile.values());
  let newCount = 0;
  let updateCount = 0;
  items.forEach((it) => {
    if (existingKeys.has(masterItemKey(it.itemCode, it.gudang, it.location))) updateCount++;
    else newCount++;
  });

  return {
    fileName: file.name,
    items,
    newCount,
    updateCount,
    skippedRows,
    matchedColumns,
    ignoredColumnCount: Math.max(0, headers.filter((h) => String(h).trim() !== "").length - matchedColumns.length)
  };
}

export function downloadWorkspaceBackupJson({ workspaceTitle, masterItems, sessions, entriesBySessionMap, members }) {
  const payload = {
    app: "StokOpname Web Admin",
    appVersion: APP_VERSION,
    exportedAt: new Date().toISOString(),
    workspaceTitle: workspaceTitle || "Gudang Utama",
    counts: {
      masterItems: masterItems.length,
      sessions: sessions.length,
      members: members.length
    },
    masterItems,
    sessions: sessions.map((s) => ({
      ...s,
      entries: entriesBySessionMap.get(s.id) || []
    })),
    members
  };
  const json = JSON.stringify(payload, null, 2);
  const blob = new Blob([json], { type: "application/json;charset=utf-8" });
  const url = URL.createObjectURL(blob);
  const a = document.createElement("a");
  const fname = `Backup_StokOpname_${safeFileName(workspaceTitle || "workspace")}_${new Date().toISOString().slice(0, 10)}.json`;
  a.href = url;
  a.download = fname;
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
  return fname;
}
