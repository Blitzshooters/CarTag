<?php

namespace App\Http\Controllers\Api;

use App\Http\Controllers\Controller;
use App\Models\CarTag;
use App\Models\VideoJob;
use App\Services\AiPipelineService;
use Illuminate\Http\JsonResponse;
use Illuminate\Http\Request;
use Illuminate\Support\Facades\DB;
use Illuminate\Support\Facades\File;
use Illuminate\Support\Facades\Storage;
use Symfony\Component\HttpFoundation\BinaryFileResponse;
use Symfony\Component\HttpFoundation\StreamedResponse;

class CarTagController extends Controller
{
    public function __construct(private readonly AiPipelineService $aiService)
    {
    }

    public function health(): JsonResponse
    {
        $ai = $this->aiService->health();
        $dbOk = true;
        try {
            DB::connection()->getPdo();
        } catch (\Throwable) {
            $dbOk = false;
        }

        return response()->json([
            'backend' => 'ok',
            'database' => $dbOk ? 'mysql_connected' : 'error',
            'ai_service' => $ai,
        ]);
    }

    public function index(): JsonResponse
    {
        $jobs = VideoJob::with('carTags')
            ->orderByDesc('id')
            ->limit(25)
            ->get()
            ->map(fn (VideoJob $job) => $this->formatJob($job));

        return response()->json(['jobs' => $jobs]);
    }

    public function store(Request $request): JsonResponse
    {
        $validated = $request->validate([
            'video' => ['required', 'file', 'mimes:mp4,mov,avi,mkv', 'max:512000'],
            'confidence_threshold' => ['nullable', 'numeric', 'min:0.05', 'max:0.95'],
            'detect_fps' => ['nullable', 'numeric', 'min:1', 'max:120'],
            'reid_threshold' => ['nullable', 'numeric', 'min:0.50', 'max:0.98'],
        ]);

        $file = $request->file('video');
        $threshold = (float) ($validated['confidence_threshold'] ?? 0.50);
        $detectFps = isset($validated['detect_fps']) ? (float) $validated['detect_fps'] : null;
        $reidThreshold = (float) ($validated['reid_threshold'] ?? 0.80);

        $storedRelative = $file->store('cartag/uploads', 'local');
        $absInput = Storage::disk('local')->path($storedRelative);

        $job = VideoJob::create([
            'original_filename' => $file->getClientOriginalName(),
            'stored_path' => $storedRelative,
            'status' => 'processing',
            'confidence_threshold' => $threshold,
            'detect_fps' => $detectFps,
            'reid_threshold' => $reidThreshold,
        ]);

        $annotatedRelative = "cartag/outputs/job_{$job->id}_annotated.mp4";
        $absOutput = Storage::disk('local')->path($annotatedRelative);
        $snapshotsDir = Storage::disk('local')->path("cartag/snapshots/job_{$job->id}");

        $job->update(['annotated_video_path' => $annotatedRelative]);

        $callbackUrl = "http://127.0.0.1:8000/api/v1/jobs/{$job->id}/callback";

        try {
            $this->aiService->submitJob(
                jobId: $job->id,
                videoPath: $absInput,
                outputVideoPath: $absOutput,
                snapshotsDir: $snapshotsDir,
                confidenceThreshold: $threshold,
                detectFps: $detectFps,
                reidThreshold: $reidThreshold,
                callbackUrl: $callbackUrl,
            );
        } catch (\Throwable $e) {
            $job->update([
                'status' => 'failed',
                'error_message' => 'Gagal menghubungi AI GPU Service (YOLO26 + PaddleOCR): '.$e->getMessage(),
            ]);

            return response()->json([
                'message' => $job->error_message,
                'job' => $this->formatJob($job->fresh('carTags')),
            ], 503);
        }

        return response()->json([
            'message' => 'Video berhasil diunggah dan sedang diproses pada GPU.',
            'job' => $this->formatJob($job->fresh('carTags')),
        ], 201);
    }

    public function show(VideoJob $job): JsonResponse
    {
        // If still processing, sync live progress from AI service
        if ($job->status === 'processing') {
            $live = $this->aiService->getJobStatus($job->id);
            if ($live !== null) {
                $this->applyAiPayload($job, $live);
                $job->refresh();
            } elseif ($job->updated_at && $job->updated_at->lt(now()->subSeconds(15))) {
                $job->update([
                    'status' => 'failed',
                    'error_message' => 'AI GPU Service terputus atau di-restart saat memproses. Silakan proses ulang video.',
                ]);
                $job->refresh();
            }
        }

        $job->load('carTags');

        return response()->json(['job' => $this->formatJob($job)]);
    }

    public function callback(Request $request, VideoJob $job): JsonResponse
    {
        $payload = $request->all();
        $this->applyAiPayload($job, $payload);

        return response()->json(['ok' => true]);
    }

    public function streamVideo(Request $request, VideoJob $job): BinaryFileResponse|JsonResponse
    {
        $relative = $job->annotated_video_path ?: $job->stored_path;
        if (! $relative || ! Storage::disk('local')->exists($relative)) {
            return response()->json(['message' => 'Berkas video belum tersedia.'], 404);
        }

        $path = Storage::disk('local')->path($relative);
        $mime = str_ends_with(strtolower($path), '.webm') ? 'video/webm' : 'video/mp4';

        return response()->file($path, [
            'Content-Type' => $mime,
            'Accept-Ranges' => 'bytes',
        ]);
    }

    public function snapshot(CarTag $carTag): BinaryFileResponse|JsonResponse
    {
        if (! $carTag->snapshot_path || ! file_exists($carTag->snapshot_path)) {
            return response()->json(['message' => 'Snapshot tidak ditemukan.'], 404);
        }

        return response()->file($carTag->snapshot_path, ['Content-Type' => 'image/jpeg']);
    }

    public function export(Request $request, VideoJob $job): StreamedResponse|JsonResponse
    {
        $job->load('carTags');
        $format = strtolower((string) $request->query('format', 'json'));

        if ($format === 'csv') {
            $filename = "cartag_job_{$job->id}.csv";
            return response()->streamDownload(function () use ($job) {
                $out = fopen('php://output', 'w');
                fputcsv($out, [
                    'CarTag_ID',
                    'Track_ID',
                    'Tipe_Mobil',
                    'Confidence_Tipe',
                    'Nomor_Polisi',
                    'Confidence_Plat',
                    'Frame_Awal',
                    'Frame_Akhir',
                ]);
                foreach ($job->carTags as $tag) {
                    fputcsv($out, [
                        $tag->cartag_code,
                        $tag->track_id,
                        strtoupper($tag->vehicle_type),
                        $tag->vehicle_type_confidence,
                        $tag->plate_number,
                        $tag->plate_confidence,
                        $tag->first_frame,
                        $tag->last_frame,
                    ]);
                }
                fclose($out);
            }, $filename, ['Content-Type' => 'text/csv; charset=UTF-8']);
        }

        return response()->json($this->formatJob($job), 200, [
            'Content-Disposition' => "attachment; filename=\"cartag_job_{$job->id}.json\"",
        ]);
    }

    public function matchEmbeddings(Request $request): JsonResponse
    {
        $validated = $request->validate([
            'car_tag_a_id' => ['required', 'integer', 'exists:car_tags,id'],
            'car_tag_b_id' => ['required', 'integer', 'exists:car_tags,id'],
            'threshold' => ['nullable', 'numeric', 'min:0.1', 'max:0.99'],
        ]);

        $tagA = CarTag::findOrFail($validated['car_tag_a_id']);
        $tagB = CarTag::findOrFail($validated['car_tag_b_id']);
        $threshold = (float) ($validated['threshold'] ?? 0.80);

        $sim = CarTag::cosineSimilarity(
            $tagA->reid_embedding ?? [],
            $tagB->reid_embedding ?? [],
        );

        return response()->json([
            'car_tag_a' => $tagA->cartag_code,
            'car_tag_b' => $tagB->cartag_code,
            'cosine_similarity' => $sim,
            'threshold' => $threshold,
            'is_same_vehicle' => $sim >= $threshold,
        ]);
    }

    public function searchSimilar(Request $request): JsonResponse
    {
        $validated = $request->validate([
            'car_tag_id' => ['required', 'integer', 'exists:car_tags,id'],
            'top_k' => ['nullable', 'integer', 'min:1', 'max:100'],
            'min_cosine' => ['nullable', 'numeric', 'min:-1', 'max:1'],
        ]);

        $target = CarTag::with('videoJob')->findOrFail($validated['car_tag_id']);
        $targetEmbedding = $target->reid_embedding ?? [];
        $topK = (int) ($validated['top_k'] ?? 10);
        $minCosine = (float) ($validated['min_cosine'] ?? 0.0);

        $matches = CarTag::with('videoJob')
            ->where('id', '!=', $target->id)
            ->get()
            ->map(function (CarTag $candidate) use ($targetEmbedding) {
                $sim = CarTag::cosineSimilarity($targetEmbedding, $candidate->reid_embedding ?? []);
                return [
                    'id' => $candidate->id,
                    'video_job_id' => $candidate->video_job_id,
                    'job_filename' => $candidate->videoJob?->original_filename ?? "Job #{$candidate->video_job_id}",
                    'job_created_at' => $candidate->videoJob?->created_at?->toIso8601String(),
                    'cartag_code' => $candidate->cartag_code,
                    'track_id' => $candidate->track_id,
                    'vehicle_type' => $candidate->vehicle_type,
                    'vehicle_type_confidence' => $candidate->vehicle_type_confidence,
                    'plate_number' => $candidate->plate_number,
                    'plate_confidence' => $candidate->plate_confidence,
                    'snapshot_url' => $candidate->snapshot_path ? url("/api/v1/cartags/{$candidate->id}/snapshot") : null,
                    'cosine_similarity' => $sim,
                    'is_same_vehicle' => $sim >= 0.80,
                ];
            })
            ->filter(fn (array $item) => $item['cosine_similarity'] >= $minCosine)
            ->sortByDesc('cosine_similarity')
            ->take($topK)
            ->values();

        return response()->json([
            'target' => [
                'id' => $target->id,
                'video_job_id' => $target->video_job_id,
                'job_filename' => $target->videoJob?->original_filename ?? "Job #{$target->video_job_id}",
                'cartag_code' => $target->cartag_code,
                'track_id' => $target->track_id,
                'vehicle_type' => $target->vehicle_type,
                'plate_number' => $target->plate_number,
                'snapshot_url' => $target->snapshot_path ? url("/api/v1/cartags/{$target->id}/snapshot") : null,
            ],
            'top_k' => $topK,
            'min_cosine' => $minCosine,
            'total_matches' => $matches->count(),
            'matches' => $matches,
        ]);
    }

    public function destroy(VideoJob $job): JsonResponse
    {
        if ($job->stored_path) {
            Storage::disk('local')->delete($job->stored_path);
        }
        if ($job->annotated_video_path) {
            Storage::disk('local')->delete($job->annotated_video_path);
        }
        $snapshotsDir = Storage::disk('local')->path("cartag/snapshots/job_{$job->id}");
        if (File::isDirectory($snapshotsDir)) {
            File::deleteDirectory($snapshotsDir);
        }
        $job->delete();

        return response()->json(['deleted' => true]);
    }

    private function plateRank(string $plate, float $conf): array
    {
        if ($plate === '' || $plate === 'Tidak Terbaca') {
            return [0, 0, 0.0];
        }
        $compact = preg_replace('/[^A-Z0-9]/', '', strtoupper($plate)) ?? '';
        $len = strlen($compact);
        if ($len < 3 || ! preg_match('/[A-Z]/', $compact) || ! preg_match('/\d/', $compact)) {
            return [0, 0, 0.0];
        }
        if (preg_match('/^[A-Z]{1,2}\d{1,4}[A-Z]{1,3}$/', $compact)) {
            $tier = 4;
        } elseif (preg_match('/^[A-Z]{1,2}\d{5}[A-Z]{1,3}$/', $compact)) {
            $tier = 3;
        } elseif (preg_match('/^([A-Z]{1,2}\d{1,4}|\d{1,4}[A-Z]{1,3})$/', $compact)) {
            $tier = 2;
        } else {
            $tier = 1;
        }

        return [$tier, $len, $conf];
    }

    private function isBetterPlate(string $newPlate, float $newConf, string $oldPlate, float $oldConf): bool
    {
        return $this->plateRank($newPlate, $newConf) > $this->plateRank($oldPlate, $oldConf);
    }

    private function applyAiPayload(VideoJob $job, array $payload): void
    {
        $status = (string) ($payload['status'] ?? $job->status);

        if ($status === 'failed') {
            $job->update([
                'status' => 'failed',
                'error_message' => (string) ($payload['error_message'] ?? 'Pipeline gagal dijalankan.'),
            ]);
            return;
        }

        if ($status === 'processing') {
            $job->update([
                'processed_frames' => (int) ($payload['processed_frames'] ?? $job->processed_frames),
                'total_frames' => (int) ($payload['total_frames'] ?? $job->total_frames),
                'fps_processing' => (float) ($payload['fps_processing'] ?? $job->fps_processing),
                'total_vehicles' => (int) ($payload['total_vehicles'] ?? $job->total_vehicles),
            ]);
            return;
        }

        if ($status === 'completed') {
            if ($job->status === 'completed' && $job->carTags()->exists()) {
                return;
            }
            DB::transaction(function () use ($job, $payload) {
                $meta = $payload['meta'] ?? [];
                $job->update([
                    'status' => 'completed',
                    'resolution' => $meta['resolution'] ?? null,
                    'fps_input' => $meta['fps_input'] ?? null,
                    'duration_seconds' => $meta['duration_seconds'] ?? null,
                    'total_frames' => (int) ($meta['total_frames'] ?? $payload['processed_frames'] ?? 0),
                    'processed_frames' => (int) ($payload['processed_frames'] ?? 0),
                    'fps_processing' => (float) ($payload['fps_processing'] ?? 0),
                    'avg_latency_ms' => (float) ($payload['avg_latency_ms'] ?? 0),
                    'stage_latencies' => $payload['stage_latencies'] ?? null,
                    'total_vehicles' => (int) ($payload['total_vehicles'] ?? 0),
                    'gpu_device' => $payload['gpu_device'] ?? null,
                    'ocr_device' => $payload['ocr_device'] ?? null,
                    'error_message' => null,
                ]);

                $job->carTags()->delete();

                $reidThreshold = (float) ($job->reid_threshold ?? 0.80);
                $historyTags = CarTag::where('video_job_id', '!=', $job->id)
                    ->orderBy('id')
                    ->get();

                $maxSeq = 0;
                foreach ($historyTags as $h) {
                    if (preg_match('/^CT-(\d+)$/', (string) $h->cartag_code, $m)) {
                        $maxSeq = max($maxSeq, (int) $m[1]);
                    }
                }

                $knownPool = $historyTags->map(fn (CarTag $h) => [
                    'cartag_code' => $h->cartag_code,
                    'vehicle_type' => $h->vehicle_type,
                    'vehicle_type_confidence' => (float) $h->vehicle_type_confidence,
                    'plate_number' => $h->plate_number,
                    'plate_confidence' => (float) $h->plate_confidence,
                    'reid_embedding' => $h->reid_embedding ?? [],
                ])->all();

                foreach ($payload['car_tags'] ?? [] as $item) {
                    $emb = $item['reid_embedding'] ?? [];
                    $bestCode = null;
                    $bestSim = -1.0;
                    $bestPlate = null;
                    $bestPlateConf = 0.0;

                    $plateNumber = (string) ($item['plate_number'] ?? 'Tidak Terbaca');
                    $plateConf = (float) ($item['plate_confidence'] ?? 0);
                    $vType = (string) ($item['vehicle_type'] ?? 'unknown');
                    $vTypeConf = (float) ($item['vehicle_type_confidence'] ?? 0);

                    if (! empty($emb)) {
                        foreach ($knownPool as $known) {
                            if ($plateConf >= 0.55 && $known['plate_confidence'] >= 0.55 && $this->platesClearlyDifferent($plateNumber, (string) $known['plate_number'])) {
                                continue;
                            }
                            $knownType = (string) ($known['vehicle_type'] ?? 'unknown');
                            $knownTypeConf = (float) ($known['vehicle_type_confidence'] ?? 0);
                            if (
                                $vType !== 'unknown'
                                && $knownType !== 'unknown'
                                && $vTypeConf >= 0.65
                                && $knownTypeConf >= 0.65
                                && strtoupper($vType) !== strtoupper($knownType)
                            ) {
                                continue;
                            }
                            $sim = CarTag::cosineSimilarity($emb, $known['reid_embedding']);
                            if ($sim >= $reidThreshold && $sim > $bestSim) {
                                $bestSim = $sim;
                                $bestCode = $known['cartag_code'];
                                $bestPlate = $known['plate_number'];
                                $bestPlateConf = $known['plate_confidence'];
                            }
                        }
                    }

                    if ($bestCode === null) {
                        $maxSeq++;
                        $assignedCode = sprintf('CT-%04d', $maxSeq);
                    } else {
                        $assignedCode = $bestCode;
                    }

                    if ($bestPlate !== null && $this->isBetterPlate($bestPlate, $bestPlateConf, $plateNumber, $plateConf)) {
                        $plateNumber = $bestPlate;
                        $plateConf = $bestPlateConf;
                    }

                    $job->carTags()->create([
                        'cartag_code' => $assignedCode,
                        'track_id' => $item['track_id'],
                        'vehicle_type' => $item['vehicle_type'] ?? 'unknown',
                        'vehicle_type_confidence' => $item['vehicle_type_confidence'] ?? 0,
                        'plate_number' => $plateNumber,
                        'plate_confidence' => $plateConf,
                        'reid_embedding' => $emb,
                        'first_frame' => $item['first_frame'] ?? 0,
                        'last_frame' => $item['last_frame'] ?? 0,
                        'bbox' => $item['bbox'] ?? [],
                        'snapshot_path' => $item['snapshot_path'] ?? null,
                    ]);

                    if ($bestCode === null) {
                        $knownPool[] = [
                            'cartag_code' => $assignedCode,
                            'vehicle_type' => $vType,
                            'vehicle_type_confidence' => $vTypeConf,
                            'plate_number' => $plateNumber,
                            'plate_confidence' => $plateConf,
                            'reid_embedding' => $emb,
                        ];
                    }
                }
            });
        }
    }

    private function formatJob(VideoJob $job): array
    {
        return [
            'id' => $job->id,
            'original_filename' => $job->original_filename,
            'status' => $job->status,
            'confidence_threshold' => $job->confidence_threshold,
            'detect_fps' => $job->detect_fps,
            'reid_threshold' => $job->reid_threshold,
            'resolution' => $job->resolution,
            'fps_input' => $job->fps_input,
            'duration_seconds' => $job->duration_seconds,
            'total_frames' => $job->total_frames,
            'processed_frames' => $job->processed_frames,
            'fps_processing' => $job->fps_processing,
            'avg_latency_ms' => $job->avg_latency_ms,
            'stage_latencies' => $job->stage_latencies,
            'total_vehicles' => $job->total_vehicles,
            'gpu_device' => $job->gpu_device,
            'ocr_device' => $job->ocr_device,
            'error_message' => $job->error_message,
            'video_url' => $job->status === 'completed' ? url("/api/v1/jobs/{$job->id}/video") : null,
            'export_json_url' => url("/api/v1/jobs/{$job->id}/export?format=json"),
            'export_csv_url' => url("/api/v1/jobs/{$job->id}/export?format=csv"),
            'created_at' => $job->created_at?->toIso8601String(),
            'car_tags' => $job->carTags->map(fn (CarTag $tag) => [
                'id' => $tag->id,
                'cartag_code' => $tag->cartag_code,
                'track_id' => $tag->track_id,
                'vehicle_type' => $tag->vehicle_type,
                'vehicle_type_confidence' => $tag->vehicle_type_confidence,
                'plate_number' => $tag->plate_number,
                'plate_confidence' => $tag->plate_confidence,
                'reid_embedding' => $tag->reid_embedding,
                'first_frame' => $tag->first_frame,
                'last_frame' => $tag->last_frame,
                'bbox' => $tag->bbox,
                'snapshot_url' => $tag->snapshot_path ? url("/api/v1/cartags/{$tag->id}/snapshot") : null,
            ])->values(),
        ];
    }

    private function platesClearlyDifferent(string $plateA, string $plateB): bool
    {
        if ($plateA === '' || $plateB === '' || $plateA === 'Tidak Terbaca' || $plateB === 'Tidak Terbaca') {
            return false;
        }
        $a = preg_replace('/[^A-Z0-9]/', '', strtoupper($plateA)) ?? '';
        $b = preg_replace('/[^A-Z0-9]/', '', strtoupper($plateB)) ?? '';
        if (strlen($a) < 4 || strlen($b) < 4) {
            return false;
        }
        if (str_contains($a, $b) || str_contains($b, $a)) {
            return false;
        }
        similar_text($a, $b, $pct);
        return $pct < 60.0;
    }
}

