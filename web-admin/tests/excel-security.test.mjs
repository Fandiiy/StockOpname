import assert from "node:assert/strict";
import { test } from "node:test";
import { MAX_IMPORT_FILE_BYTES, validateImportFileMeta } from "../js/excel.js";

test("validateImportFileMeta accepts supported spreadsheets within limit", () => {
  assert.doesNotThrow(() => validateImportFileMeta({ name: "master.xlsx", size: 2048 }));
  assert.doesNotThrow(() => validateImportFileMeta({ name: "master.CSV", size: 1024 }));
  assert.doesNotThrow(() => validateImportFileMeta({ name: "master.tsv", size: 512 }));
});

test("validateImportFileMeta rejects unsupported extension, empty, and oversized files", () => {
  assert.throws(() => validateImportFileMeta({ name: "script.exe", size: 100 }), /Format file tidak didukung/);
  assert.throws(() => validateImportFileMeta({ name: "empty.xlsx", size: 0 }), /kosong/);
  assert.throws(
    () => validateImportFileMeta({ name: "huge.xlsx", size: MAX_IMPORT_FILE_BYTES + 1 }),
    /melebihi batas maksimal 10 MB/
  );
});
