package com.lumestar.tv

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlin.concurrent.thread

/** Linha de campo: aperte OK para abrir o teclado virtual. */
/** [ocultar]: depois de salvo, o valor não aparece mais (nem no teclado); para trocar, digita-se de novo. */
@Composable
fun FieldRow(st: AppState, label: String, value: String, locked: Boolean, secret: Boolean = false, hint: String = "", ocultar: Boolean = false, salvarAoVoltar: Boolean = false, onDone: (String) -> Unit) {
    val oculto = ocultar && value.isNotEmpty()
    var f by remember { mutableStateOf(false) }
    val req = remember { FocusRequester() }
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.bg).padding(start = 14.dp, top = 5.dp, bottom = 5.dp, end = 5.dp), verticalAlignment = Alignment.CenterVertically) {
        T(label, 13, C.muted, FontWeight.SemiBold, modifier = Modifier.width(130.dp))
        Box(
            Modifier.weight(1f).height(36.dp).clip(RoundedCornerShape(10.dp)).background(C.panel2)
                .border(if (f) 2.dp else 1.dp, if (f) C.a1 else C.line, RoundedCornerShape(10.dp))
                .focusRequester(req).focusProperties { canFocus = !locked }
                .onFocusChanged { val x = it.isFocused; if (x && !f) Sfx.tick(); f = x }
                .clickable(remember { MutableInteractionSource() }, null) {
                    Sfx.ok()
                    st.kb = if (oculto) KbTarget(label, "", secret, "Digite de novo para trocar", ret = req, salvarAoVoltar = salvarAoVoltar) { if (it.isNotBlank()) onDone(it) }
                            else KbTarget(label, value, secret, hint, ret = req, salvarAoVoltar = salvarAoVoltar, done = onDone)
                }
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            val shown = if (value.isEmpty()) (hint.ifBlank { "Vazio · OK para digitar" }) else if (oculto) "🔒 Salvo e oculto · OK para trocar" else if (secret) "•".repeat(minOf(value.length, 14)) else value
            T(shown, 13, if (value.isEmpty()) C.dim else C.fg, FontWeight.SemiBold, maxLines = 1)
        }
    }
}

@Composable
fun AccountsPanel(st: AppState, locked: Boolean) {
    val ctx = LocalContext.current
    var slot by remember { mutableIntStateOf(Store.activeAcc.coerceAtLeast(0)) }
    var tick by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    tick.let { }
    val a = Store.accounts[slot]
    T("Até 3 contas no padrão Xtream Codes (URL do servidor + usuário + senha). A conta em uso alimenta TV ao vivo, Filmes, Séries e as demais abas. Depois de salvos, servidor, usuário e senha ficam ocultos; a senha fica criptografada no aparelho.", 13, C.muted, lineHeight = 19)
    Seg("Contas salvas", (0..2).map { i -> i to (Store.accounts[i].name.ifBlank { "Conta ${i + 1}" } + if (Store.activeAcc == i) " · em uso" else "") }, slot, locked) { slot = it }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        FieldRow(st, "Nome da conta", a.name, locked, hint = "Ex.: Minha IPTV") { a.name = it.trim(); Store.saveAccounts(); tick++ }
        FieldRow(st, "URL do servidor", a.url, locked, hint = "Ex.: http://servidor.com:8080", ocultar = true) { a.url = it.trim(); a.ok = false; a.info = ""; Store.saveAccounts(); tick++ }
        FieldRow(st, "Usuário", a.user, locked, ocultar = true) { a.user = it.trim(); a.ok = false; a.info = ""; Store.saveAccounts(); tick++ }
        FieldRow(st, "Senha", a.pass, locked, secret = true) { a.pass = it; a.ok = false; a.info = ""; Store.saveAccounts(); tick++ }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Btn(if (busy) "Conectando…" else "Conectar e testar", locked = locked, primary = true) {
            if (busy) return@Btn
            if (!a.filled) { a.info = "Preencha URL do servidor, usuário e senha."; tick++; return@Btn }
            busy = true; a.info = "Conectando ao servidor…"; tick++
            val main = android.os.Handler(android.os.Looper.getMainLooper())
            thread { val r = try { Xtream.test(a) to true } catch (e: Throwable) { Net.why(e) to false }; main.post { a.info = r.first; a.ok = r.second; busy = false; Store.saveAccounts(); tick++ } }
        }
        Btn(if (Store.activeAcc == slot) "✓ Conta em uso" else "Usar esta conta", locked = locked) {
            if (!a.ok) { st.say("Teste a conexão desta conta primeiro"); return@Btn }
            Store.activeAcc = slot; Store.saveAccounts(); tick++
            st.say("Conta em uso: ${a.name.ifBlank { "Conta ${slot + 1}" }}. Atualizando as abas…")
            Catalog.refresh(ctx) { st.say(it) }
        }
        Btn("Apagar dados", locked = locked) {
            Store.accounts[slot] = Account(); if (Store.activeAcc == slot) Store.activeAcc = -1
            Store.saveAccounts(); tick++; st.say("Dados da conta apagados"); Catalog.refresh(ctx)
        }
    }
    if (a.info.isNotBlank()) T(a.info, 13, if (a.ok) C.ok else C.muted, FontWeight.SemiBold, lineHeight = 18)
    PhoneBox(st)
}

@Composable
fun ListsPanel(st: AppState, locked: Boolean) {
    val ctx = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    tick.let { }
    T("Cole o endereço de uma lista M3U, M3U8, JSON ou TXT. Cada canal, filme e série vai sozinho para a aba certa, pelo grupo (group-title) e pelo nome.", 13, C.muted, lineHeight = 19)
    PhoneBox(st)
    if (Store.lists.isEmpty()) T("Nenhuma lista ainda.", 13, C.dim) else T("LISTAS SALVAS (${Store.lists.size})", 10, C.muted, FontWeight.Bold)
    Store.lists.toList().forEachIndexed { i, l ->
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.bg).padding(12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                T(l.name, 13, C.fg, FontWeight.Bold, maxLines = 1)
                T(if (Store.NATIVAS.any { it.second == l.url }) "Lista de fábrica" else "🔒 Endereço oculto", 11, C.dim, maxLines = 1)
                if (l.info.isNotBlank()) T(l.info, 11, C.muted, maxLines = 1)
            }
            Btn("Remover", locked = locked) { Store.lists.removeAt(i); Store.saveLists(); tick++; Catalog.refresh(ctx) }
        }
    }
    val faltam = Store.NATIVAS.filter { (_, u) -> !Store.hasList(u) }
    if (faltam.isNotEmpty()) Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.bg).padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        T("LISTAS DE FÁBRICA (grátis e legais, atualizadas toda semana)", 10, C.a1, FontWeight.Bold)
        faltam.forEach { (n, u) -> Btn("+ " + n.removeSuffix(" (LumeStarTV)"), locked = locked) { Store.addList(n, u); tick++; Catalog.refresh(ctx); st.say("Lista adicionada: " + n.removeSuffix(" (LumeStarTV)")) } }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Btn("+ Adicionar lista", locked = locked, primary = true) {
            st.kb = KbTarget("Endereço da lista", "", hint = "http://servidor/lista.m3u") { url ->
                val u = url.trim()
                if (!u.contains("://")) { st.say("O endereço precisa começar com http:// ou https://"); return@KbTarget }
                if (!Store.addList("Lista ${Store.lists.size + 1}", u)) { st.say("Essa lista já está salva. Não foi adicionada de novo."); return@KbTarget }
                tick++
                st.say("Lista adicionada. Carregando…")
                Catalog.refresh(ctx) { st.say(it) }
            }
        }
        Btn(if (Catalog.loading) "Atualizando…" else "Atualizar agora", locked = locked) { Catalog.refresh(ctx) { st.say(it) } }
    }
    if (Catalog.status.isNotBlank()) T(Catalog.status, 12, C.muted, lineHeight = 17)
    T("Formatos aceitos: M3U, M3U8, JSON e TXT. Se o servidor da lista for bloqueado na sua internet, use Configurações › Proxy.", 12, C.dim, lineHeight = 17)
}

/** Caixa "Enviar pelo celular": liga a página na rede de casa só enquanto estiver na tela. */
@Composable
fun PhoneBox(st: AppState) {
    val ctx = LocalContext.current
    val ip = remember { PhoneServer.address() }
    DisposableEffect(Unit) {
        val mine: (Map<String, String>) -> Unit = { f ->
            if (f["tipo"] == "tema") {
                CustomTheme.load(); THEMES[CustomTheme.ID]?.let { C.pal = it; st.prefs.theme = CustomTheme.ID }
                st.say("Imagem recebida: tema Anime aplicado")
            } else if (f["tipo"] == "tmdb") {
                st.say("Chave do TMDB recebida. Testando…")
                val k = f["chave"].orEmpty()
                Tmdb.test(k) { m, ok -> if (ok) { Tmdb.setKey(k); st.say("TMDB ligado. As capas vão aparecendo nas abas.") } else st.say(m) }
            } else if (f["tipo"] == "site" || f["tipo"] == "fluxo") {
                val site = f["tipo"] == "site"
                val vagas = if (site) PP.webs else PP.streams
                val u = f["url"].orEmpty().trim()
                val i = vagas.indexOfFirst { it.url.isBlank() }
                if (vagas.any { it.url == u }) st.say("Esse endereço já está salvo na TV.")
                else if (i < 0) st.say(if (site) "Os 5 sites já estão ocupados. Apague um para receber outro." else "As vagas de transmissão já estão ocupadas. Apague uma para receber outra.")
                else {
                    vagas[i] = Slot(f["nome"].orEmpty().ifBlank { u.substringAfter("://").substringBefore('/') }, u); PP.saveSlots()
                    st.say(if (site) "Site recebido do celular" else "Transmissão recebida do celular")
                }
            } else if (f["tipo"] == "lista") {
                if (!Store.addList(f["nome"].orEmpty().ifBlank { "Lista ${Store.lists.size + 1}" }, f["url"].orEmpty())) st.say("Essa lista já está salva. Não foi adicionada de novo.")
                else { st.say("Lista recebida do celular. Carregando…"); Catalog.refresh(ctx) { st.say(it) } }
            } else {
                val i = Store.accounts.indexOfFirst { !it.filled }.let { if (it < 0) Store.activeAcc.coerceAtLeast(0) else it }
                val a = Account(f["nome"].orEmpty().ifBlank { "Conta ${i + 1}" }, f["servidor"].orEmpty(), f["usuario"].orEmpty(), f["senha"].orEmpty())
                Store.accounts[i] = a; Store.saveAccounts()
                st.say("Conta recebida do celular. Testando…")
                val main = android.os.Handler(android.os.Looper.getMainLooper())
                thread {
                    val r = try { Xtream.test(a) to true } catch (e: Throwable) { Net.why(e) to false }
                    main.post {
                        a.info = r.first; a.ok = r.second
                        if (a.ok) { Store.activeAcc = i; Store.saveAccounts(); st.say("Conta conectada. Atualizando as abas…"); Catalog.refresh(ctx) { st.say(it) } }
                        else { Store.saveAccounts(); st.say("A conta não conectou: ${r.first}") }
                    }
                }
            }
        }
        PhoneServer.onReceive = mine
        PhoneServer.start()
        onDispose { PhoneServer.stop(); if (PhoneServer.onReceive === mine) PhoneServer.onReceive = null }
    }
    var f by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.a2.copy(alpha = if (f) .22f else .12f))
        .border(if (f) 2.dp else 1.dp, if (f) C.a1 else C.a2.copy(alpha = .4f), RoundedCornerShape(12.dp))
        .onFocusChanged { val n = it.isFocused; if (n && !f) Sfx.tick(); f = n }.focusable()
        .padding(14.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        T("ENVIAR PELO CELULAR", 10, C.a2, FontWeight.Bold)
        if (ip == null) T("A TV não está conectada a uma rede.", 13, C.fg, FontWeight.SemiBold)
        else {
            Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                val qr = remember(ip) { Controle.qr("http://$ip:${PhoneServer.PORT}") }
                if (qr != null) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    androidx.compose.foundation.Image(qr, "QR Code para enviar pelo celular", Modifier.size(132.dp).clip(RoundedCornerShape(8.dp)), filterQuality = androidx.compose.ui.graphics.FilterQuality.None)
                    T("Aponte a câmera do celular", 10, C.a1, FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
                }
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    T("Ou, no celular (mesmo Wi-Fi da TV), abra no navegador:", 12, C.muted)
                    T("http://$ip:${PhoneServer.PORT}", 20, C.fg, FontWeight.ExtraBold)
                    T("Cole a lista, a conta IPTV, uma transmissão de rede, um site, a chave do TMDB ou a imagem do tema e toque em Enviar. A TV recebe na hora.", 12, C.muted, lineHeight = 17)
                }
            }
        }
    }
}

@Composable
fun AdultPanel(st: AppState, locked: Boolean) {
    var tick by remember { mutableIntStateOf(0) }
    tick.let { }
    T("Categorias adultas (+18, XXX, Adulto…) ficam escondidas de todas as abas e da pesquisa. Para mostrar, digite o PIN. O bloqueio volta sozinho quando o app é fechado.", 13, C.muted, lineHeight = 19)
    KV(listOf("Situação" to if (Store.adultOpen) "Liberado até fechar o app" else "Bloqueado com PIN", "PIN padrão" to "0000 (troque abaixo)"))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        if (Store.adultOpen) Btn("Bloquear agora", locked = locked, primary = true) { Store.adultOpen = false; Catalog.rev++; tick++; st.say("Conteúdo adulto bloqueado") }
        else Btn("Liberar com PIN", locked = locked, primary = true) {
            st.kb = KbTarget("PIN", "", secret = true, hint = "4 números") { pin ->
                if (pin.trim() == Store.adultPin) { Store.adultOpen = true; Catalog.rev++; tick++; st.say("Conteúdo adulto liberado até fechar o app") } else st.say("PIN incorreto")
            }
        }
        Btn("Trocar PIN", locked = locked) {
            st.kb = KbTarget("PIN atual", "", secret = true) { old ->
                if (old.trim() != Store.adultPin) { st.say("PIN incorreto"); return@KbTarget }
                st.kb = KbTarget("Novo PIN (4 números)", "", secret = true) { n ->
                    if (Regex("\\d{4}").matches(n.trim())) { Store.setPin(n.trim()); st.say("PIN trocado") } else st.say("O PIN precisa ter 4 números")
                }
            }
        }
    }
}

/** Configurações › Controle pelo celular: endereço, código de pareamento e desconectar. */
@Composable
fun CelularPanel(st: AppState, locked: Boolean) {
    var tick by remember { mutableIntStateOf(0) }
    tick.let { }
    val ip = remember { PhoneServer.address() }
    T("O celular vira controle remoto da TV: setas, OK, Voltar, Play/Pausa, volume e um campo para digitar (pesquisa e senhas). Funciona com o celular no mesmo Wi-Fi e o LumeStarTV aberto na TV.", 13, C.muted, lineHeight = 19)
    if (PP.controleCelular) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.a2.copy(alpha = .12f)).border(1.dp, C.a2.copy(alpha = .4f), RoundedCornerShape(12.dp)).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)) {
            if (ip == null) T("A TV não está conectada a uma rede.", 13, C.fg, FontWeight.SemiBold)
            else Row(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
                val qr = remember(ip, Controle.codigo) { Controle.qr("http://$ip:${PhoneServer.PORT}/controle?c=${Controle.codigo}") }
                if (qr != null) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    androidx.compose.foundation.Image(qr, "QR Code do controle", Modifier.size(132.dp).clip(RoundedCornerShape(8.dp)), filterQuality = androidx.compose.ui.graphics.FilterQuality.None)
                    T("Mais fácil: aponte a câmera", 10, C.a1, FontWeight.Bold, modifier = Modifier.padding(top = 4.dp))
                }
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                T("Ou, no celular, abra no navegador:", 12, C.muted)
                T("http://$ip:${PhoneServer.PORT}/controle", 20, C.fg, FontWeight.ExtraBold)
                T("e digite o código (só na primeira vez em cada celular):", 12, C.muted)
                T(Controle.codigo.toCharArray().joinToString("  "), 30, C.a1, FontWeight.ExtraBold)
                }
            }
        }
    }
    KV(listOf("Situação" to if (PP.controleCelular) "Ligado" else "Desligado", "Celulares conectados" to "${Controle.conectados}"))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Btn(if (PP.controleCelular) "Desligar" else "Ligar", locked = locked, primary = !PP.controleCelular) {
            PP.controleCelular = !PP.controleCelular
            if (PP.controleCelular) Controle.ligarServidor() else Controle.desligarServidor()
            tick++; st.say(if (PP.controleCelular) "Controle pelo celular ligado" else "Controle pelo celular desligado")
        }
        if (Controle.conectados > 0) Btn("Desconectar celulares", locked = locked) { Controle.desconectarTodos(); tick++; st.say("Celulares desconectados. Código novo na tela.") }
    }
    T("Segurança: só celulares que digitarem o código controlam a TV. 5 códigos errados bloqueiam por 1 minuto. \"Desconectar celulares\" apaga todos e troca o código.", 11, C.dim, lineHeight = 16)
}
