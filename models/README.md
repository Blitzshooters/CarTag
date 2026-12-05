# CarTag_Models — Paket Hasil Pemodelan YOLO26 + PaddleOCR (GPU)

Folder ini berisi seluruh bobot model (*weights*), konfigurasi, dan metrik hasil pelatihan untuk langsung digunakan di aplikasi **CarTag ID**.

## Struktur Folder

- `weights/`
  - `yolo26n_coco.pt` — Model dasar YOLO26n COCO untuk deteksi & *tracking* bodi mobil (`classes=[2]`, menyaring motor/bus/truk).
  - `yolo26n_kendaraan_best.pt` — Model YOLO26n terlatih untuk 5 tipe mobil (`mpv`, `suv`, `sedan`, `hatchback`, `sports`).
  - `yolo26n_plat_best.pt` — Model YOLO26n terlatih untuk deteksi area plat nomor (`plate`).
- `configs/`
  - `model_info.json` — Ringkasan path bobot, daftar kelas, metrik validasi/test, dan parameter PaddleOCR GPU.
  - `kendaraan_data.yaml` & `plat_data.yaml` — Konfigurasi kelas dataset.
- `metrics/`
  - `kendaraan/` & `plat/` — Grafik kurva training (`results.png`, `confusion_matrix.png`, `BoxF1_curve.png`, `BoxPR_curve.png`), `results.csv`, dan `args.yaml`.

## Cara Pakai Singkat di Aplikasi

```python
from ultralytics import YOLO

m_coco = YOLO("CarTag_Models/weights/yolo26n_coco.pt")
m_car  = YOLO("CarTag_Models/weights/yolo26n_kendaraan_best.pt")
m_plat = YOLO("CarTag_Models/weights/yolo26n_plat_best.pt")

# 1. Deteksi & tracking bodi mobil (GPU)
tracks = m_coco.track(frame, persist=True, classes=[2], device=0)

# 2. Klasifikasi tipe mobil pada crop bodi mobil
car_pred = m_car.predict(car_crop, device=0)

# 3. Deteksi plat nomor pada crop bodi mobil
plat_pred = m_plat.predict(car_crop, device=0)
```

> **Catatan Integrasi Windows (PaddleOCR GPU + PyTorch)**:
> Di Windows, PyTorch (`ultralytics`) dan `paddlepaddle-gpu==3.2.0` membawa versi `cudnn_cnn64_9.dll` yang berbeda. Jika dijalankan di Windows dengan GPU untuk keduanya, pisahkan proses/worker PaddleOCR GPU dari proses PyTorch (lihat referensi di `scripts/7_run_video_gpu.py`) agar tidak terjadi `WinError 127`.

