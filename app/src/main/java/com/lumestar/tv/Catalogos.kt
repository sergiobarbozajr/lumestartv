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
import androidx.compose.foundation.verticalScroll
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
        "+SBT" to Regex("\\+ ?sbt\\b|\\bsbt ?\\+|\\bsbt\\b"),
    )
    val NOMES: List<String> get() = REGRAS.keys.toList()
    /** Filtro para o que não foi identificado em nenhum serviço. */
    const val OUTROS = "Outros"

    private val cache = java.util.concurrent.ConcurrentHashMap<String, String>()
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
        // a categoria da lista diz o serviço: ela manda (ex.: "+SBT" não aparece no filtro Netflix só porque o TMDB
        // diz que o título também está na Netflix); o TMDB só completa o que a lista não identificou
        if (g.isNotEmpty()) return setOf(g)
        return t?.toSet() ?: emptySet()
    }

    /** Pede ao TMDB os serviços dos títulos da aba que ainda não se sabe (aos poucos, sem travar). */
    fun preparar(tab: String, limite: Int = 600) {
        var n = 0
        for ((_, l) in Catalog.rows(tab)) for (i in l) { if (n >= limite) return; if (i.kind != LIVE && !Tmdb.naoAchou(i) && Tmdb.servicos(i, buscar = true) == null) n++ }
    }

    private val presCache = java.util.concurrent.ConcurrentHashMap<String, List<Pair<String, Int>>>()
    private fun chavePres(tab: String) = tab + "|" + Catalog.rev + "|" + Store.adultOpen
    /** Contagem do filtro já pronta (sem calcular nada); null = ainda não calculada. */
    fun presentesProntos(tab: String) = presCache[chavePres(tab)]

    /** Serviços que aparecem nesta aba, com quantos títulos cada um tem, e por fim "Outros" (sem origem identificada). */
    fun presentes(tab: String): List<Pair<String, Int>> = presentesCalc(tab).also { presCache[chavePres(tab)] = it }

    private fun presentesCalc(tab: String): List<Pair<String, Int>> {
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

/** Ao escolher um serviço na aba Streaming: assinatura externa (app oficial) ou acesso interno (o que já está na lista). */
@Composable
fun StreamingEscolha(st: AppState, a: TvApp) {
    val ctx = LocalContext.current
    val primeiro = remember { FocusRequester() }
    val n = remember(Catalog.rev, Tmdb.rev / 20) { Catalogos.total(a.name) }
    LaunchedEffect(Unit) { delay(60); try { primeiro.requestFocus() } catch (e: Exception) {} }
    Box(Modifier.fillMaxSize().background(Color(0xBF02040C)), contentAlignment = Alignment.Center) {
        Column(
            Modifier.width(480.dp).clip(RoundedCornerShape(20.dp)).vidro(RoundedCornerShape(20.dp), borda = C.line).padding(26.dp).focusGroup(),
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


/** Um quadro da fita: cartela do serviço (item = null) ou um título dele. */
private class Quadro(val serv: String, val item: Item?, val n: Int = 0)

/** Lupa: atalho para a aba Pesquisa, já com o campo de busca em foco. */
@Composable
fun BotaoLupa(st: AppState, locked: Boolean) {
    var f by remember { mutableStateOf(false) }
    Box(
        Modifier.size(32.dp).graphicsLayer { val k = if (f) 1.08f else 1f; scaleX = k; scaleY = k }
            .clip(RoundedCornerShape(30.dp)).background(if (f) C.fg else Color.Transparent)
            .border(1.dp, if (f) C.fg else C.line, RoundedCornerShape(30.dp))
            .focusProperties { canFocus = !locked }
            .onFocusChanged { val x = it.isFocused; if (x && !f) { Sfx.tick(); android.util.Log.i("LumeStar", "foco: lupa") }; f = x }
            .clickable(remember { MutableInteractionSource() }, null) { Sfx.ok(); st.focarBusca = true; st.page = "pesquisa" },
        contentAlignment = Alignment.Center
    ) { Icon("search", if (f) Color(0xFF050816) else C.muted, 16.dp) }
}

/**
 * Barra do catálogo, igual em todas as abas com filtro: [CATÁLOGO] [▾ bloquinho].
 * OK no bloquinho abre a lista de streamings (Todos, os encontrados e Outros). Escolhido um streaming,
 * logo abaixo aparece a cartela dele e, ao lado, os títulos identificados como dele.
 * A altura da barra é fixa: navegar por ela não mexe a tela. A lupa fica na linha de contagem de cada aba.
 */
@Composable
fun BarraCatalogo(st: AppState, tab: String, atual: String, locked: Boolean, itens: List<Item>? = null, onPick: (String) -> Unit) {
    // contagens e títulos do filtro montados em segundo plano e atualizados só com o controle parado:
    // antes eram refeitos na linha da tela a cada lote de respostas do TMDB, e a fita e as fileiras "tremiam"
    val ocioso: suspend () -> Unit = { kotlinx.coroutines.delay(20_000); while (android.os.SystemClock.uptimeMillis() - Thumbs.ultimaTecla < 4000) kotlinx.coroutines.delay(1000) }
    LaunchedEffect(tab, Catalog.rev) {
        while (true) { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { try { if (itens == null) Catalogos.preparar(tab) else Catalogos.prepararLista(itens) } catch (e: Throwable) {} }; ocioso() }
    }
    val pres by androidx.compose.runtime.produceState((if (itens == null) Catalogos.presentesProntos(tab) ?: Catalogos.presentes(tab) else Catalogos.presentesDe(itens)), Catalog.rev, Store.adultOpen, tab, itens) {
        while (true) {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { try { if (itens == null) Catalogos.presentes(tab) else Catalogos.presentesDe(itens) } catch (e: Throwable) { null } }?.let { value = it }
            ocioso()
        }
    }
    // o streaming escolhido sumiu da lista (outra conta, lista trocada): volta para Todos
    LaunchedEffect(pres, atual) { if (atual.isNotEmpty() && pres.isNotEmpty() && pres.none { it.first == atual }) onPick("") }
    Column(Modifier.padding(start = 28.dp, end = 28.dp, top = 8.dp)) {
        // a linha tem sempre a mesma altura (aparecer depois empurrava as fileiras)
        Row(Modifier.fillMaxWidth().height(36.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            T("CATÁLOGO", 11, C.a1, FontWeight.Bold)
            if (pres.isNotEmpty()) SeletorCatalogo(atual, pres, locked, onPick) else T("identificando…", 11, C.dim)
        }
        if (atual.isNotEmpty()) {
            val n = pres.firstOrNull { it.first == atual }?.second ?: 0
            val titulos by androidx.compose.runtime.produceState(emptyList<Item>(), atual, tab, itens, Catalog.rev) {
                value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                    try {
                        if (itens == null) Catalogos.rows(tab, atual).flatMap { it.second }.distinctBy { it.id }.sortedBy { it.nt }
                        else itens.filter { if (atual == Catalogos.OUTROS) Catalogos.servicos(it).isEmpty() else atual in Catalogos.servicos(it) }
                    } catch (e: Throwable) { emptyList() }
                }
            }
            FitaServico(st, tab, atual, n, titulos, locked, onPick)
        }
    }
}

/** O bloquinho ao lado de CATÁLOGO: mostra o filtro atual e, com OK, abre a escolha. */
@Composable
private fun SeletorCatalogo(atual: String, pres: List<Pair<String, Int>>, locked: Boolean, onPick: (String) -> Unit) {
    var aberto by remember { mutableStateOf(false) }
    val volta = remember { FocusRequester() }
    val total = pres.sumOf { it.second }
    val rotulo = if (atual.isEmpty()) "Todos · $total" else "$atual · ${pres.firstOrNull { it.first == atual }?.second ?: 0}"
    Box(Modifier.focusRequester(volta)) {
        Chip("▾  $rotulo", atual.isNotEmpty(), locked) { aberto = true; android.util.Log.i("LumeStar", "filtro: aberto") }
        if (aberto) {
            val dy = with(androidx.compose.ui.platform.LocalDensity.current) { 40.dp.roundToPx() }
            val fechar = { aberto = false; try { volta.requestFocus() } catch (e: Exception) {} }
            androidx.compose.ui.window.Popup(
                offset = androidx.compose.ui.unit.IntOffset(0, dy), onDismissRequest = { fechar() },
                properties = androidx.compose.ui.window.PopupProperties(focusable = true)
            ) {
                val primeiro = remember { FocusRequester() }
                LaunchedEffect(Unit) { delay(60); try { primeiro.requestFocus() } catch (e: Exception) {} }
                Column(
                    Modifier.width(280.dp).heightIn(max = 340.dp).clip(RoundedCornerShape(14.dp)).vidro(RoundedCornerShape(14.dp), borda = Color.Transparent)
                        .border(1.dp, C.line, RoundedCornerShape(14.dp)).padding(8.dp)
                        .verticalScroll(androidx.compose.foundation.rememberScrollState()).focusGroup(),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    T("ESCOLHA O CATÁLOGO", 10, C.a1, FontWeight.Bold, modifier = Modifier.padding(start = 8.dp, top = 4.dp, bottom = 4.dp))
                    val ops = listOf("" to total) + pres
                    ops.forEach { (s, n) ->
                        val ehAtual = s == atual
                        OpcaoCatalogo(s.ifEmpty { "Todos" }, n, ehAtual, if (ehAtual) Modifier.focusRequester(primeiro) else Modifier) {
                            fechar(); if (!ehAtual) onPick(s); android.util.Log.i("LumeStar", "filtro: escolhido ${s.ifEmpty { "Todos" }}")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OpcaoCatalogo(nome: String, n: Int, marcado: Boolean, modifier: Modifier, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    Row(
        modifier.fillMaxWidth().height(36.dp).clip(RoundedCornerShape(10.dp)).background(if (f) C.fg else if (marcado) C.a1.copy(alpha = .16f) else Color.Transparent)
            .onFocusChanged { val x = it.isFocused; if (x && !f) { Sfx.tick(); android.util.Log.i("LumeStar", "foco: filtro $nome") }; f = x }
            .clickable(remember { MutableInteractionSource() }, null) { Sfx.ok(); onClick() }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        T(if (marcado) "✓" else "", 12, if (f) Color(0xFF050816) else C.ok, FontWeight.Bold, modifier = Modifier.width(18.dp))
        T(nome, 13, if (f) Color(0xFF050816) else C.fg, FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1)
        T("$n", 11, if (f) Color(0xFF050816) else C.dim, FontWeight.SemiBold)
    }
}

/** Cartela do streaming escolhido e, ao lado, os títulos dele. OK na cartela limpa o filtro (volta para Todos). */
@Composable
private fun FitaServico(st: AppState, tab: String, serv: String, n: Int, titulos: List<Item>, locked: Boolean, onPick: (String) -> Unit) {
    val quadros = remember(serv, titulos) { listOf(Quadro(serv, null, n)) + titulos.map { Quadro(serv, it) } }
    var focoI by remember(quadros) { mutableIntStateOf(-1) }
    val e = estiloDoServico(serv, tab)
    T(if (serv == Catalogos.OUTROS) "Sem streaming identificado · OK na cartela mostra todos" else "$serv · OK na cartela mostra todos", 11, C.muted,
        modifier = Modifier.padding(top = 2.dp, bottom = 4.dp))
    LazyRow(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)),
        contentPadding = PaddingValues(horizontal = 0.dp), horizontalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        itemsIndexed(quadros, key = { _, q -> q.serv + "|" + (q.item?.id ?: "abre") }) { i, q ->
            QuadroFita(st, q, serv, locked, e, dist = if (focoI >= 0) i - focoI else null,
                aoFocar = { on -> if (on) focoI = i else if (focoI == i) focoI = -1 }, onPick = onPick)
        }
    }
}

@Composable
private fun QuadroFita(st: AppState, q: Quadro, atual: String, locked: Boolean, e: EstiloFita, dist: Int?, aoFocar: (Boolean) -> Unit, onPick: (String) -> Unit) {
    var f by remember { mutableStateOf(false) }
    val meuFoco = remember { FocusRequester() }
    val mola = spring<Float>(dampingRatio = 1f, stiffness = Spring.StiffnessMedium)   // sem balanço (a fita "tremia")
    val escala by animateFloatAsState(if (f) 1.06f else 1f,
        if (f) mola else spring(dampingRatio = 1f, stiffness = Spring.StiffnessMediumLow), label = "q")
    val larg = if (q.item == null) 150.dp else 84.dp
    Column(
        Modifier.width(larg + 10.dp).background(e.fundo)
            .drawBehind { molduraFita(e, (q.serv + (q.item?.id ?: "")).hashCode()) }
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
                .border(if (f) 2.dp else 1.dp, if (f) e.realce else e.realce.copy(alpha = .2f), RoundedCornerShape(4.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (q.item == null) {
                // cartela do serviço, no estilo da aba
                Column(Modifier.fillMaxSize().background(Brush.radialGradient(e.cartela)).padding(8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    if (q.serv != Catalogos.OUTROS) Box(Modifier.padding(bottom = 4.dp)) { Icon(e.icone, if (f) e.realce else e.realce.copy(alpha = .75f), 20.dp) }
                    BasicText(q.serv.uppercase(), style = TextStyle(fontFamily = if (e.serifa) FontFamily.Serif else F.body, fontSize = 15.sp, letterSpacing = 2.sp, color = if (f) e.realce else e.realce.copy(alpha = .9f), fontWeight = FontWeight.Bold), maxLines = 2)
                    Box(Modifier.padding(vertical = 5.dp).width(60.dp).height(1.dp).background(e.realce.copy(alpha = .5f)))
                    BasicText("${q.n} títulos", style = TextStyle(fontFamily = if (e.serifa) FontFamily.Serif else F.body, fontSize = 10.sp, color = e.realce.copy(alpha = .75f)))
                    BasicText("● filtrando", style = TextStyle(fontSize = 9.sp, color = C.ok, fontWeight = FontWeight.Bold), modifier = Modifier.padding(top = 4.dp))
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
                    // com um título em foco: dele em diante, cores vivas; os que ficaram para trás, apagados
                    colorFilter = when {
                        f -> null
                        dist != null && dist < 0 -> ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(.2f) })
                        dist != null -> ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(1.3f) })
                        else -> null
                    }
                )
                else BasicText(Tmdb.title(it), style = TextStyle(fontSize = 10.sp, color = Color.White, fontWeight = FontWeight.Bold), modifier = Modifier.padding(6.dp), maxLines = 4)
                if (!f && dist != null && dist < 0) Box(Modifier.fillMaxSize().background(Color(0x66050816)))
            }
        }
    }
}


// ---------------- molduras da fita por aba ----------------
/**
 * Visual da fita conforme a categoria. Só Filmes tem o filme antigo (furos, sépia); as outras abas têm
 * uma moldura simples e sofisticada: dois filetes finos na cor da categoria, cartela no mesmo tom.
 */
class EstiloFita(val tipo: Int, val fundo: Color, val realce: Color, val cartela: List<Color>, val icone: String, val serifa: Boolean, val antigo: Boolean)

const val ESTILO_FILME = 0       // filme antigo: furos em cima e embaixo (só Filmes)
const val ESTILO_LANCAMENTO = 1  // noite de estreia: estrelinhas douradas espaçadas
const val ESTILO_FILETE = 2      // filetes finos na cor da categoria

private val FILME = Color(0xFF0D0B08)
private val FURO = Color(0xFF2B2620)
private val CREME = Color(0xFFE8DCC0)
private val NOITE = Color(0xFF0B0A1E)
private val OURO = Color(0xFFFFD166)

/** Cor de cada categoria (a mesma da cartela e dos filetes). */
private fun corDaAba(tab: String): Color = when (tab) {
    "series" -> Color(0xFFB48CFF); "novelas" -> Color(0xFFFF8FB1); "infantil" -> Color(0xFFFFD166)
    "documentarios" -> Color(0xFF5ED6C8); "esportes" -> Color(0xFF52D6A8); "noticias" -> Color(0xFF5AA8FF)
    "aovivo" -> Color(0xFFFF6F8E); else -> Color(0xFF5AA8FF)
}

/** Cor de cada streaming (a fita do escolhido fica no tom dele, em todas as abas). */
fun corDoServico(serv: String): Color? = when (serv) {
    "Netflix" -> Color(0xFFE5303A); "Prime Video" -> Color(0xFF29B6F6); "Disney+" -> Color(0xFF4F7DFF)
    "Max" -> Color(0xFF9E7BFF); "Globoplay" -> Color(0xFFFF6A4D); "Apple TV" -> Color(0xFFD5D9E0)
    "Paramount+" -> Color(0xFF3D8BFF); "Star+" -> Color(0xFFC8F25A); "Crunchyroll" -> Color(0xFFFF8A3D)
    "+SBT" -> Color(0xFF2E7BFF)
    "Pluto TV" -> Color(0xFFFFE14D); "Discovery+" -> Color(0xFF4DA3FF); "Universal+" -> Color(0xFF7FB2FF)
    else -> null
}

/** Fita do streaming escolhido: moldura de filetes finos no tom da marca (Outros fica na cor da aba). */
fun estiloDoServico(serv: String, tab: String): EstiloFita {
    val c = corDoServico(serv) ?: return estiloDa(tab).let { if (it.tipo == ESTILO_FILETE) it else EstiloFita(ESTILO_FILETE, Color(0xFF0A0D1E), corDaAba(tab), listOf(corDaAba(tab).copy(alpha = .22f), Color(0xFF0A0D1E)), "telaplay", serifa = false, antigo = false) }
    val fundo = Color(0xFF080A16)
    return EstiloFita(ESTILO_FILETE, fundo, c, listOf(c.copy(alpha = .26f), fundo), if (tab == "lancamentos") "estrela" else "telaplay", serifa = false, antigo = false)
}

fun estiloDa(tab: String): EstiloFita = when (tab) {
    "filmes" -> EstiloFita(ESTILO_FILME, FILME, CREME, listOf(Color(0xFF2A2418), Color(0xFF0A0806)), "telaplay", serifa = true, antigo = true)
    "lancamentos" -> EstiloFita(ESTILO_LANCAMENTO, NOITE, OURO, listOf(Color(0xFF2A2440), Color(0xFF0B0A1E)), "estrela", serifa = false, antigo = false)
    else -> { val c = corDaAba(tab); EstiloFita(ESTILO_FILETE, Color(0xFF0A0D1E), c, listOf(c.copy(alpha = .22f), Color(0xFF0A0D1E)), "telaplay", serifa = false, antigo = false) }
}

/** Desenha a borda de cima e de baixo do quadro conforme o estilo (anda junto com a fita). */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.molduraFita(e: EstiloFita, semente: Int) {
    when (e.tipo) {
        ESTILO_FILETE -> {
            // dois filetes contínuos em cima e embaixo: o de fora mais forte, o de dentro bem fino
            val c = e.realce
            for ((y, a, w) in listOf(Triple(5.dp.toPx(), .55f, 1.5f), Triple(8.dp.toPx(), .25f, 1f),
                Triple(size.height - 5.dp.toPx(), .55f, 1.5f), Triple(size.height - 8.dp.toPx(), .25f, 1f))) {
                drawLine(c.copy(alpha = a), androidx.compose.ui.geometry.Offset(0f, y), androidx.compose.ui.geometry.Offset(size.width, y), strokeWidth = w.dp.toPx() / 1.5f)
            }
        }
        ESTILO_LANCAMENTO -> {
            // estrelinhas douradas espaçadas e um filete fino (noite de estreia)
            val r = java.util.Random(semente.toLong())
            for (y0 in listOf(6.dp.toPx(), size.height - 6.dp.toPx())) {
                drawLine(OURO.copy(alpha = .25f), androidx.compose.ui.geometry.Offset(0f, y0), androidx.compose.ui.geometry.Offset(size.width, y0), strokeWidth = 1f)
                var x = 8.dp.toPx() + r.nextInt(10).dp.toPx()
                while (x < size.width - 6.dp.toPx()) {
                    val ro = 3.2.dp.toPx(); val ri = ro * .45f
                    val p = androidx.compose.ui.graphics.Path()
                    for (k in 0 until 10) {
                        val a = -Math.PI.toFloat() / 2 + k * Math.PI.toFloat() / 5; val rr = if (k % 2 == 0) ro else ri
                        val px = x + kotlin.math.cos(a) * rr; val py = y0 + kotlin.math.sin(a) * rr
                        if (k == 0) p.moveTo(px, py) else p.lineTo(px, py)
                    }
                    p.close(); drawPath(p, OURO.copy(alpha = .85f))
                    x += 26.dp.toPx() + r.nextInt(14).dp.toPx()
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
