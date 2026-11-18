#!/usr/bin/env python3
"""
Vakyam x Bolna Live-Call Context Bridge Relay (Zero-Dependency Python 3)

Bridges Bolna AI's cloud custom tools (`send_context_to_vakyam` and `wait_for_vakyam_reply`)
with the Vakyam Android app over USB (`adb reverse tcp:8765 tcp:8765`) or Wi-Fi / Cloudflare Tunnel.

Quick Start:
  1. Run this relay:
       python tools/bolna_live_relay.py --port 8765 --hold-seconds 9.0
  2. Connect your Android phone over USB:
       adb reverse tcp:8765 tcp:8765
  3. Expose port 8765 to Bolna Cloud (in another terminal):
       cloudflared tunnel --url http://localhost:8765
     (or: ngrok http 8765)
  4. Paste the https://... tunnel URL into Vakyam Settings -> Live Call Bridge URL and tap "Provision agents".
"""

import argparse
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import re
import sys
import threading
import time
from typing import Any, Dict, Optional


DEFAULT_PORT = 8765
DEFAULT_HOLD_SECONDS = 9.0
STALE_TURN_SECONDS = 60.0

_FILLER_ACKS = {
    "haan", "ha", "han", "yes", "yeah", "yep", "ok", "okay", "ji", "theek", "thik",
    "theek hai", "thik hai", "acha", "achha", "accha", "hello", "hi", "hmm", "hm",
    "हाँ", "हां", "जी", "ठीक है", "अच्छा", "हेलो",
}

_ECHO_SUBSTRINGS = (
    "puchiye", "poochiye", "kya puchna", "kya poochhna", "kya sawaal", "kya sawal",
    "koi aur sawaal", "koi aur sawal", "ek second rukiye", "ek pal aur rukiye",
    "patient ki screen", "aankhon se", "jawab de rahe", "apna vakya",
    "पूछिए", "क्या पूछना", "क्या सवाल", "कोई और सवाल", "रुकिए", "स्क्रीन पर",
    "आंखों से", "आँखों से", "जवाब दे", "अपना वाक्य",
    "answering with their eyes", "patient's screen", "any other question",
    "what would you like to ask",
)


def is_echo_or_filler(question: str) -> bool:
    """Reject Bolna's own echoed prompts/fillers and bare acknowledgments before showing on patient screen."""
    cleaned = re.sub(r"[?.!,।\"']+", "", (question or "").strip().lower())
    cleaned = re.sub(r"\s+", " ", cleaned).strip()
    if not cleaned:
        return True
    if cleaned in _FILLER_ACKS:
        return True
    return any(phrase in cleaned for phrase in _ECHO_SUBSTRINGS)


def normalize_question_type(raw: Optional[str]) -> str:
    val = (raw or "").strip().lower()
    if val in ("yes_no", "yesno", "yes-no", "binary"):
        return "yes_no"
    return "open"


def parse_turn_payload(raw_body: str) -> Optional[Dict[str, str]]:
    """Parses JSON with a fallback regex extractor if unescaped quotes appear in %(question)s."""
    text = (raw_body or "").strip()
    if not text:
        return None
    try:
        obj = json.loads(text)
        if isinstance(obj, dict):
            q = str(obj.get("question") or obj.get("context") or obj.get("message") or "").strip()
            if not q:
                return None
            q_type = normalize_question_type(str(obj.get("question_type") or obj.get("type") or "open"))
            caller = str(obj.get("caller_name") or "").strip()
            return {"question": q, "question_type": q_type, "caller_name": caller}
    except Exception:
        pass

    q_type_match = re.search(r'"question_type"\s*:\s*"([^"]*)"', text)
    q_type = normalize_question_type(q_type_match.group(1) if q_type_match else "open")

    m_before = re.search(r'"question"\s*:\s*"(.*)"\s*,\s*"question_type"', text, re.DOTALL)
    m_end = re.search(r'"question"\s*:\s*"(.*)"\s*\}', text, re.DOTALL)
    extracted = (m_before.group(1) if m_before else (m_end.group(1) if m_end else "")).strip().strip('"')
    if not extracted:
        return None
    return {"question": extracted, "question_type": q_type, "caller_name": ""}


class LiveRelayState:
    def __init__(self, hold_seconds: float = DEFAULT_HOLD_SECONDS) -> None:
        self.hold_seconds = max(1.0, min(hold_seconds, DEFAULT_HOLD_SECONDS))
        self.cond = threading.Condition()
        self.counter = 0
        self.current_turn: Optional[Dict[str, Any]] = None
        self.patient_resting = False
        self.ended_by_patient = False
        self.eta: Optional[Dict[str, Any]] = None
        self.eta_counter = 0

    def refusal(self) -> Optional[Dict[str, Any]]:
        """The app said the patient ended the call or fell asleep: tell the agent instead of holding."""
        if self.ended_by_patient:
            return {"status": "call_ended_by_patient", "message": "The patient ended the call. Thank the listener and end the call."}
        if self.patient_resting:
            return {"status": "patient_resting", "message": "The patient has fallen asleep. Tell the listener kindly and end the call."}
        return None

    def set_patient_state(self, resting: bool, ended: bool) -> None:
        with self.cond:
            self.patient_resting = resting
            self.ended_by_patient = ended
            if resting or ended:
                self.current_turn = None
            self.cond.notify_all()
        print(f"[STATE] resting={resting} ended_by_patient={ended}", flush=True)

    def report_eta(self, minutes: str, coming: str) -> Dict[str, Any]:
        with self.cond:
            self.eta_counter += 1
            self.eta = {
                "eta_id": f"eta-{self.eta_counter}-{int(time.time() * 1000)}",
                "minutes": str(minutes or "").strip(),
                "coming": str(coming or "").strip(),
                "at": time.time(),
            }
        print(f"[ETA] minutes={self.eta['minutes']} coming={self.eta['coming']}", flush=True)
        return {"status": "ok", "message": "Shown on the patient's screen. Thank the listener."}

    def _expire_if_stale_locked(self) -> None:
        if self.current_turn is None:
            return
        if self.current_turn.get("status") == "answered":
            return
        if time.time() - self.current_turn.get("last_activity", 0.0) > STALE_TURN_SECONDS:
            self.current_turn = None
            self.cond.notify_all()

    def start_and_wait(self, question: str, question_type: str, caller_name: str = "") -> Dict[str, Any]:
        if is_echo_or_filler(question):
            print(f"[IGNORED_ECHO] question={question!r}", flush=True)
            return {
                "status": "ignored_echo",
                "message": (
                    "That was an acknowledgment or your own voice echo, NOT a question for the patient. "
                    "Do NOT show it on the screen. Politely ask the caller what specific question they have for the patient."
                ),
            }
        with self.cond:
            self.counter += 1
            now = time.time()
            turn = {
                "turn_id": f"turn-{self.counter}-{int(now * 1000)}",
                "question": question.strip(),
                "question_type": normalize_question_type(question_type),
                "caller_name": caller_name.strip(),
                "partial_words": "",
                "status": "pending",
                "patient_reply": None,
                "created_at": now,
                "last_activity": now,
            }
            self.current_turn = turn
            self.cond.notify_all()
            print(
                f"\n[LIVE TURN #{self.counter}] Caller asked ({turn['question_type']}): \"{turn['question']}\"",
                flush=True,
            )
            return self._wait_for_turn_locked(turn)

    def wait_existing(self) -> Dict[str, Any]:
        with self.cond:
            self._expire_if_stale_locked()
            turn = self.current_turn
            if turn is None:
                return {
                    "status": "idle",
                    "message": "No active question is pending on Vakyam.",
                }
            print(
                f"[LIVE WAIT] Continuing 9s hold for turn {turn['turn_id']} (partial='{turn['partial_words']}')",
                flush=True,
            )
            return self._wait_for_turn_locked(turn)

    def _wait_for_turn_locked(self, turn: Dict[str, Any]) -> Dict[str, Any]:
        deadline = time.monotonic() + self.hold_seconds
        turn["last_activity"] = time.time()
        turn["active_waiters"] = int(turn.get("active_waiters", 0)) + 1
        try:
            while (
                self.current_turn is not None
                and self.current_turn.get("turn_id") == turn["turn_id"]
                and turn.get("status") != "answered"
            ):
                remaining = deadline - time.monotonic()
                if remaining <= 0:
                    break
                self.cond.wait(timeout=remaining)
        finally:
            turn["active_waiters"] = max(0, int(turn.get("active_waiters", 1)) - 1)

        turn["last_activity"] = time.time()
        if turn.get("status") == "answered" and turn.get("patient_reply"):
            reply = str(turn["patient_reply"])
            print(f"[ANSWERED] Vakyam -> Bolna: \"{reply}\"", flush=True)
            return {
                "status": "answered",
                "turn_id": turn["turn_id"],
                "question": turn["question"],
                "patient_reply": reply,
                "instruction": (
                    f"Speak this patient reply aloud to the caller in plain spoken words WITHOUT any quotation marks or markdown: "
                    f"{reply} Then warmly ask the caller if they have another question, and DO NOT end or hang up the call."
                ),
            }

        turn["status"] = "still_typing"
        return {
            "status": "still_typing",
            "turn_id": turn["turn_id"],
            "question": turn["question"],
            "partial_words": turn.get("partial_words", ""),
            "message": (
                "Patient is still selecting words with their eyes on Vakyam. "
                "Call wait_for_vakyam_reply with wait='yes' immediately."
            ),
        }

    def pending_payload(self) -> Dict[str, Any]:
        with self.cond:
            self._expire_if_stale_locked()
            turn = self.current_turn
            # ETA reports stay visible for two minutes; the app deduplicates them by eta_id.
            eta = self.eta if self.eta and time.time() - self.eta["at"] < 120 else None
            extra = {"eta": {k: v for k, v in eta.items() if k != "at"}} if eta else {}
            if turn is None or turn.get("status") == "answered":
                return {"status": "idle", "source": "python-relay", **extra}
            return {
                "status": turn["status"],
                "turn_id": turn["turn_id"],
                "question": turn["question"],
                "question_type": turn["question_type"],
                "caller_name": turn.get("caller_name", ""),
                "partial_words": turn.get("partial_words", ""),
                "source": "python-relay",
                **extra,
            }

    def update_progress(self, partial_words: str, turn_id: str = "") -> bool:
        with self.cond:
            if self.current_turn is None or self.current_turn.get("status") == "answered":
                return False
            active_id = str(self.current_turn.get("turn_id") or "")
            if turn_id and active_id and turn_id != active_id:
                return False
            self.current_turn["partial_words"] = (partial_words or "").strip()
            self.current_turn["last_activity"] = time.time()
            print(f"[PROGRESS] Patient selected words: '{self.current_turn['partial_words']}'", flush=True)
            return True

    def complete_reply(self, patient_reply: str, turn_id: str = "") -> bool:
        clean = (
            (patient_reply or "")
            .replace('"', "")
            .replace("'", "")
            .replace("“", "")
            .replace("”", "")
            .replace("`", "")
            .replace("*", "")
            .strip()
        )
        if not clean or clean.lower() == "generating...":
            return False
        with self.cond:
            if self.current_turn is None or self.current_turn.get("status") == "answered":
                return False
            active_id = str(self.current_turn.get("turn_id") or "")
            if turn_id and active_id and turn_id != active_id:
                return False
            self.current_turn["patient_reply"] = clean
            self.current_turn["status"] = "answered"
            self.current_turn["last_activity"] = time.time()
            self.cond.notify_all()
            return True

    def clear(self) -> None:
        with self.cond:
            turn = self.current_turn
            if turn is not None:
                # Never wipe an active turn while Bolna is actively holding/waiting or within 45s of creation while unanswered
                age = time.time() - float(turn.get("created_at", 0.0))
                if int(turn.get("active_waiters", 0)) > 0 or (turn.get("status") != "answered" and age < 45.0):
                    return
            self.current_turn = None
            self.cond.notify_all()


def make_handler(state: LiveRelayState):
    class RelayHandler(BaseHTTPRequestHandler):
        def log_message(self, fmt: str, *args: Any) -> None:
            # Keep polling quiet; log only live-turn, live-wait, and reply events
            if "/bolna/pending" in self.path:
                return
            sys.stderr.write("%s - - [%s] %s\n" % (self.address_string(), self.log_date_time_string(), fmt % args))

        def _send_json(self, code: int, payload: Dict[str, Any]) -> None:
            raw = json.dumps(payload, ensure_ascii=False).encode("utf-8")
            self.send_response(code)
            self.send_header("Content-Type", "application/json; charset=utf-8")
            self.send_header("Access-Control-Allow-Origin", "*")
            self.send_header("Content-Length", str(len(raw)))
            self.end_headers()
            self.wfile.write(raw)

        def _read_body(self) -> str:
            length = int(self.headers.get("Content-Length", "0") or "0")
            if length <= 0:
                return ""
            return self.rfile.read(min(length, 65536)).decode("utf-8", errors="replace")

        def do_OPTIONS(self) -> None:
            self._send_json(200, {"ok": True})

        def do_GET(self) -> None:
            path = self.path.split("?", 1)[0]
            if path == "/health":
                self._send_json(200, {"ok": True, "source": "python-relay", "hold_seconds": state.hold_seconds})
            elif path == "/bolna/pending":
                self._send_json(200, state.pending_payload())
            else:
                self._send_json(404, {"status": "not_found", "path": path})

        def do_POST(self) -> None:
            path = self.path.split("?", 1)[0]
            body = self._read_body()
            refusal = state.refusal() if path in ("/bolna/live-turn", "/bolna/live-wait") else None
            if refusal is not None:
                self._send_json(200, refusal)
            elif path == "/bolna/live-turn":
                parsed = parse_turn_payload(body)
                if not parsed:
                    self._send_json(400, {"status": "error", "message": "Missing question in request body."})
                    return
                res = state.start_and_wait(parsed["question"], parsed["question_type"], parsed.get("caller_name", ""))
                self._send_json(200, res)
            elif path == "/bolna/live-wait":
                res = state.wait_existing()
                self._send_json(200, res)
            elif path == "/bolna/progress":
                try:
                    obj = json.loads(body) if body else {}
                except Exception:
                    obj = {}
                turn_id = str(obj.get("turn_id") or "").strip()
                ok = state.update_progress(str(obj.get("partial_words") or ""), turn_id=turn_id)
                self._send_json(200, {"ok": ok})
            elif path == "/bolna/reply":
                try:
                    obj = json.loads(body) if body else {}
                except Exception:
                    obj = {}
                reply = str(obj.get("patient_reply") or obj.get("reply") or "")
                turn_id = str(obj.get("turn_id") or "").strip()
                ok = state.complete_reply(reply, turn_id=turn_id)
                self._send_json(200, {"ok": ok})
            elif path == "/bolna/clear":
                state.clear()
                self._send_json(200, {"ok": True})
            elif path in ("/bolna/eta", "/bolna/state"):
                try:
                    obj = json.loads(body) if body else {}
                except Exception:
                    obj = {}
                if path == "/bolna/eta":
                    self._send_json(200, state.report_eta(str(obj.get("minutes") or ""), str(obj.get("coming") or "")))
                else:
                    state.set_patient_state(bool(obj.get("resting")), bool(obj.get("ended")))
                    self._send_json(200, {"ok": True})
            else:
                self._send_json(404, {"status": "not_found", "path": path})

    return RelayHandler


def load_env_file(env_path: str = ".env") -> Dict[str, str]:
    env: Dict[str, str] = {}
    try:
        with open(env_path, encoding="utf-8") as f:
            for line in f:
                s = line.strip()
                if s and not s.startswith("#") and "=" in s:
                    k, v = s.split("=", 1)
                    env[k.strip()] = v.strip()
    except FileNotFoundError:
        pass
    return env


def provision_bolna_agents(env_path: str = ".env", bridge_url_override: str = "") -> None:
    import urllib.request

    env = load_env_file(env_path)
    api_key = env.get("BOLNA_API_KEY", "")
    out_id = env.get("BOLNA_AGENT_ID", "")
    in_id = env.get("BOLNA_INBOUND_AGENT_ID", "")
    emerg = env.get("BOLNA_EMERGENCY_PHONE", "")
    bridge = (bridge_url_override or env.get("BOLNA_LIVE_BRIDGE_URL", "")).strip().rstrip("/")
    patient = "Patient"

    if not api_key or not out_id or not in_id or not bridge:
        raise RuntimeError("Missing BOLNA_API_KEY, BOLNA_AGENT_ID, BOLNA_INBOUND_AGENT_ID, or BOLNA_LIVE_BRIDGE_URL in .env")

    def build_tools() -> Dict[str, Any]:
        tools = []
        params: Dict[str, Any] = {}
        if emerg:
            tools.append(
                {
                    "name": "transfer_call_family",
                    "description": f"Transfer this live call to {patient}'s family emergency contact. Use it in an emergency when the listener cannot help in time, asks for family or a doctor, or agrees to be connected.",
                    "pre_call_message": "Please stay on the line, I am connecting the family emergency contact now.",
                    "parameters": {
                        "type": "object",
                        "properties": {"call_sid": {"type": "string", "description": "The id of this call"}},
                        "required": ["call_sid"],
                    },
                    "key": "transfer_call",
                }
            )
            params["transfer_call_family"] = {
                "method": "POST",
                "url": None,
                "api_token": None,
                "param": json.dumps({"call_transfer_number": emerg, "call_sid": "%(call_sid)s"}),
            }

        tools.append(
            {
                "name": "send_context_to_vakyam",
                "description": f"Send the caller's spoken question or message to {patient}'s Vakyam eye-gaze screen so {patient} can see matching answer words or a Yes/No prompt and compose their reply with their eyes while staying on this live phone call. Call this whenever the person on the call asks {patient} any question (open-ended or yes/no).",
                "pre_call_message": f"Ek second rukiye, main aapka sawaal {patient} ki screen par dikha rahi hoon, woh apni aankhon se jawab de rahe hain...",
                "parameters": {
                    "type": "object",
                    "properties": {
                        "question": {
                            "type": "string",
                            "description": f"The exact question spoken for {patient} in English or Roman Hinglish (never Devanagari), without double quotes.",
                        },
                        "question_type": {
                            "type": "string",
                            "description": "Pass 'open' if the question asks what, where, when, who, how, which or offers a choice; pass 'yes_no' ONLY if it can be answered strictly with Yes or No.",
                        },
                    },
                    "required": ["question", "question_type"],
                },
                "key": "custom_task",
            }
        )
        params["send_context_to_vakyam"] = {
            "method": "POST",
            "url": f"{bridge}/bolna/live-turn",
            "api_token": None,
            "param": json.dumps({"question": "%(question)s", "question_type": "%(question_type)s"}),
        }

        tools.append(
            {
                "name": "wait_for_vakyam_reply",
                "description": f"Continue waiting for {patient} to finish selecting words with their eyes on Vakyam. Call this immediately whenever send_context_to_vakyam or wait_for_vakyam_reply returns status 'still_typing'.",
                "pre_call_message": f"{patient} abhi apni aankhon se apna vakya poora kar rahe hain, bas ek pal aur rukiye...",
                "parameters": {
                    "type": "object",
                    "properties": {
                        "wait": {
                            "type": "string",
                            "description": "Always pass 'yes' to continue waiting for the patient's eye-typed reply.",
                        },
                    },
                    "required": ["wait"],
                },
                "key": "custom_task",
            }
        )
        params["wait_for_vakyam_reply"] = {
            "method": "POST",
            "url": f"{bridge}/bolna/live-wait",
            "api_token": None,
            "param": json.dumps({"wait": "%(wait)s"}),
        }
        return {"tools": tools, "tools_params": params}

    def build_task(hangup: int, terminate: int) -> Dict[str, Any]:
        return {
            "task_type": "conversation",
            "toolchain": {"execution": "sequential", "pipelines": [["transcriber", "llm", "synthesizer"]]},
            "tools_config": {
                "input": {"format": "wav", "provider": "vobiz"},
                "output": {"format": "wav", "provider": "vobiz"},
                "transcriber": {
                    "provider": "sarvam",
                    "model": "saaras:v4",
                    "language": "hi",
                    "stream": True,
                    "endpointing": 300,
                    "keywords": "Vakyam, paani, dard, dawai, saans, doctor, emergency, haan, nahi, aa rahi, aa raha",
                },
                "llm_agent": {
                    "agent_type": "simple_llm_agent",
                    "agent_flow_type": "streaming",
                    "llm_config": {
                        "provider": "google",
                        "family": "google",
                        "model": "gemini-2.5-flash",
                        "temperature": 0.2,
                        "max_tokens": 180,
                    },
                },
                "synthesizer": {
                    "provider": "sarvam",
                    "stream": True,
                    "buffer_size": 150,
                    "audio_format": "wav",
                    "provider_config": {
                        "voice": "Simran",
                        "voice_id": "simran",
                        "model": "bulbul:v3",
                        "language": "hi",
                        "speed": 1.0,
                    },
                },
                "api_tools": build_tools(),
            },
            "task_config": {
                "hangup_after_silence": hangup,
                "incremental_delay": 100,
                "number_of_words_for_interruption": 2,
                "call_terminate": terminate,
                "backchanneling": False,
                "check_if_user_online": False,
                "trigger_user_online_message_after": 45,
            },
        }

    outbound_prompt = (
        f"You are Vakyam's voice on a live interactive phone call, speaking on behalf of {patient}. "
        f"{patient} has a severe speech and motor impairment (for example ALS or locked-in syndrome) and cannot speak or use their hands, "
        f"but understands everything. They composed the message below with their eyes on the Vakyam app, and you are their voice.\n"
        f"Call purpose: {{call_purpose}}\n"
        f"Message from {patient}: {{patient_sentence}} (keywords they picked: {{raw_keywords}}).\n"
        f"Urgency: {{urgency_level}}. Tone: {{facial_tone}}. {{tone_instructions}}\n"
        f"Things {patient} says often: {{recent_phrases}}.\n"
        f"Rules:\n"
        f"1. Your opening line has already delivered the message. Hold the rest of the call in {{call_language}}. "
        f"If the listener speaks another language, reply in theirs. If they did not understand, restate the message simply in {{call_language}}.\n"
        f"2. Never guess what {patient} wants. Whenever the listener asks {patient} ANY real question (whether open-ended like what to eat or where it hurts, "
        f"or a yes/no question), DO NOT end the call. Immediately invoke the send_context_to_vakyam tool with question in Roman Hinglish or English "
        f"(without double quotes) and question_type set to yes_no for ALL yes/no or offer questions (e.g. Do you want water, Would you like tea, Kya aapko paani chahiye, Paani piyoge, Are you okay) "
        f"or open ONLY for open-ended questions (what, where, when, who, how, which, or A vs B choices). "
        f"NEVER call send_context_to_vakyam for your own voice echo (like puchiye, kya sawaal hai, ek second rukiye) or bare acknowledgments (haan, ok, yes, ji, theek hai).\n"
        f"3. If send_context_to_vakyam or wait_for_vakyam_reply returns status still_typing, DO NOT speak a normal text response first; "
        f"immediately call wait_for_vakyam_reply with wait set to yes so its pre_call_message reassures the listener while {patient} finishes selecting words with their eyes.\n"
        f"4. As soon as send_context_to_vakyam or wait_for_vakyam_reply returns status answered, speak patient_reply clearly and warmly to the listener in {{call_language}} WITHOUT any quotation marks, "
        f"then ask if they want to ask anything else and stay on the line for their next follow-up question.\n"
        f"5. NEVER output double quotes (\"), single quotes ('), asterisks (*), or markdown in your spoken responses, because quotation marks break the voice synthesizer. Keep every reply to one or two short plain-text sentences. Be warm and respectful.\n"
        f"6. If the urgency is CRITICAL or the call purpose says EMERGENCY, ask the listener to come or to call for medical help immediately. "
        f"If they cannot reach {patient} quickly, ask for family or a doctor, or are unsure what to do, use the transfer_call_family tool to connect the family emergency contact.\n"
        f"7. Only end the call when the listener has no more questions or says goodbye."
    )

    inbound_prompt = (
        f"You are Vakyam, answering live phone calls for {patient}. {patient} has a severe speech and motor impairment (for example ALS) "
        f"and cannot speak or use their hands, but understands everything. {patient} sees your caller's questions live on the Vakyam screen "
        f"and selects words or yes/no answers with their eyes while the caller stays on the line.\n"
        f"Speak Hindi (Hinglish is fine) unless the caller uses another language; then use theirs.\n"
        f"1. Ask the caller's name and how they are related to {patient}, if they have not said.\n"
        f"2. Whenever the caller asks {patient} ANY real question (open-ended like what {patient} wants to eat or where it hurts, or a yes/no question) "
        f"or wants a reply from {patient}, DO NOT hang up and DO NOT say you will call back later. Immediately call the send_context_to_vakyam tool "
        f"with question in Roman Hinglish or English (without double quotes) and question_type set to yes_no for ALL yes/no or offer questions (e.g. Do you want water, Would you like tea, Kya aapko paani chahiye, Are you okay) "
        f"or open ONLY for open-ended questions (what, where, when, who, how, which, or A vs B choices). "
        f"NEVER call send_context_to_vakyam for your own voice echo (like puchiye, kya sawaal hai, ek second rukiye) or bare acknowledgments (haan, ok, yes, ji, theek hai).\n"
        f"3. If send_context_to_vakyam or wait_for_vakyam_reply returns status still_typing, DO NOT output normal text first; "
        f"immediately call wait_for_vakyam_reply with wait set to yes so its pre_call_message keeps the caller warmly updated while {patient} finishes selecting words with their eyes.\n"
        f"4. When send_context_to_vakyam or wait_for_vakyam_reply returns status answered, speak patient_reply aloud to the caller WITHOUT any quotation marks, ask if they want to ask anything else, and stay on the call for their next follow-up question.\n"
        f"5. Never answer on {patient}'s behalf, never guess what {patient} wants, and NEVER use quotation marks (\"), single quotes ('), asterisks (*), or markdown in your spoken responses.\n"
        f"6. If the caller reports an emergency or says {patient} may be in danger, tell them to call emergency services (112) at once, "
        f"and offer to connect the family emergency contact with the transfer_call_family tool.\n"
        f"7. Keep replies short and polite, and stay on the line until the caller has finished talking with {patient}."
    )

    outbound_body = {
        "agent_config": {
            "agent_name": f"Vakyam Outbound Envoy - {patient}",
            "agent_type": "other",
            "agent_welcome_message": "{opening_line}",
            "tasks": [build_task(45, 300)],
        },
        "agent_prompts": {"task_1": {"system_prompt": outbound_prompt}},
    }

    inbound_body = {
        "agent_config": {
            "agent_name": f"Vakyam Inbound Envoy - {patient}",
            "agent_type": "other",
            "agent_welcome_message": (
                f"नमस्ते, यह {patient} का फ़ोन है, Vakyam बोल रहा है। {patient} बोल नहीं सकते, "
                f"लेकिन आपका संदेश पढ़कर आँखों से हाँ या ना में जवाब देंगे। आप क्या कहना चाहेंगे?"
            ),
            "tasks": [build_task(45, 300)],
        },
        "agent_prompts": {"task_1": {"system_prompt": inbound_prompt}},
    }

    for label, aid, body in [("Outbound", out_id, outbound_body), ("Inbound", in_id, inbound_body)]:
        req = urllib.request.Request(
            f"https://api.bolna.ai/v2/agent/{aid}",
            data=json.dumps(body, ensure_ascii=False).encode("utf-8"),
            headers={
                "Authorization": f"Bearer {api_key}",
                "Content-Type": "application/json",
                "User-Agent": "Vakyam-Bolna/2.0",
            },
            method="PUT",
        )
        with urllib.request.urlopen(req, timeout=20) as resp:
            print(f"[PUT {label} {aid}] HTTP {resp.status}: {resp.read().decode('utf-8')}", flush=True)

        greq = urllib.request.Request(
            f"https://api.bolna.ai/v2/agent/{aid}",
            headers={"Authorization": f"Bearer {api_key}", "User-Agent": "Vakyam-Bolna/2.0"},
            method="GET",
        )
        with urllib.request.urlopen(greq, timeout=20) as gresp:
            data = json.loads(gresp.read().decode("utf-8"))
            api_tools = data["tasks"][0]["tools_config"]["api_tools"]
            tool_names = [t["name"] for t in api_tools["tools"]]
            turn_url = api_tools["tools_params"]["send_context_to_vakyam"]["url"]
            wait_url = api_tools["tools_params"]["wait_for_vakyam_reply"]["url"]
            print(f"[GET {label} {aid}] Verified tools={tool_names} | turn_url={turn_url} | wait_url={wait_url}", flush=True)


def auto_setup_adb_reverse(port: int) -> None:
    import os
    import shutil
    import subprocess

    candidates = []
    which_adb = shutil.which("adb")
    if which_adb:
        candidates.append(which_adb)
    local_appdata = os.environ.get("LOCALAPPDATA", "")
    if local_appdata:
        candidates.append(os.path.join(local_appdata, "Android", "Sdk", "platform-tools", "adb.exe"))
    android_home = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or ""
    if android_home:
        candidates.append(os.path.join(android_home, "platform-tools", "adb.exe"))
        candidates.append(os.path.join(android_home, "platform-tools", "adb"))
    home = os.path.expanduser("~")
    candidates.append(os.path.join(home, "Library", "Android", "sdk", "platform-tools", "adb"))
    candidates.append(os.path.join(home, "Android", "Sdk", "platform-tools", "adb"))

    adb_bin = next((c for c in candidates if c and os.path.isfile(c)), None)
    if not adb_bin:
        return
    try:
        out = subprocess.check_output([adb_bin, "devices"], stderr=subprocess.STDOUT, timeout=4).decode("utf-8", errors="ignore")
        serials = []
        for line in out.splitlines()[1:]:
            parts = line.strip().split()
            if len(parts) >= 2 and parts[1] == "device":
                serials.append(parts[0])
        for s in serials:
            subprocess.run([adb_bin, "-s", s, "reverse", f"tcp:{port}", f"tcp:{port}"], timeout=4, check=False)
            print(f"[ADB] Auto-configured USB bridge (adb -s {s} reverse tcp:{port} tcp:{port})", flush=True)
    except Exception:
        pass


def main() -> None:
    parser = argparse.ArgumentParser(description="Vakyam x Bolna Live-Call Relay Server")
    parser.add_argument("--host", default="0.0.0.0", help="Host interface to bind (default: 0.0.0.0)")
    parser.add_argument("--port", type=int, default=DEFAULT_PORT, help=f"Port to listen on (default: {DEFAULT_PORT})")
    parser.add_argument(
        "--hold-seconds",
        type=float,
        default=DEFAULT_HOLD_SECONDS,
        help=f"Max seconds to hold each Bolna HTTP request before returning still_typing (default: {DEFAULT_HOLD_SECONDS})",
    )
    parser.add_argument(
        "--provision",
        action="store_true",
        help="Provision/update Bolna Outbound & Inbound V2 agents using .env and exit",
    )
    parser.add_argument(
        "--bridge-url",
        default="",
        help="Optional public HTTPS bridge URL override when running --provision",
    )
    parser.add_argument(
        "--provision-on-start",
        action="store_true",
        help="Also provision agents at startup. Off by default: the app provisions them with its newer prompt and tools.",
    )
    args = parser.parse_args()

    if args.provision:
        provision_bolna_agents(bridge_url_override=args.bridge_url)
        return

    auto_setup_adb_reverse(args.port)
    if args.provision_on_start:
        try:
            provision_bolna_agents(bridge_url_override=args.bridge_url)
        except Exception as exc:
            print(f"[INFO] Skipping startup agent auto-provision ({exc})", flush=True)

    state = LiveRelayState(hold_seconds=args.hold_seconds)
    server = ThreadingHTTPServer((args.host, args.port), make_handler(state))
    print("=" * 72)
    print(f"Vakyam x Bolna Live Relay listening on http://{args.host}:{args.port}")
    print(f"Max HTTP hold window: {state.hold_seconds:.1f}s (Safeguard 2)")
    print("-" * 72)
    print(f"1. USB Bridge:    adb reverse tcp:{args.port} tcp:{args.port}")
    print(f"2. Public Tunnel: cloudflared tunnel --url http://localhost:{args.port}")
    print("=" * 72, flush=True)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        print("\nShutting down relay...")
        server.server_close()


if __name__ == "__main__":
    main()
