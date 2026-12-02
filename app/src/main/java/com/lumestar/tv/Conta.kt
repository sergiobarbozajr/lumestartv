package com.lumestar.tv

import android.content.Context
import android.os.SystemClock
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import kotlin.concurrent.thread

/**
 * Conta do usuário (painel de contas, ver painel/painel.py).
 * Convidado: assiste tudo o que já existe, mas não entra em Configurações nem altera ajustes.
 * Conta ativa (premium, inclusive teste grátis): tudo liberado.
 * Cadastro pelo app: nome, sobrenome e WhatsApp → o painel devolve um código (usuário) e uma senha.
 * Código e senha ficam guardados no aparelho (senha criptografada), também depois do vencimento.
 *
 * Relógio: a data usada para o vencimento nunca volta para trás (a maior entre a do aparelho, a do servidor
 * no último contato e a maior já vista), e sem falar com o servidor por mais de [OFFLINE_DIAS] dias a assinatura
 * espera um novo contato. Atrasar o relógio da TV não estende o acesso.
 */
object Conta {
    private lateinit var app: Context
    private fun sp() = app.getSharedPreferences("lumestar-conta", Context.MODE_PRIVATE)
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    private const val OFFLINE_DIAS = 3L
    private const val DIA = 86_400_000L

    var usuario by mutableStateOf(""); private set
    var nome by mutableStateOf(""); private set
    var estado by mutableStateOf(""); private set          // ativa | vencida | expirada | bloqueada | sem data | "" (sem conta)
    var vence by mutableStateOf(""); private set
    var reativarAte by mutableStateOf(""); private set
    var teste by mutableStateOf(false); private set
    /** Plano do assinante (Basic, Premium ou Prime), definido no painel. */
    var plano by mutableStateOf(""); private set
    /** o usuário escolheu "continuar como convidado" nesta abertura */
    var convidado by mutableStateOf(false); private set

    val logado get() = ::app.isInitialized && sp().getString("token", "").orEmpty().isNotEmpty()
    /** Libera Configurações e ajustes. O APK do teste automático (-Pteste) já vem liberado. */
    val premium get() = BuildConfig.TESTE || (estado == "ativa" && !vencidoLocal() && !precisaContato())

    // ---------------- servidor ----------------
    /** Endereço antigo (segredo SERVIDOR_PADRAO, ex.: painel no computador de casa): só a última reserva. */
    private const val SERVIDOR_NATIVO = BuildConfig.SERVIDOR_PADRAO
    /** Endereço que já tinha sido digitado no antigo campo oculto (o campo não existe mais; vazio = o nativo). */
    var servidor: String
        get() = sp().getString("servidor", "").orEmpty().ifBlank { SERVIDOR_NATIVO }
        set(v) { sp().edit().putString("servidor", v.trim().trimEnd('/')).apply() }
    /** Servidor que o painel definiu para esta conta (vazio = o de cima). */
    private val servidorConta get() = sp().getString("srv_conta", "").orEmpty()
    // ordem: o servidor que o painel deu para a conta (o ativo ou o escolhido), o painel na nuvem que vem de fábrica no APK
    // (Cloudflare, sempre no ar, HTTPS, de qualquer rede) e, por último, o endereço antigo (computador de casa).
    private fun candidatos(): List<String> {
        val nuvem = try { if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) Reporter.painel else Reporter.painelAgora(app) } catch (e: Throwable) { "" }
        return listOf(servidorConta, BuildConfig.PAINEL_NUVEM, nuvem, servidor).map { it.trim().trimEnd('/') }.filter { it.isNotBlank() }.distinct()
    }
    val semServidor get() = listOf(servidorConta, BuildConfig.PAINEL_NUVEM, Reporter.painel, servidor).all { it.isBlank() }

    /** Código (usuário) e senha guardados no aparelho para mostrar e entrar de novo sozinho. */
    val usuarioSalvo get() = sp().getString("u", "").orEmpty()
    val senhaSalva get() = try { Secret.dec(sp().getString("s", "").orEmpty()) } catch (e: Throwable) { "" }

    // ---------------- relógio ----------------
    private fun hojeAparelho() = LocalDate.now()
    private fun dia(chave: String) = try { LocalDate.parse(sp().getString(chave, "").orEmpty()) } catch (e: Throwable) { null }
    /** Maior data entre a do aparelho, a do servidor no último contato e a maior já vista. */
    private fun hojeConfiavel(): LocalDate {
        val h = hojeAparelho(); val maior = dia("maior_dia"); val srv = dia("srv_hoje")
        val r = listOfNotNull(h, maior, srv).maxOrNull() ?: h
        if (maior == null || h.isAfter(maior)) sp().edit().putString("maior_dia", h.toString()).apply()
        return r
    }
    /** Relógio da TV antes da última data confiável (atrasado de propósito ou ainda sem acertar). */
    val relogioAtrasado get() = ::app.isInitialized && hojeAparelho().isBefore(hojeConfiavel().minusDays(1))

    /** Tempo real passado desde o último contato: dias do calendário confiável e o relógio interno (não muda com a data). */
    private var ultAmostra = 0L
    private fun amostrarTempo() {
        val e = SystemClock.elapsedRealtime()
        if (ultAmostra != 0L && e - ultAmostra in 0..60_000) return // a tela pergunta "premium?" várias vezes por segundo: grava no máximo 1x por minuto
        ultAmostra = e
        val p = sp(); val ult = p.getLong("ult_el", -1L)
        val acum = p.getLong("acum_el", 0L) + if (ult in 0..e) e - ult else 0L // relógio interno menor = TV reiniciou: só recomeça a contar
        p.edit().putLong("ult_el", e).putLong("acum_el", acum).apply()
    }
    private fun precisaContato(): Boolean {
        if (!::app.isInitialized) return false
        val contato = dia("dia_contato") ?: return false // conta de versão antiga: conta a partir do primeiro contato
        amostrarTempo()
        val dias = java.time.temporal.ChronoUnit.DAYS.between(contato, hojeConfiavel())
        return dias > OFFLINE_DIAS || sp().getLong("acum_el", 0L) > OFFLINE_DIAS * DIA
    }
    private fun vencidoLocal() = try { hojeConfiavel().isAfter(LocalDate.parse(vence)) } catch (e: Throwable) { false }

    /** Quando a assinatura passa a valer ou deixa de valer, recarrega o catálogo (conta e listas IPTV próprias só com assinatura). */
    private var premiumAntes: Boolean? = null
    private fun conferirAcesso() {
        val agora = premium
        if (premiumAntes != null && premiumAntes != agora) Catalog.refresh(app)
        premiumAntes = agora
    }

    /** O que o app precisa fechar quando a conta cai (vídeo, telas e ajustes abertos). */
    var aoPerderAcesso: (() -> Unit)? = null
    /** Conta bloqueada ou fora do prazo: sai da conta na hora, vira convidado e avisa a tela. */
    private fun derrubar(motivo: String) {
        val tok = sp().getString("token", "").orEmpty()
        if (tok.isNotEmpty()) thread { try { post("/api/sair", JSONObject().put("token", tok)) } catch (e: Throwable) {} }
        val e = estado
        limpar(); sp().edit().remove("s").apply()   // esquece a senha: não entra sozinho de novo
        estado = e                                  // mantém o motivo na tela (bloqueada/expirada)
        convidado = true
        conferirAcesso()
        aoPerderAcesso?.invoke()
        android.widget.Toast.makeText(app, motivo, android.widget.Toast.LENGTH_LONG).show()
    }

    fun init(c: Context) {
        app = c.applicationContext
        val p = sp()
        usuario = p.getString("usuario", "").orEmpty(); nome = p.getString("nome", "").orEmpty(); estado = p.getString("estado", "").orEmpty()
        vence = p.getString("vence", "").orEmpty(); reativarAte = p.getString("reativar", "").orEmpty(); teste = p.getBoolean("teste", false); plano = p.getString("plano", "").orEmpty()
        convidado = false // a tela de entrada volta a cada abertura para quem não entrou
        premiumAntes = premium
        if (logado) atualizar() else if (usuarioSalvo.isNotEmpty() && senhaSalva.isNotEmpty()) entrar(usuarioSalvo, senhaSalva) { _, _ -> }
    }

    /** Código do aparelho (resumo do ANDROID_ID, o mesmo usado nas contas). */
    fun aparelho(): String {
        val id = try { android.provider.Settings.Secure.getString(app.contentResolver, android.provider.Settings.Secure.ANDROID_ID) } catch (e: Throwable) { null } ?: "sem-id"
        return java.security.MessageDigest.getInstance("SHA-256").digest(("lumestar:" + id).toByteArray()).joinToString("") { "%02x".format(it) }.take(32)
    }
    fun nomeAparelho() = (android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL).trim()
    /** Chave do aparelho: sorteada na primeira vez e guardada cifrada. Junto com o código, é o que o painel usa para
     *  reconhecer este aparelho na atualização (o MAC não serve: o Android entrega 02:00:00:00:00:00 para todo app). */
    fun chaveAparelho(): String {
        val salva = try { Secret.dec(sp().getString("ap_chave", "").orEmpty()) } catch (e: Throwable) { "" }
        if (salva.length >= 32) return salva
        val nova = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        sp().edit().putString("ap_chave", Secret.enc(nova)).apply()
        return nova
    }
    /** Sessão da conta (para o painel ligar o aparelho à conta na lista de atualização). */
    val tokenSessao get() = if (::app.isInitialized) sp().getString("token", "").orEmpty() else ""

    /** Tenta o servidor da conta e, se não responder, o nativo/suporte. Assim um endereço errado no painel não tranca ninguém. */
    /** Recursos liberados no painel para esta conta (padrão: liberado). */
    val podeBaixar get() = BuildConfig.TESTE || (::app.isInitialized && premium && sp().getBoolean("pode_baixar", true))
    val pode4k get() = BuildConfig.TESTE || (podeBaixar && sp().getBoolean("pode_4k", true))
    /** Chamada ao painel para outros módulos (ex.: [Sincronia]); mesma ordem de endereços do login. */
    fun postPainel(caminho: String, corpo: JSONObject) = post(caminho, corpo)
    private fun post(caminho: String, corpo: JSONObject): Pair<Int, JSONObject> {
        val lista = candidatos().ifEmpty { throw IllegalStateException("Sem servidor configurado. Fale com o suporte.") }
        var erro: Throwable? = null
        for (base in lista) {
            try {
                val url = (if (base.contains("://")) base else "http://$base") + caminho
                val c = (URL(url).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"; doOutput = true; connectTimeout = 8000; readTimeout = 10000
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                    setRequestProperty("User-Agent", "LumeStarTV/${BuildConfig.VERSION_NAME}")
                }
                c.outputStream.use { it.write(corpo.toString().toByteArray()) }
                val cod = c.responseCode
                val txt = (if (cod < 400) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: "{}"
                return cod to try { JSONObject(txt) } catch (e: Throwable) { JSONObject().put("erro", "Resposta inválida do servidor.") }
            } catch (e: java.io.IOException) { erro = e }
        }
        throw erro ?: IllegalStateException("Sem servidor")
    }

    private fun guardar(j: JSONObject, token: String? = null) {
        val e = sp().edit()
        token?.let { e.putString("token", it) }
        e.putString("usuario", j.optString("usuario")).putString("nome", (j.optString("nome") + " " + j.optString("sobrenome")).trim())
            .putString("estado", j.optString("estado")).putString("vence", j.optString("vence")).putString("reativar", j.optString("reativar_ate"))
            .putBoolean("teste", j.optBoolean("teste")).putString("plano", j.optString("plano")).putString("srv_conta", j.optString("servidor").trim().trimEnd('/'))
        // contato com o servidor: a data dele vira a referência e a contagem sem internet recomeça
        val srvHoje = j.optString("hoje")
        if (srvHoje.isNotBlank()) {
            e.putString("srv_hoje", srvHoje).putString("dia_contato", srvHoje).putLong("acum_el", 0L).putLong("ult_el", SystemClock.elapsedRealtime())
            // se o aparelho tinha ido para o futuro (data errada ao ligar), o servidor corrige
            if (dia("maior_dia")?.isAfter(LocalDate.parse(srvHoje).plusDays(1)) == true) e.putString("maior_dia", srvHoje)
        }
        e.apply()
        // o que a conta pode usar (marcado no painel)
        j.optJSONObject("recursos")?.let { r ->
            sp().edit().putBoolean("pode_baixar", r.optBoolean("baixar", true)).putBoolean("pode_4k", r.optBoolean("baixar4k", true)).apply()
            YoutubeTela.definir(app, r.optBoolean("youtube", true)) // liga/desliga remoto da troca para o yout-ube
            Gate.aplicarFlags(app, r) // flags remotas por nível (regra de anúncio: Fase 3)
        }
        // Mestres IPTV da conta (vêm do painel e preenchem as Contas IPTV sozinhos)
        if (j.has("iptv") && Store.doPainel(j.optJSONArray("iptv")))
            android.os.Handler(android.os.Looper.getMainLooper()).post { try { Catalog.refresh(app) } catch (t: Throwable) {} }
        val venciaAntes = vence; val estadoAntes = estado
        usuario = j.optString("usuario"); nome = (j.optString("nome") + " " + j.optString("sobrenome")).trim(); estado = j.optString("estado")
        vence = j.optString("vence"); reativarAte = j.optString("reativar_ate"); teste = j.optBoolean("teste"); plano = j.optString("plano")
        // assinatura renovada: o vencimento foi para frente (e a conta está ativa) → boas-vindas da assistente
        val renovou = try { venciaAntes.isNotBlank() && LocalDate.parse(vence).isAfter(LocalDate.parse(venciaAntes)) } catch (e: Throwable) { false }
        if (estado == "ativa" && !teste && (renovou || (estadoAntes == "vencida" && venciaAntes.isNotBlank()))) Recepcao.renovou(nome)
    }

    private fun limpar() {
        sp().edit().remove("token").remove("usuario").remove("nome").remove("estado").remove("vence").remove("reativar").remove("teste").remove("plano").remove("srv_conta").apply()
        usuario = ""; nome = ""; estado = ""; vence = ""; reativarAte = ""; teste = false; plano = ""
    }

    private fun lembrar(u: String, s: String) { sp().edit().putString("u", u.trim()).putString("s", Secret.enc(s)).apply() }

    /** Mensagem de falha de rede que diz o que aconteceu (antes era sempre a mesma, e não dava para saber a causa). */
    private fun erroRede(e: Throwable): String {
        e.message?.takeIf { it.startsWith("Sem servidor") }?.let { return it }
        android.util.Log.w("LumeStar", "conta: servidor não respondeu (${e.javaClass.simpleName}: ${e.message})")
        return when (e) {
            is java.net.ConnectException -> "Não consegui falar com o servidor de contas. Confira a internet e tente de novo (ou fale com o suporte)."
            is java.net.SocketTimeoutException -> "O servidor de contas demorou para responder. Confira a internet e tente de novo."
            is java.net.UnknownHostException -> "Não encontrei o endereço do servidor de contas. Confira a internet ou fale com o suporte."
            else -> "Não consegui falar com o servidor. Confira a internet e tente de novo."
        }
    }

    /** Entrar com código (usuário) e senha. cb(mensagem, deu certo). */
    fun entrar(u: String, s: String, cb: (String, Boolean) -> Unit) {
        val cod = u.trim().replace(" ", "").replace("·", "").replace("-", "")
        thread {
            val r = try {
                val (status, j) = post("/api/entrar", JSONObject().put("usuario", cod).put("senha", s).put("aparelho", aparelho()).put("nome", nomeAparelho()))
                if (status == 200 && j.optBoolean("ok")) {
                    val e = j.optString("estado")
                    if (e == "bloqueada" || e == "expirada") { main.post { guardar(j); limpar(); estado = e; convidado = true; conferirAcesso() }; texto(j) to false }
                    else { main.post { guardar(j, j.optString("token")); convidado = false; lembrar(cod, s); conferirAcesso() }; texto(j) to true }
                } else j.optString("erro", "Não foi possível entrar.") to false
            } catch (e: Throwable) { erroRede(e) to false }
            main.post { cb(r.first, r.second) }
        }
    }

    /** Cadastro novo pelo app. cb(mensagem, código, senha) — código vazio = não deu certo. */
    fun cadastrar(nomePessoa: String, sobrenome: String, whatsapp: String, cb: (String, String, String) -> Unit) {
        thread {
            val r = try {
                val (status, j) = post("/api/cadastrar", JSONObject().put("nome_pessoa", nomePessoa.trim()).put("sobrenome", sobrenome.trim())
                    .put("whatsapp", whatsapp.filter { it.isDigit() }).put("aparelho", aparelho()).put("nome", nomeAparelho()))
                if (status == 200 && j.optBoolean("ok")) {
                    val cod = j.optString("usuario"); val senha = j.optString("senha")
                    main.post { guardar(j, j.optString("token")); convidado = false; lembrar(cod, senha); conferirAcesso() }
                    Triple(texto(j), cod, senha)
                } else Triple(j.optString("erro", "Não foi possível cadastrar."), "", "")
            } catch (e: Throwable) { Triple(erroRede(e), "", "") }
            main.post { cb(r.first, r.second, r.third) }
        }
    }

    /** Recuperar a senha: confere nome, sobrenome e WhatsApp; se baterem, a nova senha vai pelo WhatsApp da conta. */
    fun recuperar(nomePessoa: String, sobrenome: String, whatsapp: String, cb: (String, Boolean) -> Unit) {
        thread {
            val r = try {
                val (status, j) = post("/api/recuperar", JSONObject().put("nome_pessoa", nomePessoa.trim()).put("sobrenome", sobrenome.trim())
                    .put("whatsapp", whatsapp.filter { it.isDigit() }).put("nome", nomeAparelho()))
                if (status == 200 && j.optBoolean("ok")) j.optString("msg", "Pedido recebido. Você vai receber o código e a nova senha no WhatsApp.") to true
                else j.optString("erro", "Não foi possível pedir a recuperação.") to false
            } catch (e: Throwable) { erroRede(e) to false }
            main.post { cb(r.first, r.second) }
        }
    }

    /** Confere a conta no servidor (ao abrir o app). Sem internet, mantém o último estado salvo (até o limite sem contato). */
    fun atualizar(cb: (() -> Unit)? = null) {
        val tok = sp().getString("token", "").orEmpty(); if (tok.isEmpty()) return
        thread {
            try {
                val (cod, j) = post("/api/estado", JSONObject().put("token", tok))
                main.post {
                    if (cod == 200 && j.optBoolean("ok")) {
                        guardar(j)
                        when (j.optString("estado")) {
                            "bloqueada" -> derrubar("Conta bloqueada. Você saiu da conta; fale com o suporte.")
                            "expirada" -> derrubar("Assinatura vencida e fora do prazo de reativação. Você saiu da conta.")
                            else -> conferirAcesso()
                        }
                    } else if (cod == 401) { limpar(); if (usuarioSalvo.isNotEmpty() && senhaSalva.isNotEmpty()) entrar(usuarioSalvo, senhaSalva) { _, _ -> } ; conferirAcesso() }
                    else conferirAcesso()
                    cb?.invoke()
                }
            } catch (e: Throwable) { main.post { conferirAcesso(); cb?.invoke() } }
        }
    }

    /** Sair: esquece a sessão e a senha deste aparelho; o código continua preenchido. */
    fun sair() {
        val tok = sp().getString("token", "").orEmpty()
        if (tok.isNotEmpty()) thread { try { post("/api/sair", JSONObject().put("token", tok)) } catch (e: Throwable) {} }
        limpar(); sp().edit().remove("s").apply()
        conferirAcesso()
    }

    fun escolherConvidado() { convidado = true; conferirAcesso() }

    /** Confere a conta no máximo a cada 2 min (ao voltar para o app e ao fechar um vídeo). */
    private var ultConf = 0L
    fun conferirDeNovo() {
        val agora = SystemClock.elapsedRealtime()
        if (!logado || agora - ultConf < 120_000) return
        ultConf = agora; atualizar()
    }

    private fun br(d: String) = try { LocalDate.parse(d).let { "%02d/%02d/%d".format(it.dayOfMonth, it.monthValue, it.year) } } catch (e: Throwable) { d }

    fun texto(j: JSONObject? = null): String {
        val e = j?.optString("estado") ?: estado; val v = br(j?.optString("vence") ?: vence); val r = br(j?.optString("reativar_ate") ?: reativarAte)
        val t = j?.optBoolean("teste") ?: teste
        if (j == null && e == "ativa" && relogioAtrasado) return "O relógio da TV está atrasado. Acerte a data e a hora para liberar a assinatura."
        if (j == null && e == "ativa" && precisaContato()) return "Faz mais de $OFFLINE_DIAS dias sem falar com o servidor. Conecte à internet para conferir a assinatura."
        return when (e) {
            // assinante: o vencimento mostrado é o do plano (Basic, Premium ou Prime) cadastrado no painel
            "ativa" -> if (t) "Teste grátis até $v." else "Plano ${(j?.optString("plano") ?: plano).ifBlank { "Premium" }} ativo até $v."
            "vencida" -> "Conta vencida em $v. Você pode reativar até $r."
            "expirada" -> "Conta vencida em $v e fora do prazo de reativação ($r)."
            "bloqueada" -> "Conta bloqueada. Fale com o suporte."
            "sem data" -> "Cadastro aguardando liberação."
            else -> "Sem conta: modo convidado."
        }
    }

    /** "Status serv": verde com acesso, amarelo aguardando. */
    val statusTexto get() = if (premium) (if (teste) "teste grátis · com acesso" else "ativo · com acesso") else "aguardando acesso"
}

/** O que está sendo digitado na tela de entrada. Fica fora da tela para não se perder quando o teclado abre por cima. */
object LoginRascunho {
    var etapa by mutableStateOf("inicio") // inicio | entrar | cadastro | pronto | recuperar
    var u by mutableStateOf(""); var s by mutableStateOf("")
    var nome by mutableStateOf(""); var sobrenome by mutableStateOf(""); var zap by mutableStateOf("")
    var codigoNovo by mutableStateOf(""); var senhaNova by mutableStateOf("")
    var msg by mutableStateOf(""); var busy by mutableStateOf(false)
    private var pronto = false
    fun abrir() {
        if (pronto) return
        u = Conta.usuarioSalvo.ifBlank { Conta.usuario }; s = Conta.senhaSalva; pronto = true
    }
}

/** Código em fonte fina e grande, em grupos ("123 4567") para ler de longe. */
@Composable
fun CodigoGrande(codigo: String, size: Int = 44) {
    val shown = if (codigo.length == 7 && codigo.all { it.isDigit() }) codigo.substring(0, 3) + " " + codigo.substring(3) else codigo
    BasicText(shown, style = TextStyle(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Light, fontSize = size.sp, letterSpacing = (size / 6f).sp, color = C.fg))
}

/** Senha com botão de ocultar. */
@Composable
fun SenhaOcultavel(senha: String, size: Int = 22) {
    var ver by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        BasicText(if (senha.isEmpty()) "—" else if (ver) senha else "•".repeat(senha.length),
            style = TextStyle(fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Light, fontSize = size.sp, letterSpacing = 3.sp, color = C.fg))
        if (senha.isNotEmpty()) Btn(if (ver) "Ocultar" else "Mostrar", locked = false) { ver = !ver }
    }
}

/** Bolinha do Status serv. */
@Composable
fun StatusServ(size: Int = 13) {
    val cor = if (Conta.premium) C.ok else C.warn
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        T("Status serv", size, C.muted, FontWeight.SemiBold)
        Box(Modifier.size((size * 0.8f).dp).shadow(6.dp, CircleShape, ambientColor = cor, spotColor = cor).clip(CircleShape).background(cor))
        T(Conta.statusTexto, size, cor, FontWeight.SemiBold)
    }
}

/**
 * Perfil da tela "Selecionar conta" (nota do simulador, 02/12: mesmo layout do Stream): anel colorido com a inicial,
 * nome e uma linha curta. O "+" tracejado é o Criar cadastro.
 */
@Composable
private fun PerfilAnel(inicial: String, nome: String, linha: String, c1: Color, c2: Color, mais: Boolean = false, mod: Modifier = Modifier, onClick: () -> Unit) {
    var f by remember { mutableStateOf(false) }
    Column(
        mod.width(150.dp).graphicsLayer { scaleX = if (f) 1.06f else 1f; scaleY = scaleX }
            .clip(RoundedCornerShape(18.dp))
            .background(if (f) C.a1.copy(alpha = .22f) else Color(0x14FFFFFF))
            .border(if (f) 2.dp else 1.dp, if (f) C.a1 else Color(0x26FFFFFF), RoundedCornerShape(18.dp))
            .onFocusChanged { val n = it.isFocused; if (n && !f) Sfx.tick(); f = n }
            .clickable(remember { MutableInteractionSource() }, null) { Sfx.ok(); onClick() }
            .padding(vertical = 14.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (mais) Box(Modifier.size(84.dp).border(2.dp, C.a1.copy(alpha = .7f), CircleShape), contentAlignment = Alignment.Center) { T("+", 40, C.a1, FontWeight.Light) }
        else Box(Modifier.size(84.dp).shadow(if (f) 18.dp else 8.dp, CircleShape, ambientColor = c1, spotColor = c1)
            .border(4.dp, Brush.sweepGradient(listOf(c1, c1, Color(0x22FFFFFF), c1, Color(0x22FFFFFF), c1)), CircleShape).padding(6.dp)
            .clip(CircleShape).background(Brush.linearGradient(listOf(c1, c2))), contentAlignment = Alignment.Center) {
            T(inicial, 32, Color(0xFF07101C), FontWeight.Bold)
        }
        T(nome, 16, C.fg, FontWeight.Bold, maxLines = 1)
        T(linha, 11, C.a1, FontWeight.SemiBold, maxLines = 1)
    }
}

/** Tela de entrada: aparece quando a abertura termina, a cada abertura, até a pessoa entrar, se cadastrar ou escolher convidado. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LoginDialog(st: AppState) {
    val r = LoginRascunho
    LaunchedEffect(Unit) { r.abrir() }
    val primeiro = remember { FocusRequester() }
    LaunchedEffect(r.etapa) { delay(90); try { primeiro.requestFocus() } catch (e: Exception) {} }
    fun fechar() { st.loginAsk = false; r.etapa = "inicio"; r.msg = ""; st.refocus++ }
    // entrou sozinho em segundo plano (código e senha salvos): fecha a tela de entrada
    val usuarioAoAbrir = remember { Conta.usuario }
    LaunchedEffect(Conta.usuario) { if (usuarioAoAbrir.isEmpty() && Conta.logado && r.etapa == "inicio") fechar() }

    Box(
        // fundo escuro e liso (sem a luz colorida no meio) e protegido: toque fora dos blocos não cai nas abas de baixo
        Modifier.fillMaxSize().seguraToques().background(Color(0xFA02040C)),
        contentAlignment = Alignment.Center
    ) {
        Column(Modifier.focusGroup(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            // logo de identificação do app. O servidor nunca aparece aqui (nem no cadastro nem no convidado): vem de fábrica
            // no APK e o painel define o de cada conta.
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Image(painterResource(R.mipmap.ic_launcher), null, Modifier.size(58.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                GradientText("LumeStarTV", TextStyle(fontFamily = F.logo, fontSize = 40.sp))
            }
            when (r.etapa) {
                "inicio" -> Column(
                    // "Selecionar conta" (0.16.3): mesmo layout do Stream, em vidro: perfis em anel, criar cadastro e convidado
                    Modifier.clip(RoundedCornerShape(22.dp)).vidro(RoundedCornerShape(22.dp), borda = Brush.linearGradient(listOf(C.a1.copy(alpha = .5f), C.a2.copy(alpha = .4f)))).padding(horizontal = 26.dp, vertical = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    T("SELECIONAR CONTA", 22, C.a1, FontWeight.Bold)
                    T("SEUS PERFIS", 12, C.muted, FontWeight.SemiBold)
                    val salvo = Conta.usuarioSalvo
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        PerfilAnel(if (salvo.isNotBlank()) "${salvo.first()}" else "→", if (salvo.isNotBlank()) "Minha conta" else "Entrar",
                            if (salvo.isNotBlank()) "código $salvo" else "código e senha", Color(0xFF7FD3FF), Color(0xFFB48CFF), mod = Modifier.focusRequester(primeiro)) {
                            r.msg = ""; if (salvo.isNotBlank() && r.u.isBlank()) r.u = salvo; r.etapa = "entrar"
                        }
                        PerfilAnel("C", "Convidado", "sem conta", Color(0xFFFF9AD5), Color(0xFFFFCF5A)) { Conta.escolherConvidado(); fechar() }
                        PerfilAnel("", "Criar cadastro", "nome e WhatsApp", C.a1, C.a2, mais = true) { r.msg = ""; r.etapa = "cadastro" }
                    }
                    Box(Modifier.fillMaxWidth().height(1.dp).background(Brush.horizontalGradient(listOf(Color.Transparent, Color(0x33FFFFFF), Color.Transparent))))
                    T("Convidado assiste ao que já está no app; Configurações e a sua IPTV ficam travadas. Para entrar em outro aparelho, use o mesmo código e senha.", 12, C.muted, lineHeight = 17, modifier = Modifier.width(500.dp))
                }
                else -> Column(
                    Modifier.width(560.dp).clip(RoundedCornerShape(20.dp)).vidro(RoundedCornerShape(20.dp), borda = Brush.linearGradient(listOf(C.a1, C.a2))).padding(24.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    when (r.etapa) {
                        "entrar" -> {
                            T("ENTRAR", 11, C.a1, FontWeight.Bold)
                            T("Digite o seu código e a sua senha", 18, C.fg, FontWeight.ExtraBold)
                            Box(Modifier.focusRequester(primeiro)) { FieldRow(st, "Código", r.u, false, hint = "7 números", salvarAoVoltar = true) { r.u = it.trim() } }
                            FieldRow(st, "Senha", r.s, false, secret = true, salvarAoVoltar = true) { r.s = it }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Btn(if (r.busy) "Entrando…" else "Entrar", locked = false, primary = true) {
                                    if (r.busy) return@Btn
                                    if (r.u.isBlank() || r.s.isBlank()) { r.msg = "Preencha código e senha."; return@Btn }
                                    r.busy = true; r.msg = ""
                                    Conta.entrar(r.u, r.s) { m, ok -> r.busy = false; r.msg = m; if (ok) { st.say("Bem-vindo, ${Conta.nome.ifBlank { Conta.usuario }}! $m"); fechar() } }
                                }
                                Btn("Voltar", locked = false) { r.msg = ""; r.etapa = "inicio" }
                            }
                            Btn("Esqueci minha senha", locked = false) { r.msg = ""; r.etapa = "recuperar" }
                        }
                        "recuperar" -> {
                            T("RECUPERAR SENHA", 11, C.a1, FontWeight.Bold)
                            T("Confirme os dados do seu cadastro", 18, C.fg, FontWeight.ExtraBold)
                            T("Se nome, sobrenome e WhatsApp baterem com o cadastro, você recebe o seu código e uma nova senha no WhatsApp.", 12, C.muted, lineHeight = 17)
                            Box(Modifier.focusRequester(primeiro)) { FieldRow(st, "Nome", r.nome, false, hint = "Como no cadastro", salvarAoVoltar = true) { r.nome = it.trim() } }
                            FieldRow(st, "Sobrenome", r.sobrenome, false, hint = "Como no cadastro", salvarAoVoltar = true) { r.sobrenome = it.trim() }
                            FieldRow(st, "WhatsApp", r.zap, false, hint = "DDD + número, ex.: 22999998888", salvarAoVoltar = true) { r.zap = it.filter { c -> c.isDigit() } }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Btn(if (r.busy) "Enviando…" else "Pedir nova senha", locked = false, primary = true) {
                                    if (r.busy) return@Btn
                                    if (r.nome.length < 2 || r.sobrenome.length < 2) { r.msg = "Preencha nome e sobrenome."; return@Btn }
                                    if (r.zap.length < 10) { r.msg = "WhatsApp com DDD, só números."; return@Btn }
                                    r.busy = true; r.msg = ""
                                    Conta.recuperar(r.nome, r.sobrenome, r.zap) { m, _ -> r.busy = false; r.msg = m }
                                }
                                Btn("Voltar", locked = false) { r.msg = ""; r.etapa = "entrar" }
                            }
                        }
                        "cadastro" -> {
                            T("CRIAR CADASTRO", 11, C.a1, FontWeight.Bold)
                            T("Seus dados para o suporte falar com você", 18, C.fg, FontWeight.ExtraBold)
                            Box(Modifier.focusRequester(primeiro)) { FieldRow(st, "Nome", r.nome, false, hint = "Seu nome", salvarAoVoltar = true) { r.nome = it.trim() } }
                            FieldRow(st, "Sobrenome", r.sobrenome, false, hint = "Seu sobrenome", salvarAoVoltar = true) { r.sobrenome = it.trim() }
                            FieldRow(st, "WhatsApp", r.zap, false, hint = "DDD + número, ex.: 22999998888", salvarAoVoltar = true) { r.zap = it.filter { c -> c.isDigit() } }
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Btn(if (r.busy) "Criando…" else "Criar cadastro", locked = false, primary = true) {
                                    if (r.busy) return@Btn
                                    if (r.nome.length < 2 || r.sobrenome.length < 2) { r.msg = "Preencha nome e sobrenome."; return@Btn }
                                    if (r.zap.length < 10) { r.msg = "WhatsApp com DDD, só números."; return@Btn }
                                    r.busy = true; r.msg = ""
                                    Conta.cadastrar(r.nome, r.sobrenome, r.zap) { m, cod, senha ->
                                        r.busy = false; r.msg = m
                                        if (cod.isNotEmpty()) { r.codigoNovo = cod; r.senhaNova = senha; r.u = cod; r.s = senha; r.etapa = "pronto" }
                                    }
                                }
                                Btn("Voltar", locked = false) { r.msg = ""; r.etapa = "inicio" }
                            }
                        }
                        "pronto" -> {
                            T("CADASTRO CRIADO", 11, C.ok, FontWeight.Bold)
                            T("Anote o seu código e a sua senha", 18, C.fg, FontWeight.ExtraBold)
                            T("Use os dois para entrar em outro aparelho (até 3). Eles também ficam em Configurações › Minha conta.", 12, C.muted, lineHeight = 17)
                            T("CÓDIGO", 11, C.muted, FontWeight.Bold)
                            CodigoGrande(r.codigoNovo, 46)
                            T("SENHA", 11, C.muted, FontWeight.Bold)
                            SenhaOcultavel(r.senhaNova)
                            StatusServ()
                            Box(Modifier.focusRequester(primeiro)) { Btn("Começar a assistir", locked = false, primary = true) { st.say(Conta.texto()); fechar() } }
                        }
                    }
                    if (r.msg.isNotEmpty()) T(r.msg, 13, if (r.etapa == "pronto" || Conta.premium || (r.etapa == "recuperar" && r.msg.startsWith("Dados conferidos"))) C.ok else C.warn, FontWeight.SemiBold, lineHeight = 18)
                }
            }
        }
    }
}

/** Código, senha (com ocultar) e Status serv de quem entrou. */
@Composable
fun MinhaConta(st: AppState, locked: Boolean) {
    if (!Conta.logado) {
        T("Você ainda não entrou numa conta.", 14, C.muted)
        Btn("Entrar ou criar cadastro", locked = locked, primary = true) { LoginRascunho.etapa = "inicio"; st.loginAsk = true }
        return
    }
    Column(
        Modifier.fillMaxWidth().widthIn(max = 620.dp).clip(RoundedCornerShape(16.dp)).vidro(RoundedCornerShape(16.dp), borda = Brush.linearGradient(listOf(C.a1, C.a2))).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        T("MINHA CONTA" + if (Conta.nome.isNotBlank()) " · ${Conta.nome}" else "", 11, C.a1, FontWeight.Bold)
        CodigoGrande(Conta.usuario, 36)
        SenhaOcultavel(Conta.senhaSalva, 18)
        StatusServ()
        T(Conta.texto(), 13, if (Conta.premium) C.ok else C.warn, FontWeight.SemiBold, lineHeight = 18)
        Btn("Sair da conta", locked = locked) { Conta.sair(); st.say("Você saiu da conta") }
    }
}

/** Configurações para quem não tem conta ativa: só entrar e atualizar o app. */
@Composable
fun ConfigBloqueada(st: AppState, locked: Boolean) {
    val ctx = LocalContext.current
    var status by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(start = 28.dp, end = 28.dp, top = 56.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        T("Configurações", 30, C.fg, FontWeight.ExtraBold)
        T("🔒 " + Conta.texto(), 15, C.warn, FontWeight.SemiBold)
        T("As configurações, os ajustes e a sincronização da sua conta IPTV e das suas listas ficam liberados com a assinatura ativa. Sem ela, o app usa só as listas de fábrica; ao renovar, tudo volta.", 13, C.muted, lineHeight = 19, modifier = Modifier.width(620.dp))
        MinhaConta(st, locked)
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            // sem conta, o "Entrar ou criar cadastro" já está no bloco de cima (MinhaConta): aqui só aparece para trocar de conta
            if (Conta.logado) Btn("Entrar com outra conta", locked = locked, primary = true) { LoginRascunho.etapa = "inicio"; st.loginAsk = true }
            Btn("Procurar atualização do app", locked = locked) {
                status = "Procurando…"
                Updater.check(ctx) { r -> st.update = r; status = if (r.status == "new") "" else if (r.status == "same") "Você já tem a versão mais recente." else "Não consegui procurar agora."; if (r.status == "new" && r.apkUrl != null && !BuildConfig.TESTE) st.updAsk = true }
            }
        }
        if (status.isNotEmpty()) T(status, 13, C.muted)
        T("Versão instalada: ${Updater.currentVersion(ctx)}", 12, C.dim)
    }
}

/** No topo das Configurações, à direita e sempre visível: o código de acesso e o Status serv. */
@Composable
fun ContaResumo(st: AppState, locked: Boolean) {
    if (!Conta.logado) return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
        Column(horizontalAlignment = Alignment.End) {
            T("CÓDIGO DE ACESSO", 9, C.muted, FontWeight.Bold)
            CodigoGrande(Conta.usuario, 24)
        }
        Box(Modifier.width(1.dp).height(34.dp).background(C.line))
        StatusServ(12)
    }
}
