package com.lumestar.tv

import android.graphics.Bitmap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Noite e Salão clássico em pixel art (28/12): sem vídeo, com vida própria, reagindo ao som e à troca de estação. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w960dp-h540dp-land-mdpi")
class CenaPixelTest {
    private fun cena(id: String) = CenaPixel(RuntimeEnvironment.getApplication().resources, id)
    private fun px(b: Bitmap) = IntArray(b.width * b.height).also { b.getPixels(it, 0, b.width, 0, 0, b.width, b.height) }
    private fun difere(a: IntArray, b: IntArray) = a.indices.count { a[it] != b[it] }
    private fun foto(id: String, t: Float, grave: Float = 0f, tocando: Boolean = false, troca: Float = 99f) = cena(id).run { pintar(t, grave, tocando, troca); px(imagem) }

    @Test fun soAsFeriasTemVideo() {
        assertEquals(listOf("ferias"), TEMAS.filter { it.video != null }.map { it.first })
        assertEquals(listOf("salao", "noite"), TEMAS.filter { CenaPixel.tem(it.first) }.map { it.first })
    }

    @Test fun cadaCenaTemVidaEReage() {
        for (id in listOf("noite", "salao")) {
            val a = foto(id, 2f)
            assertEquals(CenaPixel.W * CenaPixel.H, a.size); assertTrue("$id: a tela inteira é pintada", a.all { it ushr 24 == 255 })
            assertEquals("$id: o mesmo instante dá o mesmo desenho", 0, difere(a, foto(id, 2f)))
            assertTrue("$id: anda parada", difere(a, foto(id, 3.1f)) > 20)
            assertTrue("$id: tocando muda", difere(a, foto(id, 2f, .2f, true)) > 40)
            assertTrue("$id: o grave aparece", difere(foto(id, 2f, 0f, true), foto(id, 2f, 1f, true)) > 200)
            assertTrue("$id: trocar de estação aparece", difere(a, foto(id, 2f, troca = .5f)) > 20)
        }
    }

    @Test fun casalSoDancaComMusica() {
        val c = cena("salao"); c.pintar(0f, 0f, false, 99f); c.pintar(5f, 0f, false, 99f); assertEquals(0, c.passo)
        c.pintar(5.1f, 0f, true, 99f); val p = c.passo; for (i in 1..10) c.pintar(5.1f + i * .07f, 0f, true, 99f); assertTrue(c.passo > p)
    }

    /** Grava os quadros quando pedido (CENA_SAIDA=pasta): a prévia mostrada ao Sérgio sai do próprio código do app. */
    @Test fun previa() {
        val pasta = System.getenv("CENA_SAIDA") ?: return
        for (id in listOf("noite", "salao")) { val c = cena(id); val d = File(pasta, id).apply { mkdirs() }
            for (q in 0 until 15 * 12) { val t = q / 15f; val batida = Math.pow((.5 + .5 * Math.cos(t * 2 * Math.PI * 1.7)), 5.0).toFloat()
                c.pintar(t, if (t > 2) batida else 0f, t > 2, if (t > 7) t - 7 else 99f)
                File(d, "%03d.png".format(q)).outputStream().use { c.imagem.compress(Bitmap.CompressFormat.PNG, 100, it) } } }
    }
}
