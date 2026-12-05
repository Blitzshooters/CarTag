<?php

use Illuminate\Database\Migrations\Migration;
use Illuminate\Database\Schema\Blueprint;
use Illuminate\Support\Facades\Schema;

return new class extends Migration
{
    public function up(): void
    {
        Schema::create('car_tags', function (Blueprint $table) {
            $table->id();
            $table->foreignId('video_job_id')->constrained('video_jobs')->cascadeOnDelete();
            $table->string('cartag_code', 32);
            $table->string('track_id', 32);
            $table->string('vehicle_type', 32)->default('unknown');
            $table->decimal('vehicle_type_confidence', 5, 4)->default(0);
            $table->string('plate_number', 32)->default('Tidak Terbaca');
            $table->decimal('plate_confidence', 5, 4)->default(0);
            $table->json('reid_embedding')->nullable();
            $table->unsignedInteger('first_frame')->default(0);
            $table->unsignedInteger('last_frame')->default(0);
            $table->json('bbox')->nullable();
            $table->string('snapshot_path')->nullable();
            $table->timestamps();

            $table->index(['video_job_id', 'track_id']);
        });
    }

    public function down(): void
    {
        Schema::dropIfExists('car_tags');
    }
};

