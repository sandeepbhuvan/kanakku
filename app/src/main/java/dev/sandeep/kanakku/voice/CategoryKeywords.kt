package dev.sandeep.kanakku.voice

/** Words that point to a default category. Matched as whole tokens, or as a prefix for longer words (min 4 letters). */
object CategoryKeywords {
    /** The built-in categories, for checks that should ignore the optional words. */
    val CORE: List<String> by lazy { dev.sandeep.kanakku.data.DefaultCategories.list.map { it.name } }

    /**
     * Earlier entries win. The optional categories come first, so once you add one it takes its words from
     * the general category; when you don't have it, the general one still matches.
     */
    val map: Map<String, List<String>> = linkedMapOf(
        "Coffee & Snacks" to listOf("coffee", "tea", "chaya", "chai", "cafe", "starbucks", "bakery", "snack", "snacks", "juice", "ചായ"),
        "Drinks" to listOf("bar", "beer", "bevco", "beverages", "liquor", "whisky", "rum", "toddy", "kallu"),
        "Subscriptions" to listOf("netflix", "prime", "hotstar", "spotify", "youtube", "subscription", "icloud", "chatgpt"),
        "Mobile & Internet" to listOf("recharge", "mobile", "jio", "airtel", "bsnl", "wifi", "broadband", "internet"),
        "Insurance" to listOf("insurance", "lic", "policy"),
        "EMI & Loans" to listOf("emi", "loan"),
        "Investments" to listOf("sip", "mutual", "stocks", "zerodha", "groww", "chitty"),
        "Taxes & Fees" to listOf("tax", "gst", "challan", "fine", "penalty"),
        "Gifts & Donations" to listOf("gift", "gifts", "donation", "offering", "kanikka", "charity"),
        "Kids" to listOf("toys", "toy", "diaper", "diapers", "daycare", "creche"),
        "Pets" to listOf("pet", "dog", "vet", "petfood"),
        "Fitness" to listOf("gym", "yoga", "fitness", "cultfit"),
        "Personal care" to listOf("salon", "haircut", "barber", "parlour", "spa", "cosmetics", "nykaa"),
        "Clothing" to listOf("clothes", "dress", "shirt", "saree", "jeans", "myntra", "ajio"),
        "Electronics" to listOf("electronics", "laptop", "headphones", "earphones", "charger", "croma"),
        "Home & Repairs" to listOf("plumber", "electrician", "repair", "carpenter", "paint", "hardware"),
        "Domestic help" to listOf("housemaid", "housekeeping", "cleaning"),
        "Laundry" to listOf("laundry", "ironing", "dhobi", "drycleaning"),
        "Fuel" to listOf("petrol", "diesel", "fuel", "pump", "cng", "പെട്രോൾ", "ഡീസൽ"),
        "Transport" to listOf("auto", "bus", "uber", "ola", "rapido", "taxi", "cab", "metro", "train", "parking", "toll",
            "ticket", "ksrtc", "fastag", "flight", "trip", "travel", "makemytrip", "goibibo", "irctc", "redbus", "cleartrip",
            "ixigo", "airport", "ഓട്ടോ", "ബസ്"),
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
        "Education" to listOf("school", "college", "fees", "fee", "tuition", "course", "books", "book", "stationery", "exam"),
        "Income" to listOf("salary", "refund", "cashback", "interest", "dividend", "bonus", "ശമ്പളം"),
    )

    /** The first category whose words appear; with [available], only categories you have count. */
    fun match(tokens: List<String>, available: List<String>? = null): String? {
        for ((cat, words) in map) {
            if (available != null && available.none { it.equals(cat, true) }) continue
            for (w in words) {
            if (tokens.any { it == w || (w.length >= 4 && it.startsWith(w)) }) return cat
            }
        }
        return null
    }
}
