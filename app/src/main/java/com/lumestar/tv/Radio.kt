package com.lumestar.tv

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.horizontalScroll
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.animation.core.animateFloat
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.graphics.luminance
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import org.json.JSONArray
import java.net.URLEncoder
import java.text.Normalizer

/** Uma rádio online (dados do Radio Browser, banco aberto de rádios que transmitem publicamente). */
class Estacao(val id: String, val nome: String, val url: String, val logo: String, val cidade: String, val estado: String,
              val lat: Double, val lon: Double, val tags: String, val votos: Int, val kbps: Int) {
    var km: Double = -1.0
    /** Código do país (ISO, ex.: "BR", "US"): diz qual mapa mostrar. */
    var pais: String = "BR"
    /** Estado pelo código oficial (ISO 3166-2, ex.: "RJ"), quando a rádio informa: mais confiável que o nome. */
    var uf: String = ""
    /** Nome do país como a rádio informa. */
    var paisNome: String = ""
    // calculados uma vez por rádio: ordenar 3 mil rádios refazia estas contas (expressões regulares) dezenas de milhares de vezes
    /** Frequência no nome (FM em MHz, AM = 1000 + kHz), ou -1. */
    val freq: Double by lazy(LazyThreadSafetyMode.PUBLICATION) { Radio.frequencia(nome) ?: -1.0 }
    /** Nome sem acento e em minúsculas, para a ordem alfabética. */
    val chaveNome: String by lazy(LazyThreadSafetyMode.PUBLICATION) { Radio.chave(nome) }
}

/** Pasta do cache das buscas de rádio (definida no início do app): com ela a rádio abre na hora a partir da 2ª vez. */
object RadioCache { @Volatile var dir: java.io.File? = null }

/** Rádio: busca por cidade/estado e toca pelo serviço em segundo plano. */
@UnstableApi
object Radio {
    /** Endereço da busca: o 1º servidor do Radio Browser; [pegar] troca pelos outros se ele falhar. */
    private const val API = "https://de1.api.radio-browser.info/json/stations/search"
    /** Servidores espelho do Radio Browser (mesmos dados): se um cai, o próximo responde. */
    private val ESPELHOS = listOf("de1", "de2", "fi1", "nl1")
    private const val CACHE_FRESCO = 6L * 3600_000     // até 6 h: usa direto, sem internet
    private const val CACHE_VELHO = 7L * 24 * 3600_000 // até 7 dias: usa se a internet falhar
    private var controller: MediaController? = null
    var tocando by mutableStateOf<Estacao?>(null); private set
    var pausado by mutableStateOf(false); private set
    var estado by mutableStateOf(""); private set
    /** Música/programa no ar agora, quando a rádio informa (vem do RadioService). */
    var faixa by mutableStateOf("")
    /** Força do grave agora (0..1), medida no player (RadioService → Grave). Lida a cada quadro pelas ondas; não é estado do Compose. */
    @Volatile var grave = 0f

    private fun conectar(c: Context, depois: (MediaController) -> Unit) {
        controller?.let { return depois(it) }
        val tok = SessionToken(c, ComponentName(c, RadioService::class.java))
        val f = MediaController.Builder(c, tok).buildAsync()
        f.addListener({
            try {
                val m = f.get(); controller = m
                m.addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(p: Boolean) { pausado = !p && m.playbackState != Player.STATE_BUFFERING }
                    override fun onPlaybackStateChanged(s: Int) { estado = when (s) { Player.STATE_BUFFERING -> "Conectando…"; Player.STATE_READY -> ""; else -> estado } }
                    override fun onPlayerError(e: androidx.media3.common.PlaybackException) { estado = "Esta rádio não respondeu. Tente outra." }
                })
                depois(m)
            } catch (e: Throwable) { estado = "Não consegui iniciar a rádio" }
        }, androidx.core.content.ContextCompat.getMainExecutor(c))
    }

    fun tocar(c: Context, e: Estacao) {
        tocando = e; pausado = false; estado = "Conectando…"; faixa = ""
        conectar(c.applicationContext) { m ->
            val meta = MediaMetadata.Builder().setTitle(e.nome).setArtist(listOf(e.cidade, e.estado).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "Rádio online" })
                .apply { if (e.logo.isNotBlank()) setArtworkUri(Uri.parse(e.logo)) }.build()
            m.setMediaItem(MediaItem.Builder().setUri(e.url).setMediaId(e.id).setMediaMetadata(meta).build())
            m.volume = volume; m.prepare(); m.play()
        }
    }

    /** Rádios favoritas: guardadas inteiras (não dependem da cidade escolhida). */
    var favoritas by mutableStateOf<List<Estacao>>(emptyList()); private set
    private var favLidas = false
    fun carregarFavoritas() {
        if (favLidas) return; favLidas = true
        favoritas = try {
            val a = org.json.JSONArray(PP.sp.getString("radiosFavoritas", "[]"))
            (0 until a.length()).map { i -> a.getJSONObject(i).let { o ->
                Estacao(o.getString("id"), o.getString("nome"), o.getString("url"), o.optString("logo"), o.optString("cidade"), o.optString("estado"),
                    o.optDouble("lat", Double.NaN), o.optDouble("lon", Double.NaN), "", 0, o.optInt("kbps")).also { it.pais = o.optString("pais", "BR") } } }
        } catch (e: Throwable) { emptyList() }
    }
    fun favorita(e: Estacao) = favoritas.any { it.id == e.id }
    /** Liga/desliga a favorita; devolve true se ficou favorita. */
    fun alternarFavorita(e: Estacao): Boolean {
        carregarFavoritas()
        val on = !favorita(e)
        favoritas = if (on) listOf(e) + favoritas else favoritas.filter { it.id != e.id }
        val a = org.json.JSONArray()
        favoritas.forEach { x -> a.put(org.json.JSONObject().put("id", x.id).put("nome", x.nome).put("url", x.url).put("logo", x.logo).put("cidade", x.cidade).put("estado", x.estado).put("kbps", x.kbps).put("pais", x.pais).put("lat", if (x.lat.isNaN()) null else x.lat).put("lon", if (x.lon.isNaN()) null else x.lon)) }
        PP.sp.edit().putString("radiosFavoritas", a.toString()).apply()
        return on
    }

    fun alternar() { controller?.let { if (it.isPlaying) it.pause() else it.play() } }

    /** Volume só do rádio (0..1), guardado no aparelho. */
    var volume by mutableStateOf(try { PP.sp.getFloat("radioVolume", 1f) } catch (e: Throwable) { 1f }); private set
    fun mudarVolume(v: Float) {
        volume = v.coerceIn(0f, 1f); try { PP.sp.edit().putFloat("radioVolume", volume).apply() } catch (e: Throwable) {}
        controller?.volume = volume
    }

    /** Para a rádio (ex.: ao abrir um vídeo). */
    fun parar() { controller?.let { it.stop(); it.clearMediaItems() }; tocando = null; pausado = false; estado = "" }

    /**
     * Fila própria do Rádio (0.16.9): antes cada busca abria uma linha nova (Thread) e a página abria 3–5 de uma vez;
     * na TCL isso somava com as do player e o aparelho recusou criar mais (#51). Agora são no máximo 3 linhas para as
     * listas e 4 para os downloads, que se desligam sozinhas depois de 30 s paradas.
     */
    private fun fila(n: Int, nome: String) = java.util.concurrent.ThreadPoolExecutor(n, n, 30, java.util.concurrent.TimeUnit.SECONDS,
        java.util.concurrent.LinkedBlockingQueue<Runnable>()) { r -> Thread(r, nome).apply { isDaemon = true } }.apply { allowCoreThreadTimeOut(true) }
    private val listas = fila(3, "radio-lista")
    private val rede = fila(4, "radio-rede")
    private val cidadeFila = fila(1, "radio-cidade")   // uma por vez: a grade pede a cidade de cada cartão
    private fun emSegundoPlano(f: () -> Unit) = listas.execute { try { f() } catch (e: Throwable) { android.util.Log.w("LumeStar", "rádio: " + e) } }

    /** Pedidos iguais ao mesmo tempo (cidade e estado pedem a mesma lista do estado) esperam um só download. */
    private val travas = java.util.concurrent.ConcurrentHashMap<String, Any>()
    private val renovando = java.util.Collections.newSetFromMap(java.util.concurrent.ConcurrentHashMap<String, Boolean>())

    private fun arquivo(u: String) = RadioCache.dir?.let { d -> java.io.File(d, "radio_" + Integer.toHexString(u.hashCode()) + "_" + u.length + ".json") }

    /**
     * Resposta da busca. Rádio aberto de novo aparece na hora: com cache de até 7 dias a lista é mostrada logo e,
     * se tiver mais de 6 h, é renovada em segundo plano para a próxima vez (antes esperava a internet a cada 6 h).
     * Sem cache: baixa da internet, tentando os espelhos em ordem (o último que respondeu vai primeiro).
     */
    private fun pegar(u: String): String {
        val f = arquivo(u)
        val idade = f?.takeIf { it.exists() }?.let { System.currentTimeMillis() - it.lastModified() } ?: Long.MAX_VALUE
        if (idade < CACHE_VELHO) try {
            val t = f!!.readText()
            if (idade >= CACHE_FRESCO && renovando.add(u)) rede.execute { try { baixar(u, f) } catch (e: Throwable) {} finally { renovando.remove(u) } }
            return t
        } catch (e: Throwable) {}
        synchronized(travas.getOrPut(u) { Any() }) {
            // quem esperou o outro pedido igual já encontra a resposta guardada
            if (f != null && f.exists() && System.currentTimeMillis() - f.lastModified() < CACHE_FRESCO) try { return f.readText() } catch (e: Throwable) {}
            return baixar(u, f)
        }
    }

    private fun baixar(u: String, f: java.io.File?): String {
        var erro: Throwable? = null
        val ordem = listOf(espelho) + ESPELHOS.filter { it != espelho }
        for (e in ordem) {
            try {
                // espelho fora do ar desiste em 5 s (antes 15 s) e passa para o próximo
                val t = Net.read(Net.open(u.replace("://de1.api.", "://$e.api."), timeoutRead = 20000, timeoutConnect = 5000))
                if (!t.trimStart().startsWith("[")) throw java.io.IOException("resposta inválida")
                espelho = e
                if (f != null) try { f.parentFile?.mkdirs(); val tmp = java.io.File(f.path + ".tmp"); tmp.writeText(t); if (!tmp.renameTo(f)) f.writeText(t) } catch (x: Throwable) {}
                return t
            } catch (x: Throwable) { erro = x }
        }
        throw erro ?: java.io.IOException("sem resposta")
    }
    @Volatile private var espelho = ESPELHOS[0]

    /** Várias buscas ao mesmo tempo (com e sem acento, estado e nome da cidade); junta na ordem pedida. Devolve o último erro. */
    private fun lerVarios(us: List<String>, todas: LinkedHashMap<String, Estacao>, opcionais: List<String> = emptyList()): Throwable? {
        val fs = us.distinct().map { u -> rede.submit(java.util.concurrent.Callable { pegar(u) }) }
        val fo = opcionais.distinct().map { u -> rede.submit(java.util.concurrent.Callable { pegar(u) }) }   // erro destes não conta
        var erro: Throwable? = null
        for (x in fs) try { lerTexto(x.get(), todas) } catch (e: Throwable) { erro = (e as? java.util.concurrent.ExecutionException)?.cause ?: e }
        for (x in fo) try { lerTexto(x.get(), todas) } catch (e: Throwable) {}
        return erro
    }

    /** Junta a resposta em [todas]; devolve quantas linhas o servidor mandou (para saber se há mais páginas). */
    private fun ler(u: String, todas: LinkedHashMap<String, Estacao>): Int = lerTexto(pegar(u), todas)

    private fun lerTexto(json: String, todas: LinkedHashMap<String, Estacao>): Int {
        val a = JSONArray(json)
        // a mesma rádio aparece várias vezes no banco (cadastros repetidos com o mesmo endereço): fica só a primeira
        val enderecos = todas.values.mapTo(HashSet()) { it.url.substringAfter("://") }
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            val url = o.optString("url_resolved").ifBlank { o.optString("url") }
            if (url.isBlank() || o.optInt("lastcheckok", 1) != 1) continue
            val id = o.optString("stationuuid")
            if (todas.containsKey(id) || !enderecos.add(url.substringAfter("://"))) continue
            todas[id] = Estacao(id, o.optString("name").trim(), url, o.optString("favicon"), "", o.optString("state").ifBlank { o.optString("country") },
                o.optDouble("geo_lat", Double.NaN), o.optDouble("geo_long", Double.NaN), o.optString("tags"), o.optInt("votes"), o.optInt("bitrate"))
                .also { it.pais = o.optString("countrycode").ifBlank { "BR" }.uppercase(); it.uf = o.optString("iso_3166_2").substringAfter('-', "").uppercase(); it.paisNome = o.optString("country") }
        }
        return a.length()
    }

    private fun aoPrincipal(f: () -> Unit) = android.os.Handler(android.os.Looper.getMainLooper()).post(f)
    private fun enc(t: String) = URLEncoder.encode(t.trim(), "UTF-8")

    // ---------- ordem padrão das listas ----------
    // só algarismos 0-9: "\\d" no Android aceita também 𝟙𝟘𝟞 (letras matemáticas em nomes de rádio) e quebrava a conta
    private val RX_FM = Regex("(?<![0-9.,])([0-9]{2,3})[.,]([0-9])(?![0-9])")
    private val RX_AM = Regex("(?i)(?:\\bam\\s*([0-9]{3,4})\\b|\\b([0-9]{3,4})\\s*(?:am|khz)\\b)")
    /** Frequência no nome (FM 87,5–108 MHz ou AM em kHz): é ela que dá a ordem numérica. */
    fun frequencia(nome: String): Double? {
        RX_FM.find(nome)?.let { m -> val v = (m.groupValues[1].toDoubleOrNull() ?: return@let) + (m.groupValues[2].toDoubleOrNull() ?: 0.0) / 10; if (v in 87.0..108.1) return v }
        RX_AM.find(nome)?.let { m -> val v = (m.groupValues[1].ifBlank { m.groupValues[2] }).toDoubleOrNull() ?: return@let; if (v in 530.0..1710.0) return 1000 + v }
        return null
    }
    private val RX_FORA = Regex("[^a-z0-9 ]"); private val RX_ACENTO = Regex("\\p{Mn}+")
    fun chave(t: String) = semAcento(t).lowercase().replace(RX_FORA, " ").trim()
    private val PADRAO = compareBy<Estacao>({ if (it.freq < 0) 1 else 0 }, { if (it.freq < 0) 0.0 else it.freq }, { it.chaveNome })
    /** Chave de um texto que se repete muito (estado, país), guardada durante uma ordenação. */
    private fun memo(): (String) -> String { val m = HashMap<String, String>(); return { t -> m.getOrPut(t) { chave(t) } } }

    // ---------- última lista de cada busca, na memória: voltar ao Rádio mostra a lista no mesmo instante ----------
    private val memoria = java.util.concurrent.ConcurrentHashMap<String, List<Estacao>>()
    fun lembradaCidade(cidade: String, estado: String) = memoria["cidade|BR|$cidade|$estado"]
    fun lembradoEstado(estado: String) = memoria["estado|BR|$estado"]
    fun lembradoPais(cc: String) = memoria["pais|$cc"]
    fun lembradoMundo() = memoria["mundo"]
    /** Mesmas rádios na mesma ordem? (a renovação em segundo plano não mexe na tela à toa) */
    fun iguais(a: List<Estacao>?, b: List<Estacao>): Boolean = a != null && a.size == b.size && a.indices.all { a[it].id == b[it].id }
    private var aquecido = false
    /** Com o app parado, já deixa prontas a cidade do usuário e o mapa: a aba Rádio abre sem espera. */
    fun aquecer(c: Context) {
        if (aquecido) return; aquecido = true
        val cid = PP.radioCidade.ifBlank { "Rio de Janeiro, Rio de Janeiro" }.substringBefore(','); val est = PP.radioEstado.ifBlank { "Rio de Janeiro" }
        val pos = PP.radioPos.ifBlank { "-22.9068,-43.1729" }.split(',').mapNotNull { it.toDoubleOrNull() }
        Mapas.pais(c, "BR")
        listaCidade("BR", cid, est, pos.getOrNull(0) ?: Double.NaN, pos.getOrNull(1) ?: Double.NaN) { _, _ -> }
        listaEstado("BR", est) { _, _ -> }
    }
    /**
     * Ordem padrão: numérica pela frequência (FM, depois AM); sem frequência, ordem alfabética.
     * Lista de um país inteiro: agrupada por estado/região (em ordem alfabética), com a mesma regra dentro de cada um.
     */
    fun ordenar(l: List<Estacao>, porEstado: Boolean = false, porPais: Boolean = false): List<Estacao> {
        val c = PADRAO; val k = memo()
        return when {
            porPais -> l.sortedWith(compareBy<Estacao> { k(it.paisNome.ifBlank { "zzz" }) }.then(c))
            porEstado -> l.sortedWith(compareBy<Estacao> { if (it.estado.isBlank() || it.estado == it.paisNome) "zzz" else k(it.estado) }.then(c))
            else -> l.sortedWith(c)
        }
    }

    /** Ordem padrão dentro de grupos dados (ex.: estado já conferido no mapa); grupos em ordem alfabética, "sem região" por último. */
    fun ordenarPor(l: List<Estacao>, grupo: (Estacao) -> String, ultimo: String): List<Estacao> {
        val k = memo()
        return l.sortedWith(compareBy<Estacao>({ if (grupo(it) == ultimo) 1 else 0 }, { k(grupo(it)) }).then(PADRAO))
    }

    // ---------- listas por região (todas as rádios no ar) ----------
    /** Todas as rádios no ar de um país, agrupadas por estado. */
    fun listaPais(cc: String, cb: (List<Estacao>, String) -> Unit) {
        // em páginas de 500: a lista aparece em segundos e cresce até ter todas (país grande tem milhares)
        emSegundoPlano {
            val todas = LinkedHashMap<String, Estacao>(); var erro = ""; var off = 0
            while (off < 6000) {
                // a 1ª página é pequena: as 100 mais votadas aparecem logo, e o resto entra enquanto o usuário já escolhe
                val pagina = if (off == 0) 100 else 500; val veio: Int
                try { veio = ler("$API?countrycode=$cc&hidebroken=true&order=votes&reverse=true&limit=$pagina&offset=$off", todas) } catch (e: Throwable) { erro = "Não consegui buscar: " + Net.why(e); break }
                val fim = veio < pagina
                val l = ordenar(todas.values.toList(), porEstado = true)
                val m = if (fim) "" else "Carregando mais rádios… ${todas.size} até agora"
                if (fim) memoria["pais|$cc"] = l
                aoPrincipal { cb(l, m) }
                if (fim) break
                off += pagina
            }
            if (todas.isEmpty()) aoPrincipal { cb(emptyList(), erro.ifBlank { "Nenhuma rádio no ar neste país agora." }) }
        }
    }
    /** Endereços da lista de um estado (com e sem acento), iguais para listaEstado e listaCidade: assim o cache e o download são um só. */
    private fun urlsEstado(cc: String, estado: String) = listOf(estado, semAcento(estado)).distinct().filter { it.isNotBlank() }
        .map { st -> "$API?" + (if (cc.isBlank()) "" else "countrycode=$cc&") + "state=" + enc(st) + "&hidebroken=true&order=name&limit=2000" }
    /** Todas as rádios no ar de um estado/região (com e sem acento no nome). */
    fun listaEstado(cc: String, estado: String, cb: (List<Estacao>, String) -> Unit) {
        emSegundoPlano {
            val todas = LinkedHashMap<String, Estacao>(); var erro = ""
            lerVarios(urlsEstado(cc, estado), todas)?.let { e -> erro = "Não consegui buscar: " + Net.why(e) }
            val l = ordenar(todas.values.toList())
            if (l.isNotEmpty()) memoria["estado|$cc|$estado"] = l
            aoPrincipal { cb(l, if (l.isEmpty() && erro.isBlank()) "Nenhuma rádio no ar em $estado agora." else erro) }
        }
    }
    /** Rádios de uma cidade: as que ficam até 35 km (posição informada) ou citam a cidade no nome. */
    fun listaCidade(cc: String, cidade: String, estado: String, lat: Double, lon: Double, cb: (List<Estacao>, String) -> Unit) {
        emSegundoPlano {
            val todas = LinkedHashMap<String, Estacao>(); var erro = ""
            // mesma busca do estado que a página pede junto (listaEstado): baixa uma vez só, e o nome da cidade em paralelo
            lerVarios(urlsEstado(cc, estado), todas, opcionais = listOf("$API?countrycode=$cc&name=" + enc(cidade) + "&hidebroken=true&limit=200"))
                ?.let { e -> erro = "Não consegui buscar: " + Net.why(e) }
            val nc = chave(cidade)
            val l = todas.values.filter { e ->
                if (!e.lat.isNaN() && !e.lon.isNaN() && !(e.lat == 0.0 && e.lon == 0.0)) { e.km = distancia(lat, lon, e.lat, e.lon); e.km <= 35.0 }
                else nc.length >= 3 && chave("${e.nome} ${e.tags}").contains(nc)
            }
            val pronta = ordenar(l)
            if (todas.isNotEmpty()) memoria["cidade|$cc|$cidade|$estado"] = pronta
            aoPrincipal { cb(pronta, if (l.isEmpty() && erro.isBlank()) "Nenhuma rádio no ar em $cidade agora." else erro) }
        }
    }

    /** Resultado de uma busca por região: país, estado ou cidade. */
    class Regiao(val tipo: String, val titulo: String, val cc: String, val estado: String = "", val cidade: String = "", val lat: Double = Double.NaN, val lon: Double = Double.NaN,
                 /** false = o mapa só achou um nome parecido ("CBN" virava Cirebon, na Indonésia) */ val exata: Boolean = true)

    private val ESTADOS_BR = listOf("AC" to "Acre", "AL" to "Alagoas", "AP" to "Amapá", "AM" to "Amazonas", "BA" to "Bahia", "CE" to "Ceará", "DF" to "Distrito Federal",
        "ES" to "Espírito Santo", "GO" to "Goiás", "MA" to "Maranhão", "MT" to "Mato Grosso", "MS" to "Mato Grosso do Sul", "MG" to "Minas Gerais", "PA" to "Pará",
        "PB" to "Paraíba", "PR" to "Paraná", "PE" to "Pernambuco", "PI" to "Piauí", "RJ" to "Rio de Janeiro", "RN" to "Rio Grande do Norte", "RS" to "Rio Grande do Sul",
        "RO" to "Rondônia", "RR" to "Roraima", "SC" to "Santa Catarina", "SP" to "São Paulo", "SE" to "Sergipe", "TO" to "Tocantins")
    fun nomeEstadoBR(uf: String) = ESTADOS_BR.firstOrNull { it.first == uf.uppercase() }?.second ?: ""
    fun ufBR(nome: String) = ESTADOS_BR.firstOrNull { chave(it.second) == chave(nome) }?.first ?: ""

    /** Nome do país (em português ou inglês) → código ISO. */
    fun codigoPais(q: String): String {
        val k = chave(q); if (k.isBlank()) return ""
        PAISES.firstOrNull { it.first.isNotBlank() && chave(it.second) == k }?.let { return it.first }
        val pt = java.util.Locale("pt", "BR")
        for (cc in java.util.Locale.getISOCountries()) {
            val l = java.util.Locale("", cc)
            if (chave(l.getDisplayCountry(pt)) == k || chave(l.getDisplayCountry(java.util.Locale.ENGLISH)) == k) return cc
        }
        return ""
    }

    /**
     * Entende o que foi digitado como região: país ("Japão"), estado do Brasil ("Minas Gerais", "MG"),
     * estado/região de fora ("California") ou cidade ("Macaé"). null = não é região (buscar pelo nome da rádio).
     */
    fun resolverRegiao(q: String, cb: (Regiao?) -> Unit) {
        val t = q.trim(); if (t.isBlank()) return cb(null)
        codigoPais(t).takeIf { it.isNotBlank() }?.let { cc -> return cb(Regiao("pais", java.util.Locale("", cc).getDisplayCountry(java.util.Locale("pt", "BR")), cc)) }
        val uf = if (t.length == 2) t.uppercase().takeIf { nomeEstadoBR(it).isNotBlank() } else ufBR(t).takeIf { it.isNotBlank() }
        if (uf != null) return cb(Regiao("estado", nomeEstadoBR(uf) + " – Brasil", "BR", nomeEstadoBR(uf)))
        Weather.search(t) { l, _ ->
            val k = chave(t)
            // região de fora com o mesmo nome (ex.: "California", "Ontario")
            val reg = l.firstOrNull { chave(it.region) == k }
            val p = l.firstOrNull { chave(it.name) == k } ?: l.firstOrNull()
            when {
                reg != null && (p == null || chave(p.name) != k) -> { val cc = codigoPais(reg.country); cb(Regiao("estado", reg.region + " – " + reg.country, cc, reg.region)) }
                p != null -> { val cc = codigoPais(p.country).ifBlank { "BR" }; cb(Regiao("cidade", p.name + ", " + p.region + " – " + p.country, cc, p.region, p.name, p.lat, p.lon, exata = chave(p.name) == k)) }
                else -> cb(null)
            }
        }
    }
    /** Lista completa da região encontrada. */
    fun listaRegiao(r: Regiao, cb: (List<Estacao>, String) -> Unit) = when (r.tipo) {
        "pais" -> listaPais(r.cc, cb)
        "estado" -> listaEstado(r.cc, r.estado, cb)
        else -> listaCidade(r.cc, r.cidade, r.estado, r.lat, r.lon, cb)
    }

    /** Busca pelo nome da rádio, dentro de um país (cc) ou no mundo todo (cc vazio), em ordem padrão. */
    fun buscarEstacao(q: String, cc: String, cb: (List<Estacao>, String) -> Unit) {
        emSegundoPlano {
            val todas = LinkedHashMap<String, Estacao>(); var erro = ""
            val pre = if (cc.isBlank()) "" else "countrycode=$cc&"
            lerVarios(listOf(q.trim(), semAcento(q.trim())).map { n -> "$API?" + pre + "name=" + enc(n) + "&hidebroken=true&order=clickcount&reverse=true&limit=300" }, todas)
                ?.let { e -> erro = "Não consegui buscar: " + Net.why(e) }
            val l = ordenar(todas.values.toList())
            aoPrincipal { cb(l, if (l.isEmpty() && erro.isBlank()) "Nenhuma rádio no ar com esse nome." else erro) }
        }
    }

    /**
     * Busca livre (tela de reprodução): o texto pode ser rádio, cidade, estado ou país.
     * País e estado valem direto. Cidade só vale quando o nome é igual e fica no país da lista; senão vem primeiro o nome da
     * rádio (no país e depois no mundo). Nunca termina calada: ou há rádios, ou há uma mensagem. cb(lista, título, mensagem)
     */
    fun buscaLivre(q: String, cc: String,
                   resolver: (String, (Regiao?) -> Unit) -> Unit = ::resolverRegiao,
                   porNome: (String, String, (List<Estacao>, String) -> Unit) -> Unit = ::buscarEstacao,
                   lista: (Regiao, (List<Estacao>, String) -> Unit) -> Unit = { r, f -> listaRegiao(r, f) },
                   cb: (List<Estacao>, String, String) -> Unit) = resolver(q) { rg ->
        val nada = "Não achei rádio, cidade nem estado com \"${q.trim()}\"."
        fun regiaoOuNada(erro: String) { if (rg != null) lista(rg) { l, m -> cb(l, if (l.isEmpty()) "" else rg.titulo, if (l.isEmpty()) m.takeIf { it.startsWith("Não consegui") } ?: nada else m) } else cb(emptyList(), "", erro) }
        when {
            rg != null && rg.exata && rg.tipo != "cidade" -> lista(rg) { l, m -> cb(l, rg.titulo, m.ifBlank { if (l.isEmpty()) "Nenhuma rádio no ar em ${rg.titulo} agora." else "" }) }
            rg != null && rg.exata && rg.cc == cc.ifBlank { "BR" } -> porNome(q, cc) { nomes, _ -> lista(rg) { daCidade, _ ->
                val ids = daCidade.map { it.id }.toHashSet(); val junto = daCidade + nomes.filter { it.id !in ids }
                if (junto.isNotEmpty()) cb(junto, rg.titulo, "")
                else if (rg.estado.isBlank()) cb(emptyList(), "", nada)
                else lista(Regiao("estado", rg.estado, rg.cc, rg.estado)) { l, m -> cb(l, "${rg.cidade} e ${rg.estado}", m.ifBlank { if (l.isEmpty()) nada else "" }) }
            } }
            else -> porNome(q, cc) { nomes, e1 ->
                if (nomes.isNotEmpty()) cb(nomes, "", "")
                else if (cc.isBlank()) regiaoOuNada(e1.takeIf { it.startsWith("Não consegui") } ?: nada)
                else porNome(q, "") { mundo, e2 -> if (mundo.isNotEmpty()) cb(mundo, "", "") else regiaoOuNada(e2.takeIf { it.startsWith("Não consegui") } ?: nada) }
            }
        }
    }

    // ---------- de onde a rádio transmite ----------
    /** Cidade de origem pela posição informada (BigDataCloud, sem chave), guardada para não repetir. */
    private val cidades = HashMap<String, String>()
    var cidadeRev by mutableIntStateOf(0); private set
    fun cidadeDe(e: Estacao): String? {
        if (e.lat.isNaN() || e.lon.isNaN() || (e.lat == 0.0 && e.lon == 0.0)) return null
        val k = "%.3f,%.3f".format(java.util.Locale.US, e.lat, e.lon)
        cidades[k]?.let { return it.ifBlank { null } }
        cidades[k] = ""
        cidadeFila.execute {
            val c = try {
                val o = org.json.JSONObject(Net.text("https://api.bigdatacloud.net/data/reverse-geocode-client?latitude=${e.lat}&longitude=${e.lon}&localityLanguage=pt"))
                o.optString("city").ifBlank { o.optString("locality") }
            } catch (x: Throwable) { "" }
            aoPrincipal { cidades[k] = c; cidadeRev++ }
        }
        return null
    }

    /** Países das rádios internacionais (código ISO → nome). "" = as mais ouvidas do mundo. */
    val PAISES = listOf("" to "Mundo", "PT" to "Portugal", "US" to "EUA", "GB" to "Reino Unido", "FR" to "França", "ES" to "Espanha",
        "IT" to "Itália", "DE" to "Alemanha", "AR" to "Argentina", "MX" to "México", "CA" to "Canadá", "JP" to "Japão")

    /** Rádios internacionais públicas (Radio Browser, sem chave): as mais ouvidas do país, só as que estavam no ar. */
    fun buscarPais(cc: String, cb: (List<Estacao>, String) -> Unit) {
        emSegundoPlano {
            val todas = LinkedHashMap<String, Estacao>(); var erro = ""
            try { ler(API + "?" + (if (cc.isBlank()) "" else "countrycode=$cc&") + "hidebroken=true&order=clickcount&reverse=true&limit=" + (if (cc.isBlank()) 150 else 60), todas) }
            catch (e: Throwable) { erro = "Não consegui buscar: " + Net.why(e) }
            android.os.Handler(android.os.Looper.getMainLooper()).post { cb(todas.values.toList(), if (todas.isEmpty() && erro.isBlank()) "Nenhuma rádio no ar neste país agora." else erro) }
        }
    }

    /** Busca pelo nome da rádio no Brasil inteiro (ex.: "Jovem Pan", "CBN"), as mais ouvidas primeiro. */
    fun buscarNome(q: String, cb: (List<Estacao>, String) -> Unit) {
        emSegundoPlano {
            val todas = LinkedHashMap<String, Estacao>(); var erro = ""
            try { ler("$API?countrycode=BR&name=" + URLEncoder.encode(q.trim(), "UTF-8") + "&hidebroken=true&order=clickcount&reverse=true&limit=80", todas) }
            catch (e: Throwable) { erro = "Não consegui buscar: " + Net.why(e) }
            if (todas.size < 5 && erro.isBlank()) try { // sem acento também ("Sao Paulo")
                ler("$API?countrycode=BR&name=" + URLEncoder.encode(semAcento(q.trim()), "UTF-8") + "&hidebroken=true&order=clickcount&reverse=true&limit=80", todas)
            } catch (e: Throwable) {}
            if (todas.size < 5 && erro.isBlank()) try { // rádios de fora também (ex.: "BBC", "Radio France")
                ler("$API?name=" + URLEncoder.encode(q.trim(), "UTF-8") + "&hidebroken=true&order=clickcount&reverse=true&limit=60", todas)
            } catch (e: Throwable) {}
            android.os.Handler(android.os.Looper.getMainLooper()).post { cb(todas.values.toList(), if (todas.isEmpty() && erro.isBlank()) "Nenhuma rádio no ar com esse nome." else erro) }
        }
    }

    private fun semAcento(t: String) = Normalizer.normalize(t, Normalizer.Form.NFD).replace(RX_ACENTO, "")

    private fun distancia(a: Double, b: Double, c: Double, d: Double): Double {
        val r = 6371.0; val dLat = Math.toRadians(c - a); val dLon = Math.toRadians(d - b)
        val h = Math.sin(dLat / 2).let { it * it } + Math.cos(Math.toRadians(a)) * Math.cos(Math.toRadians(c)) * Math.sin(dLon / 2).let { it * it }
        return 2 * r * Math.asin(Math.sqrt(h))
    }

    /**
     * Rádios da cidade escolhida: as que ficam perto (até 90 km, quando a rádio informa a localização)
     * ou que citam a cidade no nome, primeiro; depois as mais ouvidas do estado. Só as que estavam no ar no último teste.
     */
    fun buscar(cidade: String, estadoUf: String, lat: Double?, lon: Double?, cb: (perto: List<Estacao>, estado: List<Estacao>, erro: String) -> Unit) {
        emSegundoPlano {
            val todas = LinkedHashMap<String, Estacao>()
            var erro = ""
            lerVarios(listOf(estadoUf, semAcento(estadoUf)).distinct().filter { it.isNotBlank() }
                .map { st -> "$API?countrycode=BR&state=" + URLEncoder.encode(st, "UTF-8") + "&hidebroken=true&order=clickcount&reverse=true&limit=400" }, todas)
                ?.let { e -> erro = "Não consegui buscar as rádios: " + Net.why(e) }
            val nomeCidade = semAcento(cidade.substringBefore(',')).lowercase().trim()
            val perto = ArrayList<Estacao>(); val resto = ArrayList<Estacao>()
            for (e in todas.values) {
                if (lat != null && lon != null && !e.lat.isNaN() && !e.lon.isNaN()) e.km = distancia(lat, lon, e.lat, e.lon)
                val cita = nomeCidade.length >= 3 && semAcento("${e.nome} ${e.tags}").lowercase().contains(nomeCidade)
                if ((e.km in 0.0..90.0) || cita) perto.add(e) else resto.add(e)
            }
            perto.sortWith(compareBy({ if (it.km < 0) 999.0 else it.km }, { -it.votos }))
            android.os.Handler(android.os.Looper.getMainLooper()).post { cb(perto, resto.take(120), if (todas.isEmpty() && erro.isBlank()) "Nenhuma rádio online encontrada para este estado." else erro) }
        }
    }
}

/** Página Rádio: cidade escolhida, rádios por perto e do estado, e a barra "tocando agora". */
@androidx.annotation.OptIn(UnstableApi::class)
/** Os três filtros do Rádio: cada um tem o seu ambiente na tela e as rádios que combinam com ele. */
private enum class Cena(val id: String, val titulo: String, val img: Int) {
    NACIONAL("nacional", "Nacional", R.drawable.radio_nacional),
    INTERNACIONAL("ferias", "Internacional", R.drawable.radio_ferias),
    MUNDO("mundo", "Mundo", R.drawable.radio_mundo)
}

private val VIDRO = Color(0x2EFFFFFF)
private val VIDRO_BORDA = Color(0x40FFFFFF)
private val VIDRO_ESCURO = Color(0x99101420)
// véus mais transparentes (pedido no simulador: "opacidade mais transparente, mas as fontes vivas e nítidas"):
// só o fundo do vidro fica mais claro; o texto continua branco cheio
// blocos em vidro bem transparente (nota de 27/11): o cenário aparece por trás, as letras continuam nítidas
private val VEU_MEDIO = Color(0x4D101420)
private val VEU_LEVE = Color(0x30101420)

/** Cores do vidro por tema: Férias azul-escuro (era branco: a letra branca sumia sobre o céu claro), Salão clássico âmbar e dourado, Noite lilás. */
private class PaletaVidro(val base: Color, val borda: Color, val destaque: Color, val brilho: Color)
private fun paleta(id: String) = when (id) {
    "salao" -> PaletaVidro(Color(0xFF2A1C10), Color(0x66E8C27A), Color(0xFFF1D08E), Color(0x40E8C27A))
    "noite" -> PaletaVidro(Color(0xFF141A33), Color(0x559C8CFF), Color(0xFFCFC6FF), Color(0x408F7BFF))
    else -> PaletaVidro(Color(0xFF0B1826), Color(0x55FFFFFF), Color(0xFFDCEEFF), Color(0x337FD3FF))
}
private val NOMES_VIDRO = listOf("leve", "médio", "forte")
private val VEU_VIDRO = Color(0x26000000)
private val CAMPO_BUSCA = Color(0x59000000)
private fun alfaDoVidro(nivel: Int) = listOf(.27f, .44f, .68f)[nivel.coerceIn(0, 2)]
/** Cor que aparece atrás da letra quando o cenário ali tem a cor [cena] (para medir o contraste). */
internal fun vidroSobre(id: String, nivel: Int, cena: Color) = paleta(id).base.copy(alpha = alfaDoVidro(nivel)).compositeOver(VEU_VIDRO.compositeOver(cena))
internal fun buscaSobre(vidro: Color) = CAMPO_BUSCA.compositeOver(vidro)
/** Vidro do tema com a intensidade escolhida (0 leve, 1 médio, 2 forte): base translúcida, borda fina e um fio de luz em cima. */
private fun Modifier.vidroTema(p: PaletaVidro, nivel: Int, r: androidx.compose.ui.unit.Dp = 16.dp): Modifier {
    val forma = RoundedCornerShape(r)
    return this.shadow(10.dp, forma, ambientColor = p.brilho, spotColor = p.brilho).clip(forma)
        .background(VEU_VIDRO).background(p.base.copy(alpha = alfaDoVidro(nivel)))
        .background(androidx.compose.ui.graphics.Brush.verticalGradient(0f to Color(0x30FFFFFF), .12f to Color.Transparent))
        .border(1.dp, p.borda, forma)
}

/** Onda em barras (amarelo → azul) do bloco "no ar", pulsando com o grave da rádio. */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun OndaBarras(tocando: Boolean, modifier: Modifier) {
    val nivel = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val tempo = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    LaunchedEffect(tocando) {
        nivel.floatValue = 0f
        if (!tocando) return@LaunchedEffect
        var v = 0f; var t0 = 0L
        while (true) {
            androidx.compose.runtime.withFrameNanos { n -> if (t0 == 0L) t0 = n; tempo.floatValue = (n - t0) / 1e9f }
            val g = Radio.grave; v = if (g > v) v + (g - v) * .55f else v * .9f; nivel.floatValue = v
        }
    }
    androidx.compose.foundation.Canvas(modifier) {
        val n = nivel.floatValue; val t = tempo.floatValue
        val qtd = (size.width / 5.dp.toPx()).toInt().coerceAtLeast(24)
        for (i in 0 until qtd) {
            val u = i / (qtd - 1f); val env = Math.pow(Math.sin(Math.PI * u), .7).toFloat()
            val ruido = .5f + .5f * kotlin.math.sin(i * 1.7f + t * 6.1f) * kotlin.math.sin(i * .63f - t * 3.3f)
            val a = if (tocando) (.18f + .82f * ruido * (.55f + n * .9f)) * env else .08f * env
            val hh = (a * size.height * .92f).coerceAtLeast(2.dp.toPx())
            val cor = Color.hsl(46f + u * 160f, .85f - u * .1f, .62f - u * .04f).copy(alpha = if (tocando) .95f else .5f)
            drawRect(cor, androidx.compose.ui.geometry.Offset(u * (size.width - 3.dp.toPx()), (size.height - hh) / 2), androidx.compose.ui.geometry.Size(2.2.dp.toPx(), hh))
        }
    }
}

/** Painel de vidro (glassmorphism): fundo claro translúcido sobre um véu escuro, borda fina e cantos redondos. */
private fun Modifier.vidro(r: androidx.compose.ui.unit.Dp = 18.dp, veu: Color = VIDRO_ESCURO) = this.clip(RoundedCornerShape(r)).background(veu).background(VIDRO).border(1.dp, VIDRO_BORDA, RoundedCornerShape(r))

/** Botão redondo da barra (ícone + rótulo opcional), com foco para o controle remoto. */
@Composable
private fun BotaoBarra(icone: String, rotulo: String?, ativo: Boolean = false, grande: Boolean = false, locked: Boolean, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    Column(
        Modifier.clip(RoundedCornerShape(16.dp)).background(if (f) Color(0x38FFFFFF) else Color.Transparent)
            .border(if (f) 2.dp else 0.dp, if (f) Color.White else Color.Transparent, RoundedCornerShape(16.dp))
            .focusProperties { canFocus = !locked }
            .onFocusChanged { val n = it.isFocused; if (n && !f) Sfx.tick(); f = n }
            .clickable(remember { MutableInteractionSource() }, null) { Sfx.ok(); onClick() }
            .padding(horizontal = 14.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        if (grande) Box(Modifier.size(54.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color(0xFFD8ECFF)), contentAlignment = Alignment.Center) { Icon(icone, Color(0xFF0B1020), 26.dp) }
        else Icon(icone, if (ativo) Color(0xFFFF8FB8) else Color.White, 26.dp)
        if (rotulo != null) T(rotulo, 12, Color.White, FontWeight.SemiBold, modifier = Modifier.padding(top = 3.dp))
    }
}

/** Botão redondo de 44 dp do layout slim (só ícone, com o nome para o leitor de tela). */
@Composable
private fun BotaoSlim(icone: String, nome: String, ativo: Boolean = false, cor: Color = Color.White, locked: Boolean, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }; val redondo = androidx.compose.foundation.shape.CircleShape
    Box(Modifier.size(44.dp).clip(redondo).background(if (ativo) Color(0xFFDCEEFF) else if (f) Color(0x38FFFFFF) else Color.Transparent)
        .border(if (f) 2.dp else 0.dp, if (f) Color.White else Color.Transparent, redondo)
        .focusProperties { canFocus = !locked }
        .onFocusChanged { val n = it.isFocused; if (n && !f) Sfx.tick(); f = n }
        .clickable(remember { MutableInteractionSource() }, null, onClickLabel = nome) { Sfx.ok(); onClick() }
        .semantics { contentDescription = nome }, contentAlignment = Alignment.Center) { Icon(icone, if (ativo) Color(0xFF0B1020) else cor, 21.dp) }
}

/** Ondas de som (equalizador desenhado): mexem só enquanto a rádio toca; parada, fica uma linha calma. */
/**
 * Onda de rádio (três arcos saindo de um ponto, como o símbolo de transmissão) dos dois lados dos controles.
 * Pulsa com o grave da música (bumbo/surdo) medido no player; cores vivas e nítidas. Parada: arcos fixos e apagados.
 * O nível é lido dentro do desenho, então cada quadro só redesenha (não recompõe a tela).
 */
@Composable
private fun OndaRadio(tocando: Boolean, espelhada: Boolean, modifier: Modifier) {
    val nivel = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    LaunchedEffect(tocando) {
        nivel.floatValue = 0f
        if (!tocando) return@LaunchedEffect
        var v = 0f
        while (true) {
            androidx.compose.runtime.withFrameNanos { }
            val g = Radio.grave
            v = if (g > v) v + (g - v) * .55f else v * .9f
            nivel.floatValue = v
        }
    }
    androidx.compose.foundation.Canvas(modifier) {
        val n = nivel.floatValue
        val cx = if (espelhada) size.width - 4.dp.toPx() else 4.dp.toPx(); val cy = size.height / 2
        val cores = arrayOf(Color.White, Color(0xFF5AA8FF), Color(0xFFB48CFF))
        val inicio = if (espelhada) 135f else -45f
        for (i in 0 until 3) {
            val r = size.height * (.2f + i * .15f) * (1f + n * (.16f + i * .08f))
            val forca = if (tocando) (.55f + .45f * (n * (1.25f - i * .2f)).coerceIn(0f, 1f)) else .32f
            drawArc(cores[i].copy(alpha = forca), inicio, 90f, false, androidx.compose.ui.geometry.Offset(cx - r, cy - r), androidx.compose.ui.geometry.Size(r * 2, r * 2),
                style = androidx.compose.ui.graphics.drawscope.Stroke(width = (3.4f - i * .7f).dp.toPx() * (1f + n * .45f), cap = androidx.compose.ui.graphics.StrokeCap.Round))
        }
        drawCircle(Color.White.copy(alpha = if (tocando) .95f else .45f), 2.6.dp.toPx() * (1f + n * .5f), androidx.compose.ui.geometry.Offset(cx, cy))
    }
}

/** Grupos da lista de Estações pela localização (na ordem em que aparecem): o lugar vai só no cabeçalho. */
private fun agrupar(l: List<Estacao>, cena: Cena): List<Pair<String, List<Estacao>>> {
    val m = LinkedHashMap<String, ArrayList<Estacao>>()
    l.forEach { e ->
        val k = if (cena == Cena.MUNDO) e.paisNome.ifBlank { e.pais } else e.cidade.ifBlank { e.estado }.ifBlank { e.paisNome }
        m.getOrPut(k.trim()) { ArrayList() }.add(e)
    }
    return m.map { it.key to it.value }
}

/**
 * Ondas do mar atrás da barra de baixo: três camadas de onda que sobem com o grave (bumbo/surdo) e dão um
 * "pulso" de brilho na batida. Lê o grave dentro do desenho (só redesenha, não recompõe). Parada: mar calmo.
 */
@Composable
private fun OndasOceano(tocando: Boolean, modifier: Modifier) {
    val nivel = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val pulso = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val fase = remember { androidx.compose.runtime.mutableFloatStateOf(0f) }
    LaunchedEffect(tocando) {
        var v = 0f; var media = 0f; var ult = 0L
        while (true) {
            androidx.compose.runtime.withFrameNanos { t ->
                val dt = if (ult == 0L) 0.016f else ((t - ult) / 1e9f).coerceAtMost(.05f); ult = t
                val g = if (tocando) Radio.grave else 0f
                v = if (g > v) v + (g - v) * .5f else v * .92f
                // batida: o grave passa bem acima da média recente
                if (g > media * 1.45f + .12f) pulso.floatValue = 1f else pulso.floatValue *= .9f
                media = media * .96f + g * .04f
                nivel.floatValue = v
                fase.floatValue += dt * (0.8f + v * 2.2f)
            }
        }
    }
    androidx.compose.foundation.Canvas(modifier) {
        val n = nivel.floatValue; val f = fase.floatValue; val p = pulso.floatValue
        val cores = arrayOf(Color(0xFF3D8BFF), Color(0xFF5AA8FF), Color(0xFFB48CFF), Color(0xFF7FE3FF))
        for (camada in 0 until 4) {
            // o grave levanta as ondas: a da frente responde mais forte e volta macio
            val amp = size.height * (.05f + camada * .022f) * (1f + n * (3.2f - camada * .4f))
            val base = size.height * (.6f + camada * .1f)
            val comp = size.width / (1.1f + camada * .4f)
            val path = androidx.compose.ui.graphics.Path().apply {
                moveTo(0f, size.height)
                var x = 0f
                while (x <= size.width + 8f) {
                    val y = base - amp * kotlin.math.sin((x / comp) * 6.283f + f * (1f + camada * .35f) + camada)
                    lineTo(x, y); x += 8f
                }
                lineTo(size.width, size.height); close()
            }
            drawPath(path, cores[camada].copy(alpha = ((.14f + camada * .045f) * (if (tocando) 1f + p * 1.2f else .6f)).coerceAtMost(1f)))
        }
        if (p > .05f) drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(0f to Color.Transparent, 1f to Color(0xFFB48CFF).copy(alpha = .18f * p)))
    }
}

/** Linha de uma rádio na lista de Estações. */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun LinhaEstacao(ctx: Context, e: Estacao, locked: Boolean) {
    var f by remember { mutableStateOf(false) }
    val ativo = Radio.tocando?.id == e.id
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (f) Color(0x38FFFFFF) else if (ativo) Color(0x1FFFFFFF) else Color.Transparent)
            .border(if (f) 2.dp else 0.dp, if (f) Color.White else Color.Transparent, RoundedCornerShape(10.dp))
            .focusProperties { canFocus = !locked }
            .onFocusChanged { val n = it.isFocused; if (n && !f) Sfx.tick(); f = n }
            .clickable(remember { MutableInteractionSource() }, null) { Sfx.ok(); Radio.tocar(ctx, e) }
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        LogoArte(e.nome, e.logo, Modifier.size(24.dp).clip(RoundedCornerShape(6.dp)), pad = 2.dp, tamanhoNome = 6) { ModeloCard(Modelo.RADIO, e.nome, Modifier.fillMaxSize(), aoVivo = false) }
        T(e.nome, 13, Color.White, if (ativo) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1, modifier = Modifier.weight(1f))
        if (Radio.favorita(e)) T("♥", 11, Color(0xFFFF8FB8), FontWeight.Bold)
        if (ativo) T("NO AR", 9, Color(0xFFF2C14E), FontWeight.Bold)
    }
}

private val SOMBRA_REPRODUCAO = androidx.compose.ui.graphics.Shadow(Color(0xF2000000), androidx.compose.ui.geometry.Offset(0f, 1.5f), 6f)

/** Tela de reprodução: o cenário escolhido na Temática (vidro sobre a paisagem), aberta pelo botão da tela inicial do Rádio. */
@Composable
fun TelaReproducao(st: AppState, locked: Boolean, tema: Int, video: Int?, troca: Int?, temaId: String, aoVoltar: () -> Unit) {
    val ctx = LocalContext.current
    var cena by remember { mutableStateOf(Cena.values().firstOrNull { it.id == (try { PP.sp.getString("radioCena", "") } catch (e: Throwable) { "" }) } ?: Cena.NACIONAL) }
    var perto by remember { mutableStateOf(Radio.lembradaCidade(PP.radioCidade.substringBefore(','), PP.radioEstado)) }
    var doEstado by remember { mutableStateOf(Radio.lembradoEstado(PP.radioEstado) ?: emptyList()) }
    var erro by remember { mutableStateOf("") }
    var opcoes by remember { mutableStateOf<List<Weather.Place>>(emptyList()) }
    var busca by remember { mutableStateOf("") }
    var buscaMsg by remember { mutableStateOf("") }
    var achadas by remember { mutableStateOf<List<Estacao>?>(null) }
    var pais by remember { mutableStateOf("PT") }
    var doPais by remember { mutableStateOf<List<Estacao>?>(null) }
    var paisMsg by remember { mutableStateOf("") }
    var doMundo by remember { mutableStateOf<List<Estacao>?>(null) }
    var mundoMsg by remember { mutableStateOf("") }
    // esta tela tem os botões dela no canto de cima: o relógio sai enquanto ela estiver aberta
    androidx.compose.runtime.DisposableEffect(Unit) { st.relogio = false; st.telaCheia = true; onDispose { st.relogio = true; st.telaCheia = false } }
    var soFavoritas by remember { mutableStateOf(false) }
    var filtroAberto by remember { mutableStateOf(false) }
    // nota do simulador (27/11): botão para ocultar a lista de Estações; um botão pequeno "Estações" traz de volta
    var estOculta by remember { mutableStateOf(false) }
    var slimAberta by remember { mutableStateOf(false) }   // celular deitado: o cenário aparece inteiro; Estações abre no trilho
    var regiaoTitulo by remember { mutableStateOf("") }
    var avisos by remember { mutableStateOf(try { PP.sp.getBoolean("radioAvisos", true) } catch (e: Throwable) { true }) }
    LaunchedEffect(cena, pais) {
        when (cena) {
            Cena.INTERNACIONAL -> { doPais = Radio.lembradoPais(pais); paisMsg = ""; Radio.listaPais(pais) { l, m -> doPais = l; paisMsg = m } }
            Cena.MUNDO -> if (doMundo == null) Radio.buscarPais("") { l, m -> doMundo = Radio.ordenar(l, porPais = true); mundoMsg = m }
            Cena.NACIONAL -> {}
        }
    }
    // sino ligado: avisa quando a rádio cai ou volta
    LaunchedEffect(Radio.estado) { if (avisos && Radio.estado.startsWith("Esta rádio")) st.say(Radio.estado) }
    if (PP.radioEstado.isBlank()) { PP.radioCidade = "Rio de Janeiro, Rio de Janeiro"; PP.radioEstado = "Rio de Janeiro"; PP.radioPos = "-22.9068,-43.1729" }
    val pos = PP.radioPos.split(',').mapNotNull { it.toDoubleOrNull() }
    LaunchedEffect(PP.radioCidade) {
        perto = Radio.lembradaCidade(PP.radioCidade.substringBefore(','), PP.radioEstado); erro = ""
        Radio.listaCidade("BR", PP.radioCidade.substringBefore(','), PP.radioEstado, pos.getOrNull(0) ?: Double.NaN, pos.getOrNull(1) ?: Double.NaN) { p, m -> perto = p; erro = m }
        Radio.listaEstado("BR", PP.radioEstado) { e, m -> doEstado = e; if (erro.isBlank()) erro = m }
    }
    Radio.carregarFavoritas()
    // a lista de Estações: favoritas, resultado da busca ou as rádios do filtro
    val lista: List<Estacao>? = when {
        soFavoritas -> Radio.ordenar(Radio.favoritas)
        achadas != null -> achadas
        cena == Cena.NACIONAL -> perto?.let { (it + doEstado).distinctBy { e -> e.id } }
        cena == Cena.INTERNACIONAL -> doPais
        else -> doMundo
    }
    val msgLista = when {
        soFavoritas && Radio.favoritas.isEmpty() -> "Nenhuma favorita ainda. Toque no coração com uma rádio tocando."
        lista == null -> ""   // a espera em pixel aparece no lugar da lista
        lista.isEmpty() -> (if (achadas != null) buscaMsg else if (cena == Cena.NACIONAL) erro else if (cena == Cena.INTERNACIONAL) paisMsg else mundoMsg).ifBlank { "Nenhuma rádio no ar agora." }
        else -> ""
    }
    fun pular(d: Int) {
        val l = lista ?: return; if (l.isEmpty()) return
        val i = l.indexOfFirst { it.id == Radio.tocando?.id }
        Radio.tocar(ctx, l[((if (i < 0) 0 else i + d) % l.size + l.size) % l.size])
    }
    val local = when (cena) {
        Cena.NACIONAL -> PP.radioCidade.substringBefore(',') + ", " + uf(PP.radioEstado) + " - Brasil"
        Cena.INTERNACIONAL -> Radio.PAISES.firstOrNull { it.first == pais }?.second ?: "Internacional"
        Cena.MUNDO -> "Mais ouvidas do mundo"
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalSombraTexto provides SOMBRA_REPRODUCAO) { BoxWithConstraints(Modifier.fillMaxSize()) {
        // celular em pé: tudo empilhado (no ar em cima, Estações no meio, barra embaixo)
        val slim = maxHeight < 430.dp && maxWidth > maxHeight   // celular deitado, inclusive os pequenos (640 a 760 dp)
        val estreito = maxWidth < 760.dp && !slim
        // o ambiente do filtro escolhido, atrás de tudo
        // cenário do tema: vídeo em loop nas Férias; Noite e Salão clássico são animações em pixel art, iguais em todos os temas do app
        if (CenaPixel.tem(temaId)) FundoCenaPixel(temaId, Radio.tocando != null && !Radio.pausado && Radio.estado.isBlank(), Radio.tocando?.id)
        else if (video != null) VideoFundo(video, tema, Modifier.fillMaxSize(), troca, Radio.tocando?.id)
        else androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(tema), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        // em pé, a lista fica por cima do cenário inteiro: um véu para as letras não disputarem com o desenho
        if (estreito && CenaPixel.tem(temaId)) Box(Modifier.fillMaxSize().background(Color(0x59060310)))
        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(0f to Color(0x1F000000), .3f to Color.Transparent, .7f to Color.Transparent, 1f to Color(0x59000000))))
        val pal = remember(temaId) { paleta(temaId) }
        var nivelVidro by remember { mutableIntStateOf(try { PP.sp.getInt("radioVidro", 1) } catch (e: Throwable) { 1 }) }

        val tocandoAgora = Radio.tocando != null && !Radio.pausado && Radio.estado.isBlank()
        // busca por rádio, cidade, estado ou país; resultado que chega depois de outra busca é ignorado
        fun fazer(q: String) {
            busca = q; opcoes = emptyList(); achadas = null; soFavoritas = false; regiaoTitulo = ""
            if (q.isBlank()) { buscaMsg = ""; return }
            buscaMsg = "Procurando…"
            Radio.buscaLivre(q, when (cena) { Cena.NACIONAL -> "BR"; Cena.INTERNACIONAL -> pais; Cena.MUNDO -> "" }) { l, titulo, m ->
                if (busca == q) { achadas = l; regiaoTitulo = titulo; buscaMsg = m }
            }
        }
        // campo de busca (o "Novo bloco" da barra de baixo, pedido no simulador em 22/11: "usar como busca")
        val campoBusca: @Composable (Modifier) -> Unit = { m ->
            val reqBusca = remember { androidx.compose.ui.focus.FocusRequester() }
            var fb by remember { mutableStateOf(false) }
            Row(m.height(44.dp).clip(RoundedCornerShape(12.dp)).background(CAMPO_BUSCA)
                .border(if (fb) 2.dp else 1.dp, if (fb) Color.White else VIDRO_BORDA, RoundedCornerShape(12.dp))
                .focusRequester(reqBusca)
                .focusProperties { canFocus = !locked }
                .onFocusChanged { val n = it.isFocused; if (n && !fb) Sfx.tick(); fb = n }
                .clickable(remember { MutableInteractionSource() }, null) { Sfx.ok(); st.kb = KbTarget("Buscar", "", hint = "Nome da rádio, cidade, estado ou país", search = true, ret = reqBusca) { q -> fazer(q) } }
                .padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon("search", Color.White, 18.dp)
                TextoCabe(busca.ifBlank { "Buscar rádio ou região..." }, 14, Color.White, FontWeight.SemiBold, modifier = Modifier.padding(start = 8.dp))
            }
        }

        // ---- Estações (só a lista: a busca foi para a barra de baixo) ----
        val painel: @Composable (Modifier) -> Unit = { m -> Column(m.vidro(if (estreito) 18.dp else 4.dp, veu = if (estreito) VEU_LEVE else VEU_MEDIO).padding(if (estreito) 10.dp else 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                T(if (soFavoritas) "Favoritas" else if (regiaoTitulo.isNotBlank() && achadas != null) "Estações · $regiaoTitulo" else "Estações", 20, Color.White, FontWeight.Bold, maxLines = 1, modifier = Modifier.weight(1f))
                BotaoBarra("olho_off", "Ocultar", locked = locked) { estOculta = true }
            }
            if (buscaMsg.isNotBlank() && achadas == null) T(buscaMsg, 11, Color(0xD9FFFFFF))
            if (opcoes.isNotEmpty()) Column(Modifier.focusGroup(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                opcoes.take(4).forEach { p -> Btn(p.label, locked = locked) { PP.radioCidade = p.name + ", " + p.region; PP.radioEstado = p.region; PP.radioPos = "${p.lat},${p.lon}"; opcoes = emptyList(); busca = ""; st.say("Rádios de ${p.name}") } }
            }
            if (achadas != null) Btn("✕ Limpar busca", locked = locked) { achadas = null; busca = ""; buscaMsg = ""; regiaoTitulo = "" }
            if (cena == Cena.INTERNACIONAL && !soFavoritas && achadas == null) Row(Modifier.horizontalScroll(rememberScrollState()).focusGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Radio.PAISES.filter { it.first.isNotEmpty() }.forEach { (cc, nome) -> Chip(nome, pais == cc, locked) { pais = cc; achadas = null } }
            }
            if (lista == null) Carregando(Espera.RADIO, "Buscando rádios no ar…", Modifier.fillMaxWidth().padding(top = 24.dp))
            if (msgLista.isNotBlank()) T(msgLista, 12, Color(0xD9FFFFFF), lineHeight = 17)
            // a localização fica só no cabeçalho de cada grupo (cidade, estado ou país); as linhas mostram só a rádio
            val grupos = remember(lista) { agrupar(lista ?: emptyList(), cena) }
            androidx.compose.foundation.lazy.LazyColumn(Modifier.weight(1f).focusGroup(), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                grupos.forEach { (titulo, l) ->
                    if (titulo.isNotBlank()) item(key = "h:$titulo") {
                        Row(Modifier.fillMaxWidth().padding(start = 6.dp, top = 8.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Icon("pin", Color.White, 12.dp); T(titulo, 12, Color.White, FontWeight.Bold, maxLines = 1); T("· ${l.size}", 11, Color(0xE6FFFFFF))
                        }
                    }
                    items(l.size, key = { i -> l[i].id }) { i -> LinhaEstacao(ctx, l[i], locked) }
                }
            }
        } }

        val mostrar: @Composable (Modifier) -> Unit = { m -> Row(m.vidro(16.dp, veu = VEU_LEVE).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            BotaoBarra("lista", "Estações", locked = locked) { estOculta = false }
        } }
        // ---- o que está no ar (selo, local, rádio e o coração para favoritar) ----
        val noAr: @Composable (Modifier) -> Unit = { m -> Column(m, verticalArrangement = Arrangement.spacedBy(if (estreito) 5.dp else 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.clip(RoundedCornerShape(8.dp)).background(Color(0xFFD8ECFF)).padding(horizontal = 9.dp, vertical = 4.dp)) {
                    // letra escura em selo claro: sem a sombra dos outros textos
                    androidx.compose.runtime.CompositionLocalProvider(LocalSombraTexto provides null) { T(cena.titulo.uppercase() + " • " + if (Radio.tocando != null && !Radio.pausado) "AO VIVO" else "PARADA", 11, Color(0xFF0B1020), FontWeight.Bold) }
                }
                Icon("pin", Color.White, 16.dp)
                TextoCabe(local, 13, Color.White, FontWeight.SemiBold)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Radio.tocando?.let { e ->
                    TextoCabe(e.nome + (Radio.estado.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""), 15, Color.White, FontWeight.Bold, modifier = Modifier.weight(1f, fill = false))
                    BotaoBarra("heart", null, ativo = Radio.favorita(e), locked = locked) {
                        st.say(if (Radio.alternarFavorita(e)) "♥ ${e.nome} nas favoritas" else "${e.nome} saiu das favoritas")
                    }
                } ?: T("Escolha uma rádio na lista de Estações", 13, Color(0xD9FFFFFF), maxLines = 2)
            }
            if (Radio.faixa.isNotBlank() && Radio.tocando != null) TextoCabe("♪ " + Radio.faixa, 12, Color(0xE6FFFFFF))
        } }

        // ---- atalhos (antes no canto de cima): voltar, volume − e +, sino — agora na barra de baixo ----
        val atalhos: @Composable () -> Unit = {
            Row(Modifier.focusGroup(), verticalAlignment = Alignment.CenterVertically) {
                BotaoBarra("prev", null, locked = locked) { aoVoltar() }
                BotaoBarra("vol_menos", null, locked = locked) { Radio.mudarVolume(Radio.volume - .1f); st.say("Volume ${Math.round(Radio.volume * 100)}%") }
                BotaoBarra("vol_mais", null, locked = locked) { Radio.mudarVolume(Radio.volume + .1f); st.say("Volume ${Math.round(Radio.volume * 100)}%") }
                BotaoBarra("bell", null, ativo = !avisos, locked = locked) {
                    avisos = !avisos; try { PP.sp.edit().putBoolean("radioAvisos", avisos).apply() } catch (e: Throwable) {}
                    st.say(if (avisos) "Avisos da rádio ligados" else "Avisos da rádio desligados")
                }
            }
        }

        // ---- controles entre as duas ondas de rádio (pulsam com o grave) ----
        val controles: @Composable () -> Unit = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (estreito) 2.dp else 6.dp)) {
                OndaRadio(tocandoAgora, espelhada = true, Modifier.size(if (estreito) 30.dp else 44.dp, if (estreito) 44.dp else 60.dp))
                BotaoBarra("prev", null, locked = locked) { pular(-1) }
                BotaoBarra(if (Radio.tocando != null && !Radio.pausado) "pause" else "play", null, grande = true, locked = locked) {
                    if (Radio.tocando == null) pular(0) else Radio.alternar()
                }
                BotaoBarra("next", null, locked = locked) { pular(1) }
                OndaRadio(tocandoAgora, espelhada = false, Modifier.size(if (estreito) 30.dp else 44.dp, if (estreito) 44.dp else 60.dp))
            }
        }
        // menu do Filtro: escopo da lista e da busca (Nacional, Internacional, Mundo) e, no lugar do antigo botão, as Favoritas
        val menuFiltro: @Composable () -> Unit = {
            if (filtroAberto) Column(Modifier.padding(bottom = 8.dp).width(200.dp).vidro(14.dp).padding(6.dp).focusGroup(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                T("Buscar e listar em:", 11, Color(0xD9FFFFFF), modifier = Modifier.padding(start = 8.dp, top = 4.dp))
                Cena.values().forEach { c ->
                    BotaoFiltro(c.titulo, cena == c && !soFavoritas, locked) {
                        cena = c; filtroAberto = false; soFavoritas = false; achadas = null; busca = ""; regiaoTitulo = ""
                        try { PP.sp.edit().putString("radioCena", c.id).apply() } catch (e: Throwable) {}
                    }
                }
                BotaoFiltro("♥ Favoritas", soFavoritas, locked) { soFavoritas = !soFavoritas; achadas = null; filtroAberto = false }
            }
        }
        // a lista com os avisos dela, igual na TV e no celular deitado
        val listaEstacoes: @Composable (Modifier) -> Unit = { mod -> Column(mod, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (cena == Cena.INTERNACIONAL && !soFavoritas && achadas == null) Row(Modifier.horizontalScroll(rememberScrollState()).focusGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Radio.PAISES.filter { it.first.isNotEmpty() }.forEach { (cc, nome) -> Chip(nome, pais == cc, locked) { pais = cc; achadas = null } }
                }
                if (lista == null) Carregando(Espera.RADIO, "Buscando rádios no ar…", Modifier.fillMaxWidth().padding(top = 24.dp))
                if (msgLista.isNotBlank()) T(msgLista, 12, Color(0xD9FFFFFF), lineHeight = 17)
                val grupos = remember(lista) { agrupar(lista ?: emptyList(), cena) }
                androidx.compose.foundation.lazy.LazyColumn(Modifier.fillMaxWidth().weight(1f).focusGroup(), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    grupos.forEach { (titulo, l) ->
                        if (titulo.isNotBlank()) item(key = "h:$titulo") {
                            Row(Modifier.fillMaxWidth().padding(start = 6.dp, top = 6.dp, bottom = 2.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                Icon("pin", Color.White, 12.dp); T(titulo, 12, Color.White, FontWeight.Bold, maxLines = 1); T("· ${l.size}", 11, Color(0xE6FFFFFF))
                            }
                        }
                        items(l.size, key = { i -> l[i].id }) { i -> LinhaEstacao(ctx, l[i], locked) }
                    }
                }
        } }
        val botaoFiltro: @Composable () -> Unit = { BotaoBarra("filtro", if (estreito) null else "Filtro", ativo = filtroAberto, locked = locked) { filtroAberto = !filtroAberto } }

        if (estreito) Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.align(Alignment.End).vidro(14.dp)) { atalhos() }
            noAr(Modifier.fillMaxWidth().vidro(veu = VEU_LEVE).padding(horizontal = 14.dp, vertical = 8.dp))
            if (estOculta) { mostrar(Modifier); Spacer(Modifier.weight(1f)) } else painel(Modifier.fillMaxWidth().weight(1f))
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.End) {
                menuFiltro()
                Box(Modifier.fillMaxWidth()) {
                OndasOceano(tocandoAgora, Modifier.matchParentSize().clip(RoundedCornerShape(20.dp)))
                Column(Modifier.fillMaxWidth().vidro(20.dp, veu = VEU_LEVE).padding(8.dp).focusGroup(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) { campoBusca(Modifier.weight(1f)); botaoFiltro() }
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { controles() }
                }
                }
            }
        } else if (slim) {
            // celular deitado (escolha do Sérgio em 28/12, layouts slim): trilho à esquerda, Estações abrindo no canto
            // esquerdo (fechadas ao entrar) e uma barra fina embaixo com as ondas sonoras em pixel art. O meio da tela fica livre para o cenário.
            val aberta = slimAberta
            Row(Modifier.align(Alignment.TopStart).padding(start = 14.dp, top = 12.dp, bottom = 12.dp).fillMaxHeight().vidroTema(pal, if (aberta) maxOf(nivelVidro, 1) else nivelVidro, 28.dp)) {
                Column(Modifier.width(56.dp).fillMaxHeight().padding(vertical = 6.dp).focusGroup(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceBetween) {
                    BotaoSlim("voltar", "Voltar", locked = locked) { aoVoltar() }
                    BotaoSlim("lista", "Estações", ativo = aberta && !soFavoritas, locked = locked) {
                        if (aberta && !soFavoritas) slimAberta = false else { slimAberta = true; soFavoritas = false }
                    }
                    BotaoSlim("heart", "Favoritas", ativo = aberta && soFavoritas, locked = locked) {
                        if (aberta && soFavoritas) slimAberta = false else { slimAberta = true; soFavoritas = true; achadas = null }
                    }
                    BotaoSlim("filtro", "Nacional, Internacional ou Mundo", ativo = aberta && filtroAberto, locked = locked) { filtroAberto = !(aberta && filtroAberto); slimAberta = true }
                    BotaoSlim("vidro", "Vidro: ${NOMES_VIDRO[nivelVidro]}", locked = locked) {
                        nivelVidro = (nivelVidro + 1) % 3; try { PP.sp.edit().putInt("radioVidro", nivelVidro).apply() } catch (e: Throwable) {}
                        st.say("Vidro: ${NOMES_VIDRO[nivelVidro]}")
                    }
                    BotaoSlim("bell", if (avisos) "Avisos da rádio: ligados" else "Avisos da rádio: desligados", cor = if (avisos) Color.White else Color(0x73FFFFFF), locked = locked) {
                        avisos = !avisos; try { PP.sp.edit().putBoolean("radioAvisos", avisos).apply() } catch (e: Throwable) {}
                        st.say(if (avisos) "Avisos da rádio ligados" else "Avisos da rádio desligados")
                    }
                }
                if (aberta) Column(Modifier.width(262.dp).fillMaxHeight().padding(start = 2.dp, end = 12.dp, top = 8.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    campoBusca(Modifier.fillMaxWidth())
                    if (filtroAberto) Row(Modifier.horizontalScroll(rememberScrollState()).focusGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Cena.values().forEach { c -> Chip(c.titulo, cena == c && !soFavoritas, locked) {
                            cena = c; soFavoritas = false; achadas = null; busca = ""; regiaoTitulo = ""
                            try { PP.sp.edit().putString("radioCena", c.id).apply() } catch (e: Throwable) {}
                        } }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        T(if (soFavoritas) "Favoritas" else if (regiaoTitulo.isNotBlank() && achadas != null) regiaoTitulo else if (achadas != null) "Resultado da busca" else "Estações", 16, Color.White, FontWeight.ExtraBold, maxLines = 1, modifier = Modifier.weight(1f))
                        if (achadas != null) Btn("✕ Limpar", locked = locked) { achadas = null; busca = ""; buscaMsg = ""; regiaoTitulo = "" }
                    }
                    if (buscaMsg.isNotBlank() && achadas == null) T(buscaMsg, 12, Color.White)
                    listaEstacoes(Modifier.weight(1f))
                }
            }
            val inicio = if (aberta) 344.dp else 82.dp; val largura = maxWidth - inicio - 14.dp   // o que cabe na barra depende do aparelho
            // ---- barra fina: rádio no ar, ondas em pixel art e os controles ----
            Row(Modifier.align(Alignment.BottomEnd).padding(start = inicio, end = 14.dp, bottom = 12.dp).fillMaxWidth().height(58.dp).vidroTema(pal, nivelVidro, 29.dp).padding(start = 8.dp, end = 7.dp).focusGroup(),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                val e = Radio.tocando
                if (e != null && largura > 400.dp) LogoArte(e.nome, e.logo, Modifier.size(42.dp).clip(androidx.compose.foundation.shape.CircleShape), pad = 4.dp, tamanhoNome = 7) { ModeloCard(Modelo.RADIO, e.nome, Modifier.fillMaxSize(), aoVivo = false) }
                Column(Modifier.weight(if (aberta) 1.5f else 1f).padding(start = if (e == null) 10.dp else 0.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    T(e?.nome ?: "Escolha uma rádio", 15, Color.White, FontWeight.Bold, maxLines = 1)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (e != null) Box(Modifier.size(7.dp).clip(androidx.compose.foundation.shape.CircleShape).background(if (tocandoAgora) Color(0xFFFF5A6A) else Color(0xFFB9C4D0)))
                        T(when { e == null -> "no botão ☰, à esquerda"; Radio.estado.isNotBlank() -> Radio.estado; Radio.pausado -> "Pausada · $local"; Radio.faixa.isNotBlank() -> "♪ " + Radio.faixa; else -> "Ao vivo · $local" }, 12, Color.White, FontWeight.SemiBold, maxLines = 1)
                    }
                }
                if (largura > 490.dp) OndaPixel(tocandoAgora, Modifier.weight(1f).height(44.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    BotaoSlim("prev", "Estação anterior", locked = locked) { pular(-1) }
                    BotaoSlim(if (e != null && !Radio.pausado) "pause" else "play", if (e != null && !Radio.pausado) "Pausar" else "Tocar", ativo = true, locked = locked) { if (Radio.tocando == null) pular(0) else Radio.alternar() }
                    BotaoSlim("next", "Próxima estação", locked = locked) { pular(1) }
                    if (e != null && largura > 340.dp) { val fav = Radio.favorita(e)
                        BotaoSlim("heart", if (fav) "Tirar das favoritas" else "Favoritar", cor = if (fav) Color(0xFFFF8FB8) else Color.White, locked = locked) {
                            st.say(if (Radio.alternarFavorita(e)) "♥ ${e.nome} nas favoritas" else "${e.nome} saiu das favoritas")
                        } }
                }
            }
        } else {
            // TV e tablet deitado (0.16.3, referência do Sérgio): blocos de vidro flutuando sobre o cenário —
            // Estações no alto à esquerda (com a busca dentro), volume/vidro/sino no alto à direita, "no ar" com a onda
            // no meio e uma barra mínima embaixo (Favoritos, anterior, play, próxima, Filtro)
            // 0.16.5 (aprovado no Studio): as ondas do mar (grave) ocupam a base inteira; a barra sobe e fica logo acima delas
            // no Salão clássico os blocos descem, para não cobrir o casal que dança no meio da tela
            val pisoBlocos = if (temaId == "salao") .06f else .27f
            OndasOceano(tocandoAgora, Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(maxHeight * .185f))
            if (estOculta) Row(Modifier.align(Alignment.TopStart).padding(start = 22.dp, top = 18.dp).vidroTema(pal, nivelVidro).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                BotaoBarra("lista", "Estações", locked = locked) { estOculta = false }
            } else Column(Modifier.align(Alignment.TopStart).padding(start = 22.dp, top = 18.dp).width(258.dp).fillMaxHeight(.5f)
                .vidroTema(pal, nivelVidro).padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T(if (soFavoritas) "Favoritas" else if (regiaoTitulo.isNotBlank() && achadas != null) "Estações · $regiaoTitulo" else "Estações", 20, Color.White, FontWeight.ExtraBold, maxLines = 1, modifier = Modifier.weight(1f))
                    BotaoBarra("olho_off", null, locked = locked) { estOculta = true }
                }
                campoBusca(Modifier.fillMaxWidth())
                if (buscaMsg.isNotBlank() && achadas == null) T(buscaMsg, 11, Color(0xD9FFFFFF))
                if (achadas != null) Btn("✕ Limpar busca", locked = locked) { achadas = null; busca = ""; buscaMsg = ""; regiaoTitulo = "" }
                listaEstacoes(Modifier.weight(1f))
            }
            // alto à direita: voltar + volume, intensidade do vidro, sino
            // os três blocos têm a mesma altura e começam na mesma linha do painel de Estações
            Row(Modifier.align(Alignment.TopEnd).padding(end = 20.dp, top = 18.dp).height(58.dp).focusGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.fillMaxHeight().vidroTema(pal, nivelVidro, 12.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    BotaoBarra("prev", null, locked = locked) { aoVoltar() }
                    BotaoBarra("vol_menos", null, locked = locked) { Radio.mudarVolume(Radio.volume - .1f); st.say("Volume ${Math.round(Radio.volume * 100)}%") }
                    BarraVolume(Modifier.width(110.dp))
                    BotaoBarra("vol_mais", null, locked = locked) { Radio.mudarVolume(Radio.volume + .1f); st.say("Volume ${Math.round(Radio.volume * 100)}%") }
                }
                Box(Modifier.fillMaxHeight().vidroTema(pal, nivelVidro, 12.dp), contentAlignment = Alignment.Center) {
                    BotaoBarra("vidro", "Vidro: ${NOMES_VIDRO[nivelVidro]}", locked = locked) {
                        nivelVidro = (nivelVidro + 1) % 3; try { PP.sp.edit().putInt("radioVidro", nivelVidro).apply() } catch (e: Throwable) {}
                    }
                }
                Box(Modifier.fillMaxHeight().vidroTema(pal, nivelVidro, 12.dp), contentAlignment = Alignment.Center) {
                    BotaoBarra("bell", null, ativo = !avisos, locked = locked) {
                        avisos = !avisos; try { PP.sp.edit().putBoolean("radioAvisos", avisos).apply() } catch (e: Throwable) {}
                        st.say(if (avisos) "Avisos da rádio ligados" else "Avisos da rádio desligados")
                    }
                }
            }
            // no ar: selo, local, nome e a onda em barras, no meio da tela
            // 0.16.6: preso logo acima da barra (cresce para cima) — com o nome da música ele não encosta mais na barra
            Column(Modifier.align(Alignment.BottomStart).padding(start = maxWidth * .366f, bottom = maxHeight * pisoBlocos + 84.dp).width(maxWidth * .4f).vidroTema(pal, nivelVidro).padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                noAr(Modifier.fillMaxWidth())
                OndaBarras(tocandoAgora, Modifier.fillMaxWidth().height(40.dp))
            }
            // barra mínima acima das ondas, com o menu do Filtro logo acima dela
            Column(Modifier.align(Alignment.BottomCenter).padding(bottom = maxHeight * pisoBlocos), horizontalAlignment = Alignment.End) {
                if (filtroAberto) Column(Modifier.padding(bottom = 8.dp).width(170.dp).vidroTema(pal, nivelVidro, 14.dp).padding(6.dp).focusGroup(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Cena.values().forEach { c ->
                        BotaoFiltro(c.titulo, cena == c && !soFavoritas, locked) {
                            cena = c; filtroAberto = false; soFavoritas = false; achadas = null; busca = ""; regiaoTitulo = ""
                            try { PP.sp.edit().putString("radioCena", c.id).apply() } catch (e: Throwable) {}
                        }
                    }
                }
                Row(Modifier.vidroTema(pal, nivelVidro, 18.dp).padding(horizontal = 18.dp, vertical = 6.dp).focusGroup(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    BotaoBarra("heart", "Favoritos", ativo = soFavoritas, locked = locked) { soFavoritas = !soFavoritas; achadas = null; filtroAberto = false }
                    BotaoBarra("prev", null, locked = locked) { pular(-1) }
                    BotaoBarra(if (Radio.tocando != null && !Radio.pausado) "pause" else "play", null, grande = true, locked = locked) { if (Radio.tocando == null) pular(0) else Radio.alternar() }
                    BotaoBarra("next", null, locked = locked) { pular(1) }
                    botaoFiltro()
                }
            }
        }
        if (!estreito && !slim) T("Fonte: Radio Browser (radio-browser.info), rádios com transmissão pública. Continua tocando fora do app.", 9, Color(0x99FFFFFF),
            modifier = Modifier.align(Alignment.BottomStart).padding(horizontal = 30.dp, vertical = 3.dp))
    }
    }
}

/** Barra do volume: toque ou arraste (celular/tablet); no controle remoto, os botões − e + ao lado. */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun BarraVolume(modifier: Modifier) {
    var w by remember { mutableIntStateOf(1) }
    Box(modifier.height(36.dp).onSizeChanged { w = it.width.coerceAtLeast(1) }
        .pointerInput(Unit) {
            detectTapGestures { o -> Radio.mudarVolume(o.x / w) }
        }
        .pointerInput(Unit) { detectHorizontalDragGestures { ch, _ -> Radio.mudarVolume(ch.position.x / w) } },
        contentAlignment = Alignment.CenterStart) {
        Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(Color(0x40FFFFFF))) {
            Box(Modifier.fillMaxHeight().fillMaxWidth(Radio.volume).clip(RoundedCornerShape(3.dp)).background(Color.White))
        }
    }
}

/** Opção do menu do filtro (Nacional, Internacional, Mundo). */
@Composable
private fun BotaoFiltro(nome: String, on: Boolean, locked: Boolean, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    Box(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).background(if (on) Color(0xD9F2F2F2) else if (f) Color(0x38FFFFFF) else Color.Transparent)
            .border(if (f) 2.dp else 0.dp, if (f) Color.White else Color.Transparent, RoundedCornerShape(10.dp))
            .focusProperties { canFocus = !locked }
            .onFocusChanged { val n = it.isFocused; if (n && !f) Sfx.tick(); f = n }
            .clickable(remember { MutableInteractionSource() }, null) { Sfx.ok(); onClick() }
            .padding(horizontal = 14.dp, vertical = 10.dp)
    ) { T(nome, 15, if (on) Color(0xFF0B1020) else Color.White, FontWeight.Medium) }
}

/** Sigla do estado (Rio de Janeiro → RJ) para o selo de local. */
private fun uf(estado: String): String = mapOf(
    "acre" to "AC", "alagoas" to "AL", "amapá" to "AP", "amazonas" to "AM", "bahia" to "BA", "ceará" to "CE", "distrito federal" to "DF",
    "espírito santo" to "ES", "goiás" to "GO", "maranhão" to "MA", "mato grosso" to "MT", "mato grosso do sul" to "MS", "minas gerais" to "MG",
    "pará" to "PA", "paraíba" to "PB", "paraná" to "PR", "pernambuco" to "PE", "piauí" to "PI", "rio de janeiro" to "RJ",
    "rio grande do norte" to "RN", "rio grande do sul" to "RS", "rondônia" to "RO", "roraima" to "RR", "santa catarina" to "SC",
    "são paulo" to "SP", "sergipe" to "SE", "tocantins" to "TO"
)[estado.trim().lowercase()] ?: estado

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun GradeRadios(ctx: Context, l: List<Estacao>, locked: Boolean, mini: Boolean = false) {
    Column(Modifier.focusGroup(), verticalArrangement = Arrangement.spacedBy(if (mini) 6.dp else 10.dp)) {
        l.chunked(if (mini) 8 else 6).forEach { linha ->
            Row(horizontalArrangement = Arrangement.spacedBy(if (mini) 8.dp else 10.dp)) { linha.forEach { e -> CardRadio(ctx, e, locked, mini) } }
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun CardRadio(ctx: Context, e: Estacao, locked: Boolean, mini: Boolean = false) {
    var f by remember { mutableStateOf(false) }
    val ativo = Radio.tocando?.id == e.id
    Column(Modifier.width(if (mini) 84.dp else 118.dp)) {
        Box(
            Modifier.fillMaxWidth().height(if (mini) 46.dp else 64.dp)
                .graphicsLayer { val k = if (f) 1.06f else 1f; scaleX = k; scaleY = k }
                .shadow(if (f) 14.dp else 0.dp, RoundedCornerShape(12.dp), ambientColor = C.a1, spotColor = C.a1)
                .clip(RoundedCornerShape(12.dp))
                .border(if (f || ativo) 2.dp else 0.dp, if (f) Color.White else if (ativo) C.a1 else Color.Transparent, RoundedCornerShape(12.dp))
                .focusProperties { canFocus = !locked }
                .onFocusChanged { val n = it.isFocused; if (n && !f) Sfx.tick(); f = n }
                .clickable(remember { MutableInteractionSource() }, null) { Sfx.ok(); Radio.tocar(ctx, e) }
        ) {
            LogoArte(e.nome, e.logo, Modifier.fillMaxSize(), pad = if (mini) 4.dp else 6.dp, tamanhoNome = if (mini) 9 else 11) { ModeloCard(Modelo.RADIO, e.nome, Modifier.fillMaxSize(), aoVivo = false) }
            if (Radio.favorita(e)) Box(Modifier.align(Alignment.TopStart).padding(4.dp).size(18.dp).clip(androidx.compose.foundation.shape.CircleShape).background(Color(0xC8050816)), contentAlignment = Alignment.Center) { T("♥", 10, Color(0xFFFF8FB8), FontWeight.Bold) }
            if (ativo) Box(Modifier.align(Alignment.TopEnd).padding(4.dp).clip(RoundedCornerShape(6.dp)).background(C.a1).padding(horizontal = 5.dp, vertical = 1.dp)) { T("NO AR", 8, Color(0xFF050816), FontWeight.Bold) }
        }
        T(e.nome, if (mini) 9 else 10, if (f) C.fg else C.muted, FontWeight.SemiBold, maxLines = 1, modifier = Modifier.padding(top = 3.dp))
        if (!mini) T(listOfNotNull(if (e.km >= 0) "${e.km.toInt()} km" else null, if (e.kbps > 0) "${e.kbps} kbps" else null).joinToString(" · "), 9, C.dim, maxLines = 1)
    }
}
