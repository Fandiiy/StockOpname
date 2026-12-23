const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_warehouse_1";
const BOB_UID = "bob_warehouse_2";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

// --- 1. Unauthenticated Denial ---
test("Unauthenticated user cannot read or write any collection", async () => {
  const db = testEnv.unauthenticatedContext().firestore();
  const past = new Date(Date.now() - 2000);

  await assertFails(db.collection(`users/${ALICE_UID}/master_items`).get());
  await assertFails(db.collection(`users/${ALICE_UID}/opname_sessions`).get());
  await assertFails(db.collection(`users/${ALICE_UID}/opname_sessions/sess_1/entries`).get());
  await assertFails(
    db.doc(`users/${ALICE_UID}/master_items/item_1`).set({
      sku: "BRG-001",
      name: "Karton Box",
      unit: "Pcs",
      systemStock: 10,
      createdAt: past,
      updatedAt: past,
    })
  );
});

// --- 2. Master Items CRUD & Validation ---
test("Owner can create, list, update, and delete master_items; invalid payloads fail", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const past = new Date(Date.now() - 10000);
  const later = new Date(Date.now() - 2000);

  // Valid create payload (matches Kotlin StockRepository.saveMasterItem)
  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/master_items/item_1`).set({
      sku: "SKU-001",
      barcode: "8991234567890",
      name: "Kopi Arabika 250g",
      category: "Minuman",
      unit: "Pcs",
      location: "Rak A-01",
      systemStock: 50,
      createdAt: past,
      updatedAt: past,
    })
  );

  // Empty list & populated list succeed
  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/master_items`).get());

  // Valid partial update (preserves createdAt)
  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/master_items/item_1`).update({
      name: "Kopi Arabika 500g",
      systemStock: 45,
      updatedAt: later,
    })
  );

  // Reject ghost field / @DocumentId 'id' inside payload
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/master_items/item_bad_id`).set({
      id: "item_bad_id",
      sku: "SKU-002",
      name: "Bad",
      unit: "Pcs",
      systemStock: 1,
      createdAt: past,
      updatedAt: past,
    })
  );

  // Reject negative stock
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/master_items/item_neg`).set({
      sku: "SKU-003",
      name: "Negatif",
      unit: "Pcs",
      systemStock: -5,
      createdAt: past,
      updatedAt: past,
    })
  );

  // Reject future timestamp
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/master_items/item_future`).set({
      sku: "SKU-004",
      name: "Future",
      unit: "Pcs",
      systemStock: 5,
      createdAt: new Date(Date.now() + 60000),
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // Reject mutating createdAt on update
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/master_items/item_1`).update({
      createdAt: later,
      updatedAt: later,
    })
  );

  await assertSucceeds(aliceDb.doc(`users/${ALICE_UID}/master_items/item_1`).delete());
});

// --- 3. Opname Sessions Lifecycle & Action-Based Updates ---
test("Owner can manage opname_sessions with valid summary counts and status transitions", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const past = new Date(Date.now() - 10000);
  const later = new Date(Date.now() - 2000);

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/opname_sessions/sess_1`).set({
      sessionDate: "2026-12-22",
      title: "Opname Gudang Utama",
      warehouse: "Gudang A",
      picCounter: "Budi Santoso",
      picChecker: "Siti Aminah",
      notes: "Shift pagi",
      status: "DRAFT",
      totalItems: 0,
      matchedItems: 0,
      varianceItems: 0,
      createdAt: past,
      updatedAt: past,
    })
  );

  // Update metadata and counts while DRAFT
  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/opname_sessions/sess_1`).update({
      totalItems: 2,
      matchedItems: 1,
      varianceItems: 1,
      updatedAt: later,
    })
  );

  // Reject mismatched summary sum
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/opname_sessions/sess_1`).update({
      totalItems: 5,
      matchedItems: 1,
      varianceItems: 1,
      updatedAt: later,
    })
  );

  // Finalize DRAFT -> SELESAI
  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/opname_sessions/sess_1`).update({
      status: "SELESAI",
      updatedAt: later,
    })
  );

  // Reject metadata edit while SELESAI
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/opname_sessions/sess_1`).update({
      picCounter: "Orang Lain",
      updatedAt: later,
    })
  );

  // Reject invalid status value
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/opname_sessions/sess_1`).update({
      status: "APPROVED",
      updatedAt: later,
    })
  );

  // Reopen SELESAI -> DRAFT succeeds
  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/opname_sessions/sess_1`).update({
      status: "DRAFT",
      updatedAt: later,
    })
  );
});

// --- 4. Opname Entries Variance Integrity ---
test("Owner can create and update opname entries only when variance equals actual - system", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const past = new Date(Date.now() - 10000);
  const later = new Date(Date.now() - 2000);

  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/opname_sessions/sess_1/entries/item_1`).set({
      masterItemId: "item_1",
      sku: "SKU-001",
      barcode: "8991234567890",
      itemName: "Kopi Arabika 250g",
      category: "Minuman",
      unit: "Pcs",
      location: "Rak A-01",
      systemStock: 50,
      actualStock: 48,
      variance: -2,
      note: "2 bungkus rusak",
      countedAt: past,
      updatedAt: past,
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/opname_sessions/sess_1/entries`).get()
  );

  // Update actual stock and matching variance
  await assertSucceeds(
    aliceDb.doc(`users/${ALICE_UID}/opname_sessions/sess_1/entries/item_1`).update({
      actualStock: 50,
      variance: 0,
      note: "",
      updatedAt: later,
    })
  );

  // Reject spoofed variance
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/opname_sessions/sess_1/entries/item_1`).update({
      actualStock: 60,
      variance: 0,
      updatedAt: later,
    })
  );

  // Reject mutating immutable masterItemId
  await assertFails(
    aliceDb.doc(`users/${ALICE_UID}/opname_sessions/sess_1/entries/item_1`).update({
      masterItemId: "item_other",
      updatedAt: later,
    })
  );
});

// --- 5. Cross-User Isolation ---
test("Bob cannot read, list, update, or delete Alice's warehouse data", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const adminDb = ctx.firestore();
    const past = new Date(Date.now() - 10000);
    await adminDb.doc(`users/${ALICE_UID}/master_items/item_1`).set({
      sku: "SKU-001",
      name: "Rahasia Alice",
      unit: "Pcs",
      systemStock: 20,
      createdAt: past,
      updatedAt: past,
    });
    await adminDb.doc(`users/${ALICE_UID}/opname_sessions/sess_1`).set({
      sessionDate: "2026-12-22",
      title: "Opname Alice",
      picCounter: "Alice",
      picChecker: "Lead",
      status: "DRAFT",
      totalItems: 0,
      matchedItems: 0,
      varianceItems: 0,
      createdAt: past,
      updatedAt: past,
    });
  });

  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(bobDb.doc(`users/${ALICE_UID}/master_items/item_1`).get());
  await assertFails(bobDb.collection(`users/${ALICE_UID}/master_items`).get());
  await assertFails(bobDb.doc(`users/${ALICE_UID}/master_items/item_1`).delete());
  await assertFails(bobDb.doc(`users/${ALICE_UID}/opname_sessions/sess_1`).get());
  await assertFails(bobDb.collection(`users/${ALICE_UID}/opname_sessions`).get());
  await assertFails(
    bobDb.doc(`users/${ALICE_UID}/opname_sessions/sess_1`).update({
      status: "SELESAI",
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});
