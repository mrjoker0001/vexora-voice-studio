# VEXORA VOICE STUDIO — Product Redesign Blueprint

**Status:** Product redesign specification; implementation and release gates remain open.  
**Owner / developer brand:** KB SOFTWARE GROUP

## Product promise

VEXORA Voice Studio is a premium mobile audio workspace. Its primary workflow is consent-based speech-to-speech voice conversion: a user records or imports their own speech, chooses an authorized target voice, previews the result, and exports a converted audio file. Text-to-speech is a secondary tool, not a substitute for voice conversion.

The app must never label Android system TTS or basic EQ as AI voice conversion. Every engine and model must display its actual capability and runtime status.

## Experience principles

- Premium, calm, editorial visual language: deep graphite/obsidian surfaces, warm champagne/soft rose-metal accents, ivory typography, restrained highlights.
- Purposeful visual hierarchy, generous spacing, high-quality audio waveform and voice-profile artwork; no long single-page form and no neon/cyberpunk styling.
- Separate destinations with persistent bottom navigation on compact screens and an adaptive navigation rail on larger screens.
- Accessible contrast, scalable typography, RTL layout, localization, touch targets, loading/empty/error states, and reduced-motion support.
- Clear separation of local/offline features, connected cloud services, and unavailable/experimental model features.
- User-owned audio stays local by default. Cloud processing requires clear disclosure and explicit consent before upload.

## Information architecture

1. **Welcome / Authentication**
   - Branded welcome, privacy summary, Google sign-in, email sign-in, and Continue as Guest.
   - Account creation, verification, password reset, sign-out, and session recovery.
   - Guest mode remains useful for local recording and local project management.
2. **Home**
   - Greeting and account state, primary “New Voice Project” action, recent projects, engine availability, model downloads, and helpful onboarding.
3. **Voice Studio**
   - Record/import source audio; show waveform, duration, input quality and clipping/noise warnings.
   - Select target voice/model with language, voice description, license/provenance, download size and compatibility.
   - Configure only supported conversion controls; show processing progress, cancel/retry, A/B preview, and export.
   - Show explicit “not available” status until a real speech-to-speech engine passes release gates.
4. **Voice Library**
   - Installed and available models, filters by language/voice/style, model details, licensing, storage use, download/remove and compatibility.
5. **Projects**
   - Search, sort, rename, duplicate, delete with confirmation, playback, waveform, metadata, export and project recovery.
6. **Account & Settings**
   - Profile, authentication/security, privacy/data controls, cloud sync, language/RTL, theme, audio preferences, storage, permissions, diagnostics and About.

## Authentication and backend

- Google login must use a real supported Google Identity / Credential Manager flow backed by a configured OAuth client and trusted authentication backend (for example Firebase Authentication). Never simulate successful sign-in.
- Email/password requires real backend verification, secure password reset and session lifecycle.
- Keep Guest mode separate from authenticated accounts. Define a safe, user-approved local-project migration flow after sign-in.
- Never ship service-account credentials, OAuth client secrets, provider secret keys or admin credentials in the APK.
- Cloud sync and account data need documented retention, deletion, access control and transport security. Do not enable upload by default.
- Backend provider/project, OAuth client configuration, authorized domains and privacy/terms URLs must be supplied and verified before live sign-in can be released.

## Audio engine truthfulness and release gates

- Keep text-to-speech, speech-to-speech conversion, recording, playback and EQ as distinct capabilities.
- FACodec remains an experimental feasibility candidate. Existing emulator synthetic-tone success is not proof of natural speech quality, Urdu intelligibility, female voice quality, or acceptable performance on ARM64 phones.
- Do not expose the experimental pipeline as a finished AI converter until:
  1. Python/Android stage-by-stage tensor parity is understood and passes defined tolerances (exact VQ token parity where required).
  2. Consented Pakistani Urdu and Roman Urdu speech tests show acceptable word preservation, naturalness and target-voice consistency.
  3. ARM64 physical-device testing measures startup, latency, memory, thermal behavior, battery and crash recovery.
  4. Model licensing, voice consent, provenance, and distribution rights are reviewed.
- No model should be silently downloaded or run. Show model size, device compatibility and storage requirements before download.
- Do not claim real-time WhatsApp/cellular call microphone replacement; standard Android apps cannot grant themselves privileged call-audio routing.

## Implementation sequence

### Phase A — Product shell and visual system
- Replace the single scrolling screen with a modular app shell and distinct destinations.
- Build reusable design tokens, cards, buttons, navigation, dialogs, skeletons, empty states, and responsive/RTL layouts.
- Preserve working recording and local library capabilities while moving them into the correct destinations.
- Add an honest engine-status surface and remove misleading presentation of TTS/EQ as conversion.

### Phase B — Identity and account services
- Select and configure the authentication backend and Google OAuth project.
- Implement real sign-in, email verification, password recovery, guest mode and secure session handling.
- Add account/profile and privacy controls; keep cloud sync opt-in.

### Phase C — Voice conversion validation
- Complete numerical parity and physical ARM64 testing for the chosen engine.
- Evaluate consented Pakistani Urdu speech and target voice quality.
- If FACodec fails performance or quality gates, evaluate an alternative engine rather than disguising the failure.

### Phase D — Release readiness
- Accessibility, localization, RTL, security, offline behavior, storage recovery, export, device compatibility and regression tests.
- Produce signed release builds only after tests and real-device validation.
- Publish clear supported-device, model and privacy documentation.

## Current state (honest)

The current APK is an engineering prototype. It has local recording, playback, clip management, Android TTS and optional Azure text-to-speech. It does not yet provide production speech-to-speech conversion, real Google authentication, cloud account sync, or the redesigned multi-screen experience. The current FACodec work is experimental and must not be presented as a production feature.
