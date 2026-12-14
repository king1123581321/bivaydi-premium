package com.bivaydi.premium.feature.launcher.studio

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.BatteryFull
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Eco
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Place
import androidx.compose.material.icons.rounded.Power
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Terrain
import androidx.compose.material.icons.rounded.Thermostat
import androidx.compose.material.icons.rounded.Timeline
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.bivaydi.premium.core.ui.ApplePalette
import com.bivaydi.premium.core.ui.appleMaterial
import com.bivaydi.premium.core.ui.displayNumber
import com.bivaydi.premium.core.ui.eyebrow
import com.bivaydi.premium.core.ui.textStyle
import com.bivaydi.premium.core.vehicle.model.Gear
import com.bivaydi.premium.core.vehicle.model.VehicleState
import com.bivaydi.premium.feature.launcher.DesignCanvas
import com.bivaydi.premium.feature.launcher.DesignScope
import com.bivaydi.premium.feature.launcher.LocalClusterLayers
import com.bivaydi.premium.feature.launcher.MapSlot
import com.bivaydi.premium.feature.launcher.NavSummary
import com.bivaydi.premium.feature.launcher.TurnGlyph
import com.bivaydi.premium.feature.launcher.distanceText
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** Gerçek araç + rota özetinden kadran verisi (DEMO iken doğrulanmamış alanlar boş). */
fun kadranDataFrom(state: VehicleState, nav: NavSummary, clock: String, date: String): KadranData =
    KadranData.fromVehicle(
        state, nav.instruction, nav.then, nav.eta, nav.remainingKm, nav.remainingMin, nav.speedLimit, nav.cameraAheadM, clock, date,
    )

/** `@glow`: tema vurgusunun parıltı saydamlığı (HMI Kit `--glow-tint` ≈ 0.28). */
private const val KADRAN_GLOW_ALPHA = 0.28f

/** Bağımsız 1920×720 tuval (Atölye önizlemesi ve galeri kartları). */
@Composable
fun KadranView(
    spec: KadranSpec,
    data: KadranData,
    palette: ApplePalette,
    mapSlot: MapSlot,
    modifier: Modifier = Modifier,
    preview: Boolean = false,
) {
    Box(modifier.background(if (palette.dark) Color.Black else Color(0xFFF2F2F7))) {
        DesignCanvas(KADRAN_W, KADRAN_H, Modifier.fillMaxSize()) {
            KadranContent(spec, data, palette, mapSlot, preview)
        }
    }
}

private class Ctx(val spec: KadranSpec, val p: ApplePalette, val data: KadranData) {
    val dark = p.dark
    fun argb(c: KColor?): Color? = KColors.resolve(c, dark, spec.colors, ::builtin)?.let { Color(it.toInt()) }
    fun color(c: KColor?, fallback: Color): Color = argb(c) ?: fallback

    fun builtin(name: String): Long? = when (name) {
        "accent", "blue" -> p.blue
        "accent2" -> p.indigo
        "glow" -> p.blue.copy(alpha = KADRAN_GLOW_ALPHA)
        "canvas" -> p.background
        "material" -> p.material
        "label" -> p.label
        "secondary" -> p.secondaryLabel
        "tertiary" -> p.tertiaryLabel
        "fill" -> p.fill
        "surface" -> p.surface
        "separator" -> p.separator
        "green" -> p.green
        "orange" -> p.orange
        "red" -> p.red
        "indigo" -> p.indigo
        "purple" -> p.purple
        "teal" -> p.teal
        "pink" -> p.pink
        "gray" -> p.gray
        "white" -> Color.White
        "black" -> Color.Black
        "transparent" -> Color.Transparent
        else -> null
    }?.let { c -> c.toArgb().toLong() and 0xFFFFFFFFL }

    fun brush(list: List<KColor>, single: KColor?, fallback: Color, vertical: Boolean = false): Brush {
        val cols = list.mapNotNull { argb(it) }
        return when {
            cols.size >= 2 -> if (vertical) Brush.verticalGradient(cols.reversed()) else Brush.horizontalGradient(cols)
            else -> Brush.linearGradient(listOf(color(single, fallback), color(single, fallback)))
        }
    }
}

private fun weightOf(s: String, d: FontWeight): FontWeight = when (s) {
    "thin" -> FontWeight.Thin; "light" -> FontWeight.Light; "regular" -> FontWeight.Normal; "medium" -> FontWeight.Medium
    "semibold" -> FontWeight.SemiBold; "bold" -> FontWeight.Bold; "heavy" -> FontWeight.ExtraBold
    else -> d
}

private fun alignOf(s: String) = when (s) { "left" -> Alignment.CenterStart; "right" -> Alignment.CenterEnd; else -> Alignment.Center }
private fun textAlignOf(s: String) = when (s) { "left" -> TextAlign.Start; "right" -> TextAlign.End; else -> TextAlign.Center }
private fun hAlignOf(s: String) = when (s) { "left" -> Alignment.Start; "right" -> Alignment.End; else -> Alignment.CenterHorizontally }

/** Tasarımı mevcut [DesignScope] içine çizer (ClusterDesignView'in Atölye dalı da bunu kullanır). */
@Composable
fun DesignScope.KadranContent(spec: KadranSpec, data: KadranData, palette: ApplePalette, mapSlot: MapSlot, preview: Boolean = false) {
    val c = Ctx(spec, palette, data)
    // Zemin
    val bg = spec.background
    val bgBrush: Brush = if (bg == null) Brush.linearGradient(listOf(if (c.dark) Color.Black else Color(0xFFF5F6F8), if (c.dark) Color.Black else Color(0xFFE4E7EC)))
    else {
        val cols = bg.colors.mapNotNull { c.argb(it) }.ifEmpty { listOf(Color.Black) }
        if (cols.size == 1) Brush.linearGradient(listOf(cols[0], cols[0])) else when (bg.direction) {
            "horizontal" -> Brush.horizontalGradient(cols)
            "radial" -> Brush.radialGradient(cols)
            else -> Brush.verticalGradient(cols)
        }
    }
    Box(Modifier.at(0, 0, 1920, 720).background(bgBrush))
    val speedAnim by animateFloatAsState(data.speedKmh.coerceIn(0f, 400f), spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessLow), label = "kspd")
    spec.elements.forEachIndexed { i, e ->
        if (!data.visible(e.show, c.dark)) return@forEachIndexed
        key(i) {
            val m = Modifier.at(e.x, e.y, e.w, e.h).alpha(e.opacity)
            when (e.type) {
                KType.SPEED -> SpeedEl(c, e, speedAnim, m)
                KType.ARC -> ArcEl(c, e, m)
                KType.BAR -> BarEl(c, e, m)
                KType.TEXT -> TextEl(c, e, m)
                KType.ICON -> IconEl(c, e, m)
                KType.MAP -> Box(
                    m.clip(RoundedCornerShape(e.num("corner", 0f).u))
                        .let { mm -> c.argb(e.color("border"))?.let { mm.border(2.u, it, RoundedCornerShape(e.num("corner", 0f).u)) } ?: mm },
                ) { mapSlot(Modifier.fillMaxSize(), !c.dark) }
                KType.GEAR -> GearEl(c, e, m)
                KType.BATTERY -> BatteryEl(c, e, m)
                KType.RANGE -> RangeEl(c, e, m)
                KType.CLOCK -> Box(m, contentAlignment = alignOf(e.str("align", "center"))) {
                    Text(data.clock.ifEmpty { "—" }, style = displayNumber(e.num("size", e.h * 0.7f).su, weightOf(e.str("weight", ""), FontWeight.Medium), c.color(e.color("color"), palette.label)), maxLines = 1)
                }
                KType.NAV -> NavEl(c, e, m)
                KType.ALERTS -> AlertsEl(c, e, m)
                KType.LIMIT -> LimitEl(c, e, m)
                KType.PANEL -> PanelEl(c, e, m)
                KType.LAYER -> LayerEl(c, e, m, preview)
            }
        }
    }
}

@Composable
private fun DesignScope.SpeedEl(c: Ctx, e: KElement, speed: Float, m: Modifier) {
    val unit = e.bool("unit", true)
    val size = e.num("size", e.h * if (unit) 0.62f else 0.78f)
    val col = if (c.data.overLimit) c.color(e.color("limitColor"), c.p.red) else c.color(e.color("color"), c.p.label)
    val align = e.str("align", "center")
    Box(m, contentAlignment = alignOf(align)) {
        Column(horizontalAlignment = hAlignOf(align)) {
            Text("${speed.toInt()}", style = displayNumber(size.su, weightOf(e.str("weight", ""), FontWeight.Light), col), maxLines = 1)
            if (unit) Text("KM/S", style = eyebrow((size * 0.13f).coerceAtLeast(18f).su, c.p.secondaryLabel), maxLines = 1)
        }
    }
}

@Composable
private fun DesignScope.ArcEl(c: Ctx, e: KElement, m: Modifier) {
    val b = e.bind
    val lo = e.num("min", KadranValidator.defaultMin(b).toFloat())
    val hi = e.num("max", KadranValidator.defaultMax(b).toFloat())
    val raw = b?.let { c.data.number(it) }
    val v by animateFloatAsState(raw ?: lo, spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessLow), label = "karc")
    val fill = if (raw == null) null else KadranGeometry.fill(v, lo, hi, e.props["zero"]?.let { e.num("zero", lo) })
    val start = e.num("start", 135f)
    val sweep = e.num("sweep", 270f)
    val thU = e.num("thickness", 20f)
    val track = c.color(e.color("track"), c.p.fill)
    val gradient = e.colors("gradient").mapNotNull { c.argb(it) }
    val main = c.color(e.color("color"), c.p.blue)
    val neg = c.color(e.color("negativeColor"), c.p.green)
    val ticks = e.int("ticks", 0)
    val glow = e.bool("glow", false) && c.dark
    val tickCol = c.p.secondaryLabel
    Canvas(m) {
        val th = thU.u.toPx()
        val unit = 1.u.toPx()
        val r = min(size.width, size.height) / 2f - th / 2f - (if (glow) th * 0.6f else 0f)
        if (r <= 0f) return@Canvas
        val tl = Offset(center.x - r, center.y - r)
        val sz = Size(r * 2, r * 2)
        drawArc(track, start, sweep, false, tl, sz, style = Stroke(th, cap = StrokeCap.Round))
        if (fill != null) {
            val a0 = start + sweep * fill.from
            val sw = sweep * (fill.to - fill.from)
            val brush = when {
                fill.negative -> Brush.linearGradient(listOf(neg, neg))
                gradient.size >= 2 -> Brush.linearGradient(gradient, Offset(0f, size.height), Offset(size.width, 0f))
                else -> Brush.linearGradient(listOf(main, main))
            }
            if (sw > 0.3f) {
                if (glow) drawArc(brush, a0, sw, false, tl, sz, alpha = 0.28f, style = Stroke(th * 2.2f, cap = StrokeCap.Round))
                drawArc(brush, a0, sw, false, tl, sz, style = Stroke(th, cap = StrokeCap.Round))
            }
        }
        if (ticks > 0) for (i in 0..ticks) {
            if (sweep >= 360f && i == ticks) break
            val a = Math.toRadians((start + sweep * i / ticks).toDouble())
            val major = ticks <= 12 || i % 2 == 0
            val r1 = r - th * 0.9f
            val r2 = r1 - th * (if (major) 1.0f else 0.6f)
            drawLine(
                if (major) tickCol else tickCol.copy(alpha = tickCol.alpha * 0.5f),
                Offset(center.x + (cos(a) * r1).toFloat(), center.y + (sin(a) * r1).toFloat()),
                Offset(center.x + (cos(a) * r2).toFloat(), center.y + (sin(a) * r2).toFloat()),
                (if (major) 3f else 2f) * unit, StrokeCap.Round,
            )
        }
    }
}

@Composable
private fun DesignScope.BarEl(c: Ctx, e: KElement, m: Modifier) {
    val b = e.bind
    val lo = e.num("min", KadranValidator.defaultMin(b).toFloat())
    val hi = e.num("max", KadranValidator.defaultMax(b).toFloat())
    val raw = b?.let { c.data.number(it) }
    val v by animateFloatAsState(raw ?: lo, spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessLow), label = "kbar")
    val fill = if (raw == null) null else KadranGeometry.fill(v, lo, hi, e.props["zero"]?.let { e.num("zero", lo) })
    val vertical = e.str("direction", "horizontal") == "vertical"
    val track = c.color(e.color("track"), c.p.fill)
    val gradient = e.colors("gradient").mapNotNull { c.argb(it) }
    val main = c.color(e.color("color"), c.p.blue)
    val neg = c.color(e.color("negativeColor"), c.p.green)
    val segs = e.int("segments", 0)
    val cornerU = e.num("corner", 0f)
    fun colorAt(f: Float): Color = when {
        gradient.size >= 2 -> {
            val pos = f.coerceIn(0f, 1f) * (gradient.size - 1)
            val i = pos.toInt().coerceAtMost(gradient.size - 2)
            lerp(gradient[i], gradient[i + 1], pos - i)
        }
        else -> main
    }
    Canvas(m) {
        val corner = cornerU.u.toPx()
        val len = if (vertical) size.height else size.width
        val thick = if (vertical) size.width else size.height
        fun rect(f0: Float, f1: Float, col: Color) {
            val a = len * f0
            val bb = len * f1
            if (vertical) drawRoundRect(col, Offset(0f, size.height - bb), Size(thick, bb - a), CornerRadius(corner))
            else drawRoundRect(col, Offset(a, 0f), Size(bb - a, thick), CornerRadius(corner))
        }
        if (segs > 0) {
            val gap = len * 0.18f / segs
            val seg = (len - gap * (segs - 1)) / segs
            for (i in 0 until segs) {
                val f0 = (i * (seg + gap)) / len
                val f1 = (i * (seg + gap) + seg) / len
                val mid = (f0 + f1) / 2f
                val lit = fill != null && mid >= fill.from && mid <= fill.to
                rect(f0, f1, if (!lit) track else if (fill!!.negative) neg else colorAt(mid))
            }
        } else {
            rect(0f, 1f, track)
            if (fill != null) {
                if (fill.negative || gradient.size < 2) rect(fill.from, fill.to, if (fill.negative) neg else main)
                else {
                    val br = if (vertical) Brush.verticalGradient(gradient.reversed()) else Brush.horizontalGradient(gradient)
                    val a = len * fill.from
                    val bb = len * fill.to
                    if (vertical) drawRoundRect(br, Offset(0f, size.height - bb), Size(thick, bb - a), CornerRadius(corner))
                    else drawRoundRect(br, Offset(a, 0f), Size(bb - a, thick), CornerRadius(corner))
                }
            }
        }
    }
}

@Composable
private fun DesignScope.TextEl(c: Ctx, e: KElement, m: Modifier) {
    val lines = e.int("maxLines", 1)
    val size = e.num("size", e.h * 0.6f / lines)
    val col = c.color(e.color("color"), c.p.label)
    val w = weightOf(e.str("weight", ""), FontWeight.Medium)
    val raw = KadranTemplate.fill(e.str("text", "")) { c.data.text(it) }
    val font = e.str("font", "text")
    val style = when (font) {
        "display" -> displayNumber(size.su, w, col)
        "caps" -> eyebrow(size.su, col)
        else -> textStyle(size.su, w, col)
    }
    val align = e.str("align", "center")
    Box(m, contentAlignment = alignOf(align)) {
        Text(
            if (font == "caps") raw.uppercase(java.util.Locale("tr")) else raw, style = style, maxLines = lines,
            overflow = TextOverflow.Ellipsis, textAlign = textAlignOf(align), modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun DesignScope.IconEl(c: Ctx, e: KElement, m: Modifier) {
    val v = when (e.str("icon", "")) {
        "bolt" -> Icons.Rounded.Bolt; "battery" -> Icons.Rounded.BatteryFull; "leaf" -> Icons.Rounded.Eco
        "clock" -> Icons.Rounded.Schedule; "pin" -> Icons.Rounded.Place; "flag" -> Icons.Rounded.Flag
        "camera" -> Icons.Rounded.PhotoCamera; "warning" -> Icons.Rounded.Warning; "compass" -> Icons.Rounded.Explore
        "mountain" -> Icons.Rounded.Terrain; "road" -> Icons.Rounded.Timeline
        "signal-left" -> Icons.AutoMirrored.Rounded.ArrowBack; "signal-right" -> Icons.AutoMirrored.Rounded.ArrowForward
        "plug" -> Icons.Rounded.Power; "thermometer" -> Icons.Rounded.Thermostat
        "moon" -> Icons.Rounded.DarkMode; "sun" -> Icons.Rounded.LightMode
        else -> return
    }
    Box(m, contentAlignment = Alignment.Center) {
        Icon(v, contentDescription = null, tint = c.color(e.color("color"), c.p.label), modifier = Modifier.fillMaxSize())
    }
}

@Composable
private fun DesignScope.GearEl(c: Ctx, e: KElement, m: Modifier) {
    val gear = c.data.gear
    val size = e.num("size", e.h * 0.7f)
    val on = c.color(e.color("color"), c.p.label)
    val dim = c.color(e.color("dimColor"), c.p.tertiaryLabel)
    if (e.str("style", "row") == "single") {
        Box(m, contentAlignment = Alignment.Center) {
            Text(gear?.name ?: "—", style = displayNumber(size.su, FontWeight.SemiBold, if (gear != null) on else dim), maxLines = 1)
        }
    } else {
        Row(m, horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            listOf(Gear.P, Gear.R, Gear.N, Gear.D).forEach { g ->
                Text(g.name, style = textStyle(size.su, FontWeight.SemiBold, if (g == gear) on else dim), maxLines = 1)
            }
        }
    }
}

@Composable
private fun DesignScope.BatteryEl(c: Ctx, e: KElement, m: Modifier) {
    val soc = c.data.socPercent
    val low = c.data.lowBattery
    val col = if (low) c.p.orange else c.color(e.color("color"), c.p.green)
    val track = c.color(e.color("track"), c.p.fill)
    val thU = e.num("thickness", 16f)
    val showText = e.bool("showText", true)
    val text = soc?.let { "%${it.toInt()}" } ?: "—"
    when (e.str("style", "ring")) {
        "bar" -> Column(m, verticalArrangement = Arrangement.Center) {
            Canvas(Modifier.fillMaxWidth().height(thU.u)) {
                drawRoundRect(track, cornerRadius = CornerRadius(size.height / 2))
                if (soc != null) drawRoundRect(col, size = Size(size.width * (soc / 100f).coerceIn(0f, 1f), size.height), cornerRadius = CornerRadius(size.height / 2))
            }
            if (showText) Text(text, style = textStyle(e.num("size", 22f).su, FontWeight.SemiBold, c.p.label), maxLines = 1)
        }
        "text" -> Box(m, contentAlignment = Alignment.Center) {
            Text(text, style = displayNumber(e.num("size", e.h * 0.7f).su, FontWeight.SemiBold, if (low) c.p.orange else c.p.label), maxLines = 1)
        }
        else -> Box(m, contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val th = thU.u.toPx()
                val r = min(size.width, size.height) / 2f - th / 2f
                val tl = Offset(center.x - r, center.y - r)
                drawArc(track, 0f, 360f, false, tl, Size(r * 2, r * 2), style = Stroke(th))
                if (soc != null) drawArc(col, -90f, 360f * (soc / 100f).coerceIn(0f, 1f), false, tl, Size(r * 2, r * 2), style = Stroke(th, cap = StrokeCap.Round))
            }
            if (showText) Text(text, style = displayNumber(e.num("size", min(e.w, e.h) * 0.22f).su, FontWeight.SemiBold, c.p.label), maxLines = 1)
        }
    }
}

@Composable
private fun DesignScope.RangeEl(c: Ctx, e: KElement, m: Modifier) {
    val r = c.data.rangeKm
    val label = e.bool("label", false)
    val size = e.num("size", e.h * if (label) 0.55f else 0.7f)
    val col = if (c.data.lowBattery) c.p.orange else c.color(e.color("color"), c.p.label)
    val align = e.str("align", "center")
    Box(m, contentAlignment = alignOf(align)) {
        Column(horizontalAlignment = hAlignOf(align)) {
            Text(r?.let { "${it.toInt()} km" } ?: "— km", style = displayNumber(size.su, weightOf(e.str("weight", ""), FontWeight.SemiBold), col), maxLines = 1)
            if (label) Text("menzil", style = textStyle((size * 0.36f).coerceAtLeast(18f).su, FontWeight.Medium, c.p.secondaryLabel), maxLines = 1)
        }
    }
}

@Composable
private fun DesignScope.NavEl(c: Ctx, e: KElement, m: Modifier) {
    val ins = c.data.next ?: return
    val accent = c.color(e.color("color"), c.p.blue)
    val style = e.str("style", "card")
    val material = e.bool("material", true)
    val showThen = e.bool("showThen", true) && c.data.then != null && ins.maneuver != com.bivaydi.premium.core.vehicle.hud.Maneuver.ARRIVE
    val showEta = e.bool("showEta", false) && c.data.eta != null
    val corner = if (style == "pill") e.h / 2f else 40f
    val base = if (material && style != "minimal") m.appleMaterial(c.p, corner.coerceAtMost(60f).u) else m
    val h = e.h
    when (style) {
        "minimal" -> Row(base, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((h * 0.12f).u)) {
            TurnGlyph(ins.maneuver, accent, Modifier.size((h * 0.8f).u))
            Text(distanceText(ins.distanceMeters), style = displayNumber((h * 0.5f).su, FontWeight.SemiBold, c.p.label), maxLines = 1)
        }
        "pill" -> Row(
            base.padding(horizontal = (h * 0.18f).u), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy((h * 0.12f).u),
        ) {
            Box(Modifier.size((h * 0.62f).u).clip(RoundedCornerShape((h * 0.16f).u)).background(accent), contentAlignment = Alignment.Center) {
                TurnGlyph(ins.maneuver, Color.White, Modifier.size((h * 0.44f).u))
            }
            Column(Modifier.weight(1f)) {
                Text(distanceText(ins.distanceMeters), style = displayNumber((h * 0.28f).su, FontWeight.SemiBold, c.p.label), maxLines = 1)
                val sub = listOfNotNull(ins.street.ifBlank { null }, if (showThen) "ardından " + KadranData.summary(c.data.then!!) else null).joinToString(" · ")
                if (sub.isNotEmpty()) Text(sub, style = textStyle((h * 0.15f).coerceAtLeast(18f).su, FontWeight.Medium, c.p.secondaryLabel), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (showEta) Column(horizontalAlignment = Alignment.End) {
                Text(c.data.eta ?: "", style = textStyle((h * 0.22f).su, FontWeight.SemiBold, c.p.label), maxLines = 1)
                Text(listOfNotNull(c.data.text(KBind.NAV_REMAINING_KM)?.let { "$it km" }, c.data.remainingMin?.let { "$it dk" }).joinToString(" · "),
                    style = textStyle((h * 0.14f).coerceAtLeast(18f).su, FontWeight.Medium, c.p.secondaryLabel), maxLines = 1)
            }
        }
        else -> Column(base.padding((min(e.w, h) * 0.08f).u), verticalArrangement = Arrangement.spacedBy((h * 0.03f).u)) {
            val box = (h * 0.30f).coerceAtMost(e.w * 0.3f)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy((box * 0.25f).u)) {
                Box(Modifier.size(box.u).clip(RoundedCornerShape((box * 0.26f).u)).background(accent), contentAlignment = Alignment.Center) {
                    TurnGlyph(ins.maneuver, Color.White, Modifier.size((box * 0.7f).u))
                }
                Column {
                    Text(distanceText(ins.distanceMeters), style = displayNumber((box * 0.55f).su, FontWeight.SemiBold, c.p.label), maxLines = 1)
                    Text(KadranData.maneuverText(ins.maneuver, ins.roundaboutExit), style = textStyle((box * 0.22f).coerceAtLeast(18f).su, FontWeight.Medium, c.p.secondaryLabel), maxLines = 1)
                }
            }
            if (ins.street.isNotBlank()) Text(ins.street, style = textStyle((h * 0.09f).coerceAtLeast(20f).su, FontWeight.SemiBold, c.p.label), maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (showThen) {
                val t = c.data.then!!
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.u)) {
                    Text("ARDINDAN", style = eyebrow((h * 0.06f).coerceAtLeast(18f).su, c.p.secondaryLabel), maxLines = 1)
                    TurnGlyph(t.maneuver, c.p.label, Modifier.size((h * 0.1f).coerceAtLeast(26f).u))
                    Text(distanceText(t.distanceMeters), style = textStyle((h * 0.07f).coerceAtLeast(18f).su, FontWeight.SemiBold, c.p.label), maxLines = 1)
                }
            }
            if (showEta) Text(
                "Varış ${c.data.eta} · ${c.data.text(KBind.NAV_REMAINING_KM) ?: "—"} km · ${c.data.remainingMin ?: "—"} dk",
                style = textStyle((h * 0.065f).coerceAtLeast(18f).su, FontWeight.Medium, c.p.secondaryLabel), maxLines = 1,
            )
        }
    }
}

@Composable
private fun DesignScope.AlertsEl(c: Ctx, e: KElement, m: Modifier) {
    val d = c.data
    val chips = buildList {
        d.cameraAheadM?.let { add("HIZ KAMERASI · $it m" to c.p.orange) }
        if (d.overLimit) add("SINIR ${d.speedLimit}" to c.p.red)
        if (d.lowBattery) add("BATARYA DÜŞÜK" to c.p.orange)
        if (d.demo) add("DEMO · araç verisi doğrulanmadı" to c.p.gray)
    }.take(3)
    if (chips.isEmpty()) return
    val size = e.num("size", (e.h * 0.4f).coerceAtLeast(18f))
    Row(
        m, verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = when (e.str("align", "center")) { "left" -> Arrangement.spacedBy(10.u); "right" -> Arrangement.spacedBy(10.u, Alignment.End); else -> Arrangement.spacedBy(10.u, Alignment.CenterHorizontally) },
    ) {
        chips.forEach { (t, col) ->
            Text(
                t, style = textStyle(size.su, FontWeight.Bold, if (col == c.p.gray) Color.White else Color.Black), maxLines = 1,
                modifier = Modifier.clip(RoundedCornerShape((size * 0.7f).u)).background(col).padding(horizontal = (size * 0.6f).u, vertical = (size * 0.2f).u),
            )
        }
    }
}

@Composable
private fun DesignScope.LimitEl(c: Ctx, e: KElement, m: Modifier) {
    val lim = c.data.speedLimit ?: return
    val over = c.data.overLimit
    val s = min(e.w, e.h)
    Box(m, contentAlignment = Alignment.Center) {
        Box(
            Modifier.size(s.u).clip(CircleShape).background(Color.White).border((s * if (over) 0.13f else 0.09f).u, Color(0xFFE5242B), CircleShape),
            contentAlignment = Alignment.Center,
        ) { Text("$lim", style = textStyle((s * 0.38f).su, FontWeight.Bold, Color.Black), maxLines = 1) }
    }
}

@Composable
private fun DesignScope.PanelEl(c: Ctx, e: KElement, m: Modifier) {
    val corner = e.num("corner", 0f)
    val shape = RoundedCornerShape(corner.u)
    if (e.bool("material", false)) { Box(m.appleMaterial(c.p, corner.u)); return }
    val cols = e.colors("gradient").mapNotNull { c.argb(it) }
    val brush = when {
        cols.size >= 2 -> when (e.str("direction", "vertical")) {
            "horizontal" -> Brush.horizontalGradient(cols)
            "radial" -> Brush.radialGradient(cols)
            else -> Brush.verticalGradient(cols)
        }
        else -> c.color(e.color("color"), c.p.surface).let { Brush.linearGradient(listOf(it, it)) }
    }
    val border = c.argb(e.color("border"))
    Box(m.clip(shape).background(brush).let { if (border != null) it.border(2.u, border, shape) else it })
}

@Composable
private fun DesignScope.LayerEl(c: Ctx, e: KElement, m: Modifier, preview: Boolean) {
    val id = e.str("layer", "")
    val slot = LocalClusterLayers.current.slot(id)
    if (slot != null) {
        Box(m.clip(RoundedCornerShape(32.u))) { slot(Modifier.fillMaxSize(), c.dark) }
    } else if (preview) {
        val col = c.p.secondaryLabel
        Box(m, contentAlignment = Alignment.Center) {
            Canvas(Modifier.fillMaxSize()) {
                val un = 1.u.toPx()
                drawRoundRect(col, cornerRadius = CornerRadius(32f * un), style = Stroke(3f * un, pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f * un, 12f * un))))
            }
            Text(
                if (id == "scene") "Sürüş sahnesi yuvası\n(ayarlarda göstergede açıksa)" else id,
                style = textStyle(24.su, FontWeight.Medium, col), textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * Göstergedeki "Kadran Atölyesi" tasarımı ([com.bivaydi.premium.feature.launcher.ClusterDesign.WORKSHOP]):
 * Atölye'de seçili JSON tasarımı gerçek veriyle çizer (Presentation ve ClusterCastActivity ortak yolu).
 * Seçim yoksa galerinin ilk tasarımı; o da yüklenemezse yalnız hız (hız her zaman görünür).
 */
@Composable
fun DesignScope.WorkshopClusterDesign(p: ApplePalette, state: VehicleState, nav: NavSummary, mapSlot: MapSlot) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.remember { KadranStudio.ensure(ctx) }
    val spec by KadranStudio.active.collectAsState()
    val clock = com.bivaydi.premium.core.ui.rememberClockText()
    val date = com.bivaydi.premium.core.ui.rememberClockText("d MMM EEE")
    val data = kadranDataFrom(state, nav, clock, date)
    val s = spec
    if (s != null) {
        KadranContent(s, data, p, mapSlot)
    } else {
        Box(Modifier.at(0, 0, 1920, 720), contentAlignment = Alignment.Center) {
            Text("${state.displaySpeedKmh.toInt()}", style = displayNumber(260.su, FontWeight.Light, p.label))
        }
    }
}
