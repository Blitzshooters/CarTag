"""
CarTag ID Computer Vision Pipeline (GPU-Only).

Implements the OOAD architecture from BAB III:
- CarDetector (YOLO26n COCO pretrained, classes=[2] filtering motorcycle/bus/truck)
- Tracker (YOLO26 built-in tracker + IoU/Re-ID association)
- CarClassifier (YOLO26n 5-class vehicle type + GPU Re-ID embedding extractor)
- PlateRecognizer (YOLO26n license plate detector + PaddleOCR GPU 3.2.0 worker)
- CarTagID & CarPipeline
"""

from __future__ import annotations

import base64
import difflib
import json
import os
import re
import subprocess
import sys
import threading
import time
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any, Callable

import cv2
import imageio_ffmpeg
import numpy as np
import torch
import torch.nn.functional as F
from ultralytics import YOLO


BASE_DIR = Path(__file__).resolve().parent.parent
MODELS_DIR = BASE_DIR / "models" / "weights"
CONFIG_PATH = BASE_DIR / "models" / "configs" / "model_info.json"


class PaddleOCRWorker:
    """Manages the isolated PaddleOCR GPU subprocess to avoid Windows DLL conflicts."""

    def __init__(self, worker_script: Path) -> None:
        self._worker_script = worker_script
        self._lock = threading.Lock()
        self._proc: subprocess.Popen[str] | None = None
        self.device: str = "unknown"
        self._start()

    def _read_json_line(self) -> dict[str, Any]:
        assert self._proc is not None and self._proc.stdout is not None
        prefix = "__CARTAG_JSON__:"
        while True:
            line = self._proc.stdout.readline()
            if not line:
                err = self._proc.stderr.read() if self._proc.stderr else "No stderr"
                raise RuntimeError(f"PaddleOCR GPU worker exited unexpectedly: {err}")
            stripped = line.strip()
            if stripped.startswith(prefix):
                return json.loads(stripped[len(prefix):])

    def _start(self) -> None:
        env = os.environ.copy()
        env["PYTHONUNBUFFERED"] = "1"
        log_file = Path(__file__).resolve().parent / "ocr_worker.log"
        self._stderr_fh = open(log_file, "a", encoding="utf-8")
        self._proc = subprocess.Popen(
            [sys.executable, str(self._worker_script)],
            stdin=subprocess.PIPE,
            stdout=subprocess.PIPE,
            stderr=self._stderr_fh,
            text=True,
            encoding="utf-8",
            env=env,
        )
        info = self._read_json_line()
        if not info.get("ready"):
            raise RuntimeError(f"PaddleOCR GPU worker not ready: {info}")
        self.device = str(info.get("device", "gpu:0"))

    def _request(self, payload: dict[str, Any]) -> dict[str, Any]:
        with self._lock:
            if self._proc is None or self._proc.poll() is not None:
                self._start()
            assert self._proc is not None and self._proc.stdin
            self._proc.stdin.write(json.dumps(payload) + "\n")
            self._proc.stdin.flush()
            return self._read_json_line()

    def ping(self) -> dict[str, Any]:
        return self._request({"cmd": "ping"})

    def recognize(self, plate_crop: np.ndarray) -> tuple[str, float]:
        ok, buf = cv2.imencode(".jpg", plate_crop, [int(cv2.IMWRITE_JPEG_QUALITY), 95])
        if not ok:
            return "", 0.0
        b64 = base64.b64encode(buf.tobytes()).decode("ascii")
        resp = self._request({"cmd": "ocr", "image_b64": b64})
        if not resp.get("ok"):
            return "", 0.0
        return str(resp.get("text", "")), float(resp.get("confidence", 0.0))

    def close(self) -> None:
        with self._lock:
            if self._proc and self._proc.poll() is None:
                try:
                    assert self._proc.stdin
                    self._proc.stdin.write(json.dumps({"cmd": "shutdown"}) + "\n")
                    self._proc.stdin.flush()
                    self._proc.wait(timeout=3)
                except Exception:
                    self._proc.kill()
                finally:
                    self._proc = None


@dataclass
class CarTagID:
    """Unified vehicle identity combining Tracker ID, vehicle type, plate number, and Re-ID."""

    cartag_code: str
    track_id: str
    vehicle_type: str = "unknown"
    vehicle_type_confidence: float = 0.0
    plate_number: str = "Tidak Terbaca"
    plate_confidence: float = 0.0
    reid_embedding: list[float] = field(default_factory=list)
    first_frame: int = 0
    last_frame: int = 0
    bbox: list[int] = field(default_factory=list)
    snapshot_path: str | None = None
    last_plate_rel_box: tuple[float, float, float, float] | None = None
    last_plate_frame: int = -1
    best_snapshot_score: float = -1.0

    @staticmethod
    def cocokkan(emb_a: list[float], emb_b: list[float]) -> float:
        """Compute cosine similarity between two Re-ID embedding vectors."""
        if not emb_a or not emb_b or len(emb_a) != len(emb_b):
            return 0.0
        a = np.asarray(emb_a, dtype=np.float32)
        b = np.asarray(emb_b, dtype=np.float32)
        denom = float(np.linalg.norm(a) * np.linalg.norm(b))
        if denom <= 1e-8:
            return 0.0
        return round(float(np.dot(a, b) / denom), 4)

    @staticmethod
    def plate_rank(plate: str, conf: float) -> tuple[int, int, float]:
        """Rank Indonesian plate completeness: (pattern_tier, char_length, confidence)."""
        if not plate or plate == "Tidak Terbaca":
            return (0, 0, 0.0)
        compact = re.sub(r"[^A-Z0-9]", "", plate.upper())
        if len(compact) < 3 or not (re.search(r"[A-Z]", compact) and re.search(r"\d", compact)):
            return (0, 0, 0.0)
        if re.match(r"^[A-Z]{1,2}\d{1,4}[A-Z]{1,3}$", compact):
            tier = 4
        elif re.match(r"^[A-Z]{1,2}\d{5}[A-Z]{1,3}$", compact):
            tier = 3
        elif re.match(r"^([A-Z]{1,2}\d{1,4}|\d{1,4}[A-Z]{1,3})$", compact):
            tier = 2
        else:
            tier = 1
        return (tier, len(compact), float(conf))

    @classmethod
    def is_better_plate(cls, new_plate: str, new_conf: float, old_plate: str, old_conf: float) -> bool:
        return cls.plate_rank(new_plate, new_conf) > cls.plate_rank(old_plate, old_conf)

    @staticmethod
    def plates_clearly_different(plate_a: str, plate_b: str) -> bool:
        """Return True when two valid plates clearly belong to different vehicles (not partial/typo)."""
        if not plate_a or not plate_b or plate_a == "Tidak Terbaca" or plate_b == "Tidak Terbaca":
            return False
        a = re.sub(r"[^A-Z0-9]", "", plate_a.upper())
        b = re.sub(r"[^A-Z0-9]", "", plate_b.upper())
        if len(a) < 4 or len(b) < 4:
            return False
        if a in b or b in a:
            return False
        return difflib.SequenceMatcher(None, a, b).ratio() < 0.60


class CarDetector:
    """Detects and tracks car bodies using YOLO26n COCO (classes=[2] only)."""

    def __init__(self, weights_path: Path, device: int = 0) -> None:
        self.model = YOLO(str(weights_path))
        self.device = device
        self.target_classes = [2]  # COCO class 2 = car (filters motorcycle, bus, truck)

    def track_frame(self, frame: np.ndarray, conf: float) -> list[dict[str, Any]]:
        results = self.model.track(
            frame,
            persist=True,
            classes=self.target_classes,
            conf=conf,
            device=self.device,
            quantize="fp16",
            verbose=False,
        )
        detections: list[dict[str, Any]] = []
        if not results or results[0].boxes is None:
            return detections

        boxes = results[0].boxes
        xyxy = boxes.xyxy.cpu().numpy()
        confs = boxes.conf.cpu().numpy()
        ids = boxes.id.cpu().numpy() if boxes.id is not None else None

        for idx, box in enumerate(xyxy):
            x1, y1, x2, y2 = [int(v) for v in box]
            track_num = int(ids[idx]) if ids is not None else (idx + 1)
            detections.append(
                {
                    "track_id": f"T{track_num}",
                    "bbox": [x1, y1, x2, y2],
                    "conf": float(confs[idx]),
                }
            )
        return detections


class CarClassifier:
    """Classifies cropped car bodies into 5 vehicle types and extracts GPU Re-ID embeddings."""

    def __init__(
        self,
        weights_path: Path,
        device: int = 0,
        rejection_threshold: float | None = None,
    ) -> None:
        self.model = YOLO(str(weights_path))
        self.device = device
        self.torch_device = torch.device(f"cuda:{device}")
        self.model.model.to(self.torch_device).eval()
        self.class_names: dict[int, str] = self.model.names
        self._detect_head = list(self.model.model.model.children())[-1]
        env_thresh = float(os.getenv("CARTAG_TYPE_REJECTION_THRESHOLD", "0.50"))
        self.rejection_threshold = max(0.0, min(0.95, env_thresh if rejection_threshold is None else rejection_threshold))

    def _apply_rejection(self, label: str, conf: float, margin: float | None = None) -> tuple[str, float]:
        """Reject low-confidence or ambiguous vehicle type predictions without adding an extra training class."""
        if conf < self.rejection_threshold:
            return "UNKNOWN", round(conf, 4)
        if margin is not None and conf < 0.65 and margin < 0.10:
            return "UNKNOWN", round(conf, 4)
        return label, round(conf, 4)

    def classify(self, car_crop: np.ndarray) -> tuple[str, float]:
        results = self.model.predict(
            car_crop,
            conf=0.20,
            device=self.device,
            quantize="fp16",
            verbose=False,
        )
        if not results or results[0].boxes is None or len(results[0].boxes) == 0:
            # Check classification probs if model is cls-head
            if results and getattr(results[0], "probs", None) is not None:
                probs = results[0].probs
                top_idx = int(probs.top1)
                top1_conf = float(probs.top1conf)
                margin = None
                top5_conf = getattr(probs, "top5conf", None)
                if top5_conf is not None and len(top5_conf) >= 2:
                    margin = float(top5_conf[0]) - float(top5_conf[1])
                label = str(self.class_names.get(top_idx, "unknown")).upper()
                return self._apply_rejection(label, top1_conf, margin=margin)
            return "UNKNOWN", 0.0

        boxes = results[0].boxes
        best_idx = int(torch.argmax(boxes.conf).item())
        cls_id = int(boxes.cls[best_idx].item())
        conf = float(boxes.conf[best_idx].item())
        label = str(self.class_names.get(cls_id, "unknown")).upper()
        return self._apply_rejection(label, conf)

    def embed(self, car_crop: np.ndarray) -> list[float]:
        """Extract a zero-centered YOLO26n backbone + spatial color Re-ID embedding on GPU."""
        resized = cv2.resize(car_crop, (224, 224))
        rgb = cv2.cvtColor(resized, cv2.COLOR_BGR2RGB)
        model_dtype = next(self.model.model.parameters()).dtype
        tensor_f32 = (
            torch.from_numpy(rgb)
            .to(self.torch_device, dtype=torch.float32)
            .permute(2, 0, 1)
            .unsqueeze(0)
            / 255.0
        )
        tensor = tensor_f32.to(dtype=model_dtype) if model_dtype != torch.float32 else tensor_f32

        captured: list[Any] = []

        def _hook(_mod: Any, inp: tuple[Any, ...], _out: Any) -> None:
            if inp:
                captured.append(inp[0])

        handle = self._detect_head.register_forward_hook(_hook)
        try:
            with torch.no_grad():
                _ = self.model.model(tensor)
        finally:
            handle.remove()

        pooled: list[torch.Tensor] = []
        head_in = captured[0] if captured else None
        if isinstance(head_in, (list, tuple)) and len(head_in) >= 2:
            for f in head_in[1:]:
                g = F.adaptive_avg_pool2d(f.float(), 1).flatten(1)
                g = g - g.mean(dim=1, keepdim=True)
                pooled.append(F.normalize(g, p=2, dim=1) * 0.5)

        small = F.adaptive_avg_pool2d(tensor_f32, (4, 4))
        small_centered = F.normalize((small - small.mean(dim=(2, 3), keepdim=True)).flatten(1), p=2, dim=1) * 0.5
        mean_rgb = F.normalize((tensor_f32.mean(dim=(2, 3)) - 0.5) * 2.0, p=2, dim=1) * 0.9
        pooled_norm = [p * 0.8 for p in pooled]  # 0.5 * 0.8 = 0.40

        feat = torch.cat([*pooled_norm, small_centered, mean_rgb], dim=1)
        feat = F.normalize(feat, p=2, dim=1).squeeze(0)
        return [round(float(x), 5) for x in feat.cpu().tolist()]


class PlateRecognizer:
    """Detects license plate bbox with YOLO26n (GPU) and reads text with PaddleOCR (GPU)."""

    def __init__(self, weights_path: Path, ocr_worker: PaddleOCRWorker, device: int = 0) -> None:
        self.model = YOLO(str(weights_path))
        self.ocr_worker = ocr_worker
        self.device = device

    def recognize(self, car_crop: np.ndarray) -> tuple[str, float, list[int] | None]:
        results = self.model.predict(
            car_crop,
            conf=0.25,
            device=self.device,
            quantize="fp16",
            verbose=False,
        )
        if not results or results[0].boxes is None or len(results[0].boxes) == 0:
            return "", 0.0, None

        boxes = results[0].boxes
        best_idx = int(torch.argmax(boxes.conf).item())
        px1, py1, px2, py2 = [int(v) for v in boxes.xyxy[best_idx].cpu().numpy()]

        h, w = car_crop.shape[:2]
        pad_x = max(2, int((px2 - px1) * 0.08))
        pad_y = max(2, int((py2 - py1) * 0.10))
        cx1 = max(0, px1 - pad_x)
        cy1 = max(0, py1 - pad_y)
        cx2 = min(w, px2 + pad_x)
        cy2 = min(h, py2 + pad_y)

        plate_crop = car_crop[cy1:cy2, cx1:cx2]
        if plate_crop.size == 0:
            return "", 0.0, [px1, py1, px2, py2]

        text, ocr_conf = self.ocr_worker.recognize(plate_crop)
        return text, ocr_conf, [px1, py1, px2, py2]


class FfmpegGpuVideoWriter:
    """Pipes BGR24 frames into FFmpeg H.264 NVENC GPU encoder (with libx264 fallback)."""

    def __init__(self, output_path: Path, width: int, height: int, fps: float) -> None:
        self.output_path = output_path
        self.output_path.parent.mkdir(parents=True, exist_ok=True)
        # yuv420p requires even dimensions
        self.width = width - (width % 2)
        self.height = height - (height % 2)
        self.fps = max(float(fps), 1.0)
        self._exe = imageio_ffmpeg.get_ffmpeg_exe()
        self._proc = self._spawn("h264_nvenc")

    def _spawn(self, codec: str) -> subprocess.Popen[bytes]:
        cmd = [
            self._exe,
            "-y",
            "-f", "rawvideo",
            "-vcodec", "rawvideo",
            "-s", f"{self.width}x{self.height}",
            "-pix_fmt", "bgr24",
            "-r", f"{self.fps:.2f}",
            "-i", "-",
            "-c:v", codec,
        ]
        if codec == "h264_nvenc":
            cmd.extend(["-preset", "p4", "-tune", "ll", "-rc", "vbr", "-cq", "23"])
        else:
            cmd.extend(["-preset", "ultrafast", "-crf", "23"])
        cmd.extend([
            "-pix_fmt", "yuv420p",
            "-movflags", "+faststart",
            str(self.output_path),
        ])
        return subprocess.Popen(
            cmd,
            stdin=subprocess.PIPE,
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
        )

    def write(self, frame: np.ndarray) -> None:
        if self._proc.stdin is None:
            return
        h, w = frame.shape[:2]
        if w != self.width or h != self.height:
            frame = frame[:self.height, :self.width]
        try:
            self._proc.stdin.write(np.ascontiguousarray(frame).tobytes())
        except BrokenPipeError:
            # Fallback to libx264 if NVENC session limit/error occurs
            self._proc = self._spawn("libx264")
            if self._proc.stdin is not None:
                self._proc.stdin.write(np.ascontiguousarray(frame).tobytes())

    def release(self) -> None:
        if self._proc.stdin is not None:
            try:
                self._proc.stdin.close()
            except Exception:
                pass
        self._proc.wait(timeout=30)


class CarPipeline:
    """Orchestrates the end-to-end CarTag ID video processing pipeline on GPU."""

    def __init__(self) -> None:
        if not torch.cuda.is_available():
            raise RuntimeError("CUDA GPU is required for YOLO26. CPU mode is disabled.")

        self.device = 0
        self.gpu_name = torch.cuda.get_device_name(0)
        torch.backends.cuda.matmul.allow_tf32 = True
        torch.backends.cudnn.allow_tf32 = True

        coco_weights = MODELS_DIR / "yolo26n_coco.pt"
        car_weights = MODELS_DIR / "yolo26n_kendaraan_best.pt"
        plate_weights = MODELS_DIR / "yolo26n_plat_best.pt"

        for w in (coco_weights, car_weights, plate_weights):
            if not w.exists():
                raise FileNotFoundError(f"Model weight not found: {w}")

        self.ocr_worker = PaddleOCRWorker(Path(__file__).resolve().parent / "ocr_worker.py")
        self.car_detector = CarDetector(coco_weights, device=self.device)
        self.car_classifier = CarClassifier(car_weights, device=self.device)
        self.plate_recognizer = PlateRecognizer(plate_weights, self.ocr_worker, device=self.device)
        self._warmup_gpu()

    def _warmup_gpu(self) -> None:
        """Warm up CUDA/cuDNN FP16 kernels at startup to avoid first-frame latency spikes."""
        dummy_frame = np.zeros((640, 640, 3), dtype=np.uint8)
        dummy_crop = np.zeros((224, 224, 3), dtype=np.uint8)
        self.car_detector.model.predict(dummy_frame, conf=0.5, device=self.device, quantize="fp16", verbose=False)
        self.car_classifier.classify(dummy_crop)
        self.car_classifier.embed(dummy_crop)
        self.plate_recognizer.model.predict(dummy_crop, conf=0.25, device=self.device, quantize="fp16", verbose=False)

    @staticmethod
    def validate_video(video_path: Path) -> dict[str, Any]:
        if not video_path.exists():
            raise ValueError(f"File video tidak ditemukan: {video_path}")
        cap = cv2.VideoCapture(str(video_path))
        if not cap.isOpened():
            raise ValueError("Berkas tidak dapat dibuka sebagai video MP4 yang valid.")

        width = int(cap.get(cv2.CAP_PROP_FRAME_WIDTH))
        height = int(cap.get(cv2.CAP_PROP_FRAME_HEIGHT))
        fps = float(cap.get(cv2.CAP_PROP_FPS) or 30.0)
        total_frames = int(cap.get(cv2.CAP_PROP_FRAME_COUNT))
        cap.release()

        if width <= 0 or height <= 0 or total_frames <= 0:
            raise ValueError("Berkas video rusak atau tidak memiliki frame.")

        return {
            "width": width,
            "height": height,
            "resolution": f"{width}x{height}",
            "fps_input": round(fps, 2),
            "total_frames": total_frames,
            "duration_seconds": round(total_frames / max(fps, 1.0), 2),
            "is_standard_1080p_30fps": (width == 1920 and height == 1080 and 28.0 <= fps <= 32.0),
        }

    @staticmethod
    def _bbox_iou(box_a: list[int], box_b: list[int]) -> float:
        if len(box_a) != 4 or len(box_b) != 4:
            return 0.0
        ix1 = max(box_a[0], box_b[0])
        iy1 = max(box_a[1], box_b[1])
        ix2 = min(box_a[2], box_b[2])
        iy2 = min(box_a[3], box_b[3])
        iw = max(0, ix2 - ix1)
        ih = max(0, iy2 - iy1)
        inter = iw * ih
        if inter <= 0:
            return 0.0
        area_a = max(0, box_a[2] - box_a[0]) * max(0, box_a[3] - box_a[1])
        area_b = max(0, box_b[2] - box_b[0]) * max(0, box_b[3] - box_b[1])
        union = area_a + area_b - inter
        return inter / union if union > 0 else 0.0

    def _consolidate_tracks(self, tracks: dict[str, CarTagID], reid_threshold: float) -> list[CarTagID]:
        """Merge duplicate or fragmented tracks whose final Re-ID embeddings exceed reid_threshold."""
        ordered = sorted(tracks.values(), key=lambda c: (c.first_frame, c.last_frame))
        merged: list[CarTagID] = []

        for cand in ordered:
            best_master: CarTagID | None = None
            best_sim = -1.0
            for master in merged:
                time_disjoint = cand.first_frame > master.last_frame or master.first_frame > cand.last_frame
                spatial_overlap = self._bbox_iou(cand.bbox, master.bbox) >= 0.15
                if not (time_disjoint or spatial_overlap):
                    continue
                if (
                    cand.plate_confidence >= 0.55
                    and master.plate_confidence >= 0.55
                    and CarTagID.plates_clearly_different(cand.plate_number, master.plate_number)
                ):
                    continue
                sim = CarTagID.cocokkan(cand.reid_embedding, master.reid_embedding)
                if sim >= reid_threshold and sim > best_sim:
                    best_sim = sim
                    best_master = master

            if best_master is not None:
                best_master.first_frame = min(best_master.first_frame, cand.first_frame)
                best_master.last_frame = max(best_master.last_frame, cand.last_frame)
                if cand.vehicle_type_confidence > best_master.vehicle_type_confidence and cand.vehicle_type != "unknown":
                    best_master.vehicle_type = cand.vehicle_type
                    best_master.vehicle_type_confidence = cand.vehicle_type_confidence
                if CarTagID.is_better_plate(cand.plate_number, cand.plate_confidence, best_master.plate_number, best_master.plate_confidence):
                    best_master.plate_number = cand.plate_number
                    best_master.plate_confidence = cand.plate_confidence
                if cand.snapshot_path and cand.best_snapshot_score > best_master.best_snapshot_score:
                    best_master.snapshot_path = cand.snapshot_path
                    best_master.best_snapshot_score = cand.best_snapshot_score
            else:
                merged.append(cand)

        for idx, item in enumerate(merged, start=1):
            item.cartag_code = f"CT-{idx:04d}"
        return merged

    @staticmethod
    def _snapshot_quality(car_crop: np.ndarray, plate_conf: float = 0.0) -> float:
        """Score crop clarity using sharpness (Laplacian variance), size, and plate confidence."""
        h, w = car_crop.shape[:2]
        area = float(h * w)
        if area <= 0:
            return 0.0
        gray = cv2.cvtColor(car_crop, cv2.COLOR_BGR2GRAY)
        sharpness = float(cv2.Laplacian(gray, cv2.CV_64F).var())
        size_score = min(area / 500.0, 400.0)
        sharp_score = min(sharpness, 800.0) * 0.5
        plate_bonus = float(plate_conf) * 150.0 if plate_conf > 0 else 0.0
        return round(sharp_score + size_score + plate_bonus, 2)

    @staticmethod
    def _create_video_writer(output_path: Path, width: int, height: int, fps: float) -> Any:
        if output_path.suffix.lower() == ".mp4":
            return FfmpegGpuVideoWriter(output_path, width, height, fps)
        output_path.parent.mkdir(parents=True, exist_ok=True)
        for codec in ("VP80", "VP90"):
            fourcc = cv2.VideoWriter_fourcc(*codec)
            writer = cv2.VideoWriter(str(output_path), fourcc, fps, (width, height))
            if writer.isOpened():
                return writer
            writer.release()
        raise RuntimeError("Gagal menginisialisasi VideoWriter untuk output video.")

    def run(
        self,
        video_path: Path,
        output_video_path: Path,
        snapshots_dir: Path,
        confidence_threshold: float = 0.50,
        detect_fps: float | None = None,
        reid_threshold: float = 0.80,
        progress_cb: Callable[[dict[str, Any]], None] | None = None,
    ) -> dict[str, Any]:
        meta = self.validate_video(video_path)
        snapshots_dir.mkdir(parents=True, exist_ok=True)

        # Reset tracker state cleanly per video by reinitializing predictor tracker if present
        if hasattr(self.car_detector.model, "predictor") and self.car_detector.model.predictor is not None:
            self.car_detector.model.predictor = None

        cap = cv2.VideoCapture(str(video_path))
        width, height = meta["width"], meta["height"]
        fps_in = meta["fps_input"] or 30.0
        total_frames = meta["total_frames"]

        target_detect_fps = min(float(detect_fps), fps_in) if (detect_fps and detect_fps > 0) else fps_in
        sample_interval = fps_in / max(target_detect_fps, 1.0)
        next_sample_idx = 0.0
        last_drawn_boxes: list[tuple[list[int], list[int] | None, str]] = []

        writer = self._create_video_writer(output_video_path, width, height, fps_in)

        tracks: dict[str, CarTagID] = {}
        track_alias: dict[str, str] = {}
        reassociated_from: dict[str, tuple[str, list[float], str]] = {}
        stage_totals = {
            "deteksi_mobil_ms": 0.0,
            "klasifikasi_ms": 0.0,
            "reid_ms": 0.0,
            "deteksi_ocr_plat_ms": 0.0,
        }
        processed_frames = 0
        pipeline_start = time.perf_counter()

        try:
            while True:
                ret, frame = cap.read()
                if not ret:
                    break
                processed_frames += 1

                if (processed_frames - 1) + 1e-6 < next_sample_idx:
                    # Skip AI detection on this frame, reuse last bounding boxes for smooth preview
                    for car_box, p_box, lbl in last_drawn_boxes:
                        cv2.rectangle(frame, (car_box[0], car_box[1]), (car_box[2], car_box[3]), (16, 185, 129), 2)
                        if p_box is not None:
                            cv2.rectangle(frame, (p_box[0], p_box[1]), (p_box[2], p_box[3]), (245, 158, 11), 2)
                        (tw, th), _ = cv2.getTextSize(lbl, cv2.FONT_HERSHEY_SIMPLEX, 0.55, 2)
                        cv2.rectangle(frame, (car_box[0], max(0, car_box[1] - th - 10)), (car_box[0] + tw + 10, car_box[1]), (16, 185, 129), -1)
                        cv2.putText(frame, lbl, (car_box[0] + 5, max(15, car_box[1] - 5)), cv2.FONT_HERSHEY_SIMPLEX, 0.55, (15, 23, 42), 2, cv2.LINE_AA)
                    writer.write(frame)
                    if progress_cb and (processed_frames % 10 == 0 or processed_frames == total_frames):
                        elapsed = max(time.perf_counter() - pipeline_start, 1e-6)
                        progress_cb({
                            "processed_frames": processed_frames,
                            "total_frames": total_frames,
                            "fps_processing": round(processed_frames / elapsed, 2),
                            "total_vehicles": len(tracks),
                        })
                    continue

                next_sample_idx += sample_interval
                last_drawn_boxes = []
                clean_frame = frame.copy()

                # 1. Detect & track cars (YOLO26n COCO GPU, classes=[2])
                t0 = time.perf_counter()
                detections = self.car_detector.track_frame(clean_frame, conf=confidence_threshold)
                t1 = time.perf_counter()
                stage_totals["deteksi_mobil_ms"] += (t1 - t0) * 1000.0

                active_canonical_tids: set[str] = set()
                for det in detections:
                    raw_tid = det["track_id"]
                    x1, y1, x2, y2 = det["bbox"]
                    x1c, y1c = max(0, x1), max(0, y1)
                    x2c, y2c = min(width, x2), min(height, y2)
                    if x2c <= x1c or y2c <= y1c:
                        continue

                    car_crop = clean_frame[y1c:y2c, x1c:x2c]

                    # Resolve canonical track ID via Re-ID re-association when a new tracker ID appears
                    precomputed_emb: list[float] | None = None
                    if raw_tid in track_alias:
                        tid = track_alias[raw_tid]
                    else:
                        tr_init0 = time.perf_counter()
                        precomputed_emb = self.car_classifier.embed(car_crop)
                        stage_totals["reid_ms"] += (time.perf_counter() - tr_init0) * 1000.0

                        best_tid: str | None = None
                        best_sim = -1.0
                        cur_box = [x1c, y1c, x2c, y2c]
                        for cand_tid, cand in tracks.items():
                            is_same_frame = cand_tid in active_canonical_tids or cand.last_frame >= processed_frames
                            if is_same_frame and self._bbox_iou(cur_box, cand.bbox) < 0.35:
                                continue
                            sim = CarTagID.cocokkan(precomputed_emb, cand.reid_embedding)
                            if sim >= reid_threshold and sim > best_sim:
                                best_sim = sim
                                best_tid = cand_tid

                        if best_tid is not None:
                            tid = best_tid
                            reassociated_from[raw_tid] = (
                                best_tid,
                                list(tracks[best_tid].reid_embedding),
                                tracks[best_tid].plate_number,
                            )
                        else:
                            tid = raw_tid
                            tracks[tid] = CarTagID(
                                cartag_code=f"CT-{len(tracks) + 1:04d}",
                                track_id=tid,
                                first_frame=processed_frames,
                                last_frame=processed_frames,
                                bbox=[x1c, y1c, x2c, y2c],
                            )
                        track_alias[raw_tid] = tid

                    active_canonical_tids.add(tid)
                    entry = tracks[tid]
                    entry.last_frame = processed_frames
                    entry.bbox = [x1c, y1c, x2c, y2c]

                    # Run classification/Re-ID/OCR on first frame, every 3 frames until type+complete plate found, else every 5 frames
                    plate_tier = CarTagID.plate_rank(entry.plate_number, entry.plate_confidence)[0]
                    is_incomplete = entry.vehicle_type == "unknown" or plate_tier < 4
                    should_analyze = (
                        entry.snapshot_path is None
                        or (is_incomplete and (processed_frames - entry.first_frame) % 3 == 0)
                        or processed_frames % 5 == 0
                    )

                    plate_box_abs = None
                    if should_analyze:
                        # 2. Vehicle type classification (YOLO26n GPU)
                        tc0 = time.perf_counter()
                        vtype, vconf = self.car_classifier.classify(car_crop)
                        tc1 = time.perf_counter()
                        stage_totals["klasifikasi_ms"] += (tc1 - tc0) * 1000.0

                        # 3. Re-ID embedding extraction (GPU)
                        if precomputed_emb is not None:
                            emb = precomputed_emb
                        else:
                            tr0 = time.perf_counter()
                            emb = self.car_classifier.embed(car_crop)
                            tr1 = time.perf_counter()
                            stage_totals["reid_ms"] += (tr1 - tr0) * 1000.0

                        # 4. License plate detection (YOLO26n GPU) + PaddleOCR (GPU)
                        tp0 = time.perf_counter()
                        plate_txt, plate_conf, pbox = self.plate_recognizer.recognize(car_crop)
                        tp1 = time.perf_counter()
                        stage_totals["deteksi_ocr_plat_ms"] += (tp1 - tp0) * 1000.0

                        if pbox is not None:
                            plate_box_abs = [
                                x1c + pbox[0],
                                y1c + pbox[1],
                                x1c + pbox[2],
                                y1c + pbox[3],
                            ]
                            # Ignore plate if its center lies inside a closer/overlapping front vehicle box
                            pcx = (plate_box_abs[0] + plate_box_abs[2]) * 0.5
                            pcy = (plate_box_abs[1] + plate_box_abs[3]) * 0.5
                            stolen_from_front = False
                            for other in detections:
                                if other["track_id"] == raw_tid:
                                    continue
                                ox1, oy1, ox2, oy2 = other["bbox"]
                                if ox1 <= pcx <= ox2 and oy1 <= pcy <= oy2 and oy2 > y2c + 15:
                                    stolen_from_front = True
                                    break
                            if stolen_from_front:
                                plate_box_abs = None
                                plate_txt = ""
                                plate_conf = 0.0

                        # Verify re-associated tracks as car approaches: split if cosine diverges or plate clearly differs
                        allow_entry_update = True
                        if raw_tid in reassociated_from:
                            _anc_tid, anc_emb, anc_plate = reassociated_from[raw_tid]
                            anc_sim = CarTagID.cocokkan(emb, anc_emb) if anc_emb else 1.0
                            cos_diverged = bool(anc_emb and anc_sim < max(0.55, reid_threshold - 0.12))
                            plate_diverged = bool(
                                plate_txt
                                and plate_conf >= 0.55
                                and CarTagID.plates_clearly_different(plate_txt, anc_plate)
                            )
                            if cos_diverged or plate_diverged:
                                new_tid = raw_tid if raw_tid not in tracks else f"{raw_tid}_s{processed_frames}"
                                active_canonical_tids.discard(tid)
                                new_entry = CarTagID(
                                    cartag_code=f"CT-{len(tracks) + 1:04d}",
                                    track_id=new_tid,
                                    first_frame=processed_frames,
                                    last_frame=processed_frames,
                                    bbox=[x1c, y1c, x2c, y2c],
                                )
                                tracks[new_tid] = new_entry
                                track_alias[raw_tid] = new_tid
                                reassociated_from.pop(raw_tid, None)
                                tid = new_tid
                                entry = new_entry
                                active_canonical_tids.add(tid)
                            elif anc_emb and anc_sim < reid_threshold:
                                # Borderline similarity: avoid polluting original track until confirmed
                                allow_entry_update = False
                        elif (
                            entry.plate_confidence >= 0.65
                            and plate_conf >= 0.72
                            and CarTagID.plates_clearly_different(plate_txt, entry.plate_number)
                        ):
                            # Guard established track from being overwritten by another vehicle's plate
                            allow_entry_update = False

                        if allow_entry_update:
                            if vconf >= entry.vehicle_type_confidence and vtype != "UNKNOWN":
                                entry.vehicle_type = vtype
                                entry.vehicle_type_confidence = vconf
                            if not entry.reid_embedding:
                                entry.reid_embedding = emb
                            else:
                                merged = np.asarray(entry.reid_embedding) * 0.7 + np.asarray(emb) * 0.3
                                norm = float(np.linalg.norm(merged))
                                if norm > 1e-8:
                                    entry.reid_embedding = [round(float(v), 5) for v in (merged / norm)]
                            if (
                                plate_txt
                                and CarTagID.plate_rank(plate_txt, plate_conf)[0] > 0
                                and CarTagID.is_better_plate(plate_txt, plate_conf, entry.plate_number, entry.plate_confidence)
                            ):
                                entry.plate_number = plate_txt
                                entry.plate_confidence = plate_conf

                        if plate_box_abs is not None:
                            cw = max(1, x2c - x1c)
                            ch = max(1, y2c - y1c)
                            entry.last_plate_rel_box = (
                                (plate_box_abs[0] - x1c) / cw,
                                (plate_box_abs[1] - y1c) / ch,
                                (plate_box_abs[2] - x1c) / cw,
                                (plate_box_abs[3] - y1c) / ch,
                            )
                            entry.last_plate_frame = processed_frames
                        else:
                            entry.last_plate_rel_box = None
                    elif entry.last_plate_rel_box is not None and (processed_frames - entry.last_plate_frame) <= 6:
                        cw = max(1, x2c - x1c)
                        ch = max(1, y2c - y1c)
                        rx1, ry1, rx2, ry2 = entry.last_plate_rel_box
                        plate_box_abs = [
                            int(round(x1c + rx1 * cw)),
                            int(round(y1c + ry1 * ch)),
                            int(round(x1c + rx2 * cw)),
                            int(round(y1c + ry2 * ch)),
                        ]

                    # Save or upgrade snapshot only on analyzed/initial frames to avoid per-frame CPU Laplacian overhead
                    if entry.snapshot_path is None or should_analyze:
                        snap_score = self._snapshot_quality(
                            car_crop,
                            entry.plate_confidence if entry.plate_number != "Tidak Terbaca" else 0.0,
                        )
                        if entry.snapshot_path is None or snap_score > entry.best_snapshot_score * 1.08:
                            snap_file = snapshots_dir / f"{entry.cartag_code}_{tid}.jpg"
                            cv2.imwrite(str(snap_file), car_crop)
                            entry.snapshot_path = str(snap_file)
                            entry.best_snapshot_score = snap_score

                    # Draw bounding box & label on preview frame
                    cv2.rectangle(frame, (x1c, y1c), (x2c, y2c), (16, 185, 129), 2)
                    if plate_box_abs is not None:
                        cv2.rectangle(
                            frame,
                            (plate_box_abs[0], plate_box_abs[1]),
                            (plate_box_abs[2], plate_box_abs[3]),
                            (245, 158, 11),
                            2,
                        )
                    label = f"{entry.cartag_code} ({tid}) | {entry.vehicle_type} | {entry.plate_number}"
                    (tw, th), _ = cv2.getTextSize(label, cv2.FONT_HERSHEY_SIMPLEX, 0.55, 2)
                    cv2.rectangle(frame, (x1c, max(0, y1c - th - 10)), (x1c + tw + 10, y1c), (16, 185, 129), -1)
                    cv2.putText(
                        frame,
                        label,
                        (x1c + 5, max(15, y1c - 5)),
                        cv2.FONT_HERSHEY_SIMPLEX,
                        0.55,
                        (15, 23, 42),
                        2,
                        cv2.LINE_AA,
                    )
                    last_drawn_boxes.append(([x1c, y1c, x2c, y2c], plate_box_abs, label))

                writer.write(frame)

                if progress_cb and (processed_frames % 10 == 0 or processed_frames == total_frames):
                    elapsed = max(time.perf_counter() - pipeline_start, 1e-6)
                    progress_cb(
                        {
                            "processed_frames": processed_frames,
                            "total_frames": total_frames,
                            "fps_processing": round(processed_frames / elapsed, 2),
                            "total_vehicles": len(tracks),
                        }
                    )
        finally:
            cap.release()
            writer.release()

        total_elapsed = max(time.perf_counter() - pipeline_start, 1e-6)
        fps_processing = round(processed_frames / total_elapsed, 2)
        avg_latency_ms = round((total_elapsed * 1000.0) / max(processed_frames, 1), 2)
        stage_latencies = {
            k: round(v / max(processed_frames, 1), 2) for k, v in stage_totals.items()
        }

        consolidated = self._consolidate_tracks(tracks, reid_threshold)
        car_tags = [
            {
                "cartag_code": c.cartag_code,
                "track_id": c.track_id,
                "vehicle_type": c.vehicle_type.lower(),
                "vehicle_type_confidence": c.vehicle_type_confidence,
                "plate_number": c.plate_number,
                "plate_confidence": c.plate_confidence,
                "reid_embedding": c.reid_embedding,
                "first_frame": c.first_frame,
                "last_frame": c.last_frame,
                "bbox": c.bbox,
                "snapshot_path": c.snapshot_path,
            }
            for c in consolidated
        ]

        return {
            "meta": meta,
            "processed_frames": processed_frames,
            "fps_processing": fps_processing,
            "avg_latency_ms": avg_latency_ms,
            "stage_latencies": stage_latencies,
            "total_vehicles": len(car_tags),
            "car_tags": car_tags,
            "gpu_device": self.gpu_name,
            "ocr_device": self.ocr_worker.device,
        }
