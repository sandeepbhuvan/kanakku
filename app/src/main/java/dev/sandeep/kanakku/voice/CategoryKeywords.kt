package dev.sandeep.kanakku.voice

/** Words that point to a default category. Matched as whole tokens, or as a prefix for longer words (min 4 letters). */
object CategoryKeywords {
    val map: Map<String, List<String>> = linkedMapOf(
        "Fuel" to listOf("petrol", "diesel", "fuel", "pump", "cng", "പെട്രോൾ", "ഡീസൽ"),
        "Transport" to listOf("auto", "bus", "uber", "ola", "rapido", "taxi", "cab", "metro", "train", "parking", "toll",
            "ticket", "ksrtc", "fastag", "ഓട്ടോ", "ബസ്"),
        "Food" to listOf("food", "lunch", "dinner", "breakfast", "snack", "snacks", "tea", "chaya", "chai", "coffee", "hotel",
            "restaurant", "swiggy", "zomato", "biriyani", "biryani", "porotta", "parotta", "meals", "ice", "juice", "bakery",
            "cafe", "kfc", "mcdonalds", "dominos", "pizza", "burger", "shawarma", "ചായ", "ഭക്ഷണം", "ഊണ്", "ബിരിയാണി", "ഹോട്ടൽ"),
        "Groceries" to listOf("grocery", "groceries", "supermarket", "vegetables", "veggies", "fish", "meen", "chicken", "meat",
            "milk", "paal", "rice", "ari", "bigbasket", "blinkit", "zepto", "instamart", "dmart", "lulu", "reliance", "margin",
            "പച്ചക്കറി", "മീൻ", "പാൽ", "അരി"),
        "Shopping" to listOf("amazon", "flipkart", "myntra", "meesho", "ajio", "shopping", "clothes", "dress", "shirt", "shoes",
            "shoe", "saree", "mall", "gift", "electronics", "phone"),
        "Bills & Utilities" to listOf("bill", "bills", "electricity", "kseb", "current", "water", "wifi", "broadband", "internet",
            "recharge", "mobile", "jio", "airtel", "vi", "bsnl", "gas", "cylinder", "dth", "emi", "insurance", "കറന്റ്"),
        "Rent" to listOf("rent", "vaadaka", "vadaka", "lease", "വാടക"),
        "Health" to listOf("medicine", "medicines", "pharmacy", "medical", "hospital", "doctor", "clinic", "lab", "test",
            "dental", "gym", "മരുന്ന്", "ആശുപത്രി"),
        "Entertainment" to listOf("movie", "movies", "cinema", "film", "netflix", "prime", "hotstar", "spotify", "youtube", "game",
            "games", "concert", "party", "bar", "beverages", "bevco", "സിനിമ"),
        "Travel" to listOf("flight", "trip", "tour", "travel", "booking", "makemytrip", "goibibo", "irctc",
            "resort", "homestay"),
        "Education" to listOf("school", "college", "fees", "fee", "tuition", "course", "books", "book", "stationery", "exam"),
        "Income" to listOf("salary", "refund", "cashback", "interest", "dividend", "bonus", "ശമ്പളം"),
    )

    fun match(tokens: List<String>): String? {
        for ((cat, words) in map) for (w in words) {
            if (tokens.any { it == w || (w.length >= 4 && it.startsWith(w)) }) return cat
        }
        return null
    }
}
