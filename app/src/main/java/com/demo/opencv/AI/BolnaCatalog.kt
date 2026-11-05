package com.demo.opencv.AI

import java.util.Locale

/**
 * What Bolna + Sarvam can speak and hear on a call: the 11 Indian languages of Sarvam `saaras:v4`
 * (speech-to-text) and `bulbul:v3` (text-to-speech), and the 16 bulbul:v3 voices, which work in every
 * one of them. Language codes are plain ISO 639-1 (Bolna rejects "hi-IN" for Sarvam).
 */
object BolnaCatalog {

    data class CallLanguage(
        val code: String,
        val label: String,
        /** Spoken at the start of a call, in the language's own script. {name} is the patient. */
        val greeting: String,
        /** The Inbound Envoy's greeting when someone calls the patient. {name} is the patient. */
        val inboundGreeting: String,
        /** Said before an SOS message. */
        val emergencyWord: String,
        /** What the agent is told the language is called. */
        val promptName: String,
    )

    data class Voice(val id: String, val displayName: String, val female: Boolean, val style: String) {
        val label: String get() = "$displayName (${if (female) "female" else "male"}, $style)"
    }

    @JvmField
    val LANGUAGES: List<CallLanguage> = listOf(
        CallLanguage("hi", "Hindi / Hinglish", "नमस्ते, यह Vakyam है, {name} की ओर से कॉल। उनका संदेश है:", "नमस्ते, यह {name} का फ़ोन है, Vakyam बोल रहा है। {name} बोल नहीं सकते, लेकिन आपका संदेश पढ़कर आँखों से हाँ या ना में जवाब देंगे। आप क्या कहना चाहेंगे?", "इमरजेंसी!", "Hindi (Hinglish is fine)"),
        CallLanguage("en", "English (India)", "Hello, this is Vakyam calling on behalf of {name}. Their message is:", "Hello, this is Vakyam answering for {name}. {name} cannot speak, but will read your message and can answer yes or no with their eyes. What would you like to tell them?", "Emergency!", "Indian English"),
        CallLanguage("mr", "Marathi", "नमस्कार, हा Vakyam चा कॉल आहे, {name} यांच्या वतीने. त्यांचा संदेश आहे:", "नमस्कार, हा {name} यांचा फोन आहे, Vakyam बोलत आहे. {name} बोलू शकत नाहीत, पण तुमचा संदेश वाचून डोळ्यांनी हो किंवा नाही असे उत्तर देतील. तुम्हाला काय सांगायचे आहे?", "आणीबाणी!", "Marathi"),
        CallLanguage("ta", "Tamil", "வணக்கம், இது {name} சார்பாக Vakyam அழைப்பு. அவர்களின் செய்தி:", "வணக்கம், இது {name} அவர்களின் தொலைபேசி, Vakyam பேசுகிறது. {name} பேச முடியாது, ஆனால் உங்கள் செய்தியைப் படித்து கண்களால் ஆம் அல்லது இல்லை என்று பதில் சொல்வார். நீங்கள் என்ன சொல்ல விரும்புகிறீர்கள்?", "அவசரம்!", "Tamil"),
        CallLanguage("te", "Telugu", "నమస్కారం, ఇది {name} తరపున Vakyam కాల్. వారి సందేశం:", "నమస్కారం, ఇది {name} గారి ఫోన్, Vakyam మాట్లాడుతోంది. {name} మాట్లాడలేరు, కానీ మీ సందేశం చదివి కళ్లతో అవును లేదా కాదు అని జవాబిస్తారు. మీరు ఏమి చెప్పాలనుకుంటున్నారు?", "అత్యవసరం!", "Telugu"),
        CallLanguage("bn", "Bengali", "নমস্কার, এটি {name}-এর পক্ষ থেকে Vakyam-এর কল। তাঁর বার্তা:", "নমস্কার, এটি {name}-এর ফোন, Vakyam বলছি। {name} কথা বলতে পারেন না, কিন্তু আপনার বার্তা পড়ে চোখ দিয়ে হ্যাঁ বা না উত্তর দেবেন। আপনি কী বলতে চান?", "জরুরি!", "Bengali"),
        CallLanguage("gu", "Gujarati", "નમસ્તે, આ {name} વતી Vakyam નો કૉલ છે. તેમનો સંદેશ છે:", "નમસ્તે, આ {name} નો ફોન છે, Vakyam બોલે છે. {name} બોલી શકતા નથી, પણ તમારો સંદેશ વાંચીને આંખોથી હા કે ના જવાબ આપશે. તમે શું કહેવા માંગો છો?", "કટોકટી!", "Gujarati"),
        CallLanguage("kn", "Kannada", "ನಮಸ್ಕಾರ, ಇದು {name} ಅವರ ಪರವಾಗಿ Vakyam ಕರೆ. ಅವರ ಸಂದೇಶ:", "ನಮಸ್ಕಾರ, ಇದು {name} ಅವರ ಫೋನ್, Vakyam ಮಾತನಾಡುತ್ತಿದೆ. {name} ಮಾತನಾಡಲು ಸಾಧ್ಯವಿಲ್ಲ, ಆದರೆ ನಿಮ್ಮ ಸಂದೇಶ ಓದಿ ಕಣ್ಣುಗಳಿಂದ ಹೌದು ಅಥವಾ ಇಲ್ಲ ಎಂದು ಉತ್ತರಿಸುತ್ತಾರೆ. ನೀವು ಏನು ಹೇಳಲು ಬಯಸುತ್ತೀರಿ?", "ತುರ್ತು!", "Kannada"),
        CallLanguage("ml", "Malayalam", "നമസ്കാരം, ഇത് {name} നു വേണ്ടി Vakyam വിളിക്കുന്നു. അവരുടെ സന്ദേശം:", "നമസ്കാരം, ഇത് {name} ന്റെ ഫോൺ ആണ്, Vakyam സംസാരിക്കുന്നു. {name} ന് സംസാരിക്കാൻ കഴിയില്ല, പക്ഷേ നിങ്ങളുടെ സന്ദേശം വായിച്ച് കണ്ണുകൊണ്ട് അതെ അല്ലെങ്കിൽ ഇല്ല എന്ന് മറുപടി നൽകും. നിങ്ങൾക്ക് എന്താണ് പറയാനുള്ളത്?", "അടിയന്തരം!", "Malayalam"),
        CallLanguage("pa", "Punjabi", "ਸਤ ਸ੍ਰੀ ਅਕਾਲ, ਇਹ {name} ਵੱਲੋਂ Vakyam ਦੀ ਕਾਲ ਹੈ। ਉਨ੍ਹਾਂ ਦਾ ਸੁਨੇਹਾ ਹੈ:", "ਸਤ ਸ੍ਰੀ ਅਕਾਲ, ਇਹ {name} ਦਾ ਫ਼ੋਨ ਹੈ, Vakyam ਬੋਲ ਰਿਹਾ ਹੈ। {name} ਬੋਲ ਨਹੀਂ ਸਕਦੇ, ਪਰ ਤੁਹਾਡਾ ਸੁਨੇਹਾ ਪੜ੍ਹ ਕੇ ਅੱਖਾਂ ਨਾਲ ਹਾਂ ਜਾਂ ਨਾਂਹ ਵਿੱਚ ਜਵਾਬ ਦੇਣਗੇ। ਤੁਸੀਂ ਕੀ ਕਹਿਣਾ ਚਾਹੁੰਦੇ ਹੋ?", "ਐਮਰਜੈਂਸੀ!", "Punjabi"),
        CallLanguage("od", "Odia", "ନମସ୍କାର, ଏହା {name} ଙ୍କ ତରଫରୁ Vakyam କଲ୍। ତାଙ୍କ ସନ୍ଦେଶ:", "ନମସ୍କାର, ଏହା {name} ଙ୍କ ଫୋନ୍, Vakyam କହୁଛି। {name} କହିପାରନ୍ତି ନାହିଁ, କିନ୍ତୁ ଆପଣଙ୍କ ସନ୍ଦେଶ ପଢ଼ି ଆଖିରେ ହଁ କିମ୍ବା ନା ଉତ୍ତର ଦେବେ। ଆପଣ କଣ କହିବାକୁ ଚାହୁଁଛନ୍ତି?", "ଜରୁରୀ!", "Odia"),
    )

    @JvmField
    val VOICES: List<Voice> = listOf(
        Voice("simran", "Simran", true, "conversational"),
        Voice("priya", "Priya", true, "conversational"),
        Voice("kavya", "Kavya", true, "conversational"),
        Voice("ritu", "Ritu", true, "conversational"),
        Voice("pooja", "Pooja", true, "assistant"),
        Voice("ishita", "Ishita", true, "business"),
        Voice("shreya", "Shreya", true, "news"),
        Voice("shruti", "Shruti", true, "entertainment"),
        Voice("suhani", "Suhani", true, "audiobooks"),
        Voice("shubh", "Shubh", false, "IVR & support"),
        Voice("amit", "Amit", false, "business"),
        Voice("sumit", "Sumit", false, "conversational"),
        Voice("rahul", "Rahul", false, "sales"),
        Voice("ratan", "Ratan", false, "news"),
        Voice("ashutosh", "Ashutosh", false, "news"),
        Voice("manan", "Manan", false, "automation"),
    )

    const val DEFAULT_LANGUAGE = "hi"
    const val DEFAULT_VOICE = "simran"
    const val SARVAM_TTS_MODEL = "bulbul:v3"
    const val SARVAM_TTS_FLASH_MODEL = "bulbul:v4-flash"
    const val SARVAM_STT_MODEL = "saaras:v4"
    const val GEMINI_LLM_PROVIDER = "google"
    const val GEMINI_LLM_MODEL = "gemini-2.5-flash"
    const val GEMINI_FAST_MODEL = "gemini-3.5-flash-lite"

    @JvmStatic
    fun language(code: String?): CallLanguage =
        LANGUAGES.firstOrNull { it.code == code?.trim()?.lowercase(Locale.ROOT) } ?: LANGUAGES.first()

    @JvmStatic
    fun voice(id: String?): Voice =
        VOICES.firstOrNull { it.id == id?.trim()?.lowercase(Locale.ROOT) } ?: VOICES.first()

    @JvmStatic
    fun languageIndex(code: String?): Int = LANGUAGES.indexOf(language(code))

    @JvmStatic
    fun voiceIndex(id: String?): Int = VOICES.indexOf(voice(id))

    /** A crisper voice of the same gender for urgent calls: the news readers. */
    @JvmStatic
    fun urgentVoiceFor(id: String?): Voice = if (voice(id).female) voice("shreya") else voice("ratan")

    @JvmStatic
    fun inboundGreeting(languageCode: String?, patientName: String): String =
        language(languageCode).inboundGreeting.replace("{name}", patientName)

    @JvmStatic
    fun greeting(languageCode: String?, patientName: String): String =
        language(languageCode).greeting.replace("{name}", patientName)
}
