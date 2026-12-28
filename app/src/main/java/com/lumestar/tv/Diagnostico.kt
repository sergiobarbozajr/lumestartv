package com.lumestar.tv

import android.app.Activity
import android.os.Build
import android.view.Choreographer
import android.view.KeyEvent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume

/**
 * Diagnóstico completo pedido ao Assistente IA: o próprio app se movimenta (abre as abas e anda com o controle),
 * mede a fluidez, toca um canal ao vivo, um filme e uma rádio, junta erros de som/vídeo e o registro do app,
 * e monta o relatório. O relatório aparece no Assistente e vai para o serviço de erros (sem endereços nem senhas).
 *
 * Roda fora da tela do Assistente (que sai da tela durante a volta pelo app); [estado] e [relatorio] guardam o andamento.
 */
object Diagnostico {
    private val escopo = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null
    var estado by mutableStateOf(""); private set          // passo atual ("" = parado)
    var relatorio by mutableStateOf(""); private set       // último relatório pronto
    var problemas by mutableStateOf(0); private set
    var versao by mutableStateOf(0); private set            // muda a cada relatório novo
    val rodando get() = job?.isActive == true
    /** Pedido pelo teste automático (intent "diagnostico"): começa sozinho depois de abrir o app. */
    @Volatile var automatico = false
    /** No celular a navegação é por abas próprias: o MobileShell registra aqui como abrir uma página. Null = TV/tablet. */
    var irPara: ((String) -> Unit)? = null

    fun iniciar(st: AppState, act: Activity) {
        if (rodando) return
        job = escopo.launch {
            val r = StringBuilder(); var prob = 0; var interrompido = false
            fun linha(t: String) { r.append(t).append('\n') }
            fun ruim(t: String) { prob++; linha("⚠ $t") }
            try {
                // ---- 1. aparelho, conta e internet ----
                estado = "Conferindo o aparelho e a internet…"
                val rt = Runtime.getRuntime()
                linha("LumeStarTV ${BuildConfig.VERSION_NAME} · ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · chip ${Build.HARDWARE}")
                linha("Memória do app: ${(rt.totalMemory() - rt.freeMemory()) / 1_048_576} de ${rt.maxMemory() / 1_048_576} MB · modo ${Perf.reason}")
                val hz = frequenciaDaTela(act)
                // quadro "no tempo" = até 1,5 quadro da tela (mín. 34 ms, como era em 60 Hz): numa TV em 24/25 Hz todo quadro dura 40 ms e não é travamento
                val limite = maxOf(34, kotlin.math.ceil(1500.0 / hz).toInt())
                linha("Tela: %.0f Hz (quadro lento = mais de %d ms)".format(hz, limite) + " · tema ${C.pal.name}${if (Vidro.ativo) " com vidro" else ""}")
                linha("Conta: " + (if (Conta.logado) "entrou" else if (Conta.convidado) "convidado" else "fora da conta") + " · sincronização ${Sincronia.quando()} · versão no painel conferida pelo app")
                linha("Som: modo ${PP.audioMode}${if (PP.audioPcm) " (som direto já falhou nesta TV: usando PCM)" else ""} · vídeo ${PP.videoMode}${if (PP.diretoFalhou) " (direto já falhou)" else ""}")
                linha("Ajuste de som: ${ajusteAtual().let { if (it.nada) "desligado" else "voz ${if (it.voz == VOZ_MANUAL) "manual +${it.vozDb}/-${it.fundoDb} dB" else "${it.voz} de 3"} · graves ${it.graves.toInt()} · agudos ${it.agudos.toInt()}" }}${if (VozSeparada.pesada) " · separação de voz desligada (aparelho sem folga)" else ""}")
                val (vel, motivoVel) = velocidade()
                if (vel == null) ruim("Internet: não consegui medir a velocidade" + (if (motivoVel.isNotBlank()) " (" + Reporter.limpar(motivoVel) + ")." else ".")) else { linha("Internet: %.1f Mbps".format(vel)); if (vel < 8) ruim("Internet abaixo de 8 Mbps: pode travar em HD.") }
                linha("Listas: ${Catalog.items.size} itens (${Catalog.items.count { it.kind == LIVE }} canais, ${Catalog.items.count { it.kind == MOVIE }} filmes, ${Catalog.items.count { it.kind == SERIES }} episódios de série)")

                // ---- 2. fluidez: abre as abas e anda com o controle ----
                linha("\nFLUIDEZ (o app andou sozinho pelas abas)")
                for ((pg, nome) in listOf("inicio" to "Início", "filmes" to "Filmes", "series" to "Séries", "aovivo" to "TV ao vivo", "radio" to "Rádio")) {
                    estado = "Testando a fluidez: $nome…"
                    val cel = irPara
                    if (cel != null) cel(pg) else st.page = pg
                    delay(2500)
                    val tremAntes = Fluidez.tremores
                    val quadros = medirQuadros {
                        if (cel != null) { repeat(4) { arrastar(act, .78f, .30f) }; repeat(3) { arrastar(act, .30f, .78f) } } // celular: rola com o dedo
                        else {
                            tecla(act, KeyEvent.KEYCODE_DPAD_RIGHT); repeat(6) { tecla(act, KeyEvent.KEYCODE_DPAD_DOWN, 280) }
                            repeat(4) { tecla(act, KeyEvent.KEYCODE_DPAD_RIGHT, 220) }; repeat(6) { tecla(act, KeyEvent.KEYCODE_DPAD_UP, 280) }
                        }
                    }
                    val lentos = quadros.count { it > limite }; val pior = quadros.maxOrNull() ?: 0
                    val pct = if (quadros.isEmpty()) 0.0 else 100.0 * (quadros.size - lentos) / quadros.size
                    val trem = Fluidez.tremores - tremAntes
                    val txt = "$nome: %.1f%% dos quadros no tempo · pior %d ms%s".format(pct, pior, if (trem > 0) " · $trem tremor(es) do cartão" else "")
                    if (pct < 95 || pior > 250 || trem > 0) ruim(txt) else linha("✓ $txt")
                }

                // ---- 3. reprodução: canal ao vivo, filme e rádio ----
                linha("\nREPRODUÇÃO")
                irPara?.invoke("assistente") ?: run { st.page = "assistente" }; delay(800)
                val canal = Catalog.items.firstOrNull { it.kind == LIVE }
                val filme = Catalog.items.firstOrNull { it.kind == MOVIE } ?: Catalog.items.firstOrNull { it.kind == SERIES }
                for ((it, tipo) in listOfNotNull(canal?.let { c -> c to "Canal ao vivo" }, filme?.let { f -> f to "Filme/série" })) {
                    estado = "Tocando $tipo: ${it.title.take(40)}…"
                    PlayerDiag.zerar()
                    st.play(PlayReq(it.id, it.title, it.url, it.kind == LIVE, 0L, it.group, it.ext))
                    delay(16000)
                    val d = PlayerDiag
                    val tocou = d.videoFormato.isNotBlank() || d.somFormato.isNotBlank()
                    val cab = "$tipo \"${it.title.take(50)}\""
                    if (!tocou || d.erroCompleto.isNotBlank()) ruim("$cab: não tocou" + (if (d.erroCompleto.isNotBlank()) " — ${d.erroCompleto}" else if (d.lastError.isNotBlank()) " — ${d.lastError}" else ""))
                    else linha("✓ $cab tocou")
                    if (d.videoFormato.isNotBlank()) linha("   vídeo: ${d.videoFormato} · decodificador ${d.videoDecoder.ifBlank { "?" }} · ${d.perdidos} quadros perdidos")
                    if (d.somFormato.isNotBlank()) linha("   som: ${d.somFormato} · decodificador ${d.somDecoder.ifBlank { "direto pelo sistema" }}" + if (d.falhasDeSom > 0) " · ficou sem som ${d.falhasDeSom}×" else "")
                    else if (tocou) ruim("$cab: tocou sem trilha de som")
                    if (d.somErros.isNotBlank()) ruim("$cab: erro na trilha de som:" + d.somErros.prependIndent("   "))
                    if (d.rebuffers > 1) ruim("$cab: parou para carregar ${d.rebuffers}×")
                    st.closePlayer(); delay(1500)
                }
                if (canal == null && filme == null) ruim("Sem canais nem filmes carregados: não deu para testar a reprodução.")
                // rádio: toca a primeira favorita (ou a primeira da lista) por alguns segundos
                estado = "Tocando uma rádio…"
                val radioTxt = try { testarRadio(act) } catch (e: Throwable) { "não deu para testar (${e.javaClass.simpleName})" }
                if (radioTxt.startsWith("✓")) linha(radioTxt) else ruim("Rádio: $radioTxt")

                // ---- 4. registro do app (só as linhas de erro e aviso do próprio app) ----
                estado = "Lendo o registro do app…"
                val log = withContext(Dispatchers.IO) { registro() }
                if (log.isNotBlank()) { linha("\nREGISTRO (últimos avisos e erros do app)"); linha(log) }
            } catch (e: kotlinx.coroutines.CancellationException) { interrompido = true; linha("\n(diagnóstico interrompido)"); throw e
            } catch (e: Throwable) { ruim("O diagnóstico parou: ${PlayerDiag.causas(e)}") }
            finally {
                try { if (st.player != null) st.closePlayer() } catch (e: Throwable) {}
                try { irPara?.invoke("assistente") ?: run { st.page = "assistente" } } catch (e: Throwable) {}
                // parado no meio (tecla Voltar): não chamar de "completo", senão o relatório parcial parece um erro do app
                val cab = if (interrompido) "Diagnóstico interrompido (tecla Voltar) antes do fim" + (if (prob > 0) ": $prob ponto(s) até ali." else ".")
                    else if (prob == 0) "Diagnóstico completo: tudo certo." else "Diagnóstico completo: $prob ponto(s) para corrigir."
                relatorio = "$cab\n\n$r".trim(); problemas = prob; estado = ""; versao++
                android.util.Log.i("LumeStar", "diagnóstico: pronto ($prob problema(s))\n$relatorio")
                if (!BuildConfig.TESTE) try { Reporter.evento(act.applicationContext, "diagnostico", relatorio, null) } catch (e: Throwable) {} // o do teste automático não vai ao suporte
            }
        }
    }

    fun parar() { job?.cancel() }

    /** Frequência atual da tela (Hz). Algumas TVs ficam em 24/25/30 Hz; sem leitura, 60. */
    @Suppress("DEPRECATION")
    private fun frequenciaDaTela(act: Activity): Float = try {
        act.windowManager.defaultDisplay.refreshRate.takeIf { it in 10f..240f } ?: 60f
    } catch (e: Throwable) { 60f }

    /** Velocidade em Mbps e, quando não deu para medir, o motivo (ex.: "o servidor demorou demais para responder"). */
    private suspend fun velocidade(): Pair<Double?, String> = suspendCancellableCoroutine { c -> quickSpeed { m, por -> if (c.isActive) c.resume(m to por) } }

    /** Aperta uma tecla do controle dentro do app (como o usuário faria) e espera [ms]. */
    private suspend fun tecla(act: Activity, codigo: Int, ms: Long = 400) {
        try { act.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, codigo)); act.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, codigo)) } catch (e: Throwable) {}
        delay(ms)
    }

    /** Arrasta o dedo na tela (de [de] a [ate] da altura) como o usuário faria no celular. */
    private suspend fun arrastar(act: Activity, de: Float, ate: Float) {
        try {
            val v = act.window.decorView; val x = v.width / 2f; val h = v.height.toFloat(); val t0 = android.os.SystemClock.uptimeMillis()
            fun ev(a: Int, t: Long, y: Float) = android.view.MotionEvent.obtain(t0, t, a, x, y, 0).also { e -> act.dispatchTouchEvent(e); e.recycle() }
            ev(android.view.MotionEvent.ACTION_DOWN, t0, h * de)
            for (i in 1..12) { delay(16); ev(android.view.MotionEvent.ACTION_MOVE, t0 + i * 16L, h * (de + (ate - de) * i / 12f)) }
            ev(android.view.MotionEvent.ACTION_UP, t0 + 13 * 16L, h * ate)
        } catch (e: Throwable) {}
        delay(700)
    }

    /** Mede o tempo de cada quadro (ms) enquanto [acao] roda. */
    private suspend fun medirQuadros(acao: suspend () -> Unit): List<Int> {
        val l = ArrayList<Int>(); var ult = 0L; var ligado = true
        val cb = object : Choreographer.FrameCallback {
            override fun doFrame(t: Long) { if (ult != 0L) l.add(((t - ult) / 1_000_000).toInt()); ult = t; if (ligado) Choreographer.getInstance().postFrameCallback(this) }
        }
        Choreographer.getInstance().postFrameCallback(cb)
        try { acao() } finally { ligado = false }
        // quadros de mais de 1 s são o app parado esperando a próxima tecla, não travamento
        return l.filter { it in 1..1000 }
    }

    private suspend fun testarRadio(act: Activity): String {
        Radio.carregarFavoritas()
        val e = Radio.favoritas.firstOrNull() ?: return "sem rádio favorita para testar (marque uma com ♥ que eu testo ela)"
        PlayerDiag.zerar()
        Radio.tocar(act, e); delay(9000)
        val ok = Radio.tocando != null && !Radio.pausado && Radio.estado.isBlank()
        val aviso = Radio.estado
        val nome = e.nome.take(40)
        Radio.parar()
        return if (ok) "✓ Rádio \"$nome\" tocou" else "\"$nome\" não tocou" + if (aviso.isNotBlank()) " ($aviso)" else ""
    }

    /** Últimas linhas de aviso/erro do próprio processo (o Android deixa o app ler só o que é dele). */
    private fun registro(): String = try {
        val p = ProcessBuilder("logcat", "-d", "-t", "1500", "-v", "time", "--pid=${android.os.Process.myPid()}").redirectErrorStream(true).start()
        val linhas = p.inputStream.bufferedReader().readLines()
        linhas.filter { l -> Regex("^\\S+ \\S+ [WEF]/").containsMatchIn(l) || l.contains("LumeStar") && Regex("(?i)erro|falh|exception|conversor|som|audio").containsMatchIn(l) }
            .filterNot { it.contains("dlopen") }.takeLast(40).joinToString("\n") { Reporter.limpar(it).take(220) }
    } catch (e: Throwable) { "" }
}
