# Off-AI Project Plan

A private AI app for Android that runs fully offline. You download a model once, then chat and talk to it with no internet. Nothing leaves the phone.

Repo: github.com/manozjinagal/Off-AI (every push builds a new APK under Releases).

## The big idea

Instead of one large all-round model, users get one small base model plus lightweight "skill packs" (notes, coding, health, translation, voice). Packs should be small add-ons (LoRA adapters, 20–100 MB) or small dedicated models, so they beat simply downloading one big general model.

## Done so far

**v1**

- Download Gemma 3 1B, Qwen 2.5 1.5B or Gemma 3n E2B, or import a .task file
- Fully offline chat on the phone's GPU (MediaPipe LLM Inference)
- Tested on Samsung Galaxy S25 Ultra: Qwen 2.5 runs fast on GPU, works in airplane mode

**v2.0**

- Voice: on-device speech recognition, replies read aloud, hands-free mode
- Stop button
- Saved chat history with a Chats screen
- Formatting for bold, lists, headings and code blocks with Copy
- Longer memory, with a recap when the model's memory fills up

Known issue: the voice sounds robotic. Quick fix: set the phone's text-to-speech engine to Google Speech Services and install a high-quality voice.

## Planned for v2.1

- Text from photos (offline ML Kit text recognition)
- PDF files (text, or scanned pages via the photo reader)
- Excel (.xlsx) and CSV files, with the app doing the maths, not the model
- Warning when a document is too long for the model's memory

## Feature ideas to discuss

**Smarter**

- Personas / packs: Coding helper, Study buddy, Health & nutrition
- Memory about the user across chats, stored only on the phone
- Search your own notes and PDFs offline

**Everyday use**

- Share to Off-AI from any app
- Home screen widget or quick tile for voice mode
- Offline translation for Indian languages (IndicTrans2)

**Polish**

- Voice picker and speaking speed
- Dark / light theme switch
- Export a chat as text or PDF

**Later**

- Natural voice pack with our own models (Whisper + Kokoro)
- Real skill packs as LoRA adapters on one base model

## Notes

- Check each model's licence before any public or paid release. NLLB is non-commercial only; Piper's newer versions are GPL.
- Small models are weak at long documents and maths over tables, so design around that.

## Handoff for Claude Code

This file is read automatically by Claude Code at the start of every session. The app's code is in the repo; this explains the idea and the decisions behind it. Keep this file up to date when features ship or plans change.

Note: this project was started in a Claude chat; the full plan also lives in the "Off-AI Project Plan" doc on claude.ai.

**About the owner**

- Manoz, building for himself first, maybe public later. Not a professional Android developer, so explain steps simply.
- Test phone: Samsung Galaxy S25 Ultra (12 GB RAM, 256 GB). Dev machine: MacBook M1 Pro, 8 GB.

**How the project is built**

- Kotlin + Jetpack Compose, package com.offai.app, minSdk 26, arm64 only.
- On-device AI: MediaPipe LLM Inference (com.google.mediapipe:tasks-genai 0.10.24), GPU first with CPU fallback.
- Models are MediaPipe .task files from Hugging Face (litert-community), stored in the app's private storage. Gemma models are gated and need a Hugging Face token; Qwen 2.5 is not.
- Main files: ModelCatalog.kt (model list), ModelStore.kt (download, resume, import), ChatEngine.kt (load, generate, cancel), MainViewModel.kt (state, recap when memory fills), VoiceController.kt (Android speech recognition + text-to-speech, hands-free), ChatStore.kt (chats saved as JSON), Markdown.kt (formatting + cleaning text for speech), MainActivity.kt (screens: Models, Chat, Chats).
- GitHub Actions (.github/workflows/build.yml) builds a debug APK on every push to main and publishes it as a release named build-N. A fixed keystore in app/debug.keystore lets new builds install over old ones.

**Status**

- v1 and v2.0 are built and tested on the phone. Qwen 2.5 runs fast on GPU and works in airplane mode. Voice works but sounds robotic; leave that for later.

**Next task: v2.1**

- Text from photos with ML Kit text recognition (offline), including Devanagari.
- PDF reading: text extraction, with scanned pages going through the photo reader.
- Excel (.xlsx) and CSV: the app computes totals and averages itself and gives them to the model.
- Warn the user when a file is too long for the model's memory and say how much was used.
- Good candidates to add at the same time: personas (Coding helper, Study buddy, Health & nutrition) and Share to Off-AI from other apps.

**Working style**

- Keep everything offline after the model download. Keep the UI simple and friendly.
- Push to main so GitHub builds the APK, then tell Manoz where to download it and what to test.
