package com.demo.opencv;

import android.app.Application;
import android.content.Context;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Build;
import android.util.Log;

import androidx.appcompat.app.AppCompatDelegate;
import androidx.datastore.preferences.core.MutablePreferences;
import androidx.datastore.preferences.core.Preferences;
import androidx.datastore.preferences.core.PreferencesKeys;
import androidx.datastore.preferences.rxjava2.RxPreferenceDataStoreBuilder;
import androidx.datastore.rxjava2.RxDataStore;

import com.demo.opencv.metrics.TypingTest;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import io.reactivex.Flowable;
import io.reactivex.Single;

public class UserDataManager extends Application {
    RxDataStore<androidx.datastore.preferences.core.Preferences> dataStore;
    Map<String, String> defaultSettings = new HashMap<>();
    Context mContext;
    // Values
    private String textEntryContext = ""; // the conversation context from text-entry mode
    private int lightingThreshold = 0; // lighting threshold
    private int textEntryMode = 2;
    private int calibrationState = -1; // -1 = idle
    public final int calibrationTemplateNum = 6;
    private int sensitivity = 20;
    private String language = "English";
    private String themeMode = "light";
    private String bolnaApiKey = "";
    private String bolnaAgentId = "";
    private String bolnaCaregiverPhone = "";
    private String bolnaPatientName = "Patient";
    // The rest of the Bolna settings, by data store key; read once in getSettings(), kept in memory after.
    private final Map<String, String> bolnaSettings = new HashMap<>();
    static final String[][] BOLNA_DEFAULTS = {
            {"GeminiApiKey", ""},
            {"SarvamApiKey", ""},
            {"BolnaInboundAgentId", ""},
            {"BolnaEmergencyPhone", ""},
            {"BolnaFromPhone", ""},
            {"BolnaCaregiverName", ""},
            {"BolnaEmergencyName", ""},
            {"BolnaCallLanguage", "hi"},
            {"BolnaVoiceId", "simran"},
            {"BolnaAlertWebhookUrl", ""},
            {"BolnaLiveBridgeUrl", ""},
            {"BolnaPhoneNumberId", ""},
            {"BolnaReplyByCall", "true"},
            {"BolnaInboundMonitor", "false"},
            {"BolnaDemoMode", "false"},
            {"BolnaAgentFingerprint", ""},
            {"BolnaDispositionsFor", ""},
            {"BolnaInboundSeen", ""},
    };

    private Bitmap[] leftCalibrationData;
    private Bitmap[] rightCalibrationData;
    String[] leftEyeFileNames = {"left_straight", "left_left", "left_right", "left_up", "left_left_up", "left_right_up"};
    String[] rightEyeFileNames = {"right_straight", "right_left", "right_right", "right_up", "right_left_up", "right_right_up"};
    private final String[] reference = {"Straight", "Left", "Right", "Up", "Down", "Closed", "Left Up", "Right Up"};
    @Override
    public void onCreate() { // initialize the shared preferences
        super.onCreate();
        mContext = this;
        dataStore = new RxPreferenceDataStoreBuilder(this, "settings").build();

        // set up default settings
        defaultSettings.put("Language", "English");
        defaultSettings.put("Theme", "light");
        defaultSettings.put("LightingThreshold", "0");
        defaultSettings.put("TextEntryMode", "2");
        defaultSettings.put("Sensitivity", "20");
        defaultSettings.put("BolnaApiKey", "");
        defaultSettings.put("BolnaAgentId", "");
        defaultSettings.put("BolnaCaregiverPhone", "");
        defaultSettings.put("BolnaPatientName", "Patient");
        for (String[] entry : BOLNA_DEFAULTS) defaultSettings.put(entry[0], entry[1]);

        themeMode = "light";
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO);

        TypingTest.attach(this);
    }


    private int parseIntOrDefault(String value, int defaultValue) {
        if (value == null) return defaultValue;
        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    public void getSettings() {
        // get string values
        language = getString("Language");
        themeMode = "light";
        // Hindi used to be typed in Devanagari; it is now Hinglish, Hindi in English letters
        if ("Hindi".equals(language)) setLanguage("Hinglish");
        else if (!"Hinglish".equals(language)) language = "English"; // a saved language that is no longer offered
        lightingThreshold = parseIntOrDefault(getString("LightingThreshold"), 0);
        textEntryMode = parseIntOrDefault(getString("TextEntryMode"), 2);
        sensitivity = parseIntOrDefault(getString("Sensitivity"), 20);
        bolnaApiKey = getString("BolnaApiKey");
        bolnaAgentId = getString("BolnaAgentId");
        bolnaCaregiverPhone = getString("BolnaCaregiverPhone");
        String savedPatientName = getString("BolnaPatientName");
        bolnaPatientName = (savedPatientName != null && !savedPatientName.trim().isEmpty()) ? savedPatientName : "Patient";
        for (String[] entry : BOLNA_DEFAULTS) bolnaSettings.put(entry[0], getString(entry[0]));
        String buildBridgeUrl = BuildConfig.BOLNA_LIVE_BRIDGE_URL != null ? BuildConfig.BOLNA_LIVE_BRIDGE_URL.trim() : "";
        if (!buildBridgeUrl.isEmpty() && !buildBridgeUrl.equals(bolnaSettings.get("BolnaLiveBridgeUrl"))) {
            setBolnaLiveBridgeUrl(buildBridgeUrl);
        }
        // Ensure real calling is enabled by default when API credentials exist
        if (!BuildConfig.BOLNA_API_KEY.isEmpty() && isBolnaDemoMode()) {
            setBolnaDemoMode(false);
        }

        // get calibration files
        if (getCalibrationFiles(mContext, leftEyeFileNames) != null) {
            leftCalibrationData = getCalibrationFiles(mContext, leftEyeFileNames);
        } else {
            leftCalibrationData = new Bitmap[6];
        }
        if (getCalibrationFiles(mContext, rightEyeFileNames) != null) {
            rightCalibrationData = getCalibrationFiles(mContext, rightEyeFileNames);
        } else {
            rightCalibrationData = new Bitmap[6];
        }
    }

    public String getString(String name) { // read
        try {
            Preferences.Key<String> preference = PreferencesKeys.stringKey(name);
            Flowable<String> flowable = dataStore.data().map(prefs -> {
                if (prefs.get(preference) != null) { // data found
                    return prefs.get(preference);
                } else { // data not found, set to default
                    String defaultValue = defaultSettings.get(name);
                    Log.d("UserSettings", "Data not found for " + name + ", setting default value to " + defaultValue);
                    setString(name, defaultValue); // init data store
                    return defaultValue != null ? defaultValue : "";
                }
            });
            String result = flowable.firstElement().blockingGet();
            if (result != null) {
                Log.d("UserSettings", "Value of " + name + " is " + result);
                return result;
            }
        } catch (Exception e) {
            Log.e("UserSettings", "Error reading " + name + ", using default", e);
        }
        String fallback = defaultSettings.get(name);
        return fallback != null ? fallback : "";
    }

    public void setString(String name, String value) { // write
        if (dataStore == null) return;
        Preferences.Key<String> preference = PreferencesKeys.stringKey(name); // get the key first
        dataStore.updateDataAsync(prefsIn -> { // update the result
            MutablePreferences mutablePreferences = prefsIn.toMutablePreferences();
            String currentString = prefsIn.get(preference);
            Log.d("UserSettings", "Changed " + name + " from " + currentString + " to " + value);
            mutablePreferences.set(preference, value);
            return Single.just(mutablePreferences);
        });
    }

    public void storeCalibrationFiles(Context context, String[] fileNames, Bitmap[] bitmaps) {
        File directory = context.getFilesDir();
        for (int i = 0; i < fileNames.length; i++) {
            File file = new File(directory, fileNames[i]);
            try {
                FileOutputStream fos = new FileOutputStream(file);
                bitmaps[i].compress(Bitmap.CompressFormat.PNG, 100, fos);
                fos.flush();
                fos.close();
            } catch (IOException e) {
                e.printStackTrace();
                return;
            }
        }
    }

    public boolean checkCalibrationFiles() { // check validity of calibration files
        if (leftCalibrationData == null || rightCalibrationData == null) return false;
        if (leftCalibrationData.length != calibrationTemplateNum || rightCalibrationData.length != calibrationTemplateNum) return false;
        else {
            for (int i = 0; i < calibrationTemplateNum; i++) {
                if (leftCalibrationData[i] == null || rightCalibrationData[i] == null) return false;
            }
        }
        return true;
    }

    public void storeCalibrationFile(Context context, String fileName, Bitmap bitmap) {
        File directory = context.getFilesDir();
        File file = new File(directory, fileName);
        try {
            FileOutputStream fos = new FileOutputStream(file);
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, fos);
            fos.flush();
            fos.close();
        } catch (IOException e) {
            e.printStackTrace();
        }
    }

    public Bitmap[] getCalibrationFiles(Context context, String[] fileNames) {

        BitmapFactory.Options options = new BitmapFactory.Options();
        Bitmap[] bitmaps = new Bitmap[fileNames.length];
        File internalStorageDir = context.getFilesDir();
        String internalStoragePath = internalStorageDir.getAbsolutePath();

        options.inPreferredConfig = Bitmap.Config.ARGB_8888;

        for (int i = 0; i < fileNames.length; i++) {
            String imagePath = internalStoragePath + File.separator + fileNames[i];
            File file = new File(imagePath);
            if (file.exists()) { // the file exists
                bitmaps[i] = BitmapFactory.decodeFile(file.getAbsolutePath(), options);
            } else { // some or all calibration data are missing
                return null;
            }
        }
        return bitmaps;
    }

    public String gazeIndexToString(int index) {
        if (reference == null || index < 0 || index >= reference.length) {
            return "Unknown (" + index + ")";
        }
        return reference[index];
    }

    // Getter and Setter
    public boolean isLightTheme() { return true; }

    /** The app has one palette. A saved dark choice is left on disk and ignored. */
    public void setThemeMode(String mode) {
        themeMode = "light";
        if (dataStore == null) return;
        try {
            Preferences.Key<String> theme = PreferencesKeys.stringKey("Theme");
            Preferences.Key<String> chosen = PreferencesKeys.stringKey("ThemeChosen");
            dataStore.updateDataAsync(prefsIn -> {
                MutablePreferences mutable = prefsIn.toMutablePreferences();
                mutable.set(theme, themeMode);
                mutable.set(chosen, "true");
                return Single.just(mutable);
            }).blockingGet();
        } catch (Exception e) {
            Log.e("UserSettings", "Theme save failed", e);
            setString("Theme", themeMode);
            setString("ThemeChosen", "true");
        }
    }

    private String peekString(String name) {
        if (dataStore == null) return "";
        try {
            Preferences.Key<String> preference = PreferencesKeys.stringKey(name);
            String value = dataStore.data().map(prefs -> {
                String saved = prefs.get(preference);
                return saved == null ? "" : saved;
            }).firstElement().blockingGet();
            return value == null ? "" : value;
        } catch (Exception e) {
            Log.e("UserSettings", "Error reading " + name, e);
            return "";
        }
    }

    private void writeNow(String name, String value) {
        if (dataStore == null) return;
        Preferences.Key<String> preference = PreferencesKeys.stringKey(name);
        dataStore.updateDataAsync(prefsIn -> {
            MutablePreferences mutable = prefsIn.toMutablePreferences();
            mutable.set(preference, value);
            return Single.just(mutable);
        }).blockingGet();
    }

    public String getLanguage() {return language; }
    public void setLanguage(String language) {
        this.language = language;
        setString("Language", language);
    }

    public int getCalibrationState() {
        return calibrationState;
    }

    public void setCalibrationState(int calibrationState) {
        this.calibrationState = calibrationState;
    }

    public String getTextEntryContext() {
        return textEntryContext;
    }
    public void setTextEntryContext(String textEntryContext) {
        this.textEntryContext = textEntryContext;
    }

    public int getLightingThreshold() {
        return lightingThreshold;
    }
    public void setLightingThreshold(int lightingThreshold) {
        this.lightingThreshold = lightingThreshold;
        setString("LightingThreshold", Integer.toString(lightingThreshold));
    }

    public int getTextEntryMode() {
        return textEntryMode;
    }
    public void setTextEntryMode(int textEntryMode) {
        this.textEntryMode = textEntryMode;
        setString("TextEntryMode", Integer.toString(textEntryMode));
    }

    public int getSensitivity() {
        return sensitivity;
    }
    public void setSensitivity(int sensitivity) {
        this.sensitivity = sensitivity;
        setString("Sensitivity", Integer.toString(sensitivity));
    }

    public Bitmap[] getLeftCalibrationData() {
        return leftCalibrationData;
    }
    public void setLeftCalibrationData(Bitmap leftCalibrationData, int index) {
        if (this.leftCalibrationData == null || index < 0 || index >= this.leftCalibrationData.length) return;
        this.leftCalibrationData[index] = leftCalibrationData;
        if (leftEyeFileNames != null && index < leftEyeFileNames.length && leftCalibrationData != null && mContext != null) {
            storeCalibrationFile(mContext, leftEyeFileNames[index], leftCalibrationData);
        }
    }

    public Bitmap[] getRightCalibrationData() {
        return rightCalibrationData;
    }

    public void setRightCalibrationData(Bitmap rightCalibrationData, int index) {
        if (this.rightCalibrationData == null || index < 0 || index >= this.rightCalibrationData.length) return;
        this.rightCalibrationData[index] = rightCalibrationData;
        if (rightEyeFileNames != null && index < rightEyeFileNames.length && rightCalibrationData != null && mContext != null) {
            storeCalibrationFile(mContext, rightEyeFileNames[index], rightCalibrationData);
        }
    }

    public String getBolnaApiKey() {
        return bolnaApiKey != null ? bolnaApiKey : "";
    }

    public void setBolnaApiKey(String bolnaApiKey) {
        this.bolnaApiKey = bolnaApiKey != null ? bolnaApiKey.trim() : "";
        setString("BolnaApiKey", this.bolnaApiKey);
    }

    public String getBolnaAgentId() {
        return bolnaAgentId != null ? bolnaAgentId : "";
    }

    public void setBolnaAgentId(String bolnaAgentId) {
        this.bolnaAgentId = bolnaAgentId != null ? bolnaAgentId.trim() : "";
        setString("BolnaAgentId", this.bolnaAgentId);
    }

    public String getBolnaCaregiverPhone() {
        return bolnaCaregiverPhone != null ? bolnaCaregiverPhone : "";
    }

    public void setBolnaCaregiverPhone(String bolnaCaregiverPhone) {
        this.bolnaCaregiverPhone = bolnaCaregiverPhone != null ? bolnaCaregiverPhone.trim() : "";
        setString("BolnaCaregiverPhone", this.bolnaCaregiverPhone);
    }

    public String getBolnaPatientName() {
        return (bolnaPatientName != null && !bolnaPatientName.trim().isEmpty()) ? bolnaPatientName : "Patient";
    }

    public void setBolnaPatientName(String bolnaPatientName) {
        String cleaned = bolnaPatientName != null ? bolnaPatientName.trim() : "";
        this.bolnaPatientName = cleaned.isEmpty() ? "Patient" : cleaned;
        setString("BolnaPatientName", this.bolnaPatientName);
    }

    // ---- Bolna call settings beyond the four above

    private String bolnaSetting(String key) {
        String value = bolnaSettings.get(key);
        if (value != null) return value;
        for (String[] entry : BOLNA_DEFAULTS) if (entry[0].equals(key)) return entry[1];
        return "";
    }

    private void setBolnaSetting(String key, String value) {
        String cleaned = value != null ? value.trim() : "";
        bolnaSettings.put(key, cleaned);
        setString(key, cleaned);
    }

    /** The saved key, or the debug-build default from local.properties / .env (never committed). */
    public String getEffectiveBolnaApiKey() {
        String saved = getBolnaApiKey().trim();
        return !saved.isEmpty() ? saved : BuildConfig.BOLNA_API_KEY;
    }

    public String getGeminiApiKey() { return bolnaSetting("GeminiApiKey"); }
    public void setGeminiApiKey(String v) { setBolnaSetting("GeminiApiKey", v); }

    /** The saved Gemini key, or the debug-build default from local.properties / .env (never committed). */
    public String getEffectiveGeminiApiKey() {
        String saved = getGeminiApiKey().trim();
        return !saved.isEmpty() ? saved : BuildConfig.GEMINI_API_KEY;
    }

    public String getSarvamApiKey() { return bolnaSetting("SarvamApiKey"); }
    public void setSarvamApiKey(String v) { setBolnaSetting("SarvamApiKey", v); }

    /** The saved Sarvam key, or the debug-build default from local.properties / .env (never committed). */
    public String getEffectiveSarvamApiKey() {
        String saved = getSarvamApiKey().trim();
        return !saved.isEmpty() ? saved : BuildConfig.SARVAM_API_KEY;
    }

    /** The saved outbound agent ID, or the pre-provisioned debug-build default from local.properties / .env. */
    public String getEffectiveBolnaAgentId() {
        String saved = getBolnaAgentId().trim();
        return !saved.isEmpty() ? saved : BuildConfig.BOLNA_AGENT_ID;
    }

    public String getBolnaInboundAgentId() { return bolnaSetting("BolnaInboundAgentId"); }
    public void setBolnaInboundAgentId(String v) { setBolnaSetting("BolnaInboundAgentId", v); }

    /** The saved inbound agent ID, or the pre-provisioned debug-build default from local.properties / .env. */
    public String getEffectiveBolnaInboundAgentId() {
        String saved = getBolnaInboundAgentId().trim();
        return !saved.isEmpty() ? saved : BuildConfig.BOLNA_INBOUND_AGENT_ID;
    }

    /** The saved caregiver phone, or the verified debug-build default from local.properties / .env. */
    public String getEffectiveBolnaCaregiverPhone() {
        String saved = getBolnaCaregiverPhone().trim();
        return !saved.isEmpty() ? saved : BuildConfig.BOLNA_CAREGIVER_PHONE;
    }

    /** Family member or doctor: the SOS transfer target, and dialled directly if the caregiver misses an SOS. */
    public String getBolnaEmergencyPhone() { return bolnaSetting("BolnaEmergencyPhone"); }
    public void setBolnaEmergencyPhone(String v) { setBolnaSetting("BolnaEmergencyPhone", v); }

    /** The saved emergency phone, or the verified debug-build default from local.properties / .env. */
    public String getEffectiveBolnaEmergencyPhone() {
        String saved = getBolnaEmergencyPhone().trim();
        return !saved.isEmpty() ? saved : BuildConfig.BOLNA_EMERGENCY_PHONE;
    }

    public String getBolnaFromPhone() { return bolnaSetting("BolnaFromPhone"); }
    public void setBolnaFromPhone(String v) { setBolnaSetting("BolnaFromPhone", v); }

    /** Who answers the caregiver phone, shown on the call chooser and greeted by name on calls. */
    public String getBolnaCaregiverName() { return bolnaSetting("BolnaCaregiverName"); }
    public void setBolnaCaregiverName(String v) { setBolnaSetting("BolnaCaregiverName", v); }

    /** Who answers the family / emergency phone. */
    public String getBolnaEmergencyName() { return bolnaSetting("BolnaEmergencyName"); }
    public void setBolnaEmergencyName(String v) { setBolnaSetting("BolnaEmergencyName", v); }

    /** ISO 639-1 code of the call language (hi, en, mr, ta, te, bn, gu, kn, ml, pa, od). */
    public String getBolnaCallLanguage() { return bolnaSetting("BolnaCallLanguage"); }
    public void setBolnaCallLanguage(String v) { setBolnaSetting("BolnaCallLanguage", v); }

    public String getBolnaVoiceId() { return bolnaSetting("BolnaVoiceId"); }
    public void setBolnaVoiceId(String v) { setBolnaSetting("BolnaVoiceId", v); }

    public String getBolnaAlertWebhookUrl() { return bolnaSetting("BolnaAlertWebhookUrl"); }
    public void setBolnaAlertWebhookUrl(String v) { setBolnaSetting("BolnaAlertWebhookUrl", v); }

    public String getBolnaLiveBridgeUrl() { return bolnaSetting("BolnaLiveBridgeUrl"); }
    public void setBolnaLiveBridgeUrl(String v) { setBolnaSetting("BolnaLiveBridgeUrl", v); }

    /** The saved live bridge URL (Cloudflare tunnel / ngrok), or the debug-build default from local.properties / .env. */
    public String getEffectiveBolnaLiveBridgeUrl() {
        String saved = getBolnaLiveBridgeUrl().trim();
        return !saved.isEmpty() ? saved : BuildConfig.BOLNA_LIVE_BRIDGE_URL;
    }

    public String getBolnaPhoneNumberId() { return bolnaSetting("BolnaPhoneNumberId"); }
    public void setBolnaPhoneNumberId(String v) { setBolnaSetting("BolnaPhoneNumberId", v); }

    public boolean isBolnaReplyByCall() { return "true".equals(bolnaSetting("BolnaReplyByCall")); }
    public void setBolnaReplyByCall(boolean on) { setBolnaSetting("BolnaReplyByCall", String.valueOf(on)); }

    public boolean isBolnaInboundMonitor() { return "true".equals(bolnaSetting("BolnaInboundMonitor")); }
    public void setBolnaInboundMonitor(boolean on) { setBolnaSetting("BolnaInboundMonitor", String.valueOf(on)); }

    /** Scripted calls with no network, labelled SIMULATED on screen. */
    public boolean isBolnaDemoMode() { return "true".equals(bolnaSetting("BolnaDemoMode")); }
    public void setBolnaDemoMode(boolean on) { setBolnaSetting("BolnaDemoMode", String.valueOf(on)); }

    public String getBolnaAgentFingerprint() { return bolnaSetting("BolnaAgentFingerprint"); }
    public void setBolnaAgentFingerprint(String v) { setBolnaSetting("BolnaAgentFingerprint", v); }

    /** The agent ids whose post-call extractions have been created, comma separated. */
    public String getBolnaDispositionsFor() { return bolnaSetting("BolnaDispositionsFor"); }
    public void setBolnaDispositionsFor(String v) { setBolnaSetting("BolnaDispositionsFor", v); }

    /** Inbound call ids already shown to the patient, comma separated, newest last. */
    public String getBolnaInboundSeen() { return bolnaSetting("BolnaInboundSeen"); }
    public void setBolnaInboundSeen(String v) { setBolnaSetting("BolnaInboundSeen", v); }
}
