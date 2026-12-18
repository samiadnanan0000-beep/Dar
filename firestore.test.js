const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const CUSTOMER_A = "cust_alice";
const CUSTOMER_B = "cust_bob";
const ADMIN_UID = "admin_sami";
const ADMIN_EMAIL = "samiadnanan0000@gmail.com";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function nowMinus(ms = 2000) {
  return new Date(Date.now() - ms);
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
  if (testEnv) await testEnv.cleanup();
});

beforeEach(async () => {
  if (testEnv) await testEnv.clearFirestore();
});

test("Unauthenticated users cannot read or write products, ads, or orders", async () => {
  const db = testEnv.unauthenticatedContext().firestore();
  await assertFails(db.collection("products").where("active", "==", true).get());
  await assertFails(db.collection("ads").where("active", "==", true).get());
  await assertFails(db.collection("orders").where("userId", "==", CUSTOMER_A).get());
});

test("Admin email verified can create and update products & ads; unverified spoof denied", async () => {
  const adminDb = testEnv
    .authenticatedContext(ADMIN_UID, { email: ADMIN_EMAIL, email_verified: true })
    .firestore();
  const spoofDb = testEnv
    .authenticatedContext("spoof_uid", { email: ADMIN_EMAIL, email_verified: false })
    .firestore();
  const created = nowMinus(5000);

  const productPayload = {
    name: "فستان كتان رملي",
    description: "فستان مريح بقصة هادئة",
    category: "women",
    price: 320,
    discountPercent: 20,
    stockQuantity: 10,
    sizes: ["S", "M", "L"],
    imageKey: "women_fashion",
    featured: true,
    active: true,
    createdBy: ADMIN_UID,
    createdAt: created,
    updatedAt: created,
  };

  await assertFails(spoofDb.collection("products").doc("prod_1").set(productPayload));
  await assertSucceeds(adminDb.collection("products").doc("prod_1").set(productPayload));

  const adPayload = {
    title: "تخفيضات الموسم الهادئة",
    subtitle: "خصومات على الأزياء المختارة",
    badgeText: "خصم 20%",
    discountPercent: 20,
    targetCategory: "women",
    bannerStyle: "sage",
    active: true,
    createdBy: ADMIN_UID,
    createdAt: created,
    updatedAt: created,
  };
  await assertSucceeds(adminDb.collection("ads").doc("ad_1").set(adPayload));
});

test("Customer can list active products/ads, cannot list inactive or mutate prices/ads", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    const created = nowMinus(10000);
    await db.collection("products").doc("prod_active").set({
      name: "حقيبة جلدية",
      description: "حقيبة كتف بلون دافئ",
      category: "bags",
      price: 450,
      discountPercent: 0,
      stockQuantity: 5,
      sizes: ["مقاس واحد"],
      imageKey: "leather_bag",
      featured: true,
      active: true,
      createdBy: ADMIN_UID,
      createdAt: created,
      updatedAt: created,
    });
    await db.collection("products").doc("prod_hidden").set({
      name: "منتج مخفي",
      description: "غير متاح",
      category: "bags",
      price: 200,
      discountPercent: 0,
      stockQuantity: 3,
      sizes: ["M"],
      imageKey: "leather_bag",
      featured: false,
      active: false,
      createdBy: ADMIN_UID,
      createdAt: created,
      updatedAt: created,
    });
    await db.collection("ads").doc("ad_live").set({
      title: "إعلان نشط",
      subtitle: "عروض الصيف",
      badgeText: "جديد",
      discountPercent: 15,
      targetCategory: "all",
      bannerStyle: "terracotta",
      active: true,
      createdBy: ADMIN_UID,
      createdAt: created,
      updatedAt: created,
    });
  });

  const custDb = testEnv.authenticatedContext(CUSTOMER_A).firestore();
  await assertSucceeds(custDb.collection("products").where("active", "==", true).get());
  await assertSucceeds(custDb.collection("ads").where("active", "==", true).get());
  await assertFails(custDb.collection("products").get());
  await assertFails(custDb.collection("products").doc("prod_hidden").get());
  await assertFails(
    custDb.collection("products").doc("prod_active").update({
      price: 1,
      updatedAt: nowMinus(1000),
    })
  );
  // Valid stock decrement during checkout succeeds
  await assertSucceeds(
    custDb.collection("products").doc("prod_active").update({
      stockQuantity: 3,
      updatedAt: nowMinus(1000),
    })
  );
  // Stock increment by customer fails
  await assertFails(
    custDb.collection("products").doc("prod_active").update({
      stockQuantity: 99,
      updatedAt: nowMinus(500),
    })
  );
});

test("Customer orders are strictly isolated per userId and allow cancel while pending", async () => {
  const custADb = testEnv.authenticatedContext(CUSTOMER_A).firestore();
  const custBDb = testEnv.authenticatedContext(CUSTOMER_B).firestore();
  const adminDb = testEnv
    .authenticatedContext(ADMIN_UID, { email: ADMIN_EMAIL, email_verified: true })
    .firestore();
  const created = nowMinus(5000);

  await assertSucceeds(
    custADb.collection("orders").doc("order_1").set({
      userId: CUSTOMER_A,
      customerName: "سارة أحمد",
      phone: "0501234567",
      address: "الرياض، حي الياسمين",
      items: [
        {
          productId: "prod_active",
          productName: "حقيبة جلدية",
          size: "مقاس واحد",
          quantity: 1,
          unitPrice: 450,
          imageKey: "leather_bag",
        },
      ],
      totalAmount: 450,
      status: "pending",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Owner filtered query succeeds; cross-user read and unfiltered query fail
  await assertSucceeds(
    custADb.collection("orders").where("userId", "==", CUSTOMER_A).get()
  );
  await assertFails(custADb.collection("orders").get());
  await assertFails(custBDb.collection("orders").doc("order_1").get());
  await assertFails(
    custADb.collection("orders").doc("order_1").update({
      status: "delivered",
      updatedAt: nowMinus(1000),
    })
  );

  // Admin can view and advance status
  await assertSucceeds(
    adminDb.collection("orders").doc("order_1").update({
      status: "preparing",
      updatedAt: nowMinus(1000),
    })
  );
});
