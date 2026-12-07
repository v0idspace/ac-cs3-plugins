package com.animechicken

import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.databind.DeserializationFeature
import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.ObjectNode
import com.fasterxml.jackson.module.kotlin.jacksonObjectMapper
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

@JsonIgnoreProperties(ignoreUnknown = true)
data class EpisodePayload(
    @JsonProperty("showId") val showId: String = "",
    @JsonProperty("ep") val ep: String = "",
    @JsonProperty("tr") val tr: String = "sub",
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class ShowCard(
    @JsonProperty("_id") val id: String = "",
    @JsonProperty("name") val name: String? = null,
    @JsonProperty("englishName") val englishName: String? = null,
    @JsonProperty("nativeName") val nativeName: String? = null,
    @JsonProperty("thumbnail") val thumbnail: String? = null,
    @JsonProperty("banner") val banner: String? = null,
    @JsonProperty("type") val type: String? = null,
    @JsonProperty("status") val status: String? = null,
    @JsonProperty("score") val score: Double? = null,
    @JsonProperty("description") val description: String? = null,
    @JsonProperty("genres") val genres: List<String>? = null,
    @JsonProperty("tags") val tags: List<String>? = null,
    @JsonProperty("studios") val studios: List<String>? = null,
    @JsonProperty("episodeDuration") val episodeDuration: String? = null,
    @JsonProperty("airedStart") val airedStart: AiredDate? = null,
    @JsonProperty("availableEpisodes") val availableEpisodes: AvailableEpisodesCount? = null,
    @JsonProperty("availableEpisodesDetail") val availableEpisodesDetail: Map<String, List<String>>? = null,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class AiredDate(
    @JsonProperty("year") val year: Int? = null,
    @JsonProperty("month") val month: Int? = null,
    @JsonProperty("date") val date: Int? = null,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class AvailableEpisodesCount(
    @JsonProperty("sub") val sub: Int? = null,
    @JsonProperty("dub") val dub: Int? = null,
    @JsonProperty("raw") val raw: Int? = null,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class SourceUrlEntry(
    @JsonProperty("sourceUrl") val sourceUrl: String? = null,
    @JsonProperty("sourceName") val sourceName: String? = null,
    @JsonProperty("priority") val priority: Double? = null,
    @JsonProperty("type") val type: String? = null,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class ClockResponse(
    @JsonProperty("links") val links: List<ClockLink>? = null,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class ClockLink(
    @JsonProperty("link") val link: String? = null,
    @JsonProperty("hls") val hls: Boolean? = null,
    @JsonProperty("mp4") val mp4: Boolean? = null,
    @JsonProperty("resolutionStr") val resolutionStr: String? = null,
    @JsonProperty("src") val src: String? = null,
    @JsonProperty("headers") val headers: Map<String, String>? = null,
    @JsonProperty("subtitles") val subtitles: List<ClockSubtitle>? = null,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class ClockSubtitle(
    @JsonProperty("src") val src: String? = null,
    @JsonProperty("label") val label: String? = null,
    @JsonProperty("lang") val lang: String? = null,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class ByseDetailsResponse(
    @JsonProperty("code") val code: String? = null,
    @JsonProperty("embed_frame_url") val embedFrameUrl: String? = null,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class BysePlaybackRoot(
    @JsonProperty("playback") val playback: BysePlaybackPayload? = null,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class BysePlaybackPayload(
    @JsonProperty("algorithm") val algorithm: String? = null,
    @JsonProperty("iv") val iv: String? = null,
    @JsonProperty("payload") val payload: String? = null,
    @JsonProperty("iv2") val iv2: String? = null,
    @JsonProperty("payload2") val payload2: String? = null,
    @JsonProperty("key_parts") val keyParts: List<String>? = null,
    @JsonProperty("keyParts") val keyPartsCamel: List<String>? = null,
    @JsonProperty("version") val version: Int? = null,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class ByseDecryptedRoot(
    @JsonProperty("sources") val sources: List<ByseSourceItem>? = null,
)

@JsonIgnoreProperties(ignoreUnknown = true)
data class ByseSourceItem(
    @JsonProperty("url") val url: String? = null,
    @JsonProperty("label") val label: String? = null,
    @JsonProperty("quality") val quality: String? = null,
    @JsonProperty("mime_type") val mimeType: String? = null,
)

object AnimeChickenJson {
    val mapper: ObjectMapper = jacksonObjectMapper().apply {
        configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false)
    }

    inline fun <reified T> parse(json: String): T? = try {
        mapper.readValue(json, T::class.java)
    } catch (_: Exception) {
        null
    }

    inline fun <reified T> convert(node: JsonNode?): T? = try {
        if (node == null || node.isNull) null else mapper.treeToValue(node, T::class.java)
    } catch (_: Exception) {
        null
    }

    fun toJson(value: Any): String = mapper.writeValueAsString(value)
}

object AnimeChickenQueries {
    const val POPULAR_QUERY = """
        query (${'$'}type: VaildPopularTypeEnumType!, ${'$'}size: Int!, ${'$'}dateRange: Int, ${'$'}page: Int, ${'$'}allowAdult: Boolean, ${'$'}denyEcchi: Boolean) {
          queryPopular(type: ${'$'}type, size: ${'$'}size, dateRange: ${'$'}dateRange, page: ${'$'}page, allowAdult: ${'$'}allowAdult, denyEcchi: ${'$'}denyEcchi) {
            recommendations {
              anyCard {
                _id
                name
                englishName
                nativeName
                thumbnail
                type
                score
                availableEpisodes
              }
            }
          }
        }
    """

    const val SHOWS_QUERY = """
        query (${'$'}search: SearchInput, ${'$'}limit: Int, ${'$'}page: Int, ${'$'}translationType: VaildTranslationTypeEnumType, ${'$'}countryOrigin: VaildCountryOriginEnumType) {
          shows(search: ${'$'}search, limit: ${'$'}limit, page: ${'$'}page, translationType: ${'$'}translationType, countryOrigin: ${'$'}countryOrigin) {
            edges {
              _id
              name
              englishName
              nativeName
              thumbnail
              type
              score
              availableEpisodes
            }
          }
        }
    """

    const val SHOW_DETAIL_QUERY = """
        query (${'$'}showId: String!) {
          show(_id: ${'$'}showId) {
            _id
            name
            englishName
            nativeName
            thumbnail
            banner
            description
            type
            status
            score
            genres
            tags
            studios
            episodeDuration
            airedStart
            availableEpisodes
            availableEpisodesDetail
          }
        }
    """

    // show { _id name } MUST be present to avoid server error setting countryOfOrigin
    const val EPISODE_QUERY = """
        query (${'$'}showId: String!, ${'$'}translationType: VaildTranslationTypeEnumType!, ${'$'}episodeString: String!) {
          episode(showId: ${'$'}showId, translationType: ${'$'}translationType, episodeString: ${'$'}episodeString) {
            episodeString
            sourceUrls
            show {
              _id
              name
            }
          }
        }
    """
}

object AnimeChickenCrypto {
    private const val SALT_PREFIX_V1 = "Simt0uagFbGR2K7P"
    private const val SALT_PREFIX_V2 = "Wn7kR4pX9mQ2vL8sT5yH3jC6bF1:"
    private const val UNS_AES_KEY = "kiemtienmua911ca"
    private val UNS_AES_IVS = listOf("1234567890oiuytr", "0123456789abcdef")

    private val NON_HEX_REGEX = Regex("[^0-9a-fA-F]")
    private val UNICODE_ESCAPE_REGEX = Regex("""\\u([0-9a-fA-F]{4})""")
    private val OKRU_HLS_REGEXES = listOf(
        Regex(""""ondemandHls"\s*:\s*"([^"]+)""""),
        Regex(""""hlsManifestUrl"\s*:\s*"([^"]+)""""),
        Regex(""""hlsMasterPlaylistUrl"\s*:\s*"([^"]+)"""")
    )

    // PNG IEND chunk type + CRC32 (exact 8-byte trailer matched by libapp.so)
    private val PNG_IEND_CRC = byteArrayOf(
        0x49, 0x45, 0x4E, 0x44,
        0xAE.toByte(), 0x42, 0x60, 0x82.toByte()
    )

    private const val TS_SYNC_BYTE: Byte = 0x47
    private const val TS_PACKET_SIZE = 188
    private const val TS_SCAN_MIN_LEN = TS_PACKET_SIZE * 3 // 564 bytes

    // Pure-Kotlin RFC 4648 / base64url decode table so Android API 21..25 & JVM tests behave identically.
    private val B64_DECODE_TABLE = IntArray(256) { -1 }.apply {
        for (i in 'A'..'Z') this[i.code] = i.code - 'A'.code
        for (i in 'a'..'z') this[i.code] = i.code - 'a'.code + 26
        for (i in '0'..'9') this[i.code] = i.code - '0'.code + 52
        this['+'.code] = 62
        this['-'.code] = 62
        this['/'.code] = 63
        this['_'.code] = 63
    }

    fun base64DecodeFlexible(input: String): ByteArray {
        val cleaned = buildString(input.length) {
            for (ch in input) {
                if (!ch.isWhitespace() && ch != '=') append(ch)
            }
        }
        if (cleaned.isEmpty()) return ByteArray(0)
        val rem = cleaned.length % 4
        require(rem != 1) { "Invalid base64 length" }

        val outLen = (cleaned.length * 3) / 4
        val out = ByteArray(outLen)
        var outIdx = 0
        var buf = 0
        var bits = 0
        for (ch in cleaned) {
            val code = ch.code
            val v = if (code in 0..255) B64_DECODE_TABLE[code] else -1
            require(v >= 0) { "Invalid base64 char: $ch" }
            buf = (buf shl 6) or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out[outIdx++] = ((buf shr bits) and 0xFF).toByte()
            }
        }
        return if (outIdx == outLen) out else out.copyOf(outIdx)
    }

    fun hexToBytes(hex: String): ByteArray {
        require(hex.length % 2 == 0) { "Hex string length must be even" }
        val out = ByteArray(hex.length / 2)
        for (i in out.indices) {
            val hi = Character.digit(hex[i * 2], 16)
            val lo = Character.digit(hex[i * 2 + 1], 16)
            require(hi >= 0 && lo >= 0) { "Invalid hex chars at $i" }
            out[i] = ((hi shl 4) or lo).toByte()
        }
        return out
    }

    fun bytesToLowerHex(bytes: ByteArray, offset: Int = 0, length: Int = bytes.size - offset): String {
        val hexChars = "0123456789abcdef"
        val sb = StringBuilder(length * 2)
        for (i in offset until (offset + length)) {
            val v = bytes[i].toInt() and 0xFF
            sb.append(hexChars[v ushr 4])
            sb.append(hexChars[v and 0x0F])
        }
        return sb.toString()
    }

    fun sha256(input: String): ByteArray {
        return MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
    }

    /**
     * Decrypts AnimeChicken encrypted API blobs (`_m: "a1"` or `_m: "a2"`).
     * First 6 bytes of base64-decoded payload are lowercase-hex encoded into SHA-256 KDF,
     * remaining bytes are XORed against the repeating 32-byte keystream.
     */
    fun decryptApiPayload(blob: String, mode: String? = "a1"): String {
        val raw = base64DecodeFlexible(blob)
        require(raw.size >= 7) { "Encrypted payload too short (${raw.size} bytes)" }

        val saltHex = bytesToLowerHex(raw, 0, 6)
        val keySeed = if (mode == "a2") {
            "$SALT_PREFIX_V2$saltHex:v2"
        } else {
            "$SALT_PREFIX_V1$saltHex"
        }
        val key = sha256(keySeed)
        val ctLen = raw.size - 6
        val pt = ByteArray(ctLen)
        for (i in 0 until ctLen) {
            pt[i] = (raw[i + 6].toInt() xor key[i % key.size].toInt()).toByte()
        }
        return String(pt, Charsets.UTF_8)
    }

    /**
     * Unwraps `{ "_m": "a2", "tobeparsed": "..." }` or `{ "_m": "a2", "mb": "..." }`
     * inside either top-level `data` or per-field objects inside `data`.
     */
    fun decryptJsonEnvelope(rawJson: String): JsonNode {
        val mapper = AnimeChickenJson.mapper
        val root = mapper.readTree(rawJson)
        if (root !is ObjectNode) return root

        val blobNode = root.get("tobeparsed") ?: root.get("mb")
        if (blobNode != null && blobNode.isTextual) {
            val mode = root.get("_m")?.asText("a1") ?: "a1"
            return mapper.readTree(decryptApiPayload(blobNode.asText(), mode))
        }

        val dataNode = root.get("data")
        if (dataNode is ObjectNode) {
            val topBlob = dataNode.get("tobeparsed") ?: dataNode.get("mb")
            if (topBlob != null && topBlob.isTextual) {
                val mode = dataNode.get("_m")?.asText("a1") ?: "a1"
                val decrypted = mapper.readTree(decryptApiPayload(topBlob.asText(), mode))
                root.set<JsonNode>("data", decrypted)
            } else {
                val keys = dataNode.fieldNames().asSequence().toList()
                for (k in keys) {
                    val child = dataNode.get(k)
                    if (child is ObjectNode) {
                        val childBlob = child.get("tobeparsed") ?: child.get("mb")
                        if (childBlob != null && childBlob.isTextual) {
                            val mode = child.get("_m")?.asText("a1") ?: "a1"
                            val decrypted = mapper.readTree(decryptApiPayload(childBlob.asText(), mode))
                            dataNode.set<JsonNode>(k, decrypted)
                        }
                    }
                }
            }
        }
        return root
    }

    /**
     * Legacy AllAnime `--<hex>` sourceUrl decoding (XOR 0x38 per byte), harmless no-op otherwise.
     */
    fun decodeDashHexUrl(rawUrl: String): String {
        if (!rawUrl.startsWith("--")) return rawUrl
        val hex = rawUrl.substring(2)
        if (hex.length % 2 != 0 || hex.any { it.digitToIntOrNull(16) == null }) return rawUrl
        return buildString(hex.length / 2) {
            for (i in hex.indices step 2) {
                val b = hex.substring(i, i + 2).toInt(16) xor 0x38
                append(b.toChar())
            }
        }
    }

    /**
     * Converts relative `/apivtwo/clock?id=...` URLs into `https://<iframeHead>/apivtwo/clock.json?id=...`.
     */
    fun resolveClockJsonUrl(rawUrl: String, iframeHead: String = "allanime.day"): String {
        val decoded = decodeDashHexUrl(rawUrl.trim())
        if (decoded.startsWith("/apivtwo/")) {
            val withJson = if (decoded.contains("?id") && !decoded.contains(".json?id")) {
                decoded.replaceFirst("?id", ".json?id")
            } else {
                decoded
            }
            return "https://$iframeHead$withJson"
        }
        if (decoded.startsWith("//")) return "https:$decoded"
        return decoded
    }

    fun resolveThumbnailUrl(rawUrl: String?): String? {
        val trimmed = rawUrl?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) return trimmed
        if (trimmed.startsWith("//")) return "https:$trimmed"
        val rel = trimmed.trimStart('/')
        return if (rel.startsWith("mcovers/")) {
            "https://aln.youtube-anime.com/$rel"
        } else {
            "https://ytimgf.fast4speed.rsvp/$rel"
        }
    }

    fun extractShowId(urlOrId: String): String {
        val clean = urlOrId.trim().substringBefore('?').substringBefore('#').trimEnd('/')
        for (marker in listOf("/anime/", "/bangumi/")) {
            val idx = clean.indexOf(marker)
            if (idx >= 0) {
                return clean.substring(idx + marker.length).substringBefore('/')
            }
        }
        return clean.substringAfterLast('/')
    }

    /**
     * Strips masquerading PNG/JPEG image wrappers prepended to MPEG-TS video segments.
     */
    fun stripFakeImageHeader(data: ByteArray): ByteArray {
        if (data.isEmpty()) return data

        // 1. Fake PNG: starts with 89 50, strip up through 8-byte IEND+CRC marker
        if (data.size >= 16 && data[0] == 0x89.toByte() && data[1] == 0x50.toByte()) {
            val idx = indexOfBytes(data, PNG_IEND_CRC, 8)
            if (idx >= 0 && idx + PNG_IEND_CRC.size < data.size) {
                val tailStart = idx + PNG_IEND_CRC.size
                if (hasTsSyncAt(data, tailStart) || data.size - tailStart < TS_SCAN_MIN_LEN) {
                    return data.copyOfRange(tailStart, data.size)
                }
                val tsOffset = findTsSyncOffset(data, tailStart)
                return data.copyOfRange(if (tsOffset >= 0) tsOffset else tailStart, data.size)
            }
        }

        // 2. Fake JPEG: starts with FF D8, find FF D9 EOI, skip zero padding
        if (data.size >= 4 && data[0] == 0xFF.toByte() && data[1] == 0xD8.toByte()) {
            var pos = -1
            for (i in 2 until data.size - 1) {
                if (data[i] == 0xFF.toByte() && data[i + 1] == 0xD9.toByte()) {
                    pos = i
                    break
                }
            }
            if (pos >= 0) {
                var off = pos + 2
                while (off < data.size && data[off] == 0.toByte()) {
                    off++
                }
                if (off < data.size) {
                    if (hasTsSyncAt(data, off) || data.size - off < TS_SCAN_MIN_LEN) {
                        return data.copyOfRange(off, data.size)
                    }
                    val tsOffset = findTsSyncOffset(data, off)
                    return data.copyOfRange(if (tsOffset >= 0) tsOffset else off, data.size)
                }
            }
        }

        // 3. Brute-force scan for three MPEG-TS 0x47 sync bytes at stride 188
        val tsOffset = findTsSyncOffset(data, 0)
        if (tsOffset > 0) {
            return data.copyOfRange(tsOffset, data.size)
        }
        return data
    }

    fun startsWithFakeImageHeader(prefix: ByteArray): Boolean {
        if (prefix.size < 2) return false
        val isPng = prefix[0] == 0x89.toByte() && prefix[1] == 0x50.toByte()
        val isJpg = prefix[0] == 0xFF.toByte() && prefix[1] == 0xD8.toByte()
        return isPng || isJpg
    }

    private fun hasTsSyncAt(data: ByteArray, offset: Int): Boolean {
        return offset >= 0 &&
            offset + TS_PACKET_SIZE * 2 < data.size &&
            data[offset] == TS_SYNC_BYTE &&
            data[offset + TS_PACKET_SIZE] == TS_SYNC_BYTE &&
            data[offset + TS_PACKET_SIZE * 2] == TS_SYNC_BYTE
    }

    private fun findTsSyncOffset(data: ByteArray, start: Int): Int {
        if (data.size - start < TS_SCAN_MIN_LEN) return -1
        val limit = data.size - TS_SCAN_MIN_LEN
        for (i in start..limit) {
            if (data[i] == TS_SYNC_BYTE &&
                data[i + TS_PACKET_SIZE] == TS_SYNC_BYTE &&
                data[i + TS_PACKET_SIZE * 2] == TS_SYNC_BYTE
            ) {
                return i
            }
        }
        return -1
    }

    private fun indexOfBytes(haystack: ByteArray, needle: ByteArray, start: Int): Int {
        if (needle.isEmpty() || haystack.size < needle.size) return -1
        val limit = haystack.size - needle.size
        outer@ for (i in start..limit) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    /**
     * Decrypts WatchAnime UNS AES-128-CBC hex payload.
     */
    fun unsAesDecrypt(hexPayload: String): String? {
        val clean = NON_HEX_REGEX.replace(hexPayload, "")
        if (clean.length < 32 || clean.length % 2 != 0) return null
        val ct = hexToBytes(clean)
        val keySpec = SecretKeySpec(UNS_AES_KEY.toByteArray(Charsets.UTF_8), "AES")

        for (ivStr in UNS_AES_IVS) {
            try {
                val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
                cipher.init(Cipher.DECRYPT_MODE, keySpec, IvParameterSpec(ivStr.toByteArray(Charsets.UTF_8)))
                val pt = String(cipher.doFinal(ct), Charsets.UTF_8)
                val trimmed = pt.trimStart()
                if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                    AnimeChickenJson.mapper.readTree(trimmed)
                    return trimmed
                }
            } catch (_: Exception) {
                // Try next IV candidate
            }
        }
        return null
    }

    /**
     * Decrypts Byse / Filemoon playback payloads using AES-256-GCM (128-bit tag).
     * When `version` is 1..20, prioritizes key parts `[version - 1, (31 - version) - 1]`.
     */
    fun filemoonAesGcmDecrypt(
        ivB64Url: String,
        payloadB64Url: String,
        keyParts: List<String>,
        version: Int? = null,
    ): String? {
        if (keyParts.isEmpty()) return null
        val iv = base64DecodeFlexible(ivB64Url)
        val ct = base64DecodeFlexible(payloadB64Url)

        val candidates = LinkedHashSet<List<String>>()
        if (version != null && version in 1..20) {
            val i1 = version - 1
            val i2 = (31 - version) - 1
            if (i1 in keyParts.indices && i2 in keyParts.indices) {
                candidates.add(listOf(keyParts[i1], keyParts[i2]))
            }
        }
        if (keyParts.size >= 2) {
            candidates.add(listOf(keyParts[0], keyParts[1]))
        }
        candidates.add(keyParts)

        for (parts in candidates) {
            try {
                val decodedParts = parts.map { base64DecodeFlexible(it) }
                val totalLen = decodedParts.sumOf { it.size }
                val keyBytes = ByteArray(totalLen)
                var off = 0
                for (p in decodedParts) {
                    System.arraycopy(p, 0, keyBytes, off, p.size)
                    off += p.size
                }
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(keyBytes, "AES"), GCMParameterSpec(128, iv))
                var pt = String(cipher.doFinal(ct), Charsets.UTF_8)
                if (pt.startsWith("\uFEFF")) pt = pt.substring(1)
                val trimmed = pt.trimStart()
                if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                    AnimeChickenJson.mapper.readTree(trimmed)
                    return trimmed
                }
            } catch (_: Exception) {
                // Try fallback key ordering
            }
        }
        return null
    }

    fun decodeOkRuBestHls(html: String): String? {
        var decoded = html
            .replace("&quot;", "\"")
            .replace("&amp;", "&")
        repeat(2) {
            decoded = decoded
                .replace("\\\"", "\"")
                .replace("\\\\", "\\")
        }
        decoded = UNICODE_ESCAPE_REGEX.replace(decoded) { match ->
            match.groupValues[1].toInt(16).toChar().toString()
        }
        for (regex in OKRU_HLS_REGEXES) {
            val match = regex.find(decoded) ?: continue
            val rawUrl = match.groupValues[1].replace("\\/", "/")
            return if (rawUrl.startsWith("//")) "https:$rawUrl" else rawUrl
        }
        return null
    }

    fun sortEpisodeStrings(episodes: Collection<String>): List<String> {
        return episodes.distinct().sortedWith(
            Comparator { a, b ->
                val na = a.trim().toDoubleOrNull()
                val nb = b.trim().toDoubleOrNull()
                when {
                    na != null && nb != null -> na.compareTo(nb)
                    na != null -> -1
                    nb != null -> 1
                    else -> a.compareTo(b)
                }
            }
        )
    }
}
