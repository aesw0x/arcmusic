package com.aeswox.arcmusic.prism

import android.app.Activity
import android.content.ClipData
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.FileProvider
import androidx.core.graphics.drawable.toBitmap
import coil.ImageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

enum class PrismSlideType {
    INTRO,
    TOP_TRACK,
    TOP_TRACKS,
    TOP_ARTISTS,
    UNSKIPPABLES,
    AUDIOPHILE_DNA,
    RHYTHM,
    MOMENTS,
    ALBUMS_GENRES,
    SUMMARY
}

object PrismShareRenderer {

    private const val WIDTH = 1080
    private const val HEIGHT = 1920

    private val OPAL_STOPS = intArrayOf(
        Color.parseColor("#F4F7FB"),
        Color.parseColor("#DBE7F6"),
        Color.parseColor("#F2D7E8"),
        Color.parseColor("#BFE6DD"),
        Color.parseColor("#8FB7D9")
    )
    private val OPAL_POSITIONS = floatArrayOf(0f, 0.25f, 0.50f, 0.75f, 1f)

    private val INK = Color.parseColor("#141926")
    private val INK_SECONDARY = Color.parseColor("#3E4A61")
    private val INK_MUTED = Color.parseColor("#66738A")
    private val CERULEAN_ACCENT = Color.parseColor("#5488B8")
    private val MINT_ACCENT = Color.parseColor("#3E9A88")
    private val ROSE_ACCENT = Color.parseColor("#C2679D")

    suspend fun renderSlideToPng(
        context: Context,
        report: ArcPrismReport,
        slideType: PrismSlideType
    ): File = withContext(Dispatchers.IO) {
        val shareDir = File(context.cacheDir, "prism_shares").apply { mkdirs() }
        // Keep cache tidy
        shareDir.listFiles()?.forEach { f ->
            if (System.currentTimeMillis() - f.lastModified() > 24L * 3600L * 1000L) {
                f.delete()
            }
        }
        val outFile = File(shareDir, "arc_prism_${report.year}_${slideType.name.lowercase()}.png")

        val heroUri = when (slideType) {
            PrismSlideType.TOP_ARTISTS -> report.topArtists.firstOrNull()?.photoUri
                ?: report.topTracks.firstOrNull()?.track?.artworkUri
            PrismSlideType.ALBUMS_GENRES -> report.topAlbums.firstOrNull()?.artworkUri
                ?: report.topTracks.firstOrNull()?.track?.artworkUri
            PrismSlideType.UNSKIPPABLES -> report.unskippableTracks.firstOrNull()?.track?.artworkUri
                ?: report.topTracks.firstOrNull()?.track?.artworkUri
            else -> report.topTracks.firstOrNull()?.track?.artworkUri
                ?: report.topAlbums.firstOrNull()?.artworkUri
                ?: report.topArtists.firstOrNull()?.photoUri
        }
        val heroBitmap = loadArtworkBitmap(context, heroUri)

        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            drawOpalBackdrop(canvas)
            drawHeaderBadge(canvas, report)

            when (slideType) {
                PrismSlideType.INTRO -> drawIntroSlide(canvas, report)
                PrismSlideType.TOP_TRACK -> drawTopTrackSlide(canvas, report, heroBitmap)
                PrismSlideType.TOP_TRACKS -> drawTopTracksSlide(canvas, report)
                PrismSlideType.TOP_ARTISTS -> drawTopArtistsSlide(canvas, report, heroBitmap)
                PrismSlideType.UNSKIPPABLES -> drawUnskippablesSlide(canvas, report)
                PrismSlideType.AUDIOPHILE_DNA -> drawAudiophileSlide(canvas, report)
                PrismSlideType.RHYTHM -> drawRhythmSlide(canvas, report)
                PrismSlideType.MOMENTS -> drawIntroSlide(canvas, report)
                PrismSlideType.ALBUMS_GENRES -> drawAlbumsGenresSlide(canvas, report, heroBitmap)
                PrismSlideType.SUMMARY -> drawSummarySlide(canvas, report, heroBitmap)
            }

            drawFooter(canvas, report)

            FileOutputStream(outFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 95, fos)
            }
        } finally {
            heroBitmap?.recycle()
            bitmap.recycle()
        }
        outFile
    }

    suspend fun saveBitmapToCachePng(
        context: Context,
        bitmap: Bitmap,
        year: Int,
        slideType: PrismSlideType
    ): File = withContext(Dispatchers.IO) {
        val shareDir = File(context.cacheDir, "prism_shares").apply { mkdirs() }
        val outFile = File(shareDir, "arc_prism_${year}_${slideType.name.lowercase()}.png")
        FileOutputStream(outFile).use { fos ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 95, fos)
        }
        outFile
    }

    suspend fun saveImageToGallery(context: Context, imageFile: File): Boolean = withContext(Dispatchers.IO) {
        try {
            val resolver = context.contentResolver
            val displayName = imageFile.name
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, displayName)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/ArcMusic")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return@withContext false
            try {
                resolver.openOutputStream(uri)?.use { out ->
                    imageFile.inputStream().use { input ->
                        input.copyTo(out)
                    }
                } ?: run {
                    resolver.delete(uri, null, null)
                    return@withContext false
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    values.clear()
                    values.put(MediaStore.Images.Media.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                }
                true
            } catch (_: Exception) {
                resolver.delete(uri, null, null)
                false
            }
        } catch (_: Exception) {
            false
        }
    }

    fun shareToSystemSheet(context: Context, imageFile: File) {
        val uri: Uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            imageFile
        )
        val sendIntent = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newUri(context.contentResolver, "Arc Prism", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(sendIntent, "Share Arc Prism").apply {
            if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    private suspend fun loadArtworkBitmap(context: Context, model: Any?): Bitmap? {
        if (model == null) return null
        return try {
            val loader = ImageLoader(context)
            val request = ImageRequest.Builder(context)
                .data(model)
                .allowHardware(false)
                .size(560)
                .build()
            val result = loader.execute(request)
            if (result is SuccessResult) {
                result.drawable.toBitmap()
            } else {
                null
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun drawOpalBackdrop(canvas: Canvas) {
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, 0f, HEIGHT.toFloat(),
                OPAL_STOPS, OPAL_POSITIONS, Shader.TileMode.CLAMP
            )
        }
        canvas.drawRect(0f, 0f, WIDTH.toFloat(), HEIGHT.toFloat(), bgPaint)

        val orb1 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                280f, 520f, 620f,
                Color.argb(140, 242, 215, 232), Color.TRANSPARENT, Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(280f, 520f, 620f, orb1)

        val orb2 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                840f, 1180f, 640f,
                Color.argb(135, 191, 230, 221), Color.TRANSPARENT, Shader.TileMode.CLAMP
            )
        }
        canvas.drawCircle(840f, 1180f, 640f, orb2)
    }

    private fun drawGlassCard(canvas: Canvas, rect: RectF, radius: Float = 52f, alpha: Int = 178) {
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(alpha, 255, 255, 255)
            setShadowLayer(36f, 0f, 18f, Color.argb(42, 95, 136, 173))
        }
        canvas.drawRoundRect(rect, radius, radius, fillPaint)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 3f
            color = Color.argb(225, 255, 255, 255)
        }
        canvas.drawRoundRect(rect, radius, radius, borderPaint)
    }

    private fun drawHeaderBadge(canvas: Canvas, report: ArcPrismReport) {
        val pillRect = RectF(76f, 110f, 520f, 184f)
        drawGlassCard(canvas, pillRect, radius = 37f, alpha = 200)
        val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = INK
            textSize = 30f
            letterSpacing = 0.14f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText("ARC PRISM • ${report.year}", 118f, 158f, p)
    }

    private fun drawFooter(canvas: Canvas, report: ArcPrismReport) {
        val pillRect = RectF(320f, HEIGHT - 154f, WIDTH - 320f, HEIGHT - 84f)
        drawGlassCard(canvas, pillRect, radius = 35f, alpha = 195)
        val p = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = INK_SECONDARY
            textSize = 28f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        canvas.drawText("ArcMusic • ${report.year}", WIDTH / 2f, HEIGHT - 109f, p)
    }

    private fun drawText(
        canvas: Canvas,
        text: String,
        x: Float,
        y: Float,
        size: Float,
        color: Int = INK,
        bold: Boolean = false,
        maxWidth: Float = WIDTH - 180f,
        align: Paint.Align = Paint.Align.LEFT
    ) {
        val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            this.color = color
            textAlign = align
            typeface = Typeface.create(Typeface.DEFAULT, if (bold) Typeface.BOLD else Typeface.NORMAL)
        }
        val ellipsized = TextUtils.ellipsize(text, tp, maxWidth, TextUtils.TruncateAt.END).toString()
        canvas.drawText(ellipsized, x, y, tp)
    }

    private fun drawRoundedArtwork(canvas: Canvas, bitmap: Bitmap?, rect: RectF, radius: Float) {
        if (bitmap == null) {
            drawGlassCard(canvas, rect, radius, alpha = 210)
            drawText(canvas, "♪", rect.centerX(), rect.centerY() + 36f, 110f, CERULEAN_ACCENT, bold = true, align = Paint.Align.CENTER)
            return
        }
        val save = canvas.save()
        val clipPath = Path().apply { addRoundRect(rect, radius, radius, Path.Direction.CW) }
        canvas.clipPath(clipPath)
        val scale = maxOf(rect.width() / bitmap.width.toFloat(), rect.height() / bitmap.height.toFloat())
        val dw = bitmap.width * scale
        val dh = bitmap.height * scale
        val left = rect.centerX() - dw / 2f
        val top = rect.centerY() - dh / 2f
        canvas.drawBitmap(bitmap, null, RectF(left, top, left + dw, top + dh), Paint(Paint.FILTER_BITMAP_FLAG))
        canvas.restoreToCount(save)

        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 4f
            color = Color.argb(230, 255, 255, 255)
        }
        canvas.drawRoundRect(rect, radius, radius, stroke)
    }

    private fun formatHoursMins(totalMinutes: Long): String {
        val hrs = totalMinutes / 60L
        val mins = totalMinutes % 60L
        return if (hrs > 0) "${hrs}h ${mins}m" else "${totalMinutes}m"
    }

    private fun drawIntroSlide(canvas: Canvas, report: ArcPrismReport) {
        drawText(canvas, "Your ${report.year}\nin Sound", 76f, 320f, 84f, INK, bold = true)
        drawText(canvas, "Every track, every late night, refracted.", 76f, 410f, 36f, INK_SECONDARY)

        val heroCard = RectF(76f, 500f, WIDTH - 76f, 1080f)
        drawGlassCard(canvas, heroCard, 60f, alpha = 190)
        drawText(canvas, "${report.totalMinutes}", WIDTH / 2f, 770f, 168f, INK, bold = true, maxWidth = 860f, align = Paint.Align.CENTER)
        drawText(canvas, "MINUTES LISTENED (${formatHoursMins(report.totalMinutes)})", WIDTH / 2f, 855f, 34f, CERULEAN_ACCENT, bold = true, maxWidth = 860f, align = Paint.Align.CENTER)
        drawText(canvas, "Across ${report.totalPlays} plays • ${report.uniqueArtists} artists", WIDTH / 2f, 960f, 34f, INK_SECONDARY, maxWidth = 860f, align = Paint.Align.CENTER)

        val leftCard = RectF(76f, 1130f, 520f, 1460f)
        val rightCard = RectF(560f, 1130f, WIDTH - 76f, 1460f)
        drawGlassCard(canvas, leftCard, 48f)
        drawGlassCard(canvas, rightCard, 48f)

        drawText(canvas, "${report.uniqueTracks}", leftCard.centerX(), 1295f, 92f, INK, bold = true, maxWidth = 380f, align = Paint.Align.CENTER)
        drawText(canvas, "UNIQUE TRACKS", leftCard.centerX(), 1365f, 26f, INK_MUTED, bold = true, maxWidth = 380f, align = Paint.Align.CENTER)

        drawText(canvas, "${report.longestStreakDays}d", rightCard.centerX(), 1295f, 92f, MINT_ACCENT, bold = true, maxWidth = 380f, align = Paint.Align.CENTER)
        drawText(canvas, "BEST STREAK", rightCard.centerX(), 1365f, 26f, INK_MUTED, bold = true, maxWidth = 380f, align = Paint.Align.CENTER)
    }

    private fun drawTopTrackSlide(canvas: Canvas, report: ArcPrismReport, heroBitmap: Bitmap?) {
        val top = report.topTracks.firstOrNull()
        drawText(canvas, "Track #1 Anthem", 76f, 310f, 72f, INK, bold = true)
        drawText(canvas, "The song that defined your year", 76f, 376f, 34f, INK_SECONDARY)

        val card = RectF(76f, 440f, WIDTH - 76f, 1520f)
        drawGlassCard(canvas, card, 60f, alpha = 192)
        drawRoundedArtwork(canvas, heroBitmap, RectF(190f, 530f, WIDTH - 190f, 1230f), 54f)

        if (top != null) {
            drawText(canvas, top.track.title, WIDTH / 2f, 1340f, 54f, INK, bold = true, maxWidth = 820f, align = Paint.Align.CENTER)
            drawText(canvas, top.track.artist, WIDTH / 2f, 1404f, 36f, INK_SECONDARY, maxWidth = 820f, align = Paint.Align.CENTER)
            drawText(canvas, "${top.playCount} plays • ${top.totalMinutes} min", WIDTH / 2f, 1474f, 32f, CERULEAN_ACCENT, bold = true, maxWidth = 820f, align = Paint.Align.CENTER)
        }
    }

    private fun drawTopTracksSlide(canvas: Canvas, report: ArcPrismReport) {
        drawText(canvas, "Your Top Songs", 76f, 310f, 74f, INK, bold = true)
        drawText(canvas, "Your most-played tracks in ${report.year}", 76f, 376f, 34f, INK_SECONDARY)

        var y = 445f
        report.topTracks.take(5).forEachIndexed { idx, item ->
            val card = RectF(76f, y, WIDTH - 76f, y + 198f)
            drawGlassCard(canvas, card, 44f, alpha = 186)
            drawText(canvas, "#${idx + 1}", 134f, y + 118f, 52f, CERULEAN_ACCENT, bold = true, maxWidth = 100f)
            drawText(canvas, item.track.title, 240f, y + 92f, 40f, INK, bold = true, maxWidth = 540f)
            drawText(canvas, item.track.artist, 240f, y + 144f, 30f, INK_SECONDARY, maxWidth = 540f)
            drawText(canvas, "${item.playCount}×", WIDTH - 124f, y + 116f, 40f, INK, bold = true, maxWidth = 150f, align = Paint.Align.RIGHT)
            y += 224f
        }
    }

    private fun drawTopArtistsSlide(canvas: Canvas, report: ArcPrismReport, heroBitmap: Bitmap?) {
        val topArtist = report.topArtists.firstOrNull()
        drawText(canvas, "Top Artists", 76f, 310f, 74f, INK, bold = true)
        drawText(canvas, "The voices that stayed on repeat", 76f, 376f, 34f, INK_SECONDARY)

        if (topArtist != null) {
            val hero = RectF(76f, 440f, WIDTH - 76f, 1020f)
            drawGlassCard(canvas, hero, 56f, alpha = 194)
            drawRoundedArtwork(canvas, heroBitmap, RectF(340f, 500f, WIDTH - 340f, 900f), 200f)
            drawText(canvas, "#1 ${topArtist.name}", WIDTH / 2f, 975f, 48f, INK, bold = true, maxWidth = 840f, align = Paint.Align.CENTER)
        }

        var y = 1060f
        report.topArtists.drop(1).take(4).forEachIndexed { idx, a ->
            val row = RectF(76f, y, WIDTH - 76f, y + 132f)
            drawGlassCard(canvas, row, 36f, alpha = 178)
            drawText(canvas, "${idx + 2}", 130f, y + 84f, 40f, CERULEAN_ACCENT, bold = true, maxWidth = 80f)
            drawText(canvas, a.name, 200f, y + 84f, 38f, INK, bold = true, maxWidth = 520f)
            drawText(canvas, "${a.totalMinutes} min", WIDTH - 124f, y + 84f, 32f, INK_SECONDARY, bold = true, maxWidth = 220f, align = Paint.Align.RIGHT)
            y += 154f
        }
    }

    private fun drawUnskippablesSlide(canvas: Canvas, report: ArcPrismReport) {
        drawText(canvas, "Never Skipped", 76f, 310f, 74f, INK, bold = true)
        drawText(canvas, "Songs you stayed through till the final note", 76f, 376f, 34f, INK_SECONDARY)

        var y = 445f
        report.unskippableTracks.take(5).forEachIndexed { idx, item ->
            val pct = (item.completionRate * 100f).toInt().coerceIn(0, 100)
            val card = RectF(76f, y, WIDTH - 76f, y + 198f)
            drawGlassCard(canvas, card, 44f, alpha = 188)
            drawText(canvas, "${idx + 1}", 134f, y + 116f, 46f, MINT_ACCENT, bold = true, maxWidth = 80f)
            drawText(canvas, item.track.title, 220f, y + 92f, 40f, INK, bold = true, maxWidth = 520f)
            drawText(canvas, "${item.track.artist} • ${item.playCount} plays", 220f, y + 144f, 28f, INK_SECONDARY, maxWidth = 520f)
            drawText(canvas, "$pct%", WIDTH - 124f, y + 114f, 42f, MINT_ACCENT, bold = true, maxWidth = 150f, align = Paint.Align.RIGHT)
            y += 224f
        }
    }

    private fun drawAudiophileSlide(canvas: Canvas, report: ArcPrismReport) {
        val dna = report.audiophileDna
        drawText(canvas, "Audiophile DNA", 76f, 310f, 74f, INK, bold = true)
        drawText(canvas, "How pure your listening setup sounded", 76f, 376f, 34f, INK_SECONDARY)

        val mainCard = RectF(76f, 460f, WIDTH - 76f, 1140f)
        drawGlassCard(canvas, mainCard, 56f, alpha = 194)
        drawText(canvas, dna.tierTitle, WIDTH / 2f, 620f, 58f, INK, bold = true, maxWidth = 840f, align = Paint.Align.CENTER)
        drawText(canvas, "${dna.losslessPercent}% Lossless Audio", WIDTH / 2f, 760f, 68f, CERULEAN_ACCENT, bold = true, maxWidth = 840f, align = Paint.Align.CENTER)
        drawText(canvas, "Top Codec: ${dna.topFormat} • Avg ${dna.avgBitrateKbps} kbps", WIDTH / 2f, 880f, 36f, INK_SECONDARY, bold = true, maxWidth = 840f, align = Paint.Align.CENTER)
        drawText(canvas, "Hi-Res: ${dna.hiResPercent}% • Spatial/Atmos: ${dna.atmosPercent}%", WIDTH / 2f, 960f, 34f, MINT_ACCENT, bold = true, maxWidth = 840f, align = Paint.Align.CENTER)
        drawText(canvas, dna.tierBlurb, WIDTH / 2f, 1055f, 30f, INK_MUTED, maxWidth = 820f, align = Paint.Align.CENTER)
    }

    private fun drawRhythmSlide(canvas: Canvas, report: ArcPrismReport) {
        drawText(canvas, "Listening Rhythm", 76f, 310f, 74f, INK, bold = true)
        drawText(canvas, report.personality.title, 76f, 396f, 44f, ROSE_ACCENT, bold = true)

        val card1 = RectF(76f, 470f, WIDTH - 76f, 820f)
        drawGlassCard(canvas, card1, 52f, alpha = 190)
        drawText(canvas, "PEAK HOUR", 136f, 570f, 28f, INK_MUTED, bold = true)
        drawText(canvas, report.personality.peakHourLabel, 136f, 690f, 88f, INK, bold = true)
        drawText(canvas, "Most active time of day", 136f, 765f, 32f, INK_SECONDARY)

        val card2 = RectF(76f, 860f, WIDTH - 76f, 1210f)
        drawGlassCard(canvas, card2, 52f, alpha = 190)
        drawText(canvas, "LONGEST STREAK", 136f, 960f, 28f, INK_MUTED, bold = true)
        drawText(canvas, "${report.longestStreakDays} Days", 136f, 1080f, 88f, MINT_ACCENT, bold = true)
        val peakSummary = report.peakDay?.let { "Biggest Day: ${it.formattedDate} (${it.minutes} min)" }
            ?: "Peak Month: ${report.peakMonthName ?: "This Year"}"
        drawText(canvas, peakSummary, 136f, 1155f, 32f, INK_SECONDARY)
    }

    private fun drawAlbumsGenresSlide(canvas: Canvas, report: ArcPrismReport, heroBitmap: Bitmap?) {
        drawText(canvas, "Albums & Genres", 76f, 310f, 74f, INK, bold = true)
        drawText(canvas, "Worlds you lived inside during ${report.year}", 76f, 376f, 34f, INK_SECONDARY)

        val topAlbum = report.topAlbums.firstOrNull()
        if (topAlbum != null) {
            val hero = RectF(76f, 440f, WIDTH - 76f, 960f)
            drawGlassCard(canvas, hero, 52f, alpha = 192)
            drawRoundedArtwork(canvas, heroBitmap, RectF(136f, 500f, 496f, 860f), 40f)
            drawText(canvas, "TOP ALBUM", 544f, 600f, 26f, CERULEAN_ACCENT, bold = true, maxWidth = 420f)
            drawText(canvas, topAlbum.title, 544f, 678f, 44f, INK, bold = true, maxWidth = 420f)
            drawText(canvas, topAlbum.artist, 544f, 740f, 32f, INK_SECONDARY, maxWidth = 420f)
            drawText(canvas, "${topAlbum.totalMinutes} min", 544f, 816f, 32f, MINT_ACCENT, bold = true, maxWidth = 420f)
        }

        var y = 1020f
        report.topGenres.take(4).forEachIndexed { idx, g ->
            val card = RectF(76f, y, WIDTH - 76f, y + 128f)
            drawGlassCard(canvas, card, 36f, alpha = 178)
            drawText(canvas, "${idx + 1}. ${g.name}", 130f, y + 80f, 38f, INK, bold = true, maxWidth = 600f)
            drawText(canvas, "${g.sharePercent}%", WIDTH - 126f, y + 80f, 38f, CERULEAN_ACCENT, bold = true, maxWidth = 150f, align = Paint.Align.RIGHT)
            y += 152f
        }
    }

    private fun drawSummarySlide(canvas: Canvas, report: ArcPrismReport, heroBitmap: Bitmap?) {
        drawText(canvas, "My ${report.year} Prism", 76f, 310f, 76f, INK, bold = true)
        drawText(canvas, report.personality.title, 76f, 386f, 40f, CERULEAN_ACCENT, bold = true)

        val posterCard = RectF(76f, 445f, WIDTH - 76f, 1620f)
        drawGlassCard(canvas, posterCard, 56f, alpha = 196)
        drawRoundedArtwork(canvas, heroBitmap, RectF(140f, 510f, 520f, 890f), 44f)

        drawText(canvas, "LISTENED", 572f, 595f, 26f, INK_MUTED, bold = true, maxWidth = 390f)
        drawText(canvas, "${report.totalMinutes} min", 572f, 675f, 62f, INK, bold = true, maxWidth = 390f)
        drawText(canvas, "${report.totalPlays} plays • ${report.audiophileDna.losslessPercent}% lossless", 572f, 745f, 28f, CERULEAN_ACCENT, bold = true, maxWidth = 390f)
        drawText(canvas, "Audio Tier: ${report.audiophileDna.tierTitle}", 572f, 815f, 28f, MINT_ACCENT, bold = true, maxWidth = 390f)

        val leftColX = 140f
        val rightColX = WIDTH / 2f + 30f
        drawText(canvas, "TOP ARTISTS", leftColX, 985f, 28f, INK_MUTED, bold = true, maxWidth = 380f)
        report.topArtists.take(4).forEachIndexed { idx, a ->
            drawText(canvas, "${idx + 1}. ${a.name}", leftColX, 1055f + idx * 72f, 34f, INK, bold = idx == 0, maxWidth = 380f)
        }

        drawText(canvas, "TOP SONGS", rightColX, 985f, 28f, INK_MUTED, bold = true, maxWidth = 380f)
        report.topTracks.take(4).forEachIndexed { idx, t ->
            drawText(canvas, "${idx + 1}. ${t.track.title}", rightColX, 1055f + idx * 72f, 34f, INK, bold = idx == 0, maxWidth = 380f)
        }

        val divider = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.argb(45, 20, 25, 38)
            strokeWidth = 2f
        }
        canvas.drawLine(140f, 1365f, WIDTH - 140f, 1365f, divider)

        val unskippable = report.unskippableTracks.firstOrNull()
        if (unskippable != null) {
            drawText(canvas, "NEVER SKIPPED", 140f, 1445f, 26f, MINT_ACCENT, bold = true, maxWidth = 800f)
            drawText(canvas, "${unskippable.track.title} — ${unskippable.track.artist}", 140f, 1505f, 36f, INK, bold = true, maxWidth = 800f)
        } else {
            drawText(canvas, "TOP GENRE: ${report.topGenres.firstOrNull()?.name ?: "Eclectic"}", 140f, 1485f, 38f, INK, bold = true, maxWidth = 800f)
        }
        drawText(canvas, "${report.longestStreakDays} day streak • Peak ${report.personality.peakHourLabel}", 140f, 1570f, 30f, INK_SECONDARY, maxWidth = 800f)
    }
}
