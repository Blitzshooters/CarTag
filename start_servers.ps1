# Launch CarTag ID GPU AI Service (YOLO26 GPU + PaddleOCR GPU 3.2.0) and Laravel Backend + Web UI
Write-Host "Starting CarTag GPU AI Service on http://127.0.0.1:8001 ..." -ForegroundColor Cyan
$aiProc = Start-Process -FilePath "python" -ArgumentList "-m", "uvicorn", "ai_service.server:app", "--host", "127.0.0.1", "--port", "8001" -PassThru

Write-Host "Starting Laravel Backend & Web UI on http://127.0.0.1:8000 ..." -ForegroundColor Green
$phpProc = Start-Process -FilePath "php" -ArgumentList "-S", "0.0.0.0:8000", "-t", "backend/public" -PassThru

Write-Host "Both services started!" -ForegroundColor Yellow
Write-Host "  Web UI : http://127.0.0.1:8000"
Write-Host "  API    : http://127.0.0.1:8000/api/v1/health"
Write-Host "  AI GPU : http://127.0.0.1:8001/health"
Write-Host "Press Enter to stop both services..."
Read-Host | Out-Null

Stop-Process -Id $aiProc.Id -Force -ErrorAction SilentlyContinue
Stop-Process -Id $phpProc.Id -Force -ErrorAction SilentlyContinue

