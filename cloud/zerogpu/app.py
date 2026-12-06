"""AI Upscale Studio ZeroGPU prototype.

Deploy only to a Hugging Face Space configured with ZeroGPU hardware.
There is intentionally no paid-provider fallback.
"""
from __future__ import annotations

import hashlib
import sys

import spaces  # Must be imported before torch/CUDA-touching imports.
import gradio as gr
import numpy as np
from PIL import Image, ImageOps

# BasicSR 1.4.2 imports a torchvision module removed by newer torchvision.
# Alias the supported functional module before importing Real-ESRGAN.
try:
    import torchvision.transforms.functional as tv_functional
    sys.modules.setdefault("torchvision.transforms.functional_tensor", tv_functional)
except Exception:
    pass

import torch
from huggingface_hub import hf_hub_download
from basicsr.archs.rrdbnet_arch import RRDBNet
from realesrgan import RealESRGANer

MODEL_REPO = "amd/realesrgan-x4plus"
MODEL_FILE = "RealESRGAN_x4plus.pth"
MAX_INPUT_PIXELS = 768 * 768
SCALE = 4
MODEL_SHA256 = "4fa0d38905f75ac06eb49a7951b426670021be3018265fd191d2125df9d682f1"
Image.MAX_IMAGE_PIXELS = 2_000_000

# Load once at Space startup. ZeroGPU virtualizes CUDA outside decorated calls
# and transfers model weights to the allocated GPU for the decorated operation.
model_path = hf_hub_download(repo_id=MODEL_REPO, filename=MODEL_FILE)
model_digest = hashlib.sha256()
with open(model_path, "rb") as model_file:
    for chunk in iter(lambda: model_file.read(1024 * 1024), b""):
        model_digest.update(chunk)
actual_sha256 = model_digest.hexdigest()
if actual_sha256 != MODEL_SHA256:
    raise RuntimeError("Real-ESRGAN checkpoint SHA-256 mismatch; refusing to load model.")
network = RRDBNet(
    num_in_ch=3,
    num_out_ch=3,
    num_feat=64,
    num_block=23,
    num_grow_ch=32,
    scale=4,
)
network.load_state_dict(
    torch.load(model_path, map_location="cpu", weights_only=False)["params_ema"],
    strict=True,
)
network = network.to("cuda").eval()

upsampler = RealESRGANer(
    scale=SCALE,
    model_path=None,
    model=network,
    tile=0,
    tile_pad=10,
    pre_pad=0,
    half=True,
    device=torch.device("cuda"),
)


def _validate_and_normalize(image: Image.Image) -> Image.Image:
    if image is None:
        raise gr.Error("Selecione uma imagem antes de iniciar.")
    image = ImageOps.exif_transpose(image).convert("RGB")
    width, height = image.size
    if width < 32 or height < 32:
        raise gr.Error("A imagem precisa ter pelo menos 32 × 32 pixels.")
    if width * height > MAX_INPUT_PIXELS:
        raise gr.Error(
            "Imagem acima do limite gratuito do protótipo (768 × 768 pixels). "
            "Reduza a resolução e tente novamente."
        )
    return image


@spaces.GPU(duration=60)
def upscale(image: Image.Image, progress=gr.Progress()):
    """Run one bounded x4 upscale on the shared GPU."""
    image = _validate_and_normalize(image)
    progress(0.1, desc="Preparando imagem")
    rgb = np.asarray(image, dtype=np.uint8)
    bgr = rgb[:, :, ::-1].copy()
    progress(0.2, desc="Processando no servidor com GPU")
    try:
        output_bgr, _ = upsampler.enhance(bgr, outscale=SCALE)
    except Exception as exc:
        # Never silently retry on a paid service or switch to an unknown provider.
        raise gr.Error(f"Falha no processamento gratuito: {type(exc).__name__}. Tente novamente mais tarde.") from exc
    progress(0.95, desc="Finalizando resultado")
    output_rgb = output_bgr[:, :, ::-1].copy()
    result = Image.fromarray(output_rgb, mode="RGB")
    progress(1.0, desc="Concluído")
    return result


with gr.Blocks(title="AI Upscale Studio — Cloud") as demo:
    gr.Markdown(
        "# AI Upscale Studio — Cloud Engine\n"
        "Processamento experimental x4 em GPU compartilhada gratuita. "
        "Limite de entrada: 768 × 768 px. A fila e a cota diária dependem do provedor."
    )
    with gr.Row():
        source = gr.Image(type="pil", label="Foto original")
        result = gr.Image(type="pil", label="Resultado x4")
    run = gr.Button("Melhorar foto gratuitamente", variant="primary")
    status = gr.Markdown(
        "Sem cobrança automática ou fallback pago. O uso consome a cota gratuita "
        "da conta Hugging Face autenticada."
    )
    run.click(fn=upscale, inputs=source, outputs=result, api_name="upscale")

if __name__ == "__main__":
    demo.queue(max_size=8).launch(max_file_size="8mb")
