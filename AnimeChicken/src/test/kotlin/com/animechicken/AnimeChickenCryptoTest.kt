package com.animechicken

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

class AnimeChickenCryptoTest {

    private fun encryptApiPayload(plaintext: String, salt6: ByteArray, mode: String): String {
        require(salt6.size == 6)
        val saltHex = AnimeChickenCrypto.bytesToLowerHex(salt6)
        val keySeed = if (mode == "a2") {
            "Wn7kR4pX9mQ2vL8sT5yH3jC6bF1:$saltHex:v2"
        } else {
            "Simt0uagFbGR2K7P$saltHex"
        }
        val key = AnimeChickenCrypto.sha256(keySeed)
        val pt = plaintext.toByteArray(Charsets.UTF_8)
        val out = ByteArray(6 + pt.size)
        System.arraycopy(salt6, 0, out, 0, 6)
        for (i in pt.indices) {
            out[6 + i] = (pt[i].toInt() xor key[i % key.size].toInt()).toByte()
        }
        return Base64.getEncoder().encodeToString(out)
    }

    private fun b64UrlNoPad(bytes: ByteArray): String {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
    }

    @Test
    fun `decryptApiPayload handles a1 and a2 with whitespace and unpadded base64`() {
        val sampleJson = """{"links":[{"link":"https://cdn.example/video.mp4","mp4":true}]}"""
        val saltA1 = byteArrayOf(0x12, 0x34, 0xAB.toByte(), 0xCD.toByte(), 0xEF.toByte(), 0x01)
        val blobA1 = encryptApiPayload(sampleJson, saltA1, "a1").replace("=", "")
        val wrappedA1 = "  $blobA1 \n "

        assertEquals(sampleJson, AnimeChickenCrypto.decryptApiPayload(wrappedA1, "a1"))

        val saltA2 = byteArrayOf(0x00, 0xFF.toByte(), 0x10, 0x20, 0x30, 0x40)
        val blobA2 = encryptApiPayload(sampleJson, saltA2, "a2")
        assertEquals(sampleJson, AnimeChickenCrypto.decryptApiPayload(blobA2, "a2"))
    }

    @Test
    fun `decryptJsonEnvelope unwraps mb and per-field tobeparsed`() {
        val innerJson = """{"episode":{"sourceUrls":[{"sourceName":"S-mp4","sourceUrl":"/apivtwo/clock?id=123"}]}}"""
        val salt = byteArrayOf(1, 2, 3, 4, 5, 6)
        val blob = encryptApiPayload(innerJson, salt, "a2")

        val mbEnvelope = """{"_m":"a2","mb":"$blob"}"""
        val parsedMb = AnimeChickenCrypto.decryptJsonEnvelope(mbEnvelope)
        assertEquals("S-mp4", parsedMb.path("episode").path("sourceUrls").get(0).path("sourceName").asText())

        val epPayload = """{"episodeString":"1","sourceUrls":[{"sourceName":"Yt-mp4","sourceUrl":"https://tools.fast4speed.rsvp/v.mp4"}]}"""
        val epBlob = encryptApiPayload(epPayload, salt, "a2")
        val gqlEnvelope = """{"data":{"episode":{"_m":"a2","tobeparsed":"$epBlob"}}}"""
        val parsedGql = AnimeChickenCrypto.decryptJsonEnvelope(gqlEnvelope)
        assertEquals(
            "Yt-mp4",
            parsedGql.path("data").path("episode").path("sourceUrls").get(0).path("sourceName").asText()
        )
    }

    @Test
    fun `resolveClockJsonUrl converts relative apivtwo path and dash hex`() {
        assertEquals(
            "https://allanime.day/apivtwo/clock.json?id=abc123",
            AnimeChickenCrypto.resolveClockJsonUrl("/apivtwo/clock?id=abc123")
        )
        assertEquals(
            "https://allanime.day/apivtwo/clock.json?id=xyz",
            AnimeChickenCrypto.resolveClockJsonUrl("/apivtwo/clock.json?id=xyz")
        )
        // Legacy "--" XOR 0x38 encoded "https://example.com"
        val encodedDash = "--" + "https://example.com".toByteArray().joinToString("") {
            "%02x".format((it.toInt() and 0xFF) xor 0x38)
        }
        assertEquals("https://example.com", AnimeChickenCrypto.decodeDashHexUrl(encodedDash))
    }

    @Test
    fun `resolveThumbnailUrl handles full, protocol-relative, mcovers and images3 paths`() {
        assertNull(AnimeChickenCrypto.resolveThumbnailUrl("  "))
        assertEquals(
            "https://s4.anilist.co/cover.jpg",
            AnimeChickenCrypto.resolveThumbnailUrl("https://s4.anilist.co/cover.jpg")
        )
        assertEquals(
            "https://cdn.example.com/a.jpg",
            AnimeChickenCrypto.resolveThumbnailUrl("//cdn.example.com/a.jpg")
        )
        assertEquals(
            "https://aln.youtube-anime.com/mcovers/a_tbs/dhw/tuJPPDqTr8g4Wumq6.jpg",
            AnimeChickenCrypto.resolveThumbnailUrl("mcovers/a_tbs/dhw/tuJPPDqTr8g4Wumq6.jpg")
        )
        assertEquals(
            "https://ytimgf.fast4speed.rsvp/images3/__Show__/thumbnail/sAz8axrEJidoe5Dsb.png",
            AnimeChickenCrypto.resolveThumbnailUrl("images3/__Show__/thumbnail/sAz8axrEJidoe5Dsb.png")
        )
    }

    @Test
    fun `stripFakeImageHeader strips PNG, JPEG and scans brute-force TS sync`() {
        val fakeTs = ByteArray(564) { i ->
            if (i % 188 == 0) 0x47 else (i and 0xFF).toByte()
        }
        val fakePng = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 1, 2, 3, 4) +
            byteArrayOf(0x49, 0x45, 0x4E, 0x44, 0xAE.toByte(), 0x42, 0x60, 0x82.toByte())
        assertTrue(AnimeChickenCrypto.startsWithFakeImageHeader(fakePng))
        assertArrayEquals(fakeTs, AnimeChickenCrypto.stripFakeImageHeader(fakePng + fakeTs))

        val fakeJpg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 0xFF.toByte(), 0xD9.toByte(), 0, 0)
        assertTrue(AnimeChickenCrypto.startsWithFakeImageHeader(fakeJpg))
        assertArrayEquals(fakeTs, AnimeChickenCrypto.stripFakeImageHeader(fakeJpg + fakeTs))

        val arbitraryPrefix = byteArrayOf(0x01, 0x02, 0x03, 0x04)
        assertArrayEquals(fakeTs, AnimeChickenCrypto.stripFakeImageHeader(arbitraryPrefix + fakeTs))
        assertArrayEquals(fakeTs, AnimeChickenCrypto.stripFakeImageHeader(fakeTs))
    }

    @Test
    fun `unsAesDecrypt handles both IV candidates and noise filtering`() {
        val expected = """{"source":"https://example.com/master.m3u8"}"""
        val keySpec = SecretKeySpec("kiemtienmua911ca".toByteArray(Charsets.UTF_8), "AES")
        for (iv in listOf("1234567890oiuytr", "0123456789abcdef")) {
            val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(Cipher.ENCRYPT_MODE, keySpec, IvParameterSpec(iv.toByteArray(Charsets.UTF_8)))
            val ct = cipher.doFinal(expected.toByteArray(Charsets.UTF_8))
            val noisyHex = AnimeChickenCrypto.bytesToLowerHex(ct).chunked(4).joinToString("-")
            assertEquals(expected, AnimeChickenCrypto.unsAesDecrypt(noisyHex))
        }
    }

    @Test
    fun `filemoonAesGcmDecrypt handles 2-part keys and versioned 31-part key selection`() {
        val json = """{"sources":[{"url":"https://edge.example/index.m3u8"}]}"""
        val partA = ByteArray(16) { (it + 1).toByte() }
        val partB = ByteArray(16) { (it + 17).toByte() }
        val iv = ByteArray(12) { (it + 3).toByte() }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(partA + partB, "AES"), GCMParameterSpec(128, iv))
        val ct = cipher.doFinal(("\uFEFF" + json).toByteArray(Charsets.UTF_8))

        // Standard 2-part layout
        val outSimple = AnimeChickenCrypto.filemoonAesGcmDecrypt(
            b64UrlNoPad(iv),
            b64UrlNoPad(ct),
            listOf(b64UrlNoPad(partA), b64UrlNoPad(partB)),
            version = null,
        )
        assertEquals(json, outSimple)

        // Version = 5 selects indices [5-1 = 4, (31-5)-1 = 25]
        val parts30 = MutableList(30) { idx -> b64UrlNoPad(ByteArray(16) { (idx + 99).toByte() }) }
        parts30[4] = b64UrlNoPad(partA)
        parts30[25] = b64UrlNoPad(partB)
        val outVersioned = AnimeChickenCrypto.filemoonAesGcmDecrypt(
            b64UrlNoPad(iv),
            b64UrlNoPad(ct),
            parts30,
            version = 5,
        )
        assertEquals(json, outVersioned)
    }

    @Test
    fun `decodeOkRuBestHls and episode sorting work on real formatting`() {
        val escapedHtml = """<div data-options="{\"flashvars\":{\"metadata\":\"{\\\"ondemandHls\\\":\\\"\\/\\/ok.ru\\/hls\\/1234.m3u8?t=1\\\"}\"}}">"""
        val hls = AnimeChickenCrypto.decodeOkRuBestHls(escapedHtml)
        assertNotNull(hls)
        assertEquals("https://ok.ru/hls/1234.m3u8?t=1", hls)

        val sorted = AnimeChickenCrypto.sortEpisodeStrings(listOf("10", "2", "10.5", "1", "SP", "10"))
        assertEquals(listOf("1", "2", "10", "10.5", "SP"), sorted)
        assertEquals("AwZjpF93E4XQqv5Sx", AnimeChickenCrypto.extractShowId("https://allmanga.to/anime/AwZjpF93E4XQqv5Sx"))
    }

    @Test
    fun `jackson models deserialize ShowCard, EpisodePayload and ClockResponse`() {
        val showJson = """
            {
              "_id": "Bvy7r6jX3LMGC2jy2",
              "name": "Chainsaw Man Movie: Reze-hen",
              "type": "Movie",
              "status": "Finished",
              "score": 8.6,
              "episodeDuration": 5940000,
              "airedStart": {"year": 2025, "month": 9, "date": 19},
              "availableEpisodes": {"sub": 1, "dub": 1, "raw": 0},
              "availableEpisodesDetail": {"sub": ["1"], "dub": ["1"]}
            }
        """.trimIndent()
        val card = AnimeChickenJson.parse<ShowCard>(showJson)
        assertNotNull(card)
        assertEquals("Bvy7r6jX3LMGC2jy2", card!!.id)
        assertEquals("Movie", card.type)
        assertEquals(5940000L, card.episodeDuration?.toLong())
        assertEquals(2025, card.airedStart?.year)

        val epJson = AnimeChickenJson.toJson(EpisodePayload("Bvy7r6jX3LMGC2jy2", "1", "sub"))
        val parsedEp = AnimeChickenJson.parse<EpisodePayload>(epJson)
        assertNotNull(parsedEp)
        assertEquals("Bvy7r6jX3LMGC2jy2", parsedEp!!.showId)
        assertEquals("1", parsedEp.ep)
        assertEquals("sub", parsedEp.tr)

        val clockJson = """{"links":[{"link":"https://sharepoint.com/x.mp4","mp4":true,"resolutionStr":"1080p"}]}"""
        val clock = AnimeChickenJson.parse<ClockResponse>(clockJson)
        assertNotNull(clock)
        assertEquals("1080p", clock!!.links!!.first().resolutionStr)
    }

    @Test
    fun `graphql queries keep scalar Object fields unexpanded and select show block on episode`() {
        val queries = listOf(
            AnimeChickenQueries.POPULAR_QUERY,
            AnimeChickenQueries.SHOWS_QUERY,
            AnimeChickenQueries.SHOW_DETAIL_QUERY,
        )
        for (q in queries) {
            assertTrue("availableEpisodes is a JSON scalar and must not have subfields", !q.contains("availableEpisodes {"))
        }
        assertTrue(AnimeChickenQueries.SHOW_DETAIL_QUERY.contains("availableEpisodesDetail"))
        assertTrue(AnimeChickenQueries.EPISODE_QUERY.contains("show {"))
    }
}
