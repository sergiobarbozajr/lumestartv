package com.lumestar.tv

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.RawResourceDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

/**
 * Abertura 2.0 (0.16.4): buraco negro → encolhe e vira estrela → explosão com raios → as letras nascem da fumaça com faíscas →
 * logotipo LumeStarTV, que fica parado até o estrondo final se apagar (9,6 s). Três versões prontas, escolhidas pelo aparelho:
 * - celular em pé: res/raw/abertura_celular.mp4 (1080×1920, buraco negro e explosão de perto; o nome recua para caber inteiro);
 * - TV 4K com a versão Full e decodificador 4K: res/raw/abertura_4k.mp4 (3840×2160, só existe na Full);
 * - demais: res/raw/abertura.mp4 (1920×1080).
 * Encaixe pela proporção da tela: em telas mais estreitas que 16:9 (celular em pé) aparece a largura inteira,
 * sem cortar o nome. Se o vídeo não tocar, cai na abertura antiga desenhada em código.
 * Som (0.16.1): o vídeo toca mudo e a trilha gerada em código (Synth.introTrack3D) toca junto, nos tempos de Abertura3D.
 */
/** Qual vídeo de abertura serve neste aparelho (celular em pé, TV 4K na Full, ou Full HD). */
fun videoAbertura(ctx: android.content.Context): Int {
    val dm = ctx.resources.displayMetrics
    if (dm.heightPixels > dm.widthPixels) return R.raw.abertura_celular
    val id4k = ctx.resources.getIdentifier("abertura_4k", "raw", ctx.packageName)   // só a Full traz o 4K
    if (id4k != 0 && tela4k(ctx) && decodifica4k()) return id4k
    return R.raw.abertura
}

private fun tela4k(ctx: android.content.Context): Boolean = try {
    val d = (ctx.getSystemService(android.content.Context.DISPLAY_SERVICE) as android.hardware.display.DisplayManager).getDisplay(android.view.Display.DEFAULT_DISPLAY)
    val modos = if (android.os.Build.VERSION.SDK_INT >= 23) d.supportedModes.toList() else emptyList()
    modos.any { maxOf(it.physicalWidth, it.physicalHeight) >= 3840 }
} catch (e: Throwable) { false }

private fun decodifica4k(): Boolean = try {
    android.media.MediaCodecList(android.media.MediaCodecList.REGULAR_CODECS).codecInfos.any { ci ->
        !ci.isEncoder && ci.supportedTypes.any { it.equals("video/hevc", true) } &&
            ci.getCapabilitiesForType("video/hevc").videoCapabilities?.areSizeAndRateSupported(3840, 2160, 24.0) == true
    }
} catch (e: Throwable) { false }

@OptIn(UnstableApi::class)
@Composable
fun IntroScreen(soundOn: Boolean, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val done by rememberUpdatedState(onDone)
    var reserva by remember { mutableStateOf(false) }
    if (reserva) { IntroCanvas(soundOn, onDone); return }
    var comecou by remember { mutableStateOf(false) }
    val video = remember { videoAbertura(ctx) }
    // 0.16.5 (aprovado no Studio): na TV o vídeo novo traz o próprio som (explosão + logo); no celular segue a trilha gerada
    val somDoVideo = video != R.raw.abertura_celular
    // só para o relatório de erro: qual decodificador o aparelho escolheu e o formato que entrou nele
    val diag = remember { mutableMapOf<String, String>() }
    val player = remember {
        ExoPlayer.Builder(ctx).build().apply {
            setMediaItem(MediaItem.fromUri(RawResourceDataSource.buildRawResourceUri(video)))
            volume = if (somDoVideo && soundOn && Sfx.enabled) Sfx.gain else 0f   // som do vídeo no volume escolhido no app
            repeatMode = Player.REPEAT_MODE_OFF
            playWhenReady = true
            prepare()
        }
    }
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onPlaybackStateChanged(s: Int) { if (s == Player.STATE_ENDED) done() }
            override fun onRenderedFirstFrame() { comecou = true }
            override fun onPlayerError(error: PlaybackException) {
                // relatório com o decodificador usado e a cadeia de causas (ex.: CodecException do chip), para separar
                // vídeo (Full HD, em pé ou 4K) acima do decodificador, decodificador ocupado ou defeito do chip antes de corrigir
                Reporter.evento(ctx, "abertura", "vídeo da abertura não tocou (${error.errorCodeName}); usei a abertura em código\n" +
                    "decodificador: ${diag["decoder"] ?: "nenhum iniciado"} · formato: ${diag["formato"] ?: "?"}\ncausas: ${PlayerDiag.causas(error)}", null)
                reserva = true
            }
        }
        val a = object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            override fun onVideoDecoderInitialized(t: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, nome: String, ms: Long, d: Long) { diag["decoder"] = nome }
            override fun onVideoInputFormatChanged(t: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, f: androidx.media3.common.Format, r: androidx.media3.exoplayer.DecoderReuseEvaluation?) {
                diag["formato"] = listOfNotNull(f.codecs, if (f.height > 0) "${f.width}x${f.height}" else null).joinToString(" ")
            }
        }
        player.addListener(l)
        player.addAnalyticsListener(a)
        onDispose { player.removeListener(l); player.removeAnalyticsListener(a); player.release(); Sfx.stopLong() }
    }
    // som da abertura: toca a trilha gerada junto com a imagem. Na primeira vez depois de instalar
    // ela ainda está sendo gerada; quando fica pronta, entra já no ponto em que o vídeo está.
    LaunchedEffect(comecou) {
        if (!comecou || !soundOn || somDoVideo) return@LaunchedEffect
        var espera = 0
        while (Tracks.intro3d == null && espera < 60) { delay(100); espera++ }
        val pcm = Tracks.intro3d ?: run { Reporter.evento(ctx, "abertura", "trilha da abertura não ficou pronta a tempo", null); return@LaunchedEffect }
        Sfx.playLong(pcm, player.currentPosition / 1000f)
    }
    // aparelho que não mostra o primeiro quadro em 4 s: abertura em código
    LaunchedEffect(Unit) { delay(4000); if (!comecou) reserva = true }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            factory = { c -> PlayerView(c).apply {
                useController = false
                resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                setShutterBackgroundColor(android.graphics.Color.BLACK)
                setBackgroundColor(android.graphics.Color.BLACK)
                this.player = player
            } },
            modifier = Modifier.fillMaxSize()
        )
    }
}

/**
 * Cenário em vídeo (temas da Rádio, 0.16.3): vídeo curto, mudo e em loop, cobrindo a tela.
 * Em aparelho fraco (Perf.lite) ou se o vídeo falhar, fica a imagem parada do mesmo cenário.
 */
@OptIn(UnstableApi::class)
@Composable
fun VideoFundo(video: Int, poster: Int, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    var falhou by remember(video) { mutableStateOf(Perf.lite) }
    var pronto by remember(video) { mutableStateOf(false) }
    Box(modifier.background(Color.Black)) {
        androidx.compose.foundation.Image(androidx.compose.ui.res.painterResource(poster), null, Modifier.fillMaxSize(), contentScale = androidx.compose.ui.layout.ContentScale.Crop)
        if (!falhou) {
            val player = remember(video) {
                ExoPlayer.Builder(ctx).build().apply {
                    setMediaItem(MediaItem.fromUri(RawResourceDataSource.buildRawResourceUri(video)))
                    repeatMode = Player.REPEAT_MODE_ONE
                    volume = 0f            // cenário sem som: o áudio é o da rádio
                    playWhenReady = true
                    prepare()
                }
            }
            DisposableEffect(player) {
                val l = object : Player.Listener {
                    override fun onRenderedFirstFrame() { pronto = true }
                    override fun onPlayerError(error: PlaybackException) { falhou = true }
                }
                player.addListener(l)
                onDispose { player.removeListener(l); player.release() }
            }
            AndroidView(
                factory = { c -> PlayerView(c).apply { useController = false; resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM; setShutterBackgroundColor(android.graphics.Color.TRANSPARENT); this.player = player; isFocusable = false; isFocusableInTouchMode = false } },
                modifier = Modifier.fillMaxSize().alpha(if (pronto) 1f else 0f)
            )
        }
    }
}

