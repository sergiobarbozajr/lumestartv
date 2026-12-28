package com.lumestar.tv

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** O que fazer com o som. voz: 0 desligado · 1 suave · 2 médio · 3 forte · 4 manual (vozDb sobe a fala, fundoDb abaixa o resto); os outros em dB. Tudo zerado = som original, sem tocar em nada. */
data class AjusteDeSom(val voz: Int = 0, val graves: Float = 0f, val medios: Float = 0f, val agudos: Float = 0f, val vozDb: Int = 0, val fundoDb: Int = 0) { val nada get() = voz == 0 && graves == 0f && medios == 0f && agudos == 0f }

const val VOZ_MANUAL = 4
val VOZ_FORCA = linkedMapOf("1" to "Suave", "2" to "Médio", "3" to "Forte", "$VOZ_MANUAL" to "Manual")
private val EQ_V = mapOf("filme" to intArrayOf(4, 0, 2), "musica" to intArrayOf(3, 0, 3), "esporte" to intArrayOf(1, 2, 3), "noturno" to intArrayOf(-4, 2, 0))

/** Junta IA de áudio, equalizador, força da voz, graves e agudos num ajuste só. */
fun ajusteDeSom(ia: String, eq: String, forca: Int, graves: Int, agudos: Int, vozDb: Int = 0, fundoDb: Int = 0): AjusteDeSom {
    val e = EQ_V[eq] ?: intArrayOf(0, 0, 0); var g = e[0] + graves; val m = e[1]; var a = e[2] + agudos
    val f = forca.coerceIn(1, 3)
    val manual = forca == VOZ_MANUAL && (ia == "dialogo" || eq == "voz")
    val voz = when { manual -> if (vozDb == 0 && fundoDb == 0) 0 else VOZ_MANUAL; ia == "dialogo" && eq == "voz" -> min(3, f + 1); ia == "dialogo" || eq == "voz" -> f; ia == "auto" -> 1; else -> 0 }
    if (ia == "cinema") { g += 3; a += 2 } else if (ia == "noturno") g -= 3
    return AjusteDeSom(voz, g.toFloat(), m.toFloat(), a.toFloat(), if (voz == VOZ_MANUAL) vozDb else 0, if (voz == VOZ_MANUAL) fundoDb else 0)
}

private fun db(x: Float) = 20f * log10(max(x, 1e-7f))
private fun ganho(d: Float) = 10f.pow(d / 20f)

/** Filtro de 2ª ordem (fórmulas de R. Bristow-Johnson). */
private class Filtro {
    private var b0 = 1f; private var b1 = 0f; private var b2 = 0f; private var a1 = 0f; private var a2 = 0f; private var z1 = 0f; private var z2 = 0f
    private fun por(n0: Double, n1: Double, n2: Double, d0: Double, d1: Double, d2: Double) { b0 = (n0 / d0).toFloat(); b1 = (n1 / d0).toFloat(); b2 = (n2 / d0).toFloat(); a1 = (d1 / d0).toFloat(); a2 = (d2 / d0).toFloat() }
    fun sino(hz: Int, f: Double, q: Double, g: Float) { val a = 10.0.pow(g / 40.0); val w = 2 * PI * min(f, hz * .45) / hz; val s = sin(w) / (2 * q); val c = cos(w); por(1 + s * a, -2 * c, 1 - s * a, 1 + s / a, -2 * c, 1 - s / a) }
    fun prateleira(hz: Int, f: Double, g: Float, alta: Boolean) {
        val a = 10.0.pow(g / 40.0); val w = 2 * PI * min(f, hz * .45) / hz; val c = if (alta) -cos(w) else cos(w); val s = 2 * sqrt(a) * sin(w) / 2 * sqrt(2.0); val k = if (alta) -1 else 1
        por(a * ((a + 1) - (a - 1) * c + s), k * 2 * a * ((a - 1) - (a + 1) * c), a * ((a + 1) - (a - 1) * c - s), (a + 1) + (a - 1) * c + s, k * -2 * ((a - 1) + (a + 1) * c), (a + 1) + (a - 1) * c - s)
    }
    fun corta(hz: Int, f: Double, alto: Boolean) { val w = 2 * PI * min(f, hz * .45) / hz; val s = sin(w) / sqrt(2.0); val c = cos(w); if (alto) por((1 + c) / 2, -(1 + c), (1 + c) / 2, 1 + s, -2 * c, 1 - s) else por((1 - c) / 2, 1 - c, (1 - c) / 2, 1 + s, -2 * c, 1 - s) }
    fun passa(x: Float): Float { val y = b0 * x + z1; z1 = b1 * x - a1 * y + z2; z2 = b2 * x - a2 * y; if (abs(z1) < 1e-20f) z1 = 0f; if (abs(z2) < 1e-20f) z2 = 0f; return y }
}

/**
 * Filme estéreo: a voz vem misturada com a trilha e não há canal separado para levantar. A rede (VozRede) aponta o que é
 * fala e o resto do meio desce, só enquanto alguém fala. Atrasa o som 20 ms (não se nota); ao ligar e desligar, passa de um
 * caminho para o outro aos poucos. Se o aparelho não der conta, sai sozinha e fica o ajuste simples.
 */
class VozSeparada(private val hz: Int, private val canais: Int, private val relogio: () -> Long = System::nanoTime) {
    private val n = VozRede.N; private val rede = VozRede(); private val entra = FloatArray(n); private val limpa = FloatArray(n); private val pronta = FloatArray(n)
    private val atraso = FloatArray(2 * n * canais); private var at = 0; private var k = 0
    private var mistura = 0f; private var fundo = 1f; private var alvoFundo = 1f; private val passo = 1f / (hz * .08f); private val suave = (1 - Math.exp(-1.0 / (hz * .05))).toFloat()
    private var blocos = 0; private var tempo = 0L; private var tom = 0f
    /** 0 a 1: quanto há de fala agora; sobe rápido e desce devagar, para o fundo não ficar pulando entre as palavras. */
    var fala = 0f; private set
    val ativa get() = mistura > 0f
    /** resto: ganho do que não é fala. ligada = falso desfaz aos poucos. */
    fun processar(x: FloatArray, ini: Int, quadros: Int, ligada: Boolean, resto: Float) {
        val quer = ligada && !pesada; if (!quer && mistura == 0f) { if (k != 0 || at != 0) { k = 0; at = 0; atraso.fill(0f); pronta.fill(0f); entra.fill(0f); fala = 0f; fundo = 1f }; return }
        var i = ini; val dois = canais > 1; val tam = atraso.size
        for (q in 0 until quadros) {
            entra[k] = if (dois) (x[i] + x[i + 1]) * .5f else x[i]
            mistura = if (quer) min(1f, mistura + passo) else max(0f, mistura - passo); val a = mistura
            alvoFundo = 1f + (resto - 1f) * fala; fundo += (alvoFundo - fundo) * suave
            val dE = atraso[at]; val dD = if (dois) atraso[at + 1] else dE; val m = if (dois) (dE + dD) * .5f else dE; val tira = (m - pronta[k]) * (fundo - 1f)
            for (c in 0 until canais) { val d = atraso[at + c]; atraso[at + c] = x[i + c]; x[i + c] = (1 - a) * x[i + c] + a * (if (c < 2) d + tira else d) }
            at += canais; if (at == tam) at = 0; i += canais
            if (++k == n) { k = 0; bloco() }
        }
    }
    private fun bloco() {
        val t = relogio(); rede.processar(entra, limpa); tempo += relogio() - t; System.arraycopy(limpa, 0, pronta, 0, n)
        tom = max(rede.tom, tom * .99f)
        // só a rede não basta: ela toma tiro e chuva forte por fala. Voz também se repete (medido: ruído até 0,21; fala com fundo alto, 0,29 ou mais)
        val f = ((rede.fala - .25f) / .4f).coerceIn(0f, 1f) * ((tom - .21f) / .08f).coerceIn(0f, 1f); fala += (f - fala) * if (f > fala) .6f else .03f
        if (++blocos % 100 == 0) { if (blocos > 100 && tempo > LIMITE * 100 * n * 1e9 / hz) pesada = true; tempo = 0 }
    }
    companion object {
        /** Parte do tempo real que a rede pode ocupar. Acima disso o som poderia falhar. */
        const val LIMITE = .35
        @Volatile var pesada = false
        fun serve(hz: Int) = hz in 44100..48000 && !pesada && VozRede.preparar()
    }
}

/**
 * Destaca a fala, com o som já decodificado. Em 5.1 a voz vem no canal central; em estéreo ela é o que os dois lados têm
 * em comum (o "meio"). Enquanto alguém fala: a voz ganha presença (consoantes, perto de 3 kHz), fala baixa é levantada e
 * o fundo (laterais, grave, efeitos) desce. Sem fala, música e efeitos ficam como estavam. Não acrescenta atraso.
 */
class VozDsp(private val hz: Int, private val canais: Int, comRede: Boolean = true) {
    @Volatile var ajuste = AjusteDeSom()
    //                              suave médio forte
    private val PRESENCA = floatArrayOf(0f, 3f, 6f, 8f)
    private val CORPO = floatArrayOf(0f, 1f, 2f, 3f)
    private val FUNDO = floatArrayOf(0f, -4f, -8f, -12f)
    private val NIVELAR = floatArrayOf(0f, 3f, 6f, 9f)
    private val RESTO = floatArrayOf(1f, .4f, .25f, .16f)
    private val separada = if (comRede && VozSeparada.serve(hz)) VozSeparada(hz, canais) else null
    private val centro = when (canais) { 3, 5, 6, 7, 8 -> 2; else -> -1 }

    // valores em uso; andam aos poucos até o pedido, para não estalar
    private var presenca = 0f; private var corpo = 0f; private var fundo = 0f; private var nivelar = 0f; private var grave = 0f; private var medio = 0f; private var agudo = 0f
    private class Cadeia { val sujeira = Filtro(); val clareza = Filtro(); val corpoGrave = Filtro(); val faixaA = Filtro(); val faixaB = Filtro(); var energia = 0f; var sobe = 0f; var fala = 0f }
    private val cMeio = Cadeia(); private val cCentro = Cadeia()
    private val eqs = Array(canais) { arrayOf(Filtro(), Filtro(), Filtro()) }
    private var temCentro = 0f; private var eCentro = 0f; private var eFrente = 0f; private var pico = 0f; private var conta = 0; 
    // ganhos em uso e pedidos: o de uso anda a cada amostra, sem degrau
    private var gFundo = 1f; private var gCentro = 1f; private var gMeio = 1f; private var pFundo = 1f; private var pCentro = 1f; private var pMeio = 1f; private val anda = 1 - ganhoTempo(.003f)
    private val soltar = ganhoTempo(.12f); private val seg = ganhoTempo(.03f); private val lento = ganhoTempo(.6f)
    private fun ganhoTempo(s: Float) = Math.exp(-1.0 / (hz * s)).toFloat()
    init { for (c in listOf(cMeio, cCentro)) { c.faixaA.corta(hz, 250.0, true); c.faixaB.corta(hz, 4000.0, false) }; afinar() }

    val parado get() = ajuste.nada && listOf(presenca, corpo, fundo, nivelar, grave, medio, agudo).all { it == 0f } && separada?.ativa != true

    private fun rumo(de: Float, para: Float): Float { val passo = .12f; return if (abs(para - de) <= passo) para else de + if (para > de) passo else -passo }
    private fun afinar() {
        for (c in listOf(cMeio, cCentro)) { c.sujeira.sino(hz, 350.0, .9, -presenca * c.fala * .4f); c.clareza.sino(hz, 2800.0, .6, presenca * c.fala); c.corpoGrave.prateleira(hz, 160.0, gGraveDb, false) }
        for (e in eqs) { e[0].prateleira(hz, 160.0, grave, false); e[1].sino(hz, 1000.0, .5, medio); e[2].prateleira(hz, 5500.0, agudo, true) }
    }
    private var gGraveDb = 0f; private var mudo = 0     // amostras com som na frente e nada no centro; -1 = o centro já falou (não troca no meio do filme)
    /** A cada 64 quadros (1,3 ms): aproxima do pedido e decide quanto da fala há agora. */
    private fun controlar() {
        val a = ajuste; val v = a.voz.coerceIn(0, 3)
        val m = a.voz == VOZ_MANUAL; val sobe = a.vozDb.coerceIn(0, 12)
        presenca = rumo(presenca, if (m) sobe * .65f else PRESENCA[v]); corpo = rumo(corpo, if (m) sobe * .35f else CORPO[v]); nivelar = rumo(nivelar, if (m) sobe * .75f else NIVELAR[v])
        fundo = rumo(fundo, if (m) -a.fundoDb.coerceIn(0, 18).toFloat() else FUNDO[v])
        grave = rumo(grave, a.graves); medio = rumo(medio, a.medios); agudo = rumo(agudo, a.agudos)
        if (centro >= 0) { if (eCentro > 1e-9f) mudo = -1 else if (mudo in 0..hz * 4 && eFrente > 1e-7f) mudo += 64; val tem = eCentro > 1e-9f && eCentro > eFrente * .003f; temCentro = (temCentro + if (tem) .02f else -.002f).coerceIn(0f, 1f) }
        for (c in listOf(cMeio, cCentro)) {
            val d = 10f * log10(max(c.energia, 1e-12f))
            val falando = if (c === cMeio && separada?.ativa == true) separada.fala else ((d + 52f) / 10f).coerceIn(0f, 1f); c.fala += (falando - c.fala) * if (falando > c.fala) .03f else .003f
            val alvo = if (d < -55f) 0f else ((-22f - d) * .6f).coerceIn(0f, nivelar) * (if (c === cMeio && separada?.ativa == true) c.fala else 1f); c.sobe += (alvo - c.sobe) * if (alvo < c.sobe) .08f else .006f
        }
        val fala = if (centro >= 0) cCentro.fala * temCentro + cMeio.fala * (1 - temCentro) else cMeio.fala
        pFundo = ganho(fundo * fala); pCentro = ganho(corpo * cCentro.fala + cCentro.sobe); pMeio = ganho(corpo * cMeio.fala + cMeio.sobe); gGraveDb = fundo * fala
        afinar()
    }
    private fun ouvir(c: Cadeia, x: Float) { val f = c.faixaB.passa(c.faixaA.passa(x)); c.energia = seg * c.energia + (1 - seg) * f * f }
    private fun falar(c: Cadeia, x: Float, g: Float) = c.clareza.passa(c.sujeira.passa(x)) * g

    fun processar(x: FloatArray, ini: Int, quadros: Int) {
        if (parado) return
        val pedido = ajuste; separada?.processar(x, ini, quadros, pedido.voz > 0 && (centro < 0 || mudo > hz * 3), if (pedido.voz == VOZ_MANUAL) ganho(pedido.fundoDb.coerceIn(0, 18) * -1.3f) else RESTO[pedido.voz.coerceIn(0, 3)])
        var i = ini
        for (q in 0 until quadros) {
            if (conta-- <= 0) { conta = 63; controlar() }
            gCentro += (pCentro - gCentro) * anda; gMeio += (pMeio - gMeio) * anda; gFundo += (pFundo - gFundo) * anda
            if (canais == 1) { ouvir(cMeio, x[i]); x[i] = falar(cMeio, cMeio.corpoGrave.passa(x[i]), gMeio) }
            else {
                val m = (x[i] + x[i + 1]) * .5f; val s = (x[i] - x[i + 1]) * .5f
                ouvir(cMeio, m)
                // caminho estéreo: o meio é a voz
                val vm = falar(cMeio, cMeio.corpoGrave.passa(m), gMeio); val sm = s * gFundo
                if (centro < 0) { x[i] = vm + sm; x[i + 1] = vm - sm; for (c in 2 until canais) x[i + c] *= gFundo }
                else {
                    val v = x[i + centro]; ouvir(cCentro, v); eCentro = lento * eCentro + (1 - lento) * v * v; eFrente = lento * eFrente + (1 - lento) * (m * m + s * s)
                    val t = temCentro
                    x[i] = t * x[i] * gFundo + (1 - t) * (vm + sm); x[i + 1] = t * x[i + 1] * gFundo + (1 - t) * (vm - sm)
                    x[i + centro] = falar(cCentro, v, gCentro)
                    for (c in 3 until canais) x[i + c] *= gFundo
                }
            }
            // equalizador e limitador (os canais juntos, para a voz não andar de lado)
            var p = 0f
            for (c in 0 until canais) { val e = eqs[c]; val y = e[2].passa(e[1].passa(e[0].passa(x[i + c]))); x[i + c] = y; p = max(p, abs(y)) }
            pico = max(p, pico * soltar)
            if (pico > .96f) { val g = .96f / pico; for (c in 0 until canais) x[i + c] *= g }
            i += canais
        }
    }
}

/** O ajuste pedido nas configurações agora. */
fun ajusteAtual() = ajusteDeSom(PP.audioAi, PP.eq, PP.vozForca, PP.bass, PP.treble, PP.vozDb, PP.fundoDb)

fun usaVoz() = PP.audioAi == "dialogo" || PP.eq == "voz"
/** Escolher a força já liga os Diálogos nítidos: quem mexe no nível quer ouvir a diferença. */
fun escolherForca(v: String) { if (!usaVoz()) PP.audioAi = "dialogo"; PP.vozForca = v.toInt() }
const val AVISO_DIRETO = "Neste vídeo o som vai direto para a TV ou soundbar, e os ajustes não alcançam. Em Configurações › Saída de som, escolha PCM."

/** O usuário pediu um ajuste de propósito. "Automático" não conta: por ele não vale perder o Dolby da soundbar. */
fun ajustePedido(ia: String, eq: String, forca: Int, graves: Int, agudos: Int, vozDb: Int = 0, fundoDb: Int = 0) = !ajusteDeSom(if (ia == "auto") "off" else ia, eq, forca, graves, agudos, vozDb, fundoDb).nada
fun ajustePedido() = PP.audioMode != "direto" && ajustePedido(PP.audioAi, PP.eq, PP.vozForca, PP.bass, PP.treble, PP.vozDb, PP.fundoDb)

/**
 * Som direto (Dolby AC3/E-AC3 mandado como veio para a TV ou soundbar) não passa pelo app, então nenhum ajuste vale nele.
 * Com um ajuste ligado, o app decodifica os formatos que o aparelho sabe decodificar; os outros continuam diretos, para
 * não ficar sem som. Devolve null quando nada muda.
 */
@OptIn(UnstableApi::class)
fun capacidadesParaAjuste(cap: androidx.media3.exoplayer.audio.AudioCapabilities, decodifica: (String) -> Boolean): androidx.media3.exoplayer.audio.AudioCapabilities? {
    val direto = SOM_DIRETO.filter { cap.supportsEncoding(it.key) }; if (direto.isEmpty()) return null
    val fica = direto.filterNot { decodifica(it.value) }.keys; if (fica.size == direto.size) return null
    return androidx.media3.exoplayer.audio.AudioCapabilities((listOf(C.ENCODING_PCM_16BIT) + fica).toIntArray(), cap.maxChannelCount)
}
private val SOM_DIRETO = mapOf(C.ENCODING_AC3 to "audio/ac3", C.ENCODING_E_AC3 to "audio/eac3", C.ENCODING_E_AC3_JOC to "audio/eac3-joc", C.ENCODING_AC4 to "audio/ac4", C.ENCODING_DTS to "audio/vnd.dts", C.ENCODING_DTS_HD to "audio/vnd.dts.hd", C.ENCODING_DOLBY_TRUEHD to "audio/true-hd")
@OptIn(UnstableApi::class)
fun aparelhoDecodifica(mime: String): Boolean = try { androidx.media3.exoplayer.mediacodec.MediaCodecUtil.getDecoderInfos(mime, false, false).isNotEmpty() ||
    (mime == "audio/eac3-joc" && androidx.media3.exoplayer.mediacodec.MediaCodecUtil.getDecoderInfos("audio/eac3", false, false).isNotEmpty()) } catch (e: Throwable) { false }

/** Liga o ajuste ao reprodutor. Com tudo desligado os bytes passam sem mudar. */
@OptIn(UnstableApi::class)
class SomProcessador : BaseAudioProcessor() {
    @Volatile var ajuste = AjusteDeSom(); private var dsp: VozDsp? = null; private var tmp = FloatArray(0)
    /** Quadros de som que passaram por aqui. Parado com o vídeo tocando = o som vai direto para a TV e o ajuste não alcança. */
    @Volatile var quadros = 0L; private set

    override fun onConfigure(f: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (f.encoding != C.ENCODING_PCM_16BIT && f.encoding != C.ENCODING_PCM_FLOAT) throw AudioProcessor.UnhandledAudioFormatException(f)
        return f
    }
    override fun onFlush() { dsp = VozDsp(inputAudioFormat.sampleRate, inputAudioFormat.channelCount) }
    override fun onReset() { dsp = null }

    override fun queueInput(b: ByteBuffer) {
        val tam = b.remaining(); if (tam == 0) return
        val f = inputAudioFormat; val n = tam / f.bytesPerFrame; quadros += n
        val out = replaceOutputBuffer(tam); val d = dsp?.also { it.ajuste = ajuste }
        if (d == null || d.parado) { out.put(b); out.flip(); return }
        val k = n * f.channelCount; if (tmp.size < k) tmp = FloatArray(k)
        val p16 = f.encoding == C.ENCODING_PCM_16BIT
        if (p16) for (i in 0 until k) tmp[i] = b.short / 32768f else for (i in 0 until k) tmp[i] = b.float
        d.processar(tmp, 0, n)
        if (p16) for (i in 0 until k) out.putShort((tmp[i] * 32767f).toInt().coerceIn(-32768, 32767).toShort()) else for (i in 0 until k) out.putFloat(tmp[i])
        b.position(b.limit()); out.flip()
    }
}
