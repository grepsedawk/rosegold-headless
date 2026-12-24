package mc.rosegold.headless.protocol

import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets

/**
 * Minimal protocol state machine for stubbed login and play traffic.
 */
internal enum class ProtocolState {
    HANDSHAKING,
    LOGIN,
    PLAY,
}

/**
 * Base type for stubbed Minecraft protocol packets.
 * Strictly `internal` — raw packets are never exposed to API consumers.
 */
internal sealed interface Packet {
    val packetId: Int
    val state: ProtocolState
}

internal data class LoginStartPacket(
    val username: String,
    val uuid: String,
) : Packet {
    override val packetId: Int = PACKET_LOGIN_START
    override val state: ProtocolState = ProtocolState.LOGIN
}

internal data class LoginSuccessPacket(
    val uuid: String,
    val username: String,
) : Packet {
    override val packetId: Int = PACKET_LOGIN_SUCCESS
    override val state: ProtocolState = ProtocolState.LOGIN
}

internal data class KeepAlivePacket(
    val keepAliveId: Long,
) : Packet {
    override val packetId: Int = PACKET_PLAY_KEEP_ALIVE
    override val state: ProtocolState = ProtocolState.PLAY
}

internal data class ChatMessagePacket(
    val message: String,
    val isCommand: Boolean = false,
) : Packet {
    override val packetId: Int = PACKET_PLAY_CHAT_OUT
    override val state: ProtocolState = ProtocolState.PLAY
}

internal data class SystemChatPacket(
    val sender: String?,
    val message: String,
    val isSystem: Boolean = true,
) : Packet {
    override val packetId: Int = PACKET_PLAY_CHAT_IN
    override val state: ProtocolState = ProtocolState.PLAY
}

internal data class PlayerPositionPacket(
    val x: Double,
    val y: Double,
    val z: Double,
    val yaw: Float,
    val pitch: Float,
    val onGround: Boolean,
) : Packet {
    override val packetId: Int = PACKET_PLAY_POSITION
    override val state: ProtocolState = ProtocolState.PLAY
}

internal data class ServerPositionSyncPacket(
    val x: Double,
    val y: Double,
    val z: Double,
    val yaw: Float,
    val pitch: Float,
    val teleportId: Int = 0,
) : Packet {
    override val packetId: Int = PACKET_PLAY_POSITION_SYNC
    override val state: ProtocolState = ProtocolState.PLAY
}

internal data class PlayerActionPacket(
    val action: String,
    val detail: String = "",
) : Packet {
    override val packetId: Int = PACKET_PLAY_ACTION
    override val state: ProtocolState = ProtocolState.PLAY
}

internal const val PACKET_LOGIN_START: Int = 0x00
internal const val PACKET_LOGIN_SUCCESS: Int = 0x02
internal const val PACKET_PLAY_KEEP_ALIVE: Int = 0x10
internal const val PACKET_PLAY_CHAT_OUT: Int = 0x11
internal const val PACKET_PLAY_CHAT_IN: Int = 0x12
internal const val PACKET_PLAY_POSITION: Int = 0x13
internal const val PACKET_PLAY_POSITION_SYNC: Int = 0x14
internal const val PACKET_PLAY_ACTION: Int = 0x15

/**
 * Stubbed binary packet codec for the prototype's minimal packet set
 * (login, play, chat, and position). Strictly `internal`.
 */
internal object PacketCodec {
    private const val FIELD_SEPARATOR = "\u001F"

    /**
     * Encodes [packet] into a simple length-prefixed frame:
     * `[stateOrdinal: Byte][packetId: Int][payloadLength: Int][payloadBytes]`.
     */
    fun encode(packet: Packet): ByteArray {
        val payloadStr = when (packet) {
            is LoginStartPacket -> listOf(packet.username, packet.uuid).joinToString(FIELD_SEPARATOR)
            is LoginSuccessPacket -> listOf(packet.uuid, packet.username).joinToString(FIELD_SEPARATOR)
            is KeepAlivePacket -> packet.keepAliveId.toString()
            is ChatMessagePacket -> listOf(packet.isCommand.toString(), packet.message).joinToString(FIELD_SEPARATOR)
            is SystemChatPacket -> listOf(
                packet.sender.orEmpty(),
                packet.isSystem.toString(),
                packet.message,
            ).joinToString(FIELD_SEPARATOR)
            is PlayerPositionPacket -> listOf(
                packet.x.toString(),
                packet.y.toString(),
                packet.z.toString(),
                packet.yaw.toString(),
                packet.pitch.toString(),
                packet.onGround.toString(),
            ).joinToString(FIELD_SEPARATOR)
            is ServerPositionSyncPacket -> listOf(
                packet.x.toString(),
                packet.y.toString(),
                packet.z.toString(),
                packet.yaw.toString(),
                packet.pitch.toString(),
                packet.teleportId.toString(),
            ).joinToString(FIELD_SEPARATOR)
            is PlayerActionPacket -> listOf(packet.action, packet.detail).joinToString(FIELD_SEPARATOR)
        }

        val payloadBytes = payloadStr.toByteArray(StandardCharsets.UTF_8)
        val buffer = ByteBuffer.allocate(1 + Int.SIZE_BYTES + Int.SIZE_BYTES + payloadBytes.size)
        buffer.put(packet.state.ordinal.toByte())
        buffer.putInt(packet.packetId)
        buffer.putInt(payloadBytes.size)
        buffer.put(payloadBytes)
        return buffer.array()
    }

    /**
     * Decodes a byte frame previously created by [encode].
     */
    fun decode(bytes: ByteArray): Packet {
        require(bytes.size >= 9) { "Packet frame too short: ${bytes.size} bytes" }
        val buffer = ByteBuffer.wrap(bytes)
        val stateOrdinal = buffer.get().toInt()
        require(stateOrdinal in ProtocolState.entries.indices) {
            "Invalid protocol state ordinal: $stateOrdinal"
        }
        val packetId = buffer.int
        val payloadLength = buffer.int
        require(payloadLength >= 0 && payloadLength <= buffer.remaining()) {
            "Invalid payload length: $payloadLength"
        }

        val payloadBytes = ByteArray(payloadLength)
        buffer.get(payloadBytes)
        val payloadStr = String(payloadBytes, StandardCharsets.UTF_8)

        return when (packetId) {
            PACKET_LOGIN_START -> {
                val parts = payloadStr.split(FIELD_SEPARATOR, limit = 2)
                LoginStartPacket(username = parts[0], uuid = parts[1])
            }
            PACKET_LOGIN_SUCCESS -> {
                val parts = payloadStr.split(FIELD_SEPARATOR, limit = 2)
                LoginSuccessPacket(uuid = parts[0], username = parts[1])
            }
            PACKET_PLAY_KEEP_ALIVE -> KeepAlivePacket(keepAliveId = payloadStr.toLong())
            PACKET_PLAY_CHAT_OUT -> {
                val parts = payloadStr.split(FIELD_SEPARATOR, limit = 2)
                ChatMessagePacket(isCommand = parts[0].toBoolean(), message = parts[1])
            }
            PACKET_PLAY_CHAT_IN -> {
                val parts = payloadStr.split(FIELD_SEPARATOR, limit = 3)
                SystemChatPacket(
                    sender = parts[0].ifEmpty { null },
                    isSystem = parts[1].toBoolean(),
                    message = parts[2],
                )
            }
            PACKET_PLAY_POSITION -> {
                val parts = payloadStr.split(FIELD_SEPARATOR, limit = 6)
                PlayerPositionPacket(
                    x = parts[0].toDouble(),
                    y = parts[1].toDouble(),
                    z = parts[2].toDouble(),
                    yaw = parts[3].toFloat(),
                    pitch = parts[4].toFloat(),
                    onGround = parts[5].toBoolean(),
                )
            }
            PACKET_PLAY_POSITION_SYNC -> {
                val parts = payloadStr.split(FIELD_SEPARATOR, limit = 6)
                ServerPositionSyncPacket(
                    x = parts[0].toDouble(),
                    y = parts[1].toDouble(),
                    z = parts[2].toDouble(),
                    yaw = parts[3].toFloat(),
                    pitch = parts[4].toFloat(),
                    teleportId = parts[5].toInt(),
                )
            }
            PACKET_PLAY_ACTION -> {
                val parts = payloadStr.split(FIELD_SEPARATOR, limit = 2)
                PlayerActionPacket(action = parts[0], detail = parts[1])
            }
            else -> throw IllegalArgumentException("Unknown stub packetId: $packetId")
        }
    }
}
