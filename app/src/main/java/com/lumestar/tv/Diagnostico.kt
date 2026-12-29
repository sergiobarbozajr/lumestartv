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
 * e monta o relatório. O relatório aparece no Assistente e só vai para o diagnóstico do painel quando o usuário confirma.
 * Também testa só uma parte ([Alvo]): a fluidez de uma aba ou a reprodução de um tipo.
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
    /** Celular: abre uma página por cima (opção de Configurações), volta uma e rola a lista de Configurações até a opção. */
    var abrirPor: ((String) -> Unit)? = null
    var voltarUma: (() -> Unit)? = null
    var mostrarOpcao: (suspend (Int) -> Unit)? = null

    fun iniciar(st: AppState, act: Activity, alvo: Alvo = Alvo.Tudo) {
        if (rodando) return
        job = escopo.launch {
            val r = StringBuilder(); var prob = 0; var interrompido = false
            fun linha(t: String) { r.append(t).append('\n') }
            fun ruim(t: String) { prob++; linha("⚠ $t") }
            try {
                if (alvo != Alvo.Tudo) linha("TESTE: " + (if (alvo is Alvo.Fluidez) "fluidez em " else "reprodução · ") + alvo.nome)
                // ---- 1. aparelho, conta e internet ----
                estado = "Conferindo o aparelho e a internet…"
                val rt = Runtime.getRuntime()
                linha("LumeStarTV ${BuildConfig.VERSION_NAME} · ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}) · chip ${Build.HARDWARE}")
                linha("Memória do app: ${(rt.totalMemory() - rt.freeMemory()) / 1_048_576} de ${rt.maxMemory() / 1_048_576} MB · modo ${Perf.reason}")
                val hz = frequenciaDaTela(act)
                // quadro "no tempo" = até 1,5 quadro da tela (mín. 34 ms, como era em 60 Hz): numa TV em 24/25 Hz todo quadro dura 40 ms e não é travamento
                val limite = maxOf(34, kotlin.math.ceil(1500.0 / hz).toInt())
                linha("Tela: %.0f Hz".format(hz) + TaxaTela.aceitas(act).let { if (it.isBlank()) "" else " de $it" } + " (quadro lento = mais de %d ms)".format(limite) + " · tema ${C.pal.name}${if (Vidro.ativo) " com vidro" else ""}")
                linha("Desempenho: " + Desempenho.perfil())
                linha("Conta: " + (if (Conta.logado) "entrou" else if (Conta.convidado) "convidado" else "fora da conta") + " · sincronização ${Sincronia.quando()} · versão no painel conferida pelo app")
                linha("Som: modo ${PP.audioMode}${if (PP.audioPcm) " (som direto já falhou nesta TV: usando PCM)" else ""} · vídeo ${PP.videoMode}${if (PP.diretoFalhou) " (direto já falhou)" else ""}")
                linha("Ajuste de som: ${ajusteAtual().let { if (it.nada) "desligado" else "voz ${if (it.voz == VOZ_MANUAL) "manual +${it.vozDb}/-${it.fundoDb} dB" else "${it.voz} de 3"} · graves ${it.graves.toInt()} · agudos ${it.agudos.toInt()}" }}${if (VozSeparada.pesada) " · separação de voz desligada (aparelho sem folga)" else ""}")
                if (alvo !is Alvo.Fluidez) {
                    val (vel, motivoVel) = velocidade()
                    if (vel == null) ruim("Internet: não consegui medir a velocidade" + (if (motivoVel.isNotBlank()) " (" + Reporter.limpar(motivoVel) + ")." else ".")) else { linha("Internet: %.1f Mbps".format(vel)); if (vel < 8) ruim("Internet abaixo de 8 Mbps: pode travar em HD.") }
                }
                linha("Listas: ${Catalog.items.size} itens (${Catalog.items.count { it.kind == LIVE }} canais, ${Catalog.items.count { it.kind == MOVIE }} filmes, ${Catalog.items.count { it.kind == SERIES }} episódios de série)")

                // ---- 2. fluidez: abre as abas e anda com o controle ----
                val abas = when (alvo) { Alvo.Tudo -> ABAS_TESTE; is Alvo.Fluidez -> ABAS_TESTE.filter { it.first == alvo.pg }; else -> emptyList() }
                val inteiro = alvo is Alvo.Fluidez   // uma aba só: anda por ela inteira; no teste completo, só um pedaço de cada
                if (abas.isNotEmpty()) linha("\nFLUIDEZ (o app andou sozinho" + (if (inteiro) " pela aba inteira)" else " pelas abas)"))
                for ((pg, nome) in abas) {
                    estado = "Testando a fluidez: $nome…"
                    val cel = irPara
                    if (pg == "config") st.cfgSel = cfgList().first().first
                    if (cel != null) cel(pg) else { st.page = pg; st.refocus++ }
                    delay(2500)
                    val tremAntes = Fluidez.tremores; val m = Medida(limite)
                    val anda = Percurso(act, m) { onde -> if (inteiro) estado = "Testando a fluidez: $nome · $onde" }
                    var extra = ""; var certo = true
                    if (pg == "config") {
                        val nota: (String) -> Unit = { t -> if (t.startsWith("⚠")) ruim(t.removePrefix("⚠ ")) else linha(t) }
                        if (!Conta.premium) { linha("Configurações: a conta está bloqueada, então só o aviso de conta aparece. Não testei."); continue }
                        certo = if (cel != null) anda.configCelular(cfgList(), inteiro) else anda.configTv(cfgList(), inteiro, nota)
                        extra = if (inteiro) " · ${cfgList().size} opções abertas" else ""
                    } else {
                        val v = if (cel != null) anda.celular(if (inteiro) 25 else 3, if (inteiro) 2 else 1) else anda.tv(if (inteiro) 40 else 5, if (inteiro) 6 else 3, pg == "aovivo")
                        if (!v.entrou) { ruim("$nome: não consegui entrar no conteúdo da aba."); continue }
                        if (inteiro) extra = " · ${v.blocos} ${if (cel != null) "telas" else "blocos"}" + if (v.chegouAoFim) " (até o fim)" else " (a aba tem mais; parei aí)"
                    }
                    val trem = Fluidez.tremores - tremAntes
                    val txt = "$nome: ${m.resumo()}$extra" + if (trem > 0) " · $trem tremor(es) do cartão" else ""
                    if (m.ruim || trem > 0) ruim(txt) else linha((if (certo && !m.vazia) "✓ " else "") + txt)
                    m.lugares(if (inteiro) 8 else 2).forEach { linha(it) }
                }

                // ---- 3. reprodução: canal ao vivo, filme e rádio ----
                val tocar = when (alvo) { Alvo.Tudo -> setOf("canal", "filme", "radio"); is Alvo.Reproducao -> setOf(alvo.tipo); else -> emptySet() }
                if (tocar.isNotEmpty()) linha("\nREPRODUÇÃO")
                irPara?.invoke("assistente") ?: run { st.page = "assistente" }; delay(800)
                val canal = if ("canal" in tocar) Catalog.items.firstOrNull { it.kind == LIVE } else null
                val filme = if ("serie" in tocar) Catalog.items.firstOrNull { it.kind == SERIES } else if ("filme" in tocar) Catalog.items.firstOrNull { it.kind == MOVIE } ?: Catalog.items.firstOrNull { it.kind == SERIES }.takeIf { alvo == Alvo.Tudo } else null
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
                if (canal == null && filme == null && tocar.any { it != "radio" }) ruim(if (alvo == Alvo.Tudo) "Sem canais nem filmes carregados: não deu para testar a reprodução." else "${alvo.nome}: nada carregado para tocar. Confira sua lista.")
                // rádio: toca a primeira favorita (ou a primeira da lista) por alguns segundos
                if ("radio" in tocar) {
                    estado = "Tocando uma rádio…"
                    val radioTxt = try { testarRadio(act) } catch (e: Throwable) { "não deu para testar (${e.javaClass.simpleName})" }
                    if (radioTxt.startsWith("✓")) linha(radioTxt) else ruim("Rádio: $radioTxt")
                }

                // ---- 4. registro do app (só as linhas de erro e aviso do próprio app) ----
                estado = "Lendo o registro do app…"
                val log = withContext(Dispatchers.IO) { registro() }
                if (log.isNotBlank()) { linha("\nREGISTRO (últimos avisos e erros do app)"); linha(log) }
            } catch (e: kotlinx.coroutines.CancellationException) { interrompido = true; linha("\n(interrompido em: ${estado.ifBlank { "início" }})"); throw e
            } catch (e: Throwable) { ruim("O diagnóstico parou: ${PlayerDiag.causas(e)}") }
            finally {
                try { if (st.player != null) st.closePlayer() } catch (e: Throwable) {}
                try { irPara?.invoke("assistente") ?: run { st.page = "assistente" } } catch (e: Throwable) {}
                // parado no meio (tecla Voltar): não chamar de "completo", senão o relatório parcial parece um erro do app
                val oque = if (alvo == Alvo.Tudo) "Diagnóstico completo" else if (alvo is Alvo.Fluidez) "Teste de fluidez · ${alvo.nome}" else "Teste de reprodução · ${alvo.nome}"
                val cab = if (interrompido) "$oque: interrompido (tecla Voltar) antes do fim" + (if (prob > 0) ", $prob ponto(s) até ali." else ".")
                    else if (prob == 0) "$oque: tudo certo." else "$oque: $prob ponto(s) para corrigir."
                relatorio = "$cab\n\n$r".trim(); problemas = prob; estado = ""; versao++
                android.util.Log.i("LumeStar", "diagnóstico: pronto ($prob problema(s))\n$relatorio")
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
    internal suspend fun tecla(act: Activity, codigo: Int, ms: Long = 400) {
        try { act.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, codigo)); act.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP, codigo)) } catch (e: Throwable) {}
        delay(ms)
    }

    /** Mede o tempo de cada quadro (ms) enquanto [acao] roda. */
    internal suspend fun medirQuadros(teto: Int = 5000, acao: suspend () -> Unit): List<Int> {
        val l = ArrayList<Int>(); var ult = 0L; var ligado = true
        val cb = object : Choreographer.FrameCallback {
            override fun doFrame(t: Long) { if (ult != 0L) l.add(((t - ult) / 1_000_000).toInt()); ult = t; if (ligado) Choreographer.getInstance().postFrameCallback(this) }
        }
        Choreographer.getInstance().postFrameCallback(cb)
        try { acao() } finally { ligado = false }
        // o relógio pede quadro sem parar: um intervalo longo é tela parada de verdade. Acima do teto é o aparelho que dormiu.
        return l.filter { it in 1..teto }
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
