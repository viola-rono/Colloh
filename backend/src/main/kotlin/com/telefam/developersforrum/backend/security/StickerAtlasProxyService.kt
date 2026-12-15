package com.telefam.developersforrum.backend.security

import com.telefam.developersforrum.backend.model.StickerCatalogResponse
import com.telefam.developersforrum.backend.model.StickerItemDto
import io.ktor.client.*
import io.ktor.client.engine.cio.*
import io.ktor.client.plugins.*
import io.ktor.client.request.*
import io.ktor.client.statement.*
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.net.URI
import java.util.concurrent.ConcurrentHashMap

interface StickerCatalogProvider {
    suspend fun fetchCatalog(tab: String, query: String, page: Int = 1): StickerCatalogResponse
}

class StickerAtlasProxyService(
    private val upstreamBaseUrl: String = "https://open-mood-sticker-atlas.lovable.app"
) : StickerCatalogProvider {

    @Serializable
    private data class UpstreamItem(
        val id: String = "",
        val title: String = "",
        val type: String = "",
        val preview: String? = null,
        val download: String? = null,
        val ext: String? = null
    )

    @Serializable
    private data class UpstreamSearchResponse(
        val type: String = "stickers",
        val items: List<UpstreamItem> = emptyList()
    )

    private data class CachedEntry(
        val response: StickerCatalogResponse,
        val expiresAtEpochMs: Long
    )

    private val json = Json { ignoreUnknownKeys = true }
    private val cache = ConcurrentHashMap<String, CachedEntry>()
    private val client = HttpClient(CIO) {
        install(HttpTimeout) {
            requestTimeoutMillis = 6_000
            connectTimeoutMillis = 4_000
            socketTimeoutMillis = 6_000
        }
    }

    private val allowedMediaHosts = setOf(
        "static.klipy.com",
        "media.klipy.com",
        "open-mood-sticker-atlas.lovable.app"
    )

    override suspend fun fetchCatalog(tab: String, query: String, page: Int): StickerCatalogResponse {
        val normTab = when (tab.trim().uppercase()) {
            "GIFS" -> "GIFS"
            "CLIPS" -> "CLIPS"
            else -> "STICKERS"
        }
        val cleanQuery = query.trim().take(48).replace(Regex("[<>\"'`]"), "")
        val safePage = page.coerceIn(1, 20)
        val cacheKey = "$normTab|${cleanQuery.lowercase()}|$safePage"
        val nowMs = System.currentTimeMillis()
        cache[cacheKey]?.let { hit ->
            if (hit.expiresAtEpochMs > nowMs) return hit.response
        }

        val upstreamType = when (normTab) {
            "GIFS" -> "gifs"
            "CLIPS" -> "clips"
            else -> "stickers"
        }

        val fetchedItems = fetchFromUpstream(upstreamType, cleanQuery, safePage)
        if (fetchedItems == null) {
            return StickerCatalogResponse(
                tab = normTab,
                upstreamAvailable = false,
                items = emptyList(),
                greetingItem = null,
                fetchedAtEpochMs = nowMs
            )
        }

        val greeting: StickerItemDto? = if (normTab == "STICKERS") {
            val hiResults = if (cleanQuery.equals("hi", ignoreCase = true)) {
                fetchedItems
            } else {
                fetchFromUpstream("stickers", "hi", 1).orEmpty()
            }
            hiResults.randomOrNull() ?: fetchedItems.firstOrNull()
        } else {
            null
        }

        val response = StickerCatalogResponse(
            tab = normTab,
            upstreamAvailable = true,
            items = fetchedItems,
            greetingItem = greeting,
            fetchedAtEpochMs = nowMs
        )
        cache[cacheKey] = CachedEntry(response, nowMs + 300_000L)
        return response
    }

    private suspend fun fetchFromUpstream(type: String, query: String, page: Int): List<StickerItemDto>? {
        return runCatching {
            val resp = client.get("$upstreamBaseUrl/api/public/search") {
                parameter("type", type)
                if (query.isNotBlank()) parameter("q", query)
                parameter("page", page)
            }
            if (resp.status.value !in 200..299) return null
            val raw = resp.bodyAsText()
            val parsed = json.decodeFromString<UpstreamSearchResponse>(raw)
            parsed.items.mapNotNull { item ->
                val targetUrl = sanitizeRemoteAssetUrl(item.preview ?: item.download) ?: return@mapNotNull null
                val dlUrl = sanitizeRemoteAssetUrl(item.download ?: item.preview) ?: targetUrl
                val ext = (item.ext ?: "").lowercase()
                val preferredUrl = if (type == "CLIPS" || type == "clips") dlUrl else (sanitizeRemoteAssetUrl(item.download) ?: targetUrl)
                val mime = when {
                    preferredUrl.endsWith(".webp", ignoreCase = true) -> "image/webp"
                    preferredUrl.endsWith(".gif", ignoreCase = true) || ext == "gif" -> "image/gif"
                    preferredUrl.endsWith(".mp4", ignoreCase = true) || ext == "mp4" -> "video/mp4"
                    else -> "image/webp"
                }
                val kind = when (type) {
                    "gifs" -> "GIF"
                    "clips" -> "CLIP"
                    else -> "STICKER"
                }
                StickerItemDto(
                    id = item.id.takeIf { it.isNotBlank() } ?: return@mapNotNull null,
                    title = item.title.take(80).ifBlank { "Greeting" },
                    kind = kind,
                    url = preferredUrl,
                    previewUrl = targetUrl,
                    mimeType = mime
                )
            }
        }.getOrNull()
    }

    private fun sanitizeRemoteAssetUrl(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val uri = runCatching { URI(raw.trim()) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", ignoreCase = true)) return null
        val host = uri.host?.lowercase() ?: return null
        if (host !in allowedMediaHosts && !host.endsWith(".klipy.com")) return null
        return uri.toString()
    }
}
