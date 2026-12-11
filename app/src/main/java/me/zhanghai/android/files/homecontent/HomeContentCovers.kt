package me.zhanghai.android.files.homecontent

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.util.LruCache
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.drawable.toBitmap
import coil.imageLoader
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.request.SuccessResult
import java8.nio.file.LinkOption
import java8.nio.file.Path
import java8.nio.file.attribute.BasicFileAttributes
import kotlinx.coroutines.runBlocking
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.file.isImage
import me.zhanghai.android.files.file.isMedia
import me.zhanghai.android.files.file.isPdf
import me.zhanghai.android.files.provider.common.readAttributes
import me.zhanghai.android.files.provider.linux.isLinuxPath
import java.io.ByteArrayOutputStream
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import java.util.concurrent.ThreadPoolExecutor
import kotlin.math.roundToInt

internal val homeCoverAuthority: String
    get() = application.packageName + ".gentv_covers"

internal object HomeContentCovers {
    private const val WIDTH = 480
    private const val HEIGHT = 300

    private val worker = ThreadPoolExecutor(
        1, 1, 0, TimeUnit.SECONDS, ArrayBlockingQueue(9)
    ) { task -> Thread(task, "GenTV thumbnail") }

    private data class CacheKey(val path: Path, val modified: Long, val size: Long)
    private data class IconKey(val iconRes: Int, val slot: HomeCoverSlot)

    private val thumbnails = object : LruCache<CacheKey, ByteArray>(6 * 1024 * 1024) {
        override fun sizeOf(key: CacheKey, value: ByteArray): Int = value.size
    }
    private val icons = LruCache<IconKey, ByteArray>(32)

    fun clear() = thumbnails.evictAll()

    fun request(uid: Int, imageId: String, entry: HomeContentEntry): Future<ByteArray?>? {
        val target = entry.target as? HomeTarget.File ?: return null
        val path = target.path
        val mime = target.mimeType
        // SAF, archive and network providers can fetch bytes remotely even for file-like URIs.
        if (!path.isLinuxPath || !(mime.isImage || mime.isMedia || mime.isPdf)) return null
        return runCatching {
            worker.submit<ByteArray?> {
                runCatching {
                    if (HomeContentAccess.grants.image(imageId, uid) == null) return@submit null
                    val attributes = path.readAttributes(
                        BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS
                    )
                    if (!attributes.isRegularFile || !path.toFile().canRead()) return@submit null
                    val key = CacheKey(path, attributes.lastModifiedTime().toMillis(), attributes.size())
                    thumbnails.get(key)?.let { return@submit it }
                    val result = runBlocking {
                        val request = ImageRequest.Builder(application)
                            .data(path to attributes)
                            .size(WIDTH, HEIGHT)
                            .allowHardware(false)
                            .memoryCachePolicy(CachePolicy.DISABLED)
                            .diskCachePolicy(CachePolicy.DISABLED)
                            .networkCachePolicy(CachePolicy.DISABLED)
                            .build()
                        application.imageLoader.execute(request)
                    } as? SuccessResult ?: return@submit null
                    val drawable = result.drawable
                    val bitmap = drawable.toBitmap(
                        drawable.intrinsicWidth.coerceIn(1, WIDTH),
                        drawable.intrinsicHeight.coerceIn(1, HEIGHT)
                    )
                    val bytes = encode(bitmap, Bitmap.CompressFormat.JPEG) ?: return@submit null
                    HomeContentAccess.withHost(uid) {
                        if (HomeContentAccess.grants.image(imageId, uid) == null) {
                            return@withHost null
                        }
                        thumbnails.put(key, bytes)
                        bytes
                    }
                }.getOrNull()
            }
        }.getOrNull()
    }

    fun fallback(iconRes: Int, slot: HomeCoverSlot): ByteArray? {
        val key = IconKey(iconRes, slot)
        icons.get(key)?.let { return it }
        val icon = ContextCompat.getDrawable(application, iconRes)?.mutate() ?: return null
        val bitmap = Bitmap.createBitmap(slot.width, slot.height, Bitmap.Config.ARGB_8888)
        try {
            val canvas = Canvas(bitmap)
            val categoryPalette = paletteFor(iconRes)
            val palette = when {
                slot == HomeCoverSlot.LEAD -> Palette.SLATE
                slot == HomeCoverSlot.STACKED && categoryPalette == Palette.SLATE -> Palette.TEAL
                else -> categoryPalette
            }
            val x = slot.width * slot.iconX
            val y = slot.height * slot.iconY
            val size = minOf(slot.width, slot.height) * slot.iconScale
            drawFallbackSurface(canvas, slot, palette, x, y, size)
            icon.setTint(ColorUtils.blendARGB(palette.accent, Color.WHITE, 0.76f))
            val half = size / 2
            icon.setBounds(
                (x - half).roundToInt(), (y - half).roundToInt(),
                (x + half).roundToInt(), (y + half).roundToInt()
            )
            icon.draw(canvas)
            val bytes = encode(bitmap, Bitmap.CompressFormat.JPEG) ?: return null
            icons.put(key, bytes)
            return bytes
        } finally {
            bitmap.recycle()
        }
    }

    private fun drawFallbackSurface(
        canvas: Canvas, slot: HomeCoverSlot, palette: Palette, x: Float, y: Float, size: Float
    ) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.shader = LinearGradient(
            0f, 0f, slot.width.toFloat(), slot.height.toFloat(),
            palette.start, palette.end, Shader.TileMode.CLAMP
        )
        canvas.drawPaint(paint)
        paint.shader = RadialGradient(
            x, y, size * 1.55f, ColorUtils.setAlphaComponent(palette.accent, 74),
            ColorUtils.setAlphaComponent(palette.accent, 0), Shader.TileMode.CLAMP
        )
        canvas.drawPaint(paint)
        paint.shader = null

        val inset = size * 0.65f
        val plate = RectF(x - inset, y - inset, x + inset, y + inset)
        val radius = size * 0.22f
        if (slot != HomeCoverSlot.LIST) {
            val rear = RectF(plate).apply { offset(size * 0.15f, size * 0.08f) }
            canvas.save()
            canvas.rotate(13f, rear.centerX(), rear.centerY())
            paint.color = ColorUtils.setAlphaComponent(palette.accent, 42)
            canvas.drawRoundRect(rear, radius, radius, paint)
            canvas.restore()
        }
        paint.alpha = 255
        paint.shader = LinearGradient(
            plate.left, plate.top, plate.right, plate.bottom,
            ColorUtils.setAlphaComponent(palette.accent, 79),
            ColorUtils.setAlphaComponent(palette.start, 160), Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(plate, radius, radius, paint)
        paint.shader = null
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f
        paint.color = ColorUtils.setAlphaComponent(palette.accent, 108)
        canvas.drawRoundRect(plate, radius, radius, paint)
    }

    private enum class Palette(val start: Int, val end: Int, val accent: Int) {
        SLATE(0xFF121D30.toInt(), 0xFF36506C.toInt(), 0xFF8EB5DA.toInt()),
        BLUE(0xFF142643.toInt(), 0xFF31577D.toInt(), 0xFF91BFFF.toInt()),
        TEAL(0xFF102A36.toInt(), 0xFF285862.toInt(), 0xFF78D4DE.toInt()),
        INDIGO(0xFF211D3D.toInt(), 0xFF414973.toInt(), 0xFFB5AEFF.toInt()),
        AMBER(0xFF2E261F.toInt(), 0xFF5E4936.toInt(), 0xFFF5CE92.toInt()),
        EMERALD(0xFF132E30.toInt(), 0xFF2C564A.toInt(), 0xFF88D9BC.toInt())
    }

    private fun paletteFor(iconRes: Int): Palette = when (iconRes) {
        R.drawable.download_icon_white_24dp -> Palette.TEAL
        R.drawable.video_icon_white_24dp, R.drawable.file_video_icon -> Palette.INDIGO
        R.drawable.audio_icon_white_24dp, R.drawable.file_audio_icon -> Palette.AMBER
        R.drawable.image_icon_white_24dp, R.drawable.camera_icon_white_24dp,
        R.drawable.file_image_icon -> Palette.EMERALD
        R.drawable.device_icon_white_24dp, R.drawable.sd_card_icon_white_24dp,
        R.drawable.computer_icon_white_24dp, R.drawable.shared_directory_icon_white_24dp,
        R.drawable.add_icon_white_24dp -> Palette.SLATE
        else -> Palette.BLUE
    }

    private fun encode(bitmap: Bitmap, format: Bitmap.CompressFormat): ByteArray? {
        val output = ByteArrayOutputStream()
        if (!bitmap.compress(format, 85, output) || output.size() !in 1..MAX_IMAGE_BYTES) return null
        return output.toByteArray()
    }
}
