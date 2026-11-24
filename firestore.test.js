const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ADMIN_UID = "admin_jashwanth_01";
const ADMIN_EMAIL = "kmjashwanth01@gmail.com";
const ALICE_UID = "alice_trader";
const BOB_UID = "bob_trader";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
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

test("App client can create and get individual user_account and user_files (.txt) by username, but CANNOT list all user_accounts or user_files", async () => {
  const clientDb = testEnv.unauthenticatedContext().firestore();
  const now = new Date();
  const sampleInfoLine =
    "USERNAME: @alice_trader | FULL NAME: Alice Trader | PIN: 4321 | CITY: Coimbatore | ROLE: Bullion Trader | EMAIL: alice@test.com | PHONE: +91 98422 11111 | THEME: Light Platinum Mode";
  const sampleTextFile =
    "FILE_NAME: alice_trader.txt\nUSERNAME: alice_trader\nPASSWORD_PIN: 4321\nCITY: Coimbatore\nROLE: Bullion Trader";

  await assertSucceeds(
    clientDb.collection("user_accounts").doc(ALICE_UID).set({
      userId: ALICE_UID,
      fileName: "alice_trader.txt",
      userTextFile: sampleTextFile,
      username: "alice_trader",
      name: "Alice Trader",
      email: "alice@test.com",
      phone: "+91 98422 11111",
      city: "Coimbatore",
      role: "Bullion Trader",
      pin4Digit: "4321",
      isDarkMode: false,
      isAppLockEnabled: true,
      isBiometricEnabled: false,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    clientDb.collection("user_files").doc(ALICE_UID).set({
      fileName: "alice_trader.txt",
      userInfoText: sampleInfoLine,
      fileContentText: sampleTextFile,
      username: "alice_trader",
      name: "Alice Trader",
      pin4Digit: "4321",
      city: "Coimbatore",
      role: "Bullion Trader",
      email: "alice@test.com",
      phone: "+91 98422 11111",
      themeMode: "Light Platinum Mode",
      createdAt: now,
      updatedAt: now,
    })
  );

  // App can look up individual account & text file by username to verify existence and PIN on Sign In
  await assertSucceeds(clientDb.collection("user_accounts").doc(ALICE_UID).get());
  await assertSucceeds(clientDb.collection("user_files").doc(ALICE_UID).get());

  // Regular user / unauthenticated client CANNOT list all accounts or all user files
  await assertFails(clientDb.collection("user_accounts").get());
  await assertFails(clientDb.collection("user_files").get());
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(bobDb.collection("user_accounts").get());
  await assertFails(bobDb.collection("user_files").get());
});

test("App client can log login_events and admin_mail_logs, but CANNOT read or list them", async () => {
  const clientDb = testEnv.unauthenticatedContext().firestore();
  const now = new Date();

  await assertSucceeds(
    clientDb.collection("login_events").doc("evt_alice_1").set({
      userId: ALICE_UID,
      username: "alice_trader",
      name: "Alice Trader",
      eventType: "USER_SIGN_IN",
      savedTheme: "Light Platinum Mode",
      totalAccountsCount: 2,
      createdAt: now,
    })
  );

  await assertSucceeds(
    clientDb.collection("admin_mail_logs").doc("mail_alice_1").set({
      userId: ALICE_UID,
      recipientEmail: "krsmcxofficial@gmail.com",
      subject: "[KRS Bullion] USER_SIGN_IN",
      body: "Total Accounts Created: 2",
      eventType: "USER_SIGN_IN",
      totalAccountsCount: 2,
      createdAt: now,
    })
  );

  // Regular users are strictly forbidden from viewing or listing login_events or admin_mail_logs
  await assertFails(clientDb.collection("login_events").doc("evt_alice_1").get());
  await assertFails(clientDb.collection("login_events").get());
  await assertFails(clientDb.collection("admin_mail_logs").doc("mail_alice_1").get());
  await assertFails(clientDb.collection("admin_mail_logs").get());
});

test("ONLY Admin (verified kmjashwanth01@gmail.com or /admins/{uid}) can list user_accounts, user_files, login_events, admin_mail_logs, and publish announcements", async () => {
  const now = new Date();

  await testEnv.withSecurityRulesDisabled(async (context) => {
    const db = context.firestore();
    await db.collection("admins").doc(ADMIN_UID).set({ role: "admin" });
    await db.collection("login_events").doc("evt_1").set({
      userId: ALICE_UID,
      username: "alice",
      name: "Alice",
      eventType: "ACCOUNT_CREATED",
      savedTheme: "Dark",
      totalAccountsCount: 1,
      createdAt: now,
    });
    await db.collection("admin_mail_logs").doc("mail_1").set({
      userId: ALICE_UID,
      recipientEmail: "krsmcxofficial@gmail.com",
      subject: "Subject",
      body: "Body",
      eventType: "ACCOUNT_CREATED",
      totalAccountsCount: 1,
      createdAt: now,
    });
  });

  const adminDb = testEnv
    .authenticatedContext(ADMIN_UID, {
      email: ADMIN_EMAIL,
      email_verified: true,
    })
    .firestore();

  // Admin can list all login_events, admin_mail_logs, user_accounts, and user_files
  await assertSucceeds(adminDb.collection("login_events").get());
  await assertSucceeds(adminDb.collection("admin_mail_logs").get());
  await assertSucceeds(adminDb.collection("user_accounts").get());
  await assertSucceeds(adminDb.collection("user_files").get());

  // Admin can publish an official announcement
  await assertSucceeds(
    adminDb.collection("announcements").doc("ann_1").set({
      authorId: ADMIN_UID,
      title: "MCX Evening Session Alert",
      message: "Live Bullion 1-second feed active with special festival bullion rates.",
      priority: "high",
      isActive: true,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Regular user can read active announcements, but CANNOT create arbitrary announcements
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertSucceeds(
    aliceDb.collection("announcements").where("isActive", "==", true).get()
  );
  await assertFails(
    aliceDb.collection("announcements").doc("ann_fake").set({
      authorId: ALICE_UID,
      title: "Fake Announcement",
      message: "Unauthorized",
      priority: "normal",
      isActive: true,
      createdAt: now,
      updatedAt: now,
    })
  );
});

test("Email spoofing test: unverified admin email is rejected", async () => {
  const spoofedAdminDb = testEnv
    .authenticatedContext("spoof_uid", {
      email: ADMIN_EMAIL,
      email_verified: false,
    })
    .firestore();

  await assertFails(spoofedAdminDb.collection("login_events").get());
  await assertFails(spoofedAdminDb.collection("admin_mail_logs").get());
  await assertFails(spoofedAdminDb.collection("user_accounts").get());
  await assertFails(spoofedAdminDb.collection("user_files").get());
  await assertFails(
    spoofedAdminDb.collection("app_config").doc("app_update").set({
      latestVersionCode: 2,
      latestVersionName: "1.1",
      apkDownloadUrl: "https://evil.example/app.apk",
      releaseNotes: "Spoofed update",
      isForceUpdate: true,
      isUpdateEnabled: true,
      updatedBy: "spoof_uid",
      updatedAt: new Date(),
    })
  );
});

test("ONLY Admin can publish or modify app_config/app_update while app users can read app_update", async () => {
  const now = new Date();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const adminDb = testEnv
    .authenticatedContext(ADMIN_UID, {
      email: ADMIN_EMAIL,
      email_verified: true,
    })
    .firestore();

  // Non-admin CANNOT create an active update or hijack app_update
  await assertFails(
    aliceDb.collection("app_config").doc("app_update").set({
      latestVersionCode: 2,
      latestVersionName: "1.1",
      apkDownloadUrl: "https://evil.example/fake.apk",
      releaseNotes: "Hijack",
      isForceUpdate: true,
      isUpdateEnabled: true,
      updatedBy: ALICE_UID,
      updatedAt: now,
    })
  );

  // Admin CAN publish an update to app_config/app_update
  await assertSucceeds(
    adminDb.collection("app_config").doc("app_update").set({
      latestVersionCode: 2,
      latestVersionName: "1.1",
      apkDownloadUrl: "https://github.com/example/releases/latest/download/KRS-Gold-Silver-Live-MCX.apk",
      releaseNotes: "Fixed market closed status and added in-app update.",
      isForceUpdate: false,
      isUpdateEnabled: true,
      updatedBy: ADMIN_UID,
      updatedAt: now,
    })
  );

  // Regular user CAN read app_config/app_update, but CANNOT update or list app_config
  await assertSucceeds(aliceDb.collection("app_config").doc("app_update").get());
  await assertFails(aliceDb.collection("app_config").get());
  await assertFails(
    aliceDb.collection("app_config").doc("app_update").update({
      isUpdateEnabled: false,
      updatedAt: now,
    })
  );
});

test("ONLY Admin can publish releases to /updates collection while app users can read and list updates", async () => {
  const now = new Date();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const adminDb = testEnv
    .authenticatedContext(ADMIN_UID, {
      email: ADMIN_EMAIL,
      email_verified: true,
    })
    .firestore();

  // Regular user CANNOT create an arbitrary update entry in /updates
  await assertFails(
    aliceDb.collection("updates").doc("v2_0_b3").set({
      versionCode: 3,
      versionName: "2.0",
      apkDownloadUrl: "https://evil.example/fake.apk",
      releaseNotes: "Unauthorized",
      isForceUpdate: true,
      isUpdateEnabled: true,
      targetUsername: "",
      updatedBy: ALICE_UID,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Admin CAN create & store updates in /updates
  await assertSucceeds(
    adminDb.collection("updates").doc("v1_1_b2").set({
      versionCode: 2,
      versionName: "1.1",
      apkDownloadUrl: "https://github.com/example/releases/latest/download/KRS-Gold-Silver-Live-MCX.apk",
      releaseNotes: "Added database-backed updates collection.",
      isForceUpdate: false,
      isUpdateEnabled: true,
      targetUsername: "",
      updatedBy: ADMIN_UID,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Regular user CAN read/list /updates, but CANNOT tamper with or delete them
  await assertSucceeds(aliceDb.collection("updates").doc("v1_1_b2").get());
  await assertSucceeds(aliceDb.collection("updates").get());
  await assertFails(
    aliceDb.collection("updates").doc("v1_1_b2").update({
      isUpdateEnabled: false,
      updatedAt: now,
    })
  );
  await assertFails(aliceDb.collection("updates").doc("v1_1_b2").delete());

  // ONLY Admin CAN delete updates from /updates
  await assertSucceeds(adminDb.collection("updates").doc("v1_1_b2").delete());

  // Second authorized admin (krsmcxofficial@gmail.com) and mixed-case kmjashwanth01@gmail.com can also publish & delete
  const krsOfficialDb = testEnv
    .authenticatedContext("admin_krs_official", {
      email: "KRSMCXOFFICIAL@gmail.com",
      email_verified: true,
    })
    .firestore();

  await assertSucceeds(
    krsOfficialDb.collection("updates").doc("v1_2_b3").set({
      versionCode: 3,
      versionName: "1.2",
      apkDownloadUrl: "https://drive.google.com/file/d/demo/view",
      releaseNotes: "Published by krsmcxofficial@gmail.com",
      isForceUpdate: false,
      isUpdateEnabled: true,
      targetUsername: "",
      updatedBy: "admin_krs_official",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Even a manually created doc with spaces in its ID can be deleted by Admin, but NOT by regular users
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await context.firestore().collection("updates").doc("manual release 1").set({
      versionCode: 4,
      versionName: "1.3",
      isUpdateEnabled: true,
    });
  });
  await assertFails(aliceDb.collection("updates").doc("manual release 1").delete());
  await assertSucceeds(krsOfficialDb.collection("updates").doc("manual release 1").delete());
  await assertSucceeds(krsOfficialDb.collection("updates").doc("v1_2_b3").delete());

  // Third authorized admin (ks95025@gmail.com, case-insensitive) can publish/update/delete updates, app_config, and announcements
  const ksAdminDb = testEnv
    .authenticatedContext("admin_ks_95025", {
      email: "KS95025@gmail.com",
      email_verified: true,
    })
    .firestore();

  await assertSucceeds(
    ksAdminDb.collection("updates").doc("v1_3_b4").set({
      versionCode: 4,
      versionName: "1.3",
      apkDownloadUrl: "https://drive.google.com/file/d/ksdemo/view",
      releaseNotes: "Published by ks95025@gmail.com",
      isForceUpdate: false,
      isUpdateEnabled: true,
      targetUsername: "",
      updatedBy: "admin_ks_95025",
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertSucceeds(
    ksAdminDb.collection("app_config").doc("app_update").set({
      latestVersionCode: 4,
      latestVersionName: "1.3",
      apkDownloadUrl: "https://drive.google.com/file/d/ksdemo/view",
      releaseNotes: "Published by ks95025@gmail.com",
      isForceUpdate: false,
      isUpdateEnabled: true,
      updatedBy: "admin_ks_95025",
      updatedAt: now,
    })
  );
  await assertSucceeds(
    ksAdminDb.collection("announcements").doc("ann_ks_1").set({
      authorId: "admin_ks_95025",
      title: "Admin Notice",
      message: "Published by ks95025@gmail.com",
      priority: "high",
      isActive: true,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Regular user CANNOT delete ks95025@gmail.com's update or announcement
  await assertFails(aliceDb.collection("updates").doc("v1_3_b4").delete());
  await assertFails(aliceDb.collection("announcements").doc("ann_ks_1").delete());

  // ks95025@gmail.com CAN delete updates, app_config, and announcements
  await assertSucceeds(ksAdminDb.collection("updates").doc("v1_3_b4").delete());
  await assertSucceeds(ksAdminDb.collection("announcements").doc("ann_ks_1").delete());
  await assertSucceeds(ksAdminDb.collection("app_config").doc("app_update").delete());

  // 8. /update_downloads & /app_installations: both Users AND Admins can record updates with isAdmin/role metadata;
  //    per-doc get works for reinstall sync; ONLY Admin can list all or delete
  const downloadDoc = {
    username: "alice_trader",
    name: "Alice Trader",
    email: "alice@example.com",
    isAdmin: false,
    role: "User",
    versionCode: 2,
    versionName: "1.1",
    releaseKey: "v2_1.1_12345_",
    deviceModel: "Samsung Galaxy S24",
    downloadMethod: "in_app",
    downloadedAt: now,
  };
  await assertSucceeds(
    aliceDb.collection("update_downloads").doc("alice_trader_v2").set(downloadDoc)
  );
  // Admin who installed the update is ALSO recorded in both /update_downloads and /app_installations
  const adminDownloadDoc = {
    username: "kmjashwanth01",
    name: "K.M. Jashwanth",
    email: "kmjashwanth01@gmail.com",
    isAdmin: true,
    role: "Admin",
    versionCode: 2,
    versionName: "1.1",
    releaseKey: "v2_1.1_12345_",
    deviceModel: "Pixel 9 Pro",
    downloadMethod: "in_app",
    downloadedAt: now,
  };
  await assertSucceeds(
    ksAdminDb.collection("update_downloads").doc("kmjashwanth01_v2").set(adminDownloadDoc)
  );
  await assertSucceeds(
    ksAdminDb.collection("app_installations").doc("kmjashwanth01").set({
      username: "kmjashwanth01",
      name: "K.M. Jashwanth",
      email: "kmjashwanth01@gmail.com",
      isAdmin: true,
      role: "Admin",
      versionCode: 2,
      versionName: "1.1",
      deviceModel: "Pixel 9 Pro",
      updatedAt: now,
    })
  );
  // Invalid downloadMethod must fail validation
  await assertFails(
    aliceDb.collection("update_downloads").doc("alice_bad_v2").set({
      ...downloadDoc,
      downloadMethod: "unknown_source",
    })
  );
  // Client can get their own completion record after reinstall, but CANNOT list all or delete
  await assertSucceeds(aliceDb.collection("update_downloads").doc("alice_trader_v2").get());
  await assertFails(aliceDb.collection("update_downloads").get());
  await assertFails(aliceDb.collection("update_downloads").doc("alice_trader_v2").delete());
  // Admin CAN read, list, and delete update download audit records
  await assertSucceeds(ksAdminDb.collection("update_downloads").doc("kmjashwanth01_v2").get());
  await assertSucceeds(ksAdminDb.collection("update_downloads").get());
  await assertSucceeds(ksAdminDb.collection("update_downloads").doc("alice_trader_v2").delete());
  await assertSucceeds(ksAdminDb.collection("update_downloads").doc("kmjashwanth01_v2").delete());
});

