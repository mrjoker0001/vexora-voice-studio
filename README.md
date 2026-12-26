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
- Local Voice Clips Library: timestamped multi-clip storage, per-clip playback, rename, delete confirmation, and export.
- Offline warmth and brightness tone filters for saved mono PCM16 WAV clips; processed audio is saved as a separate file and never overwrites the source.
- Voice pitch, speech speed, warmth, and brightness slider values are saved locally and restored automatically on the next launch.
- Offline voice profile selector lists voices reported by the installed Android TTS engine that do not require a network connection; the selected voice name is saved and restored when it remains installed.
- Shortcuts open Android Text-to-speech settings for installing/managing voice data and refresh the available offline voice list.
- Voice selection prioritizes an installed Urdu (Pakistan) offline voice, then other Urdu voices, then other available offline voices.
- Permissions panel shows VEXORA microphone permission status and opens Android's VEXORA app-permission settings page.
- The newest saved clip is selected as the default playback/export target after reopening the app.
- Streaming recording writes to a temporary file instead of keeping the entire recording in RAM.
- WAV finalization and user-selected WAV export through Android's document picker.
- Dark native Android interface.

## Recording format
- Mono PCM, 44.1 kHz, 16-bit WAV.
- Each recording is stored as a separate WAV file in the app-specific Music directory; clips remain local and can be managed from the in-app library. Export lets the user copy any selected clip to a chosen location.

## Important limitations
- Urdu voice quality and availability depend on the installed Android TTS engine and downloaded voice data. VEXORA can only select voices the engine exposes; it cannot create or download a Pakistani voice by itself.
- The voice profile selector filters out TTS voices marked as requiring a network connection. If the engine reports no offline voices, install offline voice data in Android Text-to-speech settings.
- Pitch/rate controls affect TTS output; they do not create a new speaker identity.
- These initial warmth/brightness filters are basic tonal EQ effects, not voice conversion, formant shifting, or a new speaker identity.
- Android requires the user to grant each app's permissions. VEXORA cannot grant WhatsApp/other apps' permissions or inject audio into their call microphone; ordinary third-party apps cannot override those protected call-audio routes.
- Advanced pitch-preserving time stretch, formant controls, voice conversion, and real-time processing are not implemented yet.
- Android does not generally allow an ordinary app to replace the microphone input of WhatsApp or another app without privileged/system-level audio routing. No such capability is promised.

## Build
Open the project root in Code on the Go, allow Gradle sync, then build the debug APK using the Gradle task assembleDebug.

## Privacy
Audio is stored locally in the app's external files directory. No server, account, analytics, or paid API is required by this foundation.
