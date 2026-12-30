package fr.theworms.infusion.catalog

/**
 * Mises en garde de tea-db en anglais. La base ne les a qu'en français (`precaution`, `a_revoir`) ; tant qu'elle n'a pas de
 * champs `precaution_en` et `a_revoir_en`, qui passent avant, les phrases qu'elle utilise sont traduites ici.
 */
object Cautions {
    private val KNOWN = mapOf(
        "Plante à usage médicinal : demander l'avis d'un médecin ou d'un pharmacien en cas de grossesse, d'allaitement, de traitement en cours, ou avant d'en donner à un enfant." to
            "Medicinal plant: ask a doctor or pharmacist first if you are pregnant, breastfeeding or taking medication, or before giving it to a child.",
        "À température ambiante, seulement avec une tisane vendue pour l'infusion à froid. Sinon, verser de l'eau bouillante, laisser infuser 5 min au moins, puis refroidir (recommandation du BfR)." to
            "At room temperature, only with a herbal tea sold for cold brewing. Otherwise, pour boiling water, steep for at least 5 min, then let it cool (BfR recommendation).",
        "Thé vert en poudre qui se dissout : la recette d'infusion de famille ne convient pas. Utiliser la consigne du paquet." to
            "Green tea powder that dissolves: the usual brewing settings for its family do not suit it. Follow the instructions on the packet.",
        "Boisson à base de céréales torréfiées (souvent soluble) : la recette d'infusion de famille ne convient pas. Utiliser la consigne du paquet." to
            "Drink made from roasted grains (often instant): the usual brewing settings for its family do not suit it. Follow the instructions on the packet.",
    )

    /** Traduction de cette phrase, ou null si elle n'est pas connue. L'apostrophe courbe ou droite ne compte pas. */
    fun english(french: String): String? = KNOWN[french.trim().replace('’', '\'')]
}
