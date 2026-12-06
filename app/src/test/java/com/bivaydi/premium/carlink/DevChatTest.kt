package com.bivaydi.premium.carlink

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class DevChatTest {

    private val now = 1796566953123L // 2026-12-06T14:22:33.123Z

    private fun owner(i: Int, ts: Long = now + i, q: Boolean = true) =
        ChatMessage(id = "o-$i", ts = ts, text = "mesaj $i", fromOwner = true,
            delivery = if (q) ChatDelivery.QUEUED else ChatDelivery.SENT)

    private fun dev(id: String, ts: Long, read: Boolean = false) =
        ChatMessage(id = id, ts = ts, text = "yanıt $id", fromOwner = false, read = read)

    // ---------------------------------------------------------------- yollar

    @Test
    fun chatPaths() {
        assertEquals("car/abc123xyz0/chat/outbox.json", CarLinkPaths.chatOutbox("abc123xyz0"))
        assertEquals("car/abc123xyz0/chat/replies.json", CarLinkPaths.chatReplies("abc123xyz0"))
    }

    @Test
    fun ownerIdIsSafeAndSortable() {
        val id = DevChat.newOwnerId(now, "X7k2!")
        assertTrue(DevChat.isValidId(id))
        assertTrue(id.startsWith("o-20261206-142233-123-"))
        assertTrue(id.endsWith("x7k2"))
    }

    // ---------------------------------------------------------------- yanıt çözümleme

    @Test
    fun parseRepliesAcceptsArrayAndObjectRoot() {
        val arr = """[{"id":"r1","ts":$now,"text":"Merhaba","inReplyTo":"o-1"}]"""
        val obj = """{"replies":[{"id":"r1","ts":"2026-12-06T14:22:33Z","text":"Merhaba"}]}"""
        val a = DevChat.parseReplies(arr, 0L)
        val b = DevChat.parseReplies(obj, 0L)
        assertEquals(1, a.size); assertEquals(1, b.size)
        assertEquals("o-1", a[0].inReplyTo)
        assertFalse(a[0].fromOwner); assertFalse(a[0].read)
        assertEquals(1796566953000L, b[0].ts)
    }

    @Test
    fun parseRepliesSkipsInvalidAndDuplicateItems() {
        val json = """[
            {"id":"r1","text":"ilk"},
            {"id":"r1","text":"yinelenen"},
            {"id":"../x","text":"kötü kimlik"},
            {"id":"r2","text":"   "},
            {"id":"r3"},
            {"id":"r4","text":"tamam","inReplyTo":"bad id!"},
            "nesne değil",
            {"id":5,"text":"sayı kimlik"}
        ]"""
        val r = DevChat.parseReplies(json, now)
        assertEquals(listOf("r1", "r4"), r.map { it.id })
        assertEquals("ilk", r[0].text)
        assertEquals(now, r[0].ts) // ts yok → şimdi
        assertNull(r[1].inReplyTo)
    }

    @Test
    fun parseRepliesHandlesGarbageAndLimits() {
        assertTrue(DevChat.parseReplies("", now).isEmpty())
        assertTrue(DevChat.parseReplies("<html>", now).isEmpty())
        assertTrue(DevChat.parseReplies("x".repeat(DevChat.MAX_REPLIES_JSON_CHARS + 1), now).isEmpty())
        val long = """[{"id":"r1","text":"${"a".repeat(5000)}"}]"""
        assertEquals(DevChat.MAX_REPLY_TEXT, DevChat.parseReplies(long, now)[0].text.length)
    }

    @Test
    fun timestampFormats() {
        assertEquals(1796566953000L, DevChat.parseTs(1796566953, now))      // saniye
        assertEquals(1796566953123L, DevChat.parseTs(1796566953123L, now))  // ms
        assertEquals(now, DevChat.parseTs("dün", now))
        assertEquals(now, DevChat.parseTs(null, now))
        assertEquals(now, DevChat.parseTs(-5, now))
    }

    @Test
    fun cleanTextStripsControlCharsAndTrims() {
        assertEquals("a\nb", DevChat.cleanText("  a\r\nb\u0007  "))
        assertEquals("", DevChat.cleanText(" \n\t "))
        assertEquals(DevChat.MAX_TEXT, DevChat.cleanText("x".repeat(3000)).length)
    }

    // ---------------------------------------------------------------- birleştirme / okunmamış

    @Test
    fun mergeDedupesAndKeepsReadState() {
        val local = listOf(owner(1, now), dev("r1", now + 10, read = true))
        val incoming = listOf(dev("r1", now + 10), dev("r2", now + 20))
        val m = DevChat.merge(local, incoming)
        assertEquals(listOf("r2"), m.added.map { it.id })
        assertEquals(listOf("o-1", "r1", "r2"), m.messages.map { it.id })
        assertTrue(m.messages.first { it.id == "r1" }.read) // okundu durumu korunur
        assertEquals(1, DevChat.unreadCount(m.messages))
        // Aynı dosya yeniden gelince hiçbir şey eklenmez.
        val again = DevChat.merge(m.messages, incoming)
        assertTrue(again.added.isEmpty())
        assertEquals(m.messages, again.messages)
    }

    @Test
    fun mergeAllowsSameIdAcrossSenders() {
        val local = listOf(owner(1).copy(id = "x1"))
        val m = DevChat.merge(local, listOf(dev("x1", now + 5)))
        assertEquals(2, m.messages.size)
        assertEquals(1, m.added.size)
    }

    @Test
    fun mergeSortsByTimeAndTrimsOldest() {
        val local = (0 until 199).map { owner(it, now + it * 1000L) }
        val incoming = listOf(dev("old", now - 1), dev("new", now + 999_999))
        val m = DevChat.merge(local, incoming)
        assertEquals(DevChat.MAX_LOCAL, m.messages.size)
        assertEquals("o-0", m.messages.first().id)  // en eski ("old") atıldı
        assertEquals("new", m.messages.last().id)
        assertEquals(listOf("new"), m.added.map { it.id }) // atılan, "eklenen" sayılmaz
    }

    @Test
    fun unreadCountingAndMarkAllRead() {
        val list = listOf(owner(1), dev("r1", now), dev("r2", now, read = true), dev("r3", now))
        assertEquals(2, DevChat.unreadCount(list))
        val read = DevChat.markAllRead(list)
        assertEquals(0, DevChat.unreadCount(read))
        assertTrue(read.first { it.id == "o-1" }.fromOwner)
        assertTrue(DevChat.markAllRead(read) === read) // değişiklik yoksa aynı liste
    }

    // ---------------------------------------------------------------- outbox

    @Test
    fun outboxHasOnlyLast100OwnerMessagesOldestFirst() {
        val all = (0 until 130).map { owner(it, now + it) } + dev("r1", now + 50)
        val arr = JSONArray(DevChat.outboxJson(all))
        assertEquals(DevChat.MAX_OUTBOX, arr.length())
        assertEquals("o-30", arr.getJSONObject(0).getString("id"))
        assertEquals("o-129", arr.getJSONObject(99).getString("id"))
        val o = arr.getJSONObject(0)
        assertTrue(o.getBoolean("attachStatus"))
        assertFalse(o.getBoolean("attachScreenshot"))
        assertEquals("mesaj 30", o.getString("text"))
        assertEquals(now + 30, o.getLong("ts"))
        assertTrue(o.has("screenName"))
    }

    @Test
    fun uploadedOutboxMarksContainedMessagesSent() {
        val all = listOf(owner(1), owner(2))
        val uploaded = DevChat.outboxJson(listOf(owner(1)))
        val ids = DevChat.idsInOutbox(uploaded)
        assertEquals(setOf("o-1"), ids)
        val after = DevChat.markSent(all, ids)
        assertEquals(ChatDelivery.SENT, after[0].delivery)
        assertEquals(ChatDelivery.QUEUED, after[1].delivery)
        assertTrue(DevChat.idsInOutbox("bozuk").isEmpty())
    }

    @Test
    fun localPersistenceRoundTrip() {
        val list = listOf(
            owner(1).copy(attachScreenshot = true, screenshotPath = "car/abc123xyz0/screens/x.webp", screenName = "vehicle"),
            dev("r1", now + 1).copy(inReplyTo = "o-1"),
        )
        assertEquals(list, DevChat.fromLocalJson(DevChat.toLocalJson(list)))
        assertTrue(DevChat.fromLocalJson("bozuk").isEmpty())
        assertTrue(DevChat.fromLocalJson(null).isEmpty())
    }

    @Test
    fun screenNameSanitized() {
        assertEquals("vehicle", DevChat.sanitizeScreen("vehicle"))
        assertNull(DevChat.sanitizeScreen("../x"))
        assertNull(DevChat.sanitizeScreen(null))
    }

    // ---------------------------------------------------------------- bağlantı kodu

    @Test
    fun linkCodeParsing() {
        val url = "https://script.google.com/macros/s/AKfycbx_abcDEF123-xyz/exec"
        val key = "k".repeat(24)
        val ok = CarLinkCode.parse("  $url|$key \n") as CarLinkCode.Result.Ok
        assertEquals(url, ok.url); assertEquals(key, ok.key)
        assertTrue(CarLinkCode.parse("$url|${"k".repeat(23)}") is CarLinkCode.Result.Invalid)
        assertTrue(CarLinkCode.parse("http://script.google.com/macros/s/AKfycbx_abc/exec|$key") is CarLinkCode.Result.Invalid)
        assertTrue(CarLinkCode.parse("https://evil.example/macros/s/AKfycbx_abcdef/exec|$key") is CarLinkCode.Result.Invalid)
        assertTrue(CarLinkCode.parse("$url|$key|x") is CarLinkCode.Result.Invalid)
        assertTrue(CarLinkCode.parse("$url $key") is CarLinkCode.Result.Invalid)
        assertTrue(CarLinkCode.parse("$url|${"k".repeat(20)} abcd") is CarLinkCode.Result.Invalid)
        assertTrue(CarLinkCode.parse("") is CarLinkCode.Result.Invalid)
        assertEquals("…wxyz", CarLinkCode.maskedKey("abcdefghijklmnopqrstuvwxyz"))
    }

    // ---------------------------------------------------------------- Code.gs yol kuralları

    /** tools/carlink/Code.gs içindeki JS düzenli ifadeleri (Java ile uyumlu sözdizimi) okunup sınanır. */
    @Test
    fun appsScriptPathRegexes() {
        val f = listOf(File("../tools/carlink/Code.gs"), File("tools/carlink/Code.gs")).firstOrNull { it.isFile }
        assumeTrue("Code.gs bulunamadı", f != null)
        val src = f!!.readText()
        fun re(name: String): Regex {
            val m = Regex("var $name = /(.*)/;").find(src) ?: error("$name yok")
            return Regex(m.groupValues[1])
        }
        val devicePut = re("DEVICE_PUT"); val deviceGet = re("DEVICE_GET")
        val adminPut = re("ADMIN_PUT"); val adminPath = re("ADMIN_PATH")
        val id = "car/abc123xyz0"
        assertTrue(devicePut.matches("$id/chat/outbox.json"))
        assertTrue(devicePut.matches("$id/status.json"))
        assertFalse(devicePut.matches("$id/chat/replies.json"))
        assertFalse(devicePut.matches("$id/commands.json"))
        assertTrue(deviceGet.matches("$id/chat/replies.json"))
        assertTrue(deviceGet.matches("$id/commands.json"))
        assertFalse(deviceGet.matches("$id/chat/outbox.json"))
        assertFalse(deviceGet.matches("$id/status.json"))
        assertTrue(adminPut.matches("$id/chat/replies.json"))
        assertTrue(adminPut.matches("$id/commands.json"))
        assertFalse(adminPut.matches("$id/chat/outbox.json"))
        assertTrue(adminPath.matches("$id/chat"))
        assertTrue(adminPath.matches("$id/chat/outbox.json"))
        assertTrue(adminPath.matches("$id/screens/a_b.webp"))
        assertFalse(adminPath.matches("$id/chat/a/b.json"))
        assertFalse(adminPath.matches("$id/other/x.json"))
    }
}
