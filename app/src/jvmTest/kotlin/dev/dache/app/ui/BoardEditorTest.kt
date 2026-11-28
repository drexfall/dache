package dev.dache.app.ui

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.rightClick
import dev.dache.app.boards.BoardActions
import dev.dache.app.boards.BoardEditorScreen
import dev.dache.app.boards.Layout
import dev.dache.app.navigation.AppNavigator
import dev.dache.app.navigation.LocalAppNavigator
import dev.dache.core.boards.Board
import dev.dache.core.boards.BoardBackground
import dev.dache.core.boards.BoardIcon
import dev.dache.core.boards.Datapoint
import dev.dache.core.boards.Orientation
import dev.dache.core.boards.Placement
import dev.dache.core.boards.Widget
import dev.dache.core.boards.WidgetChart
import dev.dache.core.dashboard.AccountResult
import dev.dache.core.dashboard.DashboardState
import dev.dache.core.model.ConnectedAccount
import dev.dache.core.model.DeployStatus
import dev.dache.core.model.Deployment
import dev.dache.core.model.ProviderId
import dev.dache.core.model.ProviderSnapshot
import dev.dache.core.model.ResourceRef
import dev.dache.core.model.Site
import org.junit.Rule
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Clock

@OptIn(ExperimentalTestApi::class)
class BoardEditorTest {
    @get:Rule
    val rule = createComposeRule()

    private val account = ConnectedAccount("n1", ProviderId.NETLIFY, "acme")
    private val state =
        DashboardState(
            accounts = listOf(account),
            results =
                listOf(
                    AccountResult(
                        account,
                        ProviderSnapshot(
                            sites =
                                listOf(
                                    Site(
                                        account.providerId,
                                        account.id,
                                        "s1",
                                        "https://x",
                                        "shop",
                                        "https://shop.example.app",
                                        emptyList(),
                                        null,
                                        listOf(
                                            Deployment(
                                                "d1",
                                                "https://x",
                                                DeployStatus.FAILED,
                                                "main",
                                                null,
                                                Clock.System.now(),
                                                9,
                                            ),
                                        ),
                                    ),
                                ),
                        ),
                        error = null,
                    ),
                ),
            lastUpdated = Clock.System.now(),
        )

    /** Remembers every save, the way the repository would apply it. */
    private class Harness : BoardActions {
        var saved: List<Widget>? = null
        var layouts: Map<Orientation, Layout> = emptyMap()
        var name: String? = null
        private var ids = 0

        override fun rename(name: String) {
            this.name = name
        }

        var savedIcon: BoardIcon? = null

        override fun setIcon(icon: BoardIcon) {
            savedIcon = icon
        }

        override fun delete() = Unit

        override fun saveWidgets(
            widgets: List<Widget>,
            layouts: Map<Orientation, Layout>,
        ) {
            saved = widgets
            this.layouts = layouts
        }

        override fun newWidgetId() = "new-${ids++}"

        fun order() = saved.orEmpty().map { it.id }

        /** Where widget [id] was last saved in the landscape layout, the one a test window shows. */
        fun placed(id: String) = layouts.getValue(Orientation.LANDSCAPE).getValue(id)
    }

    private val alpha = Widget("a", Datapoint.DEPLOYS, WidgetChart.STAT, title = "Alpha")
    private val beta = Widget("b", Datapoint.FAILED_DEPLOYS, WidgetChart.STAT, title = "Beta")

    /** Where Alpha, a stat added first, starts in landscape: a quarter of the width, two rows. */
    private val alphaSize = Placement(0, 0, 3, 2)

    private fun show(
        widgets: List<Widget>,
        selected: String? = null,
        background: BoardBackground? = null,
    ): Harness {
        val harness = Harness()
        rule.setContent {
            TestHost {
                CompositionLocalProvider(LocalAppNavigator provides NoNavigation) {
                    BoardEditorScreen(
                        Board("b", "Ops", "default", widgets, background = background),
                        state,
                        harness,
                        selected,
                        onClose = {},
                    )
                }
            }
        }
        return harness
    }

    /** Nothing in the editor should navigate; a list row pressed there selects its widget. */
    private object NoNavigation : AppNavigator {
        override fun openAccount(accountId: String) = error("the editor opened an account")

        override fun openResource(ref: ResourceRef) = error("the editor opened a resource")

        override fun openEditProfile() = error("the editor opened the profile")
    }

    private fun SemanticsNodeInteraction.bounds(): Rect = fetchSemanticsNode().boundsInRoot

    @Test
    fun tappingALibraryWidgetAddsAndSelectsIt() {
        val harness = show(emptyList())
        rule.onNodeWithText("Board").assertExists()

        // The library scrolls, and how much fits depends on the machine's fonts: bring the tile into view first.
        rule.onNodeWithContentDescription("Add Failing sites as List").performScrollTo().performClick()
        rule.waitForIdle()

        val widget = harness.saved.orEmpty().single()
        assertEquals(Datapoint.FAILING_SITES, widget.datapoint)
        assertEquals(WidgetChart.LIST, widget.chart)
        // Live on the canvas, and selected, so its properties are showing.
        rule.onNodeWithText("shop").assertExists().performClick()
        rule.onNodeWithContentDescription("Failing sites").assertIsSelected()
        rule.onNodeWithText("Show as").assertExists()
    }

    @Test
    fun saveClosesTheEditorAndDownloadIsOffered() {
        var closed = false
        rule.setContent {
            TestHost {
                CompositionLocalProvider(LocalAppNavigator provides NoNavigation) {
                    BoardEditorScreen(Board("b", "Ops", "default"), state, Harness(), null, onClose = { closed = true })
                }
            }
        }

        rule.onNodeWithContentDescription("Download board as JSON").assertExists()
        rule.onNodeWithContentDescription("Save and close").performClick()
        rule.waitForIdle()
        assertTrue(closed)
    }

    @Test
    fun theLibrarySearchesNamesChartsAndSections() {
        show(emptyList())
        // The search box is found by what it shows: its placeholder, then whatever was typed.
        var shown = "Search widgets"
        val search = { text: String ->
            rule.onNode(hasSetTextAction() and hasText(shown)).performTextReplacement(text)
            shown = text
        }

        search("uptime")
        rule.onNodeWithContentDescription("Add Uptime as Uptime strip").assertExists()
        rule.onNodeWithContentDescription("Add Deploys as Bars").assertDoesNotExist()

        search("cost number")
        rule.onNodeWithContentDescription("Add Daily cost as Number").assertExists()
        rule.onNodeWithContentDescription("Add Daily cost as Bars").assertDoesNotExist()

        search("nothing like this")
        rule.onNodeWithText("No widgets match “nothing like this”.").assertExists()

        rule.onNodeWithContentDescription("Clear search").performClick()
        rule.onNodeWithContentDescription("Add Deploys as Bars").assertExists()
    }

    @Test
    fun aLibrarySectionFoldsAway() {
        show(emptyList())

        rule.onNodeWithText("Delivery").performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Add Deploys as Bars").assertDoesNotExist()
        rule.onNodeWithContentDescription("Add Uptime as Uptime strip").assertExists()

        rule.onNodeWithText("Delivery").performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("Add Deploys as Bars").assertExists()
    }

    @Test
    fun withNothingSelectedTheBoardsIconCanBeChanged() {
        val harness = show(listOf(alpha))

        rule.onNodeWithContentDescription("List").assertIsSelected()
        rule.onNodeWithContentDescription("Star").performClick()
        rule.waitForIdle()
        assertEquals(BoardIcon.ofSymbol("star"), harness.savedIcon)
    }

    @Test
    fun aWidgetTitleTakesASpaceTypedBeforeTheNextWord() {
        val harness = show(listOf(alpha), selected = "a")
        val field = rule.onNode(hasSetTextAction() and hasText("Alpha"))

        // One key at a time, as a person types: the space has to survive until the next letter comes.
        field.performScrollTo().performTextReplacement("Alpha ")
        rule.onNode(hasSetTextAction() and hasText("Alpha ")).performTextInput("x")
        rule.waitForIdle()

        assertEquals(
            "Alpha x",
            harness.saved
                .orEmpty()
                .single()
                .title,
        )
    }

    @Test
    fun aBoardNameTypedWhileTheSaveLagsIsKept() {
        val harness = show(emptyList())

        rule.onNode(hasSetTextAction() and hasText("Ops")).performScrollTo().performTextReplacement("Ops team")
        rule.waitForIdle()

        rule.onNode(hasSetTextAction() and hasText("Ops team")).assertExists()
        assertEquals("Ops team", harness.name)
    }

    @Test
    fun propertiesChangeTheSelectedWidget() {
        val harness = show(listOf(alpha, beta), selected = "a")
        // The properties pane scrolls, and how much of it fits depends on the fonts the machine has: scroll to each
        // control first, or a click on one below the fold lands on nothing.

        rule.onNodeWithContentDescription("Move Alpha left").performScrollTo().assertIsNotEnabled()
        rule.onNodeWithText("Bars").performScrollTo().performClick()
        rule.onNodeWithContentDescription("Make Alpha wider").performScrollTo().performClick()
        rule.onNodeWithContentDescription("Make Alpha taller").performScrollTo().performClick()
        rule.onNodeWithText("30 days").performScrollTo().performClick()
        rule.onNodeWithText("All Netlify accounts").performScrollTo().performClick()
        rule.waitForIdle()

        val changed = harness.saved.orEmpty().first { it.id == "a" }
        assertEquals(WidgetChart.BARS, changed.chart)
        assertEquals(30, changed.days)
        assertEquals("netlify", changed.scope.providerId)
        assertEquals(
            Placement(0, 0, 7, 5),
            harness.placed("a"),
            "a bar chart's 6 by 4, then a column wider and a row taller",
        )
        assertTrue(harness.placed("b").row >= 5, "Beta moved down out of the way")

        rule.onNodeWithContentDescription("Move Alpha right").performScrollTo().performClick()
        rule.onNodeWithContentDescription("Move Alpha down").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(Placement(1, 1, 7, 5), harness.placed("a"))

        rule.onNodeWithContentDescription("Remove Alpha").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(listOf("b"), harness.order())
        rule.onNodeWithText("Board").assertExists()
    }

    @Test
    fun aLibraryWidgetDraggedWithTheMouseLandsWhereItsDropped() {
        val harness = show(listOf(alpha, beta))
        // In view first: with some fonts the tile sits below the fold, where a press lands on nothing.
        val tile = rule.onNodeWithContentDescription("Add Sites as List").performScrollTo().bounds()
        val target = rule.onNodeWithContentDescription("Beta").bounds()

        rule.onRoot().performMouseInput {
            moveTo(tile.center)
            press()
            moveTo(tile.center + Offset(40f, 0f))
            moveTo(target.center)
            release()
        }
        rule.waitForIdle()

        val added = harness.saved.orEmpty().single { it.id == "new-0" }
        assertEquals(Datapoint.SITES, added.datapoint)
        val placed = harness.placed("new-0")
        assertTrue(placed.overlaps(Placement(3, 0, 3, 2)), "dropped where Beta was: $placed")
        assertTrue(placed.column > 0, "and not pulled back to the left edge")
        val layout =
            harness.layouts
                .getValue(Orientation.LANDSCAPE)
                .values
                .toList()
        assertTrue(layout.indices.all { i -> (0 until i).none { layout[it].overlaps(layout[i]) } }, "no overlaps")
        assertTrue("new-0" in harness.layouts.getValue(Orientation.PORTRAIT), "it has a spot either way up")
    }

    @Test
    fun aLongPressDragsAWidgetToANewPlace() {
        val harness = show(listOf(alpha, beta))
        val from = rule.onNodeWithContentDescription("Alpha").bounds()
        val to = rule.onNodeWithContentDescription("Beta").bounds()

        rule.onRoot().performTouchInput {
            down(from.center)
            advanceEventTime(viewConfiguration.longPressTimeoutMillis + 100)
            moveTo(from.center + Offset(10f, 0f))
            moveTo(to.center)
            up()
        }
        rule.waitForIdle()

        assertEquals(Placement(3, 0, 3, 2), harness.placed("a"), "where Beta was")
        assertEquals(Placement(3, 2, 3, 2), harness.placed("b"), "Beta moved down below it")
    }

    @Test
    fun aWidgetDraggedOntoAnEmptyCellStaysThere() {
        val harness = show(listOf(alpha))
        val from = rule.onNodeWithContentDescription("Alpha").bounds()
        // Two widget-widths right and one widget-height down: empty grid, nothing before it to snap back to.
        val to = from.center + Offset(from.width * 2.2f, from.height * 1.6f)

        rule.onRoot().performMouseInput {
            moveTo(from.center)
            press()
            moveTo(from.center + Offset(40f, 0f))
            moveTo(to)
            release()
        }
        rule.waitForIdle()

        val placed = harness.placed("a")
        assertTrue(placed.column >= 5, "right where it was dropped, not back at the left: $placed")
        assertTrue(placed.row >= 2, "and below the top row: $placed")
    }

    @Test
    fun theSelectedWidgetsEdgeHandleResizesIt() {
        val harness = show(listOf(alpha, beta), selected = "a")
        val widget = rule.onNodeWithContentDescription("Alpha").bounds()
        val edge = Offset(widget.right, widget.center.y)

        rule.onRoot().performMouseInput {
            moveTo(edge)
            press()
            moveTo(edge + Offset(widget.width / 2, 0f))
            moveTo(edge + Offset(widget.width * 1.1f, widget.height * 1.2f))
            release()
        }
        rule.waitForIdle()

        val resized = harness.placed("a")
        assertTrue(resized.span > alphaSize.span, "wider: $resized")
        assertEquals(alphaSize.height, resized.height, "the right edge only changes the width")
    }

    @Test
    fun rightClickingAWidgetSelectsItAndOffersItsMenu() {
        val harness = show(listOf(alpha, beta))

        fun choose(
            widget: String,
            entry: String,
        ) {
            rule.onNodeWithContentDescription(widget).performMouseInput { rightClick() }
            rule.onNodeWithText(entry).performClick()
            rule.waitForIdle()
        }

        rule.onNodeWithContentDescription("Beta").performMouseInput { rightClick() }
        rule.onNodeWithContentDescription("Beta").assertIsSelected()
        rule.onNodeWithText("Duplicate").performClick()
        rule.waitForIdle()
        assertEquals(listOf("a", "b", "new-0"), harness.order())
        assertTrue(harness.placed("new-0").let { copy -> listOf("a", "b").none { harness.placed(it).overlaps(copy) } })

        choose("Alpha", "Remove widget")
        assertEquals(listOf("b", "new-0"), harness.order())
    }

    @Test
    fun overABackgroundAWidgetCanBeFrosted() {
        val harness = show(listOf(alpha), selected = "a", background = BoardBackground(preset = "ocean"))

        rule.onNodeWithText("Frosted background").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(
            true,
            harness.saved
                .orEmpty()
                .single()
                .frosted,
        )
    }

    @Test
    fun withoutABackgroundThereIsNothingToFrost() {
        show(listOf(alpha), selected = "a")
        rule.onNodeWithText("Frosted background").assertDoesNotExist()
    }
}
