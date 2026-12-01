package dev.sandeep.kanakku.data

/**
 * Banks for the account picker. Kerala banks come first, then the scheduled commercial,
 * small finance and payments banks in India (from the RBI lists of banks).
 * Urban and service co-operative banks are too many to list: use "Other" and type the name.
 */
object Banks {
    val kerala = listOf(
        "Federal Bank",
        "South Indian Bank",
        "CSB Bank",
        "Dhanlaxmi Bank",
        "ESAF Small Finance Bank",
        "Kerala Bank (Kerala State Co-operative Bank)",
        "Kerala Gramin Bank",
    )

    val publicSector = listOf(
        "State Bank of India", "Bank of Baroda", "Bank of India", "Bank of Maharashtra", "Canara Bank",
        "Central Bank of India", "Indian Bank", "Indian Overseas Bank", "Punjab & Sind Bank", "Punjab National Bank",
        "UCO Bank", "Union Bank of India", "IDBI Bank",
    )

    val privateSector = listOf(
        "HDFC Bank", "ICICI Bank", "Axis Bank", "Kotak Mahindra Bank", "IndusInd Bank", "Yes Bank", "IDFC First Bank",
        "Bandhan Bank", "RBL Bank", "City Union Bank", "DCB Bank", "Jammu & Kashmir Bank", "Karnataka Bank",
        "Karur Vysya Bank", "Nainital Bank", "Tamilnad Mercantile Bank",
    )

    val smallFinance = listOf(
        "AU Small Finance Bank", "Capital Small Finance Bank", "Equitas Small Finance Bank", "Jana Small Finance Bank",
        "Shivalik Small Finance Bank", "Suryoday Small Finance Bank",
        "Ujjivan Small Finance Bank", "Unity Small Finance Bank", "Utkarsh Small Finance Bank", "Slice Small Finance Bank",
    )

    val payments = listOf(
        "Airtel Payments Bank", "Fino Payments Bank", "India Post Payments Bank", "Jio Payments Bank", "NSDL Payments Bank",
    )

    val foreign = listOf("Standard Chartered Bank", "HSBC", "DBS Bank India", "Deutsche Bank", "Citibank")

    const val OTHER = "Other (type a name)"

    val all: List<String> = kerala + publicSector + privateSector + smallFinance + payments + foreign

    /** Short names people say or banks write in SMS, mapped to the full name. */
    private val aliases = linkedMapOf(
        "kerala gramin" to "Kerala Gramin Bank", "kerala bank" to "Kerala Bank (Kerala State Co-operative Bank)",
        "keralabank" to "Kerala Bank (Kerala State Co-operative Bank)", "south indian" to "South Indian Bank",
        "sib" to "South Indian Bank", "federal" to "Federal Bank", "fedbank" to "Federal Bank", "csb" to "CSB Bank",
        "dhanlaxmi" to "Dhanlaxmi Bank", "esaf" to "ESAF Small Finance Bank", "sbi" to "State Bank of India",
        "state bank" to "State Bank of India", "hdfc" to "HDFC Bank", "icici" to "ICICI Bank", "axis" to "Axis Bank",
        "kotak" to "Kotak Mahindra Bank", "canara" to "Canara Bank", "indusind" to "IndusInd Bank",
        "idfc" to "IDFC First Bank", "yes bank" to "Yes Bank", "pnb" to "Punjab National Bank",
        "union bank" to "Union Bank of India", "bank of baroda" to "Bank of Baroda", "bob" to "Bank of Baroda",
        "bank of india" to "Bank of India", "indian overseas" to "Indian Overseas Bank", "iob" to "Indian Overseas Bank",
        "indian bank" to "Indian Bank", "idbi" to "IDBI Bank", "au bank" to "AU Small Finance Bank",
        "equitas" to "Equitas Small Finance Bank", "ujjivan" to "Ujjivan Small Finance Bank", "rbl" to "RBL Bank",
        "bandhan" to "Bandhan Bank", "airtel payments" to "Airtel Payments Bank", "ippb" to "India Post Payments Bank",
        "karnataka bank" to "Karnataka Bank", "karur vysya" to "Karur Vysya Bank", "kvb" to "Karur Vysya Bank",
        "city union" to "City Union Bank", "standard chartered" to "Standard Chartered Bank", "hsbc" to "HSBC",
        "central bank" to "Central Bank of India", "uco" to "UCO Bank",
    )

    /** Finds a bank named in lower-case text. Longest alias first so "kerala gramin" beats "kerala bank". */
    fun detect(lowerText: String): String? {
        for ((alias, bank) in aliases.entries.sortedByDescending { it.key.length }) {
            if (Regex("""(?<![a-z])${Regex.escape(alias)}(?![a-z])""").containsMatchIn(lowerText)) return bank
        }
        all.firstOrNull { lowerText.contains(it.lowercase()) }?.let { return it }
        return null
    }

    /** Words people might say for a bank, used by the offline voice parser. */
    fun spokenAliases(bank: String): List<String> =
        listOf(bank.lowercase(), bank.lowercase().removeSuffix(" bank")) + aliases.filterValues { it == bank }.keys
}
