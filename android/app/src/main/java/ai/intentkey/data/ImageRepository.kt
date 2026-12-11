package ai.intentkey.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import java.io.File

/** Images the user made in Image Studio, kept in app storage (newest first, at most [MAX]). */
class ImageRepository(private val dir: File) {

    private val _images = MutableStateFlow<List<File>>(emptyList())
    val images: StateFlow<List<File>> = _images

    suspend fun load() = withContext(Dispatchers.IO) { _images.value = list() }

    suspend fun save(png: ByteArray): File = withContext(Dispatchers.IO) {
        dir.mkdirs()
        val file = File(dir, "intentkey-${System.currentTimeMillis()}.png")
        file.writeBytes(png)
        list().drop(MAX).forEach { it.delete() }
        _images.value = list()
        file
    }

    suspend fun delete(file: File) = withContext(Dispatchers.IO) {
        if (file.canonicalFile.parentFile == dir.canonicalFile) file.delete()
        _images.value = list()
    }

    suspend fun deleteAll() = withContext(Dispatchers.IO) {
        dir.listFiles()?.forEach { it.delete() }
        _images.value = emptyList()
    }

    private fun list(): List<File> =
        dir.listFiles { f -> f.isFile && f.name.endsWith(".png") }.orEmpty().sortedByDescending { it.lastModified() }

    companion object {
        const val MAX = 60
    }
}
