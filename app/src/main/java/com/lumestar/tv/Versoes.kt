package com.lumestar.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * O mesmo canal, filme ou série repetido na lista (dublado, legendado, HD, FHD, "opção 2"…)
 * vira um cartão só. Ao abrir, um balão mostra as versões: Dub 1, Dub 2, Leg 1…
 */
object Versoes {
    // marcas de versão: somem do nome para descobrir o "título base"
    private val MARCAS = Regex(
        "\\b(dublado|dublada|dub|legendado|legendada|leg|dual( audio)?|multi ?audio|nacional|" +
        "fhd|full ?hd|uhd|4k|hdr|hd|sd|h ?265|h ?264|x ?265|x ?264|hevc|2160p?|1080p?|720p?|480p?|\\d{2}fps|" +
        "hdcam|cam|web ?dl|webrip|bluray|bdrip|hdrip|hdtv|aac|" +
        "alt|alternativo|op(cao)? ?\\d+|backup|reserva)\\b"
    )
    private val SOBRA = Regex("[\\[\\](){}|·•*_\\-–—:.,²³¹!?'\"]+")
    private val ESPACO = Regex("\\s+")
    // filme e série: tudo entre colchetes/parênteses é marca ([L], (D), (2019), [4K]) e o ano solto também
    private val ENTRE = Regex("\\[[^\\]]*\\]|\\([^)]*\\)|\\{[^}]*\\}")
    private val ANO = Regex("\\b(19|20)\\d{2}\\b")
    private val DUB = Regex("\\b(dublado|dublada|dub|nacional)\\b|[\\[(]d[\\])]")
    private val LEG = Regex("\\b(legendado|legendada|leg)\\b|[\\[(]l[\\])]")
    private val DUAL = Regex("\\b(dual( audio)?|multi ?audio)\\b")

    /**
     * Chave do grupo: tipo + título sem as marcas de versão.
     * Canal: só o nome (o que está entre parênteses fica, para "Globo (SP)" não virar "Globo (RJ)").
     * Filme e série: sem nada entre colchetes/parênteses e sem o ano; o ano entra depois, em [montar].
     */
    // canal: número, região (UF/cidade) ou câmera no fim do nome são versões do mesmo canal
    // ("Globo 1", "Globo 2", "SBT RJ", "SBT SP", "Reality Câmera 3")
    private val UF = "ac|al|ap|am|ba|ce|df|es|go|ma|mt|ms|mg|pa|pb|pr|pe|pi|rj|rn|rs|ro|rr|sc|sp|se|to"
    private val CIDADE = "sao paulo|rio( de janeiro)?|brasilia|bh|belo horizonte|recife|salvador|fortaleza|curitiba|porto alegre|goiania|manaus|belem|campinas|nordeste|sul|norte|interior|capital|internacional"
    private val FIM_CANAL = Regex("(\\s+((cam(era)?|camara|tela|sinal|feed)\\s*\\d+|\\d{1,2}|$UF|$CIDADE))+$")
    // nomes em que o número é o próprio canal, não versão (ex.: "Canal 4", "TV 3", "Rede 21")
    private val NUMERO_E_NOME = Regex("^(canal|tv|rede|channel|band|record|ch)$")

    fun chave(i: Item): String {
        var t = i.nt
        if (i.kind == LIVE) {
            val limpo = ESPACO.replace(SOBRA.replace(MARCAS.replace(t, " "), " "), " ").trim()
            val semFim = FIM_CANAL.replace(limpo, "").trim()
            t = if (semFim.length >= 2 && !NUMERO_E_NOME.matches(semFim)) semFim else limpo
        }
        if (i.kind != LIVE) t = ANO.replace(ENTRE.replace(t, " "), " ")
        val base = ESPACO.replace(SOBRA.replace(MARCAS.replace(t, " "), " "), " ").trim()
        // nome feito só de marcas (ex.: "HD") não vira grupo: fica com o nome inteiro
        return i.kind.toString() + "|" + if (base.length >= 2) base else i.nt
    }

    private fun tipo(nt: String) = when { DUB.containsMatchIn(nt) -> 0; DUAL.containsMatchIn(nt) -> 1; LEG.containsMatchIn(nt) -> 2; else -> 3 }
    private fun qualidade(nt: String) = when {
        Regex("\\b(4k|uhd)\\b").containsMatchIn(nt) -> 4 to "4K"
        Regex("\\b(fhd|full ?hd|1080p?)\\b").containsMatchIn(nt) -> 3 to "FHD"
        Regex("\\b(hd|720p?)\\b").containsMatchIn(nt) -> 2 to "HD"
        Regex("\\b(sd|480p?)\\b").containsMatchIn(nt) -> 1 to "SD"
        else -> 0 to ""
    }

    /** Ordem dentro do grupo: dublado, dual, legendado, outros; em cada um, a melhor qualidade primeiro. */
    fun ordenar(l: List<Item>): List<Item> = if (l.firstOrNull()?.kind == LIVE) l.sortedBy { it.nt } else l.sortedWith(compareBy<Item> { tipo(it.nt) }.thenByDescending { qualidade(it.nt).first })

    /** Nomes curtos para o balão: "Dub 1", "Dub 2 · FHD", "Leg 1"… (lista já ordenada). */
    fun rotulos(l: List<Item>): List<String> {
        val conta = IntArray(4)
        if (l.firstOrNull()?.kind == LIVE) return l.map { it.title }
        return l.map { i ->
            val t = tipo(i.nt); conta[t]++
            val q = qualidade(i.nt).second
            arrayOf("Dub", "Dual", "Leg", "Versão")[t] + " " + conta[t] + if (q.isNotEmpty()) " · $q" else ""
        }
    }

    /**
     * id de qualquer versão -> todas as versões do mesmo título (só quando há mais de uma).
     * Filme e série com o mesmo nome e anos diferentes (um filme e o remake) ficam em grupos separados;
     * quem veio sem ano entra no grupo do ano mais comum.
     */
    fun montar(todos: List<Item>): Map<String, List<Item>> {
        val porChave = HashMap<String, ArrayList<Item>>()
        for (i in todos) porChave.getOrPut(chave(i)) { ArrayList() }.add(i)
        val out = HashMap<String, List<Item>>()
        fun fecha(l: List<Item>) { if (l.size > 1) { val o = ordenar(l); for (i in o) out[i.id] = o } }
        for (l in porChave.values) {
            if (l.size < 2) continue
            val anos = if (l[0].kind == LIVE) emptyMap() else l.filter { it.year > 0 }.groupBy { it.year }
            if (anos.size <= 1) { fecha(l); continue }
            val maior = anos.maxByOrNull { it.value.size }!!.key
            val semAno = l.filter { it.year <= 0 }
            for ((ano, itens) in anos) fecha(if (ano == maior) itens + semAno else itens)
        }
        return out
    }

    /** Numa fileira, deixa só um cartão por título (o primeiro na ordem do grupo). */
    fun juntar(l: List<Item>, grupos: Map<String, List<Item>>): List<Item> {
        if (grupos.isEmpty()) return l
        val visto = HashSet<String>()
        val out = ArrayList<Item>(l.size)
        for (i in l) {
            val g = grupos[i.id]
            if (g == null) out.add(i) else if (visto.add(g[0].id)) out.add(i)
        }
        return out
    }
}

/** Abre a versão escolhida (sem passar de novo pelo balão). */
fun abrirVersao(st: AppState, it: Item) {
    if (it.kind == LIVE) st.play(PlayReq(it.id, it.title, it.url, true, 0L, it.group, it.ext)) else st.detail = it
}

/** Balão com as versões do título. */
@Composable
fun VersoesDialog(st: AppState, lista: List<Item>) {
    val primeiro = remember { FocusRequester() }
    val visiveis = remember(lista, Store.adultOpen) { lista.filter { Catalog.visible(it) } }
    val nomes = remember(visiveis) { Versoes.rotulos(visiveis) }
    LaunchedEffect(Unit) { delay(60); try { primeiro.requestFocus() } catch (e: Exception) {} }
    Box(Modifier.fillMaxSize().background(Color(0xBF02040C)), contentAlignment = Alignment.Center) {
        Column(
            Modifier.width(460.dp).clip(RoundedCornerShape(20.dp)).background(C.panel).border(1.dp, C.line, RoundedCornerShape(20.dp)).padding(24.dp).focusGroup(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            T("${visiveis.size} VERSÕES", 11, C.a1, FontWeight.Bold)
            T(visiveis.firstOrNull()?.let { Tmdb.title(it) } ?: "", 20, C.fg, FontWeight.ExtraBold, maxLines = 2)
            T("Escolha a versão. Se uma não tocar, tente a outra.", 12, C.muted)
            Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                visiveis.forEachIndexed { n, v ->
                    Box(if (n == 0) Modifier.focusRequester(primeiro) else Modifier) {
                        Btn(nomes[n] + "   ·   " + v.group.ifBlank { v.title }, locked = false, primary = n == 0) { st.versoes = null; abrirVersao(st, v) }
                    }
                }
            }
            Btn("‹ Voltar", locked = false) { st.versoes = null; st.voltarParaCartao() }
        }
    }
}

/** Dentro de uma fileira, a versão preferida do grupo (dublado, melhor qualidade) vem antes das outras do mesmo título. */
fun Versoes.ordenarFila(l: List<Item>, grupos: Map<String, List<Item>>): List<Item> {
    if (grupos.isEmpty()) return l
    // posição da primeira ocorrência de cada grupo mantém a ordem alfabética; dentro do grupo vale a ordem do grupo
    val pos = HashMap<String, Int>()
    l.forEachIndexed { n, i -> grupos[i.id]?.let { g -> pos.putIfAbsent(g[0].id, n) } }
    return l.withIndex().sortedWith(compareBy<IndexedValue<Item>> { (n, i) -> grupos[i.id]?.let { g -> pos[g[0].id] } ?: n }
        .thenBy { (n, i) -> grupos[i.id]?.indexOf(i) ?: n }).map { it.value }
}
