package com.lumestar.tv

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.animation.core.animateFloat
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
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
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
}
class Mapa(val x0: Float, val y0: Float, val x1: Float, val y1: Float, val regioes: List<Regiao>)

object Mapas {
    private val cache = HashMap<String, Mapa>()
    private val pedidos = HashSet<String>()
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
            android.os.Handler(android.os.Looper.getMainLooper()).post { if (m != null) cache[cc] = m; rev++ }
        }.start()
        return null
    }
    fun temMapa(cc: String) = cc in setOf("BR", "PT", "US", "GB", "FR", "ES", "IT", "DE", "AR", "MX", "CA", "JP")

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

    private fun norm(t: String) = Normalizer.normalize(t, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase().replace(Regex("[^a-z0-9]"), "")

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
        return m.regioes.firstOrNull { norm(it.nome) == n || norm(it.uf) == n }
    }
    /** Estado/região pela posição; se não houver, pelo nome. */
    fun regiao(m: Mapa, lat: Double, lon: Double, estado: String): Regiao? = porPonto(m, lat, lon) ?: porNome(m, "", estado) ?: m.regioes.firstOrNull { it.grupo.isNotBlank() && norm(it.grupo) == norm(estado) }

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
    fun grupo(m: Mapa, estado: String): List<Regiao> { val n = norm(estado); return if (n.isBlank()) emptyList() else m.regioes.filter { it.grupo.isNotBlank() && norm(it.grupo) == n } }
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
    var tam by remember { mutableStateOf(IntSize.Zero) }
    val proj = remember(m, tam) { if (tam.width > 0) Projecao(m, tam.width.toFloat(), tam.height.toFloat()) else null }
    val caminhos = remember(proj) { proj?.let { p -> m.regioes.map { it to p.caminho(it) } } ?: emptyList() }
    Canvas(modifier.onSizeChanged { tam = it }) {
        val p = proj ?: return@Canvas
        val traco = Brush.linearGradient(listOf(Color(0xFF7FC4FF), LILAS, Color(0xFFC79BFF)), Offset.Zero, Offset(size.width, size.height))
        clipRect {
            caminhos.forEach { (r, c) ->
                if (r in acesa) drawPath(c, Brush.linearGradient(listOf(Color(0xFFCDB8FF), Color(0xFF8FC8FF)), Offset(p.x(r.cx) - 60f, p.y(r.cy) - 60f), Offset(p.x(r.cx) + 60f, p.y(r.cy) + 60f)))
                else drawPath(c, Color(0x5520285A))
            }
            caminhos.forEach { (_, c) -> drawPath(c, traco, alpha = .85f, style = Stroke(1.3f)) }
            if (!pinLat.isNaN() && !pinLon.isNaN()) {
                val x = p.x(pinLon.toFloat()); val y = p.y(pinLat.toFloat())
                if (x in 0f..size.width && y in 0f..size.height) pino(x, y, size.minDimension * .022f)
            }
        }
    }
}

// ---------- globo (Mundo) ----------
private val CIDADES = listOf(139.7f to 35.7f, -0.1f to 51.5f, -74f to 40.7f, 151.2f to -33.9f, -43.2f to -22.9f, 2.35f to 48.85f, 77.2f to 28.6f, 18.4f to -33.9f, -99.1f to 19.4f, 37.6f to 55.8f)

@Composable
private fun Globo(paises: List<Regiao>?, alvo: String, modifier: Modifier) {
    // gira devagar; quando há uma rádio tocando, balança em volta do país dela (ele fica sempre à vista)
    val centro = remember(paises, alvo) { paises?.filter { it.uf == alvo }?.maxByOrNull { r -> r.aneis.sumOf { it.size } }?.let { it.cx to it.cy } }
    var t by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(Unit) {
        var ult = 0L
        while (true) withFrameNanos { n -> if (n - ult >= 33_000_000L) { if (ult != 0L) t += (n - ult) / 1e9f; ult = n } }
    }
    val giro = remember { Path() }
    Canvas(modifier) {
        val R = size.minDimension * .42f; val cx = size.width / 2; val cy = size.height / 2
        val lon0 = Math.toRadians((centro?.let { it.first + 28f * sin(t * .25f) } ?: (t * 8f % 360f)).toDouble())
        val lat0 = Math.toRadians((centro?.second?.coerceIn(-35f, 35f) ?: 15f).toDouble())
        val s0 = sin(lat0); val c0 = cos(lat0)
        // projeção ortográfica; o que fica atrás vai para a borda
        fun proj(lon: Float, lat: Float, out: FloatArray): Boolean {
            val l = Math.toRadians(lon.toDouble()) - lon0; val f = Math.toRadians(lat.toDouble())
            val cf = cos(f); val x = cf * sin(l); val y = c0 * sin(f) - s0 * cf * cos(l)
            val vis = s0 * sin(f) + c0 * cf * cos(l) >= 0
            if (vis) { out[0] = cx + (x * R).toFloat(); out[1] = cy - (y * R).toFloat() }
            else { val d = sqrt(x * x + y * y).coerceAtLeast(1e-6); out[0] = cx + (x / d * R).toFloat(); out[1] = cy - (y / d * R).toFloat() }
            return vis
        }
        val o = FloatArray(2)
        // atmosfera discreta (sem clarão)
        drawCircle(Brush.radialGradient(listOf(Color(0x334FA3FF), Color(0x229B5CFF), Color.Transparent), Offset(cx, cy), R * 1.22f), R * 1.22f, Offset(cx, cy))
        drawCircle(Brush.radialGradient(listOf(Color(0xFF15204A), Color(0xFF0A1028)), Offset(cx - R * .3f, cy - R * .3f), R * 1.4f), R, Offset(cx, cy))
        // grade de latitude/longitude
        for (la in -60..60 step 30) { giro.reset(); var ini = true; for (lo in -180..180 step 6) { if (proj(lo.toFloat(), la.toFloat(), o)) { if (ini) giro.moveTo(o[0], o[1]) else giro.lineTo(o[0], o[1]); ini = false } else ini = true }; drawPath(giro, Color(0x224FA3FF), style = Stroke(1f)) }
        for (lo in -180 until 180 step 30) { giro.reset(); var ini = true; for (la in -90..90 step 6) { if (proj(lo.toFloat(), la.toFloat(), o)) { if (ini) giro.moveTo(o[0], o[1]) else giro.lineTo(o[0], o[1]); ini = false } else ini = true }; drawPath(giro, Color(0x224FA3FF), style = Stroke(1f)) }
        // países
        paises?.forEach { r ->
            giro.reset(); var algum = false
            r.aneis.forEach { a ->
                var i = 0; var vis = false
                while (i + 1 < a.size) { if (proj(a[i], a[i + 1], o)) vis = true; if (i == 0) giro.moveTo(o[0], o[1]) else giro.lineTo(o[0], o[1]); i += 2 }
                giro.close(); if (vis) algum = true
            }
            if (!algum) return@forEach
            if (r.uf == alvo) drawPath(giro, Brush.linearGradient(listOf(Color(0xFFCDB8FF), Color(0xFF8FC8FF)), Offset(cx - R, cy - R), Offset(cx + R, cy + R)))
            else drawPath(giro, Color(0x4426306A))
            drawPath(giro, Color(0xAA8FB4FF), style = Stroke(1f))
        }
        // linhas de rede do país da rádio até as grandes cidades
        centro?.let { (ax, ay) ->
            CIDADES.forEach { (bx, by) ->
                giro.reset(); var ini = true
                for (k in 0..24) { val u = k / 24f; if (proj(ax + (bx - ax) * u, ay + (by - ay) * u + 12f * sin(u * PI.toFloat()), o)) { if (ini) giro.moveTo(o[0], o[1]) else giro.lineTo(o[0], o[1]); ini = false } else ini = true }
                drawPath(giro, Brush.linearGradient(listOf(AZUL, ROXO), Offset(cx - R, cy), Offset(cx + R, cy)), alpha = .55f, style = Stroke(1.4f))
                if (proj(bx, by, o)) drawCircle(Color(0xFFBFD8FF), 2.4f, Offset(o[0], o[1]))
            }
            if (proj(ax, ay, o)) pino(o[0], o[1], R * .05f)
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
        Modifier.clip(RoundedCornerShape(8.dp)).then(Foco(f)).focusProperties { canFocus = !locked }
            .onFocusChanged { val n = it.isFocused; if (n && !f) Sfx.tick(); f = n }
            .clickable(remember { MutableInteractionSource() }, null) { Sfx.ok(); onClick() }
            .padding(horizontal = 14.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        T(nome, txt, if (on) Color.White else if (f) TEXTO else APAGADO, if (on) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1)
        Box(Modifier.padding(top = 6.dp).width(if (on) 110.dp else 0.dp).height(3.dp).clip(RoundedCornerShape(2.dp)).background(GRAD))
    }
}

@Composable
private fun Moldura(modifier: Modifier, content: @Composable BoxScope.() -> Unit) =
    Box(modifier.clip(RoundedCornerShape(6.dp)).background(Color(0xCC0B1124)).border(1.dp, Brush.linearGradient(listOf(AZUL, ROXO)), RoundedCornerShape(6.dp)), content = content)

/** Barrinhas de equalizador do cartão: mexem só na rádio que está tocando. */
@Composable
private fun Equalizador(vivo: Boolean, modifier: Modifier) {
    val t = if (vivo) androidx.compose.animation.core.rememberInfiniteTransition(label = "eq").animateFloat(0f, 6.2832f,
        androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1400, easing = androidx.compose.animation.core.LinearEasing)), label = "t").value else 0f
    Canvas(modifier) {
        val n = 48; val w = size.width / n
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
private fun CartaoEstacao(ctx: Context, i: Int, e: Estacao, ativo: Boolean, estrela: Boolean, txt: Int, locked: Boolean, aoFocar: (Estacao) -> Unit) {
    var f by remember { mutableStateOf(false) }
    val tocando = Radio.tocando?.id == e.id
    Row(verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).clip(RoundedCornerShape(4.dp))
                .background(if (f) Color(0x332A3570) else Color(0x99101634))
                .border(if (ativo || f) 1.6.dp else 1.dp, if (f) Brush.linearGradient(listOf(Color.White, Color.White)) else if (ativo) Brush.linearGradient(listOf(AZUL, LILAS, ROXO)) else Brush.linearGradient(listOf(Color(0x664F6BD8), Color(0x667A5CD8))), RoundedCornerShape(4.dp))
                .focusProperties { canFocus = !locked }
                .onFocusChanged { val n = it.isFocused; if (n && !f) { Sfx.tick(); aoFocar(e) }; f = n }
                .clickable(remember { MutableInteractionSource() }, null) { Sfx.ok(); Radio.tocar(ctx, e) }
                .padding(vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            T("%02d".format(i + 1), txt - 3, Color(0xFF8FA3E8), modifier = Modifier.width(40.dp).padding(start = 12.dp))
            Box(Modifier.width(1.dp).height(30.dp).background(Color(0x554F6BD8)))
            Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    T(e.nome, txt, NOME, FontWeight.Medium, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                    T(" [${e.pais}]", txt, Color(0xFF9D8CFF), maxLines = 1)
                }
                Equalizador(tocando && !Radio.pausado, Modifier.fillMaxWidth().height(8.dp).padding(top = 2.dp))
            }
        }
        if (estrela) {
            var fs by remember { mutableStateOf(false) }
            val fav = Radio.favorita(e)
            Box(Modifier.padding(start = 6.dp).size(42.dp).clip(RoundedCornerShape(21.dp)).then(Foco(fs)).focusProperties { canFocus = !locked }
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
class TemaRadio(val first: String, val second: String, val third: Int, val video: Int?)
private val TEMAS = listOf(TemaRadio("ferias", "Férias", R.drawable.radio_ferias, R.raw.radio_ferias), TemaRadio("salao", "Salão clássico", R.drawable.radio_salao, R.raw.radio_salao), TemaRadio("noite", "Noite", R.drawable.radio_mundo, null))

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
private fun MiniPlayer(modifier: Modifier, txt: Int) {
    val e = Radio.tocando
    Moldura(modifier) {
        Row(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            OndaMini(e != null && !Radio.pausado && Radio.estado.isBlank(), Modifier.weight(.45f).fillMaxHeight().padding(vertical = 10.dp))
            Column(Modifier.weight(.55f).padding(start = 14.dp)) {
                if (e == null) T("Escolha uma rádio na lista", txt, APAGADO, maxLines = 1)
                else {
                    Row { T(e.nome, txt + 1, NOME, FontWeight.Medium, maxLines = 1, modifier = Modifier.weight(1f, fill = false)); T(" [${e.pais}]", txt + 1, Color(0xFF9D8CFF), maxLines = 1) }
                    T(Radio.estado.ifBlank { if (Radio.pausado) "Pausada" else Radio.faixa.ifBlank { listOf(e.cidade, e.estado).filter { it.isNotBlank() }.joinToString(" · ").ifBlank { "Ao vivo" } } }, txt - 3, APAGADO, maxLines = 1)
                }
            }
        }
    }
}

@Composable
private fun OndaMini(vivo: Boolean, modifier: Modifier) {
    val t = if (vivo) androidx.compose.animation.core.rememberInfiniteTransition(label = "onda").animateFloat(0f, 6.2832f,
        androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(1500, easing = androidx.compose.animation.core.LinearEasing)), label = "t").value else 0f
    Canvas(modifier) {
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
        else androidx.compose.ui.text.TextStyle(color = cor, fontSize = androidx.compose.ui.unit.TextUnit(tam, androidx.compose.ui.unit.TextUnitType.Sp), fontFamily = F.body, fontWeight = peso)
    androidx.compose.foundation.text.BasicText(t, modifier.drawWithContent { if (pronto) drawContent() }, style = estilo, maxLines = 1, softWrap = false,
        overflow = androidx.compose.ui.text.style.TextOverflow.Clip,
        onTextLayout = { r -> if (r.hasVisualOverflow && tam > minimo) tam = (tam * .9f).coerceAtLeast(minimo.toFloat()) else pronto = true })
}

// ---------- a tela ----------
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
        TelaReproducao(st, locked, tema.third, tema.video, tema.first) { reproducao = false }
        return
    }
    var aba by remember { mutableStateOf(Aba.values().firstOrNull { it.name == pedido } ?: Aba.values().firstOrNull { it.name == (try { PP.sp.getString("radioAba", "") } catch (e: Throwable) { "" }) } ?: Aba.NACIONAL) }
    var pais by remember { mutableStateOf(try { PP.sp.getString("radioPais", "US") ?: "US" } catch (e: Throwable) { "US" }) }
    var daCidade by remember { mutableStateOf<List<Estacao>?>(null) }
    var doEstado by remember { mutableStateOf<List<Estacao>>(emptyList()) }
    var doPais by remember { mutableStateOf<List<Estacao>?>(null) }
    var doMundo by remember { mutableStateOf<List<Estacao>?>(null) }
    // busca: por região (lista completa da região) ou por estação (nome da rádio)
    var regiao by remember { mutableStateOf<Radio.Regiao?>(null) }
    var achadas by remember { mutableStateOf<List<Estacao>?>(null) }
    var buscaTxt by remember { mutableStateOf("") }
    var buscaTipo by remember { mutableStateOf("") }
    var msg by remember { mutableStateOf("") }
    var focada by remember { mutableStateOf<Estacao?>(null) }
    val reqRegiao = remember { FocusRequester() }
    val reqEstacao = remember { FocusRequester() }
    Mapas.rev.let { }; Radio.cidadeRev.let { }
    Radio.carregarFavoritas()
    if (PP.radioEstado.isBlank()) { PP.radioCidade = "Rio de Janeiro, Rio de Janeiro"; PP.radioEstado = "Rio de Janeiro"; PP.radioPos = "-22.9068,-43.1729" }
    val pos = PP.radioPos.split(',').mapNotNull { it.toDoubleOrNull() }
    LaunchedEffect(PP.radioCidade) {
        daCidade = null
        Radio.listaCidade("BR", PP.radioCidade.substringBefore(','), PP.radioEstado, pos.getOrNull(0) ?: Double.NaN, pos.getOrNull(1) ?: Double.NaN) { l, m -> daCidade = l; if (aba == Aba.NACIONAL && l.isEmpty()) msg = m }
        Radio.listaEstado("BR", PP.radioEstado) { l, _ -> doEstado = l }
    }
    LaunchedEffect(aba, pais) {
        when (aba) {
            Aba.INTERNACIONAL -> { doPais = null; val alvo = pais; Radio.listaPais(alvo) { l, m -> if (pais == alvo && aba == Aba.INTERNACIONAL) { doPais = l; msg = m } } }
            Aba.MUNDO -> if (doMundo == null) Radio.buscarPais("") { l, m -> doMundo = Radio.ordenar(l, porPais = true); msg = m }
            else -> {}
        }
    }
    fun limparBusca() { regiao = null; achadas = null; buscaTxt = ""; buscaTipo = ""; msg = ""; focada = null }
    fun mudarAba(a: Aba) { aba = a; limparBusca(); try { PP.sp.edit().putString("radioAba", a.name).apply() } catch (e: Throwable) {} }
    fun mudarPais(cc: String) { pais = cc; try { PP.sp.edit().putString("radioPais", cc).apply() } catch (e: Throwable) {} }

    fun buscarRegiao(q: String) {
        limparBusca(); if (q.isBlank()) return
        buscaTxt = q; buscaTipo = "regiao"; msg = "Procurando a região $q…"
        Radio.resolverRegiao(q) { rg ->
            if (rg == null) { msg = "Não achei a região \"$q\". Tente cidade, estado ou país."; return@resolverRegiao }
            if (rg.cc == "BR" && rg.tipo == "cidade") {
                // cidade do Brasil: vira a cidade do Nacional
                PP.radioCidade = rg.cidade + ", " + rg.estado; PP.radioEstado = rg.estado; PP.radioPos = "${rg.lat},${rg.lon}"
                aba = Aba.NACIONAL; limparBusca(); st.say("Rádios de ${rg.cidade}"); return@resolverRegiao
            }
            if (rg.cc == "BR") aba = Aba.NACIONAL else if (rg.cc.isNotBlank()) { aba = Aba.INTERNACIONAL; mudarPais(rg.cc) }
            regiao = rg; buscaTxt = q; buscaTipo = "regiao"; msg = "Carregando todas as rádios de ${rg.titulo}…"
            Radio.listaRegiao(rg) { l, m -> if (regiao === rg) { achadas = l; msg = m } }
        }
    }
    fun buscarEstacao(q: String) {
        limparBusca(); if (q.isBlank()) return
        buscaTxt = q; buscaTipo = "estacao"; msg = "Procurando a rádio $q…"
        Radio.buscarEstacao(q, when (aba) { Aba.NACIONAL -> "BR"; Aba.INTERNACIONAL -> pais; else -> "" }) { l, m -> if (buscaTxt == q && buscaTipo == "estacao") { achadas = l; msg = m } }
    }

    // ---- a lista (playlist) da tela ----
    // (guardada: só é refeita quando os dados mudam, não a cada movimento do foco — listas de milhares de rádios)
    val favs = Radio.favoritas
    // grupos de um país inteiro: o estado conferido no mapa (código oficial ou posição), não o texto livre da rádio
    fun porRegiao(l: List<Estacao>, cc: String): List<ItemRadio> {
        val m = if (Mapas.temMapa(cc)) Mapas.pais(ctx, cc) else null
        val sem = "Região não informada"
        val g: (Estacao) -> String = if (m != null) { e ->
            // só pelo código oficial/nome (rápido); a posição fica para o mapa da rádio escolhida
            (Mapas.porNome(m, e.uf, if (e.estado == e.paisNome) "" else e.estado) ?: Mapas.grupo(m, e.estado).firstOrNull())?.let { r -> if (r.grupo.isNotBlank() && cc in setOf("GB", "FR", "IT", "ES")) r.grupo else r.nome } ?: sem
        } else { e -> e.estado.takeIf { it.isNotBlank() && it != e.paisNome } ?: sem }
        val cache = HashMap<String, String>(); val gc: (Estacao) -> String = { e -> cache.getOrPut(e.id) { g(e) } }
        return comGrupos(Radio.ordenarPor(l, gc, sem), gc)
    }
    val itens: List<ItemRadio>? = remember(achadas, regiao, aba, pais, daCidade, doEstado, doPais, doMundo, favs, PP.radioCidade, Mapas.rev) { when {
        achadas != null -> if (regiao?.tipo == "pais") porRegiao(achadas!!, regiao!!.cc) else comGrupos(achadas!!, null)
        aba == Aba.NACIONAL -> daCidade?.let { c ->
            val cid = PP.radioCidade.substringBefore(','); val ids = c.map { it.id }.toHashSet()
            val resto = doEstado.filter { it.id !in ids }
            (if (c.isNotEmpty()) listOf(ItemRadio(null, cid)) + c.map { ItemRadio(it) } else emptyList()) +
                (if (resto.isNotEmpty()) listOf(ItemRadio(null, "Todo o estado · " + PP.radioEstado)) + resto.map { ItemRadio(it) } else emptyList())
        }
        aba == Aba.INTERNACIONAL -> doPais?.let { l -> porRegiao(l, pais) }
        aba == Aba.MUNDO -> doMundo?.let { l -> comGrupos(l) { e -> e.paisNome.ifBlank { e.pais } } }
        else -> Radio.ordenar(favs).map { ItemRadio(it) }
    } }
    val estacoes = remember(itens) { itens?.mapNotNull { it.e } ?: emptyList() }
    val ids = remember(estacoes) { estacoes.map { it.id }.toHashSet() }
    val numeros = remember(itens) { var n = 0; IntArray(itens?.size ?: 0) { i -> if (itens!![i].e != null) ++n else 0 } }
    val ref = focada ?: Radio.tocando?.takeIf { t -> t.id in ids } ?: if (aba == Aba.FAVORITOS) estacoes.firstOrNull() else null
    val ccMapa = when {
        ref != null -> ref.pais
        regiao != null -> regiao!!.cc
        aba == Aba.NACIONAL -> "BR"
        aba == Aba.INTERNACIONAL -> pais
        aba == Aba.FAVORITOS -> "BR"
        else -> ""
    }.let { if (aba == Aba.MUNDO && ref == null && regiao == null) "" else it }
    val globo = aba == Aba.MUNDO && regiao == null || ccMapa.isBlank() || !Mapas.temMapa(ccMapa)
    if (globo) Mapas.carregarMundo(ctx)

    BoxWithConstraints(Modifier.fillMaxSize().background(FUNDO)) {
        val retrato = maxHeight > maxWidth
        val mapaAlt = minOf(maxWidth / 1.5f, maxHeight * .28f)
        val pequeno = minOf(maxWidth, maxHeight) < 480.dp
        val txt = if (pequeno) 13 else 15
        Canvas(Modifier.fillMaxSize()) {
            val g = 48.dp.toPx(); var x = 0f; while (x < size.width) { drawLine(Color(0x0D6F8CFF), Offset(x, 0f), Offset(x, size.height)); x += g }
            var y = 0f; while (y < size.height) { drawLine(Color(0x0D6F8CFF), Offset(0f, y), Offset(size.width, y)); y += g }
            drawCircle(Brush.radialGradient(listOf(Color(0x226B3CFF), Color.Transparent), Offset(size.width, size.height), size.maxDimension * .5f), size.maxDimension * .5f, Offset(size.width, size.height))
        }
        val pad = if (pequeno) 10.dp else 28.dp
        val alto = if (pequeno) 44.dp else 46.dp
        // celular em pé: a página inteira rola quando a tela é baixa, e a lista nunca fica menor que 300 dp
        val listaAlt = maxOf(300.dp, maxHeight - mapaAlt - 300.dp)
        Column(Modifier.fillMaxSize().then(if (retrato) Modifier.verticalScroll(rememberScrollState()) else Modifier).padding(horizontal = pad, vertical = if (pequeno) 8.dp else 18.dp), verticalArrangement = Arrangement.spacedBy(if (pequeno) 8.dp else 14.dp)) {
            // ---- topo: abas + busca por região (menor) + busca por estação ----
            val abas: @Composable (Modifier) -> Unit = { m ->
                Column(m) {
                    Row(Modifier.horizontalScroll(rememberScrollState()).focusGroup(), verticalAlignment = Alignment.Bottom) {
                        Aba.values().forEach { a -> AbaTopo(a.titulo, aba == a, locked, txt + 1) { mudarAba(a) } }
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(Brush.horizontalGradient(listOf(Color(0x664FA3FF), Color(0x669B5CFF)))))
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
            if (retrato) {
                abas(Modifier.fillMaxWidth())
                Row(Modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { buscas(Modifier.weight(.4f), Modifier.weight(.6f)) }
            } else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                abas(Modifier.weight(.6f))
                Row(Modifier.weight(.4f).focusGroup(), horizontalArrangement = Arrangement.spacedBy(10.dp)) { buscas(Modifier.weight(.38f), Modifier.weight(.62f)) }
            }

            // ---- mapa + lista ----
            val mapa: @Composable (Modifier) -> Unit = { m ->
                Moldura(m) {
                    val estrelas = remember { List(70) { Triple(Math.random().toFloat(), Math.random().toFloat(), (Math.random() * 1.6 + .4).toFloat()) } }
                    Canvas(Modifier.fillMaxSize()) { estrelas.forEach { (x, y, r) -> drawCircle(Color(0x88C9D4FF), r, Offset(x * size.width, y * size.height)) } }
                    val mp = if (!globo) Mapas.pais(ctx, ccMapa) else null
                    var legenda = ""
                    when {
                        mp != null -> {
                            val o: Mapas.Origem = when {
                                ref != null -> Mapas.origem(mp, ref)
                                regiao != null && regiao!!.tipo == "cidade" -> Mapas.Origem(setOfNotNull(Mapas.porPonto(mp, regiao!!.lat, regiao!!.lon)), regiao!!.lat, regiao!!.lon, true)
                                regiao != null && regiao!!.tipo == "estado" -> Mapas.Origem(setOfNotNull(Mapas.porNome(mp, Radio.ufBR(regiao!!.estado), regiao!!.estado)) + Mapas.grupo(mp, regiao!!.estado), Double.NaN, Double.NaN, false)
                                regiao != null -> Mapas.Origem(emptySet(), Double.NaN, Double.NaN, false)
                                aba == Aba.NACIONAL -> Mapas.Origem(setOfNotNull(Mapas.porPonto(mp, pos.getOrNull(0) ?: Double.NaN, pos.getOrNull(1) ?: Double.NaN) ?: Mapas.porNome(mp, Radio.ufBR(PP.radioEstado), PP.radioEstado)), pos.getOrNull(0) ?: Double.NaN, pos.getOrNull(1) ?: Double.NaN, true)
                                else -> Mapas.Origem(emptySet(), Double.NaN, Double.NaN, false)
                            }
                            MapaPais(mp, o.acesa, o.lat, o.lon, Modifier.fillMaxSize())
                            val paisNome = java.util.Locale("", ccMapa).getDisplayCountry(java.util.Locale("pt", "BR"))
                            val estadoTxt = o.acesa.firstOrNull()?.let { r -> (if (o.acesa.size > 1 && r.grupo.isNotBlank()) r.grupo else r.nome) } ?: ""
                            legenda = when {
                                ref != null && o.exato -> listOf(Radio.cidadeDe(ref) ?: "", estadoTxt, paisNome).filter { it.isNotBlank() }.distinct().joinToString(", ") + " · local exato"
                                ref != null && estadoTxt.isNotBlank() -> "$estadoTxt, $paisNome · estado informado pela rádio (sem posição exata)"
                                ref != null -> "$paisNome · a rádio não informa o estado"
                                regiao != null -> regiao!!.titulo
                                aba == Aba.NACIONAL -> PP.radioCidade.substringBefore(',') + ", " + PP.radioEstado + " – Brasil"
                                else -> paisNome
                            }
                        }
                        globo -> {
                            Globo(Mapas.mundo, (ref ?: Radio.tocando)?.pais ?: regiao?.cc ?: "", Modifier.fillMaxSize())
                            legenda = ref?.let { e -> listOf(e.estado.takeIf { it != e.paisNome } ?: "", e.paisNome).filter { it.isNotBlank() }.joinToString(", ") } ?: regiao?.titulo ?: "Rádios mais ouvidas do mundo"
                        }
                        else -> T("Carregando o mapa…", txt, APAGADO, modifier = Modifier.align(Alignment.Center))
                    }
                    if (aba == Aba.INTERNACIONAL && regiao == null && achadas == null) Row(Modifier.align(Alignment.TopStart).padding(10.dp).horizontalScroll(rememberScrollState()).focusGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Radio.PAISES.filter { it.first.isNotEmpty() }.forEach { (cc, nome) -> Chip(nome, pais == cc, locked) { mudarPais(cc); focada = null } }
                    }
                    if (legenda.isNotBlank()) Row(Modifier.align(Alignment.BottomStart).padding(12.dp).fillMaxWidth(.92f).wrapContentWidth(Alignment.Start).clip(RoundedCornerShape(6.dp)).background(Color(0xE6080C14)).padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon("pin", LILAS, 15.dp); TextoCabe(legenda, txt - 2, TEXTO, modifier = Modifier.padding(start = 6.dp))
                    }
                }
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
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextoCabe(cab + if (n > 0) " · $n rádios" else "", txt - 2, Color(0xFF9FB0F0), modifier = Modifier.weight(1f))
                            if (achadas != null) Box(Modifier.padding(start = 6.dp)) { Btn("✕", locked = locked) { limparBusca() } }
                        }
                        val vazio = when {
                            itens == null || (achadas == null && buscaTipo.isNotBlank()) -> msg.ifBlank { if (aba == Aba.INTERNACIONAL) "Carregando todas as rádios no ar do país (pode levar alguns segundos)…" else "Buscando rádios no ar…" }
                            itens.isEmpty() && aba == Aba.FAVORITOS && achadas == null -> "Nenhuma favorita ainda. Use a estrela ao lado da rádio (resultado de busca ou Favoritos) ou \"Favoritar\" na tela de reprodução."
                            itens.isEmpty() -> msg.ifBlank { "Nenhuma rádio no ar agora." }
                            else -> ""
                        }
                        if (vazio.isNotBlank()) T(vazio, txt - 1, APAGADO, lineHeight = txt + 6)
                        else if (msg.startsWith("Carregando mais")) TextoCabe(msg, txt - 3, APAGADO)
                        val l = itens ?: emptyList()
                        val estado = androidx.compose.foundation.lazy.rememberLazyListState()
                        LaunchedEffect(aba, pais, regiao, buscaTxt) { if (estado.firstVisibleItemIndex > 0) estado.scrollToItem(0) }
                        LazyColumn(Modifier.weight(1f).focusGroup(), state = estado, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(l.size, key = { i -> l[i].e?.id ?: ("g$i" + l[i].titulo) }, contentType = { i -> if (l[i].e == null) 0 else 1 }) { i ->
                                val it = l[i]
                                if (it.e == null) TextoCabe(it.titulo.uppercase(), txt - 3, Color(0xFF8C7BDA), FontWeight.SemiBold, Modifier.padding(top = 6.dp, start = 4.dp))
                                else CartaoEstacao(ctx, numeros[i] - 1, it.e, ativo = Radio.tocando?.id == it.e.id, estrela = aba == Aba.FAVORITOS || achadas != null, txt = if (retrato) txt else txt - 2, locked = locked) { focada = it }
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
                mapa(Modifier.fillMaxWidth().height(mapaAlt))
                listaUi(Modifier.fillMaxWidth().height(listaAlt))
                MiniPlayer(Modifier.fillMaxWidth().height(h), txt)
                Row(Modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { temaBtn(Modifier.weight(1f)); abrir(Modifier.weight(1.6f)) }
            } else Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(if (pequeno) 10.dp else 18.dp)) {
                // TV e tablet deitado (simulador, 22/11): lista à esquerda; à direita o mapa, o mini player e os dois botões
                listaUi(Modifier.weight(.32f).fillMaxHeight())
                Column(Modifier.weight(.68f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(if (pequeno) 8.dp else 10.dp)) {
                    mapa(Modifier.fillMaxWidth().weight(1f))
                    MiniPlayer(Modifier.fillMaxWidth().height(h), txt - 1)
                    Row(Modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(if (pequeno) 8.dp else 12.dp)) { abrir(Modifier.weight(1f)); temaBtn(Modifier.weight(1f)) }
                }
            }
        }
    }
}
