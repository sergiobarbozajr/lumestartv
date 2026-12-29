package com.lumestar.tv

import android.content.Context
import android.net.Uri
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import org.json.JSONObject
import java.io.File
import java.text.Normalizer

/**
 * Base da assistente aprovada no LumeStar Studio (0.16.5): perguntas, respostas automáticas, ação e a expressão
 * (vídeo curto) de cada momento. A base vem junto com o app (assets/ia_base.json) e o painel pode trocá-la
 * (/midia/ia/base.json); os vídeos são baixados do painel (/midia/ia/<arquivo>) e guardados em filesDir/ia.
 * Sem vídeo baixado, a assistente usa as imagens de sempre (AvatarIA).
 */
/** Animações do avatar da IA (vídeos e expressões). Desligadas por enquanto: a assistente responde só com texto. */
const val IA_ANIMADA = false

object IaBase {
    class Entrada(
        val id: String, val titulo: String, val perguntas: List<String>, val resposta: String, val falaAcao: String,
        val acao: String, val tela: String, val expr: Map<String, String>, val video: Map<String, String>,
    )

    @Volatile var entradas: List<Entrada> = emptyList(); private set
    @Volatile var naoEntendi: String = "Não entendi bem. Posso testar sua internet, ajustar imagem, som e legendas, ou abrir a tela que você quiser."; private set
    /** expressão (neutra, ouvindo, pensando, sorrindo, piscando, preocupada) → arquivo de vídeo ("" = sem vídeo) */
    @Volatile var expressoes: Map<String, String> = emptyMap(); private set
    /** sobe quando um vídeo novo termina de baixar, para a tela trocar a imagem pelo vídeo */
    var rev by mutableIntStateOf(0)

    fun ler(txt: String) {
        val o = JSONObject(txt)
        val ex = o.optJSONArray("expressoes")
        expressoes = buildMap { if (ex != null) for (i in 0 until ex.length()) ex.getJSONObject(i).let { put(it.optString("id"), it.optString("video")) } }
        val en = o.optJSONArray("entradas")
        entradas = buildList {
            if (en != null) for (i in 0 until en.length()) {
                val e = en.getJSONObject(i)
                if (!e.optBoolean("ativa", true)) continue
                val ps = e.optJSONArray("perguntas"); val ac = e.optJSONObject("acao") ?: JSONObject()
                fun mapa(k: String): Map<String, String> { val m = e.optJSONObject(k) ?: return emptyMap(); return m.keys().asSequence().associateWith { m.optString(it) } }
                add(Entrada(e.optString("id"), e.optString("titulo"), List(ps?.length() ?: 0) { ps!!.optString(it) },
                    e.optString("resposta"), e.optString("falaAcao"), ac.optString("tipo", "nenhuma"), ac.optString("tela"), mapa("expr"), mapa("video")))
            }
        }
        o.optString("naoEntendi").takeIf { it.isNotBlank() }?.let { naoEntendi = it }
        try { rev++ } catch (e: Throwable) {}
    }

    /** Base local: a que veio do painel (se houver) ou a do app. */
    fun carregar(c: Context) {
        if (entradas.isNotEmpty()) return
        try { val f = File(c.filesDir, "ia/base.json"); if (f.exists()) { ler(f.readText()); if (entradas.isNotEmpty()) return } } catch (e: Throwable) {}
        try { ler(c.assets.open("ia_base.json").bufferedReader().readText()) } catch (e: Throwable) {}
    }

    /** Em segundo plano: base nova do painel e os vídeos que faltam. */
    fun atualizar(c: Context) = Thread {
        try {
            carregar(c)
            val painel = Reporter.painelAgora(c).trimEnd('/')
            if (painel.isBlank()) return@Thread
            val dir = File(c.filesDir, "ia").apply { mkdirs() }
            try {
                val txt = Net.read(Net.open("$painel/midia/ia/base.json", 10000), 200_000)
                JSONObject(txt); File(dir, "base.json").writeText(txt); entradas = emptyList(); ler(txt)
            } catch (e: Throwable) {}
            val nomes = (expressoes.values + entradas.flatMap { it.video.values }).filter { it.matches(Regex("[a-z0-9_]{1,60}\\.mp4")) }.toSet()
            for (n in nomes) {
                val f = File(dir, n); if (f.exists() && f.length() > 0) continue
                try {
                    val tmp = File(dir, "$n.parte")
                    Net.open("$painel/midia/ia/$n", 30000).inputStream.use { i -> tmp.outputStream().use { o -> i.copyTo(o) } }
                    if (tmp.length() > 10_000) { tmp.renameTo(f); rev++ } else tmp.delete()
                } catch (e: Throwable) {}
            }
        } catch (e: Throwable) { Reporter.evento(c, "assistente", "não consegui atualizar a base da assistente", e) }
    }.apply { isDaemon = true; start() }

    fun video(c: Context, nome: String?): File? {
        if (nome.isNullOrBlank()) return null
        val f = File(c.filesDir, "ia/$nome"); return if (f.exists() && f.length() > 0) f else null
    }

    /** Vídeo do momento: o próprio da entrada; senão, o da expressão escolhida para esse momento. */
    fun videoDe(c: Context, e: Entrada?, parte: String, exprPadrao: String = "neutra"): File? =
        video(c, e?.video?.get(parte)) ?: video(c, expressoes[e?.expr?.get(parte) ?: exprPadrao])

    fun entender(frase: String): Entrada? = Entender.melhor(entradas.map { it to it.perguntas }, frase)

    fun preencher(t: String, v: Map<String, String>) = Regex("\\{(\\w+)\\}").replace(t) { m -> v[m.groupValues[1]] ?: m.value }
}

/** O mesmo "entender" do Studio: frase igual, frase contida, ou palavras em comum (sem as palavras vazias). */
object Entender {
    private val VAZIAS = "o a os as um uma de da do das dos e é eh ta tá esta está meu minha por favor pra para que qual quero".split(" ").map { tira(it) }.toSet()
    fun tira(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")
        .replace(Regex("[^a-z0-9 ]"), " ").replace(Regex("\\s+"), " ").trim()
    fun palavras(s: String) = tira(s).split(" ").filter { it.isNotEmpty() && it !in VAZIAS }
    fun nota(frase: String, pergunta: String): Double {
        val qs = tira(frase); val ps = tira(pergunta); if (ps.isEmpty() || qs.isEmpty()) return 0.0
        if (qs == ps) return 1.0
        if (qs.contains(ps) || ps.contains(qs)) return .85
        val q = palavras(frase); val pw = palavras(pergunta); if (pw.isEmpty()) return 0.0
        val comum = pw.count { w -> q.any { x -> x == w || (w.length > 4 && x.startsWith(w.take(5))) } }
        return comum.toDouble() / maxOf(pw.size, q.size)
    }
    /** "testar o aplicativo", "teste de fluidez"… e não "testar minha internet". */
    fun pedeTeste(frase: String): Boolean {
        val f = tira(frase); if (Regex("internet|velocidade|canal|canais").containsMatchIn(f)) return false
        return Regex("\\b(test\\w*|diagnostic\\w*)\\b").containsMatchIn(f) && Regex("\\b(app|aplicativo|aba|abas|fluidez|filmes|series|inicio|radio|configurac\\w*|reproducao|diagnostic\\w*|travamento\\w*)\\b").containsMatchIn(f) || Regex("\\bfluidez\\b").containsMatchIn(f)
    }
    fun <T> melhor(itens: List<Pair<T, List<String>>>, frase: String): T? {
        var best: T? = null; var n = 0.0
        for ((item, ps) in itens) for (p in ps) { val k = nota(frase, p); if (k > n) { n = k; best = item } }
        return if (n >= .34) best else null
    }
}

/** Rosto da assistente em vídeo, sem controles: a fala do momento toca uma vez (onFim) e a expressão de espera fica em loop. */
@OptIn(UnstableApi::class)
@Composable
fun AvatarVideo(arquivo: File, largura: Dp, altura: Dp, loop: Boolean, onFim: () -> Unit, onFalha: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val player = remember(arquivo, loop) {
        ExoPlayer.Builder(ctx).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(arquivo)))
            volume = if (Sfx.enabled) 1f else 0f
            repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            playWhenReady = true
            prepare()
        }
    }
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) { onFalha() }
            override fun onPlaybackStateChanged(s: Int) { if (s == Player.STATE_ENDED) onFim() }
        }
        player.addListener(l)
        onDispose { player.removeListener(l); player.release() }
    }
    Box(Modifier.width(largura).height(altura).clip(RoundedCornerShape(18.dp))) {
        AndroidView(factory = { c -> PlayerView(c).apply {
            useController = false; resizeMode = AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            setShutterBackgroundColor(android.graphics.Color.TRANSPARENT); this.player = player
        } }, update = { it.player = player }, modifier = Modifier.width(largura).height(altura))
    }
}

