package com.lumestar.tv

import android.annotation.SuppressLint
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView

/**
 * Troca do endereço do YouTube para o yout-ube.com (mesmo vídeo, sem anúncios), num lugar só.
 * Só endereços de vídeo (watch, shorts, playlist, embed, live) mudam; o resto do YouTube (início, busca, inscrições)
 * segue normal. Idempotente: passar duas vezes não muda nada.
 */
object LinkRewriter {
    data class Resultado(val original: String, val reescrito: String, val aplicado: Boolean)
    private val HOSTS = setOf("youtube.com", "www.youtube.com", "m.youtube.com")
    private val CAMINHOS = Regex("^/(watch|shorts/[^/]+|playlist|embed/[^/]+|live/[^/]+)/?$")
    private val ID = Regex("[A-Za-z0-9_-]{6,}")

    // java.net.URI (e não android.net.Uri) para rodar nos testes de unidade sem aparelho
    fun reescrever(bruto: String): Resultado {
        val nao = Resultado(bruto, bruto, false)
        val u = try { java.net.URI(bruto.trim()) } catch (e: Exception) { return nao }
        val host = u.host?.lowercase() ?: return nao
        if (u.scheme?.lowercase() !in setOf("http", "https")) return nao
        val q = u.rawQuery; val frag = u.rawFragment?.let { "#$it" } ?: ""
        if (host == "youtu.be") {
            val id = u.rawPath.orEmpty().trim('/').takeIf { it.matches(ID) } ?: return nao
            return Resultado(bruto, "https://www.yout-ube.com/watch?v=$id" + (q?.let { "&$it" } ?: "") + frag, true)
        }
        if (host !in HOSTS) return nao // yout-ube.com, music.youtube.com, youtube-nocookie.com ficam como estão
        val caminho = u.rawPath.orEmpty().ifBlank { "/" }
        if (!CAMINHOS.matches(caminho)) return nao
        if (caminho.trimEnd('/') == "/watch" && q?.split('&')?.none { it.startsWith("v=") && it.length > 2 } != false) return nao
        return Resultado(bruto, "https://www.yout-ube.com$caminho" + (q?.let { "?$it" } ?: "") + frag, true)
    }
}

/**
 * YouTube dentro do app: abre o YouTube normal; ao tocar num vídeo, carrega o mesmo vídeo pelo yout-ube.com.
 * Se o yout-ube não abrir em 8 s, der erro HTTP ou não mostrar o player, volta sozinho para o YouTube (e anota).
 * O painel pode desligar a troca (kill switch "youtube_reescrita"); aí fica o YouTube normal.
 */
class YoutubeTela : Activity() {
    private lateinit var web: WebView
    private lateinit var barra: TextView
    private val main = Handler(Looper.getMainLooper())
    private var tentando: String? = null       // original do vídeo que está tentando pelo yout-ube
    private var semTroca: String? = null       // original que já voltou para o YouTube (não troca de novo)
    private var cheio: View? = null
    private var cliente: WebChromeClient? = null
    private var cheioCb: WebChromeClient.CustomViewCallback? = null
    private val prazo = Runnable { tentando?.let { voltar(it, "demorou mais de 8 s") } }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val raiz = FrameLayout(this).apply { setBackgroundColor(0xFF050816.toInt()) }
        web = WebView(this)
        barra = TextView(this).apply { setTextColor(0xCCFFFFFF.toInt()); textSize = 12f; setPadding(24, 8, 24, 8); setBackgroundColor(0xCC050816.toInt()) }
        raiz.addView(web, FrameLayout.LayoutParams(-1, -1))
        raiz.addView(barra, FrameLayout.LayoutParams(-1, -2))
        setContentView(raiz)
        web.settings.apply {
            javaScriptEnabled = true; domStorageEnabled = true; mediaPlaybackRequiresUserGesture = false
            cacheMode = WebSettings.LOAD_DEFAULT; loadWithOverviewMode = true; useWideViewPort = true
        }
        web.isFocusable = true; web.isFocusableInTouchMode = true
        // guardado aqui porque ler web.webChromeClient só existe no Android 8+ (no 5 a 7, Voltar em tela cheia fechava o app)
        cliente = object : WebChromeClient() {
            // tela cheia do vídeo
            override fun onShowCustomView(v: View, cb: CustomViewCallback) { cheio = v; cheioCb = cb; raiz.addView(v, FrameLayout.LayoutParams(-1, -1)); barra.visibility = View.GONE }
            override fun onHideCustomView() { cheio?.let { raiz.removeView(it) }; cheio = null; cheioCb?.onCustomViewHidden(); barra.visibility = View.VISIBLE }
        }
        web.webChromeClient = cliente
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean = r.isForMainFrame && interceptar(r.url.toString())
            // o YouTube troca de página sem recarregar (navegação interna): pega a mudança de endereço aqui
            override fun doUpdateVisitedHistory(v: WebView, url: String, recarga: Boolean) { interceptar(url) }
            override fun onPageStarted(v: WebView, url: String, f: Bitmap?) { mostrar(url) }
            override fun onPageFinished(v: WebView, url: String) {
                val o = tentando ?: return
                if (!url.contains("yout-ube.com")) return
                // confere se apareceu o player (vídeo ou quadro de vídeo) uns segundos depois de carregar
                main.postDelayed({
                    if (tentando != o) return@postDelayed
                    web.evaluateJavascript("(function(){return !!document.querySelector('video,iframe[src*=\"embed\"],iframe[src*=\"youtube\"]')})()") { r ->
                        if (tentando != o) return@evaluateJavascript
                        if (r == "true") { main.removeCallbacks(prazo); tentando = null; conta("sucesso") } else voltar(o, "o player não apareceu")
                    }
                }, 2500)
            }
            override fun onReceivedHttpError(v: WebView, r: WebResourceRequest, resp: WebResourceResponse) {
                if (r.isForMainFrame && resp.statusCode >= 400) tentando?.let { voltar(it, "erro HTTP ${resp.statusCode}") }
            }
            override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) {
                if (r.isForMainFrame) tentando?.let { voltar(it, "não carregou (${e.errorCode})") }
            }
        }
        web.loadUrl(intent.getStringExtra("url") ?: "https://m.youtube.com/")
        web.requestFocus()
    }

    /** Se for um vídeo do YouTube e a troca estiver ligada, carrega pelo yout-ube. Devolve true se interceptou. */
    private fun interceptar(url: String): Boolean {
        if (!ligada(this) || url == semTroca) return false
        val r = LinkRewriter.reescrever(url)
        if (!r.aplicado || tentando == r.original) return false
        tentando = r.original; conta("tentativa")
        main.removeCallbacks(prazo); main.postDelayed(prazo, 8000)
        web.stopLoading(); web.loadUrl(r.reescrito)
        return true
    }

    /** Volta para o YouTube normal (sem perder a sessão: mesma janela, mesmo login) e anota o motivo. */
    private fun voltar(original: String, motivo: String) {
        main.removeCallbacks(prazo)
        if (tentando != original) return
        tentando = null; semTroca = original; conta("fallback")
        android.util.Log.w("LumeStar", "yout-ube: voltou para o YouTube ($motivo) — $original")
        web.stopLoading(); web.loadUrl(original)
    }

    /** A barra de cima mostra sempre o endereço original do YouTube; o yout-ube só aparece como aviso. */
    private fun mostrar(url: String) {
        val orig = tentando ?: url.replace("www.yout-ube.com", "www.youtube.com")
        barra.text = orig.removePrefix("https://") + if (url.contains("yout-ube.com")) "   ·   tocando sem anúncios (yout-ube)" else ""
    }

    private fun conta(o: String) { val p = getSharedPreferences("youtube", MODE_PRIVATE); p.edit().putInt(o, p.getInt(o, 0) + 1).apply() }

    override fun onKeyDown(k: Int, e: KeyEvent?): Boolean {
        if (k == KeyEvent.KEYCODE_BACK) {
            if (cheio != null) { cliente?.onHideCustomView(); return true }
            if (web.canGoBack()) { web.goBack(); return true }
        }
        return super.onKeyDown(k, e)
    }

    override fun onPause() { super.onPause(); web.onPause() }
    override fun onResume() { super.onResume(); web.onResume() }
    override fun onDestroy() { main.removeCallbacksAndMessages(null); (web.parent as? ViewGroup)?.removeView(web); web.destroy(); super.onDestroy() }

    companion object {
        /** Liga/desliga remoto vindo do painel (padrão: ligado). */
        fun ligada(c: Context) = c.getSharedPreferences("youtube", MODE_PRIVATE).getBoolean("reescrita", true)
        fun definir(c: Context, on: Boolean) = c.getSharedPreferences("youtube", MODE_PRIVATE).edit().putBoolean("reescrita", on).apply()
        /** Números da troca (para o diagnóstico): tentativas, sucessos e voltas para o YouTube. */
        fun numeros(c: Context) = c.getSharedPreferences("youtube", MODE_PRIVATE).let { Triple(it.getInt("tentativa", 0), it.getInt("sucesso", 0), it.getInt("fallback", 0)) }
        fun abrir(c: Context, url: String = "https://m.youtube.com/"): Boolean = try {
            c.startActivity(Intent(c, YoutubeTela::class.java).putExtra("url", url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true
        } catch (e: Throwable) { false }
    }
}
