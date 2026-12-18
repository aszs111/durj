package com.aszs111.durj.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest

enum class DupMode(val label: String) { HASH("بالمحتوى"), NAME("بالاسم والحجم"), IMAGE("صور متشابهة") }

object Dups {
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    fun headHash(f: File, n: Int = 64 * 1024): String? = try {
        RandomAccessFile(f, "r").use { r ->
            val buf = ByteArray(minOf(n.toLong(), r.length()).toInt()); r.readFully(buf)
            hex(MessageDigest.getInstance("MD5").digest(buf))
        }
    } catch (e: Exception) { null }

    fun fullHash(f: File): String? = try {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { i ->
            val buf = ByteArray(1 shl 16)
            while (true) { val n = i.read(buf); if (n <= 0) break; md.update(buf, 0, n) }
        }
        hex(md.digest())
    } catch (e: Exception) { null }

    fun byName(files: List<FileItem>): List<List<FileItem>> =
        files.filter { it.size > 0 }.groupBy { it.name.lowercase() + "|" + it.size }.values.filter { it.size > 1 }

    /** size → first 64KB → full SHA-256 */
    fun byContent(files: List<FileItem>, progress: (Float) -> Unit): List<List<FileItem>> {
        val cand = files.filter { it.size > 0 }.groupBy { it.size }.values.filter { it.size > 1 }
        val total = cand.sumOf { it.size }.coerceAtLeast(1)
        var done = 0
        val out = mutableListOf<List<FileItem>>()
        for (g in cand) {
            val heads = g.groupBy { headHash(it.file) }.filterKeys { it != null }.values.filter { it.size > 1 }
            for (h in heads) {
                if (h[0].size <= 64 * 1024) { out += h; continue }
                out += h.groupBy { fullHash(it.file) }.filterKeys { it != null }.values.filter { it.size > 1 }
            }
            done += g.size; progress(done.toFloat() / total)
        }
        return out
    }

    fun dHash(path: String): Long? = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, o)
        if (o.outWidth <= 0) null else {
            var s = 1
            while (o.outWidth / (s * 2) >= 32 && o.outHeight / (s * 2) >= 32) s *= 2
            val bmp = BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = s })
            if (bmp == null) null else {
                val small = Bitmap.createScaledBitmap(bmp, 9, 8, true)
                var bits = 0L
                for (y in 0 until 8) for (x in 0 until 8) {
                    fun g(c: Int) = ((c shr 16 and 255) * 299 + (c shr 8 and 255) * 587 + (c and 255) * 114)
                    bits = (bits shl 1) or (if (g(small.getPixel(x, y)) > g(small.getPixel(x + 1, y))) 1L else 0L)
                }
                if (small != bmp) small.recycle(); bmp.recycle()
                bits
            }
        }
    } catch (e: Throwable) { null }

    fun similarImages(files: List<FileItem>, threshold: Int, cache: MutableMap<String, Long>, progress: (Float) -> Unit): List<List<FileItem>> {
        val imgs = files.filter { it.cat == "صور" && it.ext != "svg" && it.ext != "gif" }
        val hashed = ArrayList<Pair<FileItem, Long>>()
        imgs.forEachIndexed { i, f ->
            val h = cache[f.path] ?: dHash(f.path)?.also { cache[f.path] = it }
            if (h != null) hashed += f to h
            if (i % 20 == 0) progress(i.toFloat() / imgs.size.coerceAtLeast(1))
        }
        val n = hashed.size
        val parent = IntArray(n) { it }
        fun find(a: Int): Int { var x = a; while (parent[x] != x) { parent[x] = parent[parent[x]]; x = parent[x] }; return x }
        for (i in 0 until n) for (j in i + 1 until n)
            if (java.lang.Long.bitCount(hashed[i].second xor hashed[j].second) <= threshold) parent[find(i)] = find(j)
        return (0 until n).groupBy { find(it) }.values.filter { it.size > 1 }.map { g -> g.map { hashed[it].first } }
    }
}
