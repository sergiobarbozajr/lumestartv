package com.lumestar.tv

import android.content.Context
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.animation.core.animateFloat
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density

class Pal(val name: String, val bg: Color, val panel: Color, val panel2: Color, val line: Color, val muted: Color, val dim: Color, val a1: Color, val a2: Color, val glow: Color, val img: Int = 0, val custom: Boolean = false,
          /** personagem recortado em camada própria (fica à direita, com profundidade) */ val figura: Int = 0,
          /** cena pronta (personagem já no cenário, à direita): ANIM_DERIVA = cenário se move; ANIM_PARADO = tudo parado;
           *  ANIM_FUMACA = tudo parado, só a fumaça sobe do ponto [fumaca] (x, y de 0 a 1 na imagem) */
          val anim: Int = ANIM_DERIVA, val fumaca: Pair<Float, Float>? = null)

const val ANIM_DERIVA = 0
const val ANIM_PARADO = 1
const val ANIM_FUMACA = 2

val THEMES = linkedMapOf(
    "cosmos" to Pal("Cosmos", Color(0xFF050816), Color(0xFF0E1538), Color(0xFF151E4E), Color(0xFF243069), Color(0xFF9AA6D6), Color(0xFF5F6AA0), Color(0xFF5AA8FF), Color(0xFFB48CFF), Color(0x8C6E96FF)),
    // temas de personagem: cenário + personagem (recortado quando o desenho veio com fundo liso)
    // cenas prontas (personagem no cenário, à direita; a esquerda fica escura atrás do menu)
    "samurai" to space("Samurai na Casa de Chá", R.drawable.tema_samurai, 0xFFFFB067, 0xFF2A1E16, 0xFF38281D, 0xFF231912, 0xFFFBEBDD, 0xFFE4CDB5,
        anim = ANIM_FUMACA, fumaca = .747f to .318f),
    "doutor" to space("Doutor da Peste no Laboratório", R.drawable.tema_doutor, 0xFF4FC3F7, 0xFF141B24, 0xFF1C2633, 0xFF0F141B, 0xFFDDEBF5, 0xFFB5C8D8,
        anim = ANIM_PARADO),
    "cacador" to space("Caçador na Cabana", R.drawable.tema_cacador, 0xFFFFA94D, 0xFF241811, 0xFF322218, 0xFF1C130D, 0xFFFBE9D8, 0xFFE2C8AE,
        anim = ANIM_PARADO),
    "elfa" to space("Elfa da Biblioteca", R.drawable.tema_elfa, 0xFFE0B36A, 0xFF231A12, 0xFF30241A, 0xFF1A130D, 0xFFF6EBDD, 0xFFDCC9B2),
    "goblin" to space("Goblin da Floresta", R.drawable.tema_goblin, 0xFF9CCB6A, 0xFF18201A, 0xFF222D24, 0xFF121813, 0xFFE4EEDF, 0xFFC2D0BC),
    "cogumelo" to space("Cogumelo Encantado", R.drawable.tema_cogumelo, 0xFFFF7B5A, 0xFF1A2216, 0xFF25301F, 0xFF131A10, 0xFFF1EDDF, 0xFFCFD4BE),
    // temas com imagem de fundo, os mesmos do AstroLume TV (paleta tirada de cada imagem)
    "galaxia" to space("Galáxia", R.drawable.bg_nebula, 0xFF6CC6FF, 0xFF1A1F2C, 0xFF232A3B, 0xFF161A24, 0xFFDCE6F5, 0xFFB9C6DA),
    "planetas" to space("Planetas", R.drawable.bg_planets, 0xFF9DB8FF, 0xFF1B1E2E, 0xFF262A3E, 0xFF171A27, 0xFFDCE6F5, 0xFFB9C6DA),
    "orbitas" to space("Órbitas", R.drawable.bg_orbits, 0xFFFFC86E, 0xFF1E1C24, 0xFF2A2732, 0xFF19171E, 0xFFF3EADB, 0xFFD6C8B3),
    "mar" to space("Mar alienígena", R.drawable.bg_ocean, 0xFF7FE3E0, 0xFF14242A, 0xFF1C3138, 0xFF111E23, 0xFFDCE6F5, 0xFFB9C6DA),
    "deserto" to space("Deserto", R.drawable.bg_desert, 0xFFFFB067, 0xFF2A1E16, 0xFF38281D, 0xFF231912, 0xFFFBEBDD, 0xFFE4CDB5),
    "plutao" to space("Plutão gelado", R.drawable.bg_pluto, 0xFFA9D4FF, 0xFF1B222C, 0xFF26303D, 0xFF161C24, 0xFFDCE6F5, 0xFFB9C6DA),
    "cratera" to space("Cratera ao sol", R.drawable.bg_crater, 0xFFFFE3A8, 0xFF222121, 0xFF2E2D2C, 0xFF1C1B1B, 0xFFF2EDE6, 0xFFD2CBC2),
    "marte" to space("Marte", R.drawable.bg_mars, 0xFFFF9E7A, 0xFF2E1D16, 0xFF3B2820, 0xFF261811, 0xFFFBE8E0, 0xFFE6C9BC),
    "jupiter" to space("Tempestade em Júpiter", R.drawable.bg_jupiter, 0xFFFFB357, 0xFF25160B, 0xFF33200F, 0xFF1F1209, 0xFFFBEBD6, 0xFFE5CBA6),
    "venus" to space("Vênus vulcânico", R.drawable.bg_lava, 0xFFFF7A2E, 0xFF26170C, 0xFF34200F, 0xFF1F1309, 0xFFFBE7D3, 0xFFE6C6A3),
    "terra" to space("Terra vista da Lua", R.drawable.bg_earthrise, 0xFF6FB6FF, 0xFF1C1E22, 0xFF282B30, 0xFF17191C, 0xFFDCE6F5, 0xFFB9C6DA),
)

/** Tema com foto de fundo: cartões e painéis em vidro escuro tingido pela foto. */
private fun space(name: String, img: Int, accent: Long, card: Long, cardHi: Long, panel: Long, light: Long, dim: Long, figura: Int = 0,
                  anim: Int = ANIM_DERIVA, fumaca: Pair<Float, Float>? = null): Pal {
    val a = Color(accent)
    return Pal(name, Color(panel), Color(card).copy(alpha = .88f), Color(cardHi).copy(alpha = .92f), Color(cardHi).copy(alpha = 1f).let { Color((it.red + .08f).coerceAtMost(1f), (it.green + .08f).coerceAtMost(1f), (it.blue + .08f).coerceAtMost(1f)) },
        Color(light), Color(dim).copy(alpha = .75f), a, Color(light), a.copy(alpha = .55f), img, figura = figura, anim = anim, fumaca = fumaca)
}

/** Cores do LumeStarTV. Mudam na hora quando o tema é trocado em Configurações › Tema do app. */
object C {
    var pal by mutableStateOf(THEMES.getValue("cosmos"))
    val bg get() = pal.bg
    val panel get() = pal.panel
    val panel2 get() = pal.panel2
    val line get() = pal.line
    val fg = Color(0xFFEEF2FF)
    val muted get() = pal.muted
    val dim get() = pal.dim
    val a1 get() = pal.a1
    val a2 get() = pal.a2
    val glow get() = pal.glow
    val ok = Color(0xFF52D6A8)
    val warn = Color(0xFFFFCF6E)
    val bad = Color(0xFFFF6F8E)
}

object F {
    val body = FontFamily(
        Font(R.font.inter_medium, FontWeight.Medium),
        Font(R.font.inter_semibold, FontWeight.SemiBold),
        Font(R.font.inter_bold, FontWeight.Bold),
        Font(R.font.inter_extrabold, FontWeight.ExtraBold),
    )
    val logo = FontFamily(Font(R.font.nanum_brush, FontWeight.Normal))
}

/**
 * Tela de projeto fixa de 960 x 540 "dp", como o simulador (1280 x 720 em 75%).
 * Qualquer TV (HD, Full HD ou 4K) mostra exatamente o mesmo desenho, só que em escala.
 */
@Composable
fun DesignScale(content: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val d = LocalDensity.current
        val wPx = with(d) { maxWidth.toPx() }
        val hPx = with(d) { maxHeight.toPx() }
        val k = minOf(wPx / 960f, hPx / 540f)
        CompositionLocalProvider(LocalDensity provides Density(k, 1f)) { content() }
    }
}

/** Preferências guardadas no aparelho. */
class Prefs(c: Context) {
    private val sp = c.getSharedPreferences("lumestar", Context.MODE_PRIVATE)
    var sounds: Boolean
        get() = sp.getBoolean("sounds", true)
        set(v) = sp.edit().putBoolean("sounds", v).apply()
    var intro: Boolean
        get() = sp.getBoolean("intro", true)
        set(v) = sp.edit().putBoolean("intro", v).apply()
    /** 0 automático · 1 sempre completo · 2 sempre leve (ver Perf) */
    var perf: Int
        get() = sp.getInt("desempenho", 0)
        set(v) = sp.edit().putInt("desempenho", v).apply()
    var volume: Int
        get() = sp.getInt("volume", 2)
        set(v) = sp.edit().putInt("volume", v).apply()
    var theme: String
        get() = sp.getString("tema", "cosmos") ?: "cosmos"
        set(v) = sp.edit().putString("tema", v).apply()
    var city: String
        get() = sp.getString("cidade", "") ?: ""
        set(v) = sp.edit().putString("cidade", v).apply()
    /** posição da cidade escolhida na lista de resultados ("lat,lon"); vazio = procurar pelo nome */
    var cityPos: String
        get() = sp.getString("cidadePos", "") ?: ""
        set(v) = sp.edit().putString("cidadePos", v).apply()
    var weather: Boolean
        get() = sp.getBoolean("clima", true)
        set(v) = sp.edit().putBoolean("clima", v).apply()
    /** teclas do controle trocadas: "codigoApertado=codigoQueVale,..." */
    var keymap: String
        get() = sp.getString("teclas", "") ?: ""
        set(v) = sp.edit().putString("teclas", v).apply()
}


/**
 * Fundo do tema por trás de tudo, com profundidade (efeito 3D): o cenário deriva devagar num sentido e o
 * personagem (camada própria, à direita) no outro, com uma leve respiração; partículas de luz numa terceira camada.
 * Véu mais forte à esquerda (onde ficam menu e textos) e mais leve à direita (onde fica o personagem).
 * No modo leve fica tudo parado.
 */
@androidx.compose.runtime.Composable
fun ThemeBackdrop() {
    val img = C.pal.img
    CustomTheme.rev.let { }
    val cb = if (C.pal.custom) CustomTheme.bmp else null
    if (img == 0 && cb == null) return
    val cenaPronta = C.pal.anim != ANIM_DERIVA
    val mexe = !Perf.lite && !cenaPronta
    // o valor só é lido dentro do desenho (graphicsLayer/Canvas): a animação não recompõe a tela
    val tS: androidx.compose.runtime.State<Float> = if (mexe) {
        val inf = androidx.compose.animation.core.rememberInfiniteTransition(label = "tema")
        inf.animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(androidx.compose.animation.core.tween(24000, easing = androidx.compose.animation.core.LinearEasing), androidx.compose.animation.core.RepeatMode.Reverse), label = "deriva")
    } else androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(.5f) }
    val crop = androidx.compose.ui.layout.ContentScale.Crop
    val cena = Modifier.fillMaxSize().graphicsLayer { val t = tS.value; val k = 1.08f; scaleX = k; scaleY = k; translationX = (t - .5f) * -26f * density; translationY = (t - .5f) * -6f * density }
    if (cenaPronta) {
        // cena pronta: parada, encostada à direita (onde está o personagem), mais visível que os fundos de paisagem
        androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(img), null, Modifier.fillMaxSize(), contentScale = crop,
            alignment = androidx.compose.ui.Alignment.CenterEnd, alpha = .9f)
        if (C.pal.anim == ANIM_FUMACA && !Perf.lite) C.pal.fumaca?.let { FumacaCha(it) }
    }
    else if (cb != null) androidx.compose.foundation.Image(cb, null, cena, contentScale = crop, alpha = .6f)
    else androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(img), null, cena, contentScale = crop, alpha = if (C.pal.figura != 0) .62f else .58f)
    if (C.pal.figura != 0) androidx.compose.foundation.layout.Box(Modifier.fillMaxSize(), contentAlignment = androidx.compose.ui.Alignment.BottomEnd) {
        // sombra no chão e o personagem, que se move mais que o cenário (está mais perto)
        androidx.compose.foundation.layout.Box(Modifier.padding(end = 70.dp, bottom = 6.dp).width(240.dp).height(28.dp)
            .background(androidx.compose.ui.graphics.Brush.radialGradient(listOf(Color(0x99000000), Color.Transparent))))
        androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(C.pal.figura), null,
            Modifier.fillMaxHeight(.82f).padding(end = 40.dp, bottom = 14.dp).graphicsLayer {
                val t = tS.value; translationX = (t - .5f) * 30f * density; val r = 1f + .01f * kotlin.math.sin(t * 6.283f * 6); scaleX = r; scaleY = r
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(.5f, 1f)
            }, contentScale = androidx.compose.ui.layout.ContentScale.Fit, alpha = .92f)
    }
    if (mexe) ParticulasTema(tS)
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.horizontalGradient(
        0f to C.bg.copy(alpha = .82f), (if (cenaPronta) .4f else .45f) to C.bg.copy(alpha = if (cenaPronta) .35f else .5f), 1f to C.bg.copy(alpha = if (cenaPronta) 0f else .12f))))
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(C.bg.copy(alpha = .1f), C.bg.copy(alpha = .55f)))))
}

/**
 * Fumaça do chá (tema Samurai): três fios que sobem da xícara, balançam e somem. É a única coisa que se mexe no tema.
 * O ponto vem em fração da imagem (1920×1080) e é convertido pelo mesmo corte da imagem (preenche a tela, encostada à direita).
 */
@androidx.compose.runtime.Composable
private fun FumacaCha(ponto: Pair<Float, Float>) {
    val inf = androidx.compose.animation.core.rememberInfiniteTransition(label = "fumaca")
    val t by inf.animateFloat(0f, 1f, androidx.compose.animation.core.infiniteRepeatable(
        androidx.compose.animation.core.tween(5200, easing = androidx.compose.animation.core.LinearEasing)), label = "sobe")
    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
        val esc = maxOf(size.width / 1920f, size.height / 1080f)
        val larg = 1920f * esc; val alt = 1080f * esc
        val x0 = (size.width - larg) + ponto.first * larg; val y0 = (size.height - alt) / 2f + ponto.second * alt
        val subida = 150f * esc
        for (fio in 0 until 3) {
            val fase = (t + fio / 3f) % 1f
            for (k in 0 until 14) {
                val p = (fase + k / 14f * .35f) % 1f                  // 0 = saindo da xícara, 1 = sumiu
                val y = y0 - p * subida
                val x = x0 + (fio - 1) * 6f * esc + kotlin.math.sin((p * 2.6f + fio) * 3.1416f) * 14f * esc * p
                val raio = (5f + p * 16f) * esc
                val a = (1f - p) * (if (p < .12f) p / .12f else 1f) * .10f
                drawCircle(androidx.compose.ui.graphics.Brush.radialGradient(listOf(Color.White.copy(alpha = a), Color.Transparent),
                    center = androidx.compose.ui.geometry.Offset(x, y), radius = raio), raio, androidx.compose.ui.geometry.Offset(x, y))
            }
        }
    }
}

/** Pontos de luz flutuando na frente do cenário (a terceira camada da profundidade). */
@androidx.compose.runtime.Composable
private fun ParticulasTema(tS: androidx.compose.runtime.State<Float>) {
    val pts = androidx.compose.runtime.remember { val r = java.util.Random(7); List(26) { floatArrayOf(r.nextFloat(), r.nextFloat(), .6f + r.nextFloat() * 1.8f, r.nextFloat()) } }
    val cor = C.a1
    androidx.compose.foundation.Canvas(Modifier.fillMaxSize()) {
        val t = tS.value
        pts.forEach { p ->
            val y = ((p[1] - t * .35f * p[2]) % 1f + 1f) % 1f
            val x = p[0] + kotlin.math.sin((t * 6.283f * 2) + p[3] * 6f) * .01f
            drawCircle(cor.copy(alpha = .18f + .25f * p[3]), radius = p[2] * density, center = androidx.compose.ui.geometry.Offset(x * size.width, y * size.height))
        }
    }
}
