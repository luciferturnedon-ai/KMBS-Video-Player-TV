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
import java.net.URLDecoder
import java.security.SecureRandom
import java.util.UUID

/**
 * Lightweight local HTTP helper for **Amazon Firestick & Android TV** (zero external dependencies):
 *
 * 1. **Loopback OAuth Callback Server** (`127.0.0.1:<freePort>/callback`) — catches Google's
 *    redirect automatically when signing in with the Firestick's built-in Silk/TV browser.
 * 2. **Wi-Fi Phone Setup Server** (`0.0.0.0:8765`) — opens a dark-mode setup page on your phone
 *    on the same Wi-Fi (PIN-protected) so you never have to type long OAuth IDs, passwords, or
 *    folder links with a Firestick remote!
 */
object LocalAuthServer {

    private var loopbackSocket: ServerSocket? = null
    private var loopbackJob: Job? = null

    private var setupSocket: ServerSocket? = null
    private var setupJob: Job? = null
    private var activePin: String = ""

    data class SetupCallbacks(
        val onGoogleConnected: () -> Unit,
        val onDriveConfigSaved: () -> Unit,
        val onCloudServerAdded: (NetworkServer) -> Unit
    )

    data class PhoneSetupInfo(
        val url: String,
        val pin: String
    )

    fun startLoopbackOAuthListener(
        scope: CoroutineScope,
        clientId: String,
        onCodeReceived: (session: GoogleOAuthClient.PkceSession, code: String) -> Unit,
        onError: (String) -> Unit
    ): GoogleOAuthClient.PkceSession {
        stopLoopbackListener()
        val server = ServerSocket(0, 4, Inet4Address.getByName("127.0.0.1"))
        loopbackSocket = server
        val port = server.localPort
        val redirectUri = "http://127.0.0.1:$port/callback"
        val session = GoogleOAuthClient.createPkceSession(clientId, redirectUri)
        loopbackJob = scope.launch(Dispatchers.IO) {
            try {
                server.soTimeout = 300_000 // 5 minutes
                val socket = server.accept()
                socket.use { client ->
                    val requestLine = readRequestLineAndDrain(client)
                    val path = requestLine.split(" ").getOrNull(1) ?: "/"
                    val uri = Uri.parse("http://127.0.0.1:$port$path")
                    val err = uri.getQueryParameter("error")
                    val code = uri.getQueryParameter("code")
                    val state = uri.getQueryParameter("state")
                    when {
                        !err.isNullOrBlank() -> {
                            sendHtml(client, 400, resultHtml("Sign-in cancelled", "Google returned: $err. You can return to KMBS Video Player TV.", false))
                            withContext(Dispatchers.Main) { onError("Google sign-in denied: $err") }
                        }
                        state != session.state -> {
                            sendHtml(client, 400, resultHtml("Session mismatch", "Please return to KMBS Video Player TV and try again.", false))
                            withContext(Dispatchers.Main) { onError("OAuth state mismatch. Please retry.") }
                        }
                        !code.isNullOrBlank() -> {
                            sendHtml(client, 200, resultHtml("Connected!", "You can close this browser tab and return to KMBS Video Player TV.", true))
                            withContext(Dispatchers.Main) { onCodeReceived(session, code) }
                        }
                        else -> {
                            sendHtml(client, 400, resultHtml("No code received", "Please try signing in again from KMBS Video Player TV.", false))
                            withContext(Dispatchers.Main) { onError("Google did not return an authorization code.") }
                        }
                    }
                }
            } catch (_: Exception) {
                // Closed/cancelled or timed out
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
        activePin = pin

        val server = runCatching { ServerSocket(8765, 8) }
            .getOrElse { runCatching { ServerSocket(0, 8) }.getOrNull() ?: return null }
        setupSocket = server
        val port = server.localPort

        var pendingPkce: GoogleOAuthClient.PkceSession? = null

        setupJob = scope.launch(Dispatchers.IO) {
            try {
                while (!server.isClosed) {
                    val client = runCatching { server.accept() }.getOrNull() ?: break
                    launch(Dispatchers.IO) {
                        client.use { sock ->
                            handleSetupRequest(sock, driveStore, serverStore, callbacks,
                                getPkce = { pendingPkce },
                                setPkce = { pendingPkce = it }
                            )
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
        activePin = ""
    }

    private suspend fun handleSetupRequest(
        client: Socket,
        driveStore: GoogleDriveStore,
        serverStore: NetworkServerStore,
        callbacks: SetupCallbacks,
        getPkce: () -> GoogleOAuthClient.PkceSession?,
        setPkce: (GoogleOAuthClient.PkceSession?) -> Unit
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

        when {
            method == "GET" && path == "/" -> {
                sendHtml(client, 200, setupPageHtml(driveStore, statusMsg = null, isError = false, authUrl = getPkce()?.authUrl))
            }
            method == "POST" && path == "/save-drive" -> {
                if (form["pin"]?.trim() != activePin) {
                    sendHtml(client, 403, setupPageHtml(driveStore, "Wrong 4-digit PIN. Check the PIN displayed on your TV.", true, null))
                    return
                }
                form["client_id"]?.trim()?.takeIf { it.isNotBlank() }?.let { driveStore.oauthClientId = it }
                form["client_secret"]?.trim()?.let { if (it.isNotBlank()) driveStore.oauthClientSecret = it }
                form["api_key"]?.trim()?.let { if (it.isNotBlank()) driveStore.apiKey = it }
                form["root_folder"]?.trim()?.takeIf { it.isNotBlank() }?.let { raw ->
                    driveStore.rootFolderId = GoogleDriveClient.extractDriveId(raw) ?: raw
                }
                val newSession = if (driveStore.oauthClientId.isNotBlank()) {
                    GoogleOAuthClient.createPkceSession(driveStore.oauthClientId, GoogleOAuthClient.MANUAL_REDIRECT_URI)
                } else null
                setPkce(newSession)
                withContext(Dispatchers.Main) { callbacks.onDriveConfigSaved() }
                val msg = if (newSession != null) {
                    "Saved! Now tap 'Step 2: Sign in with Google on Phone' below."
                } else {
                    "Saved Google Drive settings to your TV."
                }
                sendHtml(client, 200, setupPageHtml(driveStore, msg, false, newSession?.authUrl))
            }
            method == "POST" && path == "/complete-oauth" -> {
                if (form["pin"]?.trim() != activePin) {
                    sendHtml(client, 403, setupPageHtml(driveStore, "Wrong 4-digit PIN. Check the PIN displayed on your TV.", true, getPkce()?.authUrl))
                    return
                }
                val pkce = getPkce()
                if (pkce == null || driveStore.oauthClientId.isBlank()) {
                    sendHtml(client, 400, setupPageHtml(driveStore, "Save your OAuth Client ID first (Step 1).", true, null))
                    return
                }
                val pasted = form["callback_url"].orEmpty()
                val res = GoogleOAuthClient.completeSignInWithCode(driveStore, pkce, pasted)
                res.onSuccess { info ->
                    setPkce(null)
                    withContext(Dispatchers.Main) { callbacks.onGoogleConnected() }
                    val who = info.email.ifBlank { info.displayName }.ifBlank { "your Google Account" }
                    sendHtml(client, 200, setupPageHtml(driveStore, "Connected as $who! Your Firestick TV is signed in permanently.", false, null))
                }.onFailure { err ->
                    sendHtml(client, 400, setupPageHtml(driveStore, "Sign-in failed: ${err.message}", true, pkce.authUrl))
                }
            }
            method == "POST" && path == "/add-cloud" -> {
                if (form["pin"]?.trim() != activePin) {
                    sendHtml(client, 403, setupPageHtml(driveStore, "Wrong 4-digit PIN. Check the PIN displayed on your TV.", true, getPkce()?.authUrl))
                    return
                }
                val host = form["host"].orEmpty().trim()
                if (host.isBlank()) {
                    sendHtml(client, 400, setupPageHtml(driveStore, "Enter a cloud server host or WebDAV URL.", true, getPkce()?.authUrl))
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
                sendHtml(client, 200, setupPageHtml(driveStore, "Added '${server.name}' (${protocol.uppercase()}) to your TV's Network / Cloud tab!", false, getPkce()?.authUrl))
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
        authUrl: String?
    ): String {
        val statusHtml = if (!statusMsg.isNullOrBlank()) {
            val border = if (isError) "#FB7185" else "#34D399"
            "<div class='banner' style='border-color:$border;color:$border'>${escapeHtml(statusMsg)}</div>"
        } else ""
        val accountHtml = if (store.accountEmail.isNotBlank()) {
            "<p class='ok'>Signed in on TV as <b>${escapeHtml(store.accountEmail)}</b></p>"
        } else ""
        val signInStep = if (!authUrl.isNullOrBlank()) {
            """
            <div class='card'>
              <h2>Step 2: Sign in with Gmail on this Phone</h2>
              <p>1. Tap the button below to sign in with your normal Gmail &amp; password on Google's official page and tap <b>Allow</b>.</p>
              <p><a class='btn' href='${escapeHtml(authUrl)}' target='_blank'>Open Google Sign-In</a></p>
              <p>2. After clicking Allow, your browser will show a page that can't connect (<code>127.0.0.1:18765/...</code>) — that's normal! Copy that full address bar URL and paste it below:</p>
              <form method='POST' action='/complete-oauth'>
                <label>TV 4-Digit PIN</label><input name='pin' maxlength='4' inputmode='numeric' required placeholder='PIN from TV screen'>
                <label>Redirect URL (or code)</label><input name='callback_url' required placeholder='http://127.0.0.1:18765/callback?code=...'>
                <button type='submit'>Finish Sign-In on TV</button>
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
          code{background:#1C263B;padding:2px 5px;border-radius:5px;color:#22D3EE}
        </style></head>
        <body><div class='wrap'>
          <h1>KMBS Video Player TV</h1>
          <p>Phone helper for Amazon Firestick &amp; Android TV — type with your phone keyboard instead of the TV remote.</p>
          $accountHtml
          $statusHtml

          <div class='card'>
            <h2>Step 1: Google Drive Permanent Sign-In (Desktop OAuth)</h2>
            <p>In Google Cloud Console (<b>APIs &amp; Services → Credentials → Create OAuth client ID</b>), choose <b>Desktop app</b> (required by Google for full Drive access) and paste below:</p>
            <form method='POST' action='/save-drive'>
              <label>TV 4-Digit PIN</label><input name='pin' maxlength='4' inputmode='numeric' required placeholder='PIN from TV screen'>
              <label>OAuth Client ID</label><input name='client_id' value='${escapeHtml(store.oauthClientId)}' placeholder='xxxx.apps.googleusercontent.com'>
              <label>OAuth Client Secret</label><input name='client_secret' type='password' placeholder='${if (store.oauthClientSecret.isNotBlank()) "Saved (leave blank to keep)" else "GOCSPX-..."}'>
              <label>Root Folder ID or URL (optional)</label><input name='root_folder' value='${escapeHtml(store.rootFolderId)}' placeholder='root or paste folder link'>
              <label>API Key (optional, public folders only)</label><input name='api_key' type='password' placeholder='${if (store.apiKey.isNotBlank()) "Saved (leave blank to keep)" else "AIza..."}'>
              <button type='submit'>Save &amp; Prepare Google Sign-In</button>
            </form>
          </div>

          $signInStep

          <div class='card'>
            <h2>Add Cloud Drive / NAS with Username &amp; Password</h2>
            <p>Works directly with <b>Nextcloud, OwnCloud, Koofr, pCloud WebDAV, InfiniCLOUD, Synology, SMB, FTP &amp; SFTP</b> using your actual username/email and password.</p>
            <form method='POST' action='/add-cloud'>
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
