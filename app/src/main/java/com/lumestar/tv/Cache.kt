package com.lumestar.tv

import android.content.Context
import java.io.File

/**
 * Limpeza de cache pedida pela assistente: imagens (memória e disco do Coil) e arquivos temporários do app.
 * Não mexe em listas, favoritos, contas nem configurações (ficam em outro lugar). Devolve os MB liberados.
 */
fun limparCache(ctx: Context): Double = limparCacheMedido(ctx).let { (a, d) -> maxOf(0.0, a - d) }

/** Tamanho do cache (MB): imagens e arquivos temporários. */
fun tamanhoCache(ctx: Context): Double {
    fun tamanho(f: File): Long = if (f.isDirectory) (f.listFiles()?.sumOf { tamanho(it) } ?: 0L) else f.length()
    return (tamanho(ctx.cacheDir) + (ctx.externalCacheDir?.let { tamanho(it) } ?: 0L)) / 1048576.0
}

/** Limpa o cache e devolve (MB antes, MB depois). */
@OptIn(coil.annotation.ExperimentalCoilApi::class)
fun limparCacheMedido(ctx: Context): Pair<Double, Double> {
    fun tamanho(f: File): Long = if (f.isDirectory) (f.listFiles()?.sumOf { tamanho(it) } ?: 0L) else f.length()
    val antes = tamanho(ctx.cacheDir) + (ctx.externalCacheDir?.let { tamanho(it) } ?: 0L)
    try { val l = coil.Coil.imageLoader(ctx); l.memoryCache?.clear(); l.diskCache?.clear() } catch (e: Throwable) {}
    ctx.cacheDir.listFiles()?.forEach { try { it.deleteRecursively() } catch (e: Throwable) {} }
    ctx.externalCacheDir?.listFiles()?.forEach { try { it.deleteRecursively() } catch (e: Throwable) {} }
    val depois = tamanho(ctx.cacheDir) + (ctx.externalCacheDir?.let { tamanho(it) } ?: 0L)
    android.util.Log.i("LumeStar", "cache: limpo ${(antes - depois) / 1024} KB")
    return antes / 1048576.0 to depois / 1048576.0
}
