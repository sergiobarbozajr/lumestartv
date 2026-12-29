package com.lumestar.tv

import android.os.Bundle
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.init(applicationContext); prepararImagens(applicationContext)
        Capacidades.init(applicationContext)
        Gate.init(applicationContext)
        // abertura a frio (Fase 0): mede até o primeiro quadro desenhado
        window.decorView.post { android.view.Choreographer.getInstance().postFrameCallback { Capacidades.primeiroQuadro() } }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        @Suppress("DEPRECATION")
        // atalho de teste: --es modo tv | celular
        phone = when (intent?.getStringExtra("modo")) { "tv" -> false; "celular" -> true; else -> isPhone(this) }
        Desempenho.celular = phone
        if (phone) {
            // celular: em pé, com as barras do sistema; o conteúdo desenha por baixo delas (padding nas telas)
            // gira sozinho; já abre deitado, para a abertura e os filmes
            requestedOrientation = if (isTablet(this)) android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_USER
                else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            androidx.core.view.WindowCompat.setDecorFitsSystemWindows(window, false)
        } else {
            requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        }
        val prefs = Prefs(this)
        Store.init(this); Store.listasDeFabrica()
        Secret.init(this) // antes de qualquer senha ser lida (proxy, TMDB, contas)
        PP.init(this)
        Tmdb.init(this); Logos.init(this); ImageAi.initTela(this); Reporter.init(this); Thread { try { Space.prepararDisco() } catch (e: Throwable) {} }.start(); Fluidez.app = applicationContext; RadioCache.dir = java.io.File(cacheDir, "radio"); Novidades.init(this); Controle.init(this); Conta.init(this); Sincronia.init(this); Baixados.init(this)
        // diagnóstico de imagem: uma vez por versão, em segundo plano, 20 s depois de abrir (fora da abertura)
        Perf.init(this, prefs.perf)
        if (Perf.lite) {
            // aparelho fraco: não roda o teste pesado de GPU; IA de imagem fica desligada (nível 0)
            GpuProbe.result = GpuProbe.Result("modo leve", "", 99f, 99f, 99f)
        } else {
            GpuProbe.load(PP.sp, BuildConfig.VERSION_NAME)
            if (GpuProbe.result == null) {
                // com vídeo aberto, espera: o teste ocupa a placa por alguns segundos e travava o vídeo em TVs fracas
                val h = android.os.Handler(mainLooper)
                val sonda = object : Runnable { override fun run() { if (Desempenho.pesado) h.postDelayed(this, 60_000) else GpuProbe.run(PP.sp, BuildConfig.VERSION_NAME) } }
                h.postDelayed(sonda, 20_000)
            }
        }
        KeyMap.init(prefs); KeyMap.aoApertar = { k -> apertar(k) }
        CustomTheme.init(this)
        // atalhos de teste: --es tema <id>, --ez movimento true
        intent?.getStringExtra("tema")?.let { t -> if (THEMES.containsKey(t)) prefs.theme = t }
        C.pal = THEMES[prefs.theme] ?: C.pal
        Catalog.rev.let { } // cria o catálogo (e seus estados) na linha da tela, antes da linha de fundo
        OfflineScan.running.let { }
        kotlin.concurrent.thread(name = "catalogo-cache") { Catalog.loadCache(applicationContext) }
        Sfx.enabled = prefs.sounds
        Sfx.setVolume(prefs.volume)
        Sfx.warmUp()
        createdAt = android.os.SystemClock.uptimeMillis()
        // atalhos para teste (adb): --ez sem_abertura true --es pagina config --es abrir <endereço>
        Diagnostico.automatico = intent?.getBooleanExtra("diagnostico", false) == true // teste automático do CI
        val args = LaunchArgs((intent?.getBooleanExtra("sem_abertura", false) ?: false) || Perf.lite, intent?.getStringExtra("pagina"), intent?.getStringExtra("abrir"))
        // trilhas da abertura só fazem sentido com a abertura; aberto sem ela (teste, atalho) não gasta processador gerando som
        if (!Perf.lite) Tracks.prepare(this, comAbertura = !args.skipIntro && prefs.intro)
        // teste automático: baixa e converte (no app de teste o "4K" é 1280×720, o que o emulador grava)
        if (BuildConfig.TESTE) intent?.getStringExtra("baixar4k")?.let { u -> Baixados.init(this); Baixados.baixar("teste4k:" + u.hashCode(), "Teste 4K", 2024, u, true).let { m -> if (m.isNotBlank()) android.util.Log.i("LumeStar", "4k: não deu: $m") } }
        setContent { if (phone) MobileApp(prefs, args) { finish() } else LumeApp(prefs, args) { finish() } }
    }

    /**
     * Toque também é navegar. Só a tecla do controle avisava, e no celular nada parava: fundo animado e prévias escondidas
     * de canais disputavam cada rolagem. Ao soltar o dedo, espera mais um pouco: a lista ainda desliza sozinha.
     */
    override fun dispatchTouchEvent(ev: android.view.MotionEvent): Boolean {
        Thumbs.ultimaTecla = android.os.SystemClock.uptimeMillis() + if (ev.actionMasked == android.view.MotionEvent.ACTION_UP) 1200 else 0
        return super.dispatchTouchEvent(ev)
    }

    private var createdAt = 0L
    private var phone = false
    private val pressed = HashSet<Int>()

    /**
     * Ao abrir pelo ícone, o "soltar" do OK apertado na tela da TV chega aqui.
     * Esse soltar sem um apertar correspondente é ignorado, assim como toques no primeiro instante.
     * Durante a abertura, qualquer tecla (apertada e solta aqui) pula para o buraco de minhoca.
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // Voltar durante o diagnóstico completo do Assistente: cancela (as teclas do próprio diagnóstico não usam Voltar)
        if (event.keyCode == KeyEvent.KEYCODE_BACK && event.action == KeyEvent.ACTION_DOWN && Diagnostico.rodando) { Diagnostico.parar(); return true }
        if (event.action == KeyEvent.ACTION_DOWN) Thumbs.ultimaTecla = android.os.SystemClock.uptimeMillis()
        val code = event.keyCode
        if (event.action == KeyEvent.ACTION_DOWN) {
            if (android.os.SystemClock.uptimeMillis() - createdAt < 600) return true
            pressed.add(code)
        } else if (event.action == KeyEvent.ACTION_UP) {
            if (!pressed.remove(code)) return true
        }
        // controle remapeado (Configurações › Mapear controle remoto); na abertura qualquer tecla só pula
        if (IntroSkip.handler == null) {
            val dev = event.device
            when (val s = KeyMap.chegou(dev?.descriptor ?: "*", dev?.name ?: "", code, event.scanCode, event.action == KeyEvent.ACTION_DOWN, event.repeatCount)) {
                KeyMap.Saida.Segue -> {}
                KeyMap.Saida.Engole -> return true
                is KeyMap.Saida.Vira -> return safeDispatch(comoTecla(event, s.tecla))
                is KeyMap.Saida.Curto -> { apertar(s.tecla); return true }
            }
        }
        val skip = IntroSkip.handler
        if (skip != null) {
            if (event.action == KeyEvent.ACTION_UP) skip()
            return true
        }
        return safeDispatch(event)
    }

    private fun comoTecla(e: KeyEvent, k: Int) = KeyEvent(e.downTime, e.eventTime, e.action, k, e.repeatCount, e.metaState, e.deviceId, e.scanCode, e.flags, e.source)
    /** Aperta e solta uma tecla dentro do app. */
    private fun apertar(k: Int) {
        val t = android.os.SystemClock.uptimeMillis()
        val d = KeyEvent(t, t, KeyEvent.ACTION_DOWN, k, 0); val u = KeyEvent(t, t, KeyEvent.ACTION_UP, k, 0)
        safeDispatch(d); safeDispatch(u)
    }

    /**
     * Falha conhecida do Compose 1.6: ao navegar rápido numa fileira longa, a busca de foco consulta uma capa
     * que acabou de sair da memória e lança IllegalStateException ("...only valid when isAttached is true").
     * Em vez de fechar o app, esse aperto de tecla é ignorado.
     */
    private fun safeDispatch(event: KeyEvent): Boolean = try {
        super.dispatchKeyEvent(event)
    } catch (e: IllegalStateException) {
        val m = e.message ?: ""
        if (m.contains("isAttached") || m.contains("LayoutCoordinate") || e.stackTrace.any { it.className.contains("compose.ui.focus") }) {
            android.util.Log.w("LumeStar", "busca de foco ignorada: $m"); true
        } else throw e
    }

    override fun onPause() {
        super.onPause()
        Sfx.stopLong()
    }

    // fotos ao vivo dos canais só com o app na tela
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    override fun onStart() { super.onStart(); Thumbs.ligado = true; Controle.atividade = java.lang.ref.WeakReference(this); Controle.ligarServidor(); Conta.conferirDeNovo() }
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    override fun onStop() { super.onStop(); Thumbs.ligado = false; Controle.desligarServidor(); if (Controle.atividade?.get() === this) Controle.atividade = null }
}
