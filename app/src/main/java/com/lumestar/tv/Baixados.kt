package com.lumestar.tv

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.StatFs
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Filmes baixados do servidor IPTV para assistir sem internet.
 * "Baixar" guarda o arquivo como veio; "Baixar em 4K" baixa e depois converte para 3840 px de largura no próprio aparelho
 * (codificador da TV: HEVC, senão H.264). A conversão não inventa detalhe: aumenta a resolução com filtro de qualidade
 * (lanczos + nitidez leve), útil para a TV 4K não ter de ampliar na hora. O usuário apaga quando quiser.
 */
object Baixados {
    class Item(val id: String, val titulo: String, val ano: Int, var arquivo: String, var tamanho: Long, val q4k: Boolean,
               val quando: Long, var estado: String, var progresso: Int, var aviso: String = "")
    // estado: baixando | convertendo | pronto | erro

    private val main = Handler(Looper.getMainLooper())
    private lateinit var dir: File
    private lateinit var listaArq: File
    val lista = ArrayList<Item>()
    /** Muda a cada alteração (as telas se atualizam sozinhas). */
    var rev by mutableIntStateOf(0); private set
    @Volatile private var cancelar = HashSet<String>()

    fun init(c: Context) {
        dir = File(c.getExternalFilesDir(android.os.Environment.DIRECTORY_MOVIES) ?: c.filesDir, "Baixados").apply { mkdirs() }
        listaArq = File(c.filesDir, "baixados.json")
        try {
            val a = JSONArray(listaArq.readText())
            for (i in 0 until a.length()) a.getJSONObject(i).let { o ->
                val it = Item(o.getString("id"), o.getString("titulo"), o.optInt("ano"), o.getString("arquivo"), o.optLong("tamanho"), o.optBoolean("q4k"), o.optLong("quando"), o.optString("estado"), o.optInt("progresso"))
                // o app foi fechado no meio: o que não terminou vira erro (pode baixar de novo)
                if (it.estado != "pronto") { it.estado = "erro"; it.aviso = "Interrompido quando o app fechou." }
                if (it.estado == "pronto" && !File(it.arquivo).exists()) return@let
                lista.add(it)
            }
        } catch (e: Throwable) {}
    }

    private fun salvar() {
        val a = JSONArray()
        lista.forEach { a.put(JSONObject().put("id", it.id).put("titulo", it.titulo).put("ano", it.ano).put("arquivo", it.arquivo).put("tamanho", it.tamanho)
            .put("q4k", it.q4k).put("quando", it.quando).put("estado", it.estado).put("progresso", it.progresso)) }
        try { listaArq.writeText(a.toString()) } catch (e: Throwable) {}
        main.post { rev++ }
    }

    fun de(id: String) = lista.firstOrNull { it.id == id }
    fun livre(): Long = try { StatFs(dir.absolutePath).availableBytes } catch (e: Throwable) { 0L }
    fun usado(): Long = lista.sumOf { it.tamanho }

    /** Começa a baixar [url] (com |User-Agent=… quando o canal pede). Devolve um aviso se não der para começar. */
    fun baixar(id: String, titulo: String, ano: Int, url: String, k4: Boolean): String {
        if (!::dir.isInitialized) return "Ainda iniciando, tente de novo."
        if (de(id)?.estado in setOf("baixando", "convertendo")) return "Já está baixando."
        if (k4 && !Conversor.disponivel()) return "Este aparelho não consegue converter para 4K. Use Baixar."
        de(id)?.let { apagar(it) }
        val nome = id.hashCode().toUInt().toString(16) + (if (k4) "_4k" else "")
        val bruto = File(dir, "$nome.parcial")
        val it = Item(id, titulo, ano, bruto.absolutePath, 0, k4, System.currentTimeMillis(), "baixando", 0)
        lista.add(0, it); salvar()
        cancelar.remove(id)
        Thread {
            try {
                val partes = url.split("|"); val cab = HashMap<String, String>()
                partes.drop(1).forEach { p -> p.split("&").forEach { kv -> val k = kv.substringBefore('='); if (k.isNotBlank()) cab[k] = kv.substringAfter('=', "") } }
                val c = Net.open(partes[0], 60000, cab)
                val total = c.contentLengthLong
                val folga = if (k4) 5 else 1
                if (total > 0 && livre() < total * folga + 300_000_000L) throw IllegalStateException("Sem espaço: precisa de ${gb(total * folga)} livres.")
                var lido = 0L; var ult = 0L
                c.inputStream.use { ins -> bruto.outputStream().use { out ->
                    val buf = ByteArray(256 * 1024)
                    while (true) {
                        if (id in cancelar) throw InterruptedException()
                        val n = ins.read(buf); if (n < 0) break
                        out.write(buf, 0, n); lido += n
                        if (total > 0 && System.currentTimeMillis() - ult > 1000) { ult = System.currentTimeMillis(); it.progresso = (lido * 100 / total).toInt(); it.tamanho = lido; main.post { rev++ } }
                    }
                } }
                val ext = partes[0].substringAfterLast('.', "mp4").substringBefore('?').lowercase().takeIf { e -> e.length in 2..4 } ?: "mp4"
                val orig = File(dir, "$nome.$ext"); bruto.renameTo(orig)
                if (!k4) { it.arquivo = orig.absolutePath; it.tamanho = orig.length(); it.estado = "pronto"; it.progresso = 100; salvar(); return@Thread }
                it.estado = "convertendo"; it.progresso = 0; it.tamanho = orig.length(); salvar()
                val saida = File(dir, "$nome.mp4.tmp")
                val ok = converter4k(it, orig, saida)
                if (ok) {
                    orig.delete(); val fim = File(dir, "$nome.mp4"); saida.renameTo(fim)
                    it.arquivo = fim.absolutePath; it.tamanho = fim.length(); it.estado = "pronto"; it.progresso = 100
                } else {
                    saida.delete()
                    it.arquivo = orig.absolutePath; it.tamanho = orig.length(); it.estado = "pronto"; it.progresso = 100
                    it.aviso = "Este aparelho não gerou 4K; ficou na qualidade original."
                }
                salvar()
            } catch (e: InterruptedException) {
                bruto.delete(); lista.remove(it); salvar()
            } catch (e: Throwable) {
                bruto.delete(); it.estado = "erro"; it.aviso = if (e is IllegalStateException) e.message ?: "Falhou." else "Falhou: " + Net.why(e); salvar()
            }
        }.start()
        return ""
    }

    /** 3840 px de largura pelo codificador da TV (HEVC, depois H.264); devolve false se o aparelho não conseguir. */
    private fun converter4k(it: Item, ent: File, sai: File): Boolean {
        val dur = try { com.arthenica.ffmpegkit.FFprobeKit.getMediaInformation(ent.absolutePath).mediaInformation?.duration?.toDoubleOrNull() ?: 0.0 } catch (e: Throwable) { 0.0 }
        for (cod in listOf("hevc_mediacodec", "h264_mediacodec")) {
            if (it.id in cancelar) return false
            sai.delete()
            val args = arrayOf("-hide_banner", "-y", "-i", ent.absolutePath, "-map", "0:v:0", "-map", "0:a:0?", "-sn",
                "-vf", "scale=3840:-2:flags=lanczos,unsharp=5:5:0.6", "-c:v", cod, "-b:v", if (cod.startsWith("hevc")) "18M" else "30M",
                "-c:a", "aac", "-b:a", "384k", "-movflags", "+faststart", "-f", "mp4", sai.absolutePath)
            val fim = java.util.concurrent.CountDownLatch(1)
            val s = FFmpegKit.executeWithArgumentsAsync(args, { fim.countDown() }, { }, { st ->
                if (dur > 0) { it.progresso = (st.time / 10 / dur).toInt().coerceIn(0, 99); main.post { rev++ } }
            })
            sessao = s; fim.await(); sessao = null
            if (ReturnCode.isSuccess(s.returnCode) && sai.length() > 1_000_000) return true
            android.util.Log.w("LumeStar", "4K com $cod falhou: ${s.returnCode}")
            it.progresso = 0
        }
        return false
    }

    fun cancelar(it: Item) { cancelar.add(it.id); if (it.estado == "convertendo") try { sessao?.let { s -> FFmpegKit.cancel(s.sessionId) } } catch (e: Throwable) {} }
    @Volatile private var sessao: com.arthenica.ffmpegkit.FFmpegSession? = null

    fun apagar(it: Item) {
        if (it.estado == "baixando" || it.estado == "convertendo") cancelar(it)
        File(it.arquivo).delete(); File(it.arquivo.substringBeforeLast('.') + ".parcial").delete()
        lista.remove(it); salvar()
    }
    fun apagarTudo() { lista.toList().forEach { apagar(it) }; dir.listFiles()?.forEach { it.delete() } }

    fun gb(b: Long) = if (b >= 1_000_000_000L) "%.1f GB".format(b / 1e9).replace('.', ',') else "${b / 1_000_000} MB"
}
