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
 * Abertura 0.16.1: buraco negro em 3D com disco de gás com volume (a luz curvada pela gravidade) → big bang → tela escura →
 * gotas de vidro formando "LumeStarTV" com a luz saindo do L e interferência que termina num apagão (13,45 s).
 * O 3D é pesado demais para calcular ao vivo num aparelho de TV simples, por isso a cena foi gravada
 * uma vez em vídeo (res/raw/abertura.mp4, 1280×720, 30 quadros por segundo) e aqui só é tocada.
 * Encaixe pela proporção da tela: em telas mais estreitas que 16:9 (celular em pé) aparece a largura inteira,
 * sem cortar o nome. Se o vídeo não tocar, cai na abertura antiga desenhada em código.
 * Som (0.16.1): o vídeo toca mudo e a trilha gerada em código (Synth.introTrack3D) toca junto, nos tempos de Abertura3D.
 */
@OptIn(UnstableApi::class)
@Composable
fun IntroScreen(soundOn: Boolean, onDone: () -> Unit) {
    val ctx = LocalContext.current
    val done by rememberUpdatedState(onDone)
    var reserva by remember { mutableStateOf(false) }
    if (reserva) { IntroCanvas(soundOn, onDone); return }
    var comecou by remember { mutableStateOf(false) }
    val player = remember {
        ExoPlayer.Builder(ctx).build().apply {
            setMediaItem(MediaItem.fromUri(RawResourceDataSource.buildRawResourceUri(R.raw.abertura)))
            volume = 0f   // o som vem da trilha gerada (Sfx), que respeita o volume escolhido no app
            repeatMode = Player.REPEAT_MODE_OFF
            playWhenReady = true
            prepare()
        }
    }
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onPlaybackStateChanged(s: Int) { if (s == Player.STATE_ENDED) done() }
            override fun onRenderedFirstFrame() { comecou = true }
            override fun onPlayerError(error: PlaybackException) { Reporter.evento(ctx, "abertura", "vídeo da abertura não tocou (${error.errorCodeName}); usei a abertura em código", null); reserva = true }
        }
        player.addListener(l)
        onDispose { player.removeListener(l); player.release(); Sfx.stopLong() }
    }
    // som da abertura: toca a trilha gerada junto com a imagem. Na primeira vez depois de instalar
    // ela ainda está sendo gerada; quando fica pronta, entra já no ponto em que o vídeo está.
    LaunchedEffect(comecou) {
        if (!comecou || !soundOn) return@LaunchedEffect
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
