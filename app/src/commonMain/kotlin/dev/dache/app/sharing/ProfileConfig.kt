package dev.dache.app.sharing

import dev.dache.core.alerts.AlertSettings
import dev.dache.core.boards.BoardBackground
import dev.dache.core.boards.BoardIcon
import dev.dache.core.boards.Orientation
import dev.dache.core.boards.Placement
import dev.dache.core.boards.Widget
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlin.io.encoding.Base64

/**
 * One profile's setup, as shared between devices: what it's called and looks like, its boards, which plugins and
 * services it uses, its alerts, and its accounts. Holds no token unless [SharedAccount.token] was asked for, which
 * only the encrypted nearby transfer does. [format] says which version wrote it; a newer one is refused.
 */
@Serializable
data class ProfileConfig(
    val format: Int = FORMAT,
    val name: String,
    val picture: String? = null,
    val boards: List<SharedBoard> = emptyList(),
    val accounts: List<SharedAccount> = emptyList(),
    val plugins: SharedPlugins = SharedPlugins(),
    val alerts: AlertSettings = AlertSettings(),
) {
    /** This setup without anything that makes it large: uploaded background images. Small enough for a QR code. */
    fun withoutImages(): ProfileConfig =
        copy(boards = boards.map { it.copy(backgroundImage = null, background = it.background?.copy(image = null)) })

    /** This setup without tokens, whatever it had. */
    fun withoutTokens(): ProfileConfig = copy(accounts = accounts.map { it.copy(token = null) })

    companion object {
        const val FORMAT = 1
    }
}

/**
 * A board without its ids, which the receiving device makes its own; [backgroundImage] is base64. [layouts] are
 * the placements the board saved, by widget id; the other device places the rest just as this one does.
 */
@Serializable
data class SharedBoard(
    val name: String,
    val widgets: List<Widget> = emptyList(),
    val layouts: Map<Orientation, Map<String, Placement>> = emptyMap(),
    val icon: BoardIcon? = null,
    val background: BoardBackground? = null,
    val backgroundImage: String? = null,
)

/** An account as the other device should connect it: the provider, its settings, and only maybe its token. */
@Serializable
data class SharedAccount(
    val provider: String,
    val displayName: String,
    val settings: Map<String, String> = emptyMap(),
    val token: String? = null,
)

/**
 * The plugins a profile turned [off] and the services it hides, by plugin id, and the plugins it installed beyond
 * the built-in ones, by id. Those aren't installed on import: the user installs them, so they're checked as usual.
 */
@Serializable
data class SharedPlugins(
    val off: Set<String> = emptySet(),
    val hiddenPages: Map<String, Set<String>> = emptyMap(),
    val installed: List<String> = emptyList(),
)

/** A [ProfileConfig] as JSON for a file, or as compact text for a QR code or link. */
object ProfileConfigCodec {
    private val json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = false
            prettyPrint = false
        }
    private val base64 = Base64.UrlSafe.withPadding(Base64.PaddingOption.ABSENT)

    /** What text starts with when it's a shared setup, so a scan of anything else is told apart at once. */
    const val PREFIX = "DACHE1:"

    fun toJson(config: ProfileConfig): String = json.encodeToString(ProfileConfig.serializer(), config)

    /** [text] as a setup; fails on anything else, and on a format newer than this version reads. */
    fun fromJson(text: String): Result<ProfileConfig> =
        runCatching { json.decodeFromString(ProfileConfig.serializer(), text) }.mapCatching {
            require(it.format <= ProfileConfig.FORMAT) { "This setup was made by a newer version of Dache." }
            it
        }

    /** Compressed and base64url, behind [PREFIX]: what a QR code or link carries. */
    fun toText(config: ProfileConfig): String = PREFIX + base64.encode(deflate(toJson(config).encodeToByteArray()))

    fun fromText(text: String): Result<ProfileConfig> =
        runCatching {
            val body = text.trim()
            require(body.startsWith(PREFIX)) { "That isn't a Dache setup." }
            inflate(base64.decode(body.removePrefix(PREFIX)), MAX_SETUP_BYTES).decodeToString()
        }.mapCatching { fromJson(it).getOrThrow() }

    /** No real setup comes near this; a crafted one that would can't fill memory. */
    const val MAX_SETUP_BYTES = 32 * 1024 * 1024
}

/** [bytes] deflated. */
internal expect fun deflate(bytes: ByteArray): ByteArray

/** [bytes] inflated; fails once the result would pass [limit] bytes. */
internal expect fun inflate(
    bytes: ByteArray,
    limit: Int,
): ByteArray
