"""
Dedicated PaddleOCR GPU Worker Process.

Runs in a separate OS process from PyTorch/Ultralytics to prevent the Windows
cudnn_cnn64_9.dll WinError 127 conflict while keeping both YOLO26 and PaddleOCR
running strictly on GPU (PaddlePaddle-GPU 3.2.0).
"""

import base64
import json
import os
import re
import sys
import traceback

import cv2
import numpy as np
import paddle
from paddleocr import PaddleOCR


def clean_plate_text(raw_chunks: list[str]) -> str:
    """Normalize Indonesian license plate text without altering character order."""
    joined = " ".join(chunk.strip() for chunk in raw_chunks if chunk and chunk.strip())
    # Keep uppercase alphanumeric and spaces only
    cleaned = re.sub(r"[^A-Za-z0-9 ]+", "", joined).upper()
    cleaned = re.sub(r"\s+", " ", cleaned).strip()
    return cleaned


def decode_image(image_b64: str) -> np.ndarray | None:
    """Decode base64-encoded image bytes into an OpenCV BGR ndarray."""
    raw = base64.b64decode(image_b64)
    arr = np.frombuffer(raw, dtype=np.uint8)
    return cv2.imdecode(arr, cv2.IMREAD_COLOR)


def main() -> None:
    if not paddle.is_compiled_with_cuda():
        sys.stderr.write("FATAL: PaddlePaddle is not compiled with CUDA. GPU is required.\n")
        sys.exit(1)

    paddle.set_device("gpu:0")
    active_device = paddle.device.get_device()
    if not active_device.startswith("gpu"):
        sys.stderr.write(f"FATAL: Expected GPU device for PaddleOCR, got {active_device}\n")
        sys.exit(1)

    ocr = PaddleOCR(
        use_angle_cls=True,
        lang="en",
        use_gpu=True,
        gpu_id=0,
        show_log=False,
    )

    # Signal readiness to parent process using prefixed JSON protocol
    sys.stdout.write("__CARTAG_JSON__:" + json.dumps({"ready": True, "device": active_device}) + "\n")
    sys.stdout.flush()

    for line in sys.stdin:
        line = line.strip()
        if not line:
            continue
        try:
            req = json.loads(line)
            cmd = req.get("cmd")

            if cmd == "ping":
                resp = {"ok": True, "device": active_device}
            elif cmd == "shutdown":
                sys.stdout.write(json.dumps({"ok": True, "shutdown": True}) + "\n")
                sys.stdout.flush()
                break
            elif cmd == "ocr":
                img = None
                if "image_b64" in req:
                    img = decode_image(req["image_b64"])
                elif "image_path" in req and os.path.exists(req["image_path"]):
                    img = cv2.imread(req["image_path"])

                if img is None or img.size == 0:
                    resp = {"ok": False, "text": "", "confidence": 0.0, "error": "Invalid image"}
                else:
                    # Upscale small plate crops to improve OCR accuracy
                    h, w = img.shape[:2]
                    if h < 64:
                        scale = 64.0 / max(h, 1)
                        img = cv2.resize(
                            img,
                            (max(1, int(w * scale)), 64),
                            interpolation=cv2.INTER_CUBIC,
                        )

                    result = ocr.ocr(img, cls=True)
                    texts: list[str] = []
                    confs: list[float] = []
                    if result and result[0]:
                        for det in result[0]:
                            if len(det) >= 2 and det[1]:
                                txt, conf = det[1][0], float(det[1][1])
                                texts.append(str(txt))
                                confs.append(conf)

                    plate_text = clean_plate_text(texts)
                    avg_conf = float(sum(confs) / len(confs)) if confs else 0.0
                    resp = {
                        "ok": True,
                        "text": plate_text,
                        "confidence": round(avg_conf, 4),
                        "raw": texts,
                    }
            else:
                resp = {"ok": False, "error": f"Unknown command: {cmd}"}
        except Exception as exc:
            resp = {"ok": False, "error": str(exc), "trace": traceback.format_exc()}

        sys.stdout.write("__CARTAG_JSON__:" + json.dumps(resp) + "\n")
        sys.stdout.flush()


if __name__ == "__main__":
    main()
