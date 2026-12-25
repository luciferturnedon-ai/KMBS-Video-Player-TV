package com.omniplay.player.data

import android.net.Uri
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom

/**
 * Pure-Android OAuth 2.0 + PKCE client for Google Drive (`drive.readonly`).
 *
 * Designed specifically for **Amazon Firestick (Fire OS)** and **Android TV** where Google Play
 * Services is unavailable or limited. Uses a Desktop-app OAuth Client ID so the full
 * `drive.readonly` scope is allowed (Google's TV Device Flow blocks `drive.readonly` and only
 * allows `drive.file` / `drive.appdata`).
 */
object GoogleOAuthClient {

    private const val AUTH_ENDPOINT = "https://accounts.google.com/o/oauth2/v2/auth"
    private const val TOKEN_ENDPOINT = "https://oauth2.googleapis.com/token"
    private const val REVOKE_ENDPOINT = "https://oauth2.googleapis.com/revoke"
    private const val ABOUT_ENDPOINT = "https://www.googleapis.com/drive/v3/about?fields=user(displayName,emailAddress)"
    private const val DRIVE_SCOPE = "https://www.googleapis.com/auth/drive.readonly"
    private const val SESSION_TTL_MS = 10 * 60 * 1000L // 10 minutes
    private const val DEPRECATED_OOB_URI = "urn:ietf:params:oauth:wg:oauth:2.0:oob"

    private val refreshMutex = Mutex()
    private val secureRandom = SecureRandom()

    data class PkceSession(
        val codeVerifier: String,
        val codeChallenge: String,
        val state: String,
        val redirectUri: String,
        val authUrl: String,
        val expiresAtMs: Long = System.currentTimeMillis() + SESSION_TTL_MS
    ) {
        val isExpired: Boolean get() = System.currentTimeMillis() > expiresAtMs
    }

    data class TokenResult(
        val accessToken: String,
        val refreshToken: String?,
        val expiresInSec: Long
    )

    data class AccountInfo(
        val email: String,
        val displayName: String
    )

    data class CallbackParams(
        val code: String?,
        val state: String?,
        val error: String?,
        val errorDescription: String?
    )

    /**
     * Validates an optional user-supplied HTTPS OAuth callback service URL.
     * Strictly rejects:
     * - deprecated OOB URIs
     * - plain HTTP URLs
     * - localhost / loopback (`127.0.0.1`, `::1`, `0.0.0.0`)
     * - private RFC 1918 / link-local LAN IPs (`10.*`, `172.16-31.*`, `192.168.*`, `169.254.*`)
     */
    fun isValidHttpsCallbackUrl(rawUrl: String): Boolean {
        val trimmed = rawUrl.trim()
        if (trimmed.isEmpty()) return false
        if (trimmed.equals(DEPRECATED_OOB_URI, ignoreCase = true)) return false
        val uri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return false
        if (!"https".equals(uri.scheme, ignoreCase = true)) return false
        val host = uri.host?.lowercase()?.trim()?.trim('[', ']') ?: return false
        if (host.isEmpty()) return false
        if (host == "localhost" || host.endsWith(".localhost") || host == "0.0.0.0" || host == "::1") return false
        if (host.startsWith("127.") || host.startsWith("10.") || host.startsWith("192.168.") || host.startsWith("169.254.")) return false
        val ipv4 = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$").matchEntire(host)
        if (ipv4 != null) {
            val a = ipv4.groupValues[1].toIntOrNull() ?: return false
            val b = ipv4.groupValues[2].toIntOrNull() ?: return false
            if (a == 172 && b in 16..31) return false
        }
        return true
    }

    fun stateMatches(expected: String, actual: String?): Boolean {
        if (expected.isBlank() || actual.isNullOrBlank()) return false
        return MessageDigest.isEqual(
            expected.toByteArray(Charsets.UTF_8),
            actual.toByteArray(Charsets.UTF_8)
        )
    }

    fun createPkceSession(clientId: String, redirectUri: String): PkceSession {
        require(!redirectUri.equals(DEPRECATED_OOB_URI, ignoreCase = true)) {
            "Deprecated OAuth out-of-band redirect URI is not allowed."
        }
        val verifierBytes = ByteArray(48)
        secureRandom.nextBytes(verifierBytes)
        val verifier = Base64.encodeToString(verifierBytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        val challenge = Base64.encodeToString(digest, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

        // 256-bit cryptographically secure CSRF state parameter
        val stateBytes = ByteArray(32)
        secureRandom.nextBytes(stateBytes)
        val state = Base64.encodeToString(stateBytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

        val encodedRedirect = URLEncoder.encode(redirectUri, "UTF-8")
        val encodedScope = URLEncoder.encode(DRIVE_SCOPE, "UTF-8")
        val encodedClient = URLEncoder.encode(clientId.trim(), "UTF-8")
        val url = "$AUTH_ENDPOINT" +
            "?client_id=$encodedClient" +
            "&redirect_uri=$encodedRedirect" +
            "&response_type=code" +
            "&scope=$encodedScope" +
            "&access_type=offline" +
            "&prompt=consent" +
            "&include_granted_scopes=true" +
            "&code_challenge=$challenge" +
            "&code_challenge_method=S256" +
            "&state=$state"

        return PkceSession(
            codeVerifier = verifier,
            codeChallenge = challenge,
            state = state,
            redirectUri = redirectUri,
            authUrl = url,
            expiresAtMs = System.currentTimeMillis() + SESSION_TTL_MS
        )
    }

    fun parseCallbackParams(input: String): CallbackParams {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return CallbackParams(null, null, null, null)
        val uri = when {
            trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true) ->
                runCatching { Uri.parse(trimmed) }.getOrNull()
            trimmed.contains("code=") || trimmed.contains("state=") || trimmed.contains("error=") ->
                runCatching { Uri.parse("https://placeholder.local/?${trimmed.trimStart('?')}") }.getOrNull()
            else -> null
        }
        return if (uri != null) {
            CallbackParams(
                code = uri.getQueryParameter("code")?.takeIf { it.isNotBlank() },
                state = uri.getQueryParameter("state")?.takeIf { it.isNotBlank() },
                error = uri.getQueryParameter("error")?.takeIf { it.isNotBlank() },
                errorDescription = uri.getQueryParameter("error_description")?.takeIf { it.isNotBlank() }
            )
        } else {
            CallbackParams(null, null, null, null)
        }
    }

    suspend fun exchangeCodeForTokens(
        clientId: String,
        clientSecret: String,
        redirectUri: String,
        code: String,
        codeVerifier: String
    ): Result<TokenResult> = withContext(Dispatchers.IO) {
        runCatching {
            val params = linkedMapOf(
                "client_id" to clientId.trim(),
                "code" to code.trim(),
                "code_verifier" to codeVerifier,
                "grant_type" to "authorization_code",
                "redirect_uri" to redirectUri
            )
            if (clientSecret.isNotBlank()) {
                params["client_secret"] = clientSecret.trim()
            }
            val (status, body) = postForm(TOKEN_ENDPOINT, params)
            if (status !in 200..299) {
                throw RuntimeException(parseOAuthError(body, status))
            }
            val json = JSONObject(body)
            val accessToken = json.optString("access_token", "")
            if (accessToken.isBlank()) throw RuntimeException("Google did not return an access token.")
            val refreshToken = json.optString("refresh_token", "").takeIf { it.isNotBlank() }
            val expiresIn = json.optLong("expires_in", 3600L)
            TokenResult(accessToken, refreshToken, expiresIn)
        }
    }

    suspend fun refreshAccessToken(
        clientId: String,
        clientSecret: String,
        refreshToken: String
    ): Result<TokenResult> = withContext(Dispatchers.IO) {
        runCatching {
            val params = linkedMapOf(
                "client_id" to clientId.trim(),
                "refresh_token" to refreshToken.trim(),
                "grant_type" to "refresh_token"
            )
            if (clientSecret.isNotBlank()) {
                params["client_secret"] = clientSecret.trim()
            }
            val (status, body) = postForm(TOKEN_ENDPOINT, params)
            if (status !in 200..299) {
                throw RuntimeException(parseOAuthError(body, status))
            }
            val json = JSONObject(body)
            val accessToken = json.optString("access_token", "")
            if (accessToken.isBlank()) throw RuntimeException("Google refresh returned no access token.")
            val rotatedRefresh = json.optString("refresh_token", "").takeIf { it.isNotBlank() }
            val expiresIn = json.optLong("expires_in", 3600L)
            TokenResult(accessToken, rotatedRefresh, expiresIn)
        }
    }

    /**
     * Returns a fresh access token, silently refreshing via `refresh_token` whenever expired
     * or within 2 minutes of expiry (or when [forceRefresh] is true after an HTTP 401).
     */
    suspend fun getValidAccessToken(
        store: GoogleDriveStore,
        forceRefresh: Boolean = false
    ): String = refreshMutex.withLock {
        val current = store.accessToken
        val refresh = store.refreshToken
        val clientId = store.oauthClientId
        val expiresAt = store.tokenExpiresAtMs
        val nearExpiry = expiresAt > 0L && (expiresAt - System.currentTimeMillis()) < 120_000L

        if (refresh.isBlank() || clientId.isBlank()) {
            return@withLock current
        }
        if (!forceRefresh && current.isNotBlank() && !nearExpiry) {
            return@withLock current
        }

        val res = refreshAccessToken(clientId, store.oauthClientSecret, refresh)
        res.onSuccess { tok ->
            store.saveOAuthTokens(tok.accessToken, tok.refreshToken, tok.expiresInSec)
            return@withLock tok.accessToken
        }
        return@withLock if (forceRefresh) "" else current
    }

    /**
     * Synchronous helper for player threads: returns a fresh token, refreshing if needed.
     */
    fun getValidAccessTokenBlocking(
        store: GoogleDriveStore,
        forceRefresh: Boolean = false
    ): String {
        val current = store.accessToken
        val refresh = store.refreshToken
        val clientId = store.oauthClientId
        val expiresAt = store.tokenExpiresAtMs
        val nearExpiry = expiresAt > 0L && (expiresAt - System.currentTimeMillis()) < 120_000L

        if (refresh.isBlank() || clientId.isBlank()) return current
        if (!forceRefresh && current.isNotBlank() && !nearExpiry) return current

        return synchronized(this) {
            val latest = store.accessToken
            val latestExpiry = store.tokenExpiresAtMs
            val stillNearExpiry = latestExpiry > 0L && (latestExpiry - System.currentTimeMillis()) < 120_000L
            if (!forceRefresh && latest.isNotBlank() && !stillNearExpiry) return@synchronized latest

            val params = linkedMapOf(
                "client_id" to clientId.trim(),
                "refresh_token" to refresh.trim(),
                "grant_type" to "refresh_token"
            )
            if (store.oauthClientSecret.isNotBlank()) {
                params["client_secret"] = store.oauthClientSecret.trim()
            }
            val refreshed = runCatching {
                val (status, body) = postForm(TOKEN_ENDPOINT, params)
                if (status !in 200..299) return@runCatching null
                val json = JSONObject(body)
                val tok = json.optString("access_token", "").takeIf { it.isNotBlank() } ?: return@runCatching null
                val rot = json.optString("refresh_token", "").takeIf { it.isNotBlank() }
                val exp = json.optLong("expires_in", 3600L)
                store.saveOAuthTokens(tok, rot, exp)
                tok
            }.getOrNull()
            refreshed ?: if (forceRefresh) "" else latest
        }
    }

    suspend fun fetchAccountInfo(accessToken: String): Result<AccountInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val conn = (URL(ABOUT_ENDPOINT).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 12_000
                setRequestProperty("Authorization", "Bearer $accessToken")
            }
            try {
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                val body = stream?.let { BufferedReader(InputStreamReader(it)).use { r -> r.readText() } } ?: ""
                if (code !in 200..299) throw RuntimeException("HTTP $code fetching account info")
                val user = JSONObject(body).optJSONObject("user")
                AccountInfo(
                    email = user?.optString("emailAddress", "").orEmpty(),
                    displayName = user?.optString("displayName", "").orEmpty()
                )
            } finally {
                conn.disconnect()
            }
        }
    }

    suspend fun completeSignInWithCode(
        store: GoogleDriveStore,
        session: PkceSession,
        codeOrUrl: String,
        validatedStateFromLoopback: String? = null
    ): Result<AccountInfo> = withContext(Dispatchers.IO) {
        runCatching {
            if (session.isExpired) {
                throw IllegalStateException("Google sign-in session expired. Please start sign-in again.")
            }
            val parsed = parseCallbackParams(codeOrUrl)
            val code: String
            val state: String?
            if (validatedStateFromLoopback != null) {
                // TV-native loopback already extracted and matched query parameters directly
                code = codeOrUrl.trim().takeIf { it.isNotBlank() }
                    ?: throw IllegalArgumentException("Google did not return an authorization code.")
                state = validatedStateFromLoopback
            } else {
                if (!parsed.error.isNullOrBlank()) {
                    val reason = parsed.errorDescription ?: parsed.error
                    throw IllegalStateException("Google sign-in cancelled or denied: $reason")
                }
                code = parsed.code
                    ?: throw IllegalArgumentException("Paste the full HTTPS callback URL containing both code and state.")
                state = parsed.state
            }
            if (!stateMatches(session.state, state)) {
                throw SecurityException("OAuth state validation failed (possible CSRF or stale link). Please retry.")
            }
            val tokens = exchangeCodeForTokens(
                clientId = store.oauthClientId,
                clientSecret = store.oauthClientSecret,
                redirectUri = session.redirectUri,
                code = code,
                codeVerifier = session.codeVerifier
            ).getOrThrow()
            store.saveOAuthTokens(tokens.accessToken, tokens.refreshToken, tokens.expiresInSec)
            val info = fetchAccountInfo(tokens.accessToken).getOrDefault(AccountInfo("", ""))
            store.accountEmail = info.email
            store.accountName = info.displayName
            info
        }
    }

    suspend fun revokeToken(token: String) = withContext(Dispatchers.IO) {
        if (token.isBlank()) return@withContext
        runCatching {
            postForm(REVOKE_ENDPOINT, mapOf("token" to token.trim()))
        }
    }

    private fun postForm(urlStr: String, params: Map<String, String>): Pair<Int, String> {
        val formBody = params.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }.toByteArray(Charsets.UTF_8)

        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            doOutput = true
            connectTimeout = 12_000
            readTimeout = 15_000
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            setFixedLengthStreamingMode(formBody.size)
        }
        return try {
            conn.outputStream.use { it.write(formBody) }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = stream?.let { BufferedReader(InputStreamReader(it)).use { r -> r.readText() } } ?: ""
            code to body
        } finally {
            conn.disconnect()
        }
    }

    private fun parseOAuthError(body: String, status: Int): String {
        return runCatching {
            val obj = JSONObject(body)
            val desc = obj.optString("error_description", "").takeIf { it.isNotBlank() }
            val err = obj.optString("error", "").takeIf { it.isNotBlank() }
            when {
                desc != null && err != null -> "$desc ($err)"
                desc != null -> desc
                err != null -> "Google OAuth error: $err"
                else -> "HTTP $status from Google OAuth"
            }
        }.getOrElse { "HTTP $status from Google OAuth" }
    }
}
