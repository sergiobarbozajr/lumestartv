package com.lumestar.tv

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/** Atualização dentro do app: pergunta ao painel na nuvem (com o código e a chave deste aparelho) se há versão nova
 *  liberada para ele, baixa de lá e abre o instalador. O GitHub fica de reserva (só funciona com o repositório público). */
object Updater {
    private const val REPO = "sergiobarbozajr/lumestartv"
    private val main = Handler(Looper.getMainLooper())

    /** nivel: lite/full que o painel definiu para este aparelho; origem: painel | usuario | auto (com "-incapaz" se pediu full sem poder). */
    class Check(val status: String, val remote: String, val apkUrl: String?, val nivel: String = "", val origem: String = "", val troca: Boolean = false)

    /** Nível instalado agora. */
    val nivelAtual: String get() = if (BuildConfig.TIER_FULL) "full" else "lite"

    /** Full precisa de Android 8+ e processador de 64 bits (ARM). */
    val capazFull: Boolean get() = android.os.Build.VERSION.SDK_INT >= 26 && android.os.Build.SUPPORTED_64_BIT_ABIS.contains("arm64-v8a")

    /** Escolha do usuário: "" automático, "lite" ou "full". O painel pode fixar outro nível para o aparelho. */
    fun nivelPedido(c: Context): String = c.getSharedPreferences("lumestar", Context.MODE_PRIVATE).getString("nivel_pedido", "") ?: ""
    fun escolherNivel(c: Context, v: String) { c.getSharedPreferences("lumestar", Context.MODE_PRIVATE).edit().putString("nivel_pedido", if (v == "lite" || v == "full") v else "").apply() }

    fun currentVersion(c: Context): String =
        try { c.packageManager.getPackageInfo(c.packageName, 0).versionName ?: "0" } catch (e: Exception) { "0" }

    private fun parts(v: String): List<Int> =
        v.trim().removePrefix("v").split(".").map { it.filter { ch -> ch.isDigit() }.toIntOrNull() ?: 0 }

    private fun newer(remote: String, local: String): Boolean {
        val a = parts(remote)
        val b = parts(local)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }
            val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /** Pergunta ao painel. null = o painel não respondeu (aí tenta o GitHub). */
    private fun peloPainel(c: Context, local: String): Check? {
        val base = (Reporter.painelAgora(c).ifBlank { BuildConfig.PAINEL_NUVEM }).trim().trimEnd('/')
        if (base.isBlank() || BuildConfig.TESTE) return null // o APK do teste automático não entra na lista de aparelhos do painel
        return try {
            val corpo = JSONObject().put("aparelho", Conta.aparelho()).put("chave", Conta.chaveAparelho()).put("versao", local)
                .put("nome", Conta.nomeAparelho()).put("token", Conta.tokenSessao)
                .put("nivel_atual", nivelAtual).put("nivel_pedido", nivelPedido(c)).put("capaz_full", capazFull)
            val cap = Capacidades.retrato(); if (cap != null) corpo.put("cap", cap) // Fase 0: linha de base no painel
            val conn = (URL("$base/api/versao").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"; doOutput = true; connectTimeout = 10000; readTimeout = 12000
                setRequestProperty("Content-Type", "application/json; charset=utf-8"); setRequestProperty("User-Agent", "LumeStarTV/$local")
            }
            conn.outputStream.use { it.write(corpo.toString().toByteArray()) }
            if (conn.responseCode !in 200..299) return null
            val o = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            if (!o.optBoolean("ok")) return null
            if (cap != null) Capacidades.enviado(cap)
            val remota = o.optString("versao").removePrefix("v")
            val link = o.optString("link")
            val nv = o.optString("nivel"); val og = o.optString("origem"); val tr = o.optBoolean("troca")
            when {
                remota.isBlank() -> Check("none", "", null, nv, og)
                o.optBoolean("nova") && o.optBoolean("liberado") && link.isNotBlank() -> Check("new", remota, base + link, nv, og, tr)
                // versão nova existe mas este aparelho ainda não foi liberado (ou trocou de chave): não mostra o aviso
                else -> Check("same", remota, null, nv, og)
            }
        } catch (e: Exception) { android.util.Log.w("LumeStar", "atualização pelo painel: ${e.javaClass.simpleName}"); null }
    }

    /** status: new | same | none | error */
    fun check(c: Context, cb: (Check) -> Unit) {
        val local = currentVersion(c)
        thread {
            peloPainel(c, local)?.let { r -> android.util.Log.i("LumeStar", "atualização (painel): ${r.status} ${r.remote}"); main.post { cb(r) }; return@thread }
            var res = Check("error", "", null)
            try {
                val api = "https://api.github.com/repos/$REPO/releases/latest"
                val conn = (URL(api).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15000
                    readTimeout = 15000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "LumeStarTV")
                }
                val code = conn.responseCode
                if (code == 404) {
                    res = Check("none", "", null)
                } else if (code in 200..299) {
                    val body = conn.inputStream.bufferedReader().use { it.readText() }
                    val o = JSONObject(body)
                    val tag = o.optString("tag_name", "")
                    var apk: String? = null
                    val assets = o.optJSONArray("assets")
                    if (assets != null) {
                        for (i in 0 until assets.length()) {
                            val a = assets.getJSONObject(i)
                            if (a.optString("name").endsWith(".apk", true)) {
                                apk = a.optString("browser_download_url")
                                break
                            }
                        }
                    }
                    res = if (apk != null && newer(tag, local)) Check("new", tag.removePrefix("v"), apk) else Check("same", tag.removePrefix("v"), apk)
                }
            } catch (e: Exception) {
            }
            // A API do GitHub tem limite de consultas por endereço de internet; em rede de celular (endereço dividido
            // com muita gente) ela recusa e o aviso de atualização não aparecia. Reserva: a página da última versão,
            // que não tem limite — o endereço final traz a versão, e o APK tem endereço fixo.
            if (res.status == "error") try {
                val conn = (URL("https://github.com/$REPO/releases/latest").openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15000; readTimeout = 15000; instanceFollowRedirects = false
                    requestMethod = "HEAD"; setRequestProperty("User-Agent", "LumeStarTV")
                }
                val tag = (conn.getHeaderField("Location") ?: "").substringAfter("/releases/tag/", "").trim()
                conn.disconnect()
                if (tag.isNotBlank()) {
                    val apk = "https://github.com/$REPO/releases/download/$tag/LumeStarTV.apk"
                    res = if (newer(tag, local)) Check("new", tag.removePrefix("v"), apk) else Check("same", tag.removePrefix("v"), apk)
                }
            } catch (e: Exception) {
            }
            android.util.Log.i("LumeStar", "atualização: ${res.status} ${res.remote}")
            main.post { cb(res) }
        }
    }

    /** Baixa o APK e abre o instalador do Android. progress recebe 0..100 (ou -1 se falhar). */
    fun downloadAndInstall(c: Context, url: String, progress: (Int) -> Unit) {
        thread {
            var ok = false
            val dir = File(c.cacheDir, "updates")
            val file = File(dir, "LumeStarTV.apk")
            try {
                dir.mkdirs()
                val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 20000
                    readTimeout = 30000
                    instanceFollowRedirects = true
                    setRequestProperty("User-Agent", "LumeStarTV")
                }
                val len = conn.contentLength.toLong()
                var got = 0L
                var last = -1
                conn.inputStream.use { ins ->
                    file.outputStream().use { out ->
                        val buf = ByteArray(65536)
                        while (true) {
                            val n = ins.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            got += n
                            if (len > 0) {
                                val p = (got * 100 / len).toInt()
                                if (p != last) {
                                    last = p
                                    main.post { progress(p) }
                                }
                            }
                        }
                    }
                }
                ok = got > 100_000
            } catch (e: Exception) {
            }
            main.post {
                if (!ok) {
                    progress(-1)
                } else {
                    progress(100)
                    install(c, file)
                }
            }
        }
    }

    private fun install(c: Context, file: File) {
        try {
            // a permissão por app só existe no Android 8+; antes, vale a opção global "Fontes desconhecidas"
            if (android.os.Build.VERSION.SDK_INT >= 26 && !c.packageManager.canRequestPackageInstalls()) {
                val i = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + c.packageName))
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                c.startActivity(i)
                return
            }
            // o instalador só aceita content:// (FileProvider) no Android 7+; antes, arquivo legível + file://
            val uri = if (android.os.Build.VERSION.SDK_INT >= 24) FileProvider.getUriForFile(c, c.packageName + ".fileprovider", file)
            else {
                file.parentFile?.setExecutable(true, false); c.cacheDir.setExecutable(true, false); file.setReadable(true, false)
                Uri.fromFile(file)
            }
            val i = Intent(Intent.ACTION_VIEW)
            i.setDataAndType(uri, "application/vnd.android.package-archive")
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            c.startActivity(i)
        } catch (e: Throwable) {
        }
    }

    fun canInstall(c: Context): Boolean =
        if (android.os.Build.VERSION.SDK_INT < 26) true
        else try { c.packageManager.canRequestPackageInstalls() } catch (e: Throwable) { true }
}
