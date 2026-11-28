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

## Features

- **Offline chat** with streaming replies, and a **Stop** button
- **Voice**: tap 🎤 and talk; replies can be read aloud. **Hands-free** mode listens again after each answer. Uses the phone's own on-device speech engines.
- **Saved chats**: every conversation is kept on the phone under *Chats*
- **Formatting**: bold, lists, headings and code blocks with a Copy button
- **Long chats**: when the model's memory fills up, it starts fresh with a short recap
- **Photos**: tap **+** to take or choose a photo; the text in it (English or Hindi/Devanagari) is read on the phone
- **PDFs**: tap **+** → PDF document; scanned pages are read like photos. The app shows how much of the model's memory the file uses and warns if it's too long

## How it works

- Engine: Google's MediaPipe LLM Inference (`tasks-genai`), GPU first with CPU fallback.
- Models are stored in the app's private storage.
- The internet permission is only used for downloading models.
- Every push to `main` builds a new APK with GitHub Actions and publishes it under Releases.

## Roadmap

- Skill packs (notes, coding, health) as small add-ons on one base model
- Offline translation for Indian languages
- Excel and CSV files, with the app doing the maths
- Voice pack with our own models (Whisper + Kokoro)
