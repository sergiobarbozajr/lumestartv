package com.lumestar.tv

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

// ---------------- YouTube: sempre pelo yout-ube.com (mesmo vídeo, sem anúncios) ----------------
/** Endereço de vídeo do YouTube trocado para o yout-ube.com ([LinkRewriter]); o resto volta como está. */
fun youtubeSemAnuncio(url: String): String = LinkRewriter.reescrever(url).reescrito

/** Abre o YouTube dentro do app ([YoutubeTela]): ao tocar num vídeo, ele passa para o yout-ube.com sozinho. */
fun abrirYoutube(ctx: Context, url: String): Boolean {
    if (Stream.abrir(ctx, url)) return true
    for (u in listOf(youtubeSemAnuncio(url), url)) try {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return true
    } catch (e: Exception) {}
    return false
}

/** É um endereço do YouTube (abre na tela própria do app). */
fun ehYoutube(url: String) = Regex("(?i)^(https?://)?((www|m)\\.)?(youtube\\.com|youtu\\.be)(/|$)").containsMatchIn(url.trim())

// ---------------- botões de download na tela do filme ----------------
/** Botões ⬇ Baixar / ⬇ Baixar em 4K (só filmes, quando o painel libera), ou o estado do download. */
@Composable
fun BotoesBaixar(st: AppState, it: Item, locked: Boolean, celular: Boolean = false) {
    if (it.kind != MOVIE || !Conta.podeBaixar) return
    Baixados.rev.let { }
    val b = Baixados.de(it.id)
    val botao: @Composable (String, Boolean, () -> Unit) -> Unit = { l, pri, f -> if (celular) MBtn(l, primary = pri) { f() } else Btn(l, locked = locked, primary = pri) { f() } }
    when (b?.estado) {
        "pronto" -> botao("▶ Assistir baixado${if (b.q4k && b.aviso.isBlank()) " (4K)" else ""}", false) {
            st.play(PlayReq(it.id, it.title, "file://" + b.arquivo, false, Store.progress[it.id]?.pos ?: 0L, it.group))
        }
        "baixando", "na fila" -> {
            botao("▶ Assistir enquanto baixa", false) {
                val motivo = Baixados.podeAssistirParcial(b)
                if (motivo != null) st.say(motivo) else st.play(PlayReq(it.id, it.title, "file://" + b.arquivo, false, Store.progress[it.id]?.pos ?: 0L, it.group))
            }
            botao(if (b.estado == "na fila") "Na fila · cancelar" else "Baixando ${b.progresso}% · cancelar", false) { Baixados.cancelar(b); st.say("Download cancelado e apagado") }
        }
        "convertendo" -> botao("Convertendo para 4K ${b.progresso}%${if (b.resta.isNotBlank()) " · ${b.resta}" else ""} · cancelar", false) { Baixados.cancelar(b); st.say("Conversão cancelada") }
        else -> {
            botao("⬇ Baixar", false) { val m = Baixados.baixar(it.id, Tmdb.title(it), it.year, it.url, false); st.say(m.ifBlank { "Baixando \"${Tmdb.title(it)}\". Acompanhe em Configurações › Baixados." }) }
            if (Conta.pode4k && Quatro.disponivel()) botao("⬇ Baixar em 4K", false) {
                val m = Baixados.baixar(it.id, Tmdb.title(it), it.year, it.url, true)
                st.say(m.ifBlank { "Baixando; depois converte para 4K. Deixe o aparelho na tomada e acompanhe em Configurações › Baixados." })
            }
        }
    }
}

// ---------------- Configurações: Baixados, Legendas e Sincronização ----------------
@Composable
fun BaixadosPanel(st: AppState, locked: Boolean) {
    Baixados.rev.let { }
    var escolhidos by remember { mutableStateOf(setOf<String>()) }
    val marcados = Baixados.lista.filter { it.id in escolhidos }
    T("Filmes baixados do servidor IPTV para assistir sem internet. O download continua com o app fechado (aparece nas notificações) e dá para assistir enquanto baixa. Apague quando quiser: o espaço volta na hora.", 13, C.muted, lineHeight = 19)
    KV(listOf("Baixados" to "${Baixados.lista.size} filme(s)", "Espaço usado" to Baixados.gb(Baixados.usado()), "Espaço livre" to Baixados.gb(Baixados.livre())))
    T(if (Quatro.disponivel()) "Baixar em 4K: disponível. A imagem é ampliada neste aparelho; um filme em 1080p não ganha detalhe novo, só tamanho." else "Baixar em 4K: não disponível. O chip deste aparelho não grava vídeo em 4K (comum em TV e Fire Stick); tocar 4K continua funcionando.", 12, C.dim, lineHeight = 17)
    if (!Conta.podeBaixar) T("Downloads não liberados para esta conta. Fale com o suporte.", 12, C.bad)
    if (Baixados.lista.isEmpty()) T("Nenhum filme baixado. Abra um filme e use ⬇ Baixar ou ⬇ Baixar em 4K.", 12, C.dim)
    Baixados.lista.toList().forEach { b ->
        Row(Modifier.clip(RoundedCornerShape(12.dp)).background(C.panel).padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Btn(if (b.id in escolhidos) "☑" else "☐", on = b.id in escolhidos, locked = locked) { escolhidos = if (b.id in escolhidos) escolhidos - b.id else escolhidos + b.id }
            Column(Modifier.width(300.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                T(b.titulo + if (b.ano > 0) " (${b.ano})" else "", 14, C.fg, FontWeight.Bold, maxLines = 1)
                val q = if (b.q4k && b.aviso.isBlank()) "4K" else "original"
                T(when (b.estado) {
                    "baixando" -> "Baixando ${b.progresso}%" + (if (b.total > 0) " · ${Baixados.gb(b.feito)} de ${Baixados.gb(b.total)}" else "") + (if (b.velocidade > 0) " · ${"%.1f".format(b.velocidade / 1e6).replace('.', ',')} MB/s" else "")
                    "na fila" -> "Na fila (até 2 ao mesmo tempo)"
                    "convertendo" -> "Convertendo para 4K ${b.progresso}%${if (b.resta.isNotBlank()) " · ${b.resta}" else ""}"; "erro" -> "Não terminou"; else -> "$q · ${Baixados.gb(b.tamanho)}" }, 11, C.muted)
                if (b.aviso.isNotBlank()) T(b.aviso, 11, if (b.aviso.startsWith("Não virou")) C.warn else C.dim, maxLines = 3)
            }
            if (b.estado == "pronto" || b.estado == "baixando") Btn("▶ Assistir", locked = locked, primary = true) {
                val motivo = Baixados.podeAssistirParcial(b)
                if (motivo != null) st.say(motivo) else st.play(PlayReq(b.id, b.titulo, "file://" + b.arquivo, false, Store.progress[b.id]?.pos ?: 0L, ""))
            }
            if (b.estado == "erro") Btn("Tentar de novo", locked = locked) { Baixados.baixar(b.id, b.titulo, b.ano, b.url, b.q4k) }
            Btn(if (b.ativo) "Cancelar" else "🗑 Apagar", locked = locked) { Baixados.apagar(b); st.say(if (b.ativo) "Download cancelado e apagado" else "\"${b.titulo}\" apagado") }
        }
    }
    if (Baixados.lista.size > 1) Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        val todos = Baixados.lista.all { it.id in escolhidos }
        Btn(if (todos) "Desmarcar todos" else "Selecionar todos", locked = locked) { escolhidos = if (todos) emptySet() else Baixados.lista.map { it.id }.toSet() }
        if (marcados.isNotEmpty()) Btn("🗑 Apagar selecionados (${marcados.size})", locked = locked) {
            val n = marcados.size
            marcados.forEach { Baixados.apagar(it) }
            escolhidos = emptySet(); st.say("$n filme(s) apagado(s)")
        }
        Btn("Apagar todos", locked = locked) { Baixados.apagarTudo(); escolhidos = emptySet(); st.say("Todos os filmes baixados foram apagados") }
    }
}

@Composable
fun LegendasPanel(st: AppState, locked: Boolean) {
    PP.rev.let { }
    T("Vale para filmes e séries. Durante o vídeo, OK › CC Legendas troca na hora, carrega um arquivo (.srt .vtt .ass) ou busca na internet.", 13, C.muted, lineHeight = 19)
    Opts("Legenda preferida", linkedMapOf("video" to "Do próprio vídeo", "online" to "Buscar na internet", "off" to "Desligada"), PP.subFonte, locked) { PP.subFonte = it }
    Opts("Idioma da busca na internet", linkedMapOf("pt-br" to "Português", "en" to "Inglês", "es" to "Espanhol"), PP.subLang, locked) { PP.subLang = it }
    Opts("Tamanho", linkedMapOf("0" to "Pequena", "1" to "Média", "2" to "Grande", "3" to "Muito grande"), PP.subSize.toString(), locked) { PP.subSize = it.toInt() }
    Opts("Cor", linkedMapOf("0" to "Branca", "1" to "Amarela"), PP.subColor.toString(), locked) { PP.subColor = it.toInt() }
    Opts("Fundo", linkedMapOf("0" to "Sem fundo", "1" to "Sombra", "2" to "Caixa escura"), PP.subBg.toString(), locked) { PP.subBg = it.toInt() }
    T("A busca na internet usa o OpenSubtitles pelo painel LumeStar (a chave fica só no painel).", 11, C.dim)
}

@Composable
fun SincroniaPanel(st: AppState, locked: Boolean) {
    var busy by remember { mutableStateOf(false) }
    T("Com a mesma conta, a TV, o celular e o tablet ficam iguais: o que você começou na TV continua no celular do ponto exato. Tudo passa só pelo seu painel LumeStar.", 13, C.muted, lineHeight = 19)
    KV(listOf("Situação" to (if (!Conta.logado) "entre na conta para sincronizar" else if (!Sincronia.ligada) "desligada neste aparelho" else "ligada · ${Sincronia.quando()}"),
        "O que fica igual" to "Continuar assistindo, Visto e ♥ Minha lista"))
    if (Sincronia.aviso.isNotBlank()) T(Sincronia.aviso, 12, C.bad)
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Btn(if (busy) "Sincronizando…" else "Sincronizar agora", locked = locked || busy, primary = true) { busy = true; Sincronia.agora { busy = false; st.say(if (Sincronia.aviso.isBlank()) "Sincronizado" else Sincronia.aviso) } }
        Btn(if (Sincronia.ligada) "Desligar neste aparelho" else "Ligar", locked = locked) { Sincronia.ligar(!Sincronia.ligada) }
    }
    T("Automático ao abrir o app, a cada 5 min e logo depois de assistir ou marcar ♥. Os títulos se reconhecem quando os aparelhos usam as mesmas listas/Mestres IPTV.", 11, C.dim, lineHeight = 15)
}
