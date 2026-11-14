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

    /** Serviços que aparecem nesta aba, com quantos títulos cada um tem. */
    fun presentes(tab: String): List<Pair<String, Int>> {
        val c = HashMap<String, Int>()
        Catalog.rows(tab).forEach { (_, l) -> l.forEach { for (s in servicos(it)) c[s] = (c[s] ?: 0) + 1 } }
        return REGRAS.keys.mapNotNull { k -> c[k]?.let { k to it } }
    }

    /** Fileiras da aba só com o serviço escolhido ("" = todos). */
    fun rows(tab: String, servico: String): List<Pair<String, List<Item>>> =
        if (servico.isEmpty()) Catalog.rows(tab)
        else Catalog.rows(tab).map { (g, l) -> g to l.filter { servico in servicos(it) } }.filter { it.second.isNotEmpty() }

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
