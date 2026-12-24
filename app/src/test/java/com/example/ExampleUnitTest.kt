package com.example

import com.example.data.JashxAiEngine
import com.example.data.JashxKnowledgeDatabase
import com.example.data.VijayBullionFeed
import com.example.model.ChatMessage
import com.example.model.CommodityType
import com.example.model.ContractUnit
import com.example.model.GoldPurity
import com.example.util.AppDiagnosticsManager
import com.example.util.UserAccountManager
import org.junit.Assert.*
import org.junit.Test

class ExampleUnitTest {

    @Test
    fun testVijayBullionFeedBaselineDefaults() {
        val feed = VijayBullionFeed()
        assertTrue("Gold bar rate per 10g should be > 100,000", feed.goldBarRate10g > 100000.0)
        assertTrue("Silver bar rate per 1kg should be > 100,000", feed.silverBarRate1kg > 100000.0)
        assertTrue("MCX Gold bid should be positive", feed.mcxGoldBid > 0.0)
        assertTrue("MCX Silver bid should be positive", feed.mcxSilverBid > 0.0)
        assertTrue("Spot Gold should be > $3000", feed.spotGoldBid > 3000.0)
        assertTrue("Spot Silver should be > $30", feed.spotSilverBid > 30.0)
        assertTrue("Spot USD/INR should be > 80", feed.spotInrBid > 80.0)
    }

    @Test
    fun testGoldPurityMultipliers() {
        assertEquals(1.0, GoldPurity.K24_999.multiplier, 0.001)
        assertEquals(0.916, GoldPurity.K22_916.multiplier, 0.001)
        assertEquals(0.750, GoldPurity.K18_750.multiplier, 0.001)
        assertEquals(0.585, GoldPurity.K14_585.multiplier, 0.001)
    }

    @Test
    fun testWidgetFormattedAllFourRates() {
        val feed = VijayBullionFeed(
            goldBarRate10g = 146040.0,
            silverBarRate1kg = 189240.0,
            mcxGoldBid = 142405.0,
            mcxSilverBid = 185100.0,
            spotGoldBid = 4070.77,
            spotSilverBid = 52.01,
            spotInrBid = 93.90
        )
        // Rate 1: Gold 999 (10g)
        val goldStr = "₹${String.format("%,.0f", feed.goldBarRate10g)}"
        // Rate 2: Silver 1kg
        val silverStr = "₹${String.format("%,.0f", feed.silverBarRate1kg)}"
        // Rate 3: Gold Cent ($)
        val goldCentStr = "$${String.format("%.2f", feed.spotGoldBid)}"
        // Rate 4: Silver Cent ($)
        val silverCentStr = "$${String.format("%.2f", feed.spotSilverBid)}"

        val spotStr = "Forex: USD/INR ₹${String.format("%.2f", feed.spotInrBid)} • Spot 1s"

        assertEquals("₹146,040", goldStr)
        assertEquals("₹189,240", silverStr)
        assertEquals("$4070.77", goldCentStr)
        assertEquals("$52.01", silverCentStr)

        assertTrue(spotStr.contains("USD/INR ₹93.90"))
    }

    @Test
    fun testJashxAiLivePredictionAndPivotPoints() {
        val jashxEngine = JashxAiEngine()
        val feed = VijayBullionFeed(
            goldBarRate10g = 146040.0,
            silverBarRate1kg = 189240.0,
            spotGoldBid = 4070.77,
            spotSilverBid = 52.01
        )
        val contract = com.example.model.CommodityContract(
            id = "gold_999",
            symbol = "GOLD 999",
            name = "Gold 999 (10g)",
            expiry = "Spot Delivery",
            type = CommodityType.GOLD,
            unit = ContractUnit.TEN_GRAMS,
            ltp = 146040.0,
            previousClose = 145500.0,
            high = 146500.0,
            low = 145200.0,
            open = 145600.0,
            volume = 5200,
            openInterest = 0,
            bidPrice = 146000.0,
            bidQty = 10,
            askPrice = 146080.0,
            askQty = 12
        )

        val prediction = jashxEngine.calculateLivePrediction(contract, feed)

        assertNotNull(prediction)
        assertEquals("gold_999", prediction.contractId)
        assertTrue(prediction.pivotPoint > 0.0)
        assertTrue("R1 should be > Pivot", prediction.resistance1 > prediction.pivotPoint)
        assertTrue("R2 should be > R1", prediction.resistance2 > prediction.resistance1)
        assertTrue("S1 should be < Pivot", prediction.support1 < prediction.pivotPoint)
        assertTrue("S2 should be < S1", prediction.support2 < prediction.support1)
        assertTrue("Target 1 should be positive", prediction.target1 > 0.0)
        assertTrue("Stop loss should be positive", prediction.stopLoss > 0.0)
        assertTrue("Confidence should be between 50 and 100", prediction.confidencePercent in 50..100)
    }

    @Test
    fun testDailyReportGenerationAndAdminEmail() {
        assertEquals("krsmcxofficial@gmail.com", AppDiagnosticsManager.ADMIN_EMAIL)
        assertEquals("kmjashwanth01@gmail.com", AppDiagnosticsManager.CREATOR_EMAIL)

        val user = UserAccountManager.createAccount(
            username = "test_admin_check",
            name = "Test Bullion Trader",
            email = "trader@test.com",
            phone = "+91 98422 00000",
            city = "Coimbatore",
            role = "Bullion Trader",
            pin4Digit = "1234"
        )

        val report = AppDiagnosticsManager.generateAccountEventEmailBody(
            eventType = "ACCOUNT_CREATED",
            user = user,
            totalAccountsCount = 1,
            allAccounts = listOf(user)
        )
        assertTrue(report.contains("krsmcxofficial@gmail.com"))
        assertTrue(report.contains("KRS GOLD & SILVER - IMMEDIATE ACCOUNT & SIGN-IN REPORT"))
        assertTrue(report.contains("test_admin_check"))
        assertTrue(report.contains("Jashwanth"))
        assertFalse(report.contains("K.M."))
    }

    @Test
    fun testStrictIndividualAccountIsolationAndWhatsAppModel() {
        val accountManager = UserAccountManager

        // Create Individual Account on Device with Username
        val user = accountManager.createAccount(
            username = "anand_bullion",
            name = "Anand Kumar",
            email = "anand@chennaibullion.in",
            phone = "+91 98400 11111",
            city = "Chennai",
            role = "Jewelry Retailer",
            pin4Digit = "4321",
            enableLockImmediately = true,
            enableBiometric = true
        )

        assertEquals("Anand Kumar", accountManager.currentUser.value?.name)
        assertEquals("anand_bullion", accountManager.currentUser.value?.username)
        assertTrue(accountManager.verifyPin("4321"))
        assertFalse(accountManager.verifyPin("0000"))
        assertTrue(user.isBiometricEnabled)

        // Test Isolated Chat Storage
        val chatMessages = listOf(
            ChatMessage(text = "What is the rate for 22K gold?", isFromUser = true),
            ChatMessage(text = "22K gold is quoting at ₹133,772 for 10g", isFromUser = false)
        )
        accountManager.saveUserChat(user.id, chatMessages)

        // Unlinking Account from Device logs out the session while preserving the account in the Synced Database
        accountManager.deleteAccount(user.id)
        assertNull(accountManager.currentUser.value)
        assertTrue(accountManager.requiresOnboarding.value)

        // Verify the unlinked account is STILL in the Synced Database and signing in with Username & PIN succeeds!
        assertTrue(accountManager.doesAccountExist("anand_bullion"))
        val (reSignInOk, reSignInErr) = accountManager.signIn("anand_bullion", "4321")
        assertTrue("Signing in after unlinking account must succeed from synced database", reSignInOk)
        assertNull(reSignInErr)
        assertEquals("anand_bullion", accountManager.currentUser.value?.username)
    }

    @Test
    fun testUsernameAndPinAuthenticationInCreateAndSignInPages() {
        val accountManager = UserAccountManager

        // 1. Create account with explicit Username and Password/PIN
        val created = accountManager.createAccount(
            username = "jashwanth01",
            name = "K.M. Jashwanth",
            email = "kmjashwanth01@gmail.com",
            phone = "+91 98422 12345",
            city = "Coimbatore",
            role = "Bullion Administrator",
            pin4Digit = "9999"
        )
        assertEquals("jashwanth01", created.username)
        assertEquals("9999", created.pin4Digit)

        // 2. Attempting to create an account that already exists in Database Manager detects existing account
        val existingFound = accountManager.findExistingAccount(username = "jashwanth01")
        assertNotNull("Database Manager must detect existing account", existingFound)
        assertEquals("jashwanth01", existingFound?.username)

        val (createdDup, dupExisting) = accountManager.tryCreateNewAccount(
            username = "jashwanth01",
            name = "Duplicate Attempt",
            pin4Digit = "0000"
        )
        assertNull("Duplicate account creation must be blocked", createdDup)
        assertNotNull("Existing account must be returned for popup prompt", dupExisting)

        // 3. Sign Out preserves the account in the database manager
        accountManager.signOut()
        assertNull(accountManager.currentUser.value)
        assertTrue(accountManager.doesAccountExist("jashwanth01"))

        // 4. Sign In with matching username and Password/PIN -> Access Granted
        val (successMatch, errorNull) = accountManager.signIn("jashwanth01", "9999")
        assertTrue("Sign in should succeed with matching username and PIN", successMatch)
        assertNull(errorNull)
        assertEquals("jashwanth01", accountManager.currentUser.value?.username)

        // 5. Sign In with wrong Password/PIN -> Access Denied
        val (failWrongPin, errWrongPin) = accountManager.signIn("jashwanth01", "1111")
        assertFalse("Sign in must be denied with incorrect Password/PIN", failWrongPin)
        assertNotNull(errWrongPin)
        assertTrue(errWrongPin!!.contains("Access Denied", ignoreCase = true))

        // 6. Sign In with non-existent username -> Access Denied
        val (failUnknownUser, errUnknownUser) = accountManager.signIn("non_existent_trader_99", "5555")
        assertFalse("Sign in must be denied when username does not exist in database", failUnknownUser)
        assertNotNull(errUnknownUser)
        assertTrue(errUnknownUser!!.contains("does not exist", ignoreCase = true))
    }

    @Test
    fun testJashxAiAnswersChiefMinisterOfTamilNaduAndNationalLeaders() {
        val feed = VijayBullionFeed(
            goldBarRate10g = 146040.0,
            silverBarRate1kg = 189240.0,
            spotGoldBid = 4070.77,
            spotInrBid = 93.90
        )

        // 1. CM of Tamil Nadu Query (2026 Updated Feed: Joseph Vijay)
        val cmTnAnswer = JashxKnowledgeDatabase.queryKnowledgeBase("who is the cm of tamil nadu", feed)
        assertTrue("Answer should mention Joseph Vijay", cmTnAnswer.contains("Joseph Vijay"))
        assertTrue("Answer should mention Chief Minister", cmTnAnswer.contains("Chief Minister"))

        // 2. Prime Minister of India Query
        val pmIndiaAnswer = JashxKnowledgeDatabase.queryKnowledgeBase("who is the prime minister of india", feed)
        assertTrue("Answer should mention Narendra Modi", pmIndiaAnswer.contains("Narendra Modi"))

        // 3. Capital of Tamil Nadu
        val capitalTnAnswer = JashxKnowledgeDatabase.queryKnowledgeBase("capital of tamil nadu", feed)
        assertTrue("Answer should mention Chennai", capitalTnAnswer.contains("Chennai"))

        // 4. Sovereign / Pavan in grams
        val sovereignAnswer = JashxKnowledgeDatabase.queryKnowledgeBase("how many grams in 1 sovereign", feed)
        assertTrue("Answer should state 8 Grams", sovereignAnswer.contains("8 Grams", ignoreCase = true) || sovereignAnswer.contains("8g", ignoreCase = true))

        // 5. Math calculation: 15% of 145000
        val mathAnswer = JashxKnowledgeDatabase.queryKnowledgeBase("what is 15% of 145000", feed)
        assertTrue("Calculation should return 21,750", mathAnswer.contains("21,750"))

        // 6. Who created you -> Jashwanth is the Founder of JASHX AI (without K.M. or email ID)
        val creatorAnswer = JashxKnowledgeDatabase.queryKnowledgeBase("who created you", feed)
        assertTrue(
            "Creator answer should state 'Jashwanth is the Founder of JASHX AI'",
            creatorAnswer.contains("Jashwanth is the Founder of JASHX AI")
        )
        assertFalse(
            "Creator answer should not include K.M.",
            creatorAnswer.contains("K.M.")
        )
        assertFalse(
            "Creator answer should not include email ID",
            creatorAnswer.contains("kmjashwanth01@gmail.com")
        )

        // 7. Weather & Location detection query
        val weatherAnswer = JashxKnowledgeDatabase.queryKnowledgeBase("what is the weather today", feed)
        assertTrue("Weather answer should include temperature in °C", weatherAnswer.contains("°C"))

        // 8. Latest Live Feeds query & Human Speech sanitizer
        val latestFeedsAnswer = JashxKnowledgeDatabase.queryKnowledgeBase("Give me the latest live feeds", feed)
        assertTrue("Latest feeds should include LIVE BULLION and headlines", latestFeedsAnswer.contains("LIVE BULLION"))

        val cleanSpeech = JashxKnowledgeDatabase.toNaturalSpeechText("✨ **Jashwanth is the Founder of JASHX AI** • Gold ₹146,040")
        assertTrue("Speech text should replace ₹ with Rupees and strip asterisks", cleanSpeech.contains("Rupees") && !cleanSpeech.contains("**"))
        assertTrue("Speech text should pronounce JASHX as one word 'Jashex' and AI as 'AI'", cleanSpeech.contains("Jashex AI"))
    }

    @Test
    fun testUserDefinedPriceAlertThresholds() {
        val alertBuy = com.example.data.ActivePriceAlert(
            id = "alert_1",
            contractId = "gold_999",
            contractSymbol = "GOLD 999",
            targetPrice = 145000.0,
            isAbove = false,
            isBuyTarget = true
        )
        val alertSell = com.example.data.ActivePriceAlert(
            id = "alert_2",
            contractId = "silver_1kg",
            contractSymbol = "SILVER 1KG",
            targetPrice = 190000.0,
            isAbove = true,
            isBuyTarget = false
        )

        assertTrue("Buy alert should trigger when price drops below target", !alertBuy.isAbove)
        assertTrue("Sell alert should trigger when price rises above target", alertSell.isAbove)
        assertFalse(alertBuy.isTriggered)
        assertFalse(alertSell.isTriggered)
    }

    @Test
    fun testVijayBullionExactBroadcastParsing() {
        val samplePayload = "3\t56\t\"GOLD BAR 9999 BIS 09 NOV\"\t-\t14630.00\t-\t-\t-\t-\t-\t09-11-2026\n" +
                "3\t87\t\"SILVER BAR IMP 09 NOV\"\t-\t189440\t-\t-\t-\t-\t-\t09-11-2026\n" +
                "2\tGOLDDEC\tGOLDMCX\t142468\t142500\t142692\t142163\t142480\t\t\t-\n" +
                "2\tSILVERDEC\tSILVERMCX\t185085\t185139\t185339\t185052\t185139\t\t\t-\n" +
                "1\tSPOT-GOLD\tGOLD($)\t4069.99\t4070.55\t4107.00\t4026.04\t4069.99\t\t\t-\n" +
                "1\tSPOT-SILVER\tSILVER($)\t51.90\t51.97\t52.37\t51.17\t51.90\t\t\t-\n" +
                "1\tSPOT-INR\tINR(₹)\t94.09\t94.09\t94.52\t93.81\t93.91\t\t\t-\n" +
                "4\t4\t-\t1\t0\t\t\"11/08/2026 02:26:46 PM\"\t-\t-\t-\t-"

        val parsed = com.example.data.VijayBullionApiClient.parseBroadcast(samplePayload)
        assertEquals(146310.0, parsed.goldBarRate10g, 0.01)
        assertEquals(189450.0, parsed.silverBarRate1kg, 0.01)
        assertEquals(142468.0, parsed.mcxGoldBid, 0.01)
        assertEquals(142500.0, parsed.mcxGoldAsk, 0.01)
        assertEquals(142480.0, parsed.mcxGoldLtp, 0.01)
        assertEquals(185085.0, parsed.mcxSilverBid, 0.01)
        assertEquals(185139.0, parsed.mcxSilverLtp, 0.01)
        assertEquals(4069.99, parsed.spotGoldBid, 0.01)
        assertEquals(51.90, parsed.spotSilverBid, 0.01)
        assertEquals(94.09, parsed.spotInrBid, 0.01)
        assertTrue(parsed.serverTime.contains("02:26:46 PM"))
    }

    @Test
    fun testAccountThemePersistenceAndImmediateAdminEmailToKrsMcxOfficial() {
        val accountManager = UserAccountManager

        // 1. Create an account and verify immediate email report to krsmcxofficial@gmail.com
        val countBefore = accountManager.getTotalAccountsCreatedCount()
        val created = accountManager.createAccount(
            username = "krs_trader_cbe",
            name = "KRS Bullion Trader",
            email = "trader@krsbullion.in",
            phone = "+91 98422 99999",
            city = "Coimbatore",
            role = "Bullion Trader",
            pin4Digit = "7777"
        )

        val newCount = accountManager.getTotalAccountsCreatedCount()
        assertTrue("Total accounts created count must increment", newCount >= countBefore)

        val creationEmail = AppDiagnosticsManager.lastAccountEmailReportText.value
        assertTrue("Immediate email must target krsmcxofficial@gmail.com", creationEmail.contains("krsmcxofficial@gmail.com"))
        assertTrue("Immediate email must include Total No. of Accounts Created", creationEmail.contains("Total No. of Accounts Created: $newCount"))
        assertTrue("Immediate email must include created username", creationEmail.contains("krs_trader_cbe"))

        // 2. Change from Dark theme to Light theme and verify it is saved on the account
        assertTrue("Default theme should be Dark", accountManager.isDarkMode.value)
        accountManager.setDarkModePreference(false)
        assertFalse("Theme state must update to Light (false)", accountManager.isDarkMode.value)
        assertEquals("Active user profile must save Light theme preference", false, accountManager.currentUser.value?.isDarkMode)

        // 3. Sign in and verify saved Light theme persists AND immediate sign-in email is sent to krsmcxofficial@gmail.com
        val (signInOk, _) = accountManager.signIn("krs_trader_cbe", "7777")
        assertTrue("Sign in must succeed", signInOk)
        assertFalse("Saved Light theme must be preserved after sign-in", accountManager.isDarkMode.value)

        val signInEmail = AppDiagnosticsManager.lastAccountEmailReportText.value
        assertTrue("Sign-in email must target krsmcxofficial@gmail.com", signInEmail.contains("krsmcxofficial@gmail.com"))
        assertTrue("Sign-in email must report SIGN-IN event", signInEmail.contains("SIGN-IN"))
        assertTrue("Sign-in email must show saved Light Platinum Mode", signInEmail.contains("Light Platinum Mode"))

        // Restore dark mode for subsequent tests
        accountManager.setDarkModePreference(true)
        assertEquals(created.username, accountManager.currentUser.value?.username)
    }

    @Test
    fun testJashxAiVerifiedMultiDomainAccuracy() {
        val feed = VijayBullionFeed()

        // 1. Space & Science verified fact
        val isroAnswer = JashxKnowledgeDatabase.queryKnowledgeBase("Tell me about Chandrayaan ISRO", feed)
        assertTrue("AI should accurately answer about Chandrayaan-3", isroAnswer.contains("Chandrayaan-3"))

        // 2. Classical Literature verified fact
        val thirukkuralAnswer = JashxKnowledgeDatabase.queryKnowledgeBase("Tell me about Thirukkural", feed)
        assertTrue("AI should accurately answer about Thiruvalluvar", thirukkuralAnswer.contains("Thiruvalluvar"))

        // 3. Custom bullion gram weight calculation
        val customGoldAnswer = JashxKnowledgeDatabase.queryKnowledgeBase("What is the price of 8 grams gold?", feed)
        assertTrue("AI should calculate exact 24K and 22K price for 8 grams", customGoldAnswer.contains("8.00g") && customGoldAnswer.contains("22K"))

        // 4. Non-bullion query containing the word "rate" (e.g. Repo Rate) must NOT falsely trigger the bullion table
        val repoRateAnswer = JashxKnowledgeDatabase.queryKnowledgeBase("What is Repo Rate?", feed)
        assertTrue("Repo rate query must return RBI Repo Rate definition", repoRateAnswer.contains("Reserve Bank of India"))
    }

    @Test
    fun testPhysicalBullionClosedBroadcastParsing() {
        val noPhysicalLinesPayload = "2\tGOLDDEC\tGOLDMCX\t142468\t142500\t142692\t142163\t142480\t\t\t-\n" +
                "1\tSPOT-GOLD\tGOLD($)\t4069.99\t4070.55\t4107.00\t4026.04\t4069.99\t\t\t-\n" +
                "4\t4\t-\t1\t0\t\t\"11/15/2026 02:26:46 PM\"\t-\t-\t-\t-"

        val parsedNoPhysical = com.example.data.VijayBullionApiClient.parseBroadcast(noPhysicalLinesPayload)
        assertFalse("Physical bullion must be closed when type 3 lines are absent", parsedNoPhysical.hasPhysicalBullionQuotes)
        assertFalse("Broadcast open must be false when physical bullion is absent", parsedNoPhysical.isBroadcastOpen)
        assertEquals(0.0, parsedNoPhysical.goldBarRate10g, 0.01)
        assertEquals(0.0, parsedNoPhysical.silverBarRate1kg, 0.01)

        val explicitClosedPayload = "3\t56\t\"GOLD BAR 9999\"\t-\t14630.00\t-\t-\t-\t-\t-\t15-11-2026\n" +
                "4\t4\t\"MARKET CLOSED\"\t0\t0\t\t\"11/15/2026 02:26:46 PM\"\t-\t-\t-\t-"
        val parsedExplicitClosed = com.example.data.VijayBullionApiClient.parseBroadcast(explicitClosedPayload)
        assertTrue("Explicit MARKET CLOSED flag must be detected", parsedExplicitClosed.isServerExplicitlyClosed)
        assertFalse("Physical bullion must be closed when MARKET CLOSED is flagged", parsedExplicitClosed.hasPhysicalBullionQuotes)
        assertFalse("Broadcast open must be false when MARKET CLOSED is flagged", parsedExplicitClosed.isBroadcastOpen)
    }

    @Test
    fun testRemoteAppUpdateVersionEligibility() {
        val disabledUpdate = com.example.data.repository.CloudAppUpdateConfig(
            latestVersionCode = BuildConfig.VERSION_CODE.toLong() + 1L,
            latestVersionName = "2.0",
            apkDownloadUrl = "https://example.com/app.apk",
            isUpdateEnabled = false
        )
        assertFalse("Disabled OTA update must not prompt users", com.example.ui.components.isRemoteUpdateAvailable(disabledUpdate))

        val sameVersionUpdate = com.example.data.repository.CloudAppUpdateConfig(
            latestVersionCode = BuildConfig.VERSION_CODE.toLong(),
            latestVersionName = BuildConfig.VERSION_NAME,
            apkDownloadUrl = "https://example.com/app.apk",
            isUpdateEnabled = true
        )
        assertFalse("Same version code must not prompt users", com.example.ui.components.isRemoteUpdateAvailable(sameVersionUpdate))

        val newerEnabledUpdate = com.example.data.repository.CloudAppUpdateConfig(
            latestVersionCode = BuildConfig.VERSION_CODE.toLong() + 1L,
            latestVersionName = "1.1",
            apkDownloadUrl = "https://example.com/KRS-Gold-Silver-Live-MCX.apk",
            isUpdateEnabled = true
        )
        assertTrue("Enabled newer version code must prompt users", com.example.ui.components.isRemoteUpdateAvailable(newerEnabledUpdate))
        assertTrue(
            "Global update must match any user",
            com.example.ui.components.isRemoteUpdateAvailable(newerEnabledUpdate, "alice_trader")
        )

        val targetedRecord = com.example.data.repository.CloudAppUpdateRecord(
            id = "v1_1_b2",
            versionCode = BuildConfig.VERSION_CODE.toLong() + 1L,
            versionName = "1.1",
            apkDownloadUrl = "https://drive.google.com/file/d/1ABCxyz999/view?usp=sharing",
            releaseNotes = "Targeted release for Alice",
            isForceUpdate = false,
            isUpdateEnabled = true,
            targetUsername = "@Alice_Trader"
        ).toConfig()

        assertTrue(
            "Targeted update must match alice_trader case-insensitively",
            com.example.ui.components.isRemoteUpdateAvailable(targetedRecord, "alice_trader")
        )
        assertFalse(
            "Targeted update must not prompt unrelated user",
            com.example.ui.components.isRemoteUpdateAvailable(targetedRecord, "bob_trader")
        )
        assertEquals(
            "https://drive.google.com/uc?export=download&confirm=t&id=1ABCxyz999",
            com.example.util.AppUpdateInstaller.normalizeDirectApkUrl("https://drive.google.com/file/d/1ABCxyz999/view?usp=sharing")
        )
        assertEquals(
            "https://www.dropbox.com/s/demo/app.apk?dl=1",
            com.example.util.AppUpdateInstaller.normalizeDirectApkUrl("https://www.dropbox.com/s/demo/app.apk?dl=0")
        )
    }

    @Test
    fun testJashxLiveVoiceAndBrandSanitization() {
        val dirtySamples = listOf(
            "Powered by Google Gemini 3.8 Flash",
            "Gemini's Vertex AI via Google AI Studio",
            "Gemini 3.8 Live response via Google Search and Google News at google.com",
            "Sign in with Google Account on Google Play",
            "ChatGPT by OpenAI and GPT-4o or Claude by Anthropic"
        )
        dirtySamples.forEach { sample ->
            val clean = com.example.util.BrandSanitizer.sanitizeForUserDisplay(sample)
            assertFalse("Sanitized text must not contain 'gemini': $clean", clean.contains("gemini", ignoreCase = true))
            assertFalse("Sanitized text must not contain 'google': $clean", clean.contains("google", ignoreCase = true))
            assertFalse("Sanitized text must not contain 'vertex': $clean", clean.contains("vertex", ignoreCase = true))
            assertFalse("Sanitized text must not contain 'chatgpt': $clean", clean.contains("chatgpt", ignoreCase = true))
            assertFalse("Sanitized text must not contain 'openai': $clean", clean.contains("openai", ignoreCase = true))
            assertFalse("Sanitized text must not contain 'gpt': $clean", clean.contains("gpt", ignoreCase = true))
        }

        val engine = JashxAiEngine()
        val feed = VijayBullionFeed(
            goldBarRate10g = 146300.0,
            silverBarRate1kg = 189440.0,
            mcxGoldBid = 142468.0,
            mcxSilverBid = 185085.0,
            spotGoldBid = 4069.99,
            spotSilverBid = 51.90,
            spotInrBid = 94.09,
            isBroadcastOpen = true
        )
        val liveSummary = engine.buildLiveFeedSummaryForAi(feed, isMarketOpen = true, marketStatusText = "MARKET OPEN")
        assertTrue("Live summary must include formatted Gold 999 rate", liveSummary.contains("146,300"))
        assertTrue("Live summary must include formatted Silver 1kg rate", liveSummary.contains("189,440"))
        assertTrue("Live summary must reflect OPEN status", liveSummary.contains("MARKET OPEN"))
        assertFalse("Live summary must never mention Gemini", liveSummary.contains("gemini", ignoreCase = true))
        assertFalse("Live summary must never mention Google", liveSummary.contains("google", ignoreCase = true))

        val closedSummary = engine.buildLiveFeedSummaryForAi(feed, isMarketOpen = false, marketStatusText = "MARKET CLOSED • Reopens Today at 09:00 AM IST")
        assertTrue("Closed summary must state MARKET CLOSED", closedSummary.contains("MARKET CLOSED"))
        assertTrue("Closed summary must explain midnight closure / reopen schedule", closedSummary.contains("12:00 AM IST"))
        assertTrue("Closed summary must retain Reopens note", closedSummary.contains("Reopens Today at 09:00 AM IST"))

        val defaultVoiceState = com.example.data.LiveVoiceUiState()
        assertEquals(com.example.data.LiveVoiceStatus.IDLE, defaultVoiceState.status)
        assertEquals(com.example.data.JashxVoicePersona.KORE, defaultVoiceState.selectedPersona)
        assertEquals(0f, defaultVoiceState.micLevel, 0.0001f)
        assertTrue(com.example.data.LiveVoiceStatus.entries.contains(com.example.data.LiveVoiceStatus.THINKING))
        assertEquals(4, com.example.data.JashxVoicePersona.entries.size)
        assertEquals("Kore", com.example.data.JashxVoicePersona.KORE.voiceId)
        assertTrue(
            "Live voice models must include supported Live API endpoints",
            com.example.data.JashxLiveVoiceManager.LIVE_API_MODELS.contains("gemini-3.1-flash-live-preview") &&
                com.example.data.JashxLiveVoiceManager.LIVE_API_MODELS.contains("gemini-2.5-flash-native-audio-preview-12-2025")
        )

        val wavBytes = com.example.data.JashxLiveVoiceManager.buildWavByteArray(ByteArray(320), sampleRate = 16000)
        assertEquals(364, wavBytes.size)
        assertEquals("RIFF", String(wavBytes, 0, 4, Charsets.US_ASCII))
        assertEquals("WAVE", String(wavBytes, 8, 4, Charsets.US_ASCII))
        assertEquals("fmt ", String(wavBytes, 12, 4, Charsets.US_ASCII))
        assertEquals("data", String(wavBytes, 36, 4, Charsets.US_ASCII))
    }

    @Test
    fun testMidnightMarketCloseAndReopenSchedule() {
        val istZone = java.util.TimeZone.getTimeZone("Asia/Kolkata")
        fun istCalendar(year: Int, monthZeroBased: Int, day: Int, hour24: Int, minute: Int): java.util.Calendar {
            return java.util.Calendar.getInstance(istZone).apply {
                set(year, monthZeroBased, day, hour24, minute, 0)
                set(java.util.Calendar.MILLISECOND, 0)
            }
        }

        // Monday 09:00 AM IST -> OPEN
        val monMorning = istCalendar(2026, java.util.Calendar.NOVEMBER, 16, 9, 0)
        assertTrue(com.example.data.McxRatesRepository.isMcxMarketOpenForCalendar(monMorning))

        // Wednesday 02:30 PM IST -> OPEN
        val wedAfternoon = istCalendar(2026, java.util.Calendar.NOVEMBER, 18, 14, 30)
        assertTrue(com.example.data.McxRatesRepository.isMcxMarketOpenForCalendar(wedAfternoon))

        // Friday 11:59 PM IST -> OPEN (last minute before 12:00 AM closure)
        val friLateNight = istCalendar(2026, java.util.Calendar.NOVEMBER, 20, 23, 59)
        assertTrue(com.example.data.McxRatesRepository.isMcxMarketOpenForCalendar(friLateNight))

        // Tuesday 12:00 AM IST -> CLOSED strictly at midnight
        val tueMidnight = istCalendar(2026, java.util.Calendar.NOVEMBER, 17, 0, 0)
        assertFalse(com.example.data.McxRatesRepository.isMcxMarketOpenForCalendar(tueMidnight))
        val tueMidnightNote = com.example.data.McxRatesRepository.getMarketReopenNote(tueMidnight)
        assertTrue("Reopen note should explain today at 09:00 AM IST: $tueMidnightNote", tueMidnightNote.contains("Reopens Today at 09:00 AM IST"))
        assertEquals("Reopens Today 9:00 AM", com.example.data.McxRatesRepository.getCompactReopenLabel(tueMidnight))

        // Thursday 08:59 AM IST -> CLOSED
        val thuPreOpen = istCalendar(2026, java.util.Calendar.NOVEMBER, 19, 8, 59)
        assertFalse(com.example.data.McxRatesRepository.isMcxMarketOpenForCalendar(thuPreOpen))

        // Saturday 12:00 AM IST & Sunday 02:00 PM IST -> CLOSED until Monday 09:00 AM IST
        val satMidnight = istCalendar(2026, java.util.Calendar.NOVEMBER, 21, 0, 0)
        val sunAfternoon = istCalendar(2026, java.util.Calendar.NOVEMBER, 22, 14, 0)
        assertFalse(com.example.data.McxRatesRepository.isMcxMarketOpenForCalendar(satMidnight))
        assertFalse(com.example.data.McxRatesRepository.isMcxMarketOpenForCalendar(sunAfternoon))
        val sunNote = com.example.data.McxRatesRepository.getMarketReopenNote(sunAfternoon)
        assertTrue("Weekend note should say Reopens Monday at 09:00 AM IST: $sunNote", sunNote.contains("Reopens Monday at 09:00 AM IST"))
        assertEquals("Reopens Mon 9:00 AM", com.example.data.McxRatesRepository.getCompactReopenLabel(sunAfternoon))
    }

    @Test
    fun testWhoAreUAndIdentityShorthands() {
        val feed = VijayBullionFeed()
        val variants = listOf("who are u", "who r u", "hu r u", "who are you?", "tell me abt u", "what r u")
        variants.forEach { query ->
            val ans = JashxKnowledgeDatabase.queryKnowledgeBase(query, feed)
            assertTrue("Query '$query' must identify as JASHX AI: $ans", ans.contains("JASHX AI"))
            assertTrue("Query '$query' must mention Jashwanth: $ans", ans.contains("Jashwanth"))
            assertFalse("Query '$query' must not contain K.M.: $ans", ans.contains("K.M."))
            assertFalse("Query '$query' must never mention movie/TV/song: $ans", ans.contains("movie", ignoreCase = true) || ans.contains("television", ignoreCase = true))
        }

        val creatorShorthand = JashxKnowledgeDatabase.queryKnowledgeBase("who made u", feed)
        assertTrue(creatorShorthand.contains("Jashwanth is the Founder of JASHX AI"))
        assertFalse(creatorShorthand.contains("K.M."))
    }

    @Test
    fun testWidgetPriceTrackerRedGreenAndCentDirections() {
        val baseFeed = VijayBullionFeed(
            goldBarRate10g = 146040.0,
            silverBarRate1kg = 189240.0,
            mcxSilverLtp = 185100.0,
            spotGoldBid = 4070.77,
            spotSilverBid = 52.01,
            spotInrBid = 93.90
        )
        val upFeed = baseFeed.copy(
            goldBarRate10g = 146120.0,
            silverBarRate1kg = 189350.0,
            mcxSilverLtp = 185220.0,
            spotGoldBid = 4072.15,
            spotSilverBid = 52.18,
            spotInrBid = 93.95
        )
        val upDirs = com.example.widget.WidgetPriceTracker.evaluateFeedTicks(baseFeed, null, upFeed)
        assertEquals(com.example.model.PriceTickDirection.UP, upDirs.gold999)
        assertEquals(com.example.model.PriceTickDirection.UP, upDirs.silver1kg)
        assertEquals(com.example.model.PriceTickDirection.UP, upDirs.mcxSilver)
        assertEquals(com.example.model.PriceTickDirection.UP, upDirs.spotGoldCent)
        assertEquals(com.example.model.PriceTickDirection.UP, upDirs.spotSilverCent)
        assertEquals(com.example.model.PriceTickDirection.UP, upDirs.spotInr)
        assertEquals(com.example.widget.WidgetPriceTracker.COLOR_UP, com.example.widget.WidgetPriceTracker.colorForDirection(upDirs.spotSilverCent))
        assertEquals("▲", com.example.widget.WidgetPriceTracker.arrowForDirection(upDirs.spotSilverCent))

        // Flat tick holds prior UP color/direction
        val flatDirs = com.example.widget.WidgetPriceTracker.evaluateFeedTicks(upFeed, upDirs, upFeed)
        assertEquals(com.example.model.PriceTickDirection.UP, flatDirs.gold999)
        assertEquals(com.example.model.PriceTickDirection.UP, flatDirs.spotGoldCent)
        assertEquals(com.example.model.PriceTickDirection.UP, flatDirs.spotSilverCent)

        // Downward tick switches to Red & DOWN
        val downFeed = upFeed.copy(
            goldBarRate10g = 145990.0,
            silverBarRate1kg = 189100.0,
            mcxSilverLtp = 184990.0,
            spotGoldBid = 4068.50,
            spotSilverBid = 51.82,
            spotInrBid = 93.84
        )
        val downDirs = com.example.widget.WidgetPriceTracker.evaluateFeedTicks(upFeed, flatDirs, downFeed)
        assertEquals(com.example.model.PriceTickDirection.DOWN, downDirs.gold999)
        assertEquals(com.example.model.PriceTickDirection.DOWN, downDirs.silver1kg)
        assertEquals(com.example.model.PriceTickDirection.DOWN, downDirs.mcxSilver)
        assertEquals(com.example.model.PriceTickDirection.DOWN, downDirs.spotGoldCent)
        assertEquals(com.example.model.PriceTickDirection.DOWN, downDirs.spotSilverCent)
        assertEquals(com.example.model.PriceTickDirection.DOWN, downDirs.spotInr)
        assertEquals(com.example.widget.WidgetPriceTracker.COLOR_DOWN, com.example.widget.WidgetPriceTracker.colorForDirection(downDirs.spotSilverCent))
        assertEquals("▼", com.example.widget.WidgetPriceTracker.arrowForDirection(downDirs.spotSilverCent))
    }

    @Test
    fun testBuildTurnChatHistoryStripsLeadingGreetingAndAlternates() {
        val engine = JashxAiEngine()

        // 1. Initial greeting followed by current user prompt -> empty startChat history
        val firstTurnOnly = listOf(
            com.example.model.ChatMessage(text = "Vanakkam! I am JASHX AI.", isFromUser = false),
            com.example.model.ChatMessage(text = "Thinking...", isFromUser = false),
            com.example.model.ChatMessage(text = "What is silver rate?", isFromUser = true)
        )
        val built1 = engine.buildTurnChatHistory(firstTurnOnly)
        assertTrue("First turn history must be empty instead of starting with model greeting", built1.isEmpty())

        // 2. Greeting + completed Q&A + consecutive user messages + pending user prompt
        val multiTurn = listOf(
            com.example.model.ChatMessage(text = "Vanakkam! Welcome.", isFromUser = false),
            com.example.model.ChatMessage(text = "Gold price?", isFromUser = true),
            com.example.model.ChatMessage(text = "Gold 999 is 146300.", isFromUser = false),
            com.example.model.ChatMessage(text = "Wait also MCX gold?", isFromUser = true),
            com.example.model.ChatMessage(text = "Check ask rate too", isFromUser = true),
            com.example.model.ChatMessage(text = "MCX Gold ask is 142500.", isFromUser = false),
            com.example.model.ChatMessage(text = "Thanks, now silver?", isFromUser = true)
        )
        val built2 = engine.buildTurnChatHistory(multiTurn)
        assertEquals(4, built2.size)
        assertEquals("user", built2[0].role)
        assertEquals("model", built2[1].role)
        assertEquals("user", built2[2].role)
        assertEquals("model", built2[3].role)

        // 3. Even if dangling user turn sits at the end without current duplicate, must end with model
        val danglingUser = listOf(
            com.example.model.ChatMessage(text = "Hi", isFromUser = true),
            com.example.model.ChatMessage(text = "Hello!", isFromUser = false),
            com.example.model.ChatMessage(text = "Another question", isFromUser = true)
        )
        val built3 = engine.buildTurnChatHistory(danglingUser)
        assertEquals(2, built3.size)
        assertEquals("user", built3.first().role)
        assertEquals("model", built3.last().role)
    }

    @Test
    fun testQueryKnowledgeBaseAsyncDirectResponses() = kotlinx.coroutines.runBlocking {
        val feed = VijayBullionFeed(goldBarRate10g = 146300.0, silverBarRate1kg = 189440.0)
        val mathAns = JashxKnowledgeDatabase.queryKnowledgeBaseAsync("25 * 4", feed)
        assertTrue("Expected 100 in math answer: $mathAns", mathAns.contains("100"))

        val founderAns = JashxKnowledgeDatabase.queryKnowledgeBaseAsync("who created you", feed)
        assertTrue(founderAns.contains("Jashwanth"))
        assertFalse(founderAns.contains("K.M."))
    }

    @Test
    fun testAuthorizedAdminEmailAllowlist() {
        assertTrue(com.example.data.repository.AdminCloudDatabaseRepository.isAuthorizedAdminEmail("kmjashwanth01@gmail.com"))
        assertTrue(com.example.data.repository.AdminCloudDatabaseRepository.isAuthorizedAdminEmail("KMJashwanth01@gmail.com"))
        assertTrue(com.example.data.repository.AdminCloudDatabaseRepository.isAuthorizedAdminEmail("  krsmcxofficial@gmail.com  "))
        assertTrue(com.example.data.repository.AdminCloudDatabaseRepository.isAuthorizedAdminEmail("KRSMCXOFFICIAL@GMAIL.COM"))
        assertTrue(com.example.data.repository.AdminCloudDatabaseRepository.isAuthorizedAdminEmail("ks95025@gmail.com"))
        assertTrue(com.example.data.repository.AdminCloudDatabaseRepository.isAuthorizedAdminEmail("  KS95025@GMAIL.COM  "))

        assertFalse(com.example.data.repository.AdminCloudDatabaseRepository.isAuthorizedAdminEmail(null))
        assertFalse(com.example.data.repository.AdminCloudDatabaseRepository.isAuthorizedAdminEmail(""))
        assertFalse(com.example.data.repository.AdminCloudDatabaseRepository.isAuthorizedAdminEmail("jashwanth"))
        assertFalse(com.example.data.repository.AdminCloudDatabaseRepository.isAuthorizedAdminEmail("preview_tester@gmail.com"))
        assertFalse(com.example.data.repository.AdminCloudDatabaseRepository.isAuthorizedAdminEmail("kmjashwanth02@gmail.com"))
        assertFalse(com.example.data.repository.AdminCloudDatabaseRepository.isAuthorizedAdminEmail("ks95026@gmail.com"))
    }

    @Test
    fun testHasReleasedAppUpdatesAndLastUsedDateTimeFormatting() {
        val baselineDoc = com.example.data.repository.CloudAppUpdateRecord(
            id = "v1_0_initial",
            versionCode = 1L,
            versionName = "1.0",
            apkDownloadUrl = "",
            isUpdateEnabled = false
        )
        val baselineConfig = com.example.data.repository.CloudAppUpdateConfig(
            id = "app_update",
            latestVersionCode = 1L,
            latestVersionName = "1.0",
            apkDownloadUrl = "",
            isUpdateEnabled = false
        )

        // No released updates -> false
        assertFalse(com.example.ui.components.hasReleasedAppUpdates(emptyList(), null))
        assertFalse(com.example.ui.components.hasReleasedAppUpdates(listOf(baselineDoc), baselineConfig))

        // Released update in history -> true
        val releasedDoc = com.example.data.repository.CloudAppUpdateRecord(
            id = "v1_1_b2",
            versionCode = 2L,
            versionName = "1.1",
            apkDownloadUrl = "https://example.com/app.apk",
            isUpdateEnabled = true
        )
        assertTrue(com.example.ui.components.hasReleasedAppUpdates(listOf(baselineDoc, releasedDoc), baselineConfig))

        // Active released config -> true
        val activeConfig = baselineConfig.copy(latestVersionCode = 2L, latestVersionName = "1.1", isUpdateEnabled = true)
        assertTrue(com.example.ui.components.hasReleasedAppUpdates(emptyList(), activeConfig))

        // Last used date and time formatting
        assertEquals("Not recorded yet", com.example.ui.components.formatLastUsedDateTime(null))
        assertEquals("Not recorded yet", com.example.ui.components.formatLastUsedDateTime(0L))

        val ist = java.util.TimeZone.getTimeZone("Asia/Kolkata")
        val cal = java.util.Calendar.getInstance(ist).apply {
            set(2026, java.util.Calendar.NOVEMBER, 18, 21, 6, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }
        val formatted = com.example.ui.components.formatLastUsedDateTime(cal.timeInMillis, ist)
        assertTrue("Expected date '18 Nov 2026' in '$formatted'", formatted.contains("18 Nov 2026"))
        assertTrue("Expected time '09:06' in '$formatted'", formatted.contains("09:06"))
    }

    @Test
    fun testClosedMarketRetainsExactLastUpdatedPricesAndWidgetSchedule() {
        val istZone = java.util.TimeZone.getTimeZone("Asia/Kolkata")
        fun istCalendar(year: Int, monthZeroBased: Int, day: Int, hour24: Int, minute: Int): java.util.Calendar {
            return java.util.Calendar.getInstance(istZone).apply {
                set(year, monthZeroBased, day, hour24, minute, 0)
                set(java.util.Calendar.MILLISECOND, 0)
            }
        }

        // 1. Auto-correct retains exact previous prices when broadcast omits rates during closure/after 12 AM
        val lastKnown = VijayBullionFeed(
            goldBarRate10g = 148250.0,
            silverBarRate1kg = 192480.0,
            mcxGoldBid = 144110.0,
            mcxGoldAsk = 144155.0,
            mcxGoldHigh = 144800.0,
            mcxGoldLow = 143200.0,
            mcxGoldLtp = 144132.0,
            mcxSilverBid = 187250.0,
            mcxSilverAsk = 187315.0,
            mcxSilverHigh = 188100.0,
            mcxSilverLow = 186400.0,
            mcxSilverLtp = 187290.0,
            spotGoldBid = 4112.45,
            spotGoldAsk = 4112.90,
            spotSilverBid = 53.18,
            spotSilverAsk = 53.24,
            spotInrBid = 94.12,
            spotInrAsk = 94.16,
            isBroadcastOpen = true,
            hasPhysicalBullionQuotes = true
        )
        val closedZeroFeed = VijayBullionFeed(
            goldBarRate10g = 0.0,
            silverBarRate1kg = 0.0,
            mcxGoldBid = 0.0,
            mcxGoldAsk = 0.0,
            mcxGoldLtp = 0.0,
            mcxSilverBid = 0.0,
            mcxSilverAsk = 0.0,
            mcxSilverLtp = 0.0,
            spotGoldBid = 0.0,
            spotGoldAsk = 0.0,
            spotSilverBid = 0.0,
            spotSilverAsk = 0.0,
            spotInrBid = 0.0,
            spotInrAsk = 0.0,
            isBroadcastOpen = false,
            hasPhysicalBullionQuotes = false,
            isServerExplicitlyClosed = true
        )

        val retained = com.example.data.VijayBullionApiClient.autoCorrectAndValidateFeed(closedZeroFeed, lastKnown)
        assertEquals(148250.0, retained.goldBarRate10g, 0.001)
        assertEquals(192480.0, retained.silverBarRate1kg, 0.001)
        assertEquals(144110.0, retained.mcxGoldBid, 0.001)
        assertEquals(144155.0, retained.mcxGoldAsk, 0.001)
        assertEquals(144132.0, retained.mcxGoldLtp, 0.001)
        assertEquals(187250.0, retained.mcxSilverBid, 0.001)
        assertEquals(187315.0, retained.mcxSilverAsk, 0.001)
        assertEquals(187290.0, retained.mcxSilverLtp, 0.001)
        assertEquals(4112.45, retained.spotGoldBid, 0.001)
        assertEquals(53.18, retained.spotSilverBid, 0.001)
        assertEquals(94.12, retained.spotInrBid, 0.001)

        // 2. Widget market status info across LIVE MARKET, MARKET CLOSED, and DATA DELAYED
        val wedAfternoon = istCalendar(2026, java.util.Calendar.NOVEMBER, 18, 14, 30)
        val openInfo = com.example.data.McxRatesRepository.getWidgetMarketStatusInfo(
            cal = wedAfternoon,
            serverExplicitlyClosed = false,
            lastValidSyncMs = wedAfternoon.timeInMillis,
            nowMs = wedAfternoon.timeInMillis
        )
        assertTrue(openInfo.isOpen)
        assertEquals(com.example.model.MarketStatusMode.LIVE_MARKET, openInfo.mode)
        assertEquals("LIVE MARKET", openInfo.badgeText)
        assertTrue("Expected 'Closes 12:00 AM' in '${openInfo.nextTransitionShort}'", openInfo.nextTransitionShort.contains("Closes 12:00 AM"))

        val tueAfterMidnight = istCalendar(2026, java.util.Calendar.NOVEMBER, 17, 0, 5)
        val midnightInfo = com.example.data.McxRatesRepository.getWidgetMarketStatusInfo(tueAfterMidnight, serverExplicitlyClosed = false)
        assertFalse(midnightInfo.isOpen)
        assertEquals(com.example.model.MarketStatusMode.MARKET_CLOSED, midnightInfo.mode)
        assertEquals("MARKET CLOSED", midnightInfo.badgeText)
        assertTrue("Expected 'Opens 9:00 AM' in '${midnightInfo.nextTransitionShort}'", midnightInfo.nextTransitionShort.contains("Opens 9:00 AM"))

        val sunAfternoon = istCalendar(2026, java.util.Calendar.NOVEMBER, 22, 14, 0)
        val weekendInfo = com.example.data.McxRatesRepository.getWidgetMarketStatusInfo(
            cal = sunAfternoon,
            serverExplicitlyClosed = false,
            lastValidSyncMs = sunAfternoon.timeInMillis,
            nowMs = sunAfternoon.timeInMillis
        )
        assertFalse(weekendInfo.isOpen)
        assertEquals(com.example.model.MarketStatusMode.MARKET_CLOSED, weekendInfo.mode)
        assertEquals("MARKET CLOSED", weekendInfo.badgeText)
        assertTrue(weekendInfo.nextTransitionShort.contains("Opens Mon 9:00 AM"))

        val delayedInfo = com.example.data.McxRatesRepository.getWidgetMarketStatusInfo(
            cal = wedAfternoon,
            serverExplicitlyClosed = false,
            lastValidSyncMs = wedAfternoon.timeInMillis - 120_000L,
            nowMs = wedAfternoon.timeInMillis,
            isLastFetchFailed = true
        )
        assertFalse(delayedInfo.isOpen)
        assertEquals(com.example.model.MarketStatusMode.DATA_DELAYED, delayedInfo.mode)
        assertEquals("DATA DELAYED", delayedInfo.badgeText)

        val friServerClosed = istCalendar(2026, java.util.Calendar.NOVEMBER, 20, 15, 0)
        val serverClosedInfo = com.example.data.McxRatesRepository.getWidgetMarketStatusInfo(friServerClosed, serverExplicitlyClosed = true)
        assertFalse(serverClosedInfo.isOpen)
        assertEquals("MARKET CLOSED", serverClosedInfo.badgeText)
        assertEquals("Opens Mon 9:00 AM", serverClosedInfo.nextTransitionShort)

        // 3. Silver widget always displays latest prices when closed (never "CLOSED" in price slots)
        val closedSilverDisplay = com.example.widget.SilverAppWidgetProvider.formatSilverRatesForWidget(
            feed = retained,
            marketOpen = false,
            physicalOpen = false,
            scheduleNote = midnightInfo.nextTransitionShort
        )
        assertEquals("₹187,290", closedSilverDisplay.mcxSilverPrice)
        assertEquals("₹192,480", closedSilverDisplay.physicalSilver1kgPrice)
        assertEquals("$53.18", closedSilverDisplay.silverCentPrice)
        assertFalse(closedSilverDisplay.mcxSilverPrice.contains("CLOSED", ignoreCase = true))
        assertFalse(closedSilverDisplay.physicalSilver1kgPrice.contains("CLOSED", ignoreCase = true))
        assertFalse(closedSilverDisplay.silverCentPrice.contains("CLOSED", ignoreCase = true))
        assertEquals("● MARKET CLOSED", closedSilverDisplay.marketBadgeText)
        assertTrue(closedSilverDisplay.scheduleText.contains("Opens 9:00 AM"))

        val openSilverDisplay = com.example.widget.SilverAppWidgetProvider.formatSilverRatesForWidget(
            feed = retained,
            marketOpen = true,
            physicalOpen = true,
            scheduleNote = openInfo.nextTransitionShort
        )
        assertEquals("● LIVE MARKET", openSilverDisplay.marketBadgeText)
        assertTrue(openSilverDisplay.scheduleText.contains("Closes 12:00 AM"))
    }

    @Test
    fun testRavindranJewellersBackupParsingAndVijayMerge() {
        val ravindranPayload = """
            	5816	GOLD (${'$'})	3537.89	3538.06	3538.06	3538.06	
            	5817	SILVER (${'$'})	41.22	41.28	43.23	40.75	
            	5818	INR ₹	92.675	92.685	93.200	92.528	
            	5819	GOLD FUTURE	121800	121950	123975	121424	
            	6183	SILVER FUTURE	148900	148911	148911	148911	
            	6093	SILVER RTGS  	-	153611	153611	153611	
            	5823	SILVER 	148550	148911	148911	148911	
            	5824	GOLD RTGS 99.9 	-	12665	12665	12665	
            	5821	GOLD ${'$'} offline view	0	12687	31037	30545	
            	5874	Silver ${'$'} Offline View 	-	153171	166171	166171	
        """.trimIndent()

        val ravindranFeed = com.example.data.VijayBullionApiClient.parseRavindranBroadcast(ravindranPayload)
        // Gold RTGS 99.9 per 1g (12665) scales cleanly to 10g (126650) + Rs 10 markup (126660) and offline view is ignored
        assertEquals(126660.0, ravindranFeed.goldBarRate10g, 0.001)
        // SILVER RTGS (153611) + Rs 10 markup (153621) preferred over generic SILVER (148911) and offline view ignored
        assertEquals(153621.0, ravindranFeed.silverBarRate1kg, 0.001)
        assertEquals(121800.0, ravindranFeed.mcxGoldBid, 0.001)
        assertEquals(121950.0, ravindranFeed.mcxGoldAsk, 0.001)
        assertEquals(148900.0, ravindranFeed.mcxSilverBid, 0.001)
        assertEquals(148911.0, ravindranFeed.mcxSilverAsk, 0.001)
        assertEquals(3537.89, ravindranFeed.spotGoldBid, 0.001)
        assertEquals(41.22, ravindranFeed.spotSilverBid, 0.001)
        assertEquals(92.675, ravindranFeed.spotInrBid, 0.001)
        assertEquals("KRS Extended Feed", ravindranFeed.priceSource)

        // When Vijay Bullion returns MCX & Spot but omits type 3 Physical Bullion rows,
        // mergeWithRavindranBackup fills ONLY missing Physical rates and keeps exact Vijay MCX/Spot rates!
        val vijayPartialPayload = """
            2	GOLDDEC	GOLDMCX	121800	121950	123975	121424	121778			-
            2	SILVERDEC	SILVERMCX	148900	148911	153100	146868	147813			-
            1	SPOT-GOLD	GOLD(${'$'})	3537.83	3539.30	3636.73	3502.00	3537.83			-
            1	SPOT-SILVER	SILVER(${'$'})	41.22	41.24	43.23	40.76	41.22			-
            1	SPOT-INR	INR(₹)	92.66	92.71	93.39	92.52	92.67			-
        """.trimIndent()
        val vijayParsed = com.example.data.VijayBullionApiClient.parseBroadcast(vijayPartialPayload)
        assertEquals(0.0, vijayParsed.goldBarRate10g, 0.001)
        val merged = com.example.data.VijayBullionApiClient.mergeWithRavindranBackup(vijayParsed, ravindranFeed)
        // Missing Physical filled from Ravindran (already includes +Rs 10 markup, never double-added)
        assertEquals(126660.0, merged.goldBarRate10g, 0.001)
        assertEquals(153621.0, merged.silverBarRate1kg, 0.001)
        // Live Vijay Bullion MCX & Spot preserved untouched
        assertEquals(121778.0, merged.mcxGoldLtp, 0.001)
        assertEquals(147813.0, merged.mcxSilverLtp, 0.001)
        assertEquals(3537.83, merged.spotGoldBid, 0.001)
        assertEquals(92.66, merged.spotInrBid, 0.001)
        assertEquals("KRS Live Feed + KRS Extended Feed", merged.priceSource)
    }

    @Test
    fun testUpdateNoRepeatPopupAfterDownloadUntilNewUpdate() {
        val v2Config = com.example.data.repository.CloudAppUpdateConfig(
            id = "app_update",
            latestVersionCode = 2L,
            latestVersionName = "1.1",
            apkDownloadUrl = "https://example.com/krs_v1.1.apk",
            releaseNotes = "Latest fixes",
            isForceUpdate = false,
            isUpdateEnabled = true,
            targetUsername = ""
        )

        // Before user downloads v1.1 -> update popup/banner IS shown
        assertTrue(
            com.example.ui.components.isRemoteUpdateAvailable(
                config = v2Config,
                currentUsername = "trader1",
                downloadedReleaseKey = null,
                installedVersionCode = 1L,
                installedVersionName = "1.0"
            )
        )

        // User downloads v1.1 -> releaseKey saved -> popup/banner MUST NOT appear again!
        val downloadedKey = v2Config.releaseKey()
        assertFalse(
            com.example.ui.components.isRemoteUpdateAvailable(
                config = v2Config,
                currentUsername = "trader1",
                downloadedReleaseKey = downloadedKey,
                installedVersionCode = 1L,
                installedVersionName = "1.0"
            )
        )

        // Admin publishes a NEW update v1.2 (Build 3) -> popup/banner immediately reappears!
        val v3Config = v2Config.copy(
            latestVersionCode = 3L,
            latestVersionName = "1.2",
            apkDownloadUrl = "https://example.com/krs_v1.2.apk"
        )
        assertTrue(
            com.example.ui.components.isRemoteUpdateAvailable(
                config = v3Config,
                currentUsername = "trader1",
                downloadedReleaseKey = downloadedKey,
                installedVersionCode = 1L,
                installedVersionName = "1.0"
            )
        )

        // Even if Admin republishes same versionCode with a new APK link, releaseKey changes and re-notifies
        val v2NewLinkConfig = v2Config.copy(
            apkDownloadUrl = "https://example.com/krs_v1.1_hotfix.apk"
        )
        assertTrue(
            com.example.ui.components.isRemoteUpdateAvailable(
                config = v2NewLinkConfig,
                currentUsername = "trader1",
                downloadedReleaseKey = downloadedKey,
                installedVersionCode = 1L,
                installedVersionName = "1.0"
            )
        )
    }

    @Test
    fun testCompletedVersionCodeBlocksRepeatPromptEvenAfterReinstallUntilNewVersion() {
        val v2Config = com.example.data.repository.CloudAppUpdateConfig(
            id = "app_update",
            latestVersionCode = 2L,
            latestVersionName = "1.1",
            apkDownloadUrl = "https://example.com/krs_v1.1.apk",
            releaseNotes = "Latest fixes",
            isForceUpdate = false,
            isUpdateEnabled = true,
            targetUsername = ""
        )

        // Simulates clean APK reinstall where downloadedReleaseKey is null but completedVersionCode=2 was restored from Firestore
        assertFalse(
            "Once completedVersionCode >= latestVersionCode, person must NOT be asked to update again",
            com.example.ui.components.isRemoteUpdateAvailable(
                config = v2Config,
                currentUsername = "trader1",
                downloadedReleaseKey = null,
                completedVersionCode = 2L,
                installedVersionCode = 1L,
                installedVersionName = "1.0"
            )
        )

        // As soon as a NEW version (Build 3 / v1.2) is released, update prompt immediately returns
        val v3Config = v2Config.copy(latestVersionCode = 3L, latestVersionName = "1.2")
        assertTrue(
            "When a NEW version (Build 3 > completedVersionCode 2) is released, update must appear again",
            com.example.ui.components.isRemoteUpdateAvailable(
                config = v3Config,
                currentUsername = "trader1",
                downloadedReleaseKey = v2Config.releaseKey(),
                completedVersionCode = 2L,
                installedVersionCode = 1L,
                installedVersionName = "1.0"
            )
        )
    }

    @Test
    fun testAdminDownloadAndInstallationMetadataDetection() {
        val adminDownloadByFlag = com.example.data.repository.CloudUpdateDownload(
            username = "kmjashwanth01",
            name = "K.M. Jashwanth",
            email = "kmjashwanth01@gmail.com",
            isAdmin = true,
            role = "Admin",
            versionCode = 2L,
            versionName = "1.1"
        )
        val adminDownloadByEmailOnly = com.example.data.repository.CloudUpdateDownload(
            username = "ks95025",
            email = "ks95025@gmail.com",
            isAdmin = false,
            role = "User",
            versionCode = 2L,
            versionName = "1.1"
        )
        val regularUserDownload = com.example.data.repository.CloudUpdateDownload(
            username = "alice_trader",
            email = "alice@example.com",
            isAdmin = false,
            role = "User",
            versionCode = 2L,
            versionName = "1.1"
        )

        assertTrue(adminDownloadByFlag.isAdminDownload())
        assertTrue(adminDownloadByEmailOnly.isAdminDownload())
        assertFalse(regularUserDownload.isAdminDownload())

        val adminInstall = com.example.data.repository.CloudAppInstallation(
            username = "krsmcxofficial",
            name = "KRS Admin",
            email = "krsmcxofficial@gmail.com",
            isAdmin = true,
            role = "Admin",
            versionCode = 2L,
            versionName = "1.1"
        )
        val regularInstall = com.example.data.repository.CloudAppInstallation(
            username = "alice_trader",
            email = "alice@example.com",
            isAdmin = false,
            role = "User",
            versionCode = 2L,
            versionName = "1.1"
        )
        assertTrue(adminInstall.isAdminInstallation())
        assertFalse(regularInstall.isAdminInstallation())
    }

    @Test
    fun testMarketOpenPriceChangeFormattingAndSessionKeys() {
        val ist = java.util.TimeZone.getTimeZone("Asia/Kolkata")
        fun istCal(year: Int, monthZeroBased: Int, day: Int, hour24: Int, min: Int): java.util.Calendar {
            return java.util.Calendar.getInstance(ist).apply {
                set(year, monthZeroBased, day, hour24, min, 0)
                set(java.util.Calendar.MILLISECOND, 0)
            }
        }

        // Before 9:00 AM IST on Tuesday Nov 17 -> stays on Monday Nov 16 session
        assertEquals(
            "2026-11-16",
            com.example.widget.WidgetPriceTracker.getTradingSessionDateKey(istCal(2026, java.util.Calendar.NOVEMBER, 17, 8, 59))
        )
        // At 9:00 AM IST on Tuesday Nov 17 -> opens new Nov 17 trading session
        assertEquals(
            "2026-11-17",
            com.example.widget.WidgetPriceTracker.getTradingSessionDateKey(istCal(2026, java.util.Calendar.NOVEMBER, 17, 9, 0))
        )
        // Weekend Sunday Nov 22 -> stays on Friday Nov 20 closing session
        assertEquals(
            "2026-11-20",
            com.example.widget.WidgetPriceTracker.getTradingSessionDateKey(istCal(2026, java.util.Calendar.NOVEMBER, 22, 18, 0))
        )

        // Spot Silver Cent negative drop matching user reference screenshot (-0.89 / -2.07%)
        val silverCentDrop = com.example.widget.WidgetPriceTracker.computePriceChange(42.15, 43.04)
        assertTrue(silverCentDrop.isNegative)
        assertEquals(-0.89, silverCentDrop.change, 0.01)
        assertEquals(-2.0678, silverCentDrop.changePercent, 0.01)
        assertEquals(
            "Chg: -0.89 (-2.07%)",
            com.example.widget.WidgetPriceTracker.formatChangeLabel(silverCentDrop, twoDecimals = true, includeRupeeSymbol = false)
        )

        // Silver MCX drop (-2,933 / -2.28%)
        val mcxDrop = com.example.widget.WidgetPriceTracker.computePriceChange(125659.0, 128592.0)
        assertTrue(mcxDrop.isNegative)
        assertEquals(
            "Chg: -₹2,933 (-2.28%)",
            com.example.widget.WidgetPriceTracker.formatChangeLabel(mcxDrop, twoDecimals = false, includeRupeeSymbol = true)
        )

        // Gold 999 positive gain (+1,250 / +1.00%)
        val goldGain = com.example.widget.WidgetPriceTracker.computePriceChange(126250.0, 125000.0)
        assertTrue(goldGain.isPositive)
        assertEquals(
            "Chg: +₹1,250 (+1.00%)",
            com.example.widget.WidgetPriceTracker.formatChangeLabel(goldGain, twoDecimals = false, includeRupeeSymbol = true)
        )

        // Silver widget formats all 3 Chg lines when baselines are provided
        val baselines = com.example.widget.MarketOpenBaselines(
            sessionDateKey = "2026-11-24",
            silver1kg = 190000.0,
            mcxSilver = 188000.0,
            spotSilverCent = 52.00
        )
        val feed = VijayBullionFeed(
            silverBarRate1kg = 192480.0,
            mcxSilverLtp = 187290.0,
            spotSilverBid = 53.18
        )
        val display = com.example.widget.SilverAppWidgetProvider.formatSilverRatesForWidget(
            feed = feed,
            marketOpen = true,
            physicalOpen = true,
            baselines = baselines
        )
        assertEquals("Open: ₹188,000", display.mcxSilverChg)
        assertEquals("", display.mcxSilverOpenClose)
        assertTrue(display.mcxChangeMetrics.isNegative)
        assertEquals("Open: ₹190,000", display.physicalSilver1kgChg)
        assertEquals("", display.physicalSilverOpen)
        assertTrue(display.physicalChangeMetrics.isPositive)
        assertEquals("Open: $52.00", display.silverCentOpenClose)
        assertEquals("", display.silverCentChg)
        assertTrue(display.centChangeMetrics.isPositive)
    }

    @Test
    fun testCompletedReleaseKeysBlocksDuplicatePopupEvenAcrossSwitches() {
        val v2Config = com.example.data.repository.CloudAppUpdateConfig(
            id = "app_update",
            latestVersionCode = 2L,
            latestVersionName = "1.1",
            apkDownloadUrl = "https://example.com/krs_v1.1.apk",
            isUpdateEnabled = true
        )
        val v3Config = v2Config.copy(
            latestVersionCode = 3L,
            latestVersionName = "1.2",
            apkDownloadUrl = "https://example.com/krs_v1.2.apk"
        )

        // When releaseKey is already present in device-wide completedReleaseKeys set, prompt MUST NOT appear
        assertFalse(
            com.example.ui.components.isRemoteUpdateAvailable(
                config = v2Config,
                currentUsername = "trader2",
                downloadedReleaseKey = null,
                completedVersionCode = 0L,
                completedReleaseKeys = setOf(v2Config.releaseKey()),
                installedVersionCode = 1L,
                installedVersionName = "1.0"
            )
        )

        // New release from Admin still triggers immediately
        assertTrue(
            com.example.ui.components.isRemoteUpdateAvailable(
                config = v3Config,
                currentUsername = "trader2",
                downloadedReleaseKey = null,
                completedVersionCode = 0L,
                completedReleaseKeys = setOf(v2Config.releaseKey()),
                installedVersionCode = 1L,
                installedVersionName = "1.0"
            )
        )
    }

    @Test
    fun testKs95025FullAdminParityAndAllowlist() {
        assertEquals("ks95025@gmail.com", AppDiagnosticsManager.CO_ADMIN_EMAIL)
        assertTrue(com.example.data.repository.AdminCloudDatabaseRepository.ADMIN_EMAILS.contains("ks95025@gmail.com"))
        assertTrue(com.example.data.repository.AdminCloudDatabaseRepository.ADMIN_EMAILS.contains("kmjashwanth01@gmail.com"))
        assertTrue(com.example.data.repository.AdminCloudDatabaseRepository.ADMIN_EMAILS.contains("krsmcxofficial@gmail.com"))
        assertTrue(com.example.data.repository.AdminCloudDatabaseRepository.ADMIN_USERNAMES.contains("ks95025"))
        assertTrue(com.example.data.repository.AdminCloudDatabaseRepository.isAuthorizedAdminUsernameOrEmail("ks95025", ""))
        assertTrue(com.example.data.repository.AdminCloudDatabaseRepository.isAuthorizedAdminUsernameOrEmail("@KS95025", ""))
        assertTrue(com.example.data.repository.AdminCloudDatabaseRepository.isAuthorizedAdminUsernameOrEmail("custom_user", "ks95025@gmail.com"))
        assertFalse(com.example.data.repository.AdminCloudDatabaseRepository.isAuthorizedAdminUsernameOrEmail("random_trader", "trader@example.com"))
    }

    @Test
    fun testHoldVerifiedLastTickPreservesExactPrices() {
        val verified = VijayBullionFeed(
            goldBarRate10g = 146350.0,
            silverBarRate1kg = 189800.0,
            mcxGoldBid = 142510.0,
            mcxGoldAsk = 142540.0,
            mcxGoldLtp = 142525.0,
            mcxSilverBid = 185100.0,
            mcxSilverAsk = 185145.0,
            mcxSilverLtp = 185120.0,
            spotGoldBid = 4072.10,
            spotSilverBid = 52.14,
            spotInrBid = 94.05,
            isBroadcastOpen = true,
            hasPhysicalBullionQuotes = true,
            priceSource = "KRS Extended Feed"
        )
        val held = com.example.data.VijayBullionApiClient.holdVerifiedLastTick(verified)
        assertEquals(verified.goldBarRate10g, held.goldBarRate10g, 0.0001)
        assertEquals(verified.silverBarRate1kg, held.silverBarRate1kg, 0.0001)
        assertEquals(verified.mcxGoldBid, held.mcxGoldBid, 0.0001)
        assertEquals(verified.mcxGoldAsk, held.mcxGoldAsk, 0.0001)
        assertEquals(verified.mcxSilverLtp, held.mcxSilverLtp, 0.0001)
        assertEquals(verified.spotGoldBid, held.spotGoldBid, 0.0001)
        assertEquals(verified.spotSilverBid, held.spotSilverBid, 0.0001)
        assertEquals(verified.spotInrBid, held.spotInrBid, 0.0001)
        assertEquals("KRS Extended Feed", held.priceSource)
        assertTrue(held.isRealApiConnected)
        assertFalse(held.isAutoCorrected)
    }

    @Test
    fun testAppleCeoAndOneSecondLiveFeedsUpdate() {
        val feed = VijayBullionFeed(
            goldBarRate10g = 146350.0,
            silverBarRate1kg = 189800.0,
            spotGoldBid = 4072.10,
            spotSilverBid = 52.14
        )
        val appleCeoAns = JashxKnowledgeDatabase.queryKnowledgeBase("who is the ceo of apple", feed)
        assertTrue("Apple CEO answer must identify John Ternus: $appleCeoAns", appleCeoAns.contains("John Ternus"))

        JashxKnowledgeDatabase.updateLiveTrendingFeedsFromAi(
            aiItems = listOf(
                com.example.data.LiveNewsFeedItem(
                    category = "TECH & APPLE",
                    title = "Apple CEO John Ternus outlines next-gen silicon roadmap",
                    source = "Live Tech Desk",
                    pubDate = "Live • 02:55:01 PM IST"
                )
            ),
            istTime = "02:55:01 PM IST"
        )
        JashxKnowledgeDatabase.updateOneSecondLiveFeedTick(
            feed = feed,
            isMarketOpen = true,
            istTime = "02:55:02 PM IST"
        )

        val feeds = JashxKnowledgeDatabase.liveTrendingFeeds.value
        assertEquals("02:55:02 PM IST", JashxKnowledgeDatabase.lastFeedSyncTimestamp.value)
        assertTrue("First card must be 1s live bullion pulse", feeds.first().category == "BULLION LIVE 1s")
        assertTrue("First card must show latest 1s IST timestamp", feeds.first().pubDate.contains("02:55:02 PM IST"))
        assertTrue("Gemini feed card must remain preserved alongside 1s tick", feeds.any { it.title.contains("John Ternus") })
    }

    @Test
    fun testBroadcastCurrentUpdateWithCacheBypassToAllUsers() {
        // 1. Simulates an old phone (running v1.0 or v2.0) that had previously latched completedVersionCode = 3
        // and downloadedReleaseKey = "3.0_3", which caused old checks to say "You are up to date".
        val oldLatchedConfig = com.example.data.repository.CloudAppUpdateConfig(
            id = "app_update",
            latestVersionCode = 3L,
            latestVersionName = "3.0",
            apkDownloadUrl = "https://drive.google.com/file/d/1_mUOUpnr9esxs9QD-M1YAROpnmZTch9b/view?usp=drivesdk",
            isForceUpdate = false,
            isUpdateEnabled = true,
            targetUsername = ""
        )
        val oldLatchedReleaseKey = oldLatchedConfig.releaseKey()

        // Verify that under the old database record, this phone was stuck and suppressed
        assertFalse(
            "Old latched phone was suppressed when db remained at build 3",
            com.example.ui.components.isRemoteUpdateAvailable(
                config = oldLatchedConfig,
                currentUsername = "user_on_v1",
                downloadedReleaseKey = oldLatchedReleaseKey,
                completedVersionCode = 3L,
                installedVersionCode = 1L,
                installedVersionName = "1.0"
            )
        )

        // 2. Admin pushes v3.0 with cache-bypass enabled -> latestVersionCode becomes 4L, isForceUpdate = true,
        // versionName remains "3.0", APK link remains the Google Drive v3.0 APK link.
        val broadcastBypassConfig = oldLatchedConfig.copy(
            latestVersionCode = 4L,
            isForceUpdate = true
        )
        val newBroadcastKey = broadcastBypassConfig.releaseKey()

        // 3. The exact same phone checks again -> the cache lock is instantly bypassed and update appears!
        assertTrue(
            "Cache-bypass broadcast unlocks old v1.0/v2.0 phones and shows v3.0 update popup immediately!",
            com.example.ui.components.isRemoteUpdateAvailable(
                config = broadcastBypassConfig,
                currentUsername = "user_on_v1",
                downloadedReleaseKey = oldLatchedReleaseKey,
                completedVersionCode = 3L,
                installedVersionCode = 1L,
                installedVersionName = "1.0"
            )
        )

        // 4. Once user installs v3.0 (Build 4), the device records completion and does not loop
        assertFalse(
            "After completing the v3.0 upgrade, device does not repeat update prompts",
            com.example.ui.components.isRemoteUpdateAvailable(
                config = broadcastBypassConfig,
                currentUsername = "user_on_v1",
                downloadedReleaseKey = newBroadcastKey,
                completedVersionCode = 4L,
                completedReleaseKeys = setOf(newBroadcastKey),
                installedVersionCode = 1L,
                installedVersionName = "1.0"
            )
        )
    }

    @Test
    fun testCrashlyticsManagerSafeMonitoringDuringForceUpdate() {
        val manager = com.example.util.AppCrashlyticsManager

        // Verify user identification and custom keys
        manager.setUserId("trader_crashlytics_test")
        manager.setCustomKey("test_key", "test_val")
        manager.setCustomKey("test_num", 42L)
        manager.setCustomKey("test_bool", true)

        // Verify update check logging
        manager.logUpdateCheck(
            currentVersionCode = 1L,
            currentVersionName = "1.0",
            targetVersionCode = 4L,
            targetVersionName = "4.0",
            isForceUpdate = true,
            isAvailable = true,
            username = "trader_crashlytics_test"
        )

        // Verify download lifecycle logging
        manager.logUpdateDownloadStart("4.0", "https://example.com/krs_v4.apk", isForce = true)
        manager.logUpdateDownloadProgress(50, "15.0 MB", "30.0 MB")
        manager.logUpdateDownloadSuccess("4.0", 31457280L, isZipValid = true)

        // Verify install launch and result logging
        manager.logUpdateInstallLaunch("KRS_Gold_Silver_v4.0.apk", canRequestPackageInstalls = true)
        manager.logUpdateInstallResult("KRS_Gold_Silver_v4.0.apk", success = true)

        // Verify error reporting
        val testEx = java.io.IOException("Simulated network timeout during force-update")
        manager.logUpdateError("test_download", testEx, "url=https://example.com/krs_v4.apk")
        manager.recordException(testEx, "Simulated update exception")

        // Verify broadcast logging
        manager.logUpdateBroadcast(
            adminEmail = "kmjashwanth01@gmail.com",
            targetVersionName = "4.0",
            targetVersionCode = 4L,
            totalUsers = 15,
            bypassCache = true
        )

        assertTrue("Crashlytics monitoring calls must execute without throwing", true)
    }

    @Test
    fun testPriceReviewGuardsFixBidAskAndPhysicalInversionsAndHighLowOrder() {
        val invertedFeed = VijayBullionFeed(
            goldBarRate10g = 146350.0,
            goldBarBuy10g = 146900.0, // Inverted: buy > sell
            silverBarRate1kg = 189440.0,
            silverBarBuy1kg = 190100.0, // Inverted: buy > sell
            mcxGoldBid = 142550.0,
            mcxGoldAsk = 142510.0, // Inverted: ask < bid
            mcxGoldHigh = 142400.0, // Stale low high
            mcxGoldLow = 142600.0,  // Stale high low
            mcxGoldLtp = 142530.0,
            mcxSilverBid = 185200.0,
            mcxSilverAsk = 185100.0, // Inverted
            mcxSilverHigh = 185000.0,
            mcxSilverLow = 185300.0,
            mcxSilverLtp = 185150.0,
            spotGoldBid = 4072.10,
            spotGoldAsk = 4071.50, // Inverted
            spotGoldHigh = 4070.00,
            spotGoldLow = 4073.00,
            spotSilverBid = 52.14,
            spotSilverAsk = 52.05, // Inverted
            spotSilverHigh = 52.00,
            spotSilverLow = 52.20,
            spotInrBid = 94.08,
            spotInrAsk = 94.02, // Inverted
            spotInrHigh = 94.00,
            spotInrLow = 94.15
        )
        val validated = com.example.data.VijayBullionApiClient.autoCorrectAndValidateFeed(
            parsed = invertedFeed,
            fallback = VijayBullionFeed()
        )
        assertTrue(validated.isAutoCorrected)
        assertTrue("Physical gold buy must never exceed sell", validated.goldBarBuy10g <= validated.goldBarRate10g)
        assertTrue("Physical silver buy must never exceed sell", validated.silverBarBuy1kg <= validated.silverBarRate1kg)
        assertTrue("MCX Gold ask >= bid", validated.mcxGoldAsk >= validated.mcxGoldBid)
        assertTrue("MCX Gold high >= ask/ltp", validated.mcxGoldHigh >= maxOf(validated.mcxGoldLtp, validated.mcxGoldAsk))
        assertTrue("MCX Gold low <= bid/ltp", validated.mcxGoldLow <= minOf(validated.mcxGoldLtp, validated.mcxGoldBid))
        assertTrue("MCX Silver ask >= bid", validated.mcxSilverAsk >= validated.mcxSilverBid)
        assertTrue("Spot Gold ask >= bid", validated.spotGoldAsk >= validated.spotGoldBid)
        assertTrue("Spot Gold high >= low", validated.spotGoldHigh >= validated.spotGoldLow)
        assertTrue("Spot Silver ask >= bid", validated.spotSilverAsk >= validated.spotSilverBid)
        assertTrue("Spot Silver high >= low", validated.spotSilverHigh >= validated.spotSilverLow)
        assertTrue("USD/INR ask >= bid", validated.spotInrAsk >= validated.spotInrBid)
        assertTrue("USD/INR high >= low", validated.spotInrHigh >= validated.spotInrLow)
    }

    @Test
    fun testSemanticVersionComparisonAndV6RolloutForUsersAndAdmins() {
        assertTrue(com.example.ui.components.compareSemanticVersions("6.0", "5.0") > 0)
        assertEquals(0, com.example.ui.components.compareSemanticVersions("v6.0", "6.0"))
        assertTrue(com.example.ui.components.compareSemanticVersions("6.1", "6.0") > 0)

        assertEquals(6L, com.example.data.repository.AdminCloudDatabaseRepository.CURRENT_RELEASE_VERSION_CODE)
        assertEquals("6.0", com.example.data.repository.AdminCloudDatabaseRepository.CURRENT_RELEASE_VERSION_NAME)
        assertTrue(com.example.data.repository.AdminCloudDatabaseRepository.ADMIN_USERNAMES.containsAll(listOf("kmjashwanth01", "krsmcxofficial", "ks95025")))

        val v6CloudConfig = com.example.data.repository.CloudAppUpdateConfig(
            id = "app_update",
            latestVersionCode = 6L,
            latestVersionName = "6.0",
            apkDownloadUrl = "https://drive.google.com/file/d/1_mUOUpnr9esxs9QD-M1YAROpnmZTch9b/view?usp=drivesdk",
            releaseNotes = com.example.data.repository.AdminCloudDatabaseRepository.V6_RELEASE_NOTES,
            isForceUpdate = true,
            isUpdateEnabled = true,
            targetUsername = ""
        )

        // Every Admin and regular user on v1.0-v5.0 receives v6.0
        listOf("regular_trader", "kmjashwanth01", "krsmcxofficial", "ks95025").forEach { account ->
            assertTrue(
                "Account $account on v5.0 must receive v6.0 update",
                com.example.ui.components.isRemoteUpdateAvailable(
                    config = v6CloudConfig,
                    currentUsername = account,
                    downloadedReleaseKey = "5.0_5",
                    completedVersionCode = 5L,
                    completedVersionName = "5.0",
                    installedVersionCode = 5L,
                    installedVersionName = "5.0"
                )
            )
            // Once running the v6.0 APK (Build 6, "6.0"), user/admin is NOT prompted repeatedly
            assertFalse(
                "Account $account already on v6.0 APK must not be prompted again",
                com.example.ui.components.isRemoteUpdateAvailable(
                    config = v6CloudConfig,
                    currentUsername = account,
                    installedVersionCode = 6L,
                    installedVersionName = "6.0"
                )
            )
        }
    }

    @Test
    fun testBuildIndicativeRatesFromVijayAndRavindranFeed() {
        val baseFeed = com.example.data.VijayBullionFeed(
            goldBarRate10g = 128500.0,
            goldBarBuy10g = 128100.0,
            silverBarRate1kg = 156200.0,
            silverBarBuy1kg = 155700.0,
            mcxGoldBid = 124100.0,
            mcxGoldAsk = 124180.0,
            mcxGoldLtp = 124140.0,
            mcxSilverBid = 151000.0,
            mcxSilverAsk = 151120.0,
            mcxSilverLtp = 151050.0,
            spotGoldBid = 3510.00,
            spotGoldAsk = 3511.20,
            spotSilverBid = 41.10,
            spotSilverAsk = 41.20,
            spotInrBid = 84.50,
            spotInrAsk = 84.55,
            priceSource = "KRS Live Feed"
        )
        val indicative = com.example.data.VijayBullionApiClient.buildIndicativeRatesFromFeed(baseFeed)
        assertNotNull(indicative)
        assertEquals(3510.00, indicative!!.xauUsd, 0.001)
        assertEquals(41.10, indicative.xagUsd, 0.001)
        assertEquals(84.50, indicative.usdInr, 0.001)
        assertEquals("KRS Live Feed", indicative.sourceLabel)
        assertTrue(indicative.indicativeGold10gInr > 90000.0)
        assertTrue(indicative.indicativeSilver1kgInr > 100000.0)
    }

    @Test
    fun testDailyMovementPositiveNegativeZeroAndOpenIndependence() {
        // Positive movement matches prompt example: 134,150 vs prev close 132,240 -> +1,910 (+1.44%)
        val pos = com.example.widget.WidgetPriceTracker.computePriceChange(134150.0, 132240.0)
        assertTrue(pos.isPositive)
        assertEquals(1910.0, pos.change, 0.001)
        assertEquals(1.44434, pos.changePercent, 0.001)
        assertEquals(
            "▲ +₹1,910 (+1.44%)",
            com.example.widget.WidgetPriceTracker.formatMovementLine(pos, twoDecimals = false, currencySymbol = "₹")
        )

        // Negative movement
        val neg = com.example.widget.WidgetPriceTracker.computePriceChange(165800.0, 166650.0)
        assertTrue(neg.isNegative)
        assertEquals(-850.0, neg.change, 0.001)
        assertEquals(
            "▼ -₹850 (-0.51%)",
            com.example.widget.WidgetPriceTracker.formatMovementLine(neg, twoDecimals = false, currencySymbol = "₹")
        )

        // Zero movement -> grey dot + 0 (0.00%)
        val zero = com.example.widget.WidgetPriceTracker.computePriceChange(52.00, 52.00)
        assertTrue(zero.isZero)
        assertEquals(
            "• $0.00 (0.00%)",
            com.example.widget.WidgetPriceTracker.formatMovementLine(zero, twoDecimals = true, currencySymbol = "$")
        )
        assertEquals(
            com.example.widget.WidgetPriceTracker.SUB_COLOR_NEUTRAL,
            com.example.widget.WidgetPriceTracker.changeColorInt(zero)
        )
    }

    @Test
    fun testWeekendIndicativeInrFormulaCalculations() {
        val gold10gInr = com.example.data.VijayBullionApiClient.computeIndicativeGold10gInr(2650.50, 84.50)
        val silver1kgInr = com.example.data.VijayBullionApiClient.computeIndicativeSilver1kgInr(31.25, 84.50)
        assertEquals(kotlin.math.round((2650.50 / 31.1034768) * 10.0 * 84.50), gold10gInr, 0.01)
        assertEquals(kotlin.math.round((31.25 / 31.1034768) * 1000.0 * 84.50), silver1kgInr, 0.01)
        assertEquals(0.0, com.example.data.VijayBullionApiClient.computeIndicativeGold10gInr(0.0, 84.50), 0.001)
        assertEquals(0.0, com.example.data.VijayBullionApiClient.computeIndicativeSilver1kgInr(31.25, 0.0), 0.001)
    }

    @Test
    fun testDuckDuckGoHtmlParsingAndEntityDecoding() {
        val decoded = JashxKnowledgeDatabase.decodeHtmlEntities("Gold &amp; Silver &quot;2026&quot; &#39;Spot&#39; &#8377;146,300")
        assertEquals("Gold & Silver \"2026\" 'Spot' ₹146,300", decoded)

        val sampleHtml = """
            <div class="result results_links">
                <a class="result__a" href="https://example.com/gold-news">Spot Gold &amp; MCX Silver Rise Today</a>
                <a class="result__snippet" href="https://example.com/gold-news">MCX &amp; global bullion demand climbs &quot;2.4%&quot; amid USD/INR moves.</a>
            </div>
            <div class="result results_links">
                <a class="result__a" href="https://example.com/ai-news">Latest AI Ecosystem Update</a>
                <div class="result__snippet">Open-source reasoning benchmarks accelerate in 2026.</div>
            </div>
        """.trimIndent()

        val results = JashxKnowledgeDatabase.parseDuckDuckGoHtmlResults(sampleHtml, limit = 4)
        assertEquals(2, results.size)
        assertEquals("Spot Gold & MCX Silver Rise Today", results[0].title)
        assertTrue(results[0].snippet.contains("MCX & global bullion demand climbs \"2.4%\""))
        assertEquals("https://example.com/gold-news", results[0].url)
        assertEquals("Latest AI Ecosystem Update", results[1].title)
    }

    @Test
    fun testJashxAiTierQuotaCooldownAndDetection() {
        JashxAiEngine.clearTierCooldowns()
        try {
            val baseMs = 1_700_000_000_000L
            assertTrue(JashxAiEngine.isTierAvailable(com.example.data.AiTier.GROUNDED_PRO, baseMs))
            assertTrue(JashxAiEngine.isTierAvailable(com.example.data.AiTier.LITE, baseMs))

            JashxAiEngine.markTierQuotaCooldown(
                tier = com.example.data.AiTier.GROUNDED_PRO,
                durationMs = 120_000L,
                nowMs = baseMs
            )
            assertFalse(
                "GROUNDED_PRO should be in cooldown right after quota hit",
                JashxAiEngine.isTierAvailable(com.example.data.AiTier.GROUNDED_PRO, baseMs + 30_000L)
            )
            assertTrue(
                "Other tiers must stay immediately available for failover",
                JashxAiEngine.isTierAvailable(com.example.data.AiTier.GROUNDED_LITE, baseMs + 30_000L)
            )
            assertTrue(
                "GROUNDED_PRO should recover automatically once cooldown expires",
                JashxAiEngine.isTierAvailable(com.example.data.AiTier.GROUNDED_PRO, baseMs + 120_000L)
            )

            assertTrue(JashxAiEngine.isQuotaOrRateLimitFailure(RuntimeException("HTTP 429 RESOURCE_EXHAUSTED")))
            assertTrue(JashxAiEngine.isQuotaOrRateLimitFailure(RuntimeException("Quota exceeded for requests")))
            assertFalse(JashxAiEngine.isQuotaOrRateLimitFailure(RuntimeException("Socket timeout connecting to host")))
        } finally {
            JashxAiEngine.clearTierCooldowns()
        }
    }

    @Test
    fun testRavindranBackupParserAndCentMovementMath() {
        val ravindranPayload = "5816\tGOLD $\t2640.20\t2640.80\t2650.00\t2625.00\n" +
            "5817\tSILVER $\t30.91\t30.95\t31.40\t30.82\n" +
            "5818\tINR\t84.60\t84.64\t84.70\t84.50\n" +
            "5819\tGOLD FUTURE\t142450\t142490\t142700\t142100\n" +
            "6183\tSILVER FUTURE\t185050\t185120\t185400\t184900\n" +
            "5824\tGOLD RTGS 99.9\t14620\t14630\t14650\t14590\n" +
            "6093\tSILVER RTGS\t189300\t189440\t189800\t189000"
        val ravindranFeed = com.example.data.VijayBullionApiClient.parseRavindranBroadcast(ravindranPayload)
        assertEquals(2640.20, ravindranFeed.spotGoldBid, 0.001)
        assertEquals(30.91, ravindranFeed.spotSilverBid, 0.001)
        assertEquals(30.95, ravindranFeed.spotSilverAsk, 0.001)
        assertEquals(84.60, ravindranFeed.spotInrBid, 0.001)
        assertEquals(146310.0, ravindranFeed.goldBarRate10g, 0.01)
        assertEquals(146210.0, ravindranFeed.goldBarBuy10g, 0.01)
        assertEquals(189450.0, ravindranFeed.silverBarRate1kg, 0.01)
        assertEquals(189310.0, ravindranFeed.silverBarBuy1kg, 0.01)
        assertEquals("KRS Extended Feed", ravindranFeed.priceSource)

        // Silver Cent previous close $31.40 moved to $30.90 -> -$0.50 (-1.59%)
        val delta = com.example.widget.WidgetPriceTracker.computePriceChange(30.90, 31.40)
        assertTrue(delta.isNegative)
        assertEquals(-0.50, delta.change, 0.001)
        assertEquals(
            "▼ -$0.50 (-1.59%)",
            com.example.widget.WidgetPriceTracker.formatMovementLine(delta, twoDecimals = true, currencySymbol = "$")
        )
    }

    @Test
    fun testMergeWithRavindranBackupAndSpotCentIntegrity() {
        val vijayClosedPartial = VijayBullionFeed(
            goldBarRate10g = 0.0,
            silverBarRate1kg = 0.0,
            mcxGoldBid = 142468.0,
            mcxGoldAsk = 142500.0,
            mcxGoldLtp = 142480.0,
            mcxSilverBid = 185085.0,
            mcxSilverAsk = 185139.0,
            mcxSilverLtp = 185100.0,
            spotGoldBid = 4069.99,
            spotGoldAsk = 4070.55,
            spotSilverBid = 51.90,
            spotSilverAsk = 51.97,
            spotInrBid = 94.09,
            spotInrAsk = 94.12,
            isBroadcastOpen = false,
            hasPhysicalBullionQuotes = false,
            isServerExplicitlyClosed = true,
            priceSource = "KRS Live Feed"
        )
        val ravindranLive = VijayBullionFeed(
            goldBarRate10g = 146300.0,
            silverBarRate1kg = 189440.0,
            mcxGoldBid = 142490.0,
            mcxSilverBid = 185120.0,
            spotGoldBid = 4075.00,
            spotGoldAsk = 4076.00,
            spotSilverBid = 52.50,
            spotSilverAsk = 52.55,
            spotInrBid = 94.20,
            spotInrAsk = 94.25,
            isBroadcastOpen = true,
            hasPhysicalBullionQuotes = true,
            isServerExplicitlyClosed = false,
            priceSource = "KRS Extended Feed"
        )

        val merged = com.example.data.VijayBullionApiClient.mergeWithRavindranBackup(vijayClosedPartial, ravindranLive)
        assertTrue("Ravindran backup must keep broadcast open when supplying live physical desk", merged.isBroadcastOpen)
        assertFalse("Stale Vijay closed flag must clear when Ravindran provides live desk", merged.isServerExplicitlyClosed)
        assertEquals(146300.0, merged.goldBarRate10g, 0.01)
        assertEquals(189440.0, merged.silverBarRate1kg, 0.01)
        // Existing live Vijay Spot Cent prices must NOT be overwritten
        assertEquals(4069.99, merged.spotGoldBid, 0.001)
        assertEquals(51.90, merged.spotSilverBid, 0.001)
        assertEquals(94.09, merged.spotInrBid, 0.001)

        // Fresh Bid with missing Ask (0.0) must align to fresh Bid, NOT fall back to old session Ask ($60.00)
        val priorFeed = VijayBullionFeed(spotSilverBid = 59.95, spotSilverAsk = 60.00)
        val freshBidOnly = VijayBullionFeed(spotSilverBid = 51.90, spotSilverAsk = 0.0)
        val validated = com.example.data.VijayBullionApiClient.autoCorrectAndValidateFeed(freshBidOnly, priorFeed)
        assertEquals(51.90, validated.spotSilverBid, 0.001)
        assertEquals(51.90, validated.spotSilverAsk, 0.001)
    }

    @Test
    fun testApkInstallerDriveFallbackArchiveValidationAndSourceSanitization() {
        val driveId = com.example.util.AppUpdateInstaller.extractGoogleDriveFileId(
            "https://drive.google.com/file/d/1XyZ_987abc/view?usp=sharing"
        )
        assertEquals("1XyZ_987abc", driveId)
        assertEquals(
            "https://drive.usercontent.google.com/download?id=1XyZ_987abc&export=download&confirm=t",
            com.example.util.AppUpdateInstaller.buildDriveUserContentFallbackUrl(driveId!!)
        )
        assertEquals(
            "idFromQuery",
            com.example.util.AppUpdateInstaller.extractGoogleDriveFileId(
                "https://drive.google.com/uc?export=download&id=idFromQuery"
            )
        )

        val tempDir = java.nio.file.Files.createTempDirectory("krs_apk_test").toFile()
        try {
            val htmlFile = java.io.File(tempDir, "warning.apk")
            htmlFile.writeText("<html><body>Google Drive virus scan warning</body></html>")
            assertFalse("HTML warning page must be rejected by ZIP magic check", com.example.util.AppUpdateInstaller.hasZipMagicHeader(htmlFile))

            val zipStubFile = java.io.File(tempDir, "valid_stub.apk")
            java.io.FileOutputStream(zipStubFile).use { out ->
                out.write(byteArrayOf(0x50, 0x4B, 0x03, 0x04))
                out.write(ByteArray(60_000))
            }
            assertTrue("Valid PK archive must pass ZIP magic check", com.example.util.AppUpdateInstaller.hasZipMagicHeader(zipStubFile))
        } finally {
            tempDir.deleteRecursively()
        }

        // Source label sanitizer must scrub dealer names completely
        assertEquals(
            "KRS Live Feed",
            com.example.data.VijayBullionApiClient.sanitizeSourceLabel("Vijay Bullion")
        )
        assertEquals(
            "KRS Live Feed",
            com.example.data.VijayBullionApiClient.sanitizeSourceLabel("Bijay Bullion Live")
        )
        assertEquals(
            "KRS Extended Feed",
            com.example.data.VijayBullionApiClient.sanitizeSourceLabel("Ravindran Jewellers")
        )
        assertEquals(
            "KRS Live Feed + KRS Extended Feed",
            com.example.data.VijayBullionApiClient.sanitizeSourceLabel("Vijay Bullion + Ravindran Jewellers")
        )

        // Closed-market extended merge keeps extended values and fills only missing quotes from fallback
        val extendedPartial = VijayBullionFeed(
            goldBarRate10g = 0.0,
            silverBarRate1kg = 189440.0,
            spotGoldBid = 4075.00,
            priceSource = "KRS Extended Feed"
        )
        val primaryFallback = VijayBullionFeed(
            goldBarRate10g = 146300.0,
            silverBarRate1kg = 188000.0,
            spotGoldBid = 4060.00,
            priceSource = "KRS Live Feed"
        )
        val closedMerged = com.example.data.VijayBullionApiClient.mergeWithPrimaryFallback(extendedPartial, primaryFallback)
        assertEquals(146300.0, closedMerged.goldBarRate10g, 0.01)
        assertEquals(189440.0, closedMerged.silverBarRate1kg, 0.01)
        assertEquals(4075.00, closedMerged.spotGoldBid, 0.001)
        assertEquals("KRS Extended Feed + KRS Live Feed", closedMerged.priceSource)
    }

    @Test
    fun testRavindranOfflineViewIgnoredAnd35YearExpiryAndDeletedUserRevocation() {
        val offlineOnlyPayload = """
            	5816	GOLD (${'$'})	3537.89	3538.06	3538.06	3538.06	
            	5817	SILVER (${'$'})	41.22	41.28	43.23	40.75	
            	5818	INR ₹	92.675	92.685	93.200	92.528	
            	5821	GOLD ${'$'} offline view	0	12687	31037	30545	
            	5874	Silver ${'$'} Offline View 	-	153171	166171	166171	
        """.trimIndent()

        val parsed = com.example.data.VijayBullionApiClient.parseRavindranBroadcast(offlineOnlyPayload)
        assertFalse("Offline market must remain disabled by default", parsed.isOfflineFeedActive)
        assertEquals(0.0, parsed.goldBarRate10g, 0.001)
        assertEquals(0.0, parsed.silverBarRate1kg, 0.001)
        // International Spot Gold / Silver / INR quotes remain intact
        assertEquals(3537.89, parsed.spotGoldBid, 0.001)
        assertEquals(41.22, parsed.spotSilverBid, 0.001)
        assertEquals(92.675, parsed.spotInrBid, 0.001)

        // When market is closed, offline rate rows are enabled and tagged for 1s display
        val parsedOffline = com.example.data.VijayBullionApiClient.parseRavindranBroadcast(
            offlineOnlyPayload,
            includeOfflineRates = true
        )
        assertTrue("Offline feed flag must be active when closed-market offline rates are enabled", parsedOffline.isOfflineFeedActive)
        assertEquals(126880.0, parsedOffline.goldBarRate10g, 0.01)
        assertEquals(153181.0, parsedOffline.silverBarRate1kg, 0.01)
        assertEquals(3537.89, parsedOffline.spotGoldBid, 0.001)
        assertEquals(41.22, parsedOffline.spotSilverBid, 0.001)
        assertEquals(92.675, parsedOffline.spotInrBid, 0.001)

        val validatedOffline = com.example.data.VijayBullionApiClient.autoCorrectAndValidateFeed(
            parsed = parsedOffline,
            fallback = VijayBullionFeed()
        )
        assertTrue("autoCorrectAndValidateFeed must preserve isOfflineFeedActive", validatedOffline.isOfflineFeedActive)
        assertEquals("autoCorrectAndValidateFeed must not double-add +10 markup", 126880.0, validatedOffline.goldBarRate10g, 0.01)
        assertEquals("autoCorrectAndValidateFeed must not double-add +10 markup", 153181.0, validatedOffline.silverBarRate1kg, 0.01)

        val mergedOffline = com.example.data.VijayBullionApiClient.mergeWithPrimaryFallback(
            extended = parsedOffline,
            fallback = VijayBullionFeed(goldBarRate10g = 125000.0, silverBarRate1kg = 150000.0, priceSource = "KRS Live Feed")
        )
        assertTrue("mergeWithPrimaryFallback must preserve isOfflineFeedActive", mergedOffline.isOfflineFeedActive)
        assertEquals(126880.0, mergedOffline.goldBarRate10g, 0.01)
        assertEquals(153181.0, mergedOffline.silverBarRate1kg, 0.01)

        // 35-year future-proof MCX contract expiry rollover (2026 through 2061+)
        fun istCal(year: Int, month: Int, day: Int, hour: Int, minute: Int): java.util.Calendar {
            return java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("Asia/Kolkata")).apply {
                set(year, month, day, hour, minute, 0)
                set(java.util.Calendar.MILLISECOND, 0)
            }
        }
        assertEquals(
            "05 FEB 2027",
            com.example.data.McxRatesRepository.resolveDynamicMcxExpiryLabel(
                isSilver = false,
                cal = istCal(2026, java.util.Calendar.DECEMBER, 10, 12, 0)
            )
        )
        assertEquals(
            "05 MAR 2027",
            com.example.data.McxRatesRepository.resolveDynamicMcxExpiryLabel(
                isSilver = true,
                cal = istCal(2026, java.util.Calendar.DECEMBER, 10, 12, 0)
            )
        )
        assertEquals(
            "05 APR 2045",
            com.example.data.McxRatesRepository.resolveDynamicMcxExpiryLabel(
                isSilver = false,
                cal = istCal(2045, java.util.Calendar.APRIL, 3, 10, 0)
            )
        )
        assertEquals(
            "05 FEB 2062",
            com.example.data.McxRatesRepository.resolveDynamicMcxExpiryLabel(
                isSilver = false,
                cal = istCal(2061, java.util.Calendar.DECEMBER, 15, 10, 0)
            )
        )
        assertEquals(
            "05 MAR 2062",
            com.example.data.McxRatesRepository.resolveDynamicMcxExpiryLabel(
                isSilver = true,
                cal = istCal(2061, java.util.Calendar.DECEMBER, 15, 10, 0)
            )
        )

        // Deleted user revocation immediately signs out, purges registry, and blocks re-sign-in
        val testUser = com.example.util.UserAccountManager.createAccount(
            username = "temp_revoked_trader",
            name = "Temp Trader",
            email = "temp_revoked@example.com",
            phone = "9876543210",
            city = "Coimbatore",
            role = "Bullion Trader"
        )
        assertEquals("temp_revoked_trader", testUser.username)
        assertEquals("temp_revoked_trader", com.example.util.UserAccountManager.currentUser.value?.username)

        com.example.util.UserAccountManager.enforceDeletedUserRevocation(
            username = "temp_revoked_trader",
            email = "temp_revoked@example.com"
        )
        assertTrue(com.example.util.UserAccountManager.isUserLocallyBlockedAsDeleted("temp_revoked_trader", "temp_revoked@example.com"))
        assertEquals(null, com.example.util.UserAccountManager.currentUser.value)
        assertTrue(com.example.util.UserAccountManager.revokedAccountMessage.value.orEmpty().contains("permanently deleted"))
        val retrySignIn = com.example.util.UserAccountManager.signIn("temp_revoked_trader")
        assertFalse(retrySignIn.first)
        com.example.util.UserAccountManager.clearRevokedAccountMessage()
    }

    @Test
    fun testStrictContractFilteringAndNoSyntheticSpreadsAndDirectionalResolution() {
        val mixedBroadcast = """
            3	101	GOLD 22K 916	134000	134500	135000	133500
            3	102	GOLD 999 10GM BAR	146120	146450	146800	145900
            3	103	SILVER 100G BAR	19200	19350	19500	19100
            3	104	SILVER 1KG BAR 999	188900	189350	190100	188200
            2	201	GOLDMCX	142100	142180	142400	141900	142150
            2	202	GOLDM	138000	138050	138200	137900	138020
            2	203	SILVERMCX	184200	184320	184700	183800	184260
            2	204	SILVERM	181000	181100	181400	180700	181050
            1	301	GOLD $	4070.50	4071.20	4080.00	4060.00
            1	302	SILVER $	52.10	52.18	52.50	51.80
            1	303	INR	93.85	93.90	94.05	93.70
        """.trimIndent()

        val parsed = com.example.data.VijayBullionApiClient.parseBroadcast(mixedBroadcast)
        assertEquals(146460.0, parsed.goldBarRate10g, 0.01)
        assertEquals(146130.0, parsed.goldBarBuy10g, 0.01)
        assertEquals(189360.0, parsed.silverBarRate1kg, 0.01)
        assertEquals(188910.0, parsed.silverBarBuy1kg, 0.01)
        assertEquals(142150.0, parsed.mcxGoldLtp, 0.01)
        assertEquals(142100.0, parsed.mcxGoldBid, 0.01)
        assertEquals(142180.0, parsed.mcxGoldAsk, 0.01)
        assertEquals(184260.0, parsed.mcxSilverLtp, 0.01)

        // When ask equals bid (no synthetic +31/+43 markup should be injected)
        val flatSpreadFeed = VijayBullionFeed(
            goldBarRate10g = 146450.0,
            goldBarBuy10g = 146120.0,
            silverBarRate1kg = 189350.0,
            silverBarBuy1kg = 188900.0,
            mcxGoldBid = 142100.0,
            mcxGoldAsk = 142100.0,
            mcxGoldLtp = 142100.0,
            mcxSilverBid = 184200.0,
            mcxSilverAsk = 184200.0,
            mcxSilverLtp = 184200.0,
            spotGoldBid = 4070.50,
            spotGoldAsk = 4070.50,
            spotSilverBid = 52.10,
            spotSilverAsk = 52.10,
            spotInrBid = 93.85,
            spotInrAsk = 93.85
        )
        val validated = com.example.data.VijayBullionApiClient.autoCorrectAndValidateFeed(
            parsed = flatSpreadFeed,
            fallback = VijayBullionFeed()
        )
        assertEquals(142100.0, validated.mcxGoldAsk, 0.01)
        assertEquals(184200.0, validated.mcxSilverAsk, 0.01)

        // Directional resolver never leaves prices white/UNCHANGED
        assertEquals(
            com.example.model.PriceTickDirection.DOWN,
            com.example.widget.WidgetPriceTracker.resolveDisplayDirection(
                tickDir = com.example.model.PriceTickDirection.DOWN,
                currentPrice = 142200.0,
                previousClosePrice = 142000.0
            )
        )
        assertEquals(
            com.example.model.PriceTickDirection.DOWN,
            com.example.widget.WidgetPriceTracker.resolveDisplayDirection(
                tickDir = com.example.model.PriceTickDirection.UNCHANGED,
                currentPrice = 141800.0,
                previousClosePrice = 142100.0
            )
        )
        assertEquals(
            com.example.model.PriceTickDirection.UP,
            com.example.widget.WidgetPriceTracker.resolveDisplayDirection(
                tickDir = com.example.model.PriceTickDirection.UNCHANGED,
                currentPrice = 142100.0,
                previousClosePrice = 142100.0
            )
        )
    }

    @Test
    fun testCommodityContractEqualityIgnoresTimestampAndDetectsRealTicks() {
        val base = com.example.model.CommodityContract(
            id = "gold_999",
            symbol = "GOLD 999",
            name = "Gold 999 Pure Bar (10g)",
            expiry = "Physical",
            type = CommodityType.GOLD,
            unit = ContractUnit.TEN_GRAMS,
            ltp = 146450.0,
            previousClose = 145900.0,
            high = 146800.0,
            low = 145500.0,
            open = 146000.0,
            volume = 100L,
            openInterest = 10L,
            bidPrice = 146120.0,
            bidQty = 5,
            askPrice = 146450.0,
            askQty = 5,
            lastTickDirection = com.example.model.PriceTickDirection.UP,
            bidTickDirection = com.example.model.PriceTickDirection.UP,
            askTickDirection = com.example.model.PriceTickDirection.UP,
            lastUpdatedMillis = 1000L
        )
        val sameTickLaterTime = base.copy(lastUpdatedMillis = 2000L)
        val changedDirection = base.copy(
            askTickDirection = com.example.model.PriceTickDirection.DOWN,
            lastUpdatedMillis = 2000L
        )
        val changedPrice = base.copy(ltp = 146460.0, lastUpdatedMillis = 2000L)

        assertEquals(base, sameTickLaterTime)
        assertEquals(base.hashCode(), sameTickLaterTime.hashCode())
        assertNotEquals(base, changedDirection)
        assertNotEquals(base, changedPrice)
    }

    @Test
    fun testHoldVerifiedLastTickReusesStableLiveFeedInstance() {
        val liveFeed = VijayBullionFeed(
            goldBarRate10g = 146450.0,
            silverBarRate1kg = 189350.0,
            mcxGoldBid = 142100.0,
            mcxGoldAsk = 142180.0,
            mcxGoldLtp = 142150.0,
            spotGoldBid = 4070.50,
            spotSilverBid = 52.10,
            spotInrBid = 93.85,
            serverTime = "02:55:00 PM IST",
            isRealApiConnected = true,
            isAutoCorrected = false
        )
        val held = com.example.data.VijayBullionApiClient.holdVerifiedLastTick(liveFeed)
        assertSame(liveFeed, held)
        assertEquals("02:55:00 PM IST", held.serverTime)
    }
}


