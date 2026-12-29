package com.mynewsagent.app.agent

import com.mynewsagent.ml.ModelSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** Downloads, verifies and deletes the optional language models. One is kept at a time. Nothing is fetched until the user agrees. */
class ModelFiles(
    private val dir: File,
    val specs: List<ModelSpec>,
    client: OkHttpClient,
    private val onChange: suspend (File?) -> Unit,
) {
    sealed interface Outcome {
        data object Done : Outcome
        data class Retry(val message: String) : Outcome
        data class Failed(val message: String) : Outcome
    }

    private val client = client.newBuilder().callTimeout(0, TimeUnit.SECONDS).readTimeout(60, TimeUnit.SECONDS).build()
    // The library recognises a model by its file name, so keep the name.
    private fun target(spec: ModelSpec) = File(dir, spec.fileName)
    private fun partial(spec: ModelSpec) = File(dir, "${spec.fileName}.part")

    private val _installed = MutableStateFlow(find())
    val installed: StateFlow<ModelSpec?> = _installed

    /** The checksum was verified before the rename, so the size is enough on later starts. */
    private fun find(): ModelSpec? = specs.firstOrNull { target(it).length() == it.sizeBytes }

    fun file(): File? = _installed.value?.let(::target)

    suspend fun download(id: String?, progress: suspend (Int) -> Unit): Outcome = withContext(Dispatchers.IO) {
        val spec = specs.firstOrNull { it.id == id } ?: return@withContext Outcome.Failed("This model is no longer offered")
        if (_installed.value == spec) return@withContext Outcome.Done
        dir.mkdirs()
        val part = partial(spec)
        // Leftovers of another unfinished download would only waste storage.
        specs.filter { it != spec }.forEach { partial(it).delete() }
        if (part.length() > spec.sizeBytes) part.delete()
        if (dir.usableSpace < spec.sizeBytes - part.length() + 200_000_000) return@withContext Outcome.Failed("Not enough free storage on this phone")
        try {
            if (part.length() < spec.sizeBytes) {
                val have = part.length()
                val request = Request.Builder().url(spec.downloadUrl).header("User-Agent", "MyNewsAgent/1.0")
                    .apply { if (have > 0) header("Range", "bytes=$have-") }.build()
                client.newCall(request).execute().use { r ->
                    if (r.code in 400..499 && r.code != 429) return@withContext Outcome.Failed("The model could not be downloaded (error ${r.code})")
                    if (!r.isSuccessful) return@withContext Outcome.Retry("The download server is busy")
                    val resume = r.code == 206
                    var done = if (resume) have else 0
                    FileOutputStream(part, resume).use { out ->
                        r.body!!.byteStream().use { input ->
                            val buffer = ByteArray(256 * 1024)
                            while (true) {
                                ensureActive()
                                val n = input.read(buffer)
                                if (n < 0) break
                                done += n
                                if (done > spec.sizeBytes) break
                                out.write(buffer, 0, n)
                                progress((done * 100 / spec.sizeBytes).toInt())
                            }
                        }
                    }
                }
            }
        } catch (e: IOException) {
            return@withContext Outcome.Retry("The connection was lost")
        }
        if (part.length() < spec.sizeBytes) return@withContext Outcome.Retry("The connection was lost")
        if (!sha256(part).equals(spec.sha256, true)) {
            part.delete()
            return@withContext Outcome.Failed("The downloaded file was damaged and has been removed. Try again.")
        }
        if (!part.renameTo(target(spec))) return@withContext Outcome.Failed("The model could not be saved")
        onChange(target(spec))
        _installed.value = spec
        specs.filter { it != spec }.forEach { target(it).delete() }
        Outcome.Done
    }

    suspend fun delete() {
        onChange(null)
        withContext(Dispatchers.IO) { specs.forEach { target(it).delete(); partial(it).delete() } }
        _installed.value = null
    }

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { s ->
            val b = ByteArray(1 shl 20)
            while (true) { val n = s.read(b); if (n < 0) break; md.update(b, 0, n) }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
