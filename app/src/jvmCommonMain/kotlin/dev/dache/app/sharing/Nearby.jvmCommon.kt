package dev.dache.app.sharing

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.MessageDigest

// A plain TCP exchange, not HTTP: both ends are dache, and Android refuses plain HTTP by default. The setup is
// sealed with AES-256-GCM under a key that only the link carries; the link also holds a random id the sender
// checks before sending anything, so a device on the network that didn't see the link gets nothing.

actual fun offerNearby(
    payload: ByteArray,
    scope: CoroutineScope,
): Result<NearbyOffer> =
    runCatching {
        val address = checkNotNull(localAddress()) { "Connect to the same Wi-Fi or network as the other device first." }
        offerNearbyOn(address, payload, scope)
    }

/** [offerNearby] on [address]; tests use the loopback one. */
internal fun offerNearbyOn(
    address: InetAddress,
    payload: ByteArray,
    scope: CoroutineScope,
): NearbyOffer =
    run {
        val key = random(KEY_BYTES)
        val id = random(ID_BYTES)
        val sealed = seal(payload, key, id)
        val server = bindPreferringNearbyPort(address)
        server.soTimeout = ACCEPT_POLL_MILLIS
        val link = "$NEARBY_PREFIX${address.hostAddress}:${server.localPort}/${encode(id)}/${encode(key)}"
        SocketOffer(link, server, sealed, id).also { it.serve(scope) }
    }

actual suspend fun receiveNearby(link: String): Result<ByteArray> =
    withContext(Dispatchers.IO) {
        runCatching {
            val target = parse(link)
            val id = target.id
            val key = target.key
            Socket().use { socket ->
                try {
                    socket.connect(InetSocketAddress(target.host, target.port), CONNECT_MILLIS)
                } catch (e: java.io.IOException) {
                    // Raw socket errors (EHOSTUNREACH, refused, timed out) say nothing the user can act on. On the
                    // same network these almost always mean the sender's firewall turned the connection away.
                    throw java.io.IOException(
                        "Couldn't reach the other device at ${target.host}. Check both are on the same network, " +
                            "and that its firewall allows incoming TCP on port ${target.port}.",
                        e,
                    )
                }
                socket.soTimeout = READ_MILLIS
                socket.getOutputStream().apply {
                    write(encode(id).encodeToByteArray() + '\n'.code.toByte())
                    flush()
                }
                val input = DataInputStream(socket.getInputStream())
                val size = input.readInt()
                require(size in 1..MAX_SEALED_BYTES) { "The other device sent something unexpected." }
                val sealed = ByteArray(size).also { input.readFully(it) }
                open(sealed, key, id)
            }
        }
    }

private class SocketOffer(
    override val link: String,
    private val server: ServerSocket,
    private val sealed: ByteArray,
    private val id: ByteArray,
) : NearbyOffer {
    private val current = MutableStateFlow(NearbyState.WAITING)
    override val state: StateFlow<NearbyState> = current.asStateFlow()

    fun serve(scope: CoroutineScope) {
        scope.launch(Dispatchers.IO) {
            val until = System.currentTimeMillis() + OFFER_MILLIS
            var refused = 0
            while (isActive && current.value == NearbyState.WAITING) {
                when {
                    System.currentTimeMillis() > until -> current.value = NearbyState.EXPIRED
                    refused >= MAX_REFUSED -> current.value = NearbyState.STOPPED
                    else -> accept()?.use { if (answer(it)) current.value = NearbyState.SENT else refused++ }
                }
            }
            server.close()
        }
    }

    override fun stop() {
        if (current.value == NearbyState.WAITING) current.value = NearbyState.STOPPED
        server.close()
    }

    @Suppress("SwallowedException")
    private fun accept(): Socket? =
        try {
            server.accept()
        } catch (e: SocketTimeoutException) {
            null
        } catch (e: java.io.IOException) {
            // Closed by stop(); the loop sees the state and ends.
            null
        }

    /** Sends the setup if [socket] names this offer's id; true once it's sent. */
    @Suppress("TooGenericExceptionCaught", "SwallowedException")
    private fun answer(socket: Socket): Boolean =
        try {
            socket.soTimeout = READ_MILLIS
            val asked = readLine(socket, MAX_LINE)
            val known = encode(id).encodeToByteArray()
            if (asked == null || !MessageDigest.isEqual(asked, known)) {
                false
            } else {
                DataOutputStream(socket.getOutputStream()).apply {
                    writeInt(sealed.size)
                    write(sealed)
                    flush()
                }
                true
            }
        } catch (e: Exception) {
            false
        }
}

/** Up to [max] bytes before a newline; null if there's no newline in time. */
private fun readLine(
    socket: Socket,
    max: Int,
): ByteArray? {
    val input = socket.getInputStream()
    val line = java.io.ByteArrayOutputStream()
    var byte = input.read()
    while (byte >= 0 && byte != '\n'.code && line.size() <= max) {
        line.write(byte)
        byte = input.read()
    }
    return line.toByteArray().takeIf { byte == '\n'.code }
}

private data class Link(
    val host: String,
    val port: Int,
    val id: ByteArray,
    val key: ByteArray,
)

private fun parse(link: String): Link {
    require(isNearbyLink(link)) { "That isn't a nearby link." }
    val (address, id, key) =
        link
            .trim()
            .drop(NEARBY_PREFIX.length)
            .split('/')
            .also { require(it.size == LINK_PARTS) { "That nearby link is incomplete." } }
    val host = address.substringBeforeLast(':')
    val port = address.substringAfterLast(':').toInt()
    // Links can arrive from any app or web page; this keeps one from sending dache anywhere but the local network.
    require(isLocalAddress(host)) { "A nearby link can only point to a device on your local network." }
    return Link(host, port, decode(id), decode(key)).also { require(it.key.size == KEY_BYTES) }
}

/** Whether [host] is an IPv4 address, never a name to look up, on a local network or this device. */
private fun isLocalAddress(host: String): Boolean {
    if (!IPV4.matches(host)) return false
    val address = InetAddress.getByName(host)
    return address.isSiteLocalAddress || address.isLinkLocalAddress || address.isLoopbackAddress
}

private val IPV4 = Regex("""\d{1,3}(\.\d{1,3}){3}""")

/**
 * A server on [NEARBY_PORT], so a firewall needs only that one port opened, or on any free port when it's taken
 * (another offer, or another app).
 */
private fun bindPreferringNearbyPort(address: InetAddress): ServerSocket {
    val preferred = ServerSocket()
    try {
        preferred.bind(InetSocketAddress(address, NEARBY_PORT))
        return preferred
    } catch (
        @Suppress("SwallowedException") e: java.io.IOException,
    ) {
        preferred.close()
    }
    return ServerSocket().apply { bind(InetSocketAddress(address, 0)) }
}

/** This device's IPv4 address on a local network, preferring Wi-Fi and Ethernet over virtual interfaces. */
private fun localAddress(): InetAddress? =
    NetworkInterface
        .getNetworkInterfaces()
        .toList()
        .filter {
            it.isUp &&
                !it.isLoopback &&
                !it.isVirtual &&
                VIRTUAL_PREFIXES.none { prefix -> it.name.startsWith(prefix) }
        }.flatMap { it.inetAddresses.toList() }
        .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }

private const val ID_BYTES = 16

/** The port an offer listens on when it's free; the one to allow through a firewall. */
const val NEARBY_PORT = 47913

private const val LINK_PARTS = 3
private const val MAX_LINE = 64
private const val OFFER_MILLIS = 5 * 60 * 1000L
private const val ACCEPT_POLL_MILLIS = 1000
private const val CONNECT_MILLIS = 5000
private const val READ_MILLIS = 15_000
private const val MAX_REFUSED = 20
private const val MAX_SEALED_BYTES = ProfileConfigCodec.MAX_SETUP_BYTES + 1024
private val VIRTUAL_PREFIXES = listOf("docker", "veth", "br-", "virbr", "vmnet", "tun", "tap", "zt", "tailscale")
