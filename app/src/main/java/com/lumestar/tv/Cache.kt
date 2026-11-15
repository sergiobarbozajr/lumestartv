package com.lumestar.tv

import android.content.Context
import java.io.File

/**
 * Limpeza de cache pedida pela assistente: imagens (memória e disco do Coil) e arquivos temporários do app.
 * Não mexe em listas, favoritos, contas nem configurações (ficam em outro lugar). Devolve os MB liberados.
 */
@OptIn(coil.annotation.ExperimentalCoilApi::class)
fun limparCache(ctx: Context): Double {
    fun tamanho(f: File): Long = if (f.isDirectory) (f.listFiles()?.sumOf { tamanho(it) } ?: 0L) else f.length()
    val antes = tamanho(ctx.cacheDir) + (ctx.externalCacheDir?.let { tamanho(it) } ?: 0L)
    try { val l = coil.Coil.imageLoader(ctx); l.memoryCache?.clear(); l.diskCache?.clear() } catch (e: Throwable) {}
    ctx.cacheDir.listFiles()?.forEach { try { it.deleteRecursively() } catch (e: Throwable) {} }
    ctx.externalCacheDir?.listFiles()?.forEach { try { it.deleteRecursively() } catch (e: Throwable) {} }
    val depois = tamanho(ctx.cacheDir) + (ctx.externalCacheDir?.let { tamanho(it) } ?: 0L)
    android.util.Log.i("LumeStar", "cache: limpo ${(antes - depois) / 1024} KB")
    return maxOf(0L, antes - depois) / 1048576.0
}
