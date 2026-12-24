package mc.rosegold.headless.protocol

import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Target server endpoint configuration for [Connection].
 */
internal data class ConnectionConfig(
    val host: String,
    val port: Int = 25565,
    val connectTimeoutMs: Int = 5_000,
) {
    init {
        require(host.isNotBlank()) { "host must not be blank" }
        require(port in 1..65535) { "port must be in 1..65535" }
        require(connectTimeoutMs > 0) { "connectTimeoutMs must be positive" }
    }
}

/**
 * Stubbed in-memory TCP connection for the headless compliance prototype.
 * Strictly `internal` — no socket or raw packet transport is exposed to API consumers.
 */
internal class Connection(
    val config: ConnectionConfig,
) {
    @Volatile
    private var connected: Boolean = false

    @Volatile
    private var protocolState: ProtocolState = ProtocolState.HANDSHAKING

    private val outboundFrames = ConcurrentLinkedQueue<ByteArray>()
    private val inboundFrames = ConcurrentLinkedQueue<ByteArray>()

    val isConnected: Boolean
        get() = connected

    val state: ProtocolState
        get() = protocolState

    val outboundCount: Int
        get() = outboundFrames.size

    /**
     * Opens the stubbed TCP connection and advances state to [ProtocolState.LOGIN].
     */
    suspend fun connect(): Boolean {
        if (connected) return true
        connected = true
        protocolState = ProtocolState.LOGIN
        return true
    }

    /**
     * Transitions the connection into [ProtocolState.PLAY] once login succeeds.
     */
    fun enterPlayState() {
        check(connected) { "Cannot enter PLAY state while disconnected" }
        protocolState = ProtocolState.PLAY
    }

    /**
     * Closes the stubbed TCP connection and resets protocol state.
     */
    suspend fun disconnect(reason: String = "Client disconnect") {
        connected = false
        protocolState = ProtocolState.HANDSHAKING
    }

    /**
     * Encodes and queues [packet] onto the stubbed outbound channel.
     */
    fun send(packet: Packet): Boolean {
        if (!connected) return false
        outboundFrames.add(PacketCodec.encode(packet))
        return true
    }

    /**
     * Polls and decodes the next inbound packet from the stubbed receive queue, or null if empty.
     */
    fun receive(): Packet? {
        if (!connected) return null
        val frame = inboundFrames.poll() ?: return null
        return PacketCodec.decode(frame)
    }

    /**
     * Injects a packet into the inbound queue for stub simulation and unit testing.
     */
    fun enqueueInboundStub(packet: Packet) {
        inboundFrames.add(PacketCodec.encode(packet))
    }

    /**
     * Drains and decodes all queued outbound frames (useful for protocol verification).
     */
    fun drainOutbound(): List<Packet> {
        val result = mutableListOf<Packet>()
        while (true) {
            val frame = outboundFrames.poll() ?: break
            result.add(PacketCodec.decode(frame))
        }
        return result
    }
}
