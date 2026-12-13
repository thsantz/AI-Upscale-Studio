# Portrait Preserve and Video Upscale — Engineering Plan

Status: design approved for implementation planning; no video processing is enabled by this document.

## Goals

1. Preserve natural facial appearance in photographs without inventing stronger eye, tooth, skin, or hair detail.
2. Reuse the existing Real-ESRGAN General x4v3 ONNX asset for video frames; do not download a duplicate model.
3. Keep the existing photo path and its successful 9.05 s Galaxy S23 test unchanged until new paths pass tests.
4. Measure temporal stability, not only single-frame sharpness.

## Portrait Preserve

The current General x4v3 output is a useful baseline. The supplied before/after sample shows improved edge definition, but also some smoothing and synthetic-looking facial detail. A global sharpening filter is not an acceptable fix: it can amplify halos and skin artifacts.

### Proposed pipeline

- Add a selectable `Portrait Preserve` processing profile; keep the current profile as the default until comparative tests pass.
- Detect faces on the original image with an on-device detector and map face regions into output coordinates.
- Build feathered, conservative face/skin masks. Do not apply skin smoothing.
- Preserve source luminance/chroma texture in low-confidence skin regions by blending toward a high-quality resized source, while retaining AI output around hair, eyes, brows, lips, and face boundaries.
- Limit local contrast/sharpening to validated edge masks; clamp halos and avoid global sharpening.
- If face detection fails, fall back to the existing unmodified AI output and log that the portrait profile was bypassed.
- Keep face detection and masks local to the device; do not upload images.

### Safety and quality constraints

- No identity recognition, face matching, demographic inference, or face storage.
- Do not fabricate pores, teeth, iris patterns, or hair strands as a claimed recovery of source detail.
- Avoid blanket blur or beauty filters.
- Make the effect strength adjustable and provide an off switch.

### Acceptance tests

- Compare original, General x4v3, and Portrait Preserve on the same source images.
- Include frontal, three-quarter, side-lit, low-light, glasses, facial hair, diverse skin tones, and multiple-face images.
- Check face geometry, eye/mouth edge halos, skin texture retention, color shift, seams, and memory.
- Reject a change that improves sharpness scores but visibly damages facial naturalness.

## Video Upscale with General x4v3

The ONNX model is an image super-resolution model, not a temporal video model. It can process decoded video frames independently, but this may cause texture shimmer/flicker between adjacent frames. It is suitable for a first video-upscale engine only if temporal quality is explicitly tested and the limitation is disclosed.

### Pipeline stages

1. Read video metadata: dimensions, frame rate/time base, duration, rotation, pixel format, color primaries/transfer/matrix, audio streams, and subtitles.
2. Decode frames incrementally; never load the entire video into RAM.
3. Reuse the existing verified General x4v3 model session and tiled inference, with bounded queues and cancellation.
4. Preserve presentation timestamps; handle variable-frame-rate sources without silently converting timing.
5. Encode output incrementally and remux/copy audio when compatible; otherwise transcode audio explicitly and report it.
6. Preserve orientation and color metadata where supported; avoid silently converting HDR to SDR or claiming HDR reconstruction.
7. Write to a temporary destination and finalize atomically only after the encoder/muxer succeeds.
8. Persist progress, ETA, cancellation, restart behavior, and per-stage timing.

### Temporal stability

- Add an optional motion-aware temporal stabilization stage after the first working frame pipeline.
- Estimate motion from original low-resolution frames and stabilize only low-motion regions; do not average moving faces or edges blindly.
- Measure temporal flicker on static regions and inspect moving faces, hair, water, foliage, pans, and scene cuts.
- If stabilization cannot maintain motion boundaries, leave it disabled rather than introduce ghosting.

### Initial supported scope

- SDR video first.
- H.264/AAC MP4 input/output as the first compatibility target.
- Fixed and variable frame-rate handling must be tested separately.
- Start with short clips and conservative input resolution limits; expose estimated output size and processing time.
- 4x is the model's native scale. For smaller requested output sizes, downscale the 4x result with a documented high-quality resampler.

### Acceptance tests on Galaxy S23

- Verify decode, ONNX inference, encode, audio synchronization, rotation, timestamps, cancellation, and cleanup.
- Benchmark 480p and 720p short clips, reporting frames/s and end-to-end speed; do not extrapolate from the photo benchmark.
- Test memory pressure and thermal throttling over a sustained clip.
- Compare backend selection (NNAPI vs XNNPACK) using the same clip, frame set, and output settings.
- Inspect playback at normal speed for flicker, judder, ghosting, and audio drift.

## Current implementation boundary

The current worker and tiled processor are photo-specific: they consume an image URI, write a PNG, and use photo work tags/checkpoints. The UI's video picker is only a selection placeholder. Adding `VIDEO` to the model descriptor alone would not create a functioning video engine. The implementation must add a separate video decoder/encoder pipeline and must not route video files through the photo worker.

No video capability or Portrait Preserve effect should be advertised as implemented until its code, tests, and device validation are complete.

## Implementation progress (2026-12-06)

- Added `PortraitPreserveProcessor` as an isolated Android bitmap post-process.
- It uses the platform's on-device face locator, maps detected face regions to the output, and applies a feathered, low-strength (12% default; 20% hard cap) blend with a resized copy of the original source.
- It does not perform identity recognition, upload data, store face templates, or synthesize facial features.
- It is **not yet connected to the photo worker or UI**. The caller must provide an EXIF-oriented source bitmap and the assembled AI output. Integration is deferred until memory behavior and visual quality are tested on-device.
- No APK has been built from this branch yet. The current 9.05-second photo path remains unchanged.
- Video decode/encode and audio muxing are still design-only; the video picker remains a placeholder. The image model can be reused per decoded frame, but a production video path still needs a bounded MediaCodec pipeline, timestamp preservation, audio handling, cancellation, and temporal-flicker validation.
