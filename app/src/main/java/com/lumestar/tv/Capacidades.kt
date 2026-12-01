package com.lumestar.tv

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject

/**
 * Fase 0 (linha de base): o que este aparelho consegue e como o app se comporta nele.
 * Vai ao painel junto com a conferência de atualização (/api/versao). Só números e nomes técnicos:
 * nada de conta, lista, endereço ou senha. É a mesma base que a Fase 1 usa para escolher lite/full.
 *
 * aberturas/quedas/anrs são contados "desde o último envio" e zerados quando o painel confirma,
 * para o painel somar e calcular a taxa sem fechamento sozinho (crash-free) e a de travamento (ANR).
 */
object Capacidades {
    private const val SP = "lumestar-capacidades"
    /** Hora em que esta classe carregou (aproxima o início do processo no Android < 7). */
    private val carregou = SystemClock.elapsedRealtime()
    @Volatile private var mediuAbertura = false
    private lateinit var app: Context

    private fun sp() = app.getSharedPreferences(SP, Context.MODE_PRIVATE)

    /** Chamar no início do onCreate da MainActivity. Conta a abertura e procura travamentos (Android 11+). */
    fun init(c: Context) {
        if (::app.isInitialized) return
        app = c.applicationContext
        val p = sp()
        p.edit().putInt("aberturas", p.getInt("aberturas", 0) + 1).apply()
        if (Build.VERSION.SDK_INT >= 30) Thread { try { contarSaidas() } catch (e: Throwable) {} }.start()
    }

    /** O CrashLog chama quando o app vai fechar sozinho (antes de o processo morrer). */
    fun anotarQueda() {
        if (!::app.isInitialized) return
        try { val p = sp(); p.edit().putInt("quedas", p.getInt("quedas", 0) + 1).commit() } catch (e: Throwable) {}
    }

    /** Primeiro quadro desenhado depois de o processo nascer (abertura a frio). Só mede uma vez por processo. */
    fun primeiroQuadro() {
        if (mediuAbertura || !::app.isInitialized) return
        mediuAbertura = true
        val inicio = if (Build.VERSION.SDK_INT >= 24) android.os.Process.getStartElapsedRealtime() else carregou
        val ms = SystemClock.elapsedRealtime() - inicio
        if (ms in 1..120_000) sp().edit().putLong("abertura", ms).apply()
        android.util.Log.i("LumeStar", "abertura a frio: $ms ms")
    }

    /** Travamentos (ANR) e fechamentos nativos desde a última conferência, pelo próprio Android (11+). */
    @androidx.annotation.RequiresApi(30)
    private fun contarSaidas() {
        val am = app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val p = sp(); val desde = p.getLong("saidas_desde", 0L)
        var anrs = 0; var nativas = 0; var maisNova = desde
        for (s in am.getHistoricalProcessExitReasons(app.packageName, 0, 20)) {
            if (s.timestamp <= desde) continue
            maisNova = maxOf(maisNova, s.timestamp)
            when (s.reason) {
                android.app.ApplicationExitInfo.REASON_ANR -> anrs++
                android.app.ApplicationExitInfo.REASON_CRASH_NATIVE -> nativas++ // a queda Java já é contada pelo CrashLog
            }
        }
        // na primeira vez só marca o ponto de partida (o histórico antigo não é desta medição)
        val e = p.edit().putLong("saidas_desde", maisNova)
        if (desde > 0L) e.putInt("anrs", p.getInt("anrs", 0) + anrs).putInt("quedas", p.getInt("quedas", 0) + nativas)
        e.apply()
    }

    /** Versão maior do WebView (0 = não deu para saber). Lida uma vez por abertura (o gate usa a todo momento). */
    val webviewMaior: Int by lazy { if (::app.isInitialized) webview() else 0 }

    /** Versão maior do WebView instalado (0 = não deu para saber). */
    private fun webview(): Int = try {
        val pkg = if (Build.VERSION.SDK_INT >= 26) android.webkit.WebView.getCurrentWebViewPackage()?.versionName
            else listOf("com.google.android.webview", "com.android.webview", "com.amazon.webview.chromium").firstNotNullOfOrNull {
                try { app.packageManager.getPackageInfo(it, 0).versionName } catch (e: Throwable) { null }
            }
        pkg?.substringBefore('.')?.filter { it.isDigit() }?.toIntOrNull() ?: 0
    } catch (e: Throwable) { 0 }

    private fun ramMb(): Int = try {
        val mi = ActivityManager.MemoryInfo()
        (app.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mi)
        (mi.totalMem / (1024 * 1024)).toInt()
    } catch (e: Throwable) { 0 }

    /** Retrato para o painel. null antes do init. */
    fun retrato(): JSONObject? {
        if (!::app.isInitialized) return null
        val p = sp(); val pm = app.packageManager
        return JSONObject()
            .put("api", Build.VERSION.SDK_INT)
            .put("abis", JSONArray(Build.SUPPORTED_ABIS.toList()))
            .put("ram", ramMb())
            .put("webview", webviewMaior)
            .put("nivel", if (BuildConfig.TIER_FULL) "full" else "lite")
            .put("pip", Build.VERSION.SDK_INT >= 26 && pm.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE))
            .put("tv", pm.hasSystemFeature(PackageManager.FEATURE_LEANBACK))
            .put("abertura", p.getLong("abertura", 0L))
            .put("aberturas", p.getInt("aberturas", 0))
            .put("quedas", p.getInt("quedas", 0))
            .put("anrs", p.getInt("anrs", 0))
    }

    /** O painel guardou: desconta o que foi enviado (o que chegou depois continua para o próximo envio). */
    fun enviado(r: JSONObject) {
        if (!::app.isInitialized) return
        val p = sp()
        p.edit().putInt("aberturas", maxOf(0, p.getInt("aberturas", 0) - r.optInt("aberturas")))
            .putInt("quedas", maxOf(0, p.getInt("quedas", 0) - r.optInt("quedas")))
            .putInt("anrs", maxOf(0, p.getInt("anrs", 0) - r.optInt("anrs"))).apply()
    }
}
