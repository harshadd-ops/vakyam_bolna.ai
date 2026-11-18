package com.demo.opencv.calls

import com.demo.opencv.AI.BolnaCatalog

/**
 * Quick chat phrases that mean the patient needs someone, and how Bolna says each on the phone: in the
 * third person ("Rajesh is in pain"), in Hindi (Devanagari, which the Hindi voice reads best) or English.
 * [sos] phrases go through the emergency call, which also rings the family if the caregiver misses it.
 */
object DistressPhrases {

    data class Phrase(val category: Int, val index: Int, val english: String, val hindi: String, val sos: Boolean = false)

    private val PHRASES = listOf(
        Phrase(1, 3, "{name} needs to go to the bathroom.", "{name} को बाथरूम जाना है।"),
        Phrase(2, 4, "{name} is feeling scared.", "{name} को डर लग रहा है।"),
        Phrase(3, 1, "{name} is feeling too hot.", "{name} को गर्मी लग रही है।"),
        Phrase(3, 2, "{name} is feeling cold.", "{name} को ठंड लग रही है।"),
        Phrase(5, 1, "{name} is in pain.", "{name} को दर्द हो रहा है।"),
        Phrase(5, 2, "{name} is in severe pain.", "{name} को बहुत ज़्यादा दर्द हो रहा है।", sos = true),
        Phrase(5, 3, "{name} needs their medicine.", "{name} को दवाई लेनी है।"),
        Phrase(5, 4, "{name} says they need to go to the hospital.", "{name} को अस्पताल जाना है।", sos = true),
    )

    /** The phrase at Quick chat [category] (1-5) and [index] (1-5), or null when it needs nobody. */
    @JvmStatic
    fun find(category: Int, index: Int): Phrase? = PHRASES.firstOrNull { it.category == category && it.index == index }

    /** What Bolna says about [phrase] on a call in [languageCode]; other languages get the English line. */
    @JvmStatic
    fun sentence(phrase: Phrase, languageCode: String?, patientName: String): String {
        val name = patientName.trim().ifEmpty { "Patient" }
        val template = if (BolnaCatalog.language(languageCode).code == "hi") phrase.hindi else phrase.english
        return template.replace("{name}", name)
    }
}
