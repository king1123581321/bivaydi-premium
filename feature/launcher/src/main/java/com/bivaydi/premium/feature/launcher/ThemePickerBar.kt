package com.bivaydi.premium.feature.launcher

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.bivaydi.premium.core.ui.ApplePalette
import com.bivaydi.premium.core.ui.appleMaterial
import com.bivaydi.premium.core.ui.textStyle

/**
 * Yatay kaydırmalı "Tema Seçici Alt Çubuğu" (spec "sonraki adım" #3): her kartta canlı mini önizleme,
 * tek dokunuşla seçim. Kadran ve Ekran HUD tasarımları için ortak. Etiketler ≥ 14sp.
 */
@Composable
fun <T> ThemePickerBar(
    p: ApplePalette,
    items: List<T>,
    selected: T,
    title: (T) -> String,
    subtitle: (T) -> String?,
    onSelect: (T) -> Unit,
    previewAspect: Float,
    modifier: Modifier = Modifier,
    cardWidth: Dp = 236.dp,
    preview: @Composable (item: T, modifier: Modifier) -> Unit,
) {
    val state = rememberLazyListState(initialFirstVisibleItemIndex = items.indexOf(selected).coerceAtLeast(0))
    LazyRow(
        modifier.fillMaxWidth(),
        state = state,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(horizontal = 2.dp),
    ) {
        itemsIndexed(items) { _, item ->
            val on = item == selected
            Column(
                Modifier.width(cardWidth).appleMaterial(p, 22.dp, if (on) p.blue else null)
                    .then(if (on) Modifier.border(2.dp, p.blue, RoundedCornerShape(22.dp)) else Modifier)
                    .clickable(role = Role.RadioButton) { onSelect(item) }
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(Modifier.fillMaxWidth().aspectRatio(previewAspect).clip(RoundedCornerShape(14.dp)).background(Color.Black)) {
                    preview(item, Modifier.fillMaxSize())
                }
                Text(title(item), style = textStyle(16.sp, FontWeight.SemiBold, p.label), maxLines = 1, overflow = TextOverflow.Ellipsis)
                subtitle(item)?.let {
                    Text(it, style = textStyle(14.sp, FontWeight.Medium, p.secondaryLabel), maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

/** Mini önizlemelerde gerçek harita yerine düz zemin: ekranda en fazla 2 canlı harita kuralı korunur. */
val PreviewMapSlot: MapSlot = { m, day ->
    Box(
        m.background(
            Brush.linearGradient(
                if (day) listOf(Color(0xFFE3E8EE), Color(0xFFCCD5DF)) else listOf(Color(0xFF1B2330), Color(0xFF10151D)),
            ),
        ),
    )
}
