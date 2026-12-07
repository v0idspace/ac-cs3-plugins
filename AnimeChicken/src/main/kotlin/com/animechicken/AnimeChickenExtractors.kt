package com.animechicken

import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.utils.ExtractorApi
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.M3u8Helper
import com.lagradost.cloudstream3.utils.getQualityFromName
import com.lagradost.cloudstream3.utils.newExtractorLink
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.net.URI

class Bysekoze : ByseCustomExtractor() {
    override val name = "Bysekoze"
    override val mainUrl = "https://bysekoze.com"
}

open class ByseCustomExtractor : ExtractorApi() {
    override val name = "ByseCustom"
    override val mainUrl = "https://byse.sx"
    override val requiresReferer = true

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
    ) {
        val uri = URI(url)
        val base = "${uri.scheme ?: "https"}://${uri.host}"
        val code = uri.path.trimEnd('/').substringAfterLast('/').takeIf { it.isNotBlank() } ?: return
        val embedReferer = url

        val detailsResp = app.get(
            "$base/api/videos/$code/embed/details",
            headers = mapOf("Referer" to embedReferer),
            referer = embedReferer,
        )
        val details = AnimeChickenJson.parse<ByseDetailsResponse>(detailsResp.text) ?: return
        val frameUrl = details.embedFrameUrl?.takeIf { it.isNotBlank() } ?: return
        val frameUri = URI(frameUrl)
        val frameOrigin = "${frameUri.scheme ?: "https"}://${frameUri.host}"
        val frameCode = frameUri.path.trimEnd('/').substringAfterLast('/').ifBlank { code }
        val playbackUrl = "$frameOrigin/api/videos/$frameCode/embed/playback"

        val headers = mapOf(
            "Referer" to frameUrl,
            "Origin" to frameOrigin,
            "Accept" to "application/json, */*",
            "X-Embed-Origin" to (uri.host ?: ""),
            "X-Embed-Referer" to embedReferer,
            "X-Embed-Parent" to embedReferer,
        )

        val emptyJsonBody = "{}".toRequestBody("application/json; charset=utf-8".toMediaType())
        val playbackRoot = listOf(true, false).firstNotNullOfOrNull { usePost ->
            val resp = runCatching {
                if (usePost) {
                    app.post(playbackUrl, headers = headers, requestBody = emptyJsonBody)
                } else {
                    app.get(playbackUrl, headers = headers)
                }
            }.getOrNull()
            if (resp != null && resp.code in 200..299) {
                AnimeChickenJson.parse<BysePlaybackRoot>(resp.text)?.playback
            } else {
                null
            }
        } ?: return

        val keyParts = playbackRoot.keyParts ?: playbackRoot.keyPartsCamel ?: emptyList()
        val decryptedJson = listOfNotNull(
            if (!playbackRoot.iv.isNullOrBlank() && !playbackRoot.payload.isNullOrBlank()) {
                playbackRoot.iv to playbackRoot.payload
            } else null,
            if (!playbackRoot.iv2.isNullOrBlank() && !playbackRoot.payload2.isNullOrBlank()) {
                playbackRoot.iv2 to playbackRoot.payload2
            } else null,
        ).firstNotNullOfOrNull { (iv, payload) ->
            AnimeChickenCrypto.filemoonAesGcmDecrypt(iv, payload, keyParts, playbackRoot.version)
        } ?: return

        val sources = AnimeChickenJson.parse<ByseDecryptedRoot>(decryptedJson)?.sources.orEmpty()
        for (src in sources) {
            val streamUrl = src.url?.takeIf { it.isNotBlank() } ?: continue
            val label = src.label?.takeIf { it.isNotBlank() } ?: src.quality ?: ""
            M3u8Helper.generateM3u8(
                source = "$name $label".trim(),
                streamUrl = streamUrl,
                referer = "$base/",
                quality = getQualityFromName(src.quality ?: src.label),
                headers = mapOf("Referer" to "$base/"),
            ).forEach(callback)
        }
    }
}

class WatchAnimeUns : ExtractorApi() {
    override val name = "WatchAnimeUns"
    override val mainUrl = "https://watchanime.uns.bio"
    override val requiresReferer = true

    override suspend fun getUrl(
        url: String,
        referer: String?,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
    ) {
        val resp = app.get(url, referer = referer ?: AnimeChickenProvider.MEDIA_REFERER)
        val body = resp.text
        val node = runCatching { AnimeChickenJson.mapper.readTree(body) }.getOrNull()
        val hexCandidate = when {
            node != null && node.hasNonNull("result") -> node.get("result").asText()
            node != null && node.hasNonNull("data") -> node.get("data").asText()
            else -> Regex("""["']?([0-9a-fA-F]{64,})["']?""").find(body)?.groupValues?.get(1)
        } ?: return

        val decryptedJson = AnimeChickenCrypto.unsAesDecrypt(hexCandidate) ?: return
        val resolved = AnimeChickenJson.mapper.readTree(decryptedJson)
        val streamUrls = linkedSetOf<String>()
        resolved.get("source")?.asText()?.takeIf { it.isNotBlank() }?.let { streamUrls.add(it) }
        resolved.get("file")?.asText()?.takeIf { it.isNotBlank() }?.let { streamUrls.add(it) }
        resolved.get("sources")?.forEach { s ->
            val u = s.get("file")?.asText() ?: s.get("url")?.asText() ?: s.get("src")?.asText()
            if (!u.isNullOrBlank()) streamUrls.add(u)
        }

        for (streamUrl in streamUrls) {
            if (streamUrl.contains(".m3u8", ignoreCase = true)) {
                M3u8Helper.generateM3u8(
                    source = name,
                    streamUrl = streamUrl,
                    referer = "$mainUrl/",
                    headers = mapOf("Referer" to "$mainUrl/"),
                ).forEach(callback)
            } else {
                callback(
                    newExtractorLink(
                        source = name,
                        name = name,
                        url = streamUrl,
                        type = ExtractorLinkType.VIDEO,
                    ) {
                        this.referer = "$mainUrl/"
                    }
                )
            }
        }
    }
}
