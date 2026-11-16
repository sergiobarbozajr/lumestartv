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
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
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
}

/** Rádio: busca por cidade/estado e toca pelo serviço em segundo plano. */
@UnstableApi
object Radio {
    private const val API = "https://de1.api.radio-browser.info/json/stations/search"
    private var controller: MediaController? = null
    var tocando by mutableStateOf<Estacao?>(null); private set
    var pausado by mutableStateOf(false); private set
    var estado by mutableStateOf(""); private set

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
        tocando = e; pausado = false; estado = "Conectando…"
        conectar(c.applicationContext) { m ->
            val meta = MediaMetadata.Builder().setTitle(e.nome).setArtist(listOf(e.cidade, e.estado).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "Rádio online" })
                .apply { if (e.logo.isNotBlank()) setArtworkUri(Uri.parse(e.logo)) }.build()
            m.setMediaItem(MediaItem.Builder().setUri(e.url).setMediaId(e.id).setMediaMetadata(meta).build())
            m.prepare(); m.play()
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
                    0.0, 0.0, "", 0, o.optInt("kbps")) } }
        } catch (e: Throwable) { emptyList() }
    }
    fun favorita(e: Estacao) = favoritas.any { it.id == e.id }
    /** Liga/desliga a favorita; devolve true se ficou favorita. */
    fun alternarFavorita(e: Estacao): Boolean {
        carregarFavoritas()
        val on = !favorita(e)
        favoritas = if (on) listOf(e) + favoritas else favoritas.filter { it.id != e.id }
        val a = org.json.JSONArray()
        favoritas.forEach { x -> a.put(org.json.JSONObject().put("id", x.id).put("nome", x.nome).put("url", x.url).put("logo", x.logo).put("cidade", x.cidade).put("estado", x.estado).put("kbps", x.kbps)) }
        PP.sp.edit().putString("radiosFavoritas", a.toString()).apply()
        return on
    }

    fun alternar() { controller?.let { if (it.isPlaying) it.pause() else it.play() } }

    /** Para a rádio (ex.: ao abrir um vídeo). */
    fun parar() { controller?.let { it.stop(); it.clearMediaItems() }; tocando = null; pausado = false; estado = "" }

    private fun ler(u: String, todas: LinkedHashMap<String, Estacao>) {
        val a = JSONArray(Net.text(u))
        for (i in 0 until a.length()) {
            val o = a.getJSONObject(i)
            val url = o.optString("url_resolved").ifBlank { o.optString("url") }
            if (url.isBlank() || o.optInt("lastcheckok", 1) != 1) continue
            val id = o.optString("stationuuid")
            if (todas.containsKey(id)) continue
            todas[id] = Estacao(id, o.optString("name").trim(), url, o.optString("favicon"), "", o.optString("state").ifBlank { o.optString("country") },
                o.optDouble("geo_lat", Double.NaN), o.optDouble("geo_long", Double.NaN), o.optString("tags"), o.optInt("votes"), o.optInt("bitrate"))
        }
    }

    /** Países das rádios internacionais (código ISO → nome). "" = as mais ouvidas do mundo. */
    val PAISES = listOf("" to "Mundo", "PT" to "Portugal", "US" to "EUA", "GB" to "Reino Unido", "FR" to "França", "ES" to "Espanha",
        "IT" to "Itália", "DE" to "Alemanha", "AR" to "Argentina", "MX" to "México", "CA" to "Canadá", "JP" to "Japão")

    /** Rádios internacionais públicas (Radio Browser, sem chave): as mais ouvidas do país, só as que estavam no ar. */
    fun buscarPais(cc: String, cb: (List<Estacao>, String) -> Unit) {
        Thread {
            val todas = LinkedHashMap<String, Estacao>(); var erro = ""
            try { ler(API + "?" + (if (cc.isBlank()) "" else "countrycode=$cc&") + "hidebroken=true&order=clickcount&reverse=true&limit=60", todas) }
            catch (e: Throwable) { erro = "Não consegui buscar: " + Net.why(e) }
            android.os.Handler(android.os.Looper.getMainLooper()).post { cb(todas.values.toList(), if (todas.isEmpty() && erro.isBlank()) "Nenhuma rádio no ar neste país agora." else erro) }
        }.start()
    }

    /** Busca pelo nome da rádio no Brasil inteiro (ex.: "Jovem Pan", "CBN"), as mais ouvidas primeiro. */
    fun buscarNome(q: String, cb: (List<Estacao>, String) -> Unit) {
        Thread {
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
        }.start()
    }

    private fun semAcento(t: String) = Normalizer.normalize(t, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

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
        Thread {
            val todas = LinkedHashMap<String, Estacao>()
            var erro = ""
            for (st in listOf(estadoUf, semAcento(estadoUf)).distinct().filter { it.isNotBlank() }) try {
                ler("$API?countrycode=BR&state=" + URLEncoder.encode(st, "UTF-8") + "&hidebroken=true&order=clickcount&reverse=true&limit=400", todas)
            } catch (e: Throwable) { erro = "Não consegui buscar as rádios: " + Net.why(e) }
            val nomeCidade = semAcento(cidade.substringBefore(',')).lowercase().trim()
            val perto = ArrayList<Estacao>(); val resto = ArrayList<Estacao>()
            for (e in todas.values) {
                if (lat != null && lon != null && !e.lat.isNaN() && !e.lon.isNaN()) e.km = distancia(lat, lon, e.lat, e.lon)
                val cita = nomeCidade.length >= 3 && semAcento("${e.nome} ${e.tags}").lowercase().contains(nomeCidade)
                if ((e.km in 0.0..90.0) || cita) perto.add(e) else resto.add(e)
            }
            perto.sortWith(compareBy({ if (it.km < 0) 999.0 else it.km }, { -it.votos }))
            android.os.Handler(android.os.Looper.getMainLooper()).post { cb(perto, resto.take(120), if (todas.isEmpty() && erro.isBlank()) "Nenhuma rádio online encontrada para este estado." else erro) }
        }.start()
    }
}

/** Página Rádio: cidade escolhida, rádios por perto e do estado, e a barra "tocando agora". */
@androidx.annotation.OptIn(UnstableApi::class)
/** Os três cenários do Rádio: cada um tem o seu ambiente na tela e as rádios que combinam com ele. */
private enum class Cena(val id: String, val titulo: String, val img: Int) {
    MUNDO("mundo", "Mundo", R.drawable.radio_mundo),
    FERIAS("ferias", "Férias · Internacional", R.drawable.radio_ferias),
    NACIONAL("nacional", "Nacional", R.drawable.radio_nacional)
}

@Composable
fun RadioPage(st: AppState, locked: Boolean) {
    val ctx = LocalContext.current
    PP.rev.let { }
    var cena by remember { mutableStateOf(Cena.values().firstOrNull { it.id == (try { PP.sp.getString("radioCena", "") } catch (e: Throwable) { "" }) } ?: Cena.NACIONAL) }
    var perto by remember { mutableStateOf<List<Estacao>?>(null) }
    var doEstado by remember { mutableStateOf<List<Estacao>>(emptyList()) }
    var erro by remember { mutableStateOf("") }
    var opcoes by remember { mutableStateOf<List<Weather.Place>>(emptyList()) }
    var buscaMsg by remember { mutableStateOf("") }
    var nomeBusca by remember { mutableStateOf("") }
    var nomeMsg by remember { mutableStateOf("") }
    var achadas by remember { mutableStateOf<List<Estacao>?>(null) }
    var pais by remember { mutableStateOf("PT") }
    var doPais by remember { mutableStateOf<List<Estacao>?>(null) }
    var paisMsg by remember { mutableStateOf("") }
    var doMundo by remember { mutableStateOf<List<Estacao>?>(null) }
    var mundoMsg by remember { mutableStateOf("") }
    LaunchedEffect(cena, pais) {
        when (cena) {
            Cena.FERIAS -> { doPais = null; paisMsg = ""; Radio.buscarPais(pais) { l, m -> doPais = l; paisMsg = m } }
            Cena.MUNDO -> if (doMundo == null) Radio.buscarPais("") { l, m -> doMundo = l; mundoMsg = m }
            Cena.NACIONAL -> {}
        }
    }
    // cidade padrão: a do clima; se não houver, Rio de Janeiro
    if (PP.radioEstado.isBlank()) { PP.radioCidade = "Rio de Janeiro, Rio de Janeiro"; PP.radioEstado = "Rio de Janeiro"; PP.radioPos = "-22.9068,-43.1729" }
    val pos = PP.radioPos.split(',').mapNotNull { it.toDoubleOrNull() }
    LaunchedEffect(PP.radioCidade) {
        perto = null; erro = ""
        Radio.buscar(PP.radioCidade, PP.radioEstado, pos.getOrNull(0), pos.getOrNull(1)) { p, e, m -> perto = p; doEstado = e; erro = m }
    }
    Box(Modifier.fillMaxSize()) {
        // o ambiente do cenário escolhido, atrás de tudo (fixo; só as rádios rolam por cima)
        androidx.compose.animation.Crossfade(cena, animationSpec = androidx.compose.animation.core.tween(500), label = "cena") { c ->
            androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(c.img), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        }
        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.horizontalGradient(0f to C.bg.copy(alpha = .86f), .5f to C.bg.copy(alpha = .45f), 1f to C.bg.copy(alpha = .05f))))
        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(0f to Color.Transparent, .6f to Color.Transparent, 1f to C.bg.copy(alpha = .75f))))
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 28.dp, end = 28.dp, top = 40.dp, bottom = 30.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        T("Rádio", 28, C.fg, FontWeight.ExtraBold)
        // os três cenários
        Row(Modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Cena.values().forEach { c -> Chip(c.titulo, cena == c, locked) { cena = c; try { PP.sp.edit().putString("radioCena", c.id).apply() } catch (e: Throwable) {} } }
        }
        Radio.tocando?.let { e ->
            Row(Modifier.clip(RoundedCornerShape(12.dp)).background(C.panel.copy(alpha = .9f)).border(1.dp, C.a1, RoundedCornerShape(12.dp)).padding(8.dp).focusGroup(),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                LogoArte(e.nome, e.logo, Modifier.size(40.dp).clip(RoundedCornerShape(8.dp)), pad = 4.dp, tamanhoNome = 9) { ModeloCard(Modelo.RADIO, e.nome, Modifier.fillMaxSize(), aoVivo = false) }
                Column(Modifier.widthIn(max = 260.dp)) {
                    T("TOCANDO AGORA", 9, C.a1, FontWeight.Bold)
                    T(e.nome, 13, C.fg, FontWeight.Bold, maxLines = 1)
                    T(Radio.estado.ifBlank { if (Radio.pausado) "Pausada" else "No ar · continua tocando fora do app" }, 10, C.muted, maxLines = 1)
                }
                Btn(if (Radio.pausado) "▶ Tocar" else "⏸ Pausar", locked = locked, primary = true) { Radio.alternar() }
                Btn(if (Radio.favorita(e)) "♥ Favorita" else "♡ Favoritar", locked = locked) { st.say(if (Radio.alternarFavorita(e)) "♥ ${e.nome} nas rádios favoritas" else "${e.nome} saiu das favoritas") }
                Btn("■ Parar", locked = locked) { Radio.parar() }
            }
        }
        // favoritas e busca: blocos pequenos
        Radio.carregarFavoritas()
        if (Radio.favoritas.isNotEmpty()) {
            T("♥ FAVORITAS (${Radio.favoritas.size})", 10, C.a1, FontWeight.Bold)
            GradeRadios(ctx, Radio.favoritas, locked, mini = true)
        }
        Box(Modifier.widthIn(max = 560.dp)) {
            FieldRow(st, "Buscar rádio", nomeBusca, locked, hint = "Nome da rádio (ex.: Jovem Pan, CBN, BBC)") { q ->
                nomeBusca = q; achadas = null
                if (q.isNotBlank()) { nomeMsg = "Procurando…"; Radio.buscarNome(q) { l, m -> achadas = l; nomeMsg = m } } else nomeMsg = ""
            }
        }
        if (nomeMsg.isNotBlank()) T(nomeMsg, 11, C.muted)
        achadas?.takeIf { it.isNotEmpty() }?.let { l ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                T("RESULTADO PARA \"${nomeBusca.uppercase()}\" (${l.size})", 10, C.muted, FontWeight.Bold)
                Btn("Limpar busca", locked = locked) { achadas = null; nomeBusca = ""; nomeMsg = "" }
            }
            GradeRadios(ctx, l, locked, mini = true)
        }
        when (cena) {
            Cena.NACIONAL -> {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { T("Cidade: " + PP.radioCidade, 13, C.fg, FontWeight.SemiBold) }
                Box(Modifier.widthIn(max = 560.dp)) {
                    FieldRow(st, "Trocar cidade", "", locked, hint = "Digite a cidade (ex.: São Paulo, Macaé)") { q ->
                        if (q.isNotBlank()) { buscaMsg = "Procurando…"; Weather.search(q) { l, m -> opcoes = l.filter { it.country.contains("Brasil", true) || it.country.contains("Brazil", true) }.ifEmpty { l }; buscaMsg = if (l.isEmpty()) m.ifBlank { "Não achei essa cidade." } else "" } }
                    }
                }
                if (buscaMsg.isNotBlank()) T(buscaMsg, 11, C.muted)
                if (opcoes.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.focusGroup()) {
                    opcoes.take(5).forEach { p ->
                        Btn(p.label, locked = locked) { PP.radioCidade = p.name + ", " + p.region; PP.radioEstado = p.region; PP.radioPos = "${p.lat},${p.lon}"; opcoes = emptyList(); st.say("Rádios de ${p.name}") }
                    }
                }
                val l = perto
                when {
                    l == null -> T("Buscando rádios no ar…", 12, C.muted)
                    erro.isNotBlank() && l.isEmpty() && doEstado.isEmpty() -> T(erro, 12, C.bad)
                    else -> {
                        T("PERTO DE ${PP.radioCidade.substringBefore(',').uppercase()} (${l.size})", 10, C.muted, FontWeight.Bold)
                        if (l.isEmpty()) T("Nenhuma rádio desta cidade informa a localização. Veja as do estado abaixo.", 11, C.dim)
                        else GradeRadios(ctx, l, locked)
                        if (doEstado.isNotEmpty()) {
                            T("MAIS OUVIDAS EM ${PP.radioEstado.uppercase()} (${doEstado.size})", 10, C.muted, FontWeight.Bold)
                            GradeRadios(ctx, doEstado, locked)
                        }
                    }
                }
            }
            Cena.FERIAS -> {
                T("RÁDIOS INTERNACIONAIS", 10, C.a1, FontWeight.Bold)
                Row(Modifier.horizontalScroll(rememberScrollState()).focusGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Radio.PAISES.filter { it.first.isNotEmpty() }.forEach { (cc, nome) -> Chip(nome, pais == cc, locked) { pais = cc } }
                }
                val lp = doPais
                when {
                    lp == null -> T("Buscando rádios no ar…", 12, C.muted)
                    lp.isEmpty() -> T(paisMsg, 12, if (paisMsg.startsWith("Não consegui")) C.bad else C.dim)
                    else -> GradeRadios(ctx, lp, locked)
                }
            }
            Cena.MUNDO -> {
                T("AS MAIS OUVIDAS DO MUNDO", 10, C.a1, FontWeight.Bold)
                val lm = doMundo
                when {
                    lm == null -> T("Buscando rádios no ar…", 12, C.muted)
                    lm.isEmpty() -> T(mundoMsg, 12, if (mundoMsg.startsWith("Não consegui")) C.bad else C.dim)
                    else -> GradeRadios(ctx, lm, locked)
                }
            }
        }
        T("Fonte: Radio Browser (radio-browser.info), banco aberto de rádios com transmissão pública na internet. A rádio continua tocando quando você sai do app.", 9, C.dim)
    }
    }
}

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
