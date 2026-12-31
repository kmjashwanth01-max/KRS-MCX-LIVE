package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ShowChart
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.viewmodel.compose.viewModel
import android.widget.Toast
import com.example.model.*
import com.example.ui.components.*
import com.example.ui.theme.*
import com.example.util.AndroidOemCompatibility
import com.example.util.AppCheckUtil
import com.example.util.NotificationHelper
import com.example.viewmodel.McxViewModel
import com.google.firebase.auth.auth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MainActivity : androidx.appcompat.app.AppCompatActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AndroidOemCompatibility.applyUniversalEdgeToEdge(this, isDarkMode = true)

        // STEP 1: Configure App Check with launch intent before any UI, ViewModels, or Firebase operations
        com.example.util.configureAppCheck(this, intent)

        // Global crash guard to log and prevent uncaught process termination
        try {
            val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
                android.util.Log.e("CrashGuard", "Suppressed crash on ${thread.name}: ${throwable.message}", throwable)
                defaultHandler?.uncaughtException(thread, throwable)
            }
        } catch (_: Throwable) {}

        // 2. Initialize User Account Manager and App Lock safely
        try {
            com.example.util.UserAccountManager.init(this)
        } catch (t: Throwable) {
            android.util.Log.e("MainActivity", "UserAccountManager init failed", t)
        }

        // 3. Setup Notification Channel & Daily Market Open/Close Alerts off the Main Thread
        val appCtxForInit = applicationContext
        lifecycleScope.launch(Dispatchers.IO) {
            try {
                NotificationHelper.createNotificationChannel(appCtxForInit)
                com.example.util.MarketSessionAlertScheduler.scheduleNextAlerts(appCtxForInit)
            } catch (t: Throwable) {
                android.util.Log.e("MainActivity", "NotificationHelper init failed", t)
            }
        }

        setContent {
            val context = androidx.compose.ui.platform.LocalContext.current

            val notificationPermissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestPermission()
            ) { granted ->
                if (granted) {
                    runCatching {
                        com.example.util.MarketSessionAlertScheduler.scheduleNextAlerts(context)
                        com.example.util.MarketSessionAlertScheduler.checkAndDispatchDueSessionAlert(context)
                    }
                }
            }

            val startupPermissionLauncher = rememberLauncherForActivityResult(
                contract = ActivityResultContracts.RequestMultiplePermissions()
            ) { results ->
                runCatching {
                    com.example.util.LocationServiceManager.refreshLocation(context)
                }
                val notifGranted = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    results[Manifest.permission.POST_NOTIFICATIONS] == true) ||
                    NotificationHelper.hasPostNotificationsPermission(context)
                if (notifGranted) {
                    runCatching {
                        com.example.util.MarketSessionAlertScheduler.scheduleNextAlerts(context)
                        com.example.util.MarketSessionAlertScheduler.checkAndDispatchDueSessionAlert(context)
                    }
                }
            }

            val viewModel: McxViewModel = viewModel(
                factory = McxViewModel.provideFactory(application)
            )
            val isDarkMode by viewModel.isDarkMode.collectAsState()
            LaunchedEffect(isDarkMode) {
                AndroidOemCompatibility.applyUniversalEdgeToEdge(this@MainActivity, isDarkMode)
            }
            KrsBullionTheme(darkTheme = isDarkMode) {
                MainAppScreen(
                        viewModel = viewModel,
                        onRequestLocationPermission = {
                            try {
                                if (!com.example.util.LocationServiceManager.hasLocationPermission(context)) {
                                    startupPermissionLauncher.launch(
                                        arrayOf(
                                            Manifest.permission.ACCESS_FINE_LOCATION,
                                            Manifest.permission.ACCESS_COARSE_LOCATION
                                        )
                                    )
                                } else {
                                    com.example.util.LocationServiceManager.refreshLocation(context)
                                }
                            } catch (_: Throwable) {}
                        },
                        onRequestStartupPermissions = {
                            try {
                                val hasLocationPerm = com.example.util.LocationServiceManager.hasLocationPermission(context)
                                if (hasLocationPerm) {
                                    com.example.util.LocationServiceManager.refreshLocation(context)
                                }
                                val missingPermissions = buildList {
                                    if (!hasLocationPerm) {
                                        add(Manifest.permission.ACCESS_FINE_LOCATION)
                                        add(Manifest.permission.ACCESS_COARSE_LOCATION)
                                    }
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                        !NotificationHelper.hasPostNotificationsPermission(context)
                                    ) {
                                        add(Manifest.permission.POST_NOTIFICATIONS)
                                    }
                                }
                                if (missingPermissions.size == 1 &&
                                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                    missingPermissions.first() == Manifest.permission.POST_NOTIFICATIONS
                                ) {
                                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else if (missingPermissions.isNotEmpty()) {
                                    startupPermissionLauncher.launch(missingPermissions.toTypedArray())
                                }
                            } catch (_: Throwable) {}
                        }
                    )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        try {
            val vm = androidx.lifecycle.ViewModelProvider(
                this,
                McxViewModel.provideFactory(application)
            )[McxViewModel::class.java]
            vm.onAppForegrounded()
            vm.recordAppOpen()
            val appCtx = applicationContext
            lifecycleScope.launch(Dispatchers.IO) {
                try {
                    val hasPinnedWidgets = com.example.widget.WidgetPriceTracker.hasActiveWidgetsCached(appCtx, forceRefresh = true)
                    com.example.widget.WidgetLiveTickerService.startSharedWidgetTicker(
                        appCtx,
                        fromForeground = hasPinnedWidgets
                    )
                    com.example.util.MarketSessionAlertScheduler.checkAndDispatchDueSessionAlert(appCtx)
                    com.example.util.MarketSessionAlertScheduler.scheduleNextAlerts(appCtx)
                    com.example.util.AppDiagnosticsManager.checkAndTriggerAutomaticDailySummary(appCtx)
                } catch (t: Throwable) {
                    android.util.Log.e("MainActivity", "Background resume sync failed", t)
                }
            }
        } catch (t: Throwable) {
            android.util.Log.e("MainActivity", "onResume failed", t)
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        com.example.util.configureAppCheck(this, intent)
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainAppScreen(
    viewModel: McxViewModel,
    onRequestLocationPermission: () -> Unit = {},
    onRequestStartupPermissions: () -> Unit = {}
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val activity = context as? androidx.fragment.app.FragmentActivity

    val isDarkMode by viewModel.isDarkMode.collectAsState()
    var selectedTab by remember { mutableIntStateOf(0) }
    var showAlertModal by remember { mutableStateOf(false) }
    var chartRange by remember { mutableStateOf("1s LIVE") }
    var showSettingsModal by remember { mutableStateOf(false) }
    var showCreateAccountFromTools by remember { mutableStateOf(false) }
    var toolsSubTab by remember { mutableIntStateOf(0) }
    var marketDepthContractId by remember { mutableStateOf<String?>(null) }

    val currentUser by com.example.util.UserAccountManager.currentUser.collectAsState()

    val appUpdateConfig by viewModel.appUpdateConfig.collectAsState()
    val updatesHistory by viewModel.updatesHistory.collectAsState()
    val downloadedUpdateKey by viewModel.downloadedUpdateKey.collectAsState()
    val completedUpdateVersionCode by viewModel.completedUpdateVersionCode.collectAsState()
    val completedUpdateVersionName by viewModel.completedUpdateVersionName.collectAsState()
    val completedReleaseKeys by viewModel.completedReleaseKeys.collectAsState()
    val isCheckingForUpdate by viewModel.isCheckingForUpdate.collectAsState()
    val updateCheckMessage by viewModel.updateCheckMessage.collectAsState()
    val isPublishingUpdate by viewModel.isPublishingUpdate.collectAsState()
    val updatePublishMessage by viewModel.updatePublishMessage.collectAsState()
    val updateDismissedForSession by viewModel.updateDismissedForSession.collectAsState()
    val showUpdateDialogExplicitly by viewModel.showUpdateDialogExplicitly.collectAsState()
    val isPreviewingUpdateDialog by viewModel.isPreviewingUpdateDialog.collectAsState()
    val showAdminV4PublishPrompt by viewModel.showAdminV4PublishPrompt.collectAsState()
    val adminV4PublishError by viewModel.adminV4PublishError.collectAsState()

    val announcements by viewModel.announcements.collectAsState()
    val launchPopupAnnouncements by viewModel.launchPopupAnnouncements.collectAsState()
    val isRefreshingAnnouncements by viewModel.isRefreshingAnnouncements.collectAsState()
    val isDeletingAnnouncement by viewModel.isDeletingAnnouncement.collectAsState()
    val isMutatingAnnouncement by viewModel.isMutatingAnnouncement.collectAsState()
    val announcementActionMessage by viewModel.announcementActionMessage.collectAsState()
    val showAnnouncementLaunchDialog by viewModel.showAnnouncementLaunchDialog.collectAsState()

    var firebaseAuthEmail by remember {
        mutableStateOf(
            try { com.google.firebase.Firebase.auth.currentUser?.email.orEmpty() } catch (_: Throwable) { "" }
        )
    }
    DisposableEffect(Unit) {
        val authInstance = try { com.google.firebase.Firebase.auth } catch (_: Throwable) { null }
        val listener = com.google.firebase.auth.FirebaseAuth.AuthStateListener { firebaseAuth ->
            firebaseAuthEmail = firebaseAuth.currentUser?.email.orEmpty()
        }
        authInstance?.addAuthStateListener(listener)
        onDispose {
            authInstance?.removeAuthStateListener(listener)
        }
    }

    // Strictly restrict update/notice deletion to kmjashwanth01@gmail.com, krsmcxofficial@gmail.com, or ks95025@gmail.com
    val isVerifiedCloudAdmin = com.example.data.repository.AdminCloudDatabaseRepository.isAuthorizedAdminEmail(firebaseAuthEmail)
    val isAdminAccount = isVerifiedCloudAdmin ||
        com.example.data.repository.AdminCloudDatabaseRepository.isAuthorizedAdminEmail(currentUser?.email)

    val isAdminDirectoryVisible = (isAdminAccount || isVerifiedCloudAdmin) &&
        ((selectedTab == 3 && toolsSubTab == 0) || showSettingsModal)
    DisposableEffect(isAdminDirectoryVisible, isVerifiedCloudAdmin) {
        viewModel.setAdminDirectoryActive(isAdminDirectoryVisible)
        onDispose {
            if (isAdminDirectoryVisible) {
                viewModel.setAdminDirectoryActive(false)
            }
        }
    }

    val tabRefreshTimestamps = remember { LongArray(3) }
    var lastVerifiedAdminForTabLoad by remember { mutableStateOf(false) }
    LaunchedEffect(selectedTab, toolsSubTab, isAdminAccount, isVerifiedCloudAdmin) {
        val now = System.currentTimeMillis()
        when (selectedTab) {
            1 -> {
                if (announcements.isEmpty() || (now - tabRefreshTimestamps[0]) >= 20_000L) {
                    tabRefreshTimestamps[0] = now
                    viewModel.refreshAnnouncements()
                }
            }
            3 -> {
                if ((now - tabRefreshTimestamps[1]) >= 60_000L) {
                    tabRefreshTimestamps[1] = now
                    com.example.util.UserAccountManager.syncAllAccountsToCloudNow(force = false)
                }
                if (toolsSubTab == 0 && (isAdminAccount || isVerifiedCloudAdmin)) {
                    val adminJustVerified = isVerifiedCloudAdmin && !lastVerifiedAdminForTabLoad
                    if (adminJustVerified || (now - tabRefreshTimestamps[2]) >= 60_000L) {
                        lastVerifiedAdminForTabLoad = isVerifiedCloudAdmin
                        tabRefreshTimestamps[2] = now
                        viewModel.refreshAdminDirectory(force = false)
                    }
                }
            }
        }
    }

    var attemptedAutoSignInKey by remember { mutableStateOf("") }
    LaunchedEffect(isAdminAccount, isVerifiedCloudAdmin, firebaseAuthEmail, currentUser?.username) {
        val activeUser = currentUser ?: return@LaunchedEffect
        val needsCloudLink = firebaseAuthEmail.isBlank() || (isAdminAccount && !isVerifiedCloudAdmin)
        val attemptKey = "${activeUser.username}|$isAdminAccount|$isVerifiedCloudAdmin"
        val shouldAttempt = needsCloudLink &&
            !com.example.util.UserAccountManager.isExplicitlyLoggedOut() &&
            attemptedAutoSignInKey != attemptKey
        if (shouldAttempt) {
            attemptedAutoSignInKey = attemptKey
            try {
                val cm = androidx.credentials.CredentialManager.create(context)
                com.example.util.GoogleAuthManager.attemptAutoSignIn(
                    context = context,
                    credentialManager = cm,
                    onAuthSuccess = { user ->
                        this@LaunchedEffect.launch {
                            val signedEmail = user.email.orEmpty()
                            val handle = signedEmail.substringBefore("@").ifBlank { user.uid }
                            if (com.example.util.UserAccountManager.checkAccountDeletedInCloud(context, handle, signedEmail)) {
                                runCatching { com.google.firebase.Firebase.auth.signOut() }
                                firebaseAuthEmail = ""
                                return@launch
                            }
                            firebaseAuthEmail = signedEmail
                            com.example.util.UserAccountManager.onGoogleSignIn(
                                uid = user.uid,
                                email = user.email,
                                displayName = user.displayName
                            )
                            if (com.example.data.repository.AdminCloudDatabaseRepository.isAuthorizedAdminEmail(signedEmail)) {
                                viewModel.onAdminAuthVerified()
                            } else {
                                viewModel.onAppForegrounded()
                            }
                        }
                    },
                    onUnauthenticated = {},
                    scope = this
                )
            } catch (_: Throwable) {
                // Credential Manager silent sign-in unavailable (e.g., Robolectric or no saved credential)
            }
        }
    }

    var showBannerDeleteConfirm by remember { mutableStateOf(false) }
    var showMainAdminVerifyDialog by remember { mutableStateOf(false) }
    var pendingDeleteUserForTools by remember { mutableStateOf<String?>(null) }
    var confirmedToolsDeleteUser by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(announcementActionMessage) {
        val msg = announcementActionMessage
        if (!msg.isNullOrBlank()) {
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
            viewModel.clearAnnouncementActionMessage()
        }
    }

    LaunchedEffect(updatePublishMessage) {
        val msg = updatePublishMessage
        if (!msg.isNullOrBlank()) {
            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
        }
    }

    val requiresOnboarding by com.example.util.UserAccountManager.requiresOnboarding.collectAsState()

    val remoteUpdate = appUpdateConfig
    val isUpdateAvailable = isRemoteUpdateAvailable(
        config = remoteUpdate,
        currentUsername = currentUser?.username,
        downloadedReleaseKey = downloadedUpdateKey,
        completedVersionCode = completedUpdateVersionCode,
        completedReleaseKeys = completedReleaseKeys,
        completedVersionName = completedUpdateVersionName
    )
    val shouldShowUpdateModal = remoteUpdate != null && (
        (isPreviewingUpdateDialog && showUpdateDialogExplicitly) ||
            (remoteUpdate.isUpdateEnabled && isUpdateAvailable &&
                (showUpdateDialogExplicitly || remoteUpdate.isForceUpdate || !updateDismissedForSession))
        )

    // 1. If newly downloaded or no personal account registered, open Sign In / Create Account page FIRST!
    // Never show an update popup before sign-in completes so Cloud Firestore completion state is verified first.
    if (requiresOnboarding || currentUser == null) {
        Box(modifier = Modifier.fillMaxSize()) {
            AccountAuthScreen(
                onAuthSuccess = {
                    // Successfully authenticated
                }
            )
            if (shouldShowUpdateModal) {
                remoteUpdate?.let { cfg ->
                    AppUpdateDialog(
                        config = cfg,
                        onDismiss = { viewModel.dismissUpdateDialog() },
                        isAdmin = false,
                        isDeletingUpdate = false,
                        onAdminDeleteUpdate = null,
                        onUpdateDownloaded = { downloadedCfg, method ->
                            viewModel.recordUserUpdateDownload(downloadedCfg, method)
                        }
                    )
                }
            }
        }
        return
    }

    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(600L)
        onRequestStartupPermissions()
    }

    BackHandler(enabled = selectedTab != 0) {
        selectedTab = 0
    }

    val density = LocalDensity.current
    var topChromeHeightDp by remember { mutableStateOf(168.dp) }
    var bottomDockHeightDp by remember { mutableStateOf(88.dp) }

    val anyModalOpen = showAlertModal ||
        showSettingsModal ||
        shouldShowUpdateModal ||
        (isAdminAccount && showAdminV4PublishPrompt) ||
        (showAnnouncementLaunchDialog && (launchPopupAnnouncements.isNotEmpty() || announcements.isNotEmpty())) ||
        (isAdminAccount && showBannerDeleteConfirm) ||
        ((isAdminAccount || isVerifiedCloudAdmin) && showMainAdminVerifyDialog) ||
        marketDepthContractId != null ||
        showCreateAccountFromTools

    Box(modifier = Modifier.fillMaxSize()) {
        LiquidGlassAmbientBackdrop(isDarkMode = isDarkMode)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .appleModalBackdropBlur(isActive = anyModalOpen)
        ) {
        val dynamicContentPadding = remember(topChromeHeightDp, bottomDockHeightDp) {
                    PaddingValues(
                        start = 12.dp,
                        end = 12.dp,
                        top = topChromeHeightDp + 8.dp,
                        bottom = bottomDockHeightDp + 12.dp
                    )
                }

                // 1. ON-DEMAND TAB HOST: keeps only the active tab mounted for exact v2.0 smoothness
                val tabStateHolder = rememberSaveableStateHolder()

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clipToBounds()
                ) {
                    tabStateHolder.SaveableStateProvider(key = "main_tab_$selectedTab") {
                        when (selectedTab) {
                                0 -> LiveDashboardTabContent(
                                    viewModel = viewModel,
                                    isActiveTab = true,
                                    isDarkMode = isDarkMode,
                                    chartRange = chartRange,
                                    onChartRangeChange = { chartRange = it },
                                    appUpdateConfig = appUpdateConfig,
                                    currentUsername = currentUser?.username,
                                    downloadedUpdateKey = downloadedUpdateKey,
                                    completedUpdateVersionCode = completedUpdateVersionCode,
                                    completedReleaseKeys = completedReleaseKeys,
                                    completedUpdateVersionName = completedUpdateVersionName,
                                    isAdminAccount = isAdminAccount,
                                    isVerifiedCloudAdmin = isVerifiedCloudAdmin,
                                    announcements = announcements,
                                    contentPadding = dynamicContentPadding,
                                    onOpenNoticesTab = { selectedTab = 1 },
                                    onOpenMarketDepth = { contractId -> marketDepthContractId = contractId },
                                    onRequestAdminVerify = { showMainAdminVerifyDialog = true },
                                    onRequestBannerDeleteConfirm = { showBannerDeleteConfirm = true }
                                )

                                1 -> AnnouncementsTabView(
                                    announcements = announcements,
                                    isDarkMode = isDarkMode,
                                    isRefreshing = isRefreshingAnnouncements,
                                    onRefresh = { viewModel.refreshAnnouncements() },
                                    isAdmin = isAdminAccount,
                                    isDeleting = isDeletingAnnouncement,
                                    isMutating = isMutatingAnnouncement,
                                    onCreateAnnouncement = if (isAdminAccount) {
                                        { title, message, priority ->
                                            if (!isVerifiedCloudAdmin) {
                                                showMainAdminVerifyDialog = true
                                            } else {
                                                viewModel.createAnnouncementAsAdmin(title, message, priority)
                                            }
                                        }
                                    } else null,
                                    onUpdateAnnouncement = if (isAdminAccount) {
                                        { item, title, message, priority, isActive ->
                                            if (!isVerifiedCloudAdmin) {
                                                showMainAdminVerifyDialog = true
                                            } else {
                                                viewModel.updateAnnouncementAsAdmin(
                                                    announcementId = item.id,
                                                    title = title,
                                                    message = message,
                                                    priority = priority,
                                                    isActive = isActive
                                                )
                                            }
                                        }
                                    } else null,
                                    onDeleteAnnouncement = if (isAdminAccount) {
                                        { item ->
                                            if (!isVerifiedCloudAdmin) {
                                                showMainAdminVerifyDialog = true
                                            } else {
                                                viewModel.deleteAnnouncementAsAdmin(item)
                                            }
                                        }
                                    } else null,
                                    contentPadding = dynamicContentPadding
                                )

                                2 -> ChartsTabContent(
                                    viewModel = viewModel,
                                    isActiveTab = true,
                                    contentPadding = dynamicContentPadding
                                )

                                3 -> {
                                    // TOOLS TAB: Organized into Account & Profile, App Settings, and Bullion Tools
                                    val toolsStateHolder = rememberSaveableStateHolder()
                                Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .padding(
                                            start = 12.dp,
                                            end = 12.dp,
                                            top = topChromeHeightDp + 8.dp
                                        )
                                ) {
                                    // Top Segmented Sub-Tab Selector
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 2.dp),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        listOf(
                                            Triple(0, "Account & Profile", Icons.Default.Person),
                                            Triple(1, "App Settings", Icons.Default.Settings),
                                            Triple(2, "Bullion Tools", Icons.Default.Widgets)
                                        ).forEach { (idx, title, icon) ->
                                            val isSelected = toolsSubTab == idx
                                            TerminalPill(
                                                selected = isSelected,
                                                onClick = { toolsSubTab = idx },
                                                isDarkMode = isDarkMode,
                                                accentColor = GoldPrimary,
                                                shape = RoundedCornerShape(12.dp),
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .heightIn(min = 38.dp)
                                                    .testTag("tools_subtab_$idx")
                                            ) {
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                                    horizontalArrangement = Arrangement.Center,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Icon(
                                                        imageVector = icon,
                                                        contentDescription = null,
                                                        modifier = Modifier.size(14.dp),
                                                        tint = if (isSelected) (if (isDarkMode) GoldLight else Color.Black) else GoldPrimary
                                                    )
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text(
                                                        text = title,
                                                        fontSize = 10.sp,
                                                        color = if (isSelected) (if (isDarkMode) GoldLight else Color.Black) else if (isDarkMode) Color.White else Color(0xFF0F172A),
                                                        fontWeight = if (isSelected) FontWeight.ExtraBold else FontWeight.SemiBold,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(4.dp))

                                    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                                        toolsStateHolder.SaveableStateProvider(key = "tools_sub_$toolsSubTab") {
                                            when (toolsSubTab) {
                                                0 -> ToolsAccountSubTabContent(
                                                    viewModel = viewModel,
                                                    currentUser = currentUser,
                                                    appUpdateConfig = appUpdateConfig,
                                                    isDarkMode = isDarkMode,
                                                    isAdminAccount = isAdminAccount,
                                                    isVerifiedCloudAdmin = isVerifiedCloudAdmin,
                                                    confirmedToolsDeleteUser = confirmedToolsDeleteUser,
                                                    onConsumeConfirmedToolsDelete = { confirmedToolsDeleteUser = null },
                                                    onOpenSettingsModal = { showSettingsModal = true },
                                                    onOpenCreateAccountModal = { showCreateAccountFromTools = true },
                                                    onRequestAdminVerifyForDelete = { targetUsername ->
                                                        pendingDeleteUserForTools = targetUsername
                                                        showMainAdminVerifyDialog = true
                                                    },
                                                    onFirebaseEmailUpdated = { firebaseAuthEmail = it },
                                                    bottomPadding = bottomDockHeightDp + 12.dp
                                                )

                                                1 -> ToolsSettingsSubTabContent(
                                                    viewModel = viewModel,
                                                    isDarkMode = isDarkMode,
                                                    onOpenAlertsModal = { showAlertModal = true },
                                                    bottomPadding = bottomDockHeightDp + 12.dp
                                                )

                                                2 -> ToolsBullionSubTabContent(
                                                    viewModel = viewModel,
                                                    isActiveTab = true,
                                                    bottomPadding = bottomDockHeightDp + 12.dp
                                                )
                                            }
                                        }
                                    }
                                    }
                                }
                        }
                    }
                }

                // 2. PINNED APPLE LIQUID GLASS TOP HEADER: JASHX AI Rights, K.R.S. Header, Clock/Weather & Market Status Banner
                val headerGlassBrush = remember(isDarkMode) {
                    if (isDarkMode) {
                        Brush.verticalGradient(
                            colors = listOf(Color(0xDC080C16), Color(0xBD0D1422))
                        )
                    } else {
                        Brush.verticalGradient(
                            colors = listOf(Color(0xECFFFFFF), Color(0xD4F1F5F9))
                        )
                    }
                }
                Column(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .zIndex(2f)
                        .background(headerGlassBrush)
                        .onSizeChanged { size ->
                            val measured = with(density) { size.height.toDp() }
                            if (measured > 40.dp && kotlin.math.abs((measured - topChromeHeightDp).value) > 1f) {
                                topChromeHeightDp = measured
                            }
                        }
                        .testTag("pinned_top_chrome"),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .statusBarsPadding()
                    ) {
                        // Top-Most Legal Attribution Strip
                        Text(
                            text = stringResource(id = R.string.all_rights_reserved_jashx_ai),
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isDarkMode) GoldLight else Color(0xFF78350F),
                            fontSize = 9.5.sp,
                            lineHeight = 11.sp,
                            fontWeight = FontWeight.ExtraBold,
                            letterSpacing = 0.45.sp,
                            textAlign = TextAlign.Center,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 3.dp, bottom = 1.dp, start = 14.dp, end = 14.dp)
                                .testTag("top_all_rights_reserved_jashx_ai")
                        )

                        // 1. TOP BRAND & JASHX AI HEADER ROW
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 2.5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            // Left Brand: K.R.S. Gold & Silver x JASHX AI Logo + Title
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.testTag("app_brand_header")
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.ic_krs_app_logo),
                                    contentDescription = "K.R.S. Gold & Silver Logo",
                                    contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(Color.White)
                                        .border(1.dp, GoldPrimary.copy(alpha = 0.9f), RoundedCornerShape(9.dp))
                                        .padding(1.5.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column {
                                    Text(
                                        text = "K.R.S.",
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = if (isDarkMode) GoldPrimary else GoldLightMode,
                                        fontSize = 16.sp,
                                        lineHeight = 18.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                        letterSpacing = (-0.2).sp
                                    )
                                    Text(
                                        text = "Live MCX Bullion",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (isDarkMode) SilverPrimary.copy(alpha = 0.85f) else TitaniumLightTextSecondary,
                                        fontSize = 9.5.sp,
                                        lineHeight = 11.sp,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }

                            // Right: Frosted Liquid Glass "Powered By JASHX AI" Attribution Badge
                            val badgeShape = remember { RoundedCornerShape(18.dp) }
                            val badgeBg = if (isDarkMode) Color(0xA6161F30) else Color(0xCCFEF3C7)
                            val badgeBorder = if (isDarkMode) GoldPrimary.copy(alpha = 0.65f) else Color(0xFFD97706).copy(alpha = 0.7f)
                            Box(
                                modifier = Modifier
                                    .clip(badgeShape)
                                    .background(badgeBg, badgeShape)
                                    .border(0.9.dp, badgeBorder, badgeShape)
                                    .semantics(mergeDescendants = true) {}
                                    .testTag("top_powered_by_jashx_ai")
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Image(
                                        painter = painterResource(id = R.drawable.ic_jashx_ai_logo),
                                        contentDescription = "JASHX AI Logo",
                                        modifier = Modifier
                                            .size(16.dp)
                                            .clip(CircleShape)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = "Powered By JASHX AI",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isDarkMode) GoldPrimary else Color(0xFF78350F),
                                        fontSize = 10.sp,
                                        lineHeight = 12.sp,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        // 2. SUB-HEADER ACTION RIBBON (Scoped 1-second clock & alert badge to avoid root recomposition)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            TopMarketClockWeatherBadge(
                                viewModel = viewModel,
                                isDarkMode = isDarkMode,
                                onRequestLocationPermission = onRequestLocationPermission,
                                modifier = Modifier.weight(1f).padding(end = 8.dp)
                            )

                            // Right: Crisp Circular Action Buttons (Alerts, Theme, Settings)
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                TopAlertBellButton(
                                    viewModel = viewModel,
                                    isDarkMode = isDarkMode,
                                    onClick = { showAlertModal = true }
                                )

                                TerminalHeaderIconButton(
                                    onClick = { viewModel.toggleTheme() },
                                    isDarkMode = isDarkMode,
                                    testTag = "theme_toggle_button"
                                ) {
                                    Icon(
                                        imageVector = if (isDarkMode) Icons.Default.LightMode else Icons.Default.DarkMode,
                                        contentDescription = if (isDarkMode) "Switch to Light Mode" else "Switch to Dark Mode",
                                        tint = if (isDarkMode) GoldPrimary else Color(0xFFB45309),
                                        modifier = Modifier.size(17.dp)
                                    )
                                }

                                TerminalHeaderIconButton(
                                    onClick = { showSettingsModal = true },
                                    isDarkMode = isDarkMode,
                                    testTag = "top_settings_button"
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Settings,
                                        contentDescription = "Settings & App Lock",
                                        tint = if (isDarkMode) GoldPrimary else Color(0xFFB45309),
                                        modifier = Modifier.size(17.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Mini Always-Active AI Gold & Silver Price Monitor (pinned at top of app)
                    HomeAiPriceMonitorSection(viewModel = viewModel)

                    // Real-Time Market Status & Running Advertisement Banner
                    FloatingAdvertisementBannerHost(viewModel = viewModel)
                    LiquidGlassDivider(
                        accentTint = GoldPrimary,
                        isDarkMode = isDarkMode
                    )
                }

                // 3. FLOATING APPLE LIQUID GLASS NAVIGATION DOCK + Creator Attribution
                val dockShape = remember { RoundedCornerShape(26.dp) }
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .zIndex(2f)
                        .navigationBarsPadding()
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                        .onSizeChanged { size ->
                            val measured = with(density) { size.height.toDp() }
                            if (measured > 40.dp && kotlin.math.abs((measured - bottomDockHeightDp).value) > 1f) {
                                bottomDockHeightDp = measured
                            }
                        },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .liquidGlassSurface(
                                shape = dockShape,
                                isDarkMode = isDarkMode,
                                accentTint = GoldPrimary,
                                elevated = true,
                                borderWidth = 1.dp,
                                cornerRadiusDp = 26.dp
                            )
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 54.dp)
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TerminalNavDockItem(
                                selected = selectedTab == 0,
                                label = "Live",
                                isDarkMode = isDarkMode,
                                onClick = { selectedTab = 0 },
                                modifier = Modifier.weight(1f).testTag("tab_live"),
                                icon = { tint ->
                                    Icon(Icons.AutoMirrored.Filled.ShowChart, contentDescription = "Live", tint = tint, modifier = Modifier.size(20.dp))
                                }
                            )

                            TerminalNavDockItem(
                                selected = selectedTab == 1,
                                label = "Notices",
                                isDarkMode = isDarkMode,
                                onClick = { selectedTab = 1 },
                                modifier = Modifier.weight(1f).testTag("tab_announcements"),
                                icon = { tint ->
                                    BadgedBox(
                                        badge = {
                                            if (announcements.isNotEmpty()) {
                                                Badge(
                                                    containerColor = MarketRed,
                                                    contentColor = Color.White
                                                ) {
                                                    Text("${announcements.size}", fontSize = 8.sp, fontWeight = FontWeight.Bold)
                                                }
                                            }
                                        }
                                    ) {
                                        Icon(Icons.Default.Campaign, contentDescription = "Announcements", tint = tint, modifier = Modifier.size(20.dp))
                                    }
                                }
                            )

                            TerminalNavDockItem(
                                selected = selectedTab == 2,
                                label = "Charts",
                                isDarkMode = isDarkMode,
                                onClick = { selectedTab = 2 },
                                modifier = Modifier.weight(1f).testTag("tab_charts"),
                                icon = { tint ->
                                    Icon(Icons.Default.CandlestickChart, contentDescription = "Charts", tint = tint, modifier = Modifier.size(20.dp))
                                }
                            )

                            TerminalNavDockItem(
                                selected = selectedTab == 3,
                                label = "Tools",
                                isDarkMode = isDarkMode,
                                onClick = { selectedTab = 3 },
                                modifier = Modifier.weight(1f).testTag("tab_tools"),
                                icon = { tint ->
                                    Icon(Icons.Default.Widgets, contentDescription = "Tools", tint = tint, modifier = Modifier.size(20.dp))
                                }
                            )
                        }

                        Text(
                            text = "This app was developed by Jashwanth • Powered By JASHX AI",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isDarkMode) TextMutedSecondary else TitaniumLightTextSecondary,
                            textAlign = TextAlign.Center,
                            fontSize = 9.5.sp,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 5.dp)
                                .testTag("footer_attribution")
                        )
                    }
                }
        } // End blurred main dashboard layer when modal is active

            // Price Alert Configuration Dialog
            if (showAlertModal) {
                PriceAlertsDialogHost(
                    viewModel = viewModel,
                    onDismiss = { showAlertModal = false }
                )
            }

            // Full Settings & App Lock Modal View
            if (showSettingsModal) {
                SettingsDialogHost(
                    viewModel = viewModel,
                    isDarkMode = isDarkMode,
                    isUpdateAvailable = isUpdateAvailable,
                    appUpdateConfig = appUpdateConfig,
                    updatesHistory = updatesHistory,
                    downloadedUpdateKey = downloadedUpdateKey,
                    completedUpdateVersionCode = completedUpdateVersionCode,
                    completedUpdateVersionName = completedUpdateVersionName,
                    completedReleaseKeys = completedReleaseKeys,
                    isCheckingForUpdate = isCheckingForUpdate,
                    updateCheckMessage = updateCheckMessage,
                    isPublishingUpdate = isPublishingUpdate,
                    updatePublishMessage = updatePublishMessage,
                    onDismiss = { showSettingsModal = false },
                    onOpenUpdateDialog = {
                        showSettingsModal = false
                        viewModel.openUpdateDialog(isPreview = !isUpdateAvailable)
                    }
                )
            }

            // WhatsApp/Instagram-style OTA App Update Modal driven by Firestore /updates & /app_config/app_update
            if (shouldShowUpdateModal) {
                remoteUpdate?.let { cfg ->
                    AppUpdateDialog(
                        config = cfg,
                        onDismiss = { viewModel.dismissUpdateDialog() },
                        isAdmin = isAdminAccount,
                        isPreviewMode = isPreviewingUpdateDialog,
                        isDeletingUpdate = isPublishingUpdate,
                        onAdminDeleteUpdate = if (isAdminAccount) {
                            {
                                if (!isVerifiedCloudAdmin) {
                                    showMainAdminVerifyDialog = true
                                } else {
                                    viewModel.deleteAllReleasedUpdatesAsAdmin()
                                }
                            }
                        } else null,
                        onUpdateDownloaded = { downloadedCfg, method ->
                            viewModel.recordUserUpdateDownload(downloadedCfg, method)
                        }
                    )
                }
            } else if (isAdminAccount && showAdminV4PublishPrompt) {
                AdminV4PublishPromptDialog(
                    currentCloudConfig = appUpdateConfig,
                    isPublishing = isPublishingUpdate,
                    errorMessage = adminV4PublishError,
                    onDismiss = { viewModel.dismissAdminV4PublishPrompt() },
                    onPublish = { url, notes, isForce, bypassCache ->
                        viewModel.publishV4ReleaseFromAdminPrompt(
                            apkDownloadUrl = url,
                            releaseNotes = notes,
                            isForceUpdate = isForce,
                            bypassOldCacheLocks = bypassCache
                        )
                    }
                )
            } else if (showAnnouncementLaunchDialog && (launchPopupAnnouncements.isNotEmpty() || announcements.isNotEmpty())) {
                // One-time popup strictly for new future announcements released by Admin
                val isUpdateAvail = isRemoteUpdateAvailable(
                    appUpdateConfig,
                    currentUser?.username,
                    downloadedUpdateKey,
                    completedUpdateVersionCode,
                    completedReleaseKeys,
                    completedUpdateVersionName
                )
                LatestAnnouncementsLaunchDialog(
                    announcements = launchPopupAnnouncements.ifEmpty { announcements },
                    onViewNoticesTab = {
                        viewModel.dismissAnnouncementLaunchDialog()
                        selectedTab = 1
                    },
                    onDismiss = { viewModel.dismissAnnouncementLaunchDialog() },
                    onDownloadUpdate = if (isUpdateAvail && appUpdateConfig != null) {
                        {
                            viewModel.dismissAnnouncementLaunchDialog()
                            viewModel.openUpdateDialog()
                        }
                    } else null
                )
            }

            // Admin-only confirmation dialog when tapping Delete directly on Live Update Banner
            if (isAdminAccount && showBannerDeleteConfirm) {
                AlertDialog(
                    onDismissRequest = { showBannerDeleteConfirm = false },
                    title = {
                        Text("Delete Released Update(s)?", fontWeight = FontWeight.Bold, color = Color(0xFFFF8A80))
                    },
                    text = {
                        Text(
                            text = "Delete all released updates from Cloud Database (/updates), remove update notices, and hide the update prompt for all users?",
                            color = Color.White,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp
                        )
                    },
                    confirmButton = {
                        Button(
                            onClick = {
                                showBannerDeleteConfirm = false
                                viewModel.deleteAllReleasedUpdatesAsAdmin()
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = MarketRed, contentColor = Color.White),
                            modifier = Modifier.testTag("btn_confirm_banner_delete_update")
                        ) {
                            Text("Delete All Updates", fontWeight = FontWeight.Bold)
                        }
                    },
                    dismissButton = {
                        OutlinedButton(onClick = { showBannerDeleteConfirm = false }) {
                            Text("Cancel", color = Color.LightGray)
                        }
                    },
                    shape = RoundedCornerShape(20.dp),
                    containerColor = if (isDarkMode) TerminalCardElevated else TerminalLightCard
                )
            }

            // Admin Cloud Verification Dialog (strictly kmjashwanth01@gmail.com, krsmcxofficial@gmail.com, or ks95025@gmail.com)
            if ((isAdminAccount || isVerifiedCloudAdmin) && showMainAdminVerifyDialog) {
                AlertDialog(
                    onDismissRequest = {
                        showMainAdminVerifyDialog = false
                        pendingDeleteUserForTools = null
                    },
                    title = {
                        Text("Verify Admin Cloud Account", fontWeight = FontWeight.Bold, color = GoldPrimary)
                    },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = "Only authorized Admin accounts (kmjashwanth01@gmail.com, krsmcxofficial@gmail.com, or ks95025@gmail.com) can create, edit, or delete users, updates, or notices in Cloud Database. Tap below to verify your Admin Cloud session:",
                                color = TextWhitePrimary,
                                fontSize = 12.5.sp,
                                lineHeight = 18.sp
                            )
                            com.example.util.GoogleSignInButton(
                                onAuthSuccess = { firebaseUser ->
                                    val signedEmail = firebaseUser.email.orEmpty()
                                    firebaseAuthEmail = signedEmail
                                    com.example.util.UserAccountManager.onGoogleSignIn(
                                        uid = firebaseUser.uid,
                                        email = firebaseUser.email,
                                        displayName = firebaseUser.displayName
                                    )
                                    if (com.example.data.repository.AdminCloudDatabaseRepository.isAuthorizedAdminEmail(signedEmail)) {
                                        showMainAdminVerifyDialog = false
                                        viewModel.onAdminAuthVerified()
                                        val pendingDelete = pendingDeleteUserForTools
                                        if (pendingDelete != null) {
                                            confirmedToolsDeleteUser = pendingDelete
                                            pendingDeleteUserForTools = null
                                        } else {
                                            Toast.makeText(
                                                context,
                                                "Admin verified ($signedEmail).",
                                                Toast.LENGTH_SHORT
                                            ).show()
                                        }
                                    } else {
                                        Toast.makeText(
                                            context,
                                            "Access denied: $signedEmail is not an authorized Admin email.",
                                            Toast.LENGTH_LONG
                                        ).show()
                                    }
                                },
                                onAuthError = { err ->
                                    Toast.makeText(context, err, Toast.LENGTH_LONG).show()
                                }
                            )
                        }
                    },
                    confirmButton = {},
                    dismissButton = {
                        OutlinedButton(onClick = {
                            showMainAdminVerifyDialog = false
                            pendingDeleteUserForTools = null
                        }) {
                            Text("Close", color = SilverPrimary)
                        }
                    },
                    shape = RoundedCornerShape(20.dp),
                    containerColor = if (isDarkMode) TerminalCardElevated else TerminalLightCard
                )
            }

            // MCX Gold & Silver 5-Level Order Book Market Depth Modal
            val activeDepthContractId = marketDepthContractId
            if (activeDepthContractId != null) {
                MarketDepthModalHost(
                    viewModel = viewModel,
                    initialContractId = activeDepthContractId,
                    onDismiss = { marketDepthContractId = null }
                )
            }

            // Create Account Dialog from Tools
            if (showCreateAccountFromTools) {
                CreateAccountDialog(
                    onDismiss = { showCreateAccountFromTools = false },
                    onAccountCreated = { newProfile ->
                        showCreateAccountFromTools = false
                        Toast.makeText(context, "Account ready: @${newProfile.username}", Toast.LENGTH_SHORT).show()
                    }
                )
            }

        }
    }

@Composable
private fun MarketDepthModalHost(
    viewModel: McxViewModel,
    initialContractId: String,
    onDismiss: () -> Unit
) {
    val contracts by viewModel.contracts.collectAsState()
    val isMarketOpen by viewModel.isMarketOpen.collectAsState()
    val marketSessionDetail by viewModel.marketSessionDetail.collectAsState()
    val mcxGold = remember(contracts) { contracts.firstOrNull { it.id == "mcx_gold" } }
    val mcxSilver = remember(contracts) { contracts.firstOrNull { it.id == "mcx_silver" } }
    MarketDepthModal(
        mcxGold = mcxGold,
        mcxSilver = mcxSilver,
        initialContractId = initialContractId,
        isMarketOpen = isMarketOpen,
        marketSessionDetail = marketSessionDetail,
        onDismiss = onDismiss
    )
}

private fun Modifier.warmTabVisibility(isActive: Boolean): Modifier = this
    .zIndex(if (isActive) 1f else -1f)
    .graphicsLayer {
        if (!isActive) {
            alpha = 0f
            translationX = 100_000f
        }
    }
    .focusProperties { canFocus = isActive }
    .then(
        if (isActive) Modifier else Modifier.clearAndSetSemantics {}
    )

@Composable
private fun TerminalNavDockItem(
    selected: Boolean,
    label: String,
    isDarkMode: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: @Composable (Color) -> Unit
) {
    val tint = when {
        selected && isDarkMode -> GoldLight
        selected && !isDarkMode -> GoldLightModeDark
        isDarkMode -> TextMutedSecondary
        else -> TitaniumLightTextSecondary
    }
    val labelColor = when {
        selected && isDarkMode -> GoldLight
        selected && !isDarkMode -> GoldLightModeDark
        isDarkMode -> TextMutedSecondary
        else -> TitaniumLightTextSecondary
    }
    val pillBrush = remember(selected, isDarkMode) {
        if (selected) {
            if (isDarkMode) {
                Brush.verticalGradient(listOf(GoldPrimary.copy(alpha = 0.28f), GoldPrimary.copy(alpha = 0.12f)))
            } else {
                Brush.verticalGradient(listOf(GoldPrimary.copy(alpha = 0.34f), GoldPrimary.copy(alpha = 0.16f)))
            }
        } else {
            Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
        }
    }
    val pillBorder = if (selected) {
        if (isDarkMode) Color.White.copy(alpha = 0.28f) else GoldLightMode.copy(alpha = 0.45f)
    } else {
        Color.Transparent
    }
    val pillShape = RoundedCornerShape(16.dp)

    Column(
        modifier = modifier
            .height(50.dp)
            .padding(horizontal = 2.dp, vertical = 1.dp)
            .clip(pillShape)
            .clickable(
                interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() },
                indication = androidx.compose.material3.ripple(color = GoldPrimary.copy(alpha = 0.18f)),
                onClick = onClick
            )
            .padding(vertical = 2.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .clip(RoundedCornerShape(14.dp))
                .background(pillBrush, RoundedCornerShape(14.dp))
                .then(
                    if (selected) Modifier.border(0.75.dp, pillBorder, RoundedCornerShape(14.dp))
                    else Modifier
                )
                .padding(horizontal = 12.dp, vertical = 3.dp)
        ) {
            icon(tint)
        }
        Spacer(modifier = Modifier.height(1.dp))
        Text(
            text = label,
            color = labelColor,
            fontSize = 9.5.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun TopMarketClockWeatherBadge(
    viewModel: McxViewModel,
    isDarkMode: Boolean,
    onRequestLocationPermission: () -> Unit,
    modifier: Modifier = Modifier
) {
    val marketStatusMode by viewModel.marketStatusMode.collectAsState()
    val isOfflineFeedActive by remember(viewModel) {
        viewModel.activeVijayFeed.map { it.isOfflineFeedActive }.distinctUntilChanged()
    }.collectAsState(initial = viewModel.activeVijayFeed.value.isOfflineFeedActive)
    val locationState by com.example.util.LocationServiceManager.locationState.collectAsState()

    Column(
        modifier = modifier
            .clickable { onRequestLocationPermission() }
            .testTag("header_location_weather_button"),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        if (isOfflineFeedActive) {
            val pillShape = remember { RoundedCornerShape(6.dp) }
            val pillBg = if (isDarkMode) Color(0xFF2B2100) else Color(0xFFFEF3C7)
            val pillBorder = if (isDarkMode) GoldPrimary else Color(0xFFD97706)
            val pillText = if (isDarkMode) GoldPrimary else Color(0xFF92400E)
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .clip(pillShape)
                    .background(pillBg, pillShape)
                    .border(0.85.dp, pillBorder, pillShape)
                    .padding(horizontal = 6.dp, vertical = 1.5.dp)
                    .testTag("top_offline_price_1sec_badge")
            ) {
                Box(
                    modifier = Modifier
                        .size(6.dp)
                        .clip(CircleShape)
                        .background(pillBorder)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text(
                    text = "Offline Price 1sec",
                    style = MaterialTheme.typography.labelSmall,
                    color = pillText,
                    fontSize = 9.5.sp,
                    lineHeight = 11.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
        val headerDotColor = when (marketStatusMode) {
            com.example.model.MarketStatusMode.LIVE_MARKET -> MarketGreen
            com.example.model.MarketStatusMode.DATA_DELAYED -> Color(0xFFFF9800)
            com.example.model.MarketStatusMode.MARKET_CLOSED -> Color(0xFFFF5252)
        }
        val headerLabelColor = when (marketStatusMode) {
            com.example.model.MarketStatusMode.LIVE_MARKET -> if (isDarkMode) MarketGreen else Color(0xFF15803D)
            com.example.model.MarketStatusMode.DATA_DELAYED -> if (isDarkMode) Color(0xFFFF9800) else Color(0xFFC2410C)
            com.example.model.MarketStatusMode.MARKET_CLOSED -> if (isDarkMode) Color(0xFFFF5252) else Color(0xFFB91C1C)
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(headerDotColor)
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = marketStatusMode.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = headerLabelColor,
                    fontSize = 11.5.sp,
                    lineHeight = 13.sp,
                    fontWeight = FontWeight.ExtraBold,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.testTag("top_market_status_label")
                )
            }
            val liveIstClock by viewModel.liveIstClock.collectAsState()
            Text(
                text = "• $liveIstClock",
                style = TabularNumeralStyle,
                color = if (isDarkMode) Color.White.copy(alpha = 0.92f) else Color(0xFF1E293B),
                fontSize = 11.sp,
                lineHeight = 13.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.testTag("top_market_clock_label")
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Default.LocationOn,
                contentDescription = "Live Location & Weather",
                tint = if (isDarkMode) GoldPrimary else Color(0xFFB45309),
                modifier = Modifier.size(11.dp)
            )
            Spacer(modifier = Modifier.width(3.dp))
            Text(
                text = "${locationState.city}: ${String.format(java.util.Locale.US, "%.1f", locationState.temperatureC)}°C • ${locationState.weatherCondition}",
                style = MaterialTheme.typography.labelSmall,
                color = if (isDarkMode) GoldLight else Color(0xFF334155),
                fontSize = 10.sp,
                lineHeight = 12.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun TerminalHeaderIconButton(
    onClick: () -> Unit,
    isDarkMode: Boolean,
    testTag: String,
    content: @Composable BoxScope.() -> Unit
) {
    val bgBrush = remember(isDarkMode) {
        if (isDarkMode) {
            Brush.verticalGradient(listOf(Color(0xBA242D3F), Color(0x9E141B27)))
        } else {
            Brush.verticalGradient(listOf(Color(0xE6FFFFFF), Color(0xCCE8EEF6)))
        }
    }
    val borderBrush = remember(isDarkMode) {
        Brush.linearGradient(
            listOf(
                Color.White.copy(alpha = if (isDarkMode) 0.36f else 0.95f),
                if (isDarkMode) Color.White.copy(alpha = 0.10f) else Color(0xFF94A3B8).copy(alpha = 0.30f)
            )
        )
    }
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(bgBrush, CircleShape)
                .border(0.9.dp, borderBrush, CircleShape),
            content = content
        )
    }
}

@Composable
private fun TopAlertBellButton(
    viewModel: McxViewModel,
    isDarkMode: Boolean,
    onClick: () -> Unit
) {
    val priceAlerts by viewModel.priceAlerts.collectAsState()
    val activeAlertsCount = priceAlerts.count { !it.isTriggered }
    TerminalHeaderIconButton(
        onClick = onClick,
        isDarkMode = isDarkMode,
        testTag = "alert_bell_button"
    ) {
        BadgedBox(
            badge = {
                if (activeAlertsCount > 0) {
                    Badge(
                        containerColor = GoldPrimary,
                        contentColor = Color.Black
                    ) {
                        Text("$activeAlertsCount", fontSize = 9.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        ) {
            Icon(
                imageVector = Icons.Default.NotificationsActive,
                contentDescription = "Price Alerts",
                tint = if (isDarkMode) GoldPrimary else Color(0xFFB45309),
                modifier = Modifier.size(17.dp)
            )
        }
    }
}

private data class BannerRateSnapshot(
    val gold999Ltp: Double = 0.0,
    val silver1kgLtp: Double = 0.0,
    val mcxGoldLtp: Double = 0.0,
    val mcxSilverLtp: Double = 0.0,
    val spotGoldUsd: Double = 0.0,
    val spotSilverUsd: Double = 0.0,
    val spotInr: Double = 0.0
)

@Composable
private fun FloatingAdvertisementBannerHost(
    viewModel: McxViewModel
) {
    fun buildSnapshot(list: List<CommodityContract>): BannerRateSnapshot = BannerRateSnapshot(
        gold999Ltp = list.firstOrNull { it.id == "gold_999" }?.ltp ?: 0.0,
        silver1kgLtp = list.firstOrNull { it.id == "silver_1kg" }?.ltp ?: 0.0,
        mcxGoldLtp = list.firstOrNull { it.id == "mcx_gold" }?.ltp ?: 0.0,
        mcxSilverLtp = list.firstOrNull { it.id == "mcx_silver" }?.ltp ?: 0.0,
        spotGoldUsd = list.firstOrNull { it.id == "spot_gold" }?.ltp ?: 0.0,
        spotSilverUsd = list.firstOrNull { it.id == "spot_silver" }?.ltp ?: 0.0,
        spotInr = list.firstOrNull { it.id == "spot_inr" }?.ltp ?: 0.0
    )
    val initialSnapshot = remember(viewModel) { buildSnapshot(viewModel.contracts.value) }
    val bannerRates by remember(viewModel) {
        viewModel.contracts.map { list -> buildSnapshot(list) }.distinctUntilChanged()
    }.collectAsState(initial = initialSnapshot)
    val isMarketOpen by viewModel.isMarketOpen.collectAsState()
    val isPhysicalBullionOpen by viewModel.isPhysicalBullionOpen.collectAsState()
    val marketStatusMode by viewModel.marketStatusMode.collectAsState()
    val marketSessionDetail by viewModel.marketSessionDetail.collectAsState()
    val priceSource by remember(viewModel) {
        viewModel.activeVijayFeed.map { it.priceSource }.distinctUntilChanged()
    }.collectAsState(initial = viewModel.activeVijayFeed.value.priceSource)
    val isOfflineFeedActive by remember(viewModel) {
        viewModel.activeVijayFeed.map { it.isOfflineFeedActive }.distinctUntilChanged()
    }.collectAsState(initial = viewModel.activeVijayFeed.value.isOfflineFeedActive)
    val lastValidSyncMinute by remember(viewModel) {
        viewModel.lastValidSyncMs.map { it / 60_000L }.distinctUntilChanged()
    }.collectAsState(initial = viewModel.lastValidSyncMs.value / 60_000L)

    FloatingAdvertisementBanner(
        isMarketOpen = isMarketOpen,
        marketStatusText = marketSessionDetail,
        marketSessionDetail = marketSessionDetail,
        goldRate10g = bannerRates.gold999Ltp,
        silverRate1kg = bannerRates.silver1kgLtp,
        mcxGoldLtp = bannerRates.mcxGoldLtp,
        mcxSilverLtp = bannerRates.mcxSilverLtp,
        spotGoldUsd = bannerRates.spotGoldUsd,
        spotSilverUsd = bannerRates.spotSilverUsd,
        spotInr = bannerRates.spotInr,
        isPhysicalBullionOpen = isMarketOpen && isPhysicalBullionOpen,
        marketStatusMode = marketStatusMode,
        lastValidSyncMs = lastValidSyncMinute * 60_000L,
        priceSource = priceSource,
        isOfflineFeedActive = isOfflineFeedActive,
        liveIstClockProvider = { viewModel.liveIstClock.collectAsState().value }
    )
}

@Composable
private fun <T> rememberActiveState(
    flow: StateFlow<T>,
    isActive: Boolean,
    isScrollPaused: State<Boolean>? = null
): T {
    val cached = remember(flow) { mutableStateOf(flow.value) }
    LaunchedEffect(flow, isActive) {
        if (isActive) {
            flow.collect { nextValue ->
                if (isScrollPaused?.value != true) {
                    cached.value = nextValue
                }
            }
        }
    }
    LaunchedEffect(flow, isActive, isScrollPaused) {
        if (isActive && isScrollPaused != null) {
            snapshotFlow { isScrollPaused.value }.collect { paused ->
                if (!paused) {
                    val latest = flow.value
                    if (cached.value != latest) {
                        kotlinx.coroutines.delay(90L)
                        if (isScrollPaused.value != true && cached.value != flow.value) {
                            cached.value = flow.value
                        }
                    }
                }
            }
        }
    }
    return cached.value
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsDialogHost(
    viewModel: McxViewModel,
    isDarkMode: Boolean,
    isUpdateAvailable: Boolean,
    appUpdateConfig: com.example.data.repository.CloudAppUpdateConfig?,
    updatesHistory: List<com.example.data.repository.CloudAppUpdateRecord>,
    downloadedUpdateKey: String?,
    completedUpdateVersionCode: Long,
    completedUpdateVersionName: String?,
    completedReleaseKeys: Set<String>,
    isCheckingForUpdate: Boolean,
    updateCheckMessage: String?,
    isPublishingUpdate: Boolean,
    updatePublishMessage: String?,
    onDismiss: () -> Unit,
    onOpenUpdateDialog: () -> Unit
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val appInstallations by viewModel.appInstallations.collectAsState()
    val updateDownloads by viewModel.updateDownloads.collectAsState()
    val cloudUserAccounts by viewModel.cloudUserAccounts.collectAsState()
    val loginEvents by viewModel.loginEvents.collectAsState()

    androidx.compose.ui.window.Dialog(
        onDismissRequest = onDismiss,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier.fillMaxSize()
        ) {
            LiquidGlassAmbientBackdrop(isDarkMode = isDarkMode)
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = {
                            Text(
                                text = "Settings & Accounts",
                                fontWeight = FontWeight.Bold,
                                color = GoldPrimary,
                                fontSize = 17.sp
                            )
                        },
                        navigationIcon = {
                            IconButton(onClick = onDismiss) {
                                Icon(
                                    Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = "Back",
                                    tint = if (isDarkMode) Color.White else Color(0xFF0F172A)
                                )
                            }
                        },
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = if (isDarkMode) Color(0xCC0A0F1A) else Color(0xE0FFFFFF)
                        )
                    )
                },
                containerColor = Color.Transparent
            ) { innerPad ->
                SettingsView(
                    isDarkMode = isDarkMode,
                    onToggleTheme = { viewModel.toggleTheme() },
                    onSignOut = onDismiss,
                    appUpdateConfig = appUpdateConfig,
                    updatesHistory = updatesHistory,
                    appInstallations = appInstallations,
                    updateDownloads = updateDownloads,
                    cloudUserAccounts = cloudUserAccounts,
                    loginEvents = loginEvents,
                    downloadedUpdateKey = downloadedUpdateKey,
                    completedUpdateVersionCode = completedUpdateVersionCode,
                    completedUpdateVersionName = completedUpdateVersionName,
                    completedReleaseKeys = completedReleaseKeys,
                    isCheckingForUpdate = isCheckingForUpdate,
                    updateCheckMessage = updateCheckMessage,
                    isPublishingUpdate = isPublishingUpdate,
                    updatePublishMessage = updatePublishMessage,
                    onCheckForUpdates = { viewModel.checkForAppUpdate(manualTrigger = true) },
                    onOpenUpdateDialog = onOpenUpdateDialog,
                    onLoadInstallations = { viewModel.loadAppInstallationsForAdmin() },
                    onLoadUpdateDownloads = { viewModel.loadUpdateDownloadsForAdmin() },
                    onLoadCloudUsers = { viewModel.loadCloudUserAccountsForAdmin() },
                    onLoadLoginEvents = { viewModel.loadLoginEventsForAdmin() },
                    onAdminVerified = { viewModel.onAdminAuthVerified() },
                    onUpdateDownloaded = { cfg, method ->
                        viewModel.recordUserUpdateDownload(cfg, method)
                    },
                    onPublishAppUpdate = { code, name, url, notes, force, enabled, targetUser, alsoBroadcast ->
                        onDismiss()
                        viewModel.publishAppUpdateAsAdmin(
                            latestVersionCode = code,
                            latestVersionName = name,
                            apkDownloadUrl = url,
                            releaseNotes = notes,
                            isForceUpdate = force,
                            isUpdateEnabled = enabled,
                            targetUsername = targetUser,
                            alsoBroadcastAnnouncement = alsoBroadcast
                        )
                    },
                    onDeleteAppUpdate = { record ->
                        viewModel.deleteAppUpdateAsAdmin(record)
                    },
                    onDeleteAllReleasedUpdates = {
                        viewModel.deleteAllReleasedUpdatesAsAdmin()
                    },
                    onDeleteUserAccountAsAdmin = { targetUser, pin ->
                        viewModel.deleteUserAccountAsAdmin(targetUser, pin) { _, msg ->
                            Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                        }
                    },
                    onBroadcastCurrentUpdateToAllUsers = { bypassCache ->
                        viewModel.broadcastCurrentUpdateToAllUsersAsAdmin(bypassCache)
                    },
                    onBroadcastCurrentUpdateWithDetails = { bypassCache, apkUrl, releaseNotes, isForce ->
                        viewModel.broadcastCurrentUpdateToAllUsersAsAdmin(
                            bypassOldCacheLocks = bypassCache,
                            isForceUpdate = isForce,
                            preferredApkUrl = apkUrl,
                            preferredReleaseNotes = releaseNotes
                        )
                    },
                    onSetOfficialOpeningPrices = { goldOpen, silverOpen, onResult ->
                        viewModel.setOfficialOpeningPricesAsAdmin(goldOpen, silverOpen, onResult)
                    },
                    modifier = Modifier
                        .padding(innerPad)
                        .padding(14.dp)
                )
            }
        }
    }
}

@Composable
private fun LiveDashboardTabContent(
    viewModel: McxViewModel,
    isActiveTab: Boolean,
    isDarkMode: Boolean,
    chartRange: String,
    onChartRangeChange: (String) -> Unit,
    appUpdateConfig: com.example.data.repository.CloudAppUpdateConfig?,
    currentUsername: String?,
    downloadedUpdateKey: String?,
    completedUpdateVersionCode: Long,
    completedReleaseKeys: Set<String>,
    completedUpdateVersionName: String?,
    isAdminAccount: Boolean,
    isVerifiedCloudAdmin: Boolean,
    announcements: List<com.example.data.repository.CloudAnnouncement>,
    contentPadding: PaddingValues = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
    onOpenNoticesTab: () -> Unit,
    onOpenMarketDepth: (String) -> Unit,
    onRequestAdminVerify: () -> Unit,
    onRequestBannerDeleteConfirm: () -> Unit
) {
    val listState = rememberLazyListState()
    val isScrollingState = remember(listState) {
        derivedStateOf { listState.isScrollInProgress }
    }
    var rateBoardCategory by remember { mutableStateOf(BullionBoardCategory.ALL) }
    val rateBoardContracts = rememberActiveState(viewModel.contracts, isActiveTab, isScrollingState)
    val selectedContractId = rememberActiveState(viewModel.selectedContractId, isActiveTab, isScrollingState)
    val homeIsMarketOpen = rememberActiveState(viewModel.isMarketOpen, isActiveTab, isScrollingState)
    val homeMarketSessionDetail = rememberActiveState(viewModel.marketSessionDetail, isActiveTab, isScrollingState)
    val homeCityRates = rememberActiveState(viewModel.cityRates, isActiveTab, isScrollingState)
    val filteredRateBoard = remember(rateBoardContracts, rateBoardCategory) {
        filterRateBoardContracts(rateBoardContracts, rateBoardCategory)
    }

    val hasRemoteUpdate = remember(
        appUpdateConfig,
        currentUsername,
        downloadedUpdateKey,
        completedUpdateVersionCode,
        completedReleaseKeys,
        completedUpdateVersionName
    ) {
        appUpdateConfig != null && isRemoteUpdateAvailable(
            config = appUpdateConfig,
            currentUsername = currentUsername,
            downloadedReleaseKey = downloadedUpdateKey,
            completedVersionCode = completedUpdateVersionCode,
            completedReleaseKeys = completedReleaseKeys,
            completedVersionName = completedUpdateVersionName
        )
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .testTag("home_live_list"),
        contentPadding = contentPadding,
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (hasRemoteUpdate && appUpdateConfig != null) {
            item(key = "home_update_banner", contentType = "update_banner") {
                AppUpdateBanner(
                    config = appUpdateConfig,
                    onOpenDialog = { viewModel.openUpdateDialog() },
                    isAdmin = isAdminAccount,
                    onAdminDeleteUpdate = if (isAdminAccount) {
                        {
                            if (!isVerifiedCloudAdmin) {
                                onRequestAdminVerify()
                            } else {
                                onRequestBannerDeleteConfirm()
                            }
                        }
                    } else null
                )
            }
        }

        if (announcements.isNotEmpty()) {
            item(key = "home_latest_announcement", contentType = "announcement_banner") {
                TerminalCard(
                    shape = RoundedCornerShape(16.dp),
                    isDarkMode = isDarkMode,
                    accentTint = GoldPrimary,
                    elevated = true,
                    borderWidth = 1.dp,
                    onClick = onOpenNoticesTab,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("admin_official_announcements_card")
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.Campaign,
                                    contentDescription = "Official Announcement",
                                    tint = GoldPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "LATEST KRS ANNOUNCEMENT",
                                    color = if (isDarkMode) GoldPrimary else Color(0xFFB45309),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                            Text(
                                text = "View All (${announcements.size}) >",
                                color = if (isDarkMode) GoldLight else Color(0xFFB45309),
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        val latestItem = announcements.first()
                        Column(modifier = Modifier.fillMaxWidth()) {
                            Text(
                                text = latestItem.title,
                                color = if (isDarkMode) Color.White else Color(0xFF0F172A),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = latestItem.message,
                                color = if (isDarkMode) Color.LightGray else Color(0xFF334155),
                                fontSize = 11.sp,
                                lineHeight = 15.sp
                            )
                        }
                    }
                }
            }
        }

        item(key = "home_physical_bullion", contentType = "physical_bullion_table") {
            HomePhysicalBullionSection(viewModel = viewModel, isActiveTab = isActiveTab, isScrollPaused = isScrollingState)
        }

        item(key = "home_rates_disclaimer", contentType = "rates_disclaimer") {
            RatesDisclaimerBanner(tag = "home_rates_disclaimer_card")
        }

        item(key = "home_mcx_futures", contentType = "mcx_futures_table") {
            HomeMcxFuturesSection(
                viewModel = viewModel,
                isActiveTab = isActiveTab,
                isScrollPaused = isScrollingState,
                onOpenMarketDepth = onOpenMarketDepth
            )
        }

        item(key = "home_spot_cent", contentType = "spot_cent_table") {
            HomeSpotCentSection(viewModel = viewModel, isActiveTab = isActiveTab, isScrollPaused = isScrollingState)
        }

        item(key = "home_widget_promo_rates", contentType = "widget_promo_rates_card") {
            HomeRatesWidgetPromoSection(viewModel = viewModel, isActiveTab = isActiveTab, isScrollPaused = isScrollingState)
        }

        item(key = "home_widget_promo_gold_graph", contentType = "widget_promo_graph_card") {
            HomeGoldGraphWidgetPromoSection(viewModel = viewModel, isActiveTab = isActiveTab, isScrollPaused = isScrollingState)
        }

        item(key = "home_widget_promo_silver_graph", contentType = "widget_promo_graph_card") {
            HomeSilverGraphWidgetPromoSection(viewModel = viewModel, isActiveTab = isActiveTab, isScrollPaused = isScrollingState)
        }

        item(key = "home_krs_rate_board_header", contentType = "krs_rate_board_header") {
            VijayBullionRateBoardHeader(
                selectedCategory = rateBoardCategory,
                onSelectCategory = { rateBoardCategory = it },
                isMarketOpen = homeIsMarketOpen
            )
        }

        items(
            items = filteredRateBoard,
            key = { contract -> "home_rate_board_${contract.id}" },
            contentType = { "krs_rate_board_card" }
        ) { contract ->
            BullionDualRateCard(
                contract = contract,
                isSelected = contract.id == selectedContractId,
                onClick = { viewModel.selectContract(contract.id) }
            )
        }

        item(key = "home_live_chart", contentType = "live_tick_chart") {
            HomeLiveChartSection(
                viewModel = viewModel,
                isActiveTab = isActiveTab,
                isScrollPaused = isScrollingState,
                chartRange = chartRange,
                onChartRangeChange = onChartRangeChange
            )
        }

        item(key = "home_order_book", contentType = "order_book_depth") {
            HomeOrderBookSection(
                viewModel = viewModel,
                isActiveTab = isActiveTab,
                isScrollPaused = isScrollingState,
                onOpenMarketDepth = onOpenMarketDepth
            )
        }

        item(key = "home_city_rates_header", contentType = "city_rates_header") {
            CityRatesSectionHeader(
                isMarketOpen = homeIsMarketOpen,
                marketSessionDetail = homeMarketSessionDetail
            )
        }

        if (!homeIsMarketOpen) {
            item(key = "home_city_rates_closed", contentType = "city_rates_closed") {
                CityRatesClosedCard(marketSessionDetail = homeMarketSessionDetail)
            }
        } else {
            item(key = "home_city_rates_table_header", contentType = "city_rates_table_header") {
                CityRatesTableHeaderCard()
            }
            items(
                items = homeCityRates,
                key = { cityRate -> "home_city_${cityRate.city}" },
                contentType = { "city_rate_row" }
            ) { cityRate ->
                CityRateLazyRowCard(cityRate = cityRate)
            }
        }

        item(key = "home_bottom_spacer", contentType = "spacer") {
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun HomeAiPriceMonitorSection(viewModel: McxViewModel) {
    val monitorState by viewModel.aiPriceMonitorState.collectAsState()
    AiPriceMonitorBanner(
        state = monitorState,
        onAuditNow = { viewModel.triggerAiPriceAudit() }
    )
}

@Composable
private fun HomePhysicalBullionSection(
    viewModel: McxViewModel,
    isActiveTab: Boolean,
    isScrollPaused: State<Boolean>? = null
) {
    val contracts = rememberActiveState(viewModel.contracts, isActiveTab, isScrollPaused)
    val isMarketOpen = rememberActiveState(viewModel.isMarketOpen, isActiveTab, isScrollPaused)
    val isPhysicalBullionOpen = rememberActiveState(viewModel.isPhysicalBullionOpen, isActiveTab, isScrollPaused)
    val marketSessionDetail = rememberActiveState(viewModel.marketSessionDetail, isActiveTab, isScrollPaused)
    val gold999 = remember(contracts) { contracts.firstOrNull { it.id == "gold_999" } }
    val silver1kg = remember(contracts) { contracts.firstOrNull { it.id == "silver_1kg" } }
    PhysicalBullionTableView(
        physicalGold = gold999,
        physicalSilver = silver1kg,
        isPhysicalBullionOpen = isMarketOpen && isPhysicalBullionOpen,
        marketSessionDetail = marketSessionDetail
    )
}

@Composable
private fun HomeMcxFuturesSection(
    viewModel: McxViewModel,
    isActiveTab: Boolean,
    isScrollPaused: State<Boolean>? = null,
    onOpenMarketDepth: (String) -> Unit
) {
    val contracts = rememberActiveState(viewModel.contracts, isActiveTab, isScrollPaused)
    val isMarketOpen = rememberActiveState(viewModel.isMarketOpen, isActiveTab, isScrollPaused)
    val marketSessionDetail = rememberActiveState(viewModel.marketSessionDetail, isActiveTab, isScrollPaused)
    val mcxGold = remember(contracts) { contracts.firstOrNull { it.id == "mcx_gold" } }
    val mcxSilver = remember(contracts) { contracts.firstOrNull { it.id == "mcx_silver" } }
    McxFuturesTableView(
        mcxGold = mcxGold,
        mcxSilver = mcxSilver,
        isMarketOpen = isMarketOpen,
        marketSessionDetail = marketSessionDetail,
        onOpenMarketDepth = onOpenMarketDepth
    )
}

@Composable
private fun HomeSpotCentSection(
    viewModel: McxViewModel,
    isActiveTab: Boolean,
    isScrollPaused: State<Boolean>? = null
) {
    val contracts = rememberActiveState(viewModel.contracts, isActiveTab, isScrollPaused)
    val isMarketOpen = rememberActiveState(viewModel.isMarketOpen, isActiveTab, isScrollPaused)
    val marketSessionDetail = rememberActiveState(viewModel.marketSessionDetail, isActiveTab, isScrollPaused)
    val spotGold = remember(contracts) { contracts.firstOrNull { it.id == "spot_gold" } }
    val spotSilver = remember(contracts) { contracts.firstOrNull { it.id == "spot_silver" } }
    val spotInr = remember(contracts) { contracts.firstOrNull { it.id == "spot_inr" } }
    SpotRatesCentTableView(
        spotGold = spotGold,
        spotSilver = spotSilver,
        spotInr = spotInr,
        isMarketOpen = isMarketOpen,
        marketSessionDetail = marketSessionDetail
    )
}

@Composable
private fun HomeRatesWidgetPromoSection(
    viewModel: McxViewModel,
    isActiveTab: Boolean,
    isScrollPaused: State<Boolean>? = null
) {
    val contracts = rememberActiveState(viewModel.contracts, isActiveTab, isScrollPaused)
    val isMarketOpen = rememberActiveState(viewModel.isMarketOpen, isActiveTab, isScrollPaused)
    val isPhysicalBullionOpen = rememberActiveState(viewModel.isPhysicalBullionOpen, isActiveTab, isScrollPaused)
    val marketSessionDetail = rememberActiveState(viewModel.marketSessionDetail, isActiveTab, isScrollPaused)
    val marketStatusMode = rememberActiveState(viewModel.marketStatusMode, isActiveTab, isScrollPaused)
    val indicativeRates = rememberActiveState(viewModel.indicativeRates, isActiveTab, isScrollPaused)
    val lastValidSyncMinute by remember(viewModel) {
        viewModel.lastValidSyncMs.map { it / 60_000L }.distinctUntilChanged()
    }.collectAsState(initial = viewModel.lastValidSyncMs.value / 60_000L)

    val gold999 = remember(contracts) { contracts.firstOrNull { it.id == "gold_999" } }
    val silver1kg = remember(contracts) { contracts.firstOrNull { it.id == "silver_1kg" } }
    val mcxSilver = remember(contracts) { contracts.firstOrNull { it.id == "mcx_silver" } }
    val spotGold = remember(contracts) { contracts.firstOrNull { it.id == "spot_gold" } }
    val spotSilver = remember(contracts) { contracts.firstOrNull { it.id == "spot_silver" } }
    val spotInr = remember(contracts) { contracts.firstOrNull { it.id == "spot_inr" } }

    BullionRatesWidgetPromoCard(
        goldContract = gold999,
        silverContract = silver1kg,
        mcxSilverContract = mcxSilver,
        spotGoldContract = spotGold,
        spotSilverContract = spotSilver,
        spotInrContract = spotInr,
        isMarketOpen = isMarketOpen,
        isPhysicalBullionOpen = isMarketOpen && isPhysicalBullionOpen,
        marketSessionDetail = marketSessionDetail,
        marketStatusMode = marketStatusMode,
        indicativeRates = indicativeRates,
        lastValidSyncMs = lastValidSyncMinute * 60_000L,
        liveIstClockProvider = { rememberActiveState(viewModel.liveIstClock, isActiveTab, isScrollPaused) }
    )
}

@Composable
private fun HomeGoldGraphWidgetPromoSection(
    viewModel: McxViewModel,
    isActiveTab: Boolean,
    isScrollPaused: State<Boolean>? = null
) {
    val contracts = rememberActiveState(viewModel.contracts, isActiveTab, isScrollPaused)
    val goldHistory by remember(viewModel) {
        viewModel.historyMap.map { it["gold_999"].orEmpty() }.distinctUntilChanged()
    }.collectAsState(initial = viewModel.historyMap.value["gold_999"].orEmpty())
    val isMarketOpen = rememberActiveState(viewModel.isMarketOpen, isActiveTab, isScrollPaused)
    val marketStatusMode = rememberActiveState(viewModel.marketStatusMode, isActiveTab, isScrollPaused)
    val lastValidSyncMinute by remember(viewModel) {
        viewModel.lastValidSyncMs.map { it / 60_000L }.distinctUntilChanged()
    }.collectAsState(initial = viewModel.lastValidSyncMs.value / 60_000L)
    val gold999 = remember(contracts) { contracts.firstOrNull { it.id == "gold_999" } }

    GoldGraphWidgetPromoCard(
        goldContract = gold999,
        goldHistory = goldHistory,
        isMarketOpen = isMarketOpen,
        marketStatusMode = marketStatusMode,
        lastValidSyncMs = lastValidSyncMinute * 60_000L
    )
}

@Composable
private fun HomeSilverGraphWidgetPromoSection(
    viewModel: McxViewModel,
    isActiveTab: Boolean,
    isScrollPaused: State<Boolean>? = null
) {
    val contracts = rememberActiveState(viewModel.contracts, isActiveTab, isScrollPaused)
    val silverHistory by remember(viewModel) {
        viewModel.historyMap.map { it["silver_1kg"].orEmpty() }.distinctUntilChanged()
    }.collectAsState(initial = viewModel.historyMap.value["silver_1kg"].orEmpty())
    val isMarketOpen = rememberActiveState(viewModel.isMarketOpen, isActiveTab, isScrollPaused)
    val marketStatusMode = rememberActiveState(viewModel.marketStatusMode, isActiveTab, isScrollPaused)
    val lastValidSyncMinute by remember(viewModel) {
        viewModel.lastValidSyncMs.map { it / 60_000L }.distinctUntilChanged()
    }.collectAsState(initial = viewModel.lastValidSyncMs.value / 60_000L)
    val silver1kg = remember(contracts) { contracts.firstOrNull { it.id == "silver_1kg" } }

    SilverGraphWidgetPromoCard(
        silverContract = silver1kg,
        silverHistory = silverHistory,
        isMarketOpen = isMarketOpen,
        marketStatusMode = marketStatusMode,
        lastValidSyncMs = lastValidSyncMinute * 60_000L
    )
}

@Composable
private fun HomeKrsRateBoardSection(viewModel: McxViewModel, isActiveTab: Boolean) {
    val contracts = rememberActiveState(viewModel.contracts, isActiveTab)
    val selectedContractId = rememberActiveState(viewModel.selectedContractId, isActiveTab)
    val isMarketOpen = rememberActiveState(viewModel.isMarketOpen, isActiveTab)
    val isPhysicalBullionOpen = rememberActiveState(viewModel.isPhysicalBullionOpen, isActiveTab)
    val marketSessionDetail = rememberActiveState(viewModel.marketSessionDetail, isActiveTab)
    VijayBullionRateBoard(
        contracts = contracts,
        selectedContractId = selectedContractId,
        onSelectContract = { viewModel.selectContract(it) },
        isMarketOpen = isMarketOpen,
        isPhysicalBullionOpen = isMarketOpen && isPhysicalBullionOpen,
        marketSessionDetail = marketSessionDetail
    )
}

@Composable
private fun HomeLiveChartSection(
    viewModel: McxViewModel,
    isActiveTab: Boolean,
    isScrollPaused: State<Boolean>? = null,
    chartRange: String,
    onChartRangeChange: (String) -> Unit
) {
    val selectedContract = rememberActiveState(viewModel.selectedContract, isActiveTab, isScrollPaused)
    val selectedContractId = rememberActiveState(viewModel.selectedContractId, isActiveTab, isScrollPaused)
    val historyMap = rememberActiveState(viewModel.historyMap, isActiveTab, isScrollPaused)
    val isMarketOpen = rememberActiveState(viewModel.isMarketOpen, isActiveTab, isScrollPaused)
    val marketSessionDetail = rememberActiveState(viewModel.marketSessionDetail, isActiveTab, isScrollPaused)
    val historyPoints = remember(historyMap, selectedContractId) {
        historyMap[selectedContractId] ?: emptyList()
    }
    LiveTickChart(
        contract = selectedContract,
        selectedRange = chartRange,
        onSelectRange = onChartRangeChange,
        isMarketOpen = isMarketOpen,
        marketSessionDetail = marketSessionDetail,
        historyPoints = historyPoints
    )
}

@Composable
private fun HomeOrderBookSection(
    viewModel: McxViewModel,
    isActiveTab: Boolean,
    isScrollPaused: State<Boolean>? = null,
    onOpenMarketDepth: (String) -> Unit
) {
    val selectedContract = rememberActiveState(viewModel.selectedContract, isActiveTab, isScrollPaused)
    val isMarketOpen = rememberActiveState(viewModel.isMarketOpen, isActiveTab, isScrollPaused)
    val marketSessionDetail = rememberActiveState(viewModel.marketSessionDetail, isActiveTab, isScrollPaused)
    OrderBookDepthView(
        contract = selectedContract,
        isMarketOpen = isMarketOpen,
        marketSessionDetail = marketSessionDetail,
        onOpenMarketDepthModal = onOpenMarketDepth
    )
}

@Composable
private fun HomeCityRatesSection(viewModel: McxViewModel, isActiveTab: Boolean) {
    val cityRates = rememberActiveState(viewModel.cityRates, isActiveTab)
    val isMarketOpen = rememberActiveState(viewModel.isMarketOpen, isActiveTab)
    val marketSessionDetail = rememberActiveState(viewModel.marketSessionDetail, isActiveTab)
    CityRatesView(
        cityRates = cityRates,
        isMarketOpen = isMarketOpen,
        marketSessionDetail = marketSessionDetail
    )
}

@Composable
private fun JashxAiTabContent(
    viewModel: McxViewModel,
    isActiveTab: Boolean,
    contentPadding: PaddingValues = PaddingValues(12.dp)
) {
    val contracts = rememberActiveState(viewModel.contracts, isActiveTab)
    val isMarketOpen = rememberActiveState(viewModel.isMarketOpen, isActiveTab)
    val aiAnalysisText = rememberActiveState(viewModel.aiAnalysisText, isActiveTab)
    val isGeneratingAi = rememberActiveState(viewModel.isGeneratingAi, isActiveTab)
    val aiErrorMessage = rememberActiveState(viewModel.aiErrorMessage, isActiveTab)
    val livePrediction = rememberActiveState(viewModel.livePrediction, isActiveTab)
    val chatMessages = rememberActiveState(viewModel.chatMessages, isActiveTab)
    val liveVoiceState = rememberActiveState(viewModel.liveVoiceState, isActiveTab)

    val gold999 = remember(contracts) { contracts.firstOrNull { it.id == "gold_999" } }
    val silver1kg = remember(contracts) { contracts.firstOrNull { it.id == "silver_1kg" } }
    val mcxGold = remember(contracts) { contracts.firstOrNull { it.id == "mcx_gold" } }
    val mcxSilver = remember(contracts) { contracts.firstOrNull { it.id == "mcx_silver" } }
    val spotGold = remember(contracts) { contracts.firstOrNull { it.id == "spot_gold" } }
    val spotInr = remember(contracts) { contracts.firstOrNull { it.id == "spot_inr" } }

    JashxAiMarketAnalystView(
        gold999 = gold999,
        silver1kg = silver1kg,
        mcxGold = mcxGold,
        mcxSilver = mcxSilver,
        spotGold = spotGold,
        spotInr = spotInr,
        isMarketOpen = isMarketOpen,
        aiAnalysisText = aiAnalysisText,
        isGenerating = isGeneratingAi,
        errorMessage = aiErrorMessage,
        prediction = livePrediction,
        chatMessages = chatMessages,
        liveVoiceState = liveVoiceState,
        onStartLiveVoice = { viewModel.startLiveVoice(openModal = true) },
        onStopLiveVoice = { viewModel.closeVoiceModal() },
        onSelectVoicePersona = { persona -> viewModel.selectVoicePersona(persona) },
        onClearVoiceError = { viewModel.clearLiveVoiceError() },
        onGenerateAnalysis = { viewModel.requestAiAnalysis() },
        onRefreshPrediction = { viewModel.refreshPrediction() },
        onRefreshLiveFeeds = { viewModel.refreshGeminiLiveFeedsNow(force = true) },
        onAskQuestion = { query -> viewModel.askAiQuestion(query) },
        contentPadding = contentPadding
    )
}

@Composable
private fun ChartsTabContent(
    viewModel: McxViewModel,
    isActiveTab: Boolean,
    contentPadding: PaddingValues = PaddingValues(12.dp)
) {
    val contracts = rememberActiveState(viewModel.contracts, isActiveTab)
    val historyMap = rememberActiveState(viewModel.historyMap, isActiveTab)
    val isMarketOpen = rememberActiveState(viewModel.isMarketOpen, isActiveTab)
    val isPhysicalBullionOpen = rememberActiveState(viewModel.isPhysicalBullionOpen, isActiveTab)
    val marketSessionDetail = rememberActiveState(viewModel.marketSessionDetail, isActiveTab)

    LiveChartsDashboardView(
        contracts = contracts,
        historyMap = historyMap,
        isMarketOpen = isMarketOpen,
        isPhysicalBullionOpen = isMarketOpen && isPhysicalBullionOpen,
        marketSessionDetail = marketSessionDetail,
        isActiveTab = isActiveTab,
        contentPadding = contentPadding,
        liveIstClockProvider = { rememberActiveState(viewModel.liveIstClock, isActiveTab) }
    )
}

@Composable
private fun ToolsBullionSubTabContent(
    viewModel: McxViewModel,
    isActiveTab: Boolean,
    bottomPadding: androidx.compose.ui.unit.Dp = 12.dp
) {
    val listState = rememberLazyListState()
    val isScrollingState = remember(listState) {
        derivedStateOf { listState.isScrollInProgress }
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .testTag("tools_bullion_list"),
        contentPadding = PaddingValues(bottom = bottomPadding),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "tools_widget_promo_rates", contentType = "widget_promo_rates_card") {
            HomeRatesWidgetPromoSection(viewModel = viewModel, isActiveTab = isActiveTab, isScrollPaused = isScrollingState)
        }

        item(key = "tools_widget_promo_gold_graph", contentType = "widget_promo_graph_card") {
            HomeGoldGraphWidgetPromoSection(viewModel = viewModel, isActiveTab = isActiveTab, isScrollPaused = isScrollingState)
        }

        item(key = "tools_widget_promo_silver_graph", contentType = "widget_promo_graph_card") {
            HomeSilverGraphWidgetPromoSection(viewModel = viewModel, isActiveTab = isActiveTab, isScrollPaused = isScrollingState)
        }

        item(key = "tools_city_rates", contentType = "city_rates") {
            HomeCityRatesSection(viewModel = viewModel, isActiveTab = isActiveTab)
        }

        item(key = "tools_jewelry_calc", contentType = "jewelry_calculator") {
            ToolsJewelryCalculatorSection(viewModel = viewModel, isActiveTab = isActiveTab)
        }

        item(key = "tools_bullion_spacer", contentType = "spacer") {
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun ToolsJewelryCalculatorSection(viewModel: McxViewModel, isActiveTab: Boolean) {
    val contracts = rememberActiveState(viewModel.contracts, isActiveTab)
    val activeFeed = rememberActiveState(viewModel.activeVijayFeed, isActiveTab)
    val gold999 = remember(contracts) { contracts.firstOrNull { it.id == "gold_999" } }
    val currentGoldLtp = gold999?.ltp ?: activeFeed.goldBarRate10g

    var jewelryPurity by remember { mutableStateOf(GoldPurity.K22_916) }
    var jewelryWeightGrams by remember { mutableDoubleStateOf(8.0) }
    var jewelryMakingType by remember { mutableStateOf(MakingChargeType.PERCENTAGE) }
    var jewelryMakingRate by remember { mutableDoubleStateOf(12.0) }
    var jewelryIncludeHallmark by remember { mutableStateOf(true) }

    val jewelryBreakdown = remember(
        currentGoldLtp,
        jewelryPurity,
        jewelryWeightGrams,
        jewelryMakingType,
        jewelryMakingRate,
        jewelryIncludeHallmark
    ) {
        if (currentGoldLtp <= 0.0) null
        else {
            val baseRatePerGram = (currentGoldLtp / 10.0) * jewelryPurity.purityFactor
            val metalVal = baseRatePerGram * jewelryWeightGrams
            val makingAmt = when (jewelryMakingType) {
                MakingChargeType.PERCENTAGE -> metalVal * (jewelryMakingRate / 100.0)
                MakingChargeType.FLAT_PER_GRAM -> jewelryMakingRate * jewelryWeightGrams
            }
            val hallmark = if (jewelryIncludeHallmark) 45.0 else 0.0
            val subtotal = metalVal + makingAmt + hallmark
            val gst = subtotal * 0.03
            val halfGst = gst / 2.0
            JewelryBillBreakdown(
                purity = jewelryPurity,
                weightGrams = jewelryWeightGrams,
                baseRatePerGram = baseRatePerGram,
                metalValue = metalVal,
                makingChargeAmount = makingAmt,
                hallmarkFee = hallmark,
                subtotal = subtotal,
                cgstAmount = halfGst,
                sgstAmount = halfGst,
                totalGst = gst,
                grandTotal = subtotal + gst
            )
        }
    }

    JewelryCalculatorView(
        liveGoldLtp = currentGoldLtp,
        purity = jewelryPurity,
        weightGrams = jewelryWeightGrams,
        makingType = jewelryMakingType,
        makingRate = jewelryMakingRate,
        includeHallmark = jewelryIncludeHallmark,
        billBreakdown = jewelryBreakdown,
        onPurityChange = { jewelryPurity = it },
        onWeightChange = { jewelryWeightGrams = it },
        onMakingTypeChange = { jewelryMakingType = it },
        onMakingRateChange = { jewelryMakingRate = it },
        onToggleHallmark = { jewelryIncludeHallmark = it }
    )
}

@Composable
private fun ToolsAccountSubTabContent(
    viewModel: McxViewModel,
    currentUser: com.example.util.UserProfile?,
    appUpdateConfig: com.example.data.repository.CloudAppUpdateConfig?,
    isDarkMode: Boolean,
    isAdminAccount: Boolean,
    isVerifiedCloudAdmin: Boolean,
    confirmedToolsDeleteUser: String?,
    onConsumeConfirmedToolsDelete: () -> Unit,
    onOpenSettingsModal: () -> Unit,
    onOpenCreateAccountModal: () -> Unit,
    onRequestAdminVerifyForDelete: (String) -> Unit,
    onFirebaseEmailUpdated: (String) -> Unit,
    bottomPadding: androidx.compose.ui.unit.Dp = 14.dp
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val listState = rememberLazyListState()
    val hasAdminAccess = isAdminAccount || isVerifiedCloudAdmin

    var userToDeleteWithPinInTools by remember { mutableStateOf<String?>(null) }
    var adminPinInputInTools by remember { mutableStateOf("") }
    var pinErrorTextInTools by remember { mutableStateOf<String?>(null) }
    var userSearchQueryInTools by remember { mutableStateOf("") }

    LaunchedEffect(confirmedToolsDeleteUser) {
        if (!confirmedToolsDeleteUser.isNullOrBlank()) {
            userToDeleteWithPinInTools = confirmedToolsDeleteUser
            adminPinInputInTools = ""
            pinErrorTextInTools = null
            onConsumeConfirmedToolsDelete()
        }
    }

    val filteredInTools: List<com.example.ui.components.UnifiedUserEntry> = if (hasAdminAccess) {
        val allAccounts by com.example.util.UserAccountManager.allAccounts.collectAsState()
        val deletedUserHandles by com.example.util.UserAccountManager.deletedUserHandles.collectAsState()
        val appInstallations by viewModel.appInstallations.collectAsState()
        val updateDownloads by viewModel.updateDownloads.collectAsState()
        val cloudUserAccounts by viewModel.cloudUserAccounts.collectAsState()
        val loginEvents by viewModel.loginEvents.collectAsState()

        val latestTargetBuildInMain = maxOf(
            BuildConfig.VERSION_CODE.toLong(),
            appUpdateConfig?.latestVersionCode ?: BuildConfig.VERSION_CODE.toLong()
        )
        val unifiedUsersList = remember(
            cloudUserAccounts,
            appInstallations,
            updateDownloads,
            loginEvents,
            allAccounts,
            deletedUserHandles,
            latestTargetBuildInMain
        ) {
            com.example.ui.components.buildUnifiedUsersList(
                isAdminAccess = true,
                cloudUserAccounts = cloudUserAccounts,
                appInstallations = appInstallations,
                updateDownloads = updateDownloads,
                loginEvents = loginEvents,
                allAccounts = allAccounts,
                latestTargetVersionCode = latestTargetBuildInMain
            )
        }
        remember(unifiedUsersList, userSearchQueryInTools) {
            if (userSearchQueryInTools.isBlank()) unifiedUsersList
            else {
                val q = userSearchQueryInTools.trim().lowercase()
                unifiedUsersList.filter {
                    it.username.lowercase().contains(q) ||
                        it.name.lowercase().contains(q) ||
                        it.city.lowercase().contains(q) ||
                        it.phone.lowercase().contains(q) ||
                        it.email.lowercase().contains(q)
                }
            }
        }
    } else {
        emptyList()
    }

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .testTag("tools_account_list"),
        contentPadding = PaddingValues(bottom = bottomPadding),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Current User Profile Card
        item(key = "tools_profile_card", contentType = "profile_card") {
            TerminalCard(
                shape = RoundedCornerShape(16.dp),
                isDarkMode = isDarkMode,
                accentTint = GoldPrimary,
                elevated = true,
                borderWidth = 1.dp,
                onClick = onOpenSettingsModal,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("tools_settings_card")
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            val activeInitials = (currentUser?.name ?: "Jashwanth").split(" ")
                                .mapNotNull { it.firstOrNull()?.toString() }
                                .take(2).joinToString("").uppercase()
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(GoldPrimary)
                                    .border(1.5.dp, GoldLight, CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = activeInitials.ifBlank { "KJ" },
                                    color = Color.Black,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.ExtraBold
                                )
                            }
                            Column {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = currentUser?.name ?: "Jashwanth",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isDarkMode) Color.White else Color(0xFF0F172A)
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(4.dp),
                                        color = if (isAdminAccount) GoldPrimary else MarketGreenGlow
                                    ) {
                                        Text(
                                            text = if (isAdminAccount) "ADMIN" else "USER",
                                            color = if (isAdminAccount) Color.Black else MarketGreen,
                                            fontSize = 8.5.sp,
                                            fontWeight = FontWeight.ExtraBold,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                Text(
                                    text = "@${currentUser?.username ?: "jashwanth"} • ${currentUser?.role ?: "Bullion Trader"}",
                                    color = GoldLight,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    HorizontalDivider(color = if (isDarkMode) TitaniumBorder else Color(0xFFE2E8F0))

                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        val phone = currentUser?.phone.orEmpty()
                        val city = currentUser?.city ?: "Coimbatore"
                        val email = currentUser?.email.orEmpty()
                        if (phone.isNotBlank() || city.isNotBlank()) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                if (phone.isNotBlank()) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Icon(Icons.Default.Phone, contentDescription = null, tint = GoldLight, modifier = Modifier.size(13.dp))
                                        Text(phone, color = if (isDarkMode) Color.LightGray else Color(0xFF334155), fontSize = 11.sp)
                                    }
                                }
                                if (city.isNotBlank()) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Icon(Icons.Default.LocationOn, contentDescription = null, tint = GoldLight, modifier = Modifier.size(13.dp))
                                        Text(city, color = if (isDarkMode) Color.LightGray else Color(0xFF334155), fontSize = 11.sp)
                                    }
                                }
                            }
                        }
                        if (email.isNotBlank()) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Icon(Icons.Default.Email, contentDescription = null, tint = GoldLight, modifier = Modifier.size(13.dp))
                                Text(email, color = GoldLight.copy(alpha = 0.9f), fontSize = 11.sp)
                            }
                        }
                        val openTime = currentUser?.lastOpenedAt?.takeIf { it > 0L } ?: System.currentTimeMillis()
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            Icon(Icons.Default.Schedule, contentDescription = "Last Opened Date & Time", tint = GoldPrimary, modifier = Modifier.size(13.dp))
                            Text(
                                text = "Last opened: ${formatLastUsedDateTime(openTime)}",
                                color = GoldLight,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.testTag("current_user_last_opened")
                            )
                        }
                    }

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = onOpenCreateAccountModal,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = GoldPrimary),
                            border = androidx.compose.foundation.BorderStroke(1.dp, GoldPrimary),
                            modifier = Modifier.weight(1f).height(40.dp).testTag("btn_tools_create_account")
                        ) {
                            Icon(Icons.Default.PersonAdd, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Switch / Create", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        Button(
                            onClick = onOpenSettingsModal,
                            colors = ButtonDefaults.buttonColors(containerColor = GoldPrimary, contentColor = Color.Black),
                            modifier = Modifier.weight(1f).height(40.dp).testTag("btn_tools_open_settings_modal")
                        ) {
                            Icon(Icons.Default.Tune, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("All Settings", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        // 2. 4-Digit App Lock & Biometrics
        item(key = "tools_app_lock", contentType = "app_lock_card") {
            TerminalCard(
                shape = RoundedCornerShape(16.dp),
                isDarkMode = isDarkMode,
                elevated = true,
                borderWidth = 1.dp,
                modifier = Modifier.fillMaxWidth().testTag("tools_app_lock_card")
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(
                                imageVector = Icons.Default.Lock,
                                contentDescription = null,
                                tint = GoldPrimary,
                                modifier = Modifier.size(22.dp)
                            )
                            Column {
                                Text(
                                    text = "4-Digit PIN App Lock & Security",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isDarkMode) Color.White else Color(0xFF0F172A)
                                )
                                val isPinConfigured = !currentUser?.pin4Digit.isNullOrBlank()
                                Text(
                                    text = if (isPinConfigured) "App Lock is ACTIVE • Protected by 4-digit PIN" else "No PIN set • Tap below to configure",
                                    color = if (isPinConfigured) MarketGreen else Color.LightGray,
                                    fontSize = 11.sp
                                )
                            }
                        }
                    }
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { com.example.util.UserAccountManager.lockApp() },
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isDarkMode) Color(0x5220242C) else Color(0xFF1E293B),
                                contentColor = GoldPrimary
                            ),
                            border = androidx.compose.foundation.BorderStroke(0.85.dp, GoldPrimary.copy(alpha = 0.55f)),
                            modifier = Modifier.weight(1f).height(40.dp).testTag("btn_tools_lock_now")
                        ) {
                            Icon(Icons.Default.LockClock, contentDescription = null, modifier = Modifier.size(14.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Lock App Now", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        }
                        OutlinedButton(
                            onClick = onOpenSettingsModal,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = if (isDarkMode) Color.White else Color(0xFF0F172A)),
                            border = androidx.compose.foundation.BorderStroke(1.dp, if (isDarkMode) TitaniumBorder else Color(0xFFCBD5E1)),
                            modifier = Modifier.weight(1f).height(40.dp)
                        ) {
                            Text("Configure PIN", fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }

        // 3. Registered Users Directory — Admin-only, virtualized across LazyColumn items
        if (hasAdminAccess) {
            item(key = "tools_users_header", contentType = "users_header") {
                TerminalCard(
                    shape = RoundedCornerShape(16.dp),
                    isDarkMode = isDarkMode,
                    accentTint = GoldPrimary,
                    elevated = true,
                    borderWidth = 1.dp,
                    modifier = Modifier.fillMaxWidth().testTag("tools_registered_users_card")
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        val updatedToolsCount = filteredInTools.count { it.isUpdatedToLatest }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier.weight(1f),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(Icons.Default.PeopleAlt, contentDescription = null, tint = GoldPrimary, modifier = Modifier.size(20.dp))
                                Text(
                                    text = "Registered Users (${filteredInTools.size})",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isDarkMode) Color.White else Color(0xFF0F172A)
                                )
                                if (filteredInTools.isNotEmpty()) {
                                    Surface(shape = RoundedCornerShape(4.dp), color = MarketGreenGlow) {
                                        Text(
                                            text = "Updated: $updatedToolsCount/${filteredInTools.size}",
                                            color = MarketGreen,
                                            fontSize = 8.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier
                                                .padding(horizontal = 5.dp, vertical = 1.5.dp)
                                                .testTag("tools_updated_users_count_badge")
                                        )
                                    }
                                }
                            }
                            IconButton(
                                onClick = {
                                    com.example.util.UserAccountManager.syncAllAccountsToCloudNow(force = true)
                                    viewModel.refreshAdminDirectory(force = true)
                                    Toast.makeText(
                                        context,
                                        "Syncing latest users & updates from Cloud Firestore...",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(Icons.Default.Refresh, contentDescription = "Refresh Users", tint = GoldPrimary, modifier = Modifier.size(18.dp))
                            }
                        }

                        if (isAdminAccount && !isVerifiedCloudAdmin) {
                            val adminHintEmail = currentUser?.email?.takeIf {
                                com.example.data.repository.AdminCloudDatabaseRepository.isAuthorizedAdminEmail(it)
                            } ?: "kmjashwanth01@gmail.com"
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Color(0xFF450A0A).copy(alpha = 0.6f),
                                border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFFF8A80).copy(alpha = 0.5f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(10.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = "Verify Cloud Admin ($adminHintEmail) to load all remote users & updated versions from Firestore:",
                                        color = Color(0xFFFFC5C5),
                                        fontSize = 10.5.sp,
                                        lineHeight = 14.sp
                                    )
                                    com.example.util.GoogleSignInButton(
                                        modifier = Modifier.testTag("tools_directory_google_verify_btn"),
                                        onAuthSuccess = { firebaseUser ->
                                            val signedEmail = firebaseUser.email.orEmpty()
                                            onFirebaseEmailUpdated(signedEmail)
                                            com.example.util.UserAccountManager.onGoogleSignIn(
                                                uid = firebaseUser.uid,
                                                email = firebaseUser.email,
                                                displayName = firebaseUser.displayName
                                            )
                                            if (com.example.data.repository.AdminCloudDatabaseRepository.isAuthorizedAdminEmail(signedEmail)) {
                                                viewModel.onAdminAuthVerified()
                                                Toast.makeText(context, "Cloud Admin verified ($signedEmail).", Toast.LENGTH_SHORT).show()
                                            } else {
                                                Toast.makeText(context, "Access denied: $signedEmail is not an authorized Admin email.", Toast.LENGTH_LONG).show()
                                            }
                                        },
                                        onAuthError = { err ->
                                            Toast.makeText(context, err, Toast.LENGTH_LONG).show()
                                        }
                                    )
                                }
                            }
                        }

                        OutlinedTextField(
                            value = userSearchQueryInTools,
                            onValueChange = { userSearchQueryInTools = it },
                            placeholder = { Text("Search by name, username, city...", fontSize = 11.sp) },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = GoldPrimary, modifier = Modifier.size(16.dp)) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().height(50.dp).testTag("tools_user_search_input"),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = GoldPrimary,
                                unfocusedBorderColor = if (isDarkMode) TitaniumBorder else Color(0xFFCBD5E1)
                            )
                        )
                    }
                }
            }

            items(
                items = filteredInTools,
                key = { "tools_user_${it.username}" },
                contentType = { "tools_user_item" }
            ) { uEntry ->
                val isEntryAdmin = uEntry.role.contains("Admin", ignoreCase = true) ||
                    com.example.data.repository.AdminCloudDatabaseRepository.isAuthorizedAdminUsernameOrEmail(uEntry.username, uEntry.email) ||
                    uEntry.username.equals("jashwanth", ignoreCase = true)
                val uInitials = uEntry.name.split(" ").mapNotNull { it.firstOrNull()?.toString() }.take(2).joinToString("").uppercase()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .terminalSurface(
                            shape = RoundedCornerShape(14.dp),
                            isDarkMode = isDarkMode,
                            accentTint = if (isEntryAdmin) GoldPrimary else null,
                            elevated = false,
                            borderWidth = 1.dp
                        )
                        .testTag("tools_user_item_${uEntry.username}")
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(CircleShape)
                                        .background(if (isEntryAdmin) GoldPrimary else if (isDarkMode) TitaniumBackground else Color(0xFFE2E8F0))
                                        .border(1.dp, GoldLight, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = uInitials.ifBlank { "U" },
                                        color = if (isEntryAdmin) Color.Black else if (isDarkMode) Color.White else Color(0xFF0F172A),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.ExtraBold
                                    )
                                }
                                Column {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(uEntry.name, color = if (isDarkMode) Color.White else Color(0xFF0F172A), fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                        Text("@${uEntry.username}", color = GoldLight, fontSize = 10.5.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                    Text(uEntry.role, color = if (isEntryAdmin) GoldPrimary else TextDimTertiary, fontSize = 9.5.sp)
                                }
                            }

                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Surface(
                                    shape = RoundedCornerShape(4.dp),
                                    color = if (isEntryAdmin) GoldPrimary else MarketGreenGlow
                                ) {
                                    Text(
                                        text = if (isEntryAdmin) "ADMIN" else "USER",
                                        color = if (isEntryAdmin) Color.Black else MarketGreen,
                                        fontSize = 8.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                                    )
                                }
                                if (!isEntryAdmin) {
                                    IconButton(
                                        onClick = {
                                            if (!isVerifiedCloudAdmin) {
                                                onRequestAdminVerifyForDelete(uEntry.username)
                                                Toast.makeText(
                                                    context,
                                                    "Verify Admin Cloud Google account to delete @${uEntry.username}.",
                                                    Toast.LENGTH_SHORT
                                                ).show()
                                            } else {
                                                userToDeleteWithPinInTools = uEntry.username
                                                adminPinInputInTools = ""
                                                pinErrorTextInTools = null
                                            }
                                        },
                                        modifier = Modifier.size(48.dp).testTag("btn_tools_delete_user_${uEntry.username}")
                                    ) {
                                        Icon(Icons.Default.Delete, contentDescription = "Delete User", tint = MarketRed, modifier = Modifier.size(16.dp))
                                    }
                                } else {
                                    Icon(
                                        imageVector = Icons.Default.VerifiedUser,
                                        contentDescription = "Protected Admin Account",
                                        tint = GoldPrimary,
                                        modifier = Modifier.padding(horizontal = 6.dp).size(16.dp)
                                    )
                                }
                            }
                        }

                        if (uEntry.phone.isNotBlank() || uEntry.city.isNotBlank()) {
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                if (uEntry.phone.isNotBlank()) {
                                    Text(uEntry.phone, color = Color.LightGray, fontSize = 9.sp)
                                }
                                if (uEntry.city.isNotBlank()) {
                                    Text(uEntry.city, color = Color.LightGray, fontSize = 9.sp)
                                }
                            }
                        }

                        if (uEntry.versionCode > 0L) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                val verLabel = buildString {
                                    append("v${uEntry.versionName.ifBlank { "1.0" }} (Build ${uEntry.versionCode})")
                                    if (uEntry.deviceModel.isNotBlank()) {
                                        append(" • ${uEntry.deviceModel}")
                                    }
                                }
                                Text(
                                    text = verLabel,
                                    color = Color.LightGray,
                                    fontSize = 9.sp,
                                    modifier = Modifier.weight(1f)
                                )
                                Surface(
                                    shape = RoundedCornerShape(4.dp),
                                    color = if (uEntry.isUpdatedToLatest) MarketGreenGlow else Color(0xFF451A03)
                                ) {
                                    Text(
                                        text = if (uEntry.isUpdatedToLatest) "UPDATED" else "OLDER BUILD",
                                        color = if (uEntry.isUpdatedToLatest) MarketGreen else GoldPrimary,
                                        fontSize = 7.5.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        modifier = Modifier
                                            .padding(horizontal = 5.dp, vertical = 1.5.dp)
                                            .testTag("tools_user_update_badge_${uEntry.username}")
                                    )
                                }
                            }
                        }

                        val dispMs = maxOf(uEntry.lastUsedTimeMs, uEntry.registeredTimeMs)
                        if (dispMs > 0L) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                Icon(Icons.Default.Schedule, contentDescription = null, tint = GoldPrimary, modifier = Modifier.size(11.dp))
                                Text(
                                    text = "Last opened: ${formatLastUsedDateTime(dispMs)}",
                                    color = GoldLight,
                                    fontSize = 9.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.testTag("tools_user_directory_last_used_${uEntry.username}")
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "tools_account_spacer", contentType = "spacer") {
            Spacer(modifier = Modifier.height(16.dp))
        }
    }

    if (hasAdminAccess && userToDeleteWithPinInTools != null) {
        val targetUser = userToDeleteWithPinInTools ?: ""
        AlertDialog(
            onDismissRequest = {
                userToDeleteWithPinInTools = null
                adminPinInputInTools = ""
                pinErrorTextInTools = null
            },
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Default.DeleteForever, contentDescription = null, tint = MarketRed)
                    Text("Delete User Account", fontWeight = FontWeight.Bold, color = MarketRed)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Are you sure you want to permanently delete user @$targetUser from the app and database?",
                        color = Color.White,
                        fontSize = 13.sp
                    )
                    Text(
                        text = "This action is permanent and cannot be undone. Enter the 4-digit Admin PIN to delete:",
                        color = Color.LightGray,
                        fontSize = 11.5.sp
                    )
                    OutlinedTextField(
                        value = adminPinInputInTools,
                        onValueChange = {
                            if (it.length <= 4 && it.all { char -> char.isDigit() }) {
                                adminPinInputInTools = it
                                pinErrorTextInTools = null
                            }
                        },
                        label = { Text("Admin Security PIN") },
                        placeholder = { Text("Enter 4-digit PIN") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        isError = pinErrorTextInTools != null,
                        supportingText = pinErrorTextInTools?.let { { Text(it, color = MarketRed) } },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("tools_admin_delete_pin_input"),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = GoldPrimary,
                            unfocusedBorderColor = TitaniumBorder,
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        )
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (!com.example.util.AdminSecurityHelper.verifyAdminDeletionPin(adminPinInputInTools)) {
                            pinErrorTextInTools = "Incorrect PIN code. Access denied."
                        } else {
                            viewModel.deleteUserAccountAsAdmin(targetUser, adminPinInputInTools) { _, msg ->
                                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                            }
                            userToDeleteWithPinInTools = null
                            adminPinInputInTools = ""
                            pinErrorTextInTools = null
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MarketRed, contentColor = Color.White),
                    modifier = Modifier.testTag("btn_tools_confirm_delete_user_pin")
                ) {
                    Text("Delete Permanently", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                OutlinedButton(onClick = {
                    userToDeleteWithPinInTools = null
                    adminPinInputInTools = ""
                    pinErrorTextInTools = null
                }) {
                    Text("Cancel", color = Color.LightGray)
                }
            },
            shape = RoundedCornerShape(20.dp),
            containerColor = TerminalCardElevated
        )
    }
}

@Composable
private fun ToolsSettingsSubTabContent(
    viewModel: McxViewModel,
    isDarkMode: Boolean,
    onOpenAlertsModal: () -> Unit,
    bottomPadding: androidx.compose.ui.unit.Dp = 14.dp
) {
    val listState = rememberLazyListState()
    val priceAlerts by viewModel.priceAlerts.collectAsState()

    LazyColumn(
        state = listState,
        modifier = Modifier
            .fillMaxSize()
            .testTag("tools_settings_list"),
        contentPadding = PaddingValues(bottom = bottomPadding),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item(key = "tools_theme_card") {
            TerminalCard(
                shape = RoundedCornerShape(16.dp),
                isDarkMode = isDarkMode,
                elevated = true,
                borderWidth = 1.dp,
                modifier = Modifier.fillMaxWidth().testTag("theme_settings_card")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = if (isDarkMode) Icons.Default.DarkMode else Icons.Default.LightMode,
                            contentDescription = "Theme Mode",
                            tint = if (isDarkMode) GoldPrimary else Color(0xFFB45309),
                            modifier = Modifier.size(26.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = if (isDarkMode) "Dark Titanium Mode" else "Light Platinum Mode",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (isDarkMode) Color.White else Color(0xFF0F172A)
                            )
                            Text(
                                text = "High-contrast bullion display • Exact rates untouched",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isDarkMode) TextDimTertiary else Color(0xFF64748B),
                                fontSize = 11.sp
                            )
                        }
                    }
                    Switch(
                        checked = isDarkMode,
                        onCheckedChange = { viewModel.setDarkMode(it) }
                    )
                }
            }
        }

        item(key = "tools_alerts_card") {
            TerminalCard(
                shape = RoundedCornerShape(16.dp),
                isDarkMode = isDarkMode,
                elevated = true,
                borderWidth = 1.dp,
                modifier = Modifier.fillMaxWidth().testTag("alerts_settings_card")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(
                            imageVector = Icons.Default.NotificationsActive,
                            contentDescription = null,
                            tint = GoldPrimary,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "Push Notifications & Alerts",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (isDarkMode) Color.White else Color(0xFF0F172A)
                            )
                            Text(
                                text = "Live price alerts configured: ${priceAlerts.size}",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isDarkMode) TextDimTertiary else Color(0xFF64748B),
                                fontSize = 11.sp
                            )
                        }
                    }
                    OutlinedButton(
                        onClick = onOpenAlertsModal,
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = GoldPrimary),
                        border = androidx.compose.foundation.BorderStroke(1.dp, GoldPrimary),
                        modifier = Modifier.height(38.dp)
                    ) {
                        Text("Configure", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        item(key = "tools_version_card") {
            TerminalCard(
                shape = RoundedCornerShape(16.dp),
                isDarkMode = isDarkMode,
                elevated = true,
                borderWidth = 1.dp,
                modifier = Modifier.fillMaxWidth().testTag("app_version_card")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(
                            imageVector = Icons.Default.SystemUpdate,
                            contentDescription = null,
                            tint = GoldPrimary,
                            modifier = Modifier.size(24.dp)
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "App Version & Updates",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (isDarkMode) Color.White else Color(0xFF0F172A)
                            )
                            Text(
                                text = "v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isDarkMode) TextDimTertiary else Color(0xFF64748B),
                                fontSize = 11.sp
                            )
                        }
                    }
                    Button(
                        onClick = { viewModel.checkForAppUpdate(manualTrigger = true) },
                        colors = ButtonDefaults.buttonColors(containerColor = GoldPrimary, contentColor = Color.Black),
                        modifier = Modifier.height(38.dp)
                    ) {
                        Text("Check", fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }

        item(key = "tools_info_card") {
            TerminalCard(
                shape = RoundedCornerShape(16.dp),
                isDarkMode = isDarkMode,
                accentTint = GoldPrimary,
                elevated = true,
                borderWidth = 1.dp,
                modifier = Modifier.fillMaxWidth().testTag("app_info_card")
            ) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "KRS Gold & Silver Information",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (isDarkMode) GoldPrimary else Color(0xFFB45309)
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "• Official Live Rates Feed: Direct MCX & Spot Live Broadcast\n" +
                            "• Update Frequency: Every 1 Second\n" +
                            "• Help & Inquiries: krsmcxofficial@gmail.com\n" +
                            "• Developed by: Jashwanth\n" +
                            "• Home Screen Widget: Enabled with instant 1-tap pin",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isDarkMode) Color.LightGray else Color(0xFF475569),
                        lineHeight = 20.sp
                    )
                }
            }
        }

        item(key = "tools_settings_spacer") {
            Spacer(modifier = Modifier.height(16.dp))
        }
    }
}

@Composable
private fun PriceAlertsDialogHost(
    viewModel: McxViewModel,
    onDismiss: () -> Unit
) {
    val contracts by viewModel.contracts.collectAsState()
    val selectedContractId by viewModel.selectedContractId.collectAsState()
    val priceAlerts by viewModel.priceAlerts.collectAsState()

    PriceAlertsDialog(
        contracts = contracts,
        selectedContractId = selectedContractId,
        activeAlerts = priceAlerts,
        onDismiss = onDismiss,
        onSetAlert = { contractId, targetPrice, isAbove ->
            viewModel.setPriceAlert(contractId, targetPrice, isAbove)
        },
        onRemoveAlert = { alertId ->
            viewModel.removePriceAlert(alertId)
        }
    )
}

@Composable
private fun JashxVoiceOverlayHost(viewModel: McxViewModel) {
    val liveVoiceState by viewModel.liveVoiceState.collectAsState()
    if (liveVoiceState.isVoiceModalOpen) {
        val contracts by viewModel.contracts.collectAsState()
        val isMarketOpen by viewModel.isMarketOpen.collectAsState()
        val gold999 = remember(contracts) { contracts.firstOrNull { it.id == "gold_999" } }
        val silver1kg = remember(contracts) { contracts.firstOrNull { it.id == "silver_1kg" } }
        JashxVoiceOverlay(
            liveVoiceState = liveVoiceState,
            gold999 = gold999,
            silver1kg = silver1kg,
            isMarketOpen = isMarketOpen,
            onDismiss = { viewModel.closeVoiceModal() },
            onToggleMute = { viewModel.toggleVoiceMute() },
            onInterruptAndListen = { viewModel.interruptVoiceAndListen() },
            onSubmitAudioNow = { viewModel.submitVoiceAudioNow() },
            onSelectPersona = { persona -> viewModel.selectVoicePersona(persona) },
            onToggleCaptions = { viewModel.toggleVoiceCaptions() },
            onToggleCaptureMode = { viewModel.toggleVoiceCaptureMode() }
        )
    }
}

