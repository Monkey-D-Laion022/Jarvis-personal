package com.jarvis.android.core.ai

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL

data class DownloadState(
    val modelId: String,
    val bytesDownloaded: Long = 0,
    val totalBytes: Long = 0,
    val done: Boolean = false,
    val error: String? = null,
) {
    val progress: Float get() = if (totalBytes <= 0) 0f else (bytesDownloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
}

class ModelRepository(private val context: Context) {
    private val modelsDir: File get() = File(context.filesDir, "models").apply { mkdirs() }

    fun fileFor(spec: ModelSpec): File = File(modelsDir, spec.filename)
    fun isInstalled(spec: ModelSpec): Boolean = fileFor(spec).let { it.exists() && it.length() > 0 }
    fun installedModels(): List<ModelSpec> = ModelCatalog.models.filter { isInstalled(it) }
    fun anyInstalled(): Boolean = installedModels().isNotEmpty()

    fun importModel(source: File, spec: ModelSpec): File {
        val target = fileFor(spec)
        source.inputStream().use { input -> target.outputStream().use { output -> input.copyTo(output) } }
        return target
    }

    fun deleteModel(spec: ModelSpec) {
        val f = fileFor(spec)
        if (f.exists()) f.delete()
        val partial = File(f.parentFile, f.name + ".partial")
        if (partial.exists()) partial.delete()
    }

    fun download(spec: ModelSpec): Flow<DownloadState> = flow {
        val target = fileFor(spec)
        val partial = File(modelsDir, spec.filename + ".partial")
        val existing = if (partial.exists()) partial.length() else 0L
        var downloaded = existing
        emit(DownloadState(spec.id, downloaded, spec.sizeBytes))
        val conn = (URL(spec.url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", "Jarvis-Android/0.2")
            if (existing > 0) setRequestProperty("Range", "bytes=$existing-")
        }
        try {
            conn.connect()
            val code = conn.responseCode
            if (code !in listOf(200, 206)) throw IllegalStateException("HTTP $code al descargar modelo")
            val total = if (code == 206) existing + conn.contentLengthLong else conn.contentLengthLong
            val append = code == 206 && existing > 0
            if (!append && partial.exists()) partial.delete()
            val raf = RandomAccessFile(partial, "rw")
            if (append) raf.seek(existing) else raf.setLength(0)
            conn.inputStream.use { input ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buf)
                    if (n <= 0) break
                    raf.write(buf, 0, n)
                    downloaded += n
                    emit(DownloadState(spec.id, downloaded, if (total > 0) total else spec.sizeBytes))
                }
            }
            raf.fd.sync()
            raf.close()
            if (target.exists()) target.delete()
            if (!partial.renameTo(target)) {
                partial.inputStream().use { input -> target.outputStream().use { output -> input.copyTo(output) } }
                partial.delete()
            }
            emit(DownloadState(spec.id, target.length(), spec.sizeBytes, done = true))
        } catch (t: Throwable) {
            emit(DownloadState(spec.id, downloaded, spec.sizeBytes, error = t.message ?: "Error de descarga"))
        } finally {
            conn.disconnect()
        }
    }.flowOn(Dispatchers.IO)
}
