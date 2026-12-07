<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\Relations\HasMany;

class VideoJob extends Model
{
    protected $fillable = [
        'original_filename',
        'stored_path',
        'annotated_video_path',
        'status',
        'confidence_threshold',
        'detect_fps',
        'reid_threshold',
        'resolution',
        'fps_input',
        'duration_seconds',
        'total_frames',
        'processed_frames',
        'fps_processing',
        'avg_latency_ms',
        'stage_latencies',
        'total_vehicles',
        'gpu_device',
        'ocr_device',
        'error_message',
    ];

    protected $casts = [
        'confidence_threshold' => 'float',
        'detect_fps' => 'float',
        'reid_threshold' => 'float',
        'fps_input' => 'float',
        'duration_seconds' => 'float',
        'total_frames' => 'integer',
        'processed_frames' => 'integer',
        'fps_processing' => 'float',
        'avg_latency_ms' => 'float',
        'stage_latencies' => 'array',
        'total_vehicles' => 'integer',
    ];

    public function carTags(): HasMany
    {
        return $this->hasMany(CarTag::class)->orderBy('id');
    }
}

