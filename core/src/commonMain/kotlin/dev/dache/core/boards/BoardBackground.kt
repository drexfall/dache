package dev.dache.core.boards

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import okio.FileSystem
import okio.Path
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/**
 * What a board shows behind its widgets: an [image] the user uploaded, still or animated (its id in a
 * [BackgroundStore]), or else one of the app's animated [preset]s. [blur] softens it, in dp; [cardOpacity] lets it
 * show through the widget cards, from fully opaque at 1.
 */
@Serializable
data class BoardBackground(
    val image: String? = null,
    val preset: String? = null,
    val blur: Int = 0,
    val cardOpacity: Float = 1f,
) {
    /** Within the ranges the editor offers, whatever was stored. */
    fun normalized(): BoardBackground =
        copy(blur = blur.coerceIn(0, MAX_BLUR), cardOpacity = cardOpacity.coerceIn(MIN_CARD_OPACITY, 1f))

    companion object {
        const val MAX_BLUR = 40
        const val MIN_CARD_OPACITY = 0.2f

        /** The largest image kept; animations are kept as uploaded, so this bounds them too. */
        const val MAX_IMAGE_BYTES = 12 * 1024 * 1024
    }
}

/** Uploaded background images, kept apart from the boards so saving a board doesn't rewrite them. */
@OptIn(ExperimentalUuidApi::class)
interface BackgroundStore {
    /** Keeps [bytes] and returns the id to find them by. */
    suspend fun save(bytes: ByteArray): String

    suspend fun load(id: String): ByteArray?

    /** Forgets every image not in [ids]: those no board shows any more. */
    suspend fun keepOnly(ids: Set<String>)

    /** Keeps images in memory only: for tests and previews. */
    class InMemory : BackgroundStore {
        private val images = mutableMapOf<String, ByteArray>()

        override suspend fun save(bytes: ByteArray): String = Uuid.random().toString().also { images[it] = bytes }

        override suspend fun load(id: String): ByteArray? = images[id]

        override suspend fun keepOnly(ids: Set<String>) {
            images.keys.retainAll(ids)
        }
    }
}

/** One file per image under [dir], named by its id. */
@OptIn(ExperimentalUuidApi::class)
class FileBackgroundStore(
    private val fileSystem: FileSystem,
    private val dir: Path,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) : BackgroundStore {
    override suspend fun save(bytes: ByteArray): String =
        withContext(io) {
            val id = Uuid.random().toString()
            fileSystem.createDirectories(dir)
            fileSystem.write(dir / id) { write(bytes) }
            id
        }

    override suspend fun load(id: String): ByteArray? =
        withContext(io) {
            // Ids are made here; anything else (a path, say) names no file.
            val file = dir / id
            if (!ID.matches(id) || !fileSystem.exists(file)) null else fileSystem.read(file) { readByteArray() }
        }

    override suspend fun keepOnly(ids: Set<String>) =
        withContext(io) {
            if (!fileSystem.exists(dir)) return@withContext
            fileSystem.list(dir).filter { it.name !in ids }.forEach { fileSystem.delete(it) }
        }

    private companion object {
        val ID = Regex("[0-9a-f-]{36}")
    }
}
