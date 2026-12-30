# VEXORA Voice Studio — Firebase Authentication Setup

The Android app contains Firebase Authentication flows for email/password sign-in, account creation, email verification, password-reset email, and sign-out.

## Required owner configuration

The repository intentionally does not contain a Firebase project configuration or OAuth secrets.

1. Open Firebase Console and create a project owned by the VEXORA project owner.
2. Add an Android app with package name `com.kbsoftware.vexoravoicestudio`.
3. Download the Android configuration file named `google-services.json`.
4. Place it at `app/google-services.json` locally before building. Do not commit this file to the public repository.
5. In Firebase Authentication, enable the Email/Password provider.
6. Add the SHA-1 and SHA-256 signing certificate fingerprints for the release/debug signing keys as required by the selected sign-in providers.
7. Build and test registration, verification, sign-in, reset and sign-out using a test account.

## Google sign-in

Google provider setup also requires the Firebase project's Google provider to be enabled and a correctly configured OAuth client / web client ID. The Google button remains explicitly marked as not connected until Credential Manager + Firebase credential exchange is implemented and the project owner supplies the real client configuration. It must not collect credentials or pretend a Google sign-in succeeded.

## Security notes

- Never put service-account JSON, private keys, OAuth client secrets, or production signing keys in source control.
- The app must not store account passwords in preferences or local files.
- Email verification is required before entering the signed-in workspace.
- Password recovery is delegated to Firebase's reset-email flow.
- Firebase Authentication is an identity service; cross-device audio sync and storage are separate backend features and are not implied by login.
- Guest mode remains local to the device and is not an authenticated cloud account.
