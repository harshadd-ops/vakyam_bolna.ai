package com.demo.opencv;

import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.content.res.Resources;
import android.graphics.ImageFormat;
import android.hardware.camera2.CaptureRequest;
import android.media.Image;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Layout;
import android.util.Log;
import android.util.Range;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.graphics.Typeface;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.annotation.OptIn;
import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.camera2.interop.Camera2Interop;
import androidx.camera.camera2.interop.ExperimentalCamera2Interop;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.ExperimentalGetImage;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageProxy;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.content.res.ResourcesCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.core.widget.TextViewCompat;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.lifecycle.ViewModelProvider;

import com.demo.opencv.AI.BolnaManager;
import com.demo.opencv.AI.BolnaPayloads;
import com.demo.opencv.AI.GemmaManager;
import com.demo.opencv.features.blinkkeyboard.BlinkKeyboard;
import com.demo.opencv.features.blinkkeyboard.EyeClosureEstimator;
import com.demo.opencv.fragments.calibration_display;
import com.demo.opencv.fragments.clinician_mode_display;
import com.demo.opencv.fragments.dev_mode_display;
import com.demo.opencv.fragments.home_page_display;
import com.demo.opencv.fragments.quick_chat_display;
import com.demo.opencv.fragments.text_mode_display;
import com.demo.opencv.metrics.TrialResult;
import com.demo.opencv.metrics.TypingTest;
import com.demo.opencv.metrics.TypingTrial;
import com.demo.opencv.calls.PatientCalls;
import com.demo.opencv.other.ClinicalData;
import com.demo.opencv.other.SpeechService;
import com.demo.opencv.rest.RestController;
import com.demo.opencv.sensors.FrameRateGovernor;
import com.demo.opencv.sensors.SensorBanner;
import com.demo.opencv.sensors.SensorHealthController;
import com.demo.opencv.sensors.SensorHealthSnapshot;
import com.demo.opencv.sensors.SensorSimulation;
import com.demo.opencv.textEntry.HinglishDetector;
import com.demo.opencv.vision.DetectionOutput;
import com.demo.opencv.vision.ImageFormatUtils;
import com.demo.opencv.vision.Model;
import com.demo.opencv.yesno.Answer;
import com.demo.opencv.yesno.YesNoController;
import com.demo.opencv.yesno.YesNoQuestion;
import com.google.common.util.concurrent.ListenableFuture;

import org.json.JSONException;
import org.opencv.core.Mat;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends AppCompatActivity
        implements ContractInterface.View, calibration_display.OnButtonClickListener,
        text_mode_display.TextModeListener,
        quick_chat_display.QuickChatListener, dev_mode_display.SensorTestHost,
        home_page_display.HomeActions

{

    // creating object of Presenter interface in Contract
    ContractInterface.Presenter presenter;

    public ImageView[] images = new ImageView[4];
    private final int REQUEST_CODE_PERMISSIONS = 1001;
    private final int REQUEST_RECORD_AUDIO_PERMISSION = 200;
    private final String[] REQUIRED_PERMISSIONS = new String[]{"android.permission.CAMERA", "android.permission.RECORD_AUDIO"};
    private final ExecutorService cameraExecutor = Executors.newSingleThreadExecutor();
    private UIViewModel viewModel;
    FragmentManager fragmentManager;
    Handler mainHandler = new Handler(Looper.getMainLooper());

    private volatile SensorHealthController sensorController;
    private TextView sensorBanner;
    @Nullable private SensorBanner shownSensorBanner;
    @Nullable private PopupWindow sensorMessage;
    private static final long SENSOR_MESSAGE_MS = 6000;
    private final Runnable dismissSensorMessageTask = this::dismissSensorMessage;
    private View ringLightOverlay;
    private static final long RING_FADE_MS = 800;
    private static final int LOW_LIGHT_MIN_FPS = 15;
    private ProcessCameraProvider cameraProvider;
    private ImageAnalysis boundAnalysis;
    private boolean lowLightCamera = false;

    private volatile YesNoController yesNo;
    private volatile PatientCalls calls;
    private volatile RestController rest;
    private boolean ringWanted = false; // what the light sensor asked for; held back while the patient rests
    private static final long LONG_REST_MS = 10 * 60_000L; // after this, start again from Home with an empty text box
    private View bolnaCallBar;
    private TextView bolnaCallText;
    private Button bolnaCallAction;
    private static final long CALL_BAR_LINGER_MS = 30_000;
    private final Runnable hideCallBar = () -> { if (bolnaCallBar != null) bolnaCallBar.setVisibility(View.GONE); };
    private final BolnaManager.Listener bolnaListener = this::onBolnaUpdate;
    private final EyeClosureEstimator eyeClosure = new EyeClosureEstimator(); // camera thread only
    private View typingTestBar;
    private TextView typingTestText;
    private Button typingTestDone;
    private TypingTrial preparedTrial; // the test the text boxes were last emptied for
    private final TypingTest.Listener typingTestListener = () -> mainHandler.post(this::renderTypingTest);
    private final Runnable typingTestClock = new Runnable() {
        @Override public void run() {
            renderTypingTest();
        }
    };

    private ImageButton homeChromeButton;
    private ImageButton settingsButton;
    private TextView modeTitle;
    private TextView tabQuick;
    private TextView tabTalk;
    private TextView tabCalibrate;
    private View chromeDivider;
    @Nullable private PopupWindow caregiverSheet;
    // Longer than a blink (under 400ms) and longer than the keyboard's closed-eye selection (450ms).
    // Short of a 5-second forced closure, which loses the eyes to the camera and tires the lids.
    // Opening the eyes before this finishes cancels it.
    private static final long HOME_CALIBRATE_HOLD_MS = 1800L;
    private long homeCloseStartedAt = 0L;
    private boolean homeCloseFired = false;
    private int lastHomeAim = Integer.MIN_VALUE;
    private final Runnable restoreCalibrateLabel = () -> {
        if (tabCalibrate != null) tabCalibrate.setText(R.string.Calibration_TopBarTitle);
    };
    private int shownAim = 0;
    private long shownAimAt = 0L;
    private int lastClosePercent = Integer.MIN_VALUE;

    private final RestController.Host restHost = new RestController.Host() {
        @Nullable @Override public FrameRateGovernor frameGovernor() {
            SensorHealthController sensors = sensorController;
            return sensors != null ? sensors.getFrameGovernor() : null;
        }

        @Override public void onRestStarted() {
            if (yesNo != null) yesNo.close();
            if (calls != null) calls.onRestStarted();
            if (caregiverSheet != null && caregiverSheet.isShowing()) caregiverSheet.dismiss();
            dismissSensorMessage();
            showRingOverlay(false);
        }

        @Override public void onAwake(long restedMs) {
            if (calls != null) calls.onAwake();
            setRingLight(ringWanted);
            if (restedMs >= LONG_REST_MS) {
                presenter.clearText();
                if (!"Home".equals(presenter.getMode())) openHome();
            }
        }

        @Override public void onPhoneMoved() {
            String name = ((UserDataManager) getApplication()).getBolnaPatientName();
            SpeechService.get(MainActivity.this).speak(getString(R.string.Rest_PhoneMoved, name), null, SpeechService.Priority.ALERT);
        }
    };

    private final PatientCalls.Host callsHost = new PatientCalls.Host() {
        @Override public void openTalkForReply(@NonNull String said) {
            if (!"Text".equals(presenter.getMode())) openTextEntry();
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                presenter.clearText();
                presenter.onCallerMessage(said);
            });
        }

        @Override public void goHome() {
            if (!"Home".equals(presenter.getMode())) openHome();
        }

        @Override public void showNotice(@NonNull String text, boolean urgent) {
            showCallBar(text, urgent, false);
        }

        @Nullable @Override public String currentMode() {
            return presenter.getMode();
        }

        @Override public boolean isResting() {
            RestController r = rest;
            return r != null && r.isResting();
        }
    };

    private void updateRestAllowed(String mode) {
        RestController r = rest;
        if (r == null) return;
        boolean patientScreen = "Home".equals(mode) || "QuickChat".equals(mode) || "Text".equals(mode);
        r.setAllowed(patientScreen && !TypingTest.isActive());
    }

    private final SensorHealthController.Listener sensorListener = new SensorHealthController.Listener() {
        @Override public void onBannerChanged(@Nullable SensorBanner banner) {
            shownSensorBanner = banner;
            dismissSensorMessage();
            if (banner == null) { sensorBanner.setVisibility(View.GONE); return; }
            setSensorChipCompact(false);
            sensorBanner.setText(banner.getLabelRes());
            sensorBanner.setContentDescription(getString(banner.getLabelRes()));
            sensorBanner.setCompoundDrawablesRelativeWithIntrinsicBounds(banner.getIconRes(), 0, 0, 0);
            sensorBanner.setBackgroundResource(banner.getUrgent() ? R.drawable.bg_status_chip_urgent : R.drawable.bg_status_chip);
            int bannerInk = ContextCompat.getColor(MainActivity.this, banner.getUrgent()
                    ? R.color.vk_on_emergency : R.color.vk_ink);
            sensorBanner.setTextColor(bannerInk);
            TextViewCompat.setCompoundDrawableTintList(sensorBanner, ColorStateList.valueOf(bannerInk));
            sensorBanner.setVisibility(View.VISIBLE);
            // Explain once when it first appears, then stay out of the way as a chip.
            sensorBanner.post(MainActivity.this::showSensorMessage);
        }
        @Override public void onWarmTintChanged(float alpha) {
            // Heat still slows the camera. It no longer paints the screen or says the phone is warm.
        }
        @Override public void onRingLightChanged(boolean on) {
            setRingLight(on);
        }
        @Override public void onSnapshot(@NonNull SensorHealthSnapshot snapshot) {
            if (viewModel != null) viewModel.postSensorHealth(snapshot);
            if (TypingTest.isActive()) TypingTest.setConditions(snapshot.toConditionText());
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        UserDataManager userDataManager = (UserDataManager) getApplication();
        userDataManager.getSettings();
        setLocale(userDataManager.getLanguage());
        setContentView(R.layout.activity_main);
        applySystemBars();
        VakyamStartupSplashView.attachIfFirstLaunch(this);
        // The screen timing out would pause the camera, and with it every eye input.
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        // instantiating object of Presenter Interface
        presenter = new Presenter(this, new Model());

        Log.d("MainActivityVakyam", "initialized");
        try {
            presenter.initialize(this, getApplication()); // initialize presenter
        } catch (IOException | JSONException e) {
            throw new RuntimeException(e);
        }

        if(allPermissionsGranted()){
            startCamera(); //start camera if permission has been granted by user
        } else{
            ActivityCompat.requestPermissions(this, REQUIRED_PERMISSIONS, REQUEST_CODE_PERMISSIONS);
        }
        viewModel = new ViewModelProvider(this).get(UIViewModel.class);
        sensorBanner = findViewById(R.id.sensorBanner);
        sensorBanner.setOnClickListener(v -> {
            if (sensorMessage != null) dismissSensorMessage(); else showSensorMessage();
        });
        // The brand and tabs keep their places; on a narrow screen the chip drops to its icon rather than a cut-off label.
        sensorBanner.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            Layout layout = sensorBanner.getLayout();
            if (layout != null && layout.getLineCount() > 0 && layout.getEllipsisCount(0) > 0) {
                sensorBanner.post(() -> setSensorChipCompact(true));
            }
        });
        ringLightOverlay = findViewById(R.id.ringLightOverlay);
        sensorController = new SensorHealthController(this, presenter, sensorListener);

        yesNo = new YesNoController(this, presenter);
        calls = new PatientCalls(this, presenter, yesNo, callsHost);
        rest = new RestController(this, presenter, restHost); // last: the rest screen covers everything
        bolnaCallBar = findViewById(R.id.bolnaCallBar);
        bolnaCallText = findViewById(R.id.bolnaCallText);
        bolnaCallAction = findViewById(R.id.bolnaCallAction);
        bolnaCallAction.setOnClickListener(v -> {
            if (BolnaManager.getInstance().isCallActive()) {
                BolnaManager.getInstance().stopActiveCall(this, outcome ->
                        Toast.makeText(getApplicationContext(), outcome.getMessage(), Toast.LENGTH_SHORT).show());
            } else {
                hideCallBar.run();
            }
        });
        BolnaManager.getInstance().addListener(bolnaListener);
        typingTestBar = findViewById(R.id.typingTestBar);
        typingTestText = findViewById(R.id.typingTestText);
        typingTestDone = findViewById(R.id.typingTestDone);
        typingTestDone.setOnClickListener(v -> presenter.finishTypingTest());
        findViewById(R.id.typingTestClose).setOnClickListener(v -> TypingTest.clear());
        TypingTest.addListener(typingTestListener);

        fragmentManager = getSupportFragmentManager();
        homeChromeButton = findViewById(R.id.homeChromeButton);
        if (homeChromeButton != null) {
            homeChromeButton.setImageDrawable(new VakyamLogoLockupDrawable());
        }
        settingsButton = findViewById(R.id.settingsButton);
        modeTitle = findViewById(R.id.modeTitle);
        tabQuick = findViewById(R.id.tabQuick);
        tabTalk = findViewById(R.id.tabTalk);
        tabCalibrate = findViewById(R.id.tabCalibrate);
        chromeDivider = findViewById(R.id.chromeDivider);
        homeChromeButton.setOnClickListener(v -> {
            if (!Objects.equals(presenter.getMode(), "Home")) {
                setLocale(userDataManager.getLanguage());
                openHome();
            }
        });
        modeTitle.setOnClickListener(v -> homeChromeButton.performClick());
        tabQuick.setOnClickListener(v -> { if (!"QuickChat".equals(presenter.getMode())) openQuickChat(); });
        tabTalk.setOnClickListener(v -> { if (!"Text".equals(presenter.getMode())) openTextEntry(); });
        tabCalibrate.setOnClickListener(v -> { if (!"Calibration".equals(presenter.getMode())) openCalibration(); });
        settingsButton.setOnClickListener(v -> showCaregiverSheet());

        if (savedInstanceState == null) openHome();
        else restoreMode(savedInstanceState.getString("vk_mode"));
    }

    private void setSensorChipCompact(boolean compact) {
        float density = getResources().getDisplayMetrics().density;
        int start = sensorBanner.getPaddingStart();
        if (compact) sensorBanner.setText(null);
        sensorBanner.setCompoundDrawablePadding(compact ? 0 : Math.round(6 * density));
        sensorBanner.setPaddingRelative(start, 0, compact ? start : Math.round(16 * density), 0);
    }

    private void showSensorMessage() {
        SensorBanner banner = shownSensorBanner;
        if (banner == null || isFinishing() || isDestroyed() || sensorBanner.getWindowToken() == null) return;
        dismissSensorMessage();
        float density = getResources().getDisplayMetrics().density;
        TextView card = new TextView(this);
        card.setText(banner.getMessageRes());
        card.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        card.setLineSpacing(0, 1.15f);
        card.setTextColor(ContextCompat.getColor(this, R.color.vk_ink));
        card.setBackgroundResource(R.drawable.bg_card);
        card.setMaxWidth(Math.round(380 * density));
        int pad = Math.round(16 * density);
        card.setPadding(pad, Math.round(12 * density), pad, Math.round(12 * density));
        card.setOnClickListener(v -> dismissSensorMessage());
        PopupWindow popup = new PopupWindow(card, ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, false);
        popup.setElevation(8 * density);
        popup.setOutsideTouchable(true);
        popup.setOnDismissListener(() -> { if (sensorMessage == popup) sensorMessage = null; });
        sensorMessage = popup;
        popup.showAsDropDown(sensorBanner, 0, Math.round(8 * density), Gravity.END);
        mainHandler.postDelayed(dismissSensorMessageTask, SENSOR_MESSAGE_MS);
    }

    private void dismissSensorMessage() {
        mainHandler.removeCallbacks(dismissSensorMessageTask);
        PopupWindow popup = sensorMessage;
        sensorMessage = null;
        if (popup != null && popup.isShowing()) popup.dismiss();
    }

    private void applyChrome(String mode) {
        updateRestAllowed(mode);
        if (modeTitle == null) return;
        boolean home = "Home".equals(mode);
        int feature = home ? View.GONE : View.VISIBLE;
        if (homeChromeButton != null) homeChromeButton.setVisibility(feature);
        if (tabQuick != null) tabQuick.setVisibility(feature);
        if (tabTalk != null) tabTalk.setVisibility(feature);
        if (tabCalibrate != null) tabCalibrate.setVisibility(View.VISIBLE);
        modeTitle.setText(R.string.Home_Logo);
        if (chromeDivider != null) chromeDivider.setVisibility(View.GONE);
        selectTab(tabQuick, "QuickChat".equals(mode));
        selectTab(tabTalk, "Text".equals(mode));
        selectTab(tabCalibrate, "Calibration".equals(mode));
    }

    private void selectTab(TextView tab, boolean on) {
        if (tab != null) tab.setSelected(on);
    }

    private void restoreMode(@Nullable String mode) {
        if ("Text".equals(mode)) openTextEntry();
        else if ("QuickChat".equals(mode)) openQuickChat();
        else if ("Calibration".equals(mode)) openCalibration();
        else if ("Clinician".equals(mode)) openClinician();
        else if ("Dev".equals(mode)) openSettings();
        else openHome();
    }

    private void applySystemBars() {
        WindowInsetsControllerCompat bars = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        bars.setAppearanceLightStatusBars(true);
        bars.setAppearanceLightNavigationBars(true);
    }

    private void showCaregiverSheet() {
        if (caregiverSheet != null && caregiverSheet.isShowing()) {
            caregiverSheet.dismiss();
            return;
        }
        float density = getResources().getDisplayMetrics().density;
        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackgroundResource(R.drawable.bg_card);
        sheet.setClipToOutline(true); // row ripples follow the card's corners
        int pad = Math.round(6 * density);
        sheet.setPadding(pad, pad, pad, pad);
        sheet.addView(caregiverRow(R.string.Settings_SpellKeyboard, this::openSpell));
        sheet.addView(caregiverRow(R.string.Clinician_TopBarTitle, () -> {
            if (!Objects.equals(presenter.getMode(), "Clinician")) {
                setLocale(((UserDataManager) getApplication()).getLanguage());
                openClinician();
            }
        }));
        sheet.addView(caregiverRow(R.string.Settings_Title, () -> {
            if (!Objects.equals(presenter.getMode(), "Dev")) {
                setLocale(((UserDataManager) getApplication()).getLanguage());
                openSettings();
            }
        }));
        PopupWindow popup = new PopupWindow(sheet, Math.round(232 * density), ViewGroup.LayoutParams.WRAP_CONTENT, true);
        popup.setElevation(6 * density);
        popup.setOutsideTouchable(true);
        popup.setOnDismissListener(() -> { if (caregiverSheet == popup) caregiverSheet = null; });
        caregiverSheet = popup;
        popup.showAsDropDown(settingsButton, 0, Math.round(4 * density), Gravity.END);
    }

    private TextView caregiverRow(int label, Runnable action) {
        float density = getResources().getDisplayMetrics().density;
        TextView row = new TextView(this);
        row.setText(label);
        row.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        Typeface inter = ResourcesCompat.getFont(this, R.font.inter_medium);
        row.setTypeface(inter != null ? inter : Typeface.create("sans-serif-medium", Typeface.NORMAL));
        row.setTextColor(ContextCompat.getColor(this, R.color.vk_ink));
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinHeight(Math.round(56 * density));
        int pad = Math.round(16 * density);
        row.setPadding(pad, 0, pad, 0);
        TypedValue background = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, background, true);
        row.setBackgroundResource(background.resourceId);
        row.setOnClickListener(v -> {
            if (caregiverSheet != null) caregiverSheet.dismiss();
            action.run();
        });
        return row;
    }

    private void setLocale(String language) {

        String languageCode;
        if (Objects.equals(language, "English")) {
            languageCode = "en-us";
        } else if (Objects.equals(language, "Hinglish")) {
            languageCode = "hi"; // values-hi holds the Hinglish (Roman-script) strings
        } else {
            languageCode = "en-us";
        }
        Log.d("LocaleSettings", "Current Code: " + languageCode);
        Locale locale = new Locale(languageCode);
        Locale.setDefault(locale);
        Resources resources = getResources();
        Configuration configuration = resources.getConfiguration();

        configuration.setLocale(locale);

        resources.updateConfiguration(configuration, resources.getDisplayMetrics());
    }

    @Override
    public void onCalibrationButtonClick() {
        presenter.updateCalibration();
    }

    @Override
    public void updateLiveData(AppLiveData appLiveData) {
        DetectionOutput detection = appLiveData.DetectionOutput;
        if (detection != null) {
            boolean faceVisible = detection.faceDetected;
            // detection.eyesOpen is too strict for this: it needs both eyes scored nearly shut in every single frame.
            boolean eyesClosed = faceVisible && eyeClosure.update(detection.eyeAspectRatio, detection.eyeOpenProbability);
            SensorHealthController sensors = sensorController;
            if (sensors != null) sensors.onEyeSample(faceVisible, eyesClosed);
            RestController resting = rest;
            if (resting != null) {
                resting.onSample(faceVisible, eyesClosed, detection.phoneShaking, detection.gestureOutput,
                        presenter.isCalibratedInSession(), SystemClock.elapsedRealtime());
            }
            PatientCalls callScreens = calls;
            if (callScreens != null) {
                callScreens.getCaption().onEyeSample(faceVisible, eyesClosed, SystemClock.elapsedRealtime());
            }
            // The Yes/No screen first, then the call screen: each ignores gestures while the other is up.
            YesNoController ask = yesNo;
            if (ask != null && presenter.isCalibratedInSession()) ask.onGesture(detection.gestureOutput);
            if (callScreens != null && presenter.isCalibratedInSession() && (ask == null || !ask.isOpen())) {
                callScreens.onGesture(detection.gestureOutput);
            }
            trackHomeGaze(detection, eyesClosed);
        }
        Runnable myRunnable = () -> viewModel.selectItem(appLiveData);
        mainHandler.post(myRunnable);
    }


    private void openHome() {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            presenter.setMode("Home");
            applyChrome("Home");
            fragmentManager.beginTransaction()
                    .replace(R.id.fragmentContainerView, home_page_display.class, null)
                    .setReorderingAllowed(true)
                    .addToBackStack("home_fragment")
                    .commitAllowingStateLoss();
        });
    }

    @Override
    public void openTextEntry() {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            presenter.setMode("Text");
            applyChrome("Text");
            Fragment textFragment = text_mode_display.newInstance();
            fragmentManager.beginTransaction()
                    .replace(R.id.fragmentContainerView, textFragment)
                    .setReorderingAllowed(true)
                    .addToBackStack("text_fragment")
                    .commitAllowingStateLoss();
        });
    }

    @Override
    public void openCalibration() {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            presenter.setMode("Calibration");
            applyChrome("Calibration");
            fragmentManager.beginTransaction()
                    .replace(R.id.fragmentContainerView, calibration_display.class, null)
                    .setReorderingAllowed(true)
                    .addToBackStack("calibrate_fragment")
                    .commitAllowingStateLoss();
        });
    }

    @Override
    public void openSettings() {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            presenter.setMode("Dev");
            applyChrome("Dev");
            Fragment devFragment = dev_mode_display.newInstance();
            fragmentManager.beginTransaction()
                    .replace(R.id.fragmentContainerView, devFragment)
                    .setReorderingAllowed(true)
                    .addToBackStack("dev_fragment")
                    .commitAllowingStateLoss();
        });
    }

    @Override
    public void openQuickChat() {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            presenter.setMode("QuickChat");
            applyChrome("QuickChat");
            fragmentManager.beginTransaction()
                    .replace(R.id.fragmentContainerView, quick_chat_display.class, null)
                    .setReorderingAllowed(true)
                    .addToBackStack("quick_chat_fragment")
                    .commitAllowingStateLoss();
        });
    }

    @Override
    public void openClinician() {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            presenter.setMode("Clinician");
            applyChrome("Clinician");
            ClinicalData clinicalData = presenter.getClinicalData();
            Fragment calibrationFragment = clinician_mode_display.newInstance(clinicalData);
            fragmentManager.beginTransaction()
                    .replace(R.id.fragmentContainerView, calibrationFragment)
                    .setReorderingAllowed(true)
                    .addToBackStack("clinician_fragment")
                    .commitAllowingStateLoss();
        });
    }



    @Override
    protected void onResume() {
        super.onResume();
        if (sensorController != null) sensorController.start();
        BolnaManager.getInstance().startInboundMonitor(this); // only when turned on in Settings
        BolnaManager.getInstance().startLiveBridge(this);
        renderTypingTest(); // a test may have been armed or finished while the blink keyboard was open
        if (calls != null) calls.onResume();
        SpeechService.get(this).setDefaultLanguage(((UserDataManager) getApplication()).getLanguage());
        mainHandler.removeCallbacks(prefetchSpeech);
        mainHandler.postDelayed(prefetchSpeech, PREFETCH_DELAY_MS);
    }

    private static final long PREFETCH_DELAY_MS = 8_000L; // after the camera and models have settled
    private final Runnable prefetchSpeech = this::prefetchSpeech;

    /** The sentences said most often get the natural voice ready in advance, so they play at once and offline. */
    private void prefetchSpeech() {
        if (isFinishing() || isDestroyed()) return;
        String language = ((UserDataManager) getApplication()).getLanguage();
        HinglishDetector detector = HinglishDetector.get(this);
        String last = HinglishDetector.lastSpoken(this);
        List<kotlin.Pair<String, String>> sentences = new ArrayList<>();
        for (int category = 1; category <= 5; category++) {
            for (int n = 1; n <= 5; n++) {
                int id = getResources().getIdentifier("QuickChat_Category" + category + "_" + n, "string", getPackageName());
                if (id == 0) continue;
                String phrase = getString(id);
                sentences.add(new kotlin.Pair<>(phrase, detector.resolveText(language, phrase, last)));
            }
        }
        for (int id : new int[]{R.string.YesNo_Yes, R.string.YesNo_No}) {
            String word = getString(id);
            sentences.add(new kotlin.Pair<>(word, detector.resolveText(language, word, last)));
        }
        SpeechService.get(this).prefetch(sentences);
    }

    private void renderTypingTest() {
        if (presenter != null) updateRestAllowed(presenter.getMode()); // a timed test must not dim mid-sentence
        if (typingTestBar == null) return;
        mainHandler.removeCallbacks(typingTestClock);
        TypingTrial trial = TypingTest.getTrial();
        TrialResult result = TypingTest.getLastResult();
        typingTestBar.setVisibility(trial == null && result == null ? View.GONE : View.VISIBLE);
        typingTestDone.setVisibility(trial != null && trial.isRunning() ? View.VISIBLE : View.GONE);
        if (trial != null) {
            if (trial != preparedTrial) { // every test starts from an empty text box, or leftovers would count as errors
                preparedTrial = trial;
                presenter.clearText();
            }
            String progress = trial.isRunning()
                    ? getString(R.string.TypingTest_Running, TypingTest.elapsedMs() / 1000, trial.getSelections())
                    : getString(R.string.TypingTest_Waiting);
            typingTestText.setText(getString(R.string.TypingTest_Banner, trial.getTarget(), progress));
            mainHandler.postDelayed(typingTestClock, 1000); // keeps the timer on the banner moving
        } else if (result != null) {
            typingTestText.setText(getString(R.string.TypingTest_Finished, result.getTyped(), result.summary()));
        }
    }

    @Override
    protected void onPause() {
        if (sensorController != null) sensorController.stop();
        BolnaManager.getInstance().stopInboundMonitor();
        if (yesNo != null) yesNo.close();
        if (calls != null) calls.onPause();
        mainHandler.removeCallbacks(typingTestClock);
        mainHandler.removeCallbacks(prefetchSpeech);
        dismissSensorMessage();
        if (caregiverSheet != null && caregiverSheet.isShowing()) caregiverSheet.dismiss();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (sensorController != null) sensorController.release();
        TypingTest.removeListener(typingTestListener);
        BolnaManager.getInstance().removeListener(bolnaListener);
        if (calls != null) calls.release();
        BolnaManager.getInstance().stopLiveBridge();
        mainHandler.removeCallbacks(typingTestClock);
        mainHandler.removeCallbacks(hideCallBar);
        if (presenter != null) {
            presenter.onDestroy();
        }
        if (cameraExecutor != null) {
            cameraExecutor.shutdown();
        }
    }

    private void startCamera() {
        final ListenableFuture<ProcessCameraProvider> cameraProviderFuture = ProcessCameraProvider.getInstance(this);
        cameraProviderFuture.addListener(() -> {
            try {
                cameraProvider = cameraProviderFuture.get();
                bindCamera(cameraProvider);

            } catch (ExecutionException | InterruptedException e) {
                // No errors need to be handled for this Future.
                // This should never be reached.
            }
        }, ContextCompat.getMainExecutor(this));
    }

    @OptIn(markerClass = ExperimentalCamera2Interop.class)
    void bindCamera(@NonNull ProcessCameraProvider cameraProvider) {

        CameraSelector cameraSelector = new CameraSelector.Builder()
                .requireLensFacing(CameraSelector.LENS_FACING_FRONT)
                .build();

        ImageAnalysis.Builder newBuilder = new ImageAnalysis.Builder();

        Camera2Interop.Extender<ImageAnalysis> ext = new Camera2Interop.Extender<>(newBuilder);
        int TARGET_FRAME_RATE = 30;
        // In the dark, let auto-exposure drop to 15 fps (~66 ms exposures); still above the 10 fps gesture floor.
        int minFrameRate = lowLightCamera ? LOW_LIGHT_MIN_FPS : TARGET_FRAME_RATE;
        ext.setCaptureRequestOption(
                CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE,
                new Range<>(minFrameRate, TARGET_FRAME_RATE)
        );
        ImageAnalysis imageAnalysis = newBuilder
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build();
        imageAnalysis.setAnalyzer(cameraExecutor, new ImageAnalysis.Analyzer() {
            @Override
            @OptIn(markerClass = ExperimentalGetImage.class)
            public void analyze(@NonNull ImageProxy image) {
                long now = SystemClock.elapsedRealtime();
                SensorHealthController sensors = sensorController;
                if (presenter.getPresenterState()
                        || (sensors != null && !sensors.getFrameGovernor().shouldProcess(now))) {
                    image.close();
                    return;
                }
                if (image.getFormat() == ImageFormat.YUV_420_888 && image.getPlanes().length == 3) {
                    Image newImage = image.getImage();
                    Mat rgbaMat = null;
                    try {
                        if (newImage != null) {
                            rgbaMat = ImageFormatUtils.rgb(newImage);
                            long t0 = SystemClock.elapsedRealtime();
                            presenter.onFrame(rgbaMat);
                            if (sensors != null) sensors.onFrameProcessed(SystemClock.elapsedRealtime() - t0);
                        }
                    } catch (Exception e) {
                        Log.e("MVPView", "Error analyzing frame", e);
                    } finally {
                        if (newImage != null) newImage.close();
                        if (rgbaMat != null) rgbaMat.release();
                    }
                } else {
                    Log.d("MVPView", "Image format not correct");
                }
                image.close();
            }
        });
        cameraProvider.bindToLifecycle(this, cameraSelector, imageAnalysis);
        boundAnalysis = imageAnalysis;
    }

    private void setRingLight(boolean on) {
        ringWanted = on;
        RestController r = rest;
        if (r == null || !r.isResting()) { // resting has its own dim warm frame and brightness
            showRingOverlay(on);
            // Auto-brightness dims the screen in a dark room, which would make the ring useless.
            WindowManager.LayoutParams params = getWindow().getAttributes();
            params.screenBrightness = on ? WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL
                    : WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
            getWindow().setAttributes(params);
        }

        if (lowLightCamera != on) {
            lowLightCamera = on;
            if (cameraProvider != null && boundAnalysis != null && !isFinishing() && !isDestroyed()) {
                cameraProvider.unbind(boundAnalysis);
                bindCamera(cameraProvider);
            }
        }
    }

    private void showRingOverlay(boolean on) {
        ringLightOverlay.animate().cancel();
        if (on) {
            ringLightOverlay.setAlpha(0f);
            ringLightOverlay.setVisibility(View.VISIBLE);
            ringLightOverlay.animate().alpha(1f).setDuration(RING_FADE_MS).start();
        } else if (ringLightOverlay.getVisibility() == View.VISIBLE) {
            ringLightOverlay.animate().alpha(0f).setDuration(RING_FADE_MS)
                    .withEndAction(() -> ringLightOverlay.setVisibility(View.GONE)).start();
        }
    }

    @Override
    public boolean isSensorSimulationOn(@NonNull SensorSimulation simulation) {
        return sensorController != null && sensorController.isSimulating(simulation);
    }

    @Override
    public void setSensorSimulation(@NonNull SensorSimulation simulation, boolean on) {
        if (sensorController != null) sensorController.setSimulation(simulation, on);
    }

    @Override
    public void clearSensorSimulations() {
        if (sensorController != null) sensorController.clearSimulations();
    }

    private boolean allPermissionsGranted(){
        for(String permission : REQUIRED_PERMISSIONS){
            if(ContextCompat.checkSelfPermission(this, permission) != PackageManager.PERMISSION_GRANTED){
                return false;
            }
        }
        return true;
    }
    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {

        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_CODE_PERMISSIONS) {
            if (allPermissionsGranted()) {
                startCamera();
            } else {
                Toast.makeText(this, "Permissions not granted by the user.", Toast.LENGTH_SHORT).show();
                this.finish();
            }
        }
        if (requestCode == REQUEST_RECORD_AUDIO_PERMISSION) {
            Log.d("MVPView", "Record audio permission granted");
        }
    }

    @Override
    public void onTextModeButtonClicked(int input) {
        presenter.onGazeButtonClicked(input);
    }

    @Override
    public void recordButtonClicked() {
        presenter.onRecordButtonClicked();
    }

    @Override
    public void contextTyped(String context) {
        presenter.clearText();
        presenter.onCallerMessage(context);
        onSentenceForPatient(context);
    }

    /**
     * What someone in the room said into the microphone (or typed) shows in large text first. Then a yes/no
     * question is answered on the Yes / No screen, anything else on the Talk keyboard behind it.
     */
    @Override
    public void onSentenceForPatient(String sentence) {
        if (sentence == null || sentence.trim().isEmpty()) return;
        String q = sentence.trim();
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            PatientCalls c = calls;
            if (c == null) { routeHeardSentence(q); return; }
            c.getCaption().show(getString(R.string.Caption_Heard), q, () -> routeHeardSentence(q));
        });
    }

    private void routeHeardSentence(String q) {
        if (YesNoQuestion.isYesNo(q)) {
            openYesNoIfInTextMode(q);
            return;
        }
        if (yesNo != null && yesNo.isOpen()) {
            yesNo.close();
        }
        if (!YesNoQuestion.hasOpenQuestionWordOrChoice(q)) {
            GemmaManager.getInstance().checkYesNoQuestion(q, isYesNo -> {
                if (!isYesNo) return;
                UserDataManager app = (UserDataManager) getApplication();
                String activeContext = app.getTextEntryContext() != null ? app.getTextEntryContext().trim() : "";
                if (q.equals(activeContext)) {
                    openYesNoIfInTextMode(q);
                }
            });
        }
    }

    private void openYesNoIfInTextMode(String sentence) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed() || yesNo == null || !Objects.equals(presenter.getMode(), "Text")) return;
            yesNo.open(sentence, answer -> {
                if (BolnaManager.getInstance().hasPendingLiveTurn()) {
                    BolnaManager.getInstance().completeLiveTurnYesNo(sentence, answer == Answer.YES);
                }
            });
        });
    }


    /**
     * SOS by eye, step two: nothing is dialled until the patient looks left for YES on this screen. The
     * request itself came from a deliberate look (Finish screen Left-Up, or an emergency Quick chat phrase).
     */
    @Override
    public void requestCaregiverCall() {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed() || yesNo == null) return;
            UserDataManager app = (UserDataManager) getApplication();
            String missing = new BolnaManager.AppStore(app).load().missingForCall();
            if (missing != null) {
                showCallBar(getString(R.string.Bolna_CallNotSetUp, missing), true, false);
                return;
            }
            yesNo.open(getString(R.string.Bolna_CallCaregiverConfirm), answer -> {
                if (answer == Answer.YES) {
                    String lang = app.getLanguage();
                    String sentence = "Hinglish".equals(lang)
                            ? "Mujhe aapse baat karni hai, kya aap aa sakte hain?"
                            : "I want to talk to you, could you please come?";
                    String spoken = getString(R.string.Bolna_CaregiverCallSpoken);
                    presenter.speakPatientText(spoken);
                    BolnaManager.getInstance().triggerOutboundCall(
                            this, sentence, "call, caregiver, come", lang, null, null);
                }
            });
        });
    }

    @Override
    public void requestSosConfirmation(String sentence) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed() || yesNo == null) return;
            UserDataManager app = (UserDataManager) getApplication();
            String missing = new BolnaManager.AppStore(app).load().missingForCall();
            if (missing != null) {
                showCallBar(getString(R.string.Bolna_SosNotSetUp, missing), true, false);
                return;
            }
            yesNo.open(getString(R.string.Bolna_SosConfirm), answer -> {
                if (answer == Answer.YES) BolnaManager.getInstance().triggerSos(this, sentence);
            });
        });
    }

    /**
     * Main thread: every step of a Bolna call, outbound or inbound. What the other person says on a live call,
     * and the call screen of a talk call, belong to {@link PatientCalls}; this keeps the call bar and the
     * caregiver's post-call question.
     */
    private void onBolnaUpdate(BolnaManager.CallUpdate update) {
        if (isFinishing() || isDestroyed()) return;
        String liveQuestion = update.getLiveQuestionForPatient();
        if (liveQuestion != null && !liveQuestion.trim().isEmpty()) return;
        boolean owned = calls != null && calls.ownsCall(update);
        if (!owned) {
            boolean sos = update.getKind() == BolnaPayloads.CallKind.SOS;
            String who = update.getInbound() ? getString(R.string.Bolna_Incoming)
                    : sos ? getString(R.string.Bolna_SosCall) : getString(R.string.Bolna_Call);
            String text = (update.getSimulated() ? getString(R.string.Bolna_Simulated) + " · " : "") + who + " · " + update.getMessage();
            showCallBar(text, sos || update.getPhase() == BolnaManager.Phase.FAILED, update.getPhase().getLive());
        }

        if (!update.getFinished() || owned) return;

        String question = update.getQuestionForPatient();
        if (question != null && yesNo != null) {
            String number = update.getAnswerBackNumber();
            yesNo.open(question, answer ->
                    BolnaManager.getInstance().sendAnswerBack(this, question, answer == Answer.YES, number));
        }
    }

    private void showCallBar(String text, boolean urgent, boolean live) {
        if (bolnaCallBar == null) return;
        mainHandler.removeCallbacks(hideCallBar);
        bolnaCallText.setText(text);
        int barInk = ContextCompat.getColor(this, urgent ? R.color.vk_on_emergency : R.color.vk_on_chrome);
        bolnaCallBar.setBackgroundColor(ContextCompat.getColor(this, urgent ? R.color.vk_emergency : R.color.vk_accent));
        bolnaCallText.setTextColor(barInk);
        bolnaCallAction.setTextColor(barInk);
        bolnaCallAction.setText(live ? R.string.Bolna_Stop : R.string.Bolna_Close);
        bolnaCallBar.setVisibility(View.VISIBLE);
        if (!live) mainHandler.postDelayed(hideCallBar, CALL_BAR_LINGER_MS);
    }

    @Override
    public void onQuickChatButtonClicked(int input) {
        presenter.onGazeButtonClicked(input);
    }

    @Override
    public void onQuickChatButtonContentChanged(String newText) {

    }

    @Override
    public void openSpell() {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            BlinkKeyboard.open(this, word ->
                    Toast.makeText(getApplicationContext(), "Spelled: " + word, Toast.LENGTH_LONG).show());
        });
    }

    @Override
    public void onHomeNeedsCalibration() {
        mainHandler.post(() -> {
            if (isFinishing() || isDestroyed() || fragmentManager == null) return;
            Fragment current = fragmentManager.findFragmentById(R.id.fragmentContainerView);
            if (tabCalibrate != null) {
                tabCalibrate.setText(R.string.Home_CalibrateFirst);
                tabCalibrate.removeCallbacks(restoreCalibrateLabel);
                tabCalibrate.postDelayed(restoreCalibrateLabel, 1600L);
            }
        });
    }

    @Override
    public void onHomeQuickChat() {
        if (!Objects.equals(presenter.getMode(), "QuickChat")) {
            setLocale(((UserDataManager) getApplication()).getLanguage());
            openQuickChat();
        }
    }

    @Override
    public void onHomeTalk() {
        if (!Objects.equals(presenter.getMode(), "Text")) {
            setLocale(((UserDataManager) getApplication()).getLanguage());
            openTextEntry();
        }
    }

    @Override
    public void onHomeCalibrate() {
        if (!Objects.equals(presenter.getMode(), "Calibration")) {
            setLocale(((UserDataManager) getApplication()).getLanguage());
            openCalibration();
        }
    }

    @Override
    public void onHomeCall() {
        openCallChooser();
    }

    @Override
    public void openCallChooser() {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed() || calls == null) return;
            calls.openChooser();
        });
    }

    @Override
    public void onMicError(boolean recognitionUnavailable) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed()) return;
            String text = getString(recognitionUnavailable ? R.string.Talk_MicOffline : R.string.Talk_MicError);
            showCallBar(text, false, false);
            SpeechService.get(this).speak(text, null, SpeechService.Priority.NORMAL);
        });
    }

    @Override
    public void onDistressPhrase(int category, int index) {
        runOnUiThread(() -> {
            if (isFinishing() || isDestroyed() || calls == null) return;
            calls.onDistress(category, index);
        });
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (presenter != null) outState.putString("vk_mode", presenter.getMode());
    }

    /**
     * Calibrate on the home screen is a held eye closure, not a look at the centre.
     * The centre is where the eyes rest, so a tile there would open by accident.
     */
    private void trackHomeGaze(@NonNull DetectionOutput detection, boolean eyesClosed) {
        if (presenter == null) return;
        boolean home = "Home".equals(presenter.getMode())
                && !presenter.isGazeInputPaused()
                && !VakyamStartupSplashView.isRunning();
        long now = SystemClock.elapsedRealtime();
        boolean fire = false;
        int percent = 0;
        if (!home) {
            homeCloseStartedAt = 0L;
            homeCloseFired = false;
        } else if (eyesClosed) {
            homeCloseStartedAt = 0L;
            homeCloseFired = false;
        } else {
            homeCloseStartedAt = 0L;
            homeCloseFired = false;
        }
        int aim = 0;
        if (detection.AnalyzedData != null && detection.AnalyzedData.Success) {
            aim = detection.AnalyzedData.GazeType;
        }
        if (eyesClosed) aim = 5;
        if (aim == 0 && detection.gestureOutput != 0) aim = detection.gestureOutput;
        if (aim != 0) {
            shownAim = aim;
            shownAimAt = now;
        } else if (now - shownAimAt < 400L) {
            aim = shownAim;
        }
        if (!home) {
            homeCloseStartedAt = 0L;
            homeCloseFired = false;
            fire = false;
            percent = 0;
        }
        if (!fire && aim == lastHomeAim && percent == lastClosePercent) return;
        lastHomeAim = aim;
        lastClosePercent = percent;
        int aimPosted = aim;
        int percentPosted = percent;
        boolean firePosted = fire;
        mainHandler.post(() -> {
            if (isFinishing() || isDestroyed() || fragmentManager == null) return;
            if (calls != null) calls.setAim(aimPosted);
            Fragment current = fragmentManager.findFragmentById(R.id.fragmentContainerView);
            if (current instanceof home_page_display) {
                ((home_page_display) current).setAim(aimPosted, percentPosted);
            } else if (current instanceof com.demo.opencv.fragments.quick_chat_display) {
                ((com.demo.opencv.fragments.quick_chat_display) current).setAim(aimPosted);
            } else if (current instanceof com.demo.opencv.fragments.text_mode_display) {
                ((com.demo.opencv.fragments.text_mode_display) current).setAim(aimPosted);
            }
            if (firePosted && presenter != null && "Home".equals(presenter.getMode())) {
                presenter.noteSelection();
                openCalibration();
            }
        });
    }
}
