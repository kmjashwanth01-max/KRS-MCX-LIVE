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

test("Public singleton /live_rates/current allows unauth get and signed-in bounded write, denies list, unauth write, wrong doc ID, and invalid rates", async () => {
  const pastNow = new Date(Date.now() - 1000);
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const adminDb = testEnv
    .authenticatedContext(ADMIN_UID, {
      email: ADMIN_EMAIL,
      email_verified: true,
    })
    .firestore();

  const validSnapshot = {
    goldBarRate10g: 126650.0,
    silverBarRate1kg: 153611.0,
    mcxGoldBid: 121800.0,
    mcxGoldAsk: 121950.0,
    mcxGoldLtp: 121778.0,
    mcxGoldHigh: 123975.0,
    mcxGoldLow: 121424.0,
    mcxSilverBid: 148900.0,
    mcxSilverAsk: 148911.0,
    mcxSilverLtp: 147813.0,
    mcxSilverHigh: 153100.0,
    mcxSilverLow: 146868.0,
    spotGoldBid: 3537.83,
    spotGoldAsk: 3539.3,
    spotSilverBid: 41.22,
    spotSilverAsk: 41.24,
    spotInrBid: 92.66,
    spotInrAsk: 92.71,
    priceSource: "Vijay Bullion",
    statusMode: "LIVE_MARKET",
    serverTime: "14:22:05",
    isBroadcastOpen: true,
    isOfflineFeedActive: false,
    updatedAt: pastNow,
  };

  // Unauthenticated client cannot write or list, nor get arbitrary ID
  await assertFails(unauthDb.collection("live_rates").doc("current").set(validSnapshot));
  await assertFails(unauthDb.collection("live_rates").get());
  await assertFails(unauthDb.collection("live_rates").doc("other").get());

  // Signed-in client cannot write arbitrary docId or list collection
  await assertFails(aliceDb.collection("live_rates").doc("other").set(validSnapshot));
  await assertFails(aliceDb.collection("live_rates").get());

  // Signed-in client CAN publish valid bounded /live_rates/current snapshot (including 35-year higher bullion values)
  await assertSucceeds(
    aliceDb.collection("live_rates").doc("current").set({
      ...validSnapshot,
      goldBarRate10g: 2500000.0,
      silverBarRate1kg: 4500000.0,
    })
  );
  await assertSucceeds(aliceDb.collection("live_rates").doc("current").set(validSnapshot));

  // Unauthenticated Safari web client CAN read /live_rates/current
  await assertSucceeds(unauthDb.collection("live_rates").doc("current").get());

  // Out-of-bounds, future timestamp, or extra unknown keys fail
  await assertFails(
    aliceDb.collection("live_rates").doc("current").set({
      ...validSnapshot,
      goldBarRate10g: -50,
    })
  );
  await assertFails(
    aliceDb.collection("live_rates").doc("current").set({
      ...validSnapshot,
      goldBarRate10g: 6000000,
    })
  );
  await assertFails(
    aliceDb.collection("live_rates").doc("current").set({
      ...validSnapshot,
      updatedAt: new Date(Date.now() + 60000),
    })
  );
  await assertFails(
    aliceDb.collection("live_rates").doc("current").set({
      ...validSnapshot,
      unexpectedField: "hack",
    })
  );

  // Regular user cannot delete, Admin can delete
  await assertFails(aliceDb.collection("live_rates").doc("current").delete());
  await assertSucceeds(adminDb.collection("live_rates").doc("current").delete());
});

test("Deleted user tombstones (/deleted_users) prevent deleted accounts from recreating /user_accounts, /user_files, /app_installations, or /login_events", async () => {
  const now = new Date();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const adminDb = testEnv
    .authenticatedContext(ADMIN_UID, {
      email: ADMIN_EMAIL,
      email_verified: true,
    })
    .firestore();

  const tombstone = {
    accountId: "alice_revoked",
    username: "alice_revoked",
    deletedBy: ADMIN_EMAIL,
    reason: "Removed permanently by administrator",
    deletedAt: now,
  };

  // Non-admin cannot create or list tombstones
  await assertFails(aliceDb.collection("deleted_users").doc("alice_revoked").set(tombstone));
  await assertFails(aliceDb.collection("deleted_users").get());

  // Admin writes tombstone
  await assertSucceeds(adminDb.collection("deleted_users").doc("alice_revoked").set(tombstone));
  await assertSucceeds(aliceDb.collection("deleted_users").doc("alice_revoked").get());
  await assertSucceeds(adminDb.collection("deleted_users").get());

  // Non-admin cannot delete or alter tombstone
  await assertFails(aliceDb.collection("deleted_users").doc("alice_revoked").delete());

  // Once tombstoned, client writes across user collections are blocked
  await assertFails(
    aliceDb.collection("user_accounts").doc("alice_revoked").set({
      userId: "alice_revoked",
      fileName: "alice_revoked.txt",
      userTextFile: "User: alice_revoked",
      username: "alice_revoked",
      name: "Alice Revoked",
      email: "alice@example.com",
      phone: "9999999999",
      city: "Chennai",
      role: "Bullion Trader",
      pin4Digit: "1234",
      isDarkMode: true,
      isAppLockEnabled: false,
      isBiometricEnabled: false,
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertFails(
    aliceDb.collection("user_files").doc("alice_revoked").set({
      fileName: "alice_revoked.txt",
      userInfoText: "alice_revoked",
      fileContentText: "alice_revoked",
      username: "alice_revoked",
      name: "Alice Revoked",
      pin4Digit: "1234",
      city: "Chennai",
      role: "Bullion Trader",
      email: "alice@example.com",
      phone: "9999999999",
      themeMode: "Dark",
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertFails(
    aliceDb.collection("app_installations").doc("alice_revoked").set({
      username: "alice_revoked",
      versionCode: 2,
      versionName: "2.0.0",
      deviceModel: "Pixel 9",
      updatedAt: now,
    })
  );
  await assertFails(
    aliceDb.collection("login_events").doc("alice_revoked_evt").set({
      userId: "alice_revoked",
      username: "alice_revoked",
      name: "Alice Revoked",
      eventType: "USER SIGN-IN ALERT",
      savedTheme: "Dark",
      totalAccountsCount: 1,
      createdAt: now,
    })
  );

  // Admin can delete tombstone during cleanup
  await assertSucceeds(adminDb.collection("deleted_users").doc("alice_revoked").delete());
});

test("Admin can edit announcements in /announcements while non-admin updates and authorId tampering fail", async () => {
  const now = new Date();
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const adminDb = testEnv
    .authenticatedContext(ADMIN_UID, {
      email: ADMIN_EMAIL,
      email_verified: true,
    })
    .firestore();

  const noticeRef = adminDb.collection("announcements").doc("notice_edit_test");
  await assertSucceeds(
    noticeRef.set({
      authorId: ADMIN_UID,
      title: "Initial Bullion Notice",
      message: "Desk opens at 09:00 AM IST.",
      priority: "normal",
      isActive: true,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Admin update of editable fields succeeds
  await assertSucceeds(
    noticeRef.update({
      title: "Updated Bullion Notice",
      message: "Desk hours extended until 11:59 PM IST.",
      priority: "high",
      isActive: true,
      updatedAt: new Date(Date.now() + 1000),
    })
  );

  // Regular user cannot update or delete announcement
  await assertFails(
    aliceDb.collection("announcements").doc("notice_edit_test").update({
      title: "Tampered",
      updatedAt: new Date(Date.now() + 2000),
    })
  );
  await assertFails(aliceDb.collection("announcements").doc("notice_edit_test").delete());

  // Admin cannot mutate authorId
  await assertFails(
    noticeRef.update({
      authorId: ALICE_UID,
      title: "Invalid Author Change",
      updatedAt: new Date(Date.now() + 2000),
    })
  );

  await assertSucceeds(noticeRef.delete());
});

test("Client write to user_files/jashwanth and login_events succeeds for active user and is blocked once tombstoned in /deleted_users", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const adminDb = testEnv
    .authenticatedContext(ADMIN_UID, {
      email: ADMIN_EMAIL,
      email_verified: true,
    })
    .firestore();
  const now = new Date();

  await assertSucceeds(
    unauthDb.collection("user_files").doc("jashwanth").set({
      fileName: "jashwanth.txt",
      userInfoText: "FILE: jashwanth.txt | USERNAME: @jashwanth | PIN: 1234",
      fileContentText: "USERNAME: jashwanth",
      username: "jashwanth",
      name: "Jashwanth",
      pin4Digit: "1234",
      city: "Coimbatore",
      role: "Bullion Trader",
      email: "",
      phone: "",
      themeMode: "Dark Titanium Mode",
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    unauthDb.collection("login_events").doc("evt_jash_1").set({
      userId: "jashwanth",
      username: "jashwanth",
      name: "Jashwanth",
      eventType: "USER SIGN-IN ALERT",
      savedTheme: "Dark Titanium Mode",
      totalAccountsCount: 1,
      createdAt: now,
    })
  );

  await assertSucceeds(
    unauthDb.collection("login_events").doc("cFwYlEjM49D3GVGVsmvc").set({
      userId: "kmjashwanth01",
      username: "kmjashwanth01",
      name: "K.M. Jashwanth",
      eventType: "DATABASE INITIALIZED & USER TEXT FILES SYNCED",
      savedTheme: "Dark Titanium Mode",
      totalAccountsCount: 1,
      createdAt: now,
    })
  );

  await assertSucceeds(
    adminDb.collection("deleted_users").doc("jashwanth").set({
      accountId: "jashwanth",
      username: "jashwanth",
      deletedBy: ADMIN_EMAIL,
      reason: "Deleted by Admin",
      deletedAt: now,
    })
  );

  await assertFails(
    unauthDb.collection("user_files").doc("jashwanth").set({
      fileName: "jashwanth.txt",
      userInfoText: "FILE: jashwanth.txt | USERNAME: @jashwanth | PIN: 1234",
      fileContentText: "USERNAME: jashwanth",
      username: "jashwanth",
      name: "Jashwanth",
      pin4Digit: "1234",
      city: "Coimbatore",
      role: "Bullion Trader",
      email: "",
      phone: "",
      themeMode: "Dark Titanium Mode",
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertFails(
    unauthDb.collection("login_events").doc("evt_jash_2").set({
      userId: "jashwanth",
      username: "jashwanth",
      name: "Jashwanth",
      eventType: "USER SIGN-IN ALERT",
      savedTheme: "Dark Titanium Mode",
      totalAccountsCount: 1,
      createdAt: now,
    })
  );

  // Authorized Admin handles cannot be tombstoned in /deleted_users
  await assertFails(
    adminDb.collection("deleted_users").doc("kmjashwanth01").set({
      accountId: "kmjashwanth01",
      username: "kmjashwanth01",
      deletedBy: ADMIN_EMAIL,
      reason: "Accidental deletion",
      deletedAt: now,
    })
  );

  // Even if a protected admin handle had a legacy tombstone, unauthenticated startup login_events still succeed
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await context.firestore().collection("deleted_users").doc("kmjashwanth01").set({
      accountId: "kmjashwanth01",
      username: "kmjashwanth01",
      deletedBy: ADMIN_EMAIL,
      deletedAt: now,
    });
  });
  await assertSucceeds(
    unauthDb.collection("login_events").doc("2rTTtqiritmyz3f45uXS").set({
      userId: "kmjashwanth01",
      username: "kmjashwanth01",
      name: "K.M. Jashwanth",
      eventType: "DATABASE INITIALIZED & USER TEXT FILES SYNCED",
      savedTheme: "Dark Titanium Mode",
      totalAccountsCount: 1,
      createdAt: now,
    })
  );
  // Dot/special username never causes path evaluation errors in login_events
  await assertSucceeds(
    unauthDb.collection("login_events").doc("evt_dot_safe_1").set({
      userId: "trader",
      username: ".",
      name: "Trader",
      eventType: "USER SIGN-IN ALERT",
      savedTheme: "Dark Titanium Mode",
      totalAccountsCount: 1,
      createdAt: now,
    })
  );
});

test("daily_sessions: shared session get is allowed by valid date key, writes require auth and exact schema", async () => {
  const now = serverTimestamp();
  const dateKey = "2026-12-23";
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const userDb = testEnv.authenticatedContext("trader_uid_1", {
    email: "trader@example.com",
    email_verified: true,
  }).firestore();
  const adminDb = testEnv.authenticatedContext("admin_uid_1", {
    email: ADMIN_EMAIL,
    email_verified: true,
  }).firestore();

  const validSession = {
    sessionDateKey: dateKey,
    openRecordedAtMs: 1766460600000,
    gold999Open: 128620,
    silver1kgOpen: 152140,
    mcxGoldOpen: 125070,
    mcxSilverOpen: 150118,
    spotGoldOpen: 3637.58,
    spotSilverOpen: 42.66,
    spotInrOpen: 92.41,
    gold999PrevClose: 128200,
    silver1kgPrevClose: 151800,
    mcxGoldPrevClose: 124900,
    mcxSilverPrevClose: 149900,
    spotGoldPrevClose: 3628.0,
    spotSilverPrevClose: 42.4,
    spotInrPrevClose: 92.35,
    gold999High: 129100,
    gold999Low: 128100,
    silver1kgHigh: 153200,
    silver1kgLow: 151500,
    mcxGoldHigh: 125600,
    mcxGoldLow: 124800,
    mcxSilverHigh: 151000,
    mcxSilverLow: 149700,
    spotGoldHigh: 3648.0,
    spotGoldLow: 3625.0,
    spotSilverHigh: 43.1,
    spotSilverLow: 42.2,
    spotInrHigh: 92.6,
    spotInrLow: 92.25,
    updatedAt: now,
  };

  await assertFails(unauthDb.collection("daily_sessions").doc(dateKey).set(validSession));
  await assertSucceeds(userDb.collection("daily_sessions").doc(dateKey).set(validSession));
  await assertSucceeds(unauthDb.collection("daily_sessions").doc(dateKey).get());
  await assertFails(unauthDb.collection("daily_sessions").get());
  await assertFails(userDb.collection("daily_sessions").get());

  await assertFails(userDb.collection("daily_sessions").doc("bad-date").set({
    ...validSession,
    sessionDateKey: "bad-date",
  }));
  await assertFails(userDb.collection("daily_sessions").doc(dateKey).set({
    ...validSession,
    sessionDateKey: "2026-12-22",
  }));
  await assertFails(userDb.collection("daily_sessions").doc(dateKey).set({
    ...validSession,
    extraField: "nope",
  }));
  await assertFails(userDb.collection("daily_sessions").doc(dateKey).set({
    ...validSession,
    gold999High: 99999999,
  }));

  await assertFails(userDb.collection("daily_sessions").doc(dateKey).delete());
  await assertSucceeds(adminDb.collection("daily_sessions").doc(dateKey).delete());
});





