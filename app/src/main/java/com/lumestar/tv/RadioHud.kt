package com.lumestar.tv

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.media3.common.util.UnstableApi
import java.text.Normalizer
import kotlin.math.*

/*
 * Tela inicial do Rádio (painel HUD): abas Nacional / Internacional / Mundo / Favoritos, mapa que acompanha a rádio
 * (país com o estado aceso, ou o globo no Mundo), lista enxuta à esquerda, Tema, botão da tela de reprodução e mini player.
 * Mapas: Natural Earth (domínio público), simplificados em app/src/main/assets/mapas.
 */

// ---------- paleta do painel ----------
private val FUNDO = Color(0xFF080C14)
private val AZUL = Color(0xFF4FA3FF)
private val LILAS = Color(0xFFB59CFF)
private val ROXO = Color(0xFF9B5CFF)
private val TEXTO = Color(0xFFE8ECFF)
private val APAGADO = Color(0xFF7D86A8)
private val NOME = Color(0xFFF4D29C)
private val GRAD = Brush.horizontalGradient(listOf(AZUL, LILAS, ROXO))

// ---------- dados dos mapas ----------
class Regiao(val nome: String, val uf: String, val grupo: String, val aneis: List<FloatArray>) {
    /** centro aproximado (meio do maior contorno), em lon/lat */
    val cx: Float; val cy: Float
    init {
        val a = aneis.maxByOrNull { it.size } ?: FloatArray(0)
        var x0 = 999f; var x1 = -999f; var y0 = 999f; var y1 = -999f
        var i = 0; while (i + 1 < a.size) { x0 = min(x0, a[i]); x1 = max(x1, a[i]); y0 = min(y0, a[i + 1]); y1 = max(y1, a[i + 1]); i += 2 }
        cx = (x0 + x1) / 2; cy = (y0 + y1) / 2
    }
    // já sem acento: comparar o nome de 3 mil rádios com 50 estados refazia isto 150 mil vezes
    val nNome = Mapas.norm(nome); val nUf = Mapas.norm(uf); val nGrupo = if (grupo.isBlank()) "" else Mapas.norm(grupo)
    /** Seno e cosseno de cada ponto (só o globo usa): a conta por quadro vira só multiplicação. */
    val globo: Array<FloatArray> by lazy { Array(aneis.size) { k -> val a = aneis[k]; val n = a.size / 2; FloatArray(n * 3) { i ->
        val lon = Math.toRadians(a[(i / 3) * 2].toDouble()); val lat = Math.toRadians(a[(i / 3) * 2 + 1].toDouble())
        when (i % 3) { 0 -> cos(lat) * sin(lon); 1 -> cos(lat) * cos(lon); else -> sin(lat) }.toFloat() } } }
}
class Mapa(val x0: Float, val y0: Float, val x1: Float, val y1: Float, val regioes: List<Regiao>)

object Mapas {
    private val cache = HashMap<String, Mapa>()
    private val pedidos = HashSet<String>()
    /** países cujo mapa não abriu: a tela usa o globo em vez de esperar para sempre */
    private val falhou = HashSet<String>()
    /** muda quando um mapa termina de carregar (a tela redesenha) */
    var rev by mutableIntStateOf(0); private set
    var mundo: List<Regiao>? = null; private set

    private fun aneis(a: org.json.JSONArray) = (0 until a.length()).map { k -> val r = a.getJSONArray(k); FloatArray(r.length()) { r.getInt(it) / 100f } }

    /** Mapa do país com estados/regiões, ou null enquanto carrega (ou se o país não tem mapa no app). */
    fun pais(ctx: Context, cc: String): Mapa? {
        cache[cc]?.let { return it }
        if (!pedidos.add(cc)) return null
        val app = ctx.applicationContext
        Thread {
            val m = try {
                val o = org.json.JSONObject(app.assets.open("mapas/$cc.json").bufferedReader().use { it.readText() })
                val bb = o.getJSONArray("bb"); val rs = o.getJSONArray("r")
                Mapa(bb.getInt(0) / 100f, bb.getInt(1) / 100f, bb.getInt(2) / 100f, bb.getInt(3) / 100f,
                    (0 until rs.length()).map { i -> rs.getJSONObject(i).let { r -> Regiao(r.optString("n"), r.optString("a"), r.optString("g"), aneis(r.getJSONArray("p"))) } })
            } catch (e: Throwable) { null }
            android.os.Handler(android.os.Looper.getMainLooper()).post { if (m != null) cache[cc] = m else falhou.add(cc); rev++ }
        }.start()
        return null
    }
    private val COM_MAPA = setOf("BR", "PT", "US", "GB", "FR", "ES", "IT", "DE", "AR", "MX", "CA", "JP")
    fun temMapa(cc: String) = cc in COM_MAPA && cc !in falhou

    fun carregarMundo(ctx: Context) {
        if (mundo != null || !pedidos.add("*")) return
        val app = ctx.applicationContext
        Thread {
            val l = try {
                val a = org.json.JSONArray(app.assets.open("mapas/mundo.json").bufferedReader().use { it.readText() })
                (0 until a.length()).map { i -> a.getJSONObject(i).let { o -> Regiao("", o.optString("c"), "", aneis(o.getJSONArray("p"))) } }
            } catch (e: Throwable) { null }
            android.os.Handler(android.os.Looper.getMainLooper()).post { mundo = l; rev++ }
        }.start()
    }

    private val RX_ACENTO by lazy { Regex("\\p{Mn}+") }; private val RX_FORA by lazy { Regex("[^a-z0-9]") }
    fun norm(t: String) = Normalizer.normalize(t, Normalizer.Form.NFD).replace(RX_ACENTO, "").lowercase().replace(RX_FORA, "")

    private fun dentro(a: FloatArray, x: Float, y: Float): Boolean {
        var c = false; var i = 0; var j = a.size - 2
        while (i + 1 < a.size) {
            val xi = a[i]; val yi = a[i + 1]; val xj = a[j]; val yj = a[j + 1]
            if ((yi > y) != (yj > y) && x < (xj - xi) * (y - yi) / (yj - yi) + xi) c = !c
            j = i; i += 2
        }
        return c
    }

    fun porPonto(m: Mapa, lat: Double, lon: Double): Regiao? {
        if (lat.isNaN() || lon.isNaN() || (lat == 0.0 && lon == 0.0)) return null
        return m.regioes.firstOrNull { r -> r.aneis.any { dentro(it, lon.toFloat(), lat.toFloat()) } }
    }
    fun porNome(m: Mapa, uf: String, estado: String): Regiao? {
        if (uf.isNotBlank()) m.regioes.firstOrNull { it.uf.equals(uf, true) }?.let { return it }
        val n = norm(estado); if (n.isBlank()) return null
        return m.regioes.firstOrNull { it.nNome == n || it.nUf == n }
    }
    /** Estado/região pela posição; se não houver, pelo nome. */
    fun regiao(m: Mapa, lat: Double, lon: Double, estado: String): Regiao? = porPonto(m, lat, lon) ?: porNome(m, "", estado) ?: norm(estado).let { n -> if (n.isBlank()) null else m.regioes.firstOrNull { it.nGrupo == n } }

    /**
     * De onde a rádio transmite, com certeza:
     *  - posição informada E dentro do estado informado (ou sem estado informado) → pino no lugar exato + estado aceso;
     *  - posição que contradiz o estado, ou sem posição → só o estado informado aceso, sem pino (nada de pino em lugar errado);
     *  - sem estado nem posição válidos → só o país.
     */
    class Origem(val acesa: Set<Regiao>, val lat: Double, val lon: Double, val exato: Boolean)
    /** A posição fica colada no contorno do estado? (o mapa simplificado corta um pouco o litoral) */
    private fun perto(r: Regiao, lat: Double, lon: Double, tol: Float): Boolean {
        if (lat.isNaN() || lon.isNaN()) return false
        val x = lon.toFloat(); val y = lat.toFloat()
        return r.aneis.any { a -> var i = 0; var achou = false; while (i + 1 < a.size) { if (kotlin.math.abs(a[i] - x) < tol && kotlin.math.abs(a[i + 1] - y) < tol) { achou = true; break }; i += 2 }; achou }
    }
    fun origem(m: Mapa, e: Estacao): Origem {
        val nome = porNome(m, e.uf, if (e.estado == e.paisNome) "" else e.estado)
        // no litoral o contorno simplificado fica um pouco para dentro: posição a até ~35 km do estado informado conta como dentro dele
        val ponto = porPonto(m, e.lat, e.lon) ?: nome?.takeIf { perto(it, e.lat, e.lon, .35f) }
        val grupo = if (nome == null && e.estado != e.paisNome) grupo(m, e.estado) else emptyList()
        return when {
            ponto != null && (nome == null && grupo.isEmpty() || ponto == nome || ponto in grupo) -> Origem(setOf(ponto), e.lat, e.lon, true)
            nome != null -> Origem(setOf(nome), Double.NaN, Double.NaN, false)
            grupo.isNotEmpty() -> Origem(grupo.toSet(), Double.NaN, Double.NaN, false)
            else -> Origem(emptySet(), Double.NaN, Double.NaN, false)
        }
    }
    /** Todas as partes do mesmo grupo (ex.: condados da Inglaterra) quando a rádio só diz a região. */
    fun grupo(m: Mapa, estado: String): List<Regiao> { val n = norm(estado); return if (n.isBlank()) emptyList() else m.regioes.filter { it.nGrupo == n } }
}

// ---------- mapa do país ----------
private class Projecao(val m: Mapa, val w: Float, val h: Float) {
    private val c = cos(Math.toRadians(((m.y0 + m.y1) / 2).toDouble())).toFloat()
    private val s: Float; private val ox: Float; private val oy: Float
    init {
        val mw = (m.x1 - m.x0) * c; val mh = m.y1 - m.y0
        s = min(w * .9f / mw, h * .88f / mh)
        ox = (w - mw * s) / 2; oy = (h - mh * s) / 2
    }
    fun x(lon: Float) = ox + (lon - m.x0) * c * s
    fun y(lat: Float) = oy + (m.y1 - lat) * s
    fun caminho(r: Regiao) = Path().apply {
        r.aneis.forEach { a -> if (a.size >= 6) { moveTo(x(a[0]), y(a[1])); var i = 2; while (i + 1 < a.size) { lineTo(x(a[i]), y(a[i + 1])); i += 2 }; close() } }
    }
}

/** Pino de localização nítido (sem brilho estourado). */
private fun DrawScope.pino(x: Float, y: Float, r: Float) {
    drawOval(LILAS.copy(alpha = .28f), Offset(x - r * 1.3f, y - r * .38f), Size(r * 2.6f, r * .76f))
    val p = Path().apply {
        moveTo(x, y)
        cubicTo(x - r * .55f, y - r * 1.1f, x - r * 1.15f, y - r * 1.75f, x - r * 1.15f, y - r * 2.45f)
        cubicTo(x - r * 1.15f, y - r * 3.15f, x - r * .63f, y - r * 3.6f, x, y - r * 3.6f)
        cubicTo(x + r * .63f, y - r * 3.6f, x + r * 1.15f, y - r * 3.15f, x + r * 1.15f, y - r * 2.45f)
        cubicTo(x + r * 1.15f, y - r * 1.75f, x + r * .55f, y - r * 1.1f, x, y); close()
    }
    drawPath(p, Brush.verticalGradient(listOf(Color(0xFFD7C6FF), ROXO), y - r * 3.6f, y))
    drawPath(p, Color(0xCCFFFFFF), style = Stroke(r * .12f))
    drawCircle(FUNDO.copy(alpha = .85f), r * .42f, Offset(x, y - r * 2.45f))
}

@Composable
private fun MapaPais(m: Mapa, acesa: Set<Regiao>, pinLat: Double, pinLon: Double, modifier: Modifier) {
    // os contornos ficam guardados por tamanho: acender outro estado só repinta, sem refazer os traçados,
    // e o mapa já sai desenhado no primeiro quadro (antes esperava a tela medir e se refazer)
    val pronto = remember(m) { arrayOfNulls<Any>(2) }
    Spacer(modifier.drawWithCache {
        val velho = pronto[0] as Projecao?
        val p = if (velho != null && velho.w == size.width && velho.h == size.height) velho else Projecao(m, size.width, size.height).also { n -> pronto[0] = n; pronto[1] = m.regioes.map { it to n.caminho(it) } }
        @Suppress("UNCHECKED_CAST") val caminhos = pronto[1] as List<Pair<Regiao, Path>>
        val todos = Path().apply { caminhos.forEach { (r, c) -> if (r !in acesa) addPath(c) } }
        val traco = Brush.linearGradient(listOf(Color(0xFF7FC4FF), LILAS, Color(0xFFC79BFF)), Offset.Zero, Offset(size.width, size.height))
        val tinta = Stroke(1.3f)
        onDrawBehind {
            clipRect {
                drawPath(todos, Color(0x5520285A)); drawPath(todos, traco, alpha = .85f, style = tinta)
                caminhos.forEach { (r, c) -> if (r in acesa) {
                    drawPath(c, Brush.linearGradient(listOf(Color(0xFFCDB8FF), Color(0xFF8FC8FF)), Offset(p.x(r.cx) - 60f, p.y(r.cy) - 60f), Offset(p.x(r.cx) + 60f, p.y(r.cy) + 60f)))
                    drawPath(c, traco, alpha = .85f, style = tinta)
                } }
                if (!pinLat.isNaN() && !pinLon.isNaN()) {
                    val x = p.x(pinLon.toFloat()); val y = p.y(pinLat.toFloat())
                    if (x in 0f..size.width && y in 0f..size.height) pino(x, y, size.minDimension * .022f)
                }
            }
        }
    })
}

// ---------- globo (Mundo) ----------
private val CIDADES = listOf(139.7f to 35.7f, -0.1f to 51.5f, -74f to 40.7f, 151.2f to -33.9f, -43.2f to -22.9f, 2.35f to 48.85f, 77.2f to 28.6f, 18.4f to -33.9f, -99.1f to 19.4f, 37.6f to 55.8f)

@Composable
private fun Globo(paises: List<Regiao>?, alvo: String, modifier: Modifier) {
    // gira devagar; quando há uma rádio tocando, balança em volta do país dela (ele fica sempre à vista)
    val centro = remember(paises, alvo) { paises?.filter { it.uf == alvo }?.maxByOrNull { r -> r.aneis.sumOf { it.size } }?.let { it.cx to it.cy } }
    val relogio = Ritmo.usar()   // parado no modo leve e durante a navegação
    val giro = remember { Path() }
    Canvas(modifier) {
        val t = relogio.value
        val R = size.minDimension * .42f; val cx = size.width / 2; val cy = size.height / 2
        val lon0 = Math.toRadians((centro?.let { it.first + 28f * sin(t * .25f) } ?: (t * 8f % 360f - 50f)).toDouble())
        val lat0 = Math.toRadians((centro?.second?.coerceIn(-35f, 35f) ?: 15f).toDouble())
        val s0 = sin(lat0).toFloat(); val c0 = cos(lat0).toFloat(); val sl = sin(lon0).toFloat(); val cl = cos(lon0).toFloat()
        val o = FloatArray(2)
        // projeção ortográfica a partir de cos(lat)·sen(lon), cos(lat)·cos(lon) e sen(lat); o que fica atrás vai para a borda
        fun proj3(a: Float, b: Float, c: Float): Boolean {
            val x = a * cl - b * sl; val f = b * cl + a * sl   // giro em torno do eixo, sem seno nem cosseno por ponto
            val y = c0 * c - s0 * f; val vis = s0 * c + c0 * f >= 0f
            if (vis) { o[0] = cx + x * R; o[1] = cy - y * R }
            else { val d = sqrt(x * x + y * y).coerceAtLeast(1e-6f); o[0] = cx + x / d * R; o[1] = cy - y / d * R }
            return vis
        }
        fun proj(lon: Float, lat: Float): Boolean { val l = Math.toRadians(lon.toDouble()); val f = Math.toRadians(lat.toDouble()); return proj3((cos(f) * sin(l)).toFloat(), (cos(f) * cos(l)).toFloat(), sin(f).toFloat()) }
        // atmosfera discreta (sem clarão)
        drawCircle(Brush.radialGradient(listOf(Color(0x334FA3FF), Color(0x229B5CFF), Color.Transparent), Offset(cx, cy), R * 1.22f), R * 1.22f, Offset(cx, cy))
        drawCircle(Brush.radialGradient(listOf(Color(0xFF15204A), Color(0xFF0A1028)), Offset(cx - R * .3f, cy - R * .3f), R * 1.4f), R, Offset(cx, cy))
        // grade de latitude/longitude: um traçado só
        giro.reset()
        for (la in -60..60 step 30) { var ini = true; for (lo in -180..180 step 10) if (proj(lo.toFloat(), la.toFloat())) { if (ini) giro.moveTo(o[0], o[1]) else giro.lineTo(o[0], o[1]); ini = false } else ini = true }
        for (lo in -180 until 180 step 30) { var ini = true; for (la in -90..90 step 10) if (proj(lo.toFloat(), la.toFloat())) { if (ini) giro.moveTo(o[0], o[1]) else giro.lineTo(o[0], o[1]); ini = false } else ini = true }
        drawPath(giro, Color(0x224FA3FF), style = Stroke(1f))
        // países: todos num traçado (antes eram ~350 desenhos por quadro); só o da rádio vai à parte, aceso
        fun contorno(r: Regiao) {
            r.globo.forEach { g ->
                var vis = false; var i = 0
                while (i < g.size) { if (proj3(g[i], g[i + 1], g[i + 2])) { vis = true; break }; i += 3 }
                if (vis) { i = 0; while (i < g.size) { proj3(g[i], g[i + 1], g[i + 2]); if (i == 0) giro.moveTo(o[0], o[1]) else giro.lineTo(o[0], o[1]); i += 3 }; giro.close() }
            }
        }
        giro.reset(); paises?.forEach { if (it.uf != alvo) contorno(it) }
        drawPath(giro, Color(0x4426306A)); drawPath(giro, Color(0xAA8FB4FF), style = Stroke(1f))
        if (centro != null) {
            giro.reset(); paises?.forEach { if (it.uf == alvo) contorno(it) }
            drawPath(giro, Brush.linearGradient(listOf(Color(0xFFCDB8FF), Color(0xFF8FC8FF)), Offset(cx - R, cy - R), Offset(cx + R, cy + R)))
        }
        // linhas de rede do país da rádio até as grandes cidades
        centro?.let { (ax, ay) ->
            giro.reset()
            CIDADES.forEach { (bx, by) ->
                var ini = true
                for (k in 0..16) { val u = k / 16f; if (proj(ax + (bx - ax) * u, ay + (by - ay) * u + 12f * sin(u * PI.toFloat()))) { if (ini) giro.moveTo(o[0], o[1]) else giro.lineTo(o[0], o[1]); ini = false } else ini = true }
            }
            drawPath(giro, Brush.linearGradient(listOf(AZUL, ROXO), Offset(cx - R, cy), Offset(cx + R, cy)), alpha = .55f, style = Stroke(1.4f))
            CIDADES.forEach { (bx, by) -> if (proj(bx, by)) drawCircle(Color(0xFFBFD8FF), 2.4f, Offset(o[0], o[1])) }
            if (proj(ax, ay)) pino(o[0], o[1], R * .05f)
        }
        drawCircle(Brush.sweepGradient(listOf(AZUL, LILAS, ROXO, AZUL), Offset(cx, cy)), R, Offset(cx, cy), style = Stroke(1.6f))
    }
}

// ---------- peças da tela ----------
private fun Foco(f: Boolean) = if (f) Modifier.border(2.dp, Color.White, RoundedCornerShape(8.dp)) else Modifier

@Composable
private fun AbaTopo(nome: String, on: Boolean, locked: Boolean, txt: Int, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    Column(
        Modifier.width(IntrinsicSize.Max).clip(RoundedCornerShape(8.dp)).then(Foco(f)).focusProperties { canFocus = !locked }
            .onFocusChanged { val n = it.isFocused; if (n && !f) Sfx.tick(); f = n }
            .clickable(remember { MutableInteractionSource() }, null) { Sfx.ok(); onClick() }
            .padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        T(nome, txt, if (on) Color.White else if (f) TEXTO else APAGADO, FontWeight.SemiBold, maxLines = 1)   // mesma fonte ligada ou não: trocar de aba não empurra as outras
        Box(Modifier.padding(top = 5.dp).fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).then(if (on) Modifier.background(GRAD) else Modifier))
    }
}

@Composable
private fun Moldura(modifier: Modifier, content: @Composable BoxScope.() -> Unit) =
    Box(modifier.clip(RoundedCornerShape(6.dp)).background(Color(0xCC0B1124)).border(1.dp, Brush.linearGradient(listOf(AZUL, ROXO)), RoundedCornerShape(6.dp)), content = content)

/** Barrinhas de equalizador do cartão: mexem só na rádio que está tocando. */
@Composable
private fun Equalizador(vivo: Boolean, modifier: Modifier) {
    val relogio = Ritmo.usar(vivo)
    Canvas(modifier) {
        val t = if (vivo) relogio.value * 4.488f else 0f   // uma volta a cada 1,4 s
        val n = 16; val w = size.width / n
        for (i in 0 until n) {
            val u = i / (n - 1f); val env = .25f + .75f * abs(sin(u * 9.4f + 1f)) * (1 - abs(u - .5f))
            val a = if (vivo) env * (.4f + .6f * abs(sin(t * 2 + i * .7f))) else env * .45f
            val h = (size.height * a).coerceAtLeast(1f)
            drawRect(if (vivo) androidx.compose.ui.graphics.lerp(AZUL, ROXO, u) else Color(0x667D86A8), Offset(i * w, size.height - h), Size(w * .6f, h))
        }
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun CartaoEstacao(ctx: Context, i: Int, e: Estacao, primeiro: Boolean, comPais: Boolean, estrela: Boolean, txt: Int, alto: androidx.compose.ui.unit.Dp, locked: Boolean, aoFocar: (Estacao) -> Unit) {
    var f by remember { mutableStateOf(false) }
    // o Rádio lembra a estação em foco ao ir ao menu e voltar; na 1ª entrada começa no alto da lista (antes caía na
    // estação que estivesse na altura do menu, quase sempre a última da tela)
    val meuFoco = remember { FocusRequester() }
    // só o cartão que passou a tocar (ou parou) se refaz, não a lista inteira
    val ativo by remember(e.id) { derivedStateOf { Radio.tocando?.id == e.id } }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).height(alto).clip(RoundedCornerShape(6.dp))
                .background(if (f) Color(0x4D3D55B0) else if (ativo) Color(0x332A3570) else Color(0x80101634))
                .border(if (f) 2.dp else 1.dp, if (f) SolidColor(Color.White) else if (ativo) GRAD else SolidColor(Color(0x404F6BD8)), RoundedCornerShape(6.dp))
                .focusRequester(meuFoco).then(lembrarLugar(null, meuFoco, comeco = primeiro)).focusProperties { canFocus = !locked }
                .onFocusChanged { val n = it.isFocused; if (n && !f) { Sfx.tick(); aoFocar(e); android.util.Log.i("LumeStar", "foco: rádio ${i + 1}") }; f = n }
                .clickable(remember { MutableInteractionSource() }, null) { Sfx.ok(); Radio.tocar(ctx, e) }
                .padding(end = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.width(40.dp), contentAlignment = Alignment.Center) { T("%02d".format(i + 1), txt - 3, if (f) TEXTO else Color(0xFF8FA3E8)) }
            T(e.nome, txt, if (ativo) Color.White else NOME, if (ativo) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, modifier = Modifier.weight(1f))
            if (comPais) T(e.pais, txt - 3, Color(0xFF9D8CFF), FontWeight.SemiBold, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
            if (ativo) {
                if (Radio.estado.startsWith("Conectando")) DesenhoEspera(Espera.RADIO, 24.dp, Modifier.padding(start = 8.dp))
                else Equalizador(!Radio.pausado, Modifier.padding(start = 10.dp).width(44.dp).height(16.dp))
            }
        }
        if (estrela) {
            var fs by remember { mutableStateOf(false) }
            val fav = Radio.favorita(e)
            Box(Modifier.padding(start = 6.dp).size(alto).clip(RoundedCornerShape(alto / 2)).then(Foco(fs)).focusProperties { canFocus = !locked }
                .onFocusChanged { val n = it.isFocused; if (n && !fs) Sfx.tick(); fs = n }
                .clickable(remember { MutableInteractionSource() }, null) { Sfx.ok(); Radio.alternarFavorita(e) }, contentAlignment = Alignment.Center) {
                T(if (fav) "★" else "☆", txt + 6, if (fav) LILAS else Color(0xFF8C7BDA))
            }
        }
    }
}

@Composable
private fun BotaoHud(modifier: Modifier, solido: Boolean, locked: Boolean, onClick: () -> Unit, content: @Composable RowScope.() -> Unit) {
    var f by remember { mutableStateOf(false) }
    Row(
        modifier.clip(RoundedCornerShape(6.dp))
            .background(if (solido) Color.White else Color(0xCC0B1124))
            .border(if (f) 3.dp else 1.4.dp, if (f) Brush.linearGradient(listOf(Color.White, LILAS)) else Brush.linearGradient(listOf(AZUL, LILAS)), RoundedCornerShape(6.dp))
            .focusProperties { canFocus = !locked }
            .onFocusChanged { val n = it.isFocused; if (n && !f) Sfx.tick(); f = n }
            .clickable(remember { MutableInteractionSource() }, null) { Sfx.ok(); onClick() }
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center, content = content
    )
}

/** Temáticas da tela de reprodução (o cenário de fundo). */
/** Temas da tela de reprodução (0.16.3): Férias e Salão clássico em vídeo; "Salão clássico" substituiu "Em casa". */
/** video: cena que fica repetindo; troca: cena que toca uma vez ao entrar e ao mudar de estação (mexer no rádio, pôr o disco). */
class TemaRadio(val first: String, val second: String, val third: Int, val video: Int?, val troca: Int? = null)
/** Só as Férias têm vídeo; Salão clássico e Noite são cenas em pixel art ([CenaPixel]). */
internal val TEMAS = listOf(TemaRadio("ferias", "Férias", R.drawable.radio_ferias, R.raw.radio_ferias, R.raw.radio_ferias_troca), TemaRadio("salao", "Salão clássico", R.drawable.cena_salao, null), TemaRadio("noite", "Noite", R.drawable.cena_noite_sala, null))

/** Ícone da temática Férias: palmeira e sol, em traço. */
@Composable
private fun IconeTema(id: String, modifier: Modifier) = Canvas(modifier) {
    val w = size.width; val h = size.height; val st = Stroke(w * .05f)
    val b = Brush.linearGradient(listOf(Color(0xFF7FD4FF), LILAS, Color(0xFFFF7AD9)))
    when (id) {
        "ferias" -> {
            drawCircle(b, w * .13f, Offset(w * .78f, h * .2f), style = st)
            drawPath(Path().apply { moveTo(w * .42f, h * .95f); quadraticBezierTo(w * .38f, h * .6f, w * .5f, h * .32f) }, b, style = st)
            listOf(-1f to .1f, 1f to .1f, -1f to .35f, 1f to .4f).forEach { (d, k) -> drawPath(Path().apply { moveTo(w * .5f, h * .32f); quadraticBezierTo(w * (.5f + d * .25f), h * (.1f + k * .3f), w * (.5f + d * .45f), h * (.35f + k * .5f)) }, b, style = st) }
            drawLine(b, Offset(w * .05f, h * .95f), Offset(w * .95f, h * .95f), w * .05f)
        }
        "salao" -> {   // vitrola
            drawRoundRect(b, Offset(w * .12f, h * .52f), androidx.compose.ui.geometry.Size(w * .76f, h * .36f), androidx.compose.ui.geometry.CornerRadius(w * .04f), style = st)
            drawOval(b, Offset(w * .16f, h * .45f), androidx.compose.ui.geometry.Size(w * .52f, h * .15f), style = st)
            drawPath(Path().apply { moveTo(w * .72f, h * .52f); lineTo(w * .72f, h * .25f); lineTo(w * .84f, h * .16f) }, b, style = st)
            drawLine(b, Offset(w * .28f, h * .7f), Offset(w * .46f, h * .7f), w * .05f)
        }
        else -> { drawCircle(b, w * .3f, Offset(w * .5f, h * .55f), style = st); drawCircle(b, w * .06f, Offset(w * .5f, h * .55f)); drawCircle(b, w * .05f, Offset(w * .85f, h * .12f)) }
    }
}

@Composable
private fun MiniPlayer(modifier: Modifier, txt: Int, locked: Boolean) {
    val e = Radio.tocando
    Moldura(modifier) {
        Row(Modifier.fillMaxSize().padding(start = 14.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(.38f).fillMaxHeight(), contentAlignment = Alignment.Center) {
                if (e != null && Radio.estado.startsWith("Conectando")) DesenhoEspera(Espera.RADIO, 32.dp)
                else OndaMini(e != null && !Radio.pausado && Radio.estado.isBlank(), Modifier.fillMaxSize().padding(vertical = 10.dp))
            }
            Column(Modifier.weight(.62f).padding(horizontal = 14.dp)) {
                if (e == null) T("Escolha uma rádio na lista", txt, APAGADO, maxLines = 1)
                else {
                    Row { T(e.nome, txt + 1, NOME, FontWeight.Medium, maxLines = 1, modifier = Modifier.weight(1f, fill = false)); T(" [${e.pais}]", txt + 1, Color(0xFF9D8CFF), maxLines = 1) }
                    T(Radio.estado.ifBlank { if (Radio.pausado) "Pausada" else Radio.faixa.ifBlank { listOf(e.cidade, e.estado).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "Ao vivo" } } }, txt - 3, APAGADO, maxLines = 1)
                }
            }
            // parar aqui mesmo, sem abrir a tela de reprodução (pedido do Sérgio, 27/12)
            if (e != null) Row(Modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                BotaoMini(if (Radio.pausado) "play" else "pause", locked) { Radio.alternar() }
                BotaoMini("stop", locked) { Radio.parar() }
            }
        }
    }
}

@Composable
private fun BotaoMini(icone: String, locked: Boolean, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxHeight().padding(vertical = 5.dp).width(46.dp).clip(RoundedCornerShape(8.dp)).background(if (f) Color.White else Color(0x33B48CFF)).border(1.dp, if (f) Color.White else LILAS, RoundedCornerShape(8.dp))
        .focusProperties { canFocus = !locked }.onFocusChanged { val n = it.isFocused; if (n && !f) Sfx.tick(); f = n }
        .clickable(remember { MutableInteractionSource() }, null) { Sfx.ok(); onClick() }, contentAlignment = Alignment.Center) { Icon(icone, if (f) Color(0xFF0B1124) else Color.White, 18.dp) }
}

@Composable
private fun OndaMini(vivo: Boolean, modifier: Modifier) {
    val relogio = Ritmo.usar(vivo)
    Canvas(modifier) {
        val t = if (vivo) relogio.value * 4.189f else 0f   // uma volta a cada 1,5 s
        val n = 64; val w = size.width / n; val m = size.height / 2
        for (i in 0 until n) {
            val u = i / (n - 1f); val env = sin(u * PI.toFloat()).let { it * it }
            val a = if (vivo) env * (.3f + .7f * abs(sin(t * 2 + i * .45f) * cos(t + i * .21f))) else env * .08f
            val h = (size.height * a).coerceAtLeast(1.5f)
            drawRect(androidx.compose.ui.graphics.lerp(Color(0xFF63C6FF), Color(0xFFC77DFF), u), Offset(i * w, m - h / 2), Size(w * .55f, h))
        }
    }
}

// ---------- texto que sempre cabe ----------
/** Uma linha que diminui a fonte até caber no bloco (nada cortado nos botões e abas). */
@Composable
fun TextoCabe(t: String, sp: Int, cor: Color, peso: FontWeight = FontWeight.Medium, modifier: Modifier = Modifier, brush: Brush? = null, minimo: Int = 9) {
    var tam by remember(t, sp) { mutableFloatStateOf(sp.toFloat()) }
    var pronto by remember(t, sp) { mutableStateOf(false) }
    val estilo = if (brush != null) androidx.compose.ui.text.TextStyle(brush = brush, fontSize = androidx.compose.ui.unit.TextUnit(tam, androidx.compose.ui.unit.TextUnitType.Sp), fontFamily = F.body, fontWeight = peso)
        else androidx.compose.ui.text.TextStyle(shadow = LocalSombraTexto.current, color = cor, fontSize = androidx.compose.ui.unit.TextUnit(tam, androidx.compose.ui.unit.TextUnitType.Sp), fontFamily = F.body, fontWeight = peso)
    androidx.compose.foundation.text.BasicText(t, modifier.drawWithContent { if (pronto) drawContent() }, style = estilo, maxLines = 1, softWrap = false,
        overflow = androidx.compose.ui.text.style.TextOverflow.Clip,
        onTextLayout = { r -> if (r.hasVisualOverflow && tam > minimo) tam = (tam * .9f).coerceAtLeast(minimo.toFloat()) else pronto = true })
}

// ---------- a tela ----------
/** Quanto o foco precisa ficar parado numa rádio (ms) para o mapa ir até ela. */
private const val PAUSA_MAPA = 180L

private enum class Aba(val titulo: String) { NACIONAL("NACIONAL"), INTERNACIONAL("INTERNACIONAL"), MUNDO("MUNDO"), FAVORITOS("FAVORITOS") }

/** Item da lista: uma rádio ou um título de grupo (ex.: o estado, dentro da lista de um país). */
private class ItemRadio(val e: Estacao?, val titulo: String = "")

/** Lista com títulos de grupo quando muda o estado/país (só nas listas grandes). */
private fun comGrupos(l: List<Estacao>, grupo: ((Estacao) -> String)?): List<ItemRadio> {
    if (grupo == null) return l.map { ItemRadio(it) }
    val out = ArrayList<ItemRadio>(l.size + 40); var ult: String? = null
    for (e in l) { val g = grupo(e); if (g != ult) { out.add(ItemRadio(null, g)); ult = g }; out.add(ItemRadio(e)) }
    return out
}

/** Grupos de um país inteiro: o estado conferido no mapa (código oficial ou nome), não o texto livre da rádio. */
@androidx.annotation.OptIn(UnstableApi::class)
private fun porRegiao(l: List<Estacao>, cc: String, m: Mapa?): List<ItemRadio> {
    val sem = "Região não informada"
    // a resposta depende só do código e do nome do estado: são poucas dezenas de combinações, não uma por rádio
    val vistos = HashMap<String, String>()
    val g: (Estacao) -> String = { e -> vistos.getOrPut(e.uf + "|" + e.estado) {
        if (m == null) e.estado.takeIf { it.isNotBlank() && it != e.paisNome } ?: sem
        else (Mapas.porNome(m, e.uf, if (e.estado == e.paisNome) "" else e.estado) ?: Mapas.grupo(m, e.estado).firstOrNull())
            ?.let { r -> if (r.grupo.isNotBlank() && cc in setOf("GB", "FR", "IT", "ES")) r.grupo else r.nome } ?: sem
    } }
    return comGrupos(Radio.ordenarPor(l, g, sem), g)
}

@Composable
private fun CampoBusca(rotulo: String, valor: String, alto: androidx.compose.ui.unit.Dp, txt: Int, locked: Boolean, req: FocusRequester, modifier: Modifier, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    Row(modifier.height(alto).clip(RoundedCornerShape(6.dp)).background(Color(0xCC0B1124))
        .border(if (f) 2.dp else 1.dp, if (f) Brush.linearGradient(listOf(Color.White, Color.White)) else Brush.linearGradient(listOf(ROXO, AZUL)), RoundedCornerShape(6.dp))
        .focusRequester(req).focusProperties { canFocus = !locked }
        .onFocusChanged { val n = it.isFocused; if (n && !f) Sfx.tick(); f = n }
        .clickable(remember { MutableInteractionSource() }, null) { Sfx.ok(); onClick() }.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon("search", LILAS, 17.dp)
        TextoCabe(valor.ifBlank { rotulo }, txt - 1, if (valor.isBlank()) Color(0xFFA9A0E8) else TEXTO, modifier = Modifier.padding(start = 8.dp))
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun RadioPage(st: AppState, locked: Boolean) {
    val ctx = LocalContext.current
    // atalho de teste (adb): --es radio reproducao | NACIONAL | INTERNACIONAL | MUNDO | FAVORITOS
    val pedido = remember { (ctx as? android.app.Activity)?.intent?.getStringExtra("radio") ?: "" }
    var reproducao by remember { mutableStateOf(pedido == "reproducao") }
    var tema by remember { mutableStateOf((try { PP.sp.getString("radioTema", "") } catch (e: Throwable) { "" }).let { id -> TEMAS.firstOrNull { it.first == (if (id == "casa") "salao" else id) } } ?: TEMAS[0]) }
    if (reproducao) {
        BackHandler { reproducao = false }
        TelaReproducao(st, locked, tema.third, tema.video, tema.troca, tema.first) { reproducao = false }
        return
    }
    var aba by remember { mutableStateOf(Aba.values().firstOrNull { it.name == pedido } ?: Aba.values().firstOrNull { it.name == (try { PP.sp.getString("radioAba", "") } catch (e: Throwable) { "" }) } ?: Aba.NACIONAL) }
    var pais by remember { mutableStateOf(try { PP.sp.getString("radioPais", "US") ?: "US" } catch (e: Throwable) { "US" }) }
    var daCidade by remember { mutableStateOf(Radio.lembradaCidade(PP.radioCidade.substringBefore(','), PP.radioEstado)) }
    var doEstado by remember { mutableStateOf(Radio.lembradoEstado(PP.radioEstado) ?: emptyList()) }
    var doPais by remember { mutableStateOf(Radio.lembradoPais(pais)) }
    var doMundo by remember { mutableStateOf<List<Estacao>?>(null) }
    // busca: por região (lista completa da região) ou por estação (nome da rádio)
    var regiao by remember { mutableStateOf<Radio.Regiao?>(null) }
    var achadas by remember { mutableStateOf<List<Estacao>?>(null) }
    var buscaTxt by remember { mutableStateOf("") }
    var buscaTipo by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    // lida só pelo painel do mapa: andar na lista não refaz a página inteira
    val focadaE = remember { mutableStateOf<Estacao?>(null) }; var focada by focadaE
    val reqRegiao = remember { FocusRequester() }
    val reqEstacao = remember { FocusRequester() }
    Radio.carregarFavoritas()
    if (PP.radioEstado.isBlank()) { PP.radioCidade = "Rio de Janeiro, Rio de Janeiro"; PP.radioEstado = "Rio de Janeiro"; PP.radioPos = "-22.9068,-43.1729" }
    val pos = PP.radioPos.split(',').mapNotNull { it.toDoubleOrNull() }
    LaunchedEffect(PP.radioCidade) {
        val cid = PP.radioCidade; val c = cid.substringBefore(','); val est = PP.radioEstado
        daCidade = Radio.lembradaCidade(c, est); doEstado = Radio.lembradoEstado(est) ?: emptyList()
        Radio.listaCidade("BR", c, est, pos.getOrNull(0) ?: Double.NaN, pos.getOrNull(1) ?: Double.NaN) { l, m -> if (cid != PP.radioCidade) return@listaCidade; if (!Radio.iguais(daCidade, l)) daCidade = l; if (aba == Aba.NACIONAL && l.isEmpty()) msg = m }
        Radio.listaEstado("BR", est) { l, _ -> if (est == PP.radioEstado && !Radio.iguais(doEstado, l)) doEstado = l }
    }
    LaunchedEffect(aba, pais) {
        when (aba) {
            Aba.INTERNACIONAL -> { val alvo = pais; val pronta = Radio.lembradoPais(alvo); doPais = pronta
                // com a lista inteira na memória, as páginas parciais da renovação não encolhem a tela
                Radio.listaPais(alvo) { l, m -> if (pais == alvo && aba == Aba.INTERNACIONAL) { if ((pronta == null || m.isBlank()) && !Radio.iguais(doPais, l)) doPais = l; if (pronta == null) msg = m } } }
            Aba.MUNDO -> if (doMundo == null) Radio.buscarPais("") { l, m -> doMundo = Radio.ordenar(l, porPais = true); msg = m }
            else -> {}
        }
    }
    fun limparBusca() { regiao = null; achadas = null; buscaTxt = ""; buscaTipo = ""; msg = ""; focada = null }
    fun mudarAba(a: Aba) { aba = a; limparBusca(); try { PP.sp.edit().putString("radioAba", a.name).apply() } catch (e: Throwable) {} }
    fun mudarPais(cc: String) { pais = cc; try { PP.sp.edit().putString("radioPais", cc).apply() } catch (e: Throwable) {} }

    fun abrirRegiao(q: String, rg: Radio.Regiao?) {
        if (rg == null) { msg = "Não achei a região \"$q\". Tente cidade, estado ou país."; return }
        if (rg.cc == "BR" && rg.tipo == "cidade") {
            // cidade do Brasil: vira a cidade do Nacional
            PP.radioCidade = rg.cidade + ", " + rg.estado; PP.radioEstado = rg.estado; PP.radioPos = "${rg.lat},${rg.lon}"
            aba = Aba.NACIONAL; limparBusca(); st.say("Rádios de ${rg.cidade}"); return
        }
        if (rg.cc == "BR") aba = Aba.NACIONAL else if (rg.cc.isNotBlank()) { aba = Aba.INTERNACIONAL; mudarPais(rg.cc) }
        regiao = rg; buscaTxt = q; buscaTipo = "regiao"; msg = "Carregando todas as rádios de ${rg.titulo}…"
        Radio.listaRegiao(rg) { l, m -> if (regiao === rg) { achadas = l; msg = m } }
    }
    fun buscarRegiao(q: String) {
        limparBusca(); if (q.isBlank()) return
        buscaTxt = q; buscaTipo = "regiao"; msg = "Procurando a região $q…"
        Radio.resolverRegiao(q) { rg ->
            if (buscaTxt != q || buscaTipo != "regiao") return@resolverRegiao
            // não é cidade, estado nem país: era o nome de uma rádio ("CBN" virava Cirebon, na Indonésia)
            if (rg == null || !rg.exata) {
                Radio.buscarEstacao(q, when (aba) { Aba.NACIONAL -> "BR"; Aba.INTERNACIONAL -> pais; else -> "" }) { l, _ ->
                    if (buscaTxt != q || buscaTipo != "regiao") return@buscarEstacao
                    if (l.isNotEmpty()) { buscaTipo = "estacao"; achadas = l; msg = "" } else abrirRegiao(q, rg)
                }
            } else abrirRegiao(q, rg)
        }
    }
    fun buscarEstacao(q: String) {
        limparBusca(); if (q.isBlank()) return
        buscaTxt = q; buscaTipo = "estacao"; msg = "Procurando a rádio $q…"
        val cc = when (aba) { Aba.NACIONAL -> "BR"; Aba.INTERNACIONAL -> pais; else -> "" }
        fun valeAinda() = buscaTxt == q && buscaTipo == "estacao"
        Radio.buscarEstacao(q, cc) { l, m ->
            if (!valeAinda()) return@buscarEstacao
            // nada no país da aba: procura no mundo antes de dizer que não há ("BBC" na aba Nacional)
            if (l.isEmpty() && cc.isNotBlank()) Radio.buscarEstacao(q, "") { t, mt -> if (valeAinda()) { achadas = t; msg = mt } }
            else { achadas = l; msg = m }
        }
    }

    // ---- a lista (playlist) da tela ----
    // montada fora da linha da tela e só quando os dados mudam (ordenar e agrupar 3 mil rádios travava a TV)
    val favs = Radio.favoritas
    val ccLista = when { achadas != null -> regiao?.takeIf { it.tipo == "pais" }?.cc ?: ""; aba == Aba.INTERNACIONAL -> pais; else -> "" }
    val mapaLista = if (ccLista.isNotBlank() && Mapas.temMapa(ccLista)) Mapas.rev.let { Mapas.pais(ctx, ccLista) } else null
    val chaveLista = listOf(achadas, regiao, aba, pais, daCidade, doEstado, doPais, doMundo, favs, PP.radioCidade, mapaLista)
    val montada by produceState<Pair<List<Any?>, List<ItemRadio>?>?>(null, chaveLista) {
        val (ac, rg, ab) = Triple(achadas, regiao, aba); val dc = daCidade; val de = doEstado; val dp = doPais; val dm = doMundo; val cid = PP.radioCidade.substringBefore(','); val est = PP.radioEstado
        value = chaveLista to kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { when {
            ac != null -> if (rg?.tipo == "pais") porRegiao(ac, rg.cc, mapaLista) else comGrupos(ac, null)
            ab == Aba.NACIONAL -> dc?.let { c ->
                val ids = c.map { it.id }.toHashSet(); val resto = de.filter { it.id !in ids }
                (if (c.isNotEmpty()) listOf(ItemRadio(null, cid)) + c.map { ItemRadio(it) } else emptyList()) +
                    (if (resto.isNotEmpty()) listOf(ItemRadio(null, "Todo o estado · $est")) + resto.map { ItemRadio(it) } else emptyList())
            }
            ab == Aba.INTERNACIONAL -> dp?.let { l -> porRegiao(l, pais, mapaLista) }
            ab == Aba.MUNDO -> dm?.let { l -> comGrupos(l) { e -> e.paisNome.ifBlank { e.pais } } }
            else -> Radio.ordenar(favs).map { ItemRadio(it) }
        } }
    }
    // enquanto a próxima versão da MESMA aba é montada, vale a atual; ao trocar de aba ou de busca, nunca a de outra
    val itens: List<ItemRadio>? = montada?.takeIf { it.first == chaveLista || (it.first[0] == null) == (achadas == null) && it.first[1] === regiao && it.first[2] == aba && it.first[3] == pais && it.first[9] == PP.radioCidade }?.second
    val estacoes = remember(itens) { itens?.mapNotNull { it.e } ?: emptyList() }
    val numeros = remember(itens) { var n = 0; IntArray(itens?.size ?: 0) { i -> if (itens!![i].e != null) ++n else 0 } }

    val ids = remember(estacoes) { estacoes.map { it.id }.toHashSet() }
    BoxWithConstraints(Modifier.fillMaxSize().background(FUNDO)) {
        val retrato = maxHeight > maxWidth
        val mapaAlt = minOf(maxWidth / 1.5f, maxHeight * .28f)
        val pequeno = minOf(maxWidth, maxHeight) < 480.dp
        val txt = if (pequeno) 13 else 15
        // 0.16.5 (aprovado no Studio): fundo radial roxo com estrelas, no lugar da grade
        FundoRadialStudio(FundoStudio.RADIO)
        EstrelasStudio(.8f)
        val pad = if (pequeno) 10.dp else 28.dp
        val alto = if (pequeno) 44.dp else 40.dp
        val naTv = LocalNaAba.current != null   // na TV o relógio fica no canto direito desta mesma linha
        // celular em pé: a página inteira rola quando a tela é baixa, e a lista nunca fica menor que 300 dp
        val listaAlt = maxOf(300.dp, maxHeight - mapaAlt - 300.dp)
        Column(Modifier.fillMaxSize().then(if (retrato) Modifier.verticalScroll(rememberScrollState()) else Modifier)
            .padding(start = pad, end = pad, top = if (naTv) 0.dp else 8.dp, bottom = if (pequeno) 8.dp else 16.dp), verticalArrangement = Arrangement.spacedBy(if (pequeno) 8.dp else 10.dp)) {
            // ---- topo: só as abas (na TV, na faixa do relógio, que fica livre à direita) ----
            val abas: @Composable (Modifier) -> Unit = { m ->
                Column(m) {
                    Row(Modifier.horizontalScroll(rememberScrollState()).focusGroup(), verticalAlignment = Alignment.Bottom) {
                        Aba.values().forEach { a -> AbaTopo(a.titulo, aba == a, locked, if (naTv) txt else txt + 1) { mudarAba(a) } }
                    }
                    if (!naTv) Box(Modifier.fillMaxWidth().height(1.dp).background(Brush.horizontalGradient(listOf(Color(0x664FA3FF), Color(0x669B5CFF)))))
                }
            }
            val buscas: @Composable (Modifier, Modifier) -> Unit = { mr, me ->
                CampoBusca("Região", if (buscaTipo == "regiao") buscaTxt else "", alto, txt, locked, reqRegiao, mr) {
                    st.kb = KbTarget("Região", "", hint = "Cidade, estado ou país (ex.: Macaé, Minas Gerais, Japão)", search = true, ret = reqRegiao) { buscarRegiao(it) }
                }
                CampoBusca("Estação", if (buscaTipo == "estacao") buscaTxt else "", alto, txt, locked, reqEstacao, me) {
                    st.kb = KbTarget("Estação", "", hint = "Nome da rádio (ex.: Jovem Pan, CBN, BBC)", search = true, ret = reqEstacao) { buscarEstacao(it) }
                }
            }

            val mapa: @Composable (Modifier) -> Unit = { m ->
                PainelMapa(m, focadaE, regiao, aba, pais, ids, if (aba == Aba.FAVORITOS) estacoes.firstOrNull() else null, pos, txt, paisesAberto = aba == Aba.INTERNACIONAL && regiao == null && achadas == null, locked = locked) { cc -> mudarPais(cc); focada = null }
            }
            val listaUi: @Composable (Modifier) -> Unit = { m ->
                Moldura(m) {
                    Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val n = estacoes.size
                        val cab = when {
                            regiao != null -> regiao!!.titulo
                            buscaTipo == "estacao" -> "Estação: $buscaTxt"
                            aba == Aba.FAVORITOS -> "Favoritas"
                            aba == Aba.NACIONAL -> PP.radioCidade.substringBefore(',').let { c -> if (c.equals(PP.radioEstado, true)) "$c (cidade e estado)" else "$c e ${PP.radioEstado}" }
                            aba == Aba.INTERNACIONAL -> Radio.PAISES.firstOrNull { it.first == pais }?.second ?: pais
                            else -> "Mundo"
                        }
                        val esperando = itens == null || (achadas == null && buscaTipo.isNotBlank() && !msg.startsWith("Não"))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextoCabe(cab + if (n > 0) " · $n rádios" + (if (msg.startsWith("Carregando mais")) " (chegando mais…)" else "") else "", txt - 2, Color(0xFF9FB0F0), modifier = Modifier.weight(1f))
                            if (achadas != null || buscaTipo.isNotBlank()) Box(Modifier.padding(start = 6.dp)) { Btn("✕", locked = locked) { limparBusca() } }
                        }
                        val vazio = when {
                            esperando -> ""
                            achadas == null && buscaTipo.isNotBlank() -> msg
                            itens!!.isEmpty() && aba == Aba.FAVORITOS && achadas == null -> "Nenhuma favorita ainda. Use a estrela ao lado da rádio (resultado de busca ou Favoritos) ou \"Favoritar\" na tela de reprodução."
                            itens.isEmpty() -> msg.ifBlank { "Nenhuma rádio no ar agora." }
                            else -> ""
                        }
                        if (vazio.isNotBlank()) T(vazio, txt - 1, APAGADO, lineHeight = txt + 6)
                        val l = if (esperando) emptyList() else itens ?: emptyList()
                        val altoCartao = if (retrato) 44.dp else 38.dp
                        // 1ª vez sem nada guardado: a lista já nasce no formato final, com a espera em pixel no meio
                        if (esperando) Box(Modifier.weight(1f).fillMaxWidth()) {
                            LinhasVazias(if (retrato) 5 else 7, altoCartao)
                            Carregando(Espera.RADIO, msg.ifBlank { "Buscando rádios no ar…" }, Modifier.align(Alignment.Center).clip(RoundedCornerShape(12.dp)).background(Color(0xE60B1124)).padding(horizontal = 20.dp, vertical = 12.dp), lado = 64.dp, tamanho = txt - 2)
                        } else {
                        val estado = androidx.compose.foundation.lazy.rememberLazyListState()
                        LaunchedEffect(aba, pais, regiao, buscaTxt) { if (estado.firstVisibleItemIndex > 0) estado.scrollToItem(0) }
                        val comPais = aba == Aba.MUNDO || aba == Aba.FAVORITOS && achadas == null
                        LazyColumn(Modifier.weight(1f).focusGroup(), state = estado, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(l.size, key = { i -> l[i].e?.id ?: ("g$i" + l[i].titulo) }, contentType = { i -> if (l[i].e == null) 0 else 1 }) { i ->
                                val it = l[i]
                                if (it.e == null) TextoCabe(it.titulo.uppercase(), txt - 4, Color(0xFF9A8BEA), FontWeight.SemiBold, Modifier.padding(top = 4.dp, start = 4.dp))
                                else CartaoEstacao(ctx, numeros.getOrElse(i) { 1 } - 1, it.e, primeiro = numeros.getOrElse(i) { 0 } == 1, comPais = comPais, estrela = aba == Aba.FAVORITOS || achadas != null, txt = if (retrato) txt else txt - 1, alto = altoCartao, locked = locked) { focada = it }
                            }
                        }
                        }
                    }
                }
            }
            // ---- base: temática, reprodução, mini player ----
            // deitado (TV, tablet): botões mais baixos, como ajustado no simulador em 22/11
            val h = if (retrato) (if (pequeno) 50.dp else 64.dp) else if (pequeno) 40.dp else 46.dp
            val temaBtn: @Composable (Modifier) -> Unit = { m ->
                BotaoHud(m.height(h), false, locked, onClick = {
                    tema = TEMAS[(TEMAS.indexOf(tema) + 1) % TEMAS.size]; try { PP.sp.edit().putString("radioTema", tema.first).apply() } catch (e: Throwable) {}
                    st.say("Tema: ${tema.second}")
                }) {
                    if (retrato) Column(Modifier.weight(1f, fill = false)) {
                        TextoCabe("Tema", txt - 2, Color(0xFF7FC4FF), minimo = 7); TextoCabe(tema.second, txt + 1, Color(0xFF7FC4FF), FontWeight.SemiBold, minimo = 7)
                    } else TextoCabe("Tema: ${tema.second}", txt, Color(0xFFE2E3E9), FontWeight.Medium, minimo = 7, modifier = Modifier.weight(1f, fill = false))
                    IconeTema(tema.first, Modifier.padding(start = 8.dp).size(if (retrato) (if (pequeno) 24.dp else 32.dp) else 24.dp))
                }
            }
            val abrir: @Composable (Modifier) -> Unit = { m ->
                // no celular continua o botão branco em destaque; deitado fica de vidro, texto claro (ajuste do simulador)
                BotaoHud(m.height(h), retrato, locked, onClick = { reproducao = true }) {
                    if (retrato) TextoCabe("Abrir Tela de Reprodução", txt + 3, Color.Unspecified, minimo = 7, brush = Brush.horizontalGradient(listOf(Color(0xFF2F6BFF), Color(0xFF8B4DFF), Color(0xFFB04DFF))))
                    else TextoCabe("Abrir: Reprodução", txt, Color(0xFFE2E3E9), FontWeight.Medium, minimo = 7)
                }
            }
            if (retrato) {
                abas(Modifier.fillMaxWidth())
                Row(Modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { buscas(Modifier.weight(.4f), Modifier.weight(.6f)) }
                mapa(Modifier.fillMaxWidth().height(mapaAlt))
                listaUi(Modifier.fillMaxWidth().height(listaAlt))
                MiniPlayer(Modifier.fillMaxWidth().height(h), txt, locked)
                Row(Modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { temaBtn(Modifier.weight(1f)); abrir(Modifier.weight(1.6f)) }
            } else {
                Box(Modifier.fillMaxWidth().then(if (naTv) Modifier.height(Medidas.faixaTitulo) else Modifier), contentAlignment = Alignment.CenterStart) { abas(Modifier.fillMaxWidth(if (naTv) .66f else 1f)) }
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(if (pequeno) 10.dp else 16.dp)) {
                    // TV e tablet deitado: busca e lista à esquerda (mais larga: o nome da rádio cabe inteiro);
                    // à direita o mapa, o mini player e os dois botões
                    Column(Modifier.weight(.42f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(if (pequeno) 8.dp else 10.dp)) {
                        Row(Modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp)) { buscas(Modifier.weight(.45f), Modifier.weight(.55f)) }
                        listaUi(Modifier.fillMaxWidth().weight(1f))
                    }
                    Column(Modifier.weight(.58f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(if (pequeno) 8.dp else 10.dp)) {
                        mapa(Modifier.fillMaxWidth().weight(1f))
                        MiniPlayer(Modifier.fillMaxWidth().height(h), txt - 1, locked)
                        Row(Modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(if (pequeno) 8.dp else 12.dp)) { abrir(Modifier.weight(1f)); temaBtn(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

/**
 * Mapa (ou globo) com a legenda. É um pedaço à parte de propósito: ele acompanha a rádio em foco, então só ele se refaz
 * enquanto o usuário anda na lista — e só depois que o foco para um instante ([PAUSA_MAPA]), sem redesenhar a cada seta
 * nem pedir o nome da cidade de cada rádio por onde o foco passou.
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
private fun PainelMapa(modifier: Modifier, focada: State<Estacao?>, regiao: Radio.Regiao?, aba: Aba, pais: String, ids: Set<String>, primeiraFavorita: Estacao?, pos: List<Double>, txt: Int, paisesAberto: Boolean, locked: Boolean, aoEscolherPais: (String) -> Unit) {
    val ctx = LocalContext.current
    Mapas.rev.let { }; Radio.cidadeRev.let { }
    val parada by produceState<Estacao?>(null, focada.value) { if (focada.value != null) kotlinx.coroutines.delay(PAUSA_MAPA); value = focada.value }
    val ref = parada ?: Radio.tocando?.takeIf { t -> t.id in ids } ?: primeiraFavorita
    val ccMapa = when {
        ref != null -> ref.pais
        regiao != null -> regiao.cc
        aba == Aba.NACIONAL || aba == Aba.FAVORITOS -> "BR"
        aba == Aba.INTERNACIONAL -> pais
        else -> ""
    }
    val globo = aba == Aba.MUNDO && regiao == null || ccMapa.isBlank() || !Mapas.temMapa(ccMapa)
    if (globo) Mapas.carregarMundo(ctx)
    Moldura(modifier) {
        val estrelas = remember { val r = java.util.Random(5); List(70) { Triple(r.nextFloat(), r.nextFloat(), r.nextFloat() * 1.6f + .4f) } }
        Canvas(Modifier.fillMaxSize()) { estrelas.forEach { (x, y, r) -> drawCircle(Color(0x88C9D4FF), r, Offset(x * size.width, y * size.height)) } }
        val mp = if (!globo) Mapas.pais(ctx, ccMapa) else null
        // os países ficam numa faixa própria: não cobrem mais o alto do mapa
        Column(Modifier.fillMaxSize()) {
        if (paisesAberto) Row(Modifier.padding(start = 10.dp, end = 10.dp, top = 8.dp).horizontalScroll(rememberScrollState()).focusGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Radio.PAISES.filter { it.first.isNotEmpty() }.forEach { (cc, nome) -> Chip(nome, pais == cc, locked) { aoEscolherPais(cc) } }
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
        var legenda = ""
        when {
            mp != null -> {
                val o: Mapas.Origem = remember(mp, ref, regiao, aba, PP.radioCidade) { when {
                    ref != null -> Mapas.origem(mp, ref)
                    regiao != null && regiao.tipo == "cidade" -> Mapas.Origem(setOfNotNull(Mapas.porPonto(mp, regiao.lat, regiao.lon)), regiao.lat, regiao.lon, true)
                    regiao != null && regiao.tipo == "estado" -> Mapas.Origem(setOfNotNull(Mapas.porNome(mp, Radio.ufBR(regiao.estado), regiao.estado)) + Mapas.grupo(mp, regiao.estado), Double.NaN, Double.NaN, false)
                    regiao != null -> Mapas.Origem(emptySet(), Double.NaN, Double.NaN, false)
                    aba == Aba.NACIONAL -> Mapas.Origem(setOfNotNull(Mapas.porPonto(mp, pos.getOrNull(0) ?: Double.NaN, pos.getOrNull(1) ?: Double.NaN) ?: Mapas.porNome(mp, Radio.ufBR(PP.radioEstado), PP.radioEstado)), pos.getOrNull(0) ?: Double.NaN, pos.getOrNull(1) ?: Double.NaN, true)
                    else -> Mapas.Origem(emptySet(), Double.NaN, Double.NaN, false)
                } }
                MapaPais(mp, o.acesa, o.lat, o.lon, Modifier.fillMaxSize())
                val paisNome = java.util.Locale("", ccMapa).getDisplayCountry(java.util.Locale("pt", "BR"))
                val estadoTxt = o.acesa.firstOrNull()?.let { r -> (if (o.acesa.size > 1 && r.grupo.isNotBlank()) r.grupo else r.nome) } ?: ""
                legenda = when {
                    ref != null && o.exato -> listOf(Radio.cidadeDe(ref) ?: "", estadoTxt, paisNome).filter { it.isNotBlank() }.distinct().joinToString(", ") + " · local exato"
                    ref != null && estadoTxt.isNotBlank() -> "$estadoTxt, $paisNome · estado informado pela rádio (sem posição exata)"
                    ref != null -> "$paisNome · a rádio não informa o estado"
                    regiao != null -> regiao.titulo
                    aba == Aba.NACIONAL -> PP.radioCidade.substringBefore(',') + ", " + PP.radioEstado + " – Brasil"
                    else -> paisNome
                }
            }
            globo -> {
                Globo(Mapas.mundo, (ref ?: Radio.tocando)?.pais ?: regiao?.cc ?: "", Modifier.fillMaxSize())
                // o nome do país em português (o banco de rádios manda em inglês)
                legenda = ref?.let { e -> listOf(e.estado.takeIf { it != e.paisNome } ?: "", java.util.Locale("", e.pais).getDisplayCountry(java.util.Locale("pt", "BR"))).filter { it.isNotBlank() }.joinToString(", ") } ?: regiao?.titulo ?: "Rádios mais ouvidas do mundo"
            }
            else -> Carregando(Espera.ESTRELA, "Abrindo o mapa…", Modifier.align(Alignment.Center))
        }
        if (legenda.isNotBlank()) Row(Modifier.align(Alignment.BottomStart).padding(12.dp).fillMaxWidth(.92f).wrapContentWidth(Alignment.Start).clip(RoundedCornerShape(6.dp)).background(Color(0xE6080C14)).padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon("pin", LILAS, 15.dp); TextoCabe(legenda, txt - 2, TEXTO, modifier = Modifier.padding(start = 6.dp))
        }
        }
        }
    }
}
