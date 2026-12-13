package com.bivaydi.premium.feature.launcher.studio

/**
 * "Yapay zekâya tarif et" istem kiti ve "yapay zekâya gönder" düzeltme metni (saf; birim testli).
 * Şema belgesi doğrudan doğrulayıcının tablolarından üretilir: belge ile doğrulayıcı hiçbir zaman ayrışmaz.
 */
object KadranPrompts {

    /** Tüm şemanın kısa başvuru metni. [only] verilirse yalnız o öğe türleri (düzeltme metninde). */
    fun schemaDoc(only: Set<KType>? = null): String = buildString {
        if (only == null) {
            appendLine("ŞEMA: $KADRAN_FORMAT, sürüm $KADRAN_VERSION")
            appendLine("Kök nesne:")
            appendLine("- \"format\": \"$KADRAN_FORMAT\" (zorunlu)")
            appendLine("- \"version\": $KADRAN_VERSION (zorunlu)")
            appendLine("- \"name\": 1-40 karakter ad (zorunlu)")
            appendLine("- \"description\", \"author\": isteğe bağlı metin")
            appendLine("- \"colors\": {\"ad\": renk} adlı renkler; öğelerde \"@ad\" diye kullanılır (en çok ${KadranValidator.MAX_COLORS})")
            appendLine("- \"background\": renk ya da {\"gradient\": [renk, renk], \"direction\": \"vertical|horizontal|radial\"}")
            appendLine("- \"elements\": öğe dizisi (1-${KadranValidator.MAX_ELEMENTS}); dizideki sırayla çizilir, sonraki üstte")
            appendLine()
            appendLine("TUVAL: 1920 × 720 birim (sol üst 0,0). Göstergeye orantılı ölçeklenir.")
            appendLine("RENK: \"#RRGGBB\", \"#AARRGGBB\", \"@ad\" ya da gece/gündüz çifti {\"day\": renk, \"night\": renk}.")
            appendLine("Yerleşik adlar (uygulamanın gece/gündüz paletini izler): ${KColors.BUILTIN.joinToString { "@$it" }}")
            appendLine()
            appendLine("ORTAK ÖĞE ALANLARI:")
            KType.COMMON.forEach { appendLine("- \"${it.key}\"${if (it.required) " (zorunlu)" else ""}: ${it.doc}") }
            appendLine("Koşullar (when): ${KWhen.entries.joinToString { "${it.key} = ${it.doc}" }}")
            appendLine()
        }
        appendLine("ÖĞE TÜRLERİ:")
        KType.entries.filter { only == null || it in only }.forEach { t ->
            appendLine("• \"${t.key}\": ${t.doc}")
            t.props.forEach { p ->
                val vals = if (p.values.isNotEmpty()) " [${p.values.joinToString("|")}]" else ""
                appendLine("    - \"${p.key}\"${if (p.required) " (zorunlu)" else ""}: ${p.doc}$vals")
            }
        }
        if (only == null || only.any { it == KType.ARC || it == KType.BAR || it == KType.TEXT }) {
            appendLine()
            appendLine("VERİ BAĞLAMA (arc/bar \"bind\" yalnız sayısal; text içinde {anahtar}):")
            KBind.entries.forEach { appendLine("- ${it.key}${if (it.kind == BindKind.NUMBER) " (sayı)" else " (metin)"}: ${it.doc}") }
        }
    }

    val RULES: List<String> = listOf(
        "Yalnız geçerli JSON döndür; açıklama, yorum ya da ``` çiti ekleme.",
        "Her tasarımda koşulsuz (when yok) ve opacity ≥ 0.6 bir \"speed\" öğesi olmalı: hız her zaman görünür.",
        "Haritayı tuvalin yarısına yakın ya da daha büyük kullanırsan koşulsuz bir \"range\" öğesi de ekle: menzil her zaman görünür.",
        "Hız ve menzil öğelerini dizide haritadan/panellerden SONRA yaz (üstte kalsınlar).",
        "Her öğe tuvalin içinde kalmalı: x + w ≤ 1920, y + h ≤ 720.",
        "Batarya, menzil, güç ve vites araçtan doğrulanmamışsa uygulama \"—\" gösterir; uydurma sabit sayı yazma, veriyi bind/{anahtar} ile bağla.",
        "Yazılar en az 18 birim olsun (göstergede okunurluk); ana bilgiler 28+.",
        "Gece ve gündüz için okunur renk seç: ya yerleşik @label/@secondary kullan ya da {\"day\":…, \"night\":…} ver.",
        "Başka marka/uygulama adı, logosu ya da yazısı kullanma; özgün bir ad ver.",
    )

    val EXAMPLE_MINIMAL = """
{
  "format": "$KADRAN_FORMAT",
  "version": $KADRAN_VERSION,
  "name": "Sade Çizgi",
  "background": { "day": "#F4F5F7", "night": "#000000" },
  "elements": [
    { "type": "arc", "x": 660, "y": 60, "w": 600, "h": 600, "bind": "speed", "max": 180, "thickness": 14, "color": "@accent", "ticks": 18 },
    { "type": "speed", "x": 660, "y": 220, "w": 600, "h": 260, "size": 180, "weight": "light" },
    { "type": "battery", "x": 1380, "y": 260, "w": 200, "h": 200, "style": "ring" },
    { "type": "range", "x": 1300, "y": 480, "w": 360, "h": 80, "size": 40 },
    { "type": "nav", "x": 80, "y": 220, "w": 520, "h": 280, "style": "card", "when": "nav" },
    { "type": "clock", "x": 80, "y": 620, "w": 200, "h": 60, "size": 30, "color": "@secondary" },
    { "type": "gear", "x": 760, "y": 630, "w": 400, "h": 60, "size": 34 }
  ]
}""".trimIndent()

    val EXAMPLE_MAP = """
{
  "format": "$KADRAN_FORMAT",
  "version": $KADRAN_VERSION,
  "name": "Geniş Rota",
  "colors": { "card": { "day": "#E6FFFFFF", "night": "#D9101318" } },
  "background": "#000000",
  "elements": [
    { "type": "map", "x": 0, "y": 0, "w": 1920, "h": 720 },
    { "type": "panel", "x": 40, "y": 40, "w": 300, "h": 200, "color": "@card", "corner": 40 },
    { "type": "speed", "x": 40, "y": 50, "w": 300, "h": 180, "size": 120 },
    { "type": "panel", "x": 1580, "y": 40, "w": 300, "h": 140, "color": "@card", "corner": 40 },
    { "type": "range", "x": 1580, "y": 60, "w": 300, "h": 100, "size": 52, "label": true },
    { "type": "limit", "x": 360, "y": 60, "w": 96, "h": 96 },
    { "type": "nav", "x": 610, "y": 520, "w": 700, "h": 170, "style": "pill", "showEta": true, "when": "nav" },
    { "type": "alerts", "x": 610, "y": 40, "w": 700, "h": 60 }
  ]
}""".trimIndent()

    /** Sahibin tarifiyle birlikte kopyalanacak tam istem kiti. */
    fun kit(tarif: String): String = buildString {
        appendLine("Sen bir araç göstergesi tasarımcısısın. BYD Seal U EV'nin 1920×720 dijital göstergesi için")
        appendLine("\"bivaydi premium\" uygulamasının bildirimsel kadran dilinde ($KADRAN_FORMAT sürüm $KADRAN_VERSION) bir tasarım yaz.")
        appendLine()
        appendLine("TARİF:")
        appendLine(tarif.trim().ifEmpty { "(buraya istediğin tasarımı anlat: renkler, nerede ne olsun, gece/gündüz, harita var mı)" })
        appendLine()
        appendLine("KURALLAR:")
        RULES.forEachIndexed { i, r -> appendLine("${i + 1}. $r") }
        appendLine()
        append(schemaDoc())
        appendLine()
        appendLine("ÖRNEK 1 (harita yok):")
        appendLine(EXAMPLE_MINIMAL)
        appendLine()
        appendLine("ÖRNEK 2 (tam ekran harita):")
        appendLine(EXAMPLE_MAP)
        appendLine()
        appendLine("Şimdi tarife uygun, örneklerden farklı, özgün bir tasarımın yalnız JSON'unu yaz.")
    }

    /** Doğrulama hatalarıyla yapay zekâya geri gönderilecek düzeltme metni (hata + ilgili şema parçası + JSON). */
    fun fix(json: String, result: KadranResult): String = buildString {
        appendLine("Aşağıdaki \"bivaydi premium\" kadran JSON'u ($KADRAN_FORMAT sürüm $KADRAN_VERSION) doğrulamadan geçmedi.")
        appendLine("Hataları düzelt, tasarımın geri kalanını olduğu gibi koru ve yalnız düzeltilmiş JSON'u döndür (açıklama ve ``` çiti yok).")
        appendLine()
        appendLine("HATALAR:")
        result.issues.forEach { appendLine("- ${it.text()}") }
        appendLine()
        appendLine("KURALLAR:")
        RULES.forEachIndexed { i, r -> appendLine("${i + 1}. $r") }
        appendLine()
        val types = relevantTypes(json, result)
        appendLine("İLGİLİ ŞEMA:")
        append(schemaDoc(types))
        if (result.issues.any { it.path.isEmpty() || it.path in setOf("format", "version", "name", "elements", "colors", "background") }) {
            appendLine("Kök alanlar: \"format\": \"$KADRAN_FORMAT\", \"version\": $KADRAN_VERSION, \"name\", \"elements\" zorunlu; \"colors\", \"background\" isteğe bağlı.")
            appendLine("Tuval 1920×720; renk \"#RRGGBB\" | \"@ad\" | {\"day\",\"night\"}; yerleşik renkler: ${KColors.BUILTIN.joinToString { "@$it" }}")
        }
        appendLine()
        appendLine("JSON:")
        appendLine(json.trim())
    }

    /** Hata yollarındaki öğelerin türleri; çıkarılamazsa JSON'da geçen türler. */
    private fun relevantTypes(json: String, result: KadranResult): Set<KType> {
        val fromText = KType.entries.filter { json.contains("\"${it.key}\"") }.toSet()
        val mentioned = result.issues.flatMap { i -> KType.entries.filter { i.message.contains("\"${it.key}\"") } }.toSet()
        return (mentioned + fromText).ifEmpty { setOf(KType.SPEED) }
    }
}
