# VEXORA VOICE STUDIO

> **Project status (29 Dec 2026):** Engineering foundation / preview only. The requested audio-to-audio voice conversion is not yet production-ready. See [Project Closeout](docs/PROJECT_CLOSEOUT.md) for verified CI status and remaining release gates.

Private Android voice utility with offline-first fallback and explicitly enabled online AI speech.

## Product redesign

The premium multi-screen product architecture, authentication requirements, visual principles and honest AI release gates are defined in [Product Redesign Blueprint](docs/PRODUCT_REDESIGN_BLUEPRINT.md). The current APK remains an engineering prototype until those gates are met.

## Target
- Package: com.kbsoftware.vexoravoicestudio
- Minimum Android: API 29
- Target device: Samsung Galaxy A17 4G (6 GB RAM)
- Build workflow: import this Android Gradle project into Code on the Go and build a debug APK.

## Current foundation
- Android TextToSpeech integration with a requested Urdu (Pakistan) locale and English fallback.
- Hybrid generation mode: offline Android TTS remains available; optional online Azure Neural TTS can generate Pakistani Urdu female speech using `ur-PK-UzmaNeural`.
- Azure Speech region and key configuration is user-entered; the key is encrypted with an Android Keystore AES-GCM key before being saved locally.
- Cloud speech is requested only when the user selects Online AI mode and taps Generate; returned MP3 audio is saved in the local clips library and can be played/exported.
- Speech pitch and rate controls.
- Microphone permission and local PCM/WAV recording through an Android microphone foreground service.
- Hold/resume continues writing into the same recording session and WAV file; it does not create separate clips.
- Recording service can remain active when the Activity is closed or recreated; reopening the app reconnects to the service's current recording/held state.
- Persistent recording notification provides HOLD/RESUME and STOP & SAVE actions while the service is active.
- Live recording elapsed-time and microphone-level updates are sent from the service to the app UI.
- Local recording playback.
- Local Voice Clips Library: timestamped multi-clip storage, per-clip playback, rename, delete confirmation, and export.
- Offline warmth and brightness tone filters for saved mono PCM16 WAV clips; processed audio is saved as a separate file and never overwrites the source.
- Voice pitch, speech speed, warmth, and brightness slider values are saved locally and restored automatically on the next launch.
- Offline voice profile selector lists voices reported by the installed Android TTS engine that do not require a network connection; the selected voice name is saved and restored when it remains installed.
- Shortcuts open Android Text-to-speech settings for installing/managing voice data and refresh the available offline voice list.
- Voice selection prioritizes an installed Urdu (Pakistan) offline voice, then other Urdu voices, then other available offline voices.
- Permissions panel shows VEXORA microphone permission status and opens Android's VEXORA app-permission settings page.
- Background-recording guidance includes a shortcut to Android battery-optimization settings; Samsung/device-specific restrictions may still interrupt long sessions.
- The newest saved clip is selected as the default playback/export target after reopening the app.
- Streaming recording writes to a temporary file instead of keeping the entire recording in RAM; completed recordings are finalized as WAV files.
- Interrupted temporary recordings are checked and recovered when the app next opens, where possible.
- WAV finalization and user-selected WAV export through Android's document picker.
- Dark native Android interface.

## Recording format
- Mono PCM, 44.1 kHz, 16-bit WAV.
- Each recording is stored as a separate WAV file in the app-specific Music directory; clips remain local and can be managed from the in-app library. Export lets the user copy any selected clip to a chosen location.

## Important limitations
- Offline Urdu voice quality and availability depend on the installed Android TTS engine and downloaded voice data. VEXORA can only select voices the engine exposes; it cannot create or download a Pakistani voice by itself.
- Azure online TTS requires a Microsoft Azure Speech resource, its region, and its key. Microsoft currently lists a 500,000-character/month Neural TTS allowance for the F0 Free tier, and lists `ur-PK-UzmaNeural` as a female Pakistani Urdu voice. Free quotas and eligibility can change; check the live Azure pricing and voice documentation before setup.
- IMPORTANT BILLING SAFETY: configure an Azure F0 Free resource only. VEXORA cannot verify the resource's billing tier or enforce Microsoft's account-level quota. Never enter a paid/S0 resource key if zero charges are required. The app makes no background cloud calls and only sends text after you press Generate in Online AI mode. Text is sent to Microsoft for synthesis.
- Online AI currently implements Text-to-Speech only. Voice-to-Voice conversion is a separate feature and is not yet integrated; no provider has been selected or enabled for it.
- The voice profile selector filters out TTS voices marked as requiring a network connection. If the engine reports no offline voices, install offline voice data in Android Text-to-speech settings.
- Pitch/rate controls affect TTS output; they do not create a new speaker identity.
- These initial warmth/brightness filters are basic tonal EQ effects, not voice conversion, formant shifting, or a new speaker identity.
- Android requires the user to grant each app's permissions. Microphone foreground-service behavior is subject to Android version, device firmware, and manufacturer background/battery policies. Samsung battery optimization may still affect long background sessions; physical-device testing is required before relying on unattended recording.
- The recording notification can be hidden if notification permission is denied, depending on Android version; the foreground service may still be visible in Android's active-app/task controls.
- VEXORA cannot grant WhatsApp/other apps' permissions or inject audio into their call microphone; ordinary third-party apps cannot override those protected call-audio routes.
- Advanced pitch-preserving time stretch, formant controls, voice conversion, and real-time processing are not implemented yet.
- Genuine offline male-to-female conversion is under research as a separate RVC pipeline. No compatible Pakistani Urdu female RVC voice model is currently bundled or selectable; do not mistake TTS or EQ for conversion.
- Aegis is being evaluated only as a separate Pakistani Urdu female TTS model. It cannot convert existing recordings. See [Urdu voice pipeline research](docs/URDU_VOICE_PIPELINE_RESEARCH.md) for model provenance, licensing, device gates, and current blockers.
- Android does not generally allow an ordinary app to replace the microphone input of WhatsApp or another app without privileged/system-level audio routing. No such capability is promised.


## Optional Puter AI integration (planned)
- Puter.js is being evaluated as a user-account AI gateway for chat, TTS, and speech-to-speech voice conversion.
- Puter sign-in is separate from Gmail, Gemini, and ChatGPT subscriptions; signing into Puter with Google does not transfer those subscriptions.
- Puter uses a user-pays model with a free monthly allowance, not unlimited free AI. Voice conversion and other model calls may consume allowance/credits.
- No Puter integration is active in the APK yet. A standalone HTTPS proof of concept and Galaxy A17 authentication test must pass before native-app integration.
- VEXORA will not automatically upgrade, top up, purchase credits, or fall back to a paid provider. Each text/audio upload requires an explicit user action and consent.
- See [Puter AI Integration Plan](docs/PUTER_AI_INTEGRATION.md) for the staged plan and security constraints.
- Browser test page: [Puter AI Lab](docs/puter-poc/index.html) (requires GitHub Pages deployment for browser-based OAuth; not yet live).

## Build
Open the project root in Code on the Go, allow Gradle sync, then build the debug APK using the Gradle task assembleDebug.

## Privacy
Recordings and generated MP3/WAV clips are stored locally in the app's external files directory. Offline mode needs no account or network. If Online AI mode is explicitly configured and used, the entered text is sent over HTTPS to Microsoft Azure Speech; no audio recording is uploaded by the current cloud TTS feature. The app has no VEXORA-owned server or analytics. Android manifest blocks cleartext HTTP traffic; configured online speech requests must use HTTPS.
