<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    public function up(): void
    {
        Schema::create('video_jobs', function (Blueprint $table) {
            $table->id();
            $table->string('original_filename');
            $table->string('stored_path');
            $table->string('annotated_video_path')->nullable();
            $table->string('status', 32)->default('pending'); // pending, processing, completed, failed
            $table->decimal('confidence_threshold', 4, 2)->default(0.50);
            $table->string('resolution', 32)->nullable();
            $table->decimal('fps_input', 6, 2)->nullable();
            $table->decimal('duration_seconds', 8, 2)->nullable();
            $table->unsignedInteger('total_frames')->default(0);
            $table->unsignedInteger('processed_frames')->default(0);
            $table->decimal('fps_processing', 8, 2)->default(0);
            $table->decimal('avg_latency_ms', 10, 2)->default(0);
            $table->json('stage_latencies')->nullable();
            $table->unsignedInteger('total_vehicles')->default(0);
            $table->string('gpu_device')->nullable();
            $table->string('ocr_device')->nullable();
            $table->text('error_message')->nullable();
            $table->timestamps();
        });
    }

    public function down(): void
    {
        Schema::dropIfExists('video_jobs');
    }
};

