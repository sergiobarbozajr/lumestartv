package com.lumestar.tv

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.media.audiofx.DynamicsProcessing
import android.os.Build
import android.view.Gravity
import android.view.TextureView
import android.view.SurfaceView
import android.view.View
import android.widget.FrameLayout
import android.view.KeyEvent as AKey
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.nativeKeyCode
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.clickable
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C as MC
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.source.MergingMediaSource
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.ui.CaptionStyleCompat
import androidx.media3.ui.SubtitleView
import kotlinx.coroutines.delay
import okhttp3.Credentials
import okhttp3.OkHttpClient
import java.util.Locale
import java.util.concurrent.TimeUnit

/** O que tocar: canal ao vivo, filme, episódio ou transmissão de rede. */
class PlayReq(val id: String, val title: String, val url: String, val live: Boolean, val start: Long, val group: String, val ext: String = "", val cacheMs: Int = -1, val teste: Boolean = false)

private fun fmt(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0); val h = s / 3600; val m = s % 3600 / 60; val x = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, x) else "%d:%02d".format(m, x)
}

private const val UA_APP = "LumeStarTV/0.3 (Linux; Android) ExoPlayerLib/1.3.1"
private const val UA_VLC = "VLC/3.0.20 LibVLC/3.0.20"

val PRESETS = linkedMapOf("padrao" to "Padrão", "vivido" to "Vívido", "cinema" to "Cinema", "esporte" to "Esporte", "noturno" to "Noturno", "pers" to "Personalizado")
private val PRESET_V = mapOf("padrao" to intArrayOf(0, 0, 0), "vivido" to intArrayOf(5, 15, 25), "cinema" to intArrayOf(-5, 10, -8), "esporte" to intArrayOf(5, 10, 15), "noturno" to intArrayOf(-15, -5, -10))
val ENHANCE = linkedMapOf("off" to "Desligado", "auto" to "Auto", "baixa" to "Baixo", "media" to "Médio", "alta" to "Alto", "ultra" to "Ultra")
val AUDIO_AI = linkedMapOf("off" to "Desligado", "auto" to "Automático", "dialogo" to "Diálogos nítidos", "cinema" to "Cinema", "noturno" to "Modo noturno")
val EQS = linkedMapOf("padrao" to "Padrão", "voz" to "Voz", "filme" to "Filme", "musica" to "Música", "esporte" to "Esporte", "noturno" to "Noturno")
val FITS = listOf("Original", "Preencher (sem faixas)", "Zoom 120%")
val PANELS = linkedMapOf("auto" to "Automático", "hva" to "HVA / VA (TCL)", "outro" to "IPS / OLED / outro")
val AI_UP = linkedMapOf("auto" to "Ligada", "off" to "Desligada")
val COLOR_STYLES = linkedMapOf("fiel" to "Fiel à realidade", "vivido" to "Vívido", "cinema" to "Cinema")
val ONOFF = linkedMapOf("1" to "Ligada", "0" to "Desligada")
val QUALITY = linkedMapOf("auto" to "Automática", "480" to "480p", "720" to "720p", "1080" to "1080p", "2160" to "2160p")

/** Filtro de cor do vídeo: modo de imagem + brilho, contraste e cor + realce. */
fun videoMatrix(): ColorMatrix {
    val p = PRESET_V[PP.preset]
    val lvl = when (PP.enhance) { "off" -> 0; "baixa" -> 1; "media", "auto" -> 2; "alta" -> 3; "ultra" -> 4; else -> 2 }
    val b = (p?.get(0) ?: PP.bright) + lvl
    val c = (p?.get(1) ?: PP.contrast) + lvl * 2.5f
    val s = (p?.get(2) ?: PP.sat) + lvl * 5
    val m = ColorMatrix(); m.setSaturation(1 + s / 100f)
    val k = 1 + c / 100f; val t = (1 - k) * 128f + b * 2.55f
    m.postConcat(ColorMatrix(floatArrayOf(k, 0f, 0f, 0f, t, 0f, k, 0f, 0f, t, 0f, 0f, k, 0f, t, 0f, 0f, 0f, 1f, 0f)))
    return m
}

/** Nivelador de volume do Android (comerciais e explosões). Voz e equalizador são feitos no app: ver Voz.kt. */
class AudioFx(session: Int) {
    private val dp: DynamicsProcessing? = if (Build.VERSION.SDK_INT >= 28) try {
        val cfg = DynamicsProcessing.Config.Builder(DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2, false, 0, false, 0, false, 0, true).build()
        DynamicsProcessing(0, session, cfg)
    } catch (e: Throwable) { null } else null

    fun apply() {
        if (Build.VERSION.SDK_INT >= 28) dp?.let { d ->
            try {
                val night = PP.audioAi == "noturno"
                val on = night || PP.level || PP.audioAi == "auto"
                d.setLimiterAllChannelsTo(DynamicsProcessing.Limiter(true, on, 0, 1f, 60f, if (night) 20f else 10f, if (night) -24f else -12f, if (night) 10f else 6f))
                d.enabled = on
            } catch (e2: Throwable) {}
        }
    }

    fun release() { try { dp?.release() } catch (e: Throwable) {} }
}

private val SOMBRA_PAINEL = androidx.compose.ui.graphics.Shadow(Color(0xE6000000), androidx.compose.ui.geometry.Offset(0f, 1f), 4f)

class TrackOpt(val label: String, val group: Tracks.Group, val index: Int, val selected: Boolean)

private fun langName(code: String?): String = if (code.isNullOrBlank() || code == "und") "" else Locale(code).getDisplayLanguage(Locale("pt", "BR")).replaceFirstChar { it.uppercase() }

@OptIn(UnstableApi::class)
private fun tracksOf(t: Tracks, type: Int): List<TrackOpt> {
    val out = ArrayList<TrackOpt>()
    for (g in t.groups) if (g.type == type) for (i in 0 until g.length) {
        if (!g.isTrackSupported(i)) continue
        val f = g.getTrackFormat(i)
        val parts = listOf(f.label ?: "", langName(f.language), if (type == MC.TRACK_TYPE_AUDIO && f.channelCount > 0) (if (f.channelCount >= 6) "5.1" else if (f.channelCount == 2) "Estéreo" else "${f.channelCount} canais") else "").filter { it.isNotBlank() }.distinct()
        out.add(TrackOpt(parts.joinToString(" · ").ifBlank { "Faixa ${out.size + 1}" }, g, i, g.isTrackSelected(i)))
    }
    return out
}

/** Erro vindo do renderizador de som (formato de áudio): não é culpa da saída de vídeo. */
@OptIn(UnstableApi::class)
private fun erroDoSom(e: PlaybackException): Boolean =
    (e as? androidx.media3.exoplayer.ExoPlaybackException)?.let {
        it.type == androidx.media3.exoplayer.ExoPlaybackException.TYPE_RENDERER && MimeTypes.isAudio(it.rendererFormat?.sampleMimeType)
    } == true

/** O decodificador recebeu um formato que o próprio aparelho já dizia não aguentar (ex.: H.264 High 4:4:4, avc1.F4…, com
 *  NO_EXCEEDS_CAPABILITIES no realme RMX5107): a culpa é do arquivo, não do vídeo direto; o clássico usa o mesmo decodificador. */
@OptIn(UnstableApi::class)
private fun formatoAlemDaTv(e: PlaybackException): Boolean =
    (e as? androidx.media3.exoplayer.ExoPlaybackException)?.let {
        it.type == androidx.media3.exoplayer.ExoPlaybackException.TYPE_RENDERER && it.rendererFormat != null && it.rendererFormatSupport != MC.FORMAT_HANDLED
    } == true

/** Erro do decodificador cujo formato é de áudio (o som já estava sendo decodificado no app: trocar para PCM não muda nada). */
private fun audioFalhaDecoder(e: PlaybackException): Boolean = e.errorCode in 4001..4003 && erroDoSom(e)

@OptIn(UnstableApi::class)
private class Engine(ctx: android.content.Context, cacheMs: Int, live: Boolean = false) {
    val ok: OkHttpDataSource.Factory
    val ds: DefaultDataSource.Factory
    val msf: DefaultMediaSourceFactory
    val player: ExoPlayer
    val avDelay = AvDelay()
    val som = SomProcessador()
    /** Este reprodutor foi aberto já decodificando o Dolby no app, para o ajuste de voz/equalizador valer. */
    val decodificaTudo = !PP.somPcm() && ajustePedido()
    init {
        val b = OkHttpClient.Builder().semConexaoRepetida().proxy(PP.proxy()).followRedirects(true).followSslRedirects(true)
            .connectTimeout(15, TimeUnit.SECONDS).readTimeout(30, TimeUnit.SECONDS)
        if (PP.proxyType == "http" && PP.proxyUser.isNotBlank()) {
            val cred = Credentials.basic(PP.proxyUser, PP.proxyPass)
            b.proxyAuthenticator { _, resp -> resp.request.newBuilder().header("Proxy-Authorization", cred).build() }
        }
        ok = OkHttpDataSource.Factory(b.build()).setUserAgent(UA_APP)
        ds = DefaultDataSource.Factory(ctx, ok)
        // mais paciência com servidores instáveis: cada pedaço de vídeo tenta de novo até 6 vezes antes de dar erro
        msf = DefaultMediaSourceFactory(FonteComBaixados(ds)).setLoadErrorHandlingPolicy(androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy(6))
        val cache = cacheMs.coerceIn(300, 10000)
        // ao vivo começa com metade do pedaço carregado (troca de canal mais rápida); filme e série seguem o configurado
        val inicio = if (live) maxOf(300, cache / 2) else cache
        val load = DefaultLoadControl.Builder().setBufferDurationsMs(maxOf(15000, cache * 3), 50000, inicio, maxOf(1000, cache * 2)).build()
        val rf = object : DefaultRenderersFactory(ctx) {
            override fun buildAudioSink(context: android.content.Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): androidx.media3.exoplayer.audio.AudioSink? =
                // PP.somPcm(): esta TV já falhou ao mandar o som "direto" (AC3/E-AC3 pelo sistema, comum em TCL/Realtek):
                // usa só PCM (o som é decodificado no app). Sem contexto o Builder respeita setAudioCapabilities.
                (if (PP.somPcm()) @Suppress("DEPRECATION") androidx.media3.exoplayer.audio.DefaultAudioSink.Builder()
                    .setAudioCapabilities(androidx.media3.exoplayer.audio.AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
                else (if (decodificaTudo) capacidadesParaAjuste(androidx.media3.exoplayer.audio.AudioCapabilities.getCapabilities(context), ::aparelhoDecodifica) else null)
                    ?.let { @Suppress("DEPRECATION") androidx.media3.exoplayer.audio.DefaultAudioSink.Builder().setAudioCapabilities(it) }
                    ?: androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(context))
                    .setEnableFloatOutput(enableFloatOutput)
                    .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                    .setAudioProcessors(arrayOf<androidx.media3.common.audio.AudioProcessor>(som, avDelay))
                    .build()
        }
        avDelay.targetMs = PP.avMs; som.ajuste = ajusteAtual()
        player = ExoPlayer.Builder(ctx, rf).setMediaSourceFactory(msf).setLoadControl(load).also { b -> if (PP.fullQuality) b.setBandwidthMeter(Bandwidth.get(ctx)) }.build()
        applyQuality()
        // diagnóstico: guarda formatos, decodificadores e erros de som/vídeo do vídeo atual (Assistente IA › Diagnóstico completo)
        player.addAnalyticsListener(object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            private fun fmt(f: androidx.media3.common.Format) = listOfNotNull(f.sampleMimeType ?: f.containerMimeType, f.codecs,
                if (f.channelCount > 0) "${f.channelCount} canais" else null, if (f.sampleRate > 0) "${f.sampleRate} Hz" else null,
                if (f.height > 0) "${f.width}x${f.height}" else null).joinToString(" · ")
            override fun onAudioInputFormatChanged(t: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, f: androidx.media3.common.Format, r: androidx.media3.exoplayer.DecoderReuseEvaluation?) { PlayerDiag.somFormato = fmt(f) }
            override fun onVideoInputFormatChanged(t: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, f: androidx.media3.common.Format, r: androidx.media3.exoplayer.DecoderReuseEvaluation?) { PlayerDiag.videoFormato = fmt(f) }
            override fun onAudioDecoderInitialized(t: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, nome: String, a: Long, b: Long) { PlayerDiag.somDecoder = nome }
            override fun onVideoDecoderInitialized(t: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, nome: String, a: Long, b: Long) { PlayerDiag.videoDecoder = nome }
            override fun onAudioSinkError(t: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, e: Exception) { PlayerDiag.somErros = (PlayerDiag.somErros + "\nsaída de som: " + PlayerDiag.causas(e)).takeLast(1500) }
            override fun onAudioCodecError(t: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, e: Exception) { PlayerDiag.somErros = (PlayerDiag.somErros + "\ndecodificador de som: " + PlayerDiag.causas(e)).takeLast(1500) }
            override fun onAudioUnderrun(t: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, b: Int, ms: Long, e: Long) { PlayerDiag.falhasDeSom++ }
            override fun onDroppedVideoFrames(t: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, n: Int, ms: Long) { PlayerDiag.perdidos += n }
            override fun onPlayerError(t: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, e: androidx.media3.common.PlaybackException) { PlayerDiag.erroCompleto = "${e.errorCodeName}: " + PlayerDiag.causas(e) }
        })
    }

    fun applyQuality() {
        val p = player.trackSelectionParameters.buildUpon()
        when (PP.quality) {
            "480" -> p.setMaxVideoSize(854, 480); "720" -> p.setMaxVideoSize(1280, 720)
            "1080" -> p.setMaxVideoSize(1920, 1080); "2160" -> p.setMaxVideoSize(3840, 2160)
            else -> p.clearVideoSizeConstraints()
        }
        player.trackSelectionParameters = p.build()
    }

    /** Liga quando um endereço sem ".m3u8" se revela uma lista HLS (comum em canais ao vivo). */
    var forcarHls = false

    fun item(url: String, subUrl: String?): MediaItem {
        val low = url.lowercase()
        val b = MediaItem.Builder().setUri(url)
        when {
            forcarHls -> b.setMimeType(MimeTypes.APPLICATION_M3U8)
            low.contains(".m3u8") -> b.setMimeType(MimeTypes.APPLICATION_M3U8)
            low.contains(".mpd") -> b.setMimeType(MimeTypes.APPLICATION_MPD)
        }
        if (!subUrl.isNullOrBlank()) {
            val mime = if (subUrl.lowercase().contains(".vtt")) MimeTypes.TEXT_VTT else if (subUrl.lowercase().contains(".ass") || subUrl.lowercase().contains(".ssa")) MimeTypes.TEXT_SSA else MimeTypes.APPLICATION_SUBRIP
            b.setSubtitleConfigurations(listOf(MediaItem.SubtitleConfiguration.Builder(android.net.Uri.parse(subUrl)).setMimeType(mime).setLanguage("pt").setLabel("Legenda carregada").setSelectionFlags(MC.SELECTION_FLAG_DEFAULT).build()))
        }
        return b.build()
    }

    private var ultimo = ""
    private var comCabecalho = false
    fun load(url: String, subUrl: String?, audioUrl: String?, startMs: Long) {
        if (url != ultimo) { forcarHls = false; ultimo = url }
        // cabeçalhos próprios do canal (url|User-Agent=...&Referer=...): valem só para este vídeo
        val e = Cabecalhos.separa(url)
        if (e.cab.isNotEmpty()) {
            e.userAgent?.let { ok.setUserAgent(it) }
            ok.setDefaultRequestProperties(e.outros)
            comCabecalho = true
        } else if (comCabecalho) {
            ok.setDefaultRequestProperties(emptyMap()); ok.setUserAgent(UA_APP); comCabecalho = false
        }
        val main = msf.createMediaSource(item(e.url, subUrl))
        val src = if (!audioUrl.isNullOrBlank()) MergingMediaSource(main, ProgressiveMediaSource.Factory(ds).createMediaSource(MediaItem.fromUri(audioUrl))) else main
        player.setMediaSource(src, startMs.coerceAtLeast(0))
        player.prepare()
        player.playWhenReady = true
    }
}

/**
 * Reprodutor completo. O painel (trilho, bloco e barra) some sozinho e volta com qualquer botão ou, no celular, tocando na tela.
 * Escondido: OK também pausa e ◀ ▶ já começam a escolher o momento na barra; ao vivo, ▲ ▼ trocam de canal.
 * Voltar: desiste da escolha na barra, fecha o bloco, esconde o painel e depois sai do vídeo.
 */
@OptIn(UnstableApi::class)
@Composable
fun PlayerScreen(st: AppState, req: PlayReq, touchMode: Boolean = false) {
    val ctx = LocalContext.current
    val eng = remember { Engine(ctx, if (req.cacheMs > 0) req.cacheMs else PP.cacheMs, req.live) }
    val player = eng.player
    var triedVlc by remember { mutableStateOf(false) }
    var url by remember { mutableStateOf(req.url) }
    var subUrl by remember { mutableStateOf<String?>(null) }
    var legBusca by remember { mutableStateOf<List<LegendasOnline.Achada>?>(null) }
    var legAviso by remember { mutableStateOf("") }
    var audioUrl by remember { mutableStateOf<String?>(null) }
    var triedTs by remember { mutableStateOf(false) }
    var rapidas by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    var playing by remember { mutableStateOf(true) }
    var pos by remember { mutableLongStateOf(0L) }
    var dur by remember { mutableLongStateOf(0L) }
    var buffering by remember { mutableStateOf(true) }
    var err by remember { mutableStateOf<String?>(null) }
    var wait by remember { mutableIntStateOf(0) }
    var showUi by remember { mutableStateOf(true) }
    var touch by remember { mutableIntStateOf(0) }
    var panel by remember { mutableStateOf<String?>(null) }
    var alvo by remember { mutableLongStateOf(-1L) }        // momento que está sendo escolhido na barra (-1 = nenhum)
    var alvoId by remember { mutableIntStateOf(0) }
    var dedo by remember { mutableStateOf(false) }          // dedo na tela: o painel não some no meio do gesto
    var attempt by remember { mutableIntStateOf(0) }
    var startAt by remember { mutableLongStateOf(req.start) }
    var vol by remember { mutableFloatStateOf(1f) }
    // conversor nativo: "oferta" = o formato não toca direto; "convertendo" = FFmpeg trabalhando
    var convOferta by remember { mutableStateOf<String?>(null) } // "video" ou "audio"
    var convendo by remember { mutableStateOf(false) }
    var convSeg by remember { mutableIntStateOf(0) }
    val urlOriginal = remember { req.url }
    fun converter() {
        val modo = convOferta ?: return
        convOferta = null; convendo = true; convSeg = 0; err = null; wait = 0
        Conversor.iniciar(ctx, urlOriginal, req.live, modo == "audio",
            progresso = { sgs -> convSeg = sgs },
            pronto = { local -> scope.launch {
                convendo = false; startAt = 0L
                // o "sem som" desligou a trilha de áudio: o arquivo convertido tem som que a TV toca
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(MC.TRACK_TYPE_AUDIO, false).build()
                url = local; attempt++ } },
            erro = { m -> scope.launch { convendo = false; err = m; wait = 0 } })
    }
    DisposableEffect(Unit) { onDispose { Conversor.parar() } }
    var tracks by remember { mutableStateOf(Tracks.EMPTY) }
    var vsize by remember { mutableStateOf(VideoSize.UNKNOWN) }
    var osd by remember { mutableStateOf("") }
    var osdId by remember { mutableIntStateOf(0) }
    var wantPlay by remember { mutableIntStateOf(1) }
    var aiLabel by remember { mutableStateOf("") }
    var tInicio by remember { mutableStateOf(0L) }
    var inicioMs by remember { mutableStateOf(-1L) } // tempo até o 1º quadro na tela
    var faixasAuto by remember { mutableStateOf(PP.faixasAuto) }
    // ampliação manual deste conteúdo (aprendida: volta igual quando ele for aberto de novo; não vale para os outros)
    var ampliar by remember(req.id) { mutableIntStateOf(FaixasAprendidas.ampliar(req.id) ?: 0) }
    var faixasManual by remember(url) { mutableStateOf(FaixasAprendidas.ampliar(req.id) != null) } // o usuário ajustou: o automático para neste vídeo
    var medindo by remember { mutableStateOf(false) }
    var zFaixas by remember(url) { mutableFloatStateOf(1f) }              // ampliação das faixas pretas neste vídeo
    var medida by remember(url) { mutableStateOf<Faixas.Medida?>(null) }
    var semFoto by remember { mutableStateOf(false) }                    // a TV não deixa ver o quadro (modo direto)
    var cmpOn by remember { mutableStateOf(false) }
    // estado da IA de imagem neste vídeo: cap = limite do disjuntor (2 Ultra, 1 Alta, 0 sem reforço)
    val ai = remember { object { var key = ""; var cap = 2; var hadFx = false; var quadro1 = 0; var compare = false; var lost = 0L; var stable = 0; var tier = 0; var outH = 0; var hot = 0; var bestOn = false; var buffered = false; val hist = LongArray(10); var idx = 0 } }
    val rootFocus = remember { FocusRequester() }
    val playFocus = remember { FocusRequester() }
    val panelFocus = remember { FocusRequester() }
    val barraFocus = remember { FocusRequester() }
    val trilho = remember { HashMap<String, FocusRequester>() }
    var querFoco by remember { mutableStateOf<FocusRequester?>(null) }
    val holder = remember { arrayOfNulls<Any>(4) } // [container, textureView, subtitleView, audioFx]
    fun say(m: String) { osd = m; osdId++ }
    fun tv() = holder[1] as? TextureView
    fun vview() = holder[1] as? View
    // vídeo direto (camada de vídeo da TV) ou clássico (dentro da tela do app); muda sozinho se o direto falhar
    var direto by remember { mutableStateOf(VideoOut.direto()) }
    var testeMsg by remember { mutableStateOf("") }
    var testeReserva by remember { mutableIntStateOf(0) }
    fun container() = holder[0] as? FrameLayout
    fun fx() = holder[3] as? AudioFx

    fun save() { if (!req.live) Store.setProgress(req.id, player.currentPosition, player.duration.takeIf { it > 0 } ?: 0L) }

    fun layoutVideo() {
        val c = container() ?: return; val v = vview() ?: return
        val W = c.width.toFloat(); val H = c.height.toFloat()
        if (W <= 0 || H <= 0) return
        val va = if (vsize.width > 0 && vsize.height > 0) vsize.width * vsize.pixelWidthHeightRatio / vsize.height else 16f / 9f
        var w = W; var h = W / va
        if (h > H) { h = H; w = H * va }
        val u = when (PP.fit) { 1 -> maxOf(W / w, H / h); 2 -> 1.2f; else -> 1f }
        // sempre a mesma ampliação nos dois sentidos: corta as bordas, nunca estica a imagem
        val sx = u * zFaixas * (1 + ampliar / 100f); val sy = sx
        // SurfaceView não aceita escala de View: no modo direto o zoom vira tamanho (a moldura corta o excesso)
        val lw = if (v is SurfaceView) (w * sx).toInt() else w.toInt(); val lh = if (v is SurfaceView) (h * sy).toInt() else h.toInt()
        val lp = v.layoutParams as FrameLayout.LayoutParams
        if (lp.width != lw || lp.height != lh) { lp.width = lw; lp.height = lh; lp.gravity = Gravity.CENTER; v.layoutParams = lp }
        if (v is TextureView) { v.scaleX = sx; v.scaleY = sy }
    }

    fun applySubStyle() {
        val sv = holder[2] as? SubtitleView ?: return
        val fg = if (PP.subColor == 1) 0xFFFFE14D.toInt() else 0xFFFFFFFF.toInt()
        val bg = if (PP.subBg == 2) 0xB0000000.toInt() else 0
        val edge = if (PP.subBg == 1) CaptionStyleCompat.EDGE_TYPE_DROP_SHADOW else if (PP.subBg == 0) CaptionStyleCompat.EDGE_TYPE_NONE else CaptionStyleCompat.EDGE_TYPE_NONE
        sv.setStyle(CaptionStyleCompat(fg, bg, 0, edge, 0xFF000000.toInt(), null))
        sv.setFractionalTextSize(when (PP.subSize) { 0 -> .045f; 2 -> .075f; 3 -> .095f; else -> .058f })
    }

    /** IA de imagem (só filmes e séries): nitidez leve + realce de cor por cena, na resolução do vídeo. Ao vivo vai direto. */
    fun sceneTag() = if (!req.live && SceneAi.on && SceneAi.scene.isNotBlank()) " · cena: ${SceneAi.scene}" else ""
    fun applyAi() {
        ImageAi.direto = direto
        val plan = ImageAi.plan(Desempenho.iaAgora, player.videoFormat, ai.cap, ai.compare, req.live)
        // análise de cena (foto do quadro a cada 2 s na linha da tela) só quando a IA de imagem está de fato ligada
        SceneAi.on = !req.live && Desempenho.iaAgora != "off" && ai.cap > 0 && (plan.effects.isNotEmpty() || plan.key == "wait")
        aiLabel = plan.label + sceneTag()
        ai.tier = plan.tier; ai.outH = plan.outH
        // modo direto: brilho/contraste/cor entram como mais um efeito (só filmes e séries; ao vivo segue direto)
        val cm = videoMatrix()
        val comCor = direto && !req.live && plan.key != "wait" && !VideoOut.identidade(cm)
        val key = plan.key + (if (comCor) "|" + cm.array.contentHashCode() else "") + (if (direto) "|d" else "|c")
        if (key == ai.key) return
        ai.key = key
        val fx = plan.effects + (if (comCor) listOf(VideoOut.cor(cm)) else emptyList())
        (vview() as? SurfaceView)?.let { sv ->
            // com efeitos, a placa desenha na resolução de saída da IA (até a do painel); sem efeitos, o decodificador manda direto
            val vh = player.videoFormat?.height ?: 0
            val oh = if (plan.outH > 0) plan.outH else vh
            if (fx.isNotEmpty() && oh > 0) {
                val ar = if (vsize.width > 0 && vsize.height > 0) vsize.width * vsize.pixelWidthHeightRatio / vsize.height else 16f / 9f
                sv.holder.setFixedSize(((oh * ar).toInt() / 2) * 2, oh)
            } else sv.holder.setSizeFromLayout()
        }
        if (fx.isEmpty() && !ai.hadFx) return
        try { player.setVideoEffects(fx); ai.hadFx = fx.isNotEmpty() || ai.hadFx } catch (e: Throwable) { ai.cap = 0; SceneAi.on = false; aiLabel = "" }
    }

    fun applyPicture() {
        if (direto) { ai.key = "-"; applyAi() } // no direto o brilho/contraste/cor vai junto com a IA, na placa
        else tv()?.setLayerPaint(Paint().apply { colorFilter = ColorMatrixColorFilter(videoMatrix()) })
        layoutVideo()
    }

    fun applyAiLabel() { aiLabel = ImageAi.plan(Desempenho.iaAgora, player.videoFormat, ai.cap, ai.compare, req.live).label + sceneTag() }

    fun stepDown(why: String) {
        if (ai.cap <= 0 || ai.tier <= 0) return
        ai.cap = ai.tier - 1; ai.stable = 0; ai.hist.fill(0L); applyAi()
        say(if (ai.cap >= 1) "$why: IA voltou para a resolução do vídeo" else "$why: IA de imagem pausada neste vídeo")
    }

    /** Disjuntor (a cada 1 s): quadros perdidos em 10 s e temperatura do chip; sobe de novo após 60 s estável. */
    fun watchDrops() {
        val dc = player.videoDecoderCounters ?: return
        dc.ensureUpdated()
        val now = dc.droppedBufferCount.toLong() + dc.skippedOutputBufferCount
        val old = ai.hist[ai.idx]; ai.hist[ai.idx] = now; ai.idx = (ai.idx + 1) % ai.hist.size
        ai.lost = if (old in 1..now) now - old else 0L
        if (!player.isPlaying) return
        if (ai.tier > 0 && ai.lost > 24) { stepDown("A TV estava perdendo quadros"); return }
        if (Build.VERSION.SDK_INT >= 29) {
            val pm = ctx.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager
            ai.hot = pm.currentThermalStatus
            if (ai.tier > 0 && ai.hot >= android.os.PowerManager.THERMAL_STATUS_MODERATE) { stepDown("O chip esquentou"); return }
        }
        if (ai.lost <= 2 && ai.hot < 2) ai.stable++ else ai.stable = 0
        if (ai.stable >= 60 && ai.cap < 2 && Desempenho.iaAgora != "off") { ai.cap++; ai.stable = 0; ai.hist.fill(0L); applyAi() }
        // qualidade cheia: pede a melhor versão do vídeo; se a internet engasgar, volta para o automático
        if (PP.fullQuality || (ai.tier == 0 && Desempenho.iaAgora != "off")) {
            if (player.playbackState == Player.STATE_BUFFERING) { ai.buffered = true; if (ai.bestOn) { ai.bestOn = false; player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setForceHighestSupportedBitrate(false).build() } }
            else if (!ai.bestOn && !ai.buffered && (ai.stable >= 20 || (PP.fullQuality && pos < 15000)) && tracks.groups.count { it.type == MC.TRACK_TYPE_VIDEO && it.length > 1 } > 0) {
                ai.bestOn = true; player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setForceHighestSupportedBitrate(true).build()
            }
        }
    }

    /** Frequência da tela igual à do vídeo (24/25/30/50/60 Hz), quando a TV aceita; tira os trancos de movimento. */
    fun matchRate() {
        if (!PP.matchHz || Build.VERSION.SDK_INT < 23) return
        val fps = player.videoFormat?.frameRate ?: return
        if (fps <= 0f) return
        val act = ctx as? android.app.Activity ?: return
        if (Desempenho.celular) { TaxaTela.video(act, fps); return }
        val d = act.windowManager.defaultDisplay; val cur = d.mode
        val best = d.supportedModes.filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight }
            .firstOrNull { m -> val k = m.refreshRate / fps; kotlin.math.abs(k - Math.round(k)) < 0.01f && Math.round(k) in 1..2 } ?: return
        if (best.modeId != cur.modeId) act.window.attributes = act.window.attributes.also { it.preferredDisplayModeId = best.modeId }
    }

    /** Junta 6 quadros em 1,5 s e mede as faixas (Faixas.medir). null = sem imagem para medir. */
    suspend fun coletarFaixas(): Faixas.Medida? {
        val q = ArrayList<android.graphics.Bitmap>()
        repeat(6) { if (player.isPlaying) VideoOut.foto(vview(), Faixas.W, Faixas.H) { b -> q.add(b) }; delay(250) }
        delay(300) // no modo direto a foto chega um pouco depois
        semFoto = q.size < 4
        val r = try { Faixas.medir(q) } catch (e: Throwable) { null }
        q.forEach { it.recycle() }
        return r
    }

    fun aplicarFaixas(m: Faixas.Medida, aviso: Boolean) {
        medida = m; PP.fit = 0
        zFaixas = Faixas.zoom(m, PP.faixasNivel)
        layoutVideo()
        if (aviso) say(when {
            !m.temFaixa -> "Este vídeo não tem faixas pretas"
            PP.faixasNivel == 0 -> "Faixas encontradas; corte desligado"
            else -> Faixas.NOMES_NIVEL[PP.faixasNivel] + ": ampliado ${Math.round((zFaixas - 1) * 100)}%" + if (m.margemLegenda != null) " · legenda protegida" else ""
        })
    }

    /** Botão "Tirar faixas pretas": mede agora (1,5 s) e aplica no nível escolhido. */
    fun autoBars() {
        if (medindo) return
        medindo = true; faixasManual = true
        say("Medindo as faixas pretas…")
        scope.launch {
            val r = coletarFaixas(); medindo = false
            when {
                r != null -> aplicarFaixas(r, true)
                semFoto -> say("Esta TV não deixa o app ver a imagem: use Ampliar")
                else -> say("Imagem escura demais para medir: tente numa cena mais clara")
            }
        }
    }


    // Falha de som. Saída de som (5xxx ou som travado): 1º reabre o vídeo com o som em PCM e lembra nesta TV.
    // Decodificador de áudio: 1º tenta de novo (trocar para PCM não muda nada). Se ainda falhar: toca sem som e oferece converter o áudio.
    // Saída de som que já está em PCM (TCL A400M: travou de novo minutos depois): também tenta de novo uma vez antes de tirar o som.
    // Devolve false quando não há mais o que tentar (o erro segue para o aviso normal).
    var semSom by remember { mutableStateOf(false) }
    var somTentou by remember { mutableStateOf(false) }
    var somDireto by remember { mutableStateOf(false) }   // o som vai como veio (Dolby) para a TV: os ajustes não alcançam
    fun falhaSom(motivo: String, saida: Boolean, detalhe: String = ""): Boolean {
        if (semSom) return false
        val p = player.currentPosition
        val convertido = url.startsWith("file:")
        val det = if (detalhe.isNotEmpty()) "\n$detalhe" else ""
        if (saida && !convertido && PP.audioMode == "auto" && !PP.audioPcm) {
            PP.audioPcm = true
            Reporter.evento(ctx, "audio", "Som falhou ($motivo); passou a usar som PCM nesta TV$det", null)
            // aviso do app (o desta tela some junto com ela ao reabrir)
            st.say("O som não tocou: tentando de novo com outro modo de som")
            save(); st.reabrirPlayer(PlayReq(req.id, req.title, req.url, req.live, if (req.live) 0L else p, req.group, req.ext, req.cacheMs, req.teste))
            return true
        }
        // reabre o vídeo uma vez (o som é recriado do zero) antes de desistir do som
        if (!somTentou) { somTentou = true; android.util.Log.i("LumeStar", "som: $motivo; tentando de novo uma vez"); startAt = p; attempt++; return true }
        semSom = true
        Reporter.evento(ctx, "audio", "Som falhou de novo ($motivo); tocando sem som$det", null)
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(MC.TRACK_TYPE_AUDIO, true).build()
        startAt = p; attempt++
        if (!convertido && Conversor.disponivel()) convOferta = "audio"
        say("Esta TV não tocou o som deste vídeo: tocando sem som")
        return true
    }
    DisposableEffect(Unit) { VideoOut.tocando = true; onDispose { VideoOut.tocando = false } }
    // vendo vídeo pela internet: os downloads cedem banda (o filme baixado que está tocando continua no máximo)
    DisposableEffect(Unit) { Baixados.devagar = !req.url.startsWith("file:"); onDispose { Baixados.devagar = false } }
    DisposableEffect(Unit) {
        val l = object : Player.Listener {
            override fun onPlaybackStateChanged(s: Int) {
                buffering = s == Player.STATE_BUFFERING
                if (s == Player.STATE_BUFFERING && dur >= 0 && pos > 0) PlayerDiag.rebuffers++
                if (s == Player.STATE_READY) { err = null; rapidas = 0; if (url.startsWith("file:")) android.util.Log.i("LumeStar", "conversor: tocando o vídeo convertido"); dur = player.duration.coerceAtLeast(0); matchRate() }
                if (s == Player.STATE_ENDED && !req.live) { save(); st.closePlayer() }
            }
            override fun onIsPlayingChanged(p: Boolean) { playing = p }
            override fun onRenderedFirstFrame() {
                ai.quadro1++ // teste de desempenho: conta se a imagem voltou depois da troca clássico → direto
                if (tInicio > 0 && inicioMs < 0) { inicioMs = android.os.SystemClock.elapsedRealtime() - tInicio; android.util.Log.i("LumeStar", "tempo até tocar: $inicioMs ms") }
            }
            override fun onTracksChanged(t: Tracks) {
                if (!url.startsWith("file:") && !convendo && Conversor.disponivel()) {
                    fun semSuporte(tipo: Int) = t.groups.any { it.type == tipo } && t.groups.none { it.type == tipo && it.isSupported }
                    if (semSuporte(MC.TRACK_TYPE_VIDEO)) { convOferta = "video"; android.util.Log.i("LumeStar", "conversor: oferta video (trilha de vídeo sem suporte)") }
                    else if (semSuporte(MC.TRACK_TYPE_AUDIO)) { convOferta = "audio"; android.util.Log.i("LumeStar", "conversor: oferta audio (trilha de som sem suporte)") }
                }
                val hadExt = audioUrl != null && tracksOf(tracks, MC.TRACK_TYPE_AUDIO).size < tracksOf(t, MC.TRACK_TYPE_AUDIO).size
                tracks = t
                if (hadExt) tracksOf(t, MC.TRACK_TYPE_AUDIO).lastOrNull()?.let { o ->
                    player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setOverrideForType(TrackSelectionOverride(o.group.mediaTrackGroup, o.index)).build()
                }
            }
            override fun onVideoSizeChanged(v: VideoSize) { vsize = v; layoutVideo(); applyAi() }
            override fun onCues(c: CueGroup) { (holder[2] as? SubtitleView)?.setCues(c.cues) }
            override fun onAudioSessionIdChanged(id: Int) { fx()?.release(); holder[3] = AudioFx(id).also { it.apply() } }
            override fun onPlayerError(e: PlaybackException) {
                // o som travou/falhou (5001 abrir o som, 5002 escrever o som): é o caso da TCL Smart TV Pro
                val somSaida = e.errorCode in 5000..5999
                if ((somSaida || audioFalhaDecoder(e)) && falhaSom(e.errorCodeName, somSaida)) return
                // teste: rede/formato (e, no clássico, decodificador que não aguenta o 4K) passam para o próximo vídeo de reserva
                if (req.teste) PlayerDiag.lastError = e.errorCodeName.removePrefix("ERROR_CODE_").lowercase().replace('_', ' ')
                if (req.teste && (e.errorCode in 2000..3999 || ((!direto || formatoAlemDaTv(e)) && e.errorCode in 4000..4999)) && testeReserva < VideoOut.TESTE_RESERVA.size) { url = VideoOut.TESTE_RESERVA[testeReserva++]; attempt++; return }
                // erro de som (decodificador de áudio) não desliga o vídeo direto: o vídeo não tem culpa (emulador: c2.android.mp3.decoder)
                // formato acima do que o aparelho aguenta também não: segue para a oferta de converter
                if (direto && !erroDoSom(e) && !formatoAlemDaTv(e) && (e.errorCode in 7000..7999 || e.errorCode in 4000..4999)) {
                    // vídeo direto não funcionou nesta TV: volta para o clássico e lembra para os próximos vídeos
                    direto = false; if (PP.videoMode == "auto") PP.diretoFalhou = true; ai.key = ""
                    Reporter.evento(ctx, "video-direto", "Vídeo direto falhou (${e.errorCodeName}); voltou para o clássico", e)
                    startAt = player.currentPosition; attempt++; say("Vídeo direto falhou nesta TV: voltei para o modo clássico"); return
                }
                if (e.errorCode in 7000..7999 && ai.cap > 0) { ai.cap = 0; SceneAi.on = false; ai.key = ""; try { player.setVideoEffects(emptyList()) } catch (x: Throwable) {}; startAt = player.currentPosition; attempt++; say("Reforço de imagem desligado neste vídeo (a TV não aguentou)"); return }
                val bad = e.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS
                if (bad && !triedVlc) { triedVlc = true; eng.ok.setUserAgent(UA_VLC); startAt = player.currentPosition; attempt++; return }
                if (req.live && !triedTs && url.contains(".m3u8") && req.ext == "ts") { triedTs = true; url = url.replace(".m3u8", ".ts"); attempt++; return }
                // ao vivo ficou para trás da janela da transmissão: volta para o ponto ao vivo sem mostrar erro
                if (e.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) { player.seekToDefaultPosition(); player.prepare(); return }
                // endereço sem extensão que na verdade é HLS: tenta de novo como HLS
                if (!eng.forcarHls && e.errorCode in 3000..3999 && !Cabecalhos.base(url).lowercase().contains(".m3u8") && !Cabecalhos.base(url).lowercase().contains(".mpd")) { eng.forcarHls = true; startAt = player.currentPosition; attempt++; return }
                // queda rápida de rede: até 3 novas tentativas silenciosas (2 s, 4 s, 6 s) antes de mostrar o aviso
                if (e.errorCode in 2000..2999 && rapidas < 3) {
                    rapidas++; val pos = player.currentPosition
                    scope.launch { delay(2000L * rapidas); startAt = pos; attempt++ }
                    return
                }
                // formato que a TV não decodifica: oferece converter (em vez de ficar tentando de novo)
                val formato = e.errorCode in 4000..4999 || e.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED
                if (formato && !url.startsWith("file:") && Conversor.disponivel()) {
                    // só o som não toca (ex.: AC3/DTS): converte só o áudio, bem mais rápido
                    val soSom = erroDoSom(e)
                    val videoSemSuporte = tracks.groups.any { it.type == MC.TRACK_TYPE_VIDEO && !it.isSupported }
                    convOferta = if (soSom && !videoSemSuporte) "audio" else "video"; err = null; wait = 0
                    android.util.Log.i("LumeStar", "conversor: oferta ${convOferta} (erro ${e.errorCodeName}, ${(e as? androidx.media3.exoplayer.ExoPlaybackException)?.rendererFormat?.sampleMimeType})"); return
                }
                PlayerDiag.lastError = e.errorCodeName.removePrefix("ERROR_CODE_").lowercase().replace('_', ' '); PlayerDiag.lastTitle = req.title; PlayerDiag.lastAt = System.currentTimeMillis()
                err = "Não foi possível reproduzir (${e.errorCodeName.removePrefix("ERROR_CODE_").lowercase().replace('_', ' ')})."
                wait = 30
            }
        }
        player.addListener(l)
        onDispose {
            save(); player.removeListener(l); fx()?.release(); player.release()
            (ctx as? android.app.Activity)?.window?.let { w -> if (w.attributes.preferredDisplayModeId != 0) w.attributes = w.attributes.also { it.preferredDisplayModeId = 0 } }
        }
    }
    // Ao sair do app (Home, outro app), vídeo e canal PARAM o som; só a rádio continua tocando em segundo plano.
    val ciclo = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(ciclo) {
        val obs = androidx.lifecycle.LifecycleEventObserver { _, ev ->
            if (ev == androidx.lifecycle.Lifecycle.Event.ON_STOP) { save(); player.pause() }
        }
        ciclo.lifecycle.addObserver(obs)
        onDispose { ciclo.lifecycle.removeObserver(obs) }
    }
    LaunchedEffect(Unit) { PlayerDiag.rebuffers = 0; PlayerDiag.lastTitle = req.title; SceneAi.reset(!req.live && Desempenho.iaAgora != "off") }
    LaunchedEffect(url, attempt, subUrl, audioUrl) { tInicio = android.os.SystemClock.elapsedRealtime(); inicioMs = -1L; eng.load(url, subUrl, audioUrl, if (req.live) 0L else startAt) }
    // Faixas automáticas: mede quando o vídeo começa e confere a cada ~30 s (canais trocam de formato nos comerciais).
    // Só muda o corte quando duas medições seguidas concordam, para a imagem não ficar pulando.
    LaunchedEffect(url, faixasAuto) {
        // com o modo Preencher/Zoom escolhido, o usuário já decidiu o enquadramento: o automático não briga com ele
        if (PP.fitH != 0) PP.fitH = 0   // ajuste antigo que esticava a imagem
        if (PP.fitV != 0) PP.fitV = 0   // ampliação antiga era de todos os vídeos; agora é de cada conteúdo
        if (!faixasAuto || PP.fit != 0) return@LaunchedEffect
        var anterior: Faixas.Medida? = null
        while (true) {
            var t = 0; while (!player.isPlaying && t < 240) { delay(500); t++ }
            delay(3000)
            if (faixasManual) break
            if (!player.isPlaying || medindo) continue
            medindo = true; val r = coletarFaixas(); medindo = false
            if (faixasManual) break
            // 1ª medição: aplica na hora (as 6 fotos já confirmam que a faixa está parada).
            // Depois: só troca quando duas medições seguidas concordam, para a imagem não ficar pulando.
            val atual = medida
            if (r != null && (atual == null || (anterior != null && Faixas.perto(r, anterior!!) && !Faixas.perto(r, atual)))) aplicarFaixas(r, false)
            anterior = r
            // cada medição copia 6 quadros da tela (na TV isso dá um engasgo): depois de achar a faixa, mede bem menos.
            // Filme/série: a faixa não muda, então para de medir quando duas medições seguidas concordam.
            if (!req.live && medida != null && r != null && Faixas.perto(r, medida!!)) break
            delay(if (medida == null) 3000L else 120_000L)
        }
    }
    LaunchedEffect(wait) { if (wait > 0) { delay(1000); wait--; if (wait == 0) { err = null; startAt = player.currentPosition; attempt++ } } }
    LaunchedEffect(Unit) {
        var n = 0
        var parado = 0; var ultimaPos = -1L; var quadros = -1L; var semPassar = 0
        while (true) { delay(500); pos = player.currentPosition; if (player.duration > 0) dur = player.duration; if (++n % 10 == 0) save(); if (n % 2 == 0) watchDrops()
            // relógio do som travado: "pronto para tocar" mas o tempo não anda por 10 s (o som não sai e segura a imagem)
            val travado = player.playbackState == Player.STATE_READY && player.playWhenReady && pos == ultimaPos && player.audioFormat != null && !semSom
            // som tocando sem passar pelo app por 2 s = vai direto para a TV. Se há ajuste pedido, reabre uma vez decodificando aqui.
            val andou = player.isPlaying && player.audioFormat != null && pos != ultimaPos && !semSom
            if (eng.som.quadros != quadros) { semPassar = 0; somDireto = false } else if (andou) semPassar++
            quadros = eng.som.quadros
            if (semPassar >= 4) { somDireto = true
                if (ajustePedido() && !eng.decodificaTudo && !PP.somPcm()) {
                    st.say("Ajuste de som ligado: reabrindo para valer neste vídeo")
                    save(); st.reabrirPlayer(PlayReq(req.id, req.title, req.url, req.live, if (req.live) 0L else pos, req.group, req.ext, req.cacheMs, req.teste)); return@LaunchedEffect
                }
            }
            parado = if (travado) parado + 1 else 0; ultimaPos = pos
            if (parado >= 20) {
                parado = 0
                // dados para achar a causa (TCL A400M travou de novo já em PCM): tipo de vídeo, som, modo e quanto havia carregado
                val f = player.audioFormat
                val det = "detalhe: ${if (req.live) "ao vivo" else "filme/série"} · som ${f?.sampleMimeType ?: "?"} ${f?.channelCount ?: 0} canais ${f?.sampleRate ?: 0} Hz" +
                    " · PCM ${if (PP.somPcm()) "sim" else "não"} · ${if (direto) "direto" else "clássico"} · IA ${if (ai.hadFx) "ligada" else "desligada"}" +
                    " · carregado +${((player.bufferedPosition - pos) / 1000).coerceAtLeast(0)} s · tocando há ${(android.os.SystemClock.elapsedRealtime() - tInicio) / 60000} min"
                falhaSom("som travado", true, det)
            }
            SceneAi.step()
            if (SceneAi.on && n % 12 == 0 && player.isPlaying) VideoOut.foto(vview(), 64, 36) { b -> try { SceneAi.analyze(b); if (!aiLabel.contains(SceneAi.scene)) applyAiLabel() } catch (e: Throwable) {} }
        }
    }
    // Teste de desempenho: o mesmo vídeo no clássico e no direto com IA; mede quadros perdidos e escolhe o modo.
    if (req.teste) LaunchedEffect(Unit) {
        PlayerDiag.lastError = ""
        val pm = ctx.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager
        suspend fun fase(dir: Boolean, nome: String): Pair<Boolean, String> {
            val q1Antes = ai.quadro1
            direto = dir; ai.cap = 2; ai.key = ""
            player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setForceHighestSupportedBitrate(true).build()
            testeMsg = "Teste de desempenho · $nome…"
            var t = 0
            while ((player.videoFormat == null || !player.isPlaying) && t < 120) {
                delay(500); t++
                // 20 s sem imagem (servidor lento ou fora do ar, sem erro): troca para o próximo vídeo de reserva
                if (t % 40 == 0 && player.videoFormat == null && testeReserva < VideoOut.TESTE_RESERVA.size) {
                    err = null; wait = 0; url = VideoOut.TESTE_RESERVA[testeReserva++]; attempt++
                }
            }
            if (player.videoFormat == null) return false to "$nome: o vídeo de teste não tocou" +
                (if (PlayerDiag.lastError.isNotEmpty()) " (${PlayerDiag.lastError})" else " (sem resposta do servidor)")
            delay(4000)
            val c0 = player.videoDecoderCounters; c0?.ensureUpdated(); val r0 = c0?.renderedOutputBufferCount ?: 0; val d0 = c0?.droppedBufferCount ?: 0
            val e0 = c0?.queuedInputBufferCount ?: 0; val p0 = player.currentPosition
            delay(15000)
            val c1 = player.videoDecoderCounters; c1?.ensureUpdated()
            val e1 = c1?.queuedInputBufferCount ?: 0; val andou = (player.currentPosition - p0) / 1000
            var r = (c1?.renderedOutputBufferCount ?: 0) - r0; var d = (c1?.droppedBufferCount ?: 0) - d0
            if (r < 0 || d < 0) { r = c1?.renderedOutputBufferCount ?: 0; d = c1?.droppedBufferCount ?: 0 }
            val h = player.videoFormat?.height ?: 0
            val quente = if (Build.VERSION.SDK_INT >= 29) pm.currentThermalStatus >= android.os.PowerManager.THERMAL_STATUS_MODERATE else false
            val caiu = dir && !direto
            val ok = !caiu && !quente && r > 0 && d <= maxOf(3, r / 50)
            val saida = if (dir) (if (ai.outH > 0) ai.outH else h) else minOf(h, ImageAi.telaH)
            return ok to "$nome: ${if (ok) "aprovado" else "reprovado"} · vídeo ${h}p → tela ${saida}p · $d de ${r + d} quadros perdidos" +
                (if (quente) " · TV esquentou" else "") + (if (caiu) " · deu erro e voltou ao clássico" else "") +
                // nenhum quadro contado: dados para separar "a contagem falhou" de "a imagem parou" (TCL A400M, Issue #2)
                (if (r + d == 0) " · diagnóstico: tempo +${andou} s, entrada ${if (c1 == null) "sem contador" else "+${e1 - e0}"}" +
                    ", desenhados ${c1?.renderedOutputBufferCount ?: 0}, IA ${if (ai.hadFx) "ligada" else "desligada"}" +
                    ", 1º quadro ${if (ai.quadro1 > q1Antes) "sim" else "não"}" else "")
        }
        val a = fase(false, "Clássico")
        val podeDireto = Build.VERSION.SDK_INT >= 24 && !Perf.lite
        val b = if (podeDireto) fase(true, "Direto + IA") else false to "Direto: não disponível neste aparelho"
        val escolha = if (b.first) "Vídeo direto" else "Clássico"
        if (podeDireto) { PP.diretoFalhou = !b.first; if (PP.videoMode != "auto") PP.videoMode = "auto" }
        player.pause()
        val res = "${a.second}\n${b.second}\nModo escolhido: $escolha"
        PP.testeRes = java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.US).format(java.util.Date()) + " · " + res.replace("\n", " · ")
        Reporter.evento(ctx, "teste-desempenho", res, null)
        testeMsg = "$res\n\nAperte Voltar para sair."
    }
    // o painel some sozinho (com um bloco aberto, um pouco depois: dá tempo de ler as opções). Volta como estava.
    LaunchedEffect(showUi, touch, panel, dedo, alvo, st.kb) {
        if (showUi && !dedo && alvo < 0 && st.kb == null) { delay(if (panel == null) 5000 else 8000); showUi = false; try { rootFocus.requestFocus() } catch (e: Exception) {} }
    }
    LaunchedEffect(querFoco) { val q = querFoco ?: return@LaunchedEffect; for (i in 0 until 3) { delay(60); try { q.requestFocus(); break } catch (e: Exception) {} }; querFoco = null }
    LaunchedEffect(wantPlay) { repeat(3) { delay(60); try { playFocus.requestFocus(); return@LaunchedEffect } catch (e: Exception) {} } }
    LaunchedEffect(panel) { if (panel != null) { delay(60); try { panelFocus.requestFocus() } catch (e: Exception) {} } }
    LaunchedEffect(osdId) { if (osdId > 0) { delay(2200); osd = "" } }
    LaunchedEffect(PP.rev) { applyPicture(); applySubStyle(); fx()?.apply(); eng.som.ajuste = ajusteAtual(); applyAi() }

    // Barra de reprodução: escolher primeiro, ir depois. Pular a cada aperto recarregava o vídeo várias vezes até chegar no ponto.
    fun mirar(t: Long) { if (!req.live) { alvo = if (dur > 0) t.coerceIn(0L, maxOf(0L, dur - 1000)) else t.coerceAtLeast(0L); alvoId++ } }
    fun irParaAlvo() {
        val t = alvo; if (t < 0) return
        alvo = -1L; player.seekTo(t); pos = t; touch++
        android.util.Log.i("LumeStar", "barra: foi para ${fmt(t)}")
    }
    fun andarNaBarra(sentido: Int, repeticoes: Int) = mirar((if (alvo >= 0) alvo else player.currentPosition) + sentido * passoDaBarra(repeticoes, dur))
    LaunchedEffect(alvoId) { if (alvo >= 0 && !touchMode) { delay(900); irParaAlvo() } }

    fun voltar() {
        when {
            alvo >= 0 -> { alvo = -1L; touch++ }
            showUi && panel != null -> { querFoco = trilho[panel!!] ?: playFocus; panel = null }
            showUi -> { showUi = false; try { rootFocus.requestFocus() } catch (e: Exception) {} }
            else -> { save(); st.closePlayer() }
        }
    }
    BackHandler { voltar() }

    // canais vizinhos para trocar sem sair do vídeo: mesma categoria; se ela tiver só um, todos os ao vivo
    val chans = remember(req.id) {
        if (!req.live) emptyList() else {
            val all = Catalog.items.filter { it.kind == LIVE && Catalog.visible(it) && !(PP.offlineMode == "ocultar" && it.id in PP.offline) }
            val g = all.filter { it.group == req.group }
            if (g.size > 1) g else all
        }
    }
    val chanIdx = remember(req.id) { chans.indexOfFirst { it.id == req.id } }
    fun zap(d: Int) {
        if (!req.live || chans.size < 2) return
        val n = chans[((if (chanIdx < 0) 0 else chanIdx) + d + chans.size) % chans.size]
        st.play(PlayReq(n.id, n.title, n.url, true, 0L, n.group, n.ext))
    }

    fun seek(d: Long) { if (!req.live) { player.seekTo((player.currentPosition + d).coerceAtLeast(0)); say((if (d > 0) "⏩ " else "⏪ ") + fmt(player.currentPosition)) } }
    fun showControls() { showUi = true; touch++ }

    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .then(if (touchMode) touchGestures(ctx, live = req.live && chans.size > 1, zap = { d -> zap(d) }, playerToggle = { if (player.isPlaying) player.pause() else player.play(); showControls() }, tap = { if (showUi) showUi = false else showControls() }, seek = { d -> seek(d) }, fill = { on -> PP.fit = if (on) 1 else 0; layoutVideo(); say(if (on) "⛶ Preencher a tela" else "▭ Original") }, say = { m -> say(m) }) else Modifier)
            .then(if (touchMode) Modifier.pointerInput(Unit) { awaitPointerEventScope { while (true) {
                val agora = awaitPointerEvent(androidx.compose.ui.input.pointer.PointerEventPass.Initial).changes.any { it.pressed }
                if (agora != dedo) { dedo = agora; touch++ }
            } } } else Modifier)
            .focusRequester(rootFocus).focusable()
            .onPreviewKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                touch++
                // o Voltar é tratado aqui: o Compose o usa para sair do botão em foco para a tela, e o primeiro aperto se perdia
                if (ev.key.nativeKeyCode != AKey.KEYCODE_BACK) return@onPreviewKeyEvent false
                if (ev.nativeKeyEvent.repeatCount == 0) voltar(); true
            }
            .onKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown) return@onKeyEvent false
                val kc = ev.key.nativeKeyCode
                if (convOferta != null && (kc == AKey.KEYCODE_DPAD_CENTER || kc == AKey.KEYCODE_ENTER || kc == AKey.KEYCODE_NUMPAD_ENTER)) { converter(); return@onKeyEvent true }
                if (kc == AKey.KEYCODE_CHANNEL_UP || kc == AKey.KEYCODE_PAGE_UP) { zap(1); return@onKeyEvent true }
                if (kc == AKey.KEYCODE_CHANNEL_DOWN || kc == AKey.KEYCODE_PAGE_DOWN) { zap(-1); return@onKeyEvent true }
                if (showUi) return@onKeyEvent false
                // ao vivo: ▲ próximo canal, ▼ canal anterior
                if (req.live && chans.size > 1) when (kc) {
                    AKey.KEYCODE_DPAD_UP -> { zap(1); return@onKeyEvent true }
                    AKey.KEYCODE_DPAD_DOWN -> { zap(-1); return@onKeyEvent true }
                }
                when (kc) {
                    AKey.KEYCODE_DPAD_CENTER, AKey.KEYCODE_ENTER, AKey.KEYCODE_NUMPAD_ENTER, AKey.KEYCODE_MEDIA_PLAY_PAUSE -> { if (player.isPlaying) player.pause() else player.play(); showControls(); wantPlay++; true }
                    AKey.KEYCODE_DPAD_LEFT, AKey.KEYCODE_MEDIA_REWIND, AKey.KEYCODE_DPAD_RIGHT, AKey.KEYCODE_MEDIA_FAST_FORWARD -> {
                        showControls()
                        if (req.live) wantPlay++ else { querFoco = barraFocus; andarNaBarra(if (kc == AKey.KEYCODE_DPAD_LEFT || kc == AKey.KEYCODE_MEDIA_REWIND) -1 else 1, ev.nativeKeyEvent.repeatCount) }
                        true
                    }
                    // volume e Voltar são do aparelho; qualquer outro botão traz o painel de volta
                    AKey.KEYCODE_BACK, AKey.KEYCODE_ESCAPE, AKey.KEYCODE_VOLUME_UP, AKey.KEYCODE_VOLUME_DOWN, AKey.KEYCODE_VOLUME_MUTE -> false
                    else -> { showControls(); wantPlay++; true }
                }
            }
    ) { Compact {
        key(direto) { AndroidView(factory = { c ->
            FrameLayout(c).apply {
                setBackgroundColor(android.graphics.Color.BLACK)
                val t: View = if (direto) SurfaceView(c) else TextureView(c)
                addView(t, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT, Gravity.CENTER))
                val sv = SubtitleView(c)
                addView(sv, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
                holder[0] = this; holder[1] = t; holder[2] = sv
                if (t is SurfaceView) player.setVideoSurfaceView(t) else player.setVideoTextureView(t as TextureView)
                addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> post { layoutVideo() } }
                keepScreenOn = true
                ai.key = ""; applyPicture(); applySubStyle()
            }
        }, modifier = Modifier.fillMaxSize()) }

        if (testeMsg.isNotBlank()) Column(Modifier.align(Alignment.TopCenter).padding(top = 30.dp).width(620.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xEE0E1538)).border(1.dp, C.a1, RoundedCornerShape(16.dp)).padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            T("TESTE DE DESEMPENHO", 10, C.a1, FontWeight.Bold)
            T(testeMsg, 14, C.fg, FontWeight.SemiBold, lineHeight = 20)
        }
        if (buffering && err == null && convOferta == null && !convendo) Box(Modifier.align(Alignment.Center).clip(RoundedCornerShape(14.dp)).background(Color(0xCC050816)).padding(horizontal = 26.dp, vertical = 14.dp)) { Carregando(if (req.live) Espera.TV else Espera.ESTRELA, if (req.live) "Sintonizando…" else "Carregando…", lado = 64.dp, tamanho = 14, atraso = 0) }
        convOferta?.let { modo ->
            Column(Modifier.align(Alignment.Center).width(520.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xEE0E1538)).border(1.dp, C.a1, RoundedCornerShape(16.dp))
                .then(if (touchMode) Modifier.clickable { converter() } else Modifier).padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                T(if (modo == "audio") "O som deste vídeo está num formato que a TV não toca." else "Este vídeo está num formato que a TV não toca direto.", 15, C.fg, FontWeight.Bold)
                T("O LumeStarTV pode converter aqui mesmo, em até 720p. Demora um pouco para começar.", 13, C.muted, lineHeight = 18)
                Box(Modifier.clip(RoundedCornerShape(10.dp)).background(Brush.horizontalGradient(listOf(C.a1, C.a2))).padding(horizontal = 16.dp, vertical = 9.dp)) {
                    T("OK  ›  Converter para tocar (pode demorar)", 14, Color(0xFF050816), FontWeight.ExtraBold)
                }
                T("Voltar: sair", 11, C.dim)
            }
        }
        if (convendo) Column(Modifier.align(Alignment.Center).width(460.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xEE0E1538)).padding(20.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            T("Convertendo para a TV tocar…", 15, C.fg, FontWeight.Bold)
            T(if (convSeg > 0) "$convSeg s prontos · começa a tocar com uns 24 s" else "Abrindo o vídeo…", 13, C.muted)
        }
        err?.let { m ->
            Column(Modifier.align(Alignment.Center).width(460.dp).clip(RoundedCornerShape(16.dp)).background(Color(0xEE0E1538)).padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                T(m, 15, C.fg, FontWeight.Bold)
                T(if (wait > 0) "Nova tentativa em $wait s. Aperte Voltar para sair." else "Tentando de novo…", 13, C.muted)
            }
        }
        if (cmpOn) {
            Box(Modifier.align(Alignment.TopStart).padding(start = 40.dp, top = 74.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xCC000000)).padding(horizontal = 10.dp, vertical = 5.dp)) { T("ORIGINAL", 12, Color.White, FontWeight.ExtraBold) }
            Box(Modifier.align(Alignment.TopEnd).padding(end = 40.dp, top = 74.dp).clip(RoundedCornerShape(8.dp)).background(C.a1.copy(alpha = .85f)).padding(horizontal = 10.dp, vertical = 5.dp)) { T("COM IA", 12, Color(0xFF050816), FontWeight.ExtraBold) }
        }
        if (osd.isNotEmpty()) Box(Modifier.align(Alignment.TopCenter).padding(top = 90.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xDD050816)).border(1.dp, C.line, RoundedCornerShape(12.dp)).padding(horizontal = 16.dp, vertical = 9.dp)) { T(osd, 13, C.fg, FontWeight.Bold) }

        androidx.compose.runtime.CompositionLocalProvider(LocalSombraTexto provides SOMBRA_PAINEL, LocalFundoBtn provides Color(0x52101830)) {
        // episódio: a série dele, para o bloco Episódios, o próximo e o favorito
        val serie = remember(req.id) { if (req.live) null else Catalog.byId[req.id.substringBeforeLast(":e", "")]?.takeIf { it.kind == SERIES } }
        var eps by remember(req.id) { mutableStateOf<List<Episode>>(emptyList()) }
        LaunchedEffect(serie) { if (serie != null) Catalog.loadEpisodes(serie) { l -> if (l.any { it.id == req.id }) eps = l } }
        val proximo = remember(eps) { eps.getOrNull(eps.indexOfFirst { it.id == req.id } + 1) }
        fun tocarEpisodio(e: Episode) { if (serie != null && e.id != req.id) { save(); st.play(PlayReq(e.id, "${serie.title} · T${e.season} E${e.num}", e.url, false, Store.progress[e.id]?.pos ?: 0L, serie.group)) } }
        androidx.compose.animation.AnimatedVisibility(showUi, enter = androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(160)), exit = androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(220))) { Box(Modifier.fillMaxSize().padding(16.dp)) {
        val bloco = panel?.takeIf { it != "episodios" || eps.isNotEmpty() }
        val esquerda = if (bloco == null) 100.dp else 460.dp // trilho (88) + bloco (360) + folga
        val recuo = with(androidx.compose.ui.platform.LocalDensity.current) { 18.dp.toPx() }
        val barraX = remember { mutableFloatStateOf(0f) }; val barraW = remember { mutableFloatStateOf(0f) }
        val badges = listOfNotNull(
            if (vsize.height > 0) "${vsize.height}p" else null,
            if (inicioMs >= 0) "⏱ " + String.format(java.util.Locale("pt", "BR"), "%.1f s", inicioMs / 1000f) else null,
            aiLabel.ifBlank { null }?.let { "✦ $it" },
            if (PP.enhance != "off") "Realce ${ENHANCE[PP.enhance]}" else null,
            if (PP.preset != "padrao") "☀ ${PRESETS[PP.preset]}" else null,
            if (PP.audioAi != "off") "♪ ${AUDIO_AI[PP.audioAi]}" else null,
            if (tracksOf(tracks, MC.TRACK_TYPE_TEXT).any { it.selected }) "CC" else null,
        )
        Row(Modifier.align(Alignment.TopEnd).padding(start = esquerda), horizontalArrangement = Arrangement.spacedBy(6.dp)) { badges.forEach { b -> Box(Modifier.clip(RoundedCornerShape(20.dp)).background(Color(0x99080C1E)).padding(horizontal = 10.dp, vertical = 4.dp)) { T(b, 11, C.fg, FontWeight.Bold, maxLines = 1) } } }
        // barra de reprodução
        Column(Modifier.align(Alignment.BottomEnd).fillMaxWidth().padding(start = esquerda)) {
            if (alvo >= 0) Box(Modifier.offset { androidx.compose.ui.unit.IntOffset(((barraX.floatValue + barraW.floatValue * (if (dur > 0) alvo.toFloat() / dur else 0f)) - 60.dp.toPx()).toInt().coerceIn(0, maxOf(0, (barraX.floatValue * 2 + barraW.floatValue - 120.dp.toPx()).toInt())), 0) }.width(120.dp).padding(bottom = 8.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.clip(RoundedCornerShape(12.dp)).background(VIDEO_CLARO).padding(horizontal = 14.dp, vertical = 5.dp)) {
                    androidx.compose.runtime.CompositionLocalProvider(LocalSombraTexto provides null) { T(fmt(alvo), 24, VIDEO_ESCURO, FontWeight.ExtraBold, maxLines = 1) }
                }
            }
            Box(Modifier.fillMaxWidth().vidroVideo(24.dp, .72f)) { SeguraFundo(); Column(Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 9.dp, bottom = if (touchMode) 4.dp else 8.dp).focusGroup()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Column(Modifier.weight(1f).padding(end = 6.dp)) {
                        T(req.title, 19, C.fg, FontWeight.ExtraBold, maxLines = 1)
                        T((if (req.live) "AO VIVO · " else "") + req.group + (if (req.live && chanIdx >= 0 && chans.size > 1) " · Canal ${chanIdx + 1} de ${chans.size}" else ""), 13, if (req.live) C.bad else Color(0xFFDBE5FA), FontWeight.SemiBold, maxLines = 1)
                    }
                    if (!req.live) BotaoVideo("Voltar 10 segundos", texto = "−10") { alvo = -1L; seek(-10_000); touch++ }
                    if (req.live && chans.size > 1) BotaoVideo("Canal anterior", "prev") { zap(-1) }
                    BotaoVideo(if (playing) "Pausar" else "Tocar", if (playing) "pause" else "play", lado = 50.dp, cheio = true, req = playFocus) { if (player.isPlaying) player.pause() else player.play(); touch++ }
                    if (!req.live) BotaoVideo("Avançar 10 segundos", texto = "+10") { alvo = -1L; seek(10_000); touch++ }
                    if (req.live && chans.size > 1) BotaoVideo("Próximo canal", "next") { zap(1) }
                    proximo?.let { e -> BotaoVideo("Próximo episódio", "next") { tocarEpisodio(e) } }
                    BotaoVideo("Volume menos", "vol_menos") { vol = (vol - .1f).coerceAtLeast(0f); player.volume = vol; say("Volume ${(vol * 100).toInt()}") }
                    if (bloco == null) Box(Modifier.width(56.dp).height(5.dp).clip(RoundedCornerShape(3.dp)).background(Color(0x4DFFFFFF))) { Box(Modifier.fillMaxWidth(vol).fillMaxHeight().background(VIDEO_CLARO)) }
                    BotaoVideo("Volume mais", "vol_mais") { vol = (vol + .1f).coerceAtMost(1f); player.volume = vol; say("Volume ${(vol * 100).toInt()}") }
                    val favId = remember(req.id, serie) { (Catalog.byId[req.id] ?: serie)?.let { (Catalog.versoes[it.id]?.firstOrNull() ?: it).id } ?: req.id }
                    val fav = remember(Store.rev, favId) { Store.favs.contains(favId) }
                    BotaoVideo(if (fav) "Favoritar: já está nos favoritos" else "Favoritar", "heart", cor = if (fav) Color(0xFFFF8FB8) else Color.White) { val on = Store.toggleFav(favId); say(if (on) "♥ Adicionado aos favoritos" else "Removido dos favoritos") }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    T(if (req.live) "AO VIVO" else fmt(if (alvo >= 0) alvo else pos), 14, C.fg, FontWeight.Bold)
                    LinhaDoTempo(pos, dur, alvo, req.live, Modifier.weight(1f).onGloballyPositioned { barraX.floatValue = it.positionInParent().x + recuo; barraW.floatValue = it.size.width.toFloat() }, touchMode, barraFocus,
                        passo = { s, n -> andarNaBarra(s, n) }, ok = { if (alvo >= 0) irParaAlvo() else { if (player.isPlaying) player.pause() else player.play() } }, mirar = { t -> mirar(t) }, soltar = { t -> mirar(t); irParaAlvo() })
                    if (!req.live) T(fmt(dur), 14, C.fg, FontWeight.Bold)
                }
            } }
        }
        // trilho com todas as ferramentas e, ao lado, o bloco da ferramenta aberta
        Box(Modifier.align(Alignment.TopStart).fillMaxHeight().vidroVideo(26.dp, .80f)) { SeguraFundo(); Row(Modifier.fillMaxHeight()) {
            Column(Modifier.width(88.dp).fillMaxHeight().padding(6.dp).focusGroup()) {
                val item: @Composable (String, String, String, Boolean, String?, () -> Unit) -> Unit = { k, icone, nome, fechado, rotulo, acao -> BotaoTrilho(icone, nome, bloco == k, fechado, trilho.getOrPut(k) { FocusRequester() }, Modifier.weight(1f), rotulo, acao) }
                // no celular, tocar no filme já esconde
                if (!touchMode) item("esconder", "olho_off", "Esconder painel", false, null) { showUi = false; try { rootFocus.requestFocus() } catch (e: Exception) {} }
                if (eps.isNotEmpty()) item("episodios", "series", "Episódios", false, "Episódios") { panel = if (panel == "episodios") null else "episodios" }
                listOf(Triple("imagem", "sol", "Imagem"), Triple("tela", "expandir", "Tela"), Triple("som", "volume", "Som"), Triple("legendas", "cc", "Legendas"), Triple("audio", "microfone", "Áudio"), Triple("sync", "relogio", "Sincronia")).forEach { (k, icone, nome) ->
                    item(k, icone, nome, !Conta.premium, nome) { if (!Conta.premium) say("Entre com a sua conta para mudar os ajustes") else panel = if (panel == k) null else k }
                }
                item("sair", "voltar", "Sair", false, "Sair") { save(); st.closePlayer() }
            }
        if (bloco == "episodios") Box(Modifier.width(360.dp).fillMaxHeight().padding(start = 6.dp, end = 14.dp, top = 14.dp, bottom = 12.dp).focusGroup()) { BlocoEpisodios(eps, req.id, panelFocus) { e -> tocarEpisodio(e) } }
        // a sombra nas letras segura a leitura sobre cena clara
        else bloco?.let { p ->
            Column(
                Modifier.width(360.dp).fillMaxHeight().padding(start = 6.dp).clip(RoundedCornerShape(topEnd = 26.dp, bottomEnd = 26.dp))
                    .verticalScroll(rememberScrollState()).padding(start = 2.dp, end = 10.dp, top = 14.dp, bottom = 14.dp).focusGroup(),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                val r = PP.rev // relê os ajustes quando mudam
                if (r < 0) T("", 1)
                when (p) {
                    "imagem" -> {
                        T("☀ Imagem", 16, C.fg, FontWeight.Bold)
                        Box(Modifier.focusRequester(panelFocus)) { Opts("Modo de imagem", PRESETS, PP.preset) { v -> PP.preset = v; say("Imagem: ${PRESETS[v]}") } }
                        if (PP.preset == "pers") {
                            Stepper("Brilho", PP.bright, "") { d -> PP.bright = (PP.bright + d * 5).coerceIn(-50, 50) }
                            Stepper("Contraste", PP.contrast, "") { d -> PP.contrast = (PP.contrast + d * 5).coerceIn(-50, 50) }
                            Stepper("Cor (saturação)", PP.sat, "") { d -> PP.sat = (PP.sat + d * 5).coerceIn(-50, 50) }
                        } else T("Escolha \"Personalizado\" para ajustar brilho, contraste e cor.", 11, VIDEO_APOIO)
                        if (req.live) T("TV ao vivo: a imagem vai direto para a TV (IA e movimento da própria TV), para trocar de canal na hora. A IA do app atua em filmes e séries.", 11, VIDEO_APOIO, lineHeight = 15)
                        else {
                            Opts("IA de imagem", Desempenho.opcoesIa, Desempenho.opcaoIa) { v -> PP.aiUp = v; ai.cap = 2; ai.key = "-"; applyAi(); say("IA de imagem: ${Desempenho.opcoesIa[v]}") }
                            Btn(if (cmpOn) "◐ Comparar: ligado (original | IA)" else "◐ Comparar: tela dividida", on = cmpOn, locked = false) { ai.compare = !ai.compare; cmpOn = ai.compare; ai.key = "-"; applyAi(); say(if (cmpOn) "Esquerda: original · Direita: com IA" else "Comparação desligada") }
                            Opts("Estilo de cor", COLOR_STYLES, PP.colorStyle) { v -> PP.colorStyle = v; applyAiLabel(); say("Estilo: ${COLOR_STYLES[v]}") }
                            Opts("Nitidez leve", ONOFF, if (PP.aiSharp) "1" else "0") { v -> PP.aiSharp = v == "1"; ai.key = "-"; applyAi(); say("Nitidez leve: ${ONOFF[v]}") }
                        }
                        Opts("Painel da TV", PANELS, PP.panel) { v -> PP.panel = v; say("Painel: ${PANELS[v]}") }
                        val f = player.videoFormat
                        T(listOfNotNull(
                            f?.let { "Entrada ${it.width}×${it.height}" + if (it.frameRate > 0) " · ${Math.round(it.frameRate)} quadros/s" else "" },
                            if (ai.outH > 0) "Saída ${ai.outH}p" else null,
                            "Perdidos: ${ai.lost} em 10 s",
                            if (ai.hot >= 2) "Chip quente" else null,
                        ).joinToString(" · ") + if (aiLabel.isNotBlank()) "\nAgora: $aiLabel" else "", 11, C.a1, FontWeight.SemiBold, lineHeight = 15)
                        Opts("Realce de imagem", ENHANCE, PP.enhance) { v -> PP.enhance = v }
                        Opts("Qualidade máxima", QUALITY, PP.quality) { v -> PP.quality = v; eng.applyQuality(); say("Qualidade: ${QUALITY[v]}") }
                        T("Vale para todos os vídeos e fica salvo. O realce aumenta contraste e cor de forma leve, sem pesar o aparelho.", 11, VIDEO_APOIO)
                    }
                    "tela" -> {
                        T("⛶ Ajuste de tela", 16, C.fg, FontWeight.Bold)
                        val v = vsize
                        T(if (v.width > 0) "Vídeo ${v.width} × ${v.height}" else "Medindo o vídeo…", 11, C.muted)
                        Box(Modifier.focusRequester(panelFocus)) { Opts("Modo", FITS.indices.associate { it.toString() to FITS[it] }, PP.fit.toString()) { s -> faixasManual = true; PP.fit = s.toInt(); layoutVideo() } }
                        Opts("Tirar faixas pretas", Faixas.NOMES_NIVEL.indices.associate { it.toString() to Faixas.NOMES_NIVEL[it] }, PP.faixasNivel.toString()) { s ->
                            PP.faixasNivel = s.toInt(); medida?.let { aplicarFaixas(it, true) } ?: autoBars()
                        }
                        Stepper("Ampliar (sem esticar)", ampliar, "%") { d ->
                            faixasManual = true; ampliar = (ampliar + d * 2).coerceIn(0, 40); layoutVideo()
                            FaixasAprendidas.guardar(req.id, ampliar, medida)   // só para este conteúdo
                        }
                        if (ampliar > 0) T("Ajuste guardado só para este conteúdo: volta igual quando você abrir de novo.", 11, C.ok)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Btn(if (medindo) "Medindo…" else "✦ Medir de novo", locked = false, primary = true) { autoBars() }
                            Btn("Restaurar", locked = false) { faixasManual = true; PP.fit = 0; PP.fitV = 0; PP.fitH = 0; ampliar = 0; FaixasAprendidas.esquecer(req.id); zFaixas = 1f; layoutVideo(); say("Tela restaurada") }
                        }
                        Btn(if (faixasAuto) "Faixas automáticas: ligado" else "Faixas automáticas: desligado", locked = false) {
                            faixasAuto = !faixasAuto; PP.faixasAuto = faixasAuto
                            if (faixasAuto) { faixasManual = false; say("Faixas automáticas ligadas: medindo em alguns segundos") } else say("Faixas automáticas desligadas")
                        }
                        T("Nível 1 tira 1/3 das faixas, o 2 tira 2/3 e o 3 tira tudo. A imagem nunca é esticada: amplia igual nos dois sentidos e, se houver legenda dentro da faixa, o corte para antes dela. No automático, mede quando o vídeo começa e confere a cada 30 s.", 11, VIDEO_APOIO, lineHeight = 15)
                    }
                    "som" -> {
                        T("♪ Som", 16, C.fg, FontWeight.Bold)
                        Box(Modifier.focusRequester(panelFocus)) { Opts("IA de áudio", AUDIO_AI, PP.audioAi) { v -> PP.audioAi = v; say("Áudio: ${AUDIO_AI[v]}") } }
                        Opts("Equalizador", EQS, PP.eq) { v -> PP.eq = v }
                        ForcaDaVoz(false)
                        if (somDireto && !ajusteAtual().nada) T(AVISO_DIRETO, 11, C.warn, lineHeight = 15)
                        Stepper("Graves", PP.bass, " dB") { d -> PP.bass = (PP.bass + d).coerceIn(-6, 6) }
                        Stepper("Agudos", PP.treble, " dB") { d -> PP.treble = (PP.treble + d).coerceIn(-6, 6) }
                        Opts("Nivelar volume (comerciais e explosões)", linkedMapOf("1" to "Ligado", "0" to "Desligado"), if (PP.level) "1" else "0") { v -> PP.level = v == "1" }
                        Btn("Saída: fone Bluetooth ou soundbar…", locked = false) {
                            try { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (e: Exception) { say("Abra as configurações de som da TV") }
                        }
                    }
                    "legendas" -> {
                        T("CC Legendas", 16, C.fg, FontWeight.Bold)
                        val subs = tracksOf(tracks, MC.TRACK_TYPE_TEXT)
                        val off = subs.none { it.selected }
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            T("LEGENDA", 10, C.muted, FontWeight.Bold)
                            Box(Modifier.focusRequester(panelFocus)) {
                                Btn("Desligada", on = off, locked = false) { player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(MC.TRACK_TYPE_TEXT, true).build(); touch++ }
                            }
                            subs.forEach { o -> Btn(o.label, on = o.selected, locked = false) {
                                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setTrackTypeDisabled(MC.TRACK_TYPE_TEXT, false).setOverrideForType(TrackSelectionOverride(o.group.mediaTrackGroup, o.index)).build(); say("Legenda: ${o.label}")
                            }
        }
                            if (subs.isEmpty()) T("Este vídeo não traz legendas.", 11, VIDEO_APOIO)
                        }
                        Btn("Carregar legenda por endereço (.srt / .vtt)", locked = false) {
                            st.kb = KbTarget("Legenda (.srt ou .vtt)", subUrl ?: "", hint = "https://site.com/legenda.srt") { v -> if (v.contains("://")) { startAt = player.currentPosition; subUrl = v.trim(); say("Carregando legenda…") } }
                        }
                        Btn(if (legBusca == null) "Buscar legenda na internet" else "Buscar de novo", locked = false) {
                            legBusca = emptyList(); legAviso = "Buscando…"
                            LegendasOnline.buscar(req.title) { l, erro -> legBusca = l; legAviso = erro.ifBlank { if (l.isEmpty()) "Nenhuma legenda encontrada." else "" } }
                        }
                        if (legAviso.isNotBlank()) T(legAviso, 11, VIDEO_APOIO)
                        legBusca?.take(6)?.forEach { lg -> Btn("${lg.nome.take(42)} · ${lg.idioma}", locked = false) {
                            legAviso = "Baixando a legenda…"
                            LegendasOnline.link(lg.id) { u, erro -> if (u != null) { startAt = player.currentPosition; subUrl = u; legAviso = ""; say("Carregando legenda…") } else legAviso = erro }
                        } }
                        Opts("Tamanho", linkedMapOf("0" to "Pequena", "1" to "Média", "2" to "Grande", "3" to "Muito grande"), PP.subSize.toString()) { v -> PP.subSize = v.toInt() }
                        Opts("Cor", linkedMapOf("0" to "Branca", "1" to "Amarela"), PP.subColor.toString()) { v -> PP.subColor = v.toInt() }
                        Opts("Fundo", linkedMapOf("0" to "Sem fundo", "1" to "Sombra", "2" to "Caixa escura"), PP.subBg.toString()) { v -> PP.subBg = v.toInt() }
                        T("Legenda da internet: OpenSubtitles, pelo painel LumeStar (idioma em Configurações › Legendas).", 11, VIDEO_APOIO)
                    }
                    "sync" -> {
                        T("⏱ Sincronia de som e imagem", 16, C.fg, FontWeight.Bold)
                        T("Se a boca não bate com a fala: + atrasa o som, − adianta. Fica salvo para os próximos vídeos.", 11, C.muted, lineHeight = 15)
                        Box(Modifier.focusRequester(panelFocus)) {
                            Stepper("Atraso do som", PP.avMs, " ms") { d -> PP.avMs = (PP.avMs + d * 50).coerceIn(-2000, 2000); eng.avDelay.targetMs = PP.avMs; say("Som: ${if (PP.avMs > 0) "+" else ""}${PP.avMs} ms") }
                        }
                        Btn("Voltar para 0 ms", locked = false) { PP.avMs = 0; eng.avDelay.targetMs = 0; say("Sincronia zerada") }
                    }
                    "audio" -> {
                        T("🗣 Áudio e dublagem", 16, C.fg, FontWeight.Bold)
                        val auds = tracksOf(tracks, MC.TRACK_TYPE_AUDIO)
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            T("FAIXA DE ÁUDIO", 10, C.muted, FontWeight.Bold)
                            if (auds.isEmpty()) Box(Modifier.focusRequester(panelFocus).focusable()) { T("Carregando faixas…", 12, VIDEO_APOIO) }
                            auds.forEachIndexed { i, o ->
                                Box(if (i == 0) Modifier.focusRequester(panelFocus) else Modifier) {
                                    Btn(o.label, on = o.selected, locked = false) {
                                        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon().setOverrideForType(TrackSelectionOverride(o.group.mediaTrackGroup, o.index)).build(); say("Áudio: ${o.label}")
                                    }
                                }
                            }
                        }
                        Btn("Carregar áudio/dublagem por endereço", locked = false) {
                            st.kb = KbTarget("Áudio externo (.aac, .ac3, .m4a, .mp3)", audioUrl ?: "", hint = "https://site.com/dublagem.m4a") { v -> if (v.contains("://")) { startAt = player.currentPosition; audioUrl = v.trim(); say("Carregando áudio…") } }
                        }
                        if (audioUrl != null) Btn("Remover áudio externo", locked = false) { startAt = player.currentPosition; audioUrl = null }
                        T("Dublagens avulsas quase nunca existem para baixar. Quando o servidor da sua lista manda mais de um áudio, as faixas aparecem acima.", 11, VIDEO_APOIO)
                    }
                }
            }
        }
        } } // trilho e bloco
        } } // painel
        }
    } }
}

/** Grupo de opções em botões (uma escolhida). */
@Composable
fun Opts(label: String, opts: Map<String, String>, cur: String, locked: Boolean = false, onPick: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        T(label.uppercase(), 10, C.muted, FontWeight.Bold)
        val list = opts.entries.toList()
        list.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { row.forEach { (k, v) -> Btn(v, on = k == cur, locked = locked) { onPick(k) } } }
        }
    }
}

@Composable
fun Stepper(label: String, value: Int, unit: String, locked: Boolean = false, onStep: (Int) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        T(label.uppercase(), 10, C.muted, FontWeight.Bold)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Btn("−", locked = locked) { onStep(-1) }
            Box(Modifier.width(70.dp), contentAlignment = Alignment.Center) { T((if (value > 0) "+" else "") + value + unit, 14, C.fg, FontWeight.Bold) }
            Btn("+", locked = locked) { onStep(1) }
        }
    }
}


/**
 * Gestos do celular no vídeo: toque mostra/esconde os botões; toque duplo nas laterais volta/avança 10 s (no meio pausa);
 * arrastar para cima/baixo à esquerda muda o brilho e à direita o volume; pinça com dois dedos preenche a tela.
 */
private fun touchGestures(ctx: android.content.Context, live: Boolean, zap: (Int) -> Unit, playerToggle: () -> Unit, tap: () -> Unit, seek: (Long) -> Unit, fill: (Boolean) -> Unit, say: (String) -> Unit): Modifier {
    val act = ctx as? android.app.Activity
    val am = ctx.getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
    return Modifier
        .pointerInput(Unit) {
            detectTapGestures(
                // ao vivo: toque à direita próximo canal, à esquerda anterior, no meio mostra os botões
                onTap = { o -> val w = size.width; if (live && o.x > w * .7f) zap(1) else if (live && o.x < w * .3f) zap(-1) else tap() },
                onDoubleTap = { o -> val w = size.width; when { o.x < w * .38f -> seek(-10_000); o.x > w * .62f -> seek(10_000); else -> playerToggle() } })
        }
        .pointerInput(Unit) {
            var left = true; var acc = 0f
            detectVerticalDragGestures(
                onDragStart = { o -> left = o.x < size.width / 2f; acc = 0f },
                onVerticalDrag = { ch, dy ->
                    ch.consume(); acc -= dy
                    val step = size.height / 16f
                    if (kotlin.math.abs(acc) < step) return@detectVerticalDragGestures
                    val n = (acc / step).toInt(); acc -= n * step
                    if (left && act != null) {
                        val lp = act.window.attributes
                        val cur = if (lp.screenBrightness < 0) 0.5f else lp.screenBrightness
                        lp.screenBrightness = (cur + n * 0.0625f).coerceIn(0.05f, 1f); act.window.attributes = lp
                        say("☀ Brilho ${(lp.screenBrightness * 100).toInt()}%")
                    } else {
                        val max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
                        val v = (am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC) + n).coerceIn(0, max)
                        am.setStreamVolume(android.media.AudioManager.STREAM_MUSIC, v, 0)
                        say("🔊 Volume ${v * 100 / maxOf(1, max)}%")
                    }
                })
        }
        .pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false)
                var d0 = 0f
                while (true) {
                    val ev = awaitPointerEvent()
                    val ps = ev.changes.filter { it.pressed }
                    if (ps.isEmpty()) break
                    if (ps.size >= 2) {
                        val d = (ps[0].position - ps[1].position).getDistance()
                        if (d0 == 0f) d0 = d
                        else if (d / d0 > 1.25f) { fill(true); d0 = d; ev.changes.forEach { it.consume() } }
                        else if (d / d0 < 0.8f) { fill(false); d0 = d; ev.changes.forEach { it.consume() } }
                    }
                }
            }
        }
}


/**
 * Um medidor de banda só para o app inteiro: ao trocar de canal, o novo já começa com a velocidade
 * medida no anterior (e, na primeira vez, com uma estimativa alta), então abre direto na qualidade cheia
 * em vez de começar borrado e subir aos poucos.
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
object Bandwidth {
    private var m: androidx.media3.exoplayer.upstream.DefaultBandwidthMeter? = null
    fun get(c: android.content.Context): androidx.media3.exoplayer.upstream.DefaultBandwidthMeter =
        m ?: androidx.media3.exoplayer.upstream.DefaultBandwidthMeter.Builder(c.applicationContext).setInitialBitrateEstimate(20_000_000L).build().also { m = it }
}
