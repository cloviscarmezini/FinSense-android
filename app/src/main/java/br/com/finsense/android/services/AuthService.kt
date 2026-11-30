package br.com.finsense.android.services

import android.os.Build
import android.util.Base64
import br.com.finsense.android.models.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONObject

class AuthService(
    private val storage: KeyValueStorage = InMemoryKeyValueStorage(),
    private val apiClient: BackendApiClient = BackendApiClient(storage),
    private val enableBackgroundLoop: Boolean = true
) {
    companion object {
        const val KEY_ACCESS = "finsense_auth_access_token"
        const val KEY_ACCESS_BACKUP = "finsense_auth_access_token_backup"
        const val KEY_REFRESH = "finsense_auth_refresh_token"
        const val KEY_REFRESH_BACKUP = "finsense_auth_refresh_token_backup"
        const val KEY_USER = "finsense_auth_user_summary"
        const val KEY_ACTIVE = "finsense_auth_session_is_active"

        fun jwtExpirationEpochSeconds(token: String): Long? {
            val parts = token.split(".")
            if (parts.size != 3) return null
            return runCatching {
                val decodedBytes = Base64.decode(parts[1], Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
                val obj = JSONObject(String(decodedBytes, Charsets.UTF_8))
                if (obj.has("exp")) obj.getLong("exp") else null
            }.getOrElse {
                runCatching {
                    val decoded = java.util.Base64.getUrlDecoder().decode(parts[1])
                    val obj = JSONObject(String(decoded, Charsets.UTF_8))
                    if (obj.has("exp")) obj.getLong("exp") else null
                }.getOrNull()
            }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var renewalJob: Job? = null
    private var ongoingRenewal: Deferred<Boolean>? = null

    private val _isAuthenticated = MutableStateFlow(false)
    val isAuthenticated: StateFlow<Boolean> = _isAuthenticated.asStateFlow()

    private val _currentUser = MutableStateFlow<UserSummaryDTO?>(null)
    val currentUser: StateFlow<UserSummaryDTO?> = _currentUser.asStateFlow()

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    private val _errorMessage = MutableStateFlow<String?>(null)
    val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

    @Volatile
    var accessToken: String? = null
        private set

    @Volatile
    var refreshToken: String? = null
        private set

    init {
        restoreSession(triggerRenewal = enableBackgroundLoop)
    }

    fun restoreSession(triggerRenewal: Boolean = enableBackgroundLoop) {
        val primaryAccess = storage.getString(KEY_ACCESS)
        val backupAccess = storage.getString(KEY_ACCESS_BACKUP)
        val primaryRefresh = storage.getString(KEY_REFRESH)
        val backupRefresh = storage.getString(KEY_REFRESH_BACKUP)
        val isActive = storage.getBoolean(KEY_ACTIVE, false)

        val resolvedAccess = primaryAccess?.takeIf { it.isNotBlank() } ?: backupAccess?.takeIf { it.isNotBlank() }
        val resolvedRefresh = primaryRefresh?.takeIf { it.isNotBlank() } ?: backupRefresh?.takeIf { it.isNotBlank() }
        val userJson = storage.getString(KEY_USER)
        val restoredUser = userJson?.let { runCatching { UserSummaryDTO.fromJson(JSONObject(it)) }.getOrNull() }

        accessToken = resolvedAccess
        refreshToken = resolvedRefresh
        _currentUser.value = restoredUser
        apiClient.bearerToken = resolvedAccess

        val valid = !resolvedAccess.isNullOrBlank() || (!resolvedRefresh.isNullOrBlank() && isActive) || (isActive && restoredUser != null)
        _isAuthenticated.value = valid

        if (valid && resolvedAccess != null && primaryAccess.isNullOrBlank()) {
            storage.putString(KEY_ACCESS, resolvedAccess)
        }
        if (valid && resolvedRefresh != null && primaryRefresh.isNullOrBlank()) {
            storage.putString(KEY_REFRESH, resolvedRefresh)
        }

        if (valid && triggerRenewal) {
            startAutoRenewalLoop()
            scope.launch { renewTokens(AppConfiguration.apiBaseURL) }
        }
    }

    private fun startAutoRenewalLoop() {
        if (!enableBackgroundLoop) return
        renewalJob?.cancel()
        renewalJob = scope.launch {
            while (isActive && _isAuthenticated.value) {
                delay(900_000L) // 15 min
                if (_isAuthenticated.value) {
                    renewTokens(AppConfiguration.apiBaseURL)
                }
            }
        }
    }

    private fun persistAuth(response: AuthResponseDTO) {
        accessToken = response.accessToken
        refreshToken = response.refreshToken
        apiClient.bearerToken = response.accessToken
        _currentUser.value = response.user
        _isAuthenticated.value = true

        storage.putString(KEY_ACCESS, response.accessToken)
        storage.putString(KEY_ACCESS_BACKUP, response.accessToken)
        storage.putString(KEY_REFRESH, response.refreshToken)
        storage.putString(KEY_REFRESH_BACKUP, response.refreshToken)
        storage.putString(KEY_USER, response.user.toJson().toString())
        storage.putBoolean(KEY_ACTIVE, true)
    }

    suspend fun login(baseURL: String, email: String, password: String): Boolean {
        _isLoading.value = true
        _errorMessage.value = null
        return try {
            val model = runCatching { Build.MODEL }.getOrDefault("Android")
            val req = LoginRequestDTO(
                email = email.trim(),
                password = password,
                deviceId = apiClient.persistentDeviceId,
                platform = "Android",
                appVersion = "1.0.0",
                deviceName = model
            ).toJson()
            val resObj = apiClient.postJson(baseURL, "auth/login", req, token = null, maxRetries = 2)
            val authRes = AuthResponseDTO.fromJson(resObj)
            persistAuth(authRes)
            startAutoRenewalLoop()
            true
        } catch (ex: Exception) {
            _errorMessage.value = ex.message ?: "Falha no login."
            false
        } finally {
            _isLoading.value = false
        }
    }

    suspend fun register(baseURL: String, fullName: String, email: String, password: String): Boolean {
        _isLoading.value = true
        _errorMessage.value = null
        return try {
            val req = RegisterRequestDTO(
                email = email.trim(),
                password = password,
                fullName = fullName.trim()
            ).toJson()
            val resObj = apiClient.postJson(baseURL, "auth/register", req, token = null, maxRetries = 2)
            val authRes = AuthResponseDTO.fromJson(resObj)
            persistAuth(authRes)
            startAutoRenewalLoop()
            true
        } catch (ex: Exception) {
            _errorMessage.value = ex.message ?: "Falha ao criar conta."
            false
        } finally {
            _isLoading.value = false
        }
    }

    suspend fun logout(baseURL: String? = null) {
        val currentToken = accessToken
        if (!baseURL.isNullOrBlank() && !currentToken.isNullOrBlank()) {
            runCatching { apiClient.postJson(baseURL, "auth/logout", JSONObject(), token = currentToken, maxRetries = 0) }
        }
        renewalJob?.cancel()
        renewalJob = null
        accessToken = null
        refreshToken = null
        apiClient.bearerToken = null
        _currentUser.value = null
        _isAuthenticated.value = false
        storage.remove(KEY_ACCESS)
        storage.remove(KEY_ACCESS_BACKUP)
        storage.remove(KEY_REFRESH)
        storage.remove(KEY_REFRESH_BACKUP)
        storage.remove(KEY_USER)
        storage.putBoolean(KEY_ACTIVE, false)
    }

    fun isAccessTokenExpiringSoon(): Boolean {
        val tok = accessToken ?: return true
        val expEpochSec = jwtExpirationEpochSeconds(tok) ?: return false
        val nowSec = System.currentTimeMillis() / 1000L
        return (expEpochSec - nowSec) < 120L
    }

    suspend fun ensureFreshToken(baseURL: String = AppConfiguration.apiBaseURL): String? {
        if (isAccessTokenExpiringSoon()) {
            renewTokens(baseURL)
        }
        return accessToken
    }

    suspend fun renewTokens(baseURL: String = AppConfiguration.apiBaseURL): Boolean {
        ongoingRenewal?.let { if (it.isActive) return it.await() }
        val rToken = refreshToken ?: storage.getString(KEY_REFRESH_BACKUP)
        if (rToken.isNullOrBlank()) return false

        val task = scope.async {
            try {
                val refreshed = apiClient.refreshTokens(baseURL, rToken)
                persistAuth(refreshed)
                true
            } catch (ex: BackendApiException) {
                if (ex.code == 401 || ex.code == 403) {
                    logout()
                }
                false
            } catch (_: Exception) {
                false
            }
        }
        ongoingRenewal = task
        return task.await()
    }
}
