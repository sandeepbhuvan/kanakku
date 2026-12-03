package dev.sandeep.kanakku.util

/** An Indian language the user can speak to Kanakku in. [speech] is the tag for the phone's own recogniser. */
data class Lang(val code: String, val native: String, val english: String, val speech: String)

object Languages {
    /** English first, Malayalam next, then the rest by number of speakers. */
    val all = listOf(
        Lang("en", "English", "English", "en-IN"),
        Lang("ml", "മലയാളം", "Malayalam", "ml-IN"),
        Lang("hi", "हिन्दी", "Hindi", "hi-IN"),
        Lang("ta", "தமிழ்", "Tamil", "ta-IN"),
        Lang("te", "తెలుగు", "Telugu", "te-IN"),
        Lang("kn", "ಕನ್ನಡ", "Kannada", "kn-IN"),
        Lang("bn", "বাংলা", "Bengali", "bn-IN"),
        Lang("mr", "मराठी", "Marathi", "mr-IN"),
        Lang("gu", "ગુજરાતી", "Gujarati", "gu-IN"),
        Lang("or", "ଓଡ଼ିଆ", "Odia", "or-IN"),
        Lang("pa", "ਪੰਜਾਬੀ", "Punjabi", "pa-IN"),
        Lang("as", "অসমীয়া", "Assamese", "as-IN"),
        Lang("ur", "اردو", "Urdu", "ur-IN"),
    )

    val DEFAULT = setOf("en", "ml")

    /** The chosen languages in list order. English is always included. */
    fun chosen(codes: Set<String>): List<Lang> = all.filter { it.code == "en" || it.code in codes }

    fun label(l: Lang) = if (l.native == l.english) l.english else "${l.native} · ${l.english}"

    /** "English and Malayalam", "English, Hindi and Tamil". */
    fun names(codes: Set<String>): String {
        val n = chosen(codes).map { it.english }
        return if (n.size <= 1) n.joinToString() else n.dropLast(1).joinToString(", ") + " and " + n.last()
    }
}
