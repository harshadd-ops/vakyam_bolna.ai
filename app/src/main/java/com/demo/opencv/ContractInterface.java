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
        void onSentenceForPatient(String sentence); // said into the microphone or typed as context
        void requestSosConfirmation(String sentence); // ask "Call for emergency help now?" on the Yes/No screen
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
        default boolean isCalibratedInSession() { return false; }
        void finishTypingTest();
        void clearText(); // empty the text box of every gaze text-entry mode
        void onCallerMessage(String message); // a caregiver's reply from a Bolna call, shown as context
    }
}
