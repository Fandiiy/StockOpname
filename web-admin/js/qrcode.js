/**
 * Pure-JS ISO/IEC 18004 QR Code encoder & crisp SVG renderer (Byte mode, EC Level M, Versions 1–6).
 * Zero external dependencies, works 100% offline, supports up to 106 UTF-8 bytes
 * (comfortably exceeding StokOpname's 64-character Item Code limit).
 */
import { esc } from "./utils.js?v=2.2.1";

// Error Correction Level M parameters for Versions 1–6
// [version, totalCodewords, ecPerBlock, numBlocks, dataPerBlock]
const VERSION_TABLE = [
  null,
  { version: 1, size: 21, totalCW: 26, ecPerBlock: 10, numBlocks: 1, dataPerBlock: 16, maxBytes: 14, align: [] },
  { version: 2, size: 25, totalCW: 44, ecPerBlock: 16, numBlocks: 1, dataPerBlock: 28, maxBytes: 26, align: [6, 18] },
  { version: 3, size: 29, totalCW: 70, ecPerBlock: 26, numBlocks: 1, dataPerBlock: 44, maxBytes: 42, align: [6, 22] },
  { version: 4, size: 33, totalCW: 100, ecPerBlock: 18, numBlocks: 2, dataPerBlock: 32, maxBytes: 62, align: [6, 26] },
  { version: 5, size: 37, totalCW: 134, ecPerBlock: 24, numBlocks: 2, dataPerBlock: 43, maxBytes: 84, align: [6, 30] },
  { version: 6, size: 41, totalCW: 172, ecPerBlock: 16, numBlocks: 4, dataPerBlock: 27, maxBytes: 106, align: [6, 34] }
];

// GF(256) log/exp tables with primitive polynomial 0x11D
const GF_EXP = new Uint8Array(512);
const GF_LOG = new Uint8Array(256);
(() => {
  let x = 1;
  for (let i = 0; i < 255; i++) {
    GF_EXP[i] = x;
    GF_LOG[x] = i;
    x <<= 1;
    if (x & 0x100) x ^= 0x11d;
  }
  for (let i = 255; i < 512; i++) {
    GF_EXP[i] = GF_EXP[i - 255];
  }
})();

function gfMul(a, b) {
  if (a === 0 || b === 0) return 0;
  return GF_EXP[GF_LOG[a] + GF_LOG[b]];
}

export function rsGeneratorPoly(degree) {
  let poly = new Uint8Array([1]);
  for (let i = 0; i < degree; i++) {
    const next = new Uint8Array(poly.length + 1);
    const root = GF_EXP[i];
    for (let j = 0; j < poly.length; j++) {
      next[j] ^= poly[j];
      next[j + 1] ^= gfMul(poly[j], root);
    }
    poly = next;
  }
  return poly;
}

export function rsComputeEC(data, ecLen) {
  const gen = rsGeneratorPoly(ecLen);
  const rem = new Uint8Array(ecLen);
  for (let i = 0; i < data.length; i++) {
    const factor = data[i] ^ rem[0];
    rem.copyWithin(0, 1);
    rem[ecLen - 1] = 0;
    if (factor !== 0) {
      for (let j = 0; j < ecLen; j++) {
        rem[j] ^= gfMul(gen[j + 1], factor);
      }
    }
  }
  return rem;
}

function selectVersion(byteLength) {
  for (let v = 1; v < VERSION_TABLE.length; v++) {
    if (byteLength <= VERSION_TABLE[v].maxBytes) return VERSION_TABLE[v];
  }
  return null;
}

function buildDataCodewords(bytes, ver) {
  const totalDataCW = ver.dataPerBlock * ver.numBlocks;
  const bits = [];
  const pushBits = (val, len) => {
    for (let i = len - 1; i >= 0; i--) bits.push((val >>> i) & 1);
  };

  // Mode indicator: Byte (0100)
  pushBits(0b0100, 4);
  // Character count indicator (8 bits for Versions 1–9 Byte mode)
  pushBits(bytes.length, 8);
  // Payload bytes
  for (const b of bytes) pushBits(b, 8);
  // Terminator (up to 4 zero bits)
  const maxBits = totalDataCW * 8;
  const termLen = Math.min(4, maxBits - bits.length);
  pushBits(0, termLen);
  // Pad to byte boundary
  while (bits.length % 8 !== 0) bits.push(0);

  const codewords = new Uint8Array(totalDataCW);
  let idx = 0;
  for (let i = 0; i < bits.length; i += 8) {
    let byte = 0;
    for (let j = 0; j < 8; j++) byte = (byte << 1) | bits[i + j];
    codewords[idx++] = byte;
  }
  // Alternate pad codewords 0xEC, 0x11
  let padToggle = true;
  while (idx < totalDataCW) {
    codewords[idx++] = padToggle ? 0xec : 0x11;
    padToggle = !padToggle;
  }
  return codewords;
}

function interleaveCodewords(dataCW, ver) {
  const dataBlocks = [];
  const ecBlocks = [];
  let offset = 0;
  for (let b = 0; b < ver.numBlocks; b++) {
    const block = dataCW.slice(offset, offset + ver.dataPerBlock);
    offset += ver.dataPerBlock;
    dataBlocks.push(block);
    ecBlocks.push(rsComputeEC(block, ver.ecPerBlock));
  }

  const out = [];
  for (let i = 0; i < ver.dataPerBlock; i++) {
    for (let b = 0; b < ver.numBlocks; b++) out.push(dataBlocks[b][i]);
  }
  for (let i = 0; i < ver.ecPerBlock; i++) {
    for (let b = 0; b < ver.numBlocks; b++) out.push(ecBlocks[b][i]);
  }
  return out;
}

function createMatrix(size) {
  return Array.from({ length: size }, () => new Int8Array(size).fill(-1));
}

function placeFinder(mat, row, col) {
  const size = mat.length;
  for (let dr = -1; dr <= 7; dr++) {
    for (let dc = -1; dc <= 7; dc++) {
      const r = row + dr;
      const c = col + dc;
      if (r < 0 || r >= size || c < 0 || c >= size) continue;
      const inOuter = dr >= 0 && dr <= 6 && dc >= 0 && dc <= 6;
      const onBorder = dr === 0 || dr === 6 || dc === 0 || dc === 6;
      const inCenter = dr >= 2 && dr <= 4 && dc >= 2 && dc <= 4;
      mat[r][c] = inOuter && (onBorder || inCenter) ? 1 : 0;
    }
  }
}

function placeAlignment(mat, cr, cc) {
  for (let dr = -2; dr <= 2; dr++) {
    for (let dc = -2; dc <= 2; dc++) {
      const dist = Math.max(Math.abs(dr), Math.abs(dc));
      mat[cr + dr][cc + dc] = dist === 1 ? 0 : 1;
    }
  }
}

function placeFunctionPatterns(mat, ver) {
  const size = ver.size;
  // Finder patterns + separators
  placeFinder(mat, 0, 0);
  placeFinder(mat, 0, size - 7);
  placeFinder(mat, size - 7, 0);

  // Alignment patterns (skip corners overlapping finder patterns)
  for (const r of ver.align) {
    for (const c of ver.align) {
      if (mat[r][c] !== -1) continue;
      placeAlignment(mat, r, c);
    }
  }

  // Timing patterns
  for (let i = 8; i < size - 8; i++) {
    const bit = i % 2 === 0 ? 1 : 0;
    if (mat[6][i] === -1) mat[6][i] = bit;
    if (mat[i][6] === -1) mat[i][6] = bit;
  }

  // Dark module
  mat[4 * ver.version + 9][8] = 1;
}

function computeFormatBits(ecLevelBits, maskId) {
  // EC Level M = 0b00
  const data = ((ecLevelBits << 3) | maskId) & 0x1f;
  let rem = data << 10;
  const gen = 0x537; // x^10 + x^8 + x^5 + x^4 + x^2 + x + 1
  for (let i = 14; i >= 10; i--) {
    if ((rem >>> i) & 1) rem ^= gen << (i - 10);
  }
  return ((data << 10) | rem) ^ 0x5412;
}

function placeFormatBits(mat, maskId) {
  const size = mat.length;
  const bits = computeFormatBits(0b00, maskId); // EC Level M
  // Copy 1: top-left around finder
  for (let i = 0; i <= 5; i++) mat[8][i] = (bits >>> (14 - i)) & 1;
  mat[8][7] = (bits >>> 8) & 1;
  mat[8][8] = (bits >>> 7) & 1;
  mat[7][8] = (bits >>> 6) & 1;
  for (let i = 0; i <= 5; i++) mat[5 - i][8] = (bits >>> (5 - i)) & 1;

  // Copy 2: bottom-left & top-right
  for (let i = 0; i <= 6; i++) mat[size - 1 - i][8] = (bits >>> (14 - i)) & 1;
  for (let i = 0; i <= 7; i++) mat[8][size - 8 + i] = (bits >>> (7 - i)) & 1;
}

function maskBit(maskId, r, c) {
  switch (maskId) {
    case 0: return (r + c) % 2 === 0;
    case 1: return r % 2 === 0;
    case 2: return c % 3 === 0;
    case 3: return (r + c) % 3 === 0;
    case 4: return (Math.floor(r / 2) + Math.floor(c / 3)) % 2 === 0;
    case 5: return ((r * c) % 2) + ((r * c) % 3) === 0;
    case 6: return (((r * c) % 2) + ((r * c) % 3)) % 2 === 0;
    case 7: return (((r + c) % 2) + ((r * c) % 3)) % 2 === 0;
    default: return false;
  }
}

function buildMaskedMatrix(ver, codewords, maskId) {
  const size = ver.size;
  const mat = createMatrix(size);
  placeFunctionPatterns(mat, ver);
  // Reserve format info cells with placeholder 0 so data skips them
  placeFormatBits(mat, maskId);

  const bits = [];
  for (const cw of codewords) {
    for (let i = 7; i >= 0; i--) bits.push((cw >>> i) & 1);
  }

  let bitIdx = 0;
  let upward = true;
  for (let rightCol = size - 1; rightCol >= 1; rightCol -= 2) {
    if (rightCol === 6) rightCol -= 1; // Skip vertical timing column
    for (let step = 0; step < size; step++) {
      const r = upward ? size - 1 - step : step;
      for (let dx = 0; dx < 2; dx++) {
        const c = rightCol - dx;
        if (mat[r][c] !== -1) continue;
        const raw = bitIdx < bits.length ? bits[bitIdx++] : 0;
        mat[r][c] = maskBit(maskId, r, c) ? raw ^ 1 : raw;
      }
    }
    upward = !upward;
  }

  // Re-write final format info (guaranteed unmasked)
  placeFormatBits(mat, maskId);
  return mat;
}

function penaltyScore(mat) {
  const size = mat.length;
  let score = 0;

  // Rule 1: 5+ consecutive same-color modules in rows/cols
  for (let r = 0; r < size; r++) {
    let runColor = mat[r][0];
    let runLen = 1;
    for (let c = 1; c < size; c++) {
      if (mat[r][c] === runColor) {
        runLen++;
      } else {
        if (runLen >= 5) score += 3 + (runLen - 5);
        runColor = mat[r][c];
        runLen = 1;
      }
    }
    if (runLen >= 5) score += 3 + (runLen - 5);
  }
  for (let c = 0; c < size; c++) {
    let runColor = mat[0][c];
    let runLen = 1;
    for (let r = 1; r < size; r++) {
      if (mat[r][c] === runColor) {
        runLen++;
      } else {
        if (runLen >= 5) score += 3 + (runLen - 5);
        runColor = mat[r][c];
        runLen = 1;
      }
    }
    if (runLen >= 5) score += 3 + (runLen - 5);
  }

  // Rule 2: 2x2 blocks of same color
  for (let r = 0; r < size - 1; r++) {
    for (let c = 0; c < size - 1; c++) {
      const v = mat[r][c];
      if (v === mat[r][c + 1] && v === mat[r + 1][c] && v === mat[r + 1][c + 1]) {
        score += 3;
      }
    }
  }

  // Rule 3: finder-like 1:1:3:1:1 patterns
  const p1 = [1, 0, 1, 1, 1, 0, 1, 0, 0, 0, 0];
  const p2 = [0, 0, 0, 0, 1, 0, 1, 1, 1, 0, 1];
  for (let r = 0; r < size; r++) {
    for (let c = 0; c <= size - 11; c++) {
      let m1 = true, m2 = true, m3 = true, m4 = true;
      for (let k = 0; k < 11; k++) {
        if (mat[r][c + k] !== p1[k]) m1 = false;
        if (mat[r][c + k] !== p2[k]) m2 = false;
        if (mat[c + k][r] !== p1[k]) m3 = false;
        if (mat[c + k][r] !== p2[k]) m4 = false;
      }
      if (m1 || m2) score += 40;
      if (m3 || m4) score += 40;
    }
  }

  // Rule 4: dark module balance
  let dark = 0;
  for (let r = 0; r < size; r++) {
    for (let c = 0; c < size; c++) dark += mat[r][c];
  }
  const pct = (dark * 100) / (size * size);
  const k = Math.floor(Math.abs(pct - 50) / 5);
  score += k * 10;
  return score;
}

/**
 * Encodes text into a QR Code matrix (EC Level M).
 * Returns { version, size, modules, text } or null if empty / exceeds 106 bytes.
 */
export function encodeQrCode(rawText) {
  const text = String(rawText ?? "").trim();
  if (!text) return null;
  const bytes = new TextEncoder().encode(text);
  const ver = selectVersion(bytes.length);
  if (!ver) return null;

  const dataCW = buildDataCodewords(bytes, ver);
  const interleaved = interleaveCodewords(dataCW, ver);

  let bestMat = null;
  let bestScore = Infinity;
  for (let maskId = 0; maskId < 8; maskId++) {
    const mat = buildMaskedMatrix(ver, interleaved, maskId);
    const sc = penaltyScore(mat);
    if (sc < bestScore) {
      bestScore = sc;
      bestMat = mat;
    }
  }

  return { version: ver.version, size: ver.size, modules: bestMat, text };
}

/**
 * Renders a crisp inline SVG QR Code with a standard 4-module white quiet zone.
 */
export function buildQrSvg(rawText, { moduleSize = 4, quietZone = 4, displaySize = 128 } = {}) {
  const qr = encodeQrCode(rawText);
  if (!qr) {
    return `<div class="helper-text" style="text-align:center;padding:16px;">Kode barang tidak valid untuk QR Code.</div>`;
  }
  const totalModules = qr.size + quietZone * 2;
  const vb = totalModules * moduleSize;
  const parts = [];
  for (let r = 0; r < qr.size; r++) {
    let c = 0;
    while (c < qr.size) {
      if (qr.modules[r][c] === 1) {
        const start = c;
        while (c < qr.size && qr.modules[r][c] === 1) c++;
        const x = (start + quietZone) * moduleSize;
        const y = (r + quietZone) * moduleSize;
        const w = (c - start) * moduleSize;
        parts.push(`<rect x="${x}" y="${y}" width="${w}" height="${moduleSize}" fill="#000000"/>`);
      } else {
        c++;
      }
    }
  }
  return `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${vb} ${vb}" width="${displaySize}" height="${displaySize}" role="img" aria-label="QR Code ${esc(qr.text)}" style="max-width:100%;height:auto;display:block;margin:0 auto;background:#ffffff;shape-rendering:crispEdges;"><rect width="${vb}" height="${vb}" fill="#ffffff"/>${parts.join("")}</svg>`;
}
