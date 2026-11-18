package com.demo.opencv.fragments;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.os.Bundle;

import androidx.annotation.NonNull;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.Fragment;
import androidx.lifecycle.ViewModelProvider;

import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.SeekBar;
import android.widget.Spinner;
import android.widget.TextView;

import com.demo.opencv.AI.BolnaCatalog;
import com.demo.opencv.AI.BolnaManager;
import com.demo.opencv.AI.BolnaPayloads;
import com.demo.opencv.BuildConfig;
import com.demo.opencv.vision.DetectionOutput;
import com.demo.opencv.R;
import com.demo.opencv.UIViewModel;
import com.demo.opencv.UserDataManager;
import com.demo.opencv.sensors.SensorSimulation;

import org.opencv.android.Utils;
import org.opencv.core.Mat;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public class dev_mode_display extends Fragment {
    private UIViewModel viewModel;
    Activity mActivity;
    ImageView[] images = new ImageView[4];
    TextView[] texts = new TextView[7];
    TextView gazeInputLog;
    Handler handler;
    Runnable updateUI;
    SeekBar sensitivitySeekBar;
    Spinner textEntrySpinner, languageSpinner;
    UserDataManager userDataManager;

    public dev_mode_display() {
        // Required empty public constructor
    }

    public static dev_mode_display newInstance() {
        dev_mode_display fragment = new dev_mode_display();
        Bundle args = new Bundle();
        return fragment;
    }

    @Override
    public void onAttach(@NonNull Context context) {
        super.onAttach(context);
        // Ensure that the container activity has implemented the callback interface
    }

    private Bitmap matToBitmap(Mat mat) {
        Bitmap bm = Bitmap.createBitmap(mat.cols(), mat.rows(), Bitmap.Config.ARGB_8888);
        Utils.matToBitmap(mat,bm);
        return bm;
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mActivity = requireActivity();
        viewModel = new ViewModelProvider(requireActivity()).get(UIViewModel.class);

    }

    @Override
    public void onDestroyView() {
        super.onDestroyView();
        if (handler != null && updateUI != null) {
            handler.removeCallbacks(updateUI);
        }
    }

    public void updateSettings() {
        int sensitivity = userDataManager.getSensitivity();
        int textEntryMode = userDataManager.getTextEntryMode();
        String language = userDataManager.getLanguage();


        Log.d("DevModeDisplay", "Settings updated " + sensitivity);
        sensitivitySeekBar.setProgress(sensitivity);
        texts[4].setText(String.valueOf(sensitivity));
        textEntrySpinner.setSelection(textEntryMode);

        languageSpinner.setSelection(Objects.equals(language, "Hinglish") ? 1 : 0);
    }

    @Override
    public void onResume() {
        super.onResume();
    }
    @Override
    public void onViewCreated(@NonNull View view, Bundle savedInstanceState) {

        // different image templates on the dev mode display
        userDataManager = (UserDataManager) requireActivity().getApplication();

        images[0] = view.findViewById(R.id.imageView1);
        texts[0] = view.findViewById(R.id.textView1);
        texts[1] = view.findViewById(R.id.textView2);
        texts[2] = view.findViewById(R.id.textView3);
        texts[3] = view.findViewById(R.id.textView4);
        texts[4] = view.findViewById(R.id.textView5);
        gazeInputLog = view.findViewById(R.id.gazeInputLog2);
        sensitivitySeekBar = view.findViewById(R.id.seekBar);
        textEntrySpinner = view.findViewById(R.id.textEntrySpinner);
        languageSpinner = view.findViewById(R.id.languageSpinner);

        Context ctx = getContext() != null ? getContext() : requireActivity();
        ArrayAdapter<CharSequence> adapter = ArrayAdapter.createFromResource(ctx, R.array.language_options, R.layout.custom_spinner_item);
        adapter.setDropDownViewResource(R.layout.custom_spinner_item);
        languageSpinner.setAdapter(adapter);

        ArrayAdapter<CharSequence> adapter2 = ArrayAdapter.createFromResource(ctx, R.array.textEntry_options, R.layout.custom_spinner_item);
        adapter2.setDropDownViewResource(R.layout.custom_spinner_item);
        textEntrySpinner.setAdapter(adapter2);

        updateSettings();
        // set seek bars
        SeekBar.OnSeekBarChangeListener listener = new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (fromUser) {
                   if (seekBar == sensitivitySeekBar) {
                        String text = String.valueOf(progress);
                        texts[4].setText(text);
                    }
                }
            }
            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {
                int progress = seekBar.getProgress();
                if (seekBar == sensitivitySeekBar) {
                    userDataManager.setSensitivity(progress);
                }
            }
        };
        sensitivitySeekBar.setOnSeekBarChangeListener(listener);

        languageSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                String language = position == 1 ? "Hinglish" : "English";
                Log.d("SpinnerTesting", "language changed to " + language);
                userDataManager.setLanguage(language);
            }
            @Override
            public void onNothingSelected(AdapterView<?> parent) {
                // Another interface callback
            }
        });

        textEntrySpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                Log.d("SpinnerTesting", "text entry mode changed to " + position);
                userDataManager.setTextEntryMode(position);
            }
            @Override
            public void onNothingSelected(AdapterView<?> parent) {
                // Another interface callback
            }
        });

        viewModel.getSelectedItem().observe(getViewLifecycleOwner(), item -> {
            if (item == null) return;
            DetectionOutput detection = item.DetectionOutput;
            if (detection == null) return;

            // set testing mat 1:
            if (detection.testingMats != null && detection.testingMats.length > 0 &&
                    detection.testingMats[0] != null && !detection.testingMats[0].empty() &&
                    detection.testingMats[0].width() > 0 && detection.testingMats[0].height() > 0) {
                images[0].setImageBitmap(matToBitmap(detection.testingMats[0]));
            }

            if (detection.prevInputs != null) {
                String listString = String.join(", ", detection.prevInputs);
                String text = "Gaze input log: " + listString;
                gazeInputLog.setText(text);
            }
            if (detection.AnalyzedData != null) {
                String s = "Overall gaze type: " + detection.AnalyzedData.getTypeString(detection.AnalyzedData.GazeType);
                texts[1].setText(s);

                s = "Overall loss: " + String.format(java.util.Locale.US, "%.2f", detection.AnalyzedData.GazeProbability);
                texts[2].setText(s);

                texts[0].setText(detection.AnalyzedData.Success ? "Gaze detected" : "Looking for a gaze…");
            }
        });

        TextView sensorHealthText = view.findViewById(R.id.sensorHealthText);
        Map<SensorSimulation, Button> simButtons = new EnumMap<>(SensorSimulation.class);
        simButtons.put(SensorSimulation.DARK_ROOM, view.findViewById(R.id.simDarkRoomButton));
        simButtons.put(SensorSimulation.HOT_PHONE, view.findViewById(R.id.simHotPhoneButton));
        simButtons.put(SensorSimulation.CHARGING_HOT, view.findViewById(R.id.simChargingHotButton));
        simButtons.put(SensorSimulation.WARM_LIGHT, view.findViewById(R.id.simWarmLightButton));
        simButtons.put(SensorSimulation.TIRED_EYES, view.findViewById(R.id.simTiredEyesButton));
        Button simReset = view.findViewById(R.id.simResetButton);
        SensorTestHost host = (requireActivity() instanceof SensorTestHost) ? (SensorTestHost) requireActivity() : null;

        for (Map.Entry<SensorSimulation, Button> entry : simButtons.entrySet()) {
            SensorSimulation sim = entry.getKey();
            Button button = entry.getValue();
            boolean on = host != null && host.isSensorSimulationOn(sim);
            styleSimButton(button, on);
            button.setOnClickListener(v -> {
                if (host == null) return;
                boolean next = !host.isSensorSimulationOn(sim);
                host.setSensorSimulation(sim, next);
                styleSimButton(button, next);
            });
        }
        styleSimButton(simReset, false);
        simReset.setOnClickListener(v -> {
            if (host != null) host.clearSensorSimulations();
            for (Button b : simButtons.values()) styleSimButton(b, false);
        });

        viewModel.getSensorHealth().observe(getViewLifecycleOwner(), s -> {
            if (s == null) return;
            if (sensorHealthText != null) sensorHealthText.setText(s.toDebugText());
            for (Map.Entry<SensorSimulation, Button> entry : simButtons.entrySet()) {
                styleSimButton(entry.getValue(), s.getSimulations().contains(entry.getKey()));
            }
        });

        setUpBolna(view);
    }

    // ---------------------------------------------------------------- Bolna

    private EditText bolnaApiKeyInput, bolnaPatientNameInput, bolnaPhoneInput, bolnaEmergencyPhoneInput,
            bolnaFromPhoneInput, bolnaAlertUrlInput, bolnaPhoneNumberIdInput, bolnaAgentIdInput,
            bolnaInboundAgentIdInput, bolnaLiveBridgeUrlInput, bolnaCaregiverNameInput, bolnaEmergencyNameInput;
    private Spinner bolnaLanguageSpinner, bolnaVoiceSpinner;
    private CheckBox bolnaReplyByCallCheck, bolnaInboundMonitorCheck, bolnaDemoModeCheck;
    private TextView bolnaStatusText;

    private void setUpBolna(View view) {
        bolnaApiKeyInput = view.findViewById(R.id.bolnaApiKeyInput);
        bolnaPatientNameInput = view.findViewById(R.id.bolnaPatientNameInput);
        bolnaPhoneInput = view.findViewById(R.id.bolnaPhoneInput);
        bolnaEmergencyPhoneInput = view.findViewById(R.id.bolnaEmergencyPhoneInput);
        bolnaCaregiverNameInput = view.findViewById(R.id.bolnaCaregiverNameInput);
        bolnaEmergencyNameInput = view.findViewById(R.id.bolnaEmergencyNameInput);
        bolnaFromPhoneInput = view.findViewById(R.id.bolnaFromPhoneInput);
        bolnaAlertUrlInput = view.findViewById(R.id.bolnaAlertUrlInput);
        bolnaPhoneNumberIdInput = view.findViewById(R.id.bolnaPhoneNumberIdInput);
        bolnaAgentIdInput = view.findViewById(R.id.bolnaAgentIdInput);
        bolnaInboundAgentIdInput = view.findViewById(R.id.bolnaInboundAgentIdInput);
        bolnaLiveBridgeUrlInput = view.findViewById(R.id.bolnaLiveBridgeUrlInput);
        bolnaLanguageSpinner = view.findViewById(R.id.bolnaLanguageSpinner);
        bolnaVoiceSpinner = view.findViewById(R.id.bolnaVoiceSpinner);
        bolnaReplyByCallCheck = view.findViewById(R.id.bolnaReplyByCallCheck);
        bolnaInboundMonitorCheck = view.findViewById(R.id.bolnaInboundMonitorCheck);
        bolnaDemoModeCheck = view.findViewById(R.id.bolnaDemoModeCheck);
        bolnaStatusText = view.findViewById(R.id.bolnaStatusText);
        if (bolnaApiKeyInput == null) return;

        Context ctx = requireContext();
        List<String> languages = new ArrayList<>();
        for (BolnaCatalog.CallLanguage l : BolnaCatalog.LANGUAGES) languages.add(l.getLabel());
        ArrayAdapter<String> languageAdapter = new ArrayAdapter<>(ctx, R.layout.custom_spinner_item, languages);
        languageAdapter.setDropDownViewResource(R.layout.custom_spinner_item);
        bolnaLanguageSpinner.setAdapter(languageAdapter);
        List<String> voices = new ArrayList<>();
        for (BolnaCatalog.Voice v : BolnaCatalog.VOICES) voices.add(v.getLabel());
        ArrayAdapter<String> voiceAdapter = new ArrayAdapter<>(ctx, R.layout.custom_spinner_item, voices);
        voiceAdapter.setDropDownViewResource(R.layout.custom_spinner_item);
        bolnaVoiceSpinner.setAdapter(voiceAdapter);

        UserDataManager u = userDataManager;
        bolnaApiKeyInput.setText(u.getBolnaApiKey());
        if (u.getBolnaApiKey().isEmpty() && !BuildConfig.BOLNA_API_KEY.isEmpty()) {
            bolnaApiKeyInput.setHint(R.string.Bolna_HintApiKeyFromBuild);
        }
        bolnaPatientNameInput.setText(u.getBolnaPatientName());
        bolnaPhoneInput.setText(u.getEffectiveBolnaCaregiverPhone());
        bolnaEmergencyPhoneInput.setText(u.getEffectiveBolnaEmergencyPhone());
        bolnaCaregiverNameInput.setText(u.getBolnaCaregiverName());
        bolnaEmergencyNameInput.setText(u.getBolnaEmergencyName());
        bolnaFromPhoneInput.setText(u.getBolnaFromPhone());
        bolnaAlertUrlInput.setText(u.getBolnaAlertWebhookUrl());
        bolnaPhoneNumberIdInput.setText(u.getBolnaPhoneNumberId());
        bolnaAgentIdInput.setText(u.getEffectiveBolnaAgentId());
        bolnaInboundAgentIdInput.setText(u.getEffectiveBolnaInboundAgentId());
        if (bolnaLiveBridgeUrlInput != null) {
            bolnaLiveBridgeUrlInput.setText(u.getEffectiveBolnaLiveBridgeUrl());
        }
        bolnaLanguageSpinner.setSelection(BolnaCatalog.languageIndex(u.getBolnaCallLanguage()));
        bolnaVoiceSpinner.setSelection(BolnaCatalog.voiceIndex(u.getBolnaVoiceId()));
        bolnaReplyByCallCheck.setChecked(u.isBolnaReplyByCall());
        bolnaInboundMonitorCheck.setChecked(u.isBolnaInboundMonitor());
        bolnaDemoModeCheck.setChecked(u.isBolnaDemoMode());

        bolnaReplyByCallCheck.setOnCheckedChangeListener((b, on) -> u.setBolnaReplyByCall(on));
        bolnaDemoModeCheck.setOnCheckedChangeListener((b, on) -> {
            u.setBolnaDemoMode(on);
            showBolnaStatus(on ? "Demo simulation ON: calls are scripted, nobody is dialled, banners say SIMULATED."
                    : "Demo simulation off: calls go to Bolna for real.");
        });
        bolnaInboundMonitorCheck.setOnCheckedChangeListener((b, on) -> {
            u.setBolnaInboundMonitor(on);
            BolnaManager.getInstance().startInboundMonitor(requireActivity());
            showBolnaStatus(on ? "Watching for incoming calls every 15 s while Vakyam is open." : "Not watching incoming calls.");
        });

        Button save = view.findViewById(R.id.saveBolnaConfigButton);
        Button provision = view.findViewById(R.id.provisionBolnaButton);
        Button check = view.findViewById(R.id.checkBolnaButton);
        Button bind = view.findViewById(R.id.bindInboundButton);
        Button copyCurl = view.findViewById(R.id.copyBolnaCurlButton);
        Button testCall = view.findViewById(R.id.testBolnaCallButton);
        Button testSos = view.findViewById(R.id.testSosButton);
        Button stop = view.findViewById(R.id.stopBolnaCallButton);
        Button simQuestion = view.findViewById(R.id.simulateBolnaYesNoButton);
        Button simOpenQuestion = view.findViewById(R.id.simulateLiveOpenQuestionButton);
        Button simInbound = view.findViewById(R.id.simulateInboundButton);
        for (Button b : new Button[]{save, provision, check, bind, copyCurl, testCall, testSos, stop, simQuestion, simOpenQuestion, simInbound}) {
            styleSimButton(b, false);
        }

        BolnaManager bolna = BolnaManager.getInstance();
        BolnaManager.OutcomeCallback report = outcome -> showBolnaStatus((outcome.getOk() ? "OK · " : "Problem · ") + outcome.getMessage());

        save.setOnClickListener(v -> {
            saveBolnaSettings();
            showBolnaStatus(describeBolnaSetup());
        });
        if (copyCurl != null) {
            copyCurl.setOnClickListener(v -> {
                saveBolnaSettings();
                String curl = BolnaPayloads.generateCurlCommands(u.getEffectiveBolnaLiveBridgeUrl());
                android.content.ClipboardManager clipboard = (android.content.ClipboardManager)
                        requireContext().getSystemService(Context.CLIPBOARD_SERVICE);
                if (clipboard != null) {
                    clipboard.setPrimaryClip(android.content.ClipData.newPlainText("Bolna Custom Functions cURL", curl));
                }
                showBolnaStatus("Copied Bolna Custom Function cURL commands to clipboard.\n" + curl);
            });
        }
        provision.setOnClickListener(v -> {
            saveBolnaSettings();
            showBolnaStatus("Provisioning agents on Bolna…");
            bolna.provisionAgents(requireActivity(), outcome -> {
                report.onOutcome(outcome);
                if (bolnaAgentIdInput != null) bolnaAgentIdInput.setText(userDataManager.getBolnaAgentId());
                if (bolnaInboundAgentIdInput != null) bolnaInboundAgentIdInput.setText(userDataManager.getBolnaInboundAgentId());
            });
        });
        check.setOnClickListener(v -> {
            saveBolnaSettings();
            showBolnaStatus("Checking the key and agent…");
            bolna.verifyConnection(requireActivity(), report);
        });
        bind.setOnClickListener(v -> {
            saveBolnaSettings();
            showBolnaStatus("Linking the incoming number to the Inbound Envoy…");
            bolna.bindInboundNumber(requireActivity(), report);
        });
        testCall.setOnClickListener(v -> {
            saveBolnaSettings();
            String sentence = "Hinglish".equals(u.getLanguage())
                    ? "Mujhe paani chahiye, kya aap aa sakte hain?"
                    : "I would like some water, could you come to my room?";
            showBolnaStatus("Calling " + u.getEffectiveBolnaCaregiverPhone() + " with \"" + sentence + "\"…");
            bolna.triggerOutboundCall(requireActivity(), sentence, "water, come", u.getLanguage(),
                    result -> showBolnaStatus("Call [" + result.getStatus() + "]: " + result.getMessage()), null);
        });
        testSos.setOnClickListener(v -> {
            saveBolnaSettings();
            // The same confirmation the patient sees: nothing is dialled until YES.
            if (requireActivity() instanceof com.demo.opencv.ContractInterface.View) {
                ((com.demo.opencv.ContractInterface.View) requireActivity()).requestSosConfirmation(null);
            }
        });
        stop.setOnClickListener(v -> bolna.stopActiveCall(requireActivity(), report));
        simQuestion.setOnClickListener(v -> {
            String question = "Hinglish".equals(u.getLanguage())
                    ? "Kya main abhi aapke kamre mein paani laaun?"
                    : "Should I bring water to your room right now?";
            bolna.triggerCaregiverYesNoQuestion(requireActivity(), question);
        });
        if (simOpenQuestion != null) {
            simOpenQuestion.setOnClickListener(v -> {
                String question = "Hinglish".equals(u.getLanguage())
                        ? "aapko khane me kya chahiye?"
                        : "What do you want to eat for dinner?";
                bolna.simulateLiveCallTurn(question, "open");
                showBolnaStatus("Simulated live mid-call open question: \"" + question + "\"");
            });
        }
        simInbound.setOnClickListener(v -> {
            if (!u.isBolnaDemoMode()) {
                showBolnaStatus("Turn on Demo simulation first; with it off, call your Bolna number from another phone.");
                return;
            }
            u.setBolnaInboundMonitor(true);
            bolnaInboundMonitorCheck.setChecked(true);
            bolna.simulator().simulateIncomingCall("+919800000001");
            bolna.startInboundMonitor(requireActivity());
            showBolnaStatus("Simulated incoming call from +91 98000 00001: watch the call bar.");
        });

        showBolnaStatus(describeBolnaSetup());
    }

    private void saveBolnaSettings() {
        UserDataManager u = userDataManager;
        u.setBolnaApiKey(bolnaApiKeyInput.getText().toString());
        u.setBolnaPatientName(bolnaPatientNameInput.getText().toString());
        u.setBolnaCaregiverPhone(BolnaPayloads.normalizePhoneE164(bolnaPhoneInput.getText().toString()));
        u.setBolnaEmergencyPhone(BolnaPayloads.normalizePhoneE164(bolnaEmergencyPhoneInput.getText().toString()));
        u.setBolnaCaregiverName(bolnaCaregiverNameInput.getText().toString());
        u.setBolnaEmergencyName(bolnaEmergencyNameInput.getText().toString());
        u.setBolnaFromPhone(BolnaPayloads.normalizePhoneE164(bolnaFromPhoneInput.getText().toString()));
        u.setBolnaAlertWebhookUrl(bolnaAlertUrlInput.getText().toString());
        if (bolnaLiveBridgeUrlInput != null) {
            u.setBolnaLiveBridgeUrl(BolnaPayloads.normalizeBridgeBaseUrl(bolnaLiveBridgeUrlInput.getText().toString()));
            bolnaLiveBridgeUrlInput.setText(u.getEffectiveBolnaLiveBridgeUrl());
        }
        u.setBolnaPhoneNumberId(bolnaPhoneNumberIdInput.getText().toString());
        u.setBolnaAgentId(bolnaAgentIdInput.getText().toString());
        u.setBolnaInboundAgentId(bolnaInboundAgentIdInput.getText().toString());
        int lang = bolnaLanguageSpinner.getSelectedItemPosition();
        if (lang >= 0 && lang < BolnaCatalog.LANGUAGES.size()) u.setBolnaCallLanguage(BolnaCatalog.LANGUAGES.get(lang).getCode());
        int voice = bolnaVoiceSpinner.getSelectedItemPosition();
        if (voice >= 0 && voice < BolnaCatalog.VOICES.size()) u.setBolnaVoiceId(BolnaCatalog.VOICES.get(voice).getId());
        bolnaPatientNameInput.setText(u.getBolnaPatientName());
        bolnaPhoneInput.setText(u.getEffectiveBolnaCaregiverPhone());
        bolnaEmergencyPhoneInput.setText(u.getEffectiveBolnaEmergencyPhone());
        bolnaFromPhoneInput.setText(u.getBolnaFromPhone());
        BolnaManager.getInstance().startLiveBridge(requireActivity());
    }

    private String describeBolnaSetup() {
        BolnaManager.AppStore store = new BolnaManager.AppStore(userDataManager);
        BolnaManager.Config config = store.load();
        String missing = config.missingForCall();
        String stale = !config.getAgentId().isEmpty()
                && !config.getAgentSettings().fingerprint().equals(store.savedFingerprint())
                ? " · settings changed: tap Provision to apply" : "";
        String lang = BolnaCatalog.language(config.getCallLanguage()).getLabel();
        String voice = BolnaCatalog.voice(config.getVoiceId()).getDisplayName();
        String bridge = config.getLiveBridgeUrl().isEmpty() ? " · live bridge: local :8765" : " · live bridge: " + config.getLiveBridgeUrl();
        return (config.getDemoMode() ? "SIMULATED · " : "")
                + (missing == null ? "Ready to call " + config.getCaregiverPhone() : "Missing: " + missing)
                + " · " + lang + " · " + voice
                + (config.getEmergencyPhone().isEmpty() ? " · no emergency contact" : " · SOS transfer " + config.getEmergencyPhone())
                + bridge
                + stale;
    }

    private void showBolnaStatus(String text) {
        if (bolnaStatusText != null && isAdded()) bolnaStatusText.setText(text);
    }

    /** Implemented by MainActivity, which owns the SensorHealthController. */
    public interface SensorTestHost {
        boolean isSensorSimulationOn(@NonNull SensorSimulation simulation);
        void setSensorSimulation(@NonNull SensorSimulation simulation, boolean on);
        void clearSensorSimulations();
    }

    private void styleSimButton(Button button, boolean on) {
        if (button == null) return;
        int color = ContextCompat.getColor(button.getContext(), on ? R.color.vk_accent_blue : R.color.vk_accent);
        button.setBackgroundTintList(ColorStateList.valueOf(color));
        button.setTextColor(ContextCompat.getColor(button.getContext(), on ? R.color.vk_on_accent : R.color.vk_ink));
    }

    @Override
    public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
        // Inflate the layout for this fragment
        Log.d("devModeDisplay", "View Created");
        return inflater.inflate(R.layout.dev_mode_fragment, container, false);
    }
}