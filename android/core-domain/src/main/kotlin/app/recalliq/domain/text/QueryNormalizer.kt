package app.recalliq.domain.text

/**
 * Code-mixed and Indian-language questions → the English words the question parser already knows.
 * "naa pan card number enti" → "what my pan card number"; "current bill eppudu kattali" →
 * "when electricity bill due". Data-driven: one table of words in Latin letters and native script.
 * Words it does not know are kept (names, "chinnanna"); names in Telugu or Hindi script are spelled
 * in Latin letters so they match contacts saved in English.
 */
object QueryNormalizer {
    data class Normalized(
        val english: String,
        /** Share of native-script words the table covered; low means a translator or the model should help. */
        val nativeCoverage: Double,
        val mostlyNative: Boolean,
    ) {
        val changed get() = english.isNotBlank()
        val needsTranslation get() = mostlyNative && nativeCoverage < 0.6
    }

    /** English word → how it is said: Telugu, Hindi, Tamil, Kannada, Malayalam, Marathi, Bengali, Gujarati, in Latin letters and script. */
    private val LEXICON: Map<String, List<String>> = mapOf(
        "my" to listOf("naa", "na", "naadi", "naaku", "నా", "నాది", "నాకు", "mera", "meri", "mere", "मेरा", "मेरी", "मेरे", "en", "ennoda", "enoda", "என்", "என்னுடைய",
            "ನನ್ನ", "എന്റെ", "majha", "majhi", "माझा", "माझी", "माझे", "amar", "আমার", "maro", "mari", "મારો", "મારી", "મારું"),
        "what" to listOf("enti", "emiti", "yenti", "ఏంటి", "ఏమిటి", "ఏమి", "kya", "kyaa", "क्या", "enna", "என்ன", "enu", "yenu", "ಏನು", "enthu", "എന്ത്", "kaay", "काय", "কী", "কি", "shu", "શું"),
        "when" to listOf("eppudu", "yeppudu", "ఎప్పుడు", "kab", "कब", "eppo", "eppothu", "எப்போது", "yavaga", "ಯಾವಾಗ", "eppol", "എപ്പോൾ", "kevha", "केव्हा", "kokhon", "কখন", "kyare", "ક્યારે"),
        "where" to listOf("ekkada", "yekkada", "ఎక్కడ", "kahan", "kaha", "kahaan", "कहाँ", "कहां", "enga", "engae", "எங்கே", "elli", "ಎಲ್ಲಿ", "evide", "എവിടെ", "kuthe", "कुठे", "kothay", "কোথায়", "kya", "ક્યાં"),
        "who" to listOf("evaru", "yevaru", "ఎవరు", "kaun", "कौन", "yaar", "யார்", "yaaru", "ಯಾರು", "aaru", "ആര്"),
        "how much" to listOf("entha", "yentha", "ఎంత", "kitna", "kitni", "कितना", "कितनी", "evvalavu", "எவ்வளவு", "eshtu", "ಎಷ್ಟು"),
        "number" to listOf("nambar", "nambaru", "nembar", "నంబర్", "నెంబర్", "నంబరు", "नंबर", "नम्बर", "எண்", "நம்பர்", "ನಂಬರ್", "നമ്പർ", "নম্বর", "નંબર"),
        "phone" to listOf("phonu", "fone", "ఫోన్", "फोन", "फ़ोन", "போன்", "ஃபோன்", "ಫೋನ್", "ഫോൺ", "ফোন", "ફોન"),
        "mobile" to listOf("మొబైల్", "मोबाइल", "மொபைல்", "ಮೊಬೈಲ್"),
        "card" to listOf("kaard", "kardu", "కార్డ్", "కార్డు", "कार्ड", "கார்டு", "ಕಾರ್ಡ್", "കാർഡ്", "কার্ড", "કાર્ડ"),
        "pan" to listOf("పాన్", "पैन", "पेन", "பான்", "ಪ್ಯಾನ್", "പാൻ"),
        "aadhaar" to listOf("aadhar", "adhar", "adhaar", "aadar", "ఆధార్", "ఆధారు", "आधार", "ஆதார்", "ಆಧಾರ್", "ആധാർ", "আধার", "આધાર"),
        "bill" to listOf("billu", "బిల్లు", "బిల్", "बिल", "பில்", "ಬಿಲ್", "ബിൽ"),
        "electricity" to listOf("karent", "karentu", "కరెంట్", "కరెంటు", "bijli", "बिजली", "minsaram", "மின்சாரம்", "vidyut", "ವಿದ್ಯುತ್", "current"),
        "due" to listOf("kattali", "kattaali", "kattalI", "కట్టాలి", "bharna", "bharni", "भरना", "भरनी", "kattanum", "கட்டணும்", "kattabeku", "ಕಟ್ಟಬೇಕು"),
        "date" to listOf("tedi", "thedi", "తేదీ", "tareekh", "tarikh", "तारीख", "தேதி", "ದಿನಾಂಕ"),
        "birthday" to listOf("పుట్టినరోజు", "janamdin", "जन्मदिन", "பிறந்தநாள்", "ಹುಟ್ಟುಹಬ್ಬ"),
        "address" to listOf("chirunama", "చిరునామా", "pata", "पता", "முகவரி", "ವಿಳಾಸ"),
        "insurance" to listOf("bheema", "bima", "భీమా", "बीमा", "காப்பீடு", "ವಿಮೆ"),
        "policy" to listOf("పాలసీ", "पॉलिसी"),
        "ticket" to listOf("tikket", "టికెట్", "టిక్కెట్", "टिकट", "டிக்கெட்", "ಟಿಕೆಟ್"),
        "flight" to listOf("ఫ్లైట్", "फ्लाइट", "விமானம்"),
        "train" to listOf("రైలు", "ट्रेन", "रेल", "ரயில்"),
        "offers" to listOf("offerlu", "ఆఫర్లు", "ఆఫర్", "ऑफर", "ஆஃபர்"),
        "coupon" to listOf("కూపన్", "कूपन", "கூப்பன்"),
        "password" to listOf("పాస్వర్డ్", "పాస్‌వర్డ్", "पासवर्ड"),
        "voter" to listOf("ఓటర్", "वोटर", "வாக்காளர்"),
        "ration" to listOf("రేషన్", "राशन", "ரேஷன்"),
        "passport" to listOf("పాస్‌పోర్ట్", "పాస్పోర్ట్", "पासपोर्ट"),
        "licence" to listOf("లైసెన్స్", "लाइसेंस"),
        "photo" to listOf("ఫోటో", "फोटो", "போட்டோ"),
        "last" to listOf("chivari", "చివరి", "aakhri", "आखिरी"),
        "wife" to listOf("bharya", "bhaarya", "aavida", "pellam", "భార్య", "ఆవిడ", "పెళ్ళాం", "patni", "biwi", "bivi", "पत्नी", "बीवी", "manaivi", "மனைவி", "hendati", "ಹೆಂಡತಿ", "bharya", "ഭാര്യ"),
        "husband" to listOf("bharta", "aayana", "mogudu", "భర్త", "ఆయన", "మొగుడు", "pati", "पति", "kanavar", "கணவர்", "ganda", "ಗಂಡ"),
        "brother" to listOf("annayya", "tammudu", "thammudu", "అన్న", "అన్నయ్య", "తమ్ముడు", "bhai", "bhaiya", "भाई", "भैया", "annan", "thambi", "அண்ணன்", "தம்பி", "ಅಣ್ಣ", "ತಮ್ಮ"),
        "sister" to listOf("akka", "chelli", "chellelu", "అక్క", "చెల్లి", "చెల్లెలు", "behen", "didi", "बहन", "दीदी", "akkaa", "thangai", "அக்கா", "தங்கை", "ಅಕ್ಕ", "ತಂಗಿ"),
        "father" to listOf("naanna", "నాన్న", "నాన్నగారు", "papa", "pitaji", "पिता", "पापा", "appa", "அப்பா", "ಅಪ್ಪ", "അച്ഛൻ", "बाबा"),
        "mother" to listOf("అమ్మ", "maa", "mummy", "माँ", "मां", "मम्मी", "அம்மா", "ಅಮ್ಮ", "അമ്മ", "आई"),
        "son" to listOf("koduku", "కొడుకు", "beta", "बेटा", "magan", "மகன்", "maga", "ಮಗ"),
        "daughter" to listOf("kuthuru", "కూతురు", "beti", "बेटी", "magal", "மகள்", "magalu", "ಮಗಳು"),
    )

    /** Little words that carry no meaning for search: "hai", "undi", "cheppu", "ka", "lo". */
    private val FILLERS = setOf(
        "hai", "he", "hain", "है", "हैं", "undi", "ఉంది", "unnayi", "ఉన్నాయి", "cheppu", "చెప్పు", "chupinchu", "చూపించు", "batao", "bataiye", "बताओ", "बताइए",
        "dikhao", "दिखाओ", "sollu", "சொல்லு", "kaattu", "ಹೇಳು", "ka", "ki", "ke", "का", "की", "के", "yokka", "యొక్క", "gari", "గారి", "ది", "lo", "లో", "mein", "में",
        "oda", "ooda", "ಅವರ", "plz", "pls", "please", "koncham", "కొంచెం", "zara", "ज़रा", "ra", "ri", "andi", "అండి", "ji", "जी", "ఏ", "e", "aa", "ఆ",
    )

    /** Phrases first, so "current bill" is the electricity bill and "pay cheyyali" is a due date. */
    private val PHRASES = listOf(
        Regex("""(?i)\b(?:current|karent|karentu|కరెంట్|కరెంటు)\s+(bill|billu|బిల్లు|బిల్)""") to "electricity bill",
        Regex("""(?i)\b(?:pay|katti|kattu)\s*(?:cheyyali|cheyali|cheyyaali|cheyyalsina|karna|karni|pannanum)\b""") to "due",
        Regex("""(?i)\bputtina\s*roju\b|పుట్టిన\s*రోజు""") to "birthday",
        Regex("""(?i)\blast\s*date\b|ఆఖరి\s*తేదీ""") to "due date",
        Regex("""(?i)\bfone\s*nambar\b""") to "phone number",
    )

    private val LOOKUP: Map<String, String> = buildMap {
        LEXICON.forEach { (english, words) -> words.forEach { put(it.lowercase(), english) } }
    }
    private val QUESTION_WORDS = setOf("what", "when", "where", "who", "how much")
    private val TOKEN = Regex("""[\p{L}\p{M}\p{N}'’+@.\-]+""")

    fun isNative(token: String) = token.any { it.code in 0x0900..0x0DFF }

    fun normalize(question: String): Normalized {
        var q = question
        PHRASES.forEach { (re, english) -> q = q.replace(re, english) }
        var native = 0
        var covered = 0
        var latin = 0
        val asks = mutableListOf<String>()
        val rest = mutableListOf<String>()
        for (m in TOKEN.findAll(q)) {
            val raw = m.value.trim('.', '-', '\'', '’')
            if (raw.isEmpty()) continue
            val word = raw.lowercase()
            val nat = isNative(raw)
            if (nat) native++ else latin++
            val english = LOOKUP[word] ?: LOOKUP[stripSuffix(word)]
            when {
                english != null -> { if (nat) covered++; if (english in QUESTION_WORDS) asks += english else rest += english }
                word in FILLERS -> if (nat) covered++
                nat -> rest += Transliterate.toLatin(raw)
                else -> rest += raw
            }
        }
        val english = (asks.distinct() + rest).joinToString(" ").replace(Regex("""\b(\w+)( \1\b)+"""), "$1")
        val total = native + latin
        return Normalized(
            english = english.takeIf { it.lowercase() != question.trim().lowercase() }.orEmpty(),
            nativeCoverage = if (native == 0) 1.0 else covered.toDouble() / native,
            mostlyNative = total > 0 && native * 2 > total,
        )
    }

    /** Case endings on a word the table knows: "billu" is in it, "billuki" is "bill" + "ki". */
    private fun stripSuffix(word: String): String {
        for (s in SUFFIXES) if (word.length > s.length + 2 && word.endsWith(s)) return word.dropLast(s.length)
        return word
    }
    private val SUFFIXES = listOf("ki", "ku", "lo", "ni", "nu", "di", "ka", "ke", "ది", "కి", "కు", "లో", "ని", "ను", "का", "की", "के", "को", "ఎంత")
}
