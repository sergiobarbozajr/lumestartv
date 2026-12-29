package com.lumestar.tv

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.ui.input.key.onPreviewKeyEvent
import kotlinx.coroutines.launch
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.BasicText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ---------------- menu ----------------
class Nav(val id: String, val label: String, val icon: String, val desc: String, val soon: String)

private val IC = mapOf(
    "home" to "M3 11l9-7 9 7v9a1 1 0 0 1-1 1h-5v-6H9v6H4a1 1 0 0 1-1-1z",
    "entrar" to "M10 17l5-5-5-5M15 12H3M14 4h4a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2h-4",
    // streaming: tela com sinal de play · lançamentos: estrela
    "telaplay" to "M3 5h18v12H3zM8 20h8M12 17v3M10.5 9.2v3.6l3.2-1.8z",
    "estrela" to "M12 3.2l2.5 5.4 5.9.7-4.4 4 1.2 5.8L12 16.2 6.8 19.1 8 13.3 3.6 9.3l5.9-.7z",
    "novo" to "M15 19c0-3-2.5-5-6-5s-6 2-6 5M9 11a3.5 3.5 0 1 0 0-7a3.5 3.5 0 1 0 0 7zM19 8v6M16 11h6",
    "convidado" to "M12 12a4 4 0 1 0 0-8a4 4 0 1 0 0 8zM4 21c0-4 3.6-6.5 8-6.5s8 2.5 8 6.5",
    "search" to "M11 4a7 7 0 1 0 0 14a7 7 0 1 0 0-14zM20 20l-4-4",
    "live" to "M3 7h18v12H3zM8 3l4 4 4-4",
    "heart" to "M12 20s-7-4.5-7-10a4 4 0 0 1 7-2.6A4 4 0 0 1 19 10c0 5.5-7 10-7 10z",
    "grid" to "M4 4h7v7H4zM13 4h7v7h-7zM4 13h7v7H4zM13 13h7v7h-7z",
    "spark" to "M12 3l2.4 5.6L20 11l-5.6 2.4L12 19l-2.4-5.6L4 11l5.6-2.4z",
    "film" to "M4 5h16v14H4zM4 9h16M4 15h16M8 5v4M16 5v4M8 15v4M16 15v4",
    "series" to "M5 8h14v11H5zM8 5h8M10 11l4 2.5-4 2.5z",
    "novela" to "M4 5h16v11H9l-5 4z",
    "kid" to "M12 3a5 5 0 0 1 5 5c0 4-5 7-5 7s-5-3-5-7a5 5 0 0 1 5-5zM12 15l-1 2h2l-1 2v2",
    "globe" to "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18zM3 12h18M12 3c3 3.5 3 14.5 0 18M12 3c-3 3.5-3 14.5 0 18",
    "ball" to "M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18zM12 3v18M3 12h18M5.6 5.6c2.7 2.5 2.7 10.3 0 12.8M18.4 5.6c-2.7 2.5-2.7 10.3 0 12.8",
    "radio" to "M4 9h16v11H4zM7 9l10-5M6 14.5a2 2 0 1 0 4 0a2 2 0 1 0-4 0zM13 13h4M13 16h4",
    "news" to "M4 5h13v14H6a2 2 0 0 1-2-2zM17 9h3v8a2 2 0 0 1-2 2M7 9h7M7 13h7",
    "music" to "M9 18V5l11-2v13M9 18a3 3 0 1 1-6 0a3 3 0 1 1 6 0zM20 16a3 3 0 1 1-6 0a3 3 0 1 1 6 0z",
    "bot" to "M12 3v3M7 7h10a3 3 0 0 1 3 3v6a3 3 0 0 1-3 3H7a3 3 0 0 1-3-3v-6a3 3 0 0 1 3-3zM9 12h.01M15 12h.01M9.5 15.5h5",
    "gear" to "M12 9a3 3 0 1 0 0 6a3 3 0 1 0 0-6zM12 2v3M12 19v3M2 12h3M19 12h3M4.9 4.9l2.1 2.1M17 17l2.1 2.1M4.9 19.1L7 17M17 7l2.1-2.1",
    "power" to "M12 3v8M6.3 6.3a8 8 0 1 0 11.4 0",
    // rádio: controles da barra (anterior, tocar, pausar, próxima, filtro, sino, volume, local)
    "prev" to "M6 5v14M19 5L9 12l10 7z",
    "next" to "M18 5v14M5 5l10 7-10 7z",
    "play" to "M7 4.5v15l12-7.5z",
    "pause" to "M8 5v14M16 5v14",
    "stop" to "M6 6h12v12H6z",
    "filtro" to "M4 6h16M7 12h10M10 18h4",
    "voltar" to "M15 5l-7 7 7 7",
    "olho_off" to "M3 3l18 18M10.6 6.2A9.8 9.8 0 0 1 12 6c5 0 9 6 9 6a15 15 0 0 1-3.2 3.7M6.6 6.6C4.3 8.1 3 12 3 12s4 6 9 6c1.6 0 3-.4 4.3-1.1M9.9 9.9a3 3 0 0 0 4.2 4.2",
    "lista" to "M4 6h16M4 12h16M4 18h16",
    // painel do vídeo: imagem, tela, legendas, faixa de áudio e sincronia
    "sol" to "M12 8a4 4 0 1 0 0 8a4 4 0 1 0 0-8zM12 2.5v2.5M12 19v2.5M2.5 12H5M19 12h2.5M5.3 5.3l1.8 1.8M16.9 16.9l1.8 1.8M5.3 18.7l1.8-1.8M16.9 7.1l1.8-1.8",
    "expandir" to "M4 9V5h5M15 5h5v4M20 15v4h-5M9 19H4v-4",
    "cc" to "M3 6h18v12H3zM7 11h4M7 14.5h7M14 11h3",
    "microfone" to "M12 3a3 3 0 0 1 3 3v5a3 3 0 0 1-6 0V6a3 3 0 0 1 3-3zM6 11a6 6 0 0 0 12 0M12 17v4M9 21h6",
    "relogio" to "M12 4a8 8 0 1 0 0 16a8 8 0 1 0 0-16zM12 8v4.5l3 2",
    "vidro" to "M5 4h14v16H5zM8 8l3-3M8 13l7-7M11 17l7-7",
    "bell" to "M6 16V11a6 6 0 0 1 12 0v5l1.5 2h-15zM10 20a2 2 0 0 0 4 0",
    "volume" to "M4 9.5h3.5L12 6v12l-4.5-3.5H4zM15.5 9a4 4 0 0 1 0 6M18 6.5a7.5 7.5 0 0 1 0 11",
    "vol_mais" to "M3 9.5h3.5L11 6v12l-4.5-3.5H3zM15 12h6M18 9v6",
    "vol_menos" to "M3 9.5h3.5L11 6v12l-4.5-3.5H3zM15 12h6",
    "pin" to "M12 21s-6-5.6-6-11a6 6 0 0 1 12 0c0 5.4-6 11-6 11zM12 7.5a2.5 2.5 0 1 0 0 5a2.5 2.5 0 1 0 0-5z",
)

val MENU = listOf(
    Nav("inicio", "Início", "home", "Destaques, notícias resumidas, Visto e Continuar assistindo.", "Os destaques que mudam a cada 10 segundos e as fileiras chegam na entrega 2, junto com a sua lista IPTV."),
    Nav("pesquisa", "Pesquisa", "search", "Teclado virtual flutuante com sugestões e busca por voz.", "Chega na entrega 2, já buscando dentro da sua lista."),
    Nav("aovivo", "TV ao vivo", "live", "Canais de TV aberta separados por categoria.", "Chega na entrega 2, lendo os canais da sua lista IPTV."),
    Nav("lista", "Minha lista", "heart", "Tudo o que você favoritar apertando OK duas vezes.", "Chega na entrega 2."),
    Nav("streaming", "Streaming", "telaplay", "Netflix, Prime Video, Disney+, HBO Max, Apple TV, Globoplay, YouTube, Pluto TV, Mercado Play e Plex.", "Chega na entrega 4, abrindo os apps oficiais instalados na TV."),
    Nav("lancamentos", "Lançamentos", "estrela", "Tudo da sua lista com data de lançamento no ano atual.", "Chega na entrega 2."),
    Nav("filmes", "Filmes", "film", "Destaque com sinopse e fileiras por categoria, em ordem alfabética.", "Chega na entrega 2."),
    Nav("series", "Séries", "series", "Destaque com sinopse e fileiras por categoria, em ordem alfabética.", "Chega na entrega 2."),
    Nav("novelas", "Novelas", "novela", "Fileiras por categoria, em ordem alfabética.", "Chega na entrega 2."),
    Nav("infantil", "Infantil", "kid", "Fileiras por categoria, em ordem alfabética.", "Chega na entrega 2."),
    Nav("documentarios", "Documentários", "globe", "Fileiras por categoria, em ordem alfabética.", "Chega na entrega 2."),
    Nav("esportes", "Esportes", "ball", "Fileiras por categoria, em ordem alfabética.", "Chega na entrega 2."),
    Nav("noticias", "Notícias", "news", "Telejornais e leitura resumida: mercado, futebol, tecnologia, investimentos, nacional e internacional.", "Chega na entrega 2."),
    Nav("musicas", "Músicas", "music", "Seus apps de música e as rádios da sua lista.", "Chega na entrega 4."),
    Nav("radio", "Rádio", "radio", "Rádios online da cidade que você escolher, tocando até fora do app.", ""),
    Nav("assistente", "Assistente IA", "bot", "Diagnóstico e ajuda: canal travando, teste de internet, imagem, som e legendas.", "Chega na entrega 4 (IA no aparelho para diagnóstico e na nuvem para conversa)."),
    Nav("config", "Configurações", "gear", "", ""),
)

private val pathCache = HashMap<String, Path>()
private fun iconPath(name: String): Path = pathCache.getOrPut(name) { PathParser().parsePathString(IC[name] ?: "").toPath() }

@Composable
fun Icon(name: String, color: Color, size: Dp = 22.dp) {
    val p = remember(name) { iconPath(name) }
    Canvas(Modifier.size(size)) {
        scale(size.toPx() / 24f, pivot = Offset.Zero) {
            drawPath(p, color, style = Stroke(width = 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

private val logoBrush = Brush.linearGradient(listOf(Color(0xFF4F9DFF), Color(0xFF7F8BFF), Color(0xFFC9A6FF)))

/** Texto com o degradê da logo (azul → lilás). */
@Composable
fun GradientText(text: String, style: TextStyle, modifier: Modifier = Modifier, brush: Brush = logoBrush) {
    BasicText(text, style = style.merge(TextStyle(brush = brush)), modifier = modifier)
}

/** Sombra curta atrás dos textos quando o fundo é uma foto ou vídeo claro (tela de reprodução do Rádio). */
val LocalSombraTexto = androidx.compose.runtime.staticCompositionLocalOf<androidx.compose.ui.graphics.Shadow?> { null }

@Composable
fun T(text: String, size: Int, color: Color = C.fg, weight: FontWeight = FontWeight.Medium, modifier: Modifier = Modifier, lineHeight: Int = 0, maxLines: Int = Int.MAX_VALUE) {
    // tema Neon: títulos (texto grande e forte) na fonte do Stream, em maiúsculas e um pouco maiores (a Rajdhani é estreita)
    val titulo = C.pal.neon && size >= 15 && weight >= FontWeight.SemiBold
    BasicText(
        if (titulo) text.uppercase() else text, modifier = modifier, maxLines = maxLines, overflow = TextOverflow.Ellipsis,
        style = if (titulo) TextStyle(fontFamily = F.titulo, fontSize = (size * 1.12f).sp, fontWeight = if (weight >= FontWeight.Bold) FontWeight.Bold else FontWeight.SemiBold,
            color = color, shadow = LocalSombraTexto.current, letterSpacing = (size * .04f).sp, lineHeight = if (lineHeight > 0) (lineHeight * 1.05f).sp else (size * 1.3f).sp)
        else TextStyle(fontFamily = F.body, fontSize = size.sp, fontWeight = weight, color = color, shadow = LocalSombraTexto.current, lineHeight = if (lineHeight > 0) lineHeight.sp else (size * 1.4f).sp)
    )
}

// ---------------- estado do app ----------------
class AppState(val prefs: Prefs) {
    var page by mutableStateOf("inicio")
    var openT by mutableFloatStateOf(0f)
    /** relógio e clima no canto de cima (a tela de reprodução do Rádio esconde) */
    var relogio by mutableStateOf(true)
    /** celular: a página aberta pede a tela deitada / a tela inteira (sem a barra de baixo) */
    var deitada by mutableStateOf(false)
    var telaCheia by mutableStateOf(false)
    var coberta = false
    var refocus by mutableIntStateOf(0)
    fun closeExit() { exitAsk = false; refocus++ }
    var exitAsk by mutableStateOf(false)
    var toast by mutableStateOf<String?>(null)
    var toastId by mutableIntStateOf(0)
    var navHasFocus by mutableStateOf(false)
    val navReq = MENU.associate { it.id to FocusRequester() }
    val exitReq = FocusRequester()
    val contentReq = FocusRequester()
    var update: Updater.Check? by mutableStateOf(null)
    /** balão "nova versão": aparece ao abrir o app quando há atualização; "Depois" fecha até a próxima abertura */
    var updAsk by mutableStateOf(false)
    /** balão com as versões do título escolhido (dub 1, dub 2, leg 1…) */
    var versoes: List<Item>? by mutableStateOf(null)
    /** Streaming: serviço escolhido (balão Assinatura externa / Acesso interno) e o catálogo aberto */
    var streamApp: TvApp? by mutableStateOf(null)
    /** tela de entrar (usuário e senha) */
    var loginAsk by mutableStateOf(false)
    /** título em foco que vira o fundo da página (biblioteca estilo PS5) */
    var fundoPedido by mutableStateOf<Item?>(null)
    var fundo by mutableStateOf<Item?>(null)
    fun mostrarFundo(i: Item) { }   // o fundo não acompanha mais o cartão em foco (pedido do Sérgio; também pesava)
    /** Streaming escolhido no filtro de Filmes/Séries/Novelas: pinta o fundo do tema Cosmo. */
    var fundoServico by mutableStateOf("")
    var catalogo: String? by mutableStateOf(null)
    fun say(msg: String) { toast = msg; toastId++ }

    // camadas por cima das telas
    var detail by mutableStateOf<Item?>(null)
    var player by mutableStateOf<PlayReq?>(null)
    var kb by mutableStateOf<KbTarget?>(null)
    var newsOpen by mutableStateOf<News?>(null)
    var query by mutableStateOf("")
    /** a lupa das abas pede o campo de busca já em foco ao abrir a Pesquisa */
    var focarBusca by mutableStateOf(false)
    /** Biblioteca: coluna do cartão em foco e a rolagem da fileira dele (subir/descer mantém a coluna, como numa planilha). */
    /** Muda a cada OK numa opção do menu: o título da aba nasce de um buraco negro. */
    var tituloTick by mutableIntStateOf(0)
    var colCartao = 0; var linhaFocada: androidx.compose.foundation.lazy.LazyListState? = null
    /** último cartão visitado em cada fileira ("aba|fileira" → posição) e o pulo em andamento para ele */
    val memLinha = HashMap<String, Int>(); var redirLinha: androidx.compose.foundation.lazy.LazyListState? = null; var redirIdx = -1
    var cfgSel by mutableStateOf("contas")
    // OK duas vezes = favoritar
    var lastTapId: String? = null
    var lastTapAt = 0L
    var pendingOpen: kotlinx.coroutines.Job? = null
    var focusTarget by mutableStateOf<FocusRequester?>(null)
    var focusTick by mutableIntStateOf(0)
    fun focusLater(r: FocusRequester) { focusTarget = r; focusTick++ }
    /** cartão (título, canal ou app) que abriu o balão/detalhe/vídeo: ao voltar, o foco volta para ele, não para o menu */
    var voltarFoco: FocusRequester? = null
    fun voltarParaCartao() { val r = voltarFoco; if (r != null) focusLater(r) else refocus++ }
    fun play(r: PlayReq) { pendingOpen?.cancel(); try { Radio.parar() } catch (e: Throwable) {}; player = r }
    fun closePlayer() { player = null; voltarParaCartao(); Conta.conferirDeNovo() }
    /** Recria o reprodutor do zero (ex.: trocar o modo de som), mesmo que seja o mesmo vídeo. */
    var playerGen by mutableIntStateOf(0)
    fun reabrirPlayer(r: PlayReq) { playerGen++; player = r }
    val overlay get() = detail != null || player != null || kb != null || newsOpen != null || exitAsk || versoes != null || updAsk || streamApp != null || loginAsk
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private fun prepararRadio(ctx: Context) { try { Radio.aquecer(ctx.applicationContext) } catch (e: Throwable) {} }

/** Notícias do Início (carregadas em segundo plano). */
object NewsState {
    var list by mutableStateOf<List<News>>(emptyList())
    var loaded by mutableStateOf(false)
    fun load() {
        val main = android.os.Handler(android.os.Looper.getMainLooper())
        kotlin.concurrent.thread(name = "noticias") { val l = try { NewsFeed.load() } catch (e: Throwable) { emptyList() }; main.post { list = l; loaded = true } }
    }
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
fun testeDesempenho() = PlayReq("teste:desempenho", "Teste de desempenho", VideoOut.TESTE_URL, false, 0L, "Teste", teste = true)

class LaunchArgs(val skipIntro: Boolean = false, val page: String? = null, val url: String? = null)

@Composable
fun LumeApp(prefs: Prefs, args: LaunchArgs = LaunchArgs(), finish: () -> Unit) {
    val st = remember { AppState(prefs) }
    DisposableEffect(st) {
        Controle.semTeclado = { t -> st.query = t; st.page = "pesquisa"; st.refocus++ }
        Controle.aviso = { m -> st.say(m) }
        onDispose { Controle.semTeclado = null; Controle.aviso = null }
    }
    // diagnóstico completo do Assistente: mostra cada passo enquanto o app anda sozinho
    LaunchedEffect(Diagnostico.estado) { if (Diagnostico.estado.isNotBlank()) st.say("Diagnóstico: ${Diagnostico.estado} (Voltar cancela)") }
    val ctxDiag = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(Unit) {
        if (Diagnostico.automatico) { Diagnostico.automatico = false; kotlinx.coroutines.delay(9000)
            (generateSequence(ctxDiag) { (it as? android.content.ContextWrapper)?.baseContext }.firstOrNull { it is android.app.Activity } as? android.app.Activity)?.let { Diagnostico.iniciar(st, it) } }
    }
    var phase by remember { mutableStateOf(if (prefs.intro && !args.skipIntro) "intro" else "open") }

    DesignScale {
        Box(Modifier.fillMaxSize().background(C.bg)) {
            // fotos ao vivo dos canais: tela de vídeo pequena escondida embaixo de tudo
            if (phase != "intro") ThumbHost { st.player != null }
            Box(Modifier.size(100.dp, 58.dp).background(C.bg))
            ThemeBackdrop()
            if (phase != "intro") FundoCosmo(st)
            if (phase != "intro") Shell(st, args, finish)
            if (phase != "intro" && st.openT < 0f) AvisoAssistente()   // só depois da abertura e do menu
            if (phase == "intro") {
                Box(Modifier.fillMaxSize()) { IntroScreen(prefs.sounds) { phase = "open" } }
            }
        }
    }
    // qualquer tecla na abertura pula direto para o buraco de minhoca
    if (phase == "intro") BackHandler { Sfx.stopLong(); phase = "open" }
    SideEffect { IntroSkip.handler = if (phase == "intro") ({ Sfx.stopLong(); phase = "open" }) else null }
}

/** Ponte para a Activity: qualquer tecla durante a abertura pula. */
object IntroSkip { var handler: (() -> Unit)? = null }

@Composable
private fun Shell(st: AppState, args: LaunchArgs, finish: () -> Unit) {
    val ctx = LocalContext.current
    // linha do tempo da abertura pelo buraco de minhoca
    LaunchedEffect(Unit) {
        if (Perf.lite) {
            st.openT = -1f // modo leve: sem buraco de minhoca, menu aparece direto
        } else {
            var playing = !st.prefs.sounds
            val start = withFrameNanos { it }
            st.openT = 0f
            while (true) {
                val now = withFrameNanos { it }
                st.openT = ((now - start) / 1e9).toFloat()
                if (!playing) { val pcm = Tracks.opening; if (pcm != null) { playing = true; Sfx.playLong(pcm, st.openT) } }
                if (st.openT >= Opening.END) break
            }
            st.openT = -1f
        }
        withFrameNanos { }; withFrameNanos { }
        args.page?.let { p -> if (MENU.any { it.id == p } || p == "modelos") st.page = p else if (p.startsWith("pesquisa:")) { st.query = p.removePrefix("pesquisa:"); st.page = "pesquisa" } else if (p.startsWith("cfg:")) { st.cfgSel = p.removePrefix("cfg:"); st.page = "config" } }
        try { st.navReq[st.page]?.requestFocus() } catch (e: Exception) {}
        Recepcao.aoAbrir(ctx)   // depois de uma atualização: a assistente avisa que limpou o cache
        args.url?.let { u ->
            if (u == "desempenho") st.play(testeDesempenho())
            else if (u.startsWith("canal:")) {
                // teste: toca um canal das listas pelo nome, do jeito que o usuário tocaria (com os cabeçalhos dele)
                val nome = u.removePrefix("canal:")
                launch {
                    repeat(60) {
                        Catalog.items.firstOrNull { it.title == nome }?.let { i -> st.play(PlayReq(i.id, i.title, i.url, i.kind == LIVE, 0L, i.group, i.ext)); return@launch }
                        kotlinx.coroutines.delay(1000)
                    }
                    android.util.Log.w("LumeStar", "teste: canal não encontrado: $nome")
                }
            }
            else st.play(PlayReq("teste:" + u.hashCode(), "Teste de reprodução", u, !u.contains(".mp4"), 0L, "Teste"))
        }
        NewsState.load()
        Catalog.refresh(ctx)
        // com o app parado há um tempo, deixa a aba Rádio pronta (lista da cidade e mapa)
        launch { delay(9000); while (Desempenho.pesado || !Ritmo.anda(android.os.SystemClock.uptimeMillis(), Thumbs.ultimaTecla + 1500, false)) delay(1500); prepararRadio(ctx) }
        Updater.check(ctx) { r ->
            st.update = r
            if (r.status == "new" && r.apkUrl != null && !BuildConfig.TESTE) st.updAsk = true   // obrigatória (fora da build de teste)
        }
    }
    LaunchedEffect(Unit) {
        // um toque grave para cada opção que sai do buraco
        for (i in 0..MENU.size + 1) {
            delay(((Opening.itemDelay(i) + 0.3f) * 1000).toLong() - (if (i == 0) 0 else ((Opening.itemDelay(i - 1) + 0.3f) * 1000).toLong()))
            Sfx.tick()
        }
    }
    val opening by remember { derivedStateOf { st.openT >= 0f } }
    DisposableEffect(Unit) {
        // conta bloqueada no painel: fecha vídeo, telas e ajustes, e volta para o Início como convidado
        Conta.aoPerderAcesso = {
            st.player = null; st.detail = null; st.kb = null; st.versoes = null; st.streamApp = null; st.catalogo = null
            st.loginAsk = false; st.cfgSel = "contas"   // a atualização obrigatória continua na tela
            if (st.page == "config") st.page = "inicio"
            st.refocus++
        }
        onDispose { Conta.aoPerderAcesso = null }
    }
    // atalhos do controle remoto (botões coloridos, Guia, Lupa, toque longo…)
    DisposableEffect(Unit) {
        val f: (Acao) -> Boolean = { a -> acionar(st, a, opening) }
        KeyMap.aoAcionar = f
        onDispose { if (KeyMap.aoAcionar === f) KeyMap.aoAcionar = null; KeyMap.pararGuiado() }
    }
    LaunchedEffect(st.page) { st.linhaFocada = null; st.colCartao = 0 }   // cada aba começa a sua coluna do zero
    LaunchedEffect(st.refocus) { if (st.refocus > 0) { delay(60); try { st.navReq[st.page]?.requestFocus() } catch (e: Exception) {} } }
    LaunchedEffect(st.focusTick) { val r = st.focusTarget; if (r != null) { delay(60); try { r.requestFocus() } catch (e: Exception) { st.refocus++ } } }
    BackHandler(enabled = !opening && !st.overlay || st.exitAsk || (st.updAsk && st.player == null) || (st.versoes != null && st.player == null) || (st.streamApp != null && st.player == null) || (st.loginAsk && st.player == null)) {
        when {
            st.exitAsk -> st.closeExit()
            st.versoes != null -> { st.versoes = null; st.voltarParaCartao() }
            st.streamApp != null -> { st.streamApp = null; st.voltarParaCartao() }
            st.loginAsk -> if (LoginRascunho.etapa == "recuperar") { LoginRascunho.msg = ""; LoginRascunho.etapa = "entrar" } else if (LoginRascunho.etapa == "entrar" || LoginRascunho.etapa == "cadastro") { LoginRascunho.msg = ""; LoginRascunho.etapa = "inicio" } else { if (!Conta.convidado && !Conta.logado) Conta.escolherConvidado(); LoginRascunho.etapa = "inicio"; st.loginAsk = false; st.refocus++ }
            st.updAsk -> st.exitAsk = true   // atualização obrigatória: voltar só oferece sair do app
            !st.navHasFocus -> try { st.navReq[st.page]?.requestFocus() } catch (e: Exception) {}
            st.page != "inicio" -> { st.page = "inicio"; try { st.navReq["inicio"]?.requestFocus() } catch (e: Exception) {} }
            else -> st.exitAsk = true
        }
    }
    val locked by remember { derivedStateOf { st.overlay || st.openT >= 0f } }
    Box(Modifier.fillMaxSize()) {
        // conteúdo (templates) — nasce depois que o buraco fecha
        // reprodução do Rádio: o cenário vai de ponta a ponta e o menu só aparece quando recebe o foco
        Box(Modifier.fillMaxSize().padding(start = if (st.telaCheia) 0.dp else 48.dp)) {
            Page(st, locked)
            TopBar(st)
        }
        WormholeOverlay(st)
        Sidebar(st, locked)
        st.newsOpen?.let { NewsDialog(st, it) }
        st.detail?.let { DetailDialog(st, it) }
        st.kb?.let { Keyboard(st, it) }
        st.player?.let { key(it.id, it.url, st.playerGen) { PlayerScreen(st, it) } }
        if (st.player == null && st.detail == null && st.kb == null) st.versoes?.let { VersoesDialog(st, it) }
        if (st.player == null) st.streamApp?.let { StreamingEscolha(st, it) }
        // ao fim da abertura: entrar ou continuar como convidado (só até o usuário escolher)
        LaunchedEffect(st.openT < 0f) { if (st.openT < 0f && !BuildConfig.TESTE && !Conta.logado && !Conta.convidado) st.loginAsk = true }
        if (st.loginAsk && st.player == null && st.kb == null && st.openT < 0f) LoginDialog(st)
        if (st.updAsk && st.player == null && st.kb == null && st.detail == null && st.versoes == null && !st.loginAsk && st.openT < 0f) UpdateDialog(st)
        if (st.exitAsk) ExitDialog(st, finish)
        Toast(st)
    }
}

/** Atalho do controle: abre a aba ou a pesquisa. false = agora não dá (abertura, janela por cima, digitando). */
private fun acionar(st: AppState, a: Acao, abrindo: Boolean): Boolean {
    if (abrindo || st.kb != null || st.updAsk || st.loginAsk || st.exitAsk || st.player != null && KeyMap.veioDoPadrao) return false
    fun aba(p: String) { if (st.player != null) st.closePlayer(); st.detail = null; st.versoes = null; st.streamApp = null; st.newsOpen = null; st.page = p; st.refocus++ }
    when (a) {
        Acao.MENU -> { if (st.overlay) return false; try { st.navReq[st.page]?.requestFocus() } catch (e: Exception) {} }
        Acao.INICIO -> aba("inicio"); Acao.AOVIVO -> aba("aovivo"); Acao.LISTA -> aba("lista"); Acao.RADIO -> aba("radio"); Acao.CONFIG -> aba("config")
        Acao.PESQUISA -> { st.focarBusca = true; aba("pesquisa") }
        Acao.VOZ -> { aba("pesquisa"); st.kb = KbTarget("Pesquisa", st.query, search = true, ouvir = true) { st.query = it.trim() } }
        else -> return false
    }
    return true
}

@Composable
private fun TopBar(st: AppState) {
    var now by remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) { if (Store.removedDup > 0) { delay(6000); st.say("${Store.removedDup} lista(s) repetida(s) foram removidas."); Store.removedDup = 0 } }
    LaunchedEffect(Unit) { if (CrashLog.fresh) { delay(4000); st.say("O app fechou sozinho da última vez. O motivo está em Configurações › Sobre o aparelho.") } }
    LaunchedEffect(Unit) { var n = 0; while (true) { now = Date(); if (n++ % 8 == 0 && st.prefs.weather) Weather.refresh(st.prefs.city, pos = st.prefs.cityPos); delay(15000) } }
    val pt = Locale("pt", "BR")
    // Cristal: antes era uma barra de largura inteira com "LumeStarTV" por cima de todas as abas (cobria o topo de
    // Filmes, Séries, Rádio…). Agora é só uma pílula de vidro em volta do relógio, no canto direito, como nos outros temas;
    // o nome já está no menu lateral.
    val cristal = C.cristal
    if (!st.relogio) return   // a tela de reprodução do Rádio tem os botões dela neste canto
    // centrado na faixa do título (44 dp): antes ficava metade dentro e metade fora dela, por cima da lupa e das capas
    Box(Modifier.fillMaxWidth().height(Medidas.faixaTitulo).padding(end = 24.dp), contentAlignment = Alignment.CenterEnd) {
    Row(
        Modifier.graphicsLayer { alpha = Opening.block(st.openT, 0) }
            .then(if (cristal) Modifier.clip(RoundedCornerShape(18.dp)).background(Brush.horizontalGradient(if (Rolagem.rolado) listOf(Color(0xE60B1024), Color(0xD10B1024)) else listOf(Color(0x99101630), Color(0x80181F44))))
                .border(1.dp, if (Rolagem.rolado) Color(0x6100F0FF) else Color(0x24FFFFFF), RoundedCornerShape(18.dp)).padding(horizontal = 16.dp, vertical = 5.dp) else Modifier),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
        val w = Weather.now
        if (w != null && st.prefs.weather && st.prefs.city.isNotBlank()) {
            T("${w.icon} ${w.temp}°", 15, C.fg, FontWeight.Bold)
            Spacer(Modifier.width(6.dp))
            T(w.city, 13, C.muted, FontWeight.SemiBold, maxLines = 1)
            Spacer(Modifier.width(14.dp))
        }
        T(SimpleDateFormat("EEE, d 'de' MMM", pt).format(now), 13, C.muted, FontWeight.SemiBold)
        Spacer(Modifier.width(14.dp))
        T(SimpleDateFormat("HH:mm", pt).format(now), 17, C.fg, FontWeight.Bold)
        }
    }
    }
}

// ---------------- menu lateral ----------------
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun Sidebar(st: AppState, locked: Boolean) {
    val w by animateDpAsState(if (st.navHasFocus) 190.dp else 48.dp, tween(220), label = "nav")
    val d = LocalDensity.current
    val center = with(d) { Offset(480.dp.toPx(), 270.dp.toPx()) }
    Column(
        Modifier.fillMaxHeight().width(w).graphicsLayer { alpha = if (st.telaCheia && !st.navHasFocus) 0f else 1f }
            .then(if (Vidro.ativo) Modifier.vidro(androidx.compose.ui.graphics.RectangleShape, borda = C.a1.copy(alpha = .22f), alfa = { Opening.block(st.openT, 0) })
                else Modifier.drawBehind { drawRect(Brush.horizontalGradient(if (st.navHasFocus) listOf(C.bg.copy(alpha = .96f), C.bg.copy(alpha = .90f)) else listOf(C.bg.copy(alpha = .55f), C.bg.copy(alpha = .30f))), alpha = Opening.block(st.openT, 0)) })
            .onFocusChanged { st.navHasFocus = it.hasFocus }
            // ao voltar do conteúdo para o menu, o foco vai para a aba aberta (não para a opção mais próxima)
            .focusProperties { enter = { st.navReq[st.page] ?: FocusRequester.Default } }
            .focusGroup()
            .padding(horizontal = 5.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        // logo: só o "L" fechado; "LumeStarTV" com o menu aberto
        Box(Modifier.height(40.dp).fillMaxWidth().clipToBounds().graphicsLayer { alpha = Opening.item(st.openT, 0) }, contentAlignment = Alignment.CenterStart) {
            val logo = TextStyle(fontFamily = F.logo, fontSize = 36.sp)
            Box(Modifier.padding(start = 6.dp)) {
                GradientText(if (st.navHasFocus) "LumeStarTV" else "L", logo)
            }
        }
        Spacer(Modifier.height(3.dp))
        MENU.forEachIndexed { i, n -> NavItem(st, n, i + 1, center, locked) }
        Spacer(Modifier.weight(1f))
        NavItem(st, Nav("sair", "Sair do aplicativo", "power", "", ""), MENU.size + 1, center, locked)
    }
}

@Composable
private fun NavItem(st: AppState, n: Nav, idx: Int, center: Offset, locked: Boolean) {
    var focused by remember { mutableStateOf(false) }
    var pos by remember { mutableStateOf(Offset.Zero) }
    val cur = st.page == n.id
    LaunchedEffect(focused) {
        if (focused && n.id != "sair" && st.page != n.id) { delay(280); st.page = n.id }
    }
    val req = st.navReq[n.id] ?: st.exitReq
    val fm = androidx.compose.ui.platform.LocalFocusManager.current
    val scope = rememberCoroutineScope()
    // Entra na aba escolhida: no lugar em que o usuário estava, no começo da aba ou no que houver à direita.
    // Logo ao abrir (ou ao trocar de aba) o conteúdo ainda está nascendo e a seta se perdia: insiste por até 2 s,
    // e para assim que o foco sai deste item (entrou, andou no menu, abriu a pergunta de sair).
    fun entrar() {
        val trocou = st.page != n.id; st.page = n.id
        fun tentar() { try { FocoAba.alvo(n.id)?.requestFocus() ?: fm.moveFocus(androidx.compose.ui.focus.FocusDirection.Right) } catch (e: Exception) {} }
        if (!trocou) tentar()   // na hora, para a próxima tecla já valer no conteúdo
        scope.launch { repeat(20) { repeat(2) { androidx.compose.runtime.withFrameNanos { } }; if (!focused) return@launch; tentar(); delay(70) } }
    }
    Row(
        Modifier.fillMaxWidth().height(25.dp)
            .onGloballyPositioned { pos = it.boundsInRoot().center }
            .graphicsLayer {
                val p = Opening.item(st.openT, idx)
                translationX = (center.x - pos.x) * (1 - p)
                translationY = (center.y - pos.y) * (1 - p)
                scaleX = .05f + .95f * p; scaleY = scaleX
                rotationZ = 220f * (1 - p)
                alpha = min1(p / .3f)
            }
            .clip(RoundedCornerShape(10.dp))
            .background(if (focused) Brush.horizontalGradient(listOf(C.a1, C.a2)) else Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent)))
            .focusRequester(req)
            .focusProperties { canFocus = !locked }
            .onKeyEvent { if (n.id != "sair" && it.key == Key.DirectionRight && it.type == KeyEventType.KeyDown) { if (it.nativeKeyEvent.repeatCount == 0) entrar(); true } else false }
            .onFocusChanged { val f = it.isFocused; if (f && !focused) { Sfx.tick(); android.util.Log.i("LumeStar", "foco: menu ${n.id}") }
                if (!f && focused) android.util.Log.i("LumeStar", "foco: saiu do menu (${n.id})")   // diagnóstico: o foco foi para outro lugar
                focused = f }
            .clickable(remember { MutableInteractionSource() }, null) {
                Sfx.ok()
                // aba principal: OK (como a seta para a direita) entra no lugar escolhido; voltar traz de novo para este item
                if (n.id == "sair") st.exitAsk = true else entrar()
            }
            .padding(start = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.width(3.dp).height(12.dp).offset(x = (-7).dp).background(if (cur && !focused) C.a1 else Color.Transparent, RoundedCornerShape(2.dp)))
        Icon(n.icon, if (focused) Color(0xFF050816) else if (cur) C.fg else C.muted, 17.dp)
        if (st.navHasFocus) {
            Spacer(Modifier.width(14.dp))
            T(n.label, 12, if (focused) Color(0xFF050816) else if (cur) C.fg else C.muted, FontWeight.SemiBold, maxLines = 1)
        }
    }
}

private fun min1(x: Float) = if (x > 1f) 1f else if (x < 0f) 0f else x

// ---------------- páginas ----------------
@Composable
private fun Block(st: AppState, i: Int, content: @Composable () -> Unit) {
    Box(Modifier.graphicsLayer {
        val p = Opening.block(st.openT, i)
        alpha = p; scaleX = .9f + .1f * p; scaleY = scaleX
    }) { content() }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun Page(st: AppState, locked: Boolean) {
    if (st.page == "modelos") { GaleriaModelos(); return }
    val n = MENU.firstOrNull { it.id == st.page } ?: MENU[0]
    Block(st, 1) {
        // Ao sair para o menu e voltar (seta à direita ou OK), o foco volta para onde estava nesta aba.
        // (O focusRestorer do Compose travava o foco no menu da TV quando o item guardado já não existia:
        //  aqui só se devolve um alvo que ainda está na tela; senão, entra normal.)
        val comTitulo = temTitulo(n.id)
        Column(Modifier.fillMaxSize()) {
          if (comTitulo) TituloAba(st, n)
          androidx.compose.runtime.CompositionLocalProvider(LocalNaAba provides n.id) {
          Box(Modifier.fillMaxWidth().weight(1f).focusProperties { enter = { FocoAba.alvo(n.id) ?: FocusRequester.Default } }.focusGroup()) {
            Box(Modifier.fillMaxSize()) { when (n.id) {
                "config" -> if (Conta.premium) Settings(st, locked) else ConfigBloqueada(st, locked)
                "inicio" -> HomePage(st, locked)
                "pesquisa" -> SearchPage(st, locked)
                "lista" -> MyListPage(st, locked)
                "lancamentos" -> ReleasesPage(st, locked)
                "aovivo" -> LivePage(st, n.desc, locked)
                "radio" -> RadioPage(st, locked)
                "musicas" -> TabPage(st, "musicas", "Músicas", "Rádios e canais de música da sua lista, e os seus apps de música.", locked, hero = false, top = { MusicApps(st, locked) })
                "streaming" -> st.catalogo?.let { CatalogoPage(st, it, locked) } ?: StreamingPage(st, locked)
                "assistente" -> AssistantPage(st, locked)
                "filmes", "series", "novelas", "infantil", "documentarios", "esportes", "noticias" -> {
                    var servico by remember(n.id) { mutableStateOf("") }
                    LaunchedEffect(n.id, servico) { st.fundoServico = servico }
                    // bloquinho do catálogo → cartela do streaming com os títulos dele → gêneros, sem repetir o nome do streaming
                    TabPage(st, n.id, n.label, n.desc, locked, rowsKey = servico,
                        rowsOf = { if (servico.isEmpty()) Catalog.rows(n.id) else Catalogos.generos(n.id, servico) },
                        top = { BarraCatalogo(st, n.id, servico, locked) { servico = it } })
                }
                else -> Column(Modifier.fillMaxSize().padding(start = 28.dp, end = 28.dp, top = 56.dp)) {
                    T(n.label, 28, C.fg, FontWeight.ExtraBold)
                    Spacer(Modifier.height(6.dp))
                    T(n.desc, 13, C.muted, lineHeight = 19, modifier = Modifier.width(560.dp))
                    Spacer(Modifier.height(20.dp))
                    InfoCard("Em construção", n.soon, "próxima entrega", locked, wide = true)
                }
            } }
          }
          }
        }
    }
}

@Composable
private fun InfoCard(title: String, body: String, tag: String, locked: Boolean, wide: Boolean = false) {
    var f by remember { mutableStateOf(false) }
    Column(
        Modifier.width(if (wide) 712.dp else 226.dp)
            .graphicsLayer { scaleX = if (f) 1.03f else 1f; scaleY = scaleX }
            .clip(RoundedCornerShape(14.dp))
            .background(Brush.linearGradient(listOf(C.panel2, C.panel)))
            .border(if (f) 2.dp else 1.dp, if (f) C.a1 else C.line, RoundedCornerShape(14.dp))
            .focusProperties { canFocus = !locked }
            .onFocusChanged { val n = it.isFocused; if (n && !f) Sfx.tick(); f = n }
            .clickable(remember { MutableInteractionSource() }, null) { Sfx.ok() }
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        T(tag.uppercase(), 10, if (tag == "pronto") C.ok else C.a1, FontWeight.Bold)
        T(title, 15, C.fg, FontWeight.Bold)
        T(body, 12, C.muted, lineHeight = 17)
    }
}

// ---------------- configurações ----------------
class Cfg(val id: String, val name: String, val soon: Int, val desc: String)

/** Para o celular: lista de configurações prontas e abrir uma pelo id. */
fun cfgList(): List<Pair<String, String>> = CFG.filter { it.soon <= 1 }.map { it.id to it.name }
fun cfgName(id: String): String? = CFG.firstOrNull { it.id == id }?.name

@Composable
fun CfgPanelById(st: AppState, id: String) { CFG.firstOrNull { it.id == id }?.let { CfgPanel(st, it, false) } }

private val CFG = listOf(
    Cfg("conta", "Minha conta", 1, ""),
    Cfg("contas", "Contas IPTV", 1, "Até 3 contas com URL do servidor, usuário e senha (padrão Xtream Codes). A senha fica guardada criptografada no aparelho."),
    Cfg("listas", "Listas e formatos", 1, ""),
    Cfg("tmdb", "Capas e sinopses (TMDB)", 1, ""),
    Cfg("baixados", "Baixados", 1, ""),
    Cfg("legendas", "Legendas", 1, ""),
    Cfg("sincronia", "Sincronização", 1, ""),
    Cfg("stream", "Transmissão de rede", 1, "Como o \"Abrir fluxo de rede\" do VLC: 5 endereços salvos, com cache de 300, 1.000 ou 3.000 ms."),
    Cfg("web", "Endereços de navegador", 1, "Até 5 sites para abrir direto no navegador da TV."),
    Cfg("proxy", "Proxy", 1, "HTTP, HTTPS ou SOCKS5, com endereço, porta, usuário e senha."),
    Cfg("video", "Qualidade de vídeo", 1, "Baixa 480p, Média 720p, Alta 1080p ou Ultra 2160p, com a IA segurando a imagem quando a internet oscila."),
    Cfg("ai", "IA de imagem", 1, "Desligada, Automática ou Manual (baixa, média, alta, ultra), dividindo o trabalho entre GPU e CPU."),
    Cfg("audio", "IA de áudio", 1, "Automático, Diálogos nítidos, Cinema e Modo noturno, como no AstroLume."),
    Cfg("tema", "Tema do app", 1, "Cosmos (padrão) e temas com personagem e cenário."),
    Cfg("clima", "Clima e cidade", 1, "Cidade e clima no topo da tela, ao lado do relógio."),
    Cfg("som", "Som do aplicativo", 1, ""),
    Cfg("offline", "Canais fora do ar", 1, "Marca ou esconde os canais sem sinal."),
    Cfg("rede", "Rede e internet", 1, "Situação da conexão e teste de velocidade."),
    Cfg("celular", "Controle pelo celular", 1, ""),
    Cfg("controle", "Mapear controle remoto", 1, "Escolha a tecla do controle para OK, Voltar, Play/Pausa e Favoritar."),
    Cfg("historico", "Limpar histórico", 1, ""),
    Cfg("adulto", "Conteúdo adulto", 1, "Bloqueio com PIN."),
    Cfg("update", "Atualização do app", 1, ""),
    Cfg("sobre", "Sobre o aparelho", 1, ""),
)

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun Settings(st: AppState, locked: Boolean) {
    var sel by remember { mutableStateOf(st.cfgSel) }
    LaunchedEffect(sel) { st.cfgSel = sel }
    // 0.16.5 (aprovado no Studio): "Tema do app" ganha o fundo em malha de cores, com um véu leve atrás da lista
    if (sel == "tema") Box(Modifier.fillMaxSize()) {
        FundoMalha(FundoStudio.APARENCIA)
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0x66050816), .45f to Color(0x22050816), 1f to Color.Transparent)))
    }
    Column(Modifier.fillMaxSize().padding(start = 28.dp, end = 28.dp, top = 56.dp)) {
        Block(st, 1) { Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) { T("Configurações", 30, C.fg, FontWeight.ExtraBold, modifier = Modifier.weight(1f)); ContaResumo(st, locked) } }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
            Block(st, 2) {
                // ao voltar do painel para a lista, o foco vai para a opção aberta (não para a mais próxima na altura)
                val reqs = remember { CFG.associate { it.id to FocusRequester() } }
                val rolLista = rememberScrollState(); val esc = rememberCoroutineScope()
                DisposableEffect(Unit) { Fluidez.focarOpcao = { id -> try { reqs[id]?.requestFocus() } catch (e: Exception) {} }; onDispose { Fluidez.focarOpcao = null } }
                Column(Modifier.width(230.dp).fillMaxHeight().focusProperties { enter = { reqs[sel] ?: FocusRequester.Default } }.rolarComSetas(rolLista, esc).verticalScroll(rolLista).focusGroup().padding(bottom = 30.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    CFG.forEach { c -> Box(Modifier.focusRequester(reqs.getValue(c.id))) { CfgItem(c, sel == c.id, locked) { sel = c.id } } }
                }
            }
            Block(st, 3) {
                val rolPainel = remember(sel) { ScrollState(0) }; val esc2 = rememberCoroutineScope()
                Column(
                    Modifier.fillMaxWidth().fillMaxHeight().padding(bottom = 18.dp).clip(RoundedCornerShape(16.dp)).vidro(RoundedCornerShape(16.dp), borda = C.line)
                        .rolarComSetas(rolPainel, esc2).verticalScroll(rolPainel).padding(20.dp).focusGroup(),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) { CfgPanel(st, CFG.first { it.id == sel }, locked) }
            }
        }
    }
}

@Composable
private fun CfgItem(c: Cfg, cur: Boolean, locked: Boolean, onSel: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    LaunchedEffect(f) { if (f) onSel() }
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .background(if (f) Brush.horizontalGradient(listOf(C.a1, C.a2)) else Brush.horizontalGradient(listOf(if (cur) C.panel else Color.Transparent, if (cur) C.panel else Color.Transparent)))
            .focusProperties { canFocus = !locked }
            .onFocusChanged { val n = it.isFocused; if (n && !f) Sfx.tick(); f = n; if (n) { Fluidez.opcao = c.id; android.util.Log.i("LumeStar", "foco: opção ${c.id}") } else if (Fluidez.opcao == c.id) Fluidez.opcao = "" }
            .clickable(remember { MutableInteractionSource() }, null) { Sfx.ok(); onSel() }
            .padding(horizontal = 12.dp, vertical = 7.dp)
    ) {
        T(c.name, 13, if (f) Color(0xFF050816) else C.fg, FontWeight.Bold, maxLines = 1)
        if (c.soon > 1) T("Entrega ${c.soon}", 11, if (f) Color(0xFF0A1030) else C.dim, maxLines = 1)
    }
}

/** Botões mais compactos (usado no reprodutor). */
val LocalCompact = androidx.compose.runtime.staticCompositionLocalOf { false }

@Composable
fun Compact(scale: Float = 0.8f, content: @Composable () -> Unit) {
    val d = androidx.compose.ui.platform.LocalDensity.current
    androidx.compose.runtime.CompositionLocalProvider(LocalCompact provides true, androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density, d.fontScale * scale)) { content() }
}

/** Fundo dos botões quando estão sobre o vídeo (translúcido). Null = a cor do tema. */
val LocalFundoBtn = androidx.compose.runtime.staticCompositionLocalOf<Color?> { null }

@Composable
fun Btn(label: String, on: Boolean = false, locked: Boolean, primary: Boolean = false, comeco: Boolean = false, req: FocusRequester? = null, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    val lugar = lembrarLugar("botão $label", req, comeco = comeco).let { if (req != null) Modifier.focusRequester(req).then(it) else it }
    Box(
        lugar.then(Modifier.graphicsLayer { scaleX = if (f) 1.06f else 1f; scaleY = scaleX })
            .clip(RoundedCornerShape(11.dp))
            .background(if (f) Color.White else if (primary) C.a1.copy(alpha = .3f) else if (on) C.a1.copy(alpha = .22f) else LocalFundoBtn.current ?: C.panel2)
            .border(1.dp, if (on && !f) C.a1 else if (LocalFundoBtn.current != null) Color(0x33FFFFFF) else Color.Transparent, RoundedCornerShape(11.dp))
            .focusProperties { canFocus = !locked }
            .onFocusChanged { val n = it.isFocused; if (n && !f) Sfx.tick(); f = n }
            .clickable(remember { MutableInteractionSource() }, null) { Sfx.ok(); onClick() }
            .padding(horizontal = if (LocalCompact.current) 10.dp else 14.dp, vertical = if (LocalCompact.current) 6.dp else 9.dp)
    ) {
        // em foco o botão fica branco com letra escura: a sombra usada sobre o vídeo borraria a letra
        androidx.compose.runtime.CompositionLocalProvider(LocalSombraTexto provides if (f) null else LocalSombraTexto.current) { T((if (on) "● " else "") + label, 13, if (f) Color(0xFF050816) else C.fg, FontWeight.SemiBold, maxLines = 1) }
    }
}

@Composable
fun Seg(label: String, opts: List<Pair<Int, String>>, cur: Int, locked: Boolean, onPick: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        T(label.uppercase(), 11, C.muted, FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { opts.forEach { (v, t) -> Btn(t, cur == v, locked) { onPick(v) } } }
    }
}

@Composable
fun KV(rows: List<Pair<String, String>>) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.bg).padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        rows.forEach { (k, v) ->
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) { T(k, 13, C.muted, modifier = Modifier.width(170.dp)); T(v, 13, C.fg, FontWeight.SemiBold, modifier = Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun CfgPanel(st: AppState, c: Cfg, locked: Boolean) {
    val ctx = LocalContext.current
    T(c.name, 18, C.fg, FontWeight.Bold)
    when (c.id) {
        "som" -> {
            var snd by remember { mutableStateOf(st.prefs.sounds) }
            var vol by remember { mutableIntStateOf(st.prefs.volume) }
            var intro by remember { mutableStateOf(st.prefs.intro) }
            T("Sons de navegação, confirmação e a abertura com o buraco negro.", 13, C.muted)
            Seg("Sons do app", listOf(1 to "Ligado", 0 to "Desligado"), if (snd) 1 else 0, locked) { snd = it == 1; st.prefs.sounds = snd; Sfx.enabled = snd }
            Seg("Volume dos sons", listOf(1 to "Baixo", 2 to "Médio", 3 to "Alto"), vol, locked) { vol = it; st.prefs.volume = it; Sfx.setVolume(it); Sfx.ok() }
            Seg("Abertura animada", listOf(1 to "Ligada", 0 to "Desligada"), if (intro) 1 else 0, locked) { intro = it == 1; st.prefs.intro = intro }
            var perf by remember { mutableIntStateOf(st.prefs.perf) }
            Seg("Desempenho", listOf(Perf.AUTO to "Automático", Perf.COMPLETO to "Completo", Perf.LEVE to "Leve"), perf, locked) { perf = it; st.prefs.perf = it }
            T(Perf.reason + (if (perf != Perf.mode) " · a mudança vale ao reabrir o app" else "") +
                "\nLeve: sem abertura animada nem IA de imagem — para aparelhos simples que travam ou fecham.", 12, C.muted)
        }
        "update" -> UpdatePanel(st, locked)
        "contas" -> AccountsPanel(st, locked)
        "listas" -> ListsPanel(st, locked)
        "adulto" -> AdultPanel(st, locked)
        "sobre" -> {
            RolaBox(230, locked, "todas as informações") { KVPequeno(deviceInfo(ctx)) }
            var env by remember { mutableStateOf(PP.enviarErros) }
            Seg("Enviar relatório de erros automaticamente", listOf(1 to "Ligado", 0 to "Desligado"), if (env) 1 else 0, locked) { env = it == 1; PP.enviarErros = env }
            T("Quando o app fecha sozinho, um resumo técnico vai para o desenvolvedor corrigir. Não leva endereço de lista, usuário, senha nem o que você assiste.", 11, C.dim, lineHeight = 15)
            var err by remember { mutableStateOf(CrashLog.last) }
            if (err.isNotBlank()) {
                LaunchedEffect(Unit) { CrashLog.markSeen(ctx) }
                T("ÚLTIMO ERRO (o app fechou sozinho)", 10, C.bad, FontWeight.Bold)
                ErrBox(err, locked)
                Btn("Apagar registro de erro", locked = locked) { CrashLog.clear(); err = "" }
            }
        }
        "stream" -> StreamPanel(st, locked)
        "web" -> WebPanel(st, locked)
        "proxy" -> ProxyPanel(st, locked)
        "video" -> VideoPanel(st, locked)
        "offline" -> OfflinePanel(st, locked)
        "rede" -> NetPanel(st, locked)
        "tmdb" -> TmdbPanel(st, locked)
        "historico" -> HistoryPanel(st, locked)
        "ai" -> AiImagePanel(st, locked)
        "audio" -> AiAudioPanel(st, locked)
        "tema" -> ThemePanel(st, locked)
        "conta" -> MinhaConta(st, locked)
        "clima" -> WeatherPanel(st, locked)
        "controle" -> RemotePanel(st, locked)
        "celular" -> CelularPanel(st, locked)
        "baixados" -> BaixadosPanel(st, locked)
        "legendas" -> LegendasPanel(st, locked)
        "sincronia" -> SincroniaPanel(st, locked)
        else -> {
            T(c.desc, 13, C.muted, lineHeight = 19)
            Box(Modifier.clip(RoundedCornerShape(10.dp)).background(C.a2.copy(alpha = .18f)).padding(horizontal = 12.dp, vertical = 7.dp)) {
                T("Chega na entrega ${c.soon}", 12, C.a2, FontWeight.Bold)
            }
            T("Você pode ver e testar como vai ficar no simulador do LumeStarTV.", 12, C.dim)
        }
    }
}

@Composable
private fun UpdatePanel(st: AppState, locked: Boolean) {
    val ctx = LocalContext.current
    var status by remember { mutableStateOf("") }
    var prog by remember { mutableIntStateOf(-2) }
    val cur = Updater.currentVersion(ctx)
    val u = st.update
    KV(listOf("Versão instalada" to cur, "Última publicada" to (u?.remote?.ifEmpty { "—" } ?: "—")))   // origem oculta de propósito
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Btn("Procurar atualização", locked = locked, primary = true) {
            status = "Procurando…"
            Updater.check(ctx) { r ->
                st.update = r
                if (r.status == "new" && r.apkUrl != null && !BuildConfig.TESTE) st.updAsk = true
                status = when (r.status) {
                    "new" -> "Nova versão ${r.remote} disponível."
                    "same" -> "Você já tem a versão mais recente."
                    "none" -> "Ainda não há versão publicada."
                    else -> "Não consegui procurar agora. Confira a internet e tente de novo."
                }
            }
        }
        if (u?.status == "new" && u.apkUrl != null) {
            Btn(if (prog in 0..99) "Baixando… $prog%" else "Baixar e instalar ${u.remote}", locked = locked) {
                if (prog in 0..99) return@Btn
                prog = 0
                Updater.downloadAndInstall(ctx, u.apkUrl) { p ->
                    prog = p
                    status = when { p < 0 -> "O download falhou. Tente de novo."; p >= 100 -> "Download pronto. Confirme a instalação na tela da TV."; else -> status }
                }
            }
        }
    }
    if (status.isNotEmpty()) T(status, 13, if (status.startsWith("Nova") || status.startsWith("Troca") || status.startsWith("Download")) C.ok else C.muted, FontWeight.SemiBold)
    // Lite ou full: o usuário escolhe; o administrador pode fixar pelo painel para este aparelho (aí vale o do painel)
    var pedido by remember { mutableStateOf(Updater.nivelPedido(ctx)) }
    val travado = u?.origem?.startsWith("painel") == true
    T("Versão do app: agora ${Updater.nivelAtual}", 14, C.fg, FontWeight.SemiBold)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf("" to "Automática", "lite" to "Lite (leve)", "full" to "Full (completa)").forEach { (v, nome) ->
            val sem = v == "full" && !Updater.capazFull
            Btn((if (pedido == v) "● " else "") + nome, locked = locked || travado || sem, primary = pedido == v) {
                pedido = v; Updater.escolherNivel(ctx, v); status = "Procurando…"
                Updater.check(ctx) { r ->
                    st.update = r
                    if (r.status == "new" && r.apkUrl != null && !BuildConfig.TESTE) st.updAsk = true
                    status = when {
                        r.status == "new" && r.troca -> "Troca para a versão ${r.nivel} pronta para instalar."
                        r.status == "new" -> "Nova versão ${r.remote} (${r.nivel}) disponível."
                        r.origem.startsWith("painel") && r.nivel != v && v.isNotEmpty() -> "O administrador definiu a versão ${r.nivel} para este aparelho."
                        else -> "Escolha salva. Você já está na versão certa."
                    }
                }
            }
        }
    }
    T(when {
        travado -> "Definida pelo administrador para este aparelho: ${u?.nivel}. Fale com ele para mudar."
        !Updater.capazFull -> "Este aparelho recebe só a Lite (a Full precisa de Android 8 ou mais novo e processador de 64 bits)."
        else -> "Lite: mais leve, para aparelhos simples. Full: com os recursos novos. Automática: o app escolhe pelo aparelho."
    }, 12, if (travado) C.warn else C.muted, lineHeight = 17)
    if (!Updater.canInstall(ctx)) T("Na primeira atualização a TV pede para liberar \"instalar apps desconhecidos\" para o LumeStarTV. Libere e volte aqui.", 12, C.warn, lineHeight = 17)
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
private fun deviceInfo(ctx: Context): List<Pair<String, String>> {
    val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
    val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
    val tv = ctx.packageManager.hasSystemFeature("android.software.leanback")
    val modelo = Device.modelo(ctx)
    val t = Device.tela(ctx)
    return listOfNotNull(
        "Aparelho" to "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}".trim(),
        "Modelo" to modelo.ifBlank { "não informado pelo fabricante" },
        Device.codigo().takeIf { it.isNotBlank() }?.let { "Código do produto" to it },
        "Tipo" to if (tv) "TV (Android TV / Google TV)" else "Celular ou tablet",
        "Android" to "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
        "Processador" to "${Runtime.getRuntime().availableProcessors()} núcleos · ${Build.HARDWARE}",
        "Memória" to "%.1f GB".format(Locale("pt", "BR"), mi.totalMem / 1073741824.0),
        "Desempenho" to Perf.reason,
        "Tela (painel)" to t.nome(),
        (if (t.hz.isNotEmpty()) "Frequência para apps" to t.hz.joinToString(" / ") + " Hz (jogos no HDMI podem usar mais)" else null),
        (if (t.atualW != t.painelW || t.atualH != t.painelH) "Modo de saída" to "${t.atualW} × ${t.atualH}" else null),
        "Interface do app" to "${t.uiW} × ${t.uiH}" + if (t.uiH < t.painelH) " (a TV amplia para a tela toda)" else "",
        (if (t.hdr.isNotEmpty()) "HDR" to t.hdr.joinToString(", ") else null),
        "Saída de vídeo" to VideoOut.nomeModo(),
        "Aplicativo" to "LumeStarTV ${Updater.currentVersion(ctx)}",
    )
}

/**
 * Caixa do erro com rolagem própria: as informações do aparelho ficam paradas e só o texto do erro
 * sobe e desce com ▲▼. No começo do texto, ▲ sai da caixa; no fim, ▼ vai para o botão de baixo.
 */
@Composable
private fun ErrBox(err: String, locked: Boolean) = RolaBox(190, locked, "o erro inteiro") { T(err, 10, C.muted, lineHeight = 13) }

/** Caixa com rolagem própria: selecione e use ▲▼. No começo, ▲ sai da caixa; no fim, ▼ vai para o item de baixo. */
@Composable
fun RolaBox(altura: Int, locked: Boolean, oQue: String, content: @Composable () -> Unit) {
    val sc = androidx.compose.foundation.rememberScrollState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var f by remember { mutableStateOf(false) }
    Column(
        Modifier.fillMaxWidth().height(altura.dp).clip(RoundedCornerShape(12.dp)).background(C.bg)
            .border(1.dp, if (f) C.a1 else Color.Transparent, RoundedCornerShape(12.dp))
            .focusProperties { canFocus = !locked }
            .onFocusChanged { f = it.isFocused }
            .onPreviewKeyEvent { e ->
                if (e.nativeKeyEvent.action != android.view.KeyEvent.ACTION_DOWN) return@onPreviewKeyEvent false
                when (e.nativeKeyEvent.keyCode) {
                    android.view.KeyEvent.KEYCODE_DPAD_DOWN -> if (sc.value < sc.maxValue) { scope.launch { sc.animateScrollTo(minOf(sc.maxValue, sc.value + 120)) }; true } else false
                    android.view.KeyEvent.KEYCODE_DPAD_UP -> if (sc.value > 0) { scope.launch { sc.animateScrollTo(maxOf(0, sc.value - 120)) }; true } else false
                    else -> false
                }
            }
            .focusable()
            .verticalScroll(sc)
            .padding(12.dp)
    ) {
        if (sc.maxValue > 0) T(if (f) "▲▼ para rolar" else "Selecione e use ▲▼ para ver $oQue", 9, C.a1, FontWeight.Bold)
        content()
    }
}

/** Tabela compacta (letra menor) para caber mais informação. */
@Composable
fun KVPequeno(rows: List<Pair<String, String>>) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        rows.forEach { (k, v) -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { T(k, 11, C.muted, modifier = Modifier.width(150.dp)); T(v, 11, C.fg, FontWeight.SemiBold, modifier = Modifier.weight(1f)) } }
    }
}

// ---------------- sair e avisos ----------------
/** Atualização obrigatória: aparece quando sai versão nova e só fecha atualizando (voltar oferece sair do app). */
@Composable
fun UpdateDialog(st: AppState) {
    val ctx = LocalContext.current
    val u = st.update ?: return
    val agora = remember { FocusRequester() }
    var prog by remember { mutableIntStateOf(-2) }
    var status by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { delay(80); try { agora.requestFocus() } catch (e: Exception) {} }
    Box(Modifier.fillMaxSize().seguraToques().background(Color(0xBF02040C)), contentAlignment = Alignment.Center) {
        Column(
            Modifier.width(440.dp).clip(RoundedCornerShape(20.dp)).vidro(RoundedCornerShape(20.dp), borda = C.a1).padding(26.dp).focusGroup(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            T("ATUALIZAÇÃO", 11, C.a1, FontWeight.Bold)
            T(if (u.troca) "Troca para a versão ${u.nivel.replaceFirstChar { it.uppercase() }}" else "Nova versão ${u.remote} disponível", 22, C.fg, FontWeight.ExtraBold)
            T("Você está na ${Updater.currentVersion(ctx)}. Atualize para continuar usando o app e recebendo as correções. Suas listas e configurações continuam como estão.", 13, C.muted, lineHeight = 18)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.focusRequester(agora)) {
                    Btn(if (prog in 0..99) "Baixando… $prog%" else "Atualizar agora", locked = false, primary = true) {
                        val url = u.apkUrl ?: return@Btn
                        if (prog in 0..99) return@Btn
                        prog = 0; status = ""
                        Updater.downloadAndInstall(ctx, url) { p ->
                            prog = p
                            status = when { p < 0 -> "O download falhou. Confira a internet e tente de novo."; p >= 100 -> "Download pronto. Confirme a instalação na tela da TV."; else -> status }
                        }
                    }
                }
            }
            if (status.isNotEmpty()) T(status, 13, if (status.startsWith("Download")) C.ok else C.warn, FontWeight.SemiBold)
            if (!Updater.canInstall(ctx)) T("Na primeira atualização a TV pede para liberar \"instalar apps desconhecidos\" para o LumeStarTV. Libere e volte aqui.", 12, C.warn, lineHeight = 17)
        }
    }
}

@Composable
private fun ExitDialog(st: AppState, finish: () -> Unit) {
    val stay = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(50); try { stay.requestFocus() } catch (e: Exception) {} }
    Box(Modifier.fillMaxSize().background(Color(0xBF02040C)), contentAlignment = Alignment.Center) {
        Column(
            Modifier.width(420.dp).clip(RoundedCornerShape(20.dp)).vidro(RoundedCornerShape(20.dp), borda = C.line).padding(26.dp).focusGroup(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            T("SAIR", 11, C.a1, FontWeight.Bold)
            T("Sair do LumeStarTV?", 22, C.fg, FontWeight.ExtraBold)
            T("O que você estava assistindo fica salvo em Continuar assistindo.", 13, C.muted)
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.focusRequester(stay)) { Btn("Ficar", locked = false) { st.closeExit() } }
                Btn("Sair do aplicativo", locked = false, primary = true) { Sfx.stopLong(); finish() }
            }
        }
    }
}

@Composable
private fun Toast(st: AppState) {
    val msg = st.toast ?: return
    val id = st.toastId
    LaunchedEffect(id) { delay(4500); if (st.toastId == id) st.toast = null }
    Box(Modifier.fillMaxSize().padding(bottom = 26.dp), contentAlignment = Alignment.BottomCenter) {
        Box(Modifier.wrapContentSize().clip(RoundedCornerShape(30.dp)).background(C.fg).padding(horizontal = 20.dp, vertical = 10.dp)) {
            T(msg, 13, Color(0xFF050816), FontWeight.Bold)
        }
    }
}
