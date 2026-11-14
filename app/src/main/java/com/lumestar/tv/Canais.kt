package com.lumestar.tv

/**
 * TV ao vivo em três modelos: Nacional, Internacional e Geral (sem identificação),
 * com as categorias da lista dentro de cada um, "♥ Favoritos" e "Reality shows" no topo.
 */
object Canais {
    const val NACIONAL = "nacional"
    const val INTERNACIONAL = "internacional"
    const val GERAL = "geral"
    val NOMES = linkedMapOf(NACIONAL to "Nacional", INTERNACIONAL to "Internacional", GERAL to "Geral")

    private val INTER = Regex(
        "\\b(internacional|international|inter|usa|us|uk|eua|latam|latino|latin|espanol|mexico|argentina|chile|colombia|peru|" +
        "portugal|europe|europa|world|mundo|english|france|francais|french|italia|italiano|deutsch|german|japan|korea|anime jp|" +
        "es|au|ca|mx|ar|cl|co|fr|it|de|jp|kr)\\b|^pt\\s*[-:]|^(us|uk|es|mx|ar|fr|it|de)\\s*[-:|]"
    )
    private val NAC = Regex(
        "\\b(brasil|brazil|br|nacional|nacionais|aberta|abertos|regional|regionais|globo|globonews|sbt|record|recordnews|band|bandnews|" +
        "redetv|rede tv|cultura|futura|tv brasil|cazetv|sportv|premiere|combate|gnt|multishow|viva|gloob|cnn brasil|jovem pan|" +
        "tv camara|tv senado|tv justica|ra tim bum|canal brasil|tv aparecida|cancao nova|rede vida|novo tempo|tv escola|" +
        "ac|al|ap|am|ba|ce|df|go|ma|mt|ms|mg|pa|pb|pr|pe|pi|rj|rn|rs|ro|rr|sc|sp|se|to)\\b"
    )
    private val REALITY = Regex("\\b(reality|bbb|big brother|a fazenda|power couple|ilha record|casa do patrao|de ferias com o ex|estrela da casa|no limite|masterchef)\\b")
    private val ACENTO_BR = Regex("[ãõç]")

    /** Nacional, internacional ou geral, pelo grupo e pelo nome do canal. */
    fun regiao(i: Item): String {
        val g = norm(i.group); val n = i.nt
        if (INTER.containsMatchIn(g) || INTER.containsMatchIn(n)) return INTERNACIONAL
        if (NAC.containsMatchIn(g) || NAC.containsMatchIn(n)) return NACIONAL
        if (ACENTO_BR.containsMatchIn(i.title.lowercase()) || g.startsWith("em portugues")) return NACIONAL
        return GERAL
    }

    fun reality(i: Item) = REALITY.containsMatchIn(i.nt) || REALITY.containsMatchIn(norm(i.group))

    private val cache = HashMap<String, String>()
    private var cacheRev = -1
    private fun reg(i: Item): String {
        if (cacheRev != Catalog.rev) { cache.clear(); cacheRev = Catalog.rev }
        return cache.getOrPut(i.id) { regiao(i) }
    }

    /** Canais favoritos (já com uma só versão por canal). */
    fun favoritos(): List<Item> = Store.favs.toList().reversed().mapNotNull { Catalog.byId[it] }
        .filter { it.kind == LIVE && Catalog.visible(it) }.let { Versoes.juntar(it, Catalog.versoes) }

    /** Quantos canais (cartões) há em cada modelo. */
    fun contagem(): Map<String, Int> {
        val c = HashMap<String, Int>()
        Catalog.rows("aovivo").flatMap { it.second }.distinctBy { it.id }.forEach { c[reg(it)] = (c[reg(it)] ?: 0) + 1 }
        return c
    }

    /** Fileiras do modelo escolhido: ♥ Favoritos, Reality shows e as categorias da lista. */
    fun rows(modelo: String): List<Pair<String, List<Item>>> {
        val base = Catalog.rows("aovivo").map { (g, l) -> g to l.filter { reg(it) == modelo } }.filter { it.second.isNotEmpty() }
        val out = ArrayList<Pair<String, List<Item>>>()
        val fav = favoritos()
        if (fav.isNotEmpty()) out.add("♥ Favoritos" to fav)
        val rs = base.flatMap { it.second }.filter { reality(it) }.distinctBy { it.id }
        if (rs.isNotEmpty()) out.add("Reality shows" to rs)
        out.addAll(base)
        return out
    }
}
