package com.garidoctor.core.template

/**
 * Gatekeeper for models people type in themselves ("My model isn't listed").
 *
 * A typed model stays on the owner's phone and is offered to the shared catalogue for review, so it
 * must look like a real vehicle model before it is accepted at all: a vehicle maker that builds this
 * kind of vehicle, and a model name with no links, phone numbers, emoji, swearing, keyboard mashing
 * or obvious non-vehicle words. Human review catches the rest before anything reaches other users.
 */
object ModelGuard {

    enum class Problem {
        BRAND_EMPTY,
        /** Not a vehicle maker we know. */
        BRAND_UNKNOWN,
        /** A real maker, but not of this kind of vehicle (Tesla motorcycle, Yamaha car). */
        BRAND_WRONG_TYPE,
        MODEL_EMPTY,
        TOO_LONG,
        /** Emoji or symbols that never appear in model names. */
        BAD_CHARACTERS,
        /** URL, email address, @handle or phone number. */
        CONTACT_OR_LINK,
        /** Swearing or abuse. */
        OFFENSIVE,
        /** Placeholder text, keyboard mashing, a sentence, or something that isn't a vehicle. */
        NOT_A_MODEL,
    }

    /** [brand] is the catalogue spelling of the brand ("mercedes" → "Mercedes-Benz"), [model] the tidied model name. */
    data class Verdict(val problem: Problem?, val brand: String, val model: String) {
        val ok: Boolean get() = problem == null
    }

    /** Vehicle families that share makers. */
    enum class Group { CAR, MOTO, HEAVY, THREE_WHEEL }

    fun groupOf(templateId: String): Group = when (templateId) {
        "motorcycle", "scooter", "e_scooter" -> Group.MOTO
        "truck", "bus" -> Group.HEAVY
        "cng_auto", "easy_bike" -> Group.THREE_WHEEL
        else -> Group.CAR // car, suv, pickup, microbus, other
    }

    const val MAX_BRAND = 30
    const val MAX_MODEL = 40

    /**
     * Check a typed brand + model for [templateId]. [catalogue] is every template, so brands already in
     * the catalogue count as known for their own family.
     */
    fun check(templateId: String, brand: String, model: String, catalogue: Collection<VehicleTemplate>): Verdict {
        val b = tidy(brand)
        var m = tidy(model)
        if (b.isEmpty()) return Verdict(Problem.BRAND_EMPTY, b, m)

        val group = groupOf(templateId)
        val known = brandsByGroup(catalogue)
        val canonical = known[group]?.get(key(b))
        if (canonical == null) {
            val elsewhere = known.any { (g, names) -> g != group && key(b) in names }
            return Verdict(if (elsewhere) Problem.BRAND_WRONG_TYPE else Problem.BRAND_UNKNOWN, b, m)
        }

        // "Toyota Corolla" typed into the model box: drop the repeated brand.
        canonical.split(" / ").plus(b).firstOrNull { m.startsWith("$it ", ignoreCase = true) }?.let { m = m.drop(it.length).trim() }
        return Verdict(modelProblem(m, canonical), canonical, m)
    }

    private fun modelProblem(m: String, brand: String): Problem? {
        if (m.isEmpty()) return Problem.MODEL_EMPTY
        if (m.length > MAX_MODEL) return Problem.TOO_LONG
        val lower = m.lowercase()
        if (LINK.containsMatchIn(lower) || PHONE.containsMatchIn(m)) return Problem.CONTACT_OR_LINK
        if (m.any { !(it.isLetterOrDigit() || it in ALLOWED_SYMBOLS) }) return Problem.BAD_CHARACTERS
        val words = lower.split(' ', '-', '–', '/', '.', '(', ')', '+', '&', '\'', ',').filter { it.isNotEmpty() }
        if (words.any { w -> w in OFFENSIVE_WORDS || OFFENSIVE_INSIDE.any { w.contains(it) } }) return Problem.OFFENSIVE
        if (words.isEmpty() || m.none { it.isLetterOrDigit() }) return Problem.NOT_A_MODEL
        if (m.split(' ').count { w -> w.any { it.isLetterOrDigit() } } > 6) return Problem.NOT_A_MODEL
        if (key(m) == key(brand)) return Problem.NOT_A_MODEL
        if (lower in PLACEHOLDERS || key(m) in PLACEHOLDERS) return Problem.NOT_A_MODEL
        if (words.any { it in SENTENCE_WORDS || it in NOT_VEHICLES }) return Problem.NOT_A_MODEL
        if (REPEAT.containsMatchIn(lower)) return Problem.NOT_A_MODEL
        if (MASH_ROWS.any { key(m).contains(it) }) return Problem.NOT_A_MODEL
        // Five or more letters in a row with no vowel ("xkcdq", "hjklm"): mashing, not a name.
        if (words.any { w -> w.length >= 5 && w.all { it.isLetter() } && w.none { it in "aeiouyäöüéèêáàíóúåøæ" } }) return Problem.NOT_A_MODEL
        return null
    }

    /** Collapse whitespace and trim. */
    fun tidy(s: String): String = s.trim().replace(WHITESPACE, " ")

    /** Comparison key: lower-case letters and digits only, accents folded ("Škoda" == "skoda"). */
    fun key(s: String): String = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
        .filter { it.isLetterOrDigit() && Character.getType(it) != Character.NON_SPACING_MARK.toInt() }

    /** Every brand we know, per family, keyed by [key], valued by display spelling. */
    fun brandsByGroup(catalogue: Collection<VehicleTemplate>): Map<Group, Map<String, String>> {
        val out = Group.entries.associateWith { LinkedHashMap<String, String>() }
        BRANDS.forEach { (g, names) -> names.forEach { out.getValue(g).putIfAbsent(key(it), it) } }
        catalogue.forEach { t ->
            val g = groupOf(t.id)
            t.models.map { it.brand }.filter { it != "Generic" }.forEach { full ->
                out.getValue(g).putIfAbsent(key(full), full)
                // "Opel / Vauxhall" also matches "Opel" and "Vauxhall".
                full.split(" / ").forEach { part -> out.getValue(g).putIfAbsent(key(part), part.trim()) }
            }
        }
        ALIASES.forEach { (alias, real) -> out.values.forEach { map -> map[key(real)]?.let { map.putIfAbsent(key(alias), it) } } }
        return out
    }

    /** Brands for the picker on [templateId]: catalogue spellings, alphabetical. */
    fun suggestions(templateId: String, catalogue: Collection<VehicleTemplate>): List<String> =
        brandsByGroup(catalogue).getValue(groupOf(templateId)).values.distinct().sortedBy { key(it) }

    private val WHITESPACE = Regex("\\s+")
    private const val ALLOWED_SYMBOLS = " -–./+&()',"
    private val LINK = Regex("https?:|www\\.|\\.(com|net|org|io|xyz|bd|in|ru|info|biz|co)\\b|@")
    private val PHONE = Regex("(\\d[\\s.-]?){9,}")
    private val REPEAT = Regex("([a-z])\\1{3,}")
    private val MASH_ROWS = listOf("qwert", "werty", "asdfg", "sdfgh", "zxcvb", "xcvbn", "hjkl", "uiop", "1234567")

    private val PLACEHOLDERS = setOf(
        "test", "testing", "test123", "abc", "abcd", "xyz", "asdf", "qwerty", "unknown", "none", "na", "n/a", "nil", "null",
        "nothing", "idk", "dontknow", "notsure", "other", "others", "any", "anything", "something", "model", "mymodel",
        "car", "mycar", "bike", "mybike", "vehicle", "myvehicle", "truck", "bus", "scooter", "auto", "new", "old",
        "hello", "hi", "hey", "lol", "fake", "sample", "demo", "example", "default", "xx", "xxx", "aaa", "ok",
    )
    private val SENTENCE_WORDS = setOf("my", "me", "you", "your", "please", "pls", "plz", "why", "how", "what", "this", "that", "dont", "don't", "cant", "can't", "not")
    /** Things people type that are plainly not vehicles. */
    private val NOT_VEHICLES = setOf(
        "apple", "iphone", "ipad", "android", "samsung", "galaxy", "pixel", "xiaomi", "redmi", "oppo", "vivo", "realme", "laptop", "computer",
        "phone", "mobile", "tv", "fridge", "pizza", "burger", "food", "girlfriend", "boyfriend", "wife", "husband", "sex", "porn",
        "bitcoin", "crypto", "casino", "bet", "loan", "free", "download", "subscribe", "whatsapp", "telegram", "facebook", "instagram",
    )
    private val OFFENSIVE_WORDS = setOf(
        "fuck", "fucking", "shit", "bitch", "bastard", "asshole", "dick", "cock", "pussy", "cunt", "slut", "whore", "nigger", "nigga",
        "faggot", "retard", "motherfucker", "wanker", "bollocks", "porn", "rape", "nazi", "hitler",
        "chod", "choda", "magi", "khanki", "bal", "baal", "harami", "madarchod", "bhenchod", "chutiya", "gandu",
    )

    /** Matched inside longer words too ("bullshitmobile"); none of these occur in real model names. */
    private val OFFENSIVE_INSIDE = listOf("fuck", "shit", "cunt", "bitch", "nigg", "fagg", "whore", "porn", "asshole", "motherf", "chutiya", "khanki")

    private val ALIASES = mapOf(
        "VW" to "Volkswagen", "Mercedes" to "Mercedes-Benz", "Benz" to "Mercedes-Benz", "Merc" to "Mercedes-Benz", "Chevy" to "Chevrolet",
        "Land Rover" to "Land Rover", "Harley" to "Harley-Davidson", "Enfield" to "Royal Enfield", "SsangYong" to "KGM / SsangYong",
        "Skoda" to "Škoda", "Citroen" to "Citroën", "Vauxhall" to "Opel / Vauxhall", "Great Wall" to "GWM",
    )

    /** Makers beyond the bundled catalogue, so less common but real brands can be added too. */
    private val BRANDS: Map<Group, List<String>> = mapOf(
        Group.CAR to listOf(
            "Acura", "Alfa Romeo", "Aston Martin", "Audi", "Bentley", "BMW", "Bugatti", "Buick", "BYD", "Cadillac", "Changan", "Chery",
            "Chevrolet", "Chrysler", "Citroën", "Cupra", "Dacia", "Daewoo", "Daihatsu", "Datsun", "DFSK", "Dodge", "Dongfeng", "DS",
            "Ferrari", "Fiat", "Fisker", "Ford", "Foton", "GAC", "Geely", "Genesis", "GMC", "GWM", "Haval", "Holden", "Honda", "Hongqi",
            "Hummer", "Hyundai", "Infiniti", "Isuzu", "JAC", "Jaecoo", "Jaguar", "Jeep", "Jetour", "Kia", "KGM", "Lada", "Lamborghini",
            "Lancia", "Land Rover", "Leapmotor", "Lexus", "Li Auto", "Lincoln", "Lotus", "Lucid", "Lynk & Co", "Mahindra", "Maruti Suzuki",
            "Maserati", "Maxus", "Maybach", "Mazda", "McLaren", "Mercedes-Benz", "MG", "Mini", "Mitsubishi", "NIO", "Nissan", "Omoda",
            "Opel", "Perodua", "Peugeot", "Polestar", "Pontiac", "Porsche", "Proton", "Ram", "Renault", "Rivian", "Rolls-Royce", "Saab",
            "SEAT", "Škoda", "Smart", "SsangYong", "Subaru", "Suzuki", "Tank", "Tata", "Tesla", "Toyota", "Vauxhall", "VinFast",
            "Volkswagen", "Volvo", "Wuling", "Xpeng", "Zeekr", "Aion", "Deepal", "Avatr", "Denza", "Exeed", "Baojun", "Hino", "Kaiyi",
            "Skywell", "Togg", "Alpine", "Abarth", "Scion", "Saturn", "Mercury", "Oldsmobile", "Plymouth", "Hindustan", "Premier",
        ),
        Group.MOTO to listOf(
            "Aprilia", "Ather", "Bajaj", "Benelli", "Beta", "BMW", "Brixton", "CFMoto", "Ducati", "Gas Gas", "GPX", "Harley-Davidson",
            "Hero", "Honda", "Husqvarna", "Hyosung", "Indian", "Jawa", "Kawasaki", "Keeway", "KTM", "Kymco", "Lifan", "Mahindra",
            "Moto Guzzi", "Moto Morini", "MV Agusta", "Niu", "Okinawa", "Ola", "Piaggio", "Revolt", "Royal Enfield", "Runner", "SYM",
            "Segway", "Sherco", "Suzuki", "Super Soco", "Triumph", "TVS", "UM", "Vespa", "Yadea", "Yamaha", "Zero", "Zontes", "Haojue",
            "Loncin", "Zongshen", "QJ Motor", "Voge", "Benling", "Ampere", "Simple", "Tailg", "Aima", "Xiaomi", "Gogoro", "Peugeot",
            "Walton", "Hunter", "Lexmoto", "Daelim", "Bimota", "Cagiva", "Buell", "Can-Am", "Sur-Ron", "Energica", "LiveWire",
        ),
        Group.HEAVY to listOf(
            "Ashok Leyland", "BharatBenz", "DAF", "Dongfeng", "Eicher", "FAW", "Foton", "Freightliner", "Hino", "Hyundai", "International",
            "Isuzu", "Iveco", "JAC", "Kenworth", "MAN", "Mack", "Mahindra", "Mercedes-Benz", "Mitsubishi", "Mitsubishi Fuso", "Fuso",
            "Peterbilt", "Renault Trucks", "Scania", "Shacman", "Sinotruk", "Tata", "Toyota", "UD Trucks", "Volvo", "Western Star",
            "Yutong", "King Long", "Higer", "Golden Dragon", "Zhongtong", "BYD", "Marcopolo", "Irizar", "Setra", "Neoplan", "Force",
        ),
        Group.THREE_WHEEL to listOf(
            "Bajaj", "Piaggio", "TVS", "Mahindra", "Atul", "Lohia", "Kinetic", "Euler", "Montra", "Force", "Scooty", "Saera", "Yatri",
            "Mayuri", "Hero Electric", "Runner", "Walton", "Generic",
        ),
    )
}
