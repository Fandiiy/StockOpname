const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const DEFAULT_ADMIN_UID = "default_admin_irfan";
const DEFAULT_ADMIN_EMAIL = "muhamadirfandi09@gmail.com";
const PIC_UID = "pic_counter_1";
const PIC_EMAIL = "pic@gudang.test";
const COADMIN_UID = "coadmin_1";
const COADMIN_EMAIL = "coadmin@gudang.test";
const BOB_UID = "bob_outsider_2";
const BOB_EMAIL = "bob@outsider.test";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function authDb(uid, email) {
  return testEnv
    .authenticatedContext(uid, { email, email_verified: true })
    .firestore();
}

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

  await assertFails(db.doc("app_config/primary_workspace").get());
  await assertFails(db.collection(`users/${DEFAULT_ADMIN_UID}/master_items`).get());
  await assertFails(db.collection(`users/${DEFAULT_ADMIN_UID}/opname_sessions`).get());
  await assertFails(db.collection(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_1/entries`).get());
  await assertFails(db.collection(`users/${DEFAULT_ADMIN_UID}/members`).get());
  await assertFails(db.collection(`member_invites/${PIC_EMAIL}/workspaces`).get());
  await assertFails(
    db.doc(`users/${DEFAULT_ADMIN_UID}/master_items/item_1`).set({
      itemCode: "ITM-001",
      description: "Karton Box",
      um: "Pcs",
      qty: 10,
      createdAt: past,
      updatedAt: past,
    })
  );
});

// --- 2. Default Admin Primary Config & Master Items CRUD ---
test("Default Admin can configure primary workspace and manage master_items; invalid payloads fail", async () => {
  const adminDb = authDb(DEFAULT_ADMIN_UID, DEFAULT_ADMIN_EMAIL);
  const past = new Date(Date.now() - 10000);
  const later = new Date(Date.now() - 2000);

  await assertSucceeds(
    adminDb.doc("app_config/primary_workspace").set({
      workspaceId: DEFAULT_ADMIN_UID,
      workspaceTitle: "Gudang Utama",
      updatedAt: past,
    })
  );

  // Cannot point primary_workspace to another UID
  await assertFails(
    adminDb.doc("app_config/primary_workspace").update({
      workspaceId: BOB_UID,
      workspaceTitle: "Hijack",
      updatedAt: later,
    })
  );

  await assertSucceeds(
    adminDb.doc(`users/${DEFAULT_ADMIN_UID}/master_items/item_1`).set({
      itemCode: "ITM-001",
      description: "Kopi Arabika 250g",
      um: "Pcs",
      location: "Rak A-01",
      gudang: "Gudang Utama",
      qty: 50.5,
      createdAt: past,
      updatedAt: past,
    })
  );

  await assertSucceeds(adminDb.collection(`users/${DEFAULT_ADMIN_UID}/master_items`).get());

  await assertSucceeds(
    adminDb.doc(`users/${DEFAULT_ADMIN_UID}/master_items/item_1`).update({
      description: "Kopi Arabika 500g",
      gudang: "Gudang B",
      qty: 45.25,
      updatedAt: later,
    })
  );

  await assertFails(
    adminDb.doc(`users/${DEFAULT_ADMIN_UID}/master_items/item_neg`).set({
      itemCode: "ITM-003",
      description: "Negatif",
      um: "Pcs",
      qty: -5,
      createdAt: past,
      updatedAt: past,
    })
  );

  await assertFails(
    adminDb.doc(`users/${DEFAULT_ADMIN_UID}/master_items/item_future`).set({
      itemCode: "ITM-004",
      description: "Future",
      um: "Pcs",
      qty: 5,
      createdAt: new Date(Date.now() + 60000),
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  await assertFails(
    adminDb.doc(`users/${DEFAULT_ADMIN_UID}/master_items/item_1`).update({
      createdAt: later,
      updatedAt: later,
    })
  );

  await assertSucceeds(adminDb.doc(`users/${DEFAULT_ADMIN_UID}/master_items/item_1`).delete());
});

// --- 3. Opname Sessions Lifecycle & Action-Based Updates ---
test("Default Admin can manage opname_sessions with valid summary counts and status transitions", async () => {
  const adminDb = authDb(DEFAULT_ADMIN_UID, DEFAULT_ADMIN_EMAIL);
  const past = new Date(Date.now() - 10000);
  const later = new Date(Date.now() - 2000);

  await assertSucceeds(
    adminDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_1`).set({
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
      createdByRole: "ADMIN",
      createdByEmail: DEFAULT_ADMIN_EMAIL,
      createdAt: past,
      updatedAt: past,
    })
  );

  await assertSucceeds(
    adminDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_1`).update({
      totalItems: 2,
      matchedItems: 1,
      varianceItems: 1,
      updatedAt: later,
    })
  );

  await assertFails(
    adminDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_1`).update({
      totalItems: 5,
      matchedItems: 1,
      varianceItems: 1,
      updatedAt: later,
    })
  );

  await assertSucceeds(
    adminDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_1`).update({
      status: "SELESAI",
      updatedAt: later,
    })
  );

  await assertFails(
    adminDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_1`).update({
      picCounter: "Orang Lain",
      updatedAt: later,
    })
  );

  await assertSucceeds(
    adminDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_1`).update({
      status: "DRAFT",
      updatedAt: later,
    })
  );
});

// --- 4. Opname Entries Variance Integrity ---
test("Default Admin can create and update opname entries only when variance equals actualQty - systemQty", async () => {
  const adminDb = authDb(DEFAULT_ADMIN_UID, DEFAULT_ADMIN_EMAIL);
  const past = new Date(Date.now() - 10000);
  const later = new Date(Date.now() - 2000);

  await assertSucceeds(
    adminDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_1`).set({
      sessionDate: "2026-12-22",
      title: "Opname Sesi Entry",
      picCounter: "Irfan",
      picChecker: "Irfan",
      status: "DRAFT",
      totalItems: 0,
      matchedItems: 0,
      varianceItems: 0,
      createdByRole: "ADMIN",
      createdByEmail: DEFAULT_ADMIN_EMAIL,
      createdAt: past,
      updatedAt: past,
    })
  );

  await assertSucceeds(
    adminDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_1/entries/item_1`).set({
      masterItemId: "item_1",
      itemCode: "ITM-001",
      description: "Kopi Arabika 250g",
      um: "Pcs",
      location: "Rak A-01",
      gudang: "Gudang Utama",
      systemQty: 50,
      actualQty: 48,
      variance: -2,
      note: "2 bungkus rusak",
      countedAt: past,
      updatedAt: past,
    })
  );

  await assertSucceeds(
    adminDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_1/entries/item_1`).update({
      actualQty: 50,
      variance: 0,
      note: "",
      updatedAt: later,
    })
  );

  await assertFails(
    adminDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_1/entries/item_1`).update({
      actualQty: 60,
      variance: 0,
      updatedAt: later,
    })
  );

  // Decimal quantities (including IEEE 754 edge case 10.1 - 10.3 = -0.2)
  await assertSucceeds(
    adminDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_1/entries/item_dec`).set({
      masterItemId: "item_dec",
      itemCode: "ITM-DEC",
      description: "Minyak Curah",
      um: "Liter",
      location: "Tank 1",
      gudang: "Gudang Utama",
      systemQty: 10.3,
      actualQty: 10.1,
      variance: -0.2,
      note: "Cek desimal",
      countedAt: past,
      updatedAt: past,
    })
  );

  await assertFails(
    adminDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_1/entries/item_dec_bad`).set({
      masterItemId: "item_dec_bad",
      itemCode: "ITM-BAD",
      description: "Minyak Salah",
      um: "Liter",
      location: "Tank 1",
      gudang: "Gudang Utama",
      systemQty: 10.3,
      actualQty: 10.1,
      variance: 0,
      countedAt: past,
      updatedAt: past,
    })
  );

  // Unlisted item (Barang Temuan) must have systemQty == 0
  await assertSucceeds(
    adminDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_1/entries/item_unlisted`).set({
      masterItemId: "unlisted_abc123def456",
      itemCode: "TMN-001",
      description: "Barang Temuan Gudang",
      um: "Kg",
      location: "Rak Z",
      gudang: "Gudang Utama",
      systemQty: 0,
      actualQty: 3.75,
      variance: 3.75,
      unlisted: true,
      note: "Tidak ada di master",
      countedAt: past,
      updatedAt: past,
    })
  );

  await assertFails(
    adminDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_1/entries/item_unlisted_bad`).set({
      masterItemId: "unlisted_bad123",
      itemCode: "TMN-002",
      description: "Temuan Palsu",
      um: "Kg",
      location: "Rak Z",
      gudang: "Gudang Utama",
      systemQty: 5,
      actualQty: 8.5,
      variance: 3.5,
      unlisted: true,
      countedAt: past,
      updatedAt: past,
    })
  );
});

// --- 5. Admin & PIC Authority Enforcement in Single Shared Workspace ---
test("Default Admin & Co-Admin manage members; PIC can only create/count DRAFT sessions; Default Admin is immutable", async () => {
  const adminDb = authDb(DEFAULT_ADMIN_UID, DEFAULT_ADMIN_EMAIL);
  const picDb = authDb(PIC_UID, PIC_EMAIL);
  const coAdminDb = authDb(COADMIN_UID, COADMIN_EMAIL);
  const past = new Date(Date.now() - 10000);
  const later = new Date(Date.now() - 2000);

  await assertSucceeds(
    adminDb.doc("app_config/primary_workspace").set({
      workspaceId: DEFAULT_ADMIN_UID,
      workspaceTitle: "Gudang Utama",
      updatedAt: past,
    })
  );

  // Admin creates master item + draft session + finished session
  await assertSucceeds(
    adminDb.doc(`users/${DEFAULT_ADMIN_UID}/master_items/item_1`).set({
      itemCode: "ITM-001",
      description: "Beras 5kg",
      um: "Sak",
      gudang: "Gudang Utama",
      qty: 100,
      createdAt: past,
      updatedAt: past,
    })
  );
  await assertSucceeds(
    adminDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_draft`).set({
      sessionDate: "2026-12-23",
      title: "Opname Draft",
      picCounter: "Budi",
      picChecker: "Irfan",
      status: "DRAFT",
      totalItems: 0,
      matchedItems: 0,
      varianceItems: 0,
      createdByRole: "ADMIN",
      createdByEmail: DEFAULT_ADMIN_EMAIL,
      createdAt: past,
      updatedAt: past,
    })
  );
  await assertSucceeds(
    adminDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_done`).set({
      sessionDate: "2026-12-20",
      title: "Opname Selesai",
      picCounter: "Budi",
      picChecker: "Irfan",
      status: "SELESAI",
      totalItems: 0,
      matchedItems: 0,
      varianceItems: 0,
      createdByRole: "ADMIN",
      createdByEmail: DEFAULT_ADMIN_EMAIL,
      createdAt: past,
      updatedAt: past,
    })
  );
  // Seed legacy session without createdByEmail -> strictly read-only for everyone (including Default Admin)
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_legacy`).set({
      sessionDate: "2026-12-19",
      title: "Opname Lama",
      picCounter: "Fandi",
      picChecker: "Dadang",
      status: "DRAFT",
      totalItems: 0,
      matchedItems: 0,
      varianceItems: 0,
      createdAt: past,
      updatedAt: past,
    });
  });

  // Default Admin adds PIC and Co-Admin + invites
  await assertSucceeds(
    adminDb.doc(`users/${DEFAULT_ADMIN_UID}/members/${PIC_EMAIL}`).set({
      email: PIC_EMAIL,
      displayName: "Budi PIC",
      role: "PIC",
      workspaceTitle: "Gudang Utama",
      addedByUid: DEFAULT_ADMIN_UID,
      addedByEmail: DEFAULT_ADMIN_EMAIL,
      createdAt: past,
      updatedAt: past,
    })
  );
  await assertSucceeds(
    adminDb.doc(`member_invites/${PIC_EMAIL}/workspaces/${DEFAULT_ADMIN_UID}`).set({
      workspaceId: DEFAULT_ADMIN_UID,
      workspaceTitle: "Gudang Utama",
      ownerEmail: DEFAULT_ADMIN_EMAIL,
      role: "PIC",
      createdAt: past,
      updatedAt: past,
    })
  );
  await assertSucceeds(
    adminDb.doc(`users/${DEFAULT_ADMIN_UID}/members/${COADMIN_EMAIL}`).set({
      email: COADMIN_EMAIL,
      displayName: "Siti Co-Admin",
      role: "ADMIN",
      workspaceTitle: "Gudang Utama",
      addedByUid: DEFAULT_ADMIN_UID,
      addedByEmail: DEFAULT_ADMIN_EMAIL,
      createdAt: past,
      updatedAt: past,
    })
  );

  // PIC discovers primary config & invite and reads own member doc
  await assertSucceeds(picDb.doc("app_config/primary_workspace").get());
  await assertSucceeds(picDb.collection(`member_invites/${PIC_EMAIL}/workspaces`).get());
  await assertSucceeds(picDb.doc(`users/${DEFAULT_ADMIN_UID}/members/${PIC_EMAIL}`).get());

  // PIC cannot create own separate personal workspace!
  await assertFails(
    picDb.doc(`users/${PIC_UID}/master_items/item_fake`).set({
      itemCode: "FAKE-1",
      description: "Workspace Pribadi",
      um: "Pcs",
      qty: 1,
      createdAt: past,
      updatedAt: past,
    })
  );

  // PIC cannot list/create/modify members (no self-elevation!)
  await assertFails(picDb.collection(`users/${DEFAULT_ADMIN_UID}/members`).get());
  await assertFails(
    picDb.doc(`users/${DEFAULT_ADMIN_UID}/members/${PIC_EMAIL}`).update({
      role: "ADMIN",
      updatedAt: later,
    })
  );

  // PIC CAN read master items & sessions, cannot modify master items
  await assertSucceeds(picDb.collection(`users/${DEFAULT_ADMIN_UID}/master_items`).get());
  await assertSucceeds(picDb.collection(`users/${DEFAULT_ADMIN_UID}/opname_sessions`).get());
  await assertFails(
    picDb.doc(`users/${DEFAULT_ADMIN_UID}/master_items/item_1`).update({
      qty: 999,
      updatedAt: later,
    })
  );
  await assertFails(picDb.doc(`users/${DEFAULT_ADMIN_UID}/master_items/item_1`).delete());

  // PIC CAN create a DRAFT session with zeroed counts and createdByRole = PIC
  await assertSucceeds(
    picDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_pic_new`).set({
      sessionDate: "2026-12-23",
      title: "Opname PIC Rak A",
      picCounter: "Budi",
      picChecker: "Irfan",
      status: "DRAFT",
      totalItems: 0,
      matchedItems: 0,
      varianceItems: 0,
      createdByRole: "PIC",
      createdByEmail: PIC_EMAIL,
      createdAt: past,
      updatedAt: past,
    })
  );
  // PIC CANNOT spoof createdByRole = ADMIN or omit createdByRole
  await assertFails(
    picDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_pic_spoof`).set({
      sessionDate: "2026-12-23",
      title: "Opname Palsu Admin",
      picCounter: "Budi",
      picChecker: "Irfan",
      status: "DRAFT",
      totalItems: 0,
      matchedItems: 0,
      varianceItems: 0,
      createdByRole: "ADMIN",
      createdByEmail: PIC_EMAIL,
      createdAt: past,
      updatedAt: past,
    })
  );
  await assertFails(
    picDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_pic_norole`).set({
      sessionDate: "2026-12-23",
      title: "Opname Tanpa Role",
      picCounter: "Budi",
      picChecker: "Irfan",
      status: "DRAFT",
      totalItems: 0,
      matchedItems: 0,
      varianceItems: 0,
      createdAt: past,
      updatedAt: past,
    })
  );
  // PIC CANNOT create a SELESAI session or non-zero initial counts
  await assertFails(
    picDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_pic_done`).set({
      sessionDate: "2026-12-23",
      title: "Opname Palsu",
      picCounter: "Budi",
      picChecker: "Irfan",
      status: "SELESAI",
      totalItems: 0,
      matchedItems: 0,
      varianceItems: 0,
      createdByRole: "PIC",
      createdByEmail: PIC_EMAIL,
      createdAt: past,
      updatedAt: past,
    })
  );
  // PIC CAN edit metadata while DRAFT & count items, CANNOT close, change role, or delete
  await assertSucceeds(
    picDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_pic_new`).update({
      title: "Opname PIC Rak A-B",
      updatedAt: later,
    })
  );
  await assertFails(
    picDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_pic_new`).update({
      createdByRole: "ADMIN",
      updatedAt: later,
    })
  );
  await assertFails(
    picDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_draft`).update({
      status: "SELESAI",
      updatedAt: later,
    })
  );
  await assertFails(
    picDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_pic_new`).delete()
  );
  await assertSucceeds(
    picDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_pic_new/entries/item_1`).set({
      masterItemId: "item_1",
      itemCode: "ITM-001",
      description: "Beras 5kg",
      um: "Sak",
      location: "",
      gudang: "Gudang Utama",
      systemQty: 100,
      actualQty: 98,
      variance: -2,
      note: "2 sak bocor",
      countedAt: past,
      updatedAt: past,
    })
  );
  await assertSucceeds(
    picDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_pic_new`).update({
      totalItems: 1,
      matchedItems: 0,
      varianceItems: 1,
      updatedAt: later,
    })
  );
  await assertFails(
    picDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_done/entries/item_1`).set({
      masterItemId: "item_1",
      itemCode: "ITM-001",
      description: "Beras 5kg",
      um: "Sak",
      systemQty: 100,
      actualQty: 100,
      variance: 0,
      countedAt: past,
      updatedAt: past,
    })
  );

  // Admin & Co-Admin CAN read PIC-created session & entries (for download Excel),
  // and CANNOT edit metadata or create/update entries!
  // Admins CAN finish (DRAFT -> SELESAI) any DRAFT session, including PIC/Co-Admin/legacy.
  await assertSucceeds(
    adminDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_pic_new`).get()
  );
  await assertSucceeds(
    adminDb.collection(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_pic_new/entries`).get()
  );
  await assertFails(
    adminDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_pic_new`).update({
      title: "Diubah Admin",
      updatedAt: later,
    })
  );
  await assertFails(
    adminDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_pic_new`).update({
      status: "SELESAI",
      title: "Coba Ubah Judul Sekaligus",
      updatedAt: later,
    })
  );
  await assertFails(
    adminDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_pic_new/entries/item_2`).set({
      masterItemId: "item_2",
      itemCode: "ITM-002",
      description: "Gula 1kg",
      um: "Kg",
      systemQty: 10,
      actualQty: 10,
      variance: 0,
      countedAt: past,
      updatedAt: past,
    })
  );
  await assertFails(
    adminDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_pic_new/entries/item_1`).update({
      actualQty: 100,
      variance: 0,
      updatedAt: later,
    })
  );
  await assertFails(
    coAdminDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_pic_new/entries/item_1`).update({
      actualQty: 99,
      variance: -1,
      updatedAt: later,
    })
  );

  // Co-Admin CANNOT edit/input Default Admin's session or legacy session,
  // and Default Admin CANNOT edit/input legacy session without creator email.
  // Admin CAN finish legacy DRAFT session or another user's DRAFT session (verified below).
  await assertFails(
    coAdminDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_draft`).update({
      title: "Co-Admin Edit Judul",
      updatedAt: later,
    })
  );
  await assertFails(
    coAdminDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_draft/entries/item_1`).set({
      masterItemId: "item_1",
      itemCode: "ITM-001",
      description: "Beras 5kg",
      um: "Sak",
      systemQty: 100,
      actualQty: 100,
      variance: 0,
      countedAt: past,
      updatedAt: past,
    })
  );
  await assertFails(
    adminDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_legacy`).update({
      title: "Coba Edit Sesi Lama",
      updatedAt: later,
    })
  );
  await assertFails(
    adminDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_legacy/entries/item_1`).set({
      masterItemId: "item_1",
      itemCode: "ITM-001",
      description: "Beras 5kg",
      um: "Sak",
      systemQty: 100,
      actualQty: 100,
      variance: 0,
      countedAt: past,
      updatedAt: past,
    })
  );
  // PIC CANNOT edit/input/delete Default Admin's DRAFT session or legacy session
  await assertFails(
    picDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_draft`).update({
      title: "PIC Edit Sesi Admin",
      updatedAt: later,
    })
  );
  await assertFails(
    picDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_legacy`).delete()
  );
  // PIC creator CAN add & delete own wrong entry while DRAFT, and record unlisted items
  await assertSucceeds(
    picDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_pic_new/entries/item_wrong`).set({
      masterItemId: "unlisted_pic_wrong",
      itemCode: "TMN-PIC",
      description: "Salah Input",
      um: "Pcs",
      location: "Rak A",
      gudang: "Gudang Utama",
      systemQty: 0,
      actualQty: 2.5,
      variance: 2.5,
      unlisted: true,
      note: "Cek salah input",
      countedAt: past,
      updatedAt: past,
    })
  );
  await assertSucceeds(
    picDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_pic_new/entries/item_wrong`).delete()
  );
  // PIC creator CAN finish own DRAFT session (one-way DRAFT -> SELESAI)
  await assertSucceeds(
    picDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_pic_new`).update({
      status: "SELESAI",
      updatedAt: later,
    })
  );
  // Once SELESAI, PIC creator CANNOT reopen, edit metadata, edit/add entries, or delete entries
  await assertFails(
    picDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_pic_new`).update({
      status: "DRAFT",
      updatedAt: later,
    })
  );
  await assertFails(
    picDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_pic_new`).update({
      title: "PIC Edit Setelah Selesai",
      updatedAt: later,
    })
  );
  await assertFails(
    picDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_pic_new/entries/item_1`).update({
      actualQty: 99,
      variance: -1,
      updatedAt: later,
    })
  );
  await assertFails(
    picDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_pic_new/entries/item_1`).delete()
  );
  // Co-Admin CAN delete master_items, sessions, and entries (same as Admin Utama)
  await assertSucceeds(
    coAdminDb.doc(`users/${DEFAULT_ADMIN_UID}/master_items/item_coadmin_del`).set({
      itemCode: "ITM-DEL",
      description: "Barang Hapus Co-Admin",
      um: "Pcs",
      qty: 1,
      createdAt: past,
      updatedAt: past,
    })
  );
  await assertSucceeds(
    coAdminDb.doc(`users/${DEFAULT_ADMIN_UID}/master_items/item_coadmin_del`).delete()
  );
  await assertSucceeds(
    coAdminDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_pic_new/entries/item_1`).delete()
  );
  await assertSucceeds(
    coAdminDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_pic_new`).delete()
  );
  await assertSucceeds(
    coAdminDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_legacy`).delete()
  );
  // Default Admin CAN still delete sessions for cleanup
  await assertSucceeds(
    adminDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_done`).delete()
  );
  await assertFails(
    picDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_draft/entries/item_1`).set({
      masterItemId: "item_1",
      itemCode: "ITM-001",
      description: "Beras 5kg",
      um: "Sak",
      systemQty: 100,
      actualQty: 100,
      variance: 0,
      countedAt: past,
      updatedAt: past,
    })
  );

  // Co-Admin CAN edit master items, manage OWN session, and add new PIC accounts
  await assertSucceeds(
    coAdminDb.doc(`users/${DEFAULT_ADMIN_UID}/master_items/item_1`).update({
      qty: 120,
      updatedAt: later,
    })
  );
  await assertSucceeds(
    coAdminDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_coadmin`).set({
      sessionDate: "2026-12-23",
      title: "Opname Co-Admin",
      picCounter: "Siti",
      picChecker: "Irfan",
      status: "DRAFT",
      totalItems: 0,
      matchedItems: 0,
      varianceItems: 0,
      createdByRole: "ADMIN",
      createdByEmail: COADMIN_EMAIL,
      createdAt: past,
      updatedAt: past,
    })
  );
  await assertSucceeds(
    coAdminDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_coadmin`).update({
      status: "SELESAI",
      updatedAt: later,
    })
  );
  // Default Admin CAN reopen Co-Admin's session (status toggle only), CANNOT edit metadata
  await assertFails(
    adminDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_coadmin`).update({
      title: "Ubah Judul",
      updatedAt: later,
    })
  );
  await assertSucceeds(
    adminDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_coadmin`).update({
      status: "DRAFT",
      updatedAt: later,
    })
  );
  // Co-Admin CAN delete their own session
  await assertSucceeds(
    coAdminDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_coadmin`).delete()
  );
  // Admin CAN finish (DRAFT -> SELESAI) another user's DRAFT session & legacy DRAFT session
  await assertSucceeds(
    picDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_pic_for_admin_close`).set({
      sessionDate: "2026-12-23",
      title: "Opname PIC Ditutup Admin",
      picCounter: "Budi",
      picChecker: "Irfan",
      status: "DRAFT",
      totalItems: 0,
      matchedItems: 0,
      varianceItems: 0,
      createdByRole: "PIC",
      createdByEmail: PIC_EMAIL,
      createdAt: past,
      updatedAt: past,
    })
  );
  await assertSucceeds(
    coAdminDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_pic_for_admin_close`).update({
      status: "SELESAI",
      updatedAt: later,
    })
  );
  // Co-Admin CAN reopen PIC's completed session, while PIC CANNOT reopen
  await assertFails(
    picDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_pic_for_admin_close`).update({
      status: "DRAFT",
      updatedAt: later,
    })
  );
  await assertSucceeds(
    coAdminDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_pic_for_admin_close`).update({
      status: "DRAFT",
      updatedAt: later,
    })
  );
  await assertSucceeds(
    coAdminDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_draft`).update({
      status: "SELESAI",
      updatedAt: later,
    })
  );
  await assertSucceeds(
    adminDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_pic_for_admin_close`).delete()
  );
  await assertSucceeds(
    adminDb.doc(`users/${DEFAULT_ADMIN_UID}/master_items/item_1`).delete()
  );
  await assertSucceeds(
    coAdminDb.doc(`users/${DEFAULT_ADMIN_UID}/members/pic2@gudang.test`).set({
      email: "pic2@gudang.test",
      displayName: "PIC Dua",
      role: "PIC",
      workspaceTitle: "Gudang Utama",
      addedByUid: COADMIN_UID,
      addedByEmail: COADMIN_EMAIL,
      createdAt: past,
      updatedAt: past,
    })
  );
  // Co-Admin CANNOT demote or remove default admin or hijack primary_workspace
  await assertFails(
    coAdminDb.doc(`users/${DEFAULT_ADMIN_UID}/members/${DEFAULT_ADMIN_EMAIL}`).set({
      email: DEFAULT_ADMIN_EMAIL,
      displayName: "Irfan",
      role: "PIC",
      workspaceTitle: "Gudang Utama",
      addedByUid: COADMIN_UID,
      addedByEmail: COADMIN_EMAIL,
      createdAt: past,
      updatedAt: past,
    })
  );
  await assertFails(
    coAdminDb.doc(`users/${DEFAULT_ADMIN_UID}/members/${DEFAULT_ADMIN_EMAIL}`).delete()
  );
  await assertFails(
    coAdminDb.doc("app_config/primary_workspace").update({
      workspaceId: COADMIN_UID,
      workspaceTitle: "Hijack",
      updatedAt: later,
    })
  );
  // Co-Admin CAN rename workspaceTitle while keeping workspaceId intact
  await assertSucceeds(
    coAdminDb.doc("app_config/primary_workspace").update({
      workspaceId: DEFAULT_ADMIN_UID,
      workspaceTitle: "Gudang Utama Baru",
      updatedAt: later,
    })
  );
});

// --- 6. Unregistered Outsider Isolation (No Personal Workspace Allowed) ---
test("Unregistered Bob cannot read shared workspace, overwrite config, or create a personal workspace", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    const past = new Date(Date.now() - 10000);
    await db.doc("app_config/primary_workspace").set({
      workspaceId: DEFAULT_ADMIN_UID,
      workspaceTitle: "Gudang Utama",
      updatedAt: past,
    });
    await db.doc(`users/${DEFAULT_ADMIN_UID}/master_items/item_1`).set({
      itemCode: "ITM-001",
      description: "Rahasia Gudang",
      um: "Pcs",
      qty: 20,
      createdAt: past,
      updatedAt: past,
    });
    await db.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_1`).set({
      sessionDate: "2026-12-22",
      title: "Opname Utama",
      picCounter: "Irfan",
      picChecker: "Lead",
      status: "DRAFT",
      totalItems: 0,
      matchedItems: 0,
      varianceItems: 0,
      createdAt: past,
      updatedAt: past,
    });
  });

  const bobDb = authDb(BOB_UID, BOB_EMAIL);
  await assertSucceeds(bobDb.doc("app_config/primary_workspace").get());
  await assertFails(bobDb.doc("app_config/primary_workspace").set({
    workspaceId: BOB_UID,
    workspaceTitle: "Hijack",
    updatedAt: new Date(Date.now() - 1000),
  }));
  await assertFails(bobDb.doc(`users/${DEFAULT_ADMIN_UID}/master_items/item_1`).get());
  await assertFails(bobDb.collection(`users/${DEFAULT_ADMIN_UID}/master_items`).get());
  await assertFails(bobDb.doc(`users/${DEFAULT_ADMIN_UID}/opname_sessions/sess_1`).get());
  await assertFails(bobDb.collection(`users/${DEFAULT_ADMIN_UID}/members`).get());
  await assertFails(bobDb.collection(`member_invites/${PIC_EMAIL}/workspaces`).get());
  await assertFails(
    bobDb.doc(`users/${BOB_UID}/master_items/item_own`).set({
      itemCode: "OWN-1",
      description: "Tidak boleh workspace pribadi",
      um: "Pcs",
      qty: 1,
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    bobDb.doc(`users/${BOB_UID}/opname_sessions/sess_own`).set({
      sessionDate: "2026-12-22",
      title: "Tidak boleh",
      picCounter: "Bob",
      picChecker: "Bob",
      status: "DRAFT",
      totalItems: 0,
      matchedItems: 0,
      varianceItems: 0,
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

// --- 7. Audit Logs (Immutable) & Archived Sessions (Soft Delete) ---
test("Audit logs are append-only for Admins; archived sessions are Admin-only", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    const past = new Date(Date.now() - 10000);
    await db.doc("app_config/primary_workspace").set({
      workspaceId: DEFAULT_ADMIN_UID,
      workspaceTitle: "Gudang Utama",
      updatedAt: past,
    });
    await db.doc(`users/${DEFAULT_ADMIN_UID}/members/${COADMIN_EMAIL}`).set({
      email: COADMIN_EMAIL,
      displayName: "Co-Admin",
      role: "ADMIN",
      workspaceTitle: "Gudang Utama",
      addedByUid: DEFAULT_ADMIN_UID,
      createdAt: past,
      updatedAt: past,
    });
    await db.doc(`users/${DEFAULT_ADMIN_UID}/members/${PIC_EMAIL}`).set({
      email: PIC_EMAIL,
      displayName: "PIC",
      role: "PIC",
      workspaceTitle: "Gudang Utama",
      addedByUid: DEFAULT_ADMIN_UID,
      createdAt: past,
      updatedAt: past,
    });
  });

  const adminDb = testEnv.authenticatedContext(DEFAULT_ADMIN_UID, { email: DEFAULT_ADMIN_EMAIL, email_verified: true }).firestore();
  const coAdminDb = testEnv.authenticatedContext(COADMIN_UID, { email: COADMIN_EMAIL, email_verified: true }).firestore();
  const picDb = testEnv.authenticatedContext(PIC_UID, { email: PIC_EMAIL, email_verified: true }).firestore();

  const past = new Date(Date.now() - 5000);
  const future = new Date(Date.now() + 30 * 24 * 60 * 60 * 1000);

  // Co-Admin CAN create and read audit_logs with their own actorEmail
  await assertSucceeds(
    coAdminDb.doc(`users/${DEFAULT_ADMIN_UID}/audit_logs/log_1`).set({
      action: "SESSION_ARCHIVE",
      category: "ARCHIVE",
      target: "Opname Mei",
      detail: "Sesi diarsipkan (5 baris).",
      actorEmail: COADMIN_EMAIL,
      actorRole: "CO_ADMIN",
      createdAt: past,
    })
  );
  await assertSucceeds(adminDb.doc(`users/${DEFAULT_ADMIN_UID}/audit_logs/log_1`).get());
  await assertSucceeds(coAdminDb.doc(`users/${DEFAULT_ADMIN_UID}/audit_logs/log_1`).get());

  // Audit logs CANNOT be spoofed, updated, deleted, or read by PIC
  await assertFails(
    coAdminDb.doc(`users/${DEFAULT_ADMIN_UID}/audit_logs/log_spoof`).set({
      action: "SESSION_DELETE",
      category: "SESSION",
      target: "X",
      detail: "Spoof",
      actorEmail: DEFAULT_ADMIN_EMAIL,
      actorRole: "ADMIN_UTAMA",
      createdAt: past,
    })
  );
  await assertFails(
    adminDb.doc(`users/${DEFAULT_ADMIN_UID}/audit_logs/log_1`).update({ detail: "tampered" })
  );
  await assertFails(
    adminDb.doc(`users/${DEFAULT_ADMIN_UID}/audit_logs/log_1`).delete()
  );
  await assertFails(picDb.doc(`users/${DEFAULT_ADMIN_UID}/audit_logs/log_1`).get());

  // Co-Admin & Default Admin CAN create, read, and permanently delete archived_sessions + entries
  await assertSucceeds(
    coAdminDb.doc(`users/${DEFAULT_ADMIN_UID}/archived_sessions/arc_1`).set({
      originalSessionId: "sess_old_1",
      sessionDate: "2026-12-20",
      title: "Opname Lama",
      warehouse: "GDG-1",
      picCounter: "Budi",
      picChecker: "Irfan",
      notes: "Arsip uji",
      status: "SELESAI",
      totalItems: 1,
      matchedItems: 1,
      varianceItems: 0,
      createdByRole: "PIC",
      createdByEmail: PIC_EMAIL,
      entryCount: 1,
      archivedByEmail: COADMIN_EMAIL,
      archivedAt: past,
      expiresAt: future,
    })
  );
  await assertSucceeds(
    coAdminDb.doc(`users/${DEFAULT_ADMIN_UID}/archived_sessions/arc_1/entries/en_1`).set({
      masterItemId: "item_1",
      itemCode: "ITM-001",
      description: "Barang Uji",
      um: "Pcs",
      systemQty: 10,
      actualQty: 10,
      variance: 0,
      countedAt: past,
      updatedAt: past,
    })
  );
  await assertSucceeds(adminDb.doc(`users/${DEFAULT_ADMIN_UID}/archived_sessions/arc_1`).get());
  await assertFails(picDb.doc(`users/${DEFAULT_ADMIN_UID}/archived_sessions/arc_1`).get());
  await assertFails(
    adminDb.doc(`users/${DEFAULT_ADMIN_UID}/archived_sessions/arc_1`).update({ title: "Ubah" })
  );
  await assertSucceeds(
    adminDb.doc(`users/${DEFAULT_ADMIN_UID}/archived_sessions/arc_1/entries/en_1`).delete()
  );
  await assertSucceeds(
    adminDb.doc(`users/${DEFAULT_ADMIN_UID}/archived_sessions/arc_1`).delete()
  );
});

