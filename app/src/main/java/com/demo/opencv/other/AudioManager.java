package com.demo.opencv.other;

import android.content.Context;
import android.content.Intent;
import android.media.MediaRecorder;
import android.os.Bundle;
import android.speech.RecognitionListener;
import android.speech.RecognizerIntent;
import android.speech.SpeechRecognizer;
import android.util.Log;

import java.io.File;
import java.util.ArrayList;

/** Listens to the caregiver's voice; speaking goes through the shared {@link SpeechService}. */
public class AudioManager {
    private SpeechRecognizer speechRecognizer;
    private final OfflineSpeechRecognizer offlineSpeechRecognizer = new OfflineSpeechRecognizer(); // on-device fallback
    private Context appContext;
    private SpeechService speech;
    private boolean offlineListening = false;
    MediaRecorder recorder;
    private String fileName;
    String finalText;

    public interface AudioManagerListener {
        void onAudioUpdated(String key, String value);
    }
    AudioManager.AudioManagerListener audioManagerListener;

    public void setAudioManagerListener(AudioManagerListener audioManagerListener) {
        this.audioManagerListener = audioManagerListener;
    }

    public void initialize(Context mContext) {
        if (mContext == null) return;

        appContext = mContext.getApplicationContext();
        speech = SpeechService.get(appContext);

        File cacheDir = mContext.getExternalCacheDir();
        if (cacheDir == null) {
            cacheDir = mContext.getCacheDir();
        }
        if (cacheDir != null) {
            fileName = new File(cacheDir, "contextAudio.3gp").getAbsolutePath();
        }

        setSpeechRecognizer(mContext); // set speech to text

        offlineSpeechRecognizer.init(mContext); // cheap: the model is only loaded on first offline use
        offlineSpeechRecognizer.setListener(new OfflineSpeechRecognizer.Listener() {
            @Override
            public void onResult(String text) {
                offlineListening = false;
                finalText = text;
                if (audioManagerListener != null) {
                    audioManagerListener.onAudioUpdated("Context", finalText);
                }
            }

            @Override
            public void onError(String error) {
                offlineListening = false;
                if (audioManagerListener != null) {
                    audioManagerListener.onAudioUpdated("Error", error);
                }
            }
        });
    }

    public void setLanguage(String language) {
        if (speech != null) speech.setDefaultLanguage("Hinglish".equals(language) ? "Hinglish" : "English");
    }

    // Indian English recognition copes with Indian accents and writes Hindi speech in English letters,
    // so the caregiver's words stay Roman-script for the keyboard and the LLM in both languages
    private final String speechLang = "en-IN";

    /** Speaks in the voice chosen by {@link #setLanguage}; calibration prompts and caregiver messages use this. */
    public void speakText(String text) {
        speakText(text, null);
    }

    /** Speaks in the voice for [language] ("Hinglish" or "English"); see {@link SpeechService}. */
    public void speakText(String text, String language) {
        if (speech == null || text == null || text.trim().isEmpty()) return;
        Log.d("AudioManager", "Speaking (" + language + "): " + text);
        speech.speak(text, language, SpeechService.Priority.NORMAL);
    }

    /** Spoken even while the patient rests: sensor warnings and call problems for the caregiver. */
    public void speakAlert(String text) {
        if (speech == null || text == null || text.trim().isEmpty()) return;
        speech.speak(text, null, SpeechService.Priority.ALERT);
    }

    public void stopSpeaking() {
        if (speech != null) speech.stop();
    }

    public void startRecording() {
        if (fileName == null) return;
        try {
            if (recorder != null) {
                recorder.release();
            }
            recorder = new MediaRecorder();
            recorder.setAudioSource(MediaRecorder.AudioSource.MIC);
            recorder.setOutputFormat(MediaRecorder.OutputFormat.THREE_GPP);
            recorder.setOutputFile(fileName);
            recorder.setAudioEncoder(MediaRecorder.AudioEncoder.AMR_NB);
            recorder.prepare();
            recorder.start();
        } catch (Exception e) {
            Log.e("AudioManager", "prepare() or start() failed", e);
            if (recorder != null) {
                recorder.release();
                recorder = null;
            }
        }
    }

    public void stopRecording() {
        if (recorder != null) {
            try {
                recorder.stop();
            } catch (Exception e) {
                Log.e("AudioManager", "recorder stop failed", e);
            } finally {
                recorder.release();
                recorder = null;
            }
        }
    }

    public void startListening() {
        // Online keeps the system recognizer; offline (or a phone with no system recognizer) uses the on-device model
        boolean useOffline = offlineSpeechRecognizer.isAvailable()
                && (speechRecognizer == null || !NetworkUtils.isOnline(appContext));
        if (useOffline) {
            startOfflineListening();
            return;
        }
        if (speechRecognizer == null) return;
        Log.d("AudioManager", "Online mode detected: Using standard Android SpeechRecognizer");
        try {
            Intent intent = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM);
            intent.putExtra(RecognizerIntent.EXTRA_LANGUAGE, speechLang);
            speechRecognizer.startListening(intent);
        } catch (Exception e) {
            Log.e("AudioManager", "startListening error", e);
        }
    }

    private void startOfflineListening() {
        Log.d("AudioManager", "Routing to on-device ASR");
        offlineListening = true;
        offlineSpeechRecognizer.setLanguage(speechLang);
        offlineSpeechRecognizer.startListening();
    }

    // The system recognizer could not reach its service or has no language pack, as opposed to simply hearing nothing
    public static boolean isServiceFailure(int error) {
        return error == SpeechRecognizer.ERROR_NETWORK
                || error == SpeechRecognizer.ERROR_NETWORK_TIMEOUT
                || error == SpeechRecognizer.ERROR_SERVER
                || error == SpeechRecognizer.ERROR_SERVER_DISCONNECTED
                || error == SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED
                || error == SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE;
    }

    public void stopListening() {
        if (offlineListening) {
            offlineSpeechRecognizer.stopListening(); // the captured audio is still transcribed
            return;
        }
        if (speechRecognizer != null) {
            try {
                speechRecognizer.stopListening();
            } catch (Exception e) {
                Log.e("AudioManager", "stopListening error", e);
            }
        }
    }

    public void setSpeechRecognizer(Context context) {
        if (context == null) return;
        try {
            if (SpeechRecognizer.isRecognitionAvailable(context)) {
                speechRecognizer = SpeechRecognizer.createSpeechRecognizer(context);
                speechRecognizer.setRecognitionListener(new RecognitionListener() {
                    @Override
                    public void onReadyForSpeech(Bundle params) { }

                    @Override
                    public void onBeginningOfSpeech() { }

                    @Override
                    public void onRmsChanged(float rmsdB) { }

                    @Override
                    public void onBufferReceived(byte[] buffer) { }

                    @Override
                    public void onEndOfSpeech() { }

                    @Override
                    public void onError(int error) {
                        Log.e("AudioManager", "Speech recognition error: " + error);
                        if (isServiceFailure(error) && offlineSpeechRecognizer.isAvailable()) {
                            speechRecognizer.cancel(); // make sure the microphone is free before recording locally
                            startOfflineListening();
                            return;
                        }
                        if (audioManagerListener != null) {
                            audioManagerListener.onAudioUpdated("Error", String.valueOf(error));
                        }
                    }

                    @Override
                    public void onResults(Bundle results) {
                        if (results == null) return;
                        ArrayList<String> matches = results.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                        if (matches != null && !matches.isEmpty()) {
                            finalText = matches.get(0).toLowerCase();
                            if (audioManagerListener != null) {
                                audioManagerListener.onAudioUpdated("Context", finalText);
                            }
                            Log.d("AudioManager", "Text recognized: " + finalText);
                        } else {
                            Log.d("AudioManager", "No recognized text");
                        }
                    }

                    @Override
                    public void onPartialResults(Bundle partialResults) { }

                    @Override
                    public void onEvent(int eventType, Bundle params) { }
                });
            }
        } catch (Exception e) {
            Log.e("AudioManager", "Failed to initialize SpeechRecognizer", e);
        }
    }

    public boolean isTtsReady() {
        return speech != null && speech.isReady();
    }

    /** Releases the microphone; the shared voice lives on for other screens. */
    public void destroy() {
        try {
            if (speechRecognizer != null) {
                speechRecognizer.destroy();
                speechRecognizer = null;
            }
        } catch (Exception e) {
            Log.e("AudioManager", "Error destroying speech recognizer", e);
        }
        offlineSpeechRecognizer.destroy();
        offlineListening = false;
        try {
            if (recorder != null) {
                recorder.release();
                recorder = null;
            }
        } catch (Exception e) {
            Log.e("AudioManager", "Error releasing recorder", e);
        }
    }
}
