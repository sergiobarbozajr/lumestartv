package com.lumestar.tv

import android.content.Intent
import android.graphics.Bitmap
import android.view.KeyEvent
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowChoreographer
import java.io.File
import java.time.Duration

/** O computador não tem a superfície de vídeo (TextureView): no teste ela fica vazia. */
@org.robolectric.annotation.Implements(android.view.TextureView::class)
class SemTextura : org.robolectric.shadows.ShadowView() {
    @org.robolectric.annotation.Implementation override fun draw(canvas: android.graphics.Canvas) {}
}

/**
 * Percorre o app como o usuário faria na TV: abre cada aba, entra no conteúdo com o controle, anda e volta.
 * Guarda uma foto de cada tela e mede o trabalho da linha da tela por quadro (parado e navegando).
 * Os tempos são do computador: servem para comparar antes/depois, não dizem quantos quadros a TV mostra.
 *
 *   gradle :app:testLiteDebugUnitTest -Pteste --tests '*TelasTest*' -Plume.saida=/tmp/telas -Plume.temas=cosmo,cristal
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-xhdpi", shadows = [SemTextura::class])
class TelasTest {
    private val saida = File(System.getProperty("lume.saida") ?: "build/telas").apply { mkdirs() }
    private val telas = (System.getProperty("lume.telas") ?: "inicio,aovivo,filmes,series,lancamentos,lista,pesquisa,streaming,musicas,noticias,radio,radio:INTERNACIONAL,radio:MUNDO,radio:FAVORITOS,assistente,cfg:controle,cfg:tema,cfg:video").split(",")
    private val temas = (System.getProperty("lume.temas") ?: "cristal").split(",")
    private val modo = System.getProperty("lume.modo") ?: "tv"
    private val relatorio = StringBuilder(); private var paisEspera = "US"

    private fun quadro(ms: Long = 16): Long { val t = System.nanoTime(); shadowOf(android.os.Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); return System.nanoTime() - t }
    private fun quadros(n: Int) = (0 until n).map { quadro() / 1e6 }
    private fun tecla(a: MainActivity, k: Int): List<Double> {
        val t = android.os.SystemClock.uptimeMillis(); val t0 = System.nanoTime()
        a.dispatchKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, k, 0)); a.dispatchKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_UP, k, 0))
        val d = (System.nanoTime() - t0) / 1e6
        return listOf(d) + quadros(18)
    }
    private fun foto(a: MainActivity, nome: String): Double {
        val v = a.window.decorView
        if (v.width == 0) { v.measure(android.view.View.MeasureSpec.makeMeasureSpec(1920, android.view.View.MeasureSpec.EXACTLY), android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY)); v.layout(0, 0, 1920, 1080); println("AVISO: layout manual"); quadros(5) }
        val b = Bitmap.createBitmap(v.width, v.height, Bitmap.Config.ARGB_8888)
        val t = System.nanoTime(); v.draw(android.graphics.Canvas(b)); val ms = (System.nanoTime() - t) / 1e6
        File(saida, "$nome.png").outputStream().use { b.compress(Bitmap.CompressFormat.PNG, 100, it) }
        return ms
    }

    @OptIn(androidx.compose.runtime.ExperimentalComposeApi::class)
    private fun recomposicoes() = androidx.compose.runtime.Recomposer.runningRecomposers.value.sumOf { it.changeCount }
    /** Parte da tela (%) que muda entre um quadro e o seguinte com o controle parado, e o tempo para pintar cada um. */
    private fun areaQueMuda(a: MainActivity): Double {
        val v = a.window.decorView; val w = v.width; val h = v.height
        val b = Array(2) { Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888) }; val px = Array(2) { IntArray(w * h) }
        var soma = 0.0
        for (q in 0 until 5) { quadro(48); val i = q % 2; v.draw(android.graphics.Canvas(b[i])); b[i].getPixels(px[i], 0, w, 0, 0, w, h)
            if (q > 0) { var n = 0; for (k in px[0].indices) if (px[0][k] != px[1][k]) n++; soma += 100.0 * n / px[0].size } }
        return soma / 4
    }

    private fun semear(c: android.content.Context) {
        val gen = listOf("Ação", "Comédia", "Drama", "Terror", "Animação"); val l = ArrayList<Item>()
        for (i in 0 until 60) l.add(Item("c$i", listOf("Globo RJ HD", "SBT", "Record News", "Band", "RedeTV!", "TV Brasil", "Cultura", "CNN Brasil")[i % 8] + " ${i + 1}", "Canais | ${gen[i % 5]}", LIVE, "http://127.0.0.1:9/$i.m3u8", "", 0, "", "", "", "t", setOf("aovivo"), false, "m3u8"))
        for (i in 0 until 400) l.add(Item("f$i", if (i % 9 == 0) "O Senhor dos Anéis: A Sociedade do Anel, edição ${i + 1}" else "Filme de teste ${i + 1}", "Filmes | ${gen[i % 5]}", MOVIE, "http://127.0.0.1:9/$i.mp4", "", 2026 - i % 12, "Sinopse de exemplo com algumas palavras para ocupar duas ou três linhas no destaque da página.", "7.${i % 10}", "", "t", setOf("filmes"), false, "mp4"))
        for (i in 0 until 200) l.add(Item("s$i", "Série de teste ${i + 1}", "Séries | ${gen[i % 5]}", SERIES, "", "", 2026 - i % 8, "Sinopse da série.", "8.1", "", "t", setOf("series"), false, ""))
        Catalog.publish(l)
    }
    /** Lista de rádios de exemplo no cache do aparelho, para o teste não depender da internet. */
    private fun semearRadio() {
        fun json(n: Int, cc: String, pais: String, ufs: List<Triple<String, String, Pair<Double, Double>>>) = org.json.JSONArray().apply { repeat(n) { i -> val u = ufs[i % ufs.size]
            put(org.json.JSONObject().put("stationuuid", "$cc$i").put("name", listOf("Rádio Cidade", "JB FM", "Mix FM", "Rádio Tupi", "Jovem Pan News Rio de Janeiro", "CBN", "Nativa FM", "Antena 1")[i % 8] + " ${88 + i % 20}.${i % 10}" + (if (i % 7 == 0) " - $i" else ""))
                .put("url", "http://127.0.0.1:9/$i").put("favicon", "").put("state", u.first).put("iso_3166_2", "$cc-" + u.second).put("country", pais).put("countrycode", cc).put("lastcheckok", 1).put("votes", 100 - i).put("bitrate", 128)
                .put("geo_lat", u.third.first + (i % 5) * .02).put("geo_long", u.third.second - (i % 5) * .02)) } }.toString()
        val rj = json(90, "BR", "Brazil", listOf(Triple("Rio de Janeiro", "RJ", -22.9 to -43.2)))
        val us = json(480, "US", "The United States Of America", listOf(Triple("California", "CA", 34.0 to -118.2), Triple("New York", "NY", 40.7 to -74.0), Triple("Texas", "TX", 30.2 to -97.7)))
        val m = Radio::class.java.getDeclaredMethod("arquivo", String::class.java).apply { isAccessible = true }
        val api = "https://de1.api.radio-browser.info/json/stations/search"
        fun por(u: String, j: String) { val f = m.invoke(Radio, u) as File; f.parentFile?.mkdirs(); f.writeText(j) }
        por("$api?countrycode=BR&state=Rio+de+Janeiro&hidebroken=true&order=name&limit=2000", rj)
        por("$api?countrycode=BR&name=Rio+de+Janeiro&hidebroken=true&limit=200", "[]")
        por("$api?countrycode=US&hidebroken=true&order=votes&reverse=true&limit=500&offset=0", us)
        por("$api?countrycode=US&hidebroken=true&order=votes&reverse=true&limit=500&offset=500", "[]")
        por("$api?countrycode=US&hidebroken=true&order=votes&reverse=true&limit=100&offset=0", json(100, "US", "The United States Of America", listOf(Triple("California", "CA", 34.0 to -118.2), Triple("New York", "NY", 40.7 to -74.0))))
        por("$api?countrycode=US&hidebroken=true&order=votes&reverse=true&limit=500&offset=100", us)
        por("$api?countrycode=US&hidebroken=true&order=votes&reverse=true&limit=500&offset=600", "[]")
        por("$api?hidebroken=true&order=clickcount&reverse=true&limit=150", us)
    }

    @Test fun percorreOApp() {
        assumeTrue("rodar com -Pteste", BuildConfig.TESTE)
        if (modo == "celular") RuntimeEnvironment.setQualifiers("w411dp-h891dp-port-xxhdpi")
        if (modo == "deitado") RuntimeEnvironment.setQualifiers("w891dp-h411dp-land-xxhdpi")
        ShadowChoreographer.setPaused(true); ShadowChoreographer.setFrameDelay(Duration.ofMillis(16))
        relatorio.append("tema;tela;parado_ms_medio;parado_ms_pior;tecla_ms_medio;tecla_ms_pior;desenho_ms;recomposicoes_1s_parado;area_muda_pct;foco\n")
        for (tema in temas) for (t in telas) {
            val pag = t.substringBefore(":").let { if (it == "cfg") t else it }
            val i = Intent(RuntimeEnvironment.getApplication(), MainActivity::class.java).putExtra("sem_abertura", true).putExtra("modo", if (modo == "deitado") "celular" else modo).putExtra("pagina", pag).putExtra("tema", tema)
            // "espera:JP" = Internacional de um país ainda sem nada guardado, fotografado antes de a internet responder
            val espera = t.startsWith("espera:")
            if (espera) { i.putExtra("pagina", "radio").putExtra("radio", "INTERNACIONAL"); paisEspera = t.substringAfter(":") }
            if (t.startsWith("radio:")) i.putExtra("radio", t.substringAfter(":"))
            val ctl = Robolectric.buildActivity(MainActivity::class.java, i)
            RuntimeEnvironment.getApplication().getSharedPreferences("lumestar", 0).edit().putInt("desempenho", if (System.getProperty("lume.modo") == "leve") 2 else 1).apply()
            android.provider.Settings.Global.putFloat(RuntimeEnvironment.getApplication().contentResolver, android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f)
            ctl.create(); semear(ctl.get()); semearRadio()
            PP.sp.edit().putString("radioPais", if (espera) paisEspera else "US").apply()
            ctl.start().resume().visible()
            val a = ctl.get()
            quadros(420)                                    // a abertura do menu termina (o foco fica travado até lá)
            if (espera) { for (q in 0 until 3) { repeat(6) { quadros(4); Thread.sleep(60) }; foto(a, tema + "_espera$q") };  ctl.pause().stop().destroy(); continue }
            repeat(15) { quadros(8); Thread.sleep(60) }     // buscas em segundo plano
            semear(a)                                       // a atualização pela internet não troca o catálogo do teste
            repeat(8) { quadros(8); Thread.sleep(40) }
            quadros(30)
            foto(a, "x")   // a 1ª pintura mede a tela; a que vale é a próxima
            quadros(12)
            val nome = tema + "_" + t.replace(":", "-")
            foto(a, nome)
            // 1 s sem ninguém mexer: quantas vezes o Compose refaz a tela, e quanto dela muda (isso ocupa a TV sem parar)
            val r0 = recomposicoes(); val parado = quadros(60); val redes = recomposicoes() - r0
            val muda = areaQueMuda(a)
            org.robolectric.shadows.ShadowLog.clear()
            val teclas = ArrayList<Double>()
            for (k in listOf(KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN)) teclas.addAll(tecla(a, k))
            val des = foto(a, nome + "_foco")
            relatorio.append("%s;%s;%.2f;%.2f;%.2f;%.2f;%.1f;%d;%.1f;%s\n".format(java.util.Locale.US, tema, t, parado.average(), parado.max(), teclas.average(), teclas.max(), des, redes, muda,
                org.robolectric.shadows.ShadowLog.getLogsForTag("LumeStar").mapNotNull { l -> l.msg.takeIf { it.startsWith("foco:") }?.removePrefix("foco: ") }.joinToString(" > ")))
            ctl.pause().stop().destroy()
        }
        println("Perf: " + Perf.reason + " lite=" + Perf.lite)
        File(saida, "medidas.csv").writeText(relatorio.toString()); println(relatorio)
        assertTrue(CrashLog.last.isBlank())
    }
}
