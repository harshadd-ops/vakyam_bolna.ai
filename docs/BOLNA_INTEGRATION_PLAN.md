# Vakyam × Bolna — Implementation Plan

Status: implemented in phases 1–5 below. Every Bolna endpoint and JSON shape used here was checked
against the live API (`api.bolna.ai`, 4 Nov 2026) with a throwaway agent that was deleted afterwards.

## Ground rules (unchanged)

- In-room speech stays 100% offline. Look Left on the Finish screen still goes to `AudioManager`
  only; no Bolna code runs unless the user picks a call action by eye or a caregiver turns on
  inbound monitoring.
- A long eye closure never places a call (`BlinkRateMonitor` rest and `BlinkKeyboardOverlay` pause
  keep that gesture). The battery heat guard never places a call.
- No new SDKs. One `HttpURLConnection` client talks to `https://api.bolna.ai`; Sarvam, Plivo and
  OpenAI are configured *inside* the Bolna agent.
- Only the patient-approved sentence and a little call context leave the phone, and only when a
  call is placed.

## What the live API check changed

| Earlier assumption | Live behaviour | What we do now |
| --- | --- | --- |
| `task_type: "extraction"` with `extraction_details` gives flat `extracted_data` keys | Retired. Extractions are **dispositions** (`POST /dispositions/bulk`); results are nested `extracted_data[category][name] = {subjective, objective, confidence, …}` | Provisioning creates the `Vakyam` disposition category; the parser reads the nested shape and still accepts the old flat shape |
| Always send `agent_data.language` | Returns `400` unless the agent is multilingual with that language configured | The call language is set on the agent itself (transcriber + synthesizer); changing it in Settings re-provisions with `PUT /v2/agent/{id}`. `agent_data` only carries a `voice_id` for an urgent tone, with an automatic retry without it if Bolna rejects the voice |
| Poll for ~45 s | Calls can run 120 s plus ringing, then post-call extraction | Poll up to 6 min; `call-disconnected` stays non-terminal until `completed` |
| `api_tools.tools` must be a JSON string | An array of tool objects is accepted and stored as-is | Array form, `transfer_call` + `custom_task` |

## Decisions

### 1. One-tap agent provisioning
Settings has **Provision / update agents**. It builds the agents from code, so the Sarvam
`saaras:v4` + `bulbul:v3` pipeline, interruption settings, tools and extractions are reproducible:

- `POST /v2/agent` (201 → `agent_id`) when no agent is saved, otherwise `PUT /v2/agent/{id}`.
- Two agents: **Outbound Envoy** (speaks the patient's sentence, SOS, answer-back) and **Inbound
  Envoy** (answers calls to the patient's number with a fixed greeting, takes the message and the
  caller's yes/no question). Separate agents keep the inbound greeting free of per-call variables.
- `POST /dispositions/bulk` once per new agent: `caregiver_response`, `caregiver_eta_minutes`,
  `caregiver_coming` (YES/NO/NA), `caregiver_question_for_patient`, and `caller_name` on inbound.
- **Check connection** (`GET /v2/agent/{id}`) confirms the key and agent before a demo.
- The API key can come from `local.properties` (`bolna.apiKey=bn-…`, gitignored) as a debug-build
  default, so it is never committed.

### 2. Tone from the face, confirmed by the user
- `GoogleFaceDetector` already runs ML Kit classification and contours on every frame. It now also
  exposes `smilingProbability` and a brow-to-eye ratio (eyebrow-bottom contour to eye contour,
  over eye width).
- `FacialToneEstimator` smooths these (exponential moving average, plus a slow per-person
  baseline for the brow so no fixed threshold is assumed) into `WARM`, `CALM` or `URGENT`.
  The sentence's urgency (`CRITICAL`) also gives `URGENT`. With no face, it reads `CALM`.
- When the Finish screen opens, the tone is frozen and shown on a **Tone** chip
  (“Tone: Warm · from your face”). **Look Up** cycles Warm → Calm → Urgent, and the chip then reads
  “chosen by you”. Nothing is sent until the user looks Right to call.
- The confirmed tone reaches the call as `user_data.facial_tone` + `tone_instructions` in the
  prompt. `URGENT` also switches the Sarvam voice per call (`agent_data.voice_id`) to a crisper
  voice of the same gender.

### 3. Two-way call loop
- **Outbound:** Look Right → `POST /call` → poll `GET /executions/{id}` every 2 s. A call banner on
  the Text screen shows Queued → Ringing → On call → Wrapping up → Done, with the caregiver's reply.
- On `completed`, `caregiver_response` goes into the context box (so the existing context words and
  Gemma suggest reply words), and `caregiver_question_for_patient`, if it is a yes/no question,
  opens the full-screen Yes/No screen.
- **Answering:** the answer is spoken in the room as before; with **Phone my answer back** on
  (default on), a short follow-up call tells the caregiver “Rajesh answered YES to: …”.
- **Inbound:** with **Watch for incoming calls** on, the app polls
  `GET /v2/agent/{inbound_agent_id}/executions?call_type=inbound` every 15 s while it is open
  (a phone behind CG-NAT cannot take webhooks). A live call shows a banner; a finished one puts the
  caller's message on screen and opens Yes/No for their question; the answer is phoned back to the
  caller's number. Calls that were already there when monitoring started are not replayed.
- **Bind number:** `POST /inbound/setup` with the Bolna phone-number ID links the Inbound Envoy to a
  purchased Plivo/Exotel number.

### 4. SOS by eye
- Two deliberate looks, never a closure: **Look Left-Up** on the Finish screen (the SOS chip), or
  picking *I feel extreme pain* / *I need to go to the hospital* in Quick chat, opens a Yes/No
  confirmation “Call for emergency help now?”. Look Left = yes, then the SOS call is placed.
- The SOS call goes to the caregiver with `urgency_level: CRITICAL`, `message_kind: SOS`, the urgent
  voice and an “Emergency!” opening in the call language.
- Function calling on the agent: `transfer_call` (warm handoff to the **emergency contact**, e.g.
  family or doctor) and, when an alert URL is set, a `custom_task` that POSTs the reason to it
  (any webhook, e.g. ntfy, Slack, Make).
- If the caregiver does not answer (`no-answer`, `busy`, `failed`), the app dials the emergency
  contact directly.

### 5. Indian languages
- Settings → **Call language** (English, Hindi/Hinglish, Marathi, Tamil, Telugu, Bengali, Gujarati,
  Kannada, Malayalam, Punjabi, Odia) and **Sarvam voice** (all 16 bulbul:v3 voices).
- The patient keeps typing in English or Hinglish; the agent greets in the call language (native
  script template), and its prompt tells it to restate and converse in that language.
- Changing either applies to the agent with the provisioning button (the app marks the agent as out
  of date until then).

### 6. Demo reliability
- **Check connection**, **Test call**, **Stop call** and **Simulate caregiver question** buttons,
  plus a live status line in Settings.
- **Demo simulation mode**: a scripted transport plays a realistic call (statuses, transcript,
  caregiver question) with no network, clearly labelled *SIMULATED* on every banner, for when venue
  Wi‑Fi fails.
- One call at a time (repeated looks cannot double-dial); `POST /call` is retried only when the
  request never left the phone; `429` waits for `retry_after_seconds`; polling tolerates network
  errors.
- JVM tests cover payloads, the nested extraction parser, execution lifecycle, the simulated
  call end to end, the tone estimator, the Finish-screen gaze map and SOS confirmation.

## Files

- `AI/BolnaJson.kt` – small JSON reader/writer (org.json is stubbed in JVM tests).
- `AI/BolnaCatalog.kt` – languages, voices, greetings.
- `AI/BolnaPayloads.kt` – agent configs, dispositions, call payloads.
- `AI/BolnaExecution.kt` – execution / list parsing.
- `AI/BolnaTransport.kt` – HTTP transport and the simulated one.
- `AI/BolnaManager.kt` – provisioning, calls, polling, SOS, answer-back, inbound monitor.
- `AI/FacialTone.kt` – tone enum and estimator.
- Wiring: `GoogleFaceDetector`, `DetectionOutput`, `Model`, `Presenter`, `TextEntryManager`,
  `KeyboardData`, `QuickChatManager`, `YesNoController`, `MainActivity`, `UserDataManager`,
  `dev_mode_display` + layouts and strings.
