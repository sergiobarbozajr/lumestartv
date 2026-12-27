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
import java.io.RandomAccessFile

/**
 * Filmes baixados do servidor IPTV para assistir sem internet.
 *
 * - Baixa em segundo plano pelo [BaixarServico] (notificação com progresso e Cancelar), com o app fechado ou com o
 *   usuário assistindo outra coisa (aí baixa mais devagar para não roubar a banda do vídeo).
 * - Retoma de onde parou (pedido "Range") depois de queda de rede, de o Android fechar o app ou de a TV desligar:
 *   o estado fica em baixados.json e o trecho já baixado no arquivo .parcial.
 * - Até 2 downloads ao mesmo tempo; os outros esperam na fila.
 * - Cancelar é idempotente: para o download, apaga o arquivo parcial e o registro. Arquivos sem registro são varridos ao abrir.
 * - Assistir enquanto baixa: o player lê o .parcial pelo [ArquivoCrescente] e espera os próximos trechos
 *   (MKV, TS e MP4 com o índice no começo; MP4 com o índice no fim só depois de terminar).
 * - "Baixar em 4K": depois de baixar, converte para 3840 px com o codificador da TV (HEVC, senão H.264).
 */
object Baixados {
    class Item(
        val id: String, val titulo: String, val ano: Int, val url: String, var arquivo: String, val q4k: Boolean, val quando: Long,
        @Volatile var estado: String,          // na fila | baixando | convertendo | pronto | erro
        @Volatile var feito: Long = 0,          // bytes já no arquivo
        @Volatile var total: Long = 0,          // tamanho do filme (0 = servidor não disse)
        var progresso: Int = 0, var aviso: String = "", @Volatile var velocidade: Long = 0,
    ) {
        val tamanho get() = if (estado == "pronto") File(arquivo).length() else feito
        val ativo get() = estado == "na fila" || estado == "baixando" || estado == "convertendo"
    }

    private val main = Handler(Looper.getMainLooper())
    private lateinit var dir: File
    private lateinit var listaArq: File
    private lateinit var app: Context
    val lista = java.util.concurrent.CopyOnWriteArrayList<Item>()
    /** Muda a cada alteração (as telas e a notificação se atualizam). */
    var rev by mutableIntStateOf(0); private set
    private val cancelados = java.util.Collections.synchronizedSet(HashSet<String>())
    private val rodando = java.util.Collections.synchronizedSet(HashSet<String>())
    /** Ligado pelo player enquanto um vídeo toca: o download cede banda. */
    @Volatile var devagar = false
    private const val SIMULTANEOS = 2

    fun init(c: Context) {
        if (::app.isInitialized) return
        app = c.applicationContext
        dir = File(c.getExternalFilesDir(android.os.Environment.DIRECTORY_MOVIES) ?: c.filesDir, "Baixados").apply { mkdirs() }
        listaArq = File(c.filesDir, "baixados.json")
        try {
            val a = JSONArray(listaArq.readText())
            for (i in 0 until a.length()) a.getJSONObject(i).let { o ->
                val it = Item(o.getString("id"), o.getString("titulo"), o.optInt("ano"), o.optString("url"), o.getString("arquivo"),
                    o.optBoolean("q4k"), o.optLong("quando"), o.optString("estado"), o.optLong("feito"), o.optLong("total"), o.optInt("progresso"), o.optString("aviso"))
                if (it.estado == "pronto" && !File(it.arquivo).exists()) return@let
                // o app foi fechado no meio: volta para a fila e continua de onde parou
                if (it.ativo) { it.estado = "na fila"; it.feito = File(it.arquivo).takeIf { f -> f.exists() }?.length() ?: 0 }
                lista.add(it)
            }
        } catch (e: Throwable) {}
        // varredura de órfãos: arquivos sem registro (cancelamento interrompido, versões antigas)
        val usados = lista.map { File(it.arquivo).name.substringBefore('.') }.toSet()
        dir.listFiles()?.forEach { f -> if (f.name.substringBefore('.') !in usados) f.delete() }
        salvar()
        if (lista.any { it.ativo }) proximo()
    }

    @Synchronized private fun salvar() {
        val a = JSONArray()
        lista.forEach { a.put(JSONObject().put("id", it.id).put("titulo", it.titulo).put("ano", it.ano).put("url", it.url).put("arquivo", it.arquivo)
            .put("q4k", it.q4k).put("quando", it.quando).put("estado", it.estado).put("feito", it.feito).put("total", it.total)
            .put("progresso", it.progresso).put("aviso", it.aviso)) }
        try { val tmp = File(listaArq.path + ".tmp"); tmp.writeText(a.toString()); tmp.renameTo(listaArq) } catch (e: Throwable) {}
        aviso()
    }
    private fun aviso() = main.post { rev++; BaixarServico.atualizar(app) }

    fun de(id: String) = lista.firstOrNull { it.id == id }
    fun livre(): Long = try { StatFs(dir.absolutePath).availableBytes } catch (e: Throwable) { 0L }
    fun usado(): Long = lista.sumOf { it.tamanho }
    /** Está baixando este arquivo (o player lê com espera em [ArquivoCrescente]). */
    fun crescendo(caminho: String) = lista.firstOrNull { it.arquivo == caminho && it.ativo && it.estado != "convertendo" }

    /** Começa (ou põe na fila) o download de [url] (com |User-Agent=… quando o canal pede). Devolve um aviso se não der. */
    fun baixar(id: String, titulo: String, ano: Int, url: String, k4: Boolean): String {
        if (!::dir.isInitialized) return "Ainda iniciando, tente de novo."
        if (de(id)?.ativo == true) return "Já está baixando."
        if (k4 && !Conversor.disponivel()) return "Este aparelho não consegue converter para 4K. Use Baixar."
        de(id)?.let { apagar(it) }
        val ext = url.substringBefore('|').substringBefore('?').substringAfterLast('.', "mp4").lowercase().takeIf { e -> e.length in 2..4 && e.all(Char::isLetterOrDigit) } ?: "mp4"
        val nome = id.hashCode().toUInt().toString(16) + (if (k4) "4k" else "") + System.currentTimeMillis().toString(36)
        val it = Item(id, titulo, ano, url, File(dir, "$nome.$ext.parcial").absolutePath, k4, System.currentTimeMillis(), "na fila")
        cancelados.remove(id); lista.add(0, it); salvar()
        proximo()
        return ""
    }

    /** Começa os próximos da fila (até [SIMULTANEOS]). */
    @Synchronized private fun proximo() {
        main.post { BaixarServico.garantir(app) }
        for (it in lista.reversed()) {
            if (rodando.size >= SIMULTANEOS) break
            if (it.estado == "na fila" && it.id !in rodando) { rodando.add(it.id); Thread({ trabalhar(it) }, "baixar-${it.id.take(8)}").start() }
        }
        if (lista.none { it.ativo }) main.post { BaixarServico.parar(app) }
    }

    private fun trabalhar(it: Item) {
        try {
            if (!it.arquivo.endsWith(".parcial") && it.q4k && File(it.arquivo).exists()) { converter(it); return } // conversão interrompida
            baixarArquivo(it)
            if (it.id in cancelados) return
            val pronto = File(it.arquivo.removeSuffix(".parcial"))
            File(it.arquivo).renameTo(pronto); it.arquivo = pronto.absolutePath
            if (it.q4k) converter(it) else { it.estado = "pronto"; it.progresso = 100; salvar() }
        } catch (e: Throwable) {
            if (it.id !in cancelados) { it.estado = "erro"; it.aviso = if (e is IllegalStateException) e.message ?: "Falhou." else "Falhou: " + Net.why(e); salvar() }
        } finally {
            if (it.id in cancelados) limpar(it)
            rodando.remove(it.id); proximo()
        }
    }

    /** Baixa com retomada: pede a partir do byte que já tem; queda de rede = espera e tenta de novo (até ~10 min). */
    private fun baixarArquivo(it: Item) {
        it.estado = "baixando"; salvar()
        val partes = it.url.split("|"); val cab0 = HashMap<String, String>()
        partes.drop(1).forEach { p -> p.split("&").forEach { kv -> val k = kv.substringBefore('='); if (k.isNotBlank()) cab0[k] = java.net.URLDecoder.decode(kv.substringAfter('=', ""), "UTF-8") } }
        val f = File(it.arquivo)
        var tentativa = 0
        while (true) {
            if (it.id in cancelados) return
            try {
                val ja = if (f.exists()) f.length() else 0L
                val cab = HashMap(cab0); cab["Accept-Encoding"] = "identity"; if (ja > 0) cab["Range"] = "bytes=$ja-"
                val c = Net.open(partes[0], 60000, cab)
                val code = c.responseCode
                val retoma = code == 206 && ja > 0
                // getContentLengthLong só existe no Android 7+: no 5 e no 6 (Fire TV Stick 2) o download derrubava o app
                val corpo = c.getHeaderField("Content-Length")?.trim()?.toLongOrNull() ?: -1L
                it.total = if (retoma) ja + corpo else corpo.coerceAtLeast(0)
                if (it.total > 0) {
                    val folga = if (it.q4k) 5 else 1
                    if (livre() < (it.total - ja) * folga + 200_000_000L) throw IllegalStateException("Sem espaço: precisa de ${gb((it.total - ja) * folga)} livres.")
                }
                RandomAccessFile(f, "rw").use { out ->
                    if (retoma) out.seek(ja) else out.setLength(0)
                    it.feito = out.filePointer
                    c.inputStream.use { ins ->
                        val buf = ByteArray(128 * 1024); var ult = 0L; var marca = System.currentTimeMillis(); var desde = it.feito
                        while (true) {
                            if (it.id in cancelados) return
                            val n = ins.read(buf); if (n < 0) break
                            out.write(buf, 0, n); it.feito += n
                            if (devagar) Thread.sleep(40) // assistindo: no máximo ~3 MB/s para não travar o vídeo
                            val t = System.currentTimeMillis()
                            if (t - ult > 1000) {
                                ult = t; it.progresso = if (it.total > 0) (it.feito * 100 / it.total).toInt() else 0
                                if (t - marca >= 3000) { it.velocidade = (it.feito - desde) * 1000 / (t - marca); marca = t; desde = it.feito }
                                if (t / 15000 != (t - 1000) / 15000) { out.fd.sync(); salvar() } else aviso()
                            }
                        }
                    }
                    out.fd.sync()
                }
                if (it.total > 0 && it.feito < it.total) throw java.io.IOException("conexão caiu em ${it.feito}/${it.total}")
                return
            } catch (e: IllegalStateException) { throw e
            } catch (e: Throwable) {
                if (it.id in cancelados) return
                val m = e.message.orEmpty()
                if (m == "HTTP 416") { it.feito = f.length(); return } // já tinha o arquivo inteiro
                if (m.startsWith("HTTP 4")) throw IllegalStateException("O servidor recusou o download ($m).")
                if (++tentativa > 40) throw e
                it.aviso = "Sem conexão, tentando de novo…"; salvar()
                Thread.sleep((3000L * tentativa).coerceAtMost(30_000))
                it.aviso = ""
            }
        }
    }

    private fun converter(it: Item) {
        it.estado = "convertendo"; it.progresso = 0; salvar()
        val ent = File(it.arquivo)
        val sai = File(ent.parent, ent.name.substringBefore('.') + ".4k.mp4.tmp")
        if (converter4k(it, ent, sai)) {
            ent.delete(); val fim = File(sai.path.removeSuffix(".tmp")); sai.renameTo(fim); it.arquivo = fim.absolutePath
        } else { sai.delete(); if (it.id !in cancelados) it.aviso = "Este aparelho não gerou 4K; ficou na qualidade original." }
        if (it.id in cancelados) return
        it.estado = "pronto"; it.progresso = 100; salvar()
    }

    /** 3840 px de largura pelo codificador da TV (HEVC, depois H.264); devolve false se o aparelho não conseguir. */
    private fun converter4k(it: Item, ent: File, sai: File): Boolean {
        val dur = try { com.arthenica.ffmpegkit.FFprobeKit.getMediaInformation(ent.absolutePath).mediaInformation?.duration?.toDoubleOrNull() ?: 0.0 } catch (e: Throwable) { 0.0 }
        for (cod in listOf("hevc_mediacodec", "h264_mediacodec")) {
            if (it.id in cancelados) return false
            sai.delete()
            val args = arrayOf("-hide_banner", "-y", "-i", ent.absolutePath, "-map", "0:v:0", "-map", "0:a:0?", "-sn",
                "-vf", "scale=3840:-2:flags=lanczos,unsharp=5:5:0.6", "-c:v", cod, "-b:v", if (cod.startsWith("hevc")) "18M" else "30M",
                "-c:a", "aac", "-b:a", "384k", "-movflags", "+faststart", "-f", "mp4", sai.absolutePath)
            val fim = java.util.concurrent.CountDownLatch(1)
            val s = FFmpegKit.executeWithArgumentsAsync(args, { fim.countDown() }, { }, { st ->
                if (dur > 0) { it.progresso = (st.time / 10 / dur).toInt().coerceIn(0, 99); aviso() }
            })
            sessao = s; fim.await(); sessao = null
            if (ReturnCode.isSuccess(s.returnCode) && sai.length() > 1_000_000) return true
            android.util.Log.w("LumeStar", "4K com $cod falhou: ${s.returnCode}")
            it.progresso = 0
        }
        return false
    }
    @Volatile private var sessao: com.arthenica.ffmpegkit.FFmpegSession? = null

    /** Cancelar (idempotente): para o download/conversão; o trabalho em andamento apaga o parcial e o registro ao sair. */
    fun cancelar(id: String) {
        val it = de(id) ?: return
        if (!cancelados.add(id) && it.id !in rodando) { limpar(it); return }
        if (it.estado == "convertendo") try { sessao?.let { s -> FFmpegKit.cancel(s.sessionId) } } catch (e: Throwable) {}
        if (it.id !in rodando) limpar(it) // estava só na fila
    }
    fun cancelar(it: Item) = cancelar(it.id)

    private fun limpar(it: Item) {
        File(it.arquivo).delete(); File(it.arquivo.removeSuffix(".parcial")).delete()
        File(File(it.arquivo).parent ?: return, File(it.arquivo).name.substringBefore('.') + ".4k.mp4.tmp").delete()
        lista.remove(it); salvar()
    }

    fun apagar(it: Item) { if (it.ativo) cancelar(it) else limpar(it) }
    fun apagarTudo() { lista.toList().forEach { apagar(it) } }

    /**
     * Dá para assistir já o que baixou? null = sim; senão o motivo.
     * MP4/MOV precisa do índice ("moov") antes dos dados; MKV e TS tocam do começo.
     */
    fun podeAssistirParcial(it: Item): String? {
        if (it.estado == "pronto") return null
        if (it.estado != "baixando" && it.estado != "na fila") return "Espere terminar."
        val minimo = if (it.total > 0) minOf(it.total / 20, 25_000_000L) else 25_000_000L
        if (it.feito < minimo.coerceAtLeast(3_000_000L)) return "Baixando o começo do filme… (${it.progresso}%)"
        val ext = it.arquivo.removeSuffix(".parcial").substringAfterLast('.')
        if (ext in setOf("mp4", "m4v", "mov") && !moovNoComeco(File(it.arquivo))) return "Este arquivo só toca quando terminar de baixar (índice no fim do arquivo)."
        return null
    }

    /** Percorre as caixas do topo do MP4: true se "moov" vem antes de "mdat". */
    private fun moovNoComeco(f: File): Boolean = try {
        RandomAccessFile(f, "r").use { r ->
            var pos = 0L
            while (pos + 8 <= r.length()) {
                r.seek(pos); var tam = r.readInt().toLong() and 0xffffffffL
                val tipo = ByteArray(4).also { b -> r.readFully(b) }.toString(Charsets.ISO_8859_1)
                if (tam == 1L) tam = r.readLong()
                when (tipo) { "moov" -> return true; "mdat" -> return false }
                if (tam < 8) return false
                pos += tam
            }
            false
        }
    } catch (e: Throwable) { false }

    fun gb(b: Long) = if (b >= 1_000_000_000L) "%.1f GB".format(b / 1e9).replace('.', ',') else "${b / 1_000_000} MB"
}

/**
 * Lê um arquivo que ainda está sendo baixado: quando chega ao fim do que já baixou, espera o próximo trecho
 * (o player mostra "carregando") em vez de achar que o filme acabou. Pulo para trecho ainda não baixado também espera.
 */
@androidx.media3.common.util.UnstableApi
class ArquivoCrescente : androidx.media3.datasource.BaseDataSource(false) {
    private var r: RandomAccessFile? = null
    private var uri: android.net.Uri? = null
    private var item: Baixados.Item? = null
    private var pos = 0L

    override fun open(spec: androidx.media3.datasource.DataSpec): Long {
        transferInitializing(spec)
        uri = spec.uri
        val caminho = spec.uri.path ?: throw java.io.IOException("sem caminho")
        item = Baixados.crescendo(caminho)
        pos = spec.position
        esperar(pos + 1)
        r = RandomAccessFile(caminho, "r").also { it.seek(pos) }
        transferStarted(spec)
        val total = item?.total ?: 0L
        return if (total > 0) total - pos else if (item == null) File(caminho).length() - pos else androidx.media3.common.C.LENGTH_UNSET.toLong()
    }

    /** Espera até ter [ate] bytes no arquivo (no máximo 60 s sem progresso) enquanto o download continua. */
    private fun esperar(ate: Long) {
        val it = item ?: return
        var parado = 0
        while (it.feito < ate && it.ativo) {
            if (parado++ > 600) throw java.io.IOException("O download parou (sem internet?).")
            Thread.sleep(100)
        }
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        val f = r ?: return androidx.media3.common.C.RESULT_END_OF_INPUT
        val it = item
        if (it != null) {
            esperar(pos + 1)
            if (it.feito <= pos && !it.ativo) { if (it.estado != "pronto") return androidx.media3.common.C.RESULT_END_OF_INPUT }
        }
        val disponivel = (if (it != null && it.ativo) it.feito else f.length()) - pos
        if (disponivel <= 0) return androidx.media3.common.C.RESULT_END_OF_INPUT
        val n = f.read(buffer, offset, minOf(length.toLong(), disponivel).toInt())
        if (n < 0) return androidx.media3.common.C.RESULT_END_OF_INPUT
        pos += n; bytesTransferred(n)
        return n
    }

    override fun getUri() = uri
    override fun close() { try { r?.close() } catch (e: Throwable) {}; r = null; if (uri != null) { uri = null; transferEnded() } }
}

/** Usa o [ArquivoCrescente] para filmes ainda baixando; o resto vai para a fonte normal do player. */
@androidx.media3.common.util.UnstableApi
class FonteComBaixados(private val base: androidx.media3.datasource.DataSource.Factory) : androidx.media3.datasource.DataSource.Factory {
    override fun createDataSource(): androidx.media3.datasource.DataSource = object : androidx.media3.datasource.DataSource {
        private val normal = base.createDataSource()
        private var atual: androidx.media3.datasource.DataSource = normal
        private val ouvintes = ArrayList<androidx.media3.datasource.TransferListener>()
        override fun addTransferListener(l: androidx.media3.datasource.TransferListener) { ouvintes.add(l); normal.addTransferListener(l) }
        override fun open(spec: androidx.media3.datasource.DataSpec): Long {
            val p = spec.uri.path
            atual = if (spec.uri.scheme == "file" && p != null && Baixados.crescendo(p) != null) ArquivoCrescente().also { a -> ouvintes.forEach { a.addTransferListener(it) } } else normal
            return atual.open(spec)
        }
        override fun read(buffer: ByteArray, offset: Int, length: Int) = atual.read(buffer, offset, length)
        override fun getUri() = atual.uri
        override fun getResponseHeaders() = atual.responseHeaders
        override fun close() = atual.close()
    }
}
