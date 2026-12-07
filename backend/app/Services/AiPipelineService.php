<?php

namespace App\Services;

use Illuminate\Support\Facades\Http;

class AiPipelineService
{
    private string $baseUrl;

    public function __construct()
    {
        $this->baseUrl = rtrim((string) env('AI_SERVICE_URL', 'http://127.0.0.1:8001'), '/');
    }

    public function health(): array
    {
        try {
            $resp = Http::timeout(5)->get("{$this->baseUrl}/health");
            if ($resp->successful()) {
                return $resp->json();
            }
            return ['status' => 'error', 'http_status' => $resp->status()];
        } catch (\Throwable $e) {
            return ['status' => 'offline', 'error' => $e->getMessage()];
        }
    }

    public function submitJob(
        int $jobId,
        string $videoPath,
        string $outputVideoPath,
        string $snapshotsDir,
        float $confidenceThreshold,
        ?float $detectFps,
        float $reidThreshold,
        string $callbackUrl,
    ): array {
        $resp = Http::timeout(15)->post("{$this->baseUrl}/process", [
            'job_id' => $jobId,
            'video_path' => $videoPath,
            'output_video_path' => $outputVideoPath,
            'snapshots_dir' => $snapshotsDir,
            'confidence_threshold' => $confidenceThreshold,
            'detect_fps' => $detectFps,
            'reid_threshold' => $reidThreshold,
            'callback_url' => $callbackUrl,
        ]);

        if (! $resp->successful()) {
            throw new \RuntimeException('AI GPU service rejected job: '.$resp->body());
        }

        return $resp->json();
    }

    public function getJobStatus(int $jobId): ?array
    {
        try {
            $resp = Http::timeout(3)->get("{$this->baseUrl}/jobs/{$jobId}");
            return $resp->successful() ? $resp->json() : null;
        } catch (\Throwable) {
            return null;
        }
    }
}

