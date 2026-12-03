package code.name.monkey.retromusic.jam

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter

/** A QR code as SVG, black on white, for the guest page. */
object JamQr {
    fun svg(text: String): String {
        // One unit per module; the picture is scaled by the page.
        val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 0, 0)
        val path = StringBuilder()
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                if (matrix.get(x, y)) path.append("M$x ${y}h1v1h-1z")
            }
        }
        return "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 ${matrix.width} ${matrix.height}\">" +
            "<rect width=\"100%\" height=\"100%\" fill=\"#fff\"/><path d=\"$path\"/></svg>"
    }
}
