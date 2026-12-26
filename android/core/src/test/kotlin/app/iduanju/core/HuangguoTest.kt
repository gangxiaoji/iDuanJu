package app.iduanju.core

import app.iduanju.core.huangguo.*
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Ported from iOS CoverMappingTests / SiteParsingTests (huangguo parts) + offline crypto round trips. */
class HuangguoTest {
    @Test fun landingPageCannotWinMirrorRace() {
        assertFalse(HuangguoClient.isAICatalogResponse(200,"<div class='hg-drama-card'>最新地址入口</div>"))
        assertFalse(HuangguoClient.isAICatalogResponse(404,"""{"data":{"items":[]}}"""))
        assertTrue(HuangguoClient.isAICatalogResponse(200,"""{"data":{"items":[]}}"""))
        val c=HuangguoClient()
        val good="https://00b4b.adihsppe.cc"
        c.fixture={u->when { u.endsWith("/")->"<div class='hg-drama-card'>"
            u=="$good/api/videos/category/ai-duanju?sort=hot&page=1&size=1"->"""{"data":{"items":[]}}"""
            else->null }}
        assertEquals(good,c.ensureAIBase())
    }

    @Test fun covers() {
        val page = "https://00b4b.adihsppe.cc/video/1/"
        val h = """<meta property="og:image" content="https://expose.eisees.com/x.jpg"><script>{"coverSrc":"https:\/\/pic.drleao.cn\/upload_01\/upload\/20261107\/a.jpeg?auth_key=1-0-0-ab"}</script>"""
        val c = HuangguoClient.aiDetailCover(h, page, "")
        assertEquals("https://pic.drleao.cn/upload_01/upload/20261107/a.jpeg?auth_key=1-0-0-ab", c)
        assertEquals(CoverCrypto.Kind.aiAES, CoverCrypto.kind(c))
        assertEquals(CoverCrypto.Kind.aiAES, CoverCrypto.kind("https://pic.gwvoos.com/upload_01/upload/20261107/a.jpeg"))
        // New AI cover CDN (hfdqcn / generic pic.* + /upload_01/): must decrypt as aiAES, not plain.
        assertEquals(CoverCrypto.Kind.aiAES, CoverCrypto.kind("https://pic.hfdqcn.cn/upload_01/upload/20261201/b.jpeg?auth_key=3"))
        assertEquals(CoverCrypto.Kind.aiAES, CoverCrypto.kind("https://pic.some-new-cdn.example.net/upload_01/upload/20261201/c.jpeg"))
        assertEquals("https://pic.hfdqcn.cn/u/x.jpg?auth_key=4", HuangguoClient.aiDetailCover("""<img data-src="https://pic.hfdqcn.cn/u/x.jpg?auth_key=4">""", page, ""))
        assertEquals("https://pic.brand-new.example.org/upload_01/upload/9/d.jpeg", HuangguoClient.aiDetailCover("""<img data-src="https://pic.brand-new.example.org/upload_01/upload/9/d.jpeg">""", page, ""))
        assertEquals(CoverCrypto.Kind.plain, CoverCrypto.kind("https://images.example.com/normal/photo.jpg"))
        // Rank JSON-LD list covers on the new CDN hosts.
        val rankHtml = """<a href="/video/123/x">t</a><img src="https://pic.hfdqcn.cn/upload_01/upload/2026/a.jpeg"><a href="/video/456/x">t</a><img src="https://pic.newcdn.example.com/upload_01/upload/2026/b.jpeg"><script type="application/ld+json">{"@graph":[{"@type":"ItemList","@id":"https://m.example.com/ranks/recommend/#itemlist","itemListElement":[{"@type":"ListItem","position":1,"url":"https://m.example.com/video/123","name":"剧一"},{"@type":"ListItem","position":2,"url":"https://m.example.com/video/456","name":"剧二"}]}]}</script>"""
        val ranked = HuangguoClient().parseRankJSONLD(rankHtml, "recommend", "https://m.example.com")
        assertEquals(2, ranked.size)
        assertEquals("https://pic.hfdqcn.cn/upload_01/upload/2026/a.jpeg", ranked[0].cover)
        assertEquals("https://pic.newcdn.example.com/upload_01/upload/2026/b.jpeg", ranked[1].cover)
        assertEquals("https://pic.gwvoos.com/u/b.jpg?auth_key=2", HuangguoClient.aiDetailCover("""<img data-src="https://pic.gwvoos.com/u/b.jpg?auth_key=2">""", page, ""))
        val onlyOG = """<meta property="og:image" content="https://expose.eisees.com/x.jpg">"""
        assertEquals("https://pic.drleao.cn/list.jpeg", HuangguoClient.aiDetailCover(onlyOG, page, "https://pic.drleao.cn/list.jpeg"))
        assertEquals("", HuangguoClient.aiDetailCover(onlyOG, page, ""))
        assertEquals("https://00b4b.adihsppe.cc/static/p/1.jpg", HuangguoClient.aiDetailCover("""{"posterSrc":"/static/p/1.jpg"}""", page, ""))
        assertEquals("https://zzzznnn.lkkwip.cn/cf230705/image/d3/x.jpg", HuangguoClient.absCover("cf230705/image/d3/x.jpg", "https://zzzznnn.lkkwip.cn/"))
        assertEquals("https://a.example.com/x.jpg", HuangguoClient.absCover("http://a.example.com/x.jpg", "https://cdn"))
        assertEquals("https://a.example.com/x.jpg", HuangguoClient.absCover("//a.example.com/x.jpg", "https://cdn"))
        assertEquals(CoverCrypto.Kind.legacyXOR, CoverCrypto.kind("https://zzzznnn.lkkwip.cn/cf230705/image/d3/x.jpg"))
        val og = """<meta property="og:image" content="/uploads/lib/series/1987/cover.webp?v=1">"""
        assertEquals("https://huangguo.video/uploads/lib/series/1987/cover.webp?v=1", HGHtml.resolve("https://huangguo.video/series/s5wm9tsc", HGHtml.ogImage(og)))
        // Fetcher fallback helpers: recognise real image magic, decrypt ciphertext, never
        // treat an encrypted body as a picture or re-decrypt a plain image.
        val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 0xFF.toByte(), 0xD9.toByte())
        assertTrue(CoverCrypto.looksLikeImage(jpeg))
        assertFalse(CoverCrypto.looksLikeImage(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16)))
        assertArrayEquals(jpeg, CoverCrypto.resolveCoverBytes(jpeg, CoverCrypto.Kind.aiAES))
        val cipher = javax.crypto.Cipher.getInstance("AES/CBC/NoPadding").apply {
            init(javax.crypto.Cipher.ENCRYPT_MODE, javax.crypto.spec.SecretKeySpec("f5d965df75336270".toByteArray(), "AES"), javax.crypto.spec.IvParameterSpec("97b60394abc2fbe1".toByteArray()))
        }
        val ct = cipher.doFinal(jpeg.copyOf(16))
        assertFalse(CoverCrypto.looksLikeImage(ct))
        assertArrayEquals(jpeg.copyOf(16), CoverCrypto.resolveCoverBytes(ct, CoverCrypto.Kind.aiAES))
        assertArrayEquals(jpeg, CoverCrypto.resolveCoverBytes(jpeg, CoverCrypto.Kind.plain))
    }

    @Test fun idsAndFilters() {
        val s = HuangguoClient.sid(HuangguoSub.video, "series/abc")
        assertFalse(s.contains("/"))
        assertEquals(Triple(HuangguoSub.video, "series/abc", null), HuangguoClient.split(s))
        assertEquals(Triple(HuangguoSub.ai, "123", "4"), HuangguoClient.split("huangguo:ai:123:4"))
        assertTrue(HuangguoClient.blocked("被迫的夜晚")); assertTrue(HuangguoClient.blocked("萝莉")); assertFalse(HuangguoClient.blocked("霸道总裁"))
        assertEquals("""{"devID":"x","isAppStore":false,"sysType":"ios"}""", HuangguoClient.encodeSorted(mapOf("sysType" to "ios", "devID" to "x", "isAppStore" to false)))
        val pb = HuangguoClient.parsePlayback("""{"status":1,"data":{"manifest_method":"GET","id":"12","ep":3,"streams":{"main":"https://c.example.com/a.m3u8"},"cdn":{"m3u8Enabled":true,"authKey":"x-cdn-auth","authValue":"v1","app":"a"}}}""", "12", 3)
        assertEquals("https://c.example.com/a.m3u8", pb.main); assertEquals(mapOf("x-cdn-auth" to "v1", "x-cdn-app" to "a"), pb.cdn)
    }

    @Test fun parsers() {
        val c = HuangguoClient()
        val ai = """<div class="hg-drama-card" data-track-id="77" data-track-title="霸道总裁"><img data-src="https://pic.drleao.cn/a.jpg"><span class="hg-drama-card__episode">全20集</span></div>"""
        val items = c.parseAICards(ai, "https://m.example.com/recommend/1/", "https://m.example.com")
        assertEquals(1, items.size); assertEquals("霸道总裁", items[0].title); assertEquals(20, items[0].episodeCount); assertEquals("huangguo:ai:77", items[0].seriesId)
        val eps = c.parseAIEpisodes("""<a class="hg-web-play__ep" data-ep-id="1" href="/video/77/">1</a><a class="hg-web-play__ep" data-ep-id="2" href="/video/77/ep-2/">2</a><a href="/video/99/">x</a>""", "https://m.example.com/video/77/", "77")
        assertEquals(listOf(1, 2), eps.map { it.ep }); assertEquals("第2集", eps[1].title)
        val v = """<article class="video-card group"><a href="/series/s75" class="x"><img src="/uploads/c.webp" alt="某剧"></a></article><article class="video-card"><a href="/video/v1"><img alt="第2集" src="/u.webp"></a><div data-hls="/hls/v1.m3u8"></div></article>"""
        val cards = c.parseVideoCards(v, "https://huangguo.video/videos")
        assertEquals(listOf("huangguo:video:series~s75", "huangguo:video:video~v1"), cards.map { it.seriesId })
        assertEquals("https://huangguo.video/uploads/c.webp", cards[0].cover)
        val veps = c.parseVideoEpisodes(v, "https://huangguo.video/series/s75")
        assertEquals(1, veps.size); assertEquals(2, veps[0].ep); assertEquals("https://huangguo.video/hls/v1.m3u8", veps[0].media)
    }

    @Test fun crypto() {
        val key = "k".repeat(16).toByteArray(); val iv = "i".repeat(16).toByteArray()
        val enc = HuangguoClient.aesCBC(true, "hello".toByteArray(), key, iv)
        assertEquals("hello", String(HuangguoClient.aesCBC(false, enc, key, iv)))
        val x = ByteArray(120) { it.toByte() }
        assertArrayEquals(x, CoverCrypto.decrypt(CoverCrypto.decrypt(x, CoverCrypto.Kind.legacyXOR), CoverCrypto.Kind.legacyXOR))
    }

    private fun get(u: String, h: Map<String, String>): ByteArray {
        val b = okhttp3.Request.Builder().url(u); h.forEach { (k, v) -> b.header(k, v) }
        return okhttp3.OkHttpClient().newCall(b.build()).execute().use { r -> if (!r.isSuccessful) error("HTTP ${r.code}"); r.body!!.bytes() }
    }

    /** Live: counts only (adult source — titles are not printed). */
    @Test fun live() {
        assumeTrue(System.getProperty("idj.live") == "1")
        val c = HuangguoClient()
        val v = runCatching { c.list(HuangguoClient.videoChannels[0], 1) }
        println("hg video list=" + v.map { it.items.size }.getOrElse { "ERR " + it.message })
        v.getOrNull()?.items?.firstOrNull()?.let { s ->
            val d = runCatching { c.detail(s.seriesId, s.title, s.cover) }
            println("hg video detail eps=" + d.map { it.episodes.size }.getOrElse { "ERR " + it.message })
            d.getOrNull()?.episodes?.firstOrNull()?.let { e -> println("hg video resolve=" + runCatching { c.resolve(e).streams.first().let { it.kind.name + " " + it.url.substringBefore('?').takeLast(12) } }.getOrElse { "ERR " + it.message }) }
        }
        val a = runCatching { c.list(HuangguoClient.aiChannels[0], 1) }
        println("hg ai list=" + a.map { it.items.size }.getOrElse { "ERR " + it.message })
        a.getOrNull()?.items?.firstOrNull()?.let { s ->
            val d = runCatching { c.detail(s.seriesId, s.title, s.cover) }
            println("hg ai detail eps=" + d.map { it.episodes.size }.getOrElse { "ERR " + it.message })
            d.getOrNull()?.episodes?.firstOrNull()?.let { e -> println("hg ai resolve=" + runCatching { c.resolve(e).streams.first().let { it.kind.name + " hdr=" + it.headers.keys + " manifest=" + get(it.url, it.headers).let { b -> String(b).lineSequence().first() + " (" + b.size + " B)" } } }.getOrElse { "ERR " + it.message }) }
            // cover: fetch + decrypt + decode header (dimensions only)
            println("hg ai cover kind=${CoverCrypto.kind(s.cover)} " + runCatching { val b = CoverCrypto.decrypt(get(s.cover, mapOf("User-Agent" to HuangguoClient.UA)), CoverCrypto.kind(s.cover)); val img = javax.imageio.ImageIO.read(b.inputStream()); "magic=%02x%02x".format(b[0], b[1]) + (img?.let { " ${it.width}x${it.height}" } ?: "") }.getOrElse { "ERR " + it.message })
        }
        val l = runCatching { c.legacyChannels() }
        println("hg legacy tabs=" + l.map { it.size }.getOrElse { "ERR " + it.message })
        l.getOrNull()?.firstOrNull()?.let { ch -> println("hg legacy list=" + runCatching { c.list(ch, 1).items.size }.getOrElse { "ERR " + it.message }) }
    }
}
