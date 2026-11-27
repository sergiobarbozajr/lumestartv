package com.lumestar.tv

import android.os.Handler
import android.os.Looper
import org.json.JSONObject

/**
 * Legendas da internet (OpenSubtitles) pelo painel LumeStar: a chave da API fica só no painel (/api/legendas),
 * o app manda o título limpo e recebe a lista; ao escolher, recebe um endereço .srt temporário.
 */
object LegendasOnline {
    class Achada(val id: String, val nome: String, val idioma: String, val baixadas: Int)
    private val main = Handler(Looper.getMainLooper())
    private val RX_EP = Regex("(?i)\\bS([0-9]{1,2})\\s*E([0-9]{1,3})\\b")
    private val RX_ANO = Regex("\\b(19[0-9]{2}|20[0-9]{2})\\b")
    private val RX_LIXO = Regex("(?i)\\[[^\\]]*\\]|\\([^)]*\\)|\\b(4k|uhd|fhd|full ?hd|hd|sd|1080p|720p|2160p|h26[45]|hevc|dublado|dub|legendado|leg|dual ?audio|multi|nacional|hdr|10bit)\\b|[|_.]")

    /** Título do vídeo sem marcas de qualidade/idioma, com ano, temporada e episódio separados. */
    fun limpar(t: String): Triple<String, Int, Pair<Int, Int>?> {
        val ep = RX_EP.find(t)?.let { it.groupValues[1].toInt() to it.groupValues[2].toInt() }
        val ano = RX_ANO.find(t)?.value?.toIntOrNull() ?: 0
        var s = t.substringBefore(" - S").let { if (ep != null) RX_EP.split(it).first() else it }
        s = RX_LIXO.replace(RX_ANO.replace(s, " "), " ").replace(Regex("\\s+"), " ").trim(' ', '-', ':')
        return Triple(s, ano, ep)
    }

    fun buscar(titulo: String, cb: (List<Achada>, String) -> Unit) {
        if (!Conta.logado) { cb(emptyList(), "Entre na sua conta para buscar legendas."); return }
        val (q, ano, ep) = limpar(titulo)
        Thread {
            try {
                val corpo = JSONObject().put("token", Conta.tokenSessao).put("titulo", q).put("ano", ano).put("idioma", PP.subLang)
                if (ep != null) corpo.put("temporada", ep.first).put("episodio", ep.second)
                val (_, j) = Conta.postPainel("/api/legendas", corpo)
                val a = j.optJSONArray("lista")
                val l = if (a == null) emptyList() else List(a.length()) { i -> a.getJSONObject(i).let { Achada(it.optString("id"), it.optString("nome"), it.optString("idioma"), it.optInt("baixadas")) } }
                main.post { cb(l, if (j.optBoolean("ok")) "" else j.optString("erro", "Não deu para buscar agora.")) }
            } catch (e: Throwable) { main.post { cb(emptyList(), "Sem conexão com o painel agora.") } }
        }.start()
    }

    fun link(id: String, cb: (String?, String) -> Unit) {
        Thread {
            try {
                val (_, j) = Conta.postPainel("/api/legendas", JSONObject().put("token", Conta.tokenSessao).put("baixar", id))
                val u = j.optString("link")
                main.post { if (u.startsWith("http")) cb(u, "") else cb(null, j.optString("erro", "Não deu para baixar essa legenda.")) }
            } catch (e: Throwable) { main.post { cb(null, "Sem conexão com o painel agora.") } }
        }.start()
    }
}
