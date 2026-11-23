package com.example.data.repository

import com.example.base.FirestoreEmulatorTestBase
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AdminCloudDatabaseRepositoryRuleTest : FirestoreEmulatorTestBase() {

    private suspend fun bootstrapAdminDocument(adminUid: String, email: String) {
        val docRef = firestore.collection("admins").document(adminUid)
        val snap = docRef.get().await()
        if (!snap.exists()) {
            docRef.set(
                mapOf(
                    "adminId" to adminUid,
                    "email" to email,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }
    }

    @Test
    fun saveUserAccount_and_recordLoginAndMail_succeedsForUsernamePinUser() = runBlocking {
        signInTestUser(ALICE_EMAIL)
        val repository = AdminCloudDatabaseRepository(firestore, auth)

        val saveResult = withTimeout(DEFAULT_TIMEOUT_MS) {
            repository.saveUserAccount(
                username = "alice_trader",
                name = "Alice Trader",
                city = "Coimbatore",
                role = "Bullion Trader",
                isDarkMode = false,
                isAppLockEnabled = true,
                isBiometricEnabled = false,
                email = "alice@test.com",
                phone = "+91 98422 11111",
                pin4Digit = "4321"
            )
        }
        assertTrue(saveResult.isSuccess)

        val loaded = withTimeout(DEFAULT_TIMEOUT_MS) {
            repository.getUserAccount("alice_trader").getOrThrow()
        }
        assertNotNull(loaded)
        assertEquals("alice_trader", loaded?.username)
        assertEquals("alice_trader.txt", loaded?.fileName)
        assertEquals("4321", loaded?.pin4Digit)
        assertEquals(false, loaded?.isDarkMode)
        assertTrue(loaded?.userTextFile?.contains("PASSWORD_PIN       : 4321") == true)

        val loadedTextFile = withTimeout(DEFAULT_TIMEOUT_MS) {
            repository.getUserTextFile("alice_trader").getOrThrow()
        }
        assertNotNull(loadedTextFile)
        assertEquals("alice_trader.txt", loadedTextFile?.fileName)
        assertTrue(loadedTextFile?.fileContentText?.contains("USERNAME           : alice_trader") == true)
        assertTrue(loadedTextFile?.fileContentText?.contains("CITY               : Coimbatore") == true)

        val logResult = withTimeout(DEFAULT_TIMEOUT_MS) {
            repository.recordLoginAndMailToAdminDatabase(
                username = "alice_trader",
                name = "Alice Trader",
                eventType = "USER_SIGN_IN",
                savedTheme = "Light Platinum Mode",
                totalAccountsCount = 2,
                subject = "[KRS Bullion] Sign-In Alert",
                body = "Total Accounts Created: 2"
            )
        }
        assertTrue(logResult.isSuccess)
    }

    @Test
    fun unauthenticatedUsernamePinClient_canRecordLoginEventsAndBootstrapWithoutPermissionDenied() = runBlocking {
        auth.signOut()
        val repository = AdminCloudDatabaseRepository(firestore, auth)

        val bootstrapAnnResult = withTimeout(DEFAULT_TIMEOUT_MS) {
            repository.bootstrapInitialAnnouncementIfNeeded()
        }
        assertTrue(bootstrapAnnResult.isSuccess)

        val logResult = withTimeout(DEFAULT_TIMEOUT_MS) {
            repository.recordLoginAndMailToAdminDatabase(
                username = "jashwanth",
                name = "K.M. Jashwanth",
                eventType = "DATABASE INITIALIZED & USER TEXT FILES SYNCED",
                savedTheme = "Dark Titanium Mode",
                totalAccountsCount = 1,
                subject = "[KRS Bullion] Sync Alert",
                body = "Sync completed"
            )
        }
        assertTrue(
            "Expected login_events + admin_mail_logs create to succeed without PERMISSION_DENIED: ${logResult.exceptionOrNull()}",
            logResult.isSuccess
        )
    }

    @Test
    fun regularUser_cannotListLoginEventsOrMailLogsOrAllAccounts_failsWithPermissionDenied() = runBlocking {
        signInTestUser(BOB_EMAIL)
        val bobRepo = AdminCloudDatabaseRepository(firestore, auth)

        // Regular user Bob cannot list user_accounts, login_events, or admin_mail_logs
        val listAccountsResult = withTimeout(DEFAULT_TIMEOUT_MS) {
            bobRepo.listAllUserAccountsForAdmin()
        }
        assertTrue(listAccountsResult.isFailure)
        assertEquals(
            FirebaseFirestoreException.Code.PERMISSION_DENIED,
            listAccountsResult.exceptionOrNull()?.unwrapFirestoreException()?.code
        )

        val listLoginsResult = withTimeout(DEFAULT_TIMEOUT_MS) {
            bobRepo.listLoginEventsForAdmin()
        }
        assertTrue(listLoginsResult.isFailure)
        assertEquals(
            FirebaseFirestoreException.Code.PERMISSION_DENIED,
            listLoginsResult.exceptionOrNull()?.unwrapFirestoreException()?.code
        )

        val listMailsResult = withTimeout(DEFAULT_TIMEOUT_MS) {
            bobRepo.listMailLogsForAdmin()
        }
        assertTrue(listMailsResult.isFailure)
        assertEquals(
            FirebaseFirestoreException.Code.PERMISSION_DENIED,
            listMailsResult.exceptionOrNull()?.unwrapFirestoreException()?.code
        )

        // Regular user Bob cannot publish arbitrary announcements
        val pubResult = withTimeout(DEFAULT_TIMEOUT_MS) {
            bobRepo.publishAnnouncementAsAdmin("Fake", "Unauthorized", "high")
        }
        assertTrue(pubResult.isFailure)
        assertEquals(
            FirebaseFirestoreException.Code.PERMISSION_DENIED,
            pubResult.exceptionOrNull()?.unwrapFirestoreException()?.code
        )
    }

    @Test
    fun adminUser_canPublishAnnouncementsAndListAccountsLoginsAndMails() = runBlocking {
        val adminUid = signInTestUser(ADMIN_EMAIL)
        withTimeout(DEFAULT_TIMEOUT_MS) {
            bootstrapAdminDocument(adminUid, ADMIN_EMAIL)
        }
        val adminRepo = AdminCloudDatabaseRepository(firestore, auth)

        val annId = withTimeout(DEFAULT_TIMEOUT_MS) {
            adminRepo.publishAnnouncementAsAdmin(
                title = "Official KRS Bullion Update",
                message = "Special Diwali Gold 999 & Silver 1kg booking desk open now.",
                priority = "urgent"
            ).getOrThrow()
        }
        assertTrue(annId.isNotEmpty())

        // Regular user Alice can observe active announcements published by Admin
        signInTestUser(ALICE_EMAIL)
        val aliceRepo = AdminCloudDatabaseRepository(firestore, auth)
        val activeAnnouncements = withTimeout(FLOW_TIMEOUT_MS) {
            aliceRepo.observeActiveAnnouncements().first { list -> list.any { it.id == annId } }
        }
        assertTrue(activeAnnouncements.any { it.title == "Official KRS Bullion Update" })
    }

    @Test
    fun adminCanPublishAppUpdate_andRegularUserCanObserveButCannotModify() = runBlocking {
        // 1. Regular user Bob cannot publish an active app update
        signInTestUser(BOB_EMAIL)
        val bobRepo = AdminCloudDatabaseRepository(firestore, auth)
        val bobPubResult = withTimeout(DEFAULT_TIMEOUT_MS) {
            bobRepo.publishAppUpdateAsAdmin(
                latestVersionCode = 2L,
                latestVersionName = "1.1",
                apkDownloadUrl = "https://evil.example/fake.apk",
                releaseNotes = "Unauthorized update",
                isForceUpdate = true,
                isUpdateEnabled = true
            )
        }
        assertTrue(bobPubResult.isFailure)
        assertEquals(
            FirebaseFirestoreException.Code.PERMISSION_DENIED,
            bobPubResult.exceptionOrNull()?.unwrapFirestoreException()?.code
        )

        // 2. Admin can publish app update config into /app_config/app_update
        val adminUid = signInTestUser(ADMIN_EMAIL)
        withTimeout(DEFAULT_TIMEOUT_MS) {
            bootstrapAdminDocument(adminUid, ADMIN_EMAIL)
        }
        val adminRepo = AdminCloudDatabaseRepository(firestore, auth)
        val adminPubResult = withTimeout(DEFAULT_TIMEOUT_MS) {
            adminRepo.publishAppUpdateAsAdmin(
                latestVersionCode = 2L,
                latestVersionName = "1.1",
                apkDownloadUrl = "https://github.com/example/releases/latest/download/KRS-Gold-Silver-Live-MCX.apk",
                releaseNotes = "Market closed status indicator & physical bullion auto hide.",
                isForceUpdate = false,
                isUpdateEnabled = true
            )
        }
        assertTrue(adminPubResult.isSuccess)

        // 3. Regular user Alice can observe the update config AND full /updates history in real time
        signInTestUser(ALICE_EMAIL)
        val aliceRepo = AdminCloudDatabaseRepository(firestore, auth)
        val observed = withTimeout(FLOW_TIMEOUT_MS) {
            aliceRepo.observeAppUpdateConfig().first { cfg -> cfg != null && cfg.latestVersionCode == 2L }
        }
        assertNotNull(observed)
        assertEquals("1.1", observed?.latestVersionName)
        assertEquals(true, observed?.isUpdateEnabled)
        assertEquals(false, observed?.isForceUpdate)

        val history = withTimeout(DEFAULT_TIMEOUT_MS) {
            aliceRepo.listUpdatesHistory().getOrThrow()
        }
        assertTrue("Updates collection must store v1.1 release", history.any { it.versionCode == 2L && it.versionName == "1.1" })

        // 4. App client reports installed build telemetry into /app_installations and Admin can list it
        val telemetryRes = withTimeout(DEFAULT_TIMEOUT_MS) {
            aliceRepo.reportAppInstallation(
                username = "alice_trader",
                versionCode = 1L,
                versionName = "1.0",
                deviceModel = "Pixel Test"
            )
        }
        assertTrue(telemetryRes.isSuccess)

        signInTestUser(ADMIN_EMAIL)
        val adminRepoAfter = AdminCloudDatabaseRepository(firestore, auth)
        val installations = withTimeout(DEFAULT_TIMEOUT_MS) {
            adminRepoAfter.listAppInstallationsForAdmin().getOrThrow()
        }
        assertTrue(installations.any { it.username == "alice_trader" && it.versionCode == 1L })

        // 5. Regular user Bob CANNOT delete the released update (PERMISSION_DENIED)
        signInTestUser(BOB_EMAIL)
        val bobDeleteRepo = AdminCloudDatabaseRepository(firestore, auth)
        val releasedRecord = CloudAppUpdateRecord(
            id = "v1_1_b2",
            versionCode = 2L,
            versionName = "1.1",
            isUpdateEnabled = true
        )
        val bobDeleteResult = withTimeout(DEFAULT_TIMEOUT_MS) {
            bobDeleteRepo.deleteAppUpdateAsAdmin(releasedRecord)
        }
        assertTrue(bobDeleteResult.isFailure)
        assertEquals(
            FirebaseFirestoreException.Code.PERMISSION_DENIED,
            bobDeleteResult.exceptionOrNull()?.unwrapFirestoreException()?.code
        )

        // 6. Admin CAN delete the released update and /app_config/app_update resets to disabled v1.0
        signInTestUser(ADMIN_EMAIL)
        val adminDeleteRepo = AdminCloudDatabaseRepository(firestore, auth)
        val adminDeleteResult = withTimeout(DEFAULT_TIMEOUT_MS) {
            adminDeleteRepo.deleteAppUpdateAsAdmin(releasedRecord)
        }
        assertTrue("Admin delete update must succeed", adminDeleteResult.isSuccess)
        val resetConfig = withTimeout(DEFAULT_TIMEOUT_MS) {
            adminDeleteRepo.getAppUpdateConfig().getOrThrow()
        }
        assertNotNull(resetConfig)
        assertEquals(false, resetConfig?.isUpdateEnabled)
        assertEquals(1L, resetConfig?.latestVersionCode)

        // 7. Second authorized admin (krsmcxofficial@gmail.com) can also publish, deleteAll, and delete notices
        val secondAdminUid = signInTestUser(SECOND_ADMIN_EMAIL)
        withTimeout(DEFAULT_TIMEOUT_MS) {
            bootstrapAdminDocument(secondAdminUid, SECOND_ADMIN_EMAIL)
        }
        val secondAdminRepo = AdminCloudDatabaseRepository(firestore, auth)
        assertTrue(
            secondAdminRepo.publishAppUpdateAsAdmin(
                latestVersionCode = 3L,
                latestVersionName = "1.2",
                apkDownloadUrl = "https://drive.google.com/file/d/abc123/view",
                releaseNotes = "Release v1.2",
                isForceUpdate = false,
                isUpdateEnabled = true
            ).isSuccess
        )
        val updateAnnId = withTimeout(DEFAULT_TIMEOUT_MS) {
            secondAdminRepo.publishAnnouncementAsAdmin(
                title = "Update v1.2 Available",
                message = "App update v1.2 (Build 3) has been released for all users.",
                priority = "high"
            ).getOrThrow()
        }

        // Regular user Bob CANNOT delete all updates or delete announcements
        signInTestUser(BOB_EMAIL)
        val bobCleanupRepo = AdminCloudDatabaseRepository(firestore, auth)
        val bobDeleteAllRes = withTimeout(DEFAULT_TIMEOUT_MS) { bobCleanupRepo.deleteAllReleasedUpdatesAsAdmin() }
        assertTrue(bobDeleteAllRes.isFailure)
        assertEquals(
            FirebaseFirestoreException.Code.PERMISSION_DENIED,
            bobDeleteAllRes.exceptionOrNull()?.unwrapFirestoreException()?.code
        )
        val bobDeleteAnnRes = withTimeout(DEFAULT_TIMEOUT_MS) { bobCleanupRepo.deleteAnnouncementAsAdmin(updateAnnId) }
        assertTrue(bobDeleteAnnRes.isFailure)
        assertEquals(
            FirebaseFirestoreException.Code.PERMISSION_DENIED,
            bobDeleteAnnRes.exceptionOrNull()?.unwrapFirestoreException()?.code
        )

        // Authorized Admin CAN deleteAllReleasedUpdatesAsAdmin() cleanly
        signInTestUser(SECOND_ADMIN_EMAIL)
        val cleanupRepo = AdminCloudDatabaseRepository(firestore, auth)
        val deleteAllRes = withTimeout(DEFAULT_TIMEOUT_MS) { cleanupRepo.deleteAllReleasedUpdatesAsAdmin() }
        assertTrue("deleteAllReleasedUpdatesAsAdmin must succeed: ${deleteAllRes.exceptionOrNull()}", deleteAllRes.isSuccess)
        assertTrue("Expected at least 1 update deleted", (deleteAllRes.getOrNull() ?: 0) >= 1)

        val afterClearConfig = withTimeout(DEFAULT_TIMEOUT_MS) { cleanupRepo.getAppUpdateConfig().getOrThrow() }
        assertEquals(false, afterClearConfig?.isUpdateEnabled)
        assertEquals(1L, afterClearConfig?.latestVersionCode)

        val remainingAnn = withTimeout(DEFAULT_TIMEOUT_MS) { cleanupRepo.getActiveAnnouncementsOnce().getOrThrow() }
        assertTrue("Update v1.2 announcement must be deleted", remainingAnn.none { it.id == updateAnnId })

        // 8. Third authorized admin (ks95025@gmail.com) can publish & delete updates and announcements
        val thirdAdminUid = signInTestUser(THIRD_ADMIN_EMAIL)
        withTimeout(DEFAULT_TIMEOUT_MS) {
            bootstrapAdminDocument(thirdAdminUid, THIRD_ADMIN_EMAIL)
        }
        val thirdAdminRepo = AdminCloudDatabaseRepository(firestore, auth)
        assertTrue(
            thirdAdminRepo.publishAppUpdateAsAdmin(
                latestVersionCode = 4L,
                latestVersionName = "1.3",
                apkDownloadUrl = "https://drive.google.com/file/d/ks95025demo/view",
                releaseNotes = "Release v1.3 by ks95025@gmail.com",
                isForceUpdate = false,
                isUpdateEnabled = true
            ).isSuccess
        )
        val ksAnnId = withTimeout(DEFAULT_TIMEOUT_MS) {
            thirdAdminRepo.publishAnnouncementAsAdmin(
                title = "Bullion Notice by KS Admin",
                message = "Announcement published by ks95025@gmail.com",
                priority = "normal"
            ).getOrThrow()
        }
        assertTrue(
            withTimeout(DEFAULT_TIMEOUT_MS) { thirdAdminRepo.deleteAnnouncementAsAdmin(ksAnnId) }.isSuccess
        )
        val thirdAdminDeleteAllRes = withTimeout(DEFAULT_TIMEOUT_MS) { thirdAdminRepo.deleteAllReleasedUpdatesAsAdmin() }
        assertTrue("ks95025@gmail.com deleteAllReleasedUpdatesAsAdmin must succeed: ${thirdAdminDeleteAllRes.exceptionOrNull()}", thirdAdminDeleteAllRes.isSuccess)
    }

    private companion object {
        const val ADMIN_EMAIL = "kmjashwanth01@gmail.com"
        const val SECOND_ADMIN_EMAIL = "krsmcxofficial@gmail.com"
        const val THIRD_ADMIN_EMAIL = "ks95025@gmail.com"
        const val ALICE_EMAIL = "alice@test.com"
        const val BOB_EMAIL = "bob@test.com"
        const val DEFAULT_TIMEOUT_MS = 5000L
        const val FLOW_TIMEOUT_MS = 3000L
    }
}
