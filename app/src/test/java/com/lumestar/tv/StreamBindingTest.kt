package com.lumestar.tv

import org.junit.Assert.assertEquals
import org.junit.Test

/** Fumaça por nível: cada flavor resolve o seu Stream (o lite nunca recebe o completo). */
class StreamBindingTest {
    @Test fun nivelResolveOStreamCerto() {
        assertEquals(if (BuildConfig.TIER_FULL) "completo" else "básico", streamEntryPoint().nome)
        assertEquals(BuildConfig.TIER_FULL, BuildConfig.VERSION_NAME.endsWith("-full"))
    }
}
