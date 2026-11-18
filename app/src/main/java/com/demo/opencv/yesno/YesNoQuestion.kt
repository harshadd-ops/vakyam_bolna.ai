package com.demo.opencv.yesno

/**
 * Pure: does a sentence said or typed to the patient ask for a yes or a no?
 *
 * The speech recogniser returns lower-case words without a question mark, in English or in Hindi
 * written in English letters, so this goes by how the sentence is built: an English question that
 * opens with a helping verb ("are you…", "do you…"), or a Hindi one that opens or closes with
 * "kya" or closes with "na". A question word or a choice between two things means a longer answer.
 */
object YesNoQuestion {

    private val englishOpeners = setOf(
        "is", "are", "am", "was", "were", "do", "does", "did", "can", "could", "will", "would", "should", "shall",
        "have", "has", "had", "may", "might", "must",
        "isn't", "aren't", "wasn't", "weren't", "don't", "doesn't", "didn't", "can't", "couldn't", "won't",
        "wouldn't", "shouldn't", "haven't", "hasn't", "hadn't",
    )
    private val questionWords = setOf(
        "what", "when", "where", "who", "whom", "whose", "why", "which", "how",
        "kaun", "kab", "kahan", "kaha", "kaise", "kaisa", "kaisi", "kyun", "kyon", "kyu", "kitna", "kitne", "kitni",
        "kaunsa", "kaunsi", "konsa", "konsi", "kisko", "kise", "kis", "kidhar",
    )
    /** After an opening "kya" these make it "what …" ("kya chahiye", "kya hua"), not a yes/no question. */
    private val afterKyaMeaningWhat = setOf(
        "chahiye", "hua", "hai", "ho", "tha", "kar", "kiya", "karna", "karu", "karun", "karoge", "karenge",
        "khana", "khaoge", "khayenge", "khaya", "khayi", "khaye", "peena", "piyoge", "piya", "peeya", "lena", "loge",
        "liya", "li", "diya", "bana", "banaya", "dekhna", "dekhoge", "dekha", "suna", "bol", "bola",
        "kaha", "baat", "laun", "lau", "du", "dun", "doon", "haal", "naam", "kaam", "problem", "takleef", "dard", "dikkat",
    )

    @JvmStatic
    fun hasOpenQuestionWordOrChoice(sentence: String?): Boolean {
        val words = tokenize(sentence)
        if (words.isEmpty()) return false
        if (hasChoice(words, "or", setOf("not")) || hasChoice(words, "ya", setOf("nahi", "nahin"))) {
            return true
        }
        if (words.any { it in questionWords }) return true
        if (words.size >= 3 && "kya" in words.subList(1, words.lastIndex)) {
            return true
        }
        for (i in 0 until words.lastIndex) {
            if (words[i] == "kya" && words[i + 1] in afterKyaMeaningWhat) {
                return true
            }
        }
        return false
    }

    @JvmStatic
    fun isLiveYesNo(sentence: String?, questionType: String?): Boolean {
        val raw = sentence?.trim().orEmpty()
        if (raw.isEmpty()) return false
        val words = tokenize(raw)
        val hasDevanagari = raw.any { it in '\u0900'..'\u097F' }
        if (!hasDevanagari && words.size < 2) return false
        if (hasOpenQuestionWordOrChoice(raw)) return false

        val normalizedType = questionType?.trim()?.lowercase().orEmpty()
        if (normalizedType == "yes_no" || normalizedType == "yesno" || normalizedType == "yes/no") {
            return true
        }
        if (isYesNo(raw)) return true

        // Catch Devanagari / Hinglish offer questions (e.g. "paani chahiye?", "क्या पानी चाहिए?")
        if (raw.contains("क्या") && !raw.contains("क्या चाहिए") && !raw.contains("क्या हुआ")) return true
        if (raw.contains("चाहिए") && !raw.contains("क्या चाहिए")) return true
        val offerEndings = setOf("chahiye", "piyoge", "khaoge", "doge", "loge", "karoge", "theek")
        return words.size >= 2 && words.last() in offerEndings
    }

    @JvmStatic
    fun isYesNo(sentence: String?): Boolean {
        val words = tokenize(sentence)
        if (words.size < 2) return false

        val asksToChoose = hasChoice(words, "or", setOf("not")) || hasChoice(words, "ya", setOf("nahi", "nahin"))
        if (asksToChoose) return false

        val first = words.first()
        val last = words.last()
        val rest = words.drop(1)
        return when {
            first in englishOpeners -> rest.none { it in questionWords }
            first == "kya" -> words[1] !in afterKyaMeaningWhat && rest.none { it in questionWords || it == "kya" }
            last == "kya" || last == "na" -> words.dropLast(1).none { it in questionWords || it == "kya" }
            else -> false
        }
    }

    private val hinglishIndicators = setOf(
        "kya", "na", "hai", "hain", "ho", "tha", "thi", "the", "khana", "khaana", "khaya", "khayi", "khaye",
        "paani", "pani", "piya", "peeya", "peena", "pina", "chai", "doodh", "dawa", "dawai", "dawayi", "goli",
        "dard", "takleef", "taklif", "theek", "tabiyat", "aaram", "neend", "soye", "soya", "soyi", "bhook", "bhookh",
        "aap", "aapko", "aapne", "tum", "tumhe", "tumne", "mujhe", "chahiye", "band", "chalu", "kar", "doon", "du",
        "laun", "thanda", "garam", "kambal", "pankha", "batti"
    )

    /**
     * Builds a complete, natural first-person sentence answering a Yes/No [question] instead of a bare "Yes" or "No".
     */
    @JvmStatic
    fun buildContextualReply(question: String?, yes: Boolean): String {
        val words = tokenize(question)
        val wordSet = words.toSet()
        val isHinglish = words.isEmpty() || words.any { it in hinglishIndicators }

        if (isHinglish) {
            if (wordSet.any { it in setOf("khana", "khaana", "khaya", "khayi", "khaye", "nashta", "roti", "chawal", "dal") }) {
                val past = wordSet.any { it in setOf("khaya", "khayi", "khaye", "liya", "li") }
                return if (past) {
                    if (yes) "Haan, maine khana kha liya hai." else "Nahi, maine abhi khana nahi khaya hai."
                } else {
                    if (yes) "Haan, mujhe khana chahiye." else "Nahi, mujhe abhi khana nahi chahiye."
                }
            }
            if (wordSet.any { it in setOf("bhook", "bhookh", "bhuk") }) {
                return if (yes) "Haan, mujhe bhookh lagi hai." else "Nahi, mujhe abhi bhookh nahi lagi hai."
            }
            if (wordSet.any { it in setOf("dawa", "dawai", "dawayi", "goli", "medicine", "tablet") }) {
                val past = wordSet.any { it in setOf("li", "liya", "le", "khaya", "khayi", "kha") }
                return if (past) {
                    if (yes) "Haan, maine dawai le li hai." else "Nahi, maine abhi dawai nahi li hai."
                } else {
                    if (yes) "Haan, mujhe dawai chahiye." else "Nahi, mujhe abhi dawai nahi chahiye."
                }
            }
            if (wordSet.any { it in setOf("paani", "pani", "chai", "doodh", "coffee", "juice", "piya", "peeya", "peena", "pina", "pyaas", "pyas") }) {
                val drink = when {
                    "chai" in wordSet -> "chai"
                    "doodh" in wordSet -> "doodh"
                    "coffee" in wordSet -> "coffee"
                    "juice" in wordSet -> "juice"
                    else -> "paani"
                }
                val mod = when {
                    "thanda" in wordSet -> "thanda "
                    "garam" in wordSet -> "garam "
                    else -> ""
                }
                val past = wordSet.any { it in setOf("piya", "peeya", "piyi", "liya", "pi") }
                return if (past) {
                    if (yes) "Haan, maine $mod$drink pi liya hai." else "Nahi, maine abhi $mod$drink nahi piya hai."
                } else {
                    if (yes) "Haan, mujhe $mod$drink chahiye." else "Nahi, mujhe abhi $mod$drink nahi chahiye."
                }
            }
            if (wordSet.any { it in setOf("dard", "takleef", "taklif", "chot") }) {
                return if (yes) "Haan, mujhe dard ho raha hai." else "Nahi, mujhe dard nahi ho raha hai."
            }
            if (wordSet.any { it in setOf("theek", "tabiyat", "tabiyet", "aaram", "accha", "behtar") }) {
                return if (yes) "Haan, main ab theek hoon." else "Nahi, mujhe theek nahi lag raha hai."
            }
            if (wordSet.any { it in setOf("neend", "sona", "soye", "soya", "soyi", "thaka", "thakan") }) {
                val past = wordSet.any { it in setOf("aayi", "soye", "soya", "soyi") }
                return if (past) {
                    if (yes) "Haan, mujhe acchi neend aayi." else "Nahi, mujhe abhi neend nahi aayi."
                } else {
                    if (yes) "Haan, mujhe aaram karna hai." else "Nahi, mujhe abhi sona nahi hai."
                }
            }
            if (wordSet.any { it in setOf("band", "off") }) {
                return if (yes) "Haan, kripya band kar dijiye." else "Nahi, abhi band mat kijiye."
            }
            if (wordSet.any { it in setOf("chalu", "on") }) {
                return if (yes) "Haan, kripya chalu kar dijiye." else "Nahi, abhi chalu mat kijiye."
            }
            return if (yes) "Haan, bilkul." else "Nahi, abhi nahi."
        } else {
            if (wordSet.any { it in setOf("eat", "eaten", "food", "hungry", "breakfast", "lunch", "dinner", "meal") }) {
                val past = wordSet.any { it in setOf("have", "did", "eaten", "had") }
                return if (past) {
                    if (yes) "Yes, I have eaten." else "No, I have not eaten yet."
                } else {
                    if (yes) "Yes, I would like something to eat." else "No, I do not want to eat right now."
                }
            }
            if (wordSet.any { it in setOf("medicine", "pill", "tablet", "dose") }) {
                val past = wordSet.any { it in setOf("did", "have", "taken", "took") }
                return if (past) {
                    if (yes) "Yes, I took my medicine." else "No, I have not taken my medicine yet."
                } else {
                    if (yes) "Yes, I need my medicine." else "No, I do not need medicine right now."
                }
            }
            if (wordSet.any { it in setOf("water", "drink", "thirsty", "tea", "coffee", "milk", "juice") }) {
                return if (yes) "Yes, I would like some water, please." else "No, I do not need a drink right now."
            }
            if (wordSet.any { it in setOf("pain", "hurt", "hurting", "ache", "sore") }) {
                return if (yes) "Yes, I am in pain." else "No, I am not in pain."
            }
            if (wordSet.any { it in setOf("sleep", "tired", "rest") }) {
                return if (yes) "Yes, I would like to rest now." else "No, I do not need to sleep right now."
            }
            if (wordSet.any { it in setOf("cold", "hot", "warm") }) {
                return if (yes) "Yes, please adjust the room temperature." else "No, the temperature is fine."
            }
            return if (yes) "Yes, please." else "No, thank you."
        }
    }

    private fun tokenize(sentence: String?): List<String> =
        sentence.orEmpty().lowercase()
            .replace('’', '\'')
            .split(Regex("[^a-z']+"))
            .filter { it.isNotEmpty() }

    /** True for "tea or coffee"; false for "… or not", which still wants a yes or a no. */
    private fun hasChoice(words: List<String>, or: String, not: Set<String>): Boolean {
        val at = words.indexOf(or)
        return at in 1 until words.lastIndex && words[at + 1] !in not
    }
}
