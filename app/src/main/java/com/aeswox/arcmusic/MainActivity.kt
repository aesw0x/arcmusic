package com.aeswox.arcmusic

import com.aeswox.arcmusic.sharing.ReceiveScreen
import com.aeswox.arcmusic.sharing.ShareScreen
import com.aeswox.arcmusic.sharing.NfcShareService
import com.aeswox.arcmusic.sharing.NearbySharingManager
import com.aeswox.arcmusic.sharing.SharingState
import com.aeswox.arcmusic.sharing.hasNearbyConnectionPermissions
import com.aeswox.arcmusic.db.entities.getQualityBadgeResId
import com.aeswox.arcmusic.ui.animations.CachedBlurEffect
import com.aeswox.arcmusic.ui.animations.FrostedHeroMorphOverlay
import com.aeswox.arcmusic.ui.animations.HeroMorphStackState
import com.aeswox.arcmusic.ui.animations.HeroPainterCache
import com.aeswox.arcmusic.ui.animations.LibraryHeroKind
import com.aeswox.arcmusic.ui.animations.LibraryHeroSelection
import com.aeswox.arcmusic.ui.animations.NavTransitions
import com.aeswox.arcmusic.ui.animations.physicsBounceOverscroll
import com.aeswox.arcmusic.ui.animations.rememberHeroMorphStackState
import com.aeswox.arcmusic.ui.animations.clippedBoundsInRoot
import com.aeswox.arcmusic.ui.animations.unclippedBoundsInRoot
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.alpha
import androidx.hilt.navigation.compose.hiltViewModel
import com.aeswox.arcmusic.sharing.ShareScreen

import com.aeswox.arcmusic.updater.UpdateManager
import com.aeswox.arcmusic.updater.UpdateResult
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import android.app.AlertDialog
import android.os.Bundle
import androidx.compose.animation.*
import androidx.compose.animation.togetherWith
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.sp
import android.Manifest
import android.os.Build
import com.google.accompanist.permissions.rememberMultiplePermissionsState
import kotlinx.coroutines.delay
import androidx.compose.animation.core.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.material3.Checkbox
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import com.aeswox.arcmusic.ui.components.HugeIcons
import androidx.compose.foundation.border
import androidx.compose.material.icons.filled.Check

import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.ErrorOutline

import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Equalizer
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.AnimatedVisibilityScope

import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import com.aeswox.arcmusic.backdrop.backdrops.layerBackdrop

import androidx.compose.ui.draw.blur
import androidx.compose.foundation.shape.CircleShape

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.aeswox.arcmusic.db.entities.Track
import com.aeswox.arcmusic.ui.animations.JigglePhysicsSettings
import com.aeswox.arcmusic.ui.animations.LocalJigglePhysicsSettings
import com.aeswox.arcmusic.ui.theme.ArcMusicTheme
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.haze
import dev.chrisbanes.haze.hazeChild
import dev.chrisbanes.haze.HazeStyle
import androidx.compose.runtime.remember

import androidx.compose.animation.core.*

import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput

import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.activity.viewModels
import com.aeswox.arcmusic.ui.animations.jellyClick
import com.aeswox.arcmusic.ui.animations.jelly
import com.aeswox.arcmusic.ui.components.JellyIconButton
import com.aeswox.arcmusic.ui.components.JellyFilledIconButton
import com.aeswox.arcmusic.ui.components.JellyFilledTonalIconButton
import com.aeswox.arcmusic.ui.components.JellyOutlinedIconButton
import com.aeswox.arcmusic.ui.components.MorphingMenu
import com.aeswox.arcmusic.ui.components.MorphingMenuItem

@OptIn(ExperimentalSharedTransitionApi::class)
val LocalSharedTransitionScope = compositionLocalOf<SharedTransitionScope?> { null }

@OptIn(ExperimentalSharedTransitionApi::class)
val LocalNavAnimatedVisibilityScope = compositionLocalOf<AnimatedVisibilityScope?> { null }

@AndroidEntryPoint
@kotlin.OptIn(com.google.accompanist.permissions.ExperimentalPermissionsApi::class)
class MainActivity : ComponentActivity() {
    private val activityViewModel: MusicViewModel by viewModels()

    @Inject
    lateinit var nearbySharingManager: NearbySharingManager

    private var activityResumed = false
    private var nfcReaderRequested = false
    private var nearbySessionRequested = false
    private var nearbySessionForegroundOnly = false
    private var nfcReaderActive = false
    private var sendNearbySessionActive = false
    private var sendScreenActive = false
    private val nfcAdapter by lazy {
        (getSystemService(android.content.Context.NFC_SERVICE) as? android.nfc.NfcManager)?.defaultAdapter
    }
    private val nfcReaderCallback by lazy {
        NfcShareService.readerCallback(nearbySharingManager::connectViaNfcToken)
    }
    
    private var keepSplashScreen = true

    override fun onResume() {
        super.onResume()
        activityResumed = true
        requestMaxRefreshRate()
        syncGlobalNfcListening()
    }

    private fun requestMaxRefreshRate() {
        runCatching {
            val currentDisplay = display ?: return
            val activeMode = currentDisplay.mode
            val bestMode = currentDisplay.supportedModes
                .filter {
                    it.physicalWidth == activeMode.physicalWidth &&
                        it.physicalHeight == activeMode.physicalHeight
                }
                .maxByOrNull { it.refreshRate }
                ?: return
            // Prefer the display's max refresh rate during active animations without hard-pinning
            // preferredDisplayModeId, allowing LTPO/VRR panels to step down to save power when idle.
            if (window.attributes.preferredRefreshRate != bestMode.refreshRate) {
                window.attributes = window.attributes.apply {
                    preferredDisplayModeId = 0
                    preferredRefreshRate = bestMode.refreshRate
                }
            }
        }
    }

    override fun onPause() {
        activityResumed = false
        syncGlobalNfcListening()
        super.onPause()
    }

    override fun onDestroy() {
        if (nfcReaderActive) runCatching { nfcAdapter?.disableReaderMode(this) }
        nearbySharingManager.setPassiveListening(false, showState = false)
        if (sendNearbySessionActive) {
            nearbySharingManager.stopAdvertising()
            nearbySharingManager.stopDiscovery()
            sendNearbySessionActive = false
        }
        NfcShareService.currentToken = null
        super.onDestroy()
    }

    private fun setNfcListeningPolicy(
        readerRequested: Boolean,
        nearbyRequested: Boolean,
        nearbyForegroundOnly: Boolean,
        isSendScreen: Boolean
    ) {
        if (sendScreenActive && !isSendScreen) {
            NfcShareService.currentToken = null
            // Guard against killing a connection that's already in flight (e.g., NFC handshake
            // was triggered and the user navigated away before onConnectionResult fired).
            val state = nearbySharingManager.sharingState.value
            if (state != SharingState.CONNECTED && state != SharingState.TRANSFERRING) {
                nearbySharingManager.stopAdvertising()
                nearbySharingManager.stopDiscovery()
            }
            sendNearbySessionActive = false
        }
        sendScreenActive = isSendScreen
        nfcReaderRequested = readerRequested
        nearbySessionRequested = nearbyRequested
        nearbySessionForegroundOnly = nearbyForegroundOnly
        syncGlobalNfcListening()
    }

    private fun syncGlobalNfcListening() {
        val adapter = nfcAdapter
        val hasPermissions = hasNearbyConnectionPermissions()
        val shouldReadNfc = nfcReaderRequested &&
            activityResumed &&
            adapter?.isEnabled == true &&
            hasPermissions

        if (shouldReadNfc && !nfcReaderActive) {
            val readerStarted = try {
                adapter?.enableReaderMode(
                    this,
                    nfcReaderCallback,
                    android.nfc.NfcAdapter.FLAG_READER_NFC_A or
                        android.nfc.NfcAdapter.FLAG_READER_SKIP_NDEF_CHECK,
                    null
                )
                true
            } catch (exception: SecurityException) {
                android.util.Log.w("MainActivity", "Unable to enable NFC reader mode", exception)
                false
            } catch (exception: IllegalStateException) {
                android.util.Log.w("MainActivity", "NFC reader mode is unavailable", exception)
                false
            }
            nfcReaderActive = readerStarted
        } else if (!shouldReadNfc && nfcReaderActive) {
            runCatching { adapter?.disableReaderMode(this) }
            nfcReaderActive = false
        }

        val currentSharingState = nearbySharingManager.sharingState.value
        val activeTransfer = currentSharingState == SharingState.CONNECTED || currentSharingState == SharingState.TRANSFERRING
        val shouldRunNearby = nearbySessionRequested &&
            (activityResumed || activeTransfer) &&
            hasPermissions

        if (sendScreenActive) {
            nearbySharingManager.setPassiveListening(false, showState = false)
            if (shouldRunNearby && !sendNearbySessionActive) {
                // Do NOT call startAdvertising() here. ShareScreen's onNfcTokenChanged owns
                // advertising on the send screen (with or without an NFC token). Calling
                // startAdvertising() here too causes an ALREADY_ADVERTISING race when both
                // submit their async calls to Nearby in the same composition cycle.
                nearbySharingManager.startDiscovery()
                sendNearbySessionActive = true
            } else if (!shouldRunNearby && sendNearbySessionActive) {
                nearbySharingManager.stopAdvertising()
                nearbySharingManager.stopDiscovery()
                sendNearbySessionActive = false
            }
        } else {
            if (sendNearbySessionActive) {
                nearbySharingManager.stopAdvertising()
                nearbySharingManager.stopDiscovery()
                sendNearbySessionActive = false
            }
            nearbySharingManager.setPassiveListening(
                enabled = shouldRunNearby,
                showState = shouldRunNearby && !nearbySessionForegroundOnly
            )
        }
    }
    
    override fun onCreate(savedInstanceState: Bundle?) {
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)
        

        splashScreen.setKeepOnScreenCondition { keepSplashScreen }
        
        enableEdgeToEdge(
            statusBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        requestMaxRefreshRate()
        setContent {
            val viewModel: MusicViewModel = hiltViewModel()
            val themeMode by viewModel.themeMode.collectAsState()
            
            val isDarkTheme = when (themeMode) {
                ThemeMode.System -> isSystemInDarkTheme()
                ThemeMode.Light -> false
                ThemeMode.Dark -> true
            }

            androidx.compose.runtime.LaunchedEffect(themeMode) {
                if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                    val uiModeManager = getSystemService(android.app.UiModeManager::class.java)
                    val newMode = when (themeMode) {
                        ThemeMode.System -> android.app.UiModeManager.MODE_NIGHT_AUTO
                        ThemeMode.Light -> android.app.UiModeManager.MODE_NIGHT_NO
                        ThemeMode.Dark -> android.app.UiModeManager.MODE_NIGHT_YES
                    }
                    uiModeManager.setApplicationNightMode(newMode)
                }
            }

            // Re-apply the saved icon alias on cold start so PackageManager state
            // always matches the persisted preference.
            val appIconVariantForStartup by viewModel.appIconVariant.collectAsState()
            androidx.compose.runtime.LaunchedEffect(appIconVariantForStartup) {
                applyAppIconAlias(this@MainActivity, appIconVariantForStartup)
            }

            val splashProgress = remember { androidx.compose.animation.core.Animatable(0f) }

            var isSplashDismissed by remember { mutableStateOf(false) }
            
            androidx.compose.runtime.LaunchedEffect(Unit) {
                keepSplashScreen = false
                splashProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = androidx.compose.animation.core.tween(durationMillis = 800, easing = androidx.compose.animation.core.FastOutSlowInEasing)
                )
                splashProgress.animateTo(
                    targetValue = 2f,
                    animationSpec = androidx.compose.animation.core.tween(durationMillis = 600, easing = androidx.compose.animation.core.FastOutSlowInEasing)
                )
                isSplashDismissed = true
            }
            
            val isLibraryLoaded by viewModel.isLibraryLoaded.collectAsState()
            val hasCompletedOnboarding by viewModel.hasCompletedOnboarding.collectAsState()

            var updateResult by remember { mutableStateOf<com.aeswox.arcmusic.updater.UpdateResult?>(null) }
            var lastUpdateResult by remember { mutableStateOf<com.aeswox.arcmusic.updater.UpdateResult?>(null) }
            LaunchedEffect(updateResult) {
                if (updateResult != null) lastUpdateResult = updateResult
            }
            var downloadState by remember { mutableStateOf<com.aeswox.arcmusic.updater.DownloadState>(com.aeswox.arcmusic.updater.DownloadState.Idle) }
            val updateManager = remember { com.aeswox.arcmusic.updater.UpdateManager(this@MainActivity) }
            
            val autoUpdateEnabled by viewModel.autoUpdateEnabled.collectAsState()

            LaunchedEffect(Unit) {
                kotlinx.coroutines.delay(2000)
                if (viewModel.autoUpdateEnabled.value) {
                    val result = updateManager.checkForUpdates()
                    if (result is com.aeswox.arcmusic.updater.UpdateResult.UpdateAvailable) {
                        updateResult = result
                    }
                }
            }

            LaunchedEffect(isSplashDismissed, hasCompletedOnboarding) {
                if (isSplashDismissed && hasCompletedOnboarding == true) {
                    viewModel.scheduleSilentStartupSync()
                }
            }
            
            androidx.activity.compose.BackHandler(enabled = updateResult != null && downloadState == com.aeswox.arcmusic.updater.DownloadState.Idle) {
                updateResult = null
            }


            val currentDensity = androidx.compose.ui.platform.LocalDensity.current
            val currentConfig = androidx.compose.ui.platform.LocalConfiguration.current
            val fontScale by viewModel.fontScale.collectAsState()
            val overrideFontScaleEnabled by viewModel.overrideFontScaleEnabled.collectAsState()
            
            val fontScaleValue = if (overrideFontScaleEnabled) fontScale else currentDensity.fontScale
            
            val newConfig = android.content.res.Configuration(currentConfig).apply {
                if (overrideFontScaleEnabled && android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S) {
                    fontWeightAdjustment = 0
                }
            }
            
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(currentDensity.density, fontScale = fontScaleValue),
                androidx.compose.ui.platform.LocalConfiguration provides newConfig
            ) {
                ArcMusicTheme(darkTheme = isDarkTheme) {
                val baseBg = MaterialTheme.colorScheme.background
                val appBackdrop = com.aeswox.arcmusic.backdrop.backdrops.rememberLayerBackdrop {
                    drawRect(baseBg)
                    drawContent()
                }

                val physicsMass by viewModel.physicsMass.collectAsState()
                val physicsStiffness by viewModel.physicsStiffness.collectAsState()
                val physicsDampingRatio by viewModel.physicsDampingRatio.collectAsState()
                val physicsAmplitude by viewModel.physicsAmplitude.collectAsState()
                val physicsGravity by viewModel.physicsGravity.collectAsState()

                androidx.compose.runtime.CompositionLocalProvider(
                    LocalAppBackdrop provides appBackdrop,
                    LocalJigglePhysicsSettings provides JigglePhysicsSettings(
                        mass = physicsMass,
                        stiffness = physicsStiffness,
                        dampingRatio = physicsDampingRatio,
                        amplitudeMultiplier = physicsAmplitude,
                        gravity = physicsGravity
                    )
                ) {
                    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
                        val homeScale = if (isSplashDismissed) 1f else {
                            0.95f + (0.05f * ((splashProgress.value - 1.6f) / 0.4f).coerceIn(0f, 1f))
                        }
                        val homeAlpha = if (isSplashDismissed) 1f else {
                            ((splashProgress.value - 1.6f) / 0.4f).coerceIn(0f, 1f)
                        }
                        
                        val blurRadius by androidx.compose.animation.core.animateDpAsState(
                            targetValue = if (updateResult != null) 8.dp else 0.dp,
                            animationSpec = androidx.compose.animation.core.tween(
                                durationMillis = if (updateResult != null) 800 else 200,
                                easing = if (updateResult != null) androidx.compose.animation.core.LinearOutSlowInEasing else androidx.compose.animation.core.FastOutLinearInEasing
                            ),
                            label = "updaterBlur"
                        )
                        
                        Scaffold(
                            modifier = Modifier.fillMaxSize().graphicsLayer {
                                scaleX = homeScale
                                scaleY = homeScale
                                alpha = homeAlpha
                            }.then(
                                if (blurRadius > 0.dp) Modifier.blur(blurRadius) else Modifier
                            ),
                            containerColor = Color.Transparent,
                            contentColor = MaterialTheme.colorScheme.onBackground
                        ) { innerPadding ->
                        val navController = rememberNavController()
                        val density = LocalDensity.current
                    val tintTransparency by viewModel.tintTransparency.collectAsState()
                    val noiseFactor by viewModel.noiseFactor.collectAsState()
                    val glowIntensity by viewModel.glowIntensity.collectAsState()
                    val lightThemeForNowPlaying by viewModel.lightThemeForNowPlaying.collectAsState()
                    val currentlyPlaying by viewModel.currentlyPlaying.collectAsState()
                    val isMiniPlayerVisible by viewModel.isMiniPlayerVisible.collectAsState()
                    val nowPlayingStyle by viewModel.nowPlayingStyle.collectAsState()
                    val dynamicColorsEnabled by viewModel.dynamicColorsEnabled.collectAsState()
                    val artworkUrl = if (dynamicColorsEnabled && isMiniPlayerVisible) currentlyPlaying?.artworkUri ?: currentlyPlaying?.albumId?.let { "content://media/external/audio/albumart/$it" } else null
                    val glowColor by rememberDominantColor(imageUrl = artworkUrl, defaultColor = Color(0xFF5E90A7))
                    
                    val effectiveGlowIntensity = if (isSplashDismissed) glowIntensity else {
                        val bloomProgress = ((splashProgress.value - 1.6f) / 0.4f).coerceIn(0f, 1f)
                        glowIntensity * bloomProgress
                    }

                    val hasCompletedOnboarding by viewModel.hasCompletedOnboarding.collectAsState()
                    if (hasCompletedOnboarding == null) {
                        return@Scaffold
                    }
                    val startDest = remember(hasCompletedOnboarding) {
                        if (hasCompletedOnboarding == true) "home" else "onboarding"
                    }

                    val isPlayerExpanded by viewModel.isPlayerExpanded.collectAsState()
                    val nfcAlwaysListen by viewModel.nfcAlwaysListen.collectAsState()
                    val isPlaying by viewModel.isPlaying.collectAsState()
                    val hazeState = remember { HazeState() }
                    val globalNavBarHeight by viewModel.navBarHeight.collectAsState()
                    val globalNavBarVisible by viewModel.isNavBarVisible.collectAsState()
                    val isDarkThemeForNowPlaying = !lightThemeForNowPlaying
                    
                    var currentTab by rememberSaveable { mutableIntStateOf(0) }
                    var isLibrarySelectionMode by rememberSaveable { mutableStateOf(false) }
                    var showCreatePlaylistFlow by rememberSaveable { mutableStateOf(false) }
                    var selectedGenre by rememberSaveable { mutableStateOf<String?>(null) }

                    val homeHeroStack = rememberHeroMorphStackState()
                    var routeHeroActive by remember { mutableStateOf(false) }
                    
                    val navBackStackEntry by navController.currentBackStackEntryAsState()
                    val currentRoute = navBackStackEntry?.destination?.route ?: startDest
                    val isSendScreen = currentRoute.startsWith("share")
                    val shouldListenForNfc = if (nfcAlwaysListen) {
                        !isSendScreen && !isPlayerExpanded
                    } else {
                        currentRoute == "receive"
                    }
                    val shouldRunNearby = isSendScreen || if (nfcAlwaysListen) {
                        !isPlayerExpanded
                    } else {
                        currentRoute == "receive"
                    }
                    val nearbyForegroundOnly = nfcAlwaysListen && !isSendScreen
                    SideEffect {
                        setNfcListeningPolicy(
                            readerRequested = shouldListenForNfc,
                            nearbyRequested = shouldRunNearby,
                            nearbyForegroundOnly = nearbyForegroundOnly,
                            isSendScreen = isSendScreen
                        )
                    }
                    val showWelcomeOverlay by viewModel.showWelcomeOverlay.collectAsState()
                    val libraryHeroDetailsVisible = homeHeroStack.hasAnySession && currentRoute == "home"
                    val hideNavBarForHero = homeHeroStack.hasActiveSession && currentRoute == "home"
                    val baseNavBarVisible = currentRoute == "home" && !isLibrarySelectionMode && currentTab in 0..2 && selectedGenre == null
                    val isNavBarVisible = baseNavBarVisible && !hideNavBarForHero
                    val navBarHeroHideProgressState = animateFloatAsState(
                        targetValue = if (hideNavBarForHero) 1f else 0f,
                        animationSpec = if (hideNavBarForHero) {
                            spring(dampingRatio = 0.85f, stiffness = 420f)
                        } else {
                            spring(dampingRatio = 0.68f, stiffness = 340f)
                        },
                        label = "floatingNavBarHeroSlide"
                    )

                    // Immersive bottom-chrome tint. On artist/album/playlist detail pages with Immersive UI
                    // enabled, the bottom scrim AND the mini-player glass tint themselves to the page's
                    // dominant background so the mini-player blends into the page. Animates in sync with the
                    // page transition (600ms, matching NavTransitions.ENTER_DURATION) as we enter/leave an
                    // immersive detail route. Non-immersive pages keep the theme background.
                    val immersiveScrimColor by viewModel.immersiveScrimColor.collectAsState()
                    val immersiveModeOn by viewModel.immersiveModeEnabled.collectAsState()
                    val onImmersiveRoute = currentRoute.startsWith("artist_details") ||
                        currentRoute.startsWith("album_details") ||
                        currentRoute.startsWith("playlist_details") ||
                        hideNavBarForHero ||
                        routeHeroActive

                    val view = androidx.compose.ui.platform.LocalView.current
                    if (!view.isInEditMode) {
                        val window = this@MainActivity.window
                        val baseBgLuminance = MaterialTheme.colorScheme.background.luminance()
                        val glowLuminance = glowColor.luminance()
                        val effectiveLuminance = glowLuminance * effectiveGlowIntensity + baseBgLuminance * (1f - effectiveGlowIntensity)
                        val isLightBg = effectiveLuminance > 0.5f
                        val forceDarkStatusBar = (immersiveModeOn && onImmersiveRoute) || isPlayerExpanded
                        val isLightStatusBars = !forceDarkStatusBar && isLightBg

                        LaunchedEffect(isLightStatusBars, isLightBg, forceDarkStatusBar) {
                            this@MainActivity.enableEdgeToEdge(
                                statusBarStyle = if (isLightStatusBars) {
                                    androidx.activity.SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                                } else {
                                    androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                                },
                                navigationBarStyle = if (isLightBg && !forceDarkStatusBar) {
                                    androidx.activity.SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                                } else {
                                    androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                                }
                            )
                            androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).isAppearanceLightStatusBars = isLightStatusBars
                        }
                    }

                    LaunchedEffect(currentTab, selectedGenre) {
                        homeHeroStack.clearAll()
                    }

                    LaunchedEffect(immersiveModeOn) {
                        if (!immersiveModeOn) {
                            homeHeroStack.clearAll()
                        }
                    }

                    LaunchedEffect(homeHeroStack.hasAnySession, currentRoute) {
                        if (!homeHeroStack.hasAnySession && currentRoute == "home") {
                            viewModel.setImmersiveScrimColor(null)
                        }
                    }
                    val themeScrimColor = MaterialTheme.colorScheme.background
                    val scrimTarget = if (immersiveModeOn && onImmersiveRoute) {
                        immersiveScrimColor ?: themeScrimColor
                    } else {
                        themeScrimColor
                    }
                    val scrimColorState = androidx.compose.animation.animateColorAsState(
                        targetValue = scrimTarget,
                        animationSpec = tween(durationMillis = 600),
                        label = "immersiveScrimColor"
                    )

                    LaunchedEffect(isNavBarVisible) {
                        viewModel.setNavBarVisible(isNavBarVisible)
                        if (!isNavBarVisible) {
                            viewModel.setNavBarHeight(0.dp)
                        }
                    }
                    
                    // Raw (target) offset — driven by nav-bar visibility and library selection mode
                    val bottomInsetPadding = innerPadding.calculateBottomPadding()
                    val rawBottomOffset = if (isNavBarVisible || isLibrarySelectionMode) {
                        90.dp + bottomInsetPadding
                    } else {
                        24.dp + bottomInsetPadding
                    }
                    val homeRawBottomOffset = if (baseNavBarVisible || isLibrarySelectionMode) {
                        90.dp + bottomInsetPadding
                    } else {
                        24.dp + bottomInsetPadding
                    }

                    // Smooth spring transition so the miniplayer glides when the nav bar
                    // appears / disappears instead of jumping instantly.
                    val bottomOffsetState = animateDpAsState(
                        targetValue = rawBottomOffset,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessLow
                        ),
                        label = "miniPlayerBottomOffset"
                    )

                    // Animate the mini-player's height contribution to content padding so
                    // lists don't jump when the player appears / disappears.
                    val rawMiniPlayerHeightContrib = if (isMiniPlayerVisible && currentlyPlaying != null && currentRoute != "onboarding" && currentRoute != "arc_prism") 80.dp else 0.dp
                    val animMiniPlayerHeightContrib by animateDpAsState(
                        targetValue = rawMiniPlayerHeightContrib,
                        animationSpec = spring(
                            dampingRatio = Spring.DampingRatioNoBouncy,
                            stiffness = Spring.StiffnessLow
                        ),
                        label = "miniPlayerHeightContrib"
                    )
                    val contentBottomPadding = homeRawBottomOffset + animMiniPlayerHeightContrib

                    @OptIn(ExperimentalSharedTransitionApi::class)
                    SharedTransitionLayout(modifier = Modifier.fillMaxSize()) {
                        androidx.compose.runtime.CompositionLocalProvider(
                            LocalSharedTransitionScope provides this
                        ) {
                            Box(modifier = Modifier.fillMaxSize()) {
                                
                                com.aeswox.arcmusic.ui.components.PlayerBottomSheet(
                                    isExpanded = isPlayerExpanded,
                                    isVisible = isMiniPlayerVisible && currentlyPlaying != null && currentRoute != "onboarding" && currentRoute != "arc_prism",
                                    onExpand = { viewModel.setPlayerExpanded(true) },
                                    onCollapse = { viewModel.setPlayerExpanded(false) },
                                    onSwipeUp = null, // Queue is now in-screen inside ArcNowPlayingScreen
                                    onMiniPlayerDismiss = {
                                        viewModel.dismissMiniPlayer()
                                    },
                                    miniPlayerHeight = 80.dp,
                                    bottomOffset = rawBottomOffset,
                                    bottomOffsetProvider = { bottomOffsetState.value },
                                    miniPlayerContent = {
                                        val activeTrack = currentlyPlaying
                                        if (isMiniPlayerVisible && activeTrack != null && currentRoute != "onboarding" && currentRoute != "arc_prism") {
                                            MiniPlayer(
                                                title = activeTrack.title,
                                                artist = activeTrack.artist,
                                                imageUrl = activeTrack.artworkUri ?: activeTrack.albumId?.let { "content://media/external/audio/albumart/$it" } ?: "",
                                                hazeState = hazeState, 
                                                tintTransparency = tintTransparency, 
                                                noiseFactor = noiseFactor, 
                                                immersive = immersiveModeOn && onImmersiveRoute,
                                                immersiveBg = scrimColorState.value,
                                                isPlaying = isPlaying,
                                                onPlayPauseClick = { viewModel.togglePlayPause() },
                                                onSkipNextClick = { viewModel.skipToNext() },
                                                onClick = { viewModel.setPlayerExpanded(true) },
                                                onDismiss = {
                                                    viewModel.dismissMiniPlayer()
                                                },
                                                animatedVisibilityScope = null,
                                                horizontalPadding = 0.dp,
                                                enableSwipeToDismiss = false // Drag handled by bottom sheet
                                            )
                                        }
                                    },
                                    nowPlayingContent = {
                                        androidx.activity.compose.BackHandler(
                                            enabled = isPlayerExpanded
                                        ) {
                                            viewModel.setPlayerExpanded(false)
                                        }
                                        ArcNowPlayingScreen(
                                                    tintTransparency = tintTransparency,
                                                    noiseFactor = noiseFactor,
                                                    glowIntensity = glowIntensity,
                                                    isDarkTheme = false,
                                                    onNavigateBack = { viewModel.setPlayerExpanded(false) },
                                                     onNavigateToQueue = {}, // Handled in-screen
                                                    onNavigateToAlbum = { albumId -> 
                                                        viewModel.setPlayerExpanded(false)
                                                        navController.navigate("album_details/${android.net.Uri.encode(albumId)}") 
                                                    },
                                                    onNavigateToArtist = { artistId -> 
                                                        viewModel.setPlayerExpanded(false)
                                                        navController.navigate("artist_details/${android.net.Uri.encode(artistId)}") 
                                                    },
                                                    onNavigateToShare = { type, id ->
                                                        viewModel.setPlayerExpanded(false)
                                                        navController.navigate("share?type=$type&id=$id")
                                                    },
                                                    onNavigateToEditMetadata = { trackId -> 
                                                        viewModel.setPlayerExpanded(false)
                                                        navController.navigate("edit_metadata/$trackId?readOnly=true") 
                                                    }
                                                )
                                    },
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    Box(modifier = Modifier.fillMaxSize()) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .applyHazeAndBackdrop(hazeState = hazeState)
                                        ) {
                                            AnimatedGlowBackground(glowIntensity = effectiveGlowIntensity, color = glowColor)
                                            NavHost(
                                                navController = navController,
                                                startDestination = startDest,
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .then(
                                                        if (android.os.Build.VERSION.SDK_INT < 34) {
                                                            Modifier.pointerInput(Unit) {
                                                                var popped = false
                                                                var totalDrag = 0f
                                                                detectHorizontalDragGestures(
                                                                    onDragStart = {
                                                                        totalDrag = 0f
                                                                        popped = false
                                                                    },
                                                                    onHorizontalDrag = { change, dragAmount ->
                                                                        if (!popped) {
                                                                            totalDrag += dragAmount
                                                                            if (totalDrag > 100f) {
                                                                                val route = navController.currentDestination?.route
                                                                                if (route != "home" && route != "library" && route != "search") {
                                                                                    navController.popBackStack()
                                                                                    popped = true
                                                                                }
                                                                            }
                                                                        }
                                                                    }
                                                                )
                                                            }
                                                        } else {
                                                            Modifier
                                                        }
                                                    )
                                            ) {
                                                composable("onboarding") {
                                                    com.aeswox.arcmusic.ui.screens.OnboardingScreen(
                                                        viewModel = viewModel,
                                                        onFinish = { showWelcome ->
                                                            if (showWelcome) {
                                                                viewModel.setShowWelcomeOverlay(true)
                                                            }
                                                            navController.navigate("home") {
                                                                popUpTo("onboarding") { inclusive = true }
                                                            }
                                                        }
                                                    )
                                                }
                                                composable(
                                                    route = "home",
                                                    enterTransition = { NavTransitions.HomeEnter },
                                                    exitTransition = { NavTransitions.HomeExit },
                                                    popEnterTransition = { NavTransitions.HomePopEnter },
                                                    popExitTransition = { NavTransitions.HomePopExit }
                                                ) {
                                                    androidx.compose.runtime.CompositionLocalProvider(
                                                        LocalNavAnimatedVisibilityScope provides this
                                                    ) {
                                                        val backgroundBlurProgressState = animateFloatAsState(
                                                            targetValue = if (homeHeroStack.hasActiveSession && currentRoute == "home") 1f else 0f,
                                                            animationSpec = spring(
                                                                dampingRatio = 0.9f,
                                                                stiffness = 310f
                                                            ),
                                                            label = "libraryBackgroundBlur"
                                                        )
                                                        val maxBackgroundBlurRadiusPx = with(LocalDensity.current) { 12.dp.toPx() }
                                                        val homeBlurEffect = remember { CachedBlurEffect() }
                                                        Box(modifier = Modifier.fillMaxSize()) {
                                                            Box(
                                                                modifier = Modifier
                                                                    .fillMaxSize()
                                                                    .graphicsLayer {
                                                                        val radiusPx = maxBackgroundBlurRadiusPx *
                                                                            backgroundBlurProgressState.value.coerceIn(0f, 1f)
                                                                        renderEffect = homeBlurEffect.get(radiusPx)
                                                                    }
                                                            ) {
                                                                MusicHomeScreen(
                                                                    innerPadding = innerPadding,
                                                                    currentTab = currentTab,
                                                                    onTabSelected = {
                                                                        currentTab = it
                                                                        if (it != 1) selectedGenre = null
                                                                    },
                                                                    selectedGenre = selectedGenre,
                                                                    onGenreSelected = { selectedGenre = it },
                                                                    isLibrarySelectionMode = isLibrarySelectionMode,
                                                                    onLibrarySelectionModeChange = { isLibrarySelectionMode = it },
                                                                    showCreatePlaylistFlow = showCreatePlaylistFlow,
                                                                    onShowCreatePlaylistFlowChange = { showCreatePlaylistFlow = it },
                                                                    bottomPadding = contentBottomPadding,
                                                                    onNavigateToCollectionGrowth = { navController.navigate("collection_growth") },
                                                                    onNavigateToCollectionHealth = { navController.navigate("collection_health") },
                                                                    onNavigateToArcPrism = { navController.navigate("arc_prism") },
                                                                    tintTransparency = tintTransparency,
                                                                    noiseFactor = noiseFactor,
                                                                    glowIntensity = glowIntensity,
                                                                    onNavigateToSettings = { navController.navigate("settings") },
                                                                    onNavigateToAlbumDetails = { albumId -> navController.navigate("album_details/${android.net.Uri.encode(albumId)}") },
                                                                    onNavigateToPlaylistDetails = { playlistId -> navController.navigate("playlist_details/${android.net.Uri.encode(playlistId)}") },
                                                                    onNavigateToArtistDetails = { artistId -> navController.navigate("artist_details/${android.net.Uri.encode(artistId)}") },
                                                                    onNavigateToShare = { type, id -> navController.navigate("share?type=$type&id=$id") },
                                                                    onNavigateToQueue = {}, // Queue is now in-screen inside now playing
                                                                    onNavigateToEditMetadata = { trackId -> navController.navigate("edit_metadata/$trackId?readOnly=true") },
                                                                    onNavigateToReceive = { navController.navigate("receive") },
                                                                    hasActiveHeroOverlay = libraryHeroDetailsVisible,
                                                                    hiddenHeroItemIds = homeHeroStack.hiddenItemIdsFor(null),
                                                                    isHeroInteractive = homeHeroStack.isInteractiveFor(null),
                                                                    onOpenHeroDetails = { selection -> homeHeroStack.open(selection, parentSessionId = null) },
                                                                    viewModel = viewModel
                                                                )
                                                            }

                                                            RenderHeroMorphStack(
                                                                heroStack = homeHeroStack,
                                                                isTopRoute = currentRoute == "home",
                                                                isPlayerExpanded = isPlayerExpanded,
                                                                navController = navController,
                                                                viewModel = viewModel
                                                            )
                                                        }
                                                    }
                        }
                                                composable(
                                                    route = "collection_growth",
                                                    enterTransition = { NavTransitions.SheetEnter },
                                                    exitTransition = { NavTransitions.SheetExit },
                                                    popEnterTransition = { NavTransitions.SheetPopEnter },
                                                    popExitTransition = { NavTransitions.SheetPopExit }
                                                ) {
                            Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                                CollectionGrowthScreen(
                                    onNavigateBack = { navController.popBackStack() },
                                    glowIntensity = glowIntensity,
                                    viewModel = viewModel
                                )
                            }
                        }
                        composable(
                            route = "arc_prism",
                            enterTransition = { NavTransitions.PrismEnter },
                            exitTransition = { NavTransitions.PrismExit },
                            popEnterTransition = { NavTransitions.PrismPopEnter },
                            popExitTransition = { NavTransitions.PrismPopExit }
                        ) {
                            val prismReport by viewModel.arcPrismReport.collectAsState()
                            val prismContext = androidx.compose.ui.platform.LocalContext.current
                            com.aeswox.arcmusic.prism.ArcPrismScreen(
                                report = prismReport,
                                onClose = { navController.popBackStack() },
                                onPlayTrack = { track, queue ->
                                    viewModel.setCurrentlyPlaying(track, queue)
                                    viewModel.setMiniPlayerVisible(true)
                                },
                                onPauseMainPlayback = { viewModel.pause() },
                                onSelectYear = { year -> viewModel.selectPrismYear(year) },
                                onSaveUnskippablesPlaylist = { onDone ->
                                    viewModel.saveUnskippablesPlaylist(prismReport) { saved ->
                                        android.widget.Toast.makeText(
                                            prismContext,
                                            if (saved) "Saved Never Skipped ${prismReport.year} playlist" else "Could not save playlist",
                                            android.widget.Toast.LENGTH_SHORT
                                        ).show()
                                        onDone(saved)
                                    }
                                },
                                onSavePlaylist = { onDone ->
                                    viewModel.savePrismPlaylist(prismReport) { saved ->
                                        android.widget.Toast.makeText(
                                            prismContext,
                                            if (saved) "Saved Arc Prism ${prismReport.year} playlist" else "Could not save playlist",
                                            android.widget.Toast.LENGTH_SHORT
                                        ).show()
                                        onDone(saved)
                                    }
                                }
                            )
                        }
                        composable(
                            route = "collection_health",
                            enterTransition = { NavTransitions.SheetEnter },
                            exitTransition = { NavTransitions.SheetExit },
                            popEnterTransition = { NavTransitions.SheetPopEnter },
                            popExitTransition = { NavTransitions.SheetPopExit }
                        ) {
                            Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                                CollectionHealthScreen(
                                    onNavigateBack = { navController.popBackStack() },
                                    onNavigateToMissingContent = { navController.navigate("missing_content") },
                                    onNavigateToMissingArtwork = { navController.navigate("missing_artwork") },
                                    onNavigateToMissingLyrics = { navController.navigate("missing_lyrics") },
                                    onNavigateToMissingMetadata = { navController.navigate("missing_metadata") },
                                    onNavigateToDuplicateSongs = { navController.navigate("duplicate_songs") },
                                    onNavigateToCorruptedTags = { navController.navigate("corrupted_tags") },
                                    onNavigateToLowQualityFiles = { navController.navigate("low_quality_files") },
                                    glowIntensity = glowIntensity,
                                    viewModel = viewModel
                                )
                            }
                        }
                        composable(
                            route = "missing_content",
                            enterTransition = { NavTransitions.DetailEnter },
                            exitTransition = { NavTransitions.DetailExit },
                            popEnterTransition = { NavTransitions.DetailPopEnter },
                            popExitTransition = { NavTransitions.DetailPopExit }
                        ) {
                            Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                                MissingContentScreen(
                                    onNavigateBack = { navController.popBackStack() },
                                    viewModel = viewModel
                                )
                            }
                        }
                        composable(
                            route = "missing_artwork",
                            enterTransition = { NavTransitions.DetailEnter },
                            exitTransition = { NavTransitions.DetailExit },
                            popEnterTransition = { NavTransitions.DetailPopEnter },
                            popExitTransition = { NavTransitions.DetailPopExit }
                        ) {
                            Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                                MissingArtworkScreen(
                                    viewModel = viewModel,
                                    onNavigateBack = { navController.popBackStack() }
                                )
                            }
                        }
                        composable(
                            route = "missing_lyrics",
                            enterTransition = { NavTransitions.DetailEnter },
                            exitTransition = { NavTransitions.DetailExit },
                            popEnterTransition = { NavTransitions.DetailPopEnter },
                            popExitTransition = { NavTransitions.DetailPopExit }
                        ) {
                            Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                                MissingLyricsScreen(
                                    viewModel = viewModel,
                                    onNavigateBack = { navController.popBackStack() }
                                )
                            }
                        }
                        composable(
                            route = "missing_metadata",
                            enterTransition = { NavTransitions.DetailEnter },
                            exitTransition = { NavTransitions.DetailExit },
                            popEnterTransition = { NavTransitions.DetailPopEnter },
                            popExitTransition = { NavTransitions.DetailPopExit }
                        ) {
                            Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                                MissingMetadataScreen(
                                    viewModel = viewModel,
                                    onNavigateBack = { navController.popBackStack() },
                                    onNavigateToEditMetadata = { trackId -> navController.navigate("edit_metadata/$trackId?readOnly=false") }
                                )
                            }
                        }
                        composable(
                            route = "duplicate_songs",
                            enterTransition = { NavTransitions.DetailEnter },
                            exitTransition = { NavTransitions.DetailExit },
                            popEnterTransition = { NavTransitions.DetailPopEnter },
                            popExitTransition = { NavTransitions.DetailPopExit }
                        ) {
                            Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                                DuplicateSongsScreen(
                                    viewModel = viewModel,
                                    onNavigateBack = { navController.popBackStack() }
                                )
                            }
                        }
                        composable(
                            route = "corrupted_tags",
                            enterTransition = { NavTransitions.DetailEnter },
                            exitTransition = { NavTransitions.DetailExit },
                            popEnterTransition = { NavTransitions.DetailPopEnter },
                            popExitTransition = { NavTransitions.DetailPopExit }
                        ) {
                            Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                                CorruptedTagsScreen(
                                    viewModel = viewModel,
                                    onNavigateBack = { navController.popBackStack() },
                                    onNavigateToEditMetadata = { trackId -> navController.navigate("edit_metadata/$trackId?readOnly=false") }
                                )
                            }
                        }
                        composable(
                            route = "low_quality_files",
                            enterTransition = { NavTransitions.DetailEnter },
                            exitTransition = { NavTransitions.DetailExit },
                            popEnterTransition = { NavTransitions.DetailPopEnter },
                            popExitTransition = { NavTransitions.DetailPopExit }
                        ) {
                            Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                                LowQualityFilesScreen(
                                    viewModel = viewModel,
                                    onNavigateBack = { navController.popBackStack() }
                                )
                            }
                        }

                        composable(
                            "edit_metadata/{trackId}?readOnly={readOnly}",
                            arguments = listOf(
                                androidx.navigation.navArgument("trackId") { type = androidx.navigation.NavType.StringType },
                                androidx.navigation.navArgument("readOnly") { 
                                    type = androidx.navigation.NavType.BoolType
                                    defaultValue = false 
                                }
                            ),
                            enterTransition = { NavTransitions.DetailEnter },
                            exitTransition = { NavTransitions.DetailExit },
                            popEnterTransition = { NavTransitions.DetailPopEnter },
                            popExitTransition = { NavTransitions.DetailPopExit }
                        ) { backStackEntry ->
                            val trackId = backStackEntry.arguments?.getString("trackId") ?: return@composable
                            val readOnly = backStackEntry.arguments?.getBoolean("readOnly") ?: false
                            Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                                EditMetadataScreen(
                                    trackId = trackId,
                                    viewModel = viewModel,
                                    isReadOnlyDefault = readOnly,
                                    onNavigateBack = { navController.popBackStack() }
                                )
                            }
                        }
                        composable(
                            route = "artist_details/{artistId}",
                            enterTransition = { NavTransitions.DetailEnter },
                            exitTransition = { NavTransitions.DetailExit },
                            popEnterTransition = { NavTransitions.DetailPopEnter },
                            popExitTransition = { NavTransitions.DetailPopExit }
                        ) { backStackEntry ->
                            val artistId = android.net.Uri.decode(backStackEntry.arguments?.getString("artistId") ?: return@composable)
                            Box(modifier = Modifier.fillMaxSize()) {
                                ArtistDetailsScreen(
                                    artistId = artistId,
                                    onNavigateBack = { navController.popBackStack() },
                                    onNavigateToAlbum = { albumId -> navController.navigate("album_details/${android.net.Uri.encode(albumId)}") },
                                    onNavigateToAllTracks = { aId -> navController.navigate("artist_tracks/${android.net.Uri.encode(aId)}") },
                                    onNavigateToAllAlbums = { aId -> navController.navigate("artist_albums/${android.net.Uri.encode(aId)}") },
                                    onNavigateToShare = { type, id -> navController.navigate("share?type=$type&id=$id") },
                                    viewModel = viewModel
                                )
                            }
                        }
                        composable(
                            route = "artist_tracks/{artistId}",
                            enterTransition = { NavTransitions.DetailEnter },
                            exitTransition = { NavTransitions.DetailExit },
                            popEnterTransition = { NavTransitions.DetailPopEnter },
                            popExitTransition = { NavTransitions.DetailPopExit }
                        ) { backStackEntry ->
                            val artistId = android.net.Uri.decode(backStackEntry.arguments?.getString("artistId") ?: return@composable)
                            Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                                ArtistTracksScreen(
                                    artistId = artistId,
                                    onNavigateBack = { navController.popBackStack() },
                                    viewModel = viewModel
                                )
                            }
                        }
                        composable(
                            route = "artist_albums/{artistId}",
                            enterTransition = { NavTransitions.DetailEnter },
                            exitTransition = { NavTransitions.DetailExit },
                            popEnterTransition = { NavTransitions.DetailPopEnter },
                            popExitTransition = { NavTransitions.DetailPopExit }
                        ) { backStackEntry ->
                            val artistId = android.net.Uri.decode(backStackEntry.arguments?.getString("artistId") ?: return@composable)
                            val albumsHeroStack = rememberHeroMorphStackState()
                            LaunchedEffect(albumsHeroStack.hasActiveSession) {
                                routeHeroActive = albumsHeroStack.hasActiveSession
                            }
                            LaunchedEffect(immersiveModeOn) {
                                if (!immersiveModeOn) {
                                    albumsHeroStack.clearAll()
                                }
                            }
                            DisposableEffect(Unit) {
                                onDispose {
                                    routeHeroActive = false
                                }
                            }
                            val albumsBlurProgressState = animateFloatAsState(
                                targetValue = if (albumsHeroStack.hasActiveSession) 1f else 0f,
                                animationSpec = spring(
                                    dampingRatio = 0.9f,
                                    stiffness = 310f
                                ),
                                label = "artistAlbumsBackgroundBlur"
                            )
                            val maxAlbumsBlurRadiusPx = with(LocalDensity.current) { 12.dp.toPx() }
                            val albumsBlurEffect = remember { CachedBlurEffect() }
                            Box(modifier = Modifier.fillMaxSize()) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .graphicsLayer {
                                            val radiusPx = maxAlbumsBlurRadiusPx * albumsBlurProgressState.value.coerceIn(0f, 1f)
                                            renderEffect = albumsBlurEffect.get(radiusPx)
                                        }
                                        .padding(innerPadding)
                                ) {
                                    ArtistAlbumsScreen(
                                        artistId = artistId,
                                        onNavigateBack = { navController.popBackStack() },
                                        onNavigateToAlbum = { albumId -> navController.navigate("album_details/${android.net.Uri.encode(albumId)}") },
                                        viewModel = viewModel,
                                        hiddenHeroItemIds = albumsHeroStack.hiddenItemIdsFor(null),
                                        isHeroInteractive = albumsHeroStack.isInteractiveFor(null),
                                        onOpenHeroDetails = { selection -> albumsHeroStack.open(selection, parentSessionId = null) }
                                    )
                                }
                                RenderHeroMorphStack(
                                    heroStack = albumsHeroStack,
                                    isTopRoute = currentRoute.startsWith("artist_albums"),
                                    isPlayerExpanded = isPlayerExpanded,
                                    navController = navController,
                                    viewModel = viewModel
                                )
                            }
                        }
                        composable(
                            route = "album_details/{albumId}",
                            enterTransition = { NavTransitions.DetailEnter },
                            exitTransition = { NavTransitions.DetailExit },
                            popEnterTransition = { NavTransitions.DetailPopEnter },
                            popExitTransition = { NavTransitions.DetailPopExit }
                        ) { backStackEntry ->
                            val albumId = android.net.Uri.decode(backStackEntry.arguments?.getString("albumId") ?: return@composable)
                            Box(modifier = Modifier.fillMaxSize()) {
                                AlbumDetailsScreen(
                                    albumId = albumId,
                                    onNavigateBack = { navController.popBackStack() },
                                    onNavigateToArtist = { aId ->
                                        if (aId.isNotBlank()) {
                                            navController.navigate("artist_details/${android.net.Uri.encode(aId)}")
                                        }
                                    },
                                    onNavigateToAlbum = { aId -> navController.navigate("album_details/${android.net.Uri.encode(aId)}") },
                                    onNavigateToShare = { type, id -> navController.navigate("share?type=$type&id=$id") },
                                    viewModel = viewModel
                                )
                            }
                        }
                        composable(
                            route = "playlist_details/{playlistId}",
                            enterTransition = { NavTransitions.DetailEnter },
                            exitTransition = { NavTransitions.DetailExit },
                            popEnterTransition = { NavTransitions.DetailPopEnter },
                            popExitTransition = { NavTransitions.DetailPopExit }
                        ) { backStackEntry ->
                            val playlistId = android.net.Uri.decode(backStackEntry.arguments?.getString("playlistId") ?: return@composable)
                            Box(modifier = Modifier.fillMaxSize()) {
                                PlaylistDetailsScreen(
                                    playlistId = playlistId,
                                    onNavigateBack = { navController.popBackStack() },
                                    onNavigateToShare = { type, id -> navController.navigate("share?type=$type&id=$id") },
                                    viewModel = viewModel
                                )
                            }
                        }
                        // Queue is now an in-screen panel inside ArcNowPlayingScreen
                        composable(
                            route = "settings",
                            enterTransition = { NavTransitions.SheetEnter },
                            exitTransition = { NavTransitions.SheetExit },
                            popEnterTransition = { NavTransitions.SheetPopEnter },
                            popExitTransition = { NavTransitions.SheetPopExit }
                        ) {
                            val context = LocalContext.current
                            val settingsPermissionsList = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                listOf(Manifest.permission.READ_MEDIA_AUDIO)
                            } else {
                                listOf(Manifest.permission.READ_EXTERNAL_STORAGE)
                            }
                            val settingsPermissionsState = rememberMultiplePermissionsState(permissions = settingsPermissionsList)
                            val lastFmApiKey by viewModel.lastFmApiKey.collectAsState()
                            val fanartTvApiKey by viewModel.fanartTvApiKey.collectAsState()
                            val geminiApiKey by viewModel.geminiApiKey.collectAsState()
                            val coilDiskCacheLimitMb by viewModel.coilDiskCacheLimitMb.collectAsState()
                            val heroCardPlayingStateEnabled by viewModel.heroCardPlayingStateEnabled.collectAsState()
                            val heroCardIncludeArtistsAndAlbums by viewModel.heroCardIncludeArtistsAndAlbums.collectAsState()
                            val developerOptionsUnlocked by viewModel.developerOptionsUnlocked.collectAsState()
                            val autoplayEnabled by viewModel.autoplayEnabled.collectAsState()
                            val skipSilenceEnabled by viewModel.skipSilenceEnabled.collectAsState()
                            val resumeOnBluetoothEnabled by viewModel.resumeOnBluetoothEnabled.collectAsState()
                            val audioDuckingEnabled by viewModel.audioDuckingEnabled.collectAsState()
                            val ambientLyricsEnabled by viewModel.ambientLyricsEnabled.collectAsState()
                            val usbDacEnabled by viewModel.usbDacEnabled.collectAsState()
                            val usbDacOutputState by viewModel.usbDacOutputState.collectAsState()
                            
                            val dynamicBottomPadding by remember(isMiniPlayerVisible, currentlyPlaying) {
                                derivedStateOf {
                                    val miniPlayerOffset = if (isMiniPlayerVisible && currentlyPlaying != null) 96.dp else 0.dp
                                    24.dp + miniPlayerOffset
                                }
                            }
                            
                            Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                                SettingsScreen(
                                    bottomPadding = dynamicBottomPadding,
                                    themeMode = themeMode,
                                    heroCardPlayingStateEnabled = heroCardPlayingStateEnabled,
                                    onHeroCardPlayingStateEnabledChange = { viewModel.setHeroCardPlayingStateEnabled(it) },
                                    heroCardIncludeArtistsAndAlbums = heroCardIncludeArtistsAndAlbums,
                                    onHeroCardIncludeArtistsAndAlbumsChange = { viewModel.setHeroCardIncludeArtistsAndAlbums(it) },
                                    dynamicColorsEnabled = dynamicColorsEnabled,
                                    onDynamicColorsEnabledChange = { viewModel.setDynamicColorsEnabled(it) },
                                    autoplayEnabled = autoplayEnabled,
                                    onAutoplayEnabledChange = { viewModel.toggleAutoplay() },
                                    skipSilenceEnabled = skipSilenceEnabled,
                                    onSkipSilenceEnabledChange = { viewModel.setSkipSilenceEnabled(it) },
                                    resumeOnBluetoothEnabled = resumeOnBluetoothEnabled,
                                    onResumeOnBluetoothEnabledChange = { viewModel.setResumeOnBluetoothEnabled(it) },
                                    audioDuckingEnabled = audioDuckingEnabled,
                                    onAudioDuckingEnabledChange = { viewModel.setAudioDuckingEnabled(it) },
                                    ambientLyricsEnabled = ambientLyricsEnabled,
                                    onAmbientLyricsEnabledChange = { viewModel.setAmbientLyricsEnabled(it) },
                                    usbDacEnabled = usbDacEnabled,
                                    onUsbDacEnabledChange = { viewModel.setUsbDacEnabled(it) },
                                    usbDacConnected = usbDacOutputState == com.aeswox.arcmusic.playback.UsbDacOutputManager.State.CONNECTED,
                                    usbDacStatus = when (usbDacOutputState) {
                                        com.aeswox.arcmusic.playback.UsbDacOutputManager.State.CONNECTED -> "Connected"
                                        com.aeswox.arcmusic.playback.UsbDacOutputManager.State.WAITING_FOR_DEVICE -> "Waiting"
                                        com.aeswox.arcmusic.playback.UsbDacOutputManager.State.DISABLED -> "Waiting"
                                    },
                                    nowPlayingStyle = nowPlayingStyle,
                                    onNowPlayingStyleChange = { viewModel.setNowPlayingStyle(it) },
                                    lastFmApiKey = lastFmApiKey,
                                    fanartTvApiKey = fanartTvApiKey,
                                    geminiApiKey = geminiApiKey,
                                    onThemeModeChange = { viewModel.setThemeMode(it) },
                                    onLastFmApiKeyChange = { viewModel.setLastFmApiKey(it) },
                                    onFanartTvApiKeyChange = { viewModel.setFanartTvApiKey(it) },
                                    onGeminiApiKeyChange = { viewModel.setGeminiApiKey(it) },
                                    onNavigateToWaveProperties = { navController.navigate("wave_properties") },
                                    onNavigateToJigglePhysics = { navController.navigate("jiggle_physics") },
                                    onNavigateToEqualizer = { navController.navigate("equalizer") },
                                    onNavigateToDeveloperOptions = { navController.navigate("developer_options") },
                                    onNavigateToMediaManagement = { navController.navigate("media_management") },
                                    onNavigateToNowPlayingStyleSettings = { navController.navigate("now_playing_style_settings") },
                                    onNavigateToCanvasSettings = { navController.navigate("canvas_settings") },
                                    onNavigateToAppIcon = { navController.navigate("app_icon") },
                                    onNavigateToBackupRestore = { navController.navigate("backup_restore") },
                                    onNavigateBack = { navController.popBackStack() },
                                    onScanMediaStore = {
                                        if (settingsPermissionsState.allPermissionsGranted) {
                                            viewModel.scanMediaStore()
                                        } else {
                                            settingsPermissionsState.launchMultiplePermissionRequest()
                                        }
                                    },
                                    onRunDeepScan = { viewModel.runDeepScanBackground() },
                                    onTestEac3 = { viewModel.testEac3Playback(context) },
                                    onImportM3u = { uri -> viewModel.importM3uPlaylist(context, uri) },
                                    onExportM3u = { uri, playlistId -> viewModel.exportM3uPlaylist(context, uri, playlistId) },
                                    playlists = viewModel.libraryPlaylists.collectAsState().value,
                                    canvasEnabled = viewModel.canvasEnabled.collectAsState().value,
                                    onCanvasEnabledChange = { viewModel.setCanvasEnabled(it) },
                                    onClearScanLog = {
                                        viewModel.clearScanLog()
                                    },
                                    onExportScanLog = {
                                        viewModel.exportScanLog(context)
                                    },
                                    developerOptionsUnlocked = developerOptionsUnlocked,
                                    onUnlockDeveloperOptions = { viewModel.setDeveloperOptionsUnlocked(true) },
                                    autoUpdateEnabled = autoUpdateEnabled,
                                    onAutoUpdateEnabledChange = { viewModel.setAutoUpdateEnabled(it) },
                                    onCheckForUpdates = {
                                        updateResult = com.aeswox.arcmusic.updater.UpdateResult.Checking
                                        lifecycleScope.launch {
                                            val result = updateManager.checkForUpdates()
                                            updateResult = result
                                        }
                                    }
                                )
                            }
                        }
                        composable(
                            route = "backup_restore",
                            enterTransition = { NavTransitions.SheetEnter },
                            exitTransition = { NavTransitions.SheetExit },
                            popEnterTransition = { NavTransitions.SheetPopEnter },
                            popExitTransition = { NavTransitions.SheetPopExit }
                        ) {
                            Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                                com.aeswox.arcmusic.ui.screens.BackupRestoreScreen(
                                    onNavigateBack = { navController.popBackStack() },
                                    bottomPadding = 24.dp
                                )
                            }
                        }
                        composable(
                            route = "developer_options",
                            enterTransition = { NavTransitions.SheetEnter },
                            exitTransition = { NavTransitions.SheetExit },
                            popEnterTransition = { NavTransitions.SheetPopEnter },
                            popExitTransition = { NavTransitions.SheetPopExit }
                        ) {
                            val context = LocalContext.current
                            val settingsPermissionsList = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                listOf(Manifest.permission.READ_MEDIA_AUDIO)
                            } else {
                                listOf(Manifest.permission.READ_EXTERNAL_STORAGE)
                            }
                            val settingsPermissionsState = rememberMultiplePermissionsState(permissions = settingsPermissionsList)
                            val physicsMass by viewModel.physicsMass.collectAsState()
                            val physicsStiffness by viewModel.physicsStiffness.collectAsState()
                            val physicsDampingRatio by viewModel.physicsDampingRatio.collectAsState()
                            val physicsAmplitude by viewModel.physicsAmplitude.collectAsState()
                            val physicsGravity by viewModel.physicsGravity.collectAsState()
                            val seekbarBaselineHeight by viewModel.seekbarBaselineHeight.collectAsState()
                            val seekbarWaveMaxAmp by viewModel.seekbarWaveMaxAmp.collectAsState()
                            val seekbarCycleLength by viewModel.seekbarCycleLength.collectAsState()
                            val seekbarShadowOffset by viewModel.seekbarShadowOffset.collectAsState()
                            val seekbarShadowOpacity by viewModel.seekbarShadowOpacity.collectAsState()
                            val seekbarPrimaryOpacity by viewModel.seekbarPrimaryOpacity.collectAsState()
                            val seekbarThumbRadius by viewModel.seekbarThumbRadius.collectAsState()
                            val seekbarUnplayedStroke by viewModel.seekbarUnplayedStroke.collectAsState()
                            val seekbarBloomDuration by viewModel.seekbarBloomDuration.collectAsState()
                            val coilDiskCacheLimitMb by viewModel.coilDiskCacheLimitMb.collectAsState()
                            val immersiveModeEnabled by viewModel.immersiveModeEnabled.collectAsState()
                            val hapticsEnabled by viewModel.hapticsEnabled.collectAsState()
                            val hapticIntensity by viewModel.hapticIntensity.collectAsState()
                            val ffmpegEac3Enabled by viewModel.ffmpegEac3Enabled.collectAsState()
                            Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                                DeveloperSettingsScreen(
                                    onNavigateBack = { navController.popBackStack() },
                                    onScanMediaStore = {
                                        if (settingsPermissionsState.allPermissionsGranted) {
                                            viewModel.scanMediaStore()
                                        } else {
                                            settingsPermissionsState.launchMultiplePermissionRequest()
                                        }
                                    },
                                    onTestEac3 = { viewModel.testEac3Playback(context) },
                                    onClearScanLog = { viewModel.clearScanLog() },
                                    onExportScanLog = { viewModel.exportScanLog(context) },
                                    tintTransparency = tintTransparency,
                                    noiseFactor = noiseFactor,
                                    glowIntensity = glowIntensity,
                                    coilDiskCacheLimitMb = coilDiskCacheLimitMb,
                                    overrideFontScaleEnabled = overrideFontScaleEnabled,
                                    onOverrideFontScaleEnabledChange = { viewModel.setOverrideFontScaleEnabled(it) },
                                    fontScale = fontScale,
                                    onFontScaleChange = { viewModel.setFontScale(it) },
                                    onTintTransparencyChange = { viewModel.setTintTransparency(it) },
                                    onNoiseFactorChange = { viewModel.setNoiseFactor(it) },
                                    onGlowIntensityChange = { viewModel.setGlowIntensity(it) },
                                    onCoilDiskCacheLimitMbChange = { viewModel.setCoilDiskCacheLimitMb(it) },
                                    immersiveModeEnabled = immersiveModeEnabled,
                                    onImmersiveModeEnabledChange = { viewModel.setImmersiveModeEnabled(it) },
                                    hapticsEnabled = hapticsEnabled,
                                    onHapticsEnabledChange = { viewModel.setHapticsEnabled(it) },
                                    hapticIntensity = hapticIntensity,
                                    onHapticIntensityChange = { viewModel.setHapticIntensity(it) },
                                    nfcAlwaysListen = nfcAlwaysListen,
                                    onNfcAlwaysListenChange = { viewModel.setNfcAlwaysListen(it) },
                                    ffmpegEac3Enabled = ffmpegEac3Enabled,
                                    onFfmpegEac3EnabledChange = { viewModel.setFfmpegEac3Enabled(it) },
                                    physicsMass = physicsMass,
                                    physicsStiffness = physicsStiffness,
                                    physicsDampingRatio = physicsDampingRatio,
                                    physicsAmplitude = physicsAmplitude,
                                    physicsGravity = physicsGravity,
                                    onPhysicsMassChange = { viewModel.setPhysicsMass(it) },
                                    onPhysicsStiffnessChange = { viewModel.setPhysicsStiffness(it) },
                                    onPhysicsDampingRatioChange = { viewModel.setPhysicsDampingRatio(it) },
                                    onPhysicsAmplitudeChange = { viewModel.setPhysicsAmplitude(it) },
                                    onPhysicsGravityChange = { viewModel.setPhysicsGravity(it) },
                                    baselineHeight = seekbarBaselineHeight,
                                    onBaselineHeightChange = { viewModel.setSeekbarBaselineHeight(it) },
                                    waveMaxAmp = seekbarWaveMaxAmp,
                                    onWaveMaxAmpChange = { viewModel.setSeekbarWaveMaxAmp(it) },
                                    cycleLength = seekbarCycleLength,
                                    onCycleLengthChange = { viewModel.setSeekbarCycleLength(it) },
                                    shadowOffset = seekbarShadowOffset,
                                    onShadowOffsetChange = { viewModel.setSeekbarShadowOffset(it) },
                                    shadowOpacity = seekbarShadowOpacity,
                                    onShadowOpacityChange = { viewModel.setSeekbarShadowOpacity(it) },
                                    primaryOpacity = seekbarPrimaryOpacity,
                                    onPrimaryOpacityChange = { viewModel.setSeekbarPrimaryOpacity(it) },
                                    thumbRadius = seekbarThumbRadius,
                                    onThumbRadiusChange = { viewModel.setSeekbarThumbRadius(it) },
                                    unplayedStroke = seekbarUnplayedStroke,
                                    onUnplayedStrokeChange = { viewModel.setSeekbarUnplayedStroke(it) },
                                    bloomDuration = seekbarBloomDuration,
                                    onBloomDurationChange = { viewModel.setSeekbarBloomDuration(it) },
                                    onOpenArcPrism = { navController.navigate("arc_prism") }
                                )
                            }
                        }
                        composable(
                            route = "share?type={type}&id={id}",
                            arguments = listOf(
                                androidx.navigation.navArgument("type") { 
                                    type = androidx.navigation.NavType.StringType
                                    nullable = true
                                    defaultValue = null
                                },
                                androidx.navigation.navArgument("id") { 
                                    type = androidx.navigation.NavType.StringType
                                    nullable = true
                                    defaultValue = null
                                }
                            ),
                            enterTransition = { NavTransitions.SheetEnter },
                            exitTransition = { NavTransitions.SheetExit },
                            popEnterTransition = { NavTransitions.SheetPopEnter },
                            popExitTransition = { NavTransitions.SheetPopExit }
                        ) { backStackEntry ->
                            val payloadType = backStackEntry.arguments?.getString("type")
                            val payloadId = backStackEntry.arguments?.getString("id")
                            Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                                val dynamicShareBottomPadding = if (isMiniPlayerVisible && currentlyPlaying != null) 130.dp else 24.dp
                                ShareScreen(
                                    onNavigateBack = { navController.popBackStack() },
                                    onExternalShareClick = { /* TODO implement external share intent */ },
                                    bottomPadding = dynamicShareBottomPadding
                                )
                            }
                        }
                        composable(
                            route = "receive",
                            enterTransition = { NavTransitions.SheetEnter },
                            exitTransition = { NavTransitions.SheetExit },
                            popEnterTransition = { NavTransitions.SheetPopEnter },
                            popExitTransition = { NavTransitions.SheetPopExit }
                        ) {
                            Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                                ReceiveScreen(
                                    onNavigateBack = { navController.popBackStack() }
                                )
                            }
                        }

                        composable(
                            route = "app_icon",
                            enterTransition = { NavTransitions.DetailEnter },
                            exitTransition = { NavTransitions.DetailExit },
                            popEnterTransition = { NavTransitions.DetailPopEnter },
                            popExitTransition = { NavTransitions.DetailPopExit }
                        ) {
                            val appIconVariant by viewModel.appIconVariant.collectAsState()
                            Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                                AppIconScreen(
                                    selectedVariant = appIconVariant,
                                    onVariantSelect = { viewModel.setAppIconVariant(it) },
                                    onNavigateBack = { navController.popBackStack() }
                                )
                            }
                        }
                        composable(
                            route = "now_playing_style_settings",
                            enterTransition = { NavTransitions.DetailEnter },
                            exitTransition = { NavTransitions.DetailExit },
                            popEnterTransition = { NavTransitions.DetailPopEnter },
                            popExitTransition = { NavTransitions.DetailPopExit }
                        ) {
                            Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                                NowPlayingStyleScreen(
                                    nowPlayingStyle = nowPlayingStyle,
                                    onNowPlayingStyleChange = { viewModel.setNowPlayingStyle(it) },
                                    lightThemeForNowPlaying = lightThemeForNowPlaying,
                                    onLightThemeForNowPlayingChange = { viewModel.setLightThemeForNowPlaying(it) },

                                    onNavigateBack = { navController.popBackStack() }
                                )
                            }
                        }

                        composable(
                            route = "equalizer",
                            enterTransition = { NavTransitions.SheetEnter },
                            exitTransition = { NavTransitions.SheetExit },
                            popEnterTransition = { NavTransitions.SheetPopEnter },
                            popExitTransition = { NavTransitions.SheetPopExit }
                        ) {
                            val usbDacOutputState by viewModel.usbDacOutputState.collectAsState()
                            EqualizerScreen(
                                onNavigateBack = { navController.popBackStack() },
                                usbDacEnabled = usbDacOutputState == com.aeswox.arcmusic.playback.UsbDacOutputManager.State.CONNECTED
                            )
                        }
                        composable(
                            route = "media_management",
                            enterTransition = { NavTransitions.DetailEnter },
                            exitTransition = { NavTransitions.DetailExit },
                            popEnterTransition = { NavTransitions.DetailPopEnter },
                            popExitTransition = { NavTransitions.DetailPopExit }
                        ) {
                            Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                                MediaManagementScreen(
                                    onNavigateBack = { navController.popBackStack() },
                                    onNavigateToExcludedFolders = { navController.navigate("excluded_folders") },
                                    viewModel = viewModel
                                )
                            }
                        }
                        composable(
                            route = "excluded_folders",
                            enterTransition = { NavTransitions.DetailEnter },
                            exitTransition = { NavTransitions.DetailExit },
                            popEnterTransition = { NavTransitions.DetailPopEnter },
                            popExitTransition = { NavTransitions.DetailPopExit }
                        ) {
                            Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                                ExcludedFoldersScreen(
                                    onNavigateBack = { navController.popBackStack() },
                                    viewModel = viewModel
                                )
                            }
                        } // ExcludedFoldersScreen Box

                        composable(
                            route = "canvas_settings",
                            enterTransition = { NavTransitions.DetailEnter },
                            exitTransition = { NavTransitions.DetailExit },
                            popEnterTransition = { NavTransitions.DetailPopEnter },
                            popExitTransition = { NavTransitions.DetailPopExit }
                        ) {
                            val canvasEnabled by viewModel.canvasEnabled.collectAsState()
                            val canvasCacheLimitMb by viewModel.canvasCacheLimitMb.collectAsState()
                            
                            // We trigger a re-check of cache size when the screen opens
                            var currentCacheSizeMb by remember { mutableStateOf(0L) }
                            val canvasScope = rememberCoroutineScope()
                            LaunchedEffect(Unit) {
                                val bytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                    viewModel.canvasCacheManager.getCacheSizeBytes()
                                }
                                currentCacheSizeMb = bytes / (1024 * 1024)
                            }
                            
                            Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
                                CanvasSettingsScreen(
                                    canvasEnabled = canvasEnabled,
                                    onCanvasEnabledChange = { viewModel.setCanvasEnabled(it) },
                                    cacheLimitMb = canvasCacheLimitMb,
                                    onCacheLimitMbChange = { viewModel.setCanvasCacheLimitMb(it) },
                                    currentCacheSizeMb = currentCacheSizeMb,
                                    onClearCache = {
                                        canvasScope.launch {
                                            val bytes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                                viewModel.canvasCacheManager.clearCache()
                                                viewModel.canvasCacheManager.getCacheSizeBytes()
                                            }
                                            currentCacheSizeMb = bytes / (1024 * 1024)
                                        }
                                    },
                                    onFetchCanvases = {
                                        val intent = android.content.Intent(this@MainActivity, com.aeswox.arcmusic.service.CanvasFetchService::class.java)
                                        startService(intent)
                                    },
                                    onNavigateBack = { navController.popBackStack() },
                                    glowIntensity = glowIntensity
                                )
                            }
                        }
                    } // NavHost
                    com.aeswox.arcmusic.ui.components.GlobalProgressOverlay(currentRoute = currentRoute)
                                        } // Box (applyHazeAndBackdrop)
                                        
                                        AnimatedBottomChromeScrim(
                                            isNavBarVisible = isNavBarVisible,
                                            miniPlayerVisible = isMiniPlayerVisible && currentlyPlaying != null && currentRoute != "onboarding" && currentRoute != "arc_prism",
                                            bottomInset = bottomInsetPadding,
                                            scrimColorState = scrimColorState,
                                            modifier = Modifier
                                                .align(Alignment.BottomCenter)
                                                .zIndex(20f),
                                        )

                                        val navBarSlideDistancePx = with(LocalDensity.current) {
                                            (96.dp + bottomInsetPadding).toPx()
                                        }
                                        // ── Navigation bar (animated show/hide) ──────────────────────────────
                                        // ENTER: slide up from below + fade with a medium-bouncy spring (satisfying pop).
                                        // EXIT:  slide down + fade with a no-bounce spring (snappy disappear).
                                        AnimatedVisibility(
                                            visible = baseNavBarVisible,
                                            modifier = Modifier
                                                .align(Alignment.BottomCenter)
                                                .zIndex(21f)
                                                .offset {
                                                    androidx.compose.ui.unit.IntOffset(
                                                        0,
                                                        (navBarSlideDistancePx * navBarHeroHideProgressState.value).roundToInt()
                                                    )
                                                },
                                            enter = slideInVertically(
                                                initialOffsetY = { fullHeight -> fullHeight / 2 },
                                                animationSpec = spring(
                                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                                    stiffness = Spring.StiffnessLow
                                                )
                                            ) + fadeIn(
                                                animationSpec = spring(
                                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                                    stiffness = Spring.StiffnessLow
                                                )
                                            ),
                                            exit = slideOutVertically(
                                                targetOffsetY = { fullHeight -> fullHeight },
                                                animationSpec = spring(
                                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                                    stiffness = Spring.StiffnessLow
                                                )
                                            ) + fadeOut(
                                                animationSpec = spring(
                                                    dampingRatio = Spring.DampingRatioNoBouncy,
                                                    stiffness = Spring.StiffnessLow
                                                )
                                            )
                                        ) {
                                            Column(
                                                modifier = Modifier
                                                    .padding(start = 24.dp, end = 24.dp, bottom = 12.dp + innerPadding.calculateBottomPadding()),
                                                verticalArrangement = Arrangement.spacedBy(16.dp)
                                            ) {
                                                com.aeswox.arcmusic.BottomNavigation(
                                                    currentTab = currentTab,
                                                    onTabSelected = { 
                                                        homeHeroStack.topActiveSession?.let { hero -> homeHeroStack.beginDismiss(hero.sessionId) }
                                                        currentTab = it
                                                        if (it != 1) selectedGenre = null
                                                    },
                                                    hazeState = hazeState, 
                                                    tintTransparency = tintTransparency, 
                                                    noiseFactor = noiseFactor
                                                )
                                            }
                                        }
                                        
                                        AnimatedVisibility(
                                            visible = showWelcomeOverlay,
                                            enter = fadeIn(androidx.compose.animation.core.tween(1000)),
                                            exit = fadeOut(androidx.compose.animation.core.tween(2500)),
                                            modifier = Modifier.fillMaxSize().zIndex(30f)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxSize()
                                                    .pointerInput(Unit) {}, // block touches
                                                contentAlignment = Alignment.Center
                                            ) {
                                                // Hide home screen while it's composing/loading
                                                AnimatedGlowBackground(
                                                    modifier = Modifier.fillMaxSize(),
                                                    glowIntensity = glowIntensity,
                                                    color = glowColor
                                                )
                                                
                                                var stage by remember { mutableStateOf(0) }
                                
                                                LaunchedEffect(showWelcomeOverlay) {
                                                    if (showWelcomeOverlay) {
                                                        stage = 0
                                                        kotlinx.coroutines.delay(300)
                                                        stage = 1
                                                        kotlinx.coroutines.delay(600)
                                                        stage = 2
                                                        kotlinx.coroutines.delay(1200)
                                                        stage = 3
                                                        kotlinx.coroutines.delay(500)
                                                        viewModel.setShowWelcomeOverlay(false)
                                                    }
                                                }
                                
                                                val textAlpha by androidx.compose.animation.core.animateFloatAsState(
                                                    targetValue = if (stage == 1 || stage == 2) 1f else 0f,
                                                    animationSpec = androidx.compose.animation.core.tween(1000),
                                                    label = "welcomeAlpha"
                                                )
                                                val textOffsetY by androidx.compose.animation.core.animateFloatAsState(
                                                    targetValue = if (stage == 0) 30f else if (stage == 3) -10f else 0f,
                                                    animationSpec = androidx.compose.animation.core.tween(800),
                                                    label = "welcomeOffset"
                                                )
                                                val textScale by androidx.compose.animation.core.animateFloatAsState(
                                                    targetValue = if (stage == 3) 1.05f else 1f,
                                                    animationSpec = androidx.compose.animation.core.tween(800),
                                                    label = "welcomeScale"
                                                )
                                
                                                Text(
                                                    text = "Welcome",
                                                    style = MaterialTheme.typography.displayLarge.copy(fontWeight = FontWeight.Bold),
                                                    color = MaterialTheme.colorScheme.onBackground,
                                                    modifier = Modifier.graphicsLayer {
                                                        alpha = textAlpha
                                                        translationY = textOffsetY
                                                        scaleX = textScale
                                                        scaleY = textScale
                                                    }
                                                )
                                            }
                                        }
                                    } // Box (line 287)
                                } // PlayerBottomSheet trailing lambda
                            
                            if (showCreatePlaylistFlow) {
                                val tracks by viewModel.libraryTracks.collectAsState()
                                com.aeswox.arcmusic.CreatePlaylistFlow(
                                    tracks = tracks,
                                    hazeState = hazeState,
                                    glowColor = glowColor,
                                    onDismiss = { showCreatePlaylistFlow = false },
                                    onCreatePlaylist = { name, description, coverArtUri, trackIds ->
                                        viewModel.createPlaylist(name, description, coverArtUri, trackIds)
                                    }
                                )
                            }
                        } // end Box E
                    } // end CompositionLocalProvider D
                } // end SharedTransitionLayout C
            } // end Scaffold trailing lambda
            
            lastUpdateResult?.let { result ->
                com.aeswox.arcmusic.components.UpdaterOverlay(
                    isVisible = updateResult != null,
                    updateResult = result,
                    downloadState = downloadState,
                    onDismiss = { updateResult = null },
                    onUpdateClick = { availableUpdate ->
                        downloadState = com.aeswox.arcmusic.updater.DownloadState.Downloading(0f)
                        updateManager.downloadAndInstall(
                            url = availableUpdate.downloadUrl,
                            version = availableUpdate.version,
                            onProgress = { progress ->
                                downloadState = com.aeswox.arcmusic.updater.DownloadState.Downloading(progress)
                            },
                            onCompleteCallback = {
                                downloadState = com.aeswox.arcmusic.updater.DownloadState.ReadyToInstall
                            }
                        )
                    },
                    onInstallClick = {
                        updateManager.installDownloadedUpdate()
                    }
                )
            }
            
            if (!isSplashDismissed) {
                val splashAlpha = if (splashProgress.value > 1.8f) {
                    1f - ((splashProgress.value - 1.8f) / 0.2f).coerceIn(0f, 1f)
                } else 1f
                
                com.aeswox.arcmusic.ui.components.AnimatedSplashScreen(
                    progress = splashProgress.value,
                    modifier = Modifier.graphicsLayer { alpha = splashAlpha }
                )
            }
        } // end Box A (AnimatedSplashScreen container)
        } // end CompositionLocalProvider (JigglePhysics)
    } // end ArcMusicTheme
            } // end CompositionLocalProvider
} // end setContent
    } // end onCreate
} // end MainActivity

@OptIn(com.google.accompanist.permissions.ExperimentalPermissionsApi::class)
@Composable
fun MusicHomeScreen(
    innerPadding: PaddingValues = PaddingValues(0.dp),
    currentTab: Int,
    onTabSelected: (Int) -> Unit,
    selectedGenre: String?,
    onGenreSelected: (String?) -> Unit,
    isLibrarySelectionMode: Boolean,
    onLibrarySelectionModeChange: (Boolean) -> Unit,
    showCreatePlaylistFlow: Boolean,
    onShowCreatePlaylistFlowChange: (Boolean) -> Unit,
    bottomPadding: androidx.compose.ui.unit.Dp = 0.dp,
    onNavigateToCollectionGrowth: () -> Unit = {},
    onNavigateToCollectionHealth: () -> Unit = {},
    onNavigateToArcPrism: () -> Unit = {},
    onNavigateToPlaylistDetails: (String) -> Unit = {},
    onNavigateToShare: (String, String) -> Unit = { _, _ -> },
    onNavigateToReceive: () -> Unit = {},
    modifier: Modifier = Modifier,
    tintTransparency: Float = 0.4f,
    noiseFactor: Float = 0.06f,
    glowIntensity: Float = 0.6f,
    onNavigateToSettings: () -> Unit = {},
    onNavigateToAlbumDetails: (String) -> Unit = {},
    onNavigateToArtistDetails: (String) -> Unit = {},
    onNavigateToQueue: () -> Unit = {},
    onNavigateToEditMetadata: (String) -> Unit = {},
    hasActiveHeroOverlay: Boolean = false,
    hiddenHeroItemIds: Set<String> = emptySet(),
    isHeroInteractive: Boolean = true,
    onOpenHeroDetails: ((LibraryHeroSelection) -> Unit)? = null,
    viewModel: MusicViewModel = hiltViewModel()
) {
    val hazeState = remember { HazeState() }
    val density = LocalDensity.current
    val currentlyPlayingEntity by viewModel.currentlyPlaying.collectAsState()
    val currentSong = currentlyPlayingEntity
    val artworkUrl = currentSong?.artworkUri ?: currentSong?.albumId?.let { "content://media/external/audio/albumart/$it" }
    val glowColor by rememberDominantColor(imageUrl = artworkUrl, defaultColor = Color(0xFF5E90A7))
    val libraryTracks by viewModel.libraryTracks.collectAsState()
    val isScanning by viewModel.isScanning.collectAsState()
    val isLibraryLoaded by viewModel.isLibraryLoaded.collectAsState()
    val isPlaying by viewModel.isPlaying.collectAsState()
    val isMiniPlayerVisible by viewModel.isMiniPlayerVisible.collectAsState()
    val isPlayerExpanded by viewModel.isPlayerExpanded.collectAsState()

    // Bottom padding is provided by MainActivity now

    LaunchedEffect(currentlyPlayingEntity, isPlaying) {
        if (currentlyPlayingEntity != null && isPlaying) {
            viewModel.setMiniPlayerVisible(true)
        }
    }
    
    androidx.compose.runtime.DisposableEffect(Unit) {
        onDispose {
            viewModel.setNavBarVisible(false)
            viewModel.setNavBarHeight(0.dp)
        }
    }

    val permissionsList = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        listOf(Manifest.permission.READ_MEDIA_AUDIO)
    } else {
        listOf(Manifest.permission.READ_EXTERNAL_STORAGE)
    }
    val permissionsState = rememberMultiplePermissionsState(permissions = permissionsList)
    
    androidx.activity.compose.BackHandler(
        enabled = !isPlayerExpanded && !hasActiveHeroOverlay && (showCreatePlaylistFlow || isLibrarySelectionMode || selectedGenre != null || currentTab != 0)
    ) {
        when {
            showCreatePlaylistFlow -> onShowCreatePlaylistFlowChange(false)
            isLibrarySelectionMode -> onLibrarySelectionModeChange(false)
            selectedGenre != null -> onGenreSelected(null)
            currentTab != 0 -> onTabSelected(0)
        }
    }

    val onSongClick: (Track, List<Track>?) -> Unit = { song, queue ->
        com.aeswox.arcmusic.ui.haptics.AppHaptics.click()
        viewModel.setCurrentlyPlaying(song, queue)
        viewModel.setMiniPlayerVisible(true)
    }

    val previousTab = remember { androidx.compose.runtime.mutableIntStateOf(currentTab) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(
                top = innerPadding.calculateTopPadding(),
                bottom = innerPadding.calculateBottomPadding()
            )
    ) {
        AnimatedContent(
            targetState = currentTab,
            modifier = Modifier.fillMaxSize(),
            transitionSpec = {
                val goingRight = targetState > initialState
                val enter = fadeIn(
                    animationSpec = androidx.compose.animation.core.tween(200)
                ) + slideInHorizontally(
                    initialOffsetX = { if (goingRight) it else -it },
                    animationSpec = androidx.compose.animation.core.spring(
                        dampingRatio = androidx.compose.animation.core.Spring.DampingRatioNoBouncy,
                        stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow
                    )
                )
                val exit = fadeOut(
                    animationSpec = androidx.compose.animation.core.tween(180)
                ) + slideOutHorizontally(
                    targetOffsetX = { if (goingRight) -it else it },
                    animationSpec = androidx.compose.animation.core.spring(
                        dampingRatio = androidx.compose.animation.core.Spring.DampingRatioNoBouncy,
                        stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow
                    )
                )
                enter.togetherWith(exit)
            },
            label = "tab_switch"
        ) { tab ->
            val animMiniPlayerHeightContrib by androidx.compose.animation.core.animateDpAsState(
                targetValue = if (isMiniPlayerVisible && currentlyPlayingEntity != null) 80.dp else 0.dp,
                animationSpec = androidx.compose.animation.core.spring(dampingRatio = androidx.compose.animation.core.Spring.DampingRatioNoBouncy, stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow),
                label = "miniPlayerHeightContrib"
            )
            val dynamicBottomPadding = 88.dp + animMiniPlayerHeightContrib
            
            when (tab) {
                0 -> {
                    if (isLibraryLoaded) {
                        if (libraryTracks.isEmpty()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(top = 24.dp, bottom = dynamicBottomPadding)
                            ) {
                                Header(modifier = Modifier.padding(horizontal = 24.dp), onSettingsClick = onNavigateToSettings, onTitleLongClick = onNavigateToReceive)
                                
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight(1f)
                                        .padding(32.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    GlassCard(
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Column(
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.Center,
                                            modifier = Modifier.padding(32.dp).fillMaxWidth()
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.LibraryMusic,
                                                contentDescription = "No music",
                                                modifier = Modifier.size(64.dp),
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                            Spacer(modifier = Modifier.height(16.dp))
                                            Text(
                                                text = "No music found",
                                                style = MaterialTheme.typography.headlineMedium,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            Spacer(modifier = Modifier.height(8.dp))
                                            Text(
                                                text = "Scan your device to find songs or grant storage permissions if you haven't yet.",
                                                style = MaterialTheme.typography.bodyLarge,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                textAlign = androidx.compose.ui.text.style.TextAlign.Center
                                            )
                                            Spacer(modifier = Modifier.height(32.dp))
                                            if (isScanning) {
                                                CircularProgressIndicator(
                                                    color = MaterialTheme.colorScheme.primary,
                                                    modifier = Modifier.padding(12.dp)
                                                )
                                            } else {
                                                AppPrimaryButton(
                                                    text = "Scan Storage",
                                                    onClick = {
                                                        if (!permissionsState.allPermissionsGranted) {
                                                            permissionsState.launchMultiplePermissionRequest()
                                                        } else {
                                                            viewModel.scanMediaStore()
                                                        }
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                            LazyColumn(
                                contentPadding = PaddingValues(top = 24.dp, bottom = dynamicBottomPadding + 24.dp),
                                verticalArrangement = Arrangement.spacedBy(32.dp),
                                userScrollEnabled = isHeroInteractive,
                                modifier = Modifier.physicsBounceOverscroll()
                                    .fillMaxSize()
                            ) {
                                item {
                                    Header(modifier = Modifier.padding(horizontal = 24.dp), onSettingsClick = onNavigateToSettings, onTitleLongClick = onNavigateToReceive)
                                }
                                // Debug buttons moved to Settings > Developer section
    
                                item {
                                    HeroSection(
                                        currentSong = currentSong,
                                        isPlaying = isMiniPlayerVisible,
                                        onPlayClick = onSongClick,
                                        onNavigateToAlbum = onNavigateToAlbumDetails,
                                        onNavigateToArtist = onNavigateToArtistDetails,
                                        onNavigateToArcPrism = onNavigateToArcPrism,
                                        hiddenHeroItemIds = hiddenHeroItemIds,
                                        isHeroInteractive = isHeroInteractive,
                                        onOpenHeroDetails = onOpenHeroDetails,
                                        modifier = Modifier.padding(horizontal = 24.dp)
                                    )
                                }
                                item {
                                    RecentlyPlayedSection(onSongClick = onSongClick)
                                }

                                item {
                                    RecommendedDownloadsSection(onNavigateToCollectionGrowth = onNavigateToCollectionGrowth)
                                }
                                item {
                                    val healthState by viewModel.healthState.collectAsState()
                                    CollectionHealthSection(
                                        healthScore = healthState.healthScore,
                                        onClick = onNavigateToCollectionHealth
                                    )
                                }
                                item {
                                    val stats by viewModel.listeningStats.collectAsState()
                                    ListeningStatsSection(stats = stats, onClick = { onTabSelected(3) })
                                }
                            }
                        }
                    }
                    }
                    1 -> {
                        if (selectedGenre != null) {
                            GenreHubScreenContent(
                                genreName = selectedGenre!!,
                                bottomPadding = dynamicBottomPadding,
                                onNavigateBack = { onGenreSelected(null) },
                                onNavigateToAlbum = onNavigateToAlbumDetails,
                                onNavigateToArtist = onNavigateToArtistDetails,
                                onSongClick = onSongClick,
                                hiddenHeroItemIds = hiddenHeroItemIds,
                                isHeroInteractive = isHeroInteractive,
                                onOpenHeroDetails = onOpenHeroDetails
                            )
                        } else {
                            SearchScreenContent(
                                viewModel = viewModel,
                                bottomPadding = dynamicBottomPadding,
                                onNavigateToAlbumDetails = onNavigateToAlbumDetails,
                                onNavigateToPlaylistDetails = onNavigateToPlaylistDetails,
                                onNavigateToArtistDetails = onNavigateToArtistDetails,
                                onGenreClick = { onGenreSelected(it) },
                                hiddenHeroItemIds = hiddenHeroItemIds,
                                isHeroInteractive = isHeroInteractive,
                                onOpenHeroDetails = onOpenHeroDetails
                            )
                        }
                    }
                    2 -> {
                        LibraryScreenContent(
                            bottomPadding = dynamicBottomPadding,
                            onNavigateToAlbumDetails = onNavigateToAlbumDetails,
                            onNavigateToPlaylistDetails = onNavigateToPlaylistDetails,
                            onNavigateToArtistDetails = onNavigateToArtistDetails,
                            onNavigateToShare = onNavigateToShare,
                            onSelectionModeChange = { onLibrarySelectionModeChange(it) },
                            onCreatePlaylistClick = { onShowCreatePlaylistFlowChange(true) },
                            hiddenHeroItemIds = hiddenHeroItemIds,
                            isHeroInteractive = isHeroInteractive,
                            onOpenHeroDetails = onOpenHeroDetails
                        )
                    }
                    3 -> {
                        val stats by viewModel.listeningStats.collectAsState()
                        val prismReport by viewModel.arcPrismReport.collectAsState()
                        val immersiveMode by viewModel.immersiveModeEnabled.collectAsState()
                        ListeningStatsScreenContent(
                            stats = stats,
                            onTimeRangeSelected = { viewModel.setTimeRange(it) },
                            bottomPadding = dynamicBottomPadding,
                            onNavigateBack = { onTabSelected(0) },
                            onNavigateToArtist = onNavigateToArtistDetails,
                            availablePrismYears = prismReport.availableYears,
                            onOpenArcPrism = { year ->
                                viewModel.selectPrismYear(year)
                                onNavigateToArcPrism()
                            },
                            immersiveModeEnabled = immersiveMode,
                            hiddenHeroItemIds = hiddenHeroItemIds,
                            isHeroInteractive = isHeroInteractive,
                            onOpenHeroDetails = onOpenHeroDetails
                        )
                    }
                }
        }


    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun Header(modifier: Modifier = Modifier, title: String? = "Arc Music", fontSize: androidx.compose.ui.unit.TextUnit = 34.sp, onSettingsClick: () -> Unit = {}, onBackClick: () -> Unit = {}, onTitleLongClick: () -> Unit = {}) {

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (title != null) {
            androidx.compose.material3.Text(
                text = title, 
                style = androidx.compose.material3.MaterialTheme.typography.displaySmall.copy(
                    fontSize = fontSize,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
                ), 
                color = androidx.compose.material3.MaterialTheme.colorScheme.onSurface,
                modifier = androidx.compose.ui.Modifier.combinedClickable(
                    onClick = { /* Do nothing on normal click */ },
                    onLongClick = onTitleLongClick
                )
            )
            Spacer(modifier = Modifier.weight(1f))
        } else {
            JellyIconButton(onClick = onBackClick) {
                Icon(
                    imageVector = Icons.Default.KeyboardArrowDown,
                    contentDescription = "Down",
                    tint = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.size(32.dp)
                )
            }
            Spacer(modifier = Modifier.weight(1f))
        }
        JellyIconButton(onClick = onSettingsClick) {
            Icon(
                imageVector = com.aeswox.arcmusic.ui.components.HugeIcons.Settings, 
                contentDescription = "Settings", 
                tint = MaterialTheme.colorScheme.onSurface, 
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

@Composable
private fun HeroNowPlayingLyricOverlay(
    viewModel: MusicViewModel,
    syncedLines: List<com.aeswox.arcmusic.data.model.SyncedLine>,
    isPlaying: Boolean,
    active: Boolean,
) {
    val positionState = viewModel.currentPosition.collectAsStateWithLifecycle()
    val clock = rememberArcLyricClock(
        positionProvider = { positionState.value },
        isPlaying = isPlaying,
        active = active,
    )
    val activeLine by remember(syncedLines) {
        derivedStateOf {
            val pos = clock.longValue
            syncedLines.firstOrNull { pos >= it.time && pos <= it.lineEndMs() }
                ?: syncedLines.lastOrNull { pos >= it.time }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 14.dp)
            .padding(bottom = 100.dp),
        contentAlignment = Alignment.BottomStart
    ) {
        androidx.compose.animation.AnimatedContent(
            targetState = activeLine,
            transitionSpec = {
                val slideDistance = 150
                (androidx.compose.animation.fadeIn(animationSpec = androidx.compose.animation.core.tween(300)) +
                    androidx.compose.animation.slideInVertically(
                        animationSpec = androidx.compose.animation.core.spring(
                            dampingRatio = 0.8f,
                            stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow
                        )
                    ) { slideDistance })
                    .togetherWith(
                        androidx.compose.animation.fadeOut(animationSpec = androidx.compose.animation.core.tween(300)) +
                        androidx.compose.animation.slideOutVertically(
                            animationSpec = androidx.compose.animation.core.spring(
                                dampingRatio = 0.8f,
                                stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow
                            )
                        ) { -slideDistance }
                    ).using(
                        androidx.compose.animation.SizeTransform(clip = false)
                    )
            },
            modifier = Modifier.fillMaxWidth()
        ) { line ->
            if (line != null && line.line.isNotBlank()) {
                androidx.compose.foundation.layout.BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                    val textMeasurer = androidx.compose.ui.text.rememberTextMeasurer()
                    val baseStyle = MaterialTheme.typography.headlineLarge.copy(
                        fontWeight = androidx.compose.ui.text.font.FontWeight.ExtraBold
                    )
                    val (fittedFontSize, fittedLineHeight) = remember(line.line, constraints.maxWidth, baseStyle) {
                        var currentFontSize = 24f
                        var currentLineHeight = 36f
                        var measuredLayout = textMeasurer.measure(
                            text = androidx.compose.ui.text.AnnotatedString(line.line),
                            style = baseStyle.copy(fontSize = currentFontSize.sp, lineHeight = currentLineHeight.sp),
                            constraints = androidx.compose.ui.unit.Constraints(maxWidth = constraints.maxWidth)
                        )
                        while (measuredLayout.lineCount > 3 && currentFontSize > 12f) {
                            currentFontSize -= 2f
                            currentLineHeight -= 3f
                            measuredLayout = textMeasurer.measure(
                                text = androidx.compose.ui.text.AnnotatedString(line.line),
                                style = baseStyle.copy(fontSize = currentFontSize.sp, lineHeight = currentLineHeight.sp),
                                constraints = androidx.compose.ui.unit.Constraints(maxWidth = constraints.maxWidth)
                            )
                        }
                        currentFontSize to currentLineHeight
                    }

                    ArcSweptLyricLine(
                        line = line,
                        clock = clock,
                        style = baseStyle.copy(
                            fontSize = fittedFontSize.sp,
                            lineHeight = fittedLineHeight.sp
                        ),
                        dimAlpha = 0.45f,
                        textColor = MaterialTheme.colorScheme.onSurface,
                        feather = true,
                        alignEnd = false,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

@Composable
fun HeroSection(
    currentSong: Track?,
    isPlaying: Boolean,
    modifier: Modifier = Modifier,
    onPlayClick: (Track, List<Track>?) -> Unit = { _, _ -> },
    onNavigateToAlbum: (String) -> Unit = {},
    onNavigateToArtist: (String) -> Unit = {},
    onNavigateToArcPrism: () -> Unit = {},
    hiddenHeroItemIds: Set<String> = emptySet(),
    isHeroInteractive: Boolean = true,
    onOpenHeroDetails: ((LibraryHeroSelection) -> Unit)? = null
) {
    val viewModel: MusicViewModel = hiltViewModel()
    val playingStateEnabled by viewModel.heroCardPlayingStateEnabled.collectAsState()
    val includeArtistsAndAlbums by viewModel.heroCardIncludeArtistsAndAlbums.collectAsState()
    val immersiveMode by viewModel.immersiveModeEnabled.collectAsState()
    val useHeroMorph = immersiveMode && onOpenHeroDetails != null
    val heroCornerRadiusPx = with(LocalDensity.current) { 36.dp.toPx() }
    val isOccluded by com.aeswox.arcmusic.ui.components.LocalAppOccludedByPlayer.current
    val isForeground = rememberArcIsForeground()

    val lyricsData by viewModel.lyricsUiState.collectAsState()
    val rawSyncedLines = lyricsData?.synced ?: emptyList()
    val duration by viewModel.duration.collectAsState()
    val syncedLines = remember(rawSyncedLines, duration) {
        if (rawSyncedLines.isEmpty()) return@remember emptyList()
        val enriched = mutableListOf<com.aeswox.arcmusic.data.model.SyncedLine>()
        val gapThreshold = 10_000
        if (rawSyncedLines.first().time > gapThreshold)
            enriched.add(com.aeswox.arcmusic.data.model.SyncedLine(time = 2000, line = "● ● ●"))
        for (i in 0 until rawSyncedLines.size - 1) {
            enriched.add(rawSyncedLines[i])
            if (rawSyncedLines[i + 1].time - rawSyncedLines[i].time > gapThreshold)
                enriched.add(com.aeswox.arcmusic.data.model.SyncedLine(time = rawSyncedLines[i].time + 5000, line = "● ● ●"))
        }
        if (rawSyncedLines.isNotEmpty()) {
            enriched.add(rawSyncedLines.last())
            if (duration > 0 && duration - rawSyncedLines.last().time > gapThreshold)
                enriched.add(com.aeswox.arcmusic.data.model.SyncedLine(time = rawSyncedLines.last().time + 5000, line = "● ● ●"))
        }
        enriched.toList()
    }
    val isActuallyPlaying by viewModel.isPlaying.collectAsState()

    val showNowPlaying = playingStateEnabled && isPlaying && currentSong != null

    val arcPrismReport by viewModel.arcPrismReport.collectAsState()
    val isDecemberSeason = remember { viewModel.isPrismDecemberSeason() }

    var displayPicks by remember { mutableStateOf<List<HeroCardItem>>(emptyList()) }
    
    LaunchedEffect(includeArtistsAndAlbums) {
        val initial = viewModel.fetchHeroCardSnapshot(10)
        displayPicks = initial
    }

    val prismHeroCard = remember(isDecemberSeason, arcPrismReport) {
        if (isDecemberSeason && arcPrismReport.hasData) {
            HeroCardItem.PrismItem(
                year = arcPrismReport.year,
                totalMinutes = arcPrismReport.totalMinutes,
                topArtistName = arcPrismReport.topArtists.firstOrNull()?.name,
                topArtworkUri = arcPrismReport.topTracks.firstOrNull()?.track?.artworkUri
                    ?: arcPrismReport.topArtists.firstOrNull()?.photoUri
            )
        } else {
            null
        }
    }
    val effectivePicks = remember(displayPicks, prismHeroCard) {
        if (prismHeroCard != null) listOf(prismHeroCard) + displayPicks else displayPicks
    }
    
    val pagerState = androidx.compose.foundation.pager.rememberPagerState(
        pageCount = { if (effectivePicks.isEmpty()) 0 else 10_000 }
    )

    LaunchedEffect(includeArtistsAndAlbums, isOccluded, isForeground) {
        if (isOccluded || !isForeground) return@LaunchedEffect
        while (true) {
            delay(45000)
            val nextBatch = viewModel.fetchHeroCardSnapshot(10)
            if (nextBatch.isNotEmpty()) {
                val currentVisible = displayPicks.getOrNull(pagerState.currentPage % displayPicks.size.coerceAtLeast(1))
                displayPicks = if (currentVisible != null) {
                    val slot = pagerState.currentPage % nextBatch.size
                    nextBatch.toMutableList().apply { this[slot] = currentVisible }
                } else {
                    nextBatch
                }
            }
        }
    }

    if (effectivePicks.isNotEmpty()) {
        val springSpec = androidx.compose.animation.core.spring<Float>(
            dampingRatio = 0.85f,
            stiffness = androidx.compose.animation.core.Spring.StiffnessLow
        )

        LaunchedEffect(pagerState.settledPage, showNowPlaying, isOccluded, isForeground, effectivePicks.size) {
            if (effectivePicks.size > 1 && !showNowPlaying && !isOccluded && isForeground) {
                delay(4500)
                val nextPage = pagerState.currentPage + 1
                if (nextPage < 10_000) {
                    pagerState.animateScrollToPage(
                        page = nextPage,
                        animationSpec = springSpec
                    )
                }
            }
        }

        LaunchedEffect(pagerState.isScrollInProgress) {
            if (!pagerState.isScrollInProgress && kotlin.math.abs(pagerState.currentPageOffsetFraction) > 0.01f) {
                pagerState.animateScrollToPage(
                    page = pagerState.currentPage,
                    animationSpec = springSpec
                )
            }
        }
        
        androidx.compose.foundation.pager.HorizontalPager(
            state = pagerState,
            userScrollEnabled = !showNowPlaying && isHeroInteractive,
            flingBehavior = androidx.compose.foundation.pager.PagerDefaults.flingBehavior(
                state = pagerState,
                snapAnimationSpec = springSpec
            ),
            modifier = modifier
                .fillMaxWidth()
                .aspectRatio(1.3f)
                .shadow(
                    elevation = 16.dp,
                    shape = RoundedCornerShape(36.dp),
                    spotColor = Color.Black.copy(alpha = 0.2f)
                )
                .clip(RoundedCornerShape(36.dp))
        ) { page ->
            val activeTrack = currentSong
            val isNowPlayingMode = playingStateEnabled && isPlaying && activeTrack != null && page == pagerState.currentPage
            val suggestedItem = if (isNowPlayingMode) HeroCardItem.TrackItem(activeTrack) else effectivePicks[page % effectivePicks.size]
            
            val artwork = when (suggestedItem) {
                is HeroCardItem.TrackItem -> suggestedItem.track.artworkUri ?: suggestedItem.track.albumId?.let { "content://media/external/audio/albumart/$it" }
                is HeroCardItem.AlbumItem -> suggestedItem.album.artworkUri
                is HeroCardItem.ArtistItem -> suggestedItem.artist.photoUri
                is HeroCardItem.PrismItem -> suggestedItem.topArtworkUri
            }
            
            val titleText = when (suggestedItem) {
                is HeroCardItem.TrackItem -> suggestedItem.track.title
                is HeroCardItem.AlbumItem -> suggestedItem.album.title
                is HeroCardItem.ArtistItem -> suggestedItem.artist.name
                is HeroCardItem.PrismItem -> "Your ${suggestedItem.year} in Sound"
            }
            
            val subtitleText = when (suggestedItem) {
                is HeroCardItem.TrackItem -> suggestedItem.track.artist
                is HeroCardItem.AlbumItem -> suggestedItem.album.artist
                is HeroCardItem.ArtistItem -> "Artist"
                is HeroCardItem.PrismItem -> {
                    val hrs = suggestedItem.totalMinutes / 60L
                    val timeLabel = if (hrs > 0) "${hrs}h listened" else "${suggestedItem.totalMinutes}m listened"
                    if (!suggestedItem.topArtistName.isNullOrBlank()) "$timeLabel • Top: ${suggestedItem.topArtistName}" else timeLabel
                }
            }

            val typeText = when (suggestedItem) {
                is HeroCardItem.TrackItem -> "SONG"
                is HeroCardItem.AlbumItem -> "ALBUM"
                is HeroCardItem.ArtistItem -> "ARTIST"
                is HeroCardItem.PrismItem -> "ARC PRISM"
            }
            
            val heroTarget = when (suggestedItem) {
                is HeroCardItem.AlbumItem -> LibraryHeroKind.Album to suggestedItem.album.title
                is HeroCardItem.ArtistItem -> LibraryHeroKind.Artist to suggestedItem.artist.name
                is HeroCardItem.PrismItem -> null
                is HeroCardItem.TrackItem -> {
                    val albumName = suggestedItem.track.album
                    if (!albumName.isNullOrEmpty() && albumName != "Unknown Album") {
                        LibraryHeroKind.Album to albumName
                    } else {
                        val artistName = suggestedItem.track.artist
                        if (!artistName.isNullOrEmpty() && artistName != "Unknown Artist") {
                            LibraryHeroKind.Artist to artistName
                        } else null
                    }
                }
            }
            val heroId = heroTarget?.let { (kind, targetId) -> "home:hero:$page:${kind.name}:$targetId" }
            if (useHeroMorph && !isNowPlayingMode && suggestedItem !is HeroCardItem.PrismItem) {
                PreloadImmersivePalette(artwork)
            }
            var cardCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
            var loadedPainter by remember(artwork) { mutableStateOf<androidx.compose.ui.graphics.painter.Painter?>(null) }
            val isHeroCardHidden = heroId != null && heroId in hiddenHeroItemIds
            val heroYear = when (suggestedItem) {
                is HeroCardItem.TrackItem -> suggestedItem.track.year
                is HeroCardItem.AlbumItem -> suggestedItem.album.year
                else -> null
            }
            val heroBadgeRes = if (suggestedItem is HeroCardItem.TrackItem) {
                suggestedItem.track.getQualityBadgeResId()
            } else null

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .onGloballyPositioned { cardCoordinates = it }
                    .graphicsLayer {
                        val pageOffset = (pagerState.currentPage - page + pagerState.currentPageOffsetFraction)
                        val absOffset = kotlin.math.abs(pageOffset)
                        val scale = 1f - (absOffset * 0.15f).coerceIn(0f, 1f)
                        val alphaAmt = 1f - (absOffset * 0.5f).coerceIn(0f, 1f)
                        scaleX = scale
                        scaleY = scale
                        alpha = if (isHeroCardHidden) 0f else alphaAmt
                    }
                    .clip(RoundedCornerShape(36.dp))
                    .jellyClick(enabled = isHeroInteractive, showRipple = false) {
                        if (!isNowPlayingMode) {
                            com.aeswox.arcmusic.ui.haptics.AppHaptics.click()
                            if (suggestedItem is HeroCardItem.PrismItem) {
                                onNavigateToArcPrism()
                            } else if (useHeroMorph && heroTarget != null && heroId != null) {
                                val bounds = cardCoordinates?.takeIf { it.isAttached }?.unclippedBoundsInRoot() ?: Rect.Zero
                                val visibleBounds = cardCoordinates?.takeIf { it.isAttached }?.clippedBoundsInRoot() ?: bounds
                                onOpenHeroDetails?.invoke(
                                    LibraryHeroSelection(
                                        itemId = heroId,
                                        kind = heroTarget.first,
                                        targetId = heroTarget.second,
                                        previewTitle = heroTarget.second,
                                        previewArtworkUri = artwork,
                                        sourceBounds = bounds,
                                        sourceCornerRadiusPx = heroCornerRadiusPx,
                                        sourceVisibleBounds = visibleBounds,
                                        previewPainter = loadedPainter,
                                        sourceChromeOverlay = {
                                            HeroCardForegroundChrome(
                                                titleText = titleText,
                                                subtitleText = subtitleText,
                                                typeText = typeText,
                                                includeArtistsAndAlbums = includeArtistsAndAlbums,
                                                year = heroYear,
                                                qualityBadgeResId = heroBadgeRes
                                            )
                                        }
                                    )
                                )
                            } else {
                                when (suggestedItem) {
                                    is HeroCardItem.AlbumItem -> onNavigateToAlbum(suggestedItem.album.title)
                                    is HeroCardItem.ArtistItem -> onNavigateToArtist(suggestedItem.artist.name)
                                    is HeroCardItem.PrismItem -> onNavigateToArcPrism()
                                    is HeroCardItem.TrackItem -> {
                                        val albumName = suggestedItem.track.album
                                        if (!albumName.isNullOrEmpty() && albumName != "Unknown Album") {
                                            onNavigateToAlbum(albumName)
                                        } else {
                                            val artistName = suggestedItem.track.artist
                                            if (!artistName.isNullOrEmpty() && artistName != "Unknown Artist") {
                                                onNavigateToArtist(artistName)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
            ) {
                if (suggestedItem is HeroCardItem.PrismItem) {
                    val opal = com.aeswox.arcmusic.prism.rememberOpalPalette()
                    com.aeswox.arcmusic.prism.OpalAnimatedBackdrop(
                        slideIndex = 0,
                        active = !isOccluded && isForeground && !showNowPlaying,
                        modifier = Modifier.fillMaxSize()
                    )
                    if (!artwork.isNullOrBlank()) {
                        AsyncImage(
                            model = artwork,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(20.dp)
                                .size(78.dp)
                                .clip(RoundedCornerShape(22.dp))
                                .border(1.5.dp, opal.heroPillBorder, RoundedCornerShape(22.dp))
                        )
                    }
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(20.dp)
                            .clip(RoundedCornerShape(100.dp))
                            .background(opal.heroPillBg)
                            .border(1.dp, opal.heroPillBorder, RoundedCornerShape(100.dp))
                            .padding(horizontal = 14.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = "ARC PRISM • ${suggestedItem.year}",
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.2.sp
                            ),
                            color = opal.ink
                        )
                    }
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 18.dp)
                    ) {
                        Text(
                            text = titleText,
                            style = MaterialTheme.typography.headlineLarge.copy(
                                fontSize = 28.sp,
                                fontWeight = FontWeight.ExtraBold
                            ),
                            color = opal.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = subtitleText,
                            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                            color = opal.inkSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        AppPrimaryButton(
                            text = "Open Prism",
                            onClick = {
                                com.aeswox.arcmusic.ui.haptics.AppHaptics.click()
                                onNavigateToArcPrism()
                            },
                            containerColor = opal.heroButtonBg,
                            contentColor = opal.heroButtonText,
                            contentPadding = PaddingValues(horizontal = 36.dp, vertical = 11.dp)
                        )
                    }
                } else {
                    if (suggestedItem is HeroCardItem.ArtistItem) {
                        com.aeswox.arcmusic.ui.components.ArtistImage(
                            model = artwork,
                            contentDescription = titleText,
                            onPainterReady = { loadedPainter = it },
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        AsyncImage(
                            model = artwork,
                            contentDescription = titleText,
                            contentScale = ContentScale.Crop,
                            onSuccess = {
                                loadedPainter = it.painter
                                HeroPainterCache.put(artwork, it.painter)
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    val topAlpha by androidx.compose.animation.core.animateFloatAsState(
                        targetValue = if (isNowPlayingMode) 0.4f else 0.0f,
                        animationSpec = androidx.compose.animation.core.spring(dampingRatio = 0.85f, stiffness = 50f)
                    )

                    val midAlpha by androidx.compose.animation.core.animateFloatAsState(
                        targetValue = if (isNowPlayingMode) 0.8f else 0.0f,
                        animationSpec = androidx.compose.animation.core.spring(dampingRatio = 0.85f, stiffness = 50f)
                    )

                    val midStop by androidx.compose.animation.core.animateFloatAsState(
                        targetValue = if (isNowPlayingMode) 0.6f else 0.35f,
                        animationSpec = androidx.compose.animation.core.spring(dampingRatio = 0.85f, stiffness = 50f)
                    )

                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    0.0f to MaterialTheme.colorScheme.surface.copy(alpha = topAlpha),
                                    midStop to MaterialTheme.colorScheme.surface.copy(alpha = midAlpha),
                                    1.0f to MaterialTheme.colorScheme.surface
                                )
                            )
                    )

                    if (isNowPlayingMode && syncedLines.isNotEmpty()) {
                        HeroNowPlayingLyricOverlay(
                            viewModel = viewModel,
                            syncedLines = syncedLines,
                            isPlaying = isActuallyPlaying,
                            active = !isOccluded && isForeground,
                        )
                    }

                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 12.dp)
                            .animateContentSize(animationSpec = androidx.compose.animation.core.spring(dampingRatio = 0.85f, stiffness = 50f))
                    ) {
                        Text(
                            text = titleText,
                            style = MaterialTheme.typography.headlineLarge.copy(fontSize = 30.sp),
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = subtitleText,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        
                        androidx.compose.animation.AnimatedVisibility(
                            visible = !isNowPlayingMode,
                            enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.expandVertically(),
                            exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.shrinkVertically()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                AppPrimaryButton(
                                    text = "Play",
                                    onClick = { 
                                        com.aeswox.arcmusic.ui.haptics.AppHaptics.click()
                                        when (suggestedItem) {
                                            is HeroCardItem.TrackItem -> onPlayClick(suggestedItem.track, displayPicks.mapNotNull { if (it is HeroCardItem.TrackItem) it.track else null })
                                            is HeroCardItem.AlbumItem -> viewModel.playAlbum(suggestedItem.album.title)
                                            is HeroCardItem.ArtistItem -> viewModel.playArtist(suggestedItem.artist.name)
                                            is HeroCardItem.PrismItem -> onNavigateToArcPrism()
                                        }
                                    },
                                    containerColor = MaterialTheme.colorScheme.onSurface,
                                    contentColor = MaterialTheme.colorScheme.surface,
                                    contentPadding = PaddingValues(horizontal = 48.dp, vertical = 12.dp)
                                )
                                
                                Spacer(modifier = Modifier.weight(1f))
                                
                                Column(horizontalAlignment = Alignment.End) {
                                    if (includeArtistsAndAlbums) {
                                        Text(
                                            text = typeText,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                                            modifier = Modifier.padding(bottom = 2.dp)
                                        )
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        val year = when (suggestedItem) {
                                            is HeroCardItem.TrackItem -> suggestedItem.track.year
                                            is HeroCardItem.AlbumItem -> suggestedItem.album.year
                                            else -> null
                                        }
                                        
                                        if (year != null && year > 0) {
                                            Text(
                                                text = year.toString(),
                                                style = MaterialTheme.typography.titleMedium,
                                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                                            )
                                        }
                                        
                                        if (heroBadgeRes != null) {
                                            Spacer(modifier = Modifier.width(12.dp))
                                            Icon(
                                                painter = androidx.compose.ui.res.painterResource(id = heroBadgeRes),
                                                contentDescription = "Quality",
                                                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                                                modifier = Modifier.size(24.dp)
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroCardForegroundChrome(
    titleText: String,
    subtitleText: String,
    typeText: String,
    includeArtistsAndAlbums: Boolean,
    year: Int?,
    qualityBadgeResId: Int?,
    topAlpha: Float = 0f,
    midAlpha: Float = 0f,
    midStop: Float = 0.35f,
    showActionRow: Boolean = true,
    onPlayClick: () -> Unit = {}
) {
    Box(modifier = Modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to MaterialTheme.colorScheme.surface.copy(alpha = topAlpha),
                        midStop to MaterialTheme.colorScheme.surface.copy(alpha = midAlpha),
                        1.0f to MaterialTheme.colorScheme.surface
                    )
                )
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(start = 24.dp, end = 24.dp, top = 24.dp, bottom = 12.dp)
        ) {
            Text(
                text = titleText,
                style = MaterialTheme.typography.headlineLarge.copy(fontSize = 30.sp),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = subtitleText,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.9f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(16.dp))
            if (showActionRow) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    AppPrimaryButton(
                        text = "Play",
                        onClick = onPlayClick,
                        containerColor = MaterialTheme.colorScheme.onSurface,
                        contentColor = MaterialTheme.colorScheme.surface,
                        contentPadding = PaddingValues(horizontal = 48.dp, vertical = 12.dp)
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    Column(horizontalAlignment = Alignment.End) {
                        if (includeArtistsAndAlbums) {
                            Text(
                                text = typeText,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.5f),
                                modifier = Modifier.padding(bottom = 2.dp)
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (year != null && year > 0) {
                                Text(
                                    text = year.toString(),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f)
                                )
                            }
                            if (qualityBadgeResId != null) {
                                Spacer(modifier = Modifier.width(12.dp))
                                Icon(
                                    painter = androidx.compose.ui.res.painterResource(id = qualityBadgeResId),
                                    contentDescription = "Quality",
                                    tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun HorizontalArtworkListSection(title: String, songs: List<Track>, onSongClick: (Track, List<Track>?) -> Unit = { _, _ -> }, modifier: Modifier = Modifier) {
    Column(
        verticalArrangement = Arrangement.spacedBy(16.dp), 
        modifier = modifier
    ) {
        Text(
            text = title, 
            style = MaterialTheme.typography.headlineMedium, 
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 24.dp)
        )
        LazyRow(
modifier = Modifier.physicsBounceOverscroll(isHorizontal = true),

            contentPadding = PaddingValues(horizontal = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            items(songs) { song ->
                AsyncImage(
                    model = song.artworkUri ?: song.albumId?.let { "content://media/external/audio/albumart/$it" },
                    contentDescription = song.title,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(160.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .jellyClick { onSongClick(song, songs) }
                )
            }
        }
    }
}



@Composable
fun RecentlyPlayedSection(modifier: Modifier = Modifier, onSongClick: (Track, List<Track>?) -> Unit = { _, _ -> }) {
    val viewModel: MusicViewModel = hiltViewModel()
    val songs by viewModel.recentlyPlayed.collectAsState()
    val previousQueue by viewModel.previousQueueSummary.collectAsState()
    
    if (songs.isEmpty() && previousQueue == null) return
    
    Column(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = modifier
    ) {
        Text(
            text = "Recently Played", 
            style = MaterialTheme.typography.headlineMedium, 
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 24.dp)
        )
        
        GlassCard(
            modifier = Modifier.padding(horizontal = 24.dp)
        ) {
            Column(
                modifier = Modifier.padding(vertical = 12.dp)
            ) {
                previousQueue?.let { prev ->
                    PreviousQueueItem(
                        summary = prev,
                        onClick = { viewModel.resumePreviousQueue() }
                    )
                    if (songs.isNotEmpty()) {
                        HorizontalDivider(
                            modifier = Modifier.padding(horizontal = 16.dp),
                            thickness = 0.5.dp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.14f)
                        )
                    }
                }
                songs.forEach { song ->
                    RecentlyPlayedItem(song, onSongClick = { s -> onSongClick(s, songs) })
                }
            }
        }
    }
}

@Composable
fun PreviousQueueItem(summary: PreviousQueueSummary, onClick: () -> Unit = {}) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .jellyClick { onClick() }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            if (!summary.artworkUrl.isNullOrBlank()) {
                AsyncImage(
                    model = summary.artworkUrl,
                    contentDescription = "Resume Previous Queue",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.35f))
            )
            Icon(
                imageVector = Icons.Filled.PlayArrow,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Resume Previous Queue",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${summary.currentTrackTitle} · ${summary.trackCount} ${if (summary.trackCount == 1) "song" else "songs"}",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = formatDuration(if (summary.positionMs >= 1000L) summary.positionMs else summary.durationMs),
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
        )
    }
}

@Composable
fun RecentlyPlayedItem(song: Track, onSongClick: (Track) -> Unit = {}) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .jellyClick { onSongClick(song) }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(
            model = song.artworkUri ?: song.albumId?.let { "content://media/external/audio/albumart/$it" },
            contentDescription = song.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = song.title, 
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), 
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = song.artist, 
                style = MaterialTheme.typography.bodyMedium, 
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = formatDuration(song.durationMs),
            style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
        )
    }
}

@Composable
fun RecommendedDownloadsSection(onNavigateToCollectionGrowth: () -> Unit = {}, modifier: Modifier = Modifier) {
    val viewModel: MusicViewModel = hiltViewModel()
    val cards by viewModel.homescreenRecommendations.collectAsState()
    
    if (cards.isEmpty()) {
        return
    }
    
    Column(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .jellyClick { onNavigateToCollectionGrowth() }
                .padding(horizontal = 24.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Recommended Downloads", 
                style = MaterialTheme.typography.headlineMedium, 
                color = MaterialTheme.colorScheme.onSurface
            )
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = "Go to Collection Growth",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        
        GlassCard(
            modifier = Modifier.padding(horizontal = 24.dp)
        ) {
            Column(
                modifier = Modifier.padding(vertical = 12.dp)
            ) {
                cards.forEach { card ->
                    RecommendedDownloadItem(card, viewModel)
                }
            }
        }
    }
}

@Composable
fun RecommendedDownloadItem(card: GrowthCard, viewModel: MusicViewModel) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val uriHandler = androidx.compose.ui.platform.LocalUriHandler.current
    val scope = rememberCoroutineScope()
    
    val title = when (card) {
        is GrowthCard.NewSong -> card.trackTitle
        is GrowthCard.Trending -> card.trackTitle
        is GrowthCard.NewRelease -> card.albumTitle
        is GrowthCard.MissingTracks -> card.albumTitle
        is GrowthCard.CompleteCollection -> card.missingAlbumTitle
        is GrowthCard.Discovery -> card.suggestedArtistName
    }
    
    val artist = when (card) {
        is GrowthCard.NewSong -> card.artistName
        is GrowthCard.Trending -> card.artistName
        is GrowthCard.NewRelease -> card.artistName
        is GrowthCard.MissingTracks -> card.artistName
        is GrowthCard.CompleteCollection -> card.artistName
        is GrowthCard.Discovery -> "Similar to ${card.becauseOfArtist}"
    }
    
    val imageUrl = card.imageUrl

    val badgeText = when (card) {
        is GrowthCard.NewSong -> "NEW "
        is GrowthCard.Trending -> "TRENDING "
        is GrowthCard.NewRelease -> "ALBUM "
        is GrowthCard.MissingTracks -> "MISSING "
        is GrowthCard.CompleteCollection -> "COMPLETE "
        is GrowthCard.Discovery -> "ARTIST "
    }
    
    val badgeColor = when (card) {
        is GrowthCard.NewSong -> MaterialTheme.colorScheme.primary
        is GrowthCard.Trending -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.secondary
    }

    val downloadType = when (card) {
        is GrowthCard.NewSong, is GrowthCard.Trending -> SpotiFlacDownloadType.TRACK
        is GrowthCard.NewRelease, is GrowthCard.MissingTracks, is GrowthCard.CompleteCollection -> SpotiFlacDownloadType.ALBUM
        is GrowthCard.Discovery -> SpotiFlacDownloadType.ARTIST
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .jellyClick { 
                val encodedQuery = java.net.URLEncoder.encode("$title $artist", "UTF-8")
                try {
                    uriHandler.openUri("https://music.youtube.com/search?q=$encodedQuery")
                } catch (_: Exception) {
                }
            }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(
            model = imageUrl,
            contentDescription = title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title, 
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold), 
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = badgeText, 
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold), 
                    color = badgeColor
                )
                Text(
                    text = artist, 
                    style = MaterialTheme.typography.bodyMedium, 
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        JellyIconButton(onClick = {
            val query = if (downloadType == SpotiFlacDownloadType.ARTIST) title else "$title $artist"
            performSpotiFlacDownload(context, scope, viewModel, query, downloadType)
        }) {
            Icon(
                imageVector = com.aeswox.arcmusic.ui.components.HugeIcons.CloudDownload, 
                contentDescription = "Download",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(AppCornerRadius))
            .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.55f)),
        content = content
    )
}

@Composable
fun ListeningStatsSection(
    stats: ListeningStatsData,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {}
) {
    // Derive display values from real data
    val topArtist = stats.topArtists.firstOrNull()
    val topGenre  = stats.topGenres.firstOrNull()

    // Weekly total: sum of the last 7 days (or currently selected dynamic range)
    val weeklyMinutes = stats.totalMinutes
    val weeklyHours   = weeklyMinutes / 60L
    val weeklyMins    = weeklyMinutes % 60L
    val weeklyText    = when {
        weeklyHours > 0 && weeklyMins > 0 -> "${weeklyHours}.${weeklyMins / 6} hrs"
        weeklyHours > 0                   -> "${weeklyHours} hrs"
        weeklyMinutes > 0                 -> "${weeklyMinutes} min"
        else                              -> "â€”"
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = modifier
    ) {
        Text(
            text = "Listening Stats",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 24.dp)
        )

        GlassCard(
            modifier = Modifier
                .padding(horizontal = 24.dp)
                .jellyClick { onClick() }
        ) {
            Column(modifier = Modifier.padding(24.dp)) {

                // â”€â”€ Row 1: Top Artist | Favorite Genre â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    // Top Artist
                    Column {
                        Text(
                            text = "TOP ARTIST",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        if (topArtist != null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                com.aeswox.arcmusic.ui.components.ArtistImage(
                                    model = topArtist.photoUri,
                                    contentDescription = topArtist.artistName,
                                    modifier = Modifier
                                        .size(32.dp)
                                        .clip(CircleShape)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = topArtist.artistName,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        } else {
                            Text(
                                text = "No data yet",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    // Favorite Genre
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = "FAVORITE GENRE",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        if (topGenre != null) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Outlined.MusicNote,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(
                                    text = topGenre.genre,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        } else {
                            Text(
                                text = "â€”",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(32.dp))

                // â”€â”€ Row 2: Weekly Listening | Mini bar chart â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€â”€
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom
                ) {
                    Column {
                        Text(
                            text = "WEEKLY LISTENING",
                            style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = weeklyText,
                            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }

                    // Mini bar chart from real dynamic data
                    val maxMinutes = stats.chartData.maxOfOrNull { it.value }?.takeIf { it > 0L } ?: 1L
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.Bottom,
                        modifier = Modifier.height(40.dp)
                    ) {
                        stats.chartData.takeLast(7).forEach { entry ->
                            val heightFraction = (entry.value.toFloat() / maxMinutes).coerceIn(0.04f, 1f)
                            val alpha = if (heightFraction >= 0.95f) 1f else heightFraction * 0.75f + 0.15f
                            Box(
                                modifier = Modifier
                                    .width(8.dp)
                                    .fillMaxHeight(heightFraction)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(
                                        MaterialTheme.colorScheme.onSurface.copy(alpha = alpha.coerceIn(0.2f, 1f))
                                    )
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreenContent(
    viewModel: MusicViewModel,
    modifier: Modifier = Modifier,
    bottomPadding: androidx.compose.ui.unit.Dp,
    onNavigateToAlbumDetails: (String) -> Unit = {},
    onNavigateToPlaylistDetails: (String) -> Unit = {},
    onNavigateToArtistDetails: (String) -> Unit = {},
    onGenreClick: (String) -> Unit = {},
    hiddenHeroItemIds: Set<String> = emptySet(),
    isHeroInteractive: Boolean = true,
    onOpenHeroDetails: ((LibraryHeroSelection) -> Unit)? = null
) {
    val immersiveMode by viewModel.immersiveModeEnabled.collectAsState()
    val useHeroMorph = immersiveMode && onOpenHeroDetails != null
    val searchQuery by viewModel.searchQuery.collectAsState()
    val searchResults by viewModel.searchResults.collectAsState()
    val genreCounts by viewModel.genreCounts.collectAsState()
    val recentSearches by viewModel.recentSearches.collectAsState()
    val aiSearchResult by viewModel.aiSearchResult.collectAsState()
    val geminiApiKey by viewModel.geminiApiKey.collectAsState()
    val keyboardController = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    var selectedFilter by rememberSaveable { mutableStateOf("All") }
    var aiQuery by rememberSaveable { mutableStateOf("") }
    val isAiMode = selectedFilter == "AI"
    
    // Reset selected filter when search query transitions between empty and active
    LaunchedEffect(searchQuery.isEmpty()) {
        if (!isAiMode) {
            selectedFilter = "All"
        }
    }

    // Clear AI results when switching away from AI mode
    LaunchedEffect(isAiMode) {
        if (!isAiMode) {
            viewModel.clearAiSearch()
        }
    }
    
    LazyColumn(
        contentPadding = PaddingValues(top = 24.dp, bottom = bottomPadding + 24.dp),
        verticalArrangement = Arrangement.spacedBy(32.dp),
        userScrollEnabled = isHeroInteractive,
        modifier = modifier.physicsBounceOverscroll().fillMaxSize()
    ) {
        item {
            SearchHeader(
                onClearHistory = { viewModel.clearAllRecentSearches() },
                modifier = Modifier.padding(horizontal = 24.dp)
            )
        }
        item {
            SearchBar(
                query = if (isAiMode) aiQuery else searchQuery,
                onQueryChange = { 
                    if (isAiMode) aiQuery = it else viewModel.updateSearchQuery(it)
                },
                onSearch = { 
                    if (isAiMode) {
                        viewModel.performAiSearch(aiQuery)
                    } else {
                        viewModel.saveRecentSearch(searchQuery)
                    }
                    keyboardController?.hide()
                },
                isAiMode = isAiMode,
                showAiIcon = !geminiApiKey.isNullOrBlank(),
                onAiToggle = {
                    selectedFilter = if (isAiMode) "All" else "AI"
                },
                modifier = Modifier.padding(horizontal = 24.dp)
            )
        }
        item {
            FilterChips(
                isSearchActive = if (isAiMode) false else searchQuery.isNotEmpty(),
                selectedFilter = selectedFilter,
                onFilterSelected = { selectedFilter = it }
            )
        }

        if (isAiMode) {
            // AI Search results
            when (aiSearchResult) {
                is AiSearchUiState.Idle -> {
                    item {
                        AiSearchPromptHint(modifier = Modifier.padding(horizontal = 24.dp))
                    }
                }
                is AiSearchUiState.Loading -> {
                    item {
                        AiSearchLoadingState(modifier = Modifier.padding(horizontal = 24.dp))
                    }
                }
                is AiSearchUiState.Empty -> {
                    item {
                        SearchEmptyState(modifier = Modifier.padding(horizontal = 24.dp))
                    }
                }
                is AiSearchUiState.Success -> {
                    val tracks = (aiSearchResult as AiSearchUiState.Success).tracks
                    item {
                        Column(modifier = Modifier.padding(horizontal = 24.dp)) {
                            Text(
                                text = "AI picks for you",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(bottom = 16.dp)
                            )
                            SongsResultSection(
                                tracks = tracks,
                                onTrackClick = { viewModel.setCurrentlyPlaying(it, tracks) }
                            )
                        }
                    }
                }
                is AiSearchUiState.Error -> {
                    item {
                        AiSearchErrorState(
                            message = (aiSearchResult as AiSearchUiState.Error).message,
                            modifier = Modifier.padding(horizontal = 24.dp)
                        )
                    }
                }
            }
        } else if (searchQuery.isEmpty()) {
            if ((selectedFilter == "All" || selectedFilter == "Recent") && recentSearches.isNotEmpty()) {
                item { 
                    RecentSearchesSection(
                        recentSearches = recentSearches, 
                        onClearAll = { viewModel.clearAllRecentSearches() },
                        onClearItem = { viewModel.deleteRecentSearch(it) },
                        onItemClick = { 
                            viewModel.updateSearchQuery(it)
                            viewModel.saveRecentSearch(it)
                            keyboardController?.hide()
                        },
                        modifier = Modifier.padding(horizontal = 24.dp)
                    ) 
                }
            } else {
                item {
                    EmptyRecentSearches(
                        filter = selectedFilter,
                        modifier = Modifier.padding(horizontal = 24.dp)
                    )
                }
            }

        } else if (searchResults is SearchResultsUiState.Success) {
            val data = searchResults as SearchResultsUiState.Success
            
            val hasTopResult = data.tracks.firstOrNull() != null
            val hasSongs = data.tracks.isNotEmpty()
            val hasAlbums = data.albums.isNotEmpty()
            val hasArtists = data.artists.isNotEmpty()
            val hasPlaylists = data.playlists.isNotEmpty()

            val showTopResult = hasTopResult && (selectedFilter == "All" || selectedFilter == "Top result")
            val showSongs = hasSongs && (selectedFilter == "All" || selectedFilter == "Songs")
            val showAlbums = hasAlbums && (selectedFilter == "All" || selectedFilter == "Albums")
            val showArtists = hasArtists && (selectedFilter == "All" || selectedFilter == "Artists")
            val showPlaylists = hasPlaylists && (selectedFilter == "All" || selectedFilter == "Playlists")

            if (!showTopResult && !showSongs && !showAlbums && !showArtists && !showPlaylists) {
                item { SearchEmptyState(modifier = Modifier.padding(horizontal = 24.dp)) }
            } else {
                if (showTopResult) {
                    item { 
                        TopResultSection(
                            track = data.tracks.first(), 
                            modifier = Modifier.padding(horizontal = 24.dp),
                            onClick = { 
                                com.aeswox.arcmusic.ui.haptics.AppHaptics.click()
                                viewModel.setCurrentlyPlaying(data.tracks.first(), data.tracks) 
                            }
                        ) 
                    }
                }
                if (showSongs) {
                    val tracksToShow = if (selectedFilter == "All") data.tracks.take(4) else data.tracks
                    item { 
                        SongsResultSection(
                            tracks = tracksToShow, 
                            modifier = Modifier.padding(horizontal = 24.dp),
                            onTrackClick = { 
                                com.aeswox.arcmusic.ui.haptics.AppHaptics.click()
                                viewModel.setCurrentlyPlaying(it, data.tracks) 
                            }
                        ) 
                    }
                }
                if (showAlbums) {
                    item {
                        AlbumsResultSection(
                            albums = data.albums,
                            modifier = Modifier.padding(horizontal = 24.dp),
                            onNavigateToAlbumDetails = onNavigateToAlbumDetails,
                            useHeroMorph = useHeroMorph,
                            hiddenHeroItemIds = hiddenHeroItemIds,
                            isHeroInteractive = isHeroInteractive,
                            onOpenHeroDetails = onOpenHeroDetails
                        )
                    }
                }
                if (showArtists) {
                    item {
                        ArtistsResultSection(
                            artists = data.artists,
                            modifier = Modifier.padding(horizontal = 24.dp),
                            onNavigateToArtistDetails = onNavigateToArtistDetails,
                            useHeroMorph = useHeroMorph,
                            hiddenHeroItemIds = hiddenHeroItemIds,
                            isHeroInteractive = isHeroInteractive,
                            onOpenHeroDetails = onOpenHeroDetails
                        )
                    }
                }
                if (showPlaylists) {
                    item {
                        PlaylistsResultSection(
                            playlists = data.playlists,
                            modifier = Modifier.padding(horizontal = 24.dp),
                            onNavigateToPlaylistDetails = onNavigateToPlaylistDetails,
                            useHeroMorph = useHeroMorph,
                            hiddenHeroItemIds = hiddenHeroItemIds,
                            isHeroInteractive = isHeroInteractive,
                            onOpenHeroDetails = onOpenHeroDetails
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SearchHeader(
    onClearHistory: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "Search", 
            style = androidx.compose.material3.MaterialTheme.typography.displaySmall.copy(
                fontSize = 34.sp,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
            ), 
            color = MaterialTheme.colorScheme.onSurface
        )
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            MorphingMenu(
                items = listOf(
                    MorphingMenuItem(
                        text = "Clear search history",
                        icon = HugeIcons.Delete,
                        isDestructive = true,
                        onClick = onClearHistory
                    )
                ),
                tint = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
fun SearchBar(
    query: String = "",
    onQueryChange: (String) -> Unit = {},
    onSearch: () -> Unit = {},
    isAiMode: Boolean = false,
    showAiIcon: Boolean = true,
    onAiToggle: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var textFieldValue by remember { mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(text = query)) }

    LaunchedEffect(query) {
        if (query != textFieldValue.text) {
            textFieldValue = textFieldValue.copy(text = query)
        }
    }

    val backgroundColor by androidx.compose.animation.animateColorAsState(
        targetValue = if (isAiMode) MaterialTheme.colorScheme.primary.copy(alpha = 0.15f) else MaterialTheme.colorScheme.surfaceContainerHigh,
        animationSpec = androidx.compose.animation.core.tween(300)
    )

    val iconTint by androidx.compose.animation.animateColorAsState(
        targetValue = if (isAiMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = androidx.compose.animation.core.tween(300)
    )

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(32.dp))
            .background(backgroundColor)
            .padding(horizontal = 24.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = if (isAiMode) Icons.Outlined.AutoAwesome else HugeIcons.Search,
            contentDescription = "Search",
            tint = iconTint
        )
        Spacer(modifier = Modifier.width(12.dp))
        androidx.compose.foundation.text.BasicTextField(
            value = textFieldValue,
            onValueChange = {
                textFieldValue = it
                if (it.text != query) {
                    onQueryChange(it.text)
                }
            },
            textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
            modifier = Modifier.weight(1f).padding(vertical = 12.dp),
            singleLine = true,
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { onSearch() }),
            decorationBox = { innerTextField ->
                if (textFieldValue.text.isEmpty()) {
                    Text(
                        text = if (isAiMode) "Describe the music you want..." else "Search songs, albums, artists...",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                    )
                }
                innerTextField()
            }
        )
        if (textFieldValue.text.isEmpty()) {
            if (showAiIcon) {
                JellyIconButton(onClick = onAiToggle) {
                    Icon(
                        imageVector = Icons.Outlined.AutoAwesome,
                        contentDescription = "AI Mode",
                        tint = iconTint
                    )
                }
            }
        } else {
            JellyIconButton(onClick = { 
                textFieldValue = androidx.compose.ui.text.input.TextFieldValue("")
                onQueryChange("") 
            }) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = "Clear",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
fun AiSearchPromptHint(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Outlined.AutoAwesome,
            contentDescription = null,
            modifier = Modifier.size(64.dp),
            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "Try things like:",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "\"Upbeat songs from the 80s\"\n\"Relaxing acoustic music\"\n\"Electronic dance tracks\"",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            lineHeight = 24.sp
        )
    }
}

@Composable
fun AiSearchLoadingState(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 64.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        CircularProgressIndicator(
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "Gemini is picking songs...",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun AiSearchErrorState(message: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Outlined.ErrorOutline,
            contentDescription = null,
            modifier = Modifier.size(64.dp),
            tint = MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
        )
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            text = "Oops",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
    }
}

@Composable
fun FilterChips(isSearchActive: Boolean = false, selectedFilter: String, onFilterSelected: (String) -> Unit, modifier: Modifier = Modifier) {
    val filters = if (isSearchActive) {
        listOf("All", "Top result", "Songs", "Albums", "Artists", "Playlists")
    } else {
        listOf("All", "Songs", "Albums", "Artists", "Playlists", "Genres")
    }

    LazyRow(
        contentPadding = PaddingValues(horizontal = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier.physicsBounceOverscroll(isHorizontal = true).fillMaxWidth()
    ) {
        items(filters) { filter ->
            val isSelected = filter == selectedFilter
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(if (isSelected) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainerHigh)
                    .jellyClick { onFilterSelected(filter) }
                    .padding(horizontal = 24.dp, vertical = 12.dp)
            ) {
                Text(
                    text = filter,
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isSelected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

@Composable
fun RecentSearchesSection(
    recentSearches: List<com.aeswox.arcmusic.db.entities.SearchHistory>,
    onClearAll: () -> Unit,
    onClearItem: (String) -> Unit,
    onItemClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    GlassCard(
        modifier = modifier
    ) {
        Column(modifier = Modifier.padding(24.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Recent searches",
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (recentSearches.isNotEmpty()) {
                    Text(
                        text = "Clear all",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.jellyClick { onClearAll() }
                    )
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            if (recentSearches.isEmpty()) {
                Text(
                    text = "No recent searches",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.padding(vertical = 16.dp)
                )
            } else {
                recentSearches.forEach { search ->
                    androidx.compose.runtime.key(search.query) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .pointerInput(search.query) {
                                    detectTapGestures(
                                        onLongPress = { onClearItem(search.query) },
                                        onTap = { onItemClick(search.query) }
                                    )
                                }
                                .padding(vertical = 16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = HugeIcons.Search,
                                contentDescription = "Search",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.width(16.dp))
                            Text(
                                text = search.query,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = Icons.Default.ChevronRight,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun EmptyRecentSearches(
    filter: String = "All",
    modifier: Modifier = Modifier
) {
    val title = when (filter) {
        "Songs" -> "Search for songs"
        "Albums" -> "Search for albums"
        "Artists" -> "Search for artists"
        "Playlists" -> "Search for playlists"
        "Genres" -> "Search for genres"
        else -> "No recent searches"
    }

    val subtitle = when (filter) {
        "Songs" -> "Type a song name in the search bar above"
        "Albums" -> "Type an album name in the search bar above"
        "Artists" -> "Type an artist name in the search bar above"
        "Playlists" -> "Type a playlist name in the search bar above"
        "Genres" -> "Type a genre in the search bar above"
        else -> "Songs, albums, and artists you search for will appear here"
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 48.dp, bottom = 32.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Box(
                modifier = Modifier
                    .size(96.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.5f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = HugeIcons.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.size(40.dp)
                )
            }
            Spacer(modifier = Modifier.height(24.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.padding(horizontal = 32.dp)
            )
        }
    }
}

data class Category(val name: String, val rawName: String = name, val color: Color, val bgColor: Color, val icon: androidx.compose.ui.graphics.vector.ImageVector)

@Composable
fun BrowseCategoriesSection(genreCounts: List<MusicViewModel.GenreCount>, modifier: Modifier = Modifier, onGenreClick: (String) -> Unit = {}) {
    Column(modifier = modifier) {
        Text(
            text = "Browse categories",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 8.dp)
        )
        Spacer(modifier = Modifier.height(16.dp))
        val fallbackColors = listOf(
            Color(0xFFFF6B6B),
            Color(0xFFFF8E3C),
            Color(0xFF9D4EDD),
            Color(0xFFFFB703),
            Color(0xFF34A853),
            Color(0xFFE91E63)
        )
        val fallbackIcons = listOf(Icons.Default.Star, HugeIcons.Play, Icons.Default.Language, Icons.Outlined.MusicNote, Icons.Default.Home, HugeIcons.Heart)
        
        val categories = genreCounts.take(12).mapIndexed { index, genreCount ->
            val color = fallbackColors[index % fallbackColors.size]
            val icon = fallbackIcons[index % fallbackIcons.size]
            val nameWithCount = "${genreCount.genre.replaceFirstChar { it.uppercase() }} (${genreCount.count})"
            Category(nameWithCount, genreCount.genre, color, color, icon)
        }
        
        if (categories.isEmpty()) {
            Text(
                text = "No categories found",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 8.dp)
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                for (i in categories.indices step 2) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        CategoryCard(
                            category = categories[i],
                            modifier = Modifier.weight(1f),
                            onClick = { onGenreClick(categories[i].rawName) }
                        )
                        if (i + 1 < categories.size) {
                            CategoryCard(
                                category = categories[i + 1],
                                modifier = Modifier.weight(1f),
                                onClick = { onGenreClick(categories[i + 1].rawName) }
                            )
                        } else {
                            Spacer(modifier = Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun CategoryCard(category: Category, modifier: Modifier = Modifier, onClick: () -> Unit = {}) {
    Box(
        modifier = modifier
            .height(112.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .background(category.color.copy(alpha = 0.12f))
            .jellyClick { onClick() }
            .padding(24.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.Start
        ) {
            Icon(
                imageVector = category.icon,
                contentDescription = null,
                tint = category.color,
                modifier = Modifier.size(36.dp)
            )
            Text(
                text = category.name,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Bold),
                color = category.color
            )
        }
    }
}

@Composable
fun TopResultSection(track: com.aeswox.arcmusic.db.entities.Track, modifier: Modifier = Modifier, onClick: () -> Unit = {}) {
    Column(modifier = modifier) {
        Text(
            text = "Top result",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
        Spacer(modifier = Modifier.height(16.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp)
                .clip(RoundedCornerShape(36.dp))
                .jellyClick { onClick() }
        ) {
            val fallbackImage = R.drawable.ic_default_artwork
            AsyncImage(
                model = track.artworkUri ?: fallbackImage,
                contentDescription = track.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        brush = androidx.compose.ui.graphics.Brush.verticalGradient(
                            colors = listOf(Color.Transparent, Color.Black.copy(alpha = 0.2f), Color.Black.copy(alpha = 0.8f))
                        )
                    )
            )
            
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(24.dp),
                verticalArrangement = Arrangement.SpaceBetween
            ) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = 0.2f))
                        .padding(horizontal = 12.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "SONG",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 1.sp),
                        color = Color.White
                    )
                }
                
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = track.title,
                                style = MaterialTheme.typography.displayMedium.copy(fontWeight = FontWeight.Bold),
                                color = Color.White,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Text(
                            text = track.artist,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White.copy(alpha = 0.8f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(Color.White)
                            .jellyClick { onClick() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = HugeIcons.Play,
                            contentDescription = "Play",
                            tint = Color.Black,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SectionHeader(title: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Bottom
    ) {
        Text(
            text = title,
            style = androidx.compose.material3.MaterialTheme.typography.displaySmall.copy(
                fontSize = 32.sp,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold
            ), 
            color = MaterialTheme.colorScheme.onSurface
        )
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.jellyClick { }) {
            Text(
                text = "See all",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
fun SongsResultSection(tracks: List<com.aeswox.arcmusic.db.entities.Track>, modifier: Modifier = Modifier, onTrackClick: (com.aeswox.arcmusic.db.entities.Track) -> Unit = {}) {
    Column(modifier = modifier) {
        SectionHeader(title = "Songs")
        Spacer(modifier = Modifier.height(16.dp))
        GlassCard {
            Column(modifier = Modifier.padding(8.dp)) {
                val fallbackImage = R.drawable.ic_default_artwork
                tracks.forEach { track ->
                    val durationMs = track.durationMs
                    val minutes = durationMs / 1000 / 60
                    val seconds = (durationMs / 1000 % 60).toString().padStart(2, '0')
                    SongResultItem(
                        title = track.title, 
                        artist = track.artist, 
                        duration = "$minutes:$seconds", 
                        imageUrl = track.artworkUri ?: fallbackImage,
                        qualityBadgeResId = null,
                        isExplicit = track.isExplicit == true,
                        onClick = { onTrackClick(track) }
                    )
                }
            }
        }
    }
}

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun SongResultItem(title: String, artist: String, duration: String, imageUrl: Any?, isActive: Boolean = false, isSelectionMode: Boolean = false, isSelected: Boolean = false, qualityBadgeResId: Int? = null, isExplicit: Boolean = false, onLongClick: (() -> Unit)? = null, onClick: () -> Unit = {}) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(if (isActive) MaterialTheme.colorScheme.surfaceContainerLow else Color.Transparent)
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.width(24.dp), contentAlignment = Alignment.Center) {
            if (isActive) {
                Icon(
                    imageVector = Icons.Default.Equalizer,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        Box(modifier = Modifier.size(48.dp)) {
            AsyncImage(
                model = imageUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            )
            if (isSelectionMode) {
                Box(
                    modifier = Modifier
                        .padding(4.dp)
                        .align(Alignment.TopStart)
                        .size(16.dp)
                        .clip(CircleShape)
                        .background(if (isSelected) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.3f))
                        .border(1.5.dp, if (isSelected) androidx.compose.ui.graphics.Color.Transparent else androidx.compose.ui.graphics.Color.White, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(10.dp)
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (isActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (false /* isExplicit */) {
                    Spacer(modifier = Modifier.width(6.dp))
                    com.aeswox.arcmusic.ExplicitBadge()
                }
            }
            Text(
                text = artist,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(8.dp))
        Box(
            modifier = Modifier.width(36.dp),
            contentAlignment = Alignment.Center
        ) {
            if (qualityBadgeResId != null) {
                androidx.compose.foundation.Image(
                    painter = androidx.compose.ui.res.painterResource(id = qualityBadgeResId),
                    contentDescription = "Audio Quality Badge",
                    modifier = Modifier.fillMaxWidth(0.5f).alpha(0.7f),
                    contentScale = androidx.compose.ui.layout.ContentScale.Fit,
                    colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(MaterialTheme.colorScheme.onSurfaceVariant)
                )
            }
        }
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = duration,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun AlbumsResultSection(
    albums: List<com.aeswox.arcmusic.db.entities.Album>,
    modifier: Modifier = Modifier,
    onNavigateToAlbumDetails: (String) -> Unit = {},
    useHeroMorph: Boolean = false,
    hiddenHeroItemIds: Set<String> = emptySet(),
    isHeroInteractive: Boolean = true,
    onOpenHeroDetails: ((LibraryHeroSelection) -> Unit)? = null
) {
    Column(modifier = modifier) {
        SectionHeader(title = "Albums")
        Spacer(modifier = Modifier.height(16.dp))
        LazyRow(
            modifier = Modifier.physicsBounceOverscroll(isHorizontal = true),
            userScrollEnabled = isHeroInteractive,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            items(albums) { album ->
                val fallbackImage = R.drawable.ic_default_artwork
                val yearStr = if (album.year != null && album.year > 0) "${album.year} • " else ""
                val subtitle = "$yearStr${album.trackCount} songs"
                val heroId = "search:album:${album.id}"
                if (useHeroMorph) PreloadImmersivePalette(album.artworkUri)
                AlbumResultItem(
                    title = album.title,
                    year = subtitle,
                    imageUrl = album.artworkUri ?: fallbackImage,
                    onClick = { onNavigateToAlbumDetails(album.title) },
                    isHeroHidden = heroId in hiddenHeroItemIds,
                    interactionEnabled = isHeroInteractive,
                    onHeroClick = if (useHeroMorph) {
                        { bounds, visibleBounds, cornerPx ->
                            onOpenHeroDetails?.invoke(
                                LibraryHeroSelection(
                                    itemId = heroId,
                                    kind = LibraryHeroKind.Album,
                                    targetId = album.title,
                                    previewTitle = album.title,
                                    previewArtworkUri = album.artworkUri,
                                    previewFallbackResId = if (album.artworkUri == null) fallbackImage else null,
                                    sourceBounds = bounds,
                                    sourceCornerRadiusPx = cornerPx,
                                    sourceVisibleBounds = visibleBounds
                                )
                            )
                        }
                    } else null
                )
            }
        }
    }
}

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun AlbumResultItem(
    title: String,
    year: String,
    imageUrl: Any?,
    modifier: Modifier = Modifier.width(140.dp),
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit = {},
    immersive: Boolean = false,
    isHeroHidden: Boolean = false,
    interactionEnabled: Boolean = true,
    onHeroClick: ((Rect, Rect, Float) -> Unit)? = null
) {
    var artworkCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val cornerRadiusPx = with(LocalDensity.current) { 24.dp.toPx() }
    Column(
        modifier = modifier.combinedClickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            enabled = interactionEnabled,
            onClick = {
                if (onHeroClick != null) {
                    val bounds = artworkCoordinates?.takeIf { it.isAttached }?.unclippedBoundsInRoot() ?: Rect.Zero
                    val visibleBounds = artworkCoordinates?.takeIf { it.isAttached }?.clippedBoundsInRoot() ?: bounds
                    onHeroClick(bounds, visibleBounds, cornerRadiusPx)
                } else {
                    onClick()
                }
            },
            onLongClick = onLongClick
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .onGloballyPositioned { artworkCoordinates = it }
                .graphicsLayer { alpha = if (isHeroHidden) 0f else 1f }
        ) {
            AsyncImage(
                model = imageUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onSuccess = { HeroPainterCache.put(imageUrl, it.painter) },
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(24.dp))
            )
            if (isSelectionMode) {
                Box(
                    modifier = Modifier
                        .padding(8.dp)
                        .align(Alignment.TopStart)
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(if (isSelected) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.3f))
                        .border(1.5.dp, if (isSelected) androidx.compose.ui.graphics.Color.Transparent else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge,
            color = if (immersive) androidx.compose.ui.graphics.Color.White else MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = year,
            style = MaterialTheme.typography.bodyMedium,
            color = if (immersive) androidx.compose.ui.graphics.Color.White.copy(alpha = 0.6f) else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun ArtistsResultSection(
    artists: List<com.aeswox.arcmusic.db.entities.Artist>,
    modifier: Modifier = Modifier,
    onNavigateToArtistDetails: (String) -> Unit = {},
    useHeroMorph: Boolean = false,
    hiddenHeroItemIds: Set<String> = emptySet(),
    isHeroInteractive: Boolean = true,
    onOpenHeroDetails: ((LibraryHeroSelection) -> Unit)? = null
) {
    Column(modifier = modifier) {
        SectionHeader(title = "Artists")
        Spacer(modifier = Modifier.height(16.dp))
        LazyRow(
            modifier = Modifier.physicsBounceOverscroll(isHorizontal = true),
            userScrollEnabled = isHeroInteractive,
            horizontalArrangement = Arrangement.spacedBy(24.dp)
        ) {
            items(artists) { artist ->
                val fallbackImage = R.drawable.ic_default_artwork
                val heroId = "search:artist:${artist.id}"
                if (useHeroMorph) PreloadImmersivePalette(artist.photoUri)
                ArtistResultItem(
                    name = artist.name,
                    imageUrl = artist.photoUri ?: fallbackImage,
                    isVerified = artist.isFavorite,
                    onClick = { onNavigateToArtistDetails(artist.name) },
                    isHeroHidden = heroId in hiddenHeroItemIds,
                    interactionEnabled = isHeroInteractive,
                    onHeroClick = if (useHeroMorph) {
                        { bounds, visibleBounds, cornerPx ->
                            onOpenHeroDetails?.invoke(
                                LibraryHeroSelection(
                                    itemId = heroId,
                                    kind = LibraryHeroKind.Artist,
                                    targetId = artist.name,
                                    previewTitle = artist.name,
                                    previewArtworkUri = artist.photoUri,
                                    previewFallbackResId = if (artist.photoUri == null) fallbackImage else null,
                                    sourceBounds = bounds,
                                    sourceCornerRadiusPx = cornerPx,
                                    sourceVisibleBounds = visibleBounds
                                )
                            )
                        }
                    } else null
                )
            }
        }
    }
}

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun ArtistResultItem(
    name: String,
    imageUrl: Any?,
    isVerified: Boolean = false,
    modifier: Modifier = Modifier.width(100.dp),
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit = {},
    isHeroHidden: Boolean = false,
    interactionEnabled: Boolean = true,
    onHeroClick: ((Rect, Rect, Float) -> Unit)? = null
) {
    var artworkCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = modifier.combinedClickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            enabled = interactionEnabled,
            onClick = {
                if (onHeroClick != null) {
                    val bounds = artworkCoordinates?.takeIf { it.isAttached }?.unclippedBoundsInRoot() ?: Rect.Zero
                    val visibleBounds = artworkCoordinates?.takeIf { it.isAttached }?.clippedBoundsInRoot() ?: bounds
                    onHeroClick(bounds, visibleBounds, bounds.width / 2f)
                } else {
                    onClick()
                }
            },
            onLongClick = onLongClick
        )
    ) {
        Box(
            modifier = Modifier
                .size(100.dp)
                .onGloballyPositioned { artworkCoordinates = it }
                .graphicsLayer { alpha = if (isHeroHidden) 0f else 1f }
        ) {
            com.aeswox.arcmusic.ui.components.ArtistImage(
                model = imageUrl,
                contentDescription = null,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
            )
            if (isSelectionMode) {
                Box(
                    modifier = Modifier
                        .padding(4.dp)
                        .align(Alignment.TopStart)
                        .size(24.dp)
                        .clip(CircleShape)
                        .background(if (isSelected) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.3f))
                        .border(1.5.dp, if (isSelected) androidx.compose.ui.graphics.Color.Transparent else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f), CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = name,
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (isVerified) {
                Spacer(modifier = Modifier.width(4.dp))
                Icon(
                    imageVector = Icons.Default.Verified,
                    contentDescription = null,
                    tint = Color(0xFF60A5FA),
                    modifier = Modifier.size(14.dp)
                )
            }
        }
    }
}

@Composable
fun PlaylistsResultSection(
    playlists: List<com.aeswox.arcmusic.db.entities.Playlist>,
    modifier: Modifier = Modifier,
    onNavigateToPlaylistDetails: (String) -> Unit = {},
    useHeroMorph: Boolean = false,
    hiddenHeroItemIds: Set<String> = emptySet(),
    isHeroInteractive: Boolean = true,
    onOpenHeroDetails: ((LibraryHeroSelection) -> Unit)? = null
) {
    Column(modifier = modifier) {
        SectionHeader(title = "Playlists")
        Spacer(modifier = Modifier.height(16.dp))
        LazyRow(
            modifier = Modifier.physicsBounceOverscroll(isHorizontal = true),
            userScrollEnabled = isHeroInteractive,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            items(playlists) { playlist ->
                val fallbackImage = R.drawable.ic_default_artwork
                val heroId = "search:playlist:${playlist.id}"
                if (useHeroMorph) PreloadImmersivePalette(playlist.coverArtUri)
                PlaylistResultItem(
                    title = playlist.name,
                    subtitle = "Playlist",
                    imageUrl = playlist.coverArtUri ?: fallbackImage,
                    onClick = { onNavigateToPlaylistDetails(playlist.name) },
                    isHeroHidden = heroId in hiddenHeroItemIds,
                    interactionEnabled = isHeroInteractive,
                    onHeroClick = if (useHeroMorph) {
                        { bounds, visibleBounds, cornerPx ->
                            onOpenHeroDetails?.invoke(
                                LibraryHeroSelection(
                                    itemId = heroId,
                                    kind = LibraryHeroKind.Playlist,
                                    targetId = playlist.name,
                                    previewTitle = playlist.name,
                                    previewArtworkUri = playlist.coverArtUri,
                                    previewFallbackResId = if (playlist.coverArtUri == null) fallbackImage else null,
                                    sourceBounds = bounds,
                                    sourceCornerRadiusPx = cornerPx,
                                    sourceVisibleBounds = visibleBounds
                                )
                            )
                        }
                    } else null
                )
            }
        }
    }
}

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
fun PlaylistResultItem(
    title: String,
    subtitle: String,
    imageUrl: Any?,
    modifier: Modifier = Modifier.width(280.dp),
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    onLongClick: (() -> Unit)? = null,
    onClick: () -> Unit = {},
    isHeroHidden: Boolean = false,
    interactionEnabled: Boolean = true,
    onHeroClick: ((Rect, Rect, Float) -> Unit)? = null
) {
    var artworkCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val cornerRadiusPx = with(LocalDensity.current) { 16.dp.toPx() }
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                enabled = interactionEnabled,
                onClick = {
                    if (onHeroClick != null) {
                        val bounds = artworkCoordinates?.takeIf { it.isAttached }?.unclippedBoundsInRoot() ?: Rect.Zero
                        val visibleBounds = artworkCoordinates?.takeIf { it.isAttached }?.clippedBoundsInRoot() ?: bounds
                        onHeroClick(bounds, visibleBounds, cornerRadiusPx)
                    } else {
                        onClick()
                    }
                },
                onLongClick = onLongClick
            )
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isSelectionMode) {
            Box(
                modifier = Modifier
                    .padding(end = 12.dp)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(if (isSelected) MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent)
                    .border(1.5.dp, if (isSelected) androidx.compose.ui.graphics.Color.Transparent else MaterialTheme.colorScheme.onSurfaceVariant, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (isSelected) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
        AsyncImage(
            model = imageUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            onSuccess = { HeroPainterCache.put(imageUrl, it.painter) },
            modifier = Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(16.dp))
                .onGloballyPositioned { artworkCoordinates = it }
                .graphicsLayer { alpha = if (isHeroHidden) 0f else 1f }
        )
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
fun CollectionHealthSection(healthScore: Int = 100, modifier: Modifier = Modifier, onClick: () -> Unit = {}) {
    Column(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = modifier
    ) {
        Text(
            text = "Collection Health", 
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Medium), 
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 24.dp)
        )
        
        GlassCard(
            modifier = Modifier.padding(horizontal = 24.dp).jellyClick { onClick() }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "COLLECTION HEALTH",
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold, letterSpacing = 0.5.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Icon(
                        imageVector = Icons.Default.ChevronRight,
                        contentDescription = "Go to Collection Health",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp)
                    )
                }
                
                Spacer(modifier = Modifier.height(24.dp))
                
                Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(64.dp)) {
                        CircularProgressIndicator(
                            progress = { healthScore / 100f },
                            modifier = Modifier.fillMaxSize(),
                            color = MaterialTheme.colorScheme.onSurface,
                            trackColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f),
                            strokeWidth = 3.dp,
                            strokeCap = androidx.compose.ui.graphics.StrokeCap.Round
                        )
                        Text(
                            text = "${healthScore}%",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    
                    Spacer(modifier = Modifier.width(20.dp))
                    
                    Column {
                        Text(
                            text = "${healthScore}%",
                            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = if (healthScore == 100) "Your collection is perfect!" else "Your collection is in great\nshape.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            lineHeight = 18.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SearchEmptyState(modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 24.dp, bottom = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(36.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                .padding(vertical = 48.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    modifier = Modifier
                        .size(120.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = HugeIcons.Search,
                        contentDescription = "Search",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(48.dp)
                    )
                }
                
                Spacer(modifier = Modifier.height(32.dp))
                
                Text(
                    text = "Nothing found",
                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurface
                )
                
                Spacer(modifier = Modifier.height(16.dp))
                
                Text(
                    text = "Try a different search term or check\nyour spelling.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 32.dp)
                )
            }
        }
        
        Spacer(modifier = Modifier.height(48.dp))
        
        Text(
            text = "TRY SEARCHING FOR",
            style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.sp),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 16.dp)
        )
        
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            SearchSuggestionChip(label = "Artists")
            SearchSuggestionChip(label = "Playlists")
            SearchSuggestionChip(label = "Albums")
        }
    }
}

@Composable
fun SearchSuggestionChip(label: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surface)
            .jellyClick { }
            .padding(horizontal = 20.dp, vertical = 10.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun AnimatedBottomChromeScrim(
    isNavBarVisible: Boolean,
    miniPlayerVisible: Boolean,
    bottomInset: androidx.compose.ui.unit.Dp,
    scrimColorState: androidx.compose.runtime.State<Color>,
    modifier: Modifier = Modifier,
) {
    val miniPlayerH = 80.dp
    val navBarH = 70.dp
    val rawGradientHeight = when {
        isNavBarVisible && miniPlayerVisible -> navBarH + 16.dp + miniPlayerH + 32.dp
        isNavBarVisible -> navBarH + 32.dp
        miniPlayerVisible -> miniPlayerH + 32.dp
        else -> 0.dp
    } + bottomInset
    val animGradientHeight by animateDpAsState(
        targetValue = rawGradientHeight,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "bottomChromeGradientHeight"
    )
    val bottomChromeVisible = isNavBarVisible || miniPlayerVisible
    val gradientAlpha by animateFloatAsState(
        targetValue = if (bottomChromeVisible) 1f else 0f,
        animationSpec = tween(durationMillis = 220),
        label = "bottomChromeGradientAlpha"
    )
    BottomChromeGradient(
        height = animGradientHeight,
        alpha = gradientAlpha,
        modifier = modifier,
        colorOverride = scrimColorState.value
    )
}

@Composable
private fun RenderHeroMorphStack(
    heroStack: HeroMorphStackState,
    isTopRoute: Boolean,
    isPlayerExpanded: Boolean,
    navController: androidx.navigation.NavHostController,
    viewModel: MusicViewModel,
) {
    val maxBackgroundBlurRadiusPx = with(LocalDensity.current) { 12.dp.toPx() }
    heroStack.allSessions.forEach { session ->
        key(session.sessionId) {
            val selection = session.selection
            val isBlurredByChild = !session.isClosing && heroStack.isActiveSessionBlurred(session.sessionId)
            val layerBlurProgressState = animateFloatAsState(
                targetValue = if (isBlurredByChild) 1f else 0f,
                animationSpec = spring(
                    dampingRatio = 0.9f,
                    stiffness = 310f
                ),
                label = "heroLayerBlur"
            )
            val layerBlurEffect = remember { CachedBlurEffect() }
            val isTopActive = !session.isClosing && heroStack.topActiveSession?.sessionId == session.sessionId
            FrostedHeroMorphOverlay(
                session = session,
                backHandlerEnabled = isTopActive && !isPlayerExpanded && isTopRoute,
                onBeginDismiss = { heroStack.beginDismiss(session.sessionId) },
                onReopenFromClosing = { heroStack.reopenClosing(session.sessionId) },
                onFinishDismiss = { heroStack.finishDismiss(session.sessionId) },
                modifier = Modifier.zIndex(heroStack.zIndexFor(session))
            ) { morphScope ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val radiusPx = maxBackgroundBlurRadiusPx * layerBlurProgressState.value.coerceIn(0f, 1f)
                            renderEffect = layerBlurEffect.get(radiusPx)
                        }
                ) {
                    when (selection.kind) {
                        LibraryHeroKind.Album -> AlbumDetailsScreen(
                            albumId = selection.targetId,
                            onNavigateBack = morphScope.onBeginDismiss,
                            onNavigateToArtist = { aId -> navController.navigate("artist_details/${android.net.Uri.encode(aId)}") },
                            onNavigateToAlbum = { aId -> navController.navigate("album_details/${android.net.Uri.encode(aId)}") },
                            onNavigateToShare = { type, id -> navController.navigate("share?type=$type&id=$id") },
                            viewModel = viewModel,
                            heroMorphScope = morphScope,
                            previewTitle = selection.previewTitle,
                            previewArtworkUri = selection.previewArtworkUri,
                            previewFallbackResId = selection.previewFallbackResId,
                            previewPainter = selection.previewPainter,
                            hiddenHeroItemIds = heroStack.hiddenItemIdsFor(session.sessionId),
                            isHeroInteractive = isTopActive,
                            onOpenHeroDetails = { childSelection ->
                                heroStack.open(childSelection, parentSessionId = session.sessionId)
                            }
                        )
                        LibraryHeroKind.Artist -> ArtistDetailsScreen(
                            artistId = selection.targetId,
                            onNavigateBack = morphScope.onBeginDismiss,
                            onNavigateToAlbum = { albumId -> navController.navigate("album_details/${android.net.Uri.encode(albumId)}") },
                            onNavigateToAllTracks = { aId -> navController.navigate("artist_tracks/${android.net.Uri.encode(aId)}") },
                            onNavigateToAllAlbums = { aId -> navController.navigate("artist_albums/${android.net.Uri.encode(aId)}") },
                            onNavigateToShare = { type, id -> navController.navigate("share?type=$type&id=$id") },
                            viewModel = viewModel,
                            heroMorphScope = morphScope,
                            previewTitle = selection.previewTitle,
                            previewArtworkUri = selection.previewArtworkUri,
                            previewFallbackResId = selection.previewFallbackResId,
                            previewPainter = selection.previewPainter,
                            hiddenHeroItemIds = heroStack.hiddenItemIdsFor(session.sessionId),
                            isHeroInteractive = isTopActive,
                            onOpenHeroDetails = { childSelection ->
                                heroStack.open(childSelection, parentSessionId = session.sessionId)
                            }
                        )
                        LibraryHeroKind.Playlist -> PlaylistDetailsScreen(
                            playlistId = selection.targetId,
                            onNavigateBack = morphScope.onBeginDismiss,
                            onNavigateToShare = { type, id -> navController.navigate("share?type=$type&id=$id") },
                            viewModel = viewModel,
                            heroMorphScope = morphScope,
                            previewTitle = selection.previewTitle,
                            previewArtworkUri = selection.previewArtworkUri,
                            previewFallbackResId = selection.previewFallbackResId,
                            previewPainter = selection.previewPainter,
                            isHeroInteractive = isTopActive
                        )
                    }
                }
            }
        }
    }
}

