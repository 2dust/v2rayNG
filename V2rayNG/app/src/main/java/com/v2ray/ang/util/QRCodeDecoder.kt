package com.v2ray.ang.util

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.QRCodeWriter
import java.nio.ByteBuffer
import java.util.EnumMap

/**
 * QR code decoder utility.
 */
object QRCodeDecoder {
    val HINTS: MutableMap<DecodeHintType, Any?> = EnumMap(DecodeHintType::class.java)

    /** One instance per serial camera analyzer. ZXing can read the packed luminance plane directly. */
    internal class CameraFrameDecoder {
        private val reader = QRCodeReader()
        private var pixels = ByteArray(0)

        fun decode(buffer: ByteBuffer, width: Int, height: Int, rowStride: Int): String? {
            if (width <= 0 || height <= 0 || rowStride < width || (height - 1L) * rowStride + width > buffer.remaining()) return null
            if (pixels.size != width * height) pixels = ByteArray(width * height)
            val plane = buffer.duplicate()
            if (rowStride == width) {
                plane.get(pixels)
            } else {
                for (row in 0 until height) {
                    plane.position(buffer.position() + row * rowStride)
                    plane.get(pixels, row * width, width)
                }
            }
            val source = PlanarYUVLuminanceSource(pixels, width, height, 0, 0, width, height, false)
            return try {
                reader.decode(BinaryBitmap(HybridBinarizer(source)), HINTS).text
            } catch (_: ReaderException) {
                null
            }
        }
    }

    /**
     * Creates a QR code bitmap from the given text.
     *
     * @param text The text to encode in the QR code.
     * @param size The size of the QR code bitmap.
     * @return The generated QR code bitmap, or null if an error occurs.
     */
    fun createQRCode(text: String, size: Int = 800): Bitmap? {
        return runCatching {
            val hints = mapOf(EncodeHintType.CHARACTER_SET to Charsets.UTF_8)
            val bitMatrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, size, size, hints)
            val pixels = IntArray(size * size) { i ->
                if (bitMatrix.get(i % size, i / size)) 0xff000000.toInt() else 0xffffffff.toInt()
            }
            Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).apply {
                setPixels(pixels, 0, size, 0, 0, size, size)
            }
        }.getOrNull()
    }

    /** Read only the dimensions first: decoding also needs an IntArray and a luminance plane. */
    fun syncDecodeQRCode(resolver: ContentResolver, uri: Uri): String? {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        if (options.outWidth <= 0 || options.outHeight <= 0) return null

        options.inJustDecodeBounds = false
        options.inSampleSize = qrSampleSize(options.outWidth, options.outHeight)
        val bitmap = resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
        return syncDecodeQRCode(bitmap)
    }

    // Bound the bitmap and pixel buffers without shrinking tall phone screenshots unnecessarily.
    internal fun qrSampleSize(width: Int, height: Int): Int {
        var w = width.toLong()
        var h = height.toLong()
        var sample = 1
        while (w * h > 2048L * 2048) {
            sample *= 2
            w = (w + 1) / 2
            h = (h + 1) / 2
        }
        return sample
    }

    private fun syncDecodeQRCode(bitmap: Bitmap?): String? {
        return bitmap?.let {
            runCatching {
                val pixels = IntArray(it.width * it.height).also { array ->
                    it.getPixels(array, 0, it.width, 0, 0, it.width, it.height)
                }
                val source = RGBLuminanceSource(it.width, it.height, pixels)
                val qrReader = QRCodeReader()

                try {
                    qrReader.decode(BinaryBitmap(GlobalHistogramBinarizer(source)), HINTS).text
                } catch (e: NotFoundException) {
                    qrReader.decode(BinaryBitmap(GlobalHistogramBinarizer(source.invert())), HINTS).text
                }
            }.getOrNull()
        }
    }

    init {
        // Keep decoding hints focused on QR codes and enable TRY_HARDER + UTF-8 charset for better success rate.
        HINTS[DecodeHintType.TRY_HARDER] = true
        HINTS[DecodeHintType.POSSIBLE_FORMATS] = listOf(BarcodeFormat.QR_CODE)
        HINTS[DecodeHintType.CHARACTER_SET] = Charsets.UTF_8.name()
    }
}
