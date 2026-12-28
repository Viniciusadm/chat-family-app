# Chat Family

Chat Family is a closed group messenger for a family, where the server carries the conversations without being able to read them. This repository holds the Android app, written in Kotlin with Jetpack Compose.

| Part | What it is |
| --- | --- |
| [`chat-family-app`](https://github.com/Viniciusadm/chat-family-app) | This repository. The Android app: screens, local storage, end-to-end encryption of text messages and the realtime client. |
| [`chat-family-api`](https://github.com/Viniciusadm/chat-family-api) | The Rust backend: accounts, devices, chats, media, key exchange and the realtime hub. |

## What the app does

Adults sign in with e-mail and password; children sign in with a login code. An adult added from the management screen receives an invite code and sets their e-mail and password with it. A new device waits until an adult approves it.

Text messages are encrypted on the device with a per-chat AES-GCM key. To give another device access to a chat, the app wraps that key for the device's X25519 public key, using an ephemeral key pair and HKDF-SHA256, and uploads the result as a key share. Each user can also keep a backup of their chat keys encrypted with a key derived from a password (PBKDF2-SHA256, 600,000 iterations). Secrets on the device are protected by the Android Keystore.

Messages are kept in a local SQLite database and synced with the API. Push notifications arrive through Firebase Cloud Messaging and are decrypted on the device.

Audio and images are not end-to-end encrypted; the API protects them only by authorization and strips image metadata on upload.

## Requirements

- JDK 21 and the Android SDK
- Android 8 (API 26) or newer on the device
- A running [`chat-family-api`](https://github.com/Viniciusadm/chat-family-api)

## Building

Create `local.properties` in the root. It is not versioned:

| Property | Purpose |
| --- | --- |
| `sdk.dir` | Android SDK path |
| `API_BASE_URL` | HTTP API |
| `API_WS_URL` | Realtime WebSocket |
| `RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD` | Release signing |

For push notifications, place `google-services.json` in `app/`. Without it the app builds, but receives no push.

```bash
./gradlew assembleDebug
./gradlew testDebugUnitTest
./gradlew assembleRelease
```

## Structure

```
app/src/main/kotlin/com/archieapps/chatapp/
  app/     application, activity, navigation and dependencies
  core/    crypto, database, network, realtime, media and storage
  data/    session, chats, messages, reactions, keys, members and sync
  push/    Firebase service and notifications
  ui/      theme, components and one folder per screen
tools/     icon generation, measurements and baseline profile
```
