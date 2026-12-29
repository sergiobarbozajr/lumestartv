package com.lumestar.tv

import android.view.KeyEvent as AKey
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/*
 * Peças do painel de vidro sobre o vídeo (conceito aprovado em 29/12): trilho de ferramentas à esquerda, bloco ao lado
 * e barra de reprodução embaixo. Quem decide quando aparecem é o PlayerScreen.
 */

internal val VIDEO_CLARO = Color(0xFFDCEEFF)
internal val VIDEO_ESCURO = Color(0xFF0B1020)
/** Textos de apoio dentro do bloco: o cinza do tema sumia sobre o vidro. */
internal val VIDEO_APOIO = Color(0xFFB4C1E2)
private val VIDRO_VIDEO = Color(0xFF080C1E)
private val BORDA_VIDEO = Color(0x61BED2FF)

/** Vidro escuro: sobre o vídeo não dá para borrar o fundo (o vídeo é uma camada própria), então o véu garante a leitura. */
internal fun Modifier.vidroVideo(r: Dp, forca: Float) = this.background(VIDRO_VIDEO.copy(alpha = forca), RoundedCornerShape(r)).border(1.dp, BORDA_VIDEO, RoundedCornerShape(r))

/** Fundo dos blocos: segura o toque nos vãos, para não esconder o painel nem mexer no brilho sem querer. */
@Composable internal fun BoxScope.SeguraFundo() { Box(Modifier.matchParentSize().seguraToques()) }

/** Quanto a barra anda a cada aperto de ◀ ▶: 10 s no toque curto e mais rápido enquanto o botão fica apertado. */
internal fun passoDaBarra(repeticoes: Int, dur: Long): Long {
    val p = when { repeticoes < 8 -> 10_000L; repeticoes < 24 -> 20_000L; repeticoes < 60 -> 30_000L; else -> 60_000L }
    return minOf(p, maxOf(10_000L, dur / 60))
}

/** Momento do filme no ponto [x] da barra. No fim, para 1 s antes: chegar ao fim fecha o vídeo. */
internal fun tempoNoPonto(x: Float, largura: Float, dur: Long): Long =
    if (largura <= 0f || dur <= 0) 0L else ((x / largura).coerceIn(0f, 1f) * dur.toDouble()).toLong().coerceIn(0L, maxOf(0L, dur - 1000))

/** Ferramenta do trilho: ícone, nome e aceso quando o bloco dela está aberto. */
@Composable
internal fun BotaoTrilho(icone: String, nome: String, ativo: Boolean, fechado: Boolean, req: FocusRequester, modifier: Modifier, rotulo: String? = nome, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }; val forma = RoundedCornerShape(14.dp)
    val cor = if (ativo) VIDEO_ESCURO else Color.White
    Column(modifier.fillMaxWidth().clip(forma).background(if (ativo) VIDEO_CLARO else if (f) Color(0x38FFFFFF) else Color.Transparent)
        .border(if (f) 2.dp else 0.dp, if (f) Color.White else Color.Transparent, forma)
        .focusRequester(req).then(lembrarLugar("trilho $nome", req))
        .onFocusChanged { val n = it.isFocused; if (n && !f) Sfx.tick(); f = n }
        .clickable(remember { MutableInteractionSource() }, null, onClickLabel = nome) { Sfx.ok(); onClick() }
        .then(if (rotulo == null) Modifier.semantics { contentDescription = nome } else Modifier),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(icone, cor, 22.dp)
        if (rotulo != null) androidx.compose.runtime.CompositionLocalProvider(LocalSombraTexto provides if (ativo) null else LocalSombraTexto.current) {
            T(if (fechado) "🔒 $rotulo" else rotulo, 13, cor, FontWeight.SemiBold, maxLines = 1, modifier = Modifier.padding(top = 2.dp)) }
    }
}

/** Botão redondo da barra de reprodução: ícone ou texto curto, com o nome para o leitor de tela. */
@Composable
internal fun BotaoVideo(nome: String, icone: String? = null, texto: String = "", lado: Dp = 42.dp, cheio: Boolean = false, cor: Color = Color.White, req: FocusRequester? = null, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val tinta = if (cheio || f) VIDEO_ESCURO else cor
    Box(Modifier.size(lado).clip(CircleShape).background(if (f) Color.White else if (cheio) VIDEO_CLARO else Color.Transparent)
        .border(if (f && cheio) 3.dp else 0.dp, if (f && cheio) C.a1 else Color.Transparent, CircleShape)
        .then(if (req != null) Modifier.focusRequester(req) else Modifier).then(lembrarLugar("vídeo $nome", req))
        .onFocusChanged { val n = it.isFocused; if (n && !f) Sfx.tick(); f = n }
        .clickable(remember { MutableInteractionSource() }, null, onClickLabel = nome) { Sfx.ok(); onClick() }
        .semantics { contentDescription = nome }, contentAlignment = Alignment.Center) {
        if (icone != null) Icon(icone, tinta, if (cheio) 25.dp else 21.dp)
        else androidx.compose.runtime.CompositionLocalProvider(LocalSombraTexto provides if (f) null else LocalSombraTexto.current) { T(texto, 16, tinta, FontWeight.Bold, maxLines = 1) }
    }
}

/**
 * Linha do tempo. Controle: ◀ ▶ escolhem o ponto ([passo]) e OK confirma. Dedo: tocar ou arrastar escolhe ([mirar]) e soltar confirma ([soltar]).
 * [alvo] é o ponto que está sendo escolhido (-1 = nenhum): o risco do vídeo continua onde está, para comparar.
 */
@Composable
internal fun LinhaDoTempo(pos: Long, dur: Long, alvo: Long, aoVivo: Boolean, modifier: Modifier, toque: Boolean, req: FocusRequester? = null,
                          passo: (Int, Int) -> Unit = { _, _ -> }, ok: () -> Unit = {}, mirar: (Long) -> Unit, soltar: (Long) -> Unit) {
    var f by remember { mutableStateOf(false) }
    val durAgora by rememberUpdatedState(dur); val mirarAgora by rememberUpdatedState(mirar); val soltarAgora by rememberUpdatedState(soltar)
    val dedo = if (!toque || aoVivo) Modifier else Modifier.pointerInput(Unit) {
        awaitEachGesture {
            val d = awaitFirstDown(); d.consume()
            if (durAgora <= 0) return@awaitEachGesture
            var t = tempoNoPonto(d.position.x, size.width.toFloat(), durAgora); mirarAgora(t)
            while (true) {
                val c = awaitPointerEvent().changes.firstOrNull { it.id == d.id } ?: break
                t = tempoNoPonto(c.position.x, size.width.toFloat(), durAgora); c.consume()
                if (!c.pressed) break
                mirarAgora(t)
            }
            soltarAgora(t)
        }
    }
    androidx.compose.foundation.Canvas(modifier.height(if (toque) 42.dp else 26.dp).then(dedo)
        .then(if (req != null) Modifier.focusRequester(req) else Modifier).then(lembrarLugar("linha do tempo", req))
        .onFocusChanged { f = it.isFocused }
        .onKeyEvent { ev ->
            if (ev.type != KeyEventType.KeyDown || aoVivo) return@onKeyEvent false
            when (ev.key.nativeKeyCode) {
                AKey.KEYCODE_DPAD_LEFT -> { passo(-1, ev.nativeKeyEvent.repeatCount); true }
                AKey.KEYCODE_DPAD_RIGHT -> { passo(1, ev.nativeKeyEvent.repeatCount); true }
                AKey.KEYCODE_DPAD_CENTER, AKey.KEYCODE_ENTER, AKey.KEYCODE_NUMPAD_ENTER -> { ok(); true }
                else -> false
            }
        }
        .focusable(!aoVivo).semantics { contentDescription = "Linha do tempo" }) {
        val forte = f || alvo >= 0
        val h = (if (forte) 8.dp else 5.dp).toPx(); val y = (size.height - h) / 2; val r = CornerRadius(h / 2)
        fun x(t: Long) = if (dur > 0) (t.toFloat() / dur).coerceIn(0f, 1f) * size.width else 0f
        drawRoundRect(Color(0x4DFFFFFF), Offset(0f, y), Size(size.width, h), r)
        if (aoVivo) { drawRoundRect(C.bad, Offset(0f, y), Size(size.width, h), r); return@Canvas }
        drawRoundRect(if (alvo >= 0) VIDEO_CLARO.copy(alpha = .5f) else VIDEO_CLARO, Offset(0f, y), Size(x(pos), h), r)
        if (alvo >= 0) drawRoundRect(C.a1, Offset(0f, y), Size(x(alvo), h), r)
        val raio = (if (forte) 9.dp else if (toque) 7.dp else 0.dp).toPx()
        if (raio > 0) { val cx = x(if (alvo >= 0) alvo else pos).coerceIn(raio, maxOf(raio, size.width - raio)); drawCircle(Color.White, raio, Offset(cx, size.height / 2)) }
    }
}

/** Bloco Episódios: temporadas em cima e a lista já parada no que está tocando. */
@Composable
internal fun BlocoEpisodios(l: List<Episode>, atual: String, foco: FocusRequester, tocar: (Episode) -> Unit) {
    val tocando = remember(l, atual) { l.firstOrNull { it.id == atual } }
    var temporada by remember(l, atual) { mutableIntStateOf(tocando?.season ?: l.first().season) }
    val daTemporada = remember(l, temporada) { l.filter { it.season == temporada } }
    val temporadas = remember(l) { l.map { it.season }.distinct() }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        T(if (temporadas.size > 1) "Episódios" else "Temporada ${temporadas.first()}", 20, Color.White, FontWeight.Bold)
        if (temporadas.size > 1) LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) { items(temporadas) { s -> Btn("Temporada $s", on = s == temporada, locked = false) { temporada = s } } }
        val inicio = daTemporada.indexOfFirst { it.id == atual }
        androidx.compose.runtime.key(temporada) {
            LazyColumn(Modifier.fillMaxWidth().weight(1f), rememberLazyListState(maxOf(0, inicio - 1)), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(daTemporada, key = { it.id }) { e -> LinhaEpisodio(e, e.id == atual, if (e.id == atual) foco else null) { tocar(e) } }
            }
        }
    }
}

@Composable
private fun LinhaEpisodio(e: Episode, tocando: Boolean, foco: FocusRequester?, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }; val forma = RoundedCornerShape(13.dp)
    val p = remember(Store.rev, e.id) { Store.progress[e.id] }; val visto = remember(Store.rev, e.id) { Store.seen.contains(e.id) }
    Row(Modifier.fillMaxWidth().height(52.dp).clip(forma).background(if (f) Color.White else if (tocando) Color(0x38DCEEFF) else Color(0x12FFFFFF))
        .border(if (tocando) 2.dp else 1.dp, if (tocando) VIDEO_CLARO else Color(0x2EBED2FF), forma)
        .then(if (foco != null) Modifier.focusRequester(foco) else Modifier).then(lembrarLugar("episódio ${e.num}", foco))
        .onFocusChanged { val n = it.isFocused; if (n && !f) Sfx.tick(); f = n }
        .clickable(remember { MutableInteractionSource() }, null) { Sfx.ok(); onClick() }.padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        androidx.compose.runtime.CompositionLocalProvider(LocalSombraTexto provides if (f) null else LocalSombraTexto.current) {
            Box(Modifier.width(28.dp), contentAlignment = Alignment.Center) { T("${e.num}", 18, if (f) VIDEO_ESCURO else VIDEO_CLARO, FontWeight.Bold, maxLines = 1) }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                T(e.title.ifBlank { "Episódio ${e.num}" }, 14, if (f) VIDEO_ESCURO else Color.White, FontWeight.SemiBold, maxLines = 1)
                val info = when { tocando -> "Tocando agora"; p != null && p.dur > 0 -> "Parou em ${p.pos / 60000} min · faltam ${(p.dur - p.pos).coerceAtLeast(0) / 60000} min"; visto -> "✓ Visto"; else -> "" }
                if (info.isNotEmpty()) T(info, 13, if (f) Color(0xFF33405F) else Color(0xFFC9D6F2), maxLines = 1)
            }
        }
    }
}
