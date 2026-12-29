/**
 * Printable official report (Berita Acara Stok Opname) ready for Print / Save as PDF.
 * All dynamic values are strictly escaped with `esc()`.
 */
import {
  computeVariance,
  EPSILON,
  esc,
  formatDateTime,
  formatIsoDate,
  formatQty,
  formatSignedQty,
  isZeroQty,
  normalizeCustomerForItem,
  roundQty,
  summarizeByItem
} from "./utils.js?v=2.2.2";

export function openBeritaAcaraPrintWindow(session, entries, workspaceTitle = "Gudang Utama") {
  const win = window.open("", "_blank", "width=980,height=760");
  if (!win) {
    throw new Error("Popup browser diblokir. Izinkan popup untuk mencetak Berita Acara / PDF.");
  }

  const summaries = summarizeByItem(entries);
  const totalSystem = roundQty(summaries.reduce((a, s) => a + s.systemQty, 0));
  const totalActual = roundQty(summaries.reduce((a, s) => a + s.totalActualQty, 0));
  const totalVariance = computeVariance(totalActual, totalSystem);
  const matched = summaries.filter((s) => !s.unlisted && isZeroQty(s.netVariance)).length;
  const surplus = summaries.filter((s) => !s.unlisted && s.netVariance > EPSILON).length;
  const shortage = summaries.filter((s) => !s.unlisted && s.netVariance < -EPSILON).length;
  const unlistedCount = summaries.filter((s) => s.unlisted).length;

  const printedAt = formatDateTime(new Date());
  const rowsHtml = summaries.length === 0
    ? `<tr><td colspan="10" style="text-align:center;color:#64748b;padding:18px;">Belum ada item yang dihitung pada sesi ini.</td></tr>`
    : summaries
        .map((s, idx) => {
          const status = s.unlisted
            ? "TEMUAN"
            : isZeroQty(s.netVariance)
            ? "SESUAI"
            : s.netVariance > 0
            ? "LEBIH"
            : "KURANG";
          const statusColor = s.unlisted || s.netVariance > EPSILON
            ? "#92400e"
            : isZeroQty(s.netVariance)
            ? "#065f46"
            : "#991b1b";
          const customer = normalizeCustomerForItem(s.gudang, s.location, s.customer);
          return `
            <tr>
              <td class="num">${idx + 1}</td>
              <td class="mono"><strong>${esc(s.itemCode)}</strong></td>
              <td>${esc(s.description)}</td>
              <td>${esc(s.um || "Pcs")}</td>
              <td>${esc([s.gudang, s.location].filter(Boolean).join(" / ") || "-")}</td>
              <td>${esc(customer || "-")}</td>
              <td class="num mono">${s.unlisted ? "-" : formatQty(s.systemQty)}</td>
              <td class="num mono"><strong>${formatQty(s.totalActualQty)}</strong></td>
              <td class="num mono" style="color:${statusColor};font-weight:700;">${s.unlisted ? "TEMUAN" : formatSignedQty(s.netVariance)}</td>
              <td style="text-align:center;color:${statusColor};font-weight:700;font-size:10px;">${status}</td>
            </tr>
          `;
        })
        .join("");

  const html = `<!DOCTYPE html>
<html lang="id">
<head>
  <meta charset="UTF-8" />
  <title>Berita Acara Opname — ${esc(session.title)}</title>
  <style>
    * { box-sizing: border-box; }
    body {
      font-family: "Inter", system-ui, -apple-system, Segoe UI, Roboto, Arial, sans-serif;
      color: #0f172a;
      margin: 0;
      padding: 24px 28px;
      font-size: 12px;
      line-height: 1.45;
      background: #fff;
    }
    .toolbar {
      display: flex;
      justify-content: flex-end;
      gap: 8px;
      margin-bottom: 16px;
    }
    .btn {
      font-family: inherit;
      font-size: 12px;
      font-weight: 600;
      padding: 7px 14px;
      border-radius: 7px;
      border: 1px solid #cbd5e1;
      background: #fff;
      cursor: pointer;
    }
    .btn-primary {
      background: #1d4ed8;
      border-color: #1d4ed8;
      color: #fff;
    }
    .doc-header {
      border-bottom: 2px solid #0f172a;
      padding-bottom: 12px;
      margin-bottom: 14px;
      display: flex;
      justify-content: space-between;
      align-items: flex-start;
      gap: 16px;
    }
    .doc-header h1 {
      margin: 0;
      font-size: 18px;
      letter-spacing: 0.02em;
      text-transform: uppercase;
    }
    .doc-header .sub {
      color: #475569;
      font-size: 12px;
      margin-top: 2px;
    }
    .status-pill {
      display: inline-block;
      padding: 4px 10px;
      border-radius: 999px;
      font-size: 11px;
      font-weight: 700;
      border: 1px solid #cbd5e1;
      background: ${session.status === "SELESAI" ? "#ecfdf5" : "#eff6ff"};
      color: ${session.status === "SELESAI" ? "#065f46" : "#1d4ed8"};
    }
    .meta-grid {
      display: grid;
      grid-template-columns: 1fr 1fr;
      gap: 6px 24px;
      margin-bottom: 14px;
      background: #f8fafc;
      border: 1px solid #e2e8f0;
      border-radius: 8px;
      padding: 12px 14px;
    }
    .meta-row { display: flex; gap: 8px; }
    .meta-label { width: 125px; color: #64748b; flex-shrink: 0; }
    .summary-grid {
      display: grid;
      grid-template-columns: repeat(5, 1fr);
      gap: 8px;
      margin-bottom: 14px;
    }
    .sum-box {
      border: 1px solid #e2e8f0;
      border-radius: 8px;
      padding: 8px 10px;
      text-align: center;
    }
    .sum-label { font-size: 10px; text-transform: uppercase; color: #64748b; font-weight: 700; }
    .sum-val { font-size: 16px; font-weight: 800; margin-top: 2px; }
    table {
      width: 100%;
      border-collapse: collapse;
      font-size: 11px;
      margin-bottom: 18px;
    }
    th {
      background: #f1f5f9;
      border: 1px solid #cbd5e1;
      padding: 6px 7px;
      text-align: left;
      font-size: 10px;
      text-transform: uppercase;
      letter-spacing: 0.03em;
    }
    td {
      border: 1px solid #e2e8f0;
      padding: 5px 7px;
      vertical-align: top;
    }
    .num { text-align: right; }
    .mono { font-family: "JetBrains Mono", ui-monospace, Menlo, Consolas, monospace; }
    tfoot td {
      background: #f8fafc;
      font-weight: 700;
      border-top: 2px solid #94a3b8;
    }
    .sig-grid {
      display: grid;
      grid-template-columns: repeat(3, 1fr);
      gap: 24px;
      margin-top: 28px;
      page-break-inside: avoid;
    }
    .sig-box {
      text-align: center;
      display: flex;
      flex-direction: column;
      align-items: center;
    }
    .sig-role { font-weight: 700; font-size: 11px; color: #334155; }
    .sig-space { height: 64px; }
    .sig-line {
      width: 80%;
      border-top: 1px solid #0f172a;
      padding-top: 4px;
      font-weight: 700;
      font-size: 12px;
    }
    .sig-caption { font-size: 10px; color: #64748b; }
    .footer-note {
      margin-top: 18px;
      font-size: 10px;
      color: #64748b;
      border-top: 1px dashed #cbd5e1;
      padding-top: 8px;
      display: flex;
      justify-content: space-between;
    }
    @media print {
      .toolbar { display: none !important; }
      body { padding: 8px 10px; }
      @page { size: A4 portrait; margin: 12mm; }
    }
  </style>
</head>
<body>
  <div class="toolbar">
    <button type="button" class="btn" id="btn-close-report">Tutup</button>
    <button type="button" class="btn btn-primary" id="btn-print-report">Cetak / Simpan PDF</button>
  </div>

  <div class="doc-header">
    <div>
      <h1>Berita Acara Stok Opname</h1>
      <div class="sub">${esc(workspaceTitle)} • Laporan Rekapitulasi Hasil Penghitungan Fisik</div>
    </div>
    <div style="text-align:right;">
      <span class="status-pill">${esc(session.status === "SELESAI" ? "SELESAI (FINAL)" : "DRAFT (SEMENTARA)")}</span>
      <div class="sub" style="margin-top:4px;">Dicetak: ${esc(printedAt)}</div>
    </div>
  </div>

  <div class="meta-grid">
    <div class="meta-row"><span class="meta-label">Judul Sesi</span><strong>${esc(session.title)}</strong></div>
    <div class="meta-row"><span class="meta-label">PIC Counter</span><strong>${esc(session.picCounter || "-")}</strong></div>
    <div class="meta-row"><span class="meta-label">Tanggal Opname</span><span>${esc(formatIsoDate(session.sessionDate))}</span></div>
    <div class="meta-row"><span class="meta-label">PIC Checker</span><strong>${esc(session.picChecker || "-")}</strong></div>
    <div class="meta-row"><span class="meta-label">Gudang / Area</span><span>${esc(session.warehouse || "-")}</span></div>
    <div class="meta-row"><span class="meta-label">Pembuat Sesi</span><span>${esc(session.createdByEmail || "-")}</span></div>
    ${session.notes ? `<div class="meta-row" style="grid-column:1/-1;"><span class="meta-label">Catatan</span><span>${esc(session.notes)}</span></div>` : ""}
  </div>

  <div class="summary-grid">
    <div class="sum-box"><div class="sum-label">Item Unik</div><div class="sum-val">${summaries.length}</div></div>
    <div class="sum-box"><div class="sum-label">Sesuai</div><div class="sum-val" style="color:#065f46;">${matched}</div></div>
    <div class="sum-box"><div class="sum-label">Lebih (+)</div><div class="sum-val" style="color:#92400e;">${surplus}</div></div>
    <div class="sum-box"><div class="sum-label">Kurang (-)</div><div class="sum-val" style="color:#991b1b;">${shortage}</div></div>
    <div class="sum-box"><div class="sum-label">Temuan</div><div class="sum-val" style="color:#92400e;">${unlistedCount}</div></div>
  </div>

  <table>
    <thead>
      <tr>
        <th class="num" style="width:32px;">No</th>
        <th style="width:110px;">Item Code</th>
        <th>Description</th>
        <th style="width:46px;">U/M</th>
        <th style="width:92px;">Gudang / Loc</th>
        <th style="width:105px;">Customer</th>
        <th class="num" style="width:66px;">Qty Sistem</th>
        <th class="num" style="width:66px;">Total Aktual</th>
        <th class="num" style="width:70px;">Selisih</th>
        <th style="text-align:center;width:60px;">Status</th>
      </tr>
    </thead>
    <tbody>${rowsHtml}</tbody>
    ${
      summaries.length > 0
        ? `<tfoot>
            <tr>
              <td colspan="6" style="text-align:right;">TOTAL (${entries.length} baris input)</td>
              <td class="num mono">${formatQty(totalSystem)}</td>
              <td class="num mono">${formatQty(totalActual)}</td>
              <td class="num mono">${formatSignedQty(totalVariance)}</td>
              <td></td>
            </tr>
          </tfoot>`
        : ""
    }
  </table>

  <div class="sig-grid">
    <div class="sig-box">
      <div class="sig-role">Dihitung Oleh</div>
      <div class="sig-space"></div>
      <div class="sig-line">${esc(session.picCounter || "( .......................... )")}</div>
      <div class="sig-caption">PIC Counter</div>
    </div>
    <div class="sig-box">
      <div class="sig-role">Diperiksa Oleh</div>
      <div class="sig-space"></div>
      <div class="sig-line">${esc(session.picChecker || "( .......................... )")}</div>
      <div class="sig-caption">PIC Checker</div>
    </div>
    <div class="sig-box">
      <div class="sig-role">Disetujui / Mengetahui</div>
      <div class="sig-space"></div>
      <div class="sig-line">( .......................... )</div>
      <div class="sig-caption">Admin / Kepala Gudang</div>
    </div>
  </div>

  <div class="footer-note">
    <span>Dokumen dihasilkan otomatis dari StokOpname Web Admin</span>
    <span>Total Baris Input: ${entries.length}</span>
  </div>
</body>
</html>`;

  win.document.open();
  win.document.write(html);
  win.document.close();

  const closeBtn = win.document.getElementById("btn-close-report");
  if (closeBtn) {
    closeBtn.addEventListener("click", () => {
      win.close();
    });
  }
  const printBtn = win.document.getElementById("btn-print-report");
  if (printBtn) {
    printBtn.addEventListener("click", () => {
      win.focus();
      win.print();
    });
  }

  win.focus();
}
