# Puter AI Gateway — Android Integration Plan

Status: research/design approved for a controlled prototype; NOT yet integrated into the APK.

## Why Puter is promising
Puter.js documents user-scoped authentication and AI calls without developer API keys. Each user's Puter account is billed for that user's usage. Accounts receive a free monthly allowance, but allowance size is account/plan dependent; when exhausted, paid top-up/upgrade may be offered. VEXORA must never auto-upgrade or auto-purchase.

Official references:
- https://docs.puter.com/
- https://docs.puter.com/user-pays-model/
- https://docs.puter.com/Auth/signIn/
- https://docs.puter.com/AI/
- https://docs.puter.com/AI/speech2speech/
- https://docs.puter.com/AI/txt2speech/
- https://docs.puter.com/rate-limits-and-quotas/
- https://docs.puter.com/supported-platforms/

## Confirmed API capabilities
- `puter.auth.signIn()`, `isSignedIn()`, `getUser()`, `signOut()` for Puter account authentication.
- `puter.ai.listModels()` and `listModelProviders()` for current model discovery.
- `puter.ai.chat()` for chat models across providers.
- `puter.ai.txt2speech()` for text-to-speech (3,000-character input limit).
- `puter.ai.speech2speech()` for voice conversion. It accepts a File/Blob/data URL and supports ElevenLabs multilingual speech-to-speech model IDs.
- `puter.ai.speech2txt()` for transcription.
- `puter.ai.realtime()` is documented as requiring a paid Puter plan; do not include it in the free-first plan.

## Important free-use and billing safeguards
1. A Puter account is separate from Gmail, Gemini, and ChatGPT accounts. Google sign-in to Puter does NOT transfer a Google AI subscription or ChatGPT subscription.
2. Puter free accounts have a monthly allowance, not unlimited free AI. The live allowance and model prices must be checked in the user's Puter account/dashboard.
3. AI requests can consume allowance/credits. Some voice models/providers may cost more than simple chat. Do not label voice conversion "free" until an actual account test confirms the current allowance covers it.
4. VEXORA must not call upgrade, top-up, payment, or subscription flows. On insufficient funds (for example HTTP 402), stop and show a clear message.
5. No hidden/background AI calls. Each operation needs a user tap and a confirmation that explains what text/audio leaves the phone.
6. Do not upload a recording until the user explicitly selects a clip and confirms upload. Keep original audio unchanged.
7. Do not store Puter passwords or copy browser session tokens into Android SharedPreferences. Use the official SDK authentication flow only.

## Android integration constraint
Puter.js officially supports JavaScript environments (websites, Puter Apps, Node.js, Workers). The current VEXORA app is native Java. A WebView bridge is a possible technical route, but it is NOT yet proven:
- Puter sign-in opens a popup and requires a real, supported origin and a user gesture.
- Android WebView popup handling, third-party cookies, Google OAuth restrictions, redirect/callback behavior, and session persistence must be tested on the target Galaxy A17.
- A local `file://` page is explicitly unsupported by Puter's origin checks. Do not ship a file-origin implementation.
- Prefer a controlled HTTPS-hosted authentication surface plus a narrowly scoped Android bridge, if supported by Puter's terms and OAuth behavior. Never expose arbitrary JavaScript/native methods to remote content.
- If WebView OAuth is blocked, use a secure browser-based sign-in handoff only if Puter documents a supported return flow; otherwise stop rather than inventing token extraction or bypassing OAuth protections.

## Staged implementation plan
### Stage A — standalone web proof of concept
Create a tiny HTTPS-hosted test page (separate from the APK) using the official Puter.js CDN. Test:
- Puter sign-in and sign-out;
- getUser/isSignedIn;
- list available models/providers;
- one chat request;
- TTS with a short Urdu phrase;
- speech-to-speech with a user-selected sample recording;
- insufficient-funds handling without triggering a purchase;
- inspect the actual account usage dashboard before/after each request.

### Stage B — Android compatibility spike
On the Galaxy A17, test supported authentication in the exact WebView/browser arrangement, cookies/session persistence, file transfer to the speech2speech API, generated audio playback, app pause/resume, and sign-out. No production UI until this passes.

### Stage C — integrate behind a provider switch
Only after A and B pass:
- add "Puter AI (user account)" as an optional provider;
- keep offline Android TTS and existing Azure integration as separate choices;
- retain the local clips library and store generated audio locally;
- add explicit text/audio upload consent;
- stop cleanly on 402/429/network/auth errors;
- never auto-fallback to a paid model or paid provider;
- provide a visible "Disconnect Puter" action.


## Browser proof-of-concept added
- Test page: `docs/puter-poc/index.html`.
- It includes Puter sign-in/sign-out, session check, model/provider discovery, monthly usage display, a chat smoke test, Urdu TTS test-mode request, and a voice-conversion test that requires a local file selection plus explicit consent and a second confirmation.
- A GitHub Pages workflow is included at `.github/workflows/puter-poc-pages.yml`. To publish it, the repository owner must enable GitHub Pages with **Settings → Pages → Build and deployment → Source: GitHub Actions**. The intended URL after a successful deployment is `https://mrjoker0001.github.io/vexora-voice-studio/` plus `puter-poc/`. This URL is not claimed live until a Pages workflow run succeeds.
- TTS test mode is documented by Puter as a sample/test request. The current speech-to-speech reference does not document a test-mode flag; conversion may consume real allowance or credits.
- The documented `eleven_multilingual_sts_v2` voice-conversion model supports 29 languages; its published language list does not include Urdu. Therefore Pakistani Urdu voice conversion is an unresolved compatibility blocker. Test with a non-sensitive sample only if the user accepts potential usage charges; do not represent Urdu conversion as supported until verified.
- The sample voice ID in the test page is only a demo voice ID, not a verified Pakistani Urdu female voice. The user can replace it with a voice ID they are authorized to use.

## Current state
No Puter code has been added to MainActivity, no OAuth session has been established, and no Puter AI request has been made. Existing Azure TTS behavior is unchanged. This document records the verified design and gates before implementation.
