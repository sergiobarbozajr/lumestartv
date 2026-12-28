package com.lumestar.tv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

val TAB_NAMES = mapOf(
    "aovivo" to "TV ao vivo", "filmes" to "Filmes", "series" to "Séries", "novelas" to "Novelas", "infantil" to "Infantil",
    "documentarios" to "Documentários", "esportes" to "Esportes", "noticias" to "Notícias", "musicas" to "Músicas"
)

/** Item do catálogo a partir de uma chave de progresso/visto (episódio aponta para a série). */
fun itemFor(key: String): Item? = Catalog.byId[key] ?: if (key.contains(":e")) Catalog.byId[key.substringBeforeLast(":e")] else null

@Composable
private fun Head(title: String, desc: String) {
    // a aba já tem o nome na faixa de cima: não repete o título, só a explicação
    val faixa = LocalNaAba.current?.let { temTitulo(it) } == true
    Column(Modifier.padding(start = 28.dp, top = if (faixa) 16.dp else 56.dp, bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        if (!faixa) T(title, 28, C.fg, FontWeight.ExtraBold)
        if (desc.isNotBlank()) T(desc, 13, C.muted, lineHeight = 19, modifier = Modifier.width(620.dp))
    }
}

@Composable
private fun Loading() {
    if (Catalog.loading) Box(Modifier.padding(start = 28.dp, top = 8.dp).clip(RoundedCornerShape(20.dp)).background(C.bg.copy(alpha = .8f)).padding(horizontal = 14.dp, vertical = 4.dp)) {
        Carregando(Espera.TV, Catalog.status, lado = 24.dp, deitado = true, atraso = 0)
    }
}

// ---------------- Início ----------------
@Composable
fun HomePage(st: AppState, locked: Boolean) {
    val rev = Catalog.rev; val srev = Store.rev
    val news = NewsState.list
    var ncat by remember { mutableStateOf("Tudo") }
    val cont = remember(rev, srev) { Store.progress.entries.sortedByDescending { it.value.at }.mapNotNull { e -> itemFor(e.key)?.let { it to e.value } }.distinctBy { it.first.id }.take(20) }
    val seen = remember(rev, srev) { Store.seen.mapNotNull { itemFor(it) }.distinctBy { it.id }.take(30) }
    val hero = remember(rev, news) {
        val items = heroFrom(Catalog.items.filter { Catalog.visible(it) && it.kind != LIVE }, 4)
        val ns = news.filter { it.img.isNotBlank() }.take(3).map { n -> HeroEntry(n.title, "Notícias · ${n.cat}", "Leitura resumida · 1 min", n.summary, n.img, null, n) }
        val out = ArrayList<HeroEntry>()
        for (i in 0 until maxOf(items.size, ns.size)) { ns.getOrNull(i)?.let { out.add(it) }; items.getOrNull(i)?.let { out.add(it) } }
        out.take(6)
    }
    val lista = rememberLazyListState(); val scope = rememberCoroutineScope()
    DisposableEffect(Unit) { onDispose { st.fundo = null; st.fundoPedido = null } }
    // As fileiras do Início são montadas uma vez por carga do catálogo, em segundo plano. Antes eram refeitas (varrendo
    // os 45 mil itens) a cada redesenho da página, e cada lista nova fazia as fileiras se refazerem: cartões tremendo.
    val chNov = Novidades.chaves
    val fileiras by produceState<Pair<List<Item>, List<Pair<String, List<Item>>>>>(emptyList<Item>() to emptyList(), rev, chNov, Store.adultOpen) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            try {
                Novidades.itens(Catalog.items) to listOf("filmes", "series", "aovivo").map { tb ->
                    tb to Catalog.rows(tb).flatMap { it.second }.let { all -> all.filter { it.logo.isNotBlank() }.ifEmpty { all } }.take(20)
                }
            } catch (e: Throwable) { emptyList<Item>() to emptyList() }
        }
    }
    Box(Modifier.fillMaxSize()) {
    LazyColumn(Modifier.fillMaxSize().semFugirParaOMenu(lista, scope).barraNeon(lista), state = lista, contentPadding = PaddingValues(bottom = 40.dp)) {
        // cada bloco tem chave fixa: o que aparece depois (novidades, notícias, destaques) não empurra o que está na tela
        item(key = "destaque") {
            if (hero.isNotEmpty()) Hero(st, hero, locked) else Column(Modifier.height(Medidas.destaque).padding(start = 28.dp, top = 56.dp)) {
                T("Bem-vindo ao", 15, C.muted, FontWeight.SemiBold)
                GradientText("LumeStarTV", androidx.compose.ui.text.TextStyle(fontFamily = F.logo, fontSize = 76.sp))
            }
        }
        // "Comece por aqui" (quando ainda não há lista) e, ao lado direito, o balão de sugestões
        item(key = "sugestoes") {
            Row(Modifier.naoEncolhe().padding(start = 28.dp, top = 12.dp, end = 28.dp).focusGroup(), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.Top) {
                if (Catalog.items.isEmpty() && !Catalog.loading) EmptySources(st, locked)
                SuggestBox(st, locked)
            }
        }
        item(key = "noticias") {
            // altura reservada: "Carregando notícias…" e a fileira de notícias ocupam o mesmo espaço
            Column(Modifier.padding(start = 28.dp, top = 10.dp)) {
                Row(Modifier.fillMaxWidth().padding(end = 28.dp), verticalAlignment = Alignment.CenterVertically) {
                    T("Notícias", 14, C.fg, FontWeight.Bold, modifier = Modifier.weight(1f))
                }
                LazyRow(contentPadding = PaddingValues(top = 8.dp, end = 40.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(listOf("Tudo") + NewsFeed.feeds.map { it.first }) { c -> Chip(c, c == ncat, locked) { ncat = c } }
                }
                val shown = news.filter { ncat == "Tudo" || it.cat == ncat }
                // altura FIXA (cartão 118 + 24): carregar, trocar ou esvaziar as notícias nunca mexe nas fileiras de baixo
                Box(Modifier.fillMaxWidth().height(142.dp)) {
                    if (shown.isEmpty() && !NewsState.loaded) Carregando(Espera.ESTRELA, "Buscando as notícias…", Modifier.padding(top = 40.dp), deitado = true)
                    else if (shown.isEmpty()) T("Sem notícias agora. Confira a internet.", 12, C.dim, modifier = Modifier.padding(top = 10.dp))
                    else LazyRow(contentPadding = PaddingValues(top = 12.dp, bottom = 12.dp, end = 40.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(shown) { n -> NewsCard(st, n, locked) }
                    }
                }
            }
        }
        val novas = fileiras.first
        if (novas.isNotEmpty()) item(key = "novidades") { Box(Modifier.padding(start = 28.dp)) { ItemRow(st, "Novidades da semana", novas, locked) } }
        item(key = "continuar") {
            Column(Modifier.naoEncolhe().padding(start = 28.dp)) {
                if (cont.isNotEmpty()) ItemRow(st, "Continuar assistindo", cont.map { it.first }, locked,
                    cont.associate { (i, p) -> i.id to "Faltam ${((p.dur - p.pos) / 60000).coerceAtLeast(1)} min" })
                else Hint("Continuar assistindo", "Tudo o que você pausar aparece aqui.")
                if (seen.isNotEmpty()) ItemRow(st, "Visto", seen, locked, seen.associate { it.id to "✓ Visto" })
                else Hint("Visto", "Filmes, séries e novelas que você terminar aparecem aqui.")
            }
        }
        fileiras.second.forEach { (tb, l) ->
            if (l.isNotEmpty()) item(key = "dest-$tb") { Box(Modifier.padding(start = 28.dp)) { ItemRow(st, "Destaques · ${TAB_NAMES[tb]}", l, locked) } }
        }
    }
    // aviso de carregamento flutuando (aparecer e sumir não empurra mais as fileiras)
    Box(Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 120.dp)) { Loading() }
    }
}

/**
 * Bloco do Início que só cresce, nunca encolhe, enquanto a página está aberta (tremor #38).
 * "Comece por aqui" some quando a lista chega ou quando o catálogo recarrega (Catalog.loading), e "Continuar/Visto"
 * troca a dica pela fileira: o bloco perdia 19–31 px e tudo abaixo subia com o controle parado. Guardando a maior
 * altura já medida, o que some deixa o espaço vazio em vez de puxar as fileiras.
 */
@Composable
private fun Modifier.naoEncolhe(): Modifier {
    var maior by remember { mutableIntStateOf(0) }
    val d = androidx.compose.ui.platform.LocalDensity.current
    return this.onSizeChanged { if (it.height > maior) maior = it.height }
        .heightIn(min = with(d) { maior.toDp() })
}

@Composable
private fun Hint(title: String, text: String) {
    Column(Modifier.padding(top = 10.dp, bottom = 6.dp)) {
        T(title, 14, C.fg, FontWeight.Bold)
        Box(Modifier.padding(top = 8.dp, end = 28.dp).fillMaxWidth().clip(RoundedCornerShape(12.dp)).border(1.dp, C.line, RoundedCornerShape(12.dp)).padding(14.dp)) { T(text, 12, C.muted) }
    }
}

// ---------------- abas por categoria ----------------
@Composable
fun TabPage(st: AppState, tab: String, title: String, desc: String, locked: Boolean, hero: Boolean = true, top: (@Composable () -> Unit)? = null,
            rowsKey: Any? = null, rowsOf: (() -> List<Pair<String, List<Item>>>)? = null,
            /** muda o conteúdo sem mudar a identidade das fileiras (o cartão em foco não some) */ refresh: Any? = null) {
    val rev = Catalog.rev
    var recent by remember(tab) { mutableStateOf(false) }
    // As fileiras são montadas em segundo plano (com 30 mil títulos, montar na linha da tela travava a troca de aba).
    // Enquanto não ficam prontas, vale a última versão desta mesma aba/filtro; nunca a de outra aba.
    val chave = listOf(rev, tab, recent, Store.adultOpen, rowsKey, Store.rev)
    val pronto by produceState<Pair<Any?, List<Pair<String, List<Item>>>>?>(null, chave) {
        val filtro = rowsKey != null && rowsKey != "" && rowsOf != null
        while (true) {
            val r = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                try { (rowsOf?.invoke() ?: Catalog.rows(tab)).map { (g, l) -> g to if (recent) l.sortedByDescending { it.year } else l } } catch (e: Throwable) { null }
            }
            if (r != null) value = chave to r
            // com filtro de streaming, os títulos identificados aos poucos entram a cada 20 s, só com o controle parado
            if (!filtro) break
            kotlinx.coroutines.delay(20_000)
            while (android.os.SystemClock.uptimeMillis() - Thumbs.ultimaTecla < 4000) kotlinx.coroutines.delay(1000)
        }
    }
    val rows: List<Pair<String, List<Item>>> = pronto?.takeIf { it.first == chave }?.second
        // sem filtro: as fileiras normalmente já estão prontas (preparadas ao carregar); se não estiverem, monta aqui mesmo
        ?: (if ((rowsKey == null || rowsKey == "") && !recent) Catalog.rows(tab) else null) ?: pronto?.takeIf { (it.first as List<*>)[1] == tab && (it.first as List<*>)[4] == rowsKey }?.second ?: emptyList()
    val heroL = remember(rev, tab, rows.isNotEmpty()) { if (hero) heroFrom(rows.flatMap { it.second }) else emptyList() }   // refaz quando as fileiras ficam prontas
    val total = rows.sumOf { it.second.size }
    val lista = rememberLazyListState(); val scope = rememberCoroutineScope()
    DisposableEffect(tab, rowsKey) { onDispose { st.fundo = null; st.fundoPedido = null } }
    Box(Modifier.fillMaxSize()) {
    LazyColumn(Modifier.fillMaxSize().semFugirParaOMenu(lista, scope).barraNeon(lista), state = lista, contentPadding = PaddingValues(bottom = 40.dp)) {
        item { if (heroL.isNotEmpty()) Hero(st, heroL, locked) else Head(title, desc) }
        if (top != null) item { top() }
        item {
            Row(Modifier.fillMaxWidth().padding(start = 28.dp, end = 28.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                T(if (total == 0) "" else "$total títulos · ${rows.size} categorias", 12, C.muted, modifier = Modifier.weight(1f))
                if (total > 0) Chip("Ordem: " + if (recent) "mais recentes" else "A–Z", true, locked) { recent = !recent }
                Spacer(Modifier.width(10.dp)); BotaoLupa(st, locked)
            }
        }
        if (total == 0) item {
            Column(Modifier.padding(start = 28.dp, top = 10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (Catalog.items.isEmpty()) EmptySources(st, locked)
                else T("Nada nesta aba na sua lista por enquanto.", 13, C.muted)
            }
        }
        items(rows, key = { "$tab|$rowsKey|" + it.first }) { (g, l) -> Box(Modifier.padding(start = 28.dp)) { ItemRow(st, g, l, locked) } }
    }
    // aviso de carregamento flutuando (não empurra as fileiras)
    Box(Modifier.align(Alignment.TopEnd).padding(top = 6.dp, end = 120.dp)) { Loading() }
    }
}

/** TV ao vivo: modelos Nacional / Internacional / Geral, com ♥ Favoritos e Reality shows no topo. */
@Composable
fun LivePage(st: AppState, desc: String, locked: Boolean) {
    val cont = remember(Catalog.rev, Store.adultOpen) { Canais.contagem() }
    var modelo by rememberSaveable { mutableStateOf("") }
    if (modelo.isEmpty() && cont.isNotEmpty()) modelo = Canais.NOMES.keys.firstOrNull { (cont[it] ?: 0) > 0 } ?: Canais.NACIONAL
    val m = modelo.ifEmpty { Canais.NACIONAL }
    TabPage(st, "aovivo", "TV ao vivo", desc, locked, hero = true, rowsKey = m, rowsOf = { Canais.rows(m) }, top = {
        Row(Modifier.padding(start = 28.dp, top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Canais.NOMES.forEach { (k, nome) ->
                val n = cont[k] ?: 0
                if (n > 0 || k == m) Chip("$nome · $n", k == m, locked) { modelo = k }
            }
        }
        T("OK duas vezes num canal (ou ♡ Favoritar no reprodutor) põe o canal em ♥ Favoritos.", 11, C.dim, modifier = Modifier.padding(start = 28.dp, top = 6.dp))
    })
}

@Composable
fun ReleasesPage(st: AppState, locked: Boolean) {
    val rev = Catalog.rev
    var servico by remember { mutableStateOf("") }
    val all = remember(rev) { Catalog.releases() }
    val heroL = remember(all) { heroFrom(all) }
    // filtro de catálogo nos lançamentos: streaming escolhido num bloco e, abaixo, só os gêneros
    val doServ = remember(all, servico, Tmdb.rev / 20) {
        if (servico.isEmpty()) emptyList() else all.filter { if (servico == Catalogos.OUTROS) Catalogos.servicos(it).isEmpty() else servico in Catalogos.servicos(it) }
    }
    val porGenero = remember(all, servico, doServ) {
        val base = if (servico.isEmpty()) all else doServ
        val m = LinkedHashMap<String, ArrayList<Item>>()
        base.forEach { m.getOrPut(Catalogos.semServico(it.group.ifBlank { TAB_NAMES[it.tabs.firstOrNull() ?: ""] ?: "Outros" })) { ArrayList() }.add(it) }
        m.entries.sortedBy { it.key }.map { it.key to it.value.sortedBy { x -> x.nt } }
    }
    val lista = rememberLazyListState(); val scope = rememberCoroutineScope()
    DisposableEffect(Unit) { onDispose { st.fundo = null; st.fundoPedido = null } }
    Box(Modifier.fillMaxSize()) {
    LazyColumn(Modifier.fillMaxSize().semFugirParaOMenu(lista, scope).barraNeon(lista), state = lista, contentPadding = PaddingValues(bottom = 40.dp)) {
        item { if (heroL.isNotEmpty()) Hero(st, heroL, locked) else Head("Lançamentos", "Tudo da sua lista com lançamento em ${Catalog.year}.") }
        item { Loading() }
        item {
            Row(Modifier.fillMaxWidth().padding(start = 28.dp, end = 28.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                T("${all.size} títulos lançados em ${Catalog.year}", 12, C.muted, modifier = Modifier.weight(1f))
                BotaoLupa(st, locked)
            }
        }
        item { BarraCatalogo(st, "lancamentos", servico, locked, itens = all) { servico = it } }
        if (all.isEmpty()) item { Box(Modifier.padding(start = 28.dp, top = 10.dp)) { if (Catalog.items.isEmpty()) EmptySources(st, locked) else T("Nenhum título de ${Catalog.year} na sua lista.", 13, C.muted) } }
        items(porGenero, key = { "rel-$servico-" + it.first }) { (g, l) -> Box(Modifier.padding(start = 28.dp)) { ItemRow(st, g, l, locked) } }
    }
    }
}

@Composable
fun MyListPage(st: AppState, locked: Boolean) {
    val list = remember(Store.rev, Catalog.rev) { Store.favs.toList().reversed().mapNotNull { Catalog.byId[it] }.filter { Catalog.visible(it) } }
    Column(Modifier.fillMaxSize()) {
        Head("Minha lista", "Tudo o que você favoritou. Para adicionar ou remover, aperte OK duas vezes seguidas em qualquer filme, série ou canal.")
        Row(Modifier.fillMaxWidth().padding(start = 28.dp, end = 28.dp, top = 4.dp)) { Spacer(Modifier.weight(1f)); BotaoLupa(st, locked) }
        if (list.isEmpty()) Box(Modifier.padding(start = 28.dp, top = 12.dp)) { Hint("Sua lista está vazia", "Vá em Filmes, Séries ou TV ao vivo e aperte OK duas vezes numa capa.") }
        else LazyVerticalGrid(GridCells.Adaptive(118.dp), contentPadding = PaddingValues(start = 28.dp, end = 28.dp, top = 14.dp, bottom = 40.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            items(list, key = { it.id }) { Card(st, it, locked, wide = false) }
        }
    }
}

// ---------------- pesquisa ----------------
@Composable
fun SearchPage(st: AppState, locked: Boolean) {
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (st.focarBusca) { delay(160); try { field.requestFocus() } catch (e: Exception) {}; st.focarBusca = false } }
    val res = remember(st.query, Catalog.rev) { Catalog.search(st.query, 120) }
    val popular = remember(Catalog.rev) { Catalog.byTab.values.flatten().sortedByDescending { it.second.size }.map { it.first }.distinct().take(6) }
    Column(Modifier.fillMaxSize()) {
        Head("Pesquisa", "Aperte OK no campo para abrir o teclado. Enquanto digita, as sugestões aparecem: desça com a seta para escolher.")
        var f by remember { mutableStateOf(false) }
        Row(
            Modifier.padding(start = 28.dp, top = 10.dp).width(620.dp).height(48.dp).clip(RoundedCornerShape(14.dp)).background(C.panel)
                .border(if (f) 2.dp else 1.dp, if (f) C.a1 else C.line, RoundedCornerShape(14.dp))
                .focusRequester(field).focusProperties { canFocus = !locked }
                .onFocusChanged { val x = it.isFocused; if (x && !f) Sfx.tick(); f = x }
                .clickable(remember { MutableInteractionSource() }, null) { Sfx.ok(); st.kb = KbTarget("Pesquisa", st.query, search = true, ret = field) { st.query = it.trim() } }
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon("search", C.muted, 18.dp); Spacer(Modifier.width(12.dp))
            T(st.query.ifBlank { "Buscar filmes, séries e canais…" }, 15, if (st.query.isBlank()) C.dim else C.fg, FontWeight.Medium, maxLines = 1)
        }
        if (st.query.isBlank()) {
            if (popular.isNotEmpty()) {
                T("Categorias da sua lista", 14, C.fg, FontWeight.Bold, modifier = Modifier.padding(start = 28.dp, top = 18.dp))
                LazyRow(contentPadding = PaddingValues(start = 28.dp, top = 10.dp, end = 40.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(popular) { p -> Chip(p, false, locked) { st.query = p } }
                }
            }
        } else if (res.isEmpty()) T("Nada encontrado para \"${st.query}\". Tente outra palavra ou use a voz.", 13, C.muted, modifier = Modifier.padding(start = 28.dp, top = 18.dp))
        else LazyVerticalGrid(GridCells.Adaptive(118.dp), contentPadding = PaddingValues(start = 28.dp, end = 28.dp, top = 16.dp, bottom = 40.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            items(res, key = { it.id }) { Card(st, it, locked, wide = false) }
        }
    }
}

// ---------------- detalhes de filme e série ----------------
/** Abre o trailer pelo yout-ube.com (sem anúncios); sem trailer no TMDB, abre a busca pelo título. */
fun openTrailer(ctx: android.content.Context, title: String, year: Int, key: String?): Boolean {
    // YouTube dentro do app: o trailer abre pelo yout-ube.com (sem anúncios); se falhar, volta sozinho para o YouTube
    val yt = if (!key.isNullOrBlank()) "https://www.youtube.com/watch?v=$key"
    else "https://www.youtube.com/results?search_query=" + android.net.Uri.encode("$title ${if (year > 0) year else ""} trailer oficial".replace("  ", " "))
    if (Stream.abrir(ctx, yt)) return true
    val tries = listOf(youtubeSemAnuncio(yt)) + (if (!key.isNullOrBlank()) listOf("vnd.youtube:$key") else emptyList()) + yt
    for (u in tries) try {
        ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(u)).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)); return true
    } catch (e: Exception) {}
    return false
}

/** Rótulo do selo de IA na tela de detalhe e no player (só filmes e séries). */
fun aiBadge(): String = if (Desempenho.iaAgora == "off") "" else "✦ IA de Imagem ativa — " + when (PP.colorStyle) { "vivido" -> "cores vivas"; "cinema" -> "estilo cinema"; else -> "cores fiéis" } + if (PP.aiSkin) " e tons de pele reais" else ""

/** Tela de detalhe (como na maquete): fundo do filme, capa grande, sinopse e Assistir · Minha Lista · Trailer. */
@Composable
fun DetailDialog(st: AppState, it: Item) {
    val locked = st.kb != null || st.player != null
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var eps by remember(it.id) { mutableStateOf<List<Episode>?>(if (it.kind == SERIES) null else emptyList()) }
    var season by remember(it.id) { mutableIntStateOf(-1) }
    val playBtn = remember { FocusRequester() }
    LaunchedEffect(it.id) {
        if (it.kind == SERIES) Catalog.loadEpisodes(it) { l -> eps = l; season = l.firstOrNull()?.season ?: -1 }
        delay(80); try { playBtn.requestFocus() } catch (e: Exception) {}
    }
    BackHandler(enabled = !locked) { st.detail = null; st.voltarParaCartao() }
    val fav = remember(Store.rev) { Store.favs.contains(it.id) }
    val p = remember(Store.rev) { Store.progress[it.id] }
    Tmdb.rev.let { }
    val tm = Tmdb.meta(it)
    LaunchedEffect(tm) { tm?.let { m -> Tmdb.details(m) {} } }
    val yr = if (it.year > 0) it.year else tm?.year ?: 0
    Box(Modifier.fillMaxSize().background(C.bg)) {
        // fundo: imagem do filme esmaecida, escurecendo para a esquerda e para baixo
        Box(Modifier.fillMaxSize().background(coverBrush(it.title)).graphicsLayer { alpha = .55f }) {
            Img(tm?.backdropUrl(1280) ?: "", 1280, 720, Modifier.fillMaxSize())
        }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0xF504050C), .58f to Color(0x8C04050C), 1f to Color.Transparent)))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(.35f to Color.Transparent, 1f to Color(0xE604050C))))
        Column(Modifier.fillMaxSize().padding(horizontal = 30.dp, vertical = 22.dp).focusGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Btn("‹ Voltar", locked = locked) { st.detail = null; st.voltarParaCartao() }
            Row(Modifier.fillMaxWidth().weight(1f), verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Box(Modifier.width(160.dp).height(240.dp).clip(RoundedCornerShape(14.dp)).background(coverBrush(it.title)).border(1.dp, C.line, RoundedCornerShape(14.dp))) {
                    Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.Bottom) { T(it.title, 14, Color.White, FontWeight.Bold) }
                    Img(Tmdb.poster(it).ifBlank { it.logo }, 342, 513, Modifier.fillMaxSize())
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    T((if (it.kind == SERIES) "SÉRIE" else "FILME") + if (it.group.isNotBlank()) " · " + it.group.uppercase() else "", 10, C.a1, FontWeight.Bold, maxLines = 1)
                    T(tm?.name?.takeIf { n -> n.isNotBlank() } ?: it.title, 32, C.fg, FontWeight.ExtraBold, maxLines = 2, lineHeight = 34)
                    if (!tm?.name.isNullOrBlank() && Tmdb.clean(it.title).lowercase() != tm!!.name.lowercase()) T("Título na lista: " + it.title, 11, C.muted, maxLines = 1)
                    val rate = if (it.rating.isNotBlank() && it.rating != "0") "★ ${it.rating}" else if ((tm?.vote ?: 0.0) > 0) "★ %.1f".format(tm!!.vote) else ""
                    val rt = tm?.runtime ?: 0
                    val dur = if (rt <= 0) "" else if (it.kind == SERIES) "$rt min por episódio" else if (rt >= 60) "${rt / 60}h ${"%02d".format(rt % 60)}min" else "$rt min"
                    val meta = listOf(if (yr > 0) yr.toString() else "", dur, tm?.genres?.takeIf { g -> g != "—" }?.split(", ")?.take(2)?.joinToString(", ") ?: "",
                        tm?.cert?.takeIf { c -> c.isNotBlank() }?.let { c -> if (c == "L") "Livre" else "$c anos" } ?: "", if (Store.seen.contains(it.id)) "✓ Visto" else "").filter { s -> s.isNotBlank() }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (meta.isNotEmpty()) T(meta.joinToString("  •  "), 12, C.muted, FontWeight.SemiBold, maxLines = 1)
                        if (rate.isNotBlank()) T(rate, 12, Color(0xFFFFD579), FontWeight.Bold)
                    }
                    val plot = it.plot.ifBlank { tm?.overview ?: "" }
                    if (plot.isNotBlank()) T(plot, 13, Color(0xFFCDD6F5), maxLines = if (infantil(it)) 2 else if (it.kind == SERIES) 3 else 5, lineHeight = 20, modifier = Modifier.widthIn(max = 560.dp))
                    if (!tm?.cast.isNullOrBlank() && it.kind != SERIES) T("Elenco: " + tm!!.cast, 11, C.muted, maxLines = 1, modifier = Modifier.widthIn(max = 560.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (it.kind != SERIES) {
                            Box(Modifier.focusRequester(playBtn)) {
                                Btn(if (p != null) "▶ Continuar" else "▶ Assistir", locked = locked, primary = true) { st.play(PlayReq(it.id, it.title, it.url, false, p?.pos ?: 0L, it.group, it.ext)) }
                            }
                            if (p != null) Btn("Do início", locked = locked) { st.play(PlayReq(it.id, it.title, it.url, false, 0L, it.group, it.ext)) }
                        }
                        Box(if (it.kind == SERIES) Modifier.focusRequester(playBtn) else Modifier) {
                            Btn(if (fav) "✓ Na Minha Lista" else "+ Minha Lista", on = fav, locked = locked) { val on = Store.toggleFav(it.id); st.say(if (on) "Adicionado à Minha Lista" else "Removido da Minha Lista") }
                        }
                        Btn("Trailer", locked = locked) { if (!openTrailer(ctx, it.title, yr, tm?.trailer)) st.say("Instale um navegador na TV para ver trailers") }
                        BotoesBaixar(st, it, locked)
                        if (p != null || Store.seen.contains(it.id)) Btn("Tirar do histórico", locked = locked) { Store.forget(it.id); st.say("\"${it.title}\" saiu do Visto e do Continuar assistindo") }
                    }
                    val badge = aiBadge()
                    if (badge.isNotBlank()) Box(Modifier.clip(RoundedCornerShape(50)).background(Color(0x24B08CFF)).border(1.dp, Color(0x66B08CFF), RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 5.dp)) {
                        T(badge, 11, Color(0xFFD7C6FF), FontWeight.SemiBold, maxLines = 1)
                    }
                }
                if (it.kind == SERIES) Column(Modifier.width(330.dp).fillMaxHeight().clip(RoundedCornerShape(14.dp)).vidro(RoundedCornerShape(14.dp), tom = C.panel.copy(alpha = .82f), borda = C.line).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    T("EPISÓDIOS", 10, C.a1, FontWeight.Bold)
                    val l = eps
                    when {
                        l == null -> Carregando(Espera.TV, "Buscando os episódios…", deitado = true)
                        l.isEmpty() -> T("Não encontrei episódios desta série no servidor.", 12, C.muted)
                        else -> {
                            val seasons = l.map { e -> e.season }.distinct()
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { items(seasons) { s -> Chip("Temporada $s", s == season, locked) { season = s } } }
                            LazyColumn(Modifier.fillMaxWidth().weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                items(l.filter { e -> e.season == season }, key = { e -> e.id }) { e -> EpisodeRow(st, it, e, locked) }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EpisodeRow(st: AppState, s: Item, e: Episode, locked: Boolean) {
    var f by remember { mutableStateOf(false) }
    val p = remember(Store.rev) { Store.progress[e.id] }
    val seen = remember(Store.rev) { Store.seen.contains(e.id) }
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (f) Brush.horizontalGradient(listOf(C.a1, C.a2)) else Brush.horizontalGradient(listOf(C.panel2, C.panel2)))
            .focusProperties { canFocus = !locked }
            .onFocusChanged { val x = it.isFocused; if (x && !f) Sfx.tick(); f = x }
            .clickable(remember { MutableInteractionSource() }, null) { Sfx.ok(); st.play(PlayReq(e.id, "${s.title} · T${e.season} E${e.num}", e.url, false, p?.pos ?: 0L, s.group)) }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        val fg = if (f) Color(0xFF050816) else C.fg
        T("E${e.num}", 12, fg, FontWeight.ExtraBold)
        T(e.title.ifBlank { "Episódio ${e.num}" }, 12, fg, FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f))
        T(if (seen) "✓ visto" else if (p != null) "parou em ${p.pos / 60000} min" else "", 11, if (f) Color(0xFF0A1030) else C.muted)
    }
}

@Composable
fun NewsDialog(st: AppState, n: News) {
    val btn = remember { FocusRequester() }
    LaunchedEffect(n) { delay(60); try { btn.requestFocus() } catch (e: Exception) {} }
    BackHandler { st.newsOpen = null; st.refocus++ }
    Box(Modifier.fillMaxSize().background(Color(0xD902040C)), contentAlignment = Alignment.Center) {
        Column(Modifier.width(560.dp).clip(RoundedCornerShape(20.dp)).vidro(RoundedCornerShape(20.dp), borda = C.line).padding(24.dp).focusGroup(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            T("NOTÍCIAS · ${n.cat.uppercase()} · LEITURA RESUMIDA", 10, C.a1, FontWeight.Bold)
            Box(Modifier.fillMaxWidth().height(150.dp).clip(RoundedCornerShape(12.dp)).background(coverBrush(n.title))) { Img(n.img, 1040, 300, Modifier.fillMaxSize()) }
            T(n.title, 20, C.fg, FontWeight.ExtraBold, lineHeight = 25)
            T(n.summary, 14, Color(0xFFC9D1F3), lineHeight = 21)
            Box(Modifier.focusRequester(btn)) { Btn("Fechar", locked = false, primary = true) { st.newsOpen = null; st.refocus++ } }
        }
    }
}

