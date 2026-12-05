package com.bivaydi.premium.feature.launcher

import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * 3D araç görünümü kullanıcı isteğiyle kaldırıldı (2026-12-05). Düzenlerdeki yeri bozmamak için boş kap kalır;
 * alanlar ileride bilgi kartlarıyla doldurulacak (BACKLOG: "Araç görseli yerine bilgi").
 */
@Composable
@Suppress("UNUSED_PARAMETER")
fun CarStage(paintArgb: Int, dark: Boolean, modifier: Modifier = Modifier) {
    Box(modifier)
}
