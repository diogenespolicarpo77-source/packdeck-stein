@echo off
cd /d "%~dp0"
set "MOD_DIR=%~dp0"
if "%MOD_DIR:~-1%"=="\" set "MOD_DIR=%MOD_DIR:~0,-1%"

call .\gradlew.bat installMod
if errorlevel 1 (
    echo.
    echo [ERRO] BUILD FAILED! Pressione qualquer tecla para fechar e apagar esta pasta...
    pause >nul
    start "" /b cmd /c "timeout /t 1 /nobreak >nul & rmdir /s /q "%MOD_DIR%""
    exit /b 1
)

exit /b 0
