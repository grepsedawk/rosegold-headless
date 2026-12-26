package mc.rosegold.headless.protocol

import kotlin.reflect.KVisibility
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlinx.coroutines.test.runTest

class ProtocolStubTest {
    @Test
    fun `all protocol internals are marked internal and hidden from API consumers`() {
        assertEquals(KVisibility.INTERNAL, Connection::class.visibility)
        assertEquals(KVisibility.INTERNAL, ConnectionConfig::class.visibility)
        assertEquals(KVisibility.INTERNAL, PacketCodec::class.visibility)
        assertEquals(KVisibility.INTERNAL, Packet::class.visibility)
        assertEquals(KVisibility.INTERNAL, ProtocolState::class.visibility)
        assertEquals(KVisibility.INTERNAL, Auth::class.visibility)
        assertEquals(KVisibility.INTERNAL, AuthProfile::class.visibility)
        assertEquals(KVisibility.INTERNAL, DeviceCodeResponse::class.visibility)
    }

    @Test
    fun `packet codec round trips login play chat and position packets`() {
        val packets: List<Packet> = listOf(
            LoginStartPacket(username = "RosegoldBot", uuid = "00000000-0000-0000-0000-000000000001"),
            LoginSuccessPacket(uuid = "00000000-0000-0000-0000-000000000001", username = "RosegoldBot"),
            KeepAlivePacket(keepAliveId = 987654321L),
            ChatMessagePacket(message = "hello civmc", isCommand = false),
            SystemChatPacket(sender = "Ally", message = "welcome", isSystem = false),
            PlayerPositionPacket(x = 12.5, y = 64.0, z = -34.25, yaw = 90f, pitch = -15f, onGround = true),
            ServerPositionSyncPacket(x = 12.5, y = 64.0, z = -34.25, yaw = 90f, pitch = -15f, teleportId = 7),
            PlayerActionPacket(action = "ATTACK", detail = "reach=3.0"),
        )

        for (original in packets) {
            val encoded = PacketCodec.encode(original)
            val decoded = PacketCodec.decode(encoded)
            assertEquals(original, decoded)
        }
    }

    @Test
    fun `auth stub produces device code and valid session profile`() = runTest {
        val auth = Auth(clock = { 10_000L })
        val deviceCode = auth.requestDeviceCode()
        assertTrue(deviceCode.userCode.contains("-"))
        assertTrue(deviceCode.verificationUri.startsWith("https://"))

        val result = auth.pollDeviceCode(deviceCode, username = "TestBot")
        val success = assertIs<AuthResult.Success>(result)
        assertEquals("TestBot", success.profile.username)
        assertTrue(auth.isTokenValid(success.profile))
    }

    @Test
    fun `connection stub supports connect send receive and disconnect`() = runTest {
        val conn = Connection(ConnectionConfig(host = "localhost", port = 25565))
        assertFalse(conn.isConnected)
        assertTrue(conn.connect())
        assertTrue(conn.isConnected)
        assertEquals(ProtocolState.LOGIN, conn.state)

        conn.enterPlayState()
        assertEquals(ProtocolState.PLAY, conn.state)

        val outbound = ChatMessagePacket("hello", isCommand = false)
        assertTrue(conn.send(outbound))
        assertEquals(listOf<Packet>(outbound), conn.drainOutbound())

        val inbound = SystemChatPacket(sender = null, message = "joined", isSystem = true)
        conn.enqueueInboundStub(inbound)
        assertEquals(inbound, conn.receive())

        conn.disconnect()
        assertFalse(conn.isConnected)
        assertFalse(conn.send(outbound))
    }

    @Test
    fun `protocol gateway connects and sends permitted actions`() = runTest {
        val gateway = ProtocolGateway(host = "localhost", port = 25565, username = "TestBot")
        assertTrue(gateway.connect())
        assertTrue(gateway.isConnected)
        assertTrue(gateway.sendChat("hi"))
        assertTrue(gateway.sendPosition(1.0, 64.0, 2.0, 0f, 0f, onGround = true))
        gateway.disconnect()
        assertFalse(gateway.isConnected)
    }
}
