<div align="center">

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="final_logo/vakyam_clean_horizontal_lockup.png" />
  <source media="(prefers-color-scheme: light)" srcset="final_logo/vakyam_clean_light_master.png" />
  <img src="final_logo/vakyam_clean_horizontal_lockup.png" alt="Vakyam (वाक्यम्) logo" width="460"/>
</picture>

# Vakyam (v2.0)

<sub>वाक्यम् · <i>sentence</i> · <b>Gaze → Keywords → Sentence → Voice &amp; 2-Way Call</b></sub>

<br/><br/>

An indigenous Android Augmentative and Alternative Communication (AAC) system for people who cannot speak or move. Using only a smartphone front camera, **Vakyam 2.0** reads six eye gestures, turns single-gesture keywords into natural **English or Hinglish** sentences completely offline, speaks them aloud in the room, and places live **two-way multilingual caregiver phone calls across 11 Indian languages** — with zero infrared trackers or dedicated assistive hardware.

<br/>

[![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B_(API_26)-3ddc84?style=for-the-badge&logo=android&logoColor=white)](https://developer.android.com/)
[![Vakyam 2.0](https://img.shields.io/badge/Release-Vakyam_2.0-1e3a8a?style=for-the-badge)](#vakyam-20-product-walkthrough)
[![Unit Tests](https://img.shields.io/badge/Unit_Tests-404%2F404_Passing-15803d?style=for-the-badge)](#testing)
[![Call Languages](https://img.shields.io/badge/Call_Languages-11_Indian_Languages-0f766e?style=for-the-badge)](#building-with-bolna)

<br/>

[![Kotlin](https://img.shields.io/badge/Kotlin-2.4-7f52ff?logo=kotlin&logoColor=white)](https://kotlinlang.org/)
[![Java 17](https://img.shields.io/badge/Java-17-e76f00?logo=openjdk&logoColor=white)](https://openjdk.org/)
[![OpenCV](https://img.shields.io/badge/OpenCV-4.7.0-5c3ee8?logo=opencv&logoColor=white)](https://opencv.org/)
[![ML Kit](https://img.shields.io/badge/ML_Kit-Face_Detection_16.1.5-4285f4?logo=google&logoColor=white)](https://developers.google.com/ml-kit/vision/face-detection)
[![LiteRT-LM](https://img.shields.io/badge/LiteRT--LM-0.17.1-ff6f00)](https://ai.google.dev/edge/litert)
[![Gemma 4 E2B](https://img.shields.io/badge/Gemma-4_E2B-1a73e8)](https://ai.google.dev/gemma)
[![sherpa-onnx](https://img.shields.io/badge/sherpa--onnx-Whisper_1.13.8-0f766e)](https://github.com/k2-fsa/sherpa-onnx)
[![Bolna AI](https://img.shields.io/badge/Bolna_v2-Sarvam_AI_Telephony-1e3a8a)](https://www.bolna.ai/)

<br/>

**[Watch Vakyam 2.0 Demo (2:33)](https://www.youtube.com/watch?v=wd7TTx1g3bE)** ·
**[Watch Vakyam 1.0 + Bedside Trial (4:51)](https://www.youtube.com/watch?v=-g4dIs63R34)** ·
**[ICU / Bedside Short (0:32)](https://youtube.com/shorts/Bg2RnMts7lc)**

</div>

---

> **The patient must never speak a bare word.** Whatever the local model returns — nothing, an echo of the keywords, the wrong script, or a timeout — Vakyam still produces a complete, first-person sentence completely offline. And when the caregiver is in another room or at work, a single glance places a live two-way phone call across 11 Indian languages.

> **Verification note.** Every threshold, dwell window, test count (`404/404` unit tests passing in `5.226s` across `46` test files), and class reference below is verified directly against the repository source (`com.vakyam.bolna`, v2.0). Vakyam 2.0 UI screenshots (`docs/assets/screenshots/v2/`) are captured from the live [Vakyam 2.0 Demo](https://www.youtube.com/watch?v=wd7TTx1g3bE), Vakyam 1.0 reference captures (`docs/assets/screenshots/`) were captured over `adb` on an iQOO 13, and event/clinical photos (`docs/assets/events/`) are unedited photographs.

---

## Table of contents

- [Overview](#overview) · [Why this is different](#why-this-is-different) · [Awards, recognition & clinical validation](#awards-recognition--clinical-validation)
- [Co-Innovators](#co-innovators) · [Vakyam 2.0 product walkthrough](#vakyam-20-product-walkthrough) · [End-to-end conversation & call flow](#end-to-end-conversation--call-flow)
- [System architecture](#system-architecture) · [Repository structure](#repository-structure) · [The gaze pipeline](#the-gaze-pipeline)
- [Algorithms](#algorithms) · [On-device sentence generation](#on-device-sentence-generation) · [English and Hinglish](#english-and-hinglish)
- [Sensor safeguards](#sensor-safeguards) · [Building with Bolna](#building-with-bolna) · [Visual gallery](#visual-gallery)
- [Technology stack](#technology-stack) · [Installation](#installation) · [Running](#running) · [Debug hooks](#debug-hooks)
- [Feature matrix](#feature-matrix) · [Testing](#testing) · [Roadmap](#roadmap) · [Documentation](#documentation) · [License](#license)

---

## Overview

People with ALS, motor neuron disease, brainstem stroke, cerebral palsy, or ICU tracheostomy often lose speech and limb movement while retaining eye control. Dedicated infrared eye-tracking rigs (such as Tobii Dynavox) cost ₹3.5–12+ lakh, wash out in bright sunlight, and rely on English-first UIs.

**Vakyam** (वाक्यम्, Sanskrit for *sentence*) turns an everyday **Android 8.0+** smartphone into a complete clinical communication system:

1. **Six-gesture bedside communication:** The front camera tracks **left, right, up, up-left, up-right, and deliberate eye closure** (plus a **Blink-Only QWERTY** fallback for users who cannot hold directional gaze).
2. **Keywords → Full Sentence (100% Offline):** Instead of slow letter-by-letter typing, the patient selects keywords on a four-group ambiguous keyboard (`1 gesture per letter`), and an on-device **Gemma 4 E2B** model (or instant deterministic `fallbackSentence()` on budget 4 GB phones) expands them into a complete English or Hinglish sentence — contextualized by what the caregiver just said via **on-device Whisper**.
3. **Voice Beyond the Room (`Bolna v2 + Sarvam AI`):** When the caregiver is in the kitchen or away at work, looking right on Finish — or choosing **Call** / **Talk** from Home — places a live **two-way PSTN phone call in 11 Indian languages**, displays real-time caregiver speech captions on screen, switches dynamically between **Yes/No** and full-keyboard replies mid-call, and supports eye-triggered **SOS transfer**.

---

## Why this is different

| Capability | Typical camera-based AAC | Imported IR eye-trackers | **Vakyam 2.0** |
|---|---|---|---|
| **Hardware** | Mounted tablet or head tracking | ₹3.5L–₹12L+ dedicated IR rig | **Any Android 8.0+ phone**, front camera only |
| **Sentence building** | Letter-by-letter or fixed 20-phrase grid | Small gaze keys | **1-gesture/letter ambiguous keyboard → full LLM sentence** |
| **Offline edge AI** | Cloud-only or none | Desktop OS | **100% offline in-room**: Gemma 4 E2B (`LiteRT-LM`) + Whisper (`sherpa-onnx`) + `<250 MB` Tier A fallback |
| **Indian languages** | Primarily English | Primarily English | **English & Hinglish** offline; **11 Indian languages** (`16` Sarvam `bulbul:v3` voices) on live calls |
| **Remote caregiver calling** | Impossible (in-room speaker only) | No 2-way PSTN voice agent | **Live Bolna v2 + Sarvam 2-way PSTN calls**, real-time captions, `Yes/No` mid-call intercept & **SOS `transfer_call`** |
| **Hand-held & dark ICU** | Breaks on pillow sag or dark room | IR fails in sunlight | **Zero-mean MSE**, `35 m/s³` IMU jerk breaker, `1€` filter, **3 lux dark-room ring light** & `RestController` |
| **Long-session safety** | None | Hardware fan | **Thermal tiers, 42 °C / 45 °C charging-heat alarm, 2700 K warm tint, blink-rate rest reminder** |
| **Verification** | Anecdotal | Proprietary | **404/404 JVM unit tests** (`46` files), built-in WPM/SPC typing test with CSV export & Noble ICU trials |

---

## Awards, recognition & clinical validation

| Event / Milestone | Outcome & Prize | Scale & Verified Context |
|---|---|---|
| **vivo × iQOO Hackathon 2026 — National Grand Finale** *(Bengaluru)* | **1st Runner-Up (Student Track) · ₹2,00,000** | Selected Top 3 out of **60,000+ registrations** nationwide (`₹40L+` total pool); built Vakyam's on-device core across the 48-hour Grand Finale. |
| **vivo × iQOO Hackathon 2026 — Pune City Battle** *(Pune)* | **2nd Runner-Up (Student Track) · ₹50,000** | Top 3 out of **105 on-site builders** at WeWork EON IT Park (`Origo` zero-GPS IMU navigator), winning the Wild Card ticket to Bengaluru. |
| **Y Combinator × Bolna Symphony 2026 ("Path to YC")** *(Bengaluru)* | **Top 5 Finalist & Gold Builder Award · ₹60,000** | Competed against **2,000+ open-bracket registrations** (funded startups & industry teams, no student track) at The LaLiT Ashok; earned 1-on-1 YC GP interview eligibility. |
| **Health-a-thon 2026 by IIT Bombay** *(KCDH & Koita Foundation)* | **First Runner-Up (Diabetes Care Track) · ₹2,50,000** | **4,700+ registrations** (`470+` ideas, `₹54,00,000+` prize pool) co-hosted by Koita Centre for Digital Health (IIT Bombay) with OpenAI, Sarvam, NCG, RSSDI & FOGSI. |
| **Pune Agri Hackathon 2026** *(Government of Maharashtra)* | **Runner-Up · ₹15,00,000 Prize Tier** | **2,000+ teams worldwide** (`KrishiSahAI` / `KrishiPrabandh`); felicitated on stage by **Hon. CM Shri Devendra Fadnavis** *(ceremonial cheque photo shows ₹7,50,000 share)*. |
| **TechFiesta '26 International** *(PICT Pune)* | **1st Rank (Global Winner)** | **700+ international & national teams** (`₹3,50,000+` prize pool) in a 24-hour multi-domain build. |
| **VOIS Innovation Marathon 2.0** *(Vodafone Intelligent Solutions)* | **National Winner** | **630+ university teams nationwide** (`₹2,00,000` prize pool); listed on VOIS Top Teams portal (`Team 15 · Srujan Satav · PICT`). |
| **Noble Hospital Pune ICU & ALS Bedside Validation** | **Clinical Bedside Proof** | Validated at **Noble Hospital, Pune (ICU Beds 27 & 29)** and with a late-stage ALS home patient (`v1.0` supine trial). |

### Event & clinical validation gallery

| | |
|---|---|
| ![vivo x iQOO Hackathon 2026 Grand Finale Bengaluru — ₹2,00,000 1st Runner-Up](docs/assets/events/iqoo-grand-finale-2lakh.png) | ![Y Combinator x Bolna Symphony 2026 — Top 5 Finalist & ₹60,000 Gold Builder Award](docs/assets/events/yc-bolna-symphony-award.png) |
| **vivo × iQOO Hackathon 2026 Grand Finale (Bengaluru)** — `₹2,00,000` 1st Runner-Up out of `60,000+` entries (`Vakyam`) | **Y Combinator × Bolna Symphony 2026 (Bengaluru)** — Top 5 Finalist & `₹60,000` Gold Builder Award out of `2,000+` open entries |
| ![vivo x iQOO Hackathon 2026 Pune City Battle — ₹50,000 2nd Runner-Up](docs/assets/events/iqoo-pune-city-50k.jpg) | ![Health-a-thon 2026 by IIT Bombay — ₹2,50,000 First Runner-Up](docs/assets/events/iitb-healthathon-250k.jpg) |
| **vivo × iQOO Hackathon 2026 Pune City Battle** — `₹50,000` 2nd Runner-Up & Bengaluru Wild Card (`Sep 6, 2026`) | **Health-a-thon 2026 by IIT Bombay (KCDH)** — `₹2,50,000` First Runner-Up, Diabetes Care Track (`Nov 28, 2026`) |
| ![Pune Agri Hackathon 2026 — Felicitated by Hon. CM Devendra Fadnavis](docs/assets/events/pune-agri-cm-fadnavis.png) | ![Noble Hospital Pune ICU Bed 27 — Bedside Patient Validation](docs/assets/events/noble-hospital-icu-bed27.png) |
| **Pune Agri Hackathon 2026 (Govt. of Maharashtra)** — Felicitated by Hon. CM Shri Devendra Fadnavis (`₹15L` tier / `₹7.5L` cheque shown) | **Noble Hospital, Pune (ICU Bed 27)** — Bedside validation with an intubated ICU patient (`0:32` clip in [YouTube Short](https://youtube.com/shorts/Bg2RnMts7lc)) |

---

## Co-Innovators

Built at **Pune Institute of Computer Technology (PICT), Pune**:

| Co-Innovator | Discipline | Core Ownership in Vakyam | Profiles |
|---|---|---|---|
| **Srujan Satav** | B.E. ENTC (3rd Year) | Computer Vision, OpenCV Zero-Mean MSE Gaze Tracker, ML Kit 16-pt Pipeline, `1€` & IMU Stabilizers, `<3 lux` Ring-Light | [LinkedIn](https://www.linkedin.com/in/satavsrujan/) · [GitHub](https://github.com/sruj08) · [Email](mailto:satavsrujan@gmail.com) |
| **Harshad Dhavane** | B.E. ENTC (3rd Year) | On-Device `Gemma 4 E2B` (`LiteRT-LM`) + `Whisper` STT, `SensorHealthController`, Bolna v2 + Sarvam AI 11-Language Telephony & Live Relay | [LinkedIn](https://www.linkedin.com/in/harshad-dhavane-b60154310/) · [GitHub](https://github.com/harshadd-ops) · [Email](mailto:dhavaneharshad7@gmail.com) |
| **Mridul Bansal** | B.E. Comp. Engg. (3rd Year) | 4-Group Ambiguous Keyboard (`5,009 EN` / `1,068 HI`), `HinglishDetector`, `Yes/No` Loop, Blink QWERTY, `404` JVM Unit Tests & ICU Trials | [LinkedIn](https://www.linkedin.com/in/mridulbansal4/) · [GitHub](https://github.com/mridulbansal4) · [Email](mailto:mridulbansal4@gmail.com) |

---

## Vakyam 2.0 product walkthrough

Vakyam 2.0 opens with a 4-Act procedural splash ([`VakyamStartupSplashView`](app/src/main/java/com/demo/opencv/VakyamStartupSplashView.java)) that morphs directly into the **three-way Warm-Cream Home Hub** ([`home_page_display`](app/src/main/java/com/demo/opencv/fragments/home_page_display.java)): **Look Up (`Call`)**, **Look Left (`Quick chat`)**, **Look Right (`Talk`)**. Every gaze target can also be tapped so a caregiver can always step in.

| | |
|---|---|
| ![Vakyam 2.0 Home Hub: Call, Quick chat, Talk](docs/assets/screenshots/v2/home-v2.png) | ![Vakyam 2.0 Calibrate: 6 eye templates](docs/assets/screenshots/v2/calibrate-v2.png) |
| **1. Three-way Home Hub** — `Call` (Up), `Quick chat` (Left), `Talk` (Right) + `Calibrate` / `Settings` | **2. Hands-free Calibration** — Six eye crops captured via [`CalibrationStabilityGate`](app/src/main/java/com/demo/opencv/vision/CalibrationStabilityGate.kt) & [`CalibrationTemplateCheck`](app/src/main/java/com/demo/opencv/vision/CalibrationTemplateCheck.kt) |
| ![Vakyam 2.0 Quick Chat clinical phrases](docs/assets/screenshots/v2/quick-chat-v2.png) | ![Vakyam 2.0 Yes/No caregiver call intercept](docs/assets/screenshots/v2/yes-no-call-v2.png) |
| **3. Quick Chat (2 Glances)** — Clinical, basic, emotion & `My phrases` cards with optional caregiver call prompt | **4. Instant Yes / No Intercept** — [`YesNoQuestion`](app/src/main/java/com/demo/opencv/yesno/YesNoQuestion.kt) skips typing on binary questions (English, Hinglish & live calls) |
| ![Vakyam 2.0 Type + Hinglish LLM](docs/assets/screenshots/v2/type-hinglish-v2.png) | ![Vakyam 2.0 Finish & SOS overlay](docs/assets/screenshots/v2/finish-sos-v2.png) |
| **5. Ambiguous Keyboard + Offline LLM** — `terrace` + `"aapko kaha jana hai"` → *"Mujhe terrace par jana hai."* | **6. Finish & Eye-Triggered SOS** — Speak offline in-room (`Speak`), return (`Back`), or place urgent `SOS` call |
| ![Vakyam 2.0 Bolna 2-way live call](docs/assets/screenshots/v2/live-call-v2.png) | ![Vakyam 2.0 Home ETA banner after call](docs/assets/screenshots/v2/home-eta-v2.png) |
| **7. Bolna 2-Way Live Call** — [`CallScreen`](app/src/main/java/com/demo/opencv/calls/CallScreen.kt) & [`CaptionController`](app/src/main/java/com/demo/opencv/calls/CaptionController.kt) relay real-time Hindi/English turns | **8. Post-Call ETA Banner** — `report_eta_to_vakyam` pins caregiver ETA (*"Aap 5 minute mein aa rahe hain."*) onto Home |

![Vakyam 2.0 dark-room ring light in action](docs/assets/screenshots/v2/ring-light-darkroom-v2.png)
*9. Dark-Room Ring Light (`LowLightPolicy`, `<3 lux`) — lights the patient's face evenly in a pitch-dark room while subtracting its own lux contribution.*

### Additional core screens (`v1.0` iQOO 13 `adb` captures)

| | |
|---|---|
| ![Blink-only QWERTY Spell screen](docs/assets/screenshots/spell.png) | ![Sensor Health & telemetry panel](docs/assets/screenshots/sensor-health.png) |
| **Spell (Blink-Only QWERTY)** — Row-then-key scanning ([`ScanningEngine`](app/src/main/java/com/demo/opencv/features/blinkkeyboard/ScanningEngine.kt), 350–1200 ms deliberate blink) | **Sensor Health** — Live thermal tier, battery °C, lux, CCT warm tint, and blink-rate simulation controls |

---

## End-to-end conversation & call flow

```mermaid
flowchart LR
    A["Caregiver speaks or calls<br/>aapko khane me kya chahiye"] --> B["Audio input<br/>Whisper STT or Bolna Live Relay"]
    B --> C{"Binary yes or no<br/>question?"}
    C -- "yes" --> D["YES or NO overlay<br/>look left or right"]
    C -- "no" --> E["Talk keyboard<br/>4 letter groups, 1 gesture per letter"]
    E --> F["Pick keywords<br/>e.g. roti, dal"]
    F --> G["Sentence builder<br/>Gemma 4 E2B or deterministic fallback"]
    G --> H["Finish screen<br/>Speak, SOS, or Call"]
    D --> I["In-room Android TTS<br/>or Bolna 2-way PSTN call"]
    H --> I
    I --> J["PersonalLexicon + ETA banner<br/>learned for next time"]
    style G fill:#1e3a8a,stroke:#ffffff,color:#ffffff
    style I fill:#1e3a8a,stroke:#ffffff,color:#ffffff
```

---

## System architecture

Model-View-Presenter across four asynchronous layers: CameraX frame analysis, SensorHealthController, on-device Edge AI (`GemmaManager` + `OfflineSpeechRecognizer`), and remote telephony (`BolnaManager` + `BolnaLiveBridge` + `PatientCalls`).

```mermaid
flowchart TB
    subgraph VIEW["View Layer - MainActivity and Fragments"]
        CAM["CameraX Front Camera<br/>YUV to RGB Mat"]
        UI["Home 3-Way Hub · Quick Chat<br/>Talk · Spell · Calibrate · Data · Settings"]
        CALLUI["CallScreen · CaptionController<br/>YesNoOverlay · RestOverlay · RingLight"]
    end

    subgraph PRES["Presenter Layer"]
        P["Presenter<br/>routes gaze and blink events"]
    end

    subgraph VISION["vision/ - Gaze and Motion Pipeline"]
        MODEL["Model + GoogleFaceDetector<br/>ML Kit 16-pt eye contours"]
        EYE["EyeDetection<br/>zero-mean MSE + 1 Euro filter"]
        STAB["MotionSensorStabilizer<br/>IMU jerk guard + DwellSelector"]
    end

    subgraph TEXT["textEntry/ - Language and Context"]
        TEM["TextEntryManager + BlurryInput<br/>English and Hinglish lexicons"]
        HING["HinglishDetector + PersonalLexicon"]
    end

    subgraph AI["AI/ + calls/ - Edge AI and Telephony"]
        GEMMA["GemmaManager + Whisper<br/>LiteRT-LM and sherpa-onnx"]
        BOLNA["BolnaManager + PatientCalls<br/>Outbound, Inbound, SOS transfer"]
        BRIDGE["BolnaLiveBridge<br/>live turn and ETA sync"]
        RELAY["tools/bolna_live_relay.py<br/>Cloud Run or ADB Tunnel"]
    end

    subgraph SENS["sensors/ + rest/"]
        SHC["SensorHealthController<br/>FrameRateGovernor and RestController"]
    end

    CAM --> SHC --> P
    P --> MODEL --> EYE --> STAB --> P
    P --> TEM --> HING
    TEM --> GEMMA
    GEMMA --> TEM
    TEM --> UI
    P --> BOLNA --> CALLUI
    BOLNA <--> BRIDGE <--> RELAY
    SHC --> GEMMA
    SHC --> CALLUI
```

---

## Repository structure

```text
vakyam_bolna.ai/
├── app/                                      # Android application (applicationId: com.vakyam.bolna, v2.0)
│   ├── build.gradle                          #   minSdk 26 · targetSdk 34 · Java 17 + Kotlin 2.4
│   ├── libs/                                 #   vendored sherpa-onnx AAR (offline Whisper STT)
│   └── src/
│       ├── main/
│       │   ├── assets/                       # EnglishWords (5,009) · HinglishWords (1,068) · Bigrams
│       │   ├── java/com/demo/opencv/
│       │   │   ├── MainActivity.java                 # View: CameraX analyzer, tabs, overlays
│       │   │   ├── Presenter.java                    # MVP gesture router
│       │   │   ├── UserDataManager.java              # Settings, calibration templates & Bolna config
│       │   │   ├── VakyamStartupSplashView.java      # 4-Act procedural startup lockup animation
│       │   │   ├── VakyamLogoLockupDrawable.java     # Vector brand lockup on Home
│       │   │   ├── AI/                               # GemmaManager · BolnaManager · BolnaLiveBridge
│       │   │   │                                     #   BolnaCatalog · BolnaPayloads · BolnaExecution
│       │   │   │                                     #   BolnaTransport · BolnaJson · FacialTone
│       │   │   │                                     #   SosRequester · HelpStatus · GeminiManager
│       │   │   ├── calls/                            # PatientCalls · CallScreen · CaptionController · DistressPhrases
│       │   │   ├── vision/                           # Model · EyeDetection · GoogleFaceDetector
│       │   │   │                                     #   GazeDwellSelector · BallisticGestureDetector
│       │   │   │                                     #   NormalizedIrisEstimator · OneEuroFilter
│       │   │   │                                     #   MotionSensorStabilizer · PhoneMotionTracker
│       │   │   │                                     #   CalibrationStabilityGate · CalibrationTemplateCheck
│       │   │   ├── textEntry/                        # TextEntryManager · BlurryInput · KeyboardManager
│       │   │   │                                     #   QuickChatManager · HinglishDetector · HinglishLexicon
│       │   │   ├── features/blinkkeyboard/           # ScanningEngine · BlinkDetector · EyeClosureEstimator
│       │   │   ├── yesno/                            # YesNoQuestion · YesNoController · YesNoOverlay
│       │   │   ├── rest/                             # RestController · RestOverlay
│       │   │   ├── sensors/                          # SensorHealthController · ThermalPolicy · LowLightPolicy
│       │   │   │                                     #   BatteryThermalMonitor · WarmTintPolicy · BlinkRateMonitor
│       │   │   ├── metrics/                          # TypingTest · TypingTrial · TrialReport (CSV export)
│       │   │   ├── personal/                         # PersonalLexicon · PrefsLexiconStore
│       │   │   ├── other/                            # AudioManager (TTS) · OfflineSpeechRecognizer
│       │   │   └── fragments/                        # home_page_display · text_mode_display · quick_chat_display ...
│       │   └── res/                                  # layouts, values + values-hi, brand drawables
│       ├── test/                                     # 46 JVM unit test files (404/404 passing)
│       └── androidTest/                              # On-device Gemma inference test
├── opencv/                                   # Vendored OpenCV Android SDK 4.7.0
├── tools/
│   ├── bolna_live_relay.py                   # Zero-dependency live-call HTTP relay (echo filter + yes/no turn sync)
│   └── telemetry/                            # ADB sensor telemetry & stress scripts
├── Dockerfile                                # Cloud Run container for tools/bolna_live_relay.py
├── final_logo/                               # Official Vakyam brand lockups & vector assets
└── docs/
    ├── architecture/telephony.md             # 2-way telephony & SOS architecture plan
    ├── sensors/                              # Design docs for thermal, battery & CCT safeguards
    └── assets/
        ├── events/                           # Award & Noble ICU validation photographs
        └── screenshots/                      # Vakyam 2.0 (v2/) & Vakyam 1.0 iQOO 13 captures
```

---

## The gaze pipeline

One camera frame, start to finish ([`Model.classifyGaze`](app/src/main/java/com/demo/opencv/vision/Model.java)):

```mermaid
flowchart LR
    subgraph S1["1. Locate Eyes"]
        FR["RGB Frame"] --> ROT["Rotate 0, 90, 270, 180"]
        ROT --> MLK["ML Kit Face + Contours"]
        MLK --> CROP["Grayscale Eye Crops"]
    end
    subgraph S2["2. Classify Gaze"]
        TM["Zero-Mean MSE Match<br/>6 calibrated templates"]
        CL["Eyes Closed Check<br/>open prob at most 0.15"]
        ARB["Two-Eye Arbitration"]
        TM --> ARB
        CL --> ARB
    end
    subgraph S3["3. Reject Motion"]
        JERK{"IMU Jerk Over<br/>35.0 m/s3?"}
    end
    subgraph S4["4. Dwell Gate"]
        DW["Dwell Selector<br/>300 ms gaze, 450 ms closed"]
    end
    CROP --> TM
    MLK --> CL
    ARB --> JERK
    JERK -- "steady" --> DW
    JERK -- "shaking" --> X["Hold cancelled<br/>typing state preserved"]
    DW --> OUT["Confirmed Selection<br/>to Presenter"]
    style JERK fill:#1e3a8a,stroke:#ffffff,color:#ffffff
    style OUT fill:#1e3a8a,stroke:#ffffff,color:#ffffff
```

Before calibration, [`NormalizedIrisEstimator`](app/src/main/java/com/demo/opencv/vision/NormalizedIrisEstimator.kt), [`OneEuroFilter`](app/src/main/java/com/demo/opencv/vision/OneEuroFilter.kt), and [`BallisticGestureDetector`](app/src/main/java/com/demo/opencv/vision/BallisticGestureDetector.kt) keep navigation usable via left/right/up saccades.

---

## Algorithms

### Template matching on mean-removed eye crops
[`EyeDetection`](app/src/main/java/com/demo/opencv/vision/EyeDetection.java) compares each eye crop against that eye's six calibration templates using Mean Squared Error **after subtracting each image's mean brightness**, eliminating exposure drift and screen-glow bias. A match must stay below the sensitivity threshold *and* beat the runner-up (`best ≤ 0.9 × second-best`).

### Time-based dwell selection
[`GazeDwellSelector`](app/src/main/java/com/demo/opencv/vision/GazeDwellSelector.kt) runs on elapsed wall-clock time (`300 ms` + `≥ 3` frames for directional gaze; `450 ms` for intentional eye closure so `100–400 ms` natural blinks are ignored), because thermal throttling shifts camera rate between `10` and `30 fps`.

### IMU shock & tremor protection
[`MotionSensorStabilizer`](app/src/main/java/com/demo/opencv/vision/MotionSensorStabilizer.kt) computes linear-acceleration jerk (`J(t) = ||da/dt||`, default `jerkThreshold = 35.0f` m/s³, `suppressionDurationMs = 300L` ms) to pause gaze selection during wheelchair curb bumps without clearing typed words, while [`PhoneMotionTracker`](app/src/main/java/com/demo/opencv/vision/PhoneMotionTracker.kt) separates real shakes (`> 1.2 rad/s`) from mild hand tremor (`< 0.3 rad/s`).

### Four-group ambiguous keyboard & typing metrics
[`BlurryInput`](app/src/main/java/com/demo/opencv/textEntry/BlurryInput.java) assigns letters to 4 groups (`a-f`, `g-m`, `n-t`, `u-z` — `1 gesture per letter`) and ranks matches across `5,009` English words, `1,068` Hinglish words, bigrams, [`PersonalLexicon`](app/src/main/java/com/demo/opencv/personal/PersonalLexicon.kt), and caregiver speech context. [`metrics/`](app/src/main/java/com/demo/opencv/metrics) exports WPM, minimum-string-distance error rate, and selections per character (SPC) as CSV.

---

## On-device sentence generation

[`GemmaManager`](app/src/main/java/com/demo/opencv/AI/GemmaManager.kt) supports **Gemma 4 E2B** (`gemma-4-E2B-it.litertlm`, ~2.6 GB) via **Google LiteRT-LM** (`GPU → CPU` with a real probe inference) alongside a zero-overhead deterministic fallback:

- **Two-tier hardware design:** Budget `4 GB` smartphones (`₹7,000–₹10,000`) run the `<250 MB` Tier A core with deterministic `fallbackSentence()` (`water` → *"I would like some water, please."*, `paani` → *"Mujhe paani chahiye."*), while `8 GB+` devices run on-device **Gemma 4 E2B** sentence expansion (`1.36 s` logged CPU latency in testing).
- **Testing flag transparency:** [`GemmaManager.kt`](app/src/main/java/com/demo/opencv/AI/GemmaManager.kt#L514) ships with `LOCAL_LLM_ENABLED = false` by default during cooler/lightweight phone testing; flip it to `true` after pushing `gemma-4-E2B-it.litertlm` to benchmark full on-device 2B inference.
- **Guard rails:** Output is checked against blank strings, Devanagari leakage, bare keyword echoes, and `POWER_SAVER` thermal deferral.

---

## English and Hinglish

- **One Roman keyboard:** [`HinglishLexicon`](app/src/main/java/com/demo/opencv/textEntry/HinglishLexicon.kt) maps canonical Hinglish words and common spelling variants (`nahi` ← `nahin`, `nhi`, `nai`).
- **Automatic per-utterance detection:** [`HinglishDetector`](app/src/main/java/com/demo/opencv/textEntry/HinglishDetector.kt) classifies each phrase from Hinglish-only words, code-mixing, caregiver context, and prior turns — steering prediction ranking, Gemma examples, and Indian-English vs. Hindi TTS voice selection.

---

## Sensor safeguards

Full design notes live in [`docs/sensors/`](docs/architecture/sensors.md).

| Safeguard | Reads | Action | Source |
|---|---|---|---|
| **Thermal governor** | `PowerManager` thermal status & headroom | `FULL` 30 fps → `BALANCED` 24 fps → `POWER_SAVER` 20 fps; defers LLM when hot | [`ThermalPolicy.kt`](app/src/main/java/com/demo/opencv/sensors/ThermalPolicy.kt) |
| **Charging-heat alarm** | Battery thermistor | Warm alert at `42 °C`; alarm-stream chime + spoken unplug prompt at `45 °C` while charging | [`BatteryHeatGuard.kt`](app/src/main/java/com/demo/opencv/sensors/BatteryHeatGuard.kt) |
| **Low-light ring light** | Front lux sensor | Draws bright edge ring below `3 lux` (`3 s` hold); subtracts own ring lux so it never self-cancels | [`LowLightPolicy.kt`](app/src/main/java/com/demo/opencv/sensors/LowLightPolicy.kt) |
| **Warm ambient tint** | CCT sensor | Smooth mired-space amber overlay up to `14%` alpha toward `2700 K` | [`WarmTintPolicy.kt`](app/src/main/java/com/demo/opencv/sensors/WarmTintPolicy.kt) |
| **Sleep / rest & blink** | Eye-open & blink rate | Dim rest overlay (`RestController`) after 1 min closed/absent; *"Rest your eyes"* under `6 blinks/min` | [`RestController.kt`](app/src/main/java/com/demo/opencv/rest/RestController.kt) |

---

## Building with Bolna

In-room speech stays completely offline. When a caregiver is out of earshot, Vakyam uses [Bolna v2](https://www.bolna.ai/) + **Sarvam AI** (`saaras:v4` STT + `bulbul:v3` TTS) for live two-way PSTN calling ([`docs/architecture/telephony.md`](docs/architecture/telephony.md)):

| Capability | How it works | Implementation |
|---|---|---|
| **Phone calls by eye** | Home **Call** / Finish **Call** (`POST /v2/call`), polled every `2 s` (`Queued → Ringing → On call → Done`) | [`BolnaManager.kt`](app/src/main/java/com/demo/opencv/AI/BolnaManager.kt), [`PatientCalls.kt`](app/src/main/java/com/demo/opencv/calls/PatientCalls.kt) |
| **Live-call relay & captions** | `tools/bolna_live_relay.py` (Deployable via `Dockerfile` to Cloud Run or `adb reverse` + tunnel) bridges `send_context_to_vakyam` & `wait_for_vakyam_reply`, filtering Bolna echo/fillers and rendering large gaze-paced captions | [`tools/bolna_live_relay.py`](tools/bolna_live_relay.py), [`BolnaLiveBridge.kt`](app/src/main/java/com/demo/opencv/AI/BolnaLiveBridge.kt), [`CaptionController.kt`](app/src/main/java/com/demo/opencv/calls/CaptionController.kt) |
| **Dynamic Yes/No & Talk switching** | Mid-call caregiver questions automatically open **YES / NO** (`yes_no`) or **Talk** (`open`) and speak the patient's reply back on the live PSTN call | [`PatientCalls.kt`](app/src/main/java/com/demo/opencv/calls/PatientCalls.kt), [`YesNoController.kt`](app/src/main/java/com/demo/opencv/yesno/YesNoController.kt) |
| **Inbound Envoy & ETA** | Polls inbound agent executions (`15 s`) behind CG-NAT; `report_eta_to_vakyam` pins arrival ETA onto Home | [`BolnaManager.kt`](app/src/main/java/com/demo/opencv/AI/BolnaManager.kt), [`HelpStatus.kt`](app/src/main/java/com/demo/opencv/AI/HelpStatus.kt) |
| **SOS & human handoff** | Urgent distress phrases / Finish `SOS` trigger `transfer_call` to the emergency contact + optional alert webhook | [`SosRequester.kt`](app/src/main/java/com/demo/opencv/AI/SosRequester.kt), [`DistressPhrases.kt`](app/src/main/java/com/demo/opencv/calls/DistressPhrases.kt) |
| **11 Indian languages & 16 voices** | Hindi/Hinglish, English (India), Marathi, Tamil, Telugu, Bengali, Gujarati, Kannada, Malayalam, Punjabi, Odia across 16 `bulbul:v3` voices (plus facial mood tone via ML Kit) | [`BolnaCatalog.kt`](app/src/main/java/com/demo/opencv/AI/BolnaCatalog.kt), [`FacialTone.kt`](app/src/main/java/com/demo/opencv/AI/FacialTone.kt) |

### Setup (Bolna Live Relay & Demo Mode)

```bash
# Option A: Run local relay + USB phone bridge
python tools/bolna_live_relay.py --port 8765 --hold-seconds 9.0
adb reverse tcp:8765 tcp:8765
cloudflared tunnel --url http://localhost:8765

# Option B: Deploy zero-dependency relay to Google Cloud Run
docker build -t vakyam-bolna-relay .
```

1. Add `BOLNA_API_KEY` (and optional `BOLNA_LIVE_BRIDGE_URL`) in `local.properties` or `.env` (both gitignored) or paste in **Settings → Phone calls by eye**.
2. Tap **Provision / update agents** to create Outbound & Inbound Envoy agents from code, or toggle **Demo simulation** for offline scripted walkthroughs.

---

## Visual gallery

All ten iQOO 13 `adb` reference captures (`v1.0`) remain available under [`docs/assets/screenshots/`](docs/assets/screenshots/) alongside Vakyam 2.0 captures in [`docs/assets/screenshots/v2/`](docs/assets/screenshots/v2/):

| | |
|---|---|
| ![calibrate](docs/assets/screenshots/calibrate.png) | ![letters](docs/assets/screenshots/type-letters.png) |
| **Calibrate (v1.0)** — six eye templates | **Type, letter layer (v1.0)** — 4 letter groups |
| ![words](docs/assets/screenshots/type-words.png) | ![sentence](docs/assets/screenshots/type-sentence.png) |
| **Type, word layer (v1.0)** — candidates for group sequence | **Keyword + question → sentence (v1.0)** — 1.36 s CPU |
| ![finish](docs/assets/screenshots/type-finish.png) | ![quick chat](docs/assets/screenshots/quick-chat.png) |
| **Finish (v1.0)** — speak or go back | **Quick chat (v1.0)** — categories |

---

## Technology stack

| Layer | Technology |
|---|---|
| **Platform** | Android `minSdk 26` · `targetSdk 34` (`com.vakyam.bolna` v2.0) · Java 17 + Kotlin 2.4 · AGP 8.13 |
| **Architecture** | Model-View-Presenter · Navigation component · ViewBinding · LiveData · Coroutines `1.10.2` |
| **Vision & Gaze** | CameraX `1.1` · Google ML Kit Face Detection `16.1.5` · OpenCV `4.7.0` (vendored) |
| **On-Device AI** | Gemma 4 E2B on LiteRT-LM `0.17.1` (GPU → CPU) + deterministic fallback |
| **Offline Speech** | Android `SpeechRecognizer` + Whisper (`base`, int8) via `sherpa-onnx` `1.13.8` + Android `TextToSpeech` |
| **2-Way Telephony** | Bolna v2 REST API + Sarvam AI (`saaras:v4` STT, `bulbul:v3` TTS) + Python `bolna_live_relay.py` (`Dockerfile`) |
| **Storage & Charts** | Jetpack DataStore · SharedPreferences · MPAndroidChart `3.1.0` |
| **Tests** | JUnit 4 (`404` passing JVM tests across `46` files) + Android instrumentation test |

---

## Installation

Prerequisites: **Android Studio** (or Android SDK command-line tools) with **JDK 17**, and an **Android 8.0+** phone with USB debugging enabled.

```bash
git clone https://github.com/harshadd-ops/vakyam_bolna.ai.git
cd vakyam_bolna.ai
```

### 1. Build and install

```powershell
# Windows (PowerShell)
.\gradlew.bat :app:assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk
```

```bash
# Linux / macOS
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

### 2. Push Gemma 4 E2B (~2.6 GB, optional for 8 GB+ devices)

```bash
adb push Models/gemma-4-E2B-it.litertlm /sdcard/Android/data/com.vakyam.bolna/files/
```

*(Set `LOCAL_LLM_ENABLED = true` in [`GemmaManager.kt`](app/src/main/java/com/demo/opencv/AI/GemmaManager.kt#L514) when running local 2B inference.)*

### 3. Push offline Whisper ASR (~150 MB, optional)

```bash
mkdir -p Models/asr && cd Models/asr
curl -L -O https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-whisper-base.tar.bz2
tar -xjf sherpa-onnx-whisper-base.tar.bz2 --strip-components=1 --wildcards \
    '*/base-encoder.int8.onnx' '*/base-decoder.int8.onnx' '*/base-tokens.txt'
adb push base-encoder.int8.onnx base-decoder.int8.onnx base-tokens.txt \
    /sdcard/Android/data/com.vakyam.bolna/files/models/asr/
```

> Without Gemma pushed, Vakyam speaks complete sentences via `fallbackSentence()`; without Whisper pushed, it uses Android's system recogniser when online.

---

## Running

| Command | Purpose |
|---|---|
| `.\gradlew.bat :app:assembleDebug` | Build the debug APK (`app/build/outputs/apk/debug/`) |
| `.\gradlew.bat :app:installDebug` | Build and install on connected phone |
| `.\gradlew.bat :app:testDebugUnitTest` | Run all **404** JVM unit tests (`46` files) |
| `.\gradlew.bat :app:connectedDebugAndroidTest` | Run on-device Gemma inference instrumentation test |

---

## Debug hooks

```bash
# Test sentence expansion
adb shell am broadcast -a com.vakyam.debug.GEMMA --es keywords "paani, thanda" --es language Hinglish

# Inject caregiver question context or speak directly
adb shell am broadcast -a com.vakyam.debug.SPEAK --es context "What would you like to eat?"
adb shell am broadcast -a com.vakyam.debug.SPEAK --es text "Mujhe paani chahiye"

# Inject CCT / thermal / battery telemetry
adb shell am broadcast -a com.vakyam.debug.SENSOR --ef cct 2700
adb shell cmd thermalservice override-status 3
adb shell dumpsys battery set temp 460
adb shell cmd thermalservice reset && adb shell dumpsys battery reset
```

---

## Feature matrix

| Capability | Letter-by-letter gaze | Ambiguous keyboard | **Ambiguous + LLM** | Blink keyboard (`Spell`) | **Bolna 2-Way Call** |
|---|---|---|---|---|---|
| **Input** | 6 eye gestures | 6 eye gestures | 6 eye gestures | Blink only | Yes/No or Talk gaze |
| **Gestures per letter** | 2 | 1 | 1 (fewer words) | Row/col scan | Real-time reply |
| **Full-sentence expansion** | — | — | **Yes (Gemma 4 + fallback)** | — | **Yes (11 languages)** |
| **Uses caregiver context** | — | — | **Yes** | — | **Yes (live captions)** |
| **Works offline** | Yes | Yes | Yes | Yes | Demo mode / PSTN online |

---

## Testing

All vision, dwell, sensor, dictionary, blink, live-bridge, and Bolna payload logic is decoupled from Android views using injected clocks and transports:

- **404 / 404 JVM unit tests passing** in `5.226 s` across **46 test files** under [`app/src/test/`](app/src/test/java/com/demo/opencv) (`.\gradlew.bat :app:testDebugUnitTest`).
- **Transit simulation:** `TransitRobustGazeIntegrationTest` and `ProfessionalTransitCalibrationHarnessTest` test synthetic vibration and IMU shock suppression.
- **Bolna live relay & call flow tests:** `BolnaLiveBridgeTest`, `BolnaManagerTest`, `BolnaPayloadsTest`, `BolnaCatalogTest`, `FacialToneTest`, and `YesNoQuestionTest`.

---

## Roadmap

- **Hardware Maker-Lab Kit (`<₹800` BOM):** Universal 3D-printed bed-rail / ALIMCO wheelchair phone mount (`<₹500`) + ESP32/BLE caregiver emergency room-bell (`<₹300`).
- **Clinical Marathi & Indic Expansion:** Marathi lexicon, bigrams, and multi-patient clinical trials across Pune neuro-rehab centers.
- **Release & Distribution:** Signed release APK with R8 shrinking, in-app model downloader, and root open-source `LICENSE`.

---

## Documentation

- **Bolna Integration Architecture:** [docs/architecture/telephony.md](docs/architecture/telephony.md)
- **Sensor Safeguards:** [docs/architecture/sensors.md](docs/architecture/sensors.md)
- **Telemetry & Relay Tools:** [tools/telemetry/README.md](tools/telemetry/README.md) · [tools/bolna_live_relay.py](tools/bolna_live_relay.py)

---

## Acknowledgements

- **Google** — Gemma, LiteRT-LM, and ML Kit Face Detection.
- **Bolna AI & Sarvam AI** — 2-way multilingual voice telephony (`saaras:v4` / `bulbul:v3`).
- **OpenCV** — Android SDK 4.7.0 vendored under [`opencv/`](opencv).
- **k2-fsa / sherpa-onnx** & **OpenAI Whisper** — offline speech recognition.
- **Casiez, Roussel & Vogel** — *1€ Filter* (ACM CHI 2012).
- **PhilJay / MPAndroidChart** — charts on the Data screen.

---

## License

No root `LICENSE` file has been added to this repository yet. Third-party components retain their respective licences: OpenCV and dependencies under [`opencv/etc/licenses/`](opencv/etc/licenses), `sherpa-onnx` under Apache 2.0, and Gemma under Google's Gemma Terms of Use.

<div align="center">
<br/>
<sub><b>Vakyam 2.0</b> · Gaze → Keywords → Sentence → Voice &amp; 2-Way Call</sub>
</div>
