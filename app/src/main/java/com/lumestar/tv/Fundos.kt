package com.lumestar.tv

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.animation.core.VectorConverter
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Fundos do tema Cosmo (nativo). Tudo é gerado uma vez, em segundo plano, numa imagem pequena (ou desenhado
 * parado no Canvas): nada se mexe nem acompanha o cartão em foco, para não pesar na navegação.
 *  - todas as abas: estrelas distantes com a faixa da Via Láctea;
 *  - Filmes, Séries e Novelas: com filtro de streaming, um brilho na cor do streaming; sem filtro, as estrelas e,
 *    ao longe, o próprio cosmo (o buraco negro da abertura, bem fraco) assombrando o universo;
 *  - TV ao vivo: cena 2D leve, estilo anime, conforme a hora do dia e o tempo (céu, sol/lua, nuvens, chuva).
 */
object Fundos {
    @Volatile private var viaLactea: ImageBitmap? = null
    @Volatile private var cosmo: ImageBitmap? = null

    fun estrelas(): ImageBitmap {
        viaLactea?.let { return it }
        val b = gerarViaLactea(960, 540).asImageBitmap(); viaLactea = b; return b
    }

    fun cosmoDistante(): ImageBitmap {
        cosmo?.let { return it }
        Space.prepararDisco()
        val bm = Bitmap.createBitmap(360, 360, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bm)
        synchronized(Space) { Space.blackHole(c, 180f, 180f, 30f, 1.3f, 1f, .6f) }
        val b = bm.asImageBitmap(); cosmo = b; return b
    }

    /** Mancha de luz redonda (centro → meio → nada) numa imagem pequena, para esticar. */
    fun mancha(centro: Int, meio: Int): ImageBitmap {
        val n = 192; val bm = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888); val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.DITHER_FLAG)
        p.shader = RadialGradient(n / 2f, n / 2f, n / 2f, intArrayOf(centro, meio, 0), floatArrayOf(0f, .5f, 1f), Shader.TileMode.CLAMP)
        android.graphics.Canvas(bm).drawRect(0f, 0f, n.toFloat(), n.toFloat(), p)
        return bm.asImageBitmap()
    }

    /** Céu escuro com estrelas finas e a faixa leitosa da galáxia na diagonal (poeira clara e uma faixa escura no meio). */
    private fun gerarViaLactea(w: Int, h: Int): Bitmap {
        val bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = android.graphics.Canvas(bm)
        val r = java.util.Random(1994)
        // faixa: reta do canto de baixo à esquerda ao alto à direita
        val x0 = -.1f * w; val y0 = .95f * h; val x1 = 1.1f * w; val y1 = .05f * h
        val dx = x1 - x0; val dy = y1 - y0; val len = kotlin.math.hypot(dx, dy); val nx = -dy / len; val ny = dx / len
        fun dist(x: Float, y: Float) = (x - x0) * nx + (y - y0) * ny
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        // brilho difuso da galáxia: manchas grandes e fracas ao longo da faixa
        for (i in 0 until 90) {
            val u = r.nextFloat(); val off = (r.nextGaussian() * .06 * h).toFloat()
            val cx = x0 + dx * u + nx * off; val cy = y0 + dy * u + ny * off
            val rad = (.06f + r.nextFloat() * .12f) * h
            val quente = r.nextFloat() < .55f
            val cor = if (quente) android.graphics.Color.argb(16, 236, 222, 255) else android.graphics.Color.argb(14, 150, 170, 255)
            p.shader = RadialGradient(cx, cy, rad, cor, 0, Shader.TileMode.CLAMP)
            c.drawCircle(cx, cy, rad, p)
        }
        // faixa escura de poeira no meio
        p.shader = null
        for (i in 0 until 40) {
            val u = r.nextFloat(); val off = (r.nextGaussian() * .012 * h).toFloat()
            val cx = x0 + dx * u + nx * off; val cy = y0 + dy * u + ny * off
            val rad = (.02f + r.nextFloat() * .04f) * h
            p.shader = RadialGradient(cx, cy, rad, android.graphics.Color.argb(40, 0, 0, 0), 0, Shader.TileMode.CLAMP)
            c.drawCircle(cx, cy, rad, p)
        }
        p.shader = null
        // estrelas: muitas e fracas perto da faixa, poucas e espalhadas fora dela
        repeat(5200) {
            val x = r.nextFloat() * w; val y = r.nextFloat() * h
            val d = dist(x, y) / (.16f * h)
            val chance = .12f + .88f * exp(-(d * d).toDouble()).toFloat()
            if (r.nextFloat() > chance) return@repeat
            val br = r.nextFloat()
            val a = (40 + br * br * 200).toInt().coerceAtMost(235)
            val tom = r.nextInt(3)
            p.color = when (tom) { 0 -> android.graphics.Color.argb(a, 255, 255, 255); 1 -> android.graphics.Color.argb(a, 200, 215, 255); else -> android.graphics.Color.argb(a, 255, 236, 214) }
            c.drawCircle(x, y, if (br > .96f) 1.3f else .6f, p)
            if (br > .985f) { p.shader = RadialGradient(x, y, 5f, android.graphics.Color.argb(70, 220, 225, 255), 0, Shader.TileMode.CLAMP); c.drawCircle(x, y, 5f, p); p.shader = null }
        }
        return bm
    }
}

/** Fundo do tema Cosmo, atrás de tudo (0.16.5: malha de cores aprovada no Studio). Os outros temas usam a imagem de cenário deles. */
@Composable
fun FundoCosmo(st: AppState) {
    if (C.pal.img != 0 || C.pal.custom) return
    if (C.cristal) { FundoCristal(); return }
    var estrelas by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(Unit) { estrelas = withContext(Dispatchers.Default) { try { Fundos.estrelas() } catch (e: Throwable) { null } } }
    val pagina = st.page
    Box(Modifier.fillMaxSize()) {
        if (pagina == "aovivo") { CenaAoVivo(estrelas); return@Box }
        // 0.16.5 (aprovado no Studio): o fundo das abas do Cosmo virou a malha de cores do Studio, sem as estrelas
        FundoMalha(FundoStudio.COSMICO_ABAS)
        if (pagina in setOf("filmes", "series", "novelas")) {
            val cor = corDoServico(st.fundoServico)
            if (st.fundoServico.isNotEmpty() && cor != null) {
                // filtro de streaming: o universo ganha a cor do serviço escolhido
                Box(Modifier.fillMaxSize().background(Brush.radialGradient(listOf(cor.copy(alpha = .30f), cor.copy(alpha = .10f), Color.Transparent), center = Offset(1500f, 120f), radius = 1300f)))
                Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, cor.copy(alpha = .08f)))))
            } else {
                var cosmo by remember { mutableStateOf<ImageBitmap?>(null) }
                LaunchedEffect(Unit) { cosmo = withContext(Dispatchers.Default) { try { Fundos.cosmoDistante() } catch (e: Throwable) { null } } }
                cosmo?.let { b ->
                    Canvas(Modifier.fillMaxSize()) {
                        val lado = size.minDimension * .55f
                        drawImage(b, dstOffset = androidx.compose.ui.unit.IntOffset((size.width * .70f).toInt(), (size.height * .02f).toInt()),
                            dstSize = androidx.compose.ui.unit.IntSize(lado.toInt(), lado.toInt()), alpha = .38f)
                    }
                }
            }
        }
        // véu para a leitura dos textos
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to C.bg.copy(alpha = .55f), .6f to C.bg.copy(alpha = .15f), 1f to Color.Transparent)))
    }
}

/** Período do dia pela hora local. */
private fun periodo(h: Int) = when (h) { in 5..6 -> 0; in 7..16 -> 1; in 17..18 -> 2; else -> 3 }   // 0 amanhecer · 1 dia · 2 entardecer · 3 noite

/** TV ao vivo: paisagem 2D estilo anime, parada, conforme a hora e o tempo. Redesenha só quando muda a hora ou o tempo. */
@Composable
private fun CenaAoVivo(estrelas: ImageBitmap?) {
    var hora by remember { mutableIntStateOf(java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)) }
    LaunchedEffect(Unit) { while (true) { delay(5 * 60_000L); hora = java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY) } }
    val tempo = Weather.now?.desc ?: ""
    val per = periodo(hora)
    val chuva = tempo == "Chuva" || tempo == "Garoa" || tempo == "Tempestade"
    val nublado = chuva || tempo == "Nublado" || tempo == "Neblina"
    val ceu = when (per) {
        0 -> listOf(Color(0xFF2B3A78), Color(0xFFB57BA6), Color(0xFFFFC89A))
        1 -> listOf(Color(0xFF3F8EE8), Color(0xFF8CC8FF), Color(0xFFD9F0FF))
        2 -> listOf(Color(0xFF3A2E7A), Color(0xFFE0708A), Color(0xFFFFB46B))
        else -> listOf(Color(0xFF050A24), Color(0xFF101C4A), Color(0xFF243266))
    }.let { l -> if (nublado) l.map { lerpCor(it, Color(0xFF6B7488), if (per == 3) .25f else .45f) } else l }
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(ceu)))
        if (per == 3 && !nublado) estrelas?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, alpha = .85f) }
        Canvas(Modifier.fillMaxSize()) {
            val w = size.width; val h = size.height
            // sol ou lua com brilho
            if (!chuva) {
                val astro = when (per) { 0 -> Offset(w * .78f, h * .52f); 1 -> Offset(w * .80f, h * .18f); 2 -> Offset(w * .22f, h * .50f); else -> Offset(w * .82f, h * .16f) }
                val corAstro = when (per) { 3 -> Color(0xFFF4F1E0); 1 -> Color(0xFFFFF6D8); else -> Color(0xFFFFD39A) }
                drawCircle(Brush.radialGradient(listOf(corAstro.copy(alpha = .45f), Color.Transparent), astro, h * .28f), h * .28f, astro)
                drawCircle(corAstro.copy(alpha = if (nublado) .55f else 1f), h * (if (per == 3) .055f else .07f), astro)
                if (per == 3) drawCircle(ceu[0], h * .05f, astro + Offset(h * .022f, -h * .012f))   // lua crescente
            }
            // nuvens fofas (estilo anime): grupos de círculos com base reta
            val nNuvens = if (nublado) 7 else 4
            val corNuvem = when (per) { 1 -> Color.White; 3 -> Color(0xFF3A4670); 0 -> Color(0xFFF6D2DC); else -> Color(0xFFFFC2B0) }
                .let { if (chuva) lerpCor(it, Color(0xFF5A6070), .5f) else it }
            for (i in 0 until nNuvens) {
                val cx = w * ((i * .23f + .07f) % 1.05f); val cy = h * (.14f + (i % 3) * .09f); val k = h * (.05f + (i % 2) * .02f)
                nuvem(this, cx, cy, k, corNuvem.copy(alpha = if (nublado) .85f else .75f))
            }
            // morros ao longe e mais perto (silhuetas suaves)
            val morro1 = when (per) { 1 -> Color(0xFF6FA3C8); 3 -> Color(0xFF141D44); else -> Color(0xFF5B4C86) }
            val morro2 = when (per) { 1 -> Color(0xFF3F7A5E); 3 -> Color(0xFF0B112C); else -> Color(0xFF3A2D5E) }
            silhueta(this, h * .70f, h * .06f, 2.2f, 0f, morro1.copy(alpha = .9f))
            silhueta(this, h * .80f, h * .05f, 3.4f, 1.7f, morro2)
            // chuva: riscos finos inclinados, parados
            if (chuva) {
                val r = java.util.Random(11)
                repeat(if (tempo == "Garoa") 90 else 200) {
                    val x = r.nextFloat() * w; val y = r.nextFloat() * h; val l = h * (.025f + r.nextFloat() * .03f)
                    drawLine(Color(0x88D8E4FF), Offset(x, y), Offset(x - l * .3f, y + l), strokeWidth = 1.4f)
                }
            }
            if (tempo == "Neblina") drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color(0x99C8CED8)), startY = h * .4f, endY = h))
        }
        // véu escuro para o texto e os cartões ficarem legíveis
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(C.bg.copy(alpha = .35f), C.bg.copy(alpha = .62f), C.bg.copy(alpha = .86f)))))
    }
}

private fun lerpCor(a: Color, b: Color, t: Float) = Color(a.red + (b.red - a.red) * t, a.green + (b.green - a.green) * t, a.blue + (b.blue - a.blue) * t, a.alpha)

private fun nuvem(d: DrawScope, cx: Float, cy: Float, k: Float, cor: Color) {
    d.drawCircle(cor, k, Offset(cx, cy))
    d.drawCircle(cor, k * .8f, Offset(cx - k * 1.1f, cy + k * .25f))
    d.drawCircle(cor, k * .85f, Offset(cx + k * 1.15f, cy + k * .2f))
    d.drawCircle(cor, k * .6f, Offset(cx + k * 2f, cy + k * .45f))
    d.drawRect(cor, Offset(cx - k * 1.7f, cy + k * .3f), Size(k * 4.2f, k * .75f))
}

private fun silhueta(d: DrawScope, base: Float, amp: Float, freq: Float, fase: Float, cor: Color) {
    val w = d.size.width; val h = d.size.height
    val p = Path().apply {
        moveTo(0f, h)
        var x = 0f
        while (x <= w) { val u = x / w; lineTo(x, base - amp * (sin(u * PI.toFloat() * freq + fase) * .6f + sin(u * PI.toFloat() * freq * 2.3f + fase * 2) * .4f)); x += w / 60f }
        lineTo(w, h); close()
    }
    d.drawPath(p, cor)
}


/**
 * Fundo vivo do tema Cristal: duas auroras (roxa e ciano) à deriva e uma luz suave que segue o cartão em foco. Parado no modo leve.
 * As manchas são imagens pequenas prontas (antes eram degradês recalculados na tela inteira 60 vezes por segundo, em todas
 * as abas): o movimento só muda a posição de cada camada na placa de vídeo, sem refazer nem redesenhar nada.
 */
@Composable
fun FundoCristal() {
    val t = Ritmo.usar()
    val roxa = remember { Fundos.mancha(0x2E8A2BE2, 0x148A2BE2) }
    val ciano = remember { Fundos.mancha(0x2600F0FF, 0x121E3A8A) }
    val luz = remember { Fundos.mancha(0x2400F0FF, 0x0F8A2BE2) }
    val lugar = remember { androidx.compose.animation.core.Animatable(Offset(-9999f, -9999f), Offset.VectorConverter) }
    LaunchedEffect(Unit) {
        androidx.compose.runtime.snapshotFlow { Fluidez.foco }.collectLatest { f ->
            if (f == null) return@collectLatest
            if (Perf.lite || lugar.value.x < -9000f) lugar.snapTo(f) else lugar.animateTo(f, androidx.compose.animation.core.tween(450))
        }
    }
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize().drawWithCache {
        val b = Brush.radialGradient(listOf(Color(0xFF161E42), C.bg), center = Offset(size.width * .83f, size.height * .14f), radius = size.width * 1.15f)
        onDrawBehind { drawRect(b) }
    }) {
        val w = constraints.maxWidth.toFloat(); val h = constraints.maxHeight.toFloat()
        val d = androidx.compose.ui.platform.LocalDensity.current
        /** Mancha redonda de raio [r] (px) com o centro em [em]; a posição é lida só na hora de compor a camada. */
        @Composable fun camada(img: ImageBitmap, r: Float, em: () -> Offset) {
            Image(img, null, Modifier.requiredSize(with(d) { (r * 2).toDp() }).graphicsLayer {
                val p = em(); translationX = p.x - w / 2; translationY = p.y - h / 2
            }, contentScale = ContentScale.FillBounds)
        }
        Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.Center) {
            camada(roxa, w * .6f) { val v = Ritmo.vaiEVem(t.value, 36f); Offset(w * (.25f + .2f * v), h * (.3f + .15f * v)) }
            camada(ciano, w * .55f) { val v = Ritmo.vaiEVem(t.value, 36f); Offset(w * (.8f - .2f * v), h * (.7f - .2f * v)) }
            camada(luz, w * .32f) { lugar.value }
        }
    }
}
