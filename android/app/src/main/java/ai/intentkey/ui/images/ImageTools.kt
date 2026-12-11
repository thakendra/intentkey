package ai.intentkey.ui.images

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import java.io.ByteArrayOutputStream
import kotlin.math.max
import kotlin.math.roundToInt

/** Where the greeting sits on the picture. */
enum class TextPlacement { TOP, BOTTOM }

/**
 * Bitmap helpers for Image Studio. Greeting text is drawn here with the system fonts (which shape
 * Devanagari correctly) instead of asking the image model to draw letters.
 */
object ImageTools {

    /** Draws [text] over [image] with a soft scrim for legibility; returns a new bitmap. */
    fun overlay(image: Bitmap, text: String, placement: TextPlacement): Bitmap {
        val out = image.copy(Bitmap.Config.ARGB_8888, true)
        if (text.isBlank()) return out
        val canvas = Canvas(out)
        val w = out.width
        val h = out.height
        val margin = (w * 0.07f).roundToInt()
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            typeface = Typeface.DEFAULT_BOLD
            textSize = w * 0.075f
            setShadowLayer(w * 0.012f, 0f, w * 0.004f, 0xAA000000.toInt())
        }
        var layout = layout(text, paint, w - 2 * margin)
        // Long greetings shrink until they take at most a third of the picture.
        while (layout.height > h / 3 && paint.textSize > w * 0.035f) {
            paint.textSize *= 0.9f
            layout = layout(text, paint, w - 2 * margin)
        }
        val top = if (placement == TextPlacement.TOP) margin.toFloat() else (h - margin - layout.height).toFloat()
        val scrim = Paint().apply {
            shader = android.graphics.LinearGradient(
                0f, if (placement == TextPlacement.TOP) 0f else top - margin,
                0f, if (placement == TextPlacement.TOP) top + layout.height + margin else h.toFloat(),
                if (placement == TextPlacement.TOP) intArrayOf(0x88000000.toInt(), 0x00000000) else intArrayOf(0x00000000, 0x88000000.toInt()),
                null, android.graphics.Shader.TileMode.CLAMP,
            )
        }
        if (placement == TextPlacement.TOP) canvas.drawRect(0f, 0f, w.toFloat(), top + layout.height + margin, scrim)
        else canvas.drawRect(0f, top - margin, w.toFloat(), h.toFloat(), scrim)
        canvas.save()
        canvas.translate(margin.toFloat(), top)
        layout.draw(canvas)
        canvas.restore()
        return out
    }

    private fun layout(text: String, paint: TextPaint, width: Int): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, width)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setLineSpacing(0f, 1.1f)
            .build()

    fun png(bitmap: Bitmap): ByteArray = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()

    fun decode(bytes: ByteArray): Bitmap? = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)

    /**
     * Reads a picked or shared image and prepares it for a question: at most [maxSide] pixels on
     * the long side, JPEG, so it stays well under the upload limit.
     */
    fun prepareForUpload(context: Context, uri: Uri, maxSide: Int = 1600): Pair<ByteArray, Bitmap>? = runCatching {
        val bitmap = if (Build.VERSION.SDK_INT >= 28) {
            ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                val longest = max(info.size.width, info.size.height)
                if (longest > maxSide) {
                    val scale = maxSide.toFloat() / longest
                    decoder.setTargetSize((info.size.width * scale).roundToInt(), (info.size.height * scale).roundToInt())
                }
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            }
        } else {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (max(bounds.outWidth, bounds.outHeight) / sample > maxSide * 2) sample *= 2
            val decoded = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample }) }
                ?: return null
            val longest = max(decoded.width, decoded.height)
            if (longest > maxSide) Bitmap.createScaledBitmap(decoded, decoded.width * maxSide / longest, decoded.height * maxSide / longest, true) else decoded
        }
        val bytes = ByteArrayOutputStream().also { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
        bytes to bitmap
    }.getOrNull()
}
