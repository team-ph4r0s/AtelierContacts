package team.pharos.messages.sandbox

import android.app.Service
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import android.os.Process
import java.io.ByteArrayOutputStream
import java.io.FileInputStream
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Isolated guest sandbox process (`android:isolatedProcess="true"`) that inspects
 * untrusted MMS attachments via Messenger IPC.
 *
 * Strictly zero network access, zero persistent filesystem writes, zero script execution,
 * and zero PDF/Office parsing. Safe raster images are decoded with bounded dimensions and
 * re-encoded to a fresh metadata-stripped PNG strictly within 512 KiB.
 */
class GuestAttachmentSandboxService : Service() {

    private var workerThread: HandlerThread? = null
    private var messenger: Messenger? = null

    override fun onCreate() {
        super.onCreate()
        val thread = HandlerThread("GuestAttachmentSandbox").apply { start() }
        workerThread = thread
        messenger = Messenger(SandboxRequestHandler(thread.looper))
    }

    override fun onBind(intent: Intent?): IBinder? = messenger?.binder

    override fun onDestroy() {
        workerThread?.quitSafely()
        workerThread = null
        messenger = null
        super.onDestroy()
    }

    private class SandboxRequestHandler(looper: Looper) : Handler(looper) {
        override fun handleMessage(msg: Message) {
            if (msg.what != MSG_INSPECT_REQUEST) return
            val replyTo = msg.replyTo ?: return
            val replyBundle = try {
                processRequest(msg.data)
            } catch (t: Throwable) {
                Bundle().apply {
                    putString(KEY_LEVEL, GuestSafetyLevel.SUSPICIOUS.name)
                    putString(KEY_DETECTED_FORMAT, "ERROR")
                    putString(KEY_DECLARED_MIME, msg.data?.getString(KEY_DECLARED_MIME).orEmpty())
                    putLong(KEY_SIZE_BYTES, 0L)
                    putString(KEY_SHA256_HEX, "")
                    putStringArrayList(
                        KEY_WARNINGS,
                        arrayListOf("Sandbox inspection failed safely"),
                    )
                    putBoolean(KEY_RAN_ISOLATED, isRunningInIsolatedProcess())
                }
            }

            runCatching {
                val reply = Message.obtain(null, MSG_INSPECT_RESULT).apply {
                    data = replyBundle
                }
                replyTo.send(reply)
            }
        }

        private fun processRequest(requestData: Bundle?): Bundle {
            val isolated = isRunningInIsolatedProcess()
            val declaredMime = requestData?.getString(KEY_DECLARED_MIME).orEmpty()
            val displayName = requestData?.getString(KEY_DISPLAY_NAME).orEmpty()
            @Suppress("DEPRECATION")
            val pfd: ParcelFileDescriptor? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                requestData?.getParcelable(KEY_PFD, ParcelFileDescriptor::class.java)
            } else {
                requestData?.getParcelable(KEY_PFD)
            }

            if (pfd == null) {
                return Bundle().apply {
                    putString(KEY_LEVEL, GuestSafetyLevel.SUSPICIOUS.name)
                    putString(KEY_DETECTED_FORMAT, "MISSING")
                    putString(KEY_DECLARED_MIME, declaredMime)
                    putLong(KEY_SIZE_BYTES, 0L)
                    putString(KEY_SHA256_HEX, "")
                    putStringArrayList(KEY_WARNINGS, arrayListOf("Attachment descriptor missing"))
                    putBoolean(KEY_RAN_ISOLATED, isolated)
                }
            }

            val bytes = pfd.use { descriptor ->
                readBoundedBytes(descriptor, GuestPayloadAnalyzer.MAX_PAYLOAD_BYTES)
            } ?: return Bundle().apply {
                putString(KEY_LEVEL, GuestSafetyLevel.UNSUPPORTED_USE_ARCA.name)
                putString(KEY_DETECTED_FORMAT, "OVERSIZED")
                putString(KEY_DECLARED_MIME, declaredMime)
                putLong(KEY_SIZE_BYTES, GuestPayloadAnalyzer.MAX_PAYLOAD_BYTES.toLong() + 1L)
                putString(KEY_SHA256_HEX, "")
                putStringArrayList(
                    KEY_WARNINGS,
                    arrayListOf("Attachment exceeds 16 MiB guest sandbox limit; open in Arca"),
                )
                putBoolean(KEY_RAN_ISOLATED, isolated)
            }

            var report = GuestPayloadAnalyzer.analyze(
                bytes = bytes,
                declaredMime = declaredMime,
                displayName = displayName,
                ranInIsolatedProcess = isolated,
            )

            if (report.level == GuestSafetyLevel.SAFE_RASTER_REENCODED) {
                val strippedPng = reencodeSafeRasterToCleanPng(bytes)
                report = if (strippedPng != null) {
                    report.copy(reencodedPngBytes = strippedPng)
                } else {
                    report.copy(
                        level = GuestSafetyLevel.SUSPICIOUS,
                        warnings = (report.warnings + "Raster preview could not be safely re-encoded").distinct(),
                        reencodedPngBytes = null,
                    )
                }
            }

            return Bundle().apply {
                putString(KEY_LEVEL, report.level.name)
                putString(KEY_DETECTED_FORMAT, report.detectedFormat)
                putString(KEY_DECLARED_MIME, report.declaredMime)
                putLong(KEY_SIZE_BYTES, report.sizeBytes)
                putString(KEY_SHA256_HEX, report.sha256Hex)
                putStringArrayList(KEY_WARNINGS, ArrayList(report.warnings))
                if (report.sanitizedTextPreview != null) {
                    putString(KEY_SANITIZED_TEXT, report.sanitizedTextPreview)
                }
                if (report.reencodedPngBytes != null) {
                    putByteArray(KEY_REENCODED_PNG, report.reencodedPngBytes)
                }
                putBoolean(KEY_RAN_ISOLATED, report.ranInIsolatedProcess)
            }
        }

        private fun readBoundedBytes(pfd: ParcelFileDescriptor, maxBytes: Int): ByteArray? {
            FileInputStream(pfd.fileDescriptor).use { input ->
                val out = ByteArrayOutputStream(minOf(maxBytes, 64 * 1024))
                val buffer = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val read = input.read(buffer)
                    if (read <= 0) break
                    total += read
                    if (total > maxBytes) {
                        return null
                    }
                    out.write(buffer, 0, read)
                }
                return out.toByteArray()
            }
        }

        private fun reencodeSafeRasterToCleanPng(bytes: ByteArray): ByteArray? {
            val bounds = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val rawW = bounds.outWidth
            val rawH = bounds.outHeight
            if (rawW <= 0 || rawH <= 0 || rawW > MAX_SOURCE_DIMENSION || rawH > MAX_SOURCE_DIMENSION) {
                return null
            }

            var sampleSize = 1
            while (max(rawW / sampleSize, rawH / sampleSize) > MAX_OUTPUT_DIMENSION) {
                sampleSize *= 2
            }

            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inMutable = false
                inDither = false
            }

            val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts) ?: return null
            var working: Bitmap? = null
            return try {
                val (targetW, targetH) = computeScaledSize(decoded.width, decoded.height, MAX_OUTPUT_DIMENSION)
                var cleanBitmap = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
                Canvas(cleanBitmap).drawBitmap(
                    decoded,
                    null,
                    android.graphics.Rect(0, 0, targetW, targetH),
                    android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG),
                )
                decoded.recycle()
                working = cleanBitmap

                var attempts = 0
                while (attempts < MAX_DOWNSCALE_ATTEMPTS) {
                    val pngStream = ByteArrayOutputStream()
                    val ok = cleanBitmap.compress(Bitmap.CompressFormat.PNG, 100, pngStream)
                    if (!ok) return null
                    val pngBytes = pngStream.toByteArray()
                    if (pngBytes.size <= MAX_REENCODED_PNG_BYTES) {
                        return pngBytes
                    }
                    val nextW = (cleanBitmap.width * DOWNSCALE_FACTOR).roundToInt().coerceAtLeast(1)
                    val nextH = (cleanBitmap.height * DOWNSCALE_FACTOR).roundToInt().coerceAtLeast(1)
                    if (nextW == cleanBitmap.width && nextH == cleanBitmap.height) {
                        return null
                    }
                    val smaller = Bitmap.createScaledBitmap(cleanBitmap, nextW, nextH, true)
                    if (smaller !== cleanBitmap) {
                        cleanBitmap.recycle()
                        cleanBitmap = smaller
                        working = cleanBitmap
                    }
                    attempts++
                }
                null
            } catch (_: OutOfMemoryError) {
                null
            } catch (_: IllegalArgumentException) {
                null
            } finally {
                if (!decoded.isRecycled) decoded.recycle()
                working?.let { if (!it.isRecycled) it.recycle() }
            }
        }

        private fun computeScaledSize(width: Int, height: Int, maxDim: Int): Pair<Int, Int> {
            val longest = max(width, height)
            if (longest <= maxDim) return width.coerceAtLeast(1) to height.coerceAtLeast(1)
            val scale = maxDim.toFloat() / longest.toFloat()
            val scaledW = (width * scale).roundToInt().coerceAtLeast(1)
            val scaledH = (height * scale).roundToInt().coerceAtLeast(1)
            return scaledW to scaledH
        }
    }

    companion object {
        const val MSG_INSPECT_REQUEST: Int = 1
        const val MSG_INSPECT_RESULT: Int = 2

        const val KEY_PFD: String = "pfd"
        const val KEY_DECLARED_MIME: String = "declared_mime"
        const val KEY_DISPLAY_NAME: String = "display_name"

        const val KEY_LEVEL: String = "level"
        const val KEY_DETECTED_FORMAT: String = "detected_format"
        const val KEY_SIZE_BYTES: String = "size_bytes"
        const val KEY_SHA256_HEX: String = "sha256_hex"
        const val KEY_WARNINGS: String = "warnings"
        const val KEY_SANITIZED_TEXT: String = "sanitized_text"
        const val KEY_REENCODED_PNG: String = "reencoded_png"
        const val KEY_RAN_ISOLATED: String = "ran_isolated"

        private const val MAX_SOURCE_DIMENSION: Int = 16_384
        private const val MAX_OUTPUT_DIMENSION: Int = 768
        private const val MAX_REENCODED_PNG_BYTES: Int = 512 * 1024
        private const val MAX_DOWNSCALE_ATTEMPTS: Int = 5
        private const val DOWNSCALE_FACTOR: Float = 0.75f

        private fun isRunningInIsolatedProcess(): Boolean =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                Process.isIsolated()
            } else {
                val appId = Process.myUid() % 100_000
                appId in 99_000..99_999
            }
    }
}
