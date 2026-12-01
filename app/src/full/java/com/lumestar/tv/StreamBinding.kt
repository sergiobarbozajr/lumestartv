package com.lumestar.tv

/** Nível full: o Stream completo. Na Fase 1 é o básico com outro nome; cresce na Fase 3 (motor embed, regra de anúncio, PiP). */
fun streamEntryPoint(): StreamEntryPoint = StreamCompleto()

class StreamCompleto : StreamBasico() {
    override val nome = "completo"
}
