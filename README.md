# Off-AI

A private AI chat app for Android that runs **fully offline**. Download a model once, then chat with no internet — nothing leaves your phone.

## Install

1. Open the [latest release](../../releases/latest) on your phone and download **Off-AI.apk**.
2. Open it and allow "install unknown apps" if Android asks.
3. New builds install over the old one, keeping your downloaded models.

## Models (version 1)

| Model | Size | Sign-in? |
|---|---|---|
| Gemma 3 · 1B | ~555 MB | Free Hugging Face token + accept licence |
| Qwen 2.5 · 1.5B | ~1.6 GB | No |
| Gemma 3n · E2B | ~3.1 GB | Free Hugging Face token + accept licence |

For Gemma: sign in at huggingface.co, open the model page from the app ("Accept licence"), agree, then create a **Read** token at huggingface.co/settings/tokens and paste it into the app.

You can also import any MediaPipe `.task` model file already on your phone.

## How it works

- Engine: Google's MediaPipe LLM Inference (`tasks-genai`), GPU first with CPU fallback.
- Models are stored in the app's private storage.
- The internet permission is only used for downloading models.
- Every push to `main` builds a new APK with GitHub Actions and publishes it under Releases.

## Roadmap

- Skill packs (notes, coding, health) as small add-ons on one base model
- Offline translation for Indian languages
- Offline voice (Whisper + Kokoro)
