package com.aeswox.arcmusic

import com.aeswox.arcmusic.ui.animations.physicsBounceOverscroll
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.haze
import com.aeswox.arcmusic.ui.animations.jellyClick
import com.aeswox.arcmusic.ui.animations.jelly
import com.aeswox.arcmusic.ui.components.*
import com.aeswox.arcmusic.ui.haptics.AppHaptics
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.lazy.items
import com.aeswox.arcmusic.data.model.NowPlayingStyle
import com.aeswox.arcmusic.db.entities.Playlist

@Composable
fun SettingsScreen(
    themeMode: ThemeMode,
    heroCardPlayingStateEnabled: Boolean,
    nowPlayingStyle: NowPlayingStyle,
    lastFmApiKey: String?,
    fanartTvApiKey: String?,
    geminiApiKey: String?,
    onThemeModeChange: (ThemeMode) -> Unit,
    onHeroCardPlayingStateEnabledChange: (Boolean) -> Unit,
    heroCardIncludeArtistsAndAlbums: Boolean = false,
    onHeroCardIncludeArtistsAndAlbumsChange: (Boolean) -> Unit,
    dynamicColorsEnabled: Boolean = true,
    onDynamicColorsEnabledChange: (Boolean) -> Unit,
    autoplayEnabled: Boolean = false,
    onAutoplayEnabledChange: (Boolean) -> Unit,
    skipSilenceEnabled: Boolean = false,
    onSkipSilenceEnabledChange: (Boolean) -> Unit,
    resumeOnBluetoothEnabled: Boolean = false,
    onResumeOnBluetoothEnabledChange: (Boolean) -> Unit,
    audioDuckingEnabled: Boolean = true,
    onAudioDuckingEnabledChange: (Boolean) -> Unit,
    ambientLyricsEnabled: Boolean = true,
    onAmbientLyricsEnabledChange: (Boolean) -> Unit = {},
    usbDacEnabled: Boolean = false,
    onUsbDacEnabledChange: (Boolean) -> Unit = {},
    usbDacConnected: Boolean = false,
    usbDacStatus: String = "",
    onNowPlayingStyleChange: (NowPlayingStyle) -> Unit,
    onLastFmApiKeyChange: (String) -> Unit,
    onFanartTvApiKeyChange: (String) -> Unit,
    onGeminiApiKeyChange: (String) -> Unit,
    onNavigateToWaveProperties: () -> Unit,
    onNavigateToJigglePhysics: () -> Unit,
    onNavigateToEqualizer: () -> Unit,
    onNavigateToDeveloperOptions: () -> Unit,
    onNavigateToMediaManagement: () -> Unit,
    onNavigateToNowPlayingStyleSettings: () -> Unit,
    onNavigateToCanvasSettings: () -> Unit,
    onNavigateToAppIcon: () -> Unit,
    onNavigateToBackupRestore: () -> Unit,
    onNavigateBack: () -> Unit,
    onScanMediaStore: () -> Unit = {},
    onRunDeepScan: () -> Unit = {},
    onTestEac3: () -> Unit = {},
    onImportM3u: (android.net.Uri) -> Unit = {},
    onExportM3u: (android.net.Uri, String) -> Unit = { _, _ -> },
    playlists: List<Playlist> = emptyList(),
    canvasEnabled: Boolean = true,
    onCanvasEnabledChange: (Boolean) -> Unit = {},
    onClearScanLog: () -> Unit = {},
    onExportScanLog: () -> Unit = {},
    developerOptionsUnlocked: Boolean = false,
    onUnlockDeveloperOptions: () -> Unit = {},
    autoUpdateEnabled: Boolean = true,
    onAutoUpdateEnabledChange: (Boolean) -> Unit = {},
    onCheckForUpdates: () -> Unit = {},
    bottomPadding: androidx.compose.ui.unit.Dp = 24.dp,
    modifier: Modifier = Modifier
) {
    val hazeState = remember { HazeState() }
    val context = androidx.compose.ui.platform.LocalContext.current
    var showApiKeyDialog by remember { mutableStateOf(false) }
    var apiKeyInput by remember { mutableStateOf("") }
    
    var showExportPlaylistDialog by remember { mutableStateOf(false) }
    var playlistToExport by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<String?>(null) }
    
    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportM3u(uri)
        }
    }
    
    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("audio/mpegurl")
    ) { uri ->
        val targetPlaylist = playlistToExport
        if (uri != null && targetPlaylist != null) {
            onExportM3u(uri, targetPlaylist)
            playlistToExport = null
        }
    }
    
    if (showApiKeyDialog) {
        AlertDialog(
            onDismissRequest = { showApiKeyDialog = false },
            title = { Text("Last.fm API Key") },
            text = {
                OutlinedTextField(
                    value = apiKeyInput,
                    onValueChange = { apiKeyInput = it },
                    label = { Text("Enter API Key") },
                    singleLine = true
                )
            },
            confirmButton = {
                JellyTextButton(onClick = {
                    onLastFmApiKeyChange(apiKeyInput)
                    showApiKeyDialog = false
                }) { Text("Save") }
            },
            dismissButton = {
                JellyTextButton(onClick = { showApiKeyDialog = false }) { Text("Cancel") }
            }
        )
    }

    var showFanartTvApiKeyDialog by remember { mutableStateOf(false) }
    var fanartTvApiKeyInput by remember { mutableStateOf("") }

    if (showFanartTvApiKeyDialog) {
        AlertDialog(
            onDismissRequest = { showFanartTvApiKeyDialog = false },
            title = { Text("Fanart.tv API Key") },
            text = {
                OutlinedTextField(
                    value = fanartTvApiKeyInput,
                    onValueChange = { fanartTvApiKeyInput = it },
                    label = { Text("Enter API Key") },
                    singleLine = true
                )
            },
            confirmButton = {
                JellyTextButton(onClick = {
                    onFanartTvApiKeyChange(fanartTvApiKeyInput)
                    showFanartTvApiKeyDialog = false
                }) { Text("Save") }
            },
            dismissButton = {
                JellyTextButton(onClick = { showFanartTvApiKeyDialog = false }) { Text("Cancel") }
            }
        )
    }

    var showGeminiApiKeyDialog by remember { mutableStateOf(false) }
    var geminiApiKeyInput by remember { mutableStateOf("") }

    if (showGeminiApiKeyDialog) {
        AlertDialog(
            onDismissRequest = { showGeminiApiKeyDialog = false },
            title = { Text("Gemini API Key") },
            text = {
                Column {
                    Text(
                        text = "Get a free key from aistudio.google.com",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                    OutlinedTextField(
                        value = geminiApiKeyInput,
                        onValueChange = { geminiApiKeyInput = it },
                        label = { Text("Enter API Key") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                JellyTextButton(onClick = {
                    onGeminiApiKeyChange(geminiApiKeyInput)
                    showGeminiApiKeyDialog = false
                }) { Text("Save") }
            },
            dismissButton = {
                JellyTextButton(onClick = { showGeminiApiKeyDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showExportPlaylistDialog) {
        AlertDialog(
            onDismissRequest = { showExportPlaylistDialog = false },
            title = { Text("Select Playlist to Export") },
            text = {
                if (playlists.isEmpty()) {
                    Text("No playlists available")
                } else {
                    LazyColumn(modifier = Modifier.heightIn(max = 300.dp)) {
                        items(playlists) { playlist ->
                            TextButton(
                                onClick = {
                                    playlistToExport = playlist.id
                                    exportLauncher.launch("${playlist.name}.m3u")
                                    showExportPlaylistDialog = false
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(playlist.name, modifier = Modifier.fillMaxWidth(), textAlign = androidx.compose.ui.text.style.TextAlign.Start)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showExportPlaylistDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    Box(modifier = modifier.fillMaxSize().background(Color.Transparent)) {
        Box(
            modifier = Modifier
                .fillMaxSize()

        ) {
            LazyColumn(
                contentPadding = PaddingValues(top = 24.dp, bottom = bottomPadding, start = 24.dp, end = 24.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
                modifier = Modifier.physicsBounceOverscroll().fillMaxSize()
            ) {
                item {
                    SettingsHeader(onNavigateBack = onNavigateBack)
                }
                
                item {
                    SettingsGroup(title = "PLAYBACK") {
                        SettingsItem(
                            icon = Icons.Outlined.Tune,
                            text = "Equalizer",
                            enabled = !usbDacConnected,
                            onClick = onNavigateToEqualizer
                        )
                        SettingsItem(
                            icon = Icons.Outlined.Headphones,
                            text = "USB DAC",
                            trailingText = usbDacStatus.takeIf { usbDacEnabled },
                            trailingContent = {
                                Switch(
                                    checked = usbDacEnabled,
                                    onCheckedChange = {
                                        AppHaptics.toggle(it)
                                        onUsbDacEnabledChange(it)
                                    }
                                )
                            },
                            showArrow = false
                        )
                        SettingsItem(
                            icon = HugeIcons.Autoplay,
                            text = "Auto-play",
                            trailingContent = {
                                Switch(
                                    checked = autoplayEnabled,
                                    onCheckedChange = { 
                                        AppHaptics.toggle(it)
                                        onAutoplayEnabledChange(it) 
                                    }
                                )
                            },
                            showArrow = false
                        )
                        SettingsItem(
                            icon = Icons.Outlined.SkipNext,
                            text = "Skip Silence",
                            trailingContent = {
                                Switch(
                                    checked = skipSilenceEnabled,
                                    onCheckedChange = { 
                                        AppHaptics.toggle(it)
                                        onSkipSilenceEnabledChange(it) 
                                    }
                                )
                            },
                            showArrow = false
                        )
                        SettingsItem(
                            icon = Icons.Outlined.Bluetooth,
                            text = "Resume on Bluetooth connect",
                            trailingContent = {
                                Switch(
                                    checked = resumeOnBluetoothEnabled,
                                    onCheckedChange = { 
                                        AppHaptics.toggle(it)
                                        onResumeOnBluetoothEnabledChange(it) 
                                    }
                                )
                            },
                            showArrow = false
                        )
                        SettingsItem(
                            icon = Icons.Outlined.VolumeDown,
                            text = "Audio ducking on notifications",
                            trailingContent = {
                                Switch(
                                    checked = audioDuckingEnabled,
                                    onCheckedChange = { 
                                        AppHaptics.toggle(it)
                                        onAudioDuckingEnabledChange(it) 
                                    }
                                )
                            },
                            showArrow = false
                        )
                        SettingsItem(
                            icon = Icons.Outlined.NightlightRound,
                            text = "Ambient Lyrics Mode",
                            trailingContent = {
                                Switch(
                                    checked = ambientLyricsEnabled,
                                    onCheckedChange = {
                                        AppHaptics.toggle(it)
                                        onAmbientLyricsEnabledChange(it)
                                    }
                                )
                            },
                            showArrow = false
                        )
                    }
                }
                
                item {
                    SettingsGroup(title = "APPEARANCE") {
                        SettingsItem(
                            icon = com.aeswox.arcmusic.ui.components.HugeIcons.Moon, 

                            text = "Dark mode", 
                            trailingContent = {
                                Switch(
                                    checked = themeMode == ThemeMode.Dark, 
                                    onCheckedChange = { isDark -> 
                                        AppHaptics.toggle(isDark)
                                        onThemeModeChange(if (isDark) ThemeMode.Dark else ThemeMode.Light)
                                    }
                                )
                            },
                            showArrow = false
                        )
                        SettingsItem(
                            icon = Icons.Outlined.LightMode,  
                            text = "Dynamic colors", 
                            trailingContent = {
                                Switch(
                                    checked = dynamicColorsEnabled, 
                                    onCheckedChange = { 
                                        AppHaptics.toggle(it)
                                        onDynamicColorsEnabledChange(it) 
                                    }
                                )
                            },
                            showArrow = false
                        )
                        SettingsItem(
                            icon = Icons.Outlined.PlayCircleOutline,
                            text = "Show hero card when playing",
                            trailingContent = {
                                Switch(
                                    checked = heroCardPlayingStateEnabled,
                                    onCheckedChange = { 
                                        AppHaptics.toggle(it)
                                        onHeroCardPlayingStateEnabledChange(it) 
                                    }
                                )
                            },
                            showArrow = false
                        )
                        SettingsItem(
                            icon = Icons.Outlined.CollectionsBookmark,
                            text = "Include Artists & Albums in Hero Card",
                            trailingContent = {
                                Switch(
                                    checked = heroCardIncludeArtistsAndAlbums,
                                    onCheckedChange = { 
                                        AppHaptics.toggle(it)
                                        onHeroCardIncludeArtistsAndAlbumsChange(it) 
                                    }
                                )
                            },
                            showArrow = false
                        )
                        SettingsItem(
                            icon = Icons.Outlined.PlayCircle,
                            text = "Canvas",
                            trailingText = "Animated artwork",
                            onClick = onNavigateToCanvasSettings,
                            showArrow = true
                        )
                        SettingsItem(icon = Icons.Outlined.Apps, text = "App icon", onClick = onNavigateToAppIcon)
                    }
                }
                
                item {
                    SettingsGroup(title = "INTEGRATIONS") {
                        val isKeySet = !lastFmApiKey.isNullOrBlank()
                        val maskedKey = if (isKeySet) "••••" + lastFmApiKey!!.takeLast(4.coerceAtMost(lastFmApiKey.length)) else "Not set"
                        SettingsItem(
                            icon = Icons.Outlined.Key,
                            text = "Last.fm API Key",
                            trailingText = maskedKey,
                            onClick = {
                                apiKeyInput = lastFmApiKey ?: ""
                                showApiKeyDialog = true
                            },
                            showArrow = false
                        )
                        
                        val isFanartKeySet = !fanartTvApiKey.isNullOrBlank()
                        val maskedFanartKey = if (isFanartKeySet) "••••" + fanartTvApiKey!!.takeLast(4.coerceAtMost(fanartTvApiKey.length)) else "Not set"
                        SettingsItem(
                            icon = Icons.Outlined.Key,
                            text = "Fanart.tv API Key",
                            trailingText = maskedFanartKey,
                            onClick = {
                                fanartTvApiKeyInput = fanartTvApiKey ?: ""
                                showFanartTvApiKeyDialog = true
                            },
                            showArrow = false
                        )

                        val isGeminiKeySet = !geminiApiKey.isNullOrBlank()
                        val maskedGeminiKey = if (isGeminiKeySet) "••••" + geminiApiKey!!.takeLast(4.coerceAtMost(geminiApiKey.length)) else "Not set"
                        SettingsItem(
                            icon = Icons.Outlined.AutoAwesome,
                            text = "Gemini API Key",
                            trailingText = maskedGeminiKey,
                            onClick = {
                                geminiApiKeyInput = geminiApiKey ?: ""
                                showGeminiApiKeyDialog = true
                            },
                            showArrow = false
                        )
                    }
                }
                
                item {
                    SettingsGroup(title = "LIBRARY") {
                        SettingsItem(
                            icon = Icons.Outlined.Folder,
                            text = "Media Management",
                            onClick = onNavigateToMediaManagement,
                            showArrow = true
                        )
                        SettingsItem(
                            icon = HugeIcons.Download,
                            text = "Import M3U Playlist",
                            onClick = { importLauncher.launch(arrayOf("*/*")) },
                            showArrow = false
                        )
                        SettingsItem(
                            icon = Icons.Outlined.Upload,
                            text = "Export M3U Playlist",
                            onClick = { showExportPlaylistDialog = true },
                            showArrow = false
                        )
                        SettingsItem(
                            icon = Icons.Outlined.SettingsBackupRestore,
                            text = "Backup & Restore",
                            onClick = onNavigateToBackupRestore,
                            showArrow = true
                        )
                    }
                }
                

                item {
                    SettingsGroup(title = "ADVANCED") {
                        SettingsItem(
                            icon = Icons.Outlined.BugReport,
                            text = "Advanced Settings",
                            onClick = onNavigateToDeveloperOptions,
                            showArrow = true
                        )
                    }
                }

                item {
                    SettingsGroup(title = "ABOUT") {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(52.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color.Black)
                            ) {
                                Image(
                                    painter = painterResource(id = R.drawable.ic_launcher_foreground),
                                    contentDescription = "Arc Music Logo",
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            Spacer(modifier = Modifier.width(16.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "Arc Music",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "Version ${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Text(
                                    text = "High-Fidelity Audio Player",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
                                )
                            }
                        }
                        SettingsItem(
                            icon = Icons.Outlined.Update,
                            text = "Check for updates",
                            onClick = onCheckForUpdates,
                            showArrow = false
                        )
                        SettingsItem(
                            icon = Icons.Outlined.SystemUpdate,
                            text = "Auto update",
                            trailingContent = {
                                Switch(
                                    checked = autoUpdateEnabled,
                                    onCheckedChange = { 
                                        AppHaptics.toggle(it)
                                        onAutoUpdateEnabledChange(it) 
                                    }
                                )
                            },
                            showArrow = false
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsHeader(modifier: Modifier = Modifier, title: String = "Settings", fontSize: androidx.compose.ui.unit.TextUnit = 34.sp, onNavigateBack: () -> Unit = {}) {
    Row(
        modifier = modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title, 
            style = MaterialTheme.typography.displaySmall.copy(
                fontSize = fontSize,
                fontWeight = FontWeight.Bold
            ), 
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}


@Composable
fun SettingsGroup(modifier: Modifier = Modifier, title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier = modifier.fillMaxWidth()) {
        Text(
            text = title, 
            style = MaterialTheme.typography.labelSmall, 
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp, bottom = 12.dp)
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(AppCornerRadius))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.85f))
                .padding(vertical = 8.dp),
            content = content
        )
    }
}

@Composable
fun SettingsItem(
    modifier: Modifier = Modifier,
    icon: ImageVector,
    text: String,
    trailingText: String? = null,
    showArrow: Boolean = true,
    enabled: Boolean = true,
    onClick: () -> Unit = {},
    trailingContent: (@Composable () -> Unit)? = null
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .fillMaxWidth()
            .jellyClick(enabled = enabled && trailingContent == null) { 
                AppHaptics.click()
                onClick() 
            }
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .alpha(if (enabled) 1f else 0.5f)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0.7f))
        ) {
            Icon(
                imageVector = icon, 
                contentDescription = null, 
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.width(16.dp))
        Text(
            text = text, 
            style = MaterialTheme.typography.bodyLarge, 
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        if (trailingText != null) {
            Text(
                text = trailingText, 
                style = MaterialTheme.typography.bodyMedium, 
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 8.dp)
            )
        }
        if (trailingContent != null) {
            trailingContent()
        } else if (showArrow) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight, 
                contentDescription = null, 
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/**
 * A small animated chip used in the Lyrics Style row of Settings.
 * Highlights with the theme's primary colour when selected.
 */
@Composable
private fun LyricsStyleChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val bgColor by androidx.compose.animation.animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.primary
                      else         MaterialTheme.colorScheme.surfaceContainerHighest.copy(alpha = 0f),
        animationSpec = androidx.compose.animation.core.tween(200),
        label = "chipBg"
    )
    val textColor by androidx.compose.animation.animateColorAsState(
        targetValue = if (selected) MaterialTheme.colorScheme.onPrimary
                      else         MaterialTheme.colorScheme.onSurfaceVariant,
        animationSpec = androidx.compose.animation.core.tween(200),
        label = "chipText"
    )
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bgColor)
            .jellyClick { 
                AppHaptics.click()
                onClick() 
            }
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = textColor,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal
        )
    }
}
