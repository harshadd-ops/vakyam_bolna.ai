package com.demo.opencv;
import android.content.Context;

import com.demo.opencv.other.ClinicalData;
import com.demo.opencv.vision.DetectionOutput;

import org.json.JSONException;
import org.opencv.core.Mat;

import java.io.IOException;

public interface ContractInterface {
    interface View {
        void updateLiveData(AppLiveData appLiveData);
        void openTextEntry();
        void openSettings();
        void openClinician();
        void openCalibration();
        void openQuickChat();
        void openSpell();
        void openCallChooser(); // Home, look up: who should Bolna call?
        void onHomeNeedsCalibration(); // a home glance finished before this session was calibrated
        void onSentenceForPatient(String sentence); // said into the microphone or typed as context
        void requestSosConfirmation(String sentence); // ask "Call for emergency help now?" on the Yes/No screen
        default void onDistressPhrase(int category, int index) {} // Quick chat pain, cold, bathroom...: offer to call someone
        default void onMicError(boolean recognitionUnavailable) {} // Talk's microphone heard nothing usable, or cannot recognise speech now
        void requestCaregiverCall(); // initiate call to caregiver from Quick Chat
    }

    interface Model {
        void analyzeGazeOutput(); // method that runs with new user gaze input
        void initialize(Context context, Context applicationContext) throws IOException; // method to initialize models in the database (OpenCV, TensorFlow Lite, ChatGPT, etc.)
        void updateCalibrationTemplates();
        DetectionOutput classifyGaze(Mat rgbMat); // determine gaze code with output
        void setFaceRoiDetection(boolean enabled); // run ML Kit on a crop around the last face
    }

    interface Presenter {
        void onDestroy(); // method to destroy lifecycle of MainActivity
        void onFrame(Mat rgbMat); // runs every frame
        void initialize(Context context, Context applicationContext) throws IOException, JSONException; // method to initialize presenter/model
        void updateCalibration();
        boolean getPresenterState();
        ClinicalData getClinicalData();
        void setMode(String value);
        String getMode();
        void onGazeButtonClicked(int input);
        void onRecordButtonClicked();
        void setFaceRoiDetection(boolean enabled);
        void speakCaregiverMessage(String text);
        void speakPatientText(String text); // in the voice of the patient's language
        void setGazeInputPaused(boolean paused); // eye gestures stop selecting while another screen reads the eyes
        default boolean isGazeInputPaused() { return false; }
        default void setRestPaused(boolean paused) {} // the patient is resting: no eye gesture selects anything
        default void setInputBlocked(String reason, boolean blocked) {} // a full-screen overlay (call, caption) reads the eyes
        void noteSelection(); // the short beep that confirms a deliberate selection
        default boolean isCalibratedInSession() { return false; }
        void finishTypingTest();
        void clearText(); // empty the text box of every gaze text-entry mode
        void onCallerMessage(String message); // a caregiver's reply from a Bolna call, shown as context
    }
}
