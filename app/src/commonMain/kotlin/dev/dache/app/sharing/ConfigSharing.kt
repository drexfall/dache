package dev.dache.app.sharing

import dev.dache.core.account.AccountRepository
import dev.dache.core.account.tokenKey
import dev.dache.core.alerts.AlertStore
import dev.dache.core.boards.BackgroundStore
import dev.dache.core.boards.BoardRepository
import dev.dache.core.model.Profile
import dev.dache.core.model.ProviderIcon
import dev.dache.core.model.ProviderId
import dev.dache.core.security.TokenVault
import dev.dache.plugin.registry.PluginManager
import kotlinx.coroutines.flow.first
import kotlin.io.encoding.Base64

/** What an import made, and what it couldn't finish on its own. */
data class ImportResult(
    val profile: Profile,
    /** Accounts that came without a token, or whose token the provider refused: they need one entered. */
    val needsToken: List<SharedAccount>,
    /** Plugins the setup used that aren't installed here; the user installs them, so they're checked as usual. */
    val pluginsToInstall: List<String>,
)

/**
 * Turns the active profile into a [ProfileConfig] and back. An import always makes a new profile, so it can't
 * overwrite anything, and switches to it.
 */
class ConfigSharing(
    private val accounts: AccountRepository,
    private val vault: TokenVault,
    private val boards: BoardRepository,
    private val backgrounds: BackgroundStore,
    private val plugins: PluginManager,
    private val alerts: AlertStore,
) {
    /** The active profile's setup; with [includeTokens], each account's token too, for the nearby transfer only. */
    suspend fun export(includeTokens: Boolean): ProfileConfig {
        val profiles = accounts.profiles.first()
        val profile = profiles.active
        val own = accounts.accounts.first().filter { it.profileId == profile.id }
        return ProfileConfig(
            name = profile.name,
            picture = profile.picture,
            boards =
                boards.boards.first { it != null }.orEmpty().map { board ->
                    SharedBoard(
                        name = board.name,
                        widgets = board.widgets,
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
                    installed =
                        plugins.plugins.value
                            .map { it.id }
                            .filter { it !in plugins.bundledIds },
                ),
            alerts = alerts.alertSettings.first(),
        )
    }

    /** Makes a new profile from [config] and switches to it. */
    suspend fun import(config: ProfileConfig): ImportResult {
        val taken =
            accounts.profiles
                .first()
                .all
                .map { it.name }
                .toSet()
        val name = uniqueName(config.name.ifBlank { DEFAULT_NAME }, taken)
        val profile = checkNotNull(accounts.createProfile(name)) { "The setup has no usable name." }
        config.picture
            ?.let { runCatching { Base64.decode(it) }.getOrNull() }
            ?.let(ProviderIcon::of)
            ?.let { accounts.setProfilePicture(profile.id, it) }
        alerts.setAlertSettings(config.alerts)
        config.plugins.off.forEach { plugins.choices.setOn(it, false) }
        config.plugins.hiddenPages.forEach { (plugin, pages) ->
            pages.forEach { plugins.choices.setPageShown(plugin, it, false) }
        }
        importBoards(config.boards)

        val needsToken =
            config.accounts.filter { shared ->
                val token = shared.token ?: return@filter true
                accounts.connect(ProviderId(shared.provider), token, shared.settings, profile.id).isFailure
            }
        val installed =
            plugins.plugins.value
                .map { it.id }
                .toSet()
        return ImportResult(
            profile = profile,
            needsToken = needsToken.map { it.copy(token = null) },
            pluginsToInstall = config.plugins.installed.filter { it !in installed },
        )
    }

    /** [shared] as the active profile's boards, in place of the default board it was given. */
    private suspend fun importBoards(shared: List<SharedBoard>) {
        if (shared.isEmpty()) return
        val created =
            shared.map { board ->
                val made = boards.create(board.name)
                boards.update(made.id) {
                    it.copy(
                        widgets = board.widgets,
                        icon = board.icon,
                        background = board.background?.copy(image = null),
                    )
                }
                board.backgroundImage
                    ?.let { runCatching { Base64.decode(it) }.getOrNull() }
                    ?.let { boards.setBackgroundImage(made.id, it) }
                made.id
            }
        // The new profile was given a default board; once ours are in, it goes.
        val current = boards.boards.first { list -> list != null && created.all { id -> list.any { it.id == id } } }
        current.orEmpty().filter { it.id !in created }.forEach { boards.delete(it.id) }
    }

    private companion object {
        const val DEFAULT_NAME = "Shared"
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
