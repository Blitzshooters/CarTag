<?php

use App\Http\Controllers\Api\CarTagController;
use Illuminate\Support\Facades\Route;

Route::prefix('v1')->group(function () {
    Route::get('/health', [CarTagController::class, 'health']);

    Route::get('/jobs', [CarTagController::class, 'index']);
    Route::post('/jobs', [CarTagController::class, 'store']);
    Route::get('/jobs/{job}', [CarTagController::class, 'show']);
    Route::post('/jobs/{job}/callback', [CarTagController::class, 'callback']);
    Route::get('/jobs/{job}/video', [CarTagController::class, 'streamVideo']);
    Route::get('/jobs/{job}/export', [CarTagController::class, 'export']);
    Route::delete('/jobs/{job}', [CarTagController::class, 'destroy']);

    Route::get('/cartags/{carTag}/snapshot', [CarTagController::class, 'snapshot']);
    Route::post('/cartags/match', [CarTagController::class, 'matchEmbeddings']);
    Route::post('/cartags/search-similar', [CarTagController::class, 'searchSimilar']);
});

