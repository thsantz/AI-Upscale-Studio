# ONNX image model runtime

## Runtime

The Android app uses `com.microsoft.onnxruntime:onnxruntime-android` with an explicit pinned version in `app/build.gradle.kts`.

- Automatic acceleration requests XNNPACK and retains CPU as fallback.
- CPU-only mode avoids accelerator registration.
- GPU-preferred mode requests NNAPI on Android 8.1/API 27 or newer, then falls back to CPU if session creation fails.
- A successful NNAPI session is not proof that every graph node runs on a GPU/NPU. Provider partitioning and performance depend on the model and device.
- Intra-op threads are capped at four to avoid oversubscribing smaller devices.

## Model safety

`OnnxModelRuntime.open` accepts only non-empty model files inside the app-private model directory. It verifies the expected SHA-256 before asking ONNX Runtime to load the graph. Model files are data, not executable APK/native code. The runtime does not download models itself.

## Image tensor contract

`OnnxBitmapTileInference` supports float32 NCHW tensors with shape `[1,3,H,W]` and RGB or BGR channel order. Every model descriptor provides exact input/output tensor names, scale factor, channel order and normalization values. The adapter validates tensor names, output dimensions and value count, serializes calls to one session and closes each input tensor and result after inference.

## Selected first photo model

The catalog uses the pinned Real-ESRGAN x4plus FP32 ONNX export from `othytenk/realesrgan-x4plus`.

- Pinned download: `https://huggingface.co/othytenk/realesrgan-x4plus/resolve/b20f332/realesrgan_x4plus.onnx`
- SHA-256: `ec90f9f71386729be0d7ffb324ac4c61a55f3539c8e7ff42ab57984952005ce9`
- Size: approximately 67 MB
- Input: `input`, float32 NCHW `[1,3,H,W]`, RGB divided by 255
- Output: `output`, float32 NCHW `[1,3,4H,4W]`, RGB approximately 0..1; clamp and convert to 8-bit
- Opset: 17; dynamic height and width
- License: BSD-3-Clause; app notice at `licenses/REAL_ESRGAN_BSD_3_CLAUSE.txt`

The model card describes a 128-pixel tile as requiring roughly 90 MB per activation and recommends cropping a context margin from each tile. The app starts with 128-pixel tiles and a 16-pixel overlap; this is a conservative initial setting, not a device benchmark. The processing UI requires at least 4 GB total RAM and 1.5 GB currently available RAM, plus temporary storage for the RGBA output.

The model card reports parity checks against its PyTorch reference on sample tensors. That does not replace validation of this Android integration, photo quality, tile seams, speed, memory use and thermal behavior on target devices.

## Download and activation

The downloader requires HTTPS, follows only HTTPS redirects, enforces a maximum file size, writes to a unique temporary file, verifies SHA-256 and only then activates the model. The UI checks for at least 140 MB free before downloading. Model weights are stored privately by the app and excluded from Android backup/device transfer.

## Remaining validation

- Run the latest GitHub Actions build and unit tests after the most recent UI/catalog changes.
- Validate actual inference and image output on Redmi Pad Pro and Galaxy S23.
- Measure quality, tile seams, throughput, peak RAM and thermal throttling.
- Compare a lighter model for lower-memory Android devices.
- Measure ONNX Runtime APK size and consider a minimal operator build.
- NNAPI/XNNPACK selection is not a performance guarantee; actual acceleration must be measured per device.

References:
- ONNX Runtime Android/mobile deployment: https://onnxruntime.ai/docs/tutorials/mobile/
- ONNX Runtime NNAPI provider: https://onnxruntime.ai/docs/execution-providers/NNAPI-ExecutionProvider.html
- ONNX Runtime XNNPACK provider: https://onnxruntime.ai/docs/execution-providers/Xnnpack-ExecutionProvider.html
- Real-ESRGAN x4plus ONNX model card: https://huggingface.co/othytenk/realesrgan-x4plus
- Real-ESRGAN upstream repository and license: https://github.com/xinntao/Real-ESRGAN
