package fr.theworms.infusion.catalog

/**
 * Mises en garde de tea-db en anglais et en allemand. La base ne les a qu'en français (`precaution`, `a_revoir`) ; tant qu'elle n'a pas de
 * champs `precaution_en`, `precaution_de`, `a_revoir_en` et `a_revoir_de`, qui passent avant, les phrases qu'elle utilise sont traduites ici.
 */
object Cautions {
    private class Known(val en: String, val de: String)

    private val KNOWN = mapOf(
        "Plante à usage médicinal : demander l'avis d'un médecin ou d'un pharmacien en cas de grossesse, d'allaitement, de traitement en cours, ou avant d'en donner à un enfant." to Known(
            en = "Medicinal plant: ask a doctor or pharmacist first if you are pregnant, breastfeeding or taking medication, or before giving it to a child.",
            de = "Heilpflanze: Hol dir ärztlichen Rat oder frag in der Apotheke, wenn du schwanger bist, stillst, in Behandlung bist oder Medikamente nimmst, und bevor du sie einem Kind gibst.",
        ),
        "À température ambiante, seulement avec une tisane vendue pour l'infusion à froid. Sinon, verser de l'eau bouillante, laisser infuser 5 min au moins, puis refroidir (recommandation du BfR)." to Known(
            en = "At room temperature, only with a herbal tea sold for cold brewing. Otherwise, pour boiling water, steep for at least 5 min, then let it cool (BfR recommendation).",
            de = "Bei Raumtemperatur nur mit einem Kräutertee, der für den Kaltaufguss verkauft wird. Sonst mit kochendem Wasser übergießen, mindestens 5 min ziehen und dann abkühlen lassen (Empfehlung des BfR).",
        ),
        "Thé vert en poudre qui se dissout : la recette d'infusion de famille ne convient pas. Utiliser la consigne du paquet." to Known(
            en = "Green tea powder that dissolves: the usual brewing settings for its family do not suit it. Follow the instructions on the packet.",
            de = "Grünteepulver, das sich auflöst: Die üblichen Werte seiner Teefamilie passen nicht. Halte dich an die Angaben auf der Packung.",
        ),
        "Boisson à base de céréales torréfiées (souvent soluble) : la recette d'infusion de famille ne convient pas. Utiliser la consigne du paquet." to Known(
            en = "Drink made from roasted grains (often instant): the usual brewing settings for its family do not suit it. Follow the instructions on the packet.",
            de = "Getränk aus geröstetem Getreide (oft löslich): Die üblichen Werte seiner Teefamilie passen nicht. Halte dich an die Angaben auf der Packung.",
        ),
    )

    /** Traduction de cette phrase, ou null si elle n'est pas connue. L'apostrophe courbe ou droite ne compte pas. */
    fun english(french: String): String? = known(french)?.en

    fun german(french: String): String? = known(french)?.de

    private fun known(french: String) = KNOWN[french.trim().replace('’', '\'')]
}
