package com.scoreradar.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.LruCache
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/** تحميل الشعارات مع cache فالذاكرة. بلا مكتبات خارجية، وHTTPS فقط */
object Logos {
    private val cache = LruCache<String, Bitmap>(120)
    private val failed = HashMap<String, Long>()
    private const val RETRY_MS = 120_000L
    private val pool = Executors.newFixedThreadPool(4)
    private val ui = Handler(Looper.getMainLooper())
    private const val MAX_BYTES = 2_000_000
    private const val MAX_SIDE = 160

    fun valid(url: String?): String? {
        val u = url?.trim().orEmpty().replace("http://", "https://")
        return if (u.startsWith("https://")) u else null
    }

    /** كيرجع الشعار من الـcache فوراً إلا كان، وإلا كيحمّلو وينادي onReady فالـUI thread */
    fun load(url: String?, onReady: (Bitmap) -> Unit) {
        val u = valid(url) ?: return
        cache.get(u)?.let { onReady(it); return }
        synchronized(failed) {
            val t = failed[u]
            if (t != null && System.currentTimeMillis() - t < RETRY_MS) return
            failed.remove(u)
        }
        pool.execute {
            try {
                val c = URL(u).openConnection() as HttpURLConnection
                val bytes: ByteArray
                try {
                    c.connectTimeout = 8000
                    c.readTimeout = 8000
                    c.setRequestProperty("User-Agent", "SCORE-RADAR-Android/1.0")
                    if (c.responseCode !in 200..299) throw java.io.IOException("HTTP ${c.responseCode}")
                    bytes = c.inputStream.use { it.readBytes() }
                } finally { c.disconnect() }
                if (bytes.isEmpty() || bytes.size > MAX_BYTES) throw java.io.IOException("size")

                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                var sample = 1
                while (bounds.outWidth / (sample * 2) >= MAX_SIDE && bounds.outHeight / (sample * 2) >= MAX_SIDE) sample *= 2
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts) ?: throw java.io.IOException("decode")
                cache.put(u, bmp)
                ui.post { onReady(bmp) }
            } catch (e: Exception) {
                synchronized(failed) { failed[u] = System.currentTimeMillis() }
            }
        }
    }
}
