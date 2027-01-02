package com.patria.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

enum class PostType(val wire: String) {
    VIDEO("video"), SHORT("short"), AUDIO("audio"), IMAGE("image"), TEXT("text"), STATUS("status");
    companion object {
        fun fromWire(value: String): PostType = entries.firstOrNull { it.wire.equals(value, true) } ?: VIDEO
    }
}

enum class Visibility(val wire: String) {
    PUBLIC("public"), UNLISTED("unlisted"), PRIVATE("private");
    companion object {
        fun fromWire(value: String): Visibility = entries.firstOrNull { it.wire.equals(value, true) } ?: PUBLIC
    }
}

data class AuthSession(val userId: String, val email: String, val accessToken: String)

data class PostItem(
    val id: String,
    val authorId: String,
    val type: PostType,
    val title: String,
    val description: String,
    val category: String,
    val tags: List<String>,
    val visibility: Visibility,
    val likes: Long,
    val views: Long,
    val mediaUrl: String = "",
    val thumbnailUrl: String = "",
    val duration: String = "",
    val isStatus: Boolean = false
)

data class CommentItem(val id: String, val postId: String, val authorName: String, val body: String, val createdAt: String)
data class MessageItem(val id: String, val senderName: String, val body: String, val isStarred: Boolean, val createdAt: String)
data class PlaylistItem(val id: String, val ownerId: String, val title: String, val postIds: List<String>)
data class BacklogCategory(val code: String, val title: String, val status: String)

object ApiConfig {
    const val SUPABASE_URL = "https://YOUR_PROJECT.supabase.co"
    const val SUPABASE_ANON_KEY = "YOUR_SUPABASE_ANON_KEY"
    const val STORAGE_PROXY_URL = "https://YOUR_SERVER_DOMAIN/api/storage"
    val isSupabaseConfigured: Boolean
        get() = !SUPABASE_URL.contains("YOUR_PROJECT") && !SUPABASE_ANON_KEY.startsWith("YOUR_")
}

object TelegramStorageAdapter {
    fun getStreamUrl(fileId: String): String =
        if (fileId.startsWith("http")) fileId else "${ApiConfig.STORAGE_PROXY_URL.trimEnd('/')}/stream/$fileId"
}

object NotStartedBacklog {
    val items = listOf(
        BacklogCategory("F239-F267", "Live Streaming & Podcast Live", "Not Started / Cloud PC Server"),
        BacklogCategory("F356-F387", "Voice & Video Calls (Agora / Zego)", "Not Started"),
        BacklogCategory("F388-F418", "Groups & Communities", "Not Started"),
        BacklogCategory("F623-F654", "Monetization & Advertising", "Not Started"),
        BacklogCategory("F655-F683", "Marketplace & Payments", "Not Started"),
        BacklogCategory("F684-F708", "Events & Location Maps", "Not Started"),
        BacklogCategory("F709-F739", "AI & Advanced Video Editing", "Not Started"),
        BacklogCategory("F768-F816", "Windows / MS Store Items", "Not Applicable to Android"),
        BacklogCategory("F916-F927", "Backend Infra & Reliability", "Backend Only")
    )
}

object SupabaseClient {
    var currentSession: AuthSession? = null

    private fun request(method: String, path: String, body: String? = null, useAuth: Boolean = false): String {
        val base = ApiConfig.SUPABASE_URL.trimEnd('/')
        val url = if (useAuth) "$base/auth/v1/$path" else "$base/rest/v1/$path"
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 12_000
            readTimeout = 12_000
            setRequestProperty("apikey", ApiConfig.SUPABASE_ANON_KEY)
            setRequestProperty("Content-Type", "application/json")
            val token = currentSession?.accessToken ?: ApiConfig.SUPABASE_ANON_KEY
            setRequestProperty("Authorization", "Bearer $token")
            if (!useAuth && (method == "POST" || method == "PATCH")) {
                setRequestProperty("Prefer", "return=representation")
            }
            if (body != null) {
                doOutput = true
                OutputStreamWriter(outputStream, Charsets.UTF_8).use { it.write(body) }
            }
        }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = BufferedReader(InputStreamReader(stream ?: return "")).use { it.readText() }
        if (code !in 200..299) throw IllegalStateException("Supabase HTTP $code: $text")
        return text
    }

    suspend fun signInWithEmail(email: String, password: String): AuthSession = withContext(Dispatchers.IO) {
        val payload = JSONObject().put("email", email).put("password", password).toString()
        val json = JSONObject(request("POST", "token?grant_type=password", payload, useAuth = true))
        val user = json.getJSONObject("user")
        AuthSession(user.getString("id"), user.optString("email", email), json.getString("access_token")).also { currentSession = it }
    }

    suspend fun signUpWithEmail(email: String, password: String): AuthSession = withContext(Dispatchers.IO) {
        val payload = JSONObject().put("email", email).put("password", password).toString()
        val json = JSONObject(request("POST", "signup", payload, useAuth = true))
        val user = json.optJSONObject("user")
        val token = json.optString("access_token", "")
        AuthSession(user?.optString("id") ?: "pending", email, token).also { if (token.isNotBlank()) currentSession = it }
    }

    suspend fun fetchPosts(typeFilter: String? = null, queryText: String? = null): List<PostItem> = withContext(Dispatchers.IO) {
        val params = mutableListOf("select=*", "visibility=eq.public", "order=created_at.desc")
        if (!typeFilter.isNullOrBlank()) params += "type=eq.${URLEncoder.encode(typeFilter, "UTF-8")}"
        if (!queryText.isNullOrBlank()) params += "title=ilike.*${URLEncoder.encode(queryText, "UTF-8")}*"
        val arr = JSONArray(request("GET", "posts?${params.joinToString("&")}"))
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val tagsArr = o.optJSONArray("tags") ?: JSONArray()
            PostItem(
                id = o.optString("id"),
                authorId = o.optString("author_id"),
                type = PostType.fromWire(o.optString("type")),
                title = o.optString("title"),
                description = o.optString("description"),
                category = o.optString("category", "Education"),
                tags = (0 until tagsArr.length()).map { tagsArr.optString(it) },
                visibility = Visibility.fromWire(o.optString("visibility")),
                likes = o.optLong("likes"),
                views = o.optLong("views"),
                mediaUrl = o.optString("media_url"),
                thumbnailUrl = o.optString("thumbnail_url"),
                duration = o.optString("duration"),
                isStatus = o.optBoolean("is_status")
            )
        }
    }

    suspend fun createPost(post: PostItem): PostItem = withContext(Dispatchers.IO) {
        val payload = JSONObject()
            .put("author_id", post.authorId)
            .put("type", post.type.wire)
            .put("title", post.title)
            .put("description", post.description)
            .put("category", post.category)
            .put("tags", JSONArray(post.tags))
            .put("visibility", post.visibility.wire)
            .put("media_url", post.mediaUrl)
            .put("thumbnail_url", post.thumbnailUrl)
            .put("duration", post.duration)
            .put("is_status", post.isStatus)
            .toString()
        val o = JSONArray(request("POST", "posts", payload)).getJSONObject(0)
        post.copy(id = o.optString("id", post.id))
    }

    suspend fun fetchComments(postId: String): List<CommentItem> = withContext(Dispatchers.IO) {
        val arr = JSONArray(request("GET", "comments?post_id=eq.${URLEncoder.encode(postId, "UTF-8")}&order=created_at.desc"))
        (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            CommentItem(o.optString("id"), o.optString("post_id"), o.optString("author_name"), o.optString("body"), o.optString("created_at"))
        }
    }

    suspend fun addComment(postId: String, authorName: String, body: String): CommentItem = withContext(Dispatchers.IO) {
        val payload = JSONObject().put("post_id", postId).put("author_name", authorName).put("body", body).toString()
        val o = JSONArray(request("POST", "comments", payload)).getJSONObject(0)
        CommentItem(o.optString("id"), postId, authorName, body, o.optString("created_at"))
    }

    suspend fun fetchMessages(): List<MessageItem> = withContext(Dispatchers.IO) {
        val arr = JSONArray(request("GET", "messages?select=*&order=created_at.desc"))
        (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            MessageItem(o.optString("id"), o.optString("sender_name"), o.optString("body"), o.optBoolean("is_starred"), o.optString("created_at"))
        }
    }

    suspend fun sendMessage(senderName: String, body: String, starred: Boolean = false): MessageItem = withContext(Dispatchers.IO) {
        val payload = JSONObject().put("sender_name", senderName).put("body", body).put("is_starred", starred).toString()
        val o = JSONArray(request("POST", "messages", payload)).getJSONObject(0)
        MessageItem(o.optString("id"), senderName, body, starred, o.optString("created_at"))
    }

    suspend fun fetchPlaylists(ownerId: String): List<PlaylistItem> = withContext(Dispatchers.IO) {
        val arr = JSONArray(request("GET", "playlists?owner_id=eq.${URLEncoder.encode(ownerId, "UTF-8")}"))
        (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            val ids = o.optJSONArray("post_ids") ?: JSONArray()
            PlaylistItem(o.optString("id"), ownerId, o.optString("title"), (0 until ids.length()).map { idx -> ids.optString(idx) })
        }
    }
}

object PatriaRepository {
    val isBackendLive: Boolean get() = ApiConfig.isSupabaseConfigured

    suspend fun getPosts(typeFilter: String? = null, query: String? = null): Result<List<PostItem>> =
        if (!isBackendLive) Result.failure(IllegalStateException("Configure SUPABASE_URL and SUPABASE_ANON_KEY in PatriaBackend.kt"))
        else runCatching { SupabaseClient.fetchPosts(typeFilter, query) }

    suspend fun publishPost(post: PostItem): Result<PostItem> =
        if (!isBackendLive) Result.failure(IllegalStateException("Supabase not configured"))
        else runCatching { SupabaseClient.createPost(post) }

    suspend fun getComments(postId: String): Result<List<CommentItem>> =
        if (!isBackendLive) Result.success(emptyList()) else runCatching { SupabaseClient.fetchComments(postId) }

    suspend fun postComment(postId: String, author: String, body: String): Result<CommentItem> =
        if (!isBackendLive) Result.failure(IllegalStateException("Supabase not configured"))
        else runCatching { SupabaseClient.addComment(postId, author, body) }

    suspend fun getMessages(): Result<List<MessageItem>> =
        if (!isBackendLive) Result.failure(IllegalStateException("Supabase not configured"))
        else runCatching { SupabaseClient.fetchMessages() }

    suspend fun sendMessage(sender: String, body: String, starred: Boolean = false): Result<MessageItem> =
        if (!isBackendLive) Result.failure(IllegalStateException("Supabase not configured"))
        else runCatching { SupabaseClient.sendMessage(sender, body, starred) }

    suspend fun getPlaylists(ownerId: String): Result<List<PlaylistItem>> =
        if (!isBackendLive) Result.success(
            listOf(
                PlaylistItem("liked_videos", ownerId, "Liked Videos", emptyList()),
                PlaylistItem("watch_later", ownerId, "Watch Later", emptyList()),
                PlaylistItem("downloads", ownerId, "Downloads", emptyList())
            )
        ) else runCatching { SupabaseClient.fetchPlaylists(ownerId) }
}
