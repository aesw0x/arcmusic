package com.aeswox.arcmusic

import com.aeswox.arcmusic.db.entities.getQualityBadgeResId
import com.aeswox.arcmusic.ui.animations.LibraryHeroKind
import com.aeswox.arcmusic.ui.animations.LibraryHeroSelection
import com.aeswox.arcmusic.ui.animations.physicsBounceOverscroll
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import com.aeswox.arcmusic.ui.components.HugeIcons
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import com.aeswox.arcmusic.ui.animations.jellyClick
import com.aeswox.arcmusic.ui.animations.jelly
import com.aeswox.arcmusic.ui.components.JellyIconButton
import com.aeswox.arcmusic.ui.components.JellyFilledIconButton
import com.aeswox.arcmusic.ui.components.JellyFilledTonalIconButton
import com.aeswox.arcmusic.ui.components.JellyOutlinedIconButton

@Composable
fun ArtistTracksScreen(
    artistId: String,
    onNavigateBack: () -> Unit = {},
    viewModel: MusicViewModel = hiltViewModel()
) {
    val tracksFlow = remember(artistId) { viewModel.getTracksByArtist(artistId) }
    val artistFlow = remember(artistId) { viewModel.getArtistById(artistId) }
    val tracks by tracksFlow.collectAsState(initial = emptyList())
    val artist by artistFlow.collectAsState(initial = null)

    val isMiniPlayerVisible by viewModel.isMiniPlayerVisible.collectAsState()
    val currentlyPlaying by viewModel.currentlyPlaying.collectAsState()
    val hasMiniPlayer = isMiniPlayerVisible && currentlyPlaying != null

    val bottomPadding by androidx.compose.animation.core.animateDpAsState(
        targetValue = if (hasMiniPlayer) 130.dp else 48.dp,
        animationSpec = androidx.compose.animation.core.spring(
            dampingRatio = androidx.compose.animation.core.Spring.DampingRatioNoBouncy,
            stiffness = androidx.compose.animation.core.Spring.StiffnessLow
        ),
        label = "artistTracksBottomPadding"
    )

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 48.dp, start = 24.dp, end = 24.dp, bottom = 16.dp),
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
            Spacer(modifier = Modifier.width(16.dp))
            Text(
                text = "${artist?.name ?: "Artist"} - Tracks",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        LazyColumn(
            modifier = Modifier.physicsBounceOverscroll().fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(tracks.size) { index ->
                val track = tracks[index]
                val mins = java.util.concurrent.TimeUnit.MILLISECONDS.toMinutes(track.durationMs)
                val secs = java.util.concurrent.TimeUnit.MILLISECONDS.toSeconds(track.durationMs) % 60
                val durString = String.format("%d:%02d", mins, secs)
                
                ArtistTrackItem(
                    number = index + 1,
                    title = track.title,
                    duration = durString,
                    qualityBadgeResId = track.getQualityBadgeResId(),
                    onClick = { viewModel.setCurrentlyPlaying(track, tracks) }
                )
            }
            item {
                Spacer(modifier = Modifier.height(bottomPadding))
            }
        }
    }
}

@Composable
fun ArtistAlbumsScreen(
    artistId: String,
    onNavigateBack: () -> Unit = {},
    onNavigateToAlbum: (String) -> Unit = {},
    viewModel: MusicViewModel = hiltViewModel(),
    hiddenHeroItemIds: Set<String> = emptySet(),
    isHeroInteractive: Boolean = true,
    onOpenHeroDetails: ((LibraryHeroSelection) -> Unit)? = null,
) {
    val albumsFlow = remember(artistId) { viewModel.getAlbumsByArtist(artistId) }
    val artistFlow = remember(artistId) { viewModel.getArtistById(artistId) }
    val albums by albumsFlow.collectAsState(initial = emptyList())
    val artist by artistFlow.collectAsState(initial = null)
    val immersiveMode by viewModel.immersiveModeEnabled.collectAsState()
    val useHeroMorph = immersiveMode && onOpenHeroDetails != null

    val isMiniPlayerVisible by viewModel.isMiniPlayerVisible.collectAsState()
    val currentlyPlaying by viewModel.currentlyPlaying.collectAsState()
    val hasMiniPlayer = isMiniPlayerVisible && currentlyPlaying != null

    val bottomPadding by androidx.compose.animation.core.animateDpAsState(
        targetValue = if (hasMiniPlayer) 130.dp else 48.dp,
        animationSpec = androidx.compose.animation.core.spring(
            dampingRatio = androidx.compose.animation.core.Spring.DampingRatioNoBouncy,
            stiffness = androidx.compose.animation.core.Spring.StiffnessLow
        ),
        label = "artistAlbumsBottomPadding"
    )

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 48.dp, start = 24.dp, end = 24.dp, bottom = 16.dp),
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
            Spacer(modifier = Modifier.width(16.dp))
            Text(
                text = "${artist?.name ?: "Artist"} - Albums",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        LazyVerticalGrid(
            columns = GridCells.Adaptive(140.dp),
            contentPadding = PaddingValues(horizontal = 24.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalArrangement = Arrangement.spacedBy(24.dp),
            userScrollEnabled = isHeroInteractive,
            modifier = Modifier.physicsBounceOverscroll().fillMaxSize()
        ) {
            items(albums.size) { index ->
                val album = albums[index]
                val heroId = "artist_albums:$artistId:album:${album.id}"
                if (useHeroMorph) PreloadImmersivePalette(album.artworkUri)
                ArtistAlbumItem(
                    title = album.title,
                    year = "${album.trackCount} tracks",
                    imageUrl = album.artworkUri ?: "",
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
            item {
                Spacer(modifier = Modifier.height(bottomPadding))
            }
        }
    }
}
