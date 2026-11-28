package com.offai.app

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** An error with a message that is fine to show the user as-is. */
class FriendlyException(message: String) : Exception(message)

/** Keeps model files in the app's private storage, downloads and imports them. */
class ModelStore(private val context: Context) {
    val dir: File = File(context.filesDir, "models").apply { mkdirs() }

    fun installed(): List<File> =
        dir.listFiles { f -> f.isFile && !f.name.endsWith(".part") }?.sortedBy { it.name } ?: emptyList()

    fun fileFor(name: String) = File(dir, name)

    fun delete(name: String) {
        File(dir, name).delete()
        File(dir, "$name.part").delete()
    }

    fun partialBytes(name: String): Long =
        File(dir, "$name.part").let { if (it.exists()) it.length() else 0L }

    /** Downloads a model, resuming a half-finished download if there is one. */
    suspend fun download(
        model: CatalogModel,
        token: String,
        onProgress: suspend (done: Long, total: Long) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val target = File(dir, model.fileName)
        val part = File(dir, model.fileName + ".part")
        val already = if (part.exists()) part.length() else 0L

        // Follow redirects by hand so the token is only ever sent to huggingface.co.
        var url = URL(model.url)
        var conn: HttpURLConnection
        var hops = 0
        while (true) {
            conn = (url.openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = 30_000
                readTimeout = 60_000
                setRequestProperty("User-Agent", "Off-AI/0.1 (Android)")
                if (token.isNotBlank() && url.host.endsWith("huggingface.co")) {
                    setRequestProperty("Authorization", "Bearer ${token.trim()}")
                }
                if (already > 0) setRequestProperty("Range", "bytes=$already-")
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val location = conn.getHeaderField("Location")
                    ?: throw FriendlyException("Download failed: the server sent a broken redirect.")
                conn.disconnect()
                url = URL(url, location)
                if (++hops > 10) throw FriendlyException("Download failed: too many redirects.")
                continue
            }
            break
        }

        try {
            val code = conn.responseCode
            if (code == 401 || code == 403) {
                throw FriendlyException(
                    if (token.isBlank()) "This model needs a Hugging Face token. Add it above, then try again."
                    else "Access denied. Open the model page, accept the licence, and check your token."
                )
            }
            if (code == 416 && part.exists()) {
                // Nothing left to download: the partial file is already complete.
                if (target.exists()) target.delete()
                part.renameTo(target)
                return@withContext target
            }
            if (code != 200 && code != 206) throw FriendlyException("Download failed: the server replied $code.")

            val append = code == 206
            val length = conn.contentLengthLong
            val total = when {
                length <= 0 -> model.sizeBytes
                append -> already + length
                else -> length
            }
            val done = conn.inputStream.use { input ->
                FileOutputStream(part, append).use { out ->
                    copyStream(input, out, if (append) already else 0L, total, onProgress)
                }
            }
            if (length > 0 && done < total) throw FriendlyException("Download stopped early. Tap Download to resume.")
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) throw FriendlyException("Couldn't save the model file.")
            target
        } finally {
            conn.disconnect()
        }
    }

    /** Copies a model file the user picked (for example from Downloads) into the app. */
    suspend fun import(
        uri: Uri,
        onProgress: suspend (done: Long, total: Long) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        var name = "imported.task"
        var size = -1L
        resolver.query(uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (ni >= 0) c.getString(ni)?.let { name = it }
                val si = c.getColumnIndex(OpenableColumns.SIZE)
                if (si >= 0 && !c.isNull(si)) size = c.getLong(si)
            }
        }
        if (!name.endsWith(".task") && !name.endsWith(".bin")) {
            throw FriendlyException("Please pick a model file ending in .task")
        }
        val safeName = name.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val part = File(dir, "$safeName.part")
        val target = File(dir, safeName)
        val input = resolver.openInputStream(uri) ?: throw FriendlyException("Couldn't open that file.")
        input.use { inp ->
            FileOutputStream(part, false).use { out -> copyStream(inp, out, 0L, size, onProgress) }
        }
        if (target.exists()) target.delete()
        if (!part.renameTo(target)) throw FriendlyException("Couldn't save the model file.")
        target
    }

    private suspend fun copyStream(
        input: InputStream,
        out: FileOutputStream,
        start: Long,
        total: Long,
        onProgress: suspend (Long, Long) -> Unit,
    ): Long {
        val buffer = ByteArray(1 shl 20)
        var done = start
        var lastReport = 0L
        while (true) {
            currentCoroutineContext().ensureActive()
            val n = input.read(buffer)
            if (n < 0) break
            out.write(buffer, 0, n)
            done += n
            val now = System.currentTimeMillis()
            if (now - lastReport > 250) {
                lastReport = now
                onProgress(done, total)
            }
        }
        onProgress(done, total)
        return done
    }
}
