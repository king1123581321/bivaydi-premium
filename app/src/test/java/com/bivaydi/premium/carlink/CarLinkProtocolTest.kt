package com.bivaydi.premium.carlink

import com.bivaydi.premium.core.ui.WidgetIds
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.file.Files

class CarLinkProtocolTest {

    private val limits = UiLimits(appearances = 3, clusterDesigns = 11, launcherStyles = 4)

    // ---------------------------------------------------------------- yollar

    @Test
    fun pathsAreUnderCarDeviceRoot() {
        val id = "abc123xyz0"
        assertEquals("car/abc123xyz0/status.json", CarLinkPaths.status(id))
        assertEquals("car/abc123xyz0/commands.json", CarLinkPaths.commands(id))
        assertEquals("car/abc123xyz0/acks.json", CarLinkPaths.acks(id))
        assertEquals("car/abc123xyz0/logcat.txt", CarLinkPaths.logcat(id))
        // 2026-12-06T14:22:33.123Z
        val ts = 1796566953123L
        assertEquals("car/abc123xyz0/screens/${CarLinkPaths.stamp(ts)}_app.webp", CarLinkPaths.screen(id, ts, "app"))
        assertEquals("car/abc123xyz0/camera/${CarLinkPaths.stamp(ts)}_surround-2.jpg", CarLinkPaths.camera(id, ts, "surround 2"))
        assertTrue(CarLinkPaths.stamp(ts).matches(Regex("\\d{8}-\\d{6}-\\d{3}")))
    }

    @Test(expected = IllegalArgumentException::class)
    fun invalidDeviceIdRejected() { CarLinkPaths.status("../etc") }

    @Test
    fun deviceIdAndRepoValidation() {
        assertTrue(CarLinkPaths.isValidDeviceId("a1b2c3"))
        assertFalse(CarLinkPaths.isValidDeviceId("ABCDEF"))
        assertFalse(CarLinkPaths.isValidDeviceId("abc"))
        assertFalse(CarLinkPaths.isValidDeviceId("abc/def"))
        assertTrue(CarLinkPaths.isValidRepo("king1123581321/bivaydi-car-link"))
        assertFalse(CarLinkPaths.isValidRepo("king/../other"))
        assertFalse(CarLinkPaths.isValidRepo("noslash"))
        assertFalse(CarLinkPaths.isValidRepo("a/b/c"))
    }

    @Test
    fun contentsApiPathEncodesAndGuards() {
        assertEquals(
            "/repos/o/r/contents/car/abc123/screens/x%20y.webp",
            CarLinkPaths.contentsApiPath("o/r", "car/abc123/screens/x y.webp"),
        )
        listOf("car/../secret", "other/abc123/status.json", "car//x", "/car/x").forEach { bad ->
            val r = runCatching { CarLinkPaths.contentsApiPath("o/r", bad) }
            assertTrue("reddedilmeliydi: $bad", r.isFailure)
        }
    }

    @Test
    fun sanitize() {
        assertEquals("surround-2", CarLinkPaths.sanitize("Surround 2"))
        assertEquals("x", CarLinkPaths.sanitize("///"))
        assertEquals(24, CarLinkPaths.sanitize("a".repeat(100)).length)
    }

    // ---------------------------------------------------------------- komut beyaz listesi

    @Test
    fun parsesAllWhitelistedCommands() {
        val r = CommandParser.parse(
            """{"commands":[
              {"id":"c1","type":"status"},
              {"id":"c2","type":"screenshot","args":{"target":"cluster"}},
              {"id":"c3","type":"screenshot"},
              {"id":"c4","type":"camera","args":{"target":"surround"}},
              {"id":"c5","type":"camera"},
              {"id":"c6","type":"logcat"},
              {"id":"c7","type":"ui_override","args":{"theme":{"cornerRadius":20}}},
              {"id":"c8","type":"open_screen","args":{"tab":"cluster"}}
            ]}""",
            limits,
        )
        assertNull(r.error)
        assertTrue(r.rejected.isEmpty())
        assertEquals(8, r.commands.size)
        assertEquals(CarLinkCommand.Screenshot("c2", ScreenshotTarget.CLUSTER), r.commands[1])
        assertEquals(CarLinkCommand.Screenshot("c3", ScreenshotTarget.APP), r.commands[2])
        assertEquals(CarLinkCommand.Camera("c4", CameraTarget.SURROUND), r.commands[3])
        assertEquals(CarLinkCommand.Camera("c5", CameraTarget.FRONT), r.commands[4])
        assertEquals(CarLinkCommand.OpenScreen("c8", "cluster"), r.commands[7])
    }

    @Test
    fun rejectsEverythingOutsideWhitelist() {
        val r = CommandParser.parse(
            """[
              {"id":"x1","type":"install_apk","args":{"url":"http://x"}},
              {"id":"x2","type":"shell","args":{"cmd":"rm -rf /"}},
              {"id":"x3","type":"can_write"},
              {"id":"x4","type":"read_file","args":{"path":"/data/data/other"}},
              {"id":"x5","type":"open_screen","args":{"tab":"com.android.settings"}},
              {"id":"x6","type":"screenshot","args":{"target":"other_app"}},
              {"id":"x7","type":"camera","args":{"target":1}},
              {"id":"bad id!","type":"status"},
              {"type":"status"},
              {"id":"x8"},
              {"id":"x9","type":"status","args":"metin"},
              "metin"
            ]""",
            limits,
        )
        assertTrue(r.commands.isEmpty())
        assertEquals(12, r.rejected.size)
        assertEquals("izin verilmeyen komut", r.rejected.first { it.id == "x1" }.reason)
    }

    @Test
    fun duplicateIdsAndLimits() {
        val dup = CommandParser.parse("""[{"id":"a","type":"status"},{"id":"a","type":"logcat"}]""", limits)
        assertEquals(1, dup.commands.size)
        assertEquals("yinelenen kimlik", dup.rejected.single().reason)

        val many = (1..30).joinToString(",", "[", "]") { """{"id":"c$it","type":"status"}""" }
        val r = CommandParser.parse(many, limits)
        assertEquals(CommandParser.MAX_COMMANDS, r.commands.size)
        assertTrue(r.rejected.any { it.reason.contains("sınırı") })
    }

    @Test
    fun brokenOrHugeFile() {
        assertNotNull(CommandParser.parse("{bozuk", limits).error)
        assertNotNull(CommandParser.parse("x".repeat(CommandParser.MAX_JSON_CHARS + 1), limits).error)
        val empty = CommandParser.parse("", limits)
        assertNull(empty.error); assertTrue(empty.commands.isEmpty())
        assertTrue(CommandParser.parse("""{"başka":1}""", limits).commands.isEmpty())
    }

    // ---------------------------------------------------------------- ui_override

    private fun validate(json: String) = UiOverrideValidator.validate(JSONObject(json), limits)

    @Test
    fun uiOverrideValidValuesAreNormalized() {
        val v = validate(
            """{"theme":{"accent":"0a84ff","card":"#80112233","cardAlpha":0.5,"cornerRadius":12.0,
                "widgets":[{"id":"media","enabled":true,"order":0},{"id":"speed"}]},
               "settings":{"appearance":1,"clusterDesign":10,"layoutDrive":3,"homeCockpit":true}}"""
        ) as UiOverrideValidation.Ok
        assertEquals("#0A84FF", v.value.theme["accent"])
        assertEquals("#80112233", v.value.theme["card"])
        assertEquals(0.5, v.value.theme["cardAlpha"])
        assertEquals(12, v.value.theme["cornerRadius"])
        @Suppress("UNCHECKED_CAST")
        val widgets = v.value.theme["widgets"] as List<Map<String, Any>>
        assertEquals(mapOf("id" to "speed", "enabled" to true, "order" to 1), widgets[1])
        assertEquals(mapOf("appearance" to 1, "clusterDesign" to 10, "layoutDrive" to 3, "homeCockpit" to true), v.value.settings)
        assertFalse(v.value.reset)
    }

    @Test
    fun uiOverrideRejectsUnknownKeysTypesAndRanges() {
        listOf(
            """{"theme":{"fontSize":40}}""",                       // bilinmeyen tema anahtarı
            """{"settings":{"hudBroadcast":true}}""",              // HUD/araç ayarı değil → bilinmeyen
            """{"vehicle":{"gear":"D"}}""",                        // bilinmeyen kök anahtar
            """{"theme":{"cornerRadius":65}}""",
            """{"theme":{"cornerRadius":12.5}}""",
            """{"theme":{"cornerRadius":"12"}}""",
            """{"theme":{"cardAlpha":1.5}}""",
            """{"theme":{"accent":"blue"}}""",
            """{"theme":{"accent":"#12345"}}""",
            """{"theme":{"widgets":[{"id":"speed"},{"id":"speed"}]}}""",
            """{"theme":{"widgets":[{"id":"uydurma"}]}}""",
            """{"theme":{"widgets":[{"id":"speed","x":1}]}}""",
            """{"theme":{"widgets":"speed"}}""",
            """{"settings":{"clusterDesign":11}}""",
            """{"settings":{"layoutPark":-1}}""",
            """{"settings":{"appearance":3}}""",
            """{"settings":{"homeCockpit":1}}""",
            """{"theme":"x"}""",
            """{}""",
            """{"reset":true,"theme":{"cornerRadius":1}}""",
            """{"reset":"evet"}""",
        ).forEach { j -> assertTrue("reddedilmeliydi: $j", validate(j) is UiOverrideValidation.Invalid) }
    }

    @Test
    fun uiOverrideResetAlone() {
        val v = validate("""{"reset":true}""") as UiOverrideValidation.Ok
        assertTrue(v.value.reset)
    }

    @Test
    fun uiOverrideWidgetIdsMatchCoreUi() {
        assertEquals(WidgetIds.ALL.toSet(), UiOverrideValidator.WIDGET_IDS)
    }

    @Test
    fun mergeThemeAccumulatesAndReplaces() {
        val first = UiOverrideValidator.mergeTheme(null, mapOf("cornerRadius" to 10, "accent" to "#FF0000"))
        val second = UiOverrideValidator.mergeTheme(first, mapOf("cornerRadius" to 20, "widgets" to listOf(mapOf("id" to "speed", "enabled" to false, "order" to 0))))
        assertEquals(20, second.getInt("cornerRadius"))
        assertEquals("#FF0000", second.getString("accent"))
        assertEquals("speed", second.getJSONArray("widgets").getJSONObject(0).getString("id"))
        assertFalse(second.getJSONArray("widgets").getJSONObject(0).getBoolean("enabled"))
        assertEquals(10, first.getInt("cornerRadius")) // girdi değişmez
    }

    // ---------------------------------------------------------------- kuyruk

    private fun item(key: String, path: String, size: Long, seq: Long) = QueuedItem(key, path, size, seq)

    @Test
    fun queueCoalescesSamePath() {
        val plan = QueuePolicy.plan(listOf(item("1", "car/a/status.json", 10, 1), item("2", "car/a/screens/x.webp", 10, 2)), "car/a/status.json", 10, 100)
        assertTrue(plan.accept)
        assertEquals(listOf("1"), plan.drop)
    }

    @Test
    fun queueDropsOldestToFit() {
        val existing = listOf(item("3", "c", 40, 3), item("1", "a", 40, 1), item("2", "b", 40, 2))
        val plan = QueuePolicy.plan(existing, "d", 50, 120)
        assertTrue(plan.accept)
        assertEquals(listOf("1", "2"), plan.drop)
    }

    @Test
    fun queueRejectsOversizeAndKeepsWhenFits() {
        assertFalse(QueuePolicy.plan(emptyList(), "a", 121, 120).accept)
        val ok = QueuePolicy.plan(listOf(item("1", "a", 10, 1)), "b", 10, 120)
        assertTrue(ok.accept); assertTrue(ok.drop.isEmpty())
        assertEquals(20L * 1024 * 1024, QueuePolicy.MAX_BYTES)
    }

    @Test
    fun diskQueueRoundTripAndLimit() {
        val dir = Files.createTempDirectory("carlink").toFile()
        try {
            val q = CarLinkUploadQueue(dir, maxBytes = 100)
            assertTrue(q.enqueue("car/a/status.json", ByteArray(30), "s1"))
            assertTrue(q.enqueue("car/a/camera/1.jpg", ByteArray(40), "c1"))
            assertTrue(q.enqueue("car/a/status.json", ByteArray(30), "s2")) // eski status atılır
            assertEquals(2, q.stats().first)
            var dropped = 0
            assertTrue(q.enqueue("car/a/camera/2.jpg", ByteArray(60), "c2") { dropped += it })
            assertEquals(1, dropped) // en eski (camera/1) atıldı
            assertFalse(q.enqueue("car/a/huge", ByteArray(101), "h"))
            // Yeniden açılınca sıra korunur.
            val q2 = CarLinkUploadQueue(dir, maxBytes = 100)
            val first = q2.oldest()!!
            assertEquals("car/a/status.json", first.item.path)
            assertEquals("s2", first.message)
            q2.remove(first)
            assertEquals("car/a/camera/2.jpg", q2.oldest()!!.item.path)
            q2.clear()
            assertNull(q2.oldest())
        } finally {
            dir.deleteRecursively()
        }
    }

    // ---------------------------------------------------------------- hız sınırı

    @Test
    fun backoffRules() {
        val now = 1_000_000_000L
        assertNull(BackoffPolicy.rateLimitDelayMs(200, emptyMap(), null, now, 0))
        assertNull(BackoffPolicy.rateLimitDelayMs(404, emptyMap(), null, now, 0))
        assertEquals(30_000L, BackoffPolicy.rateLimitDelayMs(403, mapOf("retry-after" to "30"), null, now, 0))
        assertEquals(30_000L, BackoffPolicy.rateLimitDelayMs(429, mapOf("retry-after" to "30"), null, now, 5))
        val reset = (now / 1000) + 120
        assertEquals(121_000L, BackoffPolicy.rateLimitDelayMs(403, mapOf("x-ratelimit-remaining" to "0", "x-ratelimit-reset" to reset.toString()), null, now, 0))
        assertEquals(60_000L, BackoffPolicy.rateLimitDelayMs(403, emptyMap(), "You have exceeded a secondary rate limit", now, 0))
        assertEquals(120_000L, BackoffPolicy.rateLimitDelayMs(429, emptyMap(), null, now, 1))
        assertEquals(BackoffPolicy.MAX_RATE_WAIT_MS, BackoffPolicy.rateLimitDelayMs(429, emptyMap(), null, now, 30))
        // İzin hatası (hız sınırı değil) → null: kalıcı hata olarak ele alınır.
        assertNull(BackoffPolicy.rateLimitDelayMs(403, emptyMap(), """{"message":"Resource not accessible by personal access token"}""", now, 0))
        assertEquals(5_000L, BackoffPolicy.networkDelayMs(0))
        assertEquals(10_000L, BackoffPolicy.networkDelayMs(1))
        assertEquals(BackoffPolicy.NETWORK_MAX_MS, BackoffPolicy.networkDelayMs(50))
    }

    // ---------------------------------------------------------------- oturum, onaylar

    @Test
    fun sessionAutoOffAfterThreeHoursOrValet() {
        val t0 = 1_000_000L
        assertFalse(CarLinkSessionPolicy.shouldStop(t0, t0 + 60_000, valet = false))
        assertTrue(CarLinkSessionPolicy.shouldStop(t0, t0 + 60_000, valet = true))
        assertTrue(CarLinkSessionPolicy.shouldStop(t0, t0 + CarLinkSessionPolicy.AUTO_OFF_MS, valet = false))
        assertTrue(CarLinkSessionPolicy.shouldStop(t0, t0 - 10 * 60_000, valet = false)) // saat geri gitti
        assertEquals(CarLinkSessionPolicy.AUTO_OFF_MS - 60_000, CarLinkSessionPolicy.remainingMs(t0, t0 + 60_000))
        assertEquals(0L, CarLinkSessionPolicy.remainingMs(t0, t0 + 10 * CarLinkSessionPolicy.AUTO_OFF_MS))
        assertEquals("2 sa 41 dk", carLinkRemainingText((2 * 60 + 41) * 60_000L + 5_000))
        assertEquals("12 dk", carLinkRemainingText(12 * 60_000L))
    }

    @Test
    fun ackLogNewestFirstCappedAndDeduped() {
        val a = (1..3).map { CarLinkAck("c$it", "status", true, "ok", null, it.toLong()) }
        val log = AckLog.append(emptyList(), a)
        assertEquals(listOf("c3", "c2", "c1"), log.map { it.id })
        val again = AckLog.append(log, listOf(CarLinkAck("c1", "status", false, "yeniden", null, 9)), max = 3)
        assertEquals(listOf("c1", "c3", "c2"), again.map { it.id })
        assertFalse(again.first().ok)
        val json = JSONObject(AckLog.toJson(again))
        assertEquals(3, json.getJSONArray("acks").length())
    }

    @Test
    fun processedIdsCapped() {
        val ids = ProcessedIds.add((1..10).map { "c$it" }, listOf("c2", "n1"), max = 5)
        assertEquals(listOf("c8", "c9", "c10", "c2", "n1"), ids)
    }

    @Test
    fun logRedaction() {
        val token = "github_pat_ABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789"
        val text = "x Authorization: Bearer abcdefghijklmnop y $token z ghp_ABCDEFGHIJKLMNOPQRSTUV123456 w"
        val out = LogRedactor.redact(text, listOf(token))
        assertFalse(out.contains(token))
        assertFalse(out.contains("abcdefghijklmnop"))
        assertFalse(out.contains("ghp_ABCDEFGHIJKLMNOPQRSTUV123456"))
        assertTrue(out.contains("Bearer ***"))
    }

    // ---------------------------------------------------------------- Apps Script taşıyıcısı

    @Test
    fun appsScriptUrlAndValidation() {
        val base = "https://script.google.com/macros/s/ABC_def-123/exec"
        assertTrue(AppsScriptProtocol.isValidBaseUrl(base))
        assertFalse(AppsScriptProtocol.isValidBaseUrl("http://script.google.com/macros/s/x/exec"))
        assertFalse(AppsScriptProtocol.isValidBaseUrl("$base?k=1"))
        assertFalse(AppsScriptProtocol.isValidBaseUrl(""))
        assertEquals(
            "$base?op=put&path=car%2Fabc123%2Fscreens%2Fa%20b.webp&k=k%2By%26z&enc=b64",
            AppsScriptProtocol.buildUrl(base, listOf("op" to "put", "path" to "car/abc123/screens/a b.webp", "k" to "k+y&z", "enc" to "b64")),
        )
    }

    @Test
    fun appsScriptEnvelopeParsing() {
        val ok = AppsScriptProtocol.parseEnvelope("""{"ok":true,"status":200,"content":"{\"commands\":[]}","etag":"1-2"}""")!!
        assertEquals(200, ok.status); assertEquals("{\"commands\":[]}", ok.content); assertEquals("1-2", ok.etag)
        assertEquals(304, AppsScriptProtocol.parseEnvelope("""{"ok":true,"status":304,"etag":"1-2"}""")!!.status)
        val nf = AppsScriptProtocol.parseEnvelope("""{"ok":false,"status":404}""")!!
        assertEquals(404, nf.status); assertNull(nf.content)
        val q = AppsScriptProtocol.parseEnvelope("""{"ok":false,"status":429,"retryAfterS":3600,"error":"kota"}""")!!
        assertEquals(429, q.status); assertEquals(3600L, q.retryAfterS); assertEquals("kota", q.error)
        assertEquals(200, AppsScriptProtocol.parseEnvelope("""{"ok":true}""")!!.status)
        assertNull(AppsScriptProtocol.parseEnvelope("<html>Google giriş</html>"))
        assertNull(AppsScriptProtocol.parseEnvelope(null))
        assertTrue(AppsScriptProtocol.isRedirect(302)); assertFalse(AppsScriptProtocol.isRedirect(200))
    }

    @Test
    fun contentTypesAndSafePaths() {
        assertEquals("application/json", CarLinkContentTypes.forPath("car/a/status.json"))
        assertEquals("text/plain", CarLinkContentTypes.forPath("car/a/logcat.txt"))
        assertEquals("image/webp", CarLinkContentTypes.forPath("car/a/screens/x.webp"))
        assertEquals("image/jpeg", CarLinkContentTypes.forPath("car/a/camera/x.jpg"))
        assertTrue(CarLinkContentTypes.isText("application/json"))
        assertFalse(CarLinkContentTypes.isText("image/jpeg"))
        assertTrue(runCatching { CarLinkPaths.requireSafePath("car/abc123/status.json") }.isSuccess)
        listOf("car", "car/../x", "data/x", "car//x").forEach { assertTrue(it, runCatching { CarLinkPaths.requireSafePath(it) }.isFailure) }
    }
}
