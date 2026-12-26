package com.omniplay.player.data

import android.content.Context
import com.omniplay.player.model.CustomPlaylist
import com.omniplay.player.model.DriveSavedLink
import com.omniplay.player.model.EqualizerState
import com.omniplay.player.model.MediaItem
import com.omniplay.player.model.MediaKind
import com.omniplay.player.model.NetworkServer
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

class PlaylistStore(context: Context) {
    private val prefs = context.getSharedPreferences("omniplay_playlists", Context.MODE_PRIVATE)

    fun loadPlaylists(): List<CustomPlaylist> {
        val raw = prefs.getString(KEY_PLAYLISTS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.getJSONObject(i)
                    val itemsArr = obj.optJSONArray("items") ?: JSONArray()
                    val items = buildList {
                        for (j in 0 until itemsArr.length()) {
                            val itObj = itemsArr.getJSONObject(j)
                            add(
                                MediaItem(
                                    id = itObj.optString("id", UUID.randomUUID().toString()),
                                    uriString = itObj.getString("uri"),
                                    title = itObj.optString("title", "Media"),
                                    kind = runCatching {
                                        MediaKind.valueOf(itObj.optString("kind", "VIDEO"))
                                    }.getOrDefault(MediaKind.VIDEO),
                                    durationMs = itObj.optLong("dur", 0L),
                                    sizeBytes = itObj.optLong("size", 0L),
                                    extension = itObj.optString("ext", ""),
                                    artist = itObj.optString("artist", "").takeIf { it.isNotBlank() },
                                    folderName = itObj.optString("folder", "").takeIf { it.isNotBlank() },
                                    sourceLabel = itObj.optString("source", "").takeIf { it.isNotBlank() }
                                )
                            )
                        }
                    }
                    add(
                        CustomPlaylist(
                            id = obj.getString("id"),
                            name = obj.getString("name"),
                            items = items
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun createPlaylist(name: String): CustomPlaylist {
        val list = loadPlaylists().toMutableList()
        val created = CustomPlaylist(id = UUID.randomUUID().toString(), name = name.trim())
        list.add(0, created)
        persist(list)
        return created
    }

    fun deletePlaylist(playlistId: String) {
        persist(loadPlaylists().filterNot { it.id == playlistId })
    }

    fun addItemToPlaylist(playlistId: String, item: MediaItem) {
        val updated = loadPlaylists().map { pl ->
            if (pl.id == playlistId) {
                if (pl.items.any { it.uriString == item.uriString }) pl
                else pl.copy(items = pl.items + item)
            } else pl
        }
        persist(updated)
    }

    fun removeItemFromPlaylist(playlistId: String, uriString: String) {
        val updated = loadPlaylists().map { pl ->
            if (pl.id == playlistId) pl.copy(items = pl.items.filterNot { it.uriString == uriString })
            else pl
        }
        persist(updated)
    }

    private fun persist(playlists: List<CustomPlaylist>) {
        val arr = JSONArray()
        for (pl in playlists) {
            val obj = JSONObject()
            obj.put("id", pl.id)
            obj.put("name", pl.name)
            val itemsArr = JSONArray()
            for (item in pl.items) {
                itemsArr.put(JSONObject().apply {
                    put("id", item.id)
                    put("uri", item.uriString)
                    put("title", item.title)
                    put("kind", item.kind.name)
                    put("dur", item.durationMs)
                    put("size", item.sizeBytes)
                    put("ext", item.extension)
                    put("artist", item.artist ?: "")
                    put("folder", item.folderName ?: "")
                    put("source", item.sourceLabel ?: "")
                })
            }
            obj.put("items", itemsArr)
            arr.put(obj)
        }
        prefs.edit().putString(KEY_PLAYLISTS, arr.toString()).apply()
    }

    companion object {
        private const val KEY_PLAYLISTS = "playlists_json"
    }
}

class NetworkServerStore(context: Context) {
    private val prefs = context.getSharedPreferences("omniplay_servers", Context.MODE_PRIVATE)

    fun loadServers(): List<NetworkServer> {
        val raw = prefs.getString(KEY_SERVERS, null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        NetworkServer(
                            id = o.getString("id"),
                            name = o.getString("name"),
                            protocol = o.optString("proto", "smb"),
                            host = o.getString("host"),
                            path = o.optString("path", ""),
                            username = o.optString("user", ""),
                            password = o.optString("pass", "")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun addServer(server: NetworkServer) {
        val list = loadServers().toMutableList()
        list.add(0, server)
        persist(list)
    }

    fun removeServer(id: String) {
        persist(loadServers().filterNot { it.id == id })
    }

    private fun persist(servers: List<NetworkServer>) {
        val arr = JSONArray()
        for (s in servers) {
            arr.put(JSONObject().apply {
                put("id", s.id)
                put("name", s.name)
                put("proto", s.protocol)
                put("host", s.host)
                put("path", s.path)
                put("user", s.username)
                put("pass", s.password)
            })
        }
        prefs.edit().putString(KEY_SERVERS, arr.toString()).apply()
    }

    companion object {
        private const val KEY_SERVERS = "servers_json"
    }
}

class GoogleDriveStore(context: Context) {
    private val prefs = context.getSharedPreferences("omniplay_gdrive", Context.MODE_PRIVATE)

    var accessToken: String
        get() = SecureSecretStore.getSecret(prefs, "access_token")
        set(value) = SecureSecretStore.putSecret(prefs, "access_token", value)

    var refreshToken: String
        get() = SecureSecretStore.getSecret(prefs, "refresh_token")
        set(value) = SecureSecretStore.putSecret(prefs, "refresh_token", value)

    var tokenExpiresAtMs: Long
        get() = prefs.getLong("token_expires_at_ms", 0L)
        set(value) = prefs.edit().putLong("token_expires_at_ms", value).apply()

    var oauthClientId: String
        get() = prefs.getString("oauth_client_id", "") ?: ""
        set(value) = prefs.edit().putString("oauth_client_id", value.trim()).apply()

    var oauthClientSecret: String
        get() = SecureSecretStore.getSecret(prefs, "oauth_client_secret")
        set(value) = SecureSecretStore.putSecret(prefs, "oauth_client_secret", value)

    /**
     * Optional trusted HTTPS OAuth callback service URL for phone-only authorization.
     * Empty by default — standard TV-native loopback OAuth handles callbacks on the TV itself.
     */
    var customHttpsRedirectUri: String
        get() = prefs.getString("custom_https_redirect_uri", "") ?: ""
        set(value) = prefs.edit().putString("custom_https_redirect_uri", value.trim()).apply()

    var accountEmail: String
        get() = prefs.getString("account_email", "") ?: ""
        set(value) = prefs.edit().putString("account_email", value.trim()).apply()

    var accountName: String
        get() = prefs.getString("account_name", "") ?: ""
        set(value) = prefs.edit().putString("account_name", value.trim()).apply()

    var apiKey: String
        get() = SecureSecretStore.getSecret(prefs, "api_key")
        set(value) = SecureSecretStore.putSecret(prefs, "api_key", value)

    var rootFolderId: String
        get() = prefs.getString("root_folder_id", "root")?.ifBlank { "root" } ?: "root"
        set(value) = prefs.edit().putString("root_folder_id", value.trim().ifBlank { "root" }).apply()

    var browserViewModeName: String
        get() = prefs.getString("browser_view_mode", "LIST") ?: "LIST"
        set(value) = prefs.edit().putString("browser_view_mode", value).apply()

    var browserGridSizeName: String
        get() = prefs.getString("browser_grid_size", "MEDIUM") ?: "MEDIUM"
        set(value) = prefs.edit().putString("browser_grid_size", value).apply()

    val hasOAuthCredentials: Boolean
        get() = oauthClientId.isNotBlank()

    val hasOAuthSession: Boolean
        get() = refreshToken.isNotBlank() || accessToken.isNotBlank()

    fun saveOAuthTokens(
        newAccessToken: String,
        newRefreshToken: String? = null,
        expiresInSec: Long = 3600L
    ) {
        SecureSecretStore.putSecret(prefs, "access_token", newAccessToken)
        prefs.edit()
            .putLong("token_expires_at_ms", System.currentTimeMillis() + (expiresInSec.coerceAtLeast(60L) * 1000L))
            .apply()
        if (!newRefreshToken.isNullOrBlank()) {
            SecureSecretStore.putSecret(prefs, "refresh_token", newRefreshToken)
        }
    }

    fun clearGoogleAccount() {
        prefs.edit()
            .remove("access_token")
            .remove("refresh_token")
            .remove("token_expires_at_ms")
            .remove("account_email")
            .remove("account_name")
            .apply()
    }

    fun loadSavedLinks(): List<DriveSavedLink> {
        val raw = prefs.getString("saved_links", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    add(
                        DriveSavedLink(
                            id = o.getString("id"),
                            title = o.getString("title"),
                            fileId = o.getString("fileId"),
                            streamUrl = o.getString("streamUrl")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun addSavedLink(link: DriveSavedLink) {
        val current = loadSavedLinks().filterNot { it.fileId == link.fileId }.toMutableList()
        current.add(0, link)
        persistLinks(current)
    }

    fun removeSavedLink(id: String) {
        persistLinks(loadSavedLinks().filterNot { it.id == id })
    }

    private fun persistLinks(links: List<DriveSavedLink>) {
        val arr = JSONArray()
        for (l in links) {
            arr.put(JSONObject().apply {
                put("id", l.id)
                put("title", l.title)
                put("fileId", l.fileId)
                put("streamUrl", l.streamUrl)
            })
        }
        prefs.edit().putString("saved_links", arr.toString()).apply()
    }
}

class EqualizerStore(context: Context) {
    private val prefs = context.getSharedPreferences("omniplay_eq", Context.MODE_PRIVATE)

    fun load(): EqualizerState {
        val bandsArr = prefs.getString("bands", null)?.let {
            runCatching {
                val arr = JSONArray(it)
                List(arr.length()) { i -> arr.optDouble(i, 0.0).toFloat() }
            }.getOrNull()
        } ?: List(10) { 0f }

        return EqualizerState(
            enabled = prefs.getBoolean("enabled", false),
            presetIndex = prefs.getInt("preset", -1),
            preAmp = prefs.getFloat("preamp", 0f),
            bands = bandsArr,
            volumeBoostPercent = prefs.getInt("boost", 100).coerceIn(0, 200)
        )
    }

    fun save(state: EqualizerState) {
        val arr = JSONArray()
        state.bands.forEach { arr.put(it.toDouble()) }
        prefs.edit()
            .putBoolean("enabled", state.enabled)
            .putInt("preset", state.presetIndex)
            .putFloat("preamp", state.preAmp)
            .putString("bands", arr.toString())
            .putInt("boost", state.volumeBoostPercent.coerceIn(0, 200))
            .apply()
    }
}

class AudioSettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("omniplay_audio_settings", Context.MODE_PRIVATE)

    fun load(): com.omniplay.player.model.AudioSettingsState {
        val mode = runCatching {
            com.omniplay.player.model.AudioOutputMode.valueOf(
                prefs.getString("output_mode", com.omniplay.player.model.AudioOutputMode.AUTO.name)
                    ?: com.omniplay.player.model.AudioOutputMode.AUTO.name
            )
        }.getOrDefault(com.omniplay.player.model.AudioOutputMode.AUTO)
        return com.omniplay.player.model.AudioSettingsState(
            outputMode = mode,
            autoTrackSelection = prefs.getBoolean("auto_track_selection", true),
            compatibilityMode = prefs.getBoolean("compatibility_mode", false),
            preferredLanguage = prefs.getString("preferred_language", "") ?: ""
        )
    }

    fun save(state: com.omniplay.player.model.AudioSettingsState) {
        prefs.edit()
            .putString("output_mode", state.outputMode.name)
            .putBoolean("auto_track_selection", state.autoTrackSelection)
            .putBoolean("compatibility_mode", state.compatibilityMode)
            .putString("preferred_language", state.preferredLanguage.trim().uppercase())
            .apply()
    }
}
