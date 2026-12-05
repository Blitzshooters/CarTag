<?php

namespace App\Models;

use Illuminate\Database\Eloquent\Model;
use Illuminate\Database\Eloquent\Relations\BelongsTo;

class CarTag extends Model
{
    protected $fillable = [
        'video_job_id',
        'cartag_code',
        'track_id',
        'vehicle_type',
        'vehicle_type_confidence',
        'plate_number',
        'plate_confidence',
        'reid_embedding',
        'first_frame',
        'last_frame',
        'bbox',
        'snapshot_path',
    ];

    protected $casts = [
        'vehicle_type_confidence' => 'float',
        'plate_confidence' => 'float',
        'reid_embedding' => 'array',
        'first_frame' => 'integer',
        'last_frame' => 'integer',
        'bbox' => 'array',
    ];

    public function videoJob(): BelongsTo
    {
        return $this->belongsTo(VideoJob::class);
    }

    /**
     * Cosine similarity matching (cocokkan()) between two Re-ID embedding vectors.
     */
    public static function cosineSimilarity(array $a, array $b): float
    {
        $count = min(count($a), count($b));
        if ($count === 0) {
            return 0.0;
        }
        $dot = 0.0;
        $normA = 0.0;
        $normB = 0.0;
        for ($i = 0; $i < $count; $i++) {
            $va = (float) $a[$i];
            $vb = (float) $b[$i];
            $dot += $va * $vb;
            $normA += $va * $va;
            $normB += $vb * $vb;
        }
        $denom = sqrt($normA) * sqrt($normB);
        if ($denom <= 1e-8) {
            return 0.0;
        }
        return round($dot / $denom, 4);
    }
}

