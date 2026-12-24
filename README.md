# Arrival Desk Capture 0.2 — Android scanner laboratory

This package is the updated Android Studio/Gradle project, synthetic test harness, measured results and build workflow. It is an experimental update, not a production or signed release. Keep the 0.1 APK.

## What's new

- CameraX rear camera with independent one-in-flight MRZ, barcode and portrait workers. The camera keeps only the newest frame; MRZ is no longer blocked by the barcode reader or the old fixed 380 ms interval.
- MRZ engine selector: Adaptive (default), Grid, Grid flat, OCR-B (SmartScanner's OCR-B LSTM model using modern Tesseract4Android), and ML Kit Latin OCR.
- Adaptive runs one MRZ reader per fresh frame; a miss rotates to another reader and a useful candidate keeps that reader for the next frame. Always needs two consecutive matching readings and human visual review. A checksum does not validate names or identity. No automatic identity approval.
- Grid flat uses top/bottom margin background estimation to correct uneven illumination without inventing characters. Benchmark chose it at the 1100 px / 390k pixel cap.
- Barcode: bundled ML Kit detects supported QR and other code formats; ZXing fallback tries contrast stretching, inversion and 90-degree rotation only after misses. Untrusted code payloads render as text, never launch links.
- Portrait mode: single-face region detection and in-memory crop using ML Kit face detection. This does not identify anyone or match biometrics. Center a printed portrait, inspect the crop, tap Next to retake. File storage or OPERA transfer is not included yet.
- Export performance CSV: version, mode, engine, elapsed time and candidate-found boolean only. No document number, names, barcode payload or portrait bytes in exported metrics. Data clears on session pause/next; metrics are kept in bounded memory until the app closes.
- Debug application ID is com.arrivaldesk.capture.lab so it installs alongside 0.1 even if their debug signing keys differ. The original app/package is not overwritten.

## Build (fastest route: existing GitHub Actions)

1. Use the existing authorized Android source repository. Extract the ZIP and replace project contents with the contents of the included root folder, preserving .github/workflows/build-apk.yml. Do not upload guest records, old signing keys or private test photos.
2. Open Actions → Build Android scanner lab APK → Run workflow (or push to main).
3. The workflow installs SDK 35, JDK 17, Gradle 8.9, resolves dependencies from Google/Maven Central/JitPack, runs JUnit, assembles and signature-checks the debug APK, and uploads Arrival-Desk-Capture-v0.2-lab-APK.
4. Download the artifact and extract the APK. Check the workflow and SHA256SUMS before installing on your authorized Galaxy A54. Retain the 0.1 app.

Android Studio: open this root, configure JDK 17, Gradle 8.9, compile SDK 35 and build-tools 35.0.0. Run `./build.sh` with ANDROID_HOME configured, or use Gradle tasks `:app:testDebugUnitTest :app:assembleDebug`.

## Validation status

- All final Kotlin Android files and JVM unit test files were type-checked/compiled locally against actual Android SDK 35, Google ML Kit/CameraX/ZXing/Tesseract4Android library jars; 5 JUnit tests passed. The check used Kotlin 1.9.23 from Gradle's installed compiler with metadata-version checking skipped for the dependency classpath; the actual project uses Kotlin 2.0.21.
- The ZXing implementation, including contrast/inversion/rotation fallbacks, decoded the correct payload in 24/24 generated cases (6 formats x 4 conditions). Blank image rejected. These are digital inputs, not phone tests.
- Desktop MRZ benchmark evaluated candidate grid settings and Tesseract models with separate tuning and holdout data. See lab/results-v02, results-v03, results-v04. These do not measure Android end-to-end speed, ML Kit OCR, autofocus or Adamantus.
- The full Android Gradle assembly was attempted but not completed in the local environment because dependency resolution was blocked/very slow. No installable v0.2 APK is claimed or bundled unless a separate verified APK is delivered. Native camera, OCR-B runtime and portrait behavior require phone validation.
- The app deliberately avoids uploading identity data. Online development and model downloads may be used; offline operation is not a release criterion at this stage. Additional services should be assessed separately before transmitting guest data.

## First comparative test on your Galaxy A54

Use the same authorized fictional or public specimen documents for old APK, new APK and Adamantus. Compare:
- MRZ: TD1/TD2/TD3, normal lighting, shadow, blur, tilt, glare. Record start-to-candidate ms and exact full text; count wrong checksum-passing candidates, not only checksum errors.
- Barcode: QR, PDF417, Code 128, Data Matrix, Aztec, EAN13; test rotated and low contrast. Register exact decoded payload and time (do not click QR links).
- Portrait: single printed portrait, small/far, skew, dark, two faces, partial/clipped. Confirm crop and reject anything incorrect.
- Export performance CSV from v0.2 and put separately labeled outcome/time data into the lab for iteration. The telemetry alone cannot tell whether the result was correct.
- No real guest IDs in the development lab; get hotel approval before operational rollout. NFC, document-layout detection, exact field transfer and accessibility adjustments are deferred.

## Model provenance and dependencies

- SmartScanner Core, Apache-2.0 repository: https://github.com/newlogic/smartscanner-core
- Copied OCR-B model only: assets/tessdata/ocrb_int.traineddata; SHA256 8c2c04fb6f29daf307f9694eaddbc0fa241b60f14ce03bb4ab8a0cbaf994dabc. Repository license and notices included. Check model-specific upstream provenance before production redistribution.
- https://github.com/adaptech-cz/Tesseract4Android (4.9.0)
- https://github.com/zxing/zxing (3.5.3)
- https://developers.google.com/ml-kit/vision/face-detection/android (16.1.7), barcode-scanning 17.3.0 and text-recognition 16.0.1
- CameraX 1.4.1. AGP 8.7.3, Gradle 8.9, Kotlin 2.0.21, target/compile SDK 35, min 26.
