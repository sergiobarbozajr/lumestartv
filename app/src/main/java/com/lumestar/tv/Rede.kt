package com.lumestar.tv

import android.content.Context
import android.os.Build
import coil.Coil
import coil.ImageLoader
import coil.ImageLoaderFactory
import okhttp3.OkHttpClient
import okhttp3.Protocol

/**
 * Android 10 e 11 têm um defeito na biblioteca de conexão segura: duas linhas mexendo na mesma conexão enquanto ela
 * fecha derrubam o app inteiro (SIGSEGV em BIO_ctrl_pending; publicobject.com/2021/01/30/bio-null). Isso acontece
 * quando vários pedidos ao mesmo site abrem conexões HTTP/2 juntos: uma basta, e a que sobra é fechada em uso.
 * Com HTTP/1.1 não sobra conexão. Só nesses dois; nos outros Androids continua o HTTP/2.
 */
fun OkHttpClient.Builder.semConexaoRepetida(): OkHttpClient.Builder =
    if (Build.VERSION.SDK_INT in 29..30) protocols(listOf(Protocol.HTTP_1_1)) else this

/** Carregador de capas e logos do app, com o cuidado acima. Chamar antes de desenhar a primeira tela. */
fun prepararImagens(ctx: Context) {
    val app = ctx.applicationContext
    Coil.setImageLoader(ImageLoaderFactory { ImageLoader.Builder(app).okHttpClient { OkHttpClient.Builder().semConexaoRepetida().build() }.build() })
}
