package dev.dache.core.boards

import dev.dache.core.dashboard.JsonDirectory
import dev.dache.core.model.Profiles
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okio.FileSystem
import okio.Path
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** Where boards are kept. */
interface BoardStore {
    fun load(): List<Board>

    suspend fun save(board: Board)

    suspend fun delete(id: String)

    /**
     * The text of every stored board this version can't read, such as one a newer version saved: what it refers to,
     * a background image say, is still in use.
     */
    fun unreadable(): List<String> = emptyList()

    /** Keeps boards in memory only: for tests and previews. */
    class InMemory(
        initial: List<Board> = emptyList(),
    ) : BoardStore {
        private val boards = initial.associateBy { it.id }.toMutableMap()

        override fun load(): List<Board> = boards.values.toList()

        override suspend fun save(board: Board) {
            boards[board.id] = board
        }

        override suspend fun delete(id: String) {
            boards.remove(id)
        }
    }
}

/** One JSON file per board under [dir]: `<boardId>.json`. Boards hold no token or account data, only choices. */
class FileBoardStore(
    fileSystem: FileSystem,
    dir: Path,
    io: CoroutineDispatcher = Dispatchers.IO,
) : BoardStore {
    private val files = JsonDirectory(fileSystem, dir, io)

    override fun load(): List<Board> = files.readAll(Board.serializer()).values.toList()

    override suspend fun save(board: Board) = files.write(board.id, Board.serializer(), board)

    // Only this board's file: one this version can't read (a newer version's, say) is still someone's board.
    override suspend fun delete(id: String) = files.delete(id)

    override fun unreadable(): List<String> = files.unreadable(Board.serializer())
}

/**
 * The user's boards. [boards] are the active profile's, oldest first, and null until the profiles have loaded and
 * the active one has its boards. Every profile always has at least one: a profile without any is given the
 * [defaultBoard], named by [defaultName], and its last board can't be deleted. A board of a profile that is
 * deleted goes with it. Every change is saved at once. Background images live in [backgrounds]; one no board shows
 * any more is deleted.
 */
@Suppress("TooManyFunctions")
class BoardRepository(
    private val store: BoardStore,
    private val profiles: Flow<Profiles>,
    scope: CoroutineScope,
    private val defaultName: suspend () -> String = { DEFAULT_NAME },
    private val newId: () -> String = ::randomBoardId,
    private val backgrounds: BackgroundStore = BackgroundStore.InMemory(),
) {
    // Made valid as they load, so a file edited by hand, or from a newer version, can always be drawn.
    private val all = MutableStateFlow(store.load().map { it.withWidgets(it.widgets) })
    private val lock = Mutex()

    val boards: StateFlow<List<Board>?> =
        combine(all, profiles) { boards, profiles ->
            boards.filter { it.profileId == profiles.active.id }.ifEmpty { null }
        }.stateIn(scope, SharingStarted.Eagerly, null)

    init {
        scope.launch { profiles.collect { reconcile(it) } }
    }

    /** Drops the boards of profiles that are gone and gives every profile without a board the default one. */
    private suspend fun reconcile(current: Profiles) =
        lock.withLock {
            val known = current.all.map { it.id }.toSet()
            all.value.filter { it.profileId !in known }.forEach { removeLocked(it.id) }
            val withBoards = all.value.map { it.profileId }.toSet()
            val bare = current.all.filter { it.id !in withBoards }
            if (bare.isEmpty()) return@withLock
            val name = defaultName().cleanName().ifEmpty { DEFAULT_NAME }
            bare.forEach { saveLocked(defaultBoard(newId(), name, it.id, newId)) }
        }

    fun board(id: String): Board? = all.value.firstOrNull { it.id == id }

    /** A new empty board in the active profile. */
    suspend fun create(name: String): Board {
        val board = Board(newId(), name.cleanName(), profiles.first().active.id)
        lock.withLock { saveLocked(board) }
        return board
    }

    /**
     * [board], read from a file, as a new board in the active profile. It and its widgets get new ids, so the same
     * file imported twice gives two boards that don't share any; placements follow their widgets, and an icon image
     * that doesn't read as one is dropped. A preset background comes along; an uploaded one only when its image
     * is on this device, since the file carries just its id.
     */
    suspend fun import(board: Board): Board {
        val widgets = board.widgets.distinctBy { it.id }
        val ids = widgets.associate { it.id to newId() }
        val imported =
            Board(
                id = newId(),
                name = board.name.cleanName().ifEmpty { DEFAULT_NAME },
                profileId = profiles.first().active.id,
                icon = board.icon?.takeIf { it.image == null || it.uploaded != null },
                background = board.background?.takeIf { it.image == null || backgrounds.load(it.image) != null },
            ).withWidgets(
                widgets.map { it.copy(id = ids.getValue(it.id)) },
                board.layouts.mapValues { (_, layout) ->
                    layout.entries.mapNotNull { (id, placement) -> ids[id]?.let { it to placement } }.toMap()
                },
            )
        lock.withLock { saveLocked(imported) }
        return imported
    }

    suspend fun rename(
        id: String,
        name: String,
    ) = update(id) { it.copy(name = name.cleanName()) }

    /** Applies [change] to board [id] and saves it; nothing happens if the board is gone. */
    suspend fun update(
        id: String,
        change: (Board) -> Board,
    ) = lock.withLock { updateLocked(id, change) }

    /**
     * Keeps [bytes] and shows them behind board [id], in place of its image or preset; its blur and cards stay.
     * Kept and shown under one lock, so no other change can clear the image before the board shows it.
     */
    suspend fun setBackgroundImage(
        id: String,
        bytes: ByteArray,
    ) = lock.withLock {
        val image = backgrounds.save(bytes)
        updateLocked(
            id,
        ) { it.copy(background = (it.background ?: BoardBackground()).copy(image = image, preset = null)) }
        // An image no board took (the board went meanwhile) is cleared here.
        keepShownLocked()
    }

    private suspend fun updateLocked(
        id: String,
        change: (Board) -> Board,
    ) {
        val board = all.value.firstOrNull { it.id == id } ?: return
        val changed = change(board).copy(id = board.id, profileId = board.profileId)
        all.update { boards -> boards.map { if (it.id == id) changed else it } }
        store.save(changed)
        if (changed.background?.image != board.background?.image) keepShownLocked()
    }

    /**
     * Deletes every background image no board shows: neither one loaded here, nor one stored that this version
     * can't read, whose image ids are found in its text.
     */
    private suspend fun keepShownLocked() {
        val shown = all.value.mapNotNull { it.background?.image }
        val unread = store.unreadable().flatMap { text -> IMAGE_ID.findAll(text).map { it.value } }
        backgrounds.keepOnly((shown + unread).toSet())
    }

    /** Deletes board [id] unless it's its profile's last; returns whether it was deleted. */
    suspend fun delete(id: String): Boolean =
        lock.withLock {
            val board = board(id) ?: return@withLock false
            if (all.value.none { it.profileId == board.profileId && it.id != id }) return@withLock false
            removeLocked(id)
            true
        }

    /** An id for a new widget. */
    fun newWidgetId(): String = newId()

    private suspend fun saveLocked(board: Board) {
        all.update { it + board }
        store.save(board)
    }

    private suspend fun removeLocked(id: String) {
        all.update { boards -> boards.filterNot { it.id == id } }
        store.delete(id)
        keepShownLocked()
    }

    companion object {
        /** The default board's name where no localized one is given, e.g. in tests. */
        const val DEFAULT_NAME = "Overview"

        /** What a background image's id looks like: a UUID, as [BackgroundStore] makes them. */
        private val IMAGE_ID = Regex("[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}")
    }
}

private fun String.cleanName(): String = trim().take(Board.MAX_NAME_LENGTH)

@OptIn(ExperimentalUuidApi::class)
private fun randomBoardId(): String = Uuid.random().toString()
