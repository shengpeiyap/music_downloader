@echo off
setlocal
cd /d "%~dp0"

if not exist ".venv\Scripts\python.exe" (
  echo Create the project environment first by running start.bat.
  exit /b 1
)

".venv\Scripts\python.exe" -m pip install -r requirements-build.txt
if errorlevel 1 goto :error

".venv\Scripts\python.exe" -m PyInstaller --noconfirm --clean --onedir --windowed ^
  --name MusicDesk --icon icon.ico --add-data "index.html;." --add-data "i18n.js;." --add-data "library_sort.js;." --add-data "web;web" --add-data "icon.ico;." --add-data "default_song_img.png;." --add-data "THIRD_PARTY_NOTICES.txt;." ^
  --collect-all imageio_ffmpeg --collect-all PIL --collect-all mutagen ^
  --collect-all musicbrainzngs --collect-all music_tag --collect-all webview --collect-all ytmusicapi ^
  --collect-all faster_whisper --collect-all ctranslate2 launcher.py
if errorlevel 1 goto :error

".venv\Scripts\python.exe" -m PyInstaller --noconfirm --clean --onedir --console ^
  --name yt-dlp --collect-all yt_dlp --collect-all yt_dlp_ejs yt_dlp_launcher.py
if errorlevel 1 goto :error

".venv\Scripts\python.exe" -m PyInstaller --noconfirm --clean --onedir --console ^
  --name spotdl --collect-all spotdl --collect-all pykakasi --collect-all ytmusicapi spotdl_launcher.py
if errorlevel 1 goto :error

rem Folders, not single files: those unpack themselves on every start, about five seconds each time.
xcopy /e /i /y /q "dist\yt-dlp" "dist\MusicDesk\yt-dlp" >nul
if errorlevel 1 goto :error
xcopy /e /i /y /q "dist\spotdl" "dist\MusicDesk\spotdl" >nul
if errorlevel 1 goto :error

".venv\Scripts\python.exe" package_portable.py
if errorlevel 1 goto :error

echo.
echo Build complete: dist\MusicDesk\MusicDesk.exe
echo Portable package: dist\MusicDesk-portable.zip
exit /b 0

:error
echo Build failed. Review the error above.
exit /b 1
