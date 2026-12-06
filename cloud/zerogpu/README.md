# AI Upscale Studio — ZeroGPU service

This directory contains the first deployable cloud-upscale prototype for Hugging Face Spaces.

## Important limits

- Select **ZeroGPU** as the Space hardware. Do not select a paid GPU machine.
- A free Hugging Face account currently receives a small shared-GPU quota (documented as 5 GPU minutes/day). Queue availability and quota can change.
- This is a shared, temporary GPU allocation, not a persistent VM.
- The service deliberately has no paid fallback, payment integration, or credit purchase path.
- Large images are rejected rather than silently consuming long GPU sessions.
- Do not put a Hugging Face token in source code, GitHub, screenshots, or chat. The Android app should store it using Android Keystore-backed encrypted preferences.

## Create the Space

1. Create a Hugging Face account with verified email.
2. Create a new Space using the **Gradio** SDK.
3. Choose **ZeroGPU** hardware only.
4. Upload the contents of this directory to the Space repository root.
5. Wait for the Space to build, then test the Gradio UI and generated API endpoint.
6. The public API base will be `https://<owner>-<space>.hf.space`.

The Space exposes a Gradio queue endpoint named `/upscale`. Inspect its exact schema at:

`https://<owner>-<space>.hf.space/gradio_api/openapi.json`

For REST clients, Gradio uses a two-step queue API: POST to `/gradio_api/call/upscale`, then read the event stream from `/gradio_api/call/upscale/{event_id}`. Use the authenticated user's Hugging Face token in the Authorization header so their own free ZeroGPU quota is applied.

## Model

The prototype uses the BSD-3-Clause Real-ESRGAN x4plus checkpoint mirrored by AMD on Hugging Face. The model is downloaded at Space startup and cached by the platform. It is not included in the Android APK.

## Privacy

The callback accepts a decoded image, rejects oversized inputs, produces the result in memory, and returns a Gradio image output. Gradio may use temporary server-side cache files as part of its transport. This prototype is not yet a certified zero-retention service; do not upload sensitive/private photos until the deployed Space's temporary-file behavior has been tested and documented.

## Status

Prototype scaffold only. It must pass a live Space build, model-load test, API round-trip, quota-exhaustion test, and Android integration test before the app labels cloud processing as available.
