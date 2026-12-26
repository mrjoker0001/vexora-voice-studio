# VEXORA VOICE STUDIO

Private, offline-first Android voice utility for personal use.

## Target
- Package: com.kbsoftware.vexoravoicestudio
- Minimum Android: API 29
- Target device: Samsung Galaxy A17 4G (6 GB RAM)
- Build workflow: import this Android Gradle project into Code on the Go and build a debug APK.

## Current foundation
- Android TextToSpeech integration with a requested Urdu (Pakistan) locale and English fallback.
- Speech pitch and rate controls.
- Microphone permission and local PCM/WAV recording prototype.
- Local recording playback.
- Streaming recording writes to a temporary file instead of keeping the entire recording in RAM.
- WAV finalization and user-selected WAV export through Android's document picker.
- Dark native Android interface.

## Recording format
- Mono PCM, 44.1 kHz, 16-bit WAV.
- The latest recording is stored in the app-specific Music directory; export lets the user copy it to a chosen location.

## Important limitations
- Urdu voice quality and availability depend on the installed Android TTS engine and downloaded voice data.
- Pitch/rate controls affect TTS output; they do not create a new speaker identity.
- Voice conversion and real-time processing are not implemented yet.
- Android does not generally allow an ordinary app to replace the microphone input of WhatsApp or another app without privileged/system-level audio routing. No such capability is promised.

## Build
Open the project root in Code on the Go, allow Gradle sync, then build the debug APK using the Gradle task assembleDebug.

## Privacy
Audio is stored locally in the app's external files directory. No server, account, analytics, or paid API is required by this foundation.
