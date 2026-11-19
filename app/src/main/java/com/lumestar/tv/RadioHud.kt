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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
 * (país com o estado aceso, ou o globo no Mundo), lista enxuta à direita, Temática, botão da tela de reprodução e mini player.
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

    /** Estado/região da rádio: pela localização dela; se não tiver, pelo nome do estado. */
    fun regiao(m: Mapa, lat: Double, lon: Double, estado: String): Regiao? {
        if (!lat.isNaN() && !lon.isNaN() && !(lat == 0.0 && lon == 0.0))
            m.regioes.firstOrNull { r -> r.aneis.any { dentro(it, lon.toFloat(), lat.toFloat()) } }?.let { return it }
        val n = norm(estado); if (n.isBlank()) return null
        return m.regioes.firstOrNull { norm(it.nome) == n || norm(it.uf) == n }
            ?: m.regioes.firstOrNull { it.grupo.isNotBlank() && norm(it.grupo) == n }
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
            Box(Modifier.padding(start = 8.dp).size(34.dp).clip(RoundedCornerShape(17.dp)).then(Foco(fs)).focusProperties { canFocus = !locked }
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
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center, content = content
    )
}

/** Temáticas da tela de reprodução (o cenário de fundo). */
private val TEMAS = listOf(Triple("ferias", "Férias", R.drawable.radio_ferias), Triple("casa", "Em casa", R.drawable.radio_nacional), Triple("noite", "Noite", R.drawable.radio_mundo))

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
        "casa" -> drawPath(Path().apply { moveTo(w * .12f, h * .5f); lineTo(w * .5f, h * .15f); lineTo(w * .88f, h * .5f); moveTo(w * .22f, h * .42f); lineTo(w * .22f, h * .9f); lineTo(w * .78f, h * .9f); lineTo(w * .78f, h * .42f) }, b, style = st)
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

// ---------- a tela ----------
private enum class Aba(val titulo: String) { NACIONAL("NACIONAL"), INTERNACIONAL("INTERNACIONAL"), MUNDO("MUNDO"), FAVORITOS("FAVORITOS") }

@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun RadioPage(st: AppState, locked: Boolean) {
    val ctx = LocalContext.current
    var reproducao by remember { mutableStateOf(false) }
    var tema by remember { mutableStateOf(TEMAS.firstOrNull { it.first == (try { PP.sp.getString("radioTema", "") } catch (e: Throwable) { "" }) } ?: TEMAS[0]) }
    if (reproducao) {
        BackHandler { reproducao = false }
        TelaReproducao(st, locked, tema.third) { reproducao = false }
        return
    }
    var aba by remember { mutableStateOf(Aba.values().firstOrNull { it.name == (try { PP.sp.getString("radioAba", "") } catch (e: Throwable) { "" }) } ?: Aba.NACIONAL) }
    var pais by remember { mutableStateOf(try { PP.sp.getString("radioPais", "US") ?: "US" } catch (e: Throwable) { "US" }) }
    var perto by remember { mutableStateOf<List<Estacao>?>(null) }
    var doEstado by remember { mutableStateOf<List<Estacao>>(emptyList()) }
    var doPais by remember { mutableStateOf<List<Estacao>?>(null) }
    var doMundo by remember { mutableStateOf<List<Estacao>?>(null) }
    var achadas by remember { mutableStateOf<List<Estacao>?>(null) }
    var msg by remember { mutableStateOf("") }
    var focada by remember { mutableStateOf<Estacao?>(null) }
    val buscaReq = remember { FocusRequester() }
    Mapas.rev.let { }
    Radio.carregarFavoritas()
    if (PP.radioEstado.isBlank()) { PP.radioCidade = "Rio de Janeiro, Rio de Janeiro"; PP.radioEstado = "Rio de Janeiro"; PP.radioPos = "-22.9068,-43.1729" }
    val pos = PP.radioPos.split(',').mapNotNull { it.toDoubleOrNull() }
    LaunchedEffect(PP.radioCidade) {
        perto = null; Radio.buscar(PP.radioCidade, PP.radioEstado, pos.getOrNull(0), pos.getOrNull(1)) { p, e, m -> perto = p; doEstado = e; if (aba == Aba.NACIONAL) msg = m }
    }
    LaunchedEffect(aba, pais) {
        achadas = null; focada = null
        when (aba) {
            Aba.INTERNACIONAL -> { doPais = null; Radio.buscarPais(pais) { l, m -> doPais = l; msg = m } }
            Aba.MUNDO -> if (doMundo == null) Radio.buscarPais("") { l, m -> doMundo = l; msg = m }
            else -> {}
        }
    }
    fun mudarAba(a: Aba) { aba = a; msg = ""; try { PP.sp.edit().putString("radioAba", a.name).apply() } catch (e: Throwable) {} }
    val lista: List<Estacao>? = achadas ?: when (aba) {
        Aba.NACIONAL -> perto?.let { (it + doEstado).distinctBy { e -> e.id } }
        Aba.INTERNACIONAL -> doPais
        Aba.MUNDO -> doMundo
        Aba.FAVORITOS -> Radio.favoritas
    }
    // a rádio que o mapa mostra: a que está com o foco na lista; senão a que está tocando
    val ref = focada ?: Radio.tocando?.takeIf { t -> lista?.any { it.id == t.id } == true } ?: if (aba == Aba.FAVORITOS) lista?.firstOrNull() else null
    val ccMapa = when (aba) { Aba.NACIONAL -> "BR"; Aba.INTERNACIONAL -> pais; Aba.MUNDO -> ""; Aba.FAVORITOS -> ref?.pais ?: "BR" }
    if (aba == Aba.MUNDO || (ccMapa.isNotBlank() && !Mapas.temMapa(ccMapa))) Mapas.carregarMundo(ctx)

    fun buscar(q: String) {
        if (q.isBlank()) { achadas = null; return }
        val qn = Normalizer.normalize(q, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase().trim()
        Radio.PAISES.firstOrNull { it.first.isNotBlank() && Normalizer.normalize(it.second, Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "").lowercase() == qn }?.let { (cc, nome) ->
            pais = cc; try { PP.sp.edit().putString("radioPais", cc).apply() } catch (e: Throwable) {}; mudarAba(Aba.INTERNACIONAL); st.say("Rádios de $nome"); return
        }
        if (aba == Aba.NACIONAL) {
            msg = "Procurando $q…"
            Weather.search(q) { l, m ->
                val p = l.firstOrNull { it.country.contains("Bras", true) || it.country.contains("Braz", true) }
                if (p == null) { msg = m.ifBlank { "Não achei essa cidade no Brasil." }; return@search }
                msg = ""; PP.radioCidade = p.name + ", " + p.region; PP.radioEstado = p.region; PP.radioPos = "${p.lat},${p.lon}"; st.say("Rádios de ${p.name}")
            }
        } else { msg = "Procurando $q…"; Radio.buscarNome(q) { l, m -> achadas = l; msg = m } }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(FUNDO)) {
        val retrato = maxHeight > maxWidth
        val pequeno = minOf(maxWidth, maxHeight) < 480.dp
        val txt = if (pequeno) 13 else 15
        // fundo: grade técnica bem sutil
        Canvas(Modifier.fillMaxSize()) {
            val g = 48.dp.toPx(); var x = 0f; while (x < size.width) { drawLine(Color(0x0D6F8CFF), Offset(x, 0f), Offset(x, size.height)); x += g }
            var y = 0f; while (y < size.height) { drawLine(Color(0x0D6F8CFF), Offset(0f, y), Offset(size.width, y)); y += g }
            drawCircle(Brush.radialGradient(listOf(Color(0x226B3CFF), Color.Transparent), Offset(size.width, size.height), size.maxDimension * .5f), size.maxDimension * .5f, Offset(size.width, size.height))
        }
        val pad = if (pequeno) 10.dp else 28.dp
        Column(Modifier.fillMaxSize().padding(horizontal = pad, vertical = if (pequeno) 8.dp else 18.dp), verticalArrangement = Arrangement.spacedBy(if (pequeno) 8.dp else 14.dp)) {
            // ---- topo: abas + busca ----
            val abas: @Composable (Modifier) -> Unit = { m ->
                Column(m) {
                    Row(Modifier.horizontalScroll(rememberScrollState()).focusGroup(), verticalAlignment = Alignment.Bottom) {
                        Aba.values().forEach { a -> AbaTopo(a.titulo, aba == a, locked, txt + 1) { mudarAba(a) } }
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(Brush.horizontalGradient(listOf(Color(0x664FA3FF), Color(0x669B5CFF)))))
                }
            }
            val busca: @Composable (Modifier) -> Unit = { m ->
                var f by remember { mutableStateOf(false) }
                Row(m.height(if (pequeno) 40.dp else 46.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xCC0B1124))
                    .border(if (f) 2.dp else 1.dp, if (f) Brush.linearGradient(listOf(Color.White, Color.White)) else Brush.linearGradient(listOf(ROXO, AZUL)), RoundedCornerShape(6.dp))
                    .focusRequester(buscaReq).focusProperties { canFocus = !locked }
                    .onFocusChanged { val n = it.isFocused; if (n && !f) Sfx.tick(); f = n }
                    .clickable(remember { MutableInteractionSource() }, null) {
                        Sfx.ok(); st.kb = KbTarget("Pesquisar", "", hint = if (aba == Aba.NACIONAL) "Cidade ou estado (ou o nome de um país)" else "Nome da rádio ou de um país", search = true, ret = buscaReq) { buscar(it) }
                    }.padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon("search", LILAS, 18.dp)
                    T(if (achadas != null) "Resultado da busca · OK para buscar de novo" else "Pesquisar Cidade / Estado", txt - 1, Color(0xFFA9A0E8), modifier = Modifier.padding(start = 10.dp), maxLines = 1)
                }
            }
            if (retrato) { abas(Modifier.fillMaxWidth()); busca(Modifier.fillMaxWidth()) }
            else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(24.dp)) { abas(Modifier.weight(.7f)); busca(Modifier.weight(.3f)) }

            // ---- mapa + lista ----
            val mapa: @Composable (Modifier) -> Unit = { m ->
                Moldura(m) {
                    // céu estrelado discreto
                    val estrelas = remember { List(70) { Triple(Math.random().toFloat(), Math.random().toFloat(), (Math.random() * 1.6 + .4).toFloat()) } }
                    Canvas(Modifier.fillMaxSize()) { estrelas.forEach { (x, y, r) -> drawCircle(Color(0x88C9D4FF), r, Offset(x * size.width, y * size.height)) } }
                    val mp = if (ccMapa.isNotBlank() && Mapas.temMapa(ccMapa)) Mapas.pais(ctx, ccMapa) else null
                    when {
                        mp != null -> {
                            val pinLat: Double; val pinLon: Double; val acesa: Set<Regiao>
                            if (ref != null) {
                                val r = Mapas.regiao(mp, ref.lat, ref.lon, ref.estado)
                                acesa = (listOfNotNull(r) + (if (r == null) Mapas.grupo(mp, ref.estado) else emptyList())).toSet()
                                if (!ref.lat.isNaN() && !(ref.lat == 0.0 && ref.lon == 0.0)) { pinLat = ref.lat; pinLon = ref.lon }
                                else { val c = r ?: acesa.firstOrNull(); pinLat = c?.cy?.toDouble() ?: Double.NaN; pinLon = c?.cx?.toDouble() ?: Double.NaN }
                            } else if (aba == Aba.NACIONAL) {
                                acesa = setOfNotNull(Mapas.regiao(mp, pos.getOrNull(0) ?: Double.NaN, pos.getOrNull(1) ?: Double.NaN, PP.radioEstado))
                                pinLat = pos.getOrNull(0) ?: Double.NaN; pinLon = pos.getOrNull(1) ?: Double.NaN
                            } else { acesa = emptySet(); pinLat = Double.NaN; pinLon = Double.NaN }
                            MapaPais(mp, acesa, pinLat, pinLon, Modifier.fillMaxSize())
                        }
                        aba == Aba.MUNDO || ccMapa.isNotBlank() && !Mapas.temMapa(ccMapa) -> Globo(Mapas.mundo, (ref ?: Radio.tocando)?.pais ?: "", Modifier.fillMaxSize())
                        else -> T("Carregando o mapa…", txt, APAGADO, modifier = Modifier.align(Alignment.Center))
                    }
                    // países do Internacional (no canto do mapa)
                    if (aba == Aba.INTERNACIONAL && achadas == null) Row(Modifier.align(Alignment.TopStart).padding(10.dp).horizontalScroll(rememberScrollState()).focusGroup(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Radio.PAISES.filter { it.first.isNotEmpty() }.forEach { (cc, nome) -> Chip(nome, pais == cc, locked) { pais = cc; try { PP.sp.edit().putString("radioPais", cc).apply() } catch (e: Throwable) {} } }
                    }
                    // legenda do local
                    val local = when {
                        ref != null -> listOf(ref.cidade, ref.estado).filter { it.isNotBlank() }.distinct().joinToString(", ").ifBlank { ref.nome }
                        aba == Aba.NACIONAL -> PP.radioCidade.substringBefore(',') + " · " + PP.radioEstado
                        aba == Aba.INTERNACIONAL -> Radio.PAISES.firstOrNull { it.first == pais }?.second ?: ""
                        else -> ""
                    }
                    if (local.isNotBlank()) Row(Modifier.align(Alignment.BottomStart).padding(12.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xE6080C14)).padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon("pin", LILAS, 15.dp); T(local, txt - 2, TEXTO, modifier = Modifier.padding(start = 6.dp), maxLines = 1)
                    }
                }
            }
            val listaUi: @Composable (Modifier) -> Unit = { m ->
                Moldura(m) {
                    Column(Modifier.fillMaxSize().padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (achadas != null) Btn("✕ Limpar busca", locked = locked) { achadas = null; msg = "" }
                        val vazio = when {
                            lista == null -> "Buscando rádios no ar…"
                            lista.isEmpty() && aba == Aba.FAVORITOS && achadas == null -> "Nenhuma favorita ainda. Na lista, toque na estrela (aba Favoritos) ou use \"Favoritar\" na tela de reprodução."
                            lista.isEmpty() -> msg.ifBlank { "Nenhuma rádio no ar agora." }
                            else -> ""
                        }
                        if (vazio.isNotBlank()) T(vazio, txt - 1, APAGADO, lineHeight = txt + 6)
                        LazyColumn(Modifier.weight(1f).focusGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            val l = lista ?: emptyList()
                            items(l.size, key = { l[it].id }) { i ->
                                CartaoEstacao(ctx, i, l[i], ativo = Radio.tocando?.id == l[i].id || (Radio.tocando == null && i == 0), estrela = aba == Aba.FAVORITOS || achadas != null, txt = txt, locked = locked) { focada = it }
                            }
                        }
                    }
                }
            }
            if (retrato) {
                mapa(Modifier.fillMaxWidth().aspectRatio(1.5f))
                listaUi(Modifier.fillMaxWidth().weight(1f))
            } else Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(if (pequeno) 10.dp else 22.dp)) {
                mapa(Modifier.weight(.7f).fillMaxHeight()); listaUi(Modifier.weight(.3f).fillMaxHeight())
            }

            // ---- base: temática, reprodução, mini player ----
            val h = if (pequeno) 50.dp else 64.dp
            val temaBtn: @Composable (Modifier) -> Unit = { m ->
                BotaoHud(m.height(h), false, locked, onClick = {
                    tema = TEMAS[(TEMAS.indexOf(tema) + 1) % TEMAS.size]; try { PP.sp.edit().putString("radioTema", tema.first).apply() } catch (e: Throwable) {}
                    st.say("Temática: ${tema.second}")
                }) {
                    T("Temática: ${tema.second}", txt + 2, Color(0xFF7FC4FF), maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                    IconeTema(tema.first, Modifier.padding(start = 10.dp).size(if (pequeno) 26.dp else 34.dp))
                }
            }
            val abrir: @Composable (Modifier) -> Unit = { m ->
                BotaoHud(m.height(h), true, locked, onClick = { reproducao = true }) {
                    androidx.compose.foundation.text.BasicText("Abrir Tela de Reprodução", maxLines = 1,
                        style = androidx.compose.ui.text.TextStyle(brush = Brush.horizontalGradient(listOf(Color(0xFF2F6BFF), Color(0xFF8B4DFF), Color(0xFFB04DFF))), fontSize = androidx.compose.ui.unit.TextUnit((txt + 3).toFloat(), androidx.compose.ui.unit.TextUnitType.Sp), fontFamily = F.body, fontWeight = FontWeight.Medium))
                }
            }
            if (retrato) {
                MiniPlayer(Modifier.fillMaxWidth().height(h), txt)
                Row(Modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { temaBtn(Modifier.weight(1f)); abrir(Modifier.weight(1.3f)) }
            } else Row(Modifier.focusGroup(), horizontalArrangement = Arrangement.spacedBy(if (pequeno) 8.dp else 14.dp), verticalAlignment = Alignment.CenterVertically) {
                temaBtn(Modifier.weight(.22f)); abrir(Modifier.weight(.26f)); MiniPlayer(Modifier.weight(.52f).height(h), txt)
            }
        }
    }
}
