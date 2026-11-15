package com.lumestar.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.BasicText
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlin.math.abs

/**
 * Catálogos: separa o que já está na lista do usuário pelo nome do serviço que aparece na categoria
 * (ex.: categoria "Filmes | Netflix"). É só um filtro sobre a lista que o usuário colocou; o app não traz conteúdo.
 */
object Catalogos {
    private val REGRAS = linkedMapOf(
        "Netflix" to Regex("\\bnetflix\\b"),
        "Prime Video" to Regex("\\b(prime video|amazon prime|amazon)\\b"),
        "Disney+" to Regex("\\bdisney\\b"),
        "Max" to Regex("\\b(hbo|hbo max|max)\\b"),
        "Globoplay" to Regex("\\bgloboplay|globo play\\b"),
        "Apple TV" to Regex("\\bapple( tv)?\\b"),
        "Paramount+" to Regex("\\bparamount\\b"),
        "Star+" to Regex("\\bstar ?\\+|\\bstar plus\\b"),
        "Crunchyroll" to Regex("\\bcrunchyroll\\b"),
        "Pluto TV" to Regex("\\bpluto\\b"),
        "Discovery+" to Regex("\\bdiscovery ?\\+|discovery plus\\b"),
        "Universal+" to Regex("\\buniversal ?\\+|universal plus\\b"),
    )
    val NOMES: List<String> get() = REGRAS.keys.toList()
    /** Filtro para o que não foi identificado em nenhum serviço. */
    const val OUTROS = "Outros"

    private val cache = HashMap<String, String>()
    private var cacheRev = -1
    /** Serviço citado na categoria do item, ou "" quando não há. */
    fun de(i: Item): String {
        if (cacheRev != Catalog.rev) { cache.clear(); cacheRev = Catalog.rev }
        return cache.getOrPut(i.group) { val g = norm(i.group); REGRAS.entries.firstOrNull { it.value.containsMatchIn(g) }?.key ?: "" }
    }

    /** Serviços do título: o citado na categoria da lista e, para filme e série, os do TMDB (onde está no Brasil). */
    fun servicos(i: Item): Set<String> {
        val g = de(i)
        val t = if (i.kind == LIVE) null else Tmdb.servicos(i)
        if (t.isNullOrEmpty()) return if (g.isEmpty()) emptySet() else setOf(g)
        return if (g.isEmpty()) t.toSet() else t.toSet() + g
    }

    /** Pede ao TMDB os serviços dos títulos da aba que ainda não se sabe (aos poucos, sem travar). */
    fun preparar(tab: String, limite: Int = 600) {
        var n = 0
        for ((_, l) in Catalog.rows(tab)) for (i in l) { if (n >= limite) return; if (i.kind != LIVE && !Tmdb.naoAchou(i) && Tmdb.servicos(i, buscar = true) == null) n++ }
    }

    /** Serviços que aparecem nesta aba, com quantos títulos cada um tem, e por fim "Outros" (sem origem identificada). */
    fun presentes(tab: String): List<Pair<String, Int>> {
        val c = HashMap<String, Int>(); var outros = 0
        Catalog.rows(tab).forEach { (_, l) -> l.forEach {
            val ss = servicos(it)
            if (ss.isEmpty()) outros++ else for (s in ss) c[s] = (c[s] ?: 0) + 1
        } }
        val l = REGRAS.keys.mapNotNull { k -> c[k]?.let { k to it } }
        return if (outros > 0) l + (OUTROS to outros) else l
    }

    private fun bate(i: Item, servico: String) = if (servico == OUTROS) servicos(i).isEmpty() else servico in servicos(i)

    /** Fileiras da aba só com o serviço escolhido ("" = todos). */
    fun rows(tab: String, servico: String): List<Pair<String, List<Item>>> =
        if (servico.isEmpty()) Catalog.rows(tab)
        else Catalog.rows(tab).map { (g, l) -> g to l.filter { bate(it, servico) } }.filter { it.second.isNotEmpty() }

    /** Igual a [presentes], mas sobre uma lista pronta (ex.: os lançamentos). */
    fun presentesDe(itens: List<Item>): List<Pair<String, Int>> {
        val c = HashMap<String, Int>(); var outros = 0
        itens.forEach { val ss = servicos(it); if (ss.isEmpty()) outros++ else for (s in ss) c[s] = (c[s] ?: 0) + 1 }
        val l = REGRAS.keys.mapNotNull { k -> c[k]?.let { k to it } }
        return if (outros > 0) l + (OUTROS to outros) else l
    }

    fun amostraDe(itens: List<Item>, servico: String, n: Int = 8): List<Item> {
        val l = itens.filter { bate(it, servico) }
        return (l.filter { Tmdb.poster(it).isNotBlank() || it.logo.isNotBlank() } + l).distinctBy { it.id }.take(n)
    }

    /** Pede ao TMDB os serviços de uma lista pronta (aos poucos). */
    fun prepararLista(itens: List<Item>, limite: Int = 400) {
        var n = 0
        for (i in itens) { if (n >= limite) return; if (i.kind != LIVE && !Tmdb.naoAchou(i) && Tmdb.servicos(i, buscar = true) == null) n++ }
    }

    /** Nome da categoria sem o serviço (o serviço já aparece no filtro acima): "Filmes | Netflix" → "Filmes". */
    fun semServico(grupo: String): String {
        val partes = grupo.split('|', '/', '·', '-').map { it.trim() }.filter { it.isNotEmpty() }
        val fica = partes.filter { p -> val n = norm(p); REGRAS.values.none { rx -> rx.containsMatchIn(n) } }
        return (if (fica.isEmpty()) partes.lastOrNull() ?: grupo else fica.joinToString(" · ")).ifBlank { grupo }
    }

    /** Catálogo escolhido num bloco só (sem separar por categoria). O título não muda com a contagem: o cartão em foco não some. */
    fun bloco(tab: String, servico: String): List<Pair<String, List<Item>>> {
        val l = rows(tab, servico).flatMap { it.second }.distinctBy { it.id }.sortedBy { it.nt }
        return if (l.isEmpty()) emptyList() else listOf((if (servico == OUTROS) "Sem streaming identificado" else servico) to l)
    }

    /** Fileiras por gênero, sem repetir o nome do serviço no título (o filtro acima já diz qual é). */
    fun generos(tab: String, servico: String): List<Pair<String, List<Item>>> {
        val junta = LinkedHashMap<String, ArrayList<Item>>()
        rows(tab, servico).forEach { (g, l) -> junta.getOrPut(semServico(g)) { ArrayList() }.addAll(l) }
        return junta.entries.map { it.key to it.value.distinctBy { x -> x.id } }
    }

    /** Alguns títulos do serviço para passar na fita (os com capa primeiro). */
    fun amostra(tab: String, servico: String, n: Int = 8): List<Item> {
        val l = rows(tab, servico).flatMap { it.second }.distinctBy { it.id }
        return (l.filter { Tmdb.poster(it).isNotBlank() || it.logo.isNotBlank() } + l).distinctBy { it.id }.take(n)
    }

    /** Tudo do serviço na lista, separado por categoria (filmes, séries, canais…). */
    fun tudo(servico: String): List<Pair<String, List<Item>>> =
        listOf("filmes", "series", "novelas", "infantil", "documentarios", "esportes", "aovivo").flatMap { t ->
            rows(t, servico).map { (g, l) -> (TAB_NAMES[t] ?: t) + " · " + g to l }
        }.distinctBy { it.first }

    fun total(servico: String) = tudo(servico).sumOf { it.second.size }
}

/** Filtro por catálogo no topo de Filmes, Séries etc. Só aparece quando a lista tem categorias com nome de serviço. */
@Composable
fun FiltroCatalogo(tab: String, atual: String, locked: Boolean, onPick: (String) -> Unit) {
    // a cada ~20 respostas do TMDB pede o próximo lote (até 600 títulos sem resposta por vez)
    LaunchedEffect(tab, Catalog.rev, Tmdb.rev / 20) { try { Catalogos.preparar(tab) } catch (e: Throwable) {} }
    val pres = remember(Catalog.rev, Store.adultOpen, tab, Tmdb.rev / 20) { Catalogos.presentes(tab) }
    if (pres.isEmpty()) return
    Row(Modifier.padding(start = 28.dp, top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        T("Catálogo", 12, C.muted, FontWeight.SemiBold)
        Chip("Todos", atual.isEmpty(), locked) { onPick("") }
        pres.forEach { (s, n) -> Chip("$s · $n", atual == s, locked) { onPick(s) } }
    }
}

/** Ao escolher um serviço na aba Streaming: assinatura externa (app oficial) ou acesso interno (o que já está na lista). */
@Composable
fun StreamingEscolha(st: AppState, a: TvApp) {
    val ctx = LocalContext.current
    val primeiro = remember { FocusRequester() }
    val n = remember(Catalog.rev, Tmdb.rev / 20) { Catalogos.total(a.name) }
    LaunchedEffect(Unit) { delay(60); try { primeiro.requestFocus() } catch (e: Exception) {} }
    Box(Modifier.fillMaxSize().background(Color(0xBF02040C)), contentAlignment = Alignment.Center) {
        Column(
            Modifier.width(480.dp).clip(RoundedCornerShape(20.dp)).background(C.panel).border(1.dp, C.line, RoundedCornerShape(20.dp)).padding(26.dp).focusGroup(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            T("STREAMING", 11, C.a1, FontWeight.Bold)
            T(a.name, 22, C.fg, FontWeight.ExtraBold)
            Box(Modifier.focusRequester(primeiro)) {
                Btn("▶ Assinatura externa · abrir o app oficial", locked = false, primary = true) { st.streamApp = null; openApp(ctx, st, a) }
            }
            T("Usa a sua conta no app oficial do serviço, instalado na TV.", 12, C.muted)
            if (n > 0) {
                Btn("☰ Acesso interno · $n títulos da sua lista", locked = false) { st.streamApp = null; st.catalogo = a.name }
                T("Mostra só o que já está nas suas listas, nas categorias com \"${a.name}\" no nome, separado por categoria.", 12, C.muted, lineHeight = 17)
            } else T("Acesso interno: nenhuma categoria das suas listas tem \"${a.name}\" no nome.", 12, C.dim, lineHeight = 17)
            Btn("‹ Voltar", locked = false) { st.streamApp = null; st.voltarParaCartao() }
        }
    }
}

/** Página do acesso interno de um serviço: tudo dele na lista, por categoria. */
@Composable
fun CatalogoPage(st: AppState, servico: String, locked: Boolean) {
    androidx.activity.compose.BackHandler(enabled = !locked) { st.catalogo = null; st.refocus++ }
    TabPage(st, "catalogo", servico, "O que está nas suas listas com \"$servico\" na categoria.", locked, hero = false,
        rowsKey = servico, rowsOf = { Catalogos.tudo(servico) },
        top = { Row(Modifier.padding(start = 28.dp, top = 6.dp)) { Btn("‹ Voltar para Streaming", locked = locked) { st.catalogo = null; st.refocus++ } } })
}


/** Um quadro da fita: abertura do serviço (item = null) ou um título dele. */
private class Quadro(val serv: String, val item: Item?, val n: Int = 0)

/**
 * Fita de catálogos, como um rolo de filme antigo: um bloco só, com os serviços em sequência
 * ([Todos] [Netflix] títulos… [Prime Video] títulos…). Ao andar pela fita, o nome do serviço passa no topo.
 * OK no quadro do serviço filtra a página (de novo = Todos); OK num título abre o título.
 */
@Composable
fun FitaCatalogo(st: AppState, tab: String, atual: String, locked: Boolean, itens: List<Item>? = null, onPick: (String) -> Unit) {
    LaunchedEffect(tab, Catalog.rev, Tmdb.rev / 20) { try { if (itens == null) Catalogos.preparar(tab) else Catalogos.prepararLista(itens) } catch (e: Throwable) {} }
    val pres = remember(Catalog.rev, Store.adultOpen, tab, itens, Tmdb.rev / 20) { if (itens == null) Catalogos.presentes(tab) else Catalogos.presentesDe(itens) }
    if (pres.isEmpty()) return
    val quadros = remember(pres, tab, itens) {
        buildList {
            add(Quadro("", null, pres.sumOf { it.second }))
            pres.forEach { (s, n) ->
                add(Quadro(s, null, n))
                (if (itens == null) Catalogos.amostra(tab, s) else Catalogos.amostraDe(itens, s)).forEach { add(Quadro(s, it)) }
            }
        }
    }
    var passando by remember(tab) { mutableStateOf(atual) }
    var focoI by remember(quadros) { mutableIntStateOf(-1) }
    Column(Modifier.padding(start = 28.dp, top = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            T("🎞  CATÁLOGO", 11, C.a1, FontWeight.Bold)
            T(passando.ifEmpty { "Todos" }, 13, C.fg, FontWeight.ExtraBold)
            T(if (atual.isEmpty()) "· aperte OK num quadro para filtrar por streaming (ou Outros)" else "· filtrando $atual · OK de novo mostra todos", 11, C.muted)
        }
        LazyRow(
            Modifier.padding(top = 6.dp, end = 28.dp).fillMaxWidth().clip(RoundedCornerShape(8.dp)),
            contentPadding = PaddingValues(horizontal = 0.dp), horizontalArrangement = Arrangement.spacedBy(0.dp)
        ) {
            itemsIndexed(quadros, key = { _, q -> q.serv + "|" + (q.item?.id ?: "abre") }) { i, q ->
                QuadroFita(st, q, atual, locked, estilo = estiloDa(tab), dist = if (focoI >= 0) i - focoI else null,
                    aoFocar = { on -> if (on) { focoI = i; passando = q.serv } else if (focoI == i) focoI = -1 }, onPick = onPick)
            }
        }
    }
}

private val FILME = Color(0xFF0D0B08)
private val FURO = Color(0xFF2B2620)
private val CREME = Color(0xFFE8DCC0)

@Composable
private fun QuadroFita(st: AppState, q: Quadro, atual: String, locked: Boolean, estilo: Int, dist: Int?, aoFocar: (Boolean) -> Unit, onPick: (String) -> Unit) {
    var f by remember { mutableStateOf(false) }
    val meuFoco = remember { FocusRequester() }
    val mola = spring<Float>(dampingRatio = .6f, stiffness = Spring.StiffnessMediumLow)
    val escala by animateFloatAsState(if (f) 1.1f else if (dist != null && !Perf.lite) 1f - .03f * minOf(abs(dist), 3) else 1f, mola, label = "q")
    val larg = if (q.item == null) 150.dp else 84.dp
    Column(
        Modifier.width(larg + 10.dp).background(when (estilo) { ESTILO_LANCAMENTO -> NOITE; else -> FILME })
            .drawBehind { molduraFita(estilo, (q.serv + (q.item?.id ?: "")).hashCode()) }
            .padding(horizontal = 5.dp, vertical = 16.dp)
    ) {
        Box(
            Modifier.width(larg).height(118.dp).focusRequester(meuFoco)
                .graphicsLayer { scaleX = escala; scaleY = escala }
                .focusProperties { canFocus = !locked }
                .onFocusChanged { x -> val n = x.isFocused; if (n && !f) { Sfx.tick(); q.item?.let { st.mostrarFundo(it) } }; if (n != f) aoFocar(n); f = n }
                .clickable(remember { MutableInteractionSource() }, null) {
                    Sfx.ok()
                    if (q.item == null) onPick(if (atual == q.serv) "" else q.serv) else { st.voltarFoco = meuFoco; openItem(st, q.item) }
                }
                .clip(RoundedCornerShape(4.dp))
                .border(if (f) 2.dp else 1.dp, if (f) CREME else Color(0x33E8DCC0), RoundedCornerShape(4.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (q.item == null) {
                // abertura do serviço, como a cartela de um filme antigo
                val sel = atual == q.serv
                Column(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(Color(0xFF2A2418), Color(0xFF0A0806)))).padding(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    // ícone do quadro: tela com play para streaming, estrela nos lançamentos
                    if (q.serv.isNotEmpty() && q.serv != Catalogos.OUTROS) Box(Modifier.padding(bottom = 4.dp)) {
                        Icon(if (estilo == ESTILO_LANCAMENTO) "estrela" else "telaplay", if (sel || f) CREME else CREME.copy(alpha = .75f), 20.dp)
                    }
                    BasicText(q.serv.ifEmpty { "Todos" }.uppercase(), style = TextStyle(fontFamily = FontFamily.Serif, fontSize = 15.sp, letterSpacing = 2.sp, color = if (sel || f) CREME else CREME.copy(alpha = .8f), fontWeight = FontWeight.Bold), maxLines = 2)
                    Box(Modifier.padding(vertical = 5.dp).width(60.dp).height(1.dp).background(CREME.copy(alpha = .5f)))
                    BasicText("${q.n} títulos", style = TextStyle(fontFamily = FontFamily.Serif, fontSize = 10.sp, color = CREME.copy(alpha = .75f)))
                    if (sel) BasicText("● filtrando", style = TextStyle(fontSize = 9.sp, color = C.ok, fontWeight = FontWeight.Bold), modifier = Modifier.padding(top = 4.dp))
                }
            } else {
                val it = q.item
                val ctx = LocalContext.current
                Tmdb.rev.let { }
                val capa = Tmdb.poster(it).ifBlank { it.logo }
                Box(Modifier.fillMaxSize().background(coverBrush(it.title)))
                if (capa.isNotBlank()) AsyncImage(
                    model = remember(capa) { coil.request.ImageRequest.Builder(ctx).data(capa).size(168, 236).build() }, contentDescription = null,
                    contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize(),
                    // fora de foco, tom de filme antigo; em foco, cor de verdade
                    colorFilter = if (f) null else ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(.2f) })
                )
                else BasicText(Tmdb.title(it), style = TextStyle(fontSize = 10.sp, color = Color.White, fontWeight = FontWeight.Bold), modifier = Modifier.padding(6.dp), maxLines = 4)
                if (!f) Box(Modifier.fillMaxSize().background(Color(0x332A1A00)))
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Color(0xCC0A0806)).padding(horizontal = 4.dp, vertical = 2.dp)) {
                    BasicText(q.serv, style = TextStyle(fontSize = 8.sp, color = CREME, fontWeight = FontWeight.Bold), maxLines = 1)
                }
            }
        }
    }
}


// ---------------- molduras da fita por aba ----------------
const val ESTILO_FILME = 0       // filme antigo: furos em cima e embaixo (Filmes e demais)
const val ESTILO_LANCAMENTO = 1  // céu de festa: estrelas e fogos de artifício
const val ESTILO_SERIE = 2       // listras branco e vermelho

fun estiloDa(tab: String) = when (tab) { "lancamentos" -> ESTILO_LANCAMENTO; "series", "novelas" -> ESTILO_SERIE; else -> ESTILO_FILME }

private val NOITE = Color(0xFF0B0A1E)
private val VERMELHO = Color(0xFFD7263D)
private val BRANCO = Color(0xFFF4F1EA)

/** Desenha a borda de cima e de baixo do quadro conforme o estilo (anda junto com a fita). */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.molduraFita(estilo: Int, semente: Int) {
    val faixa = 12.dp.toPx()
    when (estilo) {
        ESTILO_SERIE -> {
            // listras diagonais branco/vermelho nas faixas de cima e de baixo
            val passo = 10.dp.toPx()
            for (y0 in listOf(0f, size.height - faixa)) {
                drawRect(BRANCO, androidx.compose.ui.geometry.Offset(0f, y0), androidx.compose.ui.geometry.Size(size.width, faixa))
                var x = -faixa
                while (x < size.width + faixa) {
                    val p = androidx.compose.ui.graphics.Path().apply {
                        moveTo(x, y0 + faixa); lineTo(x + passo / 2, y0 + faixa); lineTo(x + passo / 2 + faixa, y0); lineTo(x + faixa, y0); close()
                    }
                    drawPath(p, VERMELHO)
                    x += passo
                }
            }
        }
        ESTILO_LANCAMENTO -> {
            // faixas com estrelas e estouros de fogos (sempre os mesmos para o mesmo quadro)
            val r = java.util.Random(semente.toLong())
            val cores = listOf(Color(0xFFFFD166), Color(0xFFFF6FD8), Color(0xFF5AA8FF), Color(0xFF52D6A8), Color(0xFFFFFFFF))
            for (y0 in listOf(0f, size.height - faixa)) {
                var x = 6.dp.toPx()
                while (x < size.width - 4.dp.toPx()) {
                    val cy = y0 + faixa / 2; val c = cores[r.nextInt(cores.size)]
                    if (r.nextInt(3) == 0) {
                        // fogo: raios saindo do centro
                        val raio = faixa * .42f
                        for (k in 0 until 8) {
                            val a = k * Math.PI.toFloat() / 4
                            drawLine(c, androidx.compose.ui.geometry.Offset(x + kotlin.math.cos(a) * raio * .35f, cy + kotlin.math.sin(a) * raio * .35f),
                                androidx.compose.ui.geometry.Offset(x + kotlin.math.cos(a) * raio, cy + kotlin.math.sin(a) * raio), strokeWidth = 1.2f)
                        }
                    } else {
                        // estrela de 5 pontas
                        val ro = faixa * .38f; val ri = ro * .45f
                        val p = androidx.compose.ui.graphics.Path()
                        for (k in 0 until 10) {
                            val a = -Math.PI.toFloat() / 2 + k * Math.PI.toFloat() / 5; val rr = if (k % 2 == 0) ro else ri
                            val px = x + kotlin.math.cos(a) * rr; val py = cy + kotlin.math.sin(a) * rr
                            if (k == 0) p.moveTo(px, py) else p.lineTo(px, py)
                        }
                        p.close(); drawPath(p, c)
                    }
                    x += 9.dp.toPx() + r.nextInt(6).dp.toPx()
                }
            }
        }
        else -> {
            // furos do filme antigo
            val passo = 18.dp.toPx(); val w = 9.dp.toPx(); val h = 6.dp.toPx(); var x = 4.dp.toPx()
            while (x + w < size.width) {
                drawRoundRect(FURO, androidx.compose.ui.geometry.Offset(x, 4.dp.toPx()), androidx.compose.ui.geometry.Size(w, h), androidx.compose.ui.geometry.CornerRadius(2f, 2f))
                drawRoundRect(FURO, androidx.compose.ui.geometry.Offset(x, size.height - 4.dp.toPx() - h), androidx.compose.ui.geometry.Size(w, h), androidx.compose.ui.geometry.CornerRadius(2f, 2f))
                x += passo
            }
        }
    }
}
