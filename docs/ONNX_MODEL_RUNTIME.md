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

`OnnxBitmapTileInference` currently supports float32 NCHW tensors with shape `[1,3,H,W]` and RGB or BGR channel order. Every model descriptor must provide:

- exact input and output tensor names;
- scale factor (2x, 4x or 8x);
- channel order;
- input scale and bias;
- output scale and bias.

The adapter validates tensor names, output dimensions and value count. It serializes calls to one session and closes each input tensor and result after inference.

This is a generic ONNX image adapter, not yet a bundled or certified super-resolution model. A model export must be checked against its exact tensor contract before being published in the Model Hub.

## Candidate model research

Real-ESRGAN x4plus is a candidate for natural photographs. The upstream project is BSD-3-Clause and the mirrored model card describes the x4plus weights as approximately 67 MB under BSD-3-Clause with attribution. The weights are distributed as a PyTorch checkpoint, not as the ONNX graph expected by this Android runtime. Export/conversion, numerical parity, tiling seams, device performance and license notices still require verification.

References:
- ONNX Runtime Android/mobile deployment: https://onnxruntime.ai/docs/tutorials/mobile/
- ONNX Runtime NNAPI provider: https://onnxruntime.ai/docs/execution-providers/NNAPI-ExecutionProvider.html
- ONNX Runtime XNNPACK provider: https://onnxruntime.ai/docs/execution-providers/Xnnpack-ExecutionProvider.html
- Real-ESRGAN upstream repository and license: https://github.com/xinntao/Real-ESRGAN
- Real-ESRGAN x4plus model card and weight details: https://huggingface.co/amd/realesrgan-x4plus

## First downloadable photo model

The catalog now includes Real-ESRGAN x4plus FP32 ONNX from the verified `thisismert/real-esrgan-onnx` export.

- Download: `https://huggingface.co/thisismert/real-esrgan-onnx/resolve/main/onnx/RealESRGAN_x4plus.onnx`
- SHA-256: `bf63beab74f7be18123d07f47e686367ff44d4b937fb0555d561fce10f1c468d`
- Approximate download size: 67.1 MB
- Tensor contract: `input` and `output`, float32 NCHW, RGB, input 0..1, output approximately 0..1, dynamic spatial dimensions, 4x scale
- Recommended initial tile: 128 pixels with 16-pixel overlap; this is a conservative starting point, not a measured optimum
- License: BSD-3-Clause; notice included at `licenses/REAL_ESRGAN_BSD_3_CLAUSE.txt`

The download service requires HTTPS, follows only HTTPS redirects, enforces a maximum file size, downloads to a unique temporary file, verifies SHA-256, and only then atomically activates the model. The UI exposes an explicit download action and checks for at least 140 MB free before starting.

## Not yet claimed complete

- No model weights are bundled or downloaded by this change.
- No model has passed Android numerical/visual quality tests.
- NNAPI/XNNPACK are selected as requested providers; actual acceleration must be measured per device.
- The runtime dependency increases APK size and should be revisited after a minimal operator build and ABI-size measurements.
