package com.animechicken

import com.fasterxml.jackson.databind.JsonNode
import com.lagradost.cloudstream3.DubStatus
import com.lagradost.cloudstream3.Episode
import com.lagradost.cloudstream3.ErrorLoadingException
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.Score
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SearchResponseList
import com.lagradost.cloudstream3.ShowStatus
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.addDubStatus
import com.lagradost.cloudstream3.addEpisodes
import com.lagradost.cloudstream3.addPoster
import com.lagradost.cloudstream3.app
import com.lagradost.cloudstream3.mainPageOf
import com.lagradost.cloudstream3.newAnimeLoadResponse
import com.lagradost.cloudstream3.newAnimeSearchResponse
import com.lagradost.cloudstream3.newEpisode
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.newSearchResponseList
import com.lagradost.cloudstream3.newSubtitleFile
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.M3u8Helper
import com.lagradost.cloudstream3.utils.getQualityFromName
import com.lagradost.cloudstream3.utils.loadExtractor
import com.lagradost.cloudstream3.utils.newExtractorLink
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.ResponseBody.Companion.toResponseBody
import org.jsoup.Jsoup
import java.util.concurrent.atomic.AtomicBoolean

class AnimeChickenProvider : MainAPI() {
    override var mainUrl = "https://allmanga.to"
    override var name = "AnimeChicken"
    override val supportedTypes = setOf(TvType.Anime, TvType.AnimeMovie)
    override var lang = "en"
    override val hasMainPage = true

    override val mainPage = mainPageOf(
        "popular_daily" to "Popular Anime Today",
        "popular_weekly" to "Popular Anime This Week",
        "recent_sub" to "Latest Updates (Sub)",
        "recent_dub" to "Latest Updates (Dub)",
        "top_movies" to "Top Anime Movies",
        "recent_movies" to "Latest Anime Movies",
    )

    companion object {
        const val GQL_URL = "https://acapi.allanime.day/allanimeapi/"
        const val IFRAME_HEAD = "allanime.day"
        const val MEDIA_REFERER = "https://youtu-chan.com/"
        private const val PAGE_SIZE = 25
        private const val POPULAR_SIZE = 30
        private const val EPISODE_COOLDOWN_MS = 5100L
        private val JSON_MEDIA_TYPE = "application/json; charset=UTF-8".toMediaType()

        val API_HEADERS = mapOf(
            "Content-Type" to "application/json; charset=UTF-8",
            "from-app" to "animechicken",
            "app-version" to "android1-560",
            "platformstr" to "android1",
            "referer" to MEDIA_REFERER,
            "User-Agent" to "Dart/3.11 (dart:io)",
        )
    }

    private val episodeMutex = Mutex()
    private var lastEpisodeCallMs = 0L

    private suspend fun postGql(query: String, variables: Map<String, Any?>): JsonNode {
        val payload = AnimeChickenJson.toJson(mapOf("query" to query, "variables" to variables))
        val body = payload.toRequestBody(JSON_MEDIA_TYPE)
        val resp = app.post(GQL_URL, headers = API_HEADERS, requestBody = body)
        if (resp.code !in 200..299) {
            throw ErrorLoadingException("AnimeChicken API HTTP ${resp.code}")
        }
        return AnimeChickenCrypto.decryptJsonEnvelope(resp.text)
    }

    private fun ShowCard.displayTitle(): String {
        return englishName?.takeIf { it.isNotBlank() }
            ?: name?.takeIf { it.isNotBlank() }
            ?: nativeName?.takeIf { it.isNotBlank() }
            ?: id
    }

    private fun ShowCard.toSearchResponse(): SearchResponse? {
        if (id.isBlank()) return null
        if (type.equals("Music", ignoreCase = true)) return null
        val title = displayTitle()
        val url = "$mainUrl/anime/$id"
        val poster = AnimeChickenCrypto.resolveThumbnailUrl(thumbnail)
        val rating = score?.let { Score.from10(it) }

        return if (type.equals("Movie", ignoreCase = true)) {
            newMovieSearchResponse(title, url, TvType.AnimeMovie, fix = false) {
                addPoster(poster)
                this.score = rating
            }
        } else {
            val subCount = availableEpisodes?.sub
            val dubCount = availableEpisodes?.dub
            newAnimeSearchResponse(title, url, TvType.Anime, fix = false) {
                addPoster(poster)
                this.score = rating
                addDubStatus(
                    dubExist = (dubCount ?: 0) > 0,
                    subExist = (subCount ?: 0) > 0,
                    dubEpisodes = dubCount,
                    subEpisodes = subCount,
                )
            }
        }
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val items = mutableListOf<SearchResponse>()
        var hasNext = false
        val seenIds = HashSet<String>()

        if (request.data == "popular_daily" || request.data == "popular_weekly") {
            val dateRange = if (request.data == "popular_daily") 1 else 7
            val root = postGql(
                AnimeChickenQueries.POPULAR_QUERY,
                mapOf(
                    "type" to "anime",
                    "size" to POPULAR_SIZE,
                    "dateRange" to dateRange,
                    "page" to page,
                    "allowAdult" to false,
                    "denyEcchi" to true,
                )
            )
            val recs = root.path("data").path("queryPopular").path("recommendations")
            hasNext = recs.isArray && recs.size() >= POPULAR_SIZE
            for (rec in recs) {
                val cardNode = rec.path("anyCard")
                val card = AnimeChickenJson.convert<ShowCard>(cardNode) ?: continue
                if (!seenIds.add(card.id)) continue
                card.toSearchResponse()?.let { items.add(it) }
            }
        } else {
            val (searchObj, trType) = when (request.data) {
                "recent_dub" -> mapOf(
                    "sortBy" to "Latest_Update",
                    "allowAdult" to false,
                    "denyEcchi" to true,
                ) to "dub"

                "top_movies" -> mapOf(
                    "types" to listOf("Movie"),
                    "sortBy" to "Top",
                    "allowAdult" to false,
                    "denyEcchi" to true,
                ) to "sub"

                "recent_movies" -> mapOf(
                    "types" to listOf("Movie"),
                    "sortBy" to "Recent",
                    "allowAdult" to false,
                    "denyEcchi" to true,
                ) to "sub"

                else -> mapOf(
                    "sortBy" to "Latest_Update",
                    "allowAdult" to false,
                    "denyEcchi" to true,
                ) to "sub"
            }

            val root = postGql(
                AnimeChickenQueries.SHOWS_QUERY,
                mapOf(
                    "search" to searchObj,
                    "limit" to PAGE_SIZE,
                    "page" to page,
                    "translationType" to trType,
                    "countryOrigin" to "ALL",
                )
            )
            val edges = root.path("data").path("shows").path("edges")
            hasNext = edges.isArray && edges.size() >= PAGE_SIZE
            for (edge in edges) {
                val card = AnimeChickenJson.convert<ShowCard>(edge) ?: continue
                if (!seenIds.add(card.id)) continue
                card.toSearchResponse()?.let { items.add(it) }
            }
        }

        return newHomePageResponse(request, items, hasNext)
    }

    private suspend fun fetchSearch(query: String, page: Int): Pair<List<SearchResponse>, Boolean> {
        val root = postGql(
            AnimeChickenQueries.SHOWS_QUERY,
            mapOf(
                "search" to mapOf(
                    "query" to query,
                    "allowAdult" to false,
                    "denyEcchi" to true,
                ),
                "limit" to PAGE_SIZE,
                "page" to page,
                "translationType" to "sub",
                "countryOrigin" to "ALL",
            )
        )
        val edges = root.path("data").path("shows").path("edges")
        val seen = HashSet<String>()
        val results = mutableListOf<SearchResponse>()
        for (edge in edges) {
            val card = AnimeChickenJson.convert<ShowCard>(edge) ?: continue
            if (!seen.add(card.id)) continue
            card.toSearchResponse()?.let { results.add(it) }
        }
        return results to (edges.isArray && edges.size() >= PAGE_SIZE)
    }

    override suspend fun search(query: String): List<SearchResponse> {
        return fetchSearch(query, 1).first
    }

    override suspend fun search(query: String, page: Int): SearchResponseList {
        val (results, hasNext) = fetchSearch(query, page)
        return newSearchResponseList(results, hasNext)
    }

    override suspend fun load(url: String): LoadResponse? {
        val showId = AnimeChickenCrypto.extractShowId(url)
        if (showId.isBlank()) return null

        val root = postGql(AnimeChickenQueries.SHOW_DETAIL_QUERY, mapOf("showId" to showId))
        val showNode = root.path("data").path("show")
        val card = AnimeChickenJson.convert<ShowCard>(showNode) ?: return null
        if (card.id.isBlank()) return null

        val canonicalUrl = "$mainUrl/anime/${card.id}"
        val title = card.displayTitle()
        val poster = AnimeChickenCrypto.resolveThumbnailUrl(card.thumbnail)
        val banner = AnimeChickenCrypto.resolveThumbnailUrl(card.banner)
        val durationMin = card.episodeDuration?.trim()?.toLongOrNull()
            ?.let { (it / 60_000L).toInt() }
            ?.takeIf { it > 0 }
        val rating = card.score?.let { Score.from10(it) }
        val allTags = ((card.genres ?: emptyList()) + (card.tags ?: emptyList())).distinct()
            .takeIf { it.isNotEmpty() }

        val cleanDesc = card.description?.let { raw ->
            val withNewlines = raw.replace(Regex("(?i)<br\\s*/?>"), "\n")
            Jsoup.parse(withNewlines).text().trim().takeIf { it.isNotBlank() }
        }
        val studioLine = card.studios?.filter { it.isNotBlank() }?.takeIf { it.isNotEmpty() }
            ?.joinToString(", ") { it.trim() }
        val fullPlot = when {
            cleanDesc != null && studioLine != null -> "$cleanDesc\n\nStudios: $studioLine"
            cleanDesc != null -> cleanDesc
            studioLine != null -> "Studios: $studioLine"
            else -> null
        }

        val showStatus = when {
            card.status.equals("Releasing", ignoreCase = true) -> ShowStatus.Ongoing
            card.status.equals("Finished", ignoreCase = true) -> ShowStatus.Completed
            else -> null
        }

        val isMovie = card.type.equals("Movie", ignoreCase = true)
        val epDetail = card.availableEpisodesDetail ?: emptyMap()

        fun buildEpisodes(tr: String): List<Episode> {
            val rawList = epDetail[tr].orEmpty()
            return AnimeChickenCrypto.sortEpisodeStrings(rawList).map { epStr ->
                val payload = AnimeChickenJson.toJson(EpisodePayload(card.id, epStr, tr))
                newEpisode(
                    url = payload,
                    initializer = {
                        this.name = if (isMovie && rawList.size <= 1) title else "Episode $epStr"
                        this.episode = epStr.trim().toDoubleOrNull()?.toInt()
                    },
                    fix = false,
                )
            }
        }

        val subEps = buildEpisodes("sub")
        val dubEps = buildEpisodes("dub")
        val rawEps = if (subEps.isEmpty() && dubEps.isEmpty()) buildEpisodes("raw") else emptyList()

        if (isMovie && subEps.size <= 1 && dubEps.isEmpty() && rawEps.size <= 1) {
            val movieData = subEps.firstOrNull()?.data ?: rawEps.firstOrNull()?.data ?: ""
            return newMovieLoadResponse(title, canonicalUrl, TvType.AnimeMovie, movieData) {
                addPoster(poster)
                this.backgroundPosterUrl = banner
                this.year = card.airedStart?.year
                this.plot = fullPlot
                this.duration = durationMin
                this.tags = allTags
                this.score = rating
            }
        }
        if (isMovie && dubEps.size == 1 && subEps.isEmpty() && rawEps.isEmpty()) {
            return newMovieLoadResponse(title, canonicalUrl, TvType.AnimeMovie, dubEps.first().data) {
                addPoster(poster)
                this.backgroundPosterUrl = banner
                this.year = card.airedStart?.year
                this.plot = fullPlot
                this.duration = durationMin
                this.tags = allTags
                this.score = rating
            }
        }

        val tvType = if (isMovie) TvType.AnimeMovie else TvType.Anime
        return newAnimeLoadResponse(title, canonicalUrl, tvType) {
            this.engName = card.englishName?.takeIf { it.isNotBlank() }
            this.japName = card.nativeName?.takeIf { it.isNotBlank() }
            addPoster(poster)
            this.backgroundPosterUrl = banner
            this.year = card.airedStart?.year
            this.plot = fullPlot
            this.duration = durationMin
            this.tags = allTags
            this.score = rating
            this.showStatus = showStatus
            addEpisodes(DubStatus.Subbed, if (subEps.isNotEmpty()) subEps else rawEps)
            addEpisodes(DubStatus.Dubbed, dubEps)
        }
    }

    private suspend fun fetchEpisodeJson(showId: String, tr: String, epStr: String): JsonNode {
        return episodeMutex.withLock {
            val now = System.currentTimeMillis()
            val elapsed = now - lastEpisodeCallMs
            if (lastEpisodeCallMs > 0L && elapsed in 0 until EPISODE_COOLDOWN_MS) {
                delay(EPISODE_COOLDOWN_MS - elapsed)
            }
            val first = postGql(
                AnimeChickenQueries.EPISODE_QUERY,
                mapOf(
                    "showId" to showId,
                    "translationType" to tr,
                    "episodeString" to epStr,
                )
            )
            lastEpisodeCallMs = System.currentTimeMillis()
            val errors = first.get("errors")?.toString().orEmpty()
            if (errors.contains("Too many requests", ignoreCase = true)) {
                delay(5300L)
                val retry = postGql(
                    AnimeChickenQueries.EPISODE_QUERY,
                    mapOf(
                        "showId" to showId,
                        "translationType" to tr,
                        "episodeString" to epStr,
                    )
                )
                lastEpisodeCallMs = System.currentTimeMillis()
                retry
            } else {
                first
            }
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
    ): Boolean {
        val epPayload = AnimeChickenJson.parse<EpisodePayload>(data) ?: return false
        if (epPayload.showId.isBlank() || epPayload.ep.isBlank()) return false

        val root = fetchEpisodeJson(epPayload.showId, epPayload.tr, epPayload.ep)
        val sourceUrlsNode = root.path("data").path("episode").path("sourceUrls")
        if (!sourceUrlsNode.isArray) return false

        val entries = mutableListOf<SourceUrlEntry>()
        val seenUrls = HashSet<String>()
        for (node in sourceUrlsNode) {
            val entry = AnimeChickenJson.convert<SourceUrlEntry>(node) ?: continue
            val su = entry.sourceUrl?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            if (seenUrls.add(su)) entries.add(entry)
        }

        val anyEmitted = AtomicBoolean(false)
        val wrappedCallback: (ExtractorLink) -> Unit = { link ->
            anyEmitted.set(true)
            callback(link)
        }

        coroutineScope {
            entries.map { entry ->
                async {
                    try {
                        resolveSourceEntry(entry, subtitleCallback, wrappedCallback)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        // Individual host failure should not abort sibling mirrors
                    }
                }
            }.awaitAll()
        }

        return anyEmitted.get()
    }

    private suspend fun resolveSourceEntry(
        entry: SourceUrlEntry,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit,
    ) {
        val rawUrl = entry.sourceUrl?.trim() ?: return
        val sourceLabel = entry.sourceName?.takeIf { it.isNotBlank() } ?: "Source"
        val resolved = AnimeChickenCrypto.resolveClockJsonUrl(rawUrl, IFRAME_HEAD)

        // 1. AllAnime /apivtwo/clock.json encrypted link manifest (e.g., S-mp4 -> SharePoint MP4)
        if (resolved.contains("/apivtwo/", ignoreCase = true) && resolved.contains("clock.json", ignoreCase = true)) {
            val resp = app.get(resolved, headers = API_HEADERS)
            if (resp.code !in 200..299) return
            val decrypted = AnimeChickenCrypto.decryptJsonEnvelope(resp.text)
            val clock = AnimeChickenJson.convert<ClockResponse>(decrypted) ?: return
            for (clk in clock.links.orEmpty()) {
                clk.subtitles.orEmpty().forEach { sub ->
                    val subUrl = sub.src?.takeIf { it.isNotBlank() }?.let {
                        if (it.startsWith("//")) "https:$it" else it
                    } ?: return@forEach
                    subtitleCallback(newSubtitleFile(sub.lang ?: sub.label ?: "English", subUrl))
                }
                val mediaUrl = clk.link?.trim()?.takeIf { it.isNotBlank() }?.let {
                    if (it.startsWith("//")) "https:$it" else it
                } ?: continue
                val linkHeaders = HashMap<String, String>()
                clk.headers?.forEach { (k, v) -> if (v.isNotBlank()) linkHeaders[k] = v }
                if (!linkHeaders.keys.any { it.equals("Referer", ignoreCase = true) }) {
                    linkHeaders["Referer"] = MEDIA_REFERER
                }
                val ref = linkHeaders.entries.firstOrNull { it.key.equals("Referer", ignoreCase = true) }?.value
                    ?: MEDIA_REFERER
                val qual = getQualityFromName(clk.resolutionStr)
                val displayName = listOfNotNull(
                    sourceLabel,
                    clk.resolutionStr?.takeIf { it.isNotBlank() }
                ).joinToString(" ")

                if (clk.hls == true || mediaUrl.contains(".m3u8", ignoreCase = true)) {
                    val m3u8Links = M3u8Helper.generateM3u8(
                        source = displayName,
                        streamUrl = mediaUrl,
                        referer = ref,
                        quality = qual,
                        headers = linkHeaders,
                    )
                    if (m3u8Links.isNotEmpty()) {
                        m3u8Links.forEach(callback)
                    } else {
                        callback(
                            newExtractorLink(
                                source = sourceLabel,
                                name = displayName,
                                url = mediaUrl,
                                type = ExtractorLinkType.M3U8,
                            ) {
                                this.referer = ref
                                this.quality = qual
                                this.headers = linkHeaders
                            }
                        )
                    }
                } else {
                    callback(
                        newExtractorLink(
                            source = sourceLabel,
                            name = displayName,
                            url = mediaUrl,
                            type = ExtractorLinkType.VIDEO,
                        ) {
                            this.referer = ref
                            this.quality = qual
                            this.headers = linkHeaders
                        }
                    )
                }
            }
            return
        }

        // 2. Direct AnimeChicken CDN streams (e.g., Yt-mp4 on tools.fast4speed.rsvp)
        val isDirectMedia = resolved.contains("fast4speed.rsvp", ignoreCase = true) ||
            resolved.contains(".mp4", ignoreCase = true) ||
            resolved.contains(".m3u8", ignoreCase = true) ||
            resolved.contains("/videoplayback", ignoreCase = true)

        if (isDirectMedia && !resolved.contains("ok.ru", ignoreCase = true)) {
            if (resolved.contains(".m3u8", ignoreCase = true)) {
                val hlsLinks = M3u8Helper.generateM3u8(
                    source = sourceLabel,
                    streamUrl = resolved,
                    referer = MEDIA_REFERER,
                    headers = mapOf("Referer" to MEDIA_REFERER),
                )
                if (hlsLinks.isNotEmpty()) {
                    hlsLinks.forEach(callback)
                    return
                }
            }
            callback(
                newExtractorLink(
                    source = sourceLabel,
                    name = "$name - $sourceLabel",
                    url = resolved,
                    type = if (resolved.contains(".m3u8", ignoreCase = true)) ExtractorLinkType.M3U8 else ExtractorLinkType.VIDEO,
                ) {
                    this.referer = MEDIA_REFERER
                    this.headers = mapOf("Referer" to MEDIA_REFERER)
                }
            )
            return
        }

        // 3. Third-party embed extractors (Bysekoze, WatchAnimeUns, OkRu, StreamWish, Mp4Upload, etc.)
        var extractedAny = false
        loadExtractor(resolved, MEDIA_REFERER, subtitleCallback) { link ->
            extractedAny = true
            callback(link)
        }

        // Fallback HTML HLS parser for ok.ru if built-in Odnoklassniki extractor yields nothing
        if (!extractedAny && resolved.contains("ok.ru", ignoreCase = true)) {
            val okResp = app.get(resolved, referer = MEDIA_REFERER)
            val hlsUrl = AnimeChickenCrypto.decodeOkRuBestHls(okResp.text)
            if (!hlsUrl.isNullOrBlank()) {
                val okHeaders = mapOf("Referer" to "https://ok.ru/", "Origin" to "https://ok.ru")
                val m3u8Links = M3u8Helper.generateM3u8(
                    source = sourceLabel,
                    streamUrl = hlsUrl,
                    referer = "https://ok.ru/",
                    headers = okHeaders,
                )
                if (m3u8Links.isNotEmpty()) {
                    m3u8Links.forEach(callback)
                } else {
                    callback(
                        newExtractorLink(
                            source = sourceLabel,
                            name = "$name - $sourceLabel",
                            url = hlsUrl,
                            type = ExtractorLinkType.M3U8,
                        ) {
                            this.referer = "https://ok.ru/"
                            this.headers = okHeaders
                        }
                    )
                }
            }
        }
    }

    override fun getVideoInterceptor(extractorLink: ExtractorLink): Interceptor {
        return Interceptor { chain ->
            val request = chain.request()
            val response = chain.proceed(request)
            if (!response.isSuccessful) return@Interceptor response

            val contentType = response.header("Content-Type")?.lowercase() ?: ""
            val path = request.url.encodedPath.lowercase()
            val body = response.body
            val contentLength = body.contentLength()
            val mightBeMaskedSegment = contentType.startsWith("image/") ||
                path.endsWith(".ts") ||
                path.endsWith(".png") ||
                path.endsWith(".jpg") ||
                path.endsWith(".jpeg") ||
                (contentLength in 1L..25_000_000L && !path.endsWith(".mp4"))

            if (!mightBeMaskedSegment) return@Interceptor response

            val peek = runCatching { response.peekBody(16L).bytes() }.getOrNull()
                ?: return@Interceptor response
            if (!AnimeChickenCrypto.startsWithFakeImageHeader(peek)) {
                return@Interceptor response
            }

            val fullBytes = body.bytes()
            val stripped = AnimeChickenCrypto.stripFakeImageHeader(fullBytes)
            response.newBuilder()
                .removeHeader("Content-Length")
                .header("Content-Type", "video/mp2t")
                .body(stripped.toResponseBody("video/mp2t".toMediaType()))
                .build()
        }
    }
}
