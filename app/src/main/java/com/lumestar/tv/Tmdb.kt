package com.lumestar.tv

import android.content.Context
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** Dados do TMDB para um filme ou série. Vazio (tid = 0) quando não foi encontrado. */
class Meta(
    val tid: Int, val tv: Boolean, val poster: String, val backdrop: String, val overview: String, val vote: Double, val year: Int,
    var genres: String = "", var cast: String = "", var runtime: Int = 0, var cert: String = "",
    /** Chave do trailer no YouTube; null = ainda não buscado, "" = não tem. */
    var trailer: String? = null,
    /** Nome em português (pt-BR) dado pelo TMDB; vazio quando não há. */
    var name: String = "",
    /** Serviços de assinatura no Brasil (TMDB watch providers); null = ainda não buscado, "" = nenhum. */
    var prov: String? = null,
    /** Classe verificada pelo TMDB (gêneros, país e idioma de origem): novela, anime, infantil, doc ou "" (comum). */
    var cls: String = "",
) {
    fun posterUrl(w: Int = 342) = if (poster.isBlank()) "" else "https://image.tmdb.org/t/p/w$w$poster"
    fun backdropUrl(w: Int = 1280) = if (backdrop.isBlank()) "" else "https://image.tmdb.org/t/p/w$w$backdrop"
}

/**
 * Capas, fundos, sinopse e nota do TMDB (themoviedb.org).
 * Busca só o que aparece na tela, um de cada vez em segundo plano, e guarda no aparelho.
 * Já vem ligado com a chave do app; o usuário pode trocar pela própria em Configurações › Capas e sinopses.
 */
object Tmdb {
    var rev by mutableIntStateOf(0)
    var status by mutableStateOf("")
    private lateinit var file: File
    private lateinit var sp: android.content.SharedPreferences
    private val cache = ConcurrentHashMap<String, Meta>()
    private val pending = ConcurrentHashMap.newKeySet<String>()
    private val pool = Executors.newFixedThreadPool(3) { r -> Thread(r, "tmdb").apply { priority = Thread.MIN_PRIORITY } }
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var dirty = false
    @Volatile private var keyBad = false

    /** chave do usuário (Configurações) ou, se não houver, a chave padrão do app */
    var userKey: String = ""
        private set
    /** usa a chave reserva (TMDB_KEY_2) quando a principal é recusada */
    @Volatile private var backup = false
    val key: String get() = userKey.ifBlank { if (backup || BuildConfig.TMDB_KEY.isBlank()) BuildConfig.TMDB_KEY2 else BuildConfig.TMDB_KEY }
    private var testKey: String? = null
    private val useKey get() = testKey ?: key

    private val carregado = java.util.concurrent.CountDownLatch(1)
    /** Espera (no máximo [ms]) a identificação guardada no aparelho ser lida; chamada fora da linha da tela. */
    fun esperarCache(ms: Long) { try { carregado.await(ms, java.util.concurrent.TimeUnit.MILLISECONDS) } catch (e: Throwable) {} }

    /** Classe verificada do título (null = ainda não identificado). */
    fun classe(it: Item): String? = if (it.kind == LIVE) null else cache[cacheKey(it)]?.takeIf { m -> m.tid > 0 }?.cls?.ifBlank { null }

    /** Classe a partir do resultado do TMDB: gêneros + país/idioma de origem. */
    private fun classificar(o: JSONObject): String {
        val g = HashSet<Int>(); o.optJSONArray("genre_ids")?.let { a -> for (i in 0 until a.length()) g.add(a.optInt(i)) }
        val lang = o.optString("original_language"); val pais = o.optJSONArray("origin_country")?.toString().orEmpty()
        return when {
            10766 in g -> "novela"
            16 in g && (lang == "ja" || "JP" in pais) -> "anime"
            10762 in g || (16 in g && 10751 in g) -> "infantil"
            99 in g -> "doc"
            else -> "comum"
        }
    }

    private val classePend = ConcurrentHashMap.newKeySet<Int>()
    /** Busca gêneros, país e idioma de origem de um título já identificado e guarda a classe dele. */
    private fun completarClasse(m: Meta) {
        try {
            val o = get((if (m.tv) "tv/" else "movie/") + m.tid)
            val ids = org.json.JSONArray(); o.optJSONArray("genres")?.let { a -> for (i in 0 until a.length()) ids.put(a.getJSONObject(i).optInt("id")) }
            o.put("genre_ids", ids)
            if (!o.has("origin_country")) o.optJSONArray("production_countries")?.let { a -> val c = org.json.JSONArray(); for (i in 0 until a.length()) c.put(a.getJSONObject(i).optString("iso_3166_1")); o.put("origin_country", c) }
            m.cls = classificar(o); dirty = true; scheduleSave()
        } catch (e: Exception) {}
    }

    fun init(c: Context) {
        sp = c.getSharedPreferences("lumestar-tmdb", Context.MODE_PRIVATE)
        userKey = Secret.dec(sp.getString("chave", "") ?: "")
        file = File(c.filesDir, "tmdb.json")
        Thread {
            try {
                if (file.exists()) {
                    val o = JSONObject(file.readText())
                    o.keys().forEach { k -> val m = o.getJSONObject(k); cache[k] = Meta(m.optInt("i"), m.optBoolean("tv"), m.optString("p"), m.optString("b"), m.optString("o"), m.optDouble("v", 0.0), m.optInt("y"), m.optString("g"), m.optString("c"), m.optInt("r"), m.optString("k"), if (m.has("t")) m.optString("t") else null, m.optString("n"), if (m.has("sv")) m.optString("sv") else null, m.optString("cl")) }
                    avisarTela()
                }
            } catch (e: Exception) {}
            carregado.countDown()
        }.start()
    }

    val on get() = key.isNotBlank() && !keyBad
    val count get() = cache.values.count { it.tid > 0 }

    fun setKey(k: String) {
        userKey = k.trim(); keyBad = false
        sp.edit().putString("chave", Secret.enc(userKey)).apply()
        cache.entries.removeIf { it.value.tid == 0 } // tenta de novo o que não tinha achado
        rev++
    }

    /** Junta as respostas do TMDB: no máximo uma atualização da tela a cada 300 ms (cada uma redesenha todos os cartões). */
    @Volatile private var avisoMarcado = false
    private fun avisarTela() { if (avisoMarcado) return; avisoMarcado = true; main.postDelayed({ avisoMarcado = false; rev++ }, 300) }

    fun clear() { cache.clear(); file.delete(); rev++ }

    /** chave de cada título, calculada uma vez só */
    private val keys = ConcurrentHashMap<String, String>()
    private fun cacheKey(it: Item) = keys.getOrPut(it.id) { (if (it.kind == SERIES) "s:" else "f:") + clean(it.title) + "|" + it.year }

    /** Só consulta o que já foi baixado (rápido; não agenda busca). */
    fun cachedPoster(it: Item): String {
        if (it.kind == LIVE || cache.isEmpty()) return ""
        return cache[cacheKey(it)]?.takeIf { m -> m.tid > 0 }?.posterUrl() ?: ""
    }

    /** Tira do nome o que atrapalha a busca: [4K], (Dublado), LEG, ano, etc. */
    private val RX_BR = Regex("\\[[^\\]]*\\]|\\([^)]*\\)|\\{[^}]*\\}")
    private val RX_TAGS = Regex("(?i)\\b(4k|uhd|fhd|full ?hd|hd|sd|1080p|720p|2160p|h265|hevc|dublado|dub|legendado|leg|nacional|dual ?audio|multi|cam|ts|hdr|10bit|s\\d{1,2}e\\d{1,3})\\b")
    private val RX_YEAR = Regex("\\b(19|20)\\d{2}\\b")
    private val RX_SEP = Regex("[|_.:\\-–]+")
    private val RX_SP = Regex("\\s+")

    fun clean(t: String): String {
        var s = RX_BR.replace(t, " ")
        s = RX_TAGS.replace(s, " ")
        s = RX_SEP.replace(RX_YEAR.replace(s, " "), " ")
        return RX_SP.replace(s, " ").trim()
    }

    /** O que já se sabe deste título. Se ainda não buscou, agenda a busca (e a tela atualiza sozinha). */
    fun meta(it: Item): Meta? {
        if (it.kind == LIVE) return null
        if (!on && cache.isEmpty()) return null // sem chave e nada guardado: não gasta tempo
        val k = cacheKey(it)
        cache[k]?.let { m ->
            // identificado antes da regra de classificação (0.12.5): completa a classe uma vez, pelos detalhes do título
            if (m.tid > 0 && m.cls.isEmpty() && on && classePend.add(m.tid)) pool.execute { completarClasse(m) }
            return if (m.tid > 0) m else null
        }
        if (on && pending.add(k)) pool.execute { fetch(it, k) }
        return null
    }

    fun poster(it: Item): String = meta(it)?.posterUrl() ?: ""

    /** Nome para mostrar: o título em português do TMDB quando já foi encontrado; senão o da lista. */
    fun title(it: Item): String {
        if (it.kind == LIVE || cache.isEmpty()) return it.title
        return cache[cacheKey(it)]?.name?.takeIf { n -> n.isNotBlank() } ?: it.title
    }

    private fun get(path: String): JSONObject {
        val k = useKey
        val bearer = k.length > 40
        val url = "https://api.themoviedb.org/3/$path" + (if (path.contains('?')) "&" else "?") + "language=pt-BR" + (if (bearer) "" else "&api_key=$k")
        val c = Net.open(url, 15000, if (bearer) mapOf("Authorization" to "Bearer $k", "Accept" to "application/json") else emptyMap())
        return JSONObject(Net.read(c))
    }

    private fun fetch(it: Item, k: String) {
        try {
            val tv = it.kind == SERIES
            val q = clean(it.title)
            if (q.length < 2) { cache[k] = Meta(0, tv, "", "", "", 0.0, 0); return }
            fun search(withYear: Boolean): JSONObject? {
                val y = if (withYear && it.year > 0) (if (tv) "&first_air_date_year=${it.year}" else "&year=${it.year}") else ""
                val r = get((if (tv) "search/tv" else "search/movie") + "?query=" + URLEncoder.encode(q, "UTF-8") + y).optJSONArray("results")
                return if (r != null && r.length() > 0) r.getJSONObject(0) else null
            }
            val o = search(true) ?: if (it.year > 0) search(false) else null
            cache[k] = if (o == null) Meta(0, tv, "", "", "", 0.0, 0) else Meta(
                o.optInt("id"), tv, o.optString("poster_path").takeIf { p -> p != "null" } ?: "", o.optString("backdrop_path").takeIf { p -> p != "null" } ?: "",
                o.optString("overview"), o.optDouble("vote_average", 0.0), (o.optString(if (tv) "first_air_date" else "release_date").take(4).toIntOrNull() ?: 0),
                name = o.optString(if (tv) "name" else "title").takeIf { n -> n != "null" } ?: "",
                cls = classificar(o)
            )
            dirty = true
            avisarTela()
            scheduleSave()
        } catch (e: java.io.IOException) {
            if (e.message?.contains("401") == true && userKey.isBlank() && !backup && BuildConfig.TMDB_KEY2.isNotBlank() && BuildConfig.TMDB_KEY.isNotBlank()) { backup = true; pending.remove(k); return }
            if (e.message?.contains("401") == true) { keyBad = true; main.post { status = "A chave do TMDB foi recusada. Confira em Configurações › Capas e sinopses."; rev++ } }
        } catch (e: Exception) {
        } finally { pending.remove(k) }
    }

    /** Nome do serviço no TMDB -> nome usado no app (o mesmo dos cartões da aba Streaming). */
    private fun servico(n: String): String? {
        val x = norm(n)
        return when {
            "netflix" in x -> "Netflix"
            "amazon" in x || "prime video" in x -> "Prime Video"
            "disney" in x -> "Disney+"
            x == "max" || "hbo" in x -> "Max"
            "globoplay" in x -> "Globoplay"
            "apple tv" in x -> "Apple TV"
            "paramount" in x -> "Paramount+"
            "star plus" in x || x == "star+" -> "Star+"
            "crunchyroll" in x -> "Crunchyroll"
            "pluto" in x -> "Pluto TV"
            "discovery" in x -> "Discovery+"
            "universal" in x -> "Universal+"
            else -> null
        }
    }
    private val provPend = ConcurrentHashMap.newKeySet<Int>()
    /** O TMDB já foi consultado e não achou este título. */
    fun naoAchou(it: Item) = it.kind != LIVE && cache[cacheKey(it)]?.tid == 0

    /**
     * Serviços em que o título está no Brasil (assinatura), pelo TMDB. null = ainda não se sabe
     * (agenda a busca: primeiro acha o título, depois os serviços).
     */
    fun servicos(it: Item, buscar: Boolean = false): List<String>? {
        if (it.kind == LIVE || !on && cache.isEmpty()) return null
        val m = (if (buscar) meta(it) else cache[cacheKey(it)]?.takeIf { x -> x.tid > 0 }) ?: return null
        m.prov?.let { p -> return if (p.isEmpty()) emptyList() else p.split(',') }
        if (buscar && on && provPend.add(m.tid)) pool.execute {
            try {
                val br = get((if (m.tv) "tv/" else "movie/") + m.tid + "/watch/providers").optJSONObject("results")?.optJSONObject("BR")
                val l = LinkedHashSet<String>()
                for (tipo in listOf("flatrate", "free", "ads")) br?.optJSONArray(tipo)?.let { a -> for (i in 0 until a.length()) servico(a.getJSONObject(i).optString("provider_name"))?.let { s -> l.add(s) } }
                m.prov = l.joinToString(","); dirty = true; scheduleSave(); avisarTela()
            } catch (e: Exception) {} finally { provPend.remove(m.tid) }
        }
        return null
    }

    /** Gêneros, duração e elenco: só quando abre o detalhe. */
    fun details(m: Meta, done: () -> Unit) {
        if (!on || m.tid == 0 || ((m.genres.isNotEmpty() || m.cast.isNotEmpty()) && m.trailer != null)) return
        pool.execute {
            try {
                val o = get((if (m.tv) "tv/" else "movie/") + m.tid + "?append_to_response=credits,videos," + (if (m.tv) "content_ratings" else "release_dates") + "&include_video_language=pt,en,null")
                val g = o.optJSONArray("genres"); val gl = ArrayList<String>()
                if (g != null) for (i in 0 until g.length()) gl.add(g.getJSONObject(i).optString("name"))
                val cr = o.optJSONObject("credits")?.optJSONArray("cast"); val cl = ArrayList<String>()
                if (cr != null) for (i in 0 until minOf(5, cr.length())) cl.add(cr.getJSONObject(i).optString("name"))
                m.genres = gl.joinToString(", ").ifBlank { "—" }; m.cast = cl.joinToString(", ")
                m.trailer = try {
                    val v = o.optJSONObject("videos")?.optJSONArray("results"); val yt = ArrayList<org.json.JSONObject>()
                    if (v != null) for (i in 0 until v.length()) { val x = v.getJSONObject(i); if (x.optString("site") == "YouTube") yt.add(x) }
                    // prefere trailer dublado/legendado em português, depois o oficial em inglês
                    (yt.firstOrNull { it.optString("type") == "Trailer" && it.optString("iso_639_1") == "pt" } ?: yt.firstOrNull { it.optString("type") == "Trailer" } ?: yt.firstOrNull { it.optString("type") == "Teaser" })?.optString("key") ?: ""
                } catch (e: Exception) { "" }
                m.runtime = o.optInt("runtime", 0).takeIf { r -> r > 0 } ?: (o.optJSONArray("episode_run_time")?.optInt(0) ?: 0)
                m.cert = try {
                    if (m.tv) {
                        val a = o.optJSONObject("content_ratings")?.optJSONArray("results"); var c = ""
                        if (a != null) for (i in 0 until a.length()) if (a.getJSONObject(i).optString("iso_3166_1") == "BR") c = a.getJSONObject(i).optString("rating")
                        c
                    } else {
                        val a = o.optJSONObject("release_dates")?.optJSONArray("results"); var c = ""
                        if (a != null) for (i in 0 until a.length()) if (a.getJSONObject(i).optString("iso_3166_1") == "BR") {
                            val d = a.getJSONObject(i).optJSONArray("release_dates")
                            if (d != null) for (j in 0 until d.length()) { val x = d.getJSONObject(j).optString("certification"); if (x.isNotBlank()) { c = x; break } }
                        }
                        c
                    }
                } catch (e: Exception) { "" }
                dirty = true; scheduleSave()
                main.post { rev++; done() }
            } catch (e: Exception) {}
        }
    }

    /** Testa a chave com uma busca simples. */
    fun test(k: String, cb: (String, Boolean) -> Unit) {
        Thread {
            val r = try {
                testKey = k.trim()
                val o = get("search/movie?query=" + URLEncoder.encode("Matrix", "UTF-8"))
                "Chave aceita · " + (o.optJSONArray("results")?.length() ?: 0) + " resultados de teste" to true
            } catch (e: Throwable) {
                (if (e.message?.contains("401") == true) "Chave recusada pelo TMDB. Confira se copiou a \"Chave da API\" inteira." else "Falhou: " + Net.why(e)) to false
            } finally { testKey = null }
            main.post { cb(r.first, r.second) }
        }.start()
    }

    @Volatile private var saving = false
    private fun scheduleSave() {
        if (saving) return
        saving = true
        main.postDelayed({
            Thread {
                try {
                    dirty = false
                    val o = JSONObject()
                    cache.forEach { (k, m) -> o.put(k, JSONObject().put("i", m.tid).put("tv", m.tv).put("p", m.poster).put("b", m.backdrop).put("o", m.overview).put("v", m.vote).put("y", m.year).put("g", m.genres).put("c", m.cast).put("r", m.runtime).put("k", m.cert).put("n", m.name).put("cl", m.cls).also { j -> m.trailer?.let { t -> j.put("t", t) }; m.prov?.let { p -> j.put("sv", p) } }) }
                    file.writeText(o.toString())
                } catch (e: Exception) {}
                saving = false
            }.start()
        }, 4000)
    }
}
