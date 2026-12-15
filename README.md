<div align="center">

<pre style="color: #FFD100; background-color: #0D0D0D; padding: 20px; border-radius: 10px; border: 1px solid #FFD100; display: inline-block; text-align: left; font-weight: bold;"> ██╗  ██╗███████╗██╗   ██╗    ██╗ ██████╗ ██║  ██║██╔════╝╚██╗ ██╔╝    ██║██╔═══██╗ ███████║█████╗   ╚████╔╝     ██║██║   ██║ ██╔══██║██╔══╝    ╚██╔╝      ██║██║▄▄ ██║ ██║  ██║███████╗   ██║       ██║╚██████╔╝ ╚═╝  ╚═╝╚══════╝   ╚═╝       ╚═╝ ╚══▀▀═╝ \[  PERFORMANCE-FIRST OS AGENT FOR iQOO  \] </pre>

<br/>

[![Platform](https://img.shields.io/badge/Platform-Android%2013%2B-FFD100?style=flat-square&logo=android&logoColor=0D0D0D)](https://developer.android.com) [![Language](https://img.shields.io/badge/Kotlin-1.9%2B-1A1A1A?style=flat-square&logo=kotlin&logoColor=FFD100)](https://kotlinlang.org) [![UI](https://img.shields.io/badge/Jetpack%20Compose-Floating%20HUD-1A1A1A?style=flat-square&logo=jetpackcompose&logoColor=FFD100)](https://developer.android.com/jetpack/compose) [![Track](https://img.shields.io/badge/iQOO%20Builder%20Cup-Productivity%20%2F%20Open%20Innovation-FFD100?style=flat-square)](#)

> An on-device OS agent that actually operates your phone—from deep hardware toggles and thermal management to clicking through third-party apps—without kicking you out of your game.

</div>

---

## Why we built this

iQOO phones ship with serious hardware—flagship chipsets, dedicated supercomputing Q-chips, 144Hz displays, and oversized vapor chambers. Yet software-wise, users are still stuck with generic cloud voice assistants that treat every phone like a basic speaker.

Try asking a standard voice assistant to kick on Monster Mode, tame thermals at 43°C while charging, or grab a ride ETA from one app and drop it into a group chat mid-match. Most existing AI assistants either hijack the entire screen and minimize your game, stall for three seconds on a cloud round-trip just to toggle Wi-Fi, or give up the moment a third-party app lacks an official plugin.

* **Conventional cloud assistants** are good at answering trivia, weak at operating deep system hardware, and interrupt full-screen workflows.
* **Legacy built-in OS assistants** reach deeper into device settings, but hit a wall inside third-party apps that never built custom integrations for them.
* **Hey iQ** skips the plugin waiting game. It splits fast system toggles onto an offline local router and uses Android's live UI accessibility tree to operate *any* installed app like a human finger—only faster.

---

## Core Capabilities

* **Zero-Interrupt Gaming Overlay:** Runs as a lightweight floating pill (`SYSTEM_ALERT_WINDOW`) inspired by Origin Island. Trigger *"Hey iQ"* or quick-actions mid-game without losing focus or dropping frames.
* **Hybrid Edge + Cloud Brain:** Hardware toggles (Wi-Fi, DND, brightness, alarms, Monster Mode) run locally in under 200ms with zero internet required. Complex multi-step tasks automatically escalate to a fast cloud planner.
* **App-Agnostic UI Execution:** Reads live `AccessibilityNodeInfo` XML trees (with a vision fallback for custom Canvas/WebView screens) to tap, scroll, type, and chain actions across unrelated apps like WhatsApp, cab trackers, food delivery, or music players.
* **Proactive Thermal & Performance Guard:** Watches live battery temperature, CPU load, and foreground app state. If thermals climb while charging + gaming, it auto-triggers bypass charging, trims background hogs, and adjusts display brightness before throttling kicks in.
* **Show Once, Automate Forever:** Hit record, perform a repetitive multi-app workflow once, and bind that sequence to a custom *"Hey iQ"* voice trigger. No manual flowchart building required.

---

## 1. System Architecture & Hybrid Routing Workflow

Hey iQ never wastes cloud latency on simple device commands. The local edge router catches hardware and OS commands offline; only multi-step reasoning or unseen UI paths escalate to the cloud planner.

```mermaid
flowchart TD
    A["User Trigger<br/>'Hey iQ' Wake / Floating Pill / Telemetry Alert"] --> B["Input Layer<br/>Offline STT + Active Screen Context"]
    B --> C{"Local Edge Router<br/>Under 200ms Offline"}

    C -->|"System / Hardware Command"| D["Direct Execution Engine"]
    D --> D1["Android Intents & Managers<br/>Audio / Wi-Fi / Alarms / DND"]
    D --> D2["Elevated Hardware Hooks<br/>Monster Mode / Refresh Rate / Thermal"]

    C -->|"Multi-Step / Cross-App Task"| E["Cloud Planner LLM<br/>Tool-Calling Agent"]
    E --> F["UI Action Loop"]
    F --> G["Read Live UI Tree<br/>AccessibilityNodeInfo XML"]
    G --> H{"Target Node Found?"}
    H -->|"Yes"| I["Dispatch Gesture / Input<br/>Tap / Scroll / Type"]
    H -->|"No - Custom Canvas"| J["Screenshot + Vision Fallback"]
    J --> I
    I --> K{"Goal Completed?"}
    K -->|"No"| G
    K -->|"Yes"| L["Save Context in Room DB &<br/>Notify via Floating Pill"]

    classDef iqYellow fill:#FFD100,stroke:#111111,stroke-width:2px,color:#0D0D0D,font-weight:bold
    classDef iqDark fill:#1A1A1A,stroke:#FFD100,stroke-width:1.5px,color:#FFFFFF
    classDef iqDecision fill:#2B2B2B,stroke:#FFD100,stroke-width:2px,color:#FFD100

    class A,L iqYellow
    class B,D,D1,D2,E,F,G,I,J iqDark
    class C,H,K iqDecision
```

---

## 2. Proactive Thermal & Gaming Guard Workflow

Instead of sitting idle waiting for voice input, Hey iQ's telemetry service watches battery temp, charging state, and active game packages in the background to prevent frame drops before they happen.

```mermaid
flowchart LR
    T1["Background Telemetry<br/>Battery Temp / Charging / Foreground App"] --> T2{"Game Active &<br/>Temp >= 42°C?"}
    T2 -->|"No"| T1
    T2 -->|"Yes"| T3{"Charger<br/>Plugged In?"}

    T3 -->|"Yes"| T4["Trigger Bypass Charging &<br/>Cap Background Sync"]
    T3 -->|"No"| T5["Trim Background RAM &<br/>Drop Brightness by 15%"]

    T4 --> T6{"Temp Still<br/>>= 44°C?"}
    T5 --> T6

    T6 -->|"Yes"| T7["Switch Refresh Rate Step &<br/>Show Non-Intrusive Pill Alert"]
    T6 -->|"No"| T8["Log Thermal Event &<br/>Keep Monitoring"]
    T7 --> T8

    classDef iqYellow fill:#FFD100,stroke:#111111,stroke-width:2px,color:#0D0D0D,font-weight:bold
    classDef iqDark fill:#1A1A1A,stroke:#FFD100,stroke-width:1.5px,color:#FFFFFF
    classDef iqDecision fill:#2B2B2B,stroke:#FFD100,stroke-width:2px,color:#FFD100

    class T1,T7 iqYellow
    class T4,T5,T8 iqDark
    class T2,T3,T6 iqDecision
```

---

## 3. "Show Once, Automate Forever" Macro Pipeline

Instead of forcing users to wire up complex trigger-action blocks by hand, Hey iQ records real UI interactions once, converts them into resilient node selectors, and replays them on demand.

```mermaid
flowchart TD
    M1["User Taps 'Record Macro'<br/>on Floating Pill"] --> M2["User Performs Task Once<br/>e.g. Copy Bill -> Format -> Send"]
    M2 --> M3["Accessibility Listener Captures<br/>Package Name, Resource IDs & Text Nodes"]
    M3 --> M4["Macro Compiler Strips Hardcoded Coords<br/>& Builds Selector Sequence"]
    M4 --> M5["Bind Custom Voice Phrase<br/>'Hey iQ, log my lunch split'"]
    M5 --> M6[("Store Compiled Macro<br/>Local Room SQLite DB")]

    M6 --> M7["Future Voice Trigger"]
    M7 --> M8["Replay Engine Executes Steps<br/>with Live Node Verification"]
    M8 --> M9{"UI Layout Changed?"}
    M9 -->|"No"| M10["Zero-Cloud Fast Replay Done"]
    M9 -->|"Yes"| M11["Self-Heal Step via<br/>Cloud Vision Fallback"]
    M11 --> M6

    classDef iqYellow fill:#FFD100,stroke:#111111,stroke-width:2px,color:#0D0D0D,font-weight:bold
    classDef iqDark fill:#1A1A1A,stroke:#FFD100,stroke-width:1.5px,color:#FFFFFF
    classDef iqDecision fill:#2B2B2B,stroke:#FFD100,stroke-width:2px,color:#FFD100

    class M1,M10 iqYellow
    class M2,M3,M4,M5,M6,M7,M8,M11 iqDark
    class M9 iqDecision
```

---

## 4. Permission & System Execution Fallback Flow

Modern Android restricts silent toggles on several system settings without root. Hey iQ uses a 3-tier execution waterfall so actions succeed reliably on stock, non-rooted devices.

```mermaid
flowchart LR
    P1["Hardware / System Action<br/>Requested"] --> P2{"Tier 1: Standard<br/>Android API Allowed?"}
    P2 -->|"Yes"| P3["Execute Directly<br/>AudioManager / Alarm / Intent"]
    P2 -->|"No - Restricted Setting"| P4{"Tier 2: Shizuku<br/>Service Authorized?"}
    P4 -->|"Yes"| P5["Run Shell / Binder Call<br/>Silent Instant Toggle"]
    P4 -->|"No"| P6["Tier 3: Accessibility<br/>Quick-Settings Auto-Tap"]
    P3 --> P7["Confirm State &<br/>Update Pill"]
    P5 --> P7
    P6 --> P7

    classDef iqYellow fill:#FFD100,stroke:#111111,stroke-width:2px,color:#0D0D0D,font-weight:bold
    classDef iqDark fill:#1A1A1A,stroke:#FFD100,stroke-width:1.5px,color:#FFFFFF
    classDef iqDecision fill:#2B2B2B,stroke:#FFD100,stroke-width:2px,color:#FFD100

    class P1,P7 iqYellow
    class P3,P5,P6 iqDark
    class P2,P4 iqDecision
```

---

## 5. Multi-Step Chain Under the Hood (In-Game Sequence)

Example command triggered mid-match: *"Hey iQ, check my last WhatsApp from Rahul, tell him I'll join in 10 mins, and switch on DND."*

```mermaid
sequenceDiagram
    autonumber
    participant User as User (In-Game)
    participant Pill as Hey iQ Overlay
    participant Router as Edge Router
    participant LLM as Cloud Planner
    participant Acc as Accessibility Engine

    User->>Pill: "Hey iQ..." (game stays full-screen)
    Pill->>Router: Transcribe + classify intent
    Router->>Acc: Immediate local action -> Enable DND
    Router->>LLM: Escalate WhatsApp reply task + screen context
    LLM->>Acc: Action 1: Read notification / background reply action
    Acc-->>LLM: Found message from Rahul ("Are you hopping on?")
    LLM->>Acc: Action 2: Dispatch inline reply ("Joining in 10 mins")
    Acc-->>Pill: Action confirmed
    Pill-->>User: Micro toast: "Replied to Rahul & DND ON"
```

---

## How Hey iQ Stacks Up Against Other AI Assistants

| Capability | Conventional Cloud Assistants | Legacy Built-In Voice Assistants | Hey iQ (iQOO Native Agent) |
| :--- | :--- | :--- | :--- |
| **Deep System Settings** | Basic toggles only | Strong on stock apps, rigid elsewhere | **Deep** (Android settings + iQOO performance hooks) |
| **Third-Party App Control** | Limited to official plugins | Requires app-specific integrations | **Universal** (Live UI tree + vision fallback) |
| **In-Game Experience** | Hijacks full screen | Hijacks full screen | **Floating pill**, zero game interruption |
| **Offline Command Speed** | Mostly cloud-dependent | Mixed latency | **Sub-200ms local router** for system tasks |
| **Thermal / Hardware Reflex** | None | None | **Proactive triggers** (temp, battery, RAM) |
| **Custom Automations** | Static voice routines | Manual step-by-step rule builders | **Record-once UI macros** with self-healing replay |

---

## Tech Stack

* **Android App & Overlay:** Kotlin, Jetpack Compose, Coroutines, Foreground Service (`SYSTEM_ALERT_WINDOW`)
* **UI Automation & System Hooks:** Android `AccessibilityService`, System Intents, [Shizuku API](https://shizuku.rikka.app/) (optional elevated toggles without root)
* **Voice Pipeline:** Offline *"Hey iQ"* wake-word detection + Android `SpeechRecognizer` / Vosk
* **Intelligence Layer:** Lightweight local intent classifier (on-device) + Fast Tool-Calling LLM API for multi-step planning
* **Memory & Macros:** Room Database (SQLite) for private, on-device user routines and recorded UI paths

---

## Project Layout

```text
hey-iq/
├── app/
│   ├── src/main/java/com/heyiq/
│   │   ├── overlay/          # Origin-style floating pill & gaming HUD
│   │   ├── router/           # Offline intent classifier (<200ms fast path)
│   │   ├── agent/            # Cloud planner client & tool definitions
│   │   ├── accessibility/    # XML tree parser, gesture dispatcher, macro recorder
│   │   ├── hardware/         # Thermal monitor, battery/RAM watcher, Shizuku bridge
│   │   └── storage/          # Room DB (routines, preferences, saved macros)
│   └── res/xml/
│       └── accessibility_service_config.xml
├── docs/                     # Demo scripts, architecture notes
└── README.md
```

---

## Running Locally (Dev Setup)

Because Hey iQ interacts directly with Android UI nodes and hardware telemetry, test it on a physical Android device (built and tuned for iQOO running Funtouch OS / OriginOS) rather than an emulator.

1. **Clone the repo**

   ```bash
   git clone https://github.com/<your-username>/hey-iq.git
   cd hey-iq
   ```

2. **Add API keys** Create or update `local.properties` in the project root:

   ```properties
   LLM_API_KEY=your_api_key_here
   ```

3. **Build & install via ADB**

   ```bash
   ./gradlew assembleDebug
   adb install -r app/build/outputs/apk/debug/app-debug.apk
   ```

4. **Grant required Android permissions on device**

   * **Display over other apps:** Settings → Apps → Hey iQ → Allow overlay
   * **Accessibility Service:** Settings → Accessibility → Installed apps → Enable **Hey iQ Engine**
   * *(Optional for restricted Android 13+ system toggles)* Pair **Shizuku** over Wireless Debugging and authorize Hey iQ inside the Shizuku app.

---

## Hackathon Scope vs. What's Next

* \[x\] Floating pill overlay that stays alive over full-screen games
* \[x\] Offline fast-path for core system toggles (Wi-Fi, DND, brightness, alarms)
* \[x\] Accessibility XML tree parser + multi-step cross-app execution loop
* \[x\] Live battery temperature monitor with auto-alerts
* \[ \] On-device quantized SLM (2B–3B) to make multi-step planning 100% offline
* \[ \] Native OriginOS / Game Space SDK hook integration (pending OEM access)
* \[ \] Voice biometrics so only the phone owner can trigger sensitive actions (payments/messages)

---

<div align="center">

```text
Built for the iQOO Builder Cup.
No bloat. No walled gardens. Just raw utility.
```

</div>
