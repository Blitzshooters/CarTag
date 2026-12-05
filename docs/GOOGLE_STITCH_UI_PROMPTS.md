# Google Stitch UI Design Prompts — CarTag ID

Dokumen ini berisi kumpulan prompt lengkap dan siap pakai (*copy-paste ready*) untuk menghasilkan desain **UI Web** dan **UI Android (Material 3 / Jetpack Compose)** aplikasi **CarTag ID** di **Google Stitch**, selaras dengan rancangan sistem pada proposal skripsi (Bab III, Gambar 3.6) serta fitur produksi aktual (YOLO26 GPU, PaddleOCR GPU 3.2.0, Tracker, Re-ID Embedding, MySQL, dan SQLite Terenkripsi SQLCipher).

---

## 1. Design System & Brand Tokens (Referensi Bersama)

Gunakan token berikut agar hasil generasi di Google Stitch konsisten antara versi **Web** dan **Android**, serta mendukung **Light Mode** dan **Dark Mode**:

- **Nama Produk**: `CarTag ID` — Sistem Pengenalan Mobil Otomatis
- **Domain & Nuansa Visual**: Smart City / Intelligent Transportation System (ITS) — bersih, presisi, high-contrast, data-dense namun rapi (*functional minimalism*).
- **Ikon / Logo**: Siluet mobil putih di dalam *viewfinder* teal (`#14B8A6` → `#0A5F68` gradient, aksen `#CCFBF1` & `#99F6E4`).
- **Palet Warna**:
  - **Light Mode**:
    - Background: `#F1F5F9` | Surface/Card: `#FFFFFF` | Surface Alt: `#F8FAFC` | Border: `#E2E8F0`
    - Primary (Action / Status OK): `#059669` | Secondary (Info / Accent): `#0284C7` | Tertiary / Warning: `#B45309` | Error: `#DC2626`
    - Text Primary: `#0F172A` | Text Muted: `#475569`
  - **Dark Mode**:
    - Background: `#0B1120` | Surface/Card: `#111827` | Surface Alt: `#1E293B` | Border: `#263244`
    - Primary: `#10B981` | Secondary: `#38BDF8` | Tertiary / Warning: `#F59E0B` | Error: `#EF4444`
    - Text Primary: `#F1F5F9` | Text Muted: `#94A3B8`
  - **License Plate Badge (Selalu Kontras Tinggi di Kedua Mode)**:
    - Background `#0F172A`, Border `#334155`, Text `#FBBF24` (Monospace, Bold, Uppercase, e.g., `B 1234 ABC`).
- **Tipografi**:
  - Sans-serif modern (`Inter` / `Segoe UI` untuk Web, `Roboto` Material 3 untuk Android).
  - Angka metrik (`FPS`, `Latensi`, `Frame`, `Cosine`) wajib menggunakan `tabular-nums`.
  - Nomor polisi menggunakan font `monospace` (`JetBrains Mono` / `Consolas`).

---

## 2. Prompt UI Web (Desktop 1440×900 — Single-Page 3-Panel Dashboard)

### Prompt 2A — Web Dashboard (Dark Mode)

> **Copy prompt di bawah ini ke Google Stitch (Mode: Web / Desktop 1440×900):**

```text
Design a high-precision, modern single-page desktop web application UI (1440x900) in Dark Mode for "CarTag ID — Sistem Pengenalan Mobil Otomatis", an AI computer vision traffic monitoring dashboard powered by YOLO26 GPU and PaddleOCR GPU 3.2.0.

COLOR & VISUAL STYLE:
- Deep slate dark theme: canvas #0B1120, elevated panels #111827, inner cards #1E293B, subtle 1px borders #263244, 12px border radius.
- Brand accents: Emerald #10B981 for primary CTAs and active GPU indicators, Sky Blue #38BDF8 for section headers and active chips, Amber #F59E0B for export actions and license plate badges (#020617 pill with #FBBF24 monospace text).
- Clean sans-serif typography (Inter) with tabular numerals for all telemetry metrics.

TOP HEADER BAR:
- Left: Square rounded app icon (teal gradient viewfinder with white car silhouette) + title "CarTag ID — Sistem Pengenalan Mobil Otomatis" and subtitle "YOLO26 (COCO + Tipe Mobil + Plat) • PaddleOCR GPU 3.2.0 • Tracker & Re-ID Embedding".
- Right: Three live status pills ("MySQL: Terhubung", "YOLO26 GPU: RTX 3050", "PaddleOCR GPU: gpu:0" in emerald), plus a crisp pill toggle button "☀️ Light" to switch themes.

MAIN 3-COLUMN GRID LAYOUT:
1. LEFT PANEL (300px, "AREA MASUKAN"):
   - Dashed file dropbox showing selected MP4 filename ("traffic_slg_1080p.mp4 (24.5 MB)") and secondary button "Pilih File".
   - Confidence Threshold control: label "Confidence Threshold: 0.50", three preset chips ("0.25", "0.50" active, "0.75"), and a sleek range slider.
   - Full-width primary emerald CTA button "Proses Video (GPU)".
   - Two-column amber outline buttons: "Simpan JSON" and "Simpan CSV".
   - Bottom section "Riwayat Pemrosesan (MySQL)": scrollable list of past video jobs showing filename and vehicle count badge ("14 mbl").

2. CENTER PANEL (Flexible main stage, "PRATINJAU VIDEO & DETEKSI"):
   - Header row with title and status pill "Job #12 (COMPLETED)".
   - Large 16:9 video player canvas showing an Indonesian daytime traffic scene with crisp emerald bounding boxes around cars, amber bounding boxes around license plates, and floating labels like "CT-0001 (T1) | SUV | B 1234 ABC", plus native HTML5 video playback controls.
   - Bottom metadata strip: "Resolusi: 1920x1080 | FPS Video: 30 fps | Durasi: 120 dtk | GPU: RTX 3050 6GB".

3. RIGHT PANEL (410px, "TABEL CARTAG ID & KINERJA SISTEM"):
   - Header: "TABEL CARTAG ID" + emerald counter "Terdeteksi: 14 Mobil".
   - Clean sticky-header data table with columns: ID (e.g. CT-0001 + T1), Tipe Mobil (pill badge e.g. SUV + 89.2%), Nomor Polisi (dark monospace plate badge "AG 1482 VB"), Frame ("12-184").
   - Section "KINERJA SISTEM": 3-column metric cards for "FPS Inferensi" (24.8), "Latensi (ms)" (40.3), and "Frame Diproses" (3600), plus a subtle breakdown line ("Deteksi: 14.2ms | Klasifikasi: 6.1ms | Re-ID: 2.8ms | Plat+OCR: 17.2ms").
   - Section "Pencocokan Re-ID Embedding (Cosine Similarity)": search input ("Cari ID CT-0001, nopol, atau tipe mobil..."), two dropdown selectors (Mobil A, Mobil B), "Cocokkan" button, and result text "Cosine Similarity: 0.9412 (Mobil Sama)".

BOTTOM STATUS FOOTER:
- Full-width status bar showing "Status: Selesai — 14 mobil teridentifikasi.", an emerald-to-sky gradient progress bar at 100%, and percentage "100%".
```

---

### Prompt 2B — Web Dashboard (Light Mode)

> **Copy prompt di bawah ini ke Google Stitch (Mode: Web / Desktop 1440×900):**

```text
Design the Light Mode variant of the "CarTag ID — Sistem Pengenalan Mobil Otomatis" single-page 3-panel desktop web dashboard (1440x900), keeping the exact same 3-column layout and information hierarchy as the Dark Mode version.

LIGHT MODE COLOR & SURFACE SYSTEM:
- Crisp off-white canvas #F1F5F9, pure white elevated cards #FFFFFF with subtle elevation shadows and 1px #E2E8F0 borders, secondary surface #F8FAFC.
- Primary Emerald #059669, Secondary Sky Blue #0284C7, Amber #B45309, Text Primary #0F172A, Text Muted #475569.
- Keep the video preview stage clean (#F8FAFC when empty, #020617 when playing video) and keep license plate badges high-contrast (#0F172A background with #FBBF24 monospace text) for instant readability.
- Header theme toggle displays "🌙 Dark" pill button.
```

---

## 3. Prompt UI Android (Mobile 390×844 — Material 3 Jetpack Compose)

> **Catatan Best Practice Android**:
> - Menggunakan **Bottom Navigation (`NavigationBar`)** dengan 3 destinasi utama: **Deteksi**, **Hasil & Re-ID**, dan **Riwayat**.
> - Counter badge pada **Hasil & Re-ID** dan **Riwayat** otomatis hilang (*auto-dismiss*) begitu tab dibuka.
> - Mendukung **Pull-to-Refresh** (*swipe down*) pada seluruh tab, serta **Light Mode & Dark Mode** adaptif dengan ikon tema di `TopAppBar`.
> - Mendukung **Fullscreen Video Overlay** dengan tombol orientasi **Landscape / Portrait** khusus di dalam mode fullscreen.

### Prompt 3A — Android Screen 1: Deteksi & Pratinjau

```text
Design a Material 3 Android mobile app screen (390x844, Jetpack Compose) for "CarTag ID" in Dark Mode (also adaptable to Light Mode).

TOP APP BAR:
- Title "CarTag ID" with compact subtitle "GPU: RTX 3050 • PaddleOCR: gpu:0" in Emerald #10B981.
- Action chips/icons on the right: compact security chip "AES-256" with lock icon, a Sun/Moon theme toggle icon button, and a Settings gear icon button.

MAIN SCROLLABLE CONTENT (with Pull-to-Refresh support):
1. Card "AREA MASUKAN VIDEO" (#111827 surface, 1px #263244 border, 14dp radius):
   - Selected filename "SLG_Kediri_1080p.mp4".
   - Two side-by-side buttons: OutlinedButton "Pilih File" and primary Emerald filled button "Proses".
   - Label "Confidence Threshold: 0.50" in Sky Blue #38BDF8, three FilterChips ("0.25", "0.50" selected, "0.75"), and a Material 3 Slider.
2. Card "PRATINJAU VIDEO & DETEKSI":
   - 16:9 dark video player container (220dp height, 10dp rounded corners) showing an annotated car detection frame with ExoPlayer transport controls and a single subtle Fullscreen icon button in the top-right corner (no orientation button on inline view).
   - Caption below video: "Resolusi: 1920x1080 • FPS Video: 30.0".

BOTTOM AREA:
- Compact status strip above the navigation bar showing "Selesai — 14 mobil teridentifikasi." and a thin linear progress bar when processing.
- Material 3 Bottom Navigation Bar ("NavigationBar") with 3 tabs:
  1. "Deteksi" (active, video camera icon)
  2. "Hasil & Re-ID" (car icon with dismissible numeric badge "14")
  3. "Riwayat" (history icon with optional unseen badge)
```

---

### Prompt 3B — Android Screen 2: Hasil, Kinerja Sistem & Re-ID Embedding

```text
Design the second tab screen "Hasil & Re-ID" of the CarTag ID Material 3 Android app (390x844), keeping the same TopAppBar, compact status strip, and Bottom Navigation Bar (with "Hasil & Re-ID" selected and its badge cleared).

MAIN SCROLLABLE CONTENT:
1. Card "KINERJA SISTEM":
   - Three equal-width metric tiles (#1E293B): "FPS" (24.8), "Latensi (ms)" (40.3), and "Frame" (3600) with bold Emerald #10B981 numbers.
   - Full-width FilledTonalButton "Simpan Hasil ke SQLite Terenkripsi" with save icon.
2. Card "PENCOCOKAN RE-ID EMBEDDING" (designed to scale for hundreds or thousands of IDs):
   - Helper caption: "Pilih dua CarTag ID (mendukung pencarian ratusan–ribuan ID):".
   - Two tappable selector cards side-by-side separated by a swap/compare icon:
     - Left card "Mobil A": "CT-0001", "SUV • B 1234 ABC"
     - Right card "Mobil B": "CT-0004", "SUV • B 1234 ABC"
   - Primary button "Hitung & Cocokkan Re-ID".
   - Result box showing "Cosine: 0.9642", status chip "Mobil Sama (≥0.80)" in Emerald, and a visual horizontal similarity progress bar at 96%.
3. Section "TABEL CARTAG ID (14 MOBIL)":
   - List of clean vehicle cards, each showing "CT-0001 (T1)", vehicle type & confidence ("SUV (91%)") on the left, and a high-contrast license plate badge ("B 1234 ABC" in #0F172A pill with #FBBF24 monospace text) on the right.
```

---

### Prompt 3C — Android Screen 2B: Searchable Re-ID Picker (ModalBottomSheet untuk Ribuan ID)

```text
Design a Material 3 ModalBottomSheet overlay in the CarTag ID Android app (390x844) used to pick a vehicle ID from hundreds or thousands of detected CarTag IDs.

BOTTOM SHEET CONTENT (80% screen height):
- Header row: bold title "Pilih Mobil A" on the left, live counter "42 / 1,240 ID" on the right.
- Outlined search bar with leading search icon, clear (X) trailing button, and placeholder "Cari CT-0001, nopol (B 1234), track T1, atau tipe...".
- Horizontal scrollable FilterChip row for vehicle types: "SEMUA" (selected), "SUV", "MPV", "SEDAN", "HATCHBACK", "SPORTS".
- Virtualized scrollable list of matching vehicle cards ("CT-0042 (T42)", "MPV (88%)", dark monospace plate pill "AG 1829 KK") with generous touch targets and clean spacing.
```

---

### Prompt 3D — Android Screen 3: Riwayat Terenkripsi (SQLCipher + Android Keystore)

```text
Design the third tab screen "Riwayat" of the CarTag ID Material 3 Android app (390x844), showing offline encrypted local storage backed by SQLCipher and Android Keystore.

MAIN CONTENT:
- Top security status banner card (#1E293B) with an Emerald lock icon, bold title "Database SQLite Terenkripsi Aktif", and subtitle "SQLCipher 4.6.1 • Kunci AES-256-GCM di Android Keystore".
- Scrollable list of locally saved video job cards, each showing filename ("SLG_Kediri_Sesi1.mp4"), vehicle count ("18 mobil"), processing FPS ("25.4 FPS"), and latency ("39.2 ms"). Tapping a card opens the saved detection result.
```

---

### Prompt 3E — Android Screen 4: Fullscreen Video Player (Landscape Mode)

```text
Design an immersive fullscreen landscape Android video player screen (844x390) for CarTag ID when the user taps the Fullscreen button on the video preview.

LAYOUT:
- Edge-to-edge pure black #000000 canvas with system status and navigation bars hidden.
- Centered 16:9 annotated traffic video showing real-time bounding boxes and labels ("CT-0001 (T1) | SUV | B 1234 ABC") with standard ExoPlayer bottom scrub bar and play/pause controls.
- Floating translucent pill toolbar (#000000 at 65% opacity, 10dp radius) in the top-right corner containing ONLY two controls:
  1. Orientation toggle button with rotation icon + text "Portrait" (switches to "Landscape" when in portrait fullscreen)
  2. Exit fullscreen icon button (FullscreenExit)
```

---

## 4. Tips Iterasi di Google Stitch

1. **Generate per layar / varian**: Paste satu prompt per generasi di Google Stitch agar detail komponen (tabel, bounding box, bottom sheet, dan metrik) tidak terpotong.
2. **Gunakan Light & Dark Mode secara terpisah**: Untuk Android, Anda dapat menambahkan kalimat `"Render this screen in Light Mode using background #F1F5F9, white cards #FFFFFF, text #0F172A, primary #059669"` pada prompt 3A–3D untuk menghasilkan varian Light Mode yang konsisten.
3. **Konsistensi Aset**: Unggah file [cartag.svg](file:///c:/Users/muham/AndroidStudioProjects/CarTag/docs/cartag.svg) sebagai referensi logo/ikon saat melakukan *refinement* di Google Stitch.

