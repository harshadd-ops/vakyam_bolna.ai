package com.demo.opencv.textEntry;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import androidx.core.content.ContextCompat;
import androidx.localbroadcastmanager.content.LocalBroadcastManager;

import com.demo.opencv.AI.BolnaManager;
import com.demo.opencv.AI.BolnaPayloads;
import com.demo.opencv.AI.FacialTone;
import com.demo.opencv.AI.FacialToneEstimator;
import com.demo.opencv.AI.GemmaManager;
import com.demo.opencv.AI.SosRequester;
import com.demo.opencv.AI.GeminiManager;
import com.demo.opencv.BuildConfig;
import com.demo.opencv.UserDataManager;
import com.demo.opencv.metrics.TypingTest;
import com.demo.opencv.personal.PersonalLexicon;
import com.demo.opencv.other.AudioManager;
import com.demo.opencv.R;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

public class TextEntryManager {
    public interface DisplayUpdateListener {
        void onDisplayUpdated(KeyboardData data);
    }

    public boolean LLMEnabled = true;
    List<String> wordPredictions = new ArrayList<>(); // the word predictions shown in word mode
    int wordsPerPage = 3;
    int NWPWords = 6;
    int currentPage = 1;
    String language = "English"; // default language
    int mode = 1; // 0: word mode, 1: blurry input
    String context = ""; // the context content for context-based predictions
    List<String> contextTopicWords = new ArrayList<>(); // instant answer words for the context, from ContextVocabulary
    List<String> llmContextWords = new ArrayList<>(); // answer words Gemma suggested for the same context
    String llmWordsRequestedFor = ""; // the context Gemma was last asked about, so it is asked once per question
    KeyboardData keyboardData = new KeyboardData(); // data structure for UI display
    Context mContext;
    GeminiManager geminiManager = new GeminiManager(); // gemini services
    AudioManager audioManager = new AudioManager(); // text-to-speech
    BlurryInput blurryInput = new BlurryInput();
    TextInfo current = new TextInfo();
    PersonalLexicon personalLexicon; // the patient's own words and sentences, null without a context
    private String lastLearned = ""; // what was last taught to the lexicon, so repeating a sentence aloud is not counted twice
    HinglishDetector hinglishDetector = HinglishDetector.get(null);
    String lastSpokenLanguage = HinglishDetector.ENGLISH; // what Language = English last spoke in: English or Hinglish
    String llmLanguage = HinglishDetector.ENGLISH; // what the last sentence was generated in
    static final String GENERATING = "Generating...";
    private final Object sentenceLock = new Object();
    long sentenceResolveTimeoutMs = 2500L;
    private DisplayUpdateListener displayUpdateListener;
    FacialTone faceToneAtFinish = FacialTone.CALM; // what the face showed when the Finish screen opened
    FacialTone chosenTone = null; // set once the user changes the tone with Look Up
    SosRequester sosRequester; // asks the app to confirm an SOS (Look Left-Up on the Finish screen)
    private Handler liveAutoUtterHandler;
    private final Runnable liveAutoUtterRunnable = () -> {
        if (mContext != null && BolnaManager.getInstance().hasPendingLiveTurn() && !current.Words.isEmpty()) {
            utterText();
        }
    };

    String NoMatchString = "No match";
    String NextPageString = "Next page";
    String SwitchString = "Switch";
    String DeleteString = "Delete";
    String FinishedString = "Finish";

    String[] wordModeUI;
    int[] wordIndex = {-1, 2, -1, -1, 0, 1, -1, -1, -1, -1};

    String[] letterModeUI;
    int[] wordIndex2 = {-1, -1, -1, -1, -1, -1, 2, -1, 0, 1};

    public TextEntryManager() {
        initUIStrings();
        geminiManager.setSentenceListener(sentence -> {
            synchronized (sentenceLock) {
                current.Sentence = sentence;
                sentenceLock.notifyAll();
            }
            updateDisplays();
            notifyDisplayUpdate();
            if (mContext != null && BolnaManager.getInstance().hasPendingLiveTurn() && !current.Words.isEmpty()
                    && sentence != null && !sentence.trim().isEmpty() && !GENERATING.equals(sentence.trim())) {
                scheduleLiveAutoUtter(1600L);
            }
        });
    }

    private void scheduleLiveAutoUtter(long delayMs) {
        if (mContext == null || !BolnaManager.getInstance().hasPendingLiveTurn() || current.Words.isEmpty()) return;
        try {
            if (liveAutoUtterHandler == null) {
                liveAutoUtterHandler = new Handler(Looper.getMainLooper());
            }
            liveAutoUtterHandler.removeCallbacks(liveAutoUtterRunnable);
            liveAutoUtterHandler.postDelayed(liveAutoUtterRunnable, delayMs);
        } catch (Throwable ignored) {}
    }

    private void cancelLiveAutoUtter() {
        try {
            if (liveAutoUtterHandler != null) {
                liveAutoUtterHandler.removeCallbacks(liveAutoUtterRunnable);
            }
        } catch (Throwable ignored) {}
    }

    public void setDisplayUpdateListener(DisplayUpdateListener listener) {
        this.displayUpdateListener = listener;
    }

    private void notifyDisplayUpdate() {
        DisplayUpdateListener listener = this.displayUpdateListener;
        if (listener != null) {
            listener.onDisplayUpdated(keyboardData);
        }
    }

    private void initUIStrings() {
        wordModeUI = new String[]{FinishedString, NoMatchString, NextPageString, SwitchString, NoMatchString, NoMatchString, "NOPQRST", "UVWXYZ", "ABCDEF", "GHIJKLM"};
        letterModeUI = new String[]{DeleteString, "NOPQRST", "UVWXYZ", SwitchString, "ABCDEF", "GHIJKLM", NoMatchString, NoMatchString, NoMatchString, NoMatchString};
    }

    public void initialize(Context mContext) throws IOException {
        this.mContext = mContext;
        if (mContext != null) {
            try {
                NoMatchString = mContext.getString(R.string.TextEntry_NoMatch);
                NextPageString = mContext.getString(R.string.TextEntry_NextPage);
                SwitchString = mContext.getString(R.string.TextEntry_Switch);
                DeleteString = mContext.getString(R.string.TextEntry_Delete);
                FinishedString = mContext.getString(R.string.TextEntry_Finished);
            } catch (Exception e) {
                Log.w("TextEntryManager", "Could not load string resources", e);
            }
        }
        initUIStrings();
        if (mContext != null) {
            personalLexicon = PersonalLexicon.get(mContext);
            blurryInput.setPersonalLexicon(personalLexicon);
            hinglishDetector = HinglishDetector.get(mContext);
            lastSpokenLanguage = HinglishDetector.lastSpoken(mContext);
            blurryInput.setLastSpokenLanguage(lastSpokenLanguage);
        }

        audioManager.initialize(mContext);
        current.Sentence = "";
        if (mContext != null) {
            LocalBroadcastManager.getInstance(mContext).registerReceiver(mMessageReceiver, new IntentFilter("textGenerationEvent"));
            if (BuildConfig.DEBUG) {
                ContextCompat.registerReceiver(mContext, debugSpeakReceiver, new IntentFilter(DEBUG_SPEAK_ACTION),
                        ContextCompat.RECEIVER_EXPORTED);
            }
        }

        geminiManager.init(mContext);
    }

    // Debug builds only: adb shell am broadcast -a com.vakyam.debug.SPEAK --es text "Mujhe paani chahiye"
    // or, to stand in for what the mic heard: --es context "What would you like to eat?"
    static final String DEBUG_SPEAK_ACTION = "com.vakyam.debug.SPEAK";
    private final BroadcastReceiver debugSpeakReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent.hasExtra("context")) {
                updateContext(intent.getStringExtra("context"));
                return;
            }
            String text = intent.getStringExtra("text");
            Log.i("TextEntryManager", "debug speak: voice=" + speak(text) + " text=\"" + text + "\"");
        }
    };

    public void updateSettings(Context applicationContext) { // match class settings with the global settings
        if (applicationContext instanceof UserDataManager) {
            UserDataManager userDataManager = (UserDataManager) applicationContext;
            this.language = userDataManager.getLanguage();
            blurryInput.initialize(mContext, language);
            blurryInput.setLastSpokenLanguage(lastSpokenLanguage);
            audioManager.setLanguage(language);
            this.LLMEnabled = (userDataManager.getTextEntryMode() == 2);
            if (userDataManager.getTextEntryContext() != null) {
                updateContext(userDataManager.getTextEntryContext());
            }
        }
    }

    public void manageUserInput(int input, boolean isGazeType) {
        // left gaze = 1, right gaze = 2, up gaze = 0, down gaze = -1, closed = 3, left-up gaze = 4, right-up gaze = 5
        int selection = input;
        if (isGazeType) { // if is gaze type, then process it
            final int[] keyboardInputMat = {-1, 1, 2, 0, -1, 3, 4, 5}; // convert gaze type into keyboard input
            if (input < 0 || input >= keyboardInputMat.length) return;
            selection = keyboardInputMat[input];
        }

        if (selection != -1) {
            if (keyboardData.finished) {
                finishedMode(selection); // finished screen
            } else if (mode == 0) { // baseline text-entry, mode 0
                WordMode(selection);
            } else if (mode == 1){ // baseline text-entry, mode 1
                letterMode(selection);
            }
        }
        updateDisplays();
    }

    void WordMode(int selection) { // when the user is typing words
        switch (selection) {
            case 0 -> {
                if (mContext != null && BolnaManager.getInstance().hasPendingLiveTurn() && !current.Words.isEmpty()) {
                    cancelLiveAutoUtter();
                    utterText();
                } else {
                    openFinished(); // open finished page
                }
            }
            case 1 -> {selectWord(2); nextWordPrediction(NWPWords); sentencePrediction(); scheduleLiveAutoUtter(2800L); }
            case 2 -> nextPage();
            case 3 -> {mode = 1; currentPage = 1;}
            case 4 -> {selectWord(0); nextWordPrediction(NWPWords); sentencePrediction(); scheduleLiveAutoUtter(2800L); }
            case 5 -> {selectWord(1); nextWordPrediction(NWPWords); sentencePrediction(); scheduleLiveAutoUtter(2800L); }
        }
    }

    // Finish screen: Left speaks in the room (offline), Right calls the caregiver through Bolna, Up changes the
    // call's tone, Left-Up asks for an SOS (confirmed on the Yes/No screen), Right-Up goes back to typing.
    // Closing the eyes does nothing here: a long closure is how a tired patient rests.
    void finishedMode(int selection) { // when the user finished text entry
        switch (selection) {
            case 0 -> chosenTone = callTone().next(); // look up: Warm -> Calm -> Urgent
            case 1 -> utterText(); // speak text
            case 2 -> callViaBolna(); // call remote caregiver via Bolna
            case 4 -> requestSos(); // look left-up: SOS, after a yes on the confirmation screen
            case 5 -> keyboardData.finished = false; // return to typing
            default -> {} // other inputs are safe no-ops
        }
    }

    void openFinished() {
        keyboardData.finished = true;
        faceToneAtFinish = FacialToneEstimator.shared.getCurrent(); // frozen, so it does not flicker while read
        chosenTone = null;
    }

    /** The tone a call placed now would use: the user's choice, else the face's, made urgent by an urgent sentence. */
    public FacialTone callTone() {
        if (chosenTone != null) return chosenTone;
        return FacialToneEstimator.suggest(faceToneAtFinish, BolnaPayloads.detectUrgencyLevel(currentText()));
    }

    public void setSosRequester(SosRequester requester) {
        this.sosRequester = requester;
    }

    private String currentText() {
        return LLMEnabled ? current.Sentence : current.getWords();
    }

    void requestSos() {
        if (sosRequester == null) return;
        String text = currentText();
        sosRequester.requestSos(text == null || GENERATING.equals(text) || current.Words.isEmpty() ? null : text);
    }

    void letterMode(int selection) {
        switch (selection) {
            case 0 -> { // delete blurry input or word
                TypingTest.onCorrection();
                if (Objects.equals(current.BlurryInput, "")) {
                    current.deleteWord();
                    sentencePrediction();
                } else {
                    current.deleteBlurryInput();
                }
            }
            case 1 -> current.addBlurryInput("2");
            case 2 -> current.addBlurryInput("3");
            case 3 -> {mode = 0; currentPage = 1;}
            case 4 -> current.addBlurryInput("0");
            case 5 -> current.addBlurryInput("1");
        }
        if (!Objects.equals(current.BlurryInput, "")) { // blurry input not empty
            List<String> matched = blurryInput.getMatchingWords(current.BlurryInput, current.Words);
            wordPredictions = (matched != null) ? matched : new ArrayList<>();
        } else if (current.Words.isEmpty() && blurryInput.getContextWords() != null && !blurryInput.getContextWords().isEmpty()) {
            wordPredictions = new ArrayList<>(blurryInput.getContextWords());
        } else {
            wordPredictions.clear();
        }
    }

    public String getLLMSentence() {
        return current.Sentence;
    }

    public void updateDisplays() {
        if (!wordPredictions.isEmpty()) {
            String[] nextPageWords = blurryInput.getWordPage(wordPredictions, currentPage, wordsPerPage);
            wordModeUI = fillWords(nextPageWords, wordIndex, wordModeUI);
            letterModeUI = fillWords(nextPageWords, wordIndex2, letterModeUI);
        } else {
            // Reset placeholders when prediction list is empty
            resetOptionWords(wordModeUI, wordIndex);
            resetOptionWords(letterModeUI, wordIndex2);
        }

        switch (mode) {
            case 0 -> keyboardData.setOptions(wordModeUI);
            case 1 -> keyboardData.setOptions(letterModeUI);
        }

        // creating the text box for final output
        StringBuilder textBox = current.buildText();
        keyboardData.setTextInput(textBox.toString());
        if (LLMEnabled) {
            keyboardData.sentence = (HinglishDetector.HINGLISH.equals(llmLanguage) ? "LLM (Hinglish): " : "LLM: ") + current.Sentence;
        } else {
            keyboardData.sentence = (mContext != null) ? mContext.getString(R.string.TextEntry_EnableLLM) : "Enable LLM to generate";
        }
        FacialTone tone = callTone();
        keyboardData.toneLabel = tone.getLabel();
        keyboardData.toneName = tone.name();
        keyboardData.toneChosenByUser = chosenTone != null;
        if (context == null || context.isEmpty()) {
            keyboardData.context = "";
        } else {
            keyboardData.context = (mContext != null) ? mContext.getString(R.string.TextEntry_HeardContext, context) : "Heard: " + context;
        }
    }

    private void resetOptionWords(String[] options, int[] indexMap) {
        if (options == null || indexMap == null) return;
        for (int i = 0; i < indexMap.length && i < options.length; i++) {
            if (indexMap[i] != -1) {
                options[i] = NoMatchString;
            }
        }
    }

    public void updateContext(String newContext) {
        Log.d("TextGeneration", "Context updated: " + newContext);
        String updated = (newContext != null) ? newContext.trim() : "";
        boolean changed = !updated.equals(context);
        context = updated;
        contextWordPrediction(changed);
        refreshMatchingWords();
        updateDisplays();
        notifyDisplayUpdate();
    }

    public KeyboardData getDisplays() {
        return this.keyboardData;
    }

    private HinglishDetector activeHinglishDetector() {
        if (mContext != null && hinglishDetector != null) {
            return hinglishDetector;
        }
        HinglishDetector fromBlurry = blurryInput.getHinglishDetector();
        return fromBlurry != null ? fromBlurry : hinglishDetector;
    }

    private void sentencePrediction() { // predicting the sentences based on keywords
        if (!LLMEnabled || current.Words.isEmpty()) return; // LLM enabled, at least one word
        String finalString = current.getWords();
        llmLanguage = activeHinglishDetector().resolve(language, current.Words, context, lastSpokenLanguage);
        synchronized (sentenceLock) {
            current.Sentence = GENERATING;
        }
        geminiManager.generate(finalString, context, llmLanguage);
    }

    public void nextWordPrediction(int num) { // predicting the next word based on current keywords
        if (!current.Words.isEmpty() && Objects.equals(current.BlurryInput, "")) { // no blurry input, at least one word
            List<String> contextWords = blurryInput.getContextWords();
            List<String> fallbackWords = new ArrayList<>();
            if (contextWords != null && !contextWords.isEmpty()) {
                for (String cw : contextWords) {
                    if (cw == null) continue;
                    boolean alreadyChosen = false;
                    for (String selected : current.Words) {
                        if (selected != null && selected.equalsIgnoreCase(cw)) {
                            alreadyChosen = true;
                            break;
                        }
                    }
                    if (!alreadyChosen && !fallbackWords.contains(cw)) {
                        fallbackWords.add(cw);
                    }
                }
            }
            for (String bw : blurryInput.getExactMatchingWords("", current.Words)) {
                if (bw != null && !fallbackWords.contains(bw)) {
                    fallbackWords.add(bw);
                }
            }
            int contextCount = contextWords != null ? contextWords.size() : 0;
            int limit = Math.max(num, contextCount + num);
            wordPredictions.clear();
            StringBuilder sb = new StringBuilder();
            int count = Math.min(limit, fallbackWords.size());
            for (int i = 0; i < count; i++) {
                String w = fallbackWords.get(i);
                wordPredictions.add(w);
                sb.append(w).append(i == count - 1 ? "" : ", ");
            }
            if (LLMEnabled && mContext != null) {
                Intent intent = new Intent("textGenerationEvent");
                intent.putExtra("message", "NWP-" + sb.toString());
                LocalBroadcastManager.getInstance(mContext).sendBroadcast(intent);
            }
        }
    }

    // Built-in answer words apply at once and without the LLM; Gemma's are merged in when its reply arrives
    void contextWordPrediction(boolean contextChanged) {
        if (contextChanged) llmContextWords = new ArrayList<>();
        String contextLanguage = activeHinglishDetector().resolve(language, current.Words, context, lastSpokenLanguage);
        contextTopicWords = new ArrayList<>(ContextVocabulary.wordsFor(context, HinglishDetector.HINGLISH.equals(contextLanguage)));
        applyContextWords();
        applyContextWordsToIdleKeyboard();
        if (context.isEmpty()) {
            llmWordsRequestedFor = "";
        } else if (LLMEnabled && !context.equals(llmWordsRequestedFor)) {
            llmWordsRequestedFor = context;
            // Safeguard 6: If ContextVocabulary already returned >= 6 domain words at 0ms, skip background
            // Gemma context-word generation so engineMutex stays completely free for sentence expansion.
            if (contextTopicWords.size() < 6) {
                geminiManager.generateContextWords(context, contextLanguage);
            }
        }
    }

    private void applyContextWords() {
        blurryInput.setContextWords(ContextVocabulary.merge(contextTopicWords, llmContextWords));
    }

    /**
     * Safeguard 3: When the keyboard is idle (no words selected and no letters typed yet), immediately
     * populate [wordPredictions] with the merged context words and switch to WordMode (mode = 0) when
     * LLM mode is active so the patient can gaze-select an answer word in 1 step with 0 letters typed.
     */
    private void applyContextWordsToIdleKeyboard() {
        if (!current.Words.isEmpty() || !Objects.equals(current.BlurryInput, "")) return;
        List<String> merged = blurryInput.getContextWords();
        if (merged != null && !merged.isEmpty()) {
            wordPredictions = new ArrayList<>(merged);
            currentPage = 1;
            if (LLMEnabled) {
                mode = 0;
            }
        } else {
            wordPredictions.clear();
        }
    }

    // Re-ranks letters already typed with the new context words, unless the patient is paging through them
    private void refreshMatchingWords() {
        if (mode != 1 || currentPage != 1 || Objects.equals(current.BlurryInput, "")) return;
        List<String> matched = blurryInput.getMatchingWords(current.BlurryInput, current.Words);
        wordPredictions = (matched != null) ? matched : new ArrayList<>();
    }

    public void receiveBroadcastMessage(String output, String forContext) {
        if (output == null) {
            Log.d("TextGeneration", "Fail to get data in text entry manager");
            return;
        }
        String[] splitArray = output.split("-", 2);
        if (splitArray.length < 2) {
            Log.w("TextGeneration", "Ignoring malformed broadcast: " + output);
            return;
        }
        String tag = splitArray[0]; // identifier to check the usage of the generation
        String content = splitArray[1];

        Log.d("TextGeneration", "Data Received, " + tag + ": " + content);

        if (Objects.equals(tag, "SP")) { // sentence prediction: SP
            synchronized (sentenceLock) {
                current.Sentence = content;
                sentenceLock.notifyAll();
            }
            if (mContext != null && BolnaManager.getInstance().hasPendingLiveTurn() && !current.Words.isEmpty()
                    && content != null && !content.trim().isEmpty() && !GENERATING.equals(content.trim())) {
                scheduleLiveAutoUtter(1600L);
            }
        } else if (Objects.equals(tag, "NWP")) { // next word prediction: NWP
            wordPredictions.clear();
            String[] wordChoices = content.split(", "); // there should be n words, separated by comma
            for (int i = 0; i < wordChoices.length; i++) {
                if (!wordChoices[i].isEmpty()) {
                    wordPredictions.add(wordChoices[i]);
                }
            }
        } else if (Objects.equals(tag, "CWP")) { // context word prediction from Gemma
            if (forContext == null || !forContext.equals(TextEntryManager.this.context)) {
                Log.d("TextGeneration", "Ignoring context words for an older context: " + forContext);
                return;
            }
            List<String> words = new ArrayList<>();
            for (String word : content.split(", ")) {
                if (!word.trim().isEmpty()) words.add(word.trim());
            }
            llmContextWords = words;
            applyContextWords();
            applyContextWordsToIdleKeyboard();
            refreshMatchingWords();
        }
        updateDisplays();
        notifyDisplayUpdate();
    }

    private final BroadcastReceiver mMessageReceiver = new BroadcastReceiver() { // tag 1: SP = sentence prediction, NWP = next word prediction, CWP = context word prediction
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null) return;
            receiveBroadcastMessage(intent.getStringExtra("message"), intent.getStringExtra("context"));
        }
    };

    void selectWord(int index) {
        if (index < 0) return;
        int wordIndex = index + (currentPage - 1) * wordsPerPage;
        if (wordIndex >= 0 && wordPredictions.size() > wordIndex) { // input is valid
            current.addWord(wordPredictions.get(wordIndex));
            current.clearBlurryInputs();
            if (BolnaManager.getInstance().hasPendingLiveTurn()) {
                BolnaManager.getInstance().updateLiveTurnProgress(current.Words);
            }
        }
        currentPage = 1;
    }

    String[] fillWords(String[] words, int[] wordIndex, String[] options) { // fill words in a UI page
        if (words == null || options == null || wordIndex == null) return options;
        Log.d("TextMode", Arrays.toString(words));
        for (int i = 0; i < wordIndex.length && i < options.length; i++) {
            if (wordIndex[i] != -1) {
                if (wordIndex[i] >= 0 && wordIndex[i] < words.length && words[wordIndex[i]] != null) {
                    options[i] = words[wordIndex[i]];
                } else {
                    options[i] = NoMatchString;
                }
            }
        }
        return options;
    }

    void nextPage() {
        String[] words = blurryInput.getWordPage(wordPredictions, currentPage + 1, wordsPerPage);
        if (words == null) { // page doesn't exist
            Log.d("TextMode", "Max page reached");
            currentPage = 1;
        } else {
            Log.d("TextMode", "next page available");
            currentPage += 1; // add the page
        }
    }

    /**
     * Safeguard 1: Never allow "Generating..." to be spoken or sent to Bolna. Waits up to [maxWaitMs]
     * for an in-flight sentence generation, then falls back deterministically to [GemmaManager.fallbackSentence].
     */
    public String resolveFinalSentence(long maxWaitMs) {
        if (!LLMEnabled) {
            return current.getWords();
        }
        synchronized (sentenceLock) {
            long deadline = System.currentTimeMillis() + Math.max(0L, maxWaitMs);
            while (GENERATING.equals(current.Sentence) && maxWaitMs > 0) {
                long remaining = deadline - System.currentTimeMillis();
                if (remaining <= 0) break;
                try {
                    sentenceLock.wait(Math.min(remaining, 100L));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            String resolved = current.Sentence;
            if (resolved == null || resolved.trim().isEmpty() || GENERATING.equals(resolved.trim())) {
                String fallbackLang = activeHinglishDetector().resolve(language, current.Words, context, lastSpokenLanguage);
                resolved = GemmaManager.Companion.fallbackSentence(current.getWords(), fallbackLang, context);
                current.Sentence = resolved;
            }
            return resolved;
        }
    }

    void utterText() {
        cancelLiveAutoUtter();
        long waitMs = (mContext != null) ? sentenceResolveTimeoutMs : Math.min(sentenceResolveTimeoutMs, 200L);
        String text = resolveFinalSentence(waitMs);
        updateDisplays();
        speak(text);
        learnUtterance(text);
        if (BolnaManager.getInstance().hasPendingLiveTurn() && BolnaManager.getInstance().completeLiveTurn(text)) {
            keyboardData.finished = false;
            updateDisplays();
            notifyDisplayUpdate();
        }
        TypingTest.onSpoken(text, LLMEnabled ? TypingTest.MODE_GAZE_LLM : TypingTest.MODE_GAZE_AMBIGUOUS);
    }

    void callViaBolna() {
        cancelLiveAutoUtter();
        long waitMs = (mContext != null) ? sentenceResolveTimeoutMs : Math.min(sentenceResolveTimeoutMs, 200L);
        String text = resolveFinalSentence(waitMs);
        updateDisplays();
        String rawKeywords = current.getWords();
        learnUtterance(text);
        if (BolnaManager.getInstance().hasPendingLiveTurn() && BolnaManager.getInstance().completeLiveTurn(text)) {
            speak(text);
            keyboardData.finished = false;
            updateDisplays();
            notifyDisplayUpdate();
            return;
        }
        if (mContext != null) {
            BolnaManager.getInstance().triggerOutboundCall(mContext, text, rawKeywords, language, null, callTone());
        }
    }

    // The voice follows the sentence: Hinglish is spoken by the Hindi voice even with Language = English.
    private String speak(String text) {
        String voice = activeHinglishDetector().resolveText(language, text, lastSpokenLanguage);
        if (audioManager != null) {
            audioManager.speakText(text, voice); // on-device speech
        }
        if (text != null && !text.trim().isEmpty() && !GENERATING.equals(text)) {
            lastSpokenLanguage = voice;
            blurryInput.setLastSpokenLanguage(voice);
            HinglishDetector.rememberSpoken(mContext, voice);
        }
        return voice;
    }

    // Speaking is the confirmation that the words were right, so that is when they are learned.
    private void learnUtterance(String spoken) {
        if (personalLexicon == null || current.Words.isEmpty() || spoken == null || GENERATING.equals(spoken)) return;
        String signature = current.getWords() + "|" + spoken;
        if (signature.equals(lastLearned)) return;
        lastLearned = signature;
        personalLexicon.recordUtterance(new ArrayList<>(current.Words), spoken);
    }

    public void clearText() {
        cancelLiveAutoUtter();
        current.clearAll();
        wordPredictions = new ArrayList<>();
        contextTopicWords = new ArrayList<>();
        llmContextWords = new ArrayList<>();
        llmWordsRequestedFor = "";
        context = "";
        keyboardData.finished = false;
        chosenTone = null;
        mode = 1;
        currentPage = 1;
        blurryInput.setContextWords(new ArrayList<>());
        updateDisplays();
        notifyDisplayUpdate();
    }

    public void finishTypingTest() {
        TypingTest.onSpoken(LLMEnabled ? current.Sentence : current.getWords(),
                LLMEnabled ? TypingTest.MODE_GAZE_LLM : TypingTest.MODE_GAZE_AMBIGUOUS);
    }

    public TextInfo getCurrent() {
        return current;
    }

    public int getMode() {
        return mode;
    }

    public void setMode(int mode) {
        this.mode = mode;
        updateDisplays();
    }

    public void onDestroy() {
        cancelLiveAutoUtter();
        if (mContext != null && mMessageReceiver != null) {
            try {
                LocalBroadcastManager.getInstance(mContext).unregisterReceiver(mMessageReceiver);
                if (BuildConfig.DEBUG) mContext.unregisterReceiver(debugSpeakReceiver);
            } catch (Exception e) {
                Log.w("TextEntryManager", "Error unregistering receiver", e);
            }
        }
        if (audioManager != null) {
            audioManager.destroy();
        }
    }
}
