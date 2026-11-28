package dev.dache.core.boards

import dev.dache.core.account.InMemoryProfileStore
import dev.dache.core.model.Profile
import dev.dache.core.model.Profiles
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import okio.Path.Companion.toPath
import okio.fakefilesystem.FakeFileSystem
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

@OptIn(ExperimentalCoroutinesApi::class)
class BoardRepositoryTest {
    private val testScope = TestScope()
    private val io = UnconfinedTestDispatcher(testScope.testScheduler)
    private val fileSystem = FakeFileSystem()
    private val store = FileBoardStore(fileSystem, "/data/boards".toPath(), io)
    private val work = Profile("work", "Work")
    private val profileStore = InMemoryProfileStore(Profiles(listOf(Profile.DEFAULT, work)))
    private var ids = 0
    private val backgroundDir = "/data/backgrounds".toPath()
    private val backgrounds = FileBackgroundStore(fileSystem, backgroundDir, io)

    private fun TestScope.repository() =
        BoardRepository(
            store,
            profileStore.profiles,
            CoroutineScope(backgroundScope.coroutineContext + UnconfinedTestDispatcher(testScheduler)),
            newId = { "id-${ids++}" },
            backgrounds = backgrounds,
        )

    @Test
    fun aBackgroundImageIsKeptUntilNoBoardShowsIt() =
        testScope.runTest {
            val boards = repository()
            val ops = boards.create("Ops")
            boards.update(ops.id) { it.copy(background = BoardBackground(preset = "aurora")) }

            boards.setBackgroundImage(ops.id, byteArrayOf(1, 2, 3))
            val first = assertNotNull(boards.board(ops.id)?.background)
            assertEquals(null, first.preset, "an image takes the preset's place")
            assertContentEquals(byteArrayOf(1, 2, 3), backgrounds.load(first.image!!))

            boards.setBackgroundImage(ops.id, byteArrayOf(4))
            assertNull(backgrounds.load(first.image!!), "the replaced image is deleted")
            assertEquals(1, fileSystem.list(backgroundDir).size)

            boards.delete(ops.id)
            assertEquals(emptyList(), fileSystem.list(backgroundDir), "a deleted board's image goes with it")
        }

    @Test
    fun anImageABoardThisVersionCantReadShowsIsKept() =
        testScope.runTest {
            val boards = repository()
            val ops = boards.create("Ops")
            val kept = backgrounds.save(byteArrayOf(9))
            fileSystem.write("/data/boards/from-a-newer-version.json".toPath()) {
                writeUtf8("""{"id":"x","name":"X","profileId":"default","background":{"image":"$kept"},""")
                writeUtf8(""""widgets":[{"id":"w","datapoint":"SOMETHING_NEW"}]}""")
            }

            boards.setBackgroundImage(ops.id, byteArrayOf(1))
            boards.update(ops.id) { it.copy(background = null) }

            assertContentEquals(byteArrayOf(9), backgrounds.load(kept), "still shown by a board read elsewhere")
        }

    @Test
    fun anImportedBoardKeepsOnlyABackgroundItCanShow() =
        testScope.runTest {
            val boards = repository()
            val ops = boards.create("Ops")
            boards.setBackgroundImage(ops.id, byteArrayOf(1, 2, 3))
            val here = assertNotNull(boards.board(ops.id))

            assertEquals(here.background, boards.import(here).background, "an image on this device is kept")
            val elsewhere = here.copy(background = BoardBackground(image = "00000000-0000-0000-0000-000000000000"))
            assertNull(boards.import(elsewhere).background, "another device's image isn't here to show")
            val preset = here.copy(background = BoardBackground(preset = "aurora"))
            assertEquals(preset.background, boards.import(preset).background)
        }

    @Test
    fun aWidgetsOpacityStaysInRange() {
        val widget = Widget("w", Datapoint.DEPLOYS, opacity = 0f).normalized()

        assertEquals(Widget.MIN_OPACITY, widget.opacity, "a card never disappears entirely")
        assertEquals(1f, Widget("w", Datapoint.DEPLOYS).opacity, "widgets saved before stay opaque")
    }

    @Test
    fun theImageStoreOnlyReadsIdsItMade() =
        testScope.runTest {
            fileSystem.createDirectories("/data".toPath())
            fileSystem.write("/data/secret".toPath()) { writeUtf8("x") }

            assertNull(backgrounds.load("../secret"))
        }

    @Test
    fun deletingABoardLeavesFilesThisVersionCantReadAlone() =
        testScope.runTest {
            val boards = repository()
            val ops = boards.create("Ops")
            val newer = "/data/boards/from-a-newer-version.json".toPath()
            fileSystem.write(newer) {
                // A datapoint this version doesn't have, so the file doesn't decode here.
                writeUtf8("""{"id":"x","name":"X","profileId":"default",""")
                writeUtf8(""""widgets":[{"id":"w","datapoint":"SOMETHING_NEW"}]}""")
            }

            assertTrue(boards.delete(ops.id))

            assertTrue(fileSystem.exists(newer), "a board this version can't read isn't deleted with another")
        }

    @Test
    fun boardsBelongToTheActiveProfileAndSurviveARestart() =
        testScope.runTest {
            val boards = repository()
            val ops = boards.create("  Ops  ")
            val widget = Widget(boards.newWidgetId(), Datapoint.DEPLOYS)
            val placed = Placement(6, 4, 6, 4)
            boards.update(ops.id) {
                it.withWidget(widget).copy(layouts = mapOf(Orientation.PORTRAIT to mapOf(widget.id to placed)))
            }
            val uploaded = BoardIcon(image = "iVBORw0KGgo=")
            boards.update(ops.id) { it.copy(icon = uploaded) }
            profileStore.updateProfiles { it.copy(activeId = work.id) }
            boards.create("Work board")

            assertEquals(
                listOf(BoardRepository.DEFAULT_NAME, "Work board"),
                boards.boards.value
                    .orEmpty()
                    .map { it.name },
            )

            profileStore.updateProfiles { it.copy(activeId = Profile.DEFAULT_ID) }
            val reloaded = repository()
            val (home, board) = reloaded.boards.value.orEmpty()
            assertEquals(BoardRepository.DEFAULT_NAME, home.name, "the default board isn't given again")
            assertEquals("Ops", board.name)
            assertEquals(uploaded, board.icon)
            assertEquals(Datapoint.DEPLOYS, board.widgets.single().datapoint)
            assertEquals(placed, board.layout(Orientation.PORTRAIT).getValue(widget.id))
        }

    @Test
    fun anImportedBoardIsANewBoardWithIdsOfItsOwn() =
        testScope.runTest {
            val boards = repository()
            profileStore.updateProfiles { it.copy(activeId = work.id) }
            val file =
                Board(
                    "theirs",
                    "  Shipped  ",
                    "someone-elses",
                    widgets = listOf(Widget("w", Datapoint.DEPLOYS), Widget("w", Datapoint.SITES)),
                    icon = BoardIcon(image = "not an image"),
                    layouts =
                        mapOf(
                            Orientation.PORTRAIT to
                                mapOf("w" to Placement(6, 2, 6, 4), "gone" to Placement(0, 0, 3, 2)),
                        ),
                )

            val first = boards.import(file)
            val second = boards.import(file)

            assertEquals("Shipped", first.name)
            assertEquals(work.id, first.profileId, "goes to the active profile")
            assertNull(first.icon, "an image that doesn't read is dropped")
            val widget = first.widgets.single()
            assertEquals(Datapoint.DEPLOYS, widget.datapoint, "a repeated id keeps the first")
            assertEquals(
                mapOf(widget.id to Placement(6, 2, 6, 4)),
                first.layouts[Orientation.PORTRAIT],
                "placements follow their widgets to the new ids",
            )
            assertTrue(first.id != second.id && widget.id != second.widgets.single().id, "nothing shared")
            assertEquals(
                listOf(first, second),
                boards.boards.value
                    .orEmpty()
                    .filter { it.name == "Shipped" },
            )
        }

    @Test
    fun deletingAProfileDeletesItsBoards() =
        testScope.runTest {
            val boards = repository()
            profileStore.updateProfiles { it.copy(activeId = work.id) }
            val board = boards.create("Work board")

            profileStore.updateProfiles { Profiles(listOf(Profile.DEFAULT)) }

            assertNull(boards.board(board.id))
            assertEquals(listOf(Profile.DEFAULT_ID), store.load().map { it.profileId })
        }

    @Test
    fun everyProfileStartsWithTheDefaultBoard() =
        testScope.runTest {
            val boards = repository()
            val home =
                boards.boards.value
                    .orEmpty()
                    .single()
            assertEquals(BoardRepository.DEFAULT_NAME, home.name)
            assertEquals(BoardIcon.ofSymbol(BoardIcon.HOME), home.icon)
            assertEquals(defaultBoard("x", "x", "x") { "w" }.widgets.size, home.widgets.size)
            assertEquals(2, store.load().size, "one for each profile")

            val side = Profile("side", "Side")
            profileStore.updateProfiles { it.copy(all = it.all + side, activeId = side.id) }
            assertEquals(
                listOf(BoardRepository.DEFAULT_NAME),
                boards.boards.value
                    .orEmpty()
                    .map { it.name },
            )
        }

    @Test
    fun theLastBoardCantBeDeleted() =
        testScope.runTest {
            val boards = repository()
            val home =
                boards.boards.value
                    .orEmpty()
                    .single()
            assertFalse(boards.delete(home.id))
            assertEquals(
                listOf(home.id),
                boards.boards.value
                    .orEmpty()
                    .map { it.id },
            )

            val other = boards.create("Other")
            assertTrue(boards.delete(home.id), "with another board, it can go")
            assertEquals(
                listOf(other.id),
                boards.boards.value
                    .orEmpty()
                    .map { it.id },
            )
            assertFalse(boards.delete(other.id))
        }

    @Test
    fun widgetsAreReorderedResizedAndRemoved() =
        testScope.runTest {
            val boards = repository()
            val board = boards.create("B")
            listOf(Datapoint.DEPLOYS, Datapoint.UPTIME, Datapoint.SITES).forEachIndexed { i, datapoint ->
                boards.update(board.id) { it.withWidget(Widget("w$i", datapoint)) }
            }

            fun widgets() = boards.board(board.id)!!.widgets

            val (w0, w1, w2) = widgets()
            val layout = mapOf("w0" to Placement(4, 0, 40, 2), "gone" to Placement(0, 0, 3, 2))
            boards.update(board.id) {
                it.withWidgets(listOf(w2, w0, w1), mapOf(Orientation.LANDSCAPE to layout))
            }
            assertEquals(listOf("w2", "w0", "w1"), widgets().map { it.id })
            assertEquals(
                mapOf("w0" to Placement(0, 0, BoardGrid.COLUMNS, 2)),
                boards.board(board.id)!!.layouts[Orientation.LANDSCAPE],
                "saved placements are made valid, and only kept for widgets on the board",
            )
            boards.update(board.id) { it.withoutWidget("w0") }
            assertEquals(listOf("w2", "w1"), widgets().map { it.id })
            assertEquals(emptyMap(), boards.board(board.id)!!.layouts[Orientation.LANDSCAPE])

            boards.delete(board.id)
            assertEquals(
                listOf(BoardRepository.DEFAULT_NAME),
                boards.boards.value
                    .orEmpty()
                    .map { it.name },
            )
        }
}
