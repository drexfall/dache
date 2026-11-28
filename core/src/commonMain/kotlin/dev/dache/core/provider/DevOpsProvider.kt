package dev.dache.core.provider

import dev.dache.core.model.AccountInfo
import dev.dache.core.model.AccountSetting
import dev.dache.core.model.ActionInfo
import dev.dache.core.model.ActionPreview
import dev.dache.core.model.ActionRequest
import dev.dache.core.model.AlertCategory
import dev.dache.core.model.Capability
import dev.dache.core.model.ConnectedAccount
import dev.dache.core.model.ProviderIcon
import dev.dache.core.model.ProviderId
import dev.dache.core.model.ProviderSnapshot
import dev.dache.core.model.ProviderStatus
import dev.dache.core.model.ServicePage
import dev.dache.core.model.TokenCheck
import dev.dache.core.model.TokenPermission

/**
 * Common contract for every provider. Failures are returned as `Result.failure(ProviderError)`.
 * Implementations read the account's token from the TokenVault themselves.
 */
interface DevOpsProvider {
    val id: ProviderId
    val capabilities: Set<Capability>

    /** What the user fills in besides the token when connecting. */
    val accountSettings: List<AccountSetting> get() = emptyList()

    /** How an account's resources are split into pages beside its dashboard. */
    val pages: List<ServicePage> get() = ServicePage.perKind(capabilities)

    /** [settings] are the values for [accountSettings] the account will be connected with. */
    suspend fun validateCredentials(
        token: String,
        settings: Map<String, String> = emptyMap(),
    ): Result<AccountInfo>

    /**
     * The permissions [checkToken] reports on, in the same order, so they can be listed before the user has a
     * token and while it is being checked. Providers that can't tell permissions apart have none.
     */
    val tokenPermissions: List<TokenPermission> get() = emptyList()

    /**
     * Validates [token] like [validateCredentials], then checks each of [tokenPermissions]. A token the provider
     * refuses outright comes back as a [TokenCheck] that isn't accepted rather than as a failure, where the
     * provider can say which permission the refusing request needed.
     */
    suspend fun checkToken(
        token: String,
        settings: Map<String, String> = emptyMap(),
    ): Result<TokenCheck> = validateCredentials(token, settings).map { TokenCheck(it.displayName, emptyList()) }

    suspend fun fetchSnapshot(account: ConnectedAccount): Result<ProviderSnapshot>

    /**
     * Like [fetchSnapshot], leaving out what only the [pages] in [hiddenPages] show, so turning a service off
     * saves its requests. Providers that can't split their fetch get everything.
     */
    suspend fun fetchSnapshot(
        account: ConnectedAccount,
        hiddenPages: Set<String>,
    ): Result<ProviderSnapshot> = fetchSnapshot(account)

    /** Whether [fetchStatus] has a public status page to read. */
    val hasStatus: Boolean get() = false

    /** The provider's public status, read without any account's token. */
    suspend fun fetchStatus(): Result<ProviderStatus> = Result.failure(UnsupportedOperationException("no status page"))

    /** What background checks can notify about for this provider's accounts. */
    val alertCategories: List<AlertCategory> get() = emptyList()

    /** Writes this provider offers. Most offer none. */
    val actions: List<ActionInfo> get() = emptyList()

    /** The current value of each of the action's inputs on its target, to start the form from. */
    suspend fun actionDefaults(
        account: ConnectedAccount,
        request: ActionRequest,
    ): Result<Map<String, String>> = Result.success(emptyMap())

    /** What [request] would send, without sending it. */
    suspend fun previewAction(
        account: ConnectedAccount,
        request: ActionRequest,
    ): Result<ActionPreview> = Result.failure(UnsupportedOperationException("no actions"))

    suspend fun runAction(
        account: ConnectedAccount,
        request: ActionRequest,
    ): Result<Unit> = Result.failure(UnsupportedOperationException("no actions"))

    /**
     * The site whose favicon stands for this provider, e.g. `https://dash.cloudflare.com`, for an account with
     * [settings]; null when there is none to fetch. Self-hosted providers answer with the account's own server, so
     * accounts on different servers can show different icons. Icons are cached by this value.
     */
    fun iconSite(settings: Map<String, String>): String? = null

    /**
     * The favicon of [iconSite], fetched without any token or cookie. Success with null when the site has none
     * the app can use; failure when it couldn't be reached, so the fetch is retried sooner.
     */
    suspend fun fetchIcon(settings: Map<String, String>): Result<ProviderIcon?> = Result.success(null)
}
