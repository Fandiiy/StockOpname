import assert from "node:assert/strict";
import { test } from "node:test";
import {
  MAX_BACKUP_FILE_BYTES,
  computePeriodComparison,
  parseAndValidateBackupJson,
  summarizeProgressByLocation
} from "../js/utils.js";

test("parseAndValidateBackupJson parses valid backup, recomputes variance, and gates DPIL+MFG customer", () => {
  const sample = JSON.stringify({
    appName: "StokOpname",
    workspaceTitle: "Gudang Utama",
    exportedAt: "2026-12-30T10:00:00Z",
    masterItems: [
      { itemCode: "A-01", description: "Item MFG", um: "PCS", gudang: "DPIL", location: "MFG", customer: "PT Maju", qty: 10 },
      { itemCode: "B-01", description: "Item RM", um: "PCS", gudang: "DPIL", location: "RM", customer: "ShouldStrip", qty: 5 }
    ],
    sessions: [
      {
        title: "Opname Q4",
        sessionDate: "2026-12-20",
        status: "SELESAI",
        createdByEmail: "admin@example.com",
        entries: [
          {
            masterItemId: "m1",
            itemCode: "A-01",
            description: "Item MFG",
            um: "PCS",
            gudang: "DPIL",
            location: "MFG",
            customer: "PT Maju",
            systemQty: 10,
            actualQty: 8,
            variance: 999
          },
          {
            masterItemId: "u1",
            itemCode: "X-99",
            description: "Temuan",
            um: "PCS",
            gudang: "DPIL",
            location: "PFG",
            customer: "ShouldStrip",
            systemQty: 50,
            actualQty: 3,
            unlisted: true
          }
        ]
      }
    ]
  });

  const parsed = parseAndValidateBackupJson(sample);
  assert.equal(parsed.workspaceTitle, "Gudang Utama");
  assert.equal(parsed.masterItems.length, 2);
  assert.equal(parsed.masterItems[0].customer, "PT Maju");
  assert.equal(parsed.masterItems[1].customer, "");
  assert.equal(parsed.sessions.length, 1);
  assert.equal(parsed.sessions[0].status, "SELESAI");
  assert.equal(parsed.totalEntryCount, 2);
  assert.equal(parsed.sessions[0].entries[0].variance, -2);
  assert.equal(parsed.sessions[0].entries[1].systemQty, 0);
  assert.equal(parsed.sessions[0].entries[1].variance, 3);
  assert.equal(parsed.sessions[0].entries[1].customer, "");
});

test("parseAndValidateBackupJson rejects empty, oversized, and unrecognized JSON", () => {
  assert.throws(() => parseAndValidateBackupJson("", 0), /kosong/);
  assert.throws(
    () => parseAndValidateBackupJson("{}", MAX_BACKUP_FILE_BYTES + 1),
    /melebihi batas maksimal 10 MB/
  );
  assert.throws(() => parseAndValidateBackupJson("not json"), /bukan format JSON/);
  assert.throws(() => parseAndValidateBackupJson('{"foo":"bar"}'), /tidak dikenali/);
  assert.throws(
    () => parseAndValidateBackupJson('{"masterItems":[],"sessions":[]}'),
    /tidak berisi/
  );
});

test("summarizeProgressByLocation aggregates coverage and excludes unlisted items", () => {
  const masterItems = [
    { id: "m1", itemCode: "A1", gudang: "DPIL", location: "MFG" },
    { id: "m2", itemCode: "A2", gudang: "DPIL", location: "MFG" },
    { id: "m3", itemCode: "B1", gudang: "DPIL", location: "RM" }
  ];
  const entries = [
    { id: "e1", masterItemId: "m1", itemCode: "A1", gudang: "DPIL", location: "MFG", systemQty: 10, actualQty: 10, unlisted: false },
    { id: "e2", masterItemId: "m2", itemCode: "A2", gudang: "DPIL", location: "MFG", systemQty: 10, actualQty: 7, unlisted: false },
    { id: "e3", masterItemId: "u1", itemCode: "U1", gudang: "DPIL", location: "RM", systemQty: 0, actualQty: 2, unlisted: true }
  ];
  const rows = summarizeProgressByLocation(masterItems, entries);
  assert.equal(rows.length, 2);
  assert.equal(rows[0].location, "MFG");
  assert.equal(rows[0].totalMaster, 2);
  assert.equal(rows[0].countedMaster, 2);
  assert.equal(rows[0].matchedItems, 1);
  assert.equal(rows[0].varianceItems, 1);
  assert.equal(rows[0].percent, 100);
  assert.equal(rows[1].location, "RM");
  assert.equal(rows[1].countedMaster, 0);
  assert.equal(rows[1].remainingMaster, 1);
  assert.equal(rows[1].percent, 0);
});

test("computePeriodComparison computes chronological deltas and returns newest first", () => {
  const sessions = [
    { id: "s2", sessionDate: "2026-11-01", title: "Nov", totalItems: 10, matchedItems: 9, varianceItems: 1 },
    { id: "s1", sessionDate: "2026-10-01", title: "Okt", totalItems: 10, matchedItems: 8, varianceItems: 2 },
    { id: "s3", sessionDate: "2026-12-01", title: "Des", totalItems: 10, matchedItems: 7, varianceItems: 3 }
  ];
  const rows = computePeriodComparison(sessions);
  assert.equal(rows.length, 3);
  assert.equal(rows[0].sessionId, "s3");
  assert.equal(rows[0].accuracyPercent, 70);
  assert.equal(rows[0].accuracyDeltaPercent, -20);
  assert.equal(rows[1].sessionId, "s2");
  assert.equal(rows[1].accuracyPercent, 90);
  assert.equal(rows[1].accuracyDeltaPercent, 10);
  assert.equal(rows[2].sessionId, "s1");
  assert.equal(rows[2].accuracyPercent, 80);
  assert.equal(rows[2].accuracyDeltaPercent, null);
});
