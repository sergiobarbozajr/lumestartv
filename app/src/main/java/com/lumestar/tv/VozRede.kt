package com.lumestar.tv

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Rede neural que separa a fala do resto (RNNoise v0.1, de J.-M. Valin/Xiph, licença BSD em resources/voz), reescrita em
 * Kotlin para rodar em qualquer aparelho sem biblioteca nativa. VozRedeTest compara com o programa original em C.
 * Recebe blocos de 480 amostras (10 ms em 48 kHz) e devolve só a fala, 480 amostras atrasada.
 */
class VozRede {
    /** Chance de haver fala no último bloco (0 a 1). */
    var fala = 0f; private set
    /** Quanto o som se repete como uma voz sustentada (0 a 1). Tiro, chuva e vento ficam baixos. */
    val tom get() = ultGanho

    private val analise = FloatArray(N); private val sintese = FloatArray(N); private val cepstro = Array(8) { FloatArray(B) }; private var vez = 0
    private val passado = FloatArray(1728); private var ultGanho = 0f; private var ultPeriodo = 0; private var hp0 = 0f; private var hp1 = 0f
    private val estVoz = FloatArray(24); private val estRuido = FloatArray(48); private val estLimpa = FloatArray(96)
    // memória de trabalho: nada é criado por bloco, para o coletor de lixo não engasgar o som
    private val x = FloatArray(N); private val re = FloatArray(W); private val im = FloatArray(W); private val or = FloatArray(W); private val oi = FloatArray(W)
    private val xr = FloatArray(F); private val xi = FloatArray(F); private val pr = FloatArray(F); private val pi = FloatArray(F)
    private val ex = FloatArray(B); private val ep = FloatArray(B); private val exp = FloatArray(B); private val nova = FloatArray(B); private val g = FloatArray(B); private val r = FloatArray(B)
    private val ly = FloatArray(B); private val tmp = FloatArray(B); private val f = FloatArray(42); private val porRaia = FloatArray(F)
    private val meio = FloatArray(864); private val x4 = FloatArray(240); private val y4 = FloatArray(387); private val corr = FloatArray(294); private val yyT = FloatArray(385); private val melhor = IntArray(2)
    private val densa = FloatArray(24); private val entRuido = FloatArray(90); private val entLimpa = FloatArray(114); private val vad = FloatArray(1)
    private val ac = FloatArray(5); private val lpc = FloatArray(4)
    private val gz = FloatArray(96); private val gr = FloatArray(96); private val gh = FloatArray(96)

    fun processar(entra: FloatArray, sai: FloatArray) {
        for (i in 0 until N) { val v = entra[i] * 32768f; val y = v + hp0; hp0 = (hp1 + (-2.0 * v - -1.99599f.toDouble() * y)).toFloat(); hp1 = (v.toDouble() - 0.99600f.toDouble() * y).toFloat(); x[i] = y }
        val silencio = tracos()
        if (!silencio) { rede(); reforcarTom(); interpolar(g); porRaia[0] = g[0]; for (k in 0 until F) { xr[k] *= porRaia[k]; xi[k] *= porRaia[k] } } else fala = 0f
        // volta para o tempo: o espectro é simétrico e a transformada direta, lida de trás para a frente, é a inversa
        for (k in 0 until F) { re[k] = xr[k]; im[k] = xi[k] }; for (k in F until W) { re[k] = xr[W - k]; im[k] = -xi[W - k] }
        fft()
        for (i in 0 until N) { val a = or[if (i == 0) 0 else W - i] * JANELA[i]; sai[i] = (a + sintese[i]) / 32768f }
        for (i in 0 until N) sintese[i] = or[N - i] * JANELA[N - 1 - i]
    }

    private fun tracos(): Boolean {
        System.arraycopy(passado, N, passado, 0, 1728 - N); System.arraycopy(x, 0, passado, 1728 - N, N)
        val periodo = altura()
        // as duas transformadas reais (o som e ele mesmo um período de voz atrás) saem de uma só complexa
        for (i in 0 until N) {
            re[i] = analise[i] * JANELA[i]; re[N + i] = x[i] * JANELA[N - 1 - i]
            im[i] = passado[1728 - W - periodo + i] * JANELA[i]; im[N + i] = passado[1728 - W - periodo + N + i] * JANELA[N - 1 - i]
        }
        System.arraycopy(x, 0, analise, 0, N); fft()
        for (k in 0 until F) { val j = if (k == 0) 0 else W - k; val e = .5f / W
            xr[k] = (or[k] + or[j]) * e; xi[k] = (oi[k] - oi[j]) * e; pr[k] = (oi[k] + oi[j]) * e; pi[k] = (or[j] - or[k]) * e }
        energia(ex, xr, xi, xr, xi); energia(ep, pr, pi, pr, pi); energia(exp, xr, xi, pr, pi)
        for (b in 0 until B) exp[b] = (exp[b] / sqrt(.001 + ex[b] * ep[b])).toFloat()
        dct(tmp, exp); for (i in 0 until 6) f[34 + i] = tmp[i]; f[34] -= 1.3f; f[35] -= .9f; f[40] = .01f * (periodo - 300)
        var topo = -2f; var segue = -2f; var e = 0f
        for (b in 0 until B) { ly[b] = max(topo - 7, max(segue - 1.5f, log10(1e-2 + ex[b]).toFloat())); topo = max(topo, ly[b]); segue = max(segue - 1.5f, ly[b]); e += ex[b] }
        if (e < .04f) return true
        dct(tmp, ly); tmp[0] -= 12f; tmp[1] -= 4f
        val c0 = cepstro[vez]; val c1 = cepstro[(vez + 7) % 8]; val c2 = cepstro[(vez + 6) % 8]
        for (b in 0 until B) { c0[b] = tmp[b]; f[b] = tmp[b] }; vez = (vez + 1) % 8
        for (i in 0 until 6) { f[i] = c0[i] + c1[i] + c2[i]; f[B + i] = c0[i] - c2[i]; f[B + 6 + i] = c0[i] - 2 * c1[i] + c2[i] }
        var varia = 0f
        for (i in 0 until 8) { var menor = 1e15f; for (j in 0 until 8) if (j != i) { var d = 0f; for (k in 0 until B) { val t = cepstro[i][k] - cepstro[j][k]; d += t * t }; menor = min(menor, d) }; varia += menor }
        f[41] = varia / 8 - 2.1f
        return false
    }

    // ---- altura da voz ----
    private fun altura(): Int {
        for (i in 1 until 864) meio[i] = .5f * (.5f * (passado[2 * i - 1] + passado[2 * i + 1 - (if (2 * i + 1 > 1727) 1 else 0)]) + passado[2 * i]); meio[0] = .5f * (.5f * passado[1] + passado[0])
        for (k in 0..4) { var s = 0f; for (i in k until 864) s += meio[i] * meio[i - k]; ac[k] = s }
        ac[0] *= 1.0001f; for (i in 1..4) ac[i] -= ac[i] * (.008f * i) * (.008f * i)
        lpc.fill(0f); var erro = ac[0]
        if (ac[0] != 0f) for (i in 0 until 4) {
            var rr = 0f; for (j in 0 until i) rr += lpc[j] * ac[i - j]; rr += ac[i + 1]; val q = -rr / erro; lpc[i] = q
            for (j in 0 until (i + 1 shr 1)) { val a = lpc[j]; val b = lpc[i - 1 - j]; lpc[j] = a + q * b; lpc[i - 1 - j] = b + q * a }
            erro -= q * q * erro; if (erro < .001f * ac[0]) break
        }
        var t = 1f; for (i in 0 until 4) { t *= .9f; lpc[i] *= t }
        val l0 = lpc[0] + .8f; val l1 = lpc[1] + .8f * lpc[0]; val l2 = lpc[2] + .8f * lpc[1]; val l3 = lpc[3] + .8f * lpc[2]; val l4 = .8f * lpc[3]
        var m0 = 0f; var m1 = 0f; var m2 = 0f; var m3 = 0f; var m4 = 0f
        for (i in 0 until 864) { val v = meio[i]; meio[i] = v + l0 * m0 + l1 * m1 + l2 * m2 + l3 * m3 + l4 * m4; m4 = m3; m3 = m2; m2 = m1; m1 = m0; m0 = v }
        // busca grossa (1/4 das amostras) e depois fina em volta dos dois melhores
        val maximo = 768 - 180
        for (j in 0 until 240) x4[j] = meio[384 + 2 * j]; for (j in 0 until 387) y4[j] = meio[2 * j]
        for (i in 0 until maximo / 4) corr[i] = produto(x4, 0, y4, i, 240)
        doisMelhores(y4, 240, maximo / 4)
        for (i in 0 until maximo / 2) corr[i] = if (abs(i - 2 * melhor[0]) > 2 && abs(i - 2 * melhor[1]) > 2) 0f else max(-1f, produto(meio, 384, meio, i, 480))
        doisMelhores(meio, 480, maximo / 2)
        val b0 = melhor[0]; val d = if (b0 > 0 && b0 < maximo / 2 - 1) desvio(corr[b0 - 1], corr[b0], corr[b0 + 1]) else 0
        return semDobro(768 - (2 * b0 - d))
    }
    private fun desvio(a: Float, b: Float, c: Float) = if (c - a > .7f * (b - a)) 1 else if (a - c > .7f * (b - c)) -1 else 0
    private fun produto(a: FloatArray, ia: Int, b: FloatArray, ib: Int, n: Int): Float { var s = 0f; for (i in 0 until n) s += a[ia + i] * b[ib + i]; return s }
    private fun doisMelhores(y: FloatArray, n: Int, ate: Int) {
        var syy = 1f; var n0 = -1f; var n1 = -1f; var d0 = 0f; var d1 = 0f; melhor[0] = 0; melhor[1] = 1
        for (j in 0 until n) syy += y[j] * y[j]
        for (i in 0 until ate) {
            if (corr[i] > 0) { val c = corr[i] * 1e-12f; val q = c * c
                if (q * d1 > n1 * syy) { if (q * d0 > n0 * syy) { n1 = n0; d1 = d0; melhor[1] = melhor[0]; n0 = q; d0 = syy; melhor[0] = i } else { n1 = q; d1 = syy; melhor[1] = i } } }
            syy = max(1f, syy + y[i + n] * y[i + n] - y[i] * y[i])
        }
    }
    private fun ganhoTom(xy: Float, xx: Float, yy: Float) = (xy / sqrt(1.0 + xx * yy)).toFloat()
    /** O período achado pode ser múltiplo do verdadeiro: confere as frações. */
    private fun semDobro(p0: Int): Int {
        val maxP = 384; val minP = 30; val n = 480; val o = 384; val t0 = min(p0 / 2, maxP - 1); val antes = ultPeriodo / 2; var t = t0
        val xx = produto(meio, o, meio, o, n); var xy = produto(meio, o, meio, o - t0, n); yyT[0] = xx; var yy = xx
        for (i in 1..maxP) { yy += meio[o - i] * meio[o - i] - meio[o + n - i] * meio[o + n - i]; yyT[i] = max(0f, yy) }
        yy = yyT[t0]; var mxy = xy; var myy = yy; val g0 = ganhoTom(xy, xx, yy); var gg = g0
        for (k in 2..15) {
            val t1 = (2 * t0 + k) / (2 * k); if (t1 < minP) break
            val tb = if (k == 2) (if (t1 + t0 > maxP) t0 else t0 + t1) else (2 * CONFERE[k] * t0 + k) / (2 * k)
            xy = .5f * (produto(meio, o, meio, o - t1, n) + produto(meio, o, meio, o - tb, n)); yy = .5f * (yyT[t1] + yyT[tb]); val g1 = ganhoTom(xy, xx, yy)
            val cont = if (abs(t1 - antes) <= 1) ultGanho else if (abs(t1 - antes) <= 2 && 5 * k * k < t0) .5f * ultGanho else 0f
            val lim = if (t1 < 3 * minP) max(.4f, .85f * g0 - cont) else if (t1 < 2 * minP) max(.5f, .9f * g0 - cont) else max(.3f, .7f * g0 - cont)
            if (g1 > lim) { mxy = xy; myy = yy; t = t1; gg = g1 }
        }
        mxy = max(0f, mxy); val pg = if (myy <= mxy) 1f else mxy / (myy + 1)
        val d = desvio(produto(meio, o, meio, o - (t - 1), n), produto(meio, o, meio, o - t, n), produto(meio, o, meio, o - (t + 1), n))
        ultGanho = min(pg, gg); ultPeriodo = max(60, 2 * t + d); return ultPeriodo
    }

    // ---- faixas de frequência ----
    private fun energia(sai: FloatArray, ar: FloatArray, ai: FloatArray, br: FloatArray, bi: FloatArray) {
        sai.fill(0f)
        for (b in 0 until B - 1) { val ini = FAIXA[b] * 4; val n = FAIXA[b + 1] * 4 - ini; for (j in 0 until n) { val q = j.toFloat() / n; val t = ar[ini + j] * br[ini + j] + ai[ini + j] * bi[ini + j]; sai[b] += (1 - q) * t; sai[b + 1] += q * t } }
        sai[0] *= 2f; sai[B - 1] *= 2f
    }
    private fun interpolar(v: FloatArray) { porRaia.fill(0f); for (b in 0 until B - 1) { val ini = FAIXA[b] * 4; val n = FAIXA[b + 1] * 4 - ini; for (j in 0 until n) { val q = j.toFloat() / n; porRaia[ini + j] = (1 - q) * v[b] + q * v[b + 1] } } }
    private fun dct(sai: FloatArray, e: FloatArray) { for (i in 0 until B) { var s = 0f; for (j in 0 until B) s += e[j] * DCT[j * B + i]; sai[i] = (s * sqrt(2.0 / 22)).toFloat() } }
    /** Limpa o ruído entre os harmônicos da voz. */
    private fun reforcarTom() {
        for (b in 0 until B) { val e2 = exp[b] * exp[b]; val g2 = g[b] * g[b]; val v = if (exp[b] > g[b]) 1f else (e2 * (1 - g2) / (.001 + g2 * (1 - e2))).toFloat(); r[b] = (sqrt(v.coerceIn(0f, 1f)) * sqrt(ex[b] / (1e-8 + ep[b]))).toFloat() }
        interpolar(r); for (k in 0 until F) { xr[k] += porRaia[k] * pr[k]; xi[k] += porRaia[k] * pi[k] }
        energia(nova, xr, xi, xr, xi); for (b in 0 until B) r[b] = sqrt(ex[b] / (1e-8 + nova[b])).toFloat()
        interpolar(r); for (k in 0 until F) { xr[k] *= porRaia[k]; xi[k] *= porRaia[k] }
    }

    // ---- rede ----
    private fun sig(v: Float) = .5f + .5f * tanh(.5f * v)
    private fun densa(p: Densa, e: FloatArray, sai: FloatArray) { for (i in 0 until p.n) { var s = p.vies[i]; val o = i * p.m; for (j in 0 until p.m) s += p.w[o + j] * e[j]; sai[i] = if (p.tanh) tanh(s) else sig(s) } }
    private fun gru(p: Gru, est: FloatArray, e: FloatArray) {
        val n = p.n; val m = p.m
        fun soma(q: Int, i: Int, comR: Boolean): Float { val k = q * n + i; var s = p.vies[k]; val a = k * m; for (j in 0 until m) s += p.w[a + j] * e[j]; val b = k * n; if (comR) for (j in 0 until n) s += p.r[b + j] * est[j] * gr[j] else for (j in 0 until n) s += p.r[b + j] * est[j]; return s }
        for (i in 0 until n) gz[i] = sig(soma(0, i, false)); for (i in 0 until n) gr[i] = sig(soma(1, i, false))
        for (i in 0 until n) { val s = soma(2, i, true); val v = if (p.tanh) tanh(s) else max(0f, s); gh[i] = gz[i] * est[i] + (1 - gz[i]) * v }
        System.arraycopy(gh, 0, est, 0, n)
    }
    private fun rede() {
        densa(P.entrada, f, densa); gru(P.voz, estVoz, densa); densa(P.saiVoz, estVoz, vad); fala = vad[0]
        System.arraycopy(densa, 0, entRuido, 0, 24); System.arraycopy(estVoz, 0, entRuido, 24, 24); System.arraycopy(f, 0, entRuido, 48, 42); gru(P.ruido, estRuido, entRuido)
        System.arraycopy(estVoz, 0, entLimpa, 0, 24); System.arraycopy(estRuido, 0, entLimpa, 24, 48); System.arraycopy(f, 0, entLimpa, 72, 42); gru(P.limpa, estLimpa, entLimpa)
        densa(P.sai, estLimpa, g)
    }

    /** Transformada de Fourier de 960 pontos (4·4·4·3·5), de (re, im) para (or, oi). */
    private fun fft() { passo(0, 0, 1, W) }
    private fun passo(sai: Int, ent: Int, salto: Int, n: Int) {
        if (n == 1) { or[sai] = re[ent]; oi[sai] = im[ent]; return }
        val p = if (n % 4 == 0) 4 else if (n % 3 == 0) 3 else 5; val m = n / p
        for (q in 0 until p) passo(sai + q * m, ent + q * salto, salto * p, m)
        for (k in 0 until m) {
            when (p) {
                4 -> { val a = sai + k; val b = a + m; val c = b + m; val d = c + m
                    val br = tr(b, k * salto); val bi = ti(b, k * salto); val cr = tr(c, 2 * k * salto); val ci = ti(c, 2 * k * salto); val dr = tr(d, 3 * k * salto); val di = ti(d, 3 * k * salto)
                    val ar = or[a]; val ai = oi[a]; val s0r = ar + cr; val s0i = ai + ci; val s1r = ar - cr; val s1i = ai - ci; val s2r = br + dr; val s2i = bi + di; val s3r = br - dr; val s3i = bi - di
                    or[a] = s0r + s2r; oi[a] = s0i + s2i; or[c] = s0r - s2r; oi[c] = s0i - s2i; or[b] = s1r + s3i; oi[b] = s1i - s3r; or[d] = s1r - s3i; oi[d] = s1i + s3r }
                else -> { for (q in 0 until p) { vr[q] = tr(sai + k + q * m, q * k * salto); vi[q] = ti(sai + k + q * m, q * k * salto) }
                    for (u in 0 until p) { var sr = 0f; var si = 0f; for (q in 0 until p) { val w = q * u * (W / p) % W; sr += vr[q] * COS[w] - vi[q] * SEN[w]; si += vr[q] * SEN[w] + vi[q] * COS[w] }; or[sai + k + u * m] = sr; oi[sai + k + u * m] = si } }
            }
        }
    }
    private fun tr(i: Int, w: Int) = or[i] * COS[w] - oi[i] * SEN[w]
    private fun ti(i: Int, w: Int) = or[i] * SEN[w] + oi[i] * COS[w]
    private val vr = FloatArray(5); private val vi = FloatArray(5)

    private class Densa(val m: Int, val n: Int, val tanh: Boolean, val w: FloatArray, val vies: FloatArray)
    private class Gru(val m: Int, val n: Int, val tanh: Boolean, val w: FloatArray, val r: FloatArray, val vies: FloatArray)
    private class Pesos(d: ByteArray) {
        private val dados = d; private var at = 0
        /** Guardados por entrada; aqui ficam por neurônio (leitura em sequência, bem mais rápida). */
        private fun virar(m: Int, n: Int): FloatArray { val v = FloatArray(m * n); for (j in 0 until m) for (i in 0 until n) v[i * m + j] = dados[at + j * n + i] / 256f; at += m * n; return v }
        private fun vies(n: Int) = FloatArray(n) { dados[at + it] / 256f }.also { at += n }
        private fun densa(m: Int, n: Int, t: Boolean) = Densa(m, n, t, virar(m, n), vies(n))
        private fun gru(m: Int, n: Int) = Gru(m, n, false, virar(m, 3 * n), virar(n, 3 * n), vies(3 * n))
        val entrada = densa(42, 24, true); val voz = gru(24, 24); val ruido = gru(90, 48); val limpa = gru(114, 96); val sai = densa(96, 22, false); val saiVoz = densa(24, 1, false)
    }
    companion object {
        const val N = 480; private const val W = 960; private const val F = 481; private const val B = 22
        private val FAIXA = intArrayOf(0, 1, 2, 3, 4, 5, 6, 7, 8, 10, 12, 14, 16, 20, 24, 28, 34, 40, 48, 60, 78, 100); private val CONFERE = intArrayOf(0, 0, 3, 2, 3, 2, 5, 2, 3, 2, 3, 2, 5, 2, 3, 2)
        private val COS = FloatArray(W) { cos(-2 * PI * it / W).toFloat() }; private val SEN = FloatArray(W) { sin(-2 * PI * it / W).toFloat() }
        private val JANELA = FloatArray(N) { val s = sin(.5 * PI * (it + .5) / N); sin(.5 * PI * s * s).toFloat() }
        private val DCT = FloatArray(B * B) { val i = it / B; val j = it % B; (cos((i + .5) * j * PI / B) * (if (j == 0) sqrt(.5) else 1.0)).toFloat() }
        private val P by lazy { Pesos(VozRede::class.java.getResourceAsStream("/voz/rnnoise.bin")!!.use { it.readBytes() }) }
        /** Lê os pesos antes, fora da linha do som. */
        fun preparar(): Boolean = try { P; true } catch (e: Throwable) { false }
    }
}
