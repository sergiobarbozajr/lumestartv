package com.lumestar.tv

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/**
 * Conta do usuário (painel de contas, ver painel/painel.py).
 * Convidado: assiste tudo o que já existe, mas não entra em Configurações nem altera ajustes.
 * Conta ativa (premium): tudo liberado. A senha nunca fica no aparelho: só o token que o painel devolve.
 * Sem internet, vale o último estado salvo até a data de vencimento.
 */
object Conta {
    private lateinit var app: Context
    private fun sp() = app.getSharedPreferences("lumestar-conta", Context.MODE_PRIVATE)
    private val main = android.os.Handler(android.os.Looper.getMainLooper())

    var usuario by mutableStateOf(""); private set
    var estado by mutableStateOf(""); private set          // ativa | vencida | expirada | bloqueada | "" (sem conta)
    var vence by mutableStateOf(""); private set
    var reativarAte by mutableStateOf(""); private set
    /** o usuário já escolheu "continuar como convidado" (não mostra o login a cada abertura) */
    var convidado by mutableStateOf(false); private set

    val logado get() = sp().getString("token", "").orEmpty().isNotEmpty()
    /** Libera Configurações e ajustes. O APK do teste automático (-Pteste) já vem liberado. */
    val premium get() = BuildConfig.TESTE || (estado == "ativa" && !vencidoLocal())

    /** Endereço nativo do painel: o cliente nunca vê nem digita isso; só aparece no toque oculto de suporte (ver LoginDialog). */
    private const val SERVIDOR_NATIVO = BuildConfig.SERVIDOR_PADRAO
    var servidor: String
        get() = sp().getString("servidor", "").orEmpty().ifBlank { SERVIDOR_NATIVO }
        set(v) { sp().edit().putString("servidor", v.trim().trimEnd('/')).apply() }

    /** Usuário e senha guardados no aparelho (senha criptografada) para preencher e entrar de novo sozinho. */
    val usuarioSalvo get() = sp().getString("u", "").orEmpty()
    val senhaSalva get() = try { Secret.dec(sp().getString("s", "").orEmpty()) } catch (e: Throwable) { "" }

    /** Quando a assinatura passa a valer ou deixa de valer, recarrega o catálogo (conta e listas IPTV próprias só com assinatura). */
    private var premiumAntes: Boolean? = null
    private fun conferirAcesso() {
        val agora = premium
        if (premiumAntes != null && premiumAntes != agora) Catalog.refresh(app)
        premiumAntes = agora
    }

    fun init(c: Context) {
        app = c.applicationContext
        val p = sp()
        usuario = p.getString("usuario", "").orEmpty(); estado = p.getString("estado", "").orEmpty()
        vence = p.getString("vence", "").orEmpty(); reativarAte = p.getString("reativar", "").orEmpty()
        convidado = p.getBoolean("convidado", false)
        premiumAntes = premium
        if (logado) atualizar() else if (usuarioSalvo.isNotEmpty() && senhaSalva.isNotEmpty() && !convidado) entrar(usuarioSalvo, senhaSalva) { _, _ -> }
    }

    private fun vencidoLocal() = try { java.time.LocalDate.parse(vence).isBefore(java.time.LocalDate.now()) } catch (e: Throwable) { false }

    private fun aparelho(): String {
        val id = try { android.provider.Settings.Secure.getString(app.contentResolver, android.provider.Settings.Secure.ANDROID_ID) } catch (e: Throwable) { null } ?: "sem-id"
        return java.security.MessageDigest.getInstance("SHA-256").digest(("lumestar:" + id).toByteArray()).joinToString("") { "%02x".format(it) }.take(32)
    }

    private fun post(caminho: String, corpo: JSONObject): Pair<Int, JSONObject> {
        val base = servidor.ifBlank { throw IllegalStateException("Informe o endereço do servidor.") }
        val url = (if (base.contains("://")) base else "http://$base") + caminho
        val c = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; doOutput = true; connectTimeout = 8000; readTimeout = 10000
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
        c.outputStream.use { it.write(corpo.toString().toByteArray()) }
        val cod = c.responseCode
        val txt = (if (cod < 400) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: "{}"
        return cod to try { JSONObject(txt) } catch (e: Throwable) { JSONObject().put("erro", "Resposta inválida do servidor.") }
    }

    private fun guardar(j: JSONObject, token: String? = null) {
        val e = sp().edit()
        token?.let { e.putString("token", it) }
        e.putString("usuario", j.optString("usuario")).putString("estado", j.optString("estado"))
            .putString("vence", j.optString("vence")).putString("reativar", j.optString("reativar_ate")).apply()
        usuario = j.optString("usuario"); estado = j.optString("estado"); vence = j.optString("vence"); reativarAte = j.optString("reativar_ate")
    }

    private fun limpar() {
        sp().edit().remove("token").remove("usuario").remove("estado").remove("vence").remove("reativar").apply()
        usuario = ""; estado = ""; vence = ""; reativarAte = ""
    }

    /** Entrar com usuário e senha. cb(mensagem, deu certo) na linha da tela. */
    fun entrar(u: String, s: String, cb: (String, Boolean) -> Unit) {
        thread {
            val r = try {
                val (cod, j) = post("/api/entrar", JSONObject().put("usuario", u.trim()).put("senha", s).put("aparelho", aparelho())
                    .put("nome", (android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL).trim()))
                if (cod == 200 && j.optBoolean("ok")) {
                    main.post {
                        guardar(j, j.optString("token")); convidado = false
                        sp().edit().putBoolean("convidado", false).putString("u", u.trim()).putString("s", Secret.enc(s)).apply()
                        conferirAcesso()
                    }
                    texto(j) to true
                }
                else j.optString("erro", "Não foi possível entrar.") to false
            } catch (e: Throwable) { (e.message?.takeIf { it.startsWith("Informe") } ?: "Não consegui falar com o servidor. Confira o endereço e a internet.") to false }
            main.post { cb(r.first, r.second) }
        }
    }

    /** Confere a conta no servidor (ao abrir o app). Sem internet, mantém o último estado salvo. */
    fun atualizar(cb: (() -> Unit)? = null) {
        val tok = sp().getString("token", "").orEmpty(); if (tok.isEmpty()) return
        thread {
            try {
                val (cod, j) = post("/api/estado", JSONObject().put("token", tok))
                main.post {
                    if (cod == 200 && j.optBoolean("ok")) guardar(j)
                    else if (cod == 401) { limpar(); if (usuarioSalvo.isNotEmpty() && senhaSalva.isNotEmpty()) entrar(usuarioSalvo, senhaSalva) { _, _ -> } }
                    conferirAcesso(); cb?.invoke()
                }
            } catch (e: Throwable) { main.post { cb?.invoke() } }
        }
    }

    fun sair() {
        val tok = sp().getString("token", "").orEmpty()
        if (tok.isNotEmpty()) thread { try { post("/api/sair", JSONObject().put("token", tok)) } catch (e: Throwable) {} }
        limpar(); sp().edit().remove("s").apply() // sair esquece a senha (o usuário continua preenchido)
        conferirAcesso()
    }

    fun escolherConvidado() { convidado = true; sp().edit().putBoolean("convidado", true).apply(); conferirAcesso() }

    private fun br(d: String) = try { java.time.LocalDate.parse(d).let { "%02d/%02d/%d".format(it.dayOfMonth, it.monthValue, it.year) } } catch (e: Throwable) { d }

    fun texto(j: JSONObject? = null): String {
        val e = j?.optString("estado") ?: estado; val v = br(j?.optString("vence") ?: vence); val r = br(j?.optString("reativar_ate") ?: reativarAte)
        return when (e) {
            "ativa" -> "Conta ativa até $v."
            "vencida" -> "Conta vencida em $v. Você pode reativar até $r."
            "expirada" -> "Conta vencida em $v e fora do prazo de reativação ($r)."
            "bloqueada" -> "Conta bloqueada. Fale com quem forneceu o acesso."
            else -> "Sem conta: modo convidado."
        }
    }
}

/** O que está sendo digitado na tela Entrar. Fica fora da tela para não se perder quando o teclado abre por cima. */
object LoginRascunho {
    var srv by mutableStateOf(""); var u by mutableStateOf(""); var s by mutableStateOf("")
    var msg by mutableStateOf(""); var busy by mutableStateOf(false); var verServidor by mutableStateOf(false)
    private var pronto = false
    fun abrir() {
        if (pronto) return
        srv = Conta.servidor; u = Conta.usuarioSalvo.ifBlank { Conta.usuario }; s = Conta.senhaSalva; verServidor = Conta.servidor.isBlank(); pronto = true
    }
}

/** Tela de entrada: aparece quando a abertura termina, até o usuário entrar ou escolher convidado. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LoginDialog(st: AppState) {
    val r = LoginRascunho
    LaunchedEffect(Unit) { r.abrir() }
    var srv by r::srv
    var u by r::u
    var s by r::s
    var msg by r::msg
    var busy by r::busy
    var verServidor by r::verServidor
    val primeiro = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(80); try { primeiro.requestFocus() } catch (e: Exception) {} }
    Box(Modifier.fillMaxSize().background(Color(0xE602040C)), contentAlignment = Alignment.Center) {
        Column(
            Modifier.width(520.dp).clip(RoundedCornerShape(20.dp)).background(C.panel).border(1.dp, C.a1, RoundedCornerShape(20.dp)).padding(26.dp).focusGroup(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(Modifier.combinedClickable(onClick = {}, onLongClick = { verServidor = true })) { T("ENTRAR", 11, C.a1, FontWeight.Bold) }
            T("Bem-vindo ao LumeStarTV", 22, C.fg, FontWeight.ExtraBold)
            T("Entre com a sua conta para liberar Configurações e todos os ajustes. Como convidado você assiste, mas não altera nada.", 13, C.muted, lineHeight = 18)
            Box(Modifier.focusRequester(primeiro)) { FieldRow(st, "Usuário", u, false, hint = "Seu usuário", salvarAoVoltar = true) { u = it.trim() } }
            FieldRow(st, "Senha", s, false, secret = true, salvarAoVoltar = true) { s = it }
            // endereço do servidor é nativo do app: fica oculto do cliente; só aparece com toque longo em "ENTRAR" (suporte)
            if (verServidor) FieldRow(st, "Servidor", srv, false, hint = "Ex.: 192.168.0.10:8080", salvarAoVoltar = true) { srv = it.trim(); Conta.servidor = srv }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Btn(if (busy) "Entrando…" else "Entrar", locked = false, primary = true) {
                    if (busy) return@Btn
                    if (u.isBlank() || s.isBlank()) { msg = "Preencha usuário e senha."; return@Btn }
                    busy = true; msg = ""
                    Conta.entrar(u, s) { m, ok -> busy = false; msg = m; if (ok) { s = ""; st.loginAsk = false; st.say("Bem-vindo, ${Conta.usuario}! $m"); st.refocus++ } }
                }
                Btn("Continuar como convidado", locked = false) { Conta.escolherConvidado(); st.loginAsk = false; st.refocus++ }
            }
            if (msg.isNotEmpty()) T(msg, 13, if (Conta.premium) C.ok else C.warn, FontWeight.SemiBold, lineHeight = 18)
        }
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
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Btn(if (Conta.logado) "Entrar com outra conta" else "Entrar com usuário e senha", locked = locked, primary = true) { st.loginAsk = true }
            Btn("Procurar atualização do app", locked = locked) {
                status = "Procurando…"
                Updater.check(ctx) { r -> st.update = r; status = if (r.status == "new") "" else if (r.status == "same") "Você já tem a versão mais recente." else "Não consegui procurar agora."; if (r.status == "new" && r.apkUrl != null) st.updAsk = true }
            }
            if (Conta.logado) Btn("Sair da conta", locked = locked) { Conta.sair(); st.say("Você saiu da conta") }
        }
        if (status.isNotEmpty()) T(status, 13, C.muted)
        T("Versão instalada: ${Updater.currentVersion(ctx)}", 12, C.dim)
    }
}

/** Linha com a conta no topo das Configurações (para quem está logado). */
@Composable
fun ContaResumo(st: AppState, locked: Boolean) {
    if (!Conta.logado || BuildConfig.TESTE && !Conta.logado) return
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        T("👤 ${Conta.usuario} · ${Conta.texto()}", 13, if (Conta.estado == "ativa") C.ok else C.warn, FontWeight.SemiBold)
        Btn("Sair da conta", locked = locked) { Conta.sair(); st.say("Você saiu da conta") }
    }
}
