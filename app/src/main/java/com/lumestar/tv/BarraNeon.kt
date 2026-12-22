package com.lumestar.tv

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp

/** Tema Cristal: se a página foi rolada (a barra superior escurece). */
object Rolagem { var rolado by mutableStateOf(false) }

/** Barra de rolagem fina, ciano → roxo, à direita. Só no tema Cristal; não recebe foco nem toque. */
@Composable
fun Modifier.barraNeon(l: LazyListState): Modifier {
    if (!C.cristal) return this
    val rolado by remember(l) { derivedStateOf { l.firstVisibleItemIndex > 0 || l.firstVisibleItemScrollOffset > 20 } }
    LaunchedEffect(rolado) { Rolagem.rolado = rolado }
    DisposableEffect(l) { onDispose { Rolagem.rolado = false } }
    val a = C.a1; val b = C.a2
    return drawWithContent {
        drawContent()
        val info = l.layoutInfo
        val total = info.totalItemsCount; val vis = info.visibleItemsInfo.size
        if (total > vis && vis > 0) {
            val topo = 80.dp.toPx(); val trilho = size.height - topo - 24.dp.toPx()
            val alt = (trilho * vis / total).coerceAtLeast(32.dp.toPx())
            val y = topo + (trilho - alt) * (l.firstVisibleItemIndex.toFloat() / (total - vis)).coerceIn(0f, 1f)
            drawRoundRect(Brush.verticalGradient(listOf(a, b), startY = y, endY = y + alt), Offset(size.width - 9.dp.toPx(), y), Size(4.dp.toPx(), alt), CornerRadius(2.dp.toPx()))
        }
    }
}
