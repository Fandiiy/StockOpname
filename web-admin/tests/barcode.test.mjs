import assert from "node:assert/strict";
import test from "node:test";
import { buildQrSvg, encodeQrCode, rsComputeEC } from "../js/qrcode.js?v=2.2.2";
import {
  AUTO_QR_MIN_LENGTH,
  QUIET_ZONE_MODULES,
  buildBarcodeSvg,
  encodeCode128B,
  openPrintLabelsWindow,
  resolveLabelFormat,
  sanitizeItemCode
} from "../js/barcode.js?v=2.2.2";
import { openBeritaAcaraPrintWindow } from "../js/report-print.js?v=2.2.2";

// Independent GF(256) (poly 0x11D) helper for Reed-Solomon syndrome verification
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
  for (let i = 255; i < 512; i++) GF_EXP[i] = GF_EXP[i - 255];
})();

function evalPoly(coeffs, x) {
  let acc = 0;
  for (const c of coeffs) {
    acc = (acc === 0 ? 0 : GF_EXP[GF_LOG[acc] + GF_LOG[x]]) ^ c;
  }
  return acc;
}

function assertFinderAt(mat, top, left) {
  for (let dr = 0; dr < 7; dr++) {
    for (let dc = 0; dc < 7; dc++) {
      const onBorder = dr === 0 || dr === 6 || dc === 0 || dc === 6;
      const inCenter = dr >= 2 && dr <= 4 && dc >= 2 && dc <= 4;
      const expected = onBorder || inCenter ? 1 : 0;
      assert.equal(mat[top + dr][left + dc], expected, `Finder mismatch at (${top + dr}, ${left + dc})`);
    }
  }
}

test("Reed-Solomon EC produces zero syndromes for all roots", () => {
  const sampleBlocks = [
    { data: Uint8Array.from([0x40, 0x74, 0x95, 0x44, 0xd2, 0xd3, 0x03, 0x03, 0x10, 0xec, 0x11, 0xec, 0x11, 0xec, 0x11, 0xec]), ecLen: 10 },
    { data: Uint8Array.from({ length: 28 }, (_, i) => (i * 17 + 3) & 0xff), ecLen: 16 },
    { data: Uint8Array.from({ length: 44 }, (_, i) => (i * 31 + 7) & 0xff), ecLen: 26 },
    { data: Uint8Array.from({ length: 32 }, (_, i) => (i * 13 + 5) & 0xff), ecLen: 18 },
    { data: Uint8Array.from({ length: 43 }, (_, i) => (i * 29 + 11) & 0xff), ecLen: 24 },
    { data: Uint8Array.from({ length: 27 }, (_, i) => (i * 41 + 19) & 0xff), ecLen: 16 }
  ];

  for (const { data, ecLen } of sampleBlocks) {
    const ec = rsComputeEC(data, ecLen);
    assert.equal(ec.length, ecLen);
    const codeword = new Uint8Array(data.length + ec.length);
    codeword.set(data, 0);
    codeword.set(ec, data.length);
    for (let rootIdx = 0; rootIdx < ecLen; rootIdx++) {
      assert.equal(
        evalPoly(codeword, GF_EXP[rootIdx]),
        0,
        `Non-zero syndrome for ecLen=${ecLen}, rootIdx=${rootIdx}`
      );
    }
  }
});

test("encodeQrCode handles versions V1–V6, boundaries, and structural patterns", () => {
  assert.equal(encodeQrCode(""), null);
  assert.equal(encodeQrCode("   "), null);
  assert.equal(encodeQrCode("X".repeat(107)), null);

  const v1 = encodeQrCode("ITM-001");
  assert.ok(v1);
  assert.equal(v1.version, 1);
  assert.equal(v1.size, 21);
  assertFinderAt(v1.modules, 0, 0);
  assertFinderAt(v1.modules, 0, 14);
  assertFinderAt(v1.modules, 14, 0);
  assert.equal(v1.modules[4 * v1.version + 9][8], 1);

  const v2 = encodeQrCode("DP-AP-FG-2101TV+RBY-BL-005");
  assert.ok(v2);
  assert.equal(v2.version, 2);
  assert.equal(v2.size, 25);
  assertFinderAt(v2.modules, 0, 0);
  assertFinderAt(v2.modules, 0, 18);
  assertFinderAt(v2.modules, 18, 0);
  assert.equal(v2.modules[4 * v2.version + 9][8], 1);
  // Alignment pattern at (18, 18)
  assert.equal(v2.modules[18][18], 1);
  assert.equal(v2.modules[17][18], 0);
  assert.equal(v2.modules[16][16], 1);

  const v5 = encodeQrCode("A".repeat(64));
  assert.ok(v5);
  assert.equal(v5.version, 5);
  assert.equal(v5.size, 37);
  assertFinderAt(v5.modules, 0, 0);
  assertFinderAt(v5.modules, 0, 30);
  assertFinderAt(v5.modules, 30, 0);
  assert.equal(v5.modules[4 * v5.version + 9][8], 1);

  const v6 = encodeQrCode("Z".repeat(106));
  assert.ok(v6);
  assert.equal(v6.version, 6);
  assert.equal(v6.size, 41);

  // Timing patterns and format-info copy consistency for V1, V2, V5
  for (const qr of [v1, v2, v5, v6]) {
    for (let i = 8; i < qr.size - 8; i++) {
      const bit = i % 2 === 0 ? 1 : 0;
      assert.equal(qr.modules[6][i], bit);
      assert.equal(qr.modules[i][6], bit);
    }
    // Extract both copies of the 15-bit format info and verify equality + EC Level M (0b00)
    const copy1 = [];
    for (let i = 0; i <= 5; i++) copy1.push(qr.modules[8][i]);
    copy1.push(qr.modules[8][7], qr.modules[8][8], qr.modules[7][8]);
    for (let i = 5; i >= 0; i--) copy1.push(qr.modules[i][8]);

    const copy2 = [];
    for (let i = 0; i <= 6; i++) copy2.push(qr.modules[qr.size - 1 - i][8]);
    for (let i = 0; i <= 7; i++) copy2.push(qr.modules[8][qr.size - 8 + i]);

    assert.deepEqual(copy1, copy2);
    const fmtInt = copy1.reduce((acc, b) => (acc << 1) | b, 0) ^ 0x5412;
    const ecLevelBits = (fmtInt >>> 13) & 0b11;
    assert.equal(ecLevelBits, 0b00, "Format info must indicate EC Level M");
  }
});

test("buildQrSvg renders crisp SVG with 4-module quiet zone and escapes attributes", () => {
  const qr = encodeQrCode("ITM<001>&\"");
  assert.ok(qr);
  const svg = buildQrSvg("ITM<001>&\"", { moduleSize: 4, quietZone: 4, displaySize: 132 });
  const expectedVb = (qr.size + 8) * 4;
  assert.match(svg, /^<svg /);
  assert.ok(svg.includes(`viewBox="0 0 ${expectedVb} ${expectedVb}"`));
  assert.ok(svg.includes('shape-rendering:crispEdges'));
  assert.ok(svg.includes("&lt;001&gt;&amp;&quot;"));

  const fallback = buildQrSvg("");
  assert.ok(!fallback.startsWith("<svg"));
});

test("encodeCode128B enforces 12-module quiet zone and sanitizeItemCode filters non-ASCII", () => {
  assert.equal(QUIET_ZONE_MODULES, 12);
  assert.equal(sanitizeItemCode("  AB\nCDé™01  "), "ABCD01");
  assert.equal(sanitizeItemCode("X".repeat(90)).length, 64);

  const enc = encodeCode128B("ITM-001");
  assert.ok(enc);
  assert.equal(enc.rects[0].x, 12);
  const lastRect = enc.rects[enc.rects.length - 1];
  assert.equal(enc.totalWidth, lastRect.x + lastRect.w + 12);

  const svg = buildBarcodeSvg("ITM-001", { barHeight: 84, moduleWidth: 1.3 });
  assert.match(svg, /^<svg /);
  // moduleWidth should be rounded up to at least integer 2
  assert.ok(svg.includes(`viewBox="0 0 ${enc.totalWidth * 2} 84"`));
  assert.ok(svg.includes('shape-rendering:crispEdges'));
});

test("resolveLabelFormat selects QR for long codes in auto mode and respects explicit format", () => {
  assert.equal(AUTO_QR_MIN_LENGTH, 15);
  assert.equal(resolveLabelFormat("ITM-001", "auto"), "code128");
  assert.equal(resolveLabelFormat("A".repeat(14), "auto"), "code128");
  assert.equal(resolveLabelFormat("A".repeat(15), "auto"), "qr");
  assert.equal(resolveLabelFormat("DP-AP-FG-2101TV+RBY-BL-005", "auto"), "qr");
  assert.equal(resolveLabelFormat("ITM-001", "qr"), "qr");
  assert.equal(resolveLabelFormat("DP-AP-FG-2101TV+RBY-BL-005", "code128"), "code128");
});

function createFakePopup() {
  const listeners = new Map();
  let writtenHtml = "";
  let opened = false;
  let closedDoc = false;
  let printed = 0;
  let closedWin = 0;
  let focused = 0;

  const win = {
    document: {
      open() { opened = true; },
      write(html) { writtenHtml += html; },
      close() { closedDoc = true; },
      getElementById(id) {
        if (!writtenHtml.includes(`id="${id}"`)) return null;
        return {
          addEventListener(type, fn) {
            listeners.set(`${id}:${type}`, fn);
          }
        };
      }
    },
    print() { printed += 1; },
    close() { closedWin += 1; },
    focus() { focused += 1; }
  };

  return {
    win,
    listeners,
    getHtml: () => writtenHtml,
    stats: () => ({ opened, closedDoc, printed, closedWin, focused })
  };
}

test("print popups avoid inline handlers and wire Tutup/Cetak buttons via addEventListener", () => {
  const prevWindow = globalThis.window;
  try {
    // 1. Berita Acara print window
    const popup1 = createFakePopup();
    globalThis.window = { open: () => popup1.win };
    openBeritaAcaraPrintWindow(
      {
        title: "Des 26",
        status: "SELESAI",
        sessionDate: "2026-12-29",
        warehouse: "DPIL",
        picCounter: "Fandi",
        picChecker: "Andi",
        createdByEmail: "picdpil01@gmail.com"
      },
      [
        {
          itemCode: "ITM-001",
          description: "Sample",
          um: "PCS",
          gudang: "DPIL",
          location: "PFG",
          systemQty: 0,
          actualQty: 3
        }
      ],
      "Gudang Utama"
    );

    const html1 = popup1.getHtml();
    assert.ok(!/\bonclick\s*=/i.test(html1), "Berita Acara HTML must not contain inline onclick");
    assert.ok(popup1.stats().opened && popup1.stats().closedDoc);
    assert.equal(popup1.stats().focused, 1);
    assert.ok(popup1.listeners.has("btn-close-report:click"));
    assert.ok(popup1.listeners.has("btn-print-report:click"));

    popup1.listeners.get("btn-print-report:click")();
    assert.equal(popup1.stats().printed, 1);
    assert.equal(popup1.stats().focused, 2);

    popup1.listeners.get("btn-close-report:click")();
    assert.equal(popup1.stats().closedWin, 1);

    // 2. Barcode labels print window
    const popup2 = createFakePopup();
    globalThis.window = { open: () => popup2.win };
    openPrintLabelsWindow([
      { itemCode: "ITM-001", description: "Sample", um: "PCS", gudang: "DPIL", location: "PFG" }
    ]);

    const html2 = popup2.getHtml();
    assert.ok(!/\bonclick\s*=/i.test(html2), "Label print HTML must not contain inline onclick");
    assert.ok(popup2.stats().opened && popup2.stats().closedDoc);
    assert.equal(popup2.stats().focused, 1);
    assert.ok(popup2.listeners.has("btn-print-labels:click"));

    popup2.listeners.get("btn-print-labels:click")();
    assert.equal(popup2.stats().printed, 1);
    assert.equal(popup2.stats().focused, 2);
  } finally {
    globalThis.window = prevWindow;
  }
});
