package com.lumestar.tv

import android.content.Intent
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C as MC
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.TeeAudioProcessor
import java.nio.ByteBuffer
import java.nio.ByteOrder
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/**
 * Rádio em segundo plano: continua tocando fora do app (como o Spotify), com controle na notificação,
 * no controle remoto e no fone. Só a rádio usa isto; vídeo e canal param ao sair do app.
 */
@UnstableApi
class RadioService : MediaSessionService() {
    private var session: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        // o som passa por um "espião" (TeeAudioProcessor) que mede o grave para as ondas da tela de reprodução;
        // ele só lê o áudio que já está tocando: não muda o som e não precisa de permissão de microfone
        val fabrica = object : DefaultRenderersFactory(this) {
            override fun buildAudioSink(context: android.content.Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean): AudioSink =
                DefaultAudioSink.Builder(context).setAudioProcessors(arrayOf(TeeAudioProcessor(Grave))).build()
        }
        val p = ExoPlayer.Builder(this, fabrica)
            .setAudioAttributes(AudioAttributes.Builder().setUsage(MC.USAGE_MEDIA).setContentType(MC.AUDIO_CONTENT_TYPE_MUSIC).build(), true)
            .setHandleAudioBecomingNoisy(true)
            // rádio ao vivo começa com 0,8 s guardado (o padrão do player, feito para vídeo, espera 2,5 s)
            .setLoadControl(androidx.media3.exoplayer.DefaultLoadControl.Builder().setBufferDurationsMs(15_000, 50_000, 800, 2_000).build())
            .build()
        // música tocando agora (metadado ICY que a rádio manda): vai para o mini player
        p.addListener(object : androidx.media3.common.Player.Listener {
            override fun onMetadata(m: androidx.media3.common.Metadata) {
                for (i in 0 until m.length()) {
                    val e = m.get(i)
                    if (e is androidx.media3.extractor.metadata.icy.IcyInfo) e.title?.trim()?.takeIf { it.isNotBlank() }?.let { Radio.faixa = it }
                }
            }
        })
        session = MediaSession.Builder(this, p).build()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        session?.run { player.release(); release() }
        session = null
        super.onDestroy()
    }
}

/**
 * Medidor do grave (bumbo, surdo, baixo) da rádio tocando: filtro passa-baixa (~150 Hz) e envelope com ataque rápido
 * e queda suave, normalizado pelo pico recente. Resultado 0..1 em [Radio.grave], lido pelas ondas a cada quadro.
 * Roda na linha de áudio do player e não aloca nada por pedaço de som.
 */
@UnstableApi
object Grave : TeeAudioProcessor.AudioBufferSink {
    private var taxa = 44100; private var canais = 2; private var pcm16 = true
    private var lp = 0f; private var a = .02f
    private var env = 0f; private var pico = 1e-4f
    override fun flush(sampleRateHz: Int, channelCount: Int, encoding: Int) {
        taxa = sampleRateHz.coerceAtLeast(8000); canais = channelCount.coerceAtLeast(1); pcm16 = encoding == MC.ENCODING_PCM_16BIT
        a = (2 * Math.PI * 150.0 / taxa).toFloat().coerceIn(.001f, .5f); lp = 0f; env = 0f
    }
    override fun handleBuffer(buffer: ByteBuffer) {
        if (!pcm16) return
        val b = buffer.duplicate().order(ByteOrder.nativeOrder())
        var soma = 0f; var n = 0
        while (b.remaining() >= 2 * canais) {
            var m = 0f
            for (c in 0 until canais) m += b.short.toFloat()
            m /= canais * 32768f
            lp += a * (m - lp)
            soma += lp * lp; n++
        }
        if (n == 0) return
        val rms = kotlin.math.sqrt(soma / n)
        // ataque rápido (a batida aparece na hora), queda suave; o pico se adapta ao volume da rádio
        env = if (rms > env) env + (rms - env) * .6f else env * .86f
        pico = maxOf(env, pico * .9995f, 1e-4f)
        Radio.grave = (env / pico).coerceIn(0f, 1f)
    }
}
