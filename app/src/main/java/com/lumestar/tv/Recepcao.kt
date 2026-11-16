package com.lumestar.tv

import android.content.Context
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/**
 * A assistente recebendo o usuário em momentos especiais, sem tirar o foco de nada (aparece e some sozinha):
 *  - depois de uma atualização: na primeira abertura, após a abertura e o menu, limpa o cache e conta quanto havia
 *    e quanto ficou (continência séria → continência sorrindo);
 *  - quando a assinatura é renovada: boas-vindas.
 */
object Recepcao {
    /** Um aviso: texto e as expressões em sequência (a última fica até o aviso sumir). */
    class Aviso(val titulo: String, val texto: String, val quadros: List<Int>, val duracaoMs: Long = 9000)

    var aviso by mutableStateOf<Aviso?>(null)

    private fun sp(ctx: Context) = ctx.getSharedPreferences("recepcao", Context.MODE_PRIVATE)

    /** Chamar quando o menu já apareceu (fim da abertura). Se o app acabou de ser atualizado, limpa o cache e avisa. */
    fun aoAbrir(ctx: Context) {
        val atual = BuildConfig.VERSION_CODE.toLong()
        val guardada = sp(ctx).getLong("versao", -1L)
        sp(ctx).edit().putLong("versao", atual).apply()
        val atualizou = if (guardada >= 0) guardada != atual else try {
            // primeira vez com esta regra: só conta como atualização se o app já estava instalado antes
            val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
            pi.lastUpdateTime > pi.firstInstallTime + 60_000
        } catch (e: Throwable) { false }
        if (!atualizou) return
        val app = ctx.applicationContext
        Thread {
            val (antes, depois) = try { limparCacheMedido(app) } catch (e: Throwable) { return@Thread }
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                aviso = Aviso("Atualização concluída · versão ${BuildConfig.VERSION_NAME}",
                    "Limpei o cache do app: havia %s e agora há %s. Suas listas, favoritos e configurações continuam iguais.".format(mb(antes), mb(depois)),
                    listOf(R.drawable.ia_continencia, R.drawable.ia_continencia_sorriso))
            }
        }.start()
    }

    /** Assinatura renovada (o vencimento foi para frente). */
    fun renovou(nome: String) {
        val primeiro = nome.trim().substringBefore(' ')
        aviso = Aviso("Bem-vindo de volta" + (if (primeiro.isNotBlank()) ", $primeiro" else "") + "!",
            "Sua assinatura foi renovada. Bom proveito!", listOf(R.drawable.ia_boas_vindas))
    }

    private fun mb(v: Double) = if (v < 0.1) "menos de 0,1 MB" else "%.1f MB".format(v).replace('.', ',')
}

/** Balão da assistente no canto de baixo: não pega o foco; some sozinho. */
@Composable
fun AvisoAssistente() {
    val a = Recepcao.aviso
    var visivel by remember { mutableStateOf(false) }
    var quadro by remember { mutableIntStateOf(0) }
    LaunchedEffect(a) {
        if (a == null) { visivel = false; return@LaunchedEffect }
        quadro = 0; visivel = true
        // cada expressão segura 1,8 s; a última fica até o fim
        for (i in 1 until a.quadros.size) { delay(1800); quadro = i }
        delay((a.duracaoMs - 1800L * (a.quadros.size - 1)).coerceAtLeast(2500))
        visivel = false; delay(400)
        if (Recepcao.aviso === a) Recepcao.aviso = null
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomEnd) {
        AnimatedVisibility(visivel, enter = fadeIn(tween(400)) + slideInVertically(tween(450)) { it / 3 }, exit = fadeOut(tween(350)) + slideOutVertically(tween(350)) { it / 3 }) {
            val av = a ?: return@AnimatedVisibility
            Row(Modifier.padding(end = 28.dp, bottom = 24.dp).widthIn(max = 560.dp).clip(RoundedCornerShape(18.dp))
                .background(C.panel.copy(alpha = .94f)).border(1.dp, C.a1, RoundedCornerShape(18.dp)).padding(end = 18.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Crossfade(av.quadros[quadro.coerceIn(0, av.quadros.lastIndex)], animationSpec = tween(300), label = "recepcao") { r ->
                    Image(painterResource(r), null, Modifier.height(150.dp).width(150.dp * 1.19f))
                }
                Column(Modifier.padding(start = 6.dp, top = 14.dp, bottom = 14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    T(av.titulo, 15, C.fg, FontWeight.Bold)
                    T(av.texto, 12, C.muted, lineHeight = 17)
                }
            }
        }
    }
}
