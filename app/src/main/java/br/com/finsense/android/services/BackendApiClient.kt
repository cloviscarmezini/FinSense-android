package br.com.finsense.android.services

import android.os.Build
import br.com.finsense.android.models.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream
import kotlin.math.pow
import kotlin.random.Random

class BackendApiException(val code: Int, override val message: String) : IOException(message)

class BackendApiClient(
    private val storage: KeyValueStorage = InMemoryKeyValueStorage()
) {
    @Volatile
    var bearerToken: String? = null

    @Volatile
    private var lastSuccessfulContactAt: Long = 0L

    @Volatile
    private var lastWarmUpAttemptAt: Long = 0L

    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .callTimeout(180, TimeUnit.SECONDS)
        .build()

    val persistentDeviceId: String
        get() {
            val key = "finsense_persistent_device_id"
            val existing = storage.getString(key)
            if (!existing.isNullOrBlank()) return existing
            val created = UUID.randomUUID().toString()
            storage.putString(key, created)
            return created
        }

    private fun applyDeviceHeaders(builder: Request.Builder) {
        val model = runCatching { Build.MODEL }.getOrDefault("Android")
        val release = runCatching { Build.VERSION.RELEASE }.getOrDefault("15")
        builder
            .header("X-Device-Id", persistentDeviceId)
            .header("X-Platform", "Android")
            .header("X-App-Version", "1.0.0")
            .header("User-Agent", "FinSense-Android/1.0.0 ($model; Android $release)")
    }

    private suspend fun executeWithRetry(
        request: Request,
        maxRetries: Int,
        timeoutSeconds: Long = 60L
    ): Pair<Int, Pair<String, Map<String, String>>> = withContext(Dispatchers.IO) {
        val retryClient = if (timeoutSeconds != 60L) {
            client.newBuilder().readTimeout(timeoutSeconds, TimeUnit.SECONDS).build()
        } else {
            client
        }
        var lastError: Exception? = null
        val totalAttempts = maxRetries + 1
        for (attempt in 1..totalAttempts) {
            try {
                retryClient.newCall(request).execute().use { response ->
                    val status = response.code
                    val bodyStr = response.body?.string().orEmpty()
                    val headers = mutableMapOf<String, String>()
                    response.headers.names().forEach { name ->
                        response.header(name)?.let { headers[name] = it }
                    }
                    if (status in 200..299 || status == 304) {
                        lastSuccessfulContactAt = System.currentTimeMillis()
                    }
                    val transientStatuses = setOf(408, 429, 500, 502, 503, 504)
                    if (status in transientStatuses && attempt < totalAttempts) {
                        val backoffMs = ((2.0.pow((attempt - 1).toDouble()) * 1000.0) + Random.nextDouble(0.0, 400.0)).toLong()
                        delay(backoffMs)
                        return@use null
                    }
                    return@withContext status to (bodyStr to headers)
                }
            } catch (ex: Exception) {
                lastError = ex
                val isTransient = ex is SocketTimeoutException || ex is UnknownHostException || ex is IOException
                if (!isTransient || attempt >= totalAttempts) throw ex
                val backoffMs = ((2.0.pow((attempt - 1).toDouble()) * 1000.0) + Random.nextDouble(0.0, 400.0)).toLong()
                delay(backoffMs)
            }
        }
        throw lastError ?: IOException("Erro de rede desconhecido.")
    }

    suspend fun warmUpIfNeeded(baseURL: String) {
        if (baseURL.contains("localhost") || baseURL.contains("127.0.0.1") || baseURL.contains("10.0.2.2")) return
        val now = System.currentTimeMillis()
        if (now - lastSuccessfulContactAt <= 240_000L || now - lastWarmUpAttemptAt <= 240_000L) return
        lastWarmUpAttemptAt = now
        runCatching {
            val req = Request.Builder()
                .url("${baseURL.trimEnd('/')}/health")
                .header("Accept", "application/json")
                .header("Cache-Control", "no-cache")
                .get()
                .build()
            executeWithRetry(req, maxRetries = 0, timeoutSeconds = 6L)
        }
    }

    suspend fun postJson(
        baseURL: String,
        path: String,
        body: JSONObject,
        token: String? = bearerToken,
        maxRetries: Int = 2
    ): JSONObject {
        val url = "${baseURL.trimEnd('/')}/${path.trimStart('/')}"
        val builder = Request.Builder()
            .url(url)
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .apply {
                applyDeviceHeaders(this)
                if (!token.isNullOrBlank()) header("Authorization", "Bearer $token")
            }
            .post(body.toString().toRequestBody(jsonMediaType))

        val (code, payload) = executeWithRetry(builder.build(), maxRetries = maxRetries)
        val (rawBody, _) = payload
        if (code !in 200..299) {
            val errMsg = runCatching { JSONObject(rawBody).optString("message") }.getOrNull()?.takeIf { it.isNotBlank() }
                ?: runCatching { JSONObject(rawBody).optString("detail") }.getOrNull()?.takeIf { it.isNotBlank() }
                ?: "Erro HTTP $code"
            throw BackendApiException(code, errMsg)
        }
        return parseJsonObject(rawBody, path)
    }

    suspend fun refreshTokens(baseURL: String, refreshToken: String): AuthResponseDTO {
        val model = runCatching { Build.MODEL }.getOrDefault("Android")
        val body = RefreshTokenRequestDTO(
            refreshToken = refreshToken,
            deviceId = persistentDeviceId,
            platform = "Android",
            appVersion = "1.0.0",
            deviceName = model
        ).toJson()
        val resObj = postJson(baseURL, "auth/refresh", body, token = null, maxRetries = 2)
        return AuthResponseDTO.fromJson(resObj)
    }

    suspend fun fetchSyncStatus(
        baseURL: String,
        clientId: String,
        sinceRevision: Long,
        ifNoneMatch: String?,
        token: String? = bearerToken,
        tokenRenewer: (suspend () -> String?)? = null
    ): CloudSyncStatusCheckResult {
        var activeToken = token
        for (authAttempt in 0..1) {
            val url = "${baseURL.trimEnd('/')}/sync/status?since_revision=${maxOf(0L, sinceRevision)}&client_id=$clientId"
            val builder = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("Cache-Control", "no-cache")
                .apply {
                    applyDeviceHeaders(this)
                    if (!activeToken.isNullOrBlank()) header("Authorization", "Bearer $activeToken")
                    if (!ifNoneMatch.isNullOrBlank()) header("If-None-Match", ifNoneMatch)
                }
                .get()

            val (code, payload) = executeWithRetry(builder.build(), maxRetries = 1, timeoutSeconds = 18L)
            val (rawBody, headers) = payload
            val responseETag = headers["ETag"] ?: headers["etag"] ?: ifNoneMatch

            if ((code == 401 || code == 403) && authAttempt == 0 && tokenRenewer != null) {
                activeToken = tokenRenewer()
                continue
            }
            if (code == 304) {
                return CloudSyncStatusCheckResult(status = null, etag = responseETag, notModified = true)
            }
            if (code == 401 || code == 403) {
                throw BackendApiException(code, "Sessão expirada.")
            }
            if (code !in 200..299) {
                throw BackendApiException(code, "Falha ao verificar status: HTTP $code")
            }
            val dto = CloudSyncStatusResponseDTO.fromJson(parseJsonObject(rawBody, "sync/status"))
            return CloudSyncStatusCheckResult(status = dto, etag = responseETag, notModified = false)
        }
        throw BackendApiException(401, "Sessão expirada.")
    }

    suspend fun pushPull(
        baseURL: String,
        requestPayload: SyncPushPullRequest,
        token: String? = bearerToken,
        tokenRenewer: (suspend () -> String?)? = null
    ): SyncPushPullResponse {
        val rawBytes = requestPayload.toJson().toString().toByteArray(Charsets.UTF_8)
        if (rawBytes.size > 16_384) {
            warmUpIfNeeded(baseURL)
        }

        val (bodyBytes, isGzipped) = if (rawBytes.size > 2048) {
            val gz = gzipCompress(rawBytes)
            if (gz.size < rawBytes.size) gz to true else rawBytes to false
        } else {
            rawBytes to false
        }

        var activeToken = token
        for (authAttempt in 0..1) {
            val url = "${baseURL.trimEnd('/')}/sync/push-pull"
            val builder = Request.Builder()
                .url(url)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .apply {
                    applyDeviceHeaders(this)
                    if (isGzipped) header("Content-Encoding", "gzip")
                    if (!activeToken.isNullOrBlank()) header("Authorization", "Bearer $activeToken")
                }
                .post(bodyBytes.toRequestBody(jsonMediaType))

            val retries = if (authAttempt == 0) 3 else 2
            val (code, payload) = executeWithRetry(builder.build(), maxRetries = retries, timeoutSeconds = 60L)
            val (rawBody, _) = payload

            if ((code == 401 || code == 403) && authAttempt == 0 && tokenRenewer != null) {
                activeToken = tokenRenewer()
                continue
            }
            if (code == 401 || code == 403) {
                throw BackendApiException(code, "Sessão expirada.")
            }
            if (code !in 200..299) {
                val msg = runCatching { JSONObject(rawBody).optString("message") }.getOrNull()?.takeIf { it.isNotBlank() }
                    ?: "Erro HTTP $code na sincronização."
                throw BackendApiException(code, msg)
            }
            return SyncPushPullResponse.fromJson(parseJsonObject(rawBody, "sync/push-pull"))
        }
        throw BackendApiException(401, "Sessão expirada.")
    }

    suspend fun resetCloudData(
        baseURL: String,
        targets: List<String>? = null,
        token: String? = bearerToken
    ) {
        val body = JSONObject().apply {
            if (!targets.isNullOrEmpty()) {
                put("targets", JSONArray(targets))
            }
        }
        postJson(baseURL, "sync/reset", body, token = token, maxRetries = 2)
    }

    companion object {
        fun parseJsonObject(rawBody: String, context: String = "response"): JSONObject {
            val trimmed = rawBody.trim()
            if (trimmed.isEmpty()) return JSONObject()
            return try {
                when (val parsed = JSONTokener(trimmed).nextValue()) {
                    is JSONObject -> parsed
                    is String -> {
                        val inner = parsed.trim()
                        if (inner.startsWith("{")) {
                            JSONObject(inner)
                        } else {
                            throw BackendApiException(
                                502,
                                "Resposta inválida do servidor ($context): esperado objeto JSON."
                            )
                        }
                    }
                    else -> throw BackendApiException(
                        502,
                        "Resposta inválida do servidor ($context): formato inesperado."
                    )
                }
            } catch (ex: BackendApiException) {
                throw ex
            } catch (ex: JSONException) {
                throw BackendApiException(
                    502,
                    "Resposta JSON inválida do servidor ($context): ${ex.message ?: "erro de parse"}"
                )
            }
        }

        fun gzipCompress(input: ByteArray): ByteArray {
            val bos = ByteArrayOutputStream(input.size)
            GZIPOutputStream(bos).use { gzip -> gzip.write(input) }
            return bos.toByteArray()
        }
    }
}
