# WardRound

A spatial ward-round cockpit for the PICO OS 6 platform. A miniature 3D ward sits in front of you with every bed tinted by its early-warning score (NEWS2). Select a bed and that patient's chart opens as windows around you: summary, 48-hour vitals, medicines and labs, and an AI handover in SBAR form (Situation, Background, Assessment, Recommendation).

**All patients are synthetic.** No real person or record is used anywhere. The app is labelled "Synthetic demo data" and is a demonstration, not a medical device.

![Chart open for a high-risk bed](docs/screenshots/04-red-bed-chart-front.png)

WardRound is a design demo with invented patients, not a medical device.

## What it does

- **Ward at a glance.** Eight beds on a table-height ward model. Green means NEWS2 0-4, amber means 5-6 or a single parameter scoring 3, and red means 7 or more. Beds that need attention stand out first.
- **Two ways to choose a bed.** Point at a bed and pinch or click it in the 3D ward, or pick it from the ward list, which is sorted by risk. Choosing another bed replaces the open chart.
- **The chart as spatial windows.**
  - The summary window shows the reason for admission, allergies, escalation status and the per-parameter NEWS2 breakdown with the response band from the published NEWS2 table.
  - The vitals window shows 48-hour trends and the score timeline.
  - The medicines and labs window shows abnormal flags and the change since the previous result.
  - The handover window shows the SBAR summary.
- **Moving between patients.** *Next patient* walks the ward in risk order. *Close chart* folds the windows away.
- **AI handover without a network.** Each SBAR was generated at build time by a frontier model from a de-identified copy of the record and is bundled with the app. It is labelled with the model id.
- **Optional live mode.** In the handover window's *Live AI* tab, paste your own Anthropic API key to regenerate the SBAR or ask the chart a question.
  - Live mode is off at every launch.
  - Before sending, the app shows the de-identified patient data that will go out.
  - The key stays in the app's private storage. It is excluded from backup and device transfer and is never logged.

## Install and run in the PICO Emulator (for judges)

1. Install the PICO Emulator (PICO OS 6) with the PICO CLI: `pico-cli emulator install`, `pico-cli emulator create`, then `pico-cli emulator start`.
2. Download the APK with the Meshy beds: https://github.com/kartikey54/wardround/releases/download/v1.1.0-meshy/wardround-v1.1.0-meshy.apk (release v1.1.0-meshy).
3. Install it with `adb install -r wardround-v1.1.0-meshy.apk` or `pico-cli app install wardround-v1.1.0-meshy.apk`.
4. Open **WardRound** from the app library, or run `adb shell am start -n app.wardround/.platform.LaunchActivity`.
5. Press **Start**. Point at a red bed and click it, or pick it in the ward list. Look left and right to see all the chart windows. Press **Next patient** to move on.
6. Live mode is optional and needs your own Anthropic API key (Live AI tab in the handover window). The default offline mode needs no network or login.

The APK contains arm64-v8a (Apple-silicon emulator) and x86_64 (Windows emulator) native libraries.

## Build

You need JDK 21 and the Android SDK (platform 35, build-tools 35.0.0). The PICO Spatial SDK comes from its public Maven repository, which is already configured in `settings.gradle.kts`.

```
./gradlew :domain:test          # JVM unit tests for all clinical and AI logic
./gradlew :app:assembleDebug    # app/build/outputs/apk/debug/app-debug.apk
```

CI (`.github/workflows/build.yml`) runs the tests and lint and builds the debug and release APKs on every push. On a `v*` tag it also attaches the signed release APK to a draft GitHub release.

## Architecture

```
app/   Android + PICO Spatial SDK (Kotlin, SpatialUI in PicoTheme, DefaultStage)
  ui/WardStage.kt    3D ward entities, chart window placement in an arc around the user
  ui/Panels.kt       SpatialUI windows: onboarding, ward list, summary, vitals, meds/labs, handover, settings
  ui/WardState.kt    single UI state holder (selection, next/close, live mode)
  data/              bundled assets loader; optional live model client (HTTPS, user key)
domain/  plain Kotlin, no Android dependencies, JVM-tested
  EarlyWarningScore  NEWS2 (RCP 2017), full scoring table in the source comment
  RecordParser       parses the bundled standard clinical-record bundles
  Ward / Labs        risk ordering, next patient, abnormal flags and deltas
  Deidentify         names, dates of birth (several formats), record number, address and its parts -> tokens
  Sbar               prompt construction, request body, response and SBAR parsing
scripts/
  gen_patients.py    deterministic synthetic ward generator (asserts the 2 red / 2 amber / 4 green mix)
  gen_sbar.py        build-time SBAR generation from the exact de-identified prompts
```

Limitations: SpO2 is scored on NEWS2 Scale 1 only (labelled in the UI). Scale 2 for confirmed hypercapnic respiratory failure is not implemented.

## The beds are made with Meshy (branch zaxis-meshy)

![Meshy beds on risk-tinted plinths](docs/meshy/ward-meshy-beds.png)

1. A prompt in Meshy's image tool gave a clean concept of an adjustable hospital bed (`docs/meshy/bed-concept.png`).
2. Meshy image to 3D (Meshy 6 Lite, free plan) turned it into a 211,770-triangle mesh (`docs/meshy/proof-meshy-workspace-bed.png`).
3. `scripts/meshy/prep.mjs` simplifies it to 10,000 triangles, adds normals and a clean white material; `scripts/meshy/bake.mjs` bakes it to ward scale (8.8 cm by 16 cm), base on the floor, head towards -Z. Result: `app/src/main/assets/models/bed.glb`, about 700 KB.
4. `WardStage.kt` loads it with `Entity.load("asset://models/bed.glb")` for each of the eight beds and stands it on a plinth tinted by the early-warning band. If loading fails, the old box beds are used.

The bed model is under the Meshy free plan's CC BY 4.0 licence: hospital bed model generated with Meshy (meshy.ai). APK with the Meshy beds: release v1.1.0-meshy.

## How it was built

- Built with an AI coding agent: Claude Code (model claude-opus-5-5), driving the PICO CLI and the PICO agentic-tools plugin (project setup, Spatial SDK skills, PICO development knowledge, emulator, screenshots).
- The build-time handovers were generated with the same model.
- A step-by-step log is in [docs/AGENT-LOG.md](docs/AGENT-LOG.md).

## License

MIT, see [LICENSE](LICENSE).
