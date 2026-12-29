import assert from "node:assert/strict";
import { test } from "node:test";
import {
  clampQty,
  debounce,
  formatQty,
  formatSignedQty,
  isDpilMfg,
  masterItemKey,
  matchesWildcardQuery,
  normalizeCustomerForItem,
  parseInputQty,
  parseSpreadsheetQty,
  runWithConcurrency,
  sanitizeSpreadsheetCell,
  summarizeByCustomer,
  summarizeByItem
} from "../js/utils.js";

test("parseInputQty & parseSpreadsheetQty handle decimals and separators", () => {
  assert.equal(parseInputQty("12,5"), 12.5);
  assert.equal(parseInputQty("12.25"), 12.25);
  assert.equal(parseInputQty("-5"), null);
  assert.equal(parseInputQty(""), null);
  assert.equal(parseSpreadsheetQty("1.234,56"), 1234.56);
  assert.equal(parseSpreadsheetQty("1,234.56"), 1234.56);
  assert.equal(clampQty(999_999_999_999), 1_000_000_000);
  assert.equal(formatQty(10.5), "10.5");
  assert.equal(formatSignedQty(2.5), "+2.5");
  assert.equal(formatSignedQty(0), "0");
});

test("sanitizeSpreadsheetCell prevents formula injection", () => {
  assert.equal(sanitizeSpreadsheetCell("=SUM(A1:A2)"), "'=SUM(A1:A2)");
  assert.equal(sanitizeSpreadsheetCell("+123"), "'+123");
  assert.equal(sanitizeSpreadsheetCell(-5), -5);
  assert.equal(sanitizeSpreadsheetCell("Aman"), "Aman");
});

test("DPIL + MFG customer normalization is strictly gated", () => {
  assert.equal(isDpilMfg("DPIL", "MFG"), true);
  assert.equal(isDpilMfg(" dpil ", " mfg "), true);
  assert.equal(isDpilMfg("DPIL", "EP"), false);
  assert.equal(isDpilMfg("GDB", "MFG"), false);
  assert.equal(normalizeCustomerForItem("DPIL", "MFG", "  PT Contoh  "), "PT Contoh");
  assert.equal(normalizeCustomerForItem("GDB", "MFG", "PT Contoh"), "");
});

test("matchesWildcardQuery supports plain and wildcard queries", () => {
  assert.equal(matchesWildcardQuery("dp*001", "DP-AP-001", "Seal"), true);
  assert.equal(matchesWildcardQuery("contoh", "DP-AP-001", "Seal", "PT Contoh"), true);
  assert.equal(matchesWildcardQuery("xyz*999", "DP-AP-001", "Seal"), false);
});

test("summarizeByItem & summarizeByCustomer aggregate accurately", () => {
  const entries = [
    {
      id: "e1",
      masterItemId: "m1",
      itemCode: "DP-1",
      description: "Part 1",
      um: "PCS",
      gudang: "DPIL",
      location: "MFG",
      customer: "PT Alpha",
      systemQty: 10,
      actualQty: 6,
      variance: -4,
      updatedAt: { toMillis: () => 100 }
    },
    {
      id: "e2",
      masterItemId: "m1",
      itemCode: "DP-1",
      description: "Part 1",
      um: "PCS",
      gudang: "DPIL",
      location: "MFG",
      customer: "PT Alpha",
      systemQty: 10,
      actualQty: 4,
      variance: -6,
      updatedAt: { toMillis: () => 200 }
    },
    {
      id: "e3",
      masterItemId: "m2",
      itemCode: "DP-2",
      description: "Part 2",
      um: "PCS",
      gudang: "GDB",
      location: "MFG",
      customer: "ShouldBeStripped",
      systemQty: 5,
      actualQty: 7,
      variance: 2,
      updatedAt: { toMillis: () => 300 }
    }
  ];

  const items = summarizeByItem(entries);
  assert.equal(items.length, 2);
  assert.equal(items[0].totalActualQty, 10);
  assert.equal(items[0].netVariance, 0);
  assert.equal(items[0].customer, "PT Alpha");
  assert.equal(items[1].customer, "");

  const byCust = summarizeByCustomer(items);
  assert.equal(byCust.length, 1);
  assert.equal(byCust[0].customer, "PT Alpha");
  assert.equal(byCust[0].itemCount, 1);
  assert.equal(byCust[0].lineCount, 2);
  assert.equal(byCust[0].totalSystemQty, 10);
  assert.equal(byCust[0].totalActualQty, 10);
  assert.equal(byCust[0].netVariance, 0);
  assert.equal(masterItemKey(" A ", "DPIL", "MFG"), "a||dpil||mfg");
});

test("runWithConcurrency preserves order and limits parallelism", async () => {
  let active = 0;
  let maxActive = 0;
  const out = await runWithConcurrency([1, 2, 3, 4, 5, 6], 2, async (n) => {
    active += 1;
    maxActive = Math.max(maxActive, active);
    await new Promise((r) => setTimeout(r, 10));
    active -= 1;
    return n * 10;
  });
  assert.deepEqual(out, [10, 20, 30, 40, 50, 60]);
  assert.ok(maxActive <= 2);
});

test("debounce coalesces rapid calls", async () => {
  let count = 0;
  let last = null;
  const fn = debounce((val) => {
    count += 1;
    last = val;
  }, 20);
  fn("a");
  fn("b");
  fn("c");
  await new Promise((r) => setTimeout(r, 55));
  assert.equal(count, 1);
  assert.equal(last, "c");
});
