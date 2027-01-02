# Contributing to MusicDesk

Thanks for considering a contribution. MusicDesk is an early-stage project; small, reviewable changes are easiest to validate.

## Before you start

- For bugs, search existing issues and use the bug report template.
- For larger changes, open an issue first to discuss scope and compatibility.
- Do not include copyrighted media, credentials, private user data, signing keys, or downloaded audio in issues or pull requests.

## Run from source

### Windows

Requires Python 3.12 or newer. `start.bat` prepares everything and opens MusicDesk in the browser; `start_lan.bat` also lets a paired phone connect and shows the address and token to enter there. By hand:

```powershell
python -m venv .venv
.\.venv\Scripts\Activate.ps1
python -m pip install -r requirements.txt
python app.py
```

Then open <http://127.0.0.1:8765>. For the desktop window with floating lyrics, install `requirements-build.txt` as well and run `python launcher.py`.

The service listens on this computer only, unless it is started for the local network. That mode is for a private Wi-Fi you trust. Never open its port to the internet.

### Android

Requires JDK 17, Android SDK Platform 36, and Python 3.14 for Chaquopy.

```powershell
cd android
.\gradlew.bat assembleDebug
```

Debug builds install beside the released app and keep their own data. Never commit a signing key or password.

### Changing the page

`index.html`, `web/` and `i18n.js` in the root folder are the originals. Copy them to the Android app after every change:

```powershell
python tools/sync_android_assets.py
```

## Development checks

The Python tests use the root `requirements.txt`, and the page tests need Node.js 20. Run these from the repository root before submitting:

```powershell
python -m unittest test_app -v
python -m unittest discover -s android/app/src/test/python -v
python tests/test_batch_queue.py
python tools/sync_android_assets.py --check
Get-ChildItem tests\*.js | ForEach-Object { node $_.FullName; if ($LASTEXITCODE) { throw $_.Name } }
```

For Android UI or Java changes, also run the unit tests and build the app:

```powershell
cd android
.\gradlew.bat testDebugUnitTest assembleDebug
```

Include the commands you ran and their results in the pull request. If a check cannot run locally, state why. Keep changes focused and add regression coverage for behavior changes.

## Pull requests

- Explain the user-visible problem and proposed change.
- Note affected platforms (desktop, browser, Android) and any migration or compatibility impact.
- Include screenshots for UI changes where useful, without private data.
- Update user-facing documentation when behavior or setup changes.
- When you add or remove a dependency, update `THIRD_PARTY_NOTICES.txt`.
- Never commit build outputs, generated APKs, local settings, personal credentials, or signing material.

By participating, you agree to follow the [Code of Conduct](CODE_OF_CONDUCT.md).
