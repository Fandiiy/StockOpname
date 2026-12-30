/**
 * Pure-JS barcode label renderer supporting:
 * - ISO/IEC 15417 Code 128 (Set B) with wider quiet zone (12 modules) & taller bars
 * - ISO/IEC 18004 QR Code (EC Level M) via qrcode.js for fast mobile scanning on long codes
 */
import { buildQrSvg, encodeQrCode } from "./qrcode.js?v=2.2.8";
import { esc, normalizeCustomerForItem } from "./utils.js?v=2.2.8";

const PATTERNS = [
  "212222", "222122", "222221", "121223", "121322", "131222", "122213", "122312",
  "132212", "221213", "221312", "231212", "112232", "122132", "122231", "113222",
  "123122", "123221", "223211", "221132", "221231", "213212", "223112", "312131",
  "311222", "321122", "321221", "312212", "322112", "322211", "212123", "212321",
  "232121", "111323", "131123", "131321", "112313", "132113", "132311", "211313",
  "231113", "231311", "112133", "112331", "132131", "113123", "113321", "133121",
  "313121", "211331", "231131", "213113", "213311", "213131", "311123", "311321",
  "331121", "312113", "312311", "332111", "314111", "221411", "431111", "111224",
  "111422", "121124", "121421", "141122", "141221", "112214", "112412", "122114",
  "122411", "142112", "142211", "241211", "221114", "413111", "241112", "134111",
  "111242", "121142", "121241", "114212", "124112", "124211", "411212", "421112",
  "421211", "212141", "214121", "412121", "111143", "111341", "131141", "114113",
  "114311", "411113", "411311", "113141", "114131", "311141", "411131", "211412",
  "211214", "211232", "2331112"
];

const START_CODE_B = 104;
const STOP_CODE = 106;
export const QUIET_ZONE_MODULES = 12;
export const AUTO_QR_MIN_LENGTH = 15;

export function sanitizeItemCode(raw) {
  return String(raw ?? "")
    .trim()
    .split("")
    .filter((ch) => {
      const c = ch.charCodeAt(0);
      return c >= 32 && c <= 126;
    })
    .join("")
    .slice(0, 64);
}

/**
 * Resolves effective label symbology:
 * - "qr" -> QR Code
 * - "code128" -> Code 128 Set B
 * - "auto" -> QR Code for codes >= 15 chars (denser 1D bars hurt phone scans), Code 128 otherwise
 */
export function resolveLabelFormat(rawText, requestedFormat = "auto") {
  if (requestedFormat === "qr") return "qr";
  if (requestedFormat === "code128") return "code128";
  const clean = sanitizeItemCode(rawText);
  return clean.length >= AUTO_QR_MIN_LENGTH ? "qr" : "code128";
}

export function encodeCode128B(rawText) {
  const text = sanitizeItemCode(rawText);
  if (!text) return null;

  const codes = [START_CODE_B];
  let checksum = START_CODE_B;
  for (let i = 0; i < text.length; i++) {
    const val = text.charCodeAt(i) - 32;
    codes.push(val);
    checksum += val * (i + 1);
  }
  codes.push(checksum % 103);
  codes.push(STOP_CODE);

  const rects = [];
  let cursor = QUIET_ZONE_MODULES;
  for (const code of codes) {
    const pat = PATTERNS[code];
    for (let j = 0; j < pat.length; j++) {
      const width = Number(pat[j]);
      if (j % 2 === 0) {
        rects.push({ x: cursor, w: width });
      }
      cursor += width;
    }
  }
  return { rects, totalWidth: cursor + QUIET_ZONE_MODULES, text };
}

export function buildBarcodeSvg(itemCode, { barHeight = 84, moduleWidth = 2 } = {}) {
  const encoded = encodeCode128B(itemCode);
  if (!encoded) {
    return `<div class="helper-text" style="text-align:center;padding:16px;">Kode barang tidak valid untuk Code 128.</div>`;
  }
  const intModule = Math.max(2, Math.round(moduleWidth));
  const svgWidth = encoded.totalWidth * intModule;
  const rectsXml = encoded.rects
    .map((r) => `<rect x="${r.x * intModule}" y="0" width="${r.w * intModule}" height="${barHeight}" fill="#000000"/>`)
    .join("");
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${svgWidth} ${barHeight}" width="100%" height="${barHeight}" role="img" aria-label="Barcode ${esc(encoded.text)}" style="max-width:100%;height:auto;display:block;background:#ffffff;shape-rendering:crispEdges;"><rect width="${svgWidth}" height="${barHeight}" fill="#ffffff"/>${rectsXml}</svg>`;
}

export function buildLabelCardHtml(item, { showDetails = true, format = "auto" } = {}) {
  const code = sanitizeItemCode(item.itemCode);
  const resolved = resolveLabelFormat(code, format);
  const metaParts = [];
  if (item.um) metaParts.push(`U/M: ${item.um}`);
  if (item.location) metaParts.push(`Loc: ${item.location}`);
  if (item.gudang) metaParts.push(`Gdg: ${item.gudang}`);
  const cust = normalizeCustomerForItem(item.gudang, item.location, item.customer);
  if (cust) metaParts.push(`Cust: ${cust}`);

  const graphicHtml =
    resolved === "qr"
      ? buildQrSvg(code, { moduleSize: 4, quietZone: 4, displaySize: 132 })
      : buildBarcodeSvg(code, { barHeight: 84, moduleWidth: 2 });

  const formatTag = resolved === "qr" ? "QR" : "C128";

  return `
    <div class="barcode-label-card ${resolved === "qr" ? "is-qr" : "is-c128"}">
      ${showDetails && item.description ? `<div class="bl-desc">${esc(item.description)}</div>` : ""}
      ${showDetails && metaParts.length ? `<div class="bl-meta">${esc(metaParts.join(" • "))}</div>` : ""}
      <div class="bl-svg">${graphicHtml}</div>
      <div class="bl-code mono">${esc(code || "-")} <span class="bl-fmt">${formatTag}</span></div>
    </div>
  `;
}

export function downloadBarcodeSvg(item, { showDetails = true, format = "auto" } = {}) {
  const code = sanitizeItemCode(item.itemCode);
  if (!code) throw new Error("Item Code tidak valid untuk dibuat label.");
  const resolved = resolveLabelFormat(code, format);
  const cust = normalizeCustomerForItem(item.gudang, item.location, item.customer);
  const meta = [
    item.um ? `U/M: ${item.um}` : "",
    item.location ? `Loc: ${item.location}` : "",
    item.gudang ? `Gdg: ${item.gudang}` : "",
    cust ? `Cust: ${cust}` : ""
  ].filter(Boolean).join(" • ");

  let svg = "";
  let prefix = "Barcode";

  if (resolved === "qr") {
    const qr = encodeQrCode(code);
    if (!qr) throw new Error("Item Code tidak valid untuk dibuat QR Code.");
    prefix = "QR";
    const moduleSize = 6;
    const quietZone = 4;
    const qrPx = (qr.size + quietZone * 2) * moduleSize;
    const svgWidth = Math.max(360, qrPx + 48);
    const offsetX = Math.floor((svgWidth - qrPx) / 2);
    const headerHeight = showDetails ? 56 : 16;
    const footerHeight = 44;
    const totalHeight = headerHeight + qrPx + footerHeight;
    const parts = [];
    for (let r = 0; r < qr.size; r++) {
      let c = 0;
      while (c < qr.size) {
        if (qr.modules[r][c] === 1) {
          const start = c;
          while (c < qr.size && qr.modules[r][c] === 1) c++;
          parts.push(`<rect x="${offsetX + (start + quietZone) * moduleSize}" y="${headerHeight + (r + quietZone) * moduleSize}" width="${(c - start) * moduleSize}" height="${moduleSize}" fill="#000"/>`);
        } else {
          c++;
        }
      }
    }
    svg = `<?xml version="1.0" encoding="UTF-8"?>
<svg xmlns="http://www.w3.org/2000/svg" width="${svgWidth}" height="${totalHeight}" viewBox="0 0 ${svgWidth} ${totalHeight}" shape-rendering="crispEdges">
  <rect width="${svgWidth}" height="${totalHeight}" fill="#ffffff"/>
  ${showDetails && item.description ? `<text x="${svgWidth / 2}" y="24" font-family="Inter, Arial, sans-serif" font-size="16" font-weight="700" fill="#0f172a" text-anchor="middle">${esc(item.description)}</text>` : ""}
  ${showDetails && meta ? `<text x="${svgWidth / 2}" y="44" font-family="Inter, Arial, sans-serif" font-size="12" fill="#475569" text-anchor="middle">${esc(meta)}</text>` : ""}
  ${parts.join("")}
  <text x="${svgWidth / 2}" y="${headerHeight + qrPx + 28}" font-family="JetBrains Mono, monospace" font-size="17" font-weight="700" fill="#0f172a" text-anchor="middle">${esc(qr.text)}</text>
</svg>`;
  } else {
    const encoded = encodeCode128B(code);
    if (!encoded) throw new Error("Item Code tidak valid untuk dibuat barcode.");
    const moduleWidth = 3;
    const barHeight = 112;
    const svgWidth = Math.max(420, encoded.totalWidth * moduleWidth);
    const offsetX = Math.floor((svgWidth - encoded.totalWidth * moduleWidth) / 2);
    const headerHeight = showDetails ? 56 : 16;
    const footerHeight = 42;
    const totalHeight = headerHeight + barHeight + footerHeight;
    const rectsXml = encoded.rects
      .map((r) => `<rect x="${offsetX + r.x * moduleWidth}" y="${headerHeight}" width="${r.w * moduleWidth}" height="${barHeight}" fill="#000"/>`)
      .join("");
    svg = `<?xml version="1.0" encoding="UTF-8"?>
<svg xmlns="http://www.w3.org/2000/svg" width="${svgWidth}" height="${totalHeight}" viewBox="0 0 ${svgWidth} ${totalHeight}" shape-rendering="crispEdges">
  <rect width="${svgWidth}" height="${totalHeight}" fill="#ffffff"/>
  ${showDetails && item.description ? `<text x="${svgWidth / 2}" y="24" font-family="Inter, Arial, sans-serif" font-size="16" font-weight="700" fill="#0f172a" text-anchor="middle">${esc(item.description)}</text>` : ""}
  ${showDetails && meta ? `<text x="${svgWidth / 2}" y="44" font-family="Inter, Arial, sans-serif" font-size="12" fill="#475569" text-anchor="middle">${esc(meta)}</text>` : ""}
  ${rectsXml}
  <text x="${svgWidth / 2}" y="${headerHeight + barHeight + 28}" font-family="JetBrains Mono, monospace" font-size="18" font-weight="700" fill="#0f172a" text-anchor="middle">${esc(encoded.text)}</text>
</svg>`;
  }

  const blob = new Blob([svg], { type: "image/svg+xml;charset=utf-8" });
  const url = URL.createObjectURL(blob);
  const a = document.createElement("a");
  a.href = url;
  a.download = `${prefix}_${code.replace(/[^a-zA-Z0-9_-]+/g, "_")}.svg`;
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}

export function openPrintLabelsWindow(
  items,
  { showDetails = true, title = "Label Barcode StokOpname", format = "auto", columns = 0 } = {}
) {
  const win = window.open("", "_blank", "width=960,height=720");
  if (!win) {
    throw new Error("Popup diblokir oleh browser. Izinkan popup untuk mencetak label.");
  }

  // Smart default: use 2 wide columns when any Code 128 label has a long code (>= 15 chars)
  const hasLongC128 = items.some((it) => {
    const code = sanitizeItemCode(it.itemCode);
    return resolveLabelFormat(code, format) === "code128" && code.length >= AUTO_QR_MIN_LENGTH;
  });
  const printCols = columns === 2 || columns === 3 ? columns : hasLongC128 ? 2 : 3;

  const cards = items.map((item) => buildLabelCardHtml(item, { showDetails, format })).join("");
  win.document.open();
  win.document.write(`<!DOCTYPE html>
<html lang="id">
<head>
  <meta charset="UTF-8" />
  <title>${esc(title)}</title>
  <style>
    body { margin: 16px; font-family: Inter, Arial, sans-serif; color: #0f172a; background: #fff; }
    .toolbar { display: flex; justify-content: space-between; align-items: center; gap: 12px; flex-wrap: wrap; margin-bottom: 16px; padding-bottom: 12px; border-bottom: 1px solid #e2e8f0; }
    .btn { padding: 8px 16px; border: 1px solid #0f766e; background: #0f766e; color: #fff; border-radius: 8px; font-weight: 700; cursor: pointer; }
    .grid { display: grid; grid-template-columns: repeat(${printCols}, minmax(0, 1fr)); gap: 12px; }
    .barcode-label-card { border: 1px solid #cbd5e1; border-radius: 10px; padding: 14px 12px; text-align: center; page-break-inside: avoid; break-inside: avoid; background: #fff; }
    .bl-desc { font-size: 12px; font-weight: 700; margin-bottom: 2px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
    .bl-meta { font-size: 10px; color: #475569; margin-bottom: 8px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
    .bl-svg { margin: 4px auto; padding: 4px 6px; background: #fff; }
    .bl-code { font-family: monospace; font-size: 12px; font-weight: 700; letter-spacing: 0.03em; margin-top: 6px; word-break: break-all; }
    .bl-fmt { display: inline-block; font-size: 9px; font-weight: 700; color: #475569; border: 1px solid #cbd5e1; border-radius: 4px; padding: 0 4px; margin-left: 4px; vertical-align: middle; }
    @media print {
      .toolbar { display: none; }
      body { margin: 6mm; }
      .grid { grid-template-columns: repeat(${printCols}, minmax(0, 1fr)); gap: 8px; }
      .barcode-label-card { padding: 10px 8px; }
    }
  </style>
</head>
<body>
  <div class="toolbar">
    <div>
      <strong>${esc(title)}</strong> (${items.length} label • ${printCols} kolom)
    </div>
    <button type="button" class="btn" id="btn-print-labels">Cetak Sekarang</button>
  </div>
  <div class="grid">${cards}</div>
</body>
</html>`);
  win.document.close();

  const printBtn = win.document.getElementById("btn-print-labels");
  if (printBtn) {
    printBtn.addEventListener("click", () => {
      win.focus();
      win.print();
    });
  }

  win.focus();
}
