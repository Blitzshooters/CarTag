<!DOCTYPE html>
<html lang="id">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <title>CarTag ID — Pengenalan Mobil Otomatis (YOLO26 + PaddleOCR GPU)</title>
    <link rel="icon" type="image/svg+xml" href="/cartag.svg">
    <style>
        :root {
            color-scheme: light;
            --bg: #f1f5f9;
            --panel: #ffffff;
            --panel-alt: #f8fafc;
            --border: #e2e8f0;
            --text: #0f172a;
            --muted: #475569;
            --accent: #059669;
            --accent-hover: #047857;
            --accent-ink: #ffffff;
            --amber: #b45309;
            --amber-bg: rgba(245, 158, 11, 0.14);
            --amber-border: rgba(217, 119, 6, 0.35);
            --danger: #dc2626;
            --info: #0284c7;
            --info-bg: rgba(2, 132, 199, 0.10);
            --plate-bg: #0f172a;
            --plate-text: #fbbf24;
            --video-bg: #f8fafc;
            --shadow: 0 1px 3px rgba(15, 23, 42, 0.06), 0 1px 2px rgba(15, 23, 42, 0.04);
        }
        [data-theme="dark"] {
            color-scheme: dark;
            --bg: #0b1120;
            --panel: #111827;
            --panel-alt: #1e293b;
            --border: #263244;
            --text: #f1f5f9;
            --muted: #94a3b8;
            --accent: #10b981;
            --accent-hover: #059669;
            --accent-ink: #052e16;
            --amber: #f59e0b;
            --amber-bg: rgba(245, 158, 11, 0.15);
            --amber-border: rgba(245, 158, 11, 0.40);
            --danger: #ef4444;
            --info: #38bdf8;
            --info-bg: rgba(56, 189, 248, 0.14);
            --plate-bg: #020617;
            --plate-text: #fbbf24;
            --video-bg: #020617;
            --shadow: 0 4px 12px rgba(2, 6, 23, 0.35);
        }
        * { box-sizing: border-box; margin: 0; padding: 0; }
        body {
            font-family: 'Segoe UI', system-ui, -apple-system, sans-serif;
            background: var(--bg);
            color: var(--text);
            min-height: 100vh;
            display: flex;
            flex-direction: column;
            transition: background-color 0.2s ease, color 0.2s ease;
        }
        button:focus-visible, input:focus-visible, select:focus-visible {
            outline: 2px solid var(--info);
            outline-offset: 2px;
        }
        header {
            background: var(--panel);
            border-bottom: 1px solid var(--border);
            padding: 12px 20px;
            display: flex;
            align-items: center;
            justify-content: space-between;
            gap: 16px;
            flex-wrap: wrap;
            box-shadow: var(--shadow);
        }
        .brand {
            display: flex;
            align-items: center;
            gap: 12px;
        }
        .brand-logo {
            width: 36px;
            height: 36px;
            border-radius: 10px;
            background: linear-gradient(135deg, var(--accent), var(--info));
            display: grid;
            place-items: center;
            font-weight: 800;
            color: #ffffff;
            font-size: 15px;
        }
        .brand h1 { font-size: 17px; font-weight: 700; letter-spacing: 0.2px; }
        .brand p { font-size: 12px; color: var(--muted); }
        .header-right { display: flex; align-items: center; gap: 10px; flex-wrap: wrap; }
        .badges { display: flex; gap: 8px; flex-wrap: wrap; }
        .badge {
            font-size: 11px;
            font-weight: 600;
            padding: 5px 10px;
            border-radius: 999px;
            background: var(--panel-alt);
            border: 1px solid var(--border);
            color: var(--muted);
        }
        .badge.ok { color: var(--accent); border-color: rgba(16, 185, 129, 0.35); background: rgba(16, 185, 129, 0.12); }
        .badge.err { color: var(--danger); border-color: rgba(239, 68, 68, 0.35); background: rgba(239, 68, 68, 0.12); }
        .theme-toggle {
            background: var(--panel-alt);
            color: var(--text);
            border: 1px solid var(--border);
            border-radius: 999px;
            padding: 6px 12px;
            font-size: 12px;
            font-weight: 600;
            cursor: pointer;
            display: inline-flex;
            align-items: center;
            gap: 6px;
            transition: border-color 0.15s ease, background-color 0.15s ease;
        }
        .theme-toggle:hover { border-color: var(--info); }

        main {
            flex: 1;
            display: grid;
            grid-template-columns: 300px 1fr 410px;
            gap: 14px;
            padding: 14px;
        }
        @media (max-width: 1200px) {
            main { grid-template-columns: 1fr; }
        }
        .panel {
            background: var(--panel);
            border: 1px solid var(--border);
            border-radius: 12px;
            padding: 16px;
            display: flex;
            flex-direction: column;
            gap: 14px;
            min-height: 0;
            box-shadow: var(--shadow);
            transition: background-color 0.2s ease, border-color 0.2s ease;
        }
        .panel-title {
            font-size: 12px;
            font-weight: 700;
            text-transform: uppercase;
            letter-spacing: 0.7px;
            color: var(--info);
            border-bottom: 1px solid var(--border);
            padding-bottom: 8px;
            display: flex;
            justify-content: space-between;
            align-items: center;
        }
        label { font-size: 12px; color: var(--muted); font-weight: 600; display: block; margin-bottom: 6px; }
        .file-box {
            border: 1.5px dashed var(--border);
            border-radius: 10px;
            padding: 12px;
            background: var(--panel-alt);
            display: flex;
            flex-direction: column;
            gap: 8px;
        }
        .file-name {
            font-size: 12px;
            color: var(--text);
            word-break: break-all;
            background: var(--panel);
            padding: 7px 10px;
            border-radius: 6px;
            border: 1px solid var(--border);
        }
        .btn {
            border: none;
            border-radius: 8px;
            padding: 9px 14px;
            font-size: 13px;
            font-weight: 600;
            cursor: pointer;
            transition: 0.15s ease;
            display: inline-flex;
            align-items: center;
            justify-content: center;
            gap: 6px;
        }
        .btn-primary { background: var(--accent); color: var(--accent-ink); }
        .btn-primary:hover:not(:disabled) { background: var(--accent-hover); color: #fff; }
        .btn-secondary { background: var(--panel-alt); color: var(--text); border: 1px solid var(--border); }
        .btn-secondary:hover:not(:disabled) { border-color: var(--info); color: var(--info); }
        .btn-amber { background: var(--amber-bg); color: var(--amber); border: 1px solid var(--amber-border); }
        .btn-amber:hover:not(:disabled) { filter: brightness(0.95); }
        .btn:disabled { opacity: 0.45; cursor: not-allowed; }

        .presets { display: grid; grid-template-columns: repeat(3, 1fr); gap: 6px; margin-bottom: 8px; }
        .preset-btn {
            padding: 6px;
            font-size: 12px;
            font-weight: 600;
            border-radius: 6px;
            background: var(--panel-alt);
            color: var(--muted);
            border: 1px solid var(--border);
            cursor: pointer;
            font-variant-numeric: tabular-nums;
        }
        .preset-btn.active { background: var(--info-bg); color: var(--info); border-color: var(--info); }
        input[type="range"] { width: 100%; accent-color: var(--accent); }

        .video-stage {
            flex: 1;
            background: var(--video-bg);
            border: 1px solid var(--border);
            border-radius: 10px;
            display: flex;
            align-items: center;
            justify-content: center;
            overflow: hidden;
            min-height: 360px;
            position: relative;
        }
        video { width: 100%; height: 100%; max-height: 540px; object-fit: contain; background: #020617; }
        .empty-video { text-align: center; color: var(--muted); font-size: 13px; padding: 24px; line-height: 1.5; }
        .meta-strip {
            display: flex;
            flex-wrap: wrap;
            gap: 12px;
            font-size: 12px;
            color: var(--muted);
            background: var(--panel-alt);
            border: 1px solid var(--border);
            padding: 8px 12px;
            border-radius: 8px;
            font-variant-numeric: tabular-nums;
        }
        .meta-strip strong { color: var(--text); }

        .metrics-grid {
            display: grid;
            grid-template-columns: repeat(3, 1fr);
            gap: 8px;
        }
        .metric-card {
            background: var(--panel-alt);
            border: 1px solid var(--border);
            border-radius: 8px;
            padding: 10px;
        }
        .metric-card .lbl { font-size: 11px; color: var(--muted); }
        .metric-card .val {
            font-size: 18px;
            font-weight: 700;
            color: var(--accent);
            margin-top: 2px;
            font-variant-numeric: tabular-nums;
        }

        .table-wrap {
            flex: 1;
            overflow: auto;
            border: 1px solid var(--border);
            border-radius: 8px;
            max-height: 300px;
        }
        table { width: 100%; border-collapse: collapse; font-size: 12px; font-variant-numeric: tabular-nums; }
        th, td { padding: 8px 10px; text-align: left; border-bottom: 1px solid var(--border); }
        th { background: var(--panel-alt); color: var(--muted); position: sticky; top: 0; font-weight: 600; }
        .pill {
            display: inline-block;
            padding: 2px 8px;
            border-radius: 999px;
            font-size: 11px;
            font-weight: 700;
            text-transform: uppercase;
            background: var(--info-bg);
            color: var(--info);
        }
        .plate {
            font-family: 'Consolas', monospace;
            font-weight: 700;
            background: var(--plate-bg);
            border: 1px solid var(--border);
            padding: 2px 7px;
            border-radius: 5px;
            color: var(--plate-text);
        }

        .history-list {
            display: flex;
            flex-direction: column;
            gap: 6px;
            max-height: 180px;
            overflow-y: auto;
        }
        .history-item {
            padding: 8px 10px;
            border-radius: 8px;
            background: var(--panel-alt);
            border: 1px solid var(--border);
            font-size: 12px;
            cursor: pointer;
            display: flex;
            justify-content: space-between;
            align-items: center;
            gap: 8px;
        }
        .history-item:hover { border-color: var(--info); }
        .history-del {
            border: none;
            background: transparent;
            color: var(--muted);
            cursor: pointer;
            padding: 2px 6px;
            border-radius: 4px;
            font-size: 13px;
            line-height: 1;
        }
        .history-del:hover { color: var(--danger); background: rgba(239, 68, 68, 0.12); }

        .reid-box {
            background: var(--panel-alt);
            border: 1px solid var(--border);
            border-radius: 8px;
            padding: 10px;
            display: flex;
            flex-direction: column;
            gap: 8px;
            font-size: 12px;
        }
        .reid-row { display: grid; grid-template-columns: minmax(0, 1fr) minmax(0, 1fr); gap: 8px; }
        .reid-thumbs { display: grid; grid-template-columns: 1fr 1fr; gap: 8px; }
        .reid-thumb-card {
            background: var(--panel);
            border: 1px solid var(--border);
            border-radius: 8px;
            padding: 6px;
            display: flex;
            flex-direction: column;
            gap: 4px;
            min-width: 0;
        }
        .reid-thumb-card img {
            width: 100%;
            height: 76px;
            object-fit: cover;
            border-radius: 6px;
            background: var(--video-bg);
            display: block;
            cursor: zoom-in;
            transition: transform 0.15s ease;
        }
        .reid-thumb-card img:hover { transform: scale(1.02); }
        .img-modal {
            position: fixed;
            inset: 0;
            background: rgba(2, 6, 23, 0.85);
            display: none;
            align-items: center;
            justify-content: center;
            z-index: 1000;
            padding: 20px;
        }
        #vehiclePickerModal { z-index: 1100; }
        #snapshotModal { z-index: 1200; }
        .img-modal.open { display: flex; }
        .img-modal-card {
            background: var(--panel);
            border: 1px solid var(--border);
            border-radius: 12px;
            padding: 14px;
            max-width: 92vw;
            max-height: 90vh;
            display: flex;
            flex-direction: column;
            gap: 10px;
        }
        .img-modal-card img.zoom-img {
            width: min(760px, 86vw);
            max-height: 76vh;
            height: auto;
            object-fit: contain;
            border-radius: 8px;
            background: #020617;
        }
        .picker-grid {
            display: grid;
            grid-template-columns: repeat(auto-fill, minmax(260px, 1fr));
            gap: 12px;
            overflow-y: auto;
            max-height: 62vh;
            padding: 4px 6px 4px 2px;
        }
        .picker-card {
            display: flex;
            align-items: center;
            gap: 12px;
            padding: 12px;
            border-radius: 10px;
            border: 1px solid var(--border);
            background: var(--panel-alt);
            cursor: pointer;
            text-align: left;
            color: var(--text);
            transition: border-color 0.15s ease, transform 0.12s ease;
        }
        .picker-card:hover { border-color: var(--info); transform: translateY(-1px); }
        .picker-card img {
            width: 76px;
            height: 56px;
            object-fit: cover;
            border-radius: 8px;
            flex-shrink: 0;
            background: var(--video-bg);
        }
        .picker-btn {
            width: 100%;
            background: var(--panel);
            color: var(--text);
            border: 1px solid var(--border);
            border-radius: 6px;
            padding: 7px 10px;
            font-size: 12px;
            text-align: left;
            cursor: pointer;
            white-space: nowrap;
            overflow: hidden;
            text-overflow: ellipsis;
        }
        .picker-btn:hover { border-color: var(--info); }
        .reid-thumb-empty {
            width: 100%;
            height: 76px;
            border-radius: 6px;
            background: var(--panel-alt);
            border: 1px dashed var(--border);
            display: grid;
            place-items: center;
            color: var(--muted);
            font-size: 11px;
        }
        select {
            background: var(--panel);
            color: var(--text);
            border: 1px solid var(--border);
            border-radius: 6px;
            padding: 7px 8px;
            font-size: 12px;
            width: 100%;
            min-width: 0;
            text-overflow: ellipsis;
        }

        footer {
            background: var(--panel);
            border-top: 1px solid var(--border);
            padding: 10px 20px;
            display: flex;
            align-items: center;
            gap: 16px;
            font-size: 12px;
            font-variant-numeric: tabular-nums;
        }
        .progress-track {
            flex: 1;
            height: 8px;
            background: var(--panel-alt);
            border: 1px solid var(--border);
            border-radius: 999px;
            overflow: hidden;
        }
        .progress-fill {
            height: 100%;
            width: 0%;
            background: linear-gradient(90deg, var(--accent), var(--info));
            transition: width 0.25s ease;
        }
    </style>
</head>
<body>
<header>
    <div class="brand">
        <img src="/cartag.svg" alt="CarTag ID" width="38" height="38" style="border-radius:10px; display:block;">
        <div>
            <h1>CarTag ID — Sistem Pengenalan Mobil Otomatis</h1>
            <p>YOLO26 (COCO + Tipe Mobil + Plat) &bull; PaddleOCR GPU 3.2.0 &bull; Tracker &amp; Re-ID Embedding</p>
        </div>
    </div>
    <div class="header-right">
        <div class="badges">
            <span id="badgeDb" class="badge">MySQL: Memeriksa...</span>
            <span id="badgeGpu" class="badge">YOLO26 GPU: Memeriksa...</span>
            <span id="badgeOcr" class="badge">PaddleOCR GPU: Memeriksa...</span>
        </div>
        <button type="button" id="themeToggle" class="theme-toggle" aria-label="Ganti tema Light atau Dark">
            <span id="themeIcon">🌙</span>
            <span id="themeLabel">Dark</span>
        </button>
    </div>
</header>

<main>
    <!-- Panel Kiri: Area Masukan -->
    <section class="panel">
        <div class="panel-title">Area Masukan</div>

        <div>
            <label>Berkas Rekaman Video (MP4 1080p 30fps)</label>
            <div class="file-box">
                <div id="fileName" class="file-name">Belum ada berkas dipilih</div>
                <input type="file" id="videoInput" accept="video/mp4,video/*" hidden>
                <button type="button" class="btn btn-secondary" id="btnPickFile">Pilih File</button>
            </div>
        </div>

        <div>
            <label>Confidence Threshold: <span id="confLabel" style="color:var(--info)">0.50</span></label>
            <div class="presets">
                <button type="button" class="preset-btn" data-conf="0.25">0.25</button>
                <button type="button" class="preset-btn active" data-conf="0.50">0.50</button>
                <button type="button" class="preset-btn" data-conf="0.75">0.75</button>
            </div>
            <input type="range" id="confSlider" min="0.10" max="0.90" step="0.05" value="0.50">
        </div>

        <div>
            <label>Deteksi Frame / Detik: <span id="detectFpsLabel" style="color:var(--accent)">30</span> / <span id="maxFpsLabel">30</span> fps</label>
            <input type="range" id="detectFpsSlider" min="1" max="30" step="1" value="30">
        </div>

        <div>
            <label>Ambang Re-ID (Cosine): <span id="reidThreshLabel" style="color:var(--info)">0.80</span></label>
            <input type="range" id="reidThreshSlider" min="0.50" max="0.95" step="0.05" value="0.80">
        </div>

        <button type="button" class="btn btn-primary" id="btnProcess" disabled>Proses Video (GPU)</button>

        <div style="display:grid; grid-template-columns:1fr 1fr; gap:8px;">
            <button type="button" class="btn btn-amber" id="btnSaveJson" disabled>Simpan JSON</button>
            <button type="button" class="btn btn-amber" id="btnSaveCsv" disabled>Simpan CSV</button>
        </div>

        <div style="margin-top:auto;">
            <label>Riwayat Pemrosesan (MySQL)</label>
            <div id="historyList" class="history-list">
                <div style="color:var(--muted); font-size:12px;">Memuat riwayat...</div>
            </div>
        </div>
    </section>

    <!-- Panel Tengah: Pratinjau Video -->
    <section class="panel">
        <div class="panel-title">
            <span>Pratinjau Video &amp; Deteksi</span>
            <span id="jobBadge" style="font-size:11px; color:var(--muted)">Idle</span>
        </div>

        <div class="video-stage">
            <video id="videoPreview" controls hidden></video>
            <div id="emptyVideo" class="empty-video">
                Pilih berkas rekaman video MP4 lalu tekan <strong>Proses Video (GPU)</strong> untuk menampilkan pratinjau kotak deteksi, tipe mobil, dan nomor polisi.
            </div>
        </div>

        <div class="meta-strip">
            <span>Resolusi: <strong id="metaRes">-</strong></span>
            <span>FPS Video: <strong id="metaFps">-</strong></span>
            <span>Durasi: <strong id="metaDur">-</strong></span>
            <span>GPU: <strong id="metaGpu">-</strong></span>
        </div>
    </section>

    <!-- Panel Kanan: Tabel CarTag ID & Kinerja Sistem -->
    <section class="panel">
        <div class="panel-title">
            <span>Tabel CarTag ID</span>
            <span style="color:var(--accent)">Terdeteksi: <strong id="totalVehicles">0</strong> Mobil</span>
        </div>

        <div class="table-wrap">
            <table>
                <thead>
                <tr>
                    <th>ID</th>
                    <th>Tipe Mobil</th>
                    <th>Nomor Polisi</th>
                    <th>Frame</th>
                </tr>
                </thead>
                <tbody id="carTagBody">
                <tr>
                    <td colspan="4" style="text-align:center; color:var(--muted); padding:20px;">
                        Belum ada data CarTag ID.
                    </td>
                </tr>
                </tbody>
            </table>
        </div>

        <div class="panel-title" style="margin-top:4px;">Kinerja Sistem</div>
        <div class="metrics-grid">
            <div class="metric-card">
                <div class="lbl">FPS Inferensi</div>
                <div class="val" id="metricFps">0.0</div>
            </div>
            <div class="metric-card">
                <div class="lbl">Latensi (ms)</div>
                <div class="val" id="metricLatency">0.0</div>
            </div>
            <div class="metric-card">
                <div class="lbl">Frame Diproses</div>
                <div class="val" id="metricFrames">0</div>
            </div>
        </div>
        <div id="stageLatencyText" style="font-size:11px; color:var(--muted);">
            Breakdown tahap: -
        </div>

        <div class="reid-box">
            <div style="font-weight:700; color:var(--info);">Pencocokan Re-ID Embedding</div>
            <div style="display:grid; grid-template-columns:56px 1fr; gap:8px; align-items:center;">
                <div id="reidTargetThumbWrap" class="reid-thumb-card" style="padding:3px;">
                    <div id="reidTargetThumb" class="reid-thumb-empty" style="height:46px; font-size:10px;">Target</div>
                </div>
                <button type="button" id="btnPickReidTarget" class="picker-btn">Pilih Mobil Target (Video Ini)...</button>
            </div>
            <div style="display:grid; grid-template-columns:1fr 1fr; gap:6px; font-size:11px;">
                <label style="display:flex; align-items:center; gap:6px; padding:6px 8px; border-radius:8px; border:1px solid var(--border); background:var(--panel-alt); cursor:pointer;">
                    <input type="radio" name="localReidScope" value="current" checked> Video Ini Saja
                </label>
                <label style="display:flex; align-items:center; gap:6px; padding:6px 8px; border-radius:8px; border:1px solid var(--border); background:var(--panel-alt); cursor:pointer;">
                    <input type="radio" name="localReidScope" value="history"> Seluruh Riwayat
                </label>
            </div>
            <div style="display:flex; flex-direction:column; gap:4px; font-size:11px;">
                <div style="display:flex; justify-content:space-between;">
                    <span style="color:var(--muted);">Top Kendaraan Ditampilkan:</span>
                    <strong id="localTopKVal" style="color:var(--accent);">10</strong>
                </div>
                <input type="range" id="localTopK" min="1" max="50" step="1" value="10" style="width:100%;">
                <div style="display:flex; justify-content:space-between;">
                    <span style="color:var(--muted);">Minimal Cosine Similarity:</span>
                    <strong id="localMinCosVal" style="color:var(--accent);">0.00</strong>
                </div>
                <input type="range" id="localMinCos" min="0" max="0.95" step="0.05" value="0.00" style="width:100%;">
            </div>
            <button type="button" class="btn btn-secondary" id="btnMatchReid" style="width:100%; padding:8px 12px;">Cocokkan Kemiripan</button>
            <button type="button" class="btn btn-amber" id="btnOpenGlobalReid" style="width:100%; padding:7px 12px;">Cari Kemiripan Lintas Riwayat</button>
            <div id="reidResult" style="color:var(--muted); max-height:220px; overflow-y:auto; display:flex; flex-direction:column; gap:6px;">Pilih 1 mobil target dari video ini untuk dibandingkan.</div>
        </div>
    </section>
</main>

<footer>
    <span id="statusText" style="min-width:260px; font-weight:600;">Status: Siap menerima rekaman video</span>
    <div class="progress-track">
        <div id="progressFill" class="progress-fill"></div>
    </div>
    <span id="progressPct" style="min-width:42px; text-align:right; color:var(--muted);">0%</span>
</footer>

<div id="globalReidModal" class="img-modal" role="dialog" aria-modal="true">
    <div class="img-modal-card" style="width:min(760px, 95vw); max-height:88vh; overflow:hidden;">
        <div style="display:flex; justify-content:space-between; align-items:center; gap:12px; border-bottom:1px solid var(--border); padding-bottom:8px;">
            <strong style="font-size:14px; color:var(--info);">Pencarian Kemiripan Re-ID Lintas Semua Riwayat</strong>
            <button type="button" id="globalReidClose" class="btn btn-secondary" style="padding:4px 10px;">Tutup</button>
        </div>
        <div style="display:grid; grid-template-columns:1fr auto; gap:10px; align-items:center;">
            <button type="button" id="btnPickGlobalTarget" class="picker-btn" style="padding:10px 12px; font-weight:600;">Pilih Kendaraan Target (dengan Thumbnail)...</button>
            <img id="globalTargetThumb" src="" alt="Target" style="width:92px; height:64px; object-fit:cover; border-radius:8px; border:1px solid var(--border); background:var(--video-bg); display:none; cursor:zoom-in;">
        </div>
        <div style="display:grid; grid-template-columns:1fr 1fr auto; gap:8px; align-items:end;">
            <div>
                <label style="margin-bottom:4px;">Top Kendaraan (1–100)</label>
                <input type="number" id="globalTopK" min="1" max="100" value="10" style="width:100%; background:var(--panel-alt); color:var(--text); border:1px solid var(--border); border-radius:6px; padding:7px 9px; font-size:12px;">
            </div>
            <div>
                <label style="margin-bottom:4px;">Min. Cosine (-1.00 – 1.00)</label>
                <input type="number" id="globalMinCos" min="-1" max="1" step="0.05" value="0.50" style="width:100%; background:var(--panel-alt); color:var(--text); border:1px solid var(--border); border-radius:6px; padding:7px 9px; font-size:12px;">
            </div>
            <button type="button" id="btnRunGlobalReid" class="btn btn-primary" style="padding:8px 16px;">Cari Mirip</button>
        </div>
        <div id="globalReidMeta" style="font-size:12px; color:var(--muted);">Pilih kendaraan target lalu klik Cari Mirip.</div>
        <div id="globalReidResults" style="flex:1; overflow-y:auto; display:flex; flex-direction:column; gap:8px; max-height:46vh; padding-right:4px;"></div>
    </div>
</div>

<div id="vehiclePickerModal" class="img-modal" role="dialog" aria-modal="true">
    <div class="img-modal-card" style="width:min(860px, 95vw); max-height:86vh; overflow:hidden; padding:20px; gap:14px;">
        <div style="display:flex; justify-content:space-between; align-items:center; gap:12px; border-bottom:1px solid var(--border); padding-bottom:10px;">
            <strong id="vehiclePickerTitle" style="font-size:15px; color:var(--info);">Pilih Kendaraan</strong>
            <button type="button" id="vehiclePickerClose" class="btn btn-secondary" style="padding:5px 12px;">Tutup</button>
        </div>
        <input type="search" id="vehiclePickerSearch" placeholder="Cari CT-xxxx, nopol, tipe mobil, atau nama video..." style="background:var(--panel-alt); color:var(--text); border:1px solid var(--border); border-radius:8px; padding:10px 12px; font-size:13px;">
        <div id="vehiclePickerGrid" class="picker-grid"></div>
    </div>
</div>

<div id="snapshotModal" class="img-modal" role="dialog" aria-modal="true">
    <div class="img-modal-card">
        <div style="display:flex; justify-content:space-between; align-items:center; gap:12px;">
            <strong id="snapshotModalTitle" style="font-size:13px;">Pratinjau Kendaraan</strong>
            <button type="button" id="snapshotModalClose" class="btn btn-secondary" style="padding:4px 10px;">Tutup</button>
        </div>
        <img id="snapshotModalImg" class="zoom-img" src="" alt="Potongan Kendaraan">
    </div>
</div>

<script>
    const rootEl = document.documentElement;
    function applyTheme(theme) {
        if (theme === 'dark') {
            rootEl.setAttribute('data-theme', 'dark');
            document.getElementById('themeIcon').textContent = '☀️';
            document.getElementById('themeLabel').textContent = 'Light';
        } else {
            rootEl.removeAttribute('data-theme');
            document.getElementById('themeIcon').textContent = '🌙';
            document.getElementById('themeLabel').textContent = 'Dark';
        }
        localStorage.setItem('cartag_theme', theme);
    }

    const savedTheme = localStorage.getItem('cartag_theme')
        || (window.matchMedia('(prefers-color-scheme: dark)').matches ? 'dark' : 'light');
    applyTheme(savedTheme);

    document.getElementById('themeToggle').addEventListener('click', () => {
        const next = rootEl.getAttribute('data-theme') === 'dark' ? 'light' : 'dark';
        applyTheme(next);
    });

    const state = {
        selectedFile: null,
        confidence: 0.50,
        maxVideoFps: 30,
        detectFps: 30,
        reidThreshold: 0.80,
        currentJob: null,
        allHistoryJobs: [],
        reidTargetId: null,
        globalTargetId: null,
        pickerSource: [],
        pickerOnSelect: null,
        pollTimer: null,
    };

    const el = (id) => document.getElementById(id);

    async function checkHealth() {
        try {
            const res = await fetch('/api/v1/health');
            const data = await res.json();
            const dbOk = data.database === 'mysql_connected';
            el('badgeDb').textContent = dbOk ? 'MySQL: Terhubung' : 'MySQL: Error';
            el('badgeDb').className = 'badge ' + (dbOk ? 'ok' : 'err');

            const ai = data.ai_service || {};
            if (ai.status === 'initializing') {
                el('badgeGpu').textContent = 'YOLO26 GPU: Memuat model...';
                el('badgeGpu').className = 'badge';
                el('badgeOcr').textContent = 'PaddleOCR GPU: Memuat...';
                el('badgeOcr').className = 'badge';
                setTimeout(checkHealth, 3000);
                return;
            }
            const gpuOk = ai.status === 'ok';
            el('badgeGpu').textContent = gpuOk ? `YOLO26 GPU: ${ai.gpu_name || 'CUDA'}` : 'YOLO26 GPU: Offline';
            el('badgeGpu').className = 'badge ' + (gpuOk ? 'ok' : 'err');

            const ocrOk = gpuOk && ai.ocr_ok;
            el('badgeOcr').textContent = ocrOk ? `PaddleOCR GPU: ${ai.ocr_device}` : 'PaddleOCR GPU: Offline';
            el('badgeOcr').className = 'badge ' + (ocrOk ? 'ok' : 'err');
        } catch {
            el('badgeDb').textContent = 'Backend: Offline';
            el('badgeDb').className = 'badge err';
        }
    }

    async function loadHistory() {
        try {
            const res = await fetch('/api/v1/jobs');
            const data = await res.json();
            state.allHistoryJobs = data.jobs || [];
            const list = el('historyList');
            if (!data.jobs || data.jobs.length === 0) {
                list.innerHTML = '<div style="color:var(--muted); font-size:12px;">Belum ada riwayat.</div>';
                return;
            }
            list.innerHTML = '';
            data.jobs.forEach((job) => {
                const div = document.createElement('div');
                div.className = 'history-item';
                div.innerHTML = `
                    <span style="overflow:hidden; text-overflow:ellipsis; white-space:nowrap; flex:1; min-width:0;">
                        #${job.id} ${job.original_filename}
                    </span>
                    <span style="color:${job.status === 'completed' ? 'var(--accent)' : (job.status === 'failed' ? 'var(--danger)' : 'var(--amber)')}; font-weight:700; white-space:nowrap;">
                        ${job.total_vehicles} mbl
                    </span>
                    <button type="button" class="history-del" title="Hapus riwayat" aria-label="Hapus riwayat">&times;</button>
                `;
                div.onclick = (e) => {
                    if (e.target.closest('.history-del')) return;
                    renderJob(job);
                };
                div.querySelector('.history-del').onclick = async (e) => {
                    e.stopPropagation();
                    if (!confirm(`Hapus riwayat #${job.id} (${job.original_filename})?`)) return;
                    await fetch(`/api/v1/jobs/${job.id}`, { method: 'DELETE' });
                    if (state.currentJob && state.currentJob.id === job.id) {
                        state.currentJob = null;
                        el('videoPreview').hidden = true;
                        el('videoPreview').src = '';
                        el('videoPreview').dataset.src = '';
                        el('emptyVideo').hidden = false;
                        el('carTagBody').innerHTML = '<tr><td colspan="4" style="text-align:center; color:var(--muted); padding:20px;">Belum ada data CarTag ID.</td></tr>';
                        el('totalVehicles').textContent = '0';
                        el('btnSaveJson').disabled = true;
                        el('btnSaveCsv').disabled = true;
                    }
                    loadHistory();
                };
                list.appendChild(div);
            });
        } catch (e) {
            console.error(e);
        }
    }

    function setConfidence(val) {
        state.confidence = parseFloat(val);
        el('confLabel').textContent = state.confidence.toFixed(2);
        el('confSlider').value = state.confidence;
        document.querySelectorAll('.preset-btn').forEach((b) => {
            b.classList.toggle('active', Math.abs(parseFloat(b.dataset.conf) - state.confidence) < 0.01);
        });
    }

    document.querySelectorAll('.preset-btn').forEach((btn) => {
        btn.addEventListener('click', () => setConfidence(btn.dataset.conf));
    });
    el('confSlider').addEventListener('input', (e) => setConfidence(e.target.value));

    el('detectFpsSlider').addEventListener('input', (e) => {
        state.detectFps = parseInt(e.target.value, 10) || 1;
        el('detectFpsLabel').textContent = state.detectFps;
    });
    el('reidThreshSlider').addEventListener('input', (e) => {
        state.reidThreshold = parseFloat(e.target.value) || 0.80;
        el('reidThreshLabel').textContent = state.reidThreshold.toFixed(2);
    });

    function probeVideoFps(file) {
        const probeVid = document.createElement('video');
        probeVid.muted = true;
        probeVid.playsInline = true;
        const objUrl = URL.createObjectURL(file);
        probeVid.src = objUrl;

        const applyMaxFps = (fpsVal) => {
            const clamped = Math.max(1, Math.min(120, Math.round(fpsVal)));
            state.maxVideoFps = clamped;
            state.detectFps = clamped;
            el('detectFpsSlider').max = clamped;
            el('detectFpsSlider').value = clamped;
            el('detectFpsLabel').textContent = clamped;
            el('maxFpsLabel').textContent = clamped;
            URL.revokeObjectURL(objUrl);
        };

        if ('requestVideoFrameCallback' in probeVid) {
            let count = 0;
            let firstMediaTime = null;
            const onFrame = (_now, meta) => {
                if (firstMediaTime === null) {
                    firstMediaTime = meta.mediaTime;
                }
                count += 1;
                const elapsed = meta.mediaTime - firstMediaTime;
                if (count >= 6 && elapsed > 0.05) {
                    probeVid.pause();
                    applyMaxFps((count - 1) / elapsed);
                    return;
                }
                if (count < 15) {
                    probeVid.requestVideoFrameCallback(onFrame);
                } else {
                    probeVid.pause();
                    applyMaxFps(30);
                }
            };
            probeVid.onloadeddata = () => {
                probeVid.requestVideoFrameCallback(onFrame);
                probeVid.play().catch(() => applyMaxFps(30));
            };
            probeVid.onerror = () => applyMaxFps(30);
        } else {
            applyMaxFps(30);
        }
    }

    el('btnPickFile').addEventListener('click', () => el('videoInput').click());
    el('videoInput').addEventListener('change', (e) => {
        const file = e.target.files[0];
        if (!file) return;
        state.selectedFile = file;
        el('fileName').textContent = `${file.name} (${(file.size / (1024 * 1024)).toFixed(2)} MB)`;
        el('btnProcess').disabled = false;
        el('statusText').textContent = 'Status: Berkas siap diproses';
        probeVideoFps(file);
    });

    function uploadJobWithProgress(formData, onProgress, onUploaded) {
        return new Promise((resolve, reject) => {
            const xhr = new XMLHttpRequest();
            xhr.open('POST', '/api/v1/jobs', true);
            xhr.setRequestHeader('Accept', 'application/json');
            xhr.upload.onprogress = (e) => {
                if (e.lengthComputable && e.total > 0) {
                    onProgress(e.loaded, e.total);
                    if (e.loaded >= e.total && onUploaded) {
                        onUploaded();
                    }
                }
            };
            xhr.upload.onload = () => {
                if (onUploaded) onUploaded();
            };
            xhr.onload = () => {
                let data = {};
                try {
                    data = JSON.parse(xhr.responseText || '{}');
                } catch (_) {}
                if (xhr.status >= 200 && xhr.status < 300) {
                    resolve(data);
                } else {
                    reject(new Error(data.message || `Gagal memproses video (HTTP ${xhr.status})`));
                }
            };
            xhr.onerror = () => reject(new Error('Koneksi ke server terputus saat mengunggah video.'));
            xhr.ontimeout = () => reject(new Error('Waktu unggah habis (timeout).'));
            xhr.send(formData);
        });
    }

    el('btnProcess').addEventListener('click', async () => {
        if (!state.selectedFile) return;
        const preview = el('videoPreview');
        if (preview && !preview.paused) preview.pause();

        el('btnProcess').disabled = true;
        el('statusText').textContent = 'Status: Mengunggah video ke server... 0%';
        el('progressFill').style.width = '2%';
        el('progressPct').textContent = '2%';

        const form = new FormData();
        form.append('video', state.selectedFile);
        form.append('confidence_threshold', state.confidence.toFixed(2));
        form.append('detect_fps', String(state.detectFps));
        form.append('reid_threshold', state.reidThreshold.toFixed(2));

        try {
            const data = await uploadJobWithProgress(
                form,
                (loaded, total) => {
                    const pct = Math.min(95, Math.max(2, Math.round((loaded / total) * 95)));
                    const loadedMb = (loaded / (1024 * 1024)).toFixed(1);
                    const totalMb = (total / (1024 * 1024)).toFixed(1);
                    el('progressFill').style.width = `${pct}%`;
                    el('progressPct').textContent = `${pct}%`;
                    el('statusText').textContent = `Status: Mengunggah video ke server... ${pct}% (${loadedMb} / ${totalMb} MB)`;
                },
                () => {
                    el('progressFill').style.width = '98%';
                    el('progressPct').textContent = '98%';
                    el('statusText').textContent = 'Status: Berkas terkirim, menyiapkan pemrosesan GPU...';
                }
            );
            renderJob(data.job);
            startPolling(data.job.id);
        } catch (err) {
            el('statusText').textContent = 'Error: ' + err.message;
            el('btnProcess').disabled = false;
        }
    });

    function startPolling(jobId) {
        if (state.pollTimer) clearInterval(state.pollTimer);
        state.pollTimer = setInterval(async () => {
            try {
                const res = await fetch(`/api/v1/jobs/${jobId}`);
                const data = await res.json();
                renderJob(data.job);
                if (data.job.status === 'completed' || data.job.status === 'failed') {
                    clearInterval(state.pollTimer);
                    state.pollTimer = null;
                    el('btnProcess').disabled = !state.selectedFile;
                    loadHistory();
                }
            } catch (e) {
                console.error(e);
            }
        }, 1200);
    }

    function renderJob(job) {
        state.currentJob = job;
        el('jobBadge').textContent = `Job #${job.id} (${job.status.toUpperCase()})`;
        el('metaRes').textContent = job.resolution || '-';
        el('metaFps').textContent = job.fps_input ? `${job.fps_input} fps` : '-';
        el('metaDur').textContent = job.duration_seconds ? `${job.duration_seconds} dtk` : '-';
        el('metaGpu').textContent = job.gpu_device || '-';

        el('metricFps').textContent = (job.fps_processing || 0).toFixed(1);
        el('metricLatency').textContent = (job.avg_latency_ms || 0).toFixed(1);
        el('metricFrames').textContent = job.processed_frames || 0;
        el('totalVehicles').textContent = job.total_vehicles || 0;

        if (job.stage_latencies) {
            const s = job.stage_latencies;
            el('stageLatencyText').textContent =
                `Deteksi: ${s.deteksi_mobil_ms ?? 0}ms | Klasifikasi: ${s.klasifikasi_ms ?? 0}ms | Re-ID: ${s.reid_ms ?? 0}ms | Plat+OCR: ${s.deteksi_ocr_plat_ms ?? 0}ms`;
        }

        const pct = job.total_frames > 0
            ? Math.min(100, Math.round((job.processed_frames / job.total_frames) * 100))
            : (job.status === 'completed' ? 100 : 10);
        el('progressFill').style.width = `${pct}%`;
        el('progressPct').textContent = `${pct}%`;

        if (job.status === 'processing') {
            el('statusText').textContent = `Status: Memproses frame ${job.processed_frames}/${job.total_frames || '?'} pada GPU...`;
        } else if (job.status === 'completed') {
            el('statusText').textContent = `Status: Selesai — ${job.total_vehicles} mobil teridentifikasi.`;
            el('btnSaveJson').disabled = false;
            el('btnSaveCsv').disabled = false;
            if (job.video_url) {
                const sameOriginUrl = `/api/v1/jobs/${job.id}/video`;
                if (el('videoPreview').dataset.src !== sameOriginUrl) {
                    el('videoPreview').src = sameOriginUrl;
                    el('videoPreview').dataset.src = sameOriginUrl;
                    el('videoPreview').load();
                }
                el('videoPreview').hidden = false;
                el('emptyVideo').hidden = true;
            }
        } else if (job.status === 'failed') {
            el('statusText').textContent = `Status Gagal: ${job.error_message || 'Terjadi kesalahan'}`;
        }

        const tbody = el('carTagBody');
        const tags = job.car_tags || [];
        if (tags.length === 0) {
            tbody.innerHTML = '<tr><td colspan="4" style="text-align:center; color:var(--muted); padding:20px;">Belum ada mobil terdeteksi.</td></tr>';
            state.reidTargetId = null;
        } else {
            tbody.innerHTML = '';
            tags.forEach((t) => {
                const tr = document.createElement('tr');
                tr.innerHTML = `
                    <td><strong>${t.cartag_code}</strong><br><span style="color:var(--muted);font-size:11px;">${t.track_id}</span></td>
                    <td><span class="pill">${t.vehicle_type}</span><br><span style="color:var(--muted);font-size:11px;">${(t.vehicle_type_confidence * 100).toFixed(1)}%</span></td>
                    <td><span class="plate">${t.plate_number}</span><br><span style="color:var(--muted);font-size:11px;">${(t.plate_confidence * 100).toFixed(1)}%</span></td>
                    <td style="color:var(--muted);">${t.first_frame}-${t.last_frame}</td>
                `;
                tbody.appendChild(tr);
            });
            if (!tags.some((t) => String(t.id) === String(state.reidTargetId))) state.reidTargetId = tags[0].id;
        }
        updateReidPreviews();
    }

    function cosineSim(a, b) {
        if (!Array.isArray(a) || !Array.isArray(b) || a.length === 0 || a.length !== b.length) return 0;
        let dot = 0, na = 0, nb = 0;
        for (let i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            na += a[i] * a[i];
            nb += b[i] * b[i];
        }
        const denom = Math.sqrt(na) * Math.sqrt(nb);
        return denom > 1e-8 ? dot / denom : 0;
    }

    function updateReidPreviews() {
        const tags = (state.currentJob && state.currentJob.car_tags) ? state.currentJob.car_tags : [];
        const tag = tags.find((t) => String(t.id) === String(state.reidTargetId));
        const btn = el('btnPickReidTarget');
        const container = el('reidTargetThumb');
        if (!tag) {
            btn.textContent = 'Pilih Mobil Target...';
            container.outerHTML = '<div id="reidTargetThumb" class="reid-thumb-empty" style="height:46px; font-size:10px;">Target</div>';
            el('reidResult').innerHTML = 'Pilih 1 mobil target untuk melihat peringkat kemiripan di video ini.';
            return;
        }
        btn.textContent = `${tag.cartag_code} • ${tag.vehicle_type.toUpperCase()} • ${tag.plate_number}`;
        if (tag.snapshot_url) {
            container.outerHTML = `<img id="reidTargetThumb" src="${tag.snapshot_url}" alt="${tag.cartag_code}" title="Klik untuk perbesar" style="height:46px;">`;
            el('reidTargetThumb').addEventListener('click', () => openSnapshotModal(tag));
        } else {
            container.outerHTML = '<div id="reidTargetThumb" class="reid-thumb-empty" style="height:46px; font-size:10px;">No Img</div>';
        }
    }

    function openVehiclePicker(title, sourceList, onSelect) {
        state.pickerSource = sourceList || [];
        state.pickerOnSelect = onSelect;
        el('vehiclePickerTitle').textContent = title;
        el('vehiclePickerSearch').value = '';
        renderVehiclePickerGrid();
        el('vehiclePickerModal').classList.add('open');
        el('vehiclePickerSearch').focus();
    }

    function renderVehiclePickerGrid() {
        const q = el('vehiclePickerSearch').value.trim().toLowerCase();
        const grid = el('vehiclePickerGrid');
        const filtered = state.pickerSource.filter((t) =>
            !q ||
            t.cartag_code.toLowerCase().includes(q) ||
            t.plate_number.toLowerCase().includes(q) ||
            t.vehicle_type.toLowerCase().includes(q) ||
            (t.track_id || '').toLowerCase().includes(q) ||
            (t.job_filename || '').toLowerCase().includes(q)
        );
        if (filtered.length === 0) {
            grid.innerHTML = '<div style="color:var(--muted); font-size:12px; padding:12px;">Tidak ada kendaraan cocok.</div>';
            return;
        }
        grid.innerHTML = '';
        filtered.forEach((t) => {
            const btn = document.createElement('button');
            btn.type = 'button';
            btn.className = 'picker-card';
            const imgHtml = t.snapshot_url
                ? `<img src="${t.snapshot_url}" alt="${t.cartag_code}">`
                : `<div style="width:76px; height:56px; border-radius:8px; border:1px dashed var(--border); display:grid; place-items:center; font-size:10px; color:var(--muted); flex-shrink:0;">No Img</div>`;
            const jobLine = t.job_filename ? `<div style="font-size:11px; color:var(--muted); white-space:nowrap; overflow:hidden; text-overflow:ellipsis;">Riwayat #${t.job_id}: ${t.job_filename}</div>` : '';
            btn.innerHTML = `
                ${imgHtml}
                <div style="min-width:0; flex:1; display:flex; flex-direction:column; gap:4px;">
                    <div style="font-weight:700; font-size:13px;">${t.cartag_code} <span style="color:var(--muted); font-weight:500;">(${t.track_id})</span></div>
                    <div style="font-size:11px; color:var(--info); display:flex; align-items:center; gap:6px; flex-wrap:wrap;"><span>${t.vehicle_type.toUpperCase()}</span><span class="plate">${t.plate_number}</span></div>
                    ${jobLine}
                </div>
            `;
            btn.onclick = () => {
                el('vehiclePickerModal').classList.remove('open');
                if (state.pickerOnSelect) state.pickerOnSelect(t);
            };
            grid.appendChild(btn);
        });
    }

    el('vehiclePickerSearch').addEventListener('input', renderVehiclePickerGrid);
    el('vehiclePickerClose').addEventListener('click', () => el('vehiclePickerModal').classList.remove('open'));
    el('vehiclePickerModal').addEventListener('click', (e) => {
        if (e.target.id === 'vehiclePickerModal') el('vehiclePickerModal').classList.remove('open');
    });

    el('btnPickReidTarget').addEventListener('click', () => {
        const tags = (state.currentJob && state.currentJob.car_tags) ? state.currentJob.car_tags : [];
        openVehiclePicker('Pilih Mobil Target (Video Aktif)', tags, (chosen) => {
            state.reidTargetId = chosen.id;
            updateReidPreviews();
        });
    });

    function openSnapshotModal(tag) {
        el('snapshotModalTitle').textContent = `${tag.cartag_code} (${tag.track_id}) • ${tag.vehicle_type.toUpperCase()} • ${tag.plate_number}`;
        el('snapshotModalImg').src = tag.snapshot_url;
        el('snapshotModal').classList.add('open');
    }

    el('snapshotModalClose').addEventListener('click', () => el('snapshotModal').classList.remove('open'));
    el('snapshotModal').addEventListener('click', (e) => {
        if (e.target.id === 'snapshotModal') el('snapshotModal').classList.remove('open');
    });
    document.addEventListener('keydown', (e) => {
        if (e.key === 'Escape') {
            el('snapshotModal').classList.remove('open');
            el('vehiclePickerModal').classList.remove('open');
            el('globalReidModal').classList.remove('open');
        }
    });

    function getAllHistoryTags() {
        const rows = [];
        (state.allHistoryJobs || []).forEach((job) => {
            (job.car_tags || []).forEach((t) => {
                rows.push({ ...t, job_id: job.id, job_filename: job.original_filename });
            });
        });
        return rows;
    }

    function updateGlobalTargetDisplay() {
        const allTags = getAllHistoryTags();
        if (!allTags.some((t) => String(t.id) === String(state.globalTargetId))) {
            state.globalTargetId = allTags[0]?.id || null;
        }
        const chosen = allTags.find((t) => String(t.id) === String(state.globalTargetId));
        const btn = el('btnPickGlobalTarget');
        const img = el('globalTargetThumb');
        if (chosen) {
            btn.textContent = `#${chosen.job_id} ${chosen.job_filename} | ${chosen.cartag_code} • ${chosen.vehicle_type.toUpperCase()} • ${chosen.plate_number}`;
            if (chosen.snapshot_url) {
                img.src = chosen.snapshot_url;
                img.style.display = 'block';
                img.onclick = () => openSnapshotModal(chosen);
            } else {
                img.style.display = 'none';
            }
        } else {
            btn.textContent = 'Belum ada kendaraan di riwayat...';
            img.style.display = 'none';
        }
    }

    el('btnPickGlobalTarget').addEventListener('click', () => {
        const allTags = getAllHistoryTags();
        openVehiclePicker('Pilih Kendaraan Target Lintas Riwayat', allTags, (chosen) => {
            state.globalTargetId = chosen.id;
            updateGlobalTargetDisplay();
        });
    });

    el('btnOpenGlobalReid').addEventListener('click', async () => {
        await loadHistory();
        updateGlobalTargetDisplay();
        el('globalReidModal').classList.add('open');
    });
    el('globalReidClose').addEventListener('click', () => el('globalReidModal').classList.remove('open'));
    el('globalReidModal').addEventListener('click', (e) => {
        if (e.target.id === 'globalReidModal') el('globalReidModal').classList.remove('open');
    });

    el('btnRunGlobalReid').addEventListener('click', async () => {
        const targetId = parseInt(state.globalTargetId, 10);
        if (!targetId) return;
        const topK = Math.max(1, Math.min(100, parseInt(el('globalTopK').value, 10) || 10));
        const minCos = Math.max(-1, Math.min(1, parseFloat(el('globalMinCos').value) || 0));

        el('globalReidMeta').textContent = 'Mencari kemiripan across seluruh riwayat...';
        const res = await fetch('/api/v1/cartags/search-similar', {
            method: 'POST',
            headers: { 'Content-Type': 'application/json', 'Accept': 'application/json' },
            body: JSON.stringify({ car_tag_id: targetId, top_k: topK, min_cosine: minCos }),
        });
        const data = await res.json();
        const matches = data.matches || [];
        el('globalReidMeta').textContent = `Ditemukan ${matches.length} kendaraan cocok (Top ${data.top_k}, Min Cosine ${data.min_cosine}).`;
        const box = el('globalReidResults');
        if (matches.length === 0) {
            box.innerHTML = '<div style="color:var(--muted); font-size:12px; padding:12px;">Tidak ada kendaraan di riwayat yang memenuhi batas minimal cosine.</div>';
            return;
        }
        box.innerHTML = '';
        matches.forEach((m, idx) => {
            const row = document.createElement('div');
            row.style.cssText = 'display:grid; grid-template-columns:68px 1fr auto; gap:10px; align-items:center; padding:8px; border:1px solid var(--border); border-radius:8px; background:var(--panel-alt);';
            const imgHtml = m.snapshot_url
                ? `<img src="${m.snapshot_url}" alt="${m.cartag_code}" style="width:68px; height:52px; object-fit:cover; border-radius:6px; cursor:zoom-in;">`
                : `<div style="width:68px; height:52px; border-radius:6px; border:1px dashed var(--border); display:grid; place-items:center; font-size:10px; color:var(--muted);">No Img</div>`;
            row.innerHTML = `
                ${imgHtml}
                <div style="min-width:0;">
                    <div style="font-weight:700; font-size:12px;">#${idx + 1} ${m.cartag_code} (${m.track_id}) &bull; <span class="pill">${m.vehicle_type}</span> <span class="plate">${m.plate_number}</span></div>
                    <div style="font-size:11px; color:var(--muted); white-space:nowrap; overflow:hidden; text-overflow:ellipsis; margin-top:3px;">Riwayat #${m.video_job_id}: ${m.job_filename}</div>
                </div>
                <div style="text-align:right;">
                    <div style="font-weight:700; font-size:14px; color:${m.is_same_vehicle ? 'var(--accent)' : 'var(--amber)'};">${m.cosine_similarity.toFixed(4)}</div>
                    <div style="font-size:10px; color:var(--muted);">${m.is_same_vehicle ? 'Mobil Sama' : 'Mirip'}</div>
                </div>
            `;
            if (m.snapshot_url) {
                row.querySelector('img').onclick = () => openSnapshotModal(m);
            }
            box.appendChild(row);
        });
    });

    el('btnSaveJson').addEventListener('click', () => {
        if (state.currentJob) window.open(state.currentJob.export_json_url, '_blank');
    });
    el('btnSaveCsv').addEventListener('click', () => {
        if (state.currentJob) window.open(state.currentJob.export_csv_url, '_blank');
    });

    el('localTopK').addEventListener('input', (e) => {
        el('localTopKVal').textContent = e.target.value;
    });
    el('localMinCos').addEventListener('input', (e) => {
        el('localMinCosVal').textContent = parseFloat(e.target.value).toFixed(2);
    });

    el('btnMatchReid').addEventListener('click', async () => {
        const tags = (state.currentJob && state.currentJob.car_tags) ? state.currentJob.car_tags : [];
        const target = tags.find((t) => String(t.id) === String(state.reidTargetId));
        const box = el('reidResult');
        if (!target) return;
        const scope = document.querySelector('input[name="localReidScope"]:checked')?.value || 'current';
        const topK = parseInt(el('localTopK').value, 10) || 10;
        const minCos = parseFloat(el('localMinCos').value) || 0;
        const thresh = Number(state.reidThreshold || 0.80);

        let pool = [];
        if (scope === 'history') {
            if (!state.allHistoryJobs || state.allHistoryJobs.length === 0) {
                await loadHistory();
            }
            pool = getAllHistoryTags()
                .filter((t) => String(t.id) !== String(target.id))
                .map((t) => ({ tag: t, src: `Riwayat #${t.job_id}: ${t.job_filename}` }));
        } else {
            pool = tags
                .filter((t) => String(t.id) !== String(target.id))
                .map((t) => ({ tag: t, src: null }));
        }

        const ranked = pool
            .map(({ tag, src }) => ({ tag, src, sim: cosineSim(target.reid_embedding, tag.reid_embedding) }))
            .filter((m) => m.sim >= minCos)
            .sort((x, y) => y.sim - x.sim)
            .slice(0, topK);

        if (ranked.length === 0) {
            box.innerHTML = '<div style="font-size:12px; color:var(--muted);">Tidak ada kendaraan pembanding yang memenuhi batas minimal cosine.</div>';
            return;
        }
        box.innerHTML = '';
        ranked.forEach((m, idx) => {
            const isSame = m.sim >= thresh;
            const row = document.createElement('div');
            row.style.cssText = 'display:grid; grid-template-columns:52px 1fr auto; gap:8px; align-items:center; padding:6px; border:1px solid var(--border); border-radius:8px; background:var(--panel-alt);';
            const imgHtml = m.tag.snapshot_url
                ? `<img src="${m.tag.snapshot_url}" alt="${m.tag.cartag_code}" style="width:52px; height:40px; object-fit:cover; border-radius:6px; cursor:zoom-in;">`
                : `<div style="width:52px; height:40px; border-radius:6px; border:1px dashed var(--border); display:grid; place-items:center; font-size:9px; color:var(--muted);">No Img</div>`;
            const srcHtml = m.src
                ? `<div style="font-size:9px; color:var(--info); white-space:nowrap; overflow:hidden; text-overflow:ellipsis;">${m.src}</div>`
                : '';
            row.innerHTML = `
                ${imgHtml}
                <div style="min-width:0;">
                    <div style="font-weight:700; font-size:11px;">#${idx + 1} ${m.tag.cartag_code} (${m.tag.track_id})</div>
                    <div style="font-size:10px; color:var(--muted); white-space:nowrap; overflow:hidden; text-overflow:ellipsis;">${m.tag.vehicle_type.toUpperCase()} &bull; ${m.tag.plate_number}</div>
                    ${srcHtml}
                </div>
                <div style="text-align:right;">
                    <div style="font-weight:700; font-size:12px; color:${isSame ? 'var(--accent)' : 'var(--amber)'};">${m.sim.toFixed(4)}</div>
                    <div style="font-size:10px; color:var(--muted);">${isSame ? 'Mobil Sama' : 'Mobil Berbeda'}</div>
                </div>
            `;
            if (m.tag.snapshot_url) {
                row.querySelector('img').onclick = () => openSnapshotModal(m.tag);
            }
            box.appendChild(row);
        });
    });

    checkHealth();
    loadHistory();
</script>
</body>
</html>

