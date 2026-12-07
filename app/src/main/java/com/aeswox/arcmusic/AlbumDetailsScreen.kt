package com.aeswox.arcmusic

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import com.aeswox.arcmusic.db.entities.getQualityBadgeResId
import com.aeswox.arcmusic.ui.components.HugeIcons
import com.aeswox.arcmusic.ui.haptics.AppHaptics
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import com.aeswox.arcmusic.ui.animations.HeroMorphArtwork
import com.aeswox.arcmusic.ui.animations.HeroMorphRenderScope
import com.aeswox.arcmusic.ui.animations.LibraryHeroKind
import com.aeswox.arcmusic.ui.animations.LibraryHeroSelection
import com.aeswox.arcmusic.ui.animations.physicsBounceOverscroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import androidx.hilt.navigation.compose.hiltViewModel
import com.aeswox.arcmusic.ui.animations.jellyClick
import com.aeswox.arcmusic.ui.animations.jelly
import com.aeswox.arcmusic.ui.components.*

@Composable
fun AlbumDetailsScreen(
    albumId: String,
    onNavigateBack: () -> Unit = {},
    onNavigateToArtist: (String) -> Unit = {},
    onNavigateToAlbum: (String) -> Unit = {},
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
    val initialAlbum = remember(albumId) {
        viewModel.libraryAlbums.value.firstOrNull { it.id == albumId || it.title == albumId }
    }
    val initialTracks = remember(albumId, initialAlbum) {
        val targetAlbumTitle = initialAlbum?.title ?: albumId
        viewModel.libraryTracks.value.filter { it.album == targetAlbumTitle }
    }
    val albumFlow = remember(albumId) { viewModel.getAlbumById(albumId) }
    val tracksFlow = remember(albumId) { viewModel.getTracksByAlbum(albumId) }
    val album by albumFlow.collectAsState(initial = initialAlbum)
    val tracks by tracksFlow.collectAsState(initial = initialTracks)
    val sortedTracks = remember(tracks) { tracks.sortedBy { it.trackNumber } }
    val artistNameForMore = album?.artist ?: ""
    val initialMoreAlbums = remember(artistNameForMore) {
        if (artistNameForMore.isBlank()) emptyList()
        else viewModel.libraryAlbums.value.filter {
            com.aeswox.arcmusic.utils.ArtistUtils.splitArtists(it.artist).contains(artistNameForMore)
        }
    }
    val moreAlbumsFlow = remember(artistNameForMore) { viewModel.getAlbumsByArtist(artistNameForMore) }
    val moreAlbums by moreAlbumsFlow.collectAsState(initial = initialMoreAlbums)
    val filteredMoreAlbums = remember(moreAlbums, albumId) { moreAlbums.filter { it.id != albumId } }
    
    val currentlyPlaying by viewModel.currentlyPlaying.collectAsState()
    val isPlaying by viewModel.isPlaying.collectAsState()

    val isMiniPlayerVisible by viewModel.isMiniPlayerVisible.collectAsState()
    val hasMiniPlayer = isMiniPlayerVisible && currentlyPlaying != null

    val immersiveMode by viewModel.immersiveModeEnabled.collectAsState()
    val effectiveImmersiveMode = if (heroMorphScope != null) true else immersiveMode
    val resolvedArtworkUri = album?.artworkUri ?: previewArtworkUri
    val resolvedArtworkModel: Any? = resolvedArtworkUri ?: previewFallbackResId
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

    val bottomPadding by androidx.compose.animation.core.animateDpAsState(
        targetValue = if (hasMiniPlayer) 130.dp else 48.dp,
        animationSpec = androidx.compose.animation.core.spring(
            dampingRatio = androidx.compose.animation.core.Spring.DampingRatioNoBouncy,
            stiffness = androidx.compose.animation.core.Spring.StiffnessLow
        ),
        label = "albumDetailsBottomPadding"
    )

    val menuItems = remember(album, sortedTracks) {
        val list = mutableListOf<MorphingMenuItem>()
        val currentAlbum = album
        if (sortedTracks.isNotEmpty() && currentAlbum != null) {
            list.add(
                MorphingMenuItem(
                    text = "Play next",
                    icon = Icons.Default.QueueMusic,
                    onClick = {
                        viewModel.addSelectedItemsToQueue(listOf("album_${currentAlbum.id}"), playNext = true)
                    }
                )
            )
            list.add(
                MorphingMenuItem(
                    text = "Add to queue",
                    icon = Icons.Default.PlaylistAdd,
                    onClick = {
                        viewModel.addSelectedItemsToQueue(listOf("album_${currentAlbum.id}"), playNext = false)
                    }
                )
            )
        }
        val albumArtist = currentAlbum?.artist
        if (!albumArtist.isNullOrBlank()) {
            list.add(
                MorphingMenuItem(
                    text = "Go to artist",
                    icon = Icons.Default.Person,
                    onClick = { onNavigateToArtist(albumArtist) }
                )
            )
        }
        if (currentAlbum != null) {
            list.add(
                MorphingMenuItem(
                    text = "Share album",
                    icon = Icons.Default.IosShare,
                    onClick = { onNavigateToShare("album", currentAlbum.id) }
                )
            )
        }
        list
    }

    if (album == null && heroMorphScope == null) {
        Box(modifier = Modifier.fillMaxSize().systemBarsPadding()) {
            AlbumDetailsSkeleton(onNavigateBack = onNavigateBack)
        }
    } else {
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
                        contentDescription = "Album Cover",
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
                    .fillMaxSize()
                    .physicsBounceOverscroll()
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
                    .then(if (effectiveImmersiveMode) Modifier else Modifier.padding(horizontal = 24.dp)),
                contentPadding = PaddingValues(
                    top = if (effectiveImmersiveMode) 0.dp else 104.dp,
                    bottom = if (effectiveImmersiveMode) bottomPadding + bottomInset else bottomPadding
                )
            ) {
                if (effectiveImmersiveMode) {
                    item {
                        Box(modifier = Modifier.fillMaxWidth().aspectRatio(1f)) {
                            Column(
                                modifier = Modifier
                                    .align(Alignment.BottomCenter)
                                    .offset(y = 28.dp)
                                    .padding(horizontal = 24.dp)
                                    .fillMaxWidth(),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Text(
                                    text = album?.title ?: previewTitle ?: "Unknown Album",
                                    style = MaterialTheme.typography.displayLarge.copy(fontWeight = FontWeight.ExtraBold),
                                    color = Color.White,
                                    fontSize = 40.sp,
                                    lineHeight = 46.sp,
                                    maxLines = 1,
                                    modifier = Modifier.jellyClick(
                                        enabled = headerCollapsed,
                                        onClickLabel = "Go back",
                                        onClick = onNavigateBack
                                    ),
                                    overflow = TextOverflow.Ellipsis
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
                                            viewModel.setCurrentlyPlaying(sortedTracks.firstOrNull(), sortedTracks) 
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
                                            val shuffled = sortedTracks.shuffled()
                                            viewModel.setCurrentlyPlaying(shuffled.firstOrNull(), shuffled)
                                        },
                                        modifier = Modifier.weight(1f).height(56.dp),
                                        colors = ButtonDefaults.buttonColors(containerColor = immersiveAccent, contentColor = Color.White),
                                        shape = RoundedCornerShape(28.dp)
                                    ) {
                                        Icon(imageVector = HugeIcons.Shuffle, contentDescription = null, tint = Color.White)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("Shuffle", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
                                    }
                                }
                            }
                        }
                    }
                    item {
                        Spacer(modifier = Modifier.height(52.dp))
                    }
                }
                item {
                    Box(modifier = if (effectiveImmersiveMode) Modifier.padding(horizontal = 24.dp) else Modifier) {
                        AlbumDetailsInfo(
                            album = album,
                            tracks = sortedTracks,
                            showArtwork = !effectiveImmersiveMode,
                            immersive = effectiveImmersiveMode,
                            onPlay = { 
                                AppHaptics.click()
                                viewModel.setCurrentlyPlaying(sortedTracks.firstOrNull(), sortedTracks) 
                            },
                            onShuffle = { 
                                AppHaptics.click()
                                val shuffled = sortedTracks.shuffled()
                                viewModel.setCurrentlyPlaying(shuffled.firstOrNull(), shuffled) 
                            },
                            onNavigateToArtist = onNavigateToArtist
                        )
                    }
                }
                item {
                    Box(modifier = if (effectiveImmersiveMode) Modifier.padding(horizontal = 24.dp) else Modifier) {
                        AlbumTracksList(
                            tracks = sortedTracks,
                            currentlyPlaying = currentlyPlaying,
                            isPlaying = isPlaying,
                            immersive = effectiveImmersiveMode,
                            onTrackClick = { track -> viewModel.setCurrentlyPlaying(track, sortedTracks) }
                        )
                    }
                }
                if (filteredMoreAlbums.isNotEmpty()) {
                    item {
                        Column(modifier = if (effectiveImmersiveMode) Modifier.padding(horizontal = 24.dp) else Modifier) {
                            Spacer(modifier = Modifier.height(24.dp))
                            MoreByArtistSection(
                                artistName = album?.artist ?: "",
                                albums = filteredMoreAlbums,
                                immersive = effectiveImmersiveMode,
                                onNavigateToArtist = onNavigateToArtist,
                                onNavigateToAlbum = onNavigateToAlbum,
                                sourceKey = albumId,
                                hiddenHeroItemIds = hiddenHeroItemIds,
                                isHeroInteractive = isHeroInteractive,
                                onOpenHeroDetails = onOpenHeroDetails,
                            )
                        }
                    }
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

            AlbumDetailsHeader(
                onNavigateBack = onNavigateBack, 
                menuItems = menuItems,
                immersive = effectiveImmersiveMode,
                accent = immersiveAccent,
                actionsVisible = actionsVisible,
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
                    .padding(top = if (effectiveImmersiveMode) topInset + 16.dp else 48.dp, start = 24.dp, end = 24.dp)
            )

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
        }
    }
}

@Composable
fun AlbumDetailsHeader(
    onNavigateBack: () -> Unit,
    menuItems: List<MorphingMenuItem> = emptyList(),
    immersive: Boolean = false,
    accent: Color = Color.White,
    actionsVisible: Boolean = true,
    modifier: Modifier = Modifier.fillMaxWidth()
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        ImmersiveActionVisibility(visible = actionsVisible, slideLeft = true) {
            JellyIconButton(
                onClick = onNavigateBack,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(if (immersive) accent.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.8f))
            ) {
                Icon(
                    imageVector = HugeIcons.ArrowLeft,
                    contentDescription = "Back",
                    tint = if (immersive) Color.White else MaterialTheme.colorScheme.onSurface
                )
            }
        }
        ImmersiveActionVisibility(visible = actionsVisible) {
            if (menuItems.isNotEmpty()) {
                MorphingMenu(
                    items = menuItems,
                    buttonBackground = if (immersive) accent.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.8f),
                    tint = if (immersive) Color.White else MaterialTheme.colorScheme.onSurface,
                    immersive = immersive,
                    immersiveAccent = accent
                )
            } else {
                JellyIconButton(
                    onClick = { },
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (immersive) accent.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.8f))
                ) {
                    Icon(
                        imageVector = HugeIcons.MoreVert,
                        contentDescription = "More",
                        tint = if (immersive) Color.White else MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
fun AlbumDetailsInfo(
    album: com.aeswox.arcmusic.db.entities.Album?,
    tracks: List<com.aeswox.arcmusic.db.entities.Track>,
    showArtwork: Boolean = true,
    immersive: Boolean = false,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    onNavigateToArtist: (String) -> Unit
) {
    val totalDurationMs = tracks.sumOf { it.durationMs }
    val hours = java.util.concurrent.TimeUnit.MILLISECONDS.toHours(totalDurationMs)
    val minutes = java.util.concurrent.TimeUnit.MILLISECONDS.toMinutes(totalDurationMs) % 60
    val durationText = if (hours > 0) "${hours}h ${minutes}m" else "${minutes}m"

    val genreText = tracks.firstOrNull()?.genre?.takeIf { it.isNotBlank() } ?: "Unknown"
    val yearText = album?.year?.takeIf { it > 0 }?.toString() ?: ""
    val subtitleText = listOf(genreText, yearText).filter { it.isNotBlank() }.joinToString(" • ")

    if (immersive) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .jellyClick { album?.artist?.takeIf { it.isNotBlank() }?.let(onNavigateToArtist) }
                    .padding(vertical = 8.dp)
            ) {
                Text(
                    text = album?.artist ?: "Unknown Artist",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = Color.White.copy(alpha = 0.7f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (subtitleText.isNotBlank()) {
                Text(
                    text = subtitleText,
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color.White.copy(alpha = 0.6f)
                )
            }
            Spacer(modifier = Modifier.height(24.dp))
        }
        return
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(modifier = Modifier.height(24.dp))
        if (showArtwork) {
            AsyncImage(
                model = album?.artworkUri,
                contentDescription = "Album Cover",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(280.dp)
                    .clip(RoundedCornerShape(36.dp))
            )
            Spacer(modifier = Modifier.height(32.dp))
        }
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.Start
        ) {
            Text(
                text = album?.title ?: "Unknown Album",
                style = MaterialTheme.typography.displayLarge.copy(fontWeight = FontWeight.ExtraBold),
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 46.sp,
                lineHeight = 52.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .jellyClick { album?.artist?.takeIf { it.isNotBlank() }?.let(onNavigateToArtist) }
                    .padding(vertical = 8.dp)
            ) {
                Text(
                    text = album?.artist ?: "Unknown Artist",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = subtitleText,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
            )
            Spacer(modifier = Modifier.height(24.dp))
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
            Spacer(modifier = Modifier.height(32.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                JellyButton(
                    onClick = onPlay,
                    modifier = Modifier.weight(1f).height(56.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                    shape = RoundedCornerShape(28.dp)
                ) {
                    Icon(
                        imageVector = HugeIcons.Play,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Play",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                }
                JellyButton(
                    onClick = onShuffle,
                    modifier = Modifier.weight(1f).height(56.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
                    shape = RoundedCornerShape(28.dp)
                ) {
                    Icon(
                        imageVector = HugeIcons.Shuffle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = "Shuffle",
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
            Spacer(modifier = Modifier.height(32.dp))
        }
    }
}

@Composable
fun AlbumTracksList(
    tracks: List<com.aeswox.arcmusic.db.entities.Track>,
    currentlyPlaying: com.aeswox.arcmusic.db.entities.Track?,
    isPlaying: Boolean,
    immersive: Boolean = false,
    onTrackClick: (com.aeswox.arcmusic.db.entities.Track) -> Unit
) {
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
            val isCurrentTrack = currentlyPlaying?.id == track.id
            val mins = java.util.concurrent.TimeUnit.MILLISECONDS.toMinutes(track.durationMs)
            val secs = java.util.concurrent.TimeUnit.MILLISECONDS.toSeconds(track.durationMs) % 60
            val durString = String.format("%d:%02d", mins, secs)
            
            AlbumTrackItem(
                number = (index + 1).toString(),
                title = track.title,
                duration = durString,
                qualityBadgeResId = track.getQualityBadgeResId(),
                isPlaying = isCurrentTrack && isPlaying,
                isExplicit = false,
                immersive = immersive,
                onClick = { onTrackClick(track) }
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

@Composable
fun AlbumTrackItem(
    number: String,
    title: String,
    duration: String,
    qualityBadgeResId: Int? = null,
    isPlaying: Boolean = false,
    isExplicit: Boolean = false,
    immersive: Boolean = false,
    onClick: () -> Unit = {}
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .jellyClick { onClick() }
            .background(if (isPlaying) (if (immersive) Color.White.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceContainer) else Color.Transparent)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.width(32.dp), contentAlignment = Alignment.Center) {
            if (isPlaying) {
                // Playing animation placeholder
                Row(horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.Bottom, modifier = Modifier.height(16.dp)) {
                    Box(modifier = Modifier.width(3.dp).height(8.dp).background(if (immersive) Color.White else MaterialTheme.colorScheme.primary))
                    Box(modifier = Modifier.width(3.dp).height(14.dp).background(if (immersive) Color.White else MaterialTheme.colorScheme.primary))
                    Box(modifier = Modifier.width(3.dp).height(10.dp).background(if (immersive) Color.White else MaterialTheme.colorScheme.primary))
                }
            } else {
                Text(
                    text = number,
                    style = MaterialTheme.typography.bodyMedium,
                    color = immersiveMutedColor(immersive).copy(alpha = if (immersive) 1f else 0.6f)
                )
            }
        }
        Spacer(modifier = Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyLarge.copy(fontWeight = if (isPlaying) FontWeight.Bold else FontWeight.Medium),
                    color = if (isPlaying) (if (immersive) Color.White else MaterialTheme.colorScheme.primary) else immersiveTextColor(immersive),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (false /* isExplicit */) {
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(4.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(horizontal = 4.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "E",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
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
fun MoreByArtistSection(
    artistName: String,
    albums: List<com.aeswox.arcmusic.db.entities.Album>,
    onNavigateToArtist: (String) -> Unit,
    onNavigateToAlbum: (String) -> Unit,
    immersive: Boolean = false,
    sourceKey: String = "",
    hiddenHeroItemIds: Set<String> = emptySet(),
    isHeroInteractive: Boolean = true,
    onOpenHeroDetails: ((LibraryHeroSelection) -> Unit)? = null,
) {
    val useHeroMorph = immersive && onOpenHeroDetails != null
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            Text(
                text = "More by $artistName",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = immersiveTextColor(immersive),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Spacer(modifier = Modifier.width(16.dp))
            Text(
                text = "See all",
                style = MaterialTheme.typography.bodyMedium,
                color = immersiveMutedColor(immersive),
                modifier = Modifier.jellyClick(enabled = isHeroInteractive) {
                    if (artistName.isNotBlank()) onNavigateToArtist(artistName)
                }
            )
        }
        Spacer(modifier = Modifier.height(16.dp))
        LazyRow(
            modifier = Modifier.physicsBounceOverscroll(isHorizontal = true),
            userScrollEnabled = isHeroInteractive,
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            items(albums) { album ->
                val heroId = "album:$sourceKey:more:${album.id}"
                if (useHeroMorph) PreloadImmersivePalette(album.artworkUri)
                AlbumResultItem(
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

@Composable
fun AlbumDetailsSkeleton(onNavigateBack: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp)
            .padding(top = 48.dp, bottom = 120.dp)
    ) {
        AlbumDetailsHeader(onNavigateBack = onNavigateBack)
        Spacer(modifier = Modifier.height(24.dp))
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(280.dp)
                    .clip(RoundedCornerShape(36.dp))
                    .shimmerLoading()
            )
            Spacer(modifier = Modifier.height(32.dp))
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.Start
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.8f)
                        .height(36.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .shimmerLoading()
                )
                Spacer(modifier = Modifier.height(16.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.5f)
                        .height(24.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .shimmerLoading()
                )
                Spacer(modifier = Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.3f)
                        .height(20.dp)
                        .clip(RoundedCornerShape(6.dp))
                        .shimmerLoading()
                )
                Spacer(modifier = Modifier.height(24.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(
                        modifier = Modifier
                            .width(80.dp)
                            .height(32.dp)
                            .clip(RoundedCornerShape(24.dp))
                            .shimmerLoading()
                    )
                    Box(
                        modifier = Modifier
                            .width(80.dp)
                            .height(32.dp)
                            .clip(RoundedCornerShape(24.dp))
                            .shimmerLoading()
                    )
                }
                Spacer(modifier = Modifier.height(32.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .shimmerLoading()
                    )
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .shimmerLoading()
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(32.dp))
        repeat(5) {
            TrackListItemSkeleton(
                modifier = Modifier.padding(horizontal = 0.dp),
                showCover = false, 
                showTrackNumber = true
            )
        }
    }
}
