package dev.dache.app.sharing

import dev.dache.app.boards.BACKGROUND_FORMATS
import dev.dache.core.account.AccountRepository
import dev.dache.core.account.tokenKey
import dev.dache.core.alerts.AlertStore
import dev.dache.core.boards.BackgroundStore
import dev.dache.core.boards.BoardBackground
import dev.dache.core.boards.BoardRepository
import dev.dache.core.model.ConnectedAccount
import dev.dache.core.model.IconFormat
import dev.dache.core.model.Profile
import dev.dache.core.model.ProviderIcon
import dev.dache.core.model.ProviderId
import dev.dache.core.security.TokenVault
import dev.dache.plugin.api.SelfHostedSpec
import dev.dache.plugin.registry.PluginManager
import kotlinx.coroutines.flow.first
import kotlin.io.encoding.Base64

/** Where an imported setup goes. */
sealed interface ImportTarget {
    /** A new profile, named as the setup's was on the other device ("Work 2" when "Work" is taken here). */
    data object NewProfile : ImportTarget

    /** Into profile [profileId], which keeps its name and picture; [mode] says what happens to what it has. */
    data class Existing(
        val profileId: String,
        val mode: MergeMode,
    ) : ImportTarget
}

enum class MergeMode {
    /**
     * Keeps everything the profile has and adds what only the setup has: boards with names it doesn't have, and
     * accounts it doesn't have. Its plugin choices and alerts stay as they are.
     */
    COMBINE,

    /**
     * Makes the profile's contents the setup's: its boards are replaced, accounts the setup doesn't have are
     * removed with their tokens, and plugin choices and alerts become the setup's. Accounts both have keep their
     * token here.
     */
    REPLACE,
}

/** What an import made, and what it couldn't finish on its own. */
data class ImportResult(
    /** The profile the setup went into, new or existing. */
    val profile: Profile,
    /** Accounts that came without a token, or whose token the provider refused: they need one entered. */
    val needsToken: List<SharedAccount>,
    /**
     * Plugins the setup used that aren't installed here, its accounts' included; the user installs them, so they're
     * checked as usual.
     */
    val pluginsToInstall: List<String>,
)

/**
 * Turns the active profile into a [ProfileConfig] and back. An import goes into a new profile, or into an existing
 * one as an [ImportTarget] says, and switches to it. [defaultName] is what a profile without a name of its own is
 * shown as, so a setup carries the name the other device saw.
 */
@Suppress("TooManyFunctions")
class ConfigSharing(
    private val accounts: AccountRepository,
    private val vault: TokenVault,
    private val boards: BoardRepository,
    private val backgrounds: BackgroundStore,
    private val plugins: PluginManager,
    private val alerts: AlertStore,
    private val defaultName: suspend () -> String = { DEFAULT_NAME },
) {
    /** The active profile's setup; with [includeTokens], each account's token too, for the nearby transfer only. */
    suspend fun export(includeTokens: Boolean): ProfileConfig {
        val profiles = accounts.profiles.first()
        val profile = profiles.active
        val own = accounts.accounts.first().filter { it.profileId == profile.id }
        return ProfileConfig(
            name = profile.name.ifBlank { defaultName() },
            picture = profile.picture,
            boards =
                boards.boards.first { it != null }.orEmpty().map { board ->
                    SharedBoard(
                        name = board.name,
                        widgets = board.widgets,
                        layouts = board.layouts,
                        icon = board.icon,
                        background = board.background,
                        backgroundImage =
                            board.background
                                ?.image
                                ?.let { backgrounds.load(it) }
                                ?.let(Base64::encode),
                    )
                },
            accounts =
                own.map { account ->
                    SharedAccount(
                        provider = account.providerId.id,
                        displayName = account.displayName,
                        settings = account.settings,
                        token = if (includeTokens) vault.get(account.tokenKey()) else null,
                    )
                },
            plugins =
                SharedPlugins(
                    off = plugins.choices.off.first(),
                    hiddenPages = plugins.choices.hiddenPages.first(),
                    installed = plugins.plugins.value.map { it.id },
                ),
            alerts = alerts.alertSettings.first(),
        )
    }

    /** Puts [config] where [target] says and switches to that profile. */
    suspend fun import(
        config: ProfileConfig,
        target: ImportTarget = ImportTarget.NewProfile,
    ): ImportResult {
        // A setup may come from anyone. A certificate it pinned would have this device trust that server's
        // certificate unasked, so the user confirms each one here instead.
        val safe = config.copy(accounts = config.accounts.map { it.copy(settings = it.settings.withoutPins()) })
        return when (target) {
            ImportTarget.NewProfile -> importAsNew(safe)
            is ImportTarget.Existing -> importInto(safe, target.profileId, target.mode)
        }
    }

    private suspend fun importAsNew(config: ProfileConfig): ImportResult {
        val taken =
            accounts.profiles
                .first()
                .all
                .map { it.name.ifBlank { defaultName() } }
                .toSet()
        val name = uniqueName(config.name.ifBlank { defaultName() }, taken)
        val profile = checkNotNull(accounts.createProfile(name)) { "The setup has no usable name." }
        config.picture
            ?.let { runCatching { Base64.decode(it) }.getOrNull() }
            ?.let(ProviderIcon::of)
            ?.let { accounts.setProfilePicture(profile.id, it) }
        alerts.setAlertSettings(config.alerts)
        setPluginChoices(config.plugins)
        replaceBoards(config.boards)
        return finish(profile, config, connectAccounts(config.accounts, profile.id))
    }

    private suspend fun importInto(
        config: ProfileConfig,
        profileId: String,
        mode: MergeMode,
    ): ImportResult {
        val profile =
            accounts.profiles
                .first()
                .all
                .firstOrNull { it.id == profileId }
        checkNotNull(profile) { "That profile is gone." }
        accounts.switchProfile(profile.id)
        val own = accounts.accounts.first().filter { it.profileId == profile.id }
        val pairs = pairAccounts(own, config.accounts)
        val missing = config.accounts.filterIndexed { index, _ -> index !in pairs }
        when (mode) {
            MergeMode.COMBINE -> {
                // The board list follows the switch a moment later; wait for this profile's.
                val names =
                    boards.boards
                        .first { list -> list != null && list.all { it.profileId == profile.id } }
                        .orEmpty()
                        .map { it.name }
                        .toSet()
                config.boards.filter { it.name !in names }.forEach { addBoard(it) }
            }
            MergeMode.REPLACE -> {
                own.filter { account -> account !in pairs.values }.forEach { accounts.remove(it) }
                alerts.setAlertSettings(config.alerts)
                setPluginChoices(config.plugins)
                replaceBoards(config.boards)
            }
        }
        return finish(profile, config, connectAccounts(missing, profile.id))
    }

    /** Connects each of [shared] that came with a working token; returns the ones that still need one. */
    private suspend fun connectAccounts(
        shared: List<SharedAccount>,
        profileId: String,
    ): List<SharedAccount> =
        shared.filter { account ->
            val token = account.token ?: return@filter true
            accounts.connect(ProviderId(account.provider), token, account.settings, profileId).isFailure
        }

    private fun finish(
        profile: Profile,
        config: ProfileConfig,
        needsToken: List<SharedAccount>,
    ): ImportResult {
        val installed =
            plugins.plugins.value
                .map { it.id }
                .toSet()
        return ImportResult(
            profile = profile,
            needsToken = needsToken.map { it.copy(token = null) },
            // A setup from before the app stopped shipping plugins lists only the extra ones; its accounts name
            // the rest.
            pluginsToInstall =
                (config.plugins.installed + config.accounts.map { it.provider }).distinct().filter {
                    it !in
                        installed
                },
        )
    }

    /** The active profile's plugins turned off and pages hidden exactly as [shared] has them. */
    private suspend fun setPluginChoices(shared: SharedPlugins) {
        val choices = plugins.choices
        val off = choices.off.first()
        (off - shared.off).forEach { choices.setOn(it, true) }
        (shared.off - off).forEach { choices.setOn(it, false) }
        val hidden = choices.hiddenPages.first()
        hidden.forEach { (plugin, pages) ->
            (pages - shared.hiddenPages[plugin].orEmpty()).forEach { choices.setPageShown(plugin, it, true) }
        }
        shared.hiddenPages.forEach { (plugin, pages) ->
            (pages - hidden[plugin].orEmpty()).forEach { choices.setPageShown(plugin, it, false) }
        }
    }

    /**
     * Which of [own] is each of [shared], by index: the same provider, name and settings, a pinned certificate
     * aside. Each account here is the match of one shared account at most, so two with the same name are told
     * apart by their settings, and a duplicate here isn't kept as the match of another's.
     */
    private fun pairAccounts(
        own: List<ConnectedAccount>,
        shared: List<SharedAccount>,
    ): Map<Int, ConnectedAccount> {
        val free = own.toMutableList()
        return shared
            .mapIndexedNotNull { index, account ->
                free.firstOrNull { it.matches(account) }?.let { match ->
                    free.remove(match)
                    index to match
                }
            }.toMap()
    }

    private fun ConnectedAccount.matches(shared: SharedAccount) =
        providerId.id == shared.provider &&
            displayName == shared.displayName &&
            settings.withoutPins() == shared.settings.withoutPins()

    /** [shared] as the active profile's boards, in place of the ones it had, or the default one it was given. */
    private suspend fun replaceBoards(shared: List<SharedBoard>) {
        if (shared.isEmpty()) return
        val created = shared.map { addBoard(it) }
        // Once ours are in, the rest go; a profile always keeps a board, so not before.
        val current = boards.boards.first { list -> list != null && created.all { id -> list.any { it.id == id } } }
        current.orEmpty().filter { it.id !in created }.forEach { boards.delete(it.id) }
    }

    /** [board] added to the active profile; returns its id. */
    private suspend fun addBoard(board: SharedBoard): String {
        val made = boards.create(board.name)
        boards.update(made.id) {
            it.withWidgets(board.widgets, board.layouts).copy(
                icon = board.icon,
                background = board.background?.copy(image = null),
            )
        }
        // The same checks as picking a file: a setup from someone else could hold anything here.
        board.backgroundImage
            ?.takeIf { it.length <= MAX_IMAGE_TEXT }
            ?.let { runCatching { Base64.decode(it) }.getOrNull() }
            ?.takeIf { it.size <= BoardBackground.MAX_IMAGE_BYTES && IconFormat.sniff(it) in BACKGROUND_FORMATS }
            ?.let { boards.setBackgroundImage(made.id, it) }
        return made.id
    }

    private companion object {
        const val DEFAULT_NAME = "Default"

        // Base64 of the largest image a board takes.
        const val MAX_IMAGE_TEXT = (BoardBackground.MAX_IMAGE_BYTES + 2) / 3 * 4
    }
}

/** [name], or "[name] 2", "[name] 3" and so on, whichever no profile in [taken] has. */
internal fun uniqueName(
    name: String,
    taken: Set<String>,
): String {
    if (name !in taken) return name
    var number = 2
    while ("$name $number" in taken) number++
    return "$name $number"
}

/** These account settings without a pinned server certificate, which only the user may decide to trust. */
internal fun Map<String, String>.withoutPins(): Map<String, String> = this - SelfHostedSpec.CERTIFICATE_SETTING
