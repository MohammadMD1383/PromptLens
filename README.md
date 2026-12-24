# PromptLens

**Show the bug while you explain it.** PromptLens is an Android app for recording bug reports and feature requests with your voice and camera. Each photo gets an inline reference such as `[Image #1]`, so a coding agent can see exactly what you were referring to.

## How it works

1. Open **Model and settings** (مدل و تنظیمات) and download a Shenava Rizeh model for on-device Persian and English transcription. Without an installed model, you can still record raw audio; you won't get a live transcript.
2. Start a bug report or feature request, explain what happened, and take a photo or add an image from the gallery as you talk.
3. Review the transcript and attachments. Copy the prompt, share the text and images, or export a ZIP in Claude Code, Antigravity CLI, or Markdown format. These are export formats, not integrations that run either agent.

You can also:

- **Mark up a photo.** Open it in a report to draw an arrow, box or freehand line, or to cover private details. Covered areas are solid black in everything you export. The original stays on the device, and you can restore it.
- **Replay the recording** with seeking and speed control, or jump to the moment a photo was taken.
- **Share screenshots from another app** into PromptLens to start a report, or to add them to the recording you have open.
- **Mark reports as done**, and undo a delete.
- **Recover a recording** if the app closes before you save it.

A ZIP includes `PROMPT.md`, `report.json`, and any attached images under `attachments/`. You can also choose to include the original WAV recording. Extract the ZIP and keep the attachments alongside the prompt so the relative paths still work.

## Build from source

- Open the repository in [Android Studio](https://developer.android.com/studio) with JDK 17 or later and Android SDK 36.1 installed. The app requires Android 7.0 (API 24) or newer.
- The current Gradle configuration expects a development-only `debug.keystore` in the repository root. If you don't already have one there, create a local debug key with the command below. Don't use a release key or commit the keystore.
- Gradle downloads build dependencies. The app downloads its speech model separately on first use when you select a model. There is no APK attached to a release yet.

```sh
keytool -genkeypair -keystore debug.keystore -storetype JKS \
  -storepass android -keypass android -alias androiddebugkey \
  -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=Android Debug"
./gradlew :app:assembleDebug
```

## Data and permissions

The app uses the microphone to record and the camera when you take photos. Speech recognition runs on your device after the model download. Reports and media are stored in the app's local storage; Android backup can still apply. Exports can contain transcripts, photos, reporter details, and optionally audio. Review them before sharing or passing them to a coding agent.

## Credits and licensing

- Speech models: [Shenava Rizeh](https://huggingface.co/Reza2kn/Shenava-Rizeh-v1.6-sherpa-onnx), listed under GPL-3.0 by its publisher. Model weights are downloaded separately and are not bundled in this repository.
- Speech runtime: [sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx).
- Bundled fonts: [JetBrains Mono](app/src/main/assets/licenses/jetbrains-mono-OFL.txt), [Space Grotesk](app/src/main/assets/licenses/space-grotesk-OFL.txt), and [Vazirmatn](app/src/main/assets/licenses/vazirmatn-OFL.txt).
- The PromptLens application code does not currently have a project-wide license.
