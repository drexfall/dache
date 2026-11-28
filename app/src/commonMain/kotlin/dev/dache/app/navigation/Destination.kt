package dev.dache.app.navigation

import androidx.compose.runtime.saveable.Saver
import dev.dache.core.boards.Board
import dev.dache.core.model.ProviderId
import dev.dache.core.model.ResourceKind
import dev.dache.core.model.ResourceRef

/** Pages reachable from the sidebar. Every connected account is its own page. */
sealed interface Destination {
    /**
     * Where the app starts: the active profile's first board. It stands in until the boards have loaded, then
     * [keepingBoards] puts that board in its place.
     */
    data object Home : Destination

    data class Account(
        val accountId: String,
    ) : Destination

    /** The active profile: its name, accounts, boards, alerts and a way to its plugins. */
    data object EditProfile : Destination

    /** What applies on this device whatever the profile: links, app lock, recent changes. */
    data object Preferences : Destination

    /** Sharing the active profile's setup, and importing one as a new profile. */
    data object ShareProfile : Destination

    /** Which of the active profile's alerts notify, provider by provider. */
    data object Alerts : Destination

    /** The active profile's plugins, the registry and sideloading. */
    data object Plugins : Destination

    /** Whether plugin [pluginId] is on for the active profile, and which of its services it shows. */
    data class PluginSettings(
        val pluginId: String,
    ) : Destination

    /** One of an account's pages beside its dashboard, such as DNS, named by the provider's page id. */
    data class Service(
        val accountId: String,
        val pageId: String,
    ) : Destination

    /** An account's connection and what its token can do. */
    data class AccountSettings(
        val accountId: String,
    ) : Destination

    /** One resource, reached through a linked-resource chip or a row. */
    data class Resource(
        val ref: ResourceRef,
    ) : Destination

    /** A board: widgets the user arranged, the default one included. */
    data class Board(
        val boardId: String,
    ) : Destination

    /** The editor for board [boardId], opened with [widgetId] selected if given. */
    data class BoardEditor(
        val boardId: String,
        val widgetId: String? = null,
    ) : Destination
}

/**
 * The pages open, oldest first; the last one is shown. Never empty: the first entry is where the app started.
 * Going back pops the last entry, so the Android back button and Esc on desktop retrace the user's steps, and
 * the breadcrumb is the stack itself.
 */
typealias BackStack = List<Destination>

val BackStack.current: Destination get() = last()

/**
 * Opens [destination]. A page already open is gone back to instead of opened again, so loops through linked
 * resources don't pile up; one of an account's pages replaces a sibling page of the same account on top, so
 * moving between DNS and Workers doesn't bury the account under its own pages.
 */
fun BackStack.push(destination: Destination): BackStack {
    val existing = indexOf(destination)
    if (existing >= 0) return subList(0, existing + 1)
    val top = last()
    return if (destination.isSiblingOf(top)) dropLast(1) + destination else this + destination
}

/** Back to the previous page; the first page stays. */
fun BackStack.pop(): BackStack = if (size > 1) dropLast(1) else this

/**
 * Drops every page of a board not in [boards] (deleted, or another profile's) and puts the first of [boards] in
 * place of [Destination.Home]. Null or empty (not loaded) keeps the stack as it is.
 */
fun BackStack.keepingBoards(boards: List<Board>?): BackStack {
    val home = Destination.Board(boards?.firstOrNull()?.id ?: return this)
    val ids = boards.map { it.id }.toSet()
    return keepingBoardIds(ids)
        .map { if (it == Destination.Home) home else it }
        .distinct()
        .ifEmpty { listOf(home) }
}

/** Drops every page of a board not in [boardIds]; with nothing left, goes home. */
fun BackStack.keepingBoardIds(boardIds: Collection<String>): BackStack =
    filter { it.boardId == null || it.boardId in boardIds }.ifEmpty { listOf(Destination.Home) }

/** The one of these boards [destination] shows: its own, or the first for home. Not the editor's. */
fun List<Board>.shownBy(destination: Destination): Board? =
    when (destination) {
        is Destination.Board -> firstOrNull { it.id == destination.boardId }
        Destination.Home -> firstOrNull()
        else -> null
    }

/** The board this page shows or edits, if any. */
val Destination.boardId: String?
    get() =
        when (this) {
            is Destination.Board -> boardId
            is Destination.BoardEditor -> boardId
            else -> null
        }

/** Drops every page about an account that is gone, so removing an account can't leave its pages open. */
fun BackStack.keepingAccounts(accountIds: Collection<String>): BackStack =
    filter { it.accountId == null || it.accountId in accountIds }.ifEmpty { listOf(Destination.Home) }

private fun Destination.isSiblingOf(other: Destination): Boolean =
    isAccountPage && other.isAccountPage && accountId == other.accountId

/** Service pages and settings sit under their account rather than beside it. */
private val Destination.isAccountPage: Boolean
    get() = this is Destination.Service || this is Destination.AccountSettings

/** The sidebar entry to highlight: a resource page and the settings belong to their account. */
val Destination.sidebarEntry: Destination
    get() =
        when (this) {
            is Destination.Resource -> Destination.Account(ref.accountId)
            is Destination.AccountSettings -> Destination.Account(accountId)
            is Destination.BoardEditor -> Destination.Board(boardId)
            else -> this
        }

/** The account this page is about, if any. */
val Destination.accountId: String?
    get() =
        when (this) {
            is Destination.Account -> accountId
            is Destination.Service -> accountId
            is Destination.AccountSettings -> accountId
            is Destination.Resource -> ref.accountId
            Destination.Home,
            Destination.EditProfile,
            Destination.Preferences,
            Destination.ShareProfile,
            Destination.Alerts,
            Destination.Plugins,
            is Destination.PluginSettings,
            is Destination.Board,
            is Destination.BoardEditor,
            -> null
        }

/** Saves the whole stack as a flat token list, so rotation and process death restore every page. */
val BackStackSaver: Saver<BackStack, List<String>> =
    Saver(
        save = { stack -> ArrayList(stack.flatMap { it.tokens() }) },
        restore = { tokens -> runCatching { decode(tokens) }.getOrDefault(listOf(Destination.Home)) },
    )

private fun Destination.tokens(): List<String> =
    when (this) {
        Destination.Home -> listOf("home")
        Destination.EditProfile -> listOf("profile")
        Destination.Preferences -> listOf("preferences")
        Destination.ShareProfile -> listOf("share")
        Destination.Alerts -> listOf("alerts")
        Destination.Plugins -> listOf("plugins")
        is Destination.PluginSettings -> listOf("plugin", pluginId)
        is Destination.Account -> listOf("account", accountId)
        is Destination.Service -> listOf("service", accountId, pageId)
        is Destination.AccountSettings -> listOf("settings", accountId)
        is Destination.Resource -> listOf("resource", ref.providerId.id, ref.accountId, ref.kind.name, ref.nativeId)
        is Destination.Board -> listOf("board", boardId)
        is Destination.BoardEditor -> listOf("board-editor", boardId, widgetId.orEmpty())
    }

private fun decode(tokens: List<String>): BackStack {
    val rest = ArrayDeque(tokens)
    val stack = mutableListOf<Destination>()
    while (rest.isNotEmpty()) {
        val token = rest.removeFirst()
        stack += PAGES[token] ?: decodeWithArguments(token, rest)
    }
    return stack.ifEmpty { listOf(Destination.Home) }
}

/** Pages that are one token. */
private val PAGES =
    mapOf(
        "home" to Destination.Home,
        // "overview" is the page boards replaced; a stack saved before then opens home in its place.
        "overview" to Destination.Home,
        "profile" to Destination.EditProfile,
        // "accounts" was the account management page that Edit profile replaced.
        "accounts" to Destination.EditProfile,
        "preferences" to Destination.Preferences,
        "share" to Destination.ShareProfile,
        "alerts" to Destination.Alerts,
        "plugins" to Destination.Plugins,
    )

/** A page whose [token] is followed by its arguments, taken from [rest]. */
private fun decodeWithArguments(
    token: String,
    rest: ArrayDeque<String>,
): Destination =
    when (token) {
        "plugin" -> Destination.PluginSettings(rest.removeFirst())
        "account" -> Destination.Account(rest.removeFirst())
        "service" -> Destination.Service(rest.removeFirst(), rest.removeFirst())
        "settings" -> Destination.AccountSettings(rest.removeFirst())
        "board" -> Destination.Board(rest.removeFirst())
        "board-editor" -> Destination.BoardEditor(rest.removeFirst(), rest.removeFirst().ifEmpty { null })
        "resource" -> {
            val provider = ProviderId(rest.removeFirst())
            val accountId = rest.removeFirst()
            val kind = ResourceKind.valueOf(rest.removeFirst())
            Destination.Resource(ResourceRef(provider, accountId, rest.removeFirst(), kind))
        }
        else -> error("unknown page")
    }
