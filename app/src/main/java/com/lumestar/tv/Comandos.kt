package com.lumestar.tv

import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import org.json.JSONObject

/** O que uma tecla pode fazer. [tecla] = vira esta tecla do Android; 0 = o app abre alguma coisa ([KeyMap.aoAcionar]). */
enum class Acao(val id: String, val nome: String, val tecla: Int) {
    CIMA("cima", "Seta para cima", KeyEvent.KEYCODE_DPAD_UP), BAIXO("baixo", "Seta para baixo", KeyEvent.KEYCODE_DPAD_DOWN),
    ESQUERDA("esquerda", "Seta para a esquerda", KeyEvent.KEYCODE_DPAD_LEFT), DIREITA("direita", "Seta para a direita", KeyEvent.KEYCODE_DPAD_RIGHT),
    OK("ok", "OK", KeyEvent.KEYCODE_DPAD_CENTER), VOLTAR("voltar", "Voltar", KeyEvent.KEYCODE_BACK),
    PLAY("play", "Play / Pausa", KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE), AVANCAR("avancar", "Avançar 10 s", KeyEvent.KEYCODE_MEDIA_FAST_FORWARD),
    RECUAR("recuar", "Voltar 10 s", KeyEvent.KEYCODE_MEDIA_REWIND), INFO("info", "Botões do vídeo", KeyEvent.KEYCODE_INFO),
    CANAL_MAIS("canalmais", "Próximo canal", KeyEvent.KEYCODE_CHANNEL_UP), CANAL_MENOS("canalmenos", "Canal anterior", KeyEvent.KEYCODE_CHANNEL_DOWN),
    MENU("menu", "Abrir o menu lateral", 0), PESQUISA("pesquisa", "Pesquisa", 0), VOZ("voz", "Pesquisar falando", 0),
    AOVIVO("aovivo", "TV ao vivo", 0), LISTA("lista", "Minha lista", 0), RADIO("radio", "Rádio", 0), INICIO("inicio", "Início", 0), CONFIG("config", "Configurações", 0);
    companion object { fun de(id: String) = values().firstOrNull { it.id == id } }
}

/**
 * Teclas do controle remoto. Cada controle tem o seu perfil (o do Fire TV e o da TV podem estar ligados juntos e mandar
 * a mesma tecla para coisas diferentes); o que não foi trocado no perfil segue o padrão do app.
 *
 * Uma tecla é guardada pelo código do Android ("k82") ou, quando o Android não a conhece (código 0, comum em controles
 * genéricos), pelo código do próprio aparelho ("s240"). Com "+" no fim é o toque longo: em controles com poucos botões,
 * como o do Fire TV Stick simples, um botão passa a ter duas funções.
 *
 * O botão de microfone do Fire TV e o Home nunca chegam aos aplicativos (o sistema fica com eles).
 */
object KeyMap {
    /** Teclas que nunca mudam no toque curto, para ninguém ficar sem conseguir navegar. */
    val SEGURAS = setOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
        KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_BACK)
    private val SETAS = setOf(KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT)
    /** Teclas do sistema: o app nem tenta trocar. */
    private val DO_SISTEMA = setOf(KeyEvent.KEYCODE_HOME, KeyEvent.KEYCODE_POWER, KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN, KeyEvent.KEYCODE_VOLUME_MUTE)

    /** O que já funciona em qualquer controle que tenha estes botões, sem mapear nada. */
    val PADRAO: Map<String, Acao> = mapOf(
        "k${KeyEvent.KEYCODE_ESCAPE}" to Acao.VOLTAR,
        "k${KeyEvent.KEYCODE_SEARCH}" to Acao.PESQUISA, "k${KeyEvent.KEYCODE_VOICE_ASSIST}" to Acao.VOZ, "k${KeyEvent.KEYCODE_ASSIST}" to Acao.VOZ,
        "k${KeyEvent.KEYCODE_GUIDE}" to Acao.AOVIVO, "k${KeyEvent.KEYCODE_TV}" to Acao.AOVIVO,
        "k${KeyEvent.KEYCODE_BOOKMARK}" to Acao.LISTA, "k${KeyEvent.KEYCODE_TV_RADIO_SERVICE}" to Acao.RADIO, "k${KeyEvent.KEYCODE_SETTINGS}" to Acao.CONFIG,
        "k${KeyEvent.KEYCODE_PROG_RED}" to Acao.LISTA, "k${KeyEvent.KEYCODE_PROG_GREEN}" to Acao.PESQUISA,
        "k${KeyEvent.KEYCODE_PROG_YELLOW}" to Acao.AOVIVO, "k${KeyEvent.KEYCODE_PROG_BLUE}" to Acao.RADIO,
        // algumas marcas mandam "próxima faixa" nos botões de pular
        "k${KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD}" to Acao.AVANCAR, "k${KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD}" to Acao.RECUAR,
        "k${KeyEvent.KEYCODE_MEDIA_STEP_FORWARD}" to Acao.AVANCAR, "k${KeyEvent.KEYCODE_MEDIA_STEP_BACKWARD}" to Acao.RECUAR,
    )

    class Perfil(var nome: String, val teclas: LinkedHashMap<String, Acao> = LinkedHashMap())
    val perfis = LinkedHashMap<String, Perfil>()
    /** Controle usado por último: é o perfil que a tela mostra e muda. */
    var atual by mutableStateOf("*"); private set
    /** Última tecla apertada (para o usuário conferir se o botão chega ao app). */
    var ultima by mutableStateOf(""); private set
    var rev by mutableIntStateOf(0)
    var msg by mutableStateOf("")
    /** Ação esperando uma tecla. */
    var capturando by mutableStateOf<Acao?>(null); private set
    /** Passo do assistente "Ensinar meu controle" (-1 = fechado). */
    var passo by mutableIntStateOf(-1); private set
    /** Ação do app (abrir pesquisa, rádio…); a tela principal preenche. false = não dá agora. */
    var aoAcionar: ((Acao) -> Boolean)? = null
    /** A ação veio da tabela padrão, não de uma escolha do usuário (com vídeo aberto, botão colorido não tira do vídeo). */
    var veioDoPadrao = false; private set

    val PASSOS = listOf(Acao.CIMA, Acao.BAIXO, Acao.ESQUERDA, Acao.DIREITA, Acao.OK, Acao.VOLTAR, Acao.PLAY, Acao.AVANCAR, Acao.RECUAR, Acao.INFO, Acao.CANAL_MAIS, Acao.CANAL_MENOS, Acao.MENU, Acao.PESQUISA, Acao.VOZ)
    private var guardar: ((String) -> Unit)? = null

    // ---------- guardar e ler ----------
    fun init(p: Prefs) { ler(p.controles, p.keymap); guardar = { p.controles = it } }

    /** [antigo] = formato até a 0.16.8 ("codigo=codigo,…"): vira o perfil "Todos os controles". */
    fun ler(json: String, antigo: String = "") {
        perfis.clear()
        try {
            if (json.isNotBlank()) { val o = JSONObject(json); for (id in o.keys()) { val x = o.getJSONObject(id); val t = x.getJSONObject("t"); val pf = Perfil(x.optString("n"))
                for (k in t.keys()) Acao.de(t.getString(k))?.let { pf.teclas[k] = it }; perfis[id] = pf } }
        } catch (e: Throwable) { perfis.clear() }
        if (json.isBlank() && antigo.isNotBlank()) {
            val pf = Perfil("Todos os controles")
            antigo.split(',').forEach { e -> val (a, b) = e.split('=').takeIf { it.size == 2 } ?: return@forEach
                val de = a.toIntOrNull() ?: return@forEach; val para = b.toIntOrNull() ?: return@forEach
                Acao.values().firstOrNull { it.tecla == para && it.tecla != 0 }?.let { pf.teclas["k$de"] = it } }
            if (pf.teclas.isNotEmpty()) perfis["*"] = pf
        }
        rev++
    }
    fun texto(): String = JSONObject().also { o -> perfis.forEach { (id, p) -> if (p.teclas.isNotEmpty()) o.put(id, JSONObject().put("n", p.nome).put("t", JSONObject().also { t -> p.teclas.forEach { (k, a) -> t.put(k, a.id) } })) } }.toString()
    private fun salvar() { guardar?.invoke(texto()); rev++ }

    // ---------- o que cada tecla faz ----------
    fun codigo(keyCode: Int, scanCode: Int) = if (keyCode != KeyEvent.KEYCODE_UNKNOWN) "k$keyCode" else "s$scanCode"
    /** Ação do toque curto ([longo] = toque longo) deste controle; null = a tecla segue como é. */
    fun acao(controle: String, cod: String, longo: Boolean = false): Acao? {
        val c = if (longo) "$cod+" else cod
        return perfis[controle]?.teclas?.get(c) ?: perfis["*"]?.teclas?.get(c) ?: if (longo) null else PADRAO[c]
    }
    /** Teclas deste controle que fazem [a], em palavras. */
    fun teclasDe(a: Acao, controle: String = atual): String {
        val t = LinkedHashSet<String>(); perfis[controle]?.teclas?.forEach { (k, v) -> if (v == a) t.add(k) }
        if (controle != "*") perfis["*"]?.teclas?.forEach { (k, v) -> if (v == a && perfis[controle]?.teclas?.containsKey(k) != true) t.add(k) }
        return t.joinToString(", ") { nomeTecla(it) }
    }
    fun nomeTecla(cod: String): String {
        val longo = cod.endsWith("+"); val c = cod.removeSuffix("+")
        val n = if (c.startsWith("s")) "botão ${c.drop(1)}" else NOMES[c.drop(1).toIntOrNull() ?: 0] ?: nomeAndroid(c.drop(1).toIntOrNull() ?: 0)
        return if (longo) "segurar $n" else n
    }
    private fun nomeAndroid(k: Int) = (try { KeyEvent.keyCodeToString(k) } catch (e: Throwable) { null } ?: "$k").removePrefix("KEYCODE_").replace('_', ' ').lowercase().replaceFirstChar { it.uppercase() }
    private val NOMES = mapOf(KeyEvent.KEYCODE_DPAD_UP to "Seta ▲", KeyEvent.KEYCODE_DPAD_DOWN to "Seta ▼", KeyEvent.KEYCODE_DPAD_LEFT to "Seta ◀", KeyEvent.KEYCODE_DPAD_RIGHT to "Seta ▶",
        KeyEvent.KEYCODE_DPAD_CENTER to "OK", KeyEvent.KEYCODE_ENTER to "Enter", KeyEvent.KEYCODE_BACK to "Voltar", KeyEvent.KEYCODE_MENU to "Menu ☰", KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE to "Play/Pausa",
        KeyEvent.KEYCODE_MEDIA_FAST_FORWARD to "Avançar ▶▶", KeyEvent.KEYCODE_MEDIA_REWIND to "Recuar ◀◀", KeyEvent.KEYCODE_PROG_RED to "Vermelho", KeyEvent.KEYCODE_PROG_GREEN to "Verde",
        KeyEvent.KEYCODE_PROG_YELLOW to "Amarelo", KeyEvent.KEYCODE_PROG_BLUE to "Azul", KeyEvent.KEYCODE_CHANNEL_UP to "Canal +", KeyEvent.KEYCODE_CHANNEL_DOWN to "Canal −", KeyEvent.KEYCODE_INFO to "Info",
        KeyEvent.KEYCODE_GUIDE to "Guia", KeyEvent.KEYCODE_SEARCH to "Lupa", KeyEvent.KEYCODE_VOICE_ASSIST to "Microfone", KeyEvent.KEYCODE_ASSIST to "Microfone", KeyEvent.KEYCODE_SETTINGS to "Engrenagem")

    /** Família do controle pelo nome que ele informa: só para a dica na tela. */
    fun familia(nome: String): String {
        val n = nome.lowercase()
        return when {
            n.isBlank() || n == "virtual" || n.contains("virtual") -> ""
            n.contains("amazon") || n.contains("fire tv") || n.contains("alexa") -> "Fire TV: Home e microfone ficam com o sistema e não chegam aos apps. Para pesquisar falando, use um toque longo (ex.: segurar Menu)."
            n.contains("gamepad") || n.contains("controller") || n.contains("xbox") || n.contains("dualshock") || n.contains("dualsense") -> "Controle de videogame: o direcional navega, A é OK e B volta."
            n.contains("keyboard") || n.contains("mouse") -> "Teclado ou air mouse: setas, Enter e Esc já funcionam."
            n.contains("cec") -> "Controle da TV pelo cabo HDMI (CEC): só chegam os botões que a TV repassa."
            n.contains("remote") || n.contains("rc") || n.contains("tv") -> "Controle de Android TV / Google TV: nos modelos em que o microfone abre o assistente da TV, ele não chega ao app; use um toque longo no lugar."
            else -> ""
        }
    }

    // ---------- cada tecla que chega ----------
    /** Resultado de uma tecla: seguir como é, virar outra, ou acabar aqui. */
    sealed class Saida { object Segue : Saida(); class Vira(val tecla: Int) : Saida(); object Engole : Saida(); /** toque curto liberado depois de esperar o longo */ class Curto(val tecla: Int) : Saida() }

    private var segurando: String? = null; private var disparou = false
    private val main by lazy { Handler(Looper.getMainLooper()) }
    private var longoPendente: Runnable? = null
    const val TEMPO_LONGO = 550L

    /**
     * Chamado pela tela principal com cada tecla. [descida] = apertou; [repete] > 0 = continua segurando.
     * [agendar] existe para o teste trocar o relógio.
     */
    fun chegou(controle: String, nomeControle: String, keyCode: Int, scanCode: Int, descida: Boolean, repete: Int = 0,
               agendar: (Runnable, Long) -> Unit = { r, ms -> main.postDelayed(r, ms) }, cancelar: (Runnable) -> Unit = { main.removeCallbacks(it) }): Saida {
        val cod = codigo(keyCode, scanCode)
        if (descida && repete == 0) {
            if (controle != atual) atual = controle
            perfis[controle]?.let { if (it.nome.isBlank()) it.nome = nomeControle }
            ultima = nomeTecla(cod) + " · " + nomeControle.ifBlank { "controle" }
        }
        capturando?.let { return capturar(it, controle, nomeControle, keyCode, cod, descida, repete, agendar, cancelar) }
        val longo = acao(controle, cod, longo = true)
        val curto = acao(controle, cod)
        if (longo == null) return when {
            curto == null -> Saida.Segue
            curto.tecla != 0 -> Saida.Vira(curto.tecla)
            else -> {
                veioDoPadrao = perfis[controle]?.teclas?.containsKey(cod) != true && perfis["*"]?.teclas?.containsKey(cod) != true
                if (!descida || repete > 0 || aoAcionar?.invoke(curto) == true || !veioDoPadrao) Saida.Engole else Saida.Segue
            }
        }
        // tecla com toque longo: só dá para saber se é curto ou longo ao soltar
        if (descida) {
            if (repete == 0 && segurando == null) {
                segurando = cod; disparou = false
                val r = Runnable { if (segurando == cod && !disparou) { disparou = true; acionar(longo) } }
                longoPendente = r; agendar(r, TEMPO_LONGO)
            }
            return Saida.Engole
        }
        if (segurando != cod) return Saida.Engole
        longoPendente?.let(cancelar); longoPendente = null; segurando = null
        if (disparou) return Saida.Engole
        return when { curto == null -> Saida.Curto(keyCode); curto.tecla != 0 -> Saida.Curto(curto.tecla); else -> { veioDoPadrao = false; aoAcionar?.invoke(curto); Saida.Engole } }
    }
    /** Tecla do Android para o toque longo (a tela principal entrega como se tivesse sido apertada). */
    var aoApertar: ((Int) -> Unit)? = null
    private fun acionar(a: Acao) { if (a.tecla != 0) aoApertar?.invoke(a.tecla) else { veioDoPadrao = false; aoAcionar?.invoke(a) } }

    // ---------- ensinar uma tecla ----------
    private var capCod: String? = null; private var capPronto = false
    private fun capturar(a: Acao, controle: String, nome: String, keyCode: Int, cod: String, descida: Boolean, repete: Int, agendar: (Runnable, Long) -> Unit, cancelar: (Runnable) -> Unit): Saida {
        // só vale a tecla apertada depois que a espera começou (o soltar do OK que abriu a espera não conta)
        if (descida && repete == 0 && capCod == null) {
            capCod = cod; capPronto = false
            val r = Runnable { if (capCod == cod && !capPronto) { capPronto = true; if (passo >= 0 && keyCode == KeyEvent.KEYCODE_BACK) { pararGuiado(); msg = "Assistente fechado. O que você já ensinou ficou guardado." } else aprender(a, controle, nome, keyCode, "$cod+") } }
            longoPendente = r; agendar(r, TEMPO_LONGO)
        } else if (!descida && capCod == cod) {
            longoPendente?.let(cancelar); longoPendente = null; capCod = null
            if (!capPronto) aprender(a, controle, nome, keyCode, cod)
        }
        return Saida.Engole
    }

    private fun aprender(a: Acao, controle: String, nome: String, keyCode: Int, cod: String) {
        val longo = cod.endsWith("+"); val guiado = passo >= 0
        // a própria tecla que já faz isto: nada a trocar
        if (!longo && (a.tecla == keyCode && keyCode != 0 || a == Acao.OK && keyCode == KeyEvent.KEYCODE_ENTER || PADRAO[cod] == a && perfis[controle]?.teclas?.containsKey(cod) != true)) { msg = "${a.nome}: ${nomeTecla(cod)} já funciona ✓"; return seguir() }
        if (!guiado && !longo && keyCode == KeyEvent.KEYCODE_BACK) { capturando = null; capCod = null; msg = "Cancelado."; return }
        if (keyCode in DO_SISTEMA) { msg = "${nomeTecla(cod)} é do sistema da TV e não pode ser trocada. Aperte outra."; return }
        if (!longo && keyCode in SEGURAS) {
            msg = if (guiado) "${nomeTecla(cod)} já tem função. Se o seu controle não tem \"${a.nome}\", espere que eu passo adiante." else "${nomeTecla(cod)} é usada para navegar no toque curto. Segure esse botão por um instante para usar o toque longo, ou aperte outro."
            return
        }
        if (longo && keyCode in SETAS) { msg = "Segurar uma seta serve para andar rápido. Escolha outro botão."; return }
        val p = perfis.getOrPut(controle) { Perfil(nome) }; if (p.nome.isBlank()) p.nome = nome
        p.teclas[cod] = a; salvar()
        msg = "Pronto: ${nomeTecla(cod)} agora faz \"${a.nome}\"."
        seguir()
    }

    /** Espera a próxima tecla para [a] (null = desiste). */
    fun ensinar(a: Acao?) { capCod = null; capPronto = false; capturando = a; msg = if (a == null) "" else "Aperte agora o botão para \"${a.nome}\" (ou segure-o para usar o toque longo). Voltar cancela." }
    fun comecarGuiado() { passo = 0; ensinar(PASSOS[0]); msg = "" }
    fun pararGuiado() { passo = -1; capturando = null; capCod = null }
    /** Próximo passo do assistente, ou fim da espera. */
    fun seguir() {
        if (passo < 0) { capturando = null; return }
        if (passo >= PASSOS.lastIndex) { pararGuiado(); msg = "Controle ensinado. Você pode mudar qualquer botão na lista abaixo."; return }
        passo++; capturando = PASSOS[passo]
    }
    fun tirar(a: Acao, controle: String = atual) {
        listOf(controle, "*").forEach { id -> perfis[id]?.teclas?.entries?.removeAll { it.value == a } }
        perfis.entries.removeAll { it.value.teclas.isEmpty() }; salvar(); msg = "\"${a.nome}\" voltou ao padrão."
    }
    fun limpar(controle: String = atual) { perfis.remove(controle); perfis.remove("*"); salvar(); msg = "Este controle voltou ao padrão." }
}

@Composable
fun RemotePanel(st: AppState, locked: Boolean) {
    KeyMap.rev.let { }
    val nome = KeyMap.perfis[KeyMap.atual]?.nome?.ifBlank { null } ?: KeyMap.ultima.substringAfter(" · ", "").ifBlank { "Controle em uso" }
    if (KeyMap.passo >= 0) { PainelGuiado(); return }
    T("Cada controle guarda os botões dele: o do Fire TV, o da TV ou um genérico podem ficar ligados ao mesmo tempo. As setas, OK e Voltar continuam funcionando sempre.", 13, C.muted, lineHeight = 19)
    KV(listOf("Controle em uso" to nome, "Última tecla" to KeyMap.ultima.substringBefore(" · ").ifBlank { "aperte qualquer botão para testar" }))
    KeyMap.familia(nome).takeIf { it.isNotBlank() }?.let { T(it, 12, C.muted, lineHeight = 17) }
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Btn("Ensinar meu controle", locked = locked, primary = true) { KeyMap.comecarGuiado() }
        Btn("Voltar ao padrão", locked = locked) { KeyMap.limpar() }
    }
    if (KeyMap.msg.isNotBlank()) T(KeyMap.msg, 13, C.a1, FontWeight.SemiBold, lineHeight = 18)
    Acao.values().filter { it != Acao.CIMA && it != Acao.BAIXO && it != Acao.ESQUERDA && it != Acao.DIREITA }.forEach { a ->
        val minhas = KeyMap.teclasDe(a)
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.bg).padding(start = 14.dp, top = 5.dp, bottom = 5.dp, end = 5.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            T(a.nome, 13, C.fg, FontWeight.SemiBold, modifier = Modifier.width(150.dp), maxLines = 1)
            T(minhas.ifBlank { "padrão" }, 12, if (minhas.isBlank()) C.dim else C.a1, modifier = Modifier.weight(1f), maxLines = 1)
            if (minhas.isNotBlank()) Btn("Tirar", locked = locked) { KeyMap.tirar(a) }
            Btn(if (KeyMap.capturando == a) "Aperte o botão…" else "Definir", on = KeyMap.capturando == a, locked = locked) { KeyMap.ensinar(if (KeyMap.capturando == a) null else a) }
        }
    }
    T("Botões coloridos, Guia, Lupa e Canal +/− já vêm ligados quando o controle tem: vermelho Minha lista, verde Pesquisa, amarelo TV ao vivo, azul Rádio.", 11, C.dim, lineHeight = 15)
    T("Controle quebrado ou sem botões? Configurações › Controle pelo celular transforma o telefone em controle, com teclado e voz do próprio telefone.", 11, C.dim, lineHeight = 15)
}

/** Assistente: pede um botão por vez; quem não tem o botão só espera, e ele passa adiante sozinho. */
@Composable
private fun PainelGuiado() {
    val p = KeyMap.passo; val a = KeyMap.PASSOS.getOrNull(p) ?: return
    var falta by androidx.compose.runtime.remember(p) { mutableIntStateOf(9) }
    LaunchedEffect(p) { while (falta > 0) { delay(1000); falta-- }; KeyMap.msg = "\"${a.nome}\": sem botão, segui adiante."; KeyMap.seguir() }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(C.bg).border(1.dp, C.a1, RoundedCornerShape(16.dp)).padding(22.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        T("BOTÃO ${p + 1} DE ${KeyMap.PASSOS.size}", 11, C.a1, FontWeight.Bold)
        DesenhoEspera(Espera.TV, 64.dp)
        T("Aperte: ${a.nome}", 22, C.fg, FontWeight.ExtraBold)
        T("Seu controle não tem esse botão? Não aperte nada: sigo em $falta s. Para sair, segure Voltar.", 12, C.muted)
        Row(Modifier.width(300.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) { KeyMap.PASSOS.indices.forEach { i -> Box(Modifier.weight(1f).clip(RoundedCornerShape(2.dp)).background(if (i <= p) C.a1 else C.line).padding(vertical = 2.dp)) } }
        T(KeyMap.msg.ifBlank { " " }, 12, C.a1, FontWeight.SemiBold, lineHeight = 17)
    }
}
