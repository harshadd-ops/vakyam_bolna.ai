# Bolna v2 + Sarvam AI Telephony Architecture

Vakyam separates **offline in-room communication** from **remote caregiver telephony**:

- **In-room speech stays 100% offline.** Selecting **Speak** on the Finish screen routes directly through Android `TextToSpeech` (`AudioManager`), with zero network calls.
- **Two-way PSTN calling (`Bolna v2 + Sarvam AI`)** activates only when the user selects **Call**, **Quick Chat call**, **SOS**, or when a caregiver enables inbound call monitoring.
- **Single-client HTTP architecture.** Vakyam communicates directly with `https://api.bolna.ai` over `HttpURLConnection` (`AI/BolnaTransport.kt`), avoiding multiple third-party telephony SDKs inside the Android APK. Speech synthesis, transcription, and PSTN routing are orchestrated inside the Bolna v2 agent configuration.

---

## Core Design Principles

1. **Non-intrusive safety boundaries:** Long eye closures (`BlinkRateMonitor` rest trigger, `BlinkKeyboardOverlay` pause) and battery thermal alerts never place phone calls automatically.
2. **Explicit eye confirmation for SOS:** Emergency dialing (`SosRequester`) requires explicit gaze confirmation (`YesNoQuestion`: *"Call for emergency help now?"*) triggered from the **Finish SOS** action or critical Quick Chat phrases (`DistressPhrases.kt`).
3. **Minimal data egress:** Raw camera frames never leave device RAM. Only the patient-confirmed sentence, optional tone metadata (`WARM` / `CALM` / `URGENT`), and active call turn context are transmitted when a call is placed.

---

## Agent Topology

Vakyam provisions two dedicated Bolna v2 agents from code (`BolnaPayloads.kt` + `BolnaManager.kt`) so Sarvam `saaras:v4` STT, `bulbul:v3` TTS, interruption sensitivity, tool schemas, and post-call dispositions remain reproducible:

| Agent | Role | Greeting / Flow | Dispositions & Tools |
|---|---|---|---|
| **Outbound Envoy** | Places patient-initiated calls, SOS escalations, and Yes/No follow-up replies | Speaks the patient's confirmed sentence in the selected language and relays live caregiver turns | Dispositions: `caregiver_response`, `caregiver_eta_minutes`, `caregiver_coming`, `caregiver_question_for_patient`<br/>Tools: `send_context_to_vakyam`, `wait_for_vakyam_reply`, `report_eta_to_vakyam`, `transfer_call`, optional `custom_task` |
| **Inbound Envoy** | Answers incoming caregiver calls (`POST /inbound/setup`) | Fixed language greeting independent of outbound variables; captures caller message, ETA, or question for the patient | Adds `caller_name` disposition alongside caregiver response/question extraction |

---

## Live Two-Way Call Loop & Relay

```
Patient (Phone / Eye Gaze) <── HTTP Poll / Tunnel ──> tools/bolna_live_relay.py <── Bolna Custom Tools ──> Caregiver (PSTN)
   CallScreen + CaptionController                          (Cloud Run / ADB)           saaras:v4 + bulbul:v3
```

### Outbound & Live Turns
1. **Dispatch:** `PatientCalls` triggers `BolnaManager` (`POST /call`) and updates `CallScreen` across states (`Queued → Ringing → On call → Wrapping up → Done`).
2. **Bridge & Relay (`BolnaLiveBridge` + `tools/bolna_live_relay.py`):**
   - `send_context_to_vakyam` pushes caregiver speech turns and detected question type (`yes_no` vs `open`) to `CallScreen` + `CaptionController`.
   - `CaptionController` displays high-contrast, gaze-paced captions (`READ_MS` / `MAX_MS`) and filters out Bolna agent echo and conversational fillers before surfacing options to the patient.
   - Binary questions open `YesNoOverlay` (**Look Left = YES**, **Look Right = NO**); open-ended questions switch directly into **Talk** so the patient's next keyword-expanded sentence is delivered back through `wait_for_vakyam_reply` (`--hold-seconds` window).
3. **Post-call Extraction & ETA:** Upon completion, structured dispositions (`extracted_data[category][name]`) inject caregiver context into `TextEntryManager` / `GemmaManager`, and `report_eta_to_vakyam` (`HelpStatus`) pins caregiver arrival ETAs directly onto Home.

### CG-NAT Safe Inbound Monitoring
Mobile devices behind carrier CG-NAT cannot accept direct incoming HTTP webhooks. When inbound watching is active, `BolnaManager` polls `GET /v2/agent/{inbound_agent_id}/executions?call_type=inbound` every `15 s` while open, skipping pre-existing call records on startup and surfacing new caller messages or Yes/No prompts on screen.

---

## Facial Expression Tone Conditioning

`GoogleFaceDetector` exposes `smilingProbability` and normalized brow-to-eye contour ratios on every camera frame. `FacialToneEstimator` (`AI/FacialTone.kt`) applies exponential moving-average smoothing against a slow per-user baseline to infer `WARM`, `CALM`, or `URGENT` (critically urgent phrases force `URGENT`). On the Finish screen, the patient can inspect or cycle the detected tone by looking Up before placing the call. `URGENT` attaches crisp urgency voice styling (`agent_data.voice_id`) with automatic graceful fallback if a voice override is rejected.

---

## Languages, Voices & Demo Resilience

- **11 Indian Languages (`BolnaCatalog.kt`):** English (India), Hindi / Hinglish, Marathi, Tamil, Telugu, Bengali, Gujarati, Kannada, Malayalam, Punjabi, and Odia across **16 Sarvam `bulbul:v3` voices**, configurable in **Settings → Phone calls by eye**.
- **Resilience & Offline Simulation:** Single active-call lock prevents accidental double-dialing on sustained gaze; `429` responses honor `retry_after_seconds`; **Demo Simulation** swaps in a scripted local `BolnaTransport` clearly labeled *SIMULATED* on call banners when testing without PSTN connectivity.

---

## Module Reference

| File | Responsibility |
|---|---|
| [`AI/BolnaManager.kt`](../../app/src/main/java/com/demo/opencv/AI/BolnaManager.kt) | Agent provisioning (`POST`/`PUT /v2/agent`), disposition registration, call dispatch, polling, SOS, inbound watcher |
| [`AI/BolnaLiveBridge.kt`](../../app/src/main/java/com/demo/opencv/AI/BolnaLiveBridge.kt) | Real-time relay client syncing caregiver turns, question mode, patient replies, and ETAs |
| [`AI/BolnaPayloads.kt`](../../app/src/main/java/com/demo/opencv/AI/BolnaPayloads.kt) | Agent V2 configs, Sarvam transcriber/synthesizer schemas, tool specs, call payloads |
| [`AI/BolnaCatalog.kt`](../../app/src/main/java/com/demo/opencv/AI/BolnaCatalog.kt) | Language/voice directory (`11` languages, `16` `bulbul:v3` voices) and native greeting templates |
| [`AI/BolnaExecution.kt`](../../app/src/main/java/com/demo/opencv/AI/BolnaExecution.kt) | Execution status parsing and nested disposition extraction |
| [`AI/BolnaTransport.kt`](../../app/src/main/java/com/demo/opencv/AI/BolnaTransport.kt) | `HttpURLConnection` network transport + offline Demo Simulation transport |
| [`AI/BolnaJson.kt`](../../app/src/main/java/com/demo/opencv/AI/BolnaJson.kt) | Pure Kotlin JSON utilities testable on JVM |
| [`AI/FacialTone.kt`](../../app/src/main/java/com/demo/opencv/AI/FacialTone.kt) | Brow-ratio + smile EMA estimator (`WARM` / `CALM` / `URGENT`) |
| [`AI/SosRequester.kt`](../../app/src/main/java/com/demo/opencv/AI/SosRequester.kt) & [`HelpStatus.kt`](../../app/src/main/java/com/demo/opencv/AI/HelpStatus.kt) | Critical distress escalation (`transfer_call` + webhook) and caregiver ETA state |
| [`calls/PatientCalls.kt`](../../app/src/main/java/com/demo/opencv/calls/PatientCalls.kt), [`CallScreen.kt`](../../app/src/main/java/com/demo/opencv/calls/CallScreen.kt), [`CaptionController.kt`](../../app/src/main/java/com/demo/opencv/calls/CaptionController.kt) | Call lifecycle coordination, full-screen call overlay, and gaze-paced caption rendering |
| [`tools/bolna_live_relay.py`](../../tools/bolna_live_relay.py) & [`Dockerfile`](../../Dockerfile) | Zero-dependency HTTP relay server deployable via Cloud Run or `adb reverse` + tunnel |
