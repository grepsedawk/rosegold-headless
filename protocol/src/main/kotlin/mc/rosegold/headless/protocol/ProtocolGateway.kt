package mc.rosegold.headless.protocol

/**
 * Permitted chat observation forwarded from the protocol layer.
 */
data class IncomingChatMessage(
    val sender: String?,
    val message: String,
    val isSystem: Boolean,
)

/**
 * Permitted own-position sync feedback forwarded from the protocol layer.
 */
data class ServerPositionUpdate(
    val x: Double,
    val y: Double,
    val z: Double,
    val yaw: Float,
    val pitch: Float,
)

/**
 * Narrow, CivMC-filtered facade used internally by the `:api` module to talk to the
 * stubbed protocol implementation without exposing [Connection], [PacketCodec], [Packet],
 * or [Auth] outside `:protocol`.
 */
class ProtocolGateway(
    val host: String,
    val port: Int = 25565,
    val username: String = "RosegoldBot",
) {
    private val auth = Auth()
    private val connection = Connection(ConnectionConfig(host = host, port = port))

    val isConnected: Boolean
        get() = connection.isConnected

    suspend fun connect(): Boolean {
        if (connection.isConnected) return true
        val profile = auth.authenticateStub(username)
        val opened = connection.connect()
        if (!opened) return false

        connection.send(LoginStartPacket(username = profile.username, uuid = profile.uuid))
        connection.enqueueInboundStub(LoginSuccessPacket(uuid = profile.uuid, username = profile.username))
        val response = connection.receive()
        if (response is LoginSuccessPacket) {
            connection.enterPlayState()
            return true
        }
        connection.disconnect("Login failed")
        return false
    }

    suspend fun disconnect(reason: String = "Client disconnect") {
        connection.disconnect(reason)
    }

    fun sendPosition(
        x: Double,
        y: Double,
        z: Double,
        yaw: Float,
        pitch: Float,
        onGround: Boolean,
    ): Boolean = connection.send(
        PlayerPositionPacket(
            x = x,
            y = y,
            z = z,
            yaw = yaw,
            pitch = pitch,
            onGround = onGround,
        ),
    )

    fun sendChat(message: String): Boolean =
        connection.send(ChatMessagePacket(message = message, isCommand = false))

    fun sendCommand(command: String): Boolean =
        connection.send(ChatMessagePacket(message = command, isCommand = true))

    fun sendAction(action: String, detail: String = ""): Boolean =
        connection.send(PlayerActionPacket(action = action, detail = detail))

    /**
     * Polls permitted inbound observations (chat messages and own-position syncs only).
     */
    fun pollPermittedUpdates(): Pair<List<IncomingChatMessage>, ServerPositionUpdate?> {
        if (!connection.isConnected) return emptyList<IncomingChatMessage>() to null
        val chats = mutableListOf<IncomingChatMessage>()
        var latestPos: ServerPositionUpdate? = null

        while (true) {
            val packet = connection.receive() ?: break
            when (packet) {
                is SystemChatPacket -> chats.add(
                    IncomingChatMessage(
                        sender = packet.sender,
                        message = packet.message,
                        isSystem = packet.isSystem,
                    ),
                )
                is ServerPositionSyncPacket -> latestPos = ServerPositionUpdate(
                    x = packet.x,
                    y = packet.y,
                    z = packet.z,
                    yaw = packet.yaw,
                    pitch = packet.pitch,
                )
                is KeepAlivePacket -> connection.send(KeepAlivePacket(packet.keepAliveId))
                else -> Unit
            }
        }
        return chats to latestPos
    }
}
