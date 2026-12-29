package app.antresol.tv.ui.onboarding

import android.graphics.Bitmap
import androidx.compose.ui.geometry.Rect
import app.antresol.core.pairing.QrCodes
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.qrcode.QRCodeReader

/**
 * Reads the QR code drawn at [bounds] of a screenshot. The phone's reader ([QrCodes.decode]) misses about one perfectly
 * drawn code in 200, and a test has only the one picture (a camera's frames differ): such a code is read as a drawing.
 */
internal fun readDrawnQr(screen: Bitmap, bounds: Rect): String? {
    val width = bounds.width.toInt()
    val height = bounds.height.toInt()
    val luminance = ByteArray(width * height)
    for (y in 0 until height) {
        for (x in 0 until width) {
            val c = screen.getPixel(bounds.left.toInt() + x, bounds.top.toInt() + y)
            luminance[y * width + x] = (((c shr 16 and 0xff) * 299 + (c shr 8 and 0xff) * 587 + (c and 0xff) * 114) / 1000).toByte()
        }
    }
    QrCodes.decode(luminance, width, width, height)?.let { return it }
    // Inside the card's padding: its round corners show the dark page, which this way of reading takes for the code's edge.
    val inset = width / 28
    val card = PlanarYUVLuminanceSource(luminance, width, height, inset, inset, width - 2 * inset, height - 2 * inset, false)
    val hints = mapOf(DecodeHintType.PURE_BARCODE to true, DecodeHintType.CHARACTER_SET to "UTF-8")
    return try {
        QRCodeReader().decode(BinaryBitmap(GlobalHistogramBinarizer(card)), hints).text
    } catch (_: ReaderException) {
        null
    }
}
