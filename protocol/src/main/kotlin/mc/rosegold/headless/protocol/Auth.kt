package mc.rosegold.headless.protocol

import java.nio.charset.StandardCharsets
import java.util.UUID

/**
 * Device-code authorization prompt returned by the stubbed Microsoft OAuth flow.
 */
internal data class DeviceCodeResponse(
    val deviceCode: String,
    val userCode: String,
    val verificationUri: String,
    val expiresInSeconds: Int,
    val intervalSeconds: Int,
)

/**
 * Authenticated Minecraft session profile (stubbed for the compliance prototype).
 */
internal data class AuthProfile(
    val uuid: String,
    val username: String,
    val accessToken: String,
    val expiresAtMs: Long,
)

/**
 * Result of polling the Microsoft device-code flow.
 */
internal sealed class AuthResult {
    data class Success(val profile: AuthProfile) : AuthResult()
    data class Pending(val deviceCode: DeviceCodeResponse) : AuthResult()
    data class Failure(val reason: String) : AuthResult()
}

/**
 * Stubbed Microsoft device-code authentication handler.
 * Marked `internal` so authentication tokens and flows are never visible to API consumers.
 */
internal class Auth(
    private val clock: () -> Long = { System.currentTimeMillis() },
) {
    /**
     * Initiates a placeholder Microsoft OAuth device-code request.
     */
    fun requestDeviceCode(clientId: String = DEFAULT_CLIENT_ID): DeviceCodeResponse {
        require(clientId.isNotBlank()) { "clientId must not be blank" }
        val suffix = UUID.randomUUID().toString().replace("-", "").take(8).uppercase()
        return DeviceCodeResponse(
            deviceCode = "stub-device-code-$suffix",
            userCode = "${suffix.take(4)}-${suffix.drop(4)}",
            verificationUri = "https://www.microsoft.com/link",
            expiresInSeconds = 900,
            intervalSeconds = 5,
        )
    }

    /**
     * Completes a stubbed device-code poll and returns a placeholder session profile.
     */
    suspend fun pollDeviceCode(
        deviceCode: DeviceCodeResponse,
        username: String = "RosegoldBot",
    ): AuthResult {
        if (deviceCode.deviceCode.isBlank()) {
            return AuthResult.Failure("Empty device code")
        }
        return AuthResult.Success(authenticateStub(username))
    }

    /**
     * Produces a deterministic offline-safe stub [AuthProfile] for prototype testing.
     */
    suspend fun authenticateStub(username: String): AuthProfile {
        require(username.isNotBlank()) { "username must not be blank" }
        val uuid = UUID.nameUUIDFromBytes(
            "OfflinePlayer:$username".toByteArray(StandardCharsets.UTF_8),
        ).toString()
        return AuthProfile(
            uuid = uuid,
            username = username,
            accessToken = "stub-access-token-$uuid",
            expiresAtMs = clock() + DEFAULT_TOKEN_TTL_MS,
        )
    }

    fun isTokenValid(profile: AuthProfile): Boolean =
        profile.accessToken.isNotBlank() && profile.expiresAtMs > clock()

    companion object {
        const val DEFAULT_CLIENT_ID: String = "rosegold-headless-stub-client"
        const val DEFAULT_TOKEN_TTL_MS: Long = 3_600_000L
    }
}
