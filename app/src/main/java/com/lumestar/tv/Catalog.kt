package com.lumestar.tv

import android.content.Context
import android.util.JsonReader
import android.util.JsonWriter
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.text.Normalizer
import java.util.Calendar
import kotlin.concurrent.thread

const val LIVE = 0
const val MOVIE = 1
const val SERIES = 2

/** Um título ou canal do catálogo, venha de onde vier (conta Xtream ou lista M3U/JSON/TXT). */
class Item(
    val id: String,
    val title: String,
    val group: String,
    val kind: Int,
    val url: String,
    val logo: String,
    val year: Int,
    val plot: String,
    val rating: String,
    val seriesId: String,
    val src: String,
    val tabs: Set<String>,
    val adult: Boolean,
    val ext: String = "",
) {
    /** título normalizado, calculado uma vez (ordenar e pesquisar ficam rápidos) */
    val nt: String = norm(title)
}

class Episode(val id: String, val season: Int, val num: Int, val title: String, val url: String, val plot: String)

private val MARKS = Regex("\\p{M}+")
private val YEAR_RX = Regex("[(\\[]([0-9]{4})[)\\]]")

/** Texto sem acentos e em minúsculas, para ordenar e pesquisar (padrão compilado uma vez só). */
fun norm(s: String): String = MARKS.replace(Normalizer.normalize(s, Normalizer.Form.NFD), "").lowercase()

/** Organiza cada item nas abas certas pelo grupo (group-title) e pelo nome, como no simulador. */
object Classifier {
    private val rules = listOf(
        "series" to Regex("serie|temporada|\\bs\\d+\\s*e\\d+"),
        "novelas" to Regex("novela"),
        "infantil" to Regex("infantil|kids|desenho|crianc|anima[cç]|cartoon|disney ?junior|nick"),
        "documentarios" to Regex("document|docu|discovery|nat ?geo|history|animal planet"),
        "esportes" to Regex("esporte|sport|futebol|luta|combate|ufc|premiere|espn|nba|nfl|f1|formula"),
        "noticias" to Regex("noticia|news|jornal|cnn"),
        "musicas" to Regex("radio|musica|music|clipe|\\bfm\\b|mtv|bis\\b"),
        "filmes" to Regex("filme|movie|vod|cinema|lancamento"),
    )
    private val adultRx = Regex("adult|xxx|\\+18|18\\+|adulto|porn|hot ?club|erotic|sexy")
    val adultWords = adultRx

    fun isAdult(group: String, name: String) = adultRx.containsMatchIn(norm("$group $name"))

    /**
     * Abas de um item. Um título pode estar em mais de uma aba: um filme de animação fica em Filmes e em Infantil;
     * um canal de esporte fica em TV ao vivo e em Esportes.
     */
    fun tabs(kind: Int, group: String, name: String): Set<String> {
        val g = norm(group); val n = norm(name)
        var hits = rules.filter { (_, re) -> g.isNotEmpty() && re.containsMatchIn(g) }.map { it.first }.toSet()
        if (hits.isEmpty()) hits = rules.filter { (_, re) -> re.containsMatchIn(n) }.map { it.first }.toSet()
        val out = LinkedHashSet<String>()
        when (kind) {
            LIVE -> {
                if ("musicas" in hits && hits.size == 1) out.add("musicas") else out.add("aovivo")
                out.addAll(hits.intersect(setOf("esportes", "noticias", "infantil", "documentarios")))
            }
            SERIES -> {
                if ("novelas" in hits) out.add("novelas") else out.add("series")
                out.addAll(hits.intersect(setOf("infantil", "documentarios")))
            }
            else -> {
                if ("novelas" in hits) out.add("novelas")
                else if ("filmes" in hits || hits.none { it in setOf("infantil", "documentarios", "esportes") }) out.add("filmes")
                out.addAll(hits.intersect(setOf("infantil", "documentarios", "esportes")))
            }
        }
        return out
    }

    fun yearOf(title: String, explicit: String = ""): Int {
        explicit.trim().take(4).toIntOrNull()?.let { if (it in 1900..2100) return it }
        return YEAR_RX.find(title)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1900..2100 } ?: 0
    }
}

/**
 * Abas conferidas pela identificação do TMDB (guardada no aparelho): o nome da categoria da lista nem sempre diz a verdade
 * (ex.: um anime numa categoria "Novelas"). Só mexe quando o título já foi identificado; senão vale a categoria da lista.
 */
object Verificacao {
    fun abas(it: Item): Set<String> {
        if (it.kind == LIVE) return it.tabs
        val c = Tmdb.classe(it) ?: return it.tabs
        val s = LinkedHashSet(it.tabs)
        val principal = if (it.kind == SERIES) "series" else "filmes"
        if (c == "novela") { s.remove("series"); s.remove("filmes"); s.add("novelas") }
        else if ("novelas" in s) { s.remove("novelas"); s.add(principal) }
        if (c == "infantil") s.add("infantil")
        if (c == "doc") s.add("documentarios")
        if (s.isEmpty()) s.add(principal)
        return s
    }
}

/** Catálogo em memória, já separado por aba e por categoria. */
object Catalog {
    var rev by mutableIntStateOf(0)
    var loading by mutableStateOf(false)
    var status by mutableStateOf("")

    @Volatile var items: List<Item> = emptyList(); private set
    @Volatile var byId: Map<String, Item> = emptyMap(); private set
    /** aba -> (categoria -> itens em ordem alfabética), categorias também em ordem alfabética */
    @Volatile var byTab: Map<String, List<Pair<String, List<Item>>>> = emptyMap(); private set
    val episodes = java.util.concurrent.ConcurrentHashMap<String, List<Episode>>()
    val year = Calendar.getInstance().get(Calendar.YEAR)

    fun visible(i: Item) = (Store.adultOpen || !i.adult) && !(i.kind == LIVE && PP.offlineMode == "ocultar" && i.id in PP.offline)

    /** Catálogo já separado e ordenado. Montado em segundo plano, nunca na linha da tela. */
    class Built(val items: List<Item>, val byId: Map<String, Item>, val byTab: Map<String, List<Pair<String, List<Item>>>>, val versoes: Map<String, List<Item>> = emptyMap())
    /** id de um item -> todas as versões do mesmo título (dublado, legendado, HD…), só quando há mais de uma */
    @Volatile var versoes: Map<String, List<Item>> = emptyMap(); private set

    fun build(list: List<Item>): Built {
        val dedup = LinkedHashMap<String, Item>()
        list.forEach { dedup.putIfAbsent(it.id, it) }
        val all = dedup.values.toList()
        val tabs = HashMap<String, HashMap<String, ArrayList<Item>>>()
        Tmdb.esperarCache(3000)
        var movidos = 0
        for (it in all) for (t in Verificacao.abas(it).also { a -> if (a != it.tabs) movidos++ }) tabs.getOrPut(t) { HashMap() }.getOrPut(it.group.ifBlank { "Sem categoria" }) { ArrayList() }.add(it)
        val out = HashMap<String, List<Pair<String, List<Item>>>>()
        for ((t, groups) in tabs) {
            out[t] = groups.entries.map { Triple(norm(it.key), it.key, it.value) }.sortedBy { it.first }
                .map { (_, g, l) -> g to l.sortedBy { it.nt } }
        }
        if (movidos > 0) android.util.Log.i("LumeStar", "classificação: $movidos títulos ajustados pela identificação do TMDB")
        return Built(all, dedup, out, try { Versoes.montar(all) } catch (e: Throwable) { emptyMap() })
    }

    /** Só troca as referências (instantâneo); chamar na linha da tela. */
    fun apply(b: Built) {
        items = b.items; byId = b.byId; byTab = b.byTab; versoes = b.versoes
        android.util.Log.i("LumeStar", "versões agrupadas: ${b.versoes.values.distinctBy { it[0].id }.size} títulos em ${b.items.size} itens")
        rowsCache.clear()
        rev++
        // deixa as fileiras das abas principais (e a contagem do filtro) prontas em segundo plano, antes de o usuário entrar
        val r = rev
        Thread {
            for (t in listOf("filmes", "series", "novelas", "infantil", "documentarios", "lancamentos", "esportes", "noticias", "aovivo")) {
                if (rev != r) return@Thread
                try { rows(t); if (t != "aovivo") Catalogos.presentes(t) } catch (e: Throwable) {}
            }
        }.apply { priority = Thread.MIN_PRIORITY }.start()
    }

    fun publish(list: List<Item>) = apply(build(list))

    // pode ser lido e montado fora da linha da tela (as fileiras são preparadas em segundo plano)
    private val rowsCache = java.util.concurrent.ConcurrentHashMap<String, List<Pair<String, List<Item>>>>()
    private fun chaveRows(tab: String) = tab + "|" + Store.adultOpen + "|" + PP.offlineMode + PP.offline.size
    /** Fileiras já prontas (sem montar nada); null = ainda não montadas. */
    fun rowsProntas(tab: String): List<Pair<String, List<Item>>>? = rowsCache[chaveRows(tab)]

    fun rows(tab: String): List<Pair<String, List<Item>>> {
        val key = chaveRows(tab)
        return rowsCache.getOrPut(key) {
            val brutas = (byTab[tab] ?: emptyList()).map { (g, l) -> g to Versoes.juntar(Versoes.ordenarFila(l.filter { visible(it) }, versoes), versoes) }
            // Um título aparece numa fileira só. As versões dele (dublado, legendado…) podem estar em grupos diferentes
            // da lista (ex.: "Animes Dublados · Ação" e "Animes Legendados · Drama"): o cartão fica só na fileira da
            // versão principal (a 1ª do grupo: dublada, na melhor qualidade); sem ela na aba, na 1ª fileira em que aparece.
            val dona = HashMap<String, Int>()
            brutas.forEachIndexed { r, (_, l) -> l.forEach { i -> versoes[i.id]?.let { g -> if (i.id == g[0].id) dona[g[0].id] = r } } }
            brutas.forEachIndexed { r, (_, l) -> l.forEach { i -> versoes[i.id]?.let { g -> dona.putIfAbsent(g[0].id, r) } } }
            brutas.mapIndexed { r, (g, l) -> g to l.filter { i -> val gr = versoes[i.id]; gr == null || dona[gr[0].id] == r } }
                .filter { it.second.isNotEmpty() }
        }
    }

    fun count(tab: String) = rows(tab).sumOf { it.second.size }

    fun releases(): List<Item> = items.filter { it.kind != LIVE && it.year == year && visible(it) }

    fun search(q: String, limit: Int = 60): List<Item> {
        val n = norm(q.trim())
        if (n.length < 1) return emptyList()
        return items.asSequence().filter { visible(it) && it.nt.contains(n) }
            .sortedBy { if (it.nt.startsWith(n)) 0 else 1 }.toList().let { Versoes.juntar(it, versoes) }.take(limit)
    }

    // ---------- guardar no aparelho, para abrir rápido ----------
    private fun file(c: Context) = File(c.filesDir, "catalogo.json")
    /** Já existe lista guardada neste aparelho? */
    fun guardado(c: Context) = file(c).exists()

    fun loadCache(c: Context) {
        val f = file(c)
        if (!f.exists()) return
        // sem assinatura, o cache (que pode ter a conta IPTV do usuário) não é usado; a atualização carrega só as listas de fábrica
        if (!Conta.premium && (Store.accounts.any { it.filled } || Store.lists.any { l -> Store.NATIVAS.none { it.second == l.url } })) return
        try {
            val list = ArrayList<Item>()
            JsonReader(f.bufferedReader()).use { r ->
                r.beginArray()
                while (r.hasNext()) {
                    r.beginArray()
                    val id = r.nextString(); val title = r.nextString(); val group = r.nextString(); val kind = r.nextInt()
                    val url = r.nextString(); val logo = r.nextString(); val yr = r.nextInt(); val plot = r.nextString()
                    val rating = r.nextString(); val sid = r.nextString(); val src = r.nextString(); val tabs = r.nextString()
                    val adult = r.nextBoolean(); val ext = r.nextString()
                    r.endArray()
                    list.add(Item(id, title, group, kind, url, logo, yr, plot, rating, sid, src, tabs.split(",").filter { it.isNotEmpty() }.toSet(), adult, ext))
                }
                r.endArray()
            }
            val b = build(list)
            android.os.Handler(android.os.Looper.getMainLooper()).post { if (items.isEmpty()) apply(b) }
        } catch (e: Throwable) { f.delete() }
    }

    private fun saveCache(c: Context, list: List<Item>) {
        try {
            val tmp = File(c.filesDir, "catalogo.tmp")
            JsonWriter(tmp.bufferedWriter()).use { w ->
                w.beginArray()
                for (i in list) {
                    w.beginArray()
                    w.value(i.id).value(i.title).value(i.group).value(i.kind.toLong()).value(i.url).value(i.logo).value(i.year.toLong())
                        .value(i.plot).value(i.rating).value(i.seriesId).value(i.src).value(i.tabs.joinToString(",")).value(i.adult).value(i.ext)
                    w.endArray()
                }
                w.endArray()
            }
            tmp.renameTo(file(c))
        } catch (e: Throwable) {}
    }

    /** Baixa de novo a conta em uso e todas as listas, em segundo plano. */
    fun refresh(c: Context, done: ((String) -> Unit)? = null) {
        if (loading) return
        loading = true
        status = "Atualizando sua lista…"
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        thread(name = "catalogo") {
            val all = ArrayList<Item>()
            val notes = ArrayList<String>()
            // conta IPTV e listas próprias só com a assinatura do app ativa; convidado fica com as listas de fábrica
            val liberado = Conta.premium
            val acc = Store.accounts.getOrNull(Store.activeAcc)?.takeIf { liberado }
            if (acc != null && acc.filled) {
                try { val l = Xtream.load(acc); all.addAll(l); notes.add("${acc.name.ifBlank { "Conta" }}: ${l.size} itens") }
                catch (e: Throwable) { notes.add("${acc.name.ifBlank { "Conta" }}: ${Net.why(e)}") }
            }
            for (ls in Store.lists.toList().filter { l -> liberado || Store.NATIVAS.any { it.second == l.url } }) {
                try {
                    val l = Lists.load(ls)
                    all.addAll(l); ls.info = "${l.size} itens"; notes.add("${ls.name}: ${l.size} itens")
                } catch (e: Throwable) { ls.info = Net.why(e); notes.add("${ls.name}: ${Net.why(e)}") }
            }
            val msg = if (notes.isEmpty()) "Nenhuma conta ou lista configurada." else notes.joinToString(" · ")
            if (!liberado && (Store.accounts.any { it.filled } || Store.lists.any { l -> Store.NATIVAS.none { it.second == l.url } })) notes.add("Conta IPTV e listas próprias pausadas: entre com a assinatura ativa")
            val ok = all.isNotEmpty() || (acc == null || !acc.filled) && Store.lists.isEmpty() || !liberado
            if (ok) saveCache(c, all)
            val built = if (ok) build(all) else null
            main.post {
                if (built != null) apply(built)
                Store.saveLists()
                loading = false
                status = msg
                done?.invoke(msg)
            }
        }
    }

    /** Lista de episódios de uma série (Xtream busca no servidor; listas usam o que já veio). */
    fun loadEpisodes(it: Item, cb: (List<Episode>) -> Unit) {
        episodes[it.id]?.let { e -> cb(e); return }
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        thread {
            val eps = try { if (it.src.startsWith("xt:")) Xtream.episodes(it) else emptyList() } catch (e: Throwable) { emptyList() }
            main.post { if (eps.isNotEmpty()) episodes[it.id] = eps; cb(eps) }
        }
    }
}
