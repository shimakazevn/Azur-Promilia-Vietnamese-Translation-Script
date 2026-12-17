@echo off
chcp 65001 >nul
cd /d "%~dp0"

echo ==================================================
echo   Azur Promilia VI - One-Click Update Pipeline
echo ==================================================
echo.
echo [1/2] Kiem tra (Dry-run)...
python tools/update_release_pipeline.py --fetch-cdn --dry-run
if errorlevel 1 (
    echo.
    echo [LOI] Dry-run that bai. Vui long xem thong bao loi o tren.
    pause
    exit /b 1
)

echo.
echo [2/2] Dang chay Pipeline Update + Build + Publish...
python tools/update_release_pipeline.py --fetch-cdn --version auto --publish
if errorlevel 1 (
    echo.
    echo [LOI] Pipeline that bai!
    pause
    exit /b 1
)

echo.
echo [HOAN TAT] Da cap nhat va publish thanh cong!
pause
