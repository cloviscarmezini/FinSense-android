package br.com.finsense.android.models

import org.json.JSONObject
import java.util.UUID

data class LoginRequestDTO(
    val email: String,
    val password: String,
    val deviceId: String? = null,
    val platform: String? = "Android",
    val appVersion: String? = "1.0.0",
    val deviceName: String? = null
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("email", email)
        put("password", password)
        if (deviceId != null) put("device_id", deviceId)
        if (platform != null) put("platform", platform)
        if (appVersion != null) put("app_version", appVersion)
        if (deviceName != null) put("device_name", deviceName)
    }
}

data class RefreshTokenRequestDTO(
    val refreshToken: String,
    val deviceId: String? = null,
    val platform: String? = "Android",
    val appVersion: String? = "1.0.0",
    val deviceName: String? = null
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("refresh_token", refreshToken)
        if (deviceId != null) put("device_id", deviceId)
        if (platform != null) put("platform", platform)
        if (appVersion != null) put("app_version", appVersion)
        if (deviceName != null) put("device_name", deviceName)
    }
}

data class RegisterRequestDTO(
    val email: String,
    val password: String,
    val fullName: String
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("email", email)
        put("password", password)
        put("full_name", fullName)
    }
}

data class UserSummaryDTO(
    val id: UUID,
    val email: String,
    val fullName: String
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id.toString())
        put("email", email)
        put("full_name", fullName)
    }

    companion object {
        fun fromJson(obj: JSONObject): UserSummaryDTO = UserSummaryDTO(
            id = runCatching { UUID.fromString(obj.optString("id")) }.getOrElse { UUID.randomUUID() },
            email = obj.optString("email", ""),
            fullName = obj.optString("full_name", obj.optString("fullName", ""))
        )
    }
}

data class AuthResponseDTO(
    val accessToken: String,
    val refreshToken: String,
    val tokenType: String,
    val expiresIn: Int,
    val user: UserSummaryDTO
) {
    companion object {
        fun fromJson(obj: JSONObject): AuthResponseDTO = AuthResponseDTO(
            accessToken = obj.optString("access_token", ""),
            refreshToken = obj.optString("refresh_token", ""),
            tokenType = obj.optString("token_type", "bearer"),
            expiresIn = obj.optInt("expires_in", 900),
            user = UserSummaryDTO.fromJson(obj.optJSONObject("user") ?: JSONObject())
        )
    }
}
