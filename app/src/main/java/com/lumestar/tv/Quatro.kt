package com.lumestar.tv

import android.content.Context
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.annotation.OptIn
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.Presentation
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min

/**
 * "Baixar em 4K": amplia o filme já baixado até caber em 3840 × 2160.
 *
 * Tudo no chip: decodificador → placa gráfica (ampliação) → codificador, sem a imagem passar pelo processador. Antes era o
 * FFmpeg: ampliava no processador (muitas horas por filme) e entregava a imagem num formato (planar) que boa parte dos
 * codificadores recusa — a conversão falhava e o filme ficava na qualidade original quase sem aviso.
 * O FFmpeg ficou só de apoio: refaz o som quando o aparelho não toca o original (AC3, DTS).
 */
@OptIn(UnstableApi::class)
object Quatro {
    class Medida(val largura: Int, val altura: Int, val segundos: Double, val hdr: Boolean)
    /** erro vazio = deu certo. */
    class Fim(val erro: String, val largura: Int = 0, val altura: Int = 0)

    /** Tamanho final: a maior imagem com a mesma proporção que cabe em 4K (lados pares). */
    fun alvo(l: Int, a: Int, maxL: Int = 3840, maxA: Int = 2160): Pair<Int, Int> {
        if (l <= 0 || a <= 0) return maxL to maxA
        val k = min(maxL.toDouble() / l, maxA.toDouble() / a); fun par(v: Double) = (Math.round(v / 2) * 2).toInt()
        return min(maxL, par(l * k)) to min(maxA, par(a * k))
    }
    fun jaE4k(l: Int, a: Int) = l >= 3800 || a >= 2100

    /** Taxa (bits/s): o dobro da original basta, porque ampliar não cria detalhe novo; entre 6 e 16 Mbps em HEVC. */
    fun taxa(bytes: Long, segundos: Double, hevc: Boolean): Int {
        val orig = if (segundos > 0) bytes * 8 / segundos else 4_000_000.0
        return ((orig * 2).coerceIn(6_000_000.0, 16_000_000.0) * if (hevc) 1.0 else 1.5).toInt()
    }
    /** Espaço que o arquivo em 4K vai ocupar (com folga para o som e o índice). */
    fun espaco(taxa: Int, segundos: Double) = ((taxa + 256_000L) / 8.0 * segundos * 1.1).toLong() + 100_000_000L

    /** Só no app de teste: o emulador não grava em 4K; o caminho todo é conferido num tamanho menor. */
    private val teto get() = if (BuildConfig.TESTE) 1280 to 720 else 3840 to 2160

    /** Codificador do chip que grava nesse tamanho: HEVC de preferência (metade do espaço). Null = o aparelho não grava em 4K. */
    fun codificador(l: Int, a: Int): String? = try {
        val todos = MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.filter { it.isEncoder && (BuildConfig.TESTE || doChip(it)) }
        listOf("video/hevc", "video/avc").firstOrNull { mime -> todos.any { c -> c.supportedTypes.any { it.equals(mime, true) } && c.getCapabilitiesForType(mime).videoCapabilities?.isSizeSupported(l / 16 * 16, a / 16 * 16) == true } }
    } catch (e: Throwable) { null }
    private fun doChip(c: MediaCodecInfo) = if (Build.VERSION.SDK_INT >= 29) c.isHardwareAccelerated else !c.name.startsWith("OMX.google", true) && !c.name.startsWith("c2.android", true)
    private val suporte by lazy { codificador(teto.first, teto.second) }
    /** O aparelho consegue gravar em 4K? TV e Fire Stick quase nunca; celular recente, sim. */
    fun disponivel() = suporte != null

    fun medir(f: File): Medida {
        try {
            val i = com.arthenica.ffmpegkit.FFprobeKit.getMediaInformation(f.absolutePath).mediaInformation
            val v = i?.streams?.firstOrNull { it.type == "video" }
            if (v?.width != null) return Medida(v.width.toInt(), v.height.toInt(), i.duration?.toDoubleOrNull() ?: 0.0, v.getStringProperty("color_transfer") in setOf("smpte2084", "arib-std-b67"))
        } catch (e: Throwable) {}
        val m = android.media.MediaMetadataRetriever()
        return try {
            m.setDataSource(f.absolutePath); fun n(k: Int) = m.extractMetadata(k)?.toDoubleOrNull() ?: 0.0
            Medida(n(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH).toInt(), n(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT).toInt(), n(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION) / 1000, false)
        } catch (e: Throwable) { Medida(0, 0, 0.0, false) } finally { try { m.release() } catch (e: Throwable) {} }
    }

    /** Converte [ent] em [sai]. Chamar fora da linha da tela; [cancelado] é consultado o tempo todo. */
    fun converter(ctx: Context, ent: File, sai: File, livre: Long, cancelado: () -> Boolean, progresso: (Int) -> Unit): Fim {
        val m = medir(ent)
        if (m.largura == 0) return Fim("não consegui ler o vídeo")
        val (l, a) = alvo(m.largura, m.altura, teto.first, teto.second)
        val mime = codificador(l, a) ?: suporte ?: return Fim("este aparelho não grava vídeo em 4K")
        val taxa = taxa(ent.length(), m.segundos, mime == "video/hevc"); val precisa = espaco(taxa, m.segundos)
        if (livre < precisa) return Fim("falta espaço: precisa de ${Baixados.gb(precisa)} livres e há ${Baixados.gb(livre)}")
        android.util.Log.i("LumeStar", "4k: ${m.largura}x${m.altura} -> ${l}x$a $mime ${taxa / 1000} kbps${if (m.hdr) " (HDR)" else ""}")
        var r = noChip(ctx, ent, sai, l, a, mime, taxa, m.hdr, cancelado, progresso)
        if (r.erro.isNotEmpty() && !cancelado() && ffmpeg()) {
            // o que mais falha é o som (AC3/DTS sem decodificador) ou o contêiner: refaz só isso, com a imagem intacta, e tenta de novo
            val prep = File(sai.path + ".prep.mp4")
            try {
                if (livre > precisa + ent.length() && refazerSom(ent, prep, cancelado)) { sai.delete(); val r2 = noChip(ctx, prep, sai, l, a, mime, taxa, m.hdr, cancelado, progresso); r = if (r2.erro.isEmpty()) r2 else Fim(r.erro + " · com o som refeito: " + r2.erro) }
            } finally { prep.delete() }
        }
        if (r.erro.isEmpty() && r.largura > 0 && r.largura < l * 9 / 10) return Fim("o codificador só gravou em ${r.largura} × ${r.altura}")
        return r
    }

    private fun ffmpeg() = Build.VERSION.SDK_INT >= 24 && try { com.arthenica.ffmpegkit.FFmpegKitConfig.getFFmpegVersion(); true } catch (e: Throwable) { false }
    private fun refazerSom(ent: File, sai: File, cancelado: () -> Boolean): Boolean {
        val fim = CountDownLatch(1)
        val s = FFmpegKit.executeWithArgumentsAsync(arrayOf("-hide_banner", "-y", "-i", ent.absolutePath, "-map", "0:v:0", "-map", "0:a:0?", "-sn", "-dn", "-c:v", "copy", "-c:a", "aac", "-ac", "2", "-b:a", "192k", "-f", "mp4", sai.absolutePath)) { fim.countDown() }
        while (!fim.await(500, TimeUnit.MILLISECONDS)) if (cancelado()) FFmpegKit.cancel(s.sessionId)
        return ReturnCode.isSuccess(s.returnCode) && sai.length() > 0
    }

    private fun noChip(ctx: Context, ent: File, sai: File, l: Int, a: Int, mime: String, taxa: Int, hdr: Boolean, cancelado: () -> Boolean, progresso: (Int) -> Unit): Fim {
        val tela = Handler(Looper.getMainLooper()); val fim = CountDownLatch(1); var res = Fim("a conversão não começou"); var t: Transformer? = null
        // o conversor do Android pede uma linha com fila de mensagens; o trabalho pesado corre nas linhas dele
        tela.post {
            try {
                val enc = DefaultEncoderFactory.Builder(ctx).setEnableFallback(true).setRequestedVideoEncoderSettings(VideoEncoderSettings.Builder().setBitrate(taxa).build()).build()
                val tr = Transformer.Builder(ctx).setVideoMimeType(mime).setAudioMimeType("audio/mp4a-latm").setEncoderFactory(enc).setMuxerFactory(androidx.media3.transformer.DefaultMuxer.Factory(60_000L))   // aparelho lento: até 60 s sem quadro pronto antes de desistir
                    
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(c: Composition, r: ExportResult) { res = Fim("", r.width, r.height); fim.countDown() }
                        override fun onError(c: Composition, r: ExportResult, e: ExportException) { android.util.Log.w("LumeStar", "4k: falhou", e); res = Fim(e.errorCodeName.removePrefix("ERROR_CODE_").lowercase().replace('_', ' ')); fim.countDown() }
                    }).build()
                val item = EditedMediaItem.Builder(MediaItem.fromUri(android.net.Uri.fromFile(ent))).setEffects(Effects(emptyList(), listOf<Effect>(Presentation.createForWidthAndHeight(l, a, Presentation.LAYOUT_SCALE_TO_FIT)))).build()
                val c = Composition.Builder(listOf(EditedMediaItemSequence(listOf(item)))).apply { if (hdr) setHdrMode(Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL) }.build()
                t = tr; tr.start(c, sai.absolutePath)
            } catch (e: Throwable) { android.util.Log.w("LumeStar", "4k: não começou", e); res = Fim(e.javaClass.simpleName + ": " + (e.message ?: "").take(80)); fim.countDown() }
        }
        val h = ProgressHolder()
        while (!fim.await(1, TimeUnit.SECONDS)) tela.post {
            if (fim.count == 0L) return@post
            if (cancelado()) { try { t?.cancel() } catch (e: Throwable) {}; res = Fim("cancelado"); fim.countDown() }
            else if (t?.getProgress(h) == Transformer.PROGRESS_STATE_AVAILABLE) progresso(h.progress.coerceIn(0, 99))
        }
        return res
    }

    /** "faltam ~25 min", pela velocidade até agora. */
    fun falta(progresso: Int, desdeMs: Long): String {
        if (progresso < 2) return ""
        val min = max(1L, desdeMs * (100 - progresso) / progresso / 60_000)
        return if (min >= 60) "faltam ~${min / 60} h ${min % 60} min" else "faltam ~$min min"
    }
}
