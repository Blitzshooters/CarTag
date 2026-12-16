"""
FastAPI GPU Inference Server for CarTag ID (YOLO26 GPU + PaddleOCR GPU 3.2.0).

Run with:
    uvicorn ai_service.server:app --host 127.0.0.1 --port 8001
"""

from __future__ import annotations

import threading
import urllib.request
import json
from contextlib import asynccontextmanager
from pathlib import Path
from typing import Any

from fastapi import FastAPI, HTTPException
from pydantic import BaseModel, Field

from ai_service.pipeline import CarPipeline, CarTagID


pipeline_instance: CarPipeline | None = None
pipeline_error: str | None = None
pipeline_ready_event = threading.Event()
jobs_state: dict[str, dict[str, Any]] = {}
jobs_lock = threading.Lock()


def _init_pipeline_bg() -> None:
    global pipeline_instance, pipeline_error
    try:
        pipeline_instance = CarPipeline()
    except Exception as exc:
        pipeline_error = str(exc)
    finally:
        pipeline_ready_event.set()


@asynccontextmanager
async def lifespan(_app: FastAPI):
    threading.Thread(target=_init_pipeline_bg, daemon=True).start()
    yield
    if pipeline_instance is not None:
        pipeline_instance.ocr_worker.close()


app = FastAPI(title="CarTag GPU AI Service", version="1.0.0", lifespan=lifespan)


class ProcessRequest(BaseModel):
    job_id: int
    video_path: str
    output_video_path: str
    snapshots_dir: str
    confidence_threshold: float = Field(default=0.50, ge=0.05, le=0.95)
    detect_fps: float | None = Field(default=None, ge=1.0, le=120.0)
    reid_threshold: float = Field(default=0.80, ge=0.50, le=0.98)
    callback_url: str | None = None


class MatchRequest(BaseModel):
    embedding_a: list[float]
    embedding_b: list[float]
    threshold: float = 0.80


def _post_callback(url: str, payload: dict[str, Any]) -> None:
    try:
        data = json.dumps(payload).encode("utf-8")
        req = urllib.request.Request(
            url,
            data=data,
            headers={"Content-Type": "application/json", "Accept": "application/json"},
            method="POST",
        )
        with urllib.request.urlopen(req, timeout=10) as _:
            pass
    except Exception:
        pass


def _run_job(req: ProcessRequest) -> None:
    key = str(req.job_id)

    def on_progress(prog: dict[str, Any]) -> None:
        with jobs_lock:
            if key in jobs_state:
                jobs_state[key].update(prog)
        if req.callback_url:
            _post_callback(req.callback_url, {"status": "processing", **prog})

    try:
        if not pipeline_ready_event.is_set():
            pipeline_ready_event.wait(timeout=90)
        if pipeline_error is not None:
            raise RuntimeError(f"Pipeline GPU error: {pipeline_error}")
        if pipeline_instance is None:
            raise RuntimeError("Model GPU belum siap setelah batas tunggu 90 detik.")
        result = pipeline_instance.run(
            video_path=Path(req.video_path),
            output_video_path=Path(req.output_video_path),
            snapshots_dir=Path(req.snapshots_dir),
            confidence_threshold=req.confidence_threshold,
            detect_fps=req.detect_fps,
            reid_threshold=req.reid_threshold,
            progress_cb=on_progress,
        )
        final_payload = {"status": "completed", **result}
        with jobs_lock:
            jobs_state[key] = final_payload
        if req.callback_url:
            _post_callback(req.callback_url, final_payload)
    except Exception as exc:
        err_payload = {"status": "failed", "error_message": str(exc)}
        with jobs_lock:
            jobs_state[key] = err_payload
        if req.callback_url:
            _post_callback(req.callback_url, err_payload)


@app.get("/health")
def health() -> dict[str, Any]:
    if pipeline_error is not None:
        return {"status": "error", "error": pipeline_error, "ocr_ok": False}
    if pipeline_instance is None:
        return {"status": "initializing", "ocr_ok": False}
    ping = pipeline_instance.ocr_worker.ping()
    return {
        "status": "ok",
        "yolo_device": f"cuda:{pipeline_instance.device}",
        "gpu_name": pipeline_instance.gpu_name,
        "ocr_device": ping.get("device"),
        "ocr_ok": ping.get("ok", False),
    }


@app.post("/process")
def process_video(req: ProcessRequest) -> dict[str, Any]:
    if pipeline_error is not None:
        raise HTTPException(status_code=500, detail=f"Pipeline GPU error: {pipeline_error}")
    key = str(req.job_id)
    with jobs_lock:
        jobs_state[key] = {
            "status": "processing",
            "processed_frames": 0,
            "total_frames": 0,
            "fps_processing": 0.0,
            "total_vehicles": 0,
        }
    t = threading.Thread(target=_run_job, args=(req,), daemon=True)
    t.start()
    return {"accepted": True, "job_id": req.job_id}


@app.get("/jobs/{job_id}")
def get_job(job_id: int) -> dict[str, Any]:
    with jobs_lock:
        state = jobs_state.get(str(job_id))
    if not state:
        raise HTTPException(status_code=404, detail="Job not found in AI service")
    return state


@app.post("/match")
def match_embeddings(req: MatchRequest) -> dict[str, Any]:
    sim = CarTagID.cocokkan(req.embedding_a, req.embedding_b)
    return {
        "cosine_similarity": sim,
        "is_same_vehicle": sim >= req.threshold,
        "threshold": req.threshold,
    }

