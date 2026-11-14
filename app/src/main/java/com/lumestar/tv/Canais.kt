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

    // Brasil primeiro: redes, palavras e regiões brasileiras ganham de qualquer outra pista
    private val NAC = Regex(
        "\\b(brasil|brazil|brasileir[ao]s?|br|nacional|nacionais|aberta|abertos|regional|regionais|" +
        "globo|globonews|gnt|multishow|viva|gloob|gloobinho|sportv|premiere|combate|canal brasil|megapix|universal tv|" +
        "sbt|record|recordnews|record news|band|bandnews|band news|bandsports|redetv|rede tv|cultura|futura|tv brasil|" +
        "cnn brasil|jovem pan|cazetv|tv camara|tv senado|tv justica|ra tim bum|tv aparecida|cancao nova|rede vida|novo tempo|" +
        "tv escola|intertv|inter tv|tv gazeta|tv tem|eptv|nsc|rbs|rpc|tv anhanguera|tv bahia|tv verdes mares|tv mirante|" +
        "tv liberal|tv tribuna|tv vanguarda|tv cabo branco|tv clube|tv integracao|tv morena|tv centro america|" +
        "sao paulo|rio de janeiro|minas|bahia|parana|pernambuco|ceara|goias|amazonas|para|santa catarina|rio grande|" +
        "ac|al|ap|am|ba|ce|df|es|go|ma|mt|ms|mg|pa|pb|pr|pe|pi|rj|rn|rs|ro|rr|sc|sp|se|to)\\b"
    )
    // internacional: só palavras longas e inequívocas (siglas curtas como "es", "de", "it" confundem com UF e português)
    private val INTER = Regex(
        "\\b(internacional|international|usa|uk|eua|latam|latino|latin america|espanol|mexico|argentina|chile|colombia|" +
        "peru|uruguai|portugal|europe|europa|world|english|france|francais|french|italia|italiano|deutsch|german|" +
        "japan|japao|korea|coreia|india|arab|arabic|africa|canada|australia)\\b|^(pt|us|uk|mx|ar|fr|it|de|es)\\s*[-:|]"
    )
    private val REALITY = Regex("\\b(reality|bbb|big brother|a fazenda|power couple|ilha record|casa do patrao|de ferias com o ex|estrela da casa|no limite|masterchef)\\b")
    private val ACENTO_BR = Regex("[ãõç]")
    // palavras em português no nome do canal ("Pluto TV Esportes", "Canal de Notícias")
    private val PALAVRA_PT = Regex("\\b(noticias|esportes|futebol|filmes|novelas?|series|desenhos|infantil|musicas?|cinema|jornada|estrelas|culinaria|receitas|igreja|gospel|evangelho|catolica|agro|rural|humor|comedia|misterios|historia|familia|classicos|aventura|acao|policial|investigacao|bichos|natureza|viagem|cozinha)\\b")

    /** Nacional, internacional ou geral, pelo nome do canal e pelo grupo. Sem pista nenhuma = geral. */
    fun regiao(i: Item): String {
        val g = norm(i.group); val n = i.nt
        if (n.startsWith("pt ") || n.startsWith("pt-")) return INTERNACIONAL // Portugal ("PT - Sport TV")
        if (NAC.containsMatchIn(n)) return NACIONAL
        if (INTER.containsMatchIn(n)) return INTERNACIONAL
        if (NAC.containsMatchIn(g)) return NACIONAL
        if (INTER.containsMatchIn(g)) return INTERNACIONAL
        if (ACENTO_BR.containsMatchIn(i.title.lowercase()) || PALAVRA_PT.containsMatchIn(n) || g.startsWith("em portugues")) return NACIONAL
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
