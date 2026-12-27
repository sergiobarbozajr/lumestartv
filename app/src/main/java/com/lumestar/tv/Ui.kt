package com.lumestar.tv

import android.os.SystemClock
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.spring
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.TransformOrigin
import kotlinx.coroutines.CoroutineScope
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.runtime.DisposableEffect
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Quanto o cartão em foco cresce. O espaço da fileira já é reservado por este valor, então nada é empurrado. */
const val ZOOM = 1.03f
/** Tempo (ms) para o 2º OK favoritar. Todo OK espera isto antes de abrir, então quanto menor, mais rápido o app responde (era 450). */
const val ESPERA_DUPLO = 320L

/** Medidas dos templates ajustadas no editor do simulador (TV). */
object Medidas {
    val cartaoL = 113.dp; val capaA = 118.dp; val espaco = 15.dp; val folga = 26.dp
    val tituloFileira = 13; val destaque = 226.dp; val faixaTitulo = 44.dp
}

/** Cor de capa gerada pelo nome, para quando o título não tem imagem. */
fun coverBrush(seed: String): Brush {
    val h = ((seed.hashCode() % 360) + 360) % 360
    return Brush.linearGradient(listOf(Color(hsla(h.toFloat(), .52f, .24f, 1f)), Color(hsla((h + 48f), .6f, .09f, 1f))))
}

@Composable
fun Img(url: String, w: Int, h: Int, modifier: Modifier = Modifier, crop: Boolean = true, suave: Boolean = true) {
    if (url.isBlank()) return
    val ctx = LocalContext.current
    AsyncImage(
        model = remember(url) { ImageRequest.Builder(ctx).data(url).size(w, h).crossfade(suave).build() },
        contentDescription = null, contentScale = if (crop) ContentScale.Crop else ContentScale.Fit, modifier = modifier
    )
}

/** Abrir um item: canal toca direto; filme e série mostram os detalhes. */
fun openItem(st: AppState, it: Item) {
    val v = Catalog.versoes[it.id]?.filter { x -> Catalog.visible(x) }
    if (v != null && v.size > 1) { st.versoes = v; return }
    if (it.kind == LIVE) st.play(PlayReq(it.id, it.title, it.url, true, 0L, it.group, it.ext)) else st.detail = it
}

/**
 * Capa de um título ou canal. OK abre; OK duas vezes seguidas favorita (como no simulador).
 */
@Composable
fun Card(st: AppState, it: Item, locked: Boolean, wide: Boolean = it.kind == LIVE, caption: String? = null, onOpen: (() -> Unit)? = null,
         /** distância até o cartão em foco na mesma fileira (null = fileira sem foco): faz a onda */ dist: Int? = null, aoFocar: (Boolean) -> Unit = {}) {
    var f by remember { mutableStateOf(false) }
    // biblioteca estilo PS5: o cartão em foco cresce antes do OK e os vizinhos se afastam; a mola dá o efeito de onda
    val onda = !Perf.lite
    val mola = spring<Float>(dampingRatio = 1f, stiffness = Spring.StiffnessMedium)   // sem balanço: nada fica tremendo
    // o cartão em foco cresce pouco e os vizinhos encolhem: o conjunto cabe no espaço que já estava reservado
    // só o cartão em foco cresce; os vizinhos ficam fixos (pedido do Sérgio: sem zoom nos outros)
    val alvoEscala = if (f) ZOOM else 1f
    val alvoY = 0f   // sem subir: o zoom fica centrado no espaço reservado e não encosta no título da fileira
    val escala by animateFloatAsState(alvoEscala, if (onda) mola else spring(dampingRatio = 1f, stiffness = Spring.StiffnessMediumLow), label = "escala")
    val subida by animateFloatAsState(alvoY, mola, label = "y")
    val scope = rememberCoroutineScope()
    val fav = remember(Store.rev) { Store.favs.contains(it.id) }
    val prog = remember(Store.rev) { Store.progress[it.id] }
    val w = if (wide) 168.dp else Medidas.cartaoL
    val h = if (wide) 95.dp else Medidas.capaA
    val meuFoco = remember { androidx.compose.ui.focus.FocusRequester() }
    Column(
        Modifier.width(w).focusRequester(meuFoco)
            .graphicsLayer { scaleX = escala; scaleY = escala; translationY = subida * density; transformOrigin = TransformOrigin(.5f, .5f) }
            .focusProperties { canFocus = !locked }
            .then(lembrarLugar(null, meuFoco))
            .then(if (f) Modifier.onGloballyPositioned { c -> Fluidez.posicao(c.positionInRoot(), st.page) } else Modifier)
            .onFocusChanged { x -> val n = x.isFocused; if (n && !f) { Fluidez.novoFoco(); Sfx.tick(); st.mostrarFundo(it); android.util.Log.i("LumeStar", "foco: cartão") }; if (n != f) aoFocar(n); f = n }
            .clickable(remember { MutableInteractionSource() }, null) {
                val now = SystemClock.uptimeMillis()
                if (st.lastTapId == it.id && now - st.lastTapAt < ESPERA_DUPLO) {
                    st.pendingOpen?.cancel(); st.lastTapId = null
                    val on = Store.toggleFav(it.id)
                    Sfx.ok(); st.say(if (on) "♥ Adicionado à Minha lista" else "Removido da Minha lista")
                } else {
                    st.lastTapId = it.id; st.lastTapAt = now
                    st.pendingOpen?.cancel()
                    st.pendingOpen = scope.launch { delay(ESPERA_DUPLO); Sfx.ok(); st.voltarFoco = meuFoco; if (onOpen != null) onOpen() else openItem(st, it) }
                }
            },
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Box(
            Modifier.fillMaxWidth().height(h)
                // selecionado: brilho colorido curto, rente à borda (não sobe até o título da fileira)
                .shadow(if (f) (if (C.cristal) 14.dp else 7.dp) else 0.dp, RoundedCornerShape(if (C.cristal) 14.dp else 10.dp), ambientColor = C.a1, spotColor = C.a1)
                .clip(RoundedCornerShape(if (C.cristal) 14.dp else 10.dp)).background(coverBrush(it.title))
                .border(if (f) 2.dp else if (C.cristal) 1.dp else 0.dp, if (f) (if (C.cristal) C.a1 else Color.White) else if (C.cristal) Color(0x24FFFFFF) else Color.Transparent, RoundedCornerShape(if (C.cristal) 14.dp else 10.dp))
        ) {

            // só este cartão se refaz quando a capa DELE chega (antes toda resposta do TMDB refazia todos os cartões da tela)
            val cover by remember(it.id) { androidx.compose.runtime.derivedStateOf { Tmdb.rev.let { }; if (it.kind == LIVE) it.logo.ifBlank { Logos.rev.let { _ -> Logos.find(it.title) } } else Tmdb.poster(it).ifBlank { it.logo } } }
            if (wide && it.kind == LIVE) {
                CanalArte(it, cover)
            } else if (wide) {
                LogoArte(it.title, cover, Modifier.fillMaxSize(), pad = 10.dp, tamanhoNome = 17) { ModeloCard(modeloDe(it), it.title, Modifier.fillMaxSize()) }
            } else {
                if (cover.isBlank()) ModeloCard(modeloDe(it), Tmdb.title(it), Modifier.fillMaxSize())
                // capa inteira, na proporção dela (sem recorte); as sobras ficam com a própria capa escurecida atrás
                if (cover.isNotBlank()) {
                    // sem transição ao aparecer: as duas camadas surgindo aos poucos, a cada cartão que entra na tela, davam o "tremor"
                    Img(cover, 212, 316, Modifier.fillMaxSize().graphicsLayer { alpha = .32f }, crop = true, suave = false)
                    Img(cover, 212, 316, Modifier.fillMaxSize(), crop = false, suave = false)
                }
            }
            if (it.kind == LIVE && it.id in PP.offline) Box(Modifier.align(Alignment.TopStart).padding(5.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xE0B0203C)).padding(horizontal = 6.dp, vertical = 2.dp)) { T("FORA DO AR", 8, Color.White, FontWeight.Bold) }
            if (fav) Box(Modifier.align(Alignment.TopEnd).padding(5.dp).size(20.dp).clip(CircleShape).background(Color(0xC8050816)), contentAlignment = Alignment.Center) { T("♥", 11, Color(0xFFFF8FB8), FontWeight.Bold) }
            Catalog.versoes[it.id]?.size?.let { nv -> Box(Modifier.align(Alignment.BottomEnd).padding(5.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xD8050816)).padding(horizontal = 6.dp, vertical = 2.dp)) { T("$nv versões", 9, Color.White, FontWeight.Bold) } }
            if (prog != null) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(Color(0x55FFFFFF))) {
                Box(Modifier.fillMaxWidth((prog.pos.toFloat() / prog.dur).coerceIn(0f, 1f)).height(3.dp).background(Brush.horizontalGradient(listOf(C.a1, C.a2))))
            }
            if (f) Box(Modifier.matchParentSize().background(Brush.linearGradient(0f to Color.White.copy(alpha = .22f), .45f to Color.Transparent)))
            if (f) Box(Modifier.matchParentSize().border(2.dp, C.a1, RoundedCornerShape(if (C.cristal) 14.dp else 10.dp)))
        }
        Box(Modifier.fillMaxWidth().height(15.dp), contentAlignment = Alignment.CenterStart) {
            T(caption ?: if (wide) Tmdb.title(it) else (if (infantil(it)) listOf(Tmdb.title(it), if (it.year > 0) it.year.toString() else "") else listOf(if (it.year > 0) it.year.toString() else "", it.group)).filter { it.isNotBlank() }.joinToString(" · "), 10, if (f) C.fg else C.muted, maxLines = 1)
        }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun ItemRow(st: AppState, title: String, items: List<Item>, locked: Boolean, captions: Map<String, String> = emptyMap()) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
        Row(Modifier.fillMaxWidth().padding(end = 28.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically) {
            T(title, Medidas.tituloFileira, C.fg, FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1)
            T("${items.size}", 11, C.dim, FontWeight.SemiBold)
        }
        val largo = items.firstOrNull()?.kind == LIVE
        val alt = ((if (largo) 95.dp else Medidas.capaA) + 20.dp) * ZOOM + Medidas.folga
        val estado = rememberLazyListState()
        val scope = rememberCoroutineScope()
        val reqs = remember(items) { HashMap<Int, FocusRequester>() }
        val chave = st.page + "|" + title
        LazyRow(
            // a 1ª capa começa na mesma linha do título da fileira (antes ficava 20 dp para dentro);
            // os 6 dp são o espaço do zoom e do brilho do cartão em foco
            Modifier.offset(x = (-6).dp).height(alt).focusGroup(),
            state = estado,
            contentPadding = PaddingValues(start = 6.dp, end = 60.dp),
            horizontalArrangement = Arrangement.spacedBy(Medidas.espaco),
            verticalAlignment = Alignment.CenterVertically
        ) {
            itemsIndexed(items, key = { _, x -> x.id }) { i, x ->
                val r = remember { FocusRequester() }
                DisposableEffect(i) { reqs[i] = r; onDispose { if (reqs[i] === r) reqs.remove(i) } }
                Box(Modifier.focusRequester(r)) {
                Card(st, x, locked, caption = captions[x.id],
                    aoFocar = { on -> if (on) {
                        val veio = st.linhaFocada
                        when {
                            // indo para o cartão certo: os focos no meio do caminho não mudam nada
                            st.redirLinha != null -> if (st.redirLinha === estado && i == st.redirIdx) { st.redirLinha = null; st.memLinha[chave] = i }
                            // chegou de outra fileira: vai para o último cartão visitado nesta fileira
                            // (ou, se nunca passou por ela, para a mesma coluna)
                            veio != null && veio !== estado -> {
                                val alvo = (st.memLinha[chave] ?: st.colCartao).coerceIn(0, items.lastIndex)
                                if (alvo == i) st.memLinha[chave] = i
                                else {
                                    st.redirLinha = estado; st.redirIdx = alvo
                                    scope.launch {
                                        if (estado.layoutInfo.visibleItemsInfo.none { it.index == alvo }) estado.scrollToItem(maxOf(0, alvo - 1))
                                        delay(16)
                                        val ok = try { reqs[alvo]?.requestFocus() != null } catch (e: Exception) { false }
                                        if (!ok) st.redirLinha = null
                                        delay(400); if (st.redirLinha === estado) st.redirLinha = null   // nunca fica preso
                                    }
                                }
                            }
                            // andando para os lados: guarda o lugar desta fileira e a coluna
                            else -> { st.colCartao = i; st.memLinha[chave] = i }
                        }
                        st.linhaFocada = estado
                    } })
                }
            }
        }
    }
}

// ---------------- borda em fumaça do destaque ----------------
/**
 * Máscara do destaque: miolo cheio e borda que se desfaz em fumaça (ruído suave), em vez de um corte reto.
 * Calculada uma vez (320×180) e esticada; custo de desenho é só uma imagem por quadro.
 */
private val mascaraFumaca: androidx.compose.ui.graphics.ImageBitmap by lazy {
    val w = 320; val h = 180
    val rnd = java.util.Random(7)
    val g = 9; val grade = Array(4) { o -> val n = g * (1 shl o) + 1; Array(n) { FloatArray(n) { rnd.nextFloat() } } }
    fun ruido(u: Float, v: Float): Float {
        var soma = 0f; var amp = .5f
        for (o in 0 until 4) {
            val n = g * (1 shl o); val x = u * n; val y = v * n; val x0 = x.toInt().coerceIn(0, n - 1); val y0 = y.toInt().coerceIn(0, n - 1)
            val fx = x - x0; val fy = y - y0; val sx = fx * fx * (3 - 2 * fx); val sy = fy * fy * (3 - 2 * fy); val q = grade[o]
            val a = q[y0][x0] + (q[y0][x0 + 1] - q[y0][x0]) * sx; val b = q[y0 + 1][x0] + (q[y0 + 1][x0 + 1] - q[y0 + 1][x0]) * sx
            soma += (a + (b - a) * sy) * amp; amp *= .5f
        }
        return soma / .9375f
    }
    val px = IntArray(w * h)
    for (j in 0 until h) for (i in 0 until w) {
        val u = i / (w - 1f); val v = j / (h - 1f)
        // distância elíptica a partir do miolo do texto (um pouco à esquerda e acima do centro)
        val dx = (u - .28f) / 1.2f; val dy = (v - .38f) / 1.1f; val d = kotlin.math.sqrt(dx * dx + dy * dy)
        val miolo = (1f - ((d - .46f) / .22f)).coerceIn(0f, 1f)
        val queda = (1f - ((d - .55f) / .37f)).coerceIn(0f, 1f)
        val fum = ((ruido(u, v) - .38f) / .34f).coerceIn(0f, 1f)
        val a = maxOf(miolo, fum * queda)
        px[j * w + i] = ((a * 255).toInt().coerceIn(0, 255) shl 24) or 0xFFFFFF
    }
    android.graphics.Bitmap.createBitmap(px, w, h, android.graphics.Bitmap.Config.ARGB_8888).asImageBitmap()
}
private fun Modifier.bordaFumaca() = this.graphicsLayer { compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
    .drawWithContent {
        drawContent()
        drawImage(mascaraFumaca, srcOffset = androidx.compose.ui.unit.IntOffset.Zero, srcSize = androidx.compose.ui.unit.IntSize(320, 180),
            dstSize = androidx.compose.ui.unit.IntSize(size.width.toInt(), size.height.toInt()), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
    }

// ---------------- destaque que troca a cada 10 segundos ----------------
class HeroEntry(val title: String, val eyebrow: String, val meta: String, val text: String, val img: String, val item: Item?, val news: News?)

@Composable
fun Hero(st: AppState, list: List<HeroEntry>, locked: Boolean) {
    if (list.isEmpty()) return
    var idx by remember(list) { mutableIntStateOf(0) }
    // com o foco num botão do destaque ele não troca, nem pelo tempo nem quando chegam notícias: o botão sumia debaixo do
    // usuário e o foco caía no menu (ou o OK abria outro título)
    var dentro by remember { mutableStateOf(false) }
    val atual = remember { arrayOfNulls<HeroEntry>(1) }
    LaunchedEffect(list, dentro) { while (!dentro) { delay(10_000); idx = (idx + 1) % list.size } }
    if (!dentro || atual[0] == null) atual[0] = list[idx % list.size]
    val e0 = atual[0]!!
    Tmdb.rev.let { }
    val m = e0.item?.let { Tmdb.meta(it) }
    val e = if (m == null) e0 else HeroEntry(e0.title, e0.eyebrow,
        e0.meta.ifBlank { listOf(if (m.year > 0) "${m.year}" else "", if (m.vote > 0) "★ %.1f".format(m.vote) else "").filter { x -> x.isNotBlank() }.joinToString(" · ") },
        e0.text.ifBlank { m.overview }, m.posterUrl(500).ifBlank { e0.img }, e0.item, null)
    val bgImg = m?.backdropUrl()?.ifBlank { null } ?: e.img
    val fav = remember(Store.rev, e.item) { e.item?.let { Store.favs.contains(it.id) } ?: false }
    // com tema de cenário, o destaque não mostra foto nenhuma (não briga com a imagem do tema)
    val comTema = C.pal.img != 0 || C.pal.custom
    val ctx = LocalContext.current
    CorCapa.rev.let { }
    val tom = e.item?.let { CorCapa.de(ctx, it) } ?: C.a1
    val cor by animateColorAsState(tom, tween(700), label = "tomhero")
    // os títulos do destaque entram na frente da fila do TMDB, para a capa aparecer logo
    LaunchedEffect(list) { list.forEach { x -> x.item?.let { Tmdb.meta(it) } } }
    Box(Modifier.fillMaxWidth().height(Medidas.destaque).padding(end = 0.dp)) {
      // fundo do destaque com borda suave em fumaça (nota do simulador, 02/12), em todos os temas: o texto fica fora da máscara
      Box(Modifier.matchParentSize().bordaFumaca()) {
        if (comTema) {
            // com tema de cenário: o destaque divide o topo com o tema. Fica só na metade esquerda e a borda
            // some como fumaça, no tom do tema, deixando a imagem do tema aparecer à direita.
            // A imagem do conteúdo aparece em sépia no tom do tema, sumindo nas bordas (sem corte reto).
            val ctxImg = LocalContext.current
            val t = C.a1
            val sepia = remember(t) { ColorMatrix(floatArrayOf(
                .30f * t.red * 1.15f, .59f * t.red * 1.15f, .11f * t.red * 1.15f, 0f, 0f,
                .30f * t.green * 1.15f, .59f * t.green * 1.15f, .11f * t.green * 1.15f, 0f, 0f,
                .30f * t.blue * 1.15f, .59f * t.blue * 1.15f, .11f * t.blue * 1.15f, 0f, 0f,
                0f, 0f, 0f, 1f, 0f)) }
            if (bgImg.isNotBlank()) AsyncImage(
                model = remember(bgImg) { coil.request.ImageRequest.Builder(ctxImg).data(bgImg).size(960, 540).build() }, contentDescription = null,
                contentScale = ContentScale.Crop, colorFilter = ColorFilter.colorMatrix(sepia),
                modifier = Modifier.fillMaxHeight().fillMaxWidth(.62f)
                    .graphicsLayer { alpha = .78f; compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        drawRect(Brush.horizontalGradient(0f to Color.Black, .55f to Color.Black, 1f to Color.Transparent), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
                        drawRect(Brush.verticalGradient(0f to Color.Transparent, .22f to Color.Black, .78f to Color.Black, 1f to Color.Transparent), blendMode = androidx.compose.ui.graphics.BlendMode.DstIn)
                    })
            Box(Modifier.fillMaxHeight().fillMaxWidth(.62f).background(Brush.horizontalGradient(
                0f to C.bg.copy(alpha = .82f), .52f to C.bg.copy(alpha = .55f), .78f to C.a1.copy(alpha = .08f), 1f to Color.Transparent)))
            Box(Modifier.fillMaxHeight().fillMaxWidth(.62f).background(Brush.radialGradient(
                listOf(C.a2.copy(alpha = .16f), C.a1.copy(alpha = .06f), Color.Transparent),
                center = androidx.compose.ui.geometry.Offset(380f, 120f), radius = 760f)))
            Box(Modifier.fillMaxHeight().fillMaxWidth(.62f).background(Brush.verticalGradient(0f to C.bg.copy(alpha = .35f), .25f to Color.Transparent, .8f to Color.Transparent, 1f to C.bg.copy(alpha = .55f))))
        } else {
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(C.bg, cor.copy(alpha = .55f)))))
            Img(bgImg, 960, 540, Modifier.fillMaxSize().graphicsLayer { alpha = if (bgImg != e.img) .62f else .5f })
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0xF5050816), .5f to Color(0xB8050816), 1f to Color(0x26050816))))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(.55f to Color.Transparent, 1f to C.bg)))
        }
      }
        if (!comTema && e.img.isNotBlank() && e.item != null && e.item.kind != LIVE) {
            Box(Modifier.align(Alignment.CenterEnd).padding(end = 56.dp).width(140.dp).height(210.dp).graphicsLayer { rotationZ = 4f }.clip(RoundedCornerShape(12.dp))) {
                Img(e.img, 280, 420, Modifier.fillMaxSize())
            }
        }
        Column(Modifier.align(Alignment.BottomStart).padding(start = 28.dp, bottom = 26.dp).width(520.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            T(e.eyebrow.uppercase(), 10, C.a1, FontWeight.Bold)
            // título em 1 linha e resumo em 2: o texto do destaque não sobe até o título da aba (topo esquerdo)
            T(e.title, 30, C.fg, FontWeight.ExtraBold, maxLines = 1, lineHeight = 33)
            if (e.meta.isNotBlank()) T(e.meta, 12, C.muted, FontWeight.SemiBold, maxLines = 1)
            if (e.text.isNotBlank()) T(e.text, 13, Color(0xFFC9D1F3), maxLines = 2, lineHeight = 19)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 4.dp).onFocusChanged { dentro = it.hasFocus }) {
                if (e.news != null) Btn("☰ Ler resumo", locked = locked, primary = true, comeco = true) { st.newsOpen = e.news }
                else if (e.item != null) {
                    val p = Store.progress[e.item.id]
                    Btn(if (e.item.kind == LIVE) "▶ Assistir ao vivo" else if (p != null) "▶ Continuar" else "▶ Assistir", locked = locked, primary = true, comeco = true) {
                        if (e.item.kind == SERIES) st.detail = e.item else st.play(PlayReq(e.item.id, e.item.title, e.item.url, e.item.kind == LIVE, p?.pos ?: 0L, e.item.group, e.item.ext))
                    }
                    if (e.item.kind != LIVE) Btn("Mais informações", locked = locked) { st.detail = e.item }
                    Btn(if (fav) "♥ Na Minha lista" else "♡ Minha lista", locked = locked) { val on = Store.toggleFav(e.item.id); st.say(if (on) "♥ Adicionado à Minha lista" else "Removido da Minha lista") }
                }
            }
        }
        Row(Modifier.align(Alignment.BottomEnd).padding(end = 28.dp, bottom = 22.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            list.indices.forEach { i -> Box(Modifier.size(if (i == idx % list.size) 18.dp else 6.dp, 6.dp).clip(CircleShape).background(if (i == idx % list.size) C.a1 else Color(0x47FFFFFF))) }
        }
    }
}

fun heroFrom(items: List<Item>, n: Int = 6): List<HeroEntry> {
    if (items.isNotEmpty() && items.all { it.kind == LIVE }) {
        // TV ao vivo: um canal de cada categoria, de preferência com logo
        return items.groupBy { it.group }.values.mapNotNull { g -> g.firstOrNull { it.logo.isNotBlank() } ?: g.firstOrNull() }.take(n).map { heroOf(it) }
    }
    // rápido mesmo com dezenas de milhares de títulos: só olha o que já está guardado
    val withImg = ArrayList<Item>()
    for (it in items) { if (it.kind != LIVE && (it.logo.isNotBlank() || Tmdb.cachedPoster(it).isNotBlank())) { withImg.add(it); if (withImg.size >= 400) break } }
    val pool = (if (withImg.size >= 3) withImg else items).sortedWith(compareByDescending<Item> { it.year }.thenBy { it.title.hashCode() })
    return pool.take(n).map { heroOf(it) }
}

fun heroOf(it: Item) = HeroEntry(
    Tmdb.title(it), listOf(if (it.kind == LIVE) "Ao vivo" else if (it.kind == SERIES) "Série" else "Filme", it.group).filter { s -> s.isNotBlank() }.joinToString(" · "),
    listOf(if (it.year > 0) it.year.toString() else "", if (it.rating.isNotBlank() && it.rating != "0") "★ ${it.rating}" else "", if (it.year == Catalog.year) "LANÇAMENTO" else "").filter { s -> s.isNotBlank() }.joinToString(" · "),
    it.plot, if (it.kind == LIVE) it.logo.ifBlank { Logos.find(it.title) } else it.logo, it, null
)

/** Cartão de notícia com leitura resumida. */
@Composable
fun NewsCard(st: AppState, n: News, locked: Boolean) {
    var f by remember { mutableStateOf(false) }
    Column(
        Modifier.width(240.dp).height(118.dp)
            .graphicsLayer { val s = if (f) 1.05f else 1f; scaleX = s; scaleY = s }
            .clip(RoundedCornerShape(14.dp)).background(Brush.linearGradient(listOf(C.panel2, C.panel)))
            .border(if (f) 2.dp else 1.dp, if (f) C.a1 else C.line, RoundedCornerShape(14.dp))
            .focusProperties { canFocus = !locked }
            .onFocusChanged { val x = it.isFocused; if (x && !f) Sfx.tick(); f = x }
            .clickable(remember { MutableInteractionSource() }, null) { Sfx.ok(); st.newsOpen = n }
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        T(n.cat.uppercase(), 9, C.a1, FontWeight.Bold)
        T(n.title, 12, C.fg, FontWeight.Bold, maxLines = 2, lineHeight = 16)
        T(n.summary, 11, C.muted, maxLines = 2, lineHeight = 15)
    }
}

@Composable
fun Chip(label: String, on: Boolean, locked: Boolean, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val lugar = lembrarLugar("chip $label")
    Box(
        lugar.then(Modifier.graphicsLayer { val s = if (f) 1.06f else 1f; scaleX = s; scaleY = s })
            .clip(RoundedCornerShape(30.dp))
            .background(if (f) C.fg else if (on) C.a1.copy(alpha = .16f) else Color.Transparent)
            .border(1.dp, if (f) C.fg else if (on) C.a1 else C.line, RoundedCornerShape(30.dp))
            .focusProperties { canFocus = !locked }
            .onFocusChanged { val x = it.isFocused; if (x && !f) Sfx.tick(); f = x }
            .clickable(remember { MutableInteractionSource() }, null) { Sfx.ok(); onClick() }
            .padding(horizontal = 13.dp, vertical = 6.dp)
    ) { T(label, 12, if (f) Color(0xFF050816) else if (on) C.fg else C.muted, FontWeight.SemiBold, maxLines = 1) }
}

/** Aviso grande para quando ainda não há conta nem lista. */
@Composable
fun EmptySources(st: AppState, locked: Boolean) {
    Column(
        Modifier.width(620.dp).clip(RoundedCornerShape(16.dp)).vidro(RoundedCornerShape(16.dp), borda = C.line).padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        T("COMECE POR AQUI", 10, C.a1, FontWeight.Bold)
        T("Adicione sua conta IPTV ou o endereço da sua lista", 18, C.fg, FontWeight.Bold)
        T("Os canais, filmes e séries aparecem organizados nas abas. Para não digitar no controle, use \"Enviar pelo celular\".", 13, C.muted, lineHeight = 19)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Btn("Contas IPTV", locked = locked, primary = true) { st.cfgSel = "contas"; st.page = "config"; st.refocus++ }
            Btn("Listas e enviar pelo celular", locked = locked) { st.cfgSel = "listas"; st.page = "config"; st.refocus++ }
        }
    }
}

/** Sugestões do Início: (texto, atalho em Configurações). */
private val SUGESTOES = listOf(
    "Melhore a imagem: a IA amplia filmes e séries até o máximo que a sua TV aguenta, sem travar." to "ai",
    "Limpe o histórico do que já assistiu e do Continuar assistindo." to "historico",
    "Proteja o conteúdo adulto com um PIN." to "adulto",
    "Mude o tema do app ou use uma imagem sua como fundo." to "tema",
    "Ajuste o som dos vídeos: diálogos nítidos, cinema ou modo noturno." to "audio",
    "Salve até 5 sites para abrir direto do app." to "web",
    "Adicione listas M3U, JSON ou TXT. Dá para enviar pelo celular." to "listas",
    "Conecte até 3 contas IPTV." to "contas",
    "Escolha sua cidade para ver o clima no topo da tela." to "clima",
    "Ligue, desligue ou ajuste os sons de navegação do app." to "som",
)

/**
 * Balão de sugestões: troca sozinho a cada 10 s; parado enquanto está selecionado.
 * ◀ ▶ passam para a anterior/próxima e OK no texto abre a configuração da sugestão.
 */
@Composable
fun SuggestBox(st: AppState, locked: Boolean, modifier: Modifier = Modifier) {
    var i by remember { mutableIntStateOf(0) }
    var focos by remember { mutableIntStateOf(0) } // quantas partes do balão estão com foco
    LaunchedEffect(focos) {
        while (focos == 0) { kotlinx.coroutines.delay(10_000); if (focos == 0) i = (i + 1) % SUGESTOES.size }
    }
    val (texto, cfg) = SUGESTOES[i]
    Column(
        modifier.width(400.dp).clip(RoundedCornerShape(16.dp)).vidro(RoundedCornerShape(16.dp), borda = C.line).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            T("SUGESTÕES", 10, C.a1, FontWeight.Bold, modifier = Modifier.weight(1f))
            T("${i + 1} de ${SUGESTOES.size}" + if (focos > 0) " · parado" else "", 10, C.dim)
        }
        var f by remember { mutableStateOf(false) }
        Box(
            Modifier.fillMaxWidth().height(104.dp).clip(RoundedCornerShape(12.dp)).background(if (f) C.panel2 else C.bg.copy(alpha = .5f))
                .border(1.dp, if (f) C.a1 else Color.Transparent, RoundedCornerShape(12.dp))
                .focusProperties { canFocus = !locked }
                .onFocusChanged { val n = it.isFocused; if (n && !f) Sfx.tick(); if (n != f) focos += if (n) 1 else -1; f = n }
                .clickable(remember { MutableInteractionSource() }, null) { Sfx.ok(); st.cfgSel = cfg; st.page = "config"; st.refocus++ }
                .padding(12.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                T(texto, 11, C.fg, FontWeight.SemiBold, maxLines = 4, lineHeight = 15)
                T(if (f) "OK para abrir esta configuração" else "Configurações › " + (cfgName(cfg) ?: ""), 9, if (f) C.a1 else C.muted, maxLines = 1)
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            SetaBtn("◀ Anterior", locked, { n -> focos += if (n) 1 else -1 }) { i = (i - 1 + SUGESTOES.size) % SUGESTOES.size }
            SetaBtn("Próxima ▶", locked, { n -> focos += if (n) 1 else -1 }) { i = (i + 1) % SUGESTOES.size }
        }
    }
}

@Composable
private fun SetaBtn(label: String, locked: Boolean, onFoco: (Boolean) -> Unit, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    Box(
        Modifier.clip(RoundedCornerShape(10.dp)).background(if (f) C.fg else C.panel2)
            .focusProperties { canFocus = !locked }
            .onFocusChanged { val n = it.isFocused; if (n && !f) Sfx.tick(); if (n != f) onFoco(n); f = n }
            .clickable(remember { MutableInteractionSource() }, null) { Sfx.ok(); onClick() }
            .padding(horizontal = 12.dp, vertical = 6.dp)
    ) { T(label, 12, if (f) Color(0xFF050816) else C.fg, FontWeight.SemiBold, maxLines = 1) }
}


/** Qual desenho usar quando não há imagem. */
fun modeloDe(it: Item): Modelo = when {
    it.kind == LIVE -> Modelo.CANAL
    it.kind == SERIES -> Modelo.SERIE
    it.group.isBlank() || it.group.equals("outros", true) -> Modelo.VIDEO
    else -> Modelo.FILME
}

/**
 * Card de canal: foto do que está passando agora (quando já capturada) com o logo pequeno e "AO VIVO";
 * sem foto, o logo com fundo na cor dele; sem logo, a TV desenhada com o nome. Sempre com o selo AO VIVO.
 */
@Composable
fun CanalArte(it: Item, logo: String) {
    Thumbs.rev.let { }
    LaunchedEffect(it.id) { Thumbs.pedir(it) }
    val foto = Thumbs.foto(it.id)
    Box(Modifier.fillMaxSize()) {
        if (foto != null) {
            androidx.compose.foundation.Image(foto, it.title, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
            if (logo.isNotBlank()) Box(Modifier.align(Alignment.TopStart).padding(5.dp).size(46.dp, 26.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xCC050816)).padding(3.dp)) {
                Img(logo, 92, 52, Modifier.fillMaxSize(), crop = false)
            }
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000)))).padding(horizontal = 7.dp, vertical = 4.dp)) {
                T(it.title, 10, Color.White, FontWeight.Bold, maxLines = 1)
            }
        } else LogoArte(it.title, logo, Modifier.fillMaxSize(), pad = 10.dp, tamanhoNome = 17) { ModeloCard(Modelo.CANAL, it.title, Modifier.fillMaxSize(), aoVivo = false) }
        AoVivo(Modifier.align(Alignment.TopEnd).padding(5.dp))
    }
}


/**
 * Em listas que rolam para baixo, a seta para cima/baixo nunca leva o foco para o menu da esquerda:
 * se a próxima fileira ainda não está na tela, rola até ela e o próximo toque já cai nela.
 */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.semFugirParaOMenu(state: LazyListState, scope: CoroutineScope): Modifier = this.focusProperties {
    exit = { dir ->
        when (dir) {
            FocusDirection.Down -> { scope.launch { state.animateScrollBy(220f * state.layoutInfo.viewportSize.height / 540f) }; FocusRequester.Cancel }
            FocusDirection.Up -> { scope.launch { state.animateScrollBy(-220f * state.layoutInfo.viewportSize.height / 540f) }; FocusRequester.Cancel }
            else -> FocusRequester.Default
        }
    }
}

/**
 * Cor que representa a capa de um título. Lê a capa num tamanho miúdo (24 x 36, direto do cache do Coil)
 * e tira a cor média puxada para o lado mais vivo. Fica guardada na memória: nada é baixado de novo.
 */
object CorCapa {
    private val cache = HashMap<String, Color>()
    private val pedindo = HashSet<String>()
    var rev by mutableIntStateOf(0); private set

    fun de(ctx: android.content.Context, it: Item): Color? {
        val url = (if (it.kind == LIVE) it.logo else Tmdb.poster(it).ifBlank { it.logo }).ifBlank { return null }
        cache[url]?.let { c -> return c }
        if (!pedindo.add(url)) return null
        val req = ImageRequest.Builder(ctx).data(url).size(24, 36).allowHardware(false)
            .target(
                onSuccess = { d ->
                    val b = (d as? android.graphics.drawable.BitmapDrawable)?.bitmap
                    cache[url] = if (b == null) C.a1 else media(b)
                    rev++
                },
                onError = { cache[url] = C.a1; rev++ }
            ).build()
        coil.Coil.imageLoader(ctx).enqueue(req)
        return null
    }

    private fun media(b: android.graphics.Bitmap): Color {
        var r = 0L; var g = 0L; var bl = 0L; var n = 0L
        val px = IntArray(b.width * b.height)
        b.getPixels(px, 0, b.width, 0, 0, b.width, b.height)
        for (p in px) {
            val pr = (p shr 16) and 255; val pg = (p shr 8) and 255; val pb = p and 255
            val mx = maxOf(pr, pg, pb); val mn = minOf(pr, pg, pb)
            val peso = 1 + (mx - mn) / 32          // cor viva conta mais que cinza
            r += pr.toLong() * peso; g += pg.toLong() * peso; bl += pb.toLong() * peso; n += peso
        }
        if (n == 0L) return C.a1
        val hsv = FloatArray(3)
        android.graphics.Color.RGBToHSV((r / n).toInt(), (g / n).toInt(), (bl / n).toInt(), hsv)
        hsv[1] = (hsv[1] * 1.5f).coerceIn(.25f, .85f)   // mais viva
        hsv[2] = hsv[2].coerceIn(.3f, .72f)             // nem apagada, nem clara demais
        return Color(android.graphics.Color.HSVToColor(hsv))
    }
}

/**
 * Fundo da página tingido pela capa do título em foco: luz colorida que nasce atrás da capa e se apaga
 * nas bordas, sem baixar imagem grande (só a cor). Nos temas com cenário não aparece, para não brigar com o tema.
 */
@Composable
fun FundoFoco(st: AppState) {
    if (Perf.lite || C.pal.img != 0 || C.pal.custom) return
    LaunchedEffect(st.fundoPedido) { delay(220); st.fundo = st.fundoPedido }
    val it = st.fundo ?: return
    val ctx = LocalContext.current
    CorCapa.rev.let { }
    val alvo = CorCapa.de(ctx, it) ?: C.a1
    val cor by animateColorAsState(alvo, tween(700), label = "cor")
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().background(Brush.radialGradient(
            listOf(cor.copy(alpha = .40f), cor.copy(alpha = .16f), Color.Transparent),
            center = androidx.compose.ui.geometry.Offset(260f, 420f), radius = 900f)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            listOf(cor.copy(alpha = .14f), Color.Transparent, C.bg.copy(alpha = .45f)))))
    }
}

/** Humor da resposta da assistente: decide a expressão. */
const val HUMOR_NEUTRO = 0   // resposta comum: sorriso
const val HUMOR_OK = 1       // diagnóstico sem nada de errado: gargalhada
const val HUMOR_ERRO = 2     // diagnóstico com problema: rosto sereno (parte1)
const val HUMOR_PENSANDO = 3 // verificando, medindo, baixando: olhos fechados e piscadas até a resposta chegar

/**
 * Assistente IA (elfa) com as 5 partes, na ordem dos nomes enviados; cada troca segura no mínimo 1 segundo:
 * parte1 rosto sereno · parte2 sorriso · parte3 piscadela · parte4 gargalhada · parte5 sorriso.
 * Fora da conversa: parada na parte1. Na conversa: alterna parte2 e parte3.
 * A cada resposta: sorriso (parte5); se o diagnóstico deu tudo certo, gargalhada (parte4) entre dois sorrisos;
 * se deu erro, volta para a parte1 e fica assim até a próxima resposta; enquanto verifica algo, alterna
 * olhos fechados e piscada (está "pensando") até a resposta chegar.
 */
@Composable
fun AvatarIA(altura: androidx.compose.ui.unit.Dp, conversando: Boolean = false, respostas: Int = 0, humor: Int = HUMOR_NEUTRO) {
    val partes = remember { listOf(R.drawable.ia_parte1_olhos_fechados, R.drawable.ia_parte2_olhos_abertos, R.drawable.ia_parte3_olhos_piscando, R.drawable.ia_parte4_sorriso_natural, R.drawable.ia_parte5_olhos_abertos) }
    var parte by remember { mutableIntStateOf(0) }
    LaunchedEffect(conversando, respostas, humor) {
        if (!conversando) { parte = 0; return@LaunchedEffect }
        if (respostas > 0) when (humor) {
            HUMOR_ERRO -> { parte = 0; return@LaunchedEffect }                 // erro: rosto sereno até a próxima resposta
            HUMOR_PENSANDO -> while (true) { parte = 0; delay(1400); parte = 2; delay(1000) }   // pensando até a resposta
            HUMOR_OK -> { parte = 4; delay(1000); parte = 3; delay(1000); parte = 4; delay(1000) }
            else -> { parte = 4; delay(2000) }
        }
        // resto da conversa: sorriso e piscadela, sempre com 1 s no mínimo em cada quadro
        while (true) { parte = 1; delay(kotlin.random.Random.nextLong(2000, 4000)); parte = 2; delay(1000) }
    }
    val resp = if (Perf.lite) 0f else {
        val inf = androidx.compose.animation.core.rememberInfiniteTransition(label = "resp")
        inf.animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(3200), androidx.compose.animation.core.RepeatMode.Reverse), label = "r").value
    }
    Box(Modifier.height(altura).width(altura * .711f).graphicsLayer { translationY = -3f * density * resp; val k = 1f + .012f * resp; scaleX = k; scaleY = k }) {
        androidx.compose.animation.Crossfade(parte, animationSpec = tween(260), label = "expressao") { p ->
            androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(partes[p]), null, Modifier.fillMaxSize())
        }
    }
}


/**
 * Painel que rola com as setas do controle: se não houver mais nada para focar para baixo (ou para cima),
 * a seta rola o texto em vez de deixar o painel parado ou mandar o foco para outro lugar.
 */
@OptIn(ExperimentalComposeUiApi::class)
fun Modifier.rolarComSetas(scroll: androidx.compose.foundation.ScrollState, scope: CoroutineScope): Modifier = this.focusProperties {
    exit = { dir ->
        when (dir) {
            FocusDirection.Down -> if (scroll.value < scroll.maxValue) { scope.launch { scroll.animateScrollBy(260f) }; FocusRequester.Cancel } else FocusRequester.Default
            FocusDirection.Up -> if (scroll.value > 0) { scope.launch { scroll.animateScrollBy(-260f) }; FocusRequester.Cancel } else FocusRequester.Default
            else -> FocusRequester.Default
        }
    }
}

/** Camada de proteção atrás de uma tela por cima (cadastro, atualização): segura todo toque fora dos blocos,
 *  para não cair nas abas de baixo (Início, Notícias…). Não pega o foco do controle. Para sair: voltar. */
fun Modifier.seguraToques(): Modifier = this.pointerInput(Unit) {
    awaitPointerEventScope { while (true) { awaitPointerEvent().changes.forEach { it.consume() } } }
}

/** Conteúdo infantil (aba Infantil): o cartão mostra só o nome e o ano, e a tela do título um resumo curto. */
fun infantil(it: Item) = "infantil" in it.tabs
