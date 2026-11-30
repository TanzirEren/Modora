# Modora v0.0.1 (steps 1-4)

AI agent app for Android (Java + XML). This drop contains:

1. Foundation: theme, icon, Room database, GitHub Actions build and signing
2. Chat UI: drawer (search, projects, chats), chat box, message actions
3. AI layer: SSE streaming, stop button, multi-key rotation, token counting
4. Provider page: 34 presets, custom providers, model fetch, free tags, per-model switches

## Build and sign with GitHub Actions
1. Create a repo and push this folder (the workflow is in `.github/workflows/build.yml`).
2. Add these repository secrets (Settings > Secrets and variables > Actions):

| Secret | Value |
|---|---|
| `KEYSTORE_BASE64` | your .jks file encoded as base64 |
| `KEYSTORE_PASSWORD` | store password |
| `KEY_ALIAS` | key alias |
| `KEY_PASSWORD` | key password |

3. Run the workflow. The signed APK appears as the `Modora-v0.0.1` artifact.
   Without the secrets the APK is debug-signed, so it still installs.

Base64 on a phone (Termux) or PC: `base64 -w 0 modora.jks`

## First run
Allow "All files access", then Settings > AI Providers > + > pick a preset, paste your key(s),
Fetch models, enable the ones you want, Save. Pick the model in the chat box and send.
