# Video Upscale Benchmark Template

Use the same source clip, model revision, tile policy, backend, encoder settings, and device thermal state for each comparison.

| Field | Value |
|---|---|
| Device / SoC | |
| Android build | |
| Model ID / SHA-256 | |
| Backend / fallback | |
| Input codec / container | |
| Input dimensions / FPS / duration | |
| SDR/HDR and color metadata | |
| Output codec / dimensions / bitrate | |
| Decode time | |
| AI inference time | |
| Encode / mux time | |
| End-to-end time | |
| Average / peak RAM | |
| Thermal state start / end | |
| Frames processed / dropped | |
| Audio sync offset | |
| Static-region flicker assessment | |
| Moving-face / motion-boundary assessment | |
| Visual review notes | |

Report processing throughput in frames per second and compare it to source FPS. Do not infer real-time capability from a synthetic tile benchmark or a still-image run.
