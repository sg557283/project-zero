# ZERO

ZERO is a native Android personal assistant built with Kotlin, Jetpack Compose, and Material 3. Typed commands, command parsing, app launching, flashlight control, local time, battery status, call intents, command history, notes, reminders, battery alerts, and shortcuts run on-device. Optional online AI is disabled by default; core commands and identity do not depend on it.

## Speech

The app bundles Sherpa-ONNX for English keyword spotting. Its three built-in wake phrases are "Hey ZERO", "OK ZERO", and "Hey Shree". Wake listening is opt-in and uses a foreground microphone service. The KWS model does not recognize Hindi or custom wake phrases.

Push-to-talk and command transcription use Android's on-device `SpeechRecognizer` on Android 12+ when the device reports that an on-device recognizer is installed. ZERO does not fall back to network speech recognition. Typed commands remain available on all devices. Recognition coverage and language switching depend on Android's installed recognizer; this build does not bundle Hindi/Hinglish STT.

The Voice Library lists downloadable Humanoid Female and Male Piper VITS voices, plus an optional Kokoro v1.1 multi-speaker pack. Voice archives require internet for the initial download, then synthesize on-device with Sherpa-ONNX without a cloud speech API or API key. Archives are size- and SHA-256-verified and installed under `filesDir/tts_models/`; none of the voice models are bundled in the APK. Kokoro v1.1 supports English and Chinese and has 103 speakers, but only its three documented English voices (Maple, Sol, and Vale) are exposed as English presets here; it does not support Hindi. Hindi/Hinglish voices are provided by the dedicated Piper Hindi models. Android system TTS voices are not shown in the Voice Library; the Android engine remains a spoken-output fallback when a neural voice is not selected or does not match the output language.

The startup migration removes the old Vosk speech-model directory, Vosk cache files, and previous Kokoro model files. It does not scan or delete user documents or unrelated model directories. ZERO does not retain raw microphone audio.

## Reminders, Vault, and privacy

Reminders use exact Android alarms when exact-alarm access is allowed. Otherwise, WorkManager provides a best-effort fallback; the Planner links to Android's exact-alarm access screen. High-importance reminder notifications are rescheduled after boot, clock, and time-zone changes. Android notification settings and power management can still suppress or delay delivery.

ZERO Vault stores encrypted files in app-private storage. Export uses Android's Storage Access Framework. Permanent deletion overwrites the encrypted app-private file before deleting it and attempts to delete an imported source only if a persisted URI grant permits that operation. Flash storage cannot guarantee forensic overwriting, and Android/provider behavior can prevent source deletion.

Enabling wake listening requires `RECORD_AUDIO` and notification permission where applicable. A foreground microphone service and partial CPU wake lock keep capture independent from the Activity; Home shows the service heartbeat, errors, enabled phrases, and last detection. After a wake phrase, ZERO switches directly to command capture while its offline “Yes boss” greeting plays. Capture uses 16 kHz mono PCM, a 1.2-second in-memory circular pre-roll, and device-supported echo cancellation/noise suppression. Silero VAD and Vosk endpointing finalize after about 450 ms of silence. The microphone stays active during TTS with a higher VAD threshold to allow interruptions; saying “Stop” halts speech and returns to wake listening. Short SoundPool earcons acknowledge wake and online processing. Silence or recognition failure produces a local retry prompt. Identity, time, battery, and supported flashlight actions can complete in the service; successful actions are acknowledged with “Done boss” and their result. Unsupported or sensitive commands are handed to ZERO for foreground review rather than silently launching activities. The service uses a persistent Stop action and resumes after normal app navigation. Android may still stop microphone access because of force-stop, permission revocation, privacy controls, device power management, or vendor restrictions. After reboot, Android requires the user to tap a resume notification/reopen ZERO before microphone access starts. Background operation is not guaranteed on every device.

Sherpa-ONNX currently supplies Silero VAD and keyword spotting; speech transcription uses the listed Vosk models. The repository does not include a Sherpa-ONNX ASR model, so Sherpa transcription hotword boosting is not enabled. Hindi and English recognition use their corresponding models; Hinglish is not promised as a separate automatic mode. ZERO does not save raw audio. The optional accessibility edge panel can show wake/listening/result status over other apps without reading their screen contents. Lock-screen overlays depend on Android/device policy; calls and sensitive actions require unlock and review. Android TTS uses an installed voice that reports no network requirement; the wake service prefers the selected offline voice and falls back to another installed local voice.

## Commands and permissions

- Open YouTube, WhatsApp, Camera, and Android Settings when installed.
- Use Home's animated orb and actionable suggestions for YouTube, planner, battery, camera, time, WhatsApp, and notes. Settings and History remain accessible from the top bar.
- Choose Classic LED, Halftone Portrait, Particle Stipple, Mandala Orb, or a gallery image from Settings → Floating Bot → Bot Face & Design Style. The selected design is shared by the Home hero and floating bot; custom images can use a talking pulse or a breathing design animation.
- Use offline Hinglish controls such as `Andhera ho raha hai light jalao`, `Thoda volume badhao`, `Brightness thodi kam kar do`, and `Net band karo`. Relative volume/brightness changes are clamped to device limits; Android opens its connectivity panel for user-confirmed network changes.
- Turn the flashlight on/off on supported hardware after runtime camera permission.
- Tell local time and battery status, show help, and maintain up to 50 local command-history entries.
- Save notes with `note <text>`, open the planner with `reminders`, `tasks`, or `planner`, and create a reminder draft with `remind me to <title>`. Spoken text is shown for review; date/time/repeat are set in the planner form.
- Run an enabled saved shortcut by its exact name or `run <shortcut name>`. Shortcut actions are limited to native app/Settings intents, planner/notes views, battery status, flashlight control, and local speech.
- Use ZERO Vault for locally encrypted files. Vault passwords accept letters, numbers, and symbols with a four-character minimum; choose a longer, unique password for better protection.
- An owner may optionally configure a separate Vault recovery passphrase after unlocking. Vault access has no shared or universal password; encrypted-backup recovery phrases remain separate.
- Request a call to a parsed phone number. ZERO displays and confirms the target first, requests runtime `CALL_PHONE` only after confirmation, and opens the dialer for review if permission or direct calling is unavailable.
- Contact-based calls and WhatsApp drafts require optional Contacts permission. When names are ambiguous, ZERO displays numbered choices and listens for a name or ordinal during an 8-second, no-wake-word follow-up; calls open the dialer and WhatsApp opens a draft for review. ZERO never taps Send automatically.
- Personal Offline Memory accepts PDFs, TXT, and Markdown plus typed notes. PDF pages are OCR-processed on-device; extracted text is stored in Room chunks and searched locally for ticket, timetable, and study-note questions.
- Keep typed commands available offline regardless of speech model or voice availability.

Reminders are stored locally and scheduled with WorkManager. Scheduling is inexact; Android can delay delivery. Reminder and battery notifications use a minimal ZERO-branded local style. Notification permission is requested when needed. WorkManager reschedules across reboot, and ZERO recalculates reminders after time/time-zone changes. No exact-alarm permission is requested. Battery alerts support a 1-100% threshold and alert once per above-to-at/below crossing; they re-arm after recovery. Background checks are periodic (15 minutes minimum) and can be delayed or stopped by Android force-stop/power management. Charging-start and full alerts are optional.

Runtime permissions are `RECORD_AUDIO` for push-to-talk and explicitly enabled foreground wake listening, `CAMERA` for flashlight control, `CALL_PHONE` only for confirmed direct calling, `POST_NOTIFICATIONS` for alerts and foreground controls, `RECEIVE_BOOT_COMPLETED` for reminder rescheduling, and `WAKE_LOCK` only while the opt-in listening service is active. Internet access downloads the fixed speech-model archives; when optional online AI is enabled, it also sends a text question only after a per-request confirmation. Compatible Chat Completions endpoints stream response sentences to the installed offline TTS voice; requests instruct the model to answer in one or two short spoken sentences without markdown. `ACCESS_NETWORK_STATE` gates that option on validated connectivity. Local commands, identity, installed-model recognition, TTS, notes, reminders, and shortcuts remain offline. The provider endpoint/model and API key are configured in Settings; the API key is AES-GCM encrypted with an Android Keystore key. Secrets embedded in a distributed app cannot be guaranteed safe from extraction. ZERO sends no microphone audio and does not silently upload conversation history.
Typed commands, history, notes, reminders, shortcuts, wake matching, and model inference are processed locally. Model downloads use HTTPS only when requested. If online AI is enabled, ZERO sends only a confirmed text query to the configured provider; it never sends microphone audio or local conversation history. External calls require confirmation before requesting phone permission or opening the dialer.

## Build

Requirements: JDK 17 or 21, Android SDK platform 36, Android Gradle Plugin 8.13.2, Kotlin 2.2.21, and the included Gradle 8.13 wrapper.

```sh
./gradlew testDebugUnitTest
./gradlew compileDebugKotlin
./gradlew assembleDebug
./gradlew lintDebug
./gradlew packageDebugZip
```

The normal debug APK remains at `app/build/outputs/apk/debug/app-debug.apk`. `packageDebugZip` stages `app/build/downloadable/Zero-Assistant.apk` and creates a validated `app/build/downloadable/Zero-Assistant.zip` for local downloads. GitHub Actions uploads both the generated APKs and the validated `Zero-Assistant.zip` artifact. Install the APK with `adb install -r Zero-Assistant.apk`.

Unit tests cover command parsing/history and offline identity, Hinglish relative controls, follow-up session expiry, contact-choice resolution, TTS initialization/language/speaking states, streamed sentence boundaries, PCM ring-buffer ordering, the VAD silence endpoint, the exact two Voice Library categories, wake phrase limits/validation/migration/matching/heartbeat freshness, online route gating and HTTPS endpoint validation, actionable Home suggestions, catalog validation, model transfers, bundled installation, checksum/path-traversal rejection, cancellation, Vosk validation gates, active-model persistence, planner recurrence/persistence, battery crossing/re-arming, and note/shortcut action validation. They do not replace physical-device verification of background microphone capture, Android TTS voices, speech accuracy, Android Keystore behavior, HTTP provider interoperability, Room/PDF import on device, WorkManager delivery, or battery broadcasts.

## Privacy and terms

Typed commands, command execution, history, notes, reminders, shortcuts, battery evaluation, wake matching, and model inference are processed on-device. Network use downloads the fixed HTTPS speech models. If a user enables and configures online AI, ZERO sends only an unsupported text query to the configured HTTPS provider after a confirmation dialog; this provider may process/store that text under its own terms. ZERO never sends microphone audio or local conversation history. The feature can be disabled or left unconfigured, and local identity/commands remain offline. Local history, notes, reminders, shortcuts, settings, credentials, and installed models use app-private storage. Audio is not retained. Phone calls are external actions: ZERO confirms the intended number before requesting permission or opening the dialer. Background microphone operation and notification delivery depend on Android permissions, power management, device policy, and whether ZERO has been force-stopped.
The debug APK is written to `app/build/outputs/apk/debug/app-debug.apk`. `packageDebugZip` validates `app/build/downloadable/Zero-Assistant.zip`.
