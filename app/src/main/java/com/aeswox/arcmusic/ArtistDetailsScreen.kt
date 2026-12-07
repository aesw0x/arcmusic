package com.aeswox.arcmusic

import com.aeswox.arcmusic.ui.animations.HeroMorphArtwork
import com.aeswox.arcmusic.ui.animations.HeroMorphRenderScope
import com.aeswox.arcmusic.ui.animations.HeroPainterCache
import com.aeswox.arcmusic.ui.animations.LibraryHeroKind
import com.aeswox.arcmusic.ui.animations.LibraryHeroSelection
import com.aeswox.arcmusic.ui.animations.physicsBounceOverscroll
import com.aeswox.arcmusic.ui.animations.clippedBoundsInRoot
import com.aeswox.arcmusic.ui.animations.unclippedBoundsInRoot
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import com.aeswox.arcmusic.ui.components.FavoriteHeartIcon
import com.aeswox.arcmusic.ui.components.HugeIcons
import com.aeswox.arcmusic.ui.haptics.AppHaptics
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.content.Intent
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import com.aeswox.arcmusic.db.entities.Artist
import com.aeswox.arcmusic.db.entities.Track
import com.aeswox.arcmusic.db.entities.Album
import com.aeswox.arcmusic.ui.animations.jellyClick
import com.aeswox.arcmusic.ui.animations.jelly
import com.aeswox.arcmusic.ui.components.*
import com.aeswox.arcmusic.db.entities.getQualityBadgeResId

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArtistDetailsScreen(
    artistId: String,
    onNavigateBack: () -> Unit = {},
    onNavigateToAlbum: (String) -> Unit = {},
    onNavigateToAllTracks: (String) -> Unit = {},
    onNavigateToAllAlbums: (String) -> Unit = {},
    onNavigateToShare: (String, String) -> Unit = { _, _ -> },
    viewModel: MusicViewModel = hiltViewModel(),
    heroMorphScope: HeroMorphRenderScope? = null,
    previewTitle: String? = null,
    previewArtworkUri: String? = null,
    previewFallbackResId: Int? = null,
    previewPainter: androidx.compose.ui.graphics.painter.Painter? = null,
    hiddenHeroItemIds: Set<String> = emptySet(),
    isHeroInteractive: Boolean = true,
    onOpenHeroDetails: ((LibraryHeroSelection) -> Unit)? = null,
) {
    val initialArtist = remember(artistId) {
        viewModel.libraryArtists.value.firstOrNull { it.id == artistId || it.name == artistId }
    }
    val initialTracks = remember(artistId, initialArtist) {
        val targetArtistName = initialArtist?.name ?: artistId
        viewModel.libraryTracks.value.filter {
            com.aeswox.arcmusic.utils.ArtistUtils.splitArtists(it.artist).contains(targetArtistName) ||
                com.aeswox.arcmusic.utils.ArtistUtils.splitArtists(it.albumArtist).contains(targetArtistName)
        }
    }
    val initialAlbums = remember(artistId, initialArtist) {
        val targetArtistName = initialArtist?.name ?: artistId
        viewModel.libraryAlbums.value.filter {
            com.aeswox.arcmusic.utils.ArtistUtils.splitArtists(it.artist).contains(targetArtistName)
        }
    }
    val artistFlow = remember(artistId) { viewModel.getArtistById(artistId) }
    val tracksFlow = remember(artistId) { viewModel.getTracksByArtist(artistId) }
    val albumsFlow = remember(artistId) { viewModel.getAlbumsByArtist(artistId) }
    val artist by artistFlow.collectAsState(initial = initialArtist)
    val tracks by tracksFlow.collectAsState(initial = initialTracks)
    val albums by albumsFlow.collectAsState(initial = initialAlbums)
    
    val isMiniPlayerVisible by viewModel.isMiniPlayerVisible.collectAsState()
    val currentlyPlaying by viewModel.currentlyPlaying.collectAsState()
    val hasMiniPlayer = isMiniPlayerVisible && currentlyPlaying != null

    val bottomPadding by androidx.compose.animation.core.animateDpAsState(
        targetValue = if (hasMiniPlayer) 130.dp else 48.dp,
        animationSpec = androidx.compose.animation.core.spring(
            dampingRatio = androidx.compose.animation.core.Spring.DampingRatioNoBouncy,
            stiffness = androidx.compose.animation.core.Spring.StiffnessLow
        ),
        label = "artistDetailsBottomPadding"
    )

    val immersiveMode by viewModel.immersiveModeEnabled.collectAsState()
    val effectiveImmersiveMode = if (heroMorphScope != null) true else immersiveMode
    val resolvedArtworkUri = artist?.photoUri ?: previewArtworkUri
    val resolvedArtworkModel: Any = resolvedArtworkUri ?: previewFallbackResId ?: ""
    val isDark = isDarkTheme()
    val rawImmersiveColor by rememberDominantColor(resolvedArtworkUri, Color(0xFF211F26))
    val immersiveColor = remember(rawImmersiveColor, isDark) { immersiveBackground(rawImmersiveColor, isDark) }
    val baseAccent by rememberVibrantColor(resolvedArtworkUri, MaterialTheme.colorScheme.secondary, immersiveColor)
    val immersiveAccent = remember(baseAccent, isDark) { darkenTowardBlack(baseAccent, isDark, threshold = 0.60f, maxMix = 0.40f) }
    LaunchedEffect(effectiveImmersiveMode, immersiveColor, heroMorphScope?.isClosing, isHeroInteractive) {
        if (isHeroInteractive && (heroMorphScope == null || !heroMorphScope.isClosing)) {
            viewModel.setImmersiveScrimColor(if (effectiveImmersiveMode) immersiveColor else null)
        }
    }
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val headerCollapsed = rememberImmersiveHeaderSnap(
        listState = listState,
        headerRowCenter = topInset + 36.dp,
        enabled = effectiveImmersiveMode
    )
    val actionsVisible = rememberImmersiveHeaderActionsVisible(
        listState = listState,
        enabled = effectiveImmersiveMode
    )

    if (artist == null && heroMorphScope == null) {
        Box(modifier = Modifier.fillMaxSize().systemBarsPadding()) {
            ArtistDetailsSkeleton(onNavigateBack = onNavigateBack)
        }
        return
    }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let {
            scope.launch(Dispatchers.IO) {
                try {
                    val inputStream = context.contentResolver.openInputStream(it) ?: return@launch
                    val dir = File(context.filesDir, "artist_images")
                    if (!dir.exists()) dir.mkdirs()
                    val safeArtistId = artistId.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "artist" }
                    val extension = context.contentResolver.getType(it)
                        ?.substringAfterLast("/")
                        ?.substringBefore(";")
                        ?.replace(Regex("[^a-zA-Z0-9]"), "")
                        ?.ifBlank { "jpg" }
                        ?: "jpg"
                    val localFile = File(dir, "${safeArtistId}_custom.$extension")
                    inputStream.use { input ->
                        FileOutputStream(localFile).use { output ->
                            input.copyTo(output)
                        }
                    }
                    viewModel.updateArtistImage(artistId, Uri.fromFile(localFile).toString())
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
    }

    var showInternetSearch by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .then(
                if (effectiveImmersiveMode) Modifier.background(immersiveColor)
                else Modifier.systemBarsPadding()
            )
    ) {
        if (effectiveImmersiveMode) {
            ImmersiveArtworkBackdrop(
                listState = listState,
                immersiveColor = immersiveColor,
                modifier = Modifier.align(Alignment.TopCenter),
                openFactor = heroMorphScope?.openFactor ?: { 1f },
                isClosing = heroMorphScope?.isClosing == true,
                includeTopHeroScrim = heroMorphScope != null,
                heroCropOffsetY = heroMorphScope?.heroCropOffsetY ?: { 0f },
                bottomBlendAlpha = heroMorphScope?.bottomBlendAlpha ?: { 1f }
            ) {
                HeroMorphArtwork(
                    model = resolvedArtworkModel,
                    contentDescription = "Artist Image",
                    isArtist = true,
                    previewArtworkUri = previewArtworkUri,
                    previewPainter = previewPainter,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }
        LazyColumn(
            state = listState,
            userScrollEnabled = heroMorphScope?.isClosing != true && isHeroInteractive,
            modifier = Modifier
                .physicsBounceOverscroll()
                .fillMaxSize()
                .then(
                    if (heroMorphScope != null) {
                        Modifier.graphicsLayer {
                            alpha = heroMorphScope.detailAlpha()
                            translationY = heroMorphScope.detailOffsetY()
                        }
                    } else {
                        Modifier
                    }
                ),
            contentPadding = PaddingValues(bottom = if (effectiveImmersiveMode) bottomPadding + bottomInset else bottomPadding)
        ) {
            item {
                ArtistHeroSection(
                    artist = artist,
                    previewTitle = previewTitle,
                    tracks = tracks,
                    viewModel = viewModel,
                    immersive = effectiveImmersiveMode,
                    immersiveAccent = immersiveAccent,
                    collapsed = headerCollapsed,
                    onBack = onNavigateBack
                )
            }
            if (effectiveImmersiveMode) {
                item {
                    Spacer(modifier = Modifier.height(if (albums.isEmpty()) 52.dp else 36.dp))
                }
            }
            item {
                ArtistAlbumsSection(
                    albums = albums,
                    onNavigateToAlbum = onNavigateToAlbum,
                    onNavigateToAllAlbums = { onNavigateToAllAlbums(artistId) },
                    immersive = effectiveImmersiveMode,
                    artistKey = artistId,
                    hiddenHeroItemIds = hiddenHeroItemIds,
                    isHeroInteractive = isHeroInteractive,
                    onOpenHeroDetails = onOpenHeroDetails,
                )
            }
            item {
                ArtistPopularSection(tracks = tracks, viewModel = viewModel, onNavigateToAllTracks = { onNavigateToAllTracks(artistId) }, immersive = effectiveImmersiveMode)
            }
            item {
                ArtistAboutSection(artist = artist, immersive = effectiveImmersiveMode)
            }
        }

        if (effectiveImmersiveMode) {
            ImmersiveTopScrim(
                listState = listState,
                color = immersiveColor,
                height = topInset + 20.dp,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .then(
                        if (heroMorphScope != null) {
                            Modifier.graphicsLayer {
                                alpha = heroMorphScope.detailAlpha()
                                translationY = heroMorphScope.detailOffsetY()
                            }
                        } else {
                            Modifier
                        }
                    )
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (heroMorphScope != null) {
                        Modifier.graphicsLayer {
                            alpha = heroMorphScope.detailAlpha()
                            translationY = heroMorphScope.detailOffsetY()
                        }
                    } else {
                        Modifier
                    }
                )
                .padding(top = if (effectiveImmersiveMode) topInset + 16.dp else 48.dp, start = 24.dp, end = 24.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            ImmersiveActionVisibility(visible = actionsVisible, slideLeft = true) {
                JellyIconButton(
                    onClick = onNavigateBack,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (effectiveImmersiveMode) immersiveAccent.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.8f))
                ) {
                    Icon(
                        imageVector = HugeIcons.ArrowLeft,
                        contentDescription = "Back",
                        tint = if (effectiveImmersiveMode) Color.White else MaterialTheme.colorScheme.onSurface
                    )
                }
            }
            ImmersiveActionVisibility(visible = actionsVisible) {
                MorphingMenu(
                    items = listOf(
                        MorphingMenuItem(
                            text = "Refresh",
                            icon = Icons.Outlined.Refresh,
                            onClick = {
                                artist?.let { currentArtist ->
                                    viewModel.refetchArtistDetails(artistId, currentArtist.name)
                                }
                            }
                        ),
                        MorphingMenuItem(
                            text = "Share",
                            icon = HugeIcons.Share,
                            onClick = {
                                onNavigateToShare("artist", artistId)
                            }
                        ),
                        MorphingMenuItem(
                            text = "Change image (gallery)",
                            icon = Icons.Outlined.Image,
                            onClick = {
                                galleryLauncher.launch(arrayOf("image/*"))
                            }
                        ),
                        MorphingMenuItem(
                            text = "Change image (online)",
                            icon = Icons.Outlined.Public,
                            onClick = {
                                showInternetSearch = true
                            }
                        ),
                        MorphingMenuItem(
                            text = "Delete",
                            icon = HugeIcons.Delete,
                            isDestructive = true,
                            onClick = { }
                        )
                    ),
                    buttonBackground = if (effectiveImmersiveMode) immersiveAccent.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.8f),
                    tint = if (effectiveImmersiveMode) Color.White else MaterialTheme.colorScheme.onSurface,
                    immersive = effectiveImmersiveMode,
                    immersiveAccent = immersiveAccent
                )
            }
        }

        if (heroMorphScope?.isClosing == true) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .align(Alignment.TopCenter)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = heroMorphScope.onReopenFromClosing
                    )
            )
        }
        

        
        if (showInternetSearch) {
            ArtistImageSearchBottomSheet(
                artistName = artist?.name ?: "",
                viewModel = viewModel,
                onDismiss = { showInternetSearch = false },
                onImageSelected = { imageUrl ->
                    viewModel.updateArtistImage(artistId, imageUrl)
                    showInternetSearch = false
                }
            )
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun ArtistHeroSection(
    artist: Artist?,
    tracks: List<Track>,
    viewModel: MusicViewModel,
    immersive: Boolean = false,
    immersiveAccent: Color = Color.Transparent,
    collapsed: Boolean = false,
    onBack: () -> Unit = {},
    previewTitle: String? = null,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (immersive) Modifier
                else Modifier.padding(horizontal = 24.dp).padding(top = 80.dp, bottom = 32.dp)
            )
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (immersive) Modifier.aspectRatio(1f)
                        else Modifier.aspectRatio(4f/3f).clip(RoundedCornerShape(48.dp))
                    )
            ) {
                if (immersive) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .offset(y = 28.dp)
                            .padding(horizontal = 24.dp)
                            .fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = artist?.name ?: previewTitle ?: "Unknown Artist",
                            style = MaterialTheme.typography.displayLarge.copy(fontWeight = FontWeight.ExtraBold),
                            color = Color.White,
                            fontSize = 40.sp,
                            lineHeight = 46.sp,
                            maxLines = 1,
                            modifier = Modifier
                                .jellyClick(
                                    enabled = collapsed,
                                    onClickLabel = "Go back",
                                    onClick = onBack
                                )
                                .basicMarquee()
                        )
                        Spacer(modifier = Modifier.height(16.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            JellyButton(
                                onClick = { 
                                    AppHaptics.click()
                                    if (tracks.isNotEmpty()) viewModel.setCurrentlyPlaying(tracks.first(), tracks) 
                                },
                                modifier = Modifier.weight(1f).height(56.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = Color.Black, contentColor = Color.White),
                                shape = RoundedCornerShape(28.dp)
                            ) {
                                Icon(imageVector = HugeIcons.Play, contentDescription = null, tint = Color.White)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Play", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                            }

                            JellyButton(
                                onClick = { 
                                    AppHaptics.click()
                                    if (tracks.isNotEmpty()) viewModel.setCurrentlyPlaying(tracks.random(), tracks.shuffled()) 
                                },
                                modifier = Modifier.weight(1f).height(56.dp),
                                colors = ButtonDefaults.buttonColors(containerColor = immersiveAccent, contentColor = Color.White),
                                shape = RoundedCornerShape(28.dp)
                            ) {
                                Icon(imageVector = HugeIcons.Shuffle, contentDescription = null, tint = Color.White)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Shuffle", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                            }

                            if (artist != null) {
                                JellyIconButton(
                                    onClick = { 
                                        AppHaptics.favorite(!artist.isFavorite)
                                        viewModel.toggleArtistFavorite(listOf(artist.id), !artist.isFavorite) 
                                    },
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(CircleShape)
                                        .background(immersiveAccent)
                                ) {
                                    FavoriteHeartIcon(
                                        isFavorite = artist.isFavorite,
                                        activeColor = Color(0xFFE53935),
                                        inactiveColor = Color.White,
                                        iconSize = 24.dp
                                    )
                                }
                            }
                        }
                    }
                } else {
                    com.aeswox.arcmusic.ui.components.ArtistImage(
                        model = artist?.photoUri ?: "",
                        contentDescription = "Artist Image",
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(Color.Transparent, MaterialTheme.colorScheme.background),
                                    startY = 300f
                                )
                            )
                    )
                }

                if (artist != null && !immersive) {
                    JellyIconButton(
                        onClick = { 
                            AppHaptics.favorite(!artist.isFavorite)
                            viewModel.toggleArtistFavorite(listOf(artist.id), !artist.isFavorite) 
                        },
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(bottom = 24.dp, end = 24.dp)
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.5f))
                    ) {
                        FavoriteHeartIcon(
                            isFavorite = artist.isFavorite,
                            activeColor = Color(0xFFE53935),
                            inactiveColor = MaterialTheme.colorScheme.onSurface,
                            iconSize = 24.dp
                        )
                    }
                }
            }

            if (!immersive) {
                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = artist?.name ?: "Unknown Artist",
                        style = MaterialTheme.typography.displayLarge.copy(fontWeight = FontWeight.ExtraBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 46.sp,
                        lineHeight = 52.sp,
                        maxLines = 1,
                        modifier = Modifier.basicMarquee()
                    )
                }

                Spacer(modifier = Modifier.height(24.dp))

                val totalDurationMs = tracks.sumOf { it.durationMs }
                val hours = java.util.concurrent.TimeUnit.MILLISECONDS.toHours(totalDurationMs)
                val minutes = java.util.concurrent.TimeUnit.MILLISECONDS.toMinutes(totalDurationMs) % 60
                val durationText = if (hours > 0) "${hours}h ${minutes}m" else "${minutes}m"

                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(24.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.MusicNote,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = "${tracks.size} songs",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(24.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Schedule,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = durationText,
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(modifier = Modifier.height(24.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    JellyButton(
                        onClick = { 
                            AppHaptics.click()
                            if (tracks.isNotEmpty()) viewModel.setCurrentlyPlaying(tracks.first(), tracks) 
                        },
                        modifier = Modifier.weight(1f).height(56.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary, contentColor = MaterialTheme.colorScheme.onPrimary),
                        shape = RoundedCornerShape(28.dp)
                    ) {
                        Icon(imageVector = HugeIcons.Play, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Play", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    }

                    JellyButton(
                        onClick = { 
                            AppHaptics.click()
                            if (tracks.isNotEmpty()) viewModel.setCurrentlyPlaying(tracks.random(), tracks.shuffled()) 
                        },
                        modifier = Modifier.weight(1f).height(56.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.8f), contentColor = MaterialTheme.colorScheme.onSurface),
                        shape = RoundedCornerShape(28.dp)
                    ) {
                        Icon(imageVector = HugeIcons.Shuffle, contentDescription = null)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Shuffle", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
fun ArtistPopularSection(tracks: List<Track>, viewModel: MusicViewModel, onNavigateToAllTracks: () -> Unit = {}, immersive: Boolean = false) {
    var expanded by remember { mutableStateOf(false) }
    var displayLimit by remember { androidx.compose.runtime.mutableIntStateOf(5) }

    androidx.compose.runtime.LaunchedEffect(expanded, tracks) {
        if (expanded) {
            var current = displayLimit
            while (current < tracks.size) {
                current = (current + 20).coerceAtMost(tracks.size)
                displayLimit = current
                kotlinx.coroutines.delay(16)
            }
        } else {
            displayLimit = 5
        }
    }

    val displayTracks = if (tracks.size <= 6) tracks else tracks.take(displayLimit)

    Column(modifier = Modifier.padding(horizontal = 24.dp)) {
        if (tracks.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(32.dp))
                    .background(immersiveCardColor(immersive))
                    .animateContentSize(androidx.compose.animation.core.spring(dampingRatio = androidx.compose.animation.core.Spring.DampingRatioMediumBouncy, stiffness = androidx.compose.animation.core.Spring.StiffnessLow))
                    .padding(vertical = 12.dp)
            ) {
                Text(
                    text = "TRACKS",
                    style = MaterialTheme.typography.labelLarge.copy(letterSpacing = 2.sp),
                    color = immersiveMutedColor(immersive),
                    modifier = Modifier.padding(start = 72.dp, end = 24.dp, bottom = 16.dp)
                )

                displayTracks.forEachIndexed { index, track ->
                    val mins = java.util.concurrent.TimeUnit.MILLISECONDS.toMinutes(track.durationMs)
                    val secs = java.util.concurrent.TimeUnit.MILLISECONDS.toSeconds(track.durationMs) % 60
                    val durString = String.format("%d:%02d", mins, secs)
                    
                    ArtistTrackItem(
                        number = index + 1, 
                        title = track.title, 
                        duration = durString,
                        qualityBadgeResId = track.getQualityBadgeResId(),
                        immersive = immersive,
                        onClick = { viewModel.setCurrentlyPlaying(track, tracks) }
                    )
                }

                if (!expanded && tracks.size > 6) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .jellyClick { expanded = true }
                            .padding(horizontal = 24.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Show more",
                            style = MaterialTheme.typography.bodyMedium,
                            color = immersiveMutedColor(immersive)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.Default.ExpandMore,
                            contentDescription = null,
                            tint = immersiveMutedColor(immersive),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ArtistTrackItem(number: Int, title: String, duration: String, qualityBadgeResId: Int?, immersive: Boolean = false, onClick: () -> Unit = {}) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .jellyClick { onClick() }
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.width(32.dp), contentAlignment = Alignment.Center) {
            Text(
                text = number.toString(),
                style = MaterialTheme.typography.bodyMedium,
                color = immersiveMutedColor(immersive).copy(alpha = if (immersive) 1f else 0.6f)
            )
        }
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.Medium),
                color = immersiveTextColor(immersive),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(16.dp))
        if (qualityBadgeResId != null) {
            androidx.compose.foundation.Image(
                painter = androidx.compose.ui.res.painterResource(id = qualityBadgeResId),
                contentDescription = "Quality",
                modifier = Modifier.height(16.dp),
                contentScale = ContentScale.Fit,
                colorFilter = androidx.compose.ui.graphics.ColorFilter.tint(immersiveMutedColor(immersive))
            )
            Spacer(modifier = Modifier.width(12.dp))
        }
        Text(
            text = duration,
            style = MaterialTheme.typography.bodyMedium,
            color = immersiveMutedColor(immersive).copy(alpha = if (immersive) 1f else 0.6f)
        )
    }
}

@Composable
fun ArtistAlbumsSection(
    albums: List<Album>,
    onNavigateToAlbum: (String) -> Unit,
    onNavigateToAllAlbums: () -> Unit = {},
    immersive: Boolean = false,
    artistKey: String = "",
    hiddenHeroItemIds: Set<String> = emptySet(),
    isHeroInteractive: Boolean = true,
    onOpenHeroDetails: ((LibraryHeroSelection) -> Unit)? = null,
) {
    if (albums.isEmpty()) return
    val useHeroMorph = immersive && onOpenHeroDetails != null
    Column(modifier = Modifier.padding(horizontal = 24.dp, vertical = 16.dp)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(32.dp))
                .background(immersiveCardColor(immersive))
                .padding(vertical = 24.dp)
        ) {
            Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Albums",
                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                color = immersiveTextColor(immersive)
            )
        }
        
        Spacer(modifier = Modifier.height(16.dp))
        
        LazyRow(
            modifier = Modifier.physicsBounceOverscroll(isHorizontal = true),
            userScrollEnabled = isHeroInteractive,
            contentPadding = PaddingValues(horizontal = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            items(albums.size) { index ->
                val album = albums[index]
                val heroId = "artist:$artistKey:album:${album.id}"
                if (useHeroMorph) PreloadImmersivePalette(album.artworkUri)
                ArtistAlbumItem(
                    title = album.title,
                    year = "${album.trackCount} tracks",
                    imageUrl = album.artworkUri ?: "",
                    immersive = immersive,
                    onClick = { onNavigateToAlbum(album.id) },
                    isHeroHidden = heroId in hiddenHeroItemIds,
                    interactionEnabled = isHeroInteractive,
                    onHeroClick = if (useHeroMorph) {
                        { bounds, visibleBounds, cornerPx ->
                            onOpenHeroDetails?.invoke(
                                LibraryHeroSelection(
                                    itemId = heroId,
                                    kind = LibraryHeroKind.Album,
                                    targetId = album.id,
                                    previewTitle = album.title,
                                    previewArtworkUri = album.artworkUri,
                                    sourceBounds = bounds,
                                    sourceCornerRadiusPx = cornerPx,
                                    sourceVisibleBounds = visibleBounds,
                                )
                            )
                        }
                    } else null,
                )
            }
        }
    }
}
}

@Composable
fun ArtistAlbumItem(
    title: String,
    year: String,
    imageUrl: String,
    immersive: Boolean = false,
    onClick: () -> Unit = {},
    isHeroHidden: Boolean = false,
    interactionEnabled: Boolean = true,
    onHeroClick: ((Rect, Rect, Float) -> Unit)? = null,
) {
    var artworkCoordinates by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val cornerRadiusPx = with(LocalDensity.current) { 20.dp.toPx() }
    Column(
        modifier = Modifier
            .width(140.dp)
            .jellyClick(enabled = interactionEnabled, showRipple = false) {
                if (onHeroClick != null) {
                    val bounds = artworkCoordinates?.takeIf { it.isAttached }?.unclippedBoundsInRoot() ?: Rect.Zero
                    val visibleBounds = artworkCoordinates?.takeIf { it.isAttached }?.clippedBoundsInRoot() ?: bounds
                    onHeroClick(bounds, visibleBounds, cornerRadiusPx)
                } else {
                    onClick()
                }
            }
    ) {
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(32.dp))
                .background(if (immersive) Color.White.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.55f))
                .padding(8.dp)
        ) {
            AsyncImage(
                model = imageUrl,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                onSuccess = { HeroPainterCache.put(imageUrl, it.painter) },
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .onGloballyPositioned { artworkCoordinates = it }
                    .graphicsLayer { alpha = if (isHeroHidden) 0f else 1f }
                    .clip(RoundedCornerShape(20.dp))
            )
        }
        Spacer(modifier = Modifier.height(12.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
            color = immersiveTextColor(immersive),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
        Text(
            text = year,
            style = MaterialTheme.typography.labelSmall,
            color = immersiveMutedColor(immersive),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
    }
}

@Composable
fun ArtistAboutSection(artist: Artist?, immersive: Boolean = false) {
    var expanded by remember { mutableStateOf(false) }
    var hasOverflow by remember { mutableStateOf(false) }
    val bio = artist?.bioText ?: "No artist info available yet."
    
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp)
            .padding(top = 48.dp, bottom = 32.dp)
    ) {
        Text(
            text = "About",
            style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
            color = immersiveTextColor(immersive)
        )
        Spacer(modifier = Modifier.height(16.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(32.dp))
                .background(immersiveCardColor(immersive))
                .animateContentSize(androidx.compose.animation.core.spring(dampingRatio = androidx.compose.animation.core.Spring.DampingRatioMediumBouncy, stiffness = androidx.compose.animation.core.Spring.StiffnessLow))
                .padding(vertical = 12.dp)
        ) {
            Text(
                text = bio,
                style = MaterialTheme.typography.bodyMedium,
                color = immersiveMutedColor(immersive),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp),
                lineHeight = 24.sp,
                maxLines = if (expanded) Int.MAX_VALUE else 5,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = { textLayoutResult ->
                    if (!expanded && textLayoutResult.hasVisualOverflow) {
                        hasOverflow = true
                    }
                }
            )
            
            if (hasOverflow && !expanded) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .jellyClick { expanded = true }
                        .padding(horizontal = 24.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Show more",
                        style = MaterialTheme.typography.bodyMedium,
                        color = immersiveMutedColor(immersive)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Icon(
                        imageVector = Icons.Default.ExpandMore,
                        contentDescription = null,
                        tint = immersiveMutedColor(immersive),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArtistImageSearchBottomSheet(
    artistName: String,
    viewModel: MusicViewModel,
    onDismiss: () -> Unit,
    onImageSelected: (String) -> Unit
) {
    var images by remember { mutableStateOf<List<String>?>(null) }

    LaunchedEffect(artistName) {
        viewModel.searchArtistImagesOnInternet(artistName).collect { result ->
            images = result
        }
    }

    ArcModalBottomSheet(
        currentSheet = "IMAGE_SEARCH",
        onDismissRequest = onDismiss
    ) { _ ->
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .padding(bottom = 24.dp)
        ) {
            Text(
                text = "Select an Image",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.padding(bottom = 16.dp)
            )

            val currentImages = images
            if (currentImages == null) {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.physicsBounceOverscroll().heightIn(max = 400.dp)
                ) {
                    items(9) {
                        SkeletonImageGridItem()
                    }
                }
            } else if (currentImages.isEmpty()) {
                Box(modifier = Modifier.fillMaxWidth().height(200.dp), contentAlignment = Alignment.Center) {
                    Text("No images found on Deezer.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.physicsBounceOverscroll().heightIn(max = 400.dp)
                ) {
                    items(currentImages) { imageUrl ->
                        AsyncImage(
                            model = imageUrl,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .aspectRatio(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .jellyClick { onImageSelected(imageUrl) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ArtistDetailsSkeleton(onNavigateBack: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .padding(bottom = 120.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize()
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
                    .padding(top = 80.dp, bottom = 32.dp)
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(4f/3f)
                            .clip(RoundedCornerShape(48.dp))
                            .shimmerLoading()
                    )
                    Spacer(modifier = Modifier.height(16.dp))
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.6f)
                            .height(54.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .shimmerLoading()
                    )
                }
            }
            
            Column(modifier = Modifier.padding(top = 16.dp)) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.3f)
                        .padding(horizontal = 24.dp)
                        .height(24.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .shimmerLoading()
                )
                Spacer(modifier = Modifier.height(16.dp))
                repeat(3) {
                    TrackListItemSkeleton(showCover = false, showTrackNumber = true)
                }
            }
        }
        
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 48.dp, start = 24.dp, end = 24.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            JellyIconButton(
                onClick = onNavigateBack,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.8f))
            ) {
                Icon(
                    imageVector = HugeIcons.ArrowLeft,
                    contentDescription = "Back",
                    tint = MaterialTheme.colorScheme.onSurface
                )
            }
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.8f))
            )
        }
    }
}
