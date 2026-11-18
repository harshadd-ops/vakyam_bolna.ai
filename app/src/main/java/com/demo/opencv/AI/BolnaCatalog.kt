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

    /**
     * First words of a call the patient started from Home to talk. Hindi and English are written out; the
     * other languages use their greeting and leave the rest to the agent, which speaks the call language.
     */
    @JvmStatic
    fun conversationOpening(languageCode: String?, patientName: String, listenerName: String): String {
        val name = patientName.ifBlank { "Patient" }
        val listener = listenerName.trim()
        return when (language(languageCode).code) {
            "hi" -> "नमस्ते${if (listener.isEmpty()) "" else " $listener जी"}, मैं Vakyam बोल रही हूँ, $name की ओर से। " +
                "$name आपसे बात करना चाहते हैं। आप जो भी बोलेंगे, वह उनकी स्क्रीन पर दिखेगा, और मैं उनका जवाब आपको सुनाऊँगी। बोलिए।"
            "en" -> "Hello${if (listener.isEmpty()) "" else " $listener"}, this is Vakyam calling for $name. " +
                "$name would like to talk to you. Whatever you say will appear on their screen, and I will read their replies to you. Please go ahead."
            else -> "${greeting(languageCode, name)} $name would like to talk to you."
        }
    }

    /**
     * First words of a call for help from Quick chat: who is calling, the patient's condition ([condition], already
     * in the call language), and how soon the listener can come.
     */
    @JvmStatic
    fun alertOpening(languageCode: String?, patientName: String, listenerName: String, condition: String): String {
        val name = patientName.ifBlank { "Patient" }
        val listener = listenerName.trim()
        val said = condition.trim()
        return when (language(languageCode).code) {
            "hi" -> "नमस्ते${if (listener.isEmpty()) "" else " $listener जी"}, मैं Vakyam बोल रही हूँ, $name की ओर से। $said क्या आप आ सकते हैं? और कितने मिनट में?"
            "en" -> "Hello${if (listener.isEmpty()) "" else " $listener"}, this is Vakyam calling for $name. $said Can you come, and in how many minutes?"
            else -> "${greeting(languageCode, name)} $said"
        }
    }

    /** What a talk call says when the live bridge is down and it goes out as a one-way message. */
    @JvmStatic
    fun talkRequest(languageCode: String?, patientName: String): String {
        val name = patientName.ifBlank { "Patient" }
        return when (language(languageCode).code) {
            "hi" -> "$name आपसे बात करना चाहते हैं। कृपया उन्हें वापस फ़ोन कीजिए या मिलने आ जाइए।"
            else -> "$name would like to talk to you. Please call back or come to see them."
        }
    }

    /** Spoken while `report_eta_to_vakyam` puts the listener's answer on the patient's screen. */
    @JvmStatic
    fun etaThanks(languageCode: String?, patientName: String): String {
        val name = patientName.ifBlank { "Patient" }
        return when (language(languageCode).code) {
            "hi" -> "धन्यवाद, मैं $name को अभी बता देती हूँ।"
            else -> "Thank you, I will let $name know right away."
        }
    }

    /** Spoken via Bolna's `pre_call_message` as soon as `send_context_to_vakyam` is invoked on a live call. */
    @JvmStatic
    @JvmOverloads
    fun liveHoldMessage(languageCode: String?, patientName: String = "Patient"): String {
        val name = patientName.ifBlank { "Patient" }
        return when (language(languageCode).code) {
            "hi" -> "Ek second rukiye, main aapka sawaal $name ki screen par dikha rahi hoon, woh apni aankhon se jawab de rahe hain..."
            "en" -> "One moment please, I am showing your question on $name's screen, they are answering with their eyes..."
            "mr" -> "एक सेकंद थांबा, मी तुमचा प्रश्न $name यांच्या स्क्रीनवर दाखवत आहे, ते डोळ्यांनी उत्तर देत आहेत..."
            "ta" -> "ஒரு வினாடி இருங்கள், உங்கள் கேள்வியை $name திரையில் காட்டுகிறேன், அவர் கண்களால் பதில் அளிக்கிறார்..."
            "te" -> "ఒక క్షణం ఆగండి, మీ ప్రశ్నను $name స్క్రీన్‌పై చూపిస్తున్నాను, వారు కళ్లతో సమాధానం ఇస్తున్నారు..."
            "bn" -> "এক সেকেন্ড অপেক্ষা করুন, আমি আপনার প্রশ্নটি $name-এর স্ক্রিনে দেখাচ্ছি, উনি চোখ দিয়ে উত্তর দিচ্ছেন..."
            "gu" -> "એક સેકન્ડ રોકાઓ, હું તમારો પ્રશ્ન $name ની સ્ક્રીન પર બતાવી રહી છું, તેઓ આંખોથી જવાબ આપી રહ્યા છે..."
            "kn" -> "ಒಂದು ಕ್ಷಣ ಇರಿ, ನಿಮ್ಮ ಪ್ರಶ್ನೆಯನ್ನು $name ಅವರ ಪರದೆಯ ಮೇಲೆ ತೋರಿಸುತ್ತಿದ್ದೇನೆ, ಅವರು ಕಣ್ಣುಗಳಿಂದ ಉತ್ತರಿಸುತ್ತಿದ್ದಾರೆ..."
            "ml" -> "ഒരു നിമിഷം കാത്തിരിക്കൂ, നിങ്ങളുടെ ചോദ്യം $name ന്റെ സ്ക്രീനിൽ കാണിക്കുന്നുണ്ട്, അവർ കണ്ണുകൊണ്ട് മറുപടി നൽകുകയാണ്..."
            "pa" -> "ਇੱਕ ਸਕਿੰਟ ਰੁਕੋ, ਮੈਂ ਤੁਹਾਡਾ ਸਵਾਲ $name ਦੀ ਸਕ੍ਰੀਨ ਤੇ ਦਿਖਾ ਰਹੀ ਹਾਂ, ਉਹ ਅੱਖਾਂ ਨਾਲ ਜਵਾਬ ਦੇ ਰਹੇ ਹਨ..."
            "od" -> "ଗୋଟିଏ ସେକେଣ୍ଡ ରୁହନ୍ତୁ, ମୁଁ ଆପଣଙ୍କ ପ୍ରଶ୍ନ $name ଙ୍କ ସ୍କ୍ରିନରେ ଦେଖାଉଛି, ସେ ଆଖିରେ ଉତ୍ତର ଦେଉଛନ୍ତି..."
            else -> "Ek second rukiye, main aapka sawaal $name ki screen par dikha rahi hoon, woh apni aankhon se jawab de rahe hain..."
        }
    }

    /** Spoken via Bolna's `pre_call_message` when `wait_for_vakyam_reply` is chained after 9 seconds. */
    @JvmStatic
    @JvmOverloads
    fun liveContinueHoldMessage(languageCode: String?, patientName: String = "Patient"): String {
        val name = patientName.ifBlank { "Patient" }
        return when (language(languageCode).code) {
            "hi" -> "$name abhi apni aankhon se apna vakya poora kar rahe hain, bas ek pal aur rukiye..."
            "en" -> "$name is still completing their sentence with their eyes, please hold on just a moment..."
            "mr" -> "$name अजूनही डोळ्यांनी आपले वाक्य पूर्ण करत आहेत, कृपया थोडा वेळ थांबा..."
            "ta" -> "$name இன்னும் கண்களால் தனது வாக்கியத்தை முடித்துக் கொண்டிருக்கிறார், சற்று பொறுத்திருங்கள்..."
            "te" -> "$name ఇంకా కళ్లతో తమ వాక్యాన్ని పూర్తి చేస్తున్నారు, దయచేసి ఒక్క క్షణం వేచి ఉండండి..."
            "bn" -> "$name এখনও চোখ দিয়ে নিজের বাক্য সম্পূর্ণ করছেন, অনুগ্রহ করে একটু অপেক্ষা করুন..."
            "gu" -> "$name હજુ આંખોથી પોતાનું વાક્ય પૂરું કરી રહ્યા છે, કૃપા કરીને થોડી વાર રાહ જુઓ..."
            "kn" -> "$name ಇನ್ನೂ ಕಣ್ಣುಗಳಿಂದ ತಮ್ಮ ವಾಕ್ಯವನ್ನು ಪൂർಣಗೊಳಿಸುತ್ತಿದ್ದಾರೆ, ದಯವಿಟ್ಟು ಸ್ವಲ್ಪ ಸಮಯ ಕಾಯಿರಿ..."
            "ml" -> "$name ഇപ്പോഴും കണ്ണുകൊണ്ട് വാചകം പൂർത്തിയാക്കുകയാണ്, ദയവായി അല്പം കൂടി കാത്തിരിക്കൂ..."
            "pa" -> "$name ਅਜੇ ਆਪਣੀਆਂ ਅੱਖਾਂ ਨਾਲ ਵਾਕ ਪੂਰਾ ਕਰ ਰਹੇ ਹਨ, ਕਿਰਪਾ ਕਰਕੇ ਇੱਕ ਪਲ ਹੋਰ ਰੁਕੋ..."
            "od" -> "$name ଏବେ ମଧ୍ୟ ଆଖିରେ ନିଜ ବାକ୍ୟ ପୂରଣ କରୁଛନ୍ତି, ଦୟାକରି ଆଉ ଟିକିଏ ଅପେକ୍ଷା କରନ୍ତୁ..."
            else -> "$name abhi apni aankhon se apna vakya poora kar rahe hain, bas ek pal aur rukiye..."
        }
    }
}
