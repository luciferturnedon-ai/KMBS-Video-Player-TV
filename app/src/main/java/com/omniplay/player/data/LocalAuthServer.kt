package com.omniplay.player.data

import android.net.Uri
import com.omniplay.player.model.NetworkServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.UUID

/**
 * Lightweight local HTTP helper for **Amazon Firestick & Android TV** (zero external dependencies):
 *
 * 1. **TV-Native Loopback OAuth Callback Server** (`127.0.0.1:<ephemeral>/callback`) — runs ON THE TV
 *    itself for RFC 8252 loopback redirects when Google Sign-In opens in the TV browser (Silk/Chrome).
 *    Never used on the phone.
 * 2. **Wi-Fi Phone Setup Server** (`0.0.0.0:8765`, PIN-protected) — lets you paste credentials from
 *    your phone keyboard and tap **"Start Google Sign-In on TV"** so the TV handles its own OAuth
 *    callback. Supports an optional user-provided **trusted HTTPS** callback URL for phone-only auth,
 *    strictly forbidding `http://`, phone `localhost`, LAN IPs, and deprecated OOB URIs.
 */
object LocalAuthServer {

    private var loopbackSocket: ServerSocket? = null
    private var loopbackJob: Job? = null

    private var setupSocket: ServerSocket? = null
    private var setupJob: Job? = null

    @Volatile
    private var activePin: String = ""

    @Volatile
    private var failedPinAttempts: Int = 0

    @Volatile
    private var pinLockoutUntilMs: Long = 0L

    @Volatile
    private var pendingHttpsPkce: GoogleOAuthClient.PkceSession? = null

    private val pinLock = Any()

    data class SetupCallbacks(
        val onGoogleConnected: () -> Unit,
        val onDriveConfigSaved: () -> Unit,
        val onStartTvOAuth: () -> Unit,
        val onCloudServerAdded: (NetworkServer) -> Unit
    )

    data class PhoneSetupInfo(
        val url: String,
        val pin: String
    )

    fun startLoopbackOAuthListener(
        scope: CoroutineScope,
        clientId: String,
        onCodeReceived: (session: GoogleOAuthClient.PkceSession, code: String, state: String) -> Unit,
        onError: (String) -> Unit
    ): GoogleOAuthClient.PkceSession {
        stopLoopbackListener()
        val server = ServerSocket(0, 4, Inet4Address.getByName("127.0.0.1"))
        loopbackSocket = server
        val port = server.localPort
        val redirectUri = "http://127.0.0.1:$port/callback"
        val session = GoogleOAuthClient.createPkceSession(clientId, redirectUri)

        loopbackJob = scope.launch(Dispatchers.IO) {
            var completed = false
            val deadlineMs = System.currentTimeMillis() + 300_000L // 5 minutes
            try {
                while (!server.isClosed && !completed) {
                    val remainingMs = (deadlineMs - System.currentTimeMillis()).toInt()
                    if (remainingMs <= 0) {
                        withContext(Dispatchers.Main) { onError("Google sign-in timed out. Please try again.") }
                        break
                    }
                    server.soTimeout = remainingMs
                    val socket = try {
                        server.accept()
                    } catch (_: SocketTimeoutException) {
                        withContext(Dispatchers.Main) { onError("Google sign-in timed out. Please try again.") }
                        break
                    }
                    socket.use { client ->
                        val requestLine = readRequestLineAndDrain(client)
                        val rawTarget = requestLine.split(" ").getOrNull(1) ?: "/"
                        val pathOnly = rawTarget.substringBefore("?")
                        // Ignore browser side-requests (e.g. /favicon.ico) so callback listener stays alive
                        if (pathOnly != "/callback") {
                            sendHtml(client, 404, resultHtml("Waiting", "Waiting for Google sign-in callback…", false))
                            return@use
                        }
                        val uri = Uri.parse("http://127.0.0.1:$port$rawTarget")
                        val err = uri.getQueryParameter("error")
                        val errDesc = uri.getQueryParameter("error_description")
                        val code = uri.getQueryParameter("code")
                        val state = uri.getQueryParameter("state")
                        completed = true
                        when {
                            !err.isNullOrBlank() -> {
                                val detail = errDesc ?: err
                                sendHtml(
                                    client,
                                    400,
                                    resultHtml("Sign-in cancelled", "Google returned: $detail. You can return to KMBS Video Player TV.", false)
                                )
                                withContext(Dispatchers.Main) { onError("Google sign-in cancelled or denied: $detail") }
                            }
                            !GoogleOAuthClient.stateMatches(session.state, state) -> {
                                sendHtml(
                                    client,
                                    400,
                                    resultHtml("Session mismatch", "Security state check failed. Please restart sign-in from KMBS Video Player TV.", false)
                                )
                                withContext(Dispatchers.Main) { onError("OAuth state validation failed (CSRF protection). Please retry.") }
                            }
                            !code.isNullOrBlank() && state != null -> {
                                sendHtml(
                                    client,
                                    200,
                                    resultHtml("Connected!", "Google Drive is linked to your TV. Return to KMBS Video Player TV now.", true)
                                )
                                withContext(Dispatchers.Main) { onCodeReceived(session, code, state) }
                            }
                            else -> {
                                sendHtml(
                                    client,
                                    400,
                                    resultHtml("No code received", "Please try signing in again from KMBS Video Player TV.", false)
                                )
                                withContext(Dispatchers.Main) { onError("Google did not return an authorization code.") }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                if (!server.isClosed && !completed) {
                    withContext(Dispatchers.Main) { onError("Sign-in interrupted: ${e.message ?: "connection error"}") }
                }
            } finally {
                stopLoopbackListener()
            }
        }
        return session
    }

    fun stopLoopbackListener() {
        runCatching { loopbackSocket?.close() }
        loopbackSocket = null
        loopbackJob?.cancel()
        loopbackJob = null
    }

    fun startPhoneSetupServer(
        scope: CoroutineScope,
        driveStore: GoogleDriveStore,
        serverStore: NetworkServerStore,
        callbacks: SetupCallbacks
    ): PhoneSetupInfo? {
        stopPhoneSetupServer()
        val ip = findLanIpv4Address() ?: return null
        val pin = (1000 + SecureRandom().nextInt(9000)).toString()
        synchronized(pinLock) {
            activePin = pin
            failedPinAttempts = 0
            pinLockoutUntilMs = 0L
        }
        pendingHttpsPkce = null

        val server = runCatching { ServerSocket(8765, 8) }
            .getOrElse { runCatching { ServerSocket(0, 8) }.getOrNull() ?: return null }
        setupSocket = server
        val port = server.localPort

        setupJob = scope.launch(Dispatchers.IO) {
            try {
                while (!server.isClosed) {
                    val client = runCatching { server.accept() }.getOrNull() ?: break
                    launch(Dispatchers.IO) {
                        client.use { sock ->
                            handleSetupRequest(sock, driveStore, serverStore, callbacks)
                        }
                    }
                }
            } catch (_: Exception) {
                // Server stopped
            }
        }
        return PhoneSetupInfo(url = "http://$ip:$port", pin = pin)
    }

    fun stopPhoneSetupServer() {
        runCatching { setupSocket?.close() }
        setupSocket = null
        setupJob?.cancel()
        setupJob = null
        pendingHttpsPkce = null
        synchronized(pinLock) {
            activePin = ""
            failedPinAttempts = 0
            pinLockoutUntilMs = 0L
        }
    }

    private fun verifyPin(submitted: String?): Pair<Boolean, String?> {
        synchronized(pinLock) {
            val now = System.currentTimeMillis()
            if (now < pinLockoutUntilMs) {
                val secs = ((pinLockoutUntilMs - now) / 1000L).coerceAtLeast(1L)
                return false to "Too many wrong PIN attempts. Wait ${secs}s and retry."
            }
            val expected = activePin
            val ok = expected.isNotEmpty() &&
                !submitted.isNullOrBlank() &&
                MessageDigest.isEqual(
                    expected.toByteArray(Charsets.UTF_8),
                    submitted.trim().toByteArray(Charsets.UTF_8)
                )
            if (ok) {
                failedPinAttempts = 0
                return true to null
            }
            failedPinAttempts++
            if (failedPinAttempts >= 5) {
                pinLockoutUntilMs = now + 30_000L
                failedPinAttempts = 0
                return false to "Wrong PIN 5 times. Locked for 30 seconds."
            }
            return false to "Wrong 4-digit PIN. Check the PIN displayed on your TV."
        }
    }

    private suspend fun handleSetupRequest(
        client: Socket,
        driveStore: GoogleDriveStore,
        serverStore: NetworkServerStore,
        callbacks: SetupCallbacks
    ) {
        val reader = BufferedReader(InputStreamReader(client.getInputStream(), Charsets.UTF_8))
        val requestLine = reader.readLine() ?: return
        val parts = requestLine.split(" ")
        val method = parts.getOrNull(0) ?: "GET"
        val rawPath = parts.getOrNull(1) ?: "/"
        val path = rawPath.substringBefore("?")

        var contentLength = 0
        while (true) {
            val line = reader.readLine() ?: break
            if (line.isEmpty()) break
            if (line.startsWith("Content-Length:", ignoreCase = true)) {
                contentLength = line.substringAfter(":").trim().toIntOrNull() ?: 0
            }
        }
        val bodyText = if (method.equals("POST", true) && contentLength in 1..65_536) {
            val buf = CharArray(contentLength)
            var total = 0
            while (total < contentLength) {
                val n = reader.read(buf, total, contentLength - total)
                if (n <= 0) break
                total += n
            }
            String(buf, 0, total)
        } else ""

        val form = parseForm(bodyText)
        val activeHttpsAuthUrl = pendingHttpsPkce?.takeUnless { it.isExpired }?.authUrl

        when {
            method == "GET" && path == "/" -> {
                sendHtml(client, 200, setupPageHtml(driveStore, statusMsg = null, isError = false, httpsAuthUrl = activeHttpsAuthUrl))
            }
            method == "POST" && path == "/save-drive" -> {
                val (pinOk, pinErr) = verifyPin(form["pin"])
                if (!pinOk) {
                    sendHtml(client, 403, setupPageHtml(driveStore, pinErr, true, activeHttpsAuthUrl))
                    return
                }
                form["client_id"]?.trim()?.takeIf { it.isNotBlank() }?.let { driveStore.oauthClientId = it }
                form["client_secret"]?.trim()?.takeIf { it.isNotBlank() }?.let { driveStore.oauthClientSecret = it }
                form["api_key"]?.trim()?.takeIf { it.isNotBlank() }?.let { driveStore.apiKey = it }
                form["root_folder"]?.trim()?.takeIf { it.isNotBlank() }?.let { raw ->
                    driveStore.rootFolderId = GoogleDriveClient.extractDriveId(raw) ?: raw
                }

                // Optional trusted HTTPS callback service (strictly rejects http://, localhost, LAN IPs, OOB)
                val rawHttpsCallback = form["https_callback"]?.trim().orEmpty()
                if (rawHttpsCallback.isNotEmpty()) {
                    if (!GoogleOAuthClient.isValidHttpsCallbackUrl(rawHttpsCallback)) {
                        sendHtml(
                            client,
                            400,
                            setupPageHtml(
                                driveStore,
                                "Rejected callback URL: must be a public HTTPS URL (no http://, localhost, 127.0.0.1, or LAN IP).",
                                true,
                                activeHttpsAuthUrl
                            )
                        )
                        return
                    }
                    driveStore.customHttpsRedirectUri = rawHttpsCallback
                } else {
                    driveStore.customHttpsRedirectUri = ""
                }

                val savedHttps = driveStore.customHttpsRedirectUri
                val newHttpsSession = if (
                    driveStore.oauthClientId.isNotBlank() &&
                    savedHttps.isNotBlank() &&
                    GoogleOAuthClient.isValidHttpsCallbackUrl(savedHttps)
                ) {
                    GoogleOAuthClient.createPkceSession(driveStore.oauthClientId, savedHttps)
                } else null
                pendingHttpsPkce = newHttpsSession

                withContext(Dispatchers.Main) { callbacks.onDriveConfigSaved() }
                val msg = if (newHttpsSession != null) {
                    "Saved! You can now start TV-native sign-in OR use your trusted HTTPS callback below."
                } else {
                    "Saved! Tap 'Start Google Sign-In on TV' below — the TV browser handles the callback directly (no localhost error!)."
                }
                sendHtml(client, 200, setupPageHtml(driveStore, msg, false, newHttpsSession?.authUrl))
            }
            method == "POST" && path == "/start-tv-oauth" -> {
                val (pinOk, pinErr) = verifyPin(form["pin"])
                if (!pinOk) {
                    sendHtml(client, 403, setupPageHtml(driveStore, pinErr, true, activeHttpsAuthUrl))
                    return
                }
                if (driveStore.oauthClientId.isBlank()) {
                    sendHtml(client, 400, setupPageHtml(driveStore, "Save your Desktop OAuth Client ID first (Step 1).", true, activeHttpsAuthUrl))
                    return
                }
                withContext(Dispatchers.Main) { callbacks.onStartTvOAuth() }
                sendHtml(
                    client,
                    200,
                    setupPageHtml(
                        driveStore,
                        "Opening Google Sign-In on your TV now! Approve permissions on the TV browser — the callback completes directly on the TV.",
                        false,
                        activeHttpsAuthUrl
                    )
                )
            }
            method == "POST" && path == "/complete-oauth" -> {
                val (pinOk, pinErr) = verifyPin(form["pin"])
                if (!pinOk) {
                    sendHtml(client, 403, setupPageHtml(driveStore, pinErr, true, activeHttpsAuthUrl))
                    return
                }
                val pkce = pendingHttpsPkce
                if (pkce == null || pkce.isExpired || driveStore.oauthClientId.isBlank()) {
                    pendingHttpsPkce = null
                    sendHtml(
                        client,
                        400,
                        setupPageHtml(
                            driveStore,
                            "No active HTTPS OAuth session (or it expired). Save your HTTPS callback URL in Step 1 first.",
                            true,
                            null
                        )
                    )
                    return
                }
                val pasted = form["callback_url"].orEmpty()
                val res = GoogleOAuthClient.completeSignInWithCode(driveStore, pkce, pasted)
                res.onSuccess { info ->
                    pendingHttpsPkce = null
                    withContext(Dispatchers.Main) { callbacks.onGoogleConnected() }
                    val who = info.email.ifBlank { info.displayName }.ifBlank { "your Google Account" }
                    sendHtml(client, 200, setupPageHtml(driveStore, "Connected as $who! Your TV is signed in permanently.", false, null))
                }.onFailure { err ->
                    sendHtml(client, 400, setupPageHtml(driveStore, "Sign-in failed: ${err.message}", true, pkce.authUrl))
                }
            }
            method == "POST" && path == "/add-cloud" -> {
                val (pinOk, pinErr) = verifyPin(form["pin"])
                if (!pinOk) {
                    sendHtml(client, 403, setupPageHtml(driveStore, pinErr, true, activeHttpsAuthUrl))
                    return
                }
                val host = form["host"].orEmpty().trim()
                if (host.isBlank()) {
                    sendHtml(client, 400, setupPageHtml(driveStore, "Enter a cloud server host or WebDAV URL.", true, activeHttpsAuthUrl))
                    return
                }
                val protocol = form["protocol"].orEmpty().trim().lowercase().ifBlank { "webdavs" }
                val server = NetworkServer(
                    id = UUID.randomUUID().toString(),
                    name = form["name"].orEmpty().trim().ifBlank { host },
                    protocol = protocol,
                    host = host.removePrefix("https://").removePrefix("http://").removePrefix("webdavs://").removePrefix("webdav://").substringBefore("/"),
                    path = form["path"].orEmpty().trim().ifBlank {
                        val cleaned = host.removePrefix("https://").removePrefix("http://").removePrefix("webdavs://").removePrefix("webdav://")
                        cleaned.substringAfter("/", "")
                    },
                    username = form["username"].orEmpty().trim(),
                    password = form["password"].orEmpty()
                )
                serverStore.addServer(server)
                withContext(Dispatchers.Main) { callbacks.onCloudServerAdded(server) }
                sendHtml(client, 200, setupPageHtml(driveStore, "Added '${server.name}' (${protocol.uppercase()}) to your TV's Network / Cloud tab!", false, activeHttpsAuthUrl))
            }
            else -> {
                sendHtml(client, 404, resultHtml("Not found", "Open / on your phone browser.", false))
            }
        }
    }

    private fun readRequestLineAndDrain(client: Socket): String {
        val reader = BufferedReader(InputStreamReader(client.getInputStream(), Charsets.UTF_8))
        val firstLine = reader.readLine() ?: ""
        while (true) {
            val line = reader.readLine() ?: break
            if (line.isEmpty()) break
        }
        return firstLine
    }

    private fun parseForm(raw: String): Map<String, String> {
        if (raw.isBlank()) return emptyMap()
        val map = LinkedHashMap<String, String>()
        for (pair in raw.split("&")) {
            val idx = pair.indexOf('=')
            if (idx <= 0) continue
            val k = runCatching { URLDecoder.decode(pair.substring(0, idx), "UTF-8") }.getOrDefault("")
            val v = runCatching { URLDecoder.decode(pair.substring(idx + 1), "UTF-8") }.getOrDefault("")
            if (k.isNotEmpty()) map[k] = v
        }
        return map
    }

    private fun sendHtml(client: Socket, statusCode: Int, html: String) {
        val reason = when (statusCode) {
            200 -> "OK"
            400 -> "Bad Request"
            403 -> "Forbidden"
            else -> "Not Found"
        }
        val body = html.toByteArray(Charsets.UTF_8)
        val headers = "HTTP/1.1 $statusCode $reason\r\n" +
            "Content-Type: text/html; charset=utf-8\r\n" +
            "Content-Length: ${body.size}\r\n" +
            "Cache-Control: no-store, no-cache, must-revalidate\r\n" +
            "Pragma: no-cache\r\n" +
            "X-Content-Type-Options: nosniff\r\n" +
            "X-Frame-Options: DENY\r\n" +
            "Referrer-Policy: no-referrer\r\n" +
            "Connection: close\r\n\r\n"
        val out = client.getOutputStream()
        out.write(headers.toByteArray(Charsets.UTF_8))
        out.write(body)
        out.flush()
    }

    private fun findLanIpv4Address(): String? {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching null
            val candidates = mutableListOf<String>()
            for (intf in interfaces) {
                if (!intf.isUp || intf.isLoopback) continue
                for (addr in intf.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        if (ip.startsWith("192.168.") || ip.startsWith("10.") || ip.startsWith("172.")) {
                            candidates.add(ip)
                        }
                    }
                }
            }
            candidates.firstOrNull()
        }.getOrNull()
    }

    private fun escapeHtml(s: String): String = s
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
        .replace("'", "&#39;")

    private fun resultHtml(title: String, msg: String, ok: Boolean): String = """
        <!DOCTYPE html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
        <title>${escapeHtml(title)}</title>
        <style>body{background:#090D16;color:#EEF2FF;font-family:system-ui,sans-serif;display:flex;align-items:center;justify-content:center;min-height:100vh;margin:0;padding:24px;box-sizing:border-box}
        .card{background:#111827;border:1px solid ${if (ok) "#22D3EE" else "#FB7185"};border-radius:16px;padding:28px;max-width:440px;text-align:center}
        h1{margin:0 0 12px;color:${if (ok) "#22D3EE" else "#FB7185"};font-size:24px}p{color:#B8C4DC;line-height:1.5}</style></head>
        <body><div class="card"><h1>${escapeHtml(title)}</h1><p>${escapeHtml(msg)}</p></div></body></html>
    """.trimIndent()

    private fun setupPageHtml(
        store: GoogleDriveStore,
        statusMsg: String?,
        isError: Boolean,
        httpsAuthUrl: String?
    ): String {
        val statusHtml = if (!statusMsg.isNullOrBlank()) {
            val border = if (isError) "#FB7185" else "#34D399"
            "<div class='banner' style='border-color:$border;color:$border'>${escapeHtml(statusMsg)}</div>"
        } else ""
        val accountHtml = if (store.accountEmail.isNotBlank()) {
            "<p class='ok'>Signed in on TV as <b>${escapeHtml(store.accountEmail)}</b></p>"
        } else ""
        val tvSignInCard = if (store.oauthClientId.isNotBlank()) {
            """
            <div class='card'>
              <h2>Step 2 (Recommended): Sign in on Your TV</h2>
              <p>Tap below to launch Google Sign-In directly in the <b>TV browser</b>. Google redirects back to the TV's own loopback listener — <b>no ERR_CONNECTION_REFUSED</b>, no copy/paste, and tokens are encrypted in Android Keystore on the TV.</p>
              <form method='POST' action='/start-tv-oauth'>
                <label>TV 4-Digit PIN</label><input name='pin' maxlength='4' inputmode='numeric' required placeholder='PIN from TV screen'>
                <button type='submit' class='btn-green'>Start Google Sign-In on TV</button>
              </form>
            </div>
            """.trimIndent()
        } else ""
        val httpsFallbackCard = if (!httpsAuthUrl.isNullOrBlank()) {
            """
            <div class='card'>
              <h2>Optional: Phone Sign-In via Your HTTPS Callback Service</h2>
              <p>1. Sign in with Google on this phone using your configured HTTPS callback URL:</p>
              <p><a class='btn' href='${escapeHtml(httpsAuthUrl)}' target='_blank' rel='noreferrer noopener'>Open Google Sign-In (HTTPS)</a></p>
              <p>2. Paste the redirected <b>HTTPS</b> callback URL (must contain both <code>code</code> and <code>state</code>):</p>
              <form method='POST' action='/complete-oauth'>
                <label>TV 4-Digit PIN</label><input name='pin' maxlength='4' inputmode='numeric' required placeholder='PIN from TV screen'>
                <label>HTTPS Callback URL</label><input name='callback_url' required placeholder='https://your-callback.example/callback?code=...&amp;state=...'>
                <button type='submit'>Verify State &amp; Finish Sign-In</button>
              </form>
            </div>
            """.trimIndent()
        } else ""

        return """
        <!DOCTYPE html><html><head><meta name="viewport" content="width=device-width,initial-scale=1">
        <title>KMBS Video Player TV — Phone Setup</title>
        <style>
          body{background:#090D16;color:#EEF2FF;font-family:system-ui,sans-serif;margin:0;padding:16px}
          .wrap{max-width:520px;margin:0 auto}
          h1{font-size:20px;margin:6px 0 4px;color:#22D3EE}
          h2{font-size:15px;margin:0 0 8px;color:#EEF2FF}
          p,li{font-size:13px;color:#B8C4DC;line-height:1.45}
          .card{background:#111827;border:1px solid #24324A;border-radius:14px;padding:16px;margin:14px 0}
          .banner{background:#111827;border:1.5px solid #34D399;border-radius:12px;padding:12px;margin:12px 0;font-size:13px;font-weight:600}
          .ok{color:#34D399;font-size:13px}
          label{display:block;font-size:12px;color:#9FB0CC;margin:10px 0 4px}
          input,select{width:100%;box-sizing:border-box;background:#090D16;color:#EEF2FF;border:1px solid #2B3B57;border-radius:10px;padding:10px;font-size:14px}
          button,.btn{display:inline-block;width:100%;box-sizing:border-box;text-align:center;text-decoration:none;background:#22D3EE;color:#04131E;font-weight:700;border:none;border-radius:10px;padding:11px;margin-top:12px;font-size:14px;cursor:pointer}
          .btn-green{background:#34D399;color:#041A12}
          code{background:#1C263B;padding:2px 5px;border-radius:5px;color:#22D3EE}
        </style></head>
        <body><div class='wrap'>
          <h1>KMBS Video Player TV</h1>
          <p>Phone helper for Firestick &amp; Android TV. Credentials entered here go straight to your TV — client secrets are never embedded in this page.</p>
          $accountHtml
          $statusHtml

          <div class='card'>
            <h2>Step 1: Google Drive Credentials (One-Time Setup)</h2>
            <p>In Google Cloud Console (<b>APIs &amp; Services → Credentials → Create OAuth client ID</b>), choose <b>Desktop app</b> (recommended for TV-native loopback OAuth with full Drive read access).</p>
            <form method='POST' action='/save-drive' autocomplete='off'>
              <label>TV 4-Digit PIN</label><input name='pin' maxlength='4' inputmode='numeric' required placeholder='PIN from TV screen'>
              <label>OAuth Client ID</label><input name='client_id' value='${escapeHtml(store.oauthClientId)}' placeholder='xxxx.apps.googleusercontent.com'>
              <label>OAuth Client Secret (stored encrypted on TV only)</label><input name='client_secret' type='password' placeholder='${if (store.oauthClientSecret.isNotBlank()) "Saved (leave blank to keep)" else "GOCSPX-..."}'>
              <label>Root Folder ID or URL (optional)</label><input name='root_folder' value='${escapeHtml(store.rootFolderId)}' placeholder='root or paste folder link'>
              <label>API Key (optional, public folders only)</label><input name='api_key' type='password' placeholder='${if (store.apiKey.isNotBlank()) "Saved (leave blank to keep)" else "AIza..."}'>
              <label>Trusted HTTPS Callback URL (optional — leave blank for TV-native sign-in)</label><input name='https_callback' value='${escapeHtml(store.customHttpsRedirectUri)}' placeholder='https://your-callback.example/callback'>
              <button type='submit'>Save Settings to TV</button>
            </form>
          </div>

          $tvSignInCard
          $httpsFallbackCard

          <div class='card'>
            <h2>Add Cloud Drive / NAS with Username &amp; Password</h2>
            <p>Works directly with <b>Nextcloud, OwnCloud, Koofr, pCloud WebDAV, InfiniCLOUD, Synology, SMB, FTP &amp; SFTP</b> using your actual username/email and password.</p>
            <form method='POST' action='/add-cloud' autocomplete='off'>
              <label>TV 4-Digit PIN</label><input name='pin' maxlength='4' inputmode='numeric' required placeholder='PIN from TV screen'>
              <label>Type</label>
              <select name='protocol'>
                <option value='webdavs'>WebDAV HTTPS (Cloud Drive)</option>
                <option value='webdav'>WebDAV HTTP</option>
                <option value='smb'>SMB (Windows / NAS Share)</option>
                <option value='ftp'>FTP</option>
                <option value='sftp'>SFTP</option>
              </select>
              <label>Display Name</label><input name='name' placeholder='My Cloud Drive'>
              <label>Host / Domain</label><input name='host' required placeholder='webdav.pcloud.com or 192.168.1.10'>
              <label>Folder / Path (optional)</label><input name='path' placeholder='remote.php/dav/files/you'>
              <label>Username / Email</label><input name='username' placeholder='you@example.com'>
              <label>Password</label><input name='password' type='password' placeholder='Password or App Password'>
              <button type='submit'>Save Cloud Drive to TV</button>
            </form>
          </div>
        </div></body></html>
        """.trimIndent()
    }
}
