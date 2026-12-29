package com.lumestar.tv

import kotlinx.coroutines.launch
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Alignment
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.media3.common.C as MC
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.concurrent.thread

// ---------------- apps de streaming e de música ----------------
class TvApp(val name: String, val pkgs: List<String>, val note: String, val site: String = "", val busca: Boolean = false)

val STREAM_APPS = listOf(
    TvApp("Netflix", listOf("com.netflix.ninja", "com.netflix.mediaclient"), "Filmes e séries", "netflix.com"),
    TvApp("Prime Video", listOf("com.amazon.amazonvideo.livingroom", "com.amazon.avod.thirdpartyclient"), "Amazon", "primevideo.com"),
    TvApp("Disney+", listOf("com.disney.disneyplus"), "Disney, Marvel, Star Wars", "disneyplus.com"),
    TvApp("Max", listOf("com.wbd.stream", "com.hbo.hbonow"), "HBO e Warner", "max.com"),
    TvApp("Globoplay", listOf("com.globo.globotv"), "Novelas e Globo ao vivo", "globoplay.globo.com"),
    TvApp("Apple TV", listOf("com.apple.atve.androidtv.appletv"), "Apple TV+", "tv.apple.com"),
    TvApp("Paramount+", listOf("com.cbs.ott"), "Filmes e esportes", "paramountplus.com"),
    TvApp("YouTube", listOf("com.google.android.youtube.tv", "com.google.android.youtube"), "Vídeos", "youtube.com"),
    TvApp("Pluto TV", listOf("tv.pluto.android"), "Canais grátis", "pluto.tv"),
    TvApp("Crunchyroll", listOf("com.crunchyroll.crunchyroid"), "Animes", "crunchyroll.com"),
    TvApp("Plex", listOf("com.plexapp.android"), "Seus vídeos", "plex.tv"),
    TvApp("Google TV", listOf("com.google.android.videos"), "Filmes comprados e alugados", "tv.google"),
    TvApp("Mercado Play", listOf("com.mercadolibre.play", "com.mercadolibre"), "Grátis com anúncios", "mercadolivre.com.br"),
)

/** Serviços grátis e legais (com anúncios), com filmes e séries dublados ou nacionais. */
val FREE_APPS = listOf(
    TvApp("Pluto TV", listOf("tv.pluto.android"), "Filmes e séries sob demanda, dublados", "pluto.tv"),
    TvApp("NetMovies", listOf("br.com.netmovies", "com.netmovies.app"), "Filmes e séries dublados", "netmovies.com.br", busca = true),
    TvApp("Mercado Play", listOf("com.mercadolibre.play", "com.mercadolibre"), "Filmes e séries com anúncios", "mercadolivre.com.br"),
    TvApp("Plex", listOf("com.plexapp.android"), "Filmes grátis com anúncios", "plex.tv"),
    TvApp("+SBT", listOf("br.com.sbt.app", "com.sbt.sbtvideos"), "Novelas e programas do SBT", "sbt.com.br", busca = true),
    TvApp("Runtime", listOf("tv.runtime.android", "com.runtime.tv"), "Filmes grátis", "runtime.tv", busca = true),
    TvApp("Tela Brasil", listOf("br.com.telabrasil", "com.telabrasil"), "Cinema brasileiro", "telabrasil.com.br", busca = true),
    TvApp("Spcine Play", listOf("br.com.spcineplay", "com.spcine.play"), "Cinema brasileiro e independente", "spcineplay.com.br", busca = true),
    TvApp("Itaú Cultural Play", listOf("br.org.itaucultural.play", "com.itaucultural.play"), "Filmes e séries brasileiras", "itauculturalplay.com.br", busca = true),
)

val MUSIC_APPS = listOf(
    TvApp("Spotify", listOf("com.spotify.tv.android", "com.spotify.music"), "Músicas e podcasts", "spotify.com"),
    TvApp("YouTube Music", listOf("com.google.android.youtube.tvmusic", "com.google.android.apps.youtube.music"), "Clipes e músicas", "music.youtube.com"),
    TvApp("Deezer", listOf("deezer.android.tv", "deezer.android.app"), "Músicas", "deezer.com"),
    TvApp("Amazon Music", listOf("com.amazon.music.tv", "com.amazon.mp3"), "Músicas", "music.amazon.com"),
    TvApp("TIDAL", listOf("com.aspiro.tidal"), "Alta fidelidade", "tidal.com"),
    TvApp("TuneIn", listOf("tunein.player"), "Rádios do mundo", "tunein.com"),
)

fun appIntent(c: Context, a: TvApp): Intent? = a.pkgs.firstNotNullOfOrNull { p ->
    try { c.packageManager.getLeanbackLaunchIntentForPackage(p) ?: c.packageManager.getLaunchIntentForPackage(p) } catch (e: Exception) { null }
}

fun openApp(c: Context, st: AppState, a: TvApp) {
    // YouTube dentro do app (abre normal; o vídeo tocado passa para o yout-ube.com sozinho)
    if (a.name == "YouTube" && Stream.abrir(c, "https://m.youtube.com/")) return
    val i = appIntent(c, a)
    try {
        if (i != null) c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        else if (a.busca) c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://search?c=apps&q=" + Uri.encode(a.name))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        else c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + a.pkgs.first())).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) { st.say("${a.name} não está instalado. Instale pela Play Store da TV.") }
}

@Composable
fun AppTile(st: AppState, a: TvApp, locked: Boolean, escolha: Boolean = false) {
    val ctx = LocalContext.current
    val installed = remember(a) { appIntent(ctx, a) != null }
    // logo oficial: o banner/ícone que o próprio app instalado entrega ao Android; se não estiver instalado, o ícone do site da marca
    val banner = remember(a) { appArte(ctx, a) }
    var f by remember { mutableStateOf(false) }
    val meuFoco = remember { androidx.compose.ui.focus.FocusRequester() }
    Box(
        Modifier.width(160.dp).height(96.dp).focusRequester(meuFoco)
            .graphicsLayer { val k = if (f) 1.06f else 1f; scaleX = k; scaleY = k }
            .shadow(if (f) 16.dp else 0.dp, RoundedCornerShape(14.dp), ambientColor = C.a1, spotColor = C.a1)
            .clip(RoundedCornerShape(14.dp)).background(coverBrush(a.name))
            .border(if (f) 2.dp else 0.dp, if (f) Color.White else Color.Transparent, RoundedCornerShape(14.dp))
            .focusProperties { canFocus = !locked }
            .onFocusChanged { val n = it.isFocused; if (n && !f) Sfx.tick(); f = n }
            .clickable(remember { MutableInteractionSource() }, null) { Sfx.ok(); st.voltarFoco = meuFoco; if (escolha) st.streamApp = a else openApp(ctx, st, a) }
    ) {
        if (banner != null && banner.second) {
            // banner de TV (16:9): ocupa o card inteiro, como na tela inicial da TV
            androidx.compose.foundation.Image(banner.first, a.name, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000)))).padding(horizontal = 10.dp, vertical = 5.dp)) {
                T(if (f) "▶ Abrir" else a.name, 10, Color.White, FontWeight.Bold, maxLines = 1)
            }
        } else if (banner != null) {
            // app instalado sem banner de TV: o ícone oficial grande, fundo na cor dele
            Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.radialGradient(listOf(Color.White.copy(alpha = .14f), Color.Transparent))), contentAlignment = Alignment.Center) {
                androidx.compose.foundation.Image(banner.first, a.name, Modifier.size(58.dp).clip(RoundedCornerShape(12.dp)))
            }
            Rodape(a, installed, f)
        } else {
            // não instalado: ícone oficial do site da marca ocupando o card, fundo na cor dele
            LogoArte(a.name, if (a.site.isNotBlank()) "https://www.google.com/s2/favicons?domain=${a.site}&sz=256" else "", Modifier.fillMaxSize().padding(bottom = 20.dp), pad = 14.dp, tamanhoNome = 20)
            Rodape(a, installed, f)
        }
        if (f) Box(Modifier.matchParentSize().background(androidx.compose.ui.graphics.Brush.linearGradient(0f to Color.White.copy(alpha = .22f), .45f to Color.Transparent)))
    }
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.Rodape(a: TvApp, installed: Boolean, f: Boolean) {
    Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color(0xD9000000)))).padding(horizontal = 10.dp, vertical = 4.dp)) {
        T(if (f) (if (installed) "▶ Abrir " + a.name else "⬇ Instalar " + a.name) else a.name + " · " + a.note, 10, if (installed || !f) Color.White else Color(0xFFFFE08A), FontWeight.Bold, maxLines = 1)
    }
}

/** Arte oficial do app instalado: (imagem, éBannerDeTV). Banner de TV quando existe; senão o ícone. */
fun appArte(c: Context, a: TvApp): Pair<androidx.compose.ui.graphics.ImageBitmap, Boolean>? {
    val pm = c.packageManager
    for (p in a.pkgs) {
        try {
            val info = pm.getApplicationInfo(p, 0)
            val ban = try { pm.getApplicationBanner(info) } catch (e: Throwable) { null }
            val d = ban ?: pm.getApplicationIcon(info)
            val w = if (ban != null) 320 else 128; val h = if (ban != null) 180 else 128
            val bmp = android.graphics.Bitmap.createBitmap(w, h, android.graphics.Bitmap.Config.ARGB_8888)
            val cv = android.graphics.Canvas(bmp); d.setBounds(0, 0, w, h); d.draw(cv)
            return bmp.asImageBitmap() to (ban != null)
        } catch (e: Throwable) {}
    }
    return null
}

@Composable
fun AppsGrid(st: AppState, apps: List<TvApp>, locked: Boolean, perRow: Int = 4, escolha: Boolean = false) {
    Column(Modifier.focusGroup(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        apps.chunked(perRow).forEach { r -> Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) { r.forEach { AppTile(st, it, locked, escolha) } } }
    }
}

@Composable
fun StreamingPage(st: AppState, locked: Boolean) {
    // rola abaixo da faixa do relógio: os cartões não passam mais por trás dele
    Column(Modifier.fillMaxSize().padding(top = Medidas.faixaTitulo).verticalScroll(rememberScrollState()).padding(start = 28.dp, end = 28.dp, top = 12.dp, bottom = 30.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        T("Streaming", 30, C.fg, FontWeight.ExtraBold)
        T("Escolha um serviço: Assinatura externa abre o app oficial com a sua conta; Acesso interno mostra o que já está nas suas listas com o nome do serviço na categoria.", 13, C.muted, lineHeight = 19, modifier = Modifier.width(640.dp))
        Spacer(Modifier.height(6.dp))
        AppsGrid(st, STREAM_APPS, locked, perRow = 5, escolha = true)   // 5 × 160 + 4 × 14 = a largura inteira da página
        Spacer(Modifier.height(10.dp))
        T("Filmes e séries dublados grátis", 20, C.fg, FontWeight.ExtraBold)
        T("Serviços gratuitos e legais, pagos por anúncios: filmes e séries dublados em português do Brasil e cinema nacional. Os que não estão instalados abrem na Play Store.", 13, C.muted, lineHeight = 19, modifier = Modifier.width(620.dp))
        AppsGrid(st, FREE_APPS, locked, perRow = 5)
    }
}

/** Atalhos de música no topo da aba Músicas. */
@Composable
fun MusicApps(st: AppState, locked: Boolean) {
    Column(Modifier.padding(start = 28.dp, top = 10.dp, bottom = 6.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        T("Apps de música", 14, C.fg, FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), modifier = Modifier.focusGroup()) { MUSIC_APPS.forEach { AppTile(st, it, locked) } }
    }
}

// ---------------- sincronia de áudio e vídeo ----------------
/**
 * Atrasa (ms > 0) ou adianta (ms < 0) o som em relação à imagem.
 * Atrasar = inserir silêncio; adiantar = descartar um trecho. O relógio do vídeo segue o som, então a imagem acompanha.
 */
@UnstableApi
class AvDelay : BaseAudioProcessor() {
    @Volatile var targetMs = 0
    private var appliedMs = 0
    private var dropBytes = 0L

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != MC.ENCODING_PCM_16BIT && inputAudioFormat.encoding != MC.ENCODING_PCM_FLOAT) throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val f = inputAudioFormat
        val bpf = f.bytesPerFrame.coerceAtLeast(1)
        var silence = 0
        val d = targetMs - appliedMs
        if (d != 0) {
            val bytes = (kotlin.math.abs(d).toLong() * f.sampleRate / 1000) * bpf
            if (d > 0) silence = bytes.toInt() else dropBytes += bytes
            appliedMs = targetMs
        }
        if (dropBytes > 0) { val k = minOf(dropBytes, inputBuffer.remaining().toLong()).toInt(); inputBuffer.position(inputBuffer.position() + k); dropBytes -= k }
        val rem = inputBuffer.remaining()
        if (rem == 0 && silence == 0) return
        val out = replaceOutputBuffer(silence + rem)
        if (silence > 0) { val z = ByteArray(minOf(silence, 65536)); var left = silence; while (left > 0) { val n = minOf(left, z.size); out.put(z, 0, n); left -= n } }
        out.put(inputBuffer)
        out.flip()
    }

    override fun onFlush() { appliedMs = 0; dropBytes = 0 } // depois de pular no vídeo, o atraso é aplicado de novo
    override fun onReset() { appliedMs = 0; dropBytes = 0 }
}

/** Situação do reprodutor, para o assistente explicar travamentos. */
object PlayerDiag {
    @Volatile var lastError = ""
    @Volatile var lastTitle = ""
    @Volatile var rebuffers = 0
    @Volatile var lastAt = 0L
    // detalhes do último vídeo (para o diagnóstico completo do assistente)
    @Volatile var erroCompleto = ""      // erro do player com as causas (sem endereços)
    @Volatile var somFormato = ""        // ex.: audio/ac3 · 6 canais · 48000 Hz
    @Volatile var videoFormato = ""
    @Volatile var somDecoder = ""
    @Volatile var videoDecoder = ""
    @Volatile var somErros = ""          // erros do som (AudioTrack/decodificador) que o player contornou
    @Volatile var perdidos = 0           // quadros de vídeo perdidos
    @Volatile var falhasDeSom = 0        // "underruns": o som ficou sem dados
    fun zerar() { lastError = ""; erroCompleto = ""; somFormato = ""; videoFormato = ""; somDecoder = ""; videoDecoder = ""; somErros = ""; perdidos = 0; falhasDeSom = 0; rebuffers = 0 }
    fun causas(e: Throwable): String = generateSequence(e) { it.cause }.take(5).joinToString(" ← ") { "${it.javaClass.simpleName}: ${it.message.orEmpty().take(160)}" }
}

// ---------------- assistente (diagnóstico no próprio aparelho) ----------------
private class Msg(val me: Boolean, val text: String, val actions: List<Pair<String, () -> Unit>> = emptyList(), val humor: Int = HUMOR_NEUTRO,
                  /** pergunta do roteiro: na TV o foco já cai na primeira opção (as antigas continuam valendo, para mudar de ideia) */ val guia: Boolean = false)

/** A conversa continua a mesma quando a tela sai (o teste da assistente anda por outras abas e volta com o relatório). */
private object Conversa {
    val msgs = mutableStateListOf(Msg(false, "Olá! Sou o assistente do LumeStarTV. Funciono aqui no aparelho, sem internet de terceiros. Escolha uma pergunta, ou peça para eu testar o aplicativo."))
    var vistos = 0
    val enviados = HashSet<String>()
}

private val mainH = Handler(Looper.getMainLooper())

/** Teste de velocidade rápido (até 8 s). */
fun quickSpeed(done: (Double?, String) -> Unit) {
    thread {
        val r: Pair<Double?, String> = try {
            val t0 = System.currentTimeMillis()
            val c = Net.open("https://speed.cloudflare.com/__down?bytes=25000000", 15000) // 15000000 exato recebe 403 do Cloudflare (12/2026); 25 MB é o mesmo das Configurações
            var bytes = 0L; val buf = ByteArray(65536)
            c.inputStream.use { s -> while (true) { val k = s.read(buf); if (k < 0 || System.currentTimeMillis() - t0 > 8000) break; bytes += k } }
            c.disconnect()
            val mbps = bytes * 8 / ((System.currentTimeMillis() - t0) / 1000.0) / 1_000_000
            mbps to ""
        } catch (e: Throwable) { null to Net.why(e) }
        mainH.post { done(r.first, r.second) }
    }
}

private fun speedVerdict(m: Double) = when { m >= 25 -> "ótima, dá para 4K"; m >= 10 -> "boa, dá para Full HD"; m >= 5 -> "razoável, dá para HD (720p)"; else -> "fraca para vídeo" }

/** Botões de uma mensagem. Na TV, a pergunta nova do roteiro já recebe o foco na primeira opção. */
@Composable
private fun Opcoes(m: Msg, locked: Boolean, focar: Boolean) {
    val fr = remember(m) { androidx.compose.ui.focus.FocusRequester() }; val aba = LocalNaAba.current
    var temFoco by remember(m) { mutableStateOf(false) }
    Column(Modifier.onFocusChanged { if (it.hasFocus) temFoco = true }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        m.actions.forEachIndexed { i, (l, a) -> Btn(l, locked = locked, primary = true, req = if (i == 0) fr else null) { a() } }
    }
    // o lugar guardado da aba passa a ser a pergunta nova: vindo do menu, a entrada na aba cai nela, e não no começo.
    // Ao voltar do teste o menu ainda está pegando o foco: insiste por 2 s, e desiste se a pessoa apertar alguma tecla.
    if (focar && m.guia) LaunchedEffect(m, locked) {
        val desde = android.os.SystemClock.uptimeMillis()
        repeat(12) { kotlinx.coroutines.delay(170)
            if (temFoco || locked || Thumbs.ultimaTecla > desde) return@LaunchedEffect
            try { aba?.let { FocoAba.guardar(it, fr) }; fr.requestFocus() } catch (e: Exception) {} }
    }
}

@Composable
fun AssistantPage(st: AppState, locked: Boolean, compact: Boolean = false) {
    val ctx = LocalContext.current
    val msgs = Conversa.msgs
    val list = rememberLazyListState()
    val conversando = msgs.any { it.me }
    val respostas = msgs.drop(1).count { !it.me }
    val humor = msgs.lastOrNull { !it.me }?.humor ?: HUMOR_NEUTRO
    // rola até a última mensagem. Ao voltar de um teste chegam duas de uma vez e a lista ainda não as mediu:
    // repete até a última aparecer, senão a pergunta do envio ficava escondida embaixo
    LaunchedEffect(msgs.size) {
        val ultima = msgs.size - 1
        repeat(8) {
            if (list.layoutInfo.totalItemsCount > ultima) { list.animateScrollToItem(ultima); if (list.layoutInfo.visibleItemsInfo.any { it.index == ultima }) return@LaunchedEffect }
            kotlinx.coroutines.delay(80)
        }
    }
    // 0.16.5: assistente do Studio — rosto em vídeo (fala do momento uma vez; depois a expressão de espera em loop)
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var iaVideo by remember { mutableStateOf<Pair<java.io.File, Boolean>?>(null) }
    LaunchedEffect(Unit) { IaBase.atualizar(ctx) }
    fun me(t: String) { iaVideo = null; msgs.add(Msg(true, t)) }
    fun bot(t: String, a: List<Pair<String, () -> Unit>> = emptyList(), humor: Int = HUMOR_NEUTRO) = msgs.add(Msg(false, t, a, humor))

    fun pergunta(t: String, opcoes: List<Pair<String, () -> Unit>>, humor: Int = HUMOR_NEUTRO) = msgs.add(Msg(false, t, opcoes.map { (l, f) -> l to { me(l); f() } }, humor, guia = true))

    // ---- roteiro dos testes (pedido do Sérgio, 28/12): app completo ou uma aba → fluidez ou reprodução → qual → relatório → enviar? ----
    fun testar(alvo: Alvo, aviso: String) {
        val act = generateSequence(ctx) { (it as? android.content.ContextWrapper)?.baseContext }.firstOrNull { it is android.app.Activity } as? android.app.Activity
        if (act == null) bot("Não consegui controlar o app agora. Tente de novo.", humor = HUMOR_ERRO)
        else if (Diagnostico.rodando) bot("Já estou fazendo um teste: ${Diagnostico.estado}", humor = HUMOR_PENSANDO)
        else { bot("$aviso Não aperte nada; Voltar cancela.", humor = HUMOR_PENSANDO); Diagnostico.iniciar(st, act, alvo) }
    }
    fun roteiro() = pergunta("Quer que eu teste o aplicativo completo ou uma aba específica?", listOf(
        "Aplicativo completo" to { testar(Alvo.Tudo, "Vou andar sozinha por todas as abas medindo a fluidez, tocar um canal, um filme e uma rádio favorita, e ler os erros de som e vídeo. Leva uns 3 minutos.") },
        "Aba específica" to {
            pergunta("O que eu testo: a fluidez (travamentos ao navegar) ou a reprodução (vídeo e som)?", listOf(
                "Fluidez" to { pergunta("Qual aba eu testo?", ABAS_TESTE.map { (id, nome) -> nome to { testar(Alvo.Fluidez(id, nome), when (id) {
                    "aovivo" -> "Vou andar pelos blocos de cima para os lados e descer e subir pelos canais."
                    "config" -> "Vou entrar e voltar de cada opção, da primeira à última, descendo e subindo a lista inteira entre uma e outra. Leva alguns minutos."
                    "radio" -> "Vou andar pela aba Rádio, para os lados, para baixo e para cima."
                    else -> "Vou passar por todos os blocos de $nome, indo e voltando para os lados, para baixo e para cima. Pode levar alguns minutos."
                }) } }) },
                "Reprodução" to { pergunta("O que eu toco?", REPRODUCAO_TESTE.map { (id, nome) -> nome to { testar(Alvo.Reproducao(id, nome), if (id == "radio") "Vou tocar sua primeira rádio favorita por alguns segundos." else "Vou tocar por uns 16 segundos e conferir vídeo, som e paradas.") } }) },
            ))
        },
    ))
    fun enviarRelatorio(texto: String) {
        if (texto in Conversa.enviados) { bot("Este relatório já está no diagnóstico."); return }
        bot("Enviando o relatório…", humor = HUMOR_PENSANDO)
        Reporter.mandar(ctx.applicationContext, "diagnostico", texto) { ok ->
            if (ok) { Conversa.enviados.add(texto); bot("Pronto: o relatório está no diagnóstico do painel, sem endereços nem senhas.", humor = HUMOR_OK) }
            else pergunta("Não consegui enviar agora. Confira a internet. Tento de novo?", listOf("Tentar de novo" to { enviarRelatorio(texto) }, "Deixar para depois" to { bot("Tudo bem. O relatório continua aqui na conversa.") }), HUMOR_ERRO)
        }
    }
    // relatório novo pronto: entra na conversa e pergunta se pode enviar (nada é enviado sem a confirmação)
    LaunchedEffect(Diagnostico.versao) {
        if (Diagnostico.versao != Conversa.vistos) { Conversa.vistos = Diagnostico.versao
            val texto = Diagnostico.relatorio
            bot(texto, humor = if (Diagnostico.problemas == 0) HUMOR_OK else HUMOR_ERRO)
            pergunta("Posso enviar este relatório para o diagnóstico?", listOf(
                "Sim, enviar" to { enviarRelatorio(texto) },
                "Não enviar" to { bot("Certo, não enviei nada. O relatório continua aqui na conversa.") },
                "Não enviar e testar outra coisa" to { roteiro() },
            ), if (Diagnostico.problemas == 0) HUMOR_OK else HUMOR_ERRO) }
    }
    val quick: List<Pair<String, () -> Unit>> = listOf(
        "Testar o aplicativo" to { me("Testar o aplicativo"); roteiro() },
        "Limpar o cache do app" to {
            me("Limpar o cache do app"); bot("Limpando imagens e arquivos temporários…", humor = HUMOR_PENSANDO)
            Thread {
                val mb = limparCache(ctx)
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    bot("Pronto: liberei %.1f MB. Capas e imagens voltam a ser baixadas aos poucos; suas listas, favoritos e configurações continuam iguais.".format(mb), humor = HUMOR_OK)
                }
            }.start()
        },
        "Por que o canal está travando?" to {
            me("Por que o canal está travando?"); bot("Verificando a conexão e o último vídeo…", humor = HUMOR_PENSANDO)
            val info = netInfo(ctx).toMap()
            quickSpeed { m, err ->
                val tips = ArrayList<String>()
                if (info["Internet"] != "Funcionando") tips.add("• A TV está sem acesso confirmado à internet (${info["Conexão"]}). Confira o roteador.")
                if (m == null) tips.add("• Não consegui medir a velocidade: $err.") else tips.add("• Velocidade agora: %.1f Mbps, %s.".format(m, speedVerdict(m)))
                if (PlayerDiag.lastError.isNotBlank()) tips.add("• Último erro em \"${PlayerDiag.lastTitle}\": ${PlayerDiag.lastError}")
                if (PlayerDiag.rebuffers > 2) tips.add("• O último vídeo parou para carregar ${PlayerDiag.rebuffers} vezes: sinal do servidor da lista ou da internet oscilando.")
                if (PP.proxyType != "off") tips.add("• O proxy está ligado; ele pode deixar tudo mais lento.")
                val weak = m != null && m < 8
                if (weak) tips.add("Sugestão: qualidade máxima 720p e cache de 3.000 ms seguram melhor o vídeo nessa internet.")
                else tips.add("Se só um canal trava e a internet está boa, o problema costuma ser o servidor da lista. O app tenta de novo sozinho depois de 30 s.")
                val deuErro = info["Internet"] != "Funcionando" || m == null || weak || PlayerDiag.lastError.isNotBlank() || PlayerDiag.rebuffers > 2
                bot(tips.joinToString("\n"), if (weak) listOf("Aplicar 720p + cache 3.000 ms" to { PP.quality = "720"; PP.cacheMs = 3000; bot("Pronto: qualidade até 720p e cache de 3.000 ms. Vale para o próximo vídeo.", humor = HUMOR_OK) }) else emptyList(),
                    humor = if (deuErro) HUMOR_ERRO else HUMOR_OK)
            }
        },
        "Testar minha internet" to {
            me("Testar minha internet"); bot("Baixando um arquivo de teste por alguns segundos…", humor = HUMOR_PENSANDO)
            quickSpeed { m, err -> bot(if (m == null) "Não consegui testar: $err." else "Download: %.1f Mbps. A internet está %s.".format(m, speedVerdict(m)),
                humor = if (m == null || m < 5) HUMOR_ERRO else HUMOR_OK) }
        },
        // notas do simulador (27/11): buscar atualização e apagar um filme baixado escolhendo qual
        "Buscar atualização automática" to {
            me("Buscar atualização automática"); bot("Procurando versão nova…", humor = HUMOR_PENSANDO)
            val local = Updater.currentVersion(ctx)
            Updater.check(ctx) { r ->
                st.update = r
                val auto = "A busca automática está ligada: o app confere sempre que é aberto e, quando há versão nova, baixa e instala ao confirmar."
                when (r.status) {
                    "new" -> { if (r.apkUrl != null && !BuildConfig.TESTE) st.updAsk = true; bot("Achei a versão ${r.remote} (você está na $local). Já abri o aviso para atualizar.\n$auto", humor = HUMOR_OK) }
                    "same" -> bot("Você já está na versão mais nova ($local).\n$auto", humor = HUMOR_OK)
                    else -> bot("Não consegui procurar agora. Confira a internet e tente de novo; o app também tenta sozinho na próxima vez que abrir.", humor = HUMOR_ERRO)
                }
            }
        },
        // pedido de 21/12: puxar já a mudança de servidor/listas feita no painel, sem ir em Configurações
        "Atualizar sistema de IPTV" to {
            me("Atualizar sistema de IPTV"); bot("Buscando suas listas e o servidor no painel…", humor = HUMOR_PENSANDO)
            Conta.atualizar {
                scope.launch {
                    Catalog.refresh(ctx)                                  // se o painel já iniciou a recarga, este pedido só espera
                    var t = 0
                    while (Catalog.loading && t < 120) { kotlinx.coroutines.delay(500); t++ }
                    bot("Pronto. ${Catalog.status}", humor = HUMOR_OK)
                }
            }
        },
        "Apagar filme baixado" to {
            me("Apagar filme baixado")
            val prontos = Baixados.lista.filter { !it.ativo }
            if (prontos.isEmpty()) bot("Não há filmes baixados neste aparelho.")
            else bot("Você tem ${prontos.size} ${if (prontos.size > 1) "filmes baixados" else "filme baixado"} (${Baixados.gb(prontos.sumOf { it.tamanho })}). Qual devo apagar?",
                prontos.map { item -> "${item.titulo} · ${Baixados.gb(item.tamanho)}" to {
                    val gb = Baixados.gb(item.tamanho); me("Apagar ${item.titulo}"); Baixados.apagar(item)
                    val resto = Baixados.lista.filter { !it.ativo }
                    bot("Apaguei \"${item.titulo}\" e liberei $gb. " + if (resto.isEmpty()) "Não há mais filmes baixados." else "Ainda ${if (resto.size > 1) "restam" else "resta"} ${resto.size} (${Baixados.gb(resto.sumOf { it.tamanho })}).", humor = HUMOR_OK)
                } })
        },
        "Quais canais estão fora do ar?" to {
            me("Quais canais estão fora do ar?")
            if (Catalog.items.none { it.kind == LIVE }) bot("Ainda não há canais ao vivo carregados. Adicione sua lista em Configurações › Listas e formatos.")
            else { OfflineScan.start(); bot("Comecei a testar os canais (8 de cada vez). Você pode acompanhar em Configurações › Canais fora do ar. No último teste, ${PP.offline.size} estavam sem sinal.",
                listOf("Esconder os que estão fora do ar" to { PP.offlineMode = "ocultar"; Catalog.rev++; bot("Pronto: os canais sem sinal ficam escondidos.", humor = HUMOR_OK) })) }
        },
        "Como adiciono minha lista IPTV?" to {
            me("Como adiciono minha lista IPTV?")
            bot("1. Vá em Configurações › Listas e formatos.\n2. O jeito mais fácil: abra no celular o endereço da caixa roxa \"Enviar pelo celular\" (mesmo Wi-Fi da TV) e cole o link da lista.\n3. Ou aperte \"+ Adicionar lista\" e digite o link no teclado da TV.\nSe for uma conta Xtream (servidor, usuário e senha), use Configurações › Contas IPTV.",
                listOf("Abrir Listas e formatos" to { st.cfgSel = "listas"; st.page = "config" }))
        },
        "Melhorar a imagem para futebol" to {
            me("Melhorar a imagem para futebol")
            PP.preset = "esporte"; PP.aiSharp = true; if (PP.aiUp == "off") PP.aiUp = "auto"; PP.matchHz = true
            bot(humor = HUMOR_OK, t = "Feito: modo de imagem Esporte (mais cor e contraste), nitidez Forte, IA de imagem ligada e a tela na mesma frequência do jogo (movimento mais liso). Para voltar, use o botão Imagem durante o vídeo.")
        },
        "O som está atrasado ou adiantado" to {
            me("O som está atrasado ou adiantado")
            bot("Durante o vídeo, aperte ▼ para ver os botões e abra \"⏱ Sincronia\". Use + para atrasar o som e − para adiantar, de 50 em 50 ms, até a boca bater com a fala. O ajuste fica salvo. Agora está em ${PP.avMs} ms.")
        },
        "Como está a IA de imagem neste aparelho?" to {
            me("Como está a IA de imagem neste aparelho?")
            val r = GpuProbe.result
            bot(if (r == null) "O diagnóstico ainda não rodou. Abra Configurações › IA de imagem e aperte \"Testar o aparelho de novo\"."
                else listOf("Placa de vídeo: ${r.gpu}", "Reconstruir 1080p: " + (if (r.ms1080 < 99f) "%.1f ms por quadro".format(r.ms1080) else "não suportado"), "Reconstruir 1440p: " + (if (r.ms1440 < 99f) "%.1f ms por quadro".format(r.ms1440) else "não suportado"),
                    "IA no chip da TV: " + if (ImageAi.hwAi) "sim" else "não", "Painel: " + if (ImageAi.panelHva()) "HVA (VA)" else "outro",
                    "IA de imagem: " + (if (PP.aiUp == "off") "desligada" else "ligada em filmes e séries (estilo ${COLOR_STYLES[PP.colorStyle]})")).joinToString("\n"))
        },
    )

    fun falar(f: java.io.File?) { iaVideo = if (IA_ANIMADA) f?.let { it to false } else null }
    fun esperar() { iaVideo = if (IA_ANIMADA) IaBase.video(ctx, IaBase.expressoes["neutra"])?.let { it to true } else null }
    /** Pergunta com as palavras da pessoa: entende pela base aprovada no Studio, faz a ação e responde. */
    fun perguntarIa(frase: String) {
        if (frase.isBlank()) return
        me(frase)
        if (Entender.pedeTeste(frase)) { roteiro(); return }
        val e = IaBase.entender(frase)
        if (e == null) { falar(IaBase.videoDe(ctx, null, "resposta")); bot(IaBase.naoEntendi); return }
        val vence = try { java.time.LocalDate.parse(Conta.vence).let { "%02d/%02d/%d".format(it.dayOfMonth, it.monthValue, it.year) } } catch (x: Throwable) { Conta.vence.ifBlank { "a data do seu plano (veja em Conta)" } }
        val vars = mutableMapOf("nome" to Conta.nome.ifBlank { Conta.usuario }.ifBlank { "tudo bem" }, "vencimento" to vence, "internet" to "")
        fun responder(extra: String = "", humor: Int = HUMOR_OK, acoes: List<Pair<String, () -> Unit>> = emptyList()) {
            falar(IaBase.videoDe(ctx, e, "resposta", "sorrindo")); bot(IaBase.preencher(e.resposta, vars) + extra, acoes, humor)
        }
        fun agindo() { falar(IaBase.videoDe(ctx, e, "acao", "pensando")); if (e.falaAcao.isNotBlank()) bot(e.falaAcao, humor = HUMOR_PENSANDO) }
        when (e.acao) {
            "teste_internet" -> { agindo(); quickSpeed { m, err ->
                vars["internet"] = if (m == null) "sem medida agora ($err)" else "%.1f Mb/s".format(m)
                responder(if (e.resposta.contains("{internet}")) "" else "\nSua internet agora: ${vars["internet"]}.", if (m == null || m < 5) HUMOR_ERRO else HUMOR_OK)
            } }
            "reiniciar_canal" -> { agindo(); responder(humor = HUMOR_PENSANDO); quick.firstOrNull { it.first.startsWith("Por que o canal") }?.second?.invoke() }
            "som_pcm" -> { agindo(); PP.audioMode = "pcm"; responder(" Vale a partir do próximo vídeo.") }
            "legenda" -> { agindo(); if (PP.subFonte == "off") PP.subFonte = "video"; responder() }
            "imagem" -> { agindo(); PP.aiSharp = true; if (PP.aiUp == "off") PP.aiUp = "auto"; PP.matchHz = true
                responder(acoes = listOf("Abrir opções de imagem" to { st.cfgSel = "video"; st.page = "config" })) }
            "abrir_tela" -> {
                val (pg, cfg) = when (e.tela) {
                    "config_contas" -> "config" to "conta"; "config_iptv" -> "config" to "contas"; "config_aparencia" -> "config" to "tema"
                    "config_player" -> "config" to "video"; "config_sistema" -> "config" to "update"; "radio_tocando" -> "radio" to ""
                    "youtube" -> "streaming" to ""; else -> "" to ""
                }
                responder(acoes = if (pg.isEmpty()) emptyList() else listOf("Abrir agora" to { if (cfg.isNotEmpty()) st.cfgSel = cfg; st.page = pg }))
            }
            "suporte" -> { Reporter.evento(ctx, "assistente", "pedido de suporte pela assistente: $frase", null); responder() }
            else -> responder()
        }
    }

    val chat: @Composable (Modifier) -> Unit = { mod ->
        LazyColumn(
            mod.clip(RoundedCornerShape(16.dp)).vidro(RoundedCornerShape(16.dp), tom = C.panel.copy(alpha = .84f), borda = C.a1.copy(alpha = .5f)),
            state = list, contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(msgs) { m ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = if (m.me) Arrangement.End else Arrangement.Start) {
                    Column(Modifier.fillMaxWidth(if (m.me) .8f else .95f).clip(RoundedCornerShape(14.dp)).background(if (m.me) C.a1.copy(alpha = .25f) else C.panel2).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        T(m.text, 13, C.fg, if (m.me) FontWeight.SemiBold else FontWeight.Medium, lineHeight = 19)
                        Opcoes(m, locked, focar = !compact && m === msgs.lastOrNull())
                    }
                }
            }
        }
    }
    if (compact) {
        Box(Modifier.fillMaxSize()) {
        FundoAssistente()
        Column(Modifier.fillMaxSize().padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            FieldRow(st, "Pergunte com suas palavras", "", locked, hint = "ex.: o canal está travando") { perguntarIa(it) }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) { quick.forEach { (q, run) -> Btn(q, locked = locked) { run() } } }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                chat(Modifier.fillMaxSize())
                Box(Modifier.align(Alignment.BottomEnd).padding(8.dp)) {
                    val v = if (IA_ANIMADA) iaVideo else null
                    if (v != null) AvatarVideo(v.first, 80.dp, 110.dp, v.second, onFim = { esperar() }, onFalha = { iaVideo = null })
                    else if (IA_ANIMADA) AvatarIA(110.dp, conversando, respostas, humor)
                }
            }
        }
        }
        return
    }
    Box(Modifier.fillMaxSize()) {
    FundoAssistente()
    Row(Modifier.fillMaxSize().padding(start = 28.dp, end = 28.dp, top = 56.dp, bottom = 18.dp), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
        Column(Modifier.width(280.dp).verticalScroll(rememberScrollState()).focusGroup(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            T("Assistente", 26, C.fg, FontWeight.ExtraBold)
            T("Diagnóstico e ajuda feitos aqui no aparelho.", 12, C.muted, lineHeight = 16)
            Spacer(Modifier.height(4.dp))
            FieldRow(st, "Pergunte com suas palavras", "", locked, hint = "ex.: o canal está travando") { perguntarIa(it) }
            quick.first().let { (q, run) -> Btn(q, locked = locked, primary = true, comeco = true) { run() } }
            IaBase.rev.let { }
            IaBase.entradas.forEach { e -> e.perguntas.firstOrNull()?.let { p -> Btn(e.titulo.ifBlank { p }, locked = locked) { perguntarIa(p) } } }
            Spacer(Modifier.height(4.dp))
            quick.drop(1).forEach { (q, run) -> Btn(q, locked = locked) { run() } }
        }
        // caixa da conversa com a assistente dentro, à esquerda, sobre uma luz de chão
        Row(
            Modifier.weight(1f).fillMaxSize().clip(RoundedCornerShape(16.dp)).vidro(RoundedCornerShape(16.dp), tom = C.panel.copy(alpha = .84f), borda = C.a1.copy(alpha = .5f))
        ) {
            // sem o rosto animado, a conversa ocupa a caixa inteira (antes sobrava um vão vazio de 170 dp à esquerda)
            if (IA_ANIMADA) Box(Modifier.width(170.dp).fillMaxHeight().padding(bottom = 12.dp), contentAlignment = Alignment.BottomCenter) {
                Box(Modifier.width(150.dp).height(22.dp).clip(androidx.compose.foundation.shape.CircleShape)
                    .background(androidx.compose.ui.graphics.Brush.radialGradient(listOf(Color(0x997FC8FF), Color.Transparent))))
                Box(Modifier.padding(bottom = 8.dp)) {
                    val v = if (IA_ANIMADA) iaVideo else null
                    if (v != null) AvatarVideo(v.first, 160.dp, 230.dp, v.second, onFim = { esperar() }, onFalha = { iaVideo = null })
                    else if (IA_ANIMADA) AvatarIA(230.dp, conversando, respostas, humor)
                }
            }
            LazyColumn(
                Modifier.weight(1f).fillMaxSize(),
                state = list, contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(msgs) { m ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = if (m.me) Arrangement.End else Arrangement.Start) {
                        Column(Modifier.widthIn(max = if (m.me) 300.dp else 440.dp).clip(RoundedCornerShape(14.dp)).background(if (m.me) C.a1.copy(alpha = .25f) else C.panel2).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            T(m.text, 13, C.fg, if (m.me) FontWeight.SemiBold else FontWeight.Medium, lineHeight = 19)
                            Opcoes(m, locked, focar = !compact && m === msgs.lastOrNull())
                        }
                    }
                }
            }
        }
    }
    }
}


/** Cenário da assistente (imagem do usuário) com véu escuro à direita, onde fica a conversa, para o texto ficar legível. */
@Composable
private fun FundoAssistente() {
    Box(Modifier.fillMaxSize()) {
        androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(R.drawable.ia_fundo), null, Modifier.fillMaxSize(),
            contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(androidx.compose.ui.graphics.Brush.horizontalGradient(
            0f to Color(0x55050816), .3f to Color(0x77050816), 1f to Color(0xC8050816))))
    }
}
