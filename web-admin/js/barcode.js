/**
 * Pure-JS ISO/IEC 15417 Code 128 (Set B) barcode encoder & crisp SVG label renderer.
 * Mirrors Android's BarcodeGenerator.kt 1:1 so printed web labels scan identically.
 */
import { esc } from "./utils.js?v=2.2.0";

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
const QUIET_ZONE_MODULES = 10;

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

export function buildBarcodeSvg(itemCode, { barHeight = 68, moduleWidth = 2 } = {}) {
  const encoded = encodeCode128B(itemCode);
  if (!encoded) {
    return `<div class="helper-text" style="text-align:center;padding:16px;">Kode barang tidak valid untuk Code 128.</div>`;
  }
  const svgWidth = encoded.totalWidth * moduleWidth;
  const rectsXml = encoded.rects
    .map((r) => `<rect x="${r.x * moduleWidth}" y="0" width="${r.w * moduleWidth}" height="${barHeight}" fill="#000000"/>`)
    .join("");
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${svgWidth} ${barHeight}" width="100%" height="${barHeight}" role="img" aria-label="Barcode ${esc(encoded.text)}" style="max-width:100%;height:auto;display:block;background:#ffffff;shape-rendering:crispEdges;">${rectsXml}</svg>`;
}

export function buildLabelCardHtml(item, { showDetails = true } = {}) {
  const code = sanitizeItemCode(item.itemCode);
  const metaParts = [];
  if (item.um) metaParts.push(`U/M: ${item.um}`);
  if (item.location) metaParts.push(`Loc: ${item.location}`);
  if (item.gudang) metaParts.push(`Gdg: ${item.gudang}`);

  return `
    <div class="barcode-label-card">
      ${showDetails && item.description ? `<div class="bl-desc">${esc(item.description)}</div>` : ""}
      ${showDetails && metaParts.length ? `<div class="bl-meta">${esc(metaParts.join(" • "))}</div>` : ""}
      <div class="bl-svg">${buildBarcodeSvg(code)}</div>
      <div class="bl-code mono">${esc(code || "-")}</div>
    </div>
  `;
}

export function downloadBarcodeSvg(item, { showDetails = true } = {}) {
  const encoded = encodeCode128B(item.itemCode);
  if (!encoded) throw new Error("Item Code tidak valid untuk dibuat barcode.");
  const moduleWidth = 3;
  const barHeight = 96;
  const svgWidth = Math.max(360, encoded.totalWidth * moduleWidth);
  const offsetX = Math.floor((svgWidth - encoded.totalWidth * moduleWidth) / 2);
  const headerHeight = showDetails ? 56 : 16;
  const footerHeight = 40;
  const totalHeight = headerHeight + barHeight + footerHeight;

  const rectsXml = encoded.rects
    .map((r) => `<rect x="${offsetX + r.x * moduleWidth}" y="${headerHeight}" width="${r.w * moduleWidth}" height="${barHeight}" fill="#000"/>`)
    .join("");
  const meta = [
    item.um ? `U/M: ${item.um}` : "",
    item.location ? `Loc: ${item.location}` : "",
    item.gudang ? `Gdg: ${item.gudang}` : ""
  ].filter(Boolean).join(" • ");

  const svg = `<?xml version="1.0" encoding="UTF-8"?>
<svg xmlns="http://www.w3.org/2000/svg" width="${svgWidth}" height="${totalHeight}" viewBox="0 0 ${svgWidth} ${totalHeight}">
  <rect width="${svgWidth}" height="${totalHeight}" fill="#ffffff"/>
  ${showDetails && item.description ? `<text x="${svgWidth / 2}" y="24" font-family="Inter, Arial, sans-serif" font-size="16" font-weight="700" fill="#0f172a" text-anchor="middle">${esc(item.description)}</text>` : ""}
  ${showDetails && meta ? `<text x="${svgWidth / 2}" y="44" font-family="Inter, Arial, sans-serif" font-size="12" fill="#475569" text-anchor="middle">${esc(meta)}</text>` : ""}
  ${rectsXml}
  <text x="${svgWidth / 2}" y="${headerHeight + barHeight + 26}" font-family="JetBrains Mono, monospace" font-size="18" font-weight="700" fill="#0f172a" text-anchor="middle">${esc(encoded.text)}</text>
</svg>`;

  const blob = new Blob([svg], { type: "image/svg+xml;charset=utf-8" });
  const url = URL.createObjectURL(blob);
  const a = document.createElement("a");
  a.href = url;
  a.download = `Barcode_${encoded.text.replace(/[^a-zA-Z0-9_-]+/g, "_")}.svg`;
  document.body.appendChild(a);
  a.click();
  a.remove();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}

export function openPrintLabelsWindow(items, { showDetails = true, title = "Label Barcode StokOpname" } = {}) {
  const win = window.open("", "_blank", "width=900,height=700");
  if (!win) {
    throw new Error("Popup diblokir oleh browser. Izinkan popup untuk mencetak label.");
  }
  const cards = items.map((item) => buildLabelCardHtml(item, { showDetails })).join("");
  win.document.write(`<!DOCTYPE html>
<html lang="id">
<head>
  <meta charset="UTF-8" />
  <title>${esc(title)}</title>
  <style>
    body { margin: 16px; font-family: Inter, Arial, sans-serif; color: #0f172a; background: #fff; }
    .toolbar { display: flex; justify-content: space-between; align-items: center; margin-bottom: 16px; padding-bottom: 12px; border-bottom: 1px solid #e2e8f0; }
    .btn { padding: 8px 16px; border: 1px solid #1d4ed8; background: #1d4ed8; color: #fff; border-radius: 8px; font-weight: 700; cursor: pointer; }
    .grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(240px, 1fr)); gap: 12px; }
    .barcode-label-card { border: 1px solid #cbd5e1; border-radius: 10px; padding: 12px; text-align: center; page-break-inside: avoid; break-inside: avoid; background: #fff; }
    .bl-desc { font-size: 12px; font-weight: 700; margin-bottom: 2px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
    .bl-meta { font-size: 10px; color: #475569; margin-bottom: 6px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
    .bl-svg { margin: 4px 0; }
    .bl-code { font-family: monospace; font-size: 13px; font-weight: 700; letter-spacing: 0.04em; margin-top: 4px; }
    @media print {
      .toolbar { display: none; }
      body { margin: 6mm; }
      .grid { grid-template-columns: repeat(3, 1fr); gap: 8px; }
    }
  </style>
</head>
<body>
  <div class="toolbar">
    <strong>${esc(title)} (${items.length} label)</strong>
    <button class="btn" onclick="window.print()">Cetak Sekarang</button>
  </div>
  <div class="grid">${cards}</div>
</body>
</html>`);
  win.document.close();
}
