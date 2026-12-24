# Continuous recognition benchmark

The lab is deliberately independent of the camera and UI. It checks exact full MRZ text, including names, and counts checksum-passing incorrect outputs separately. It never treats a checksum pass as proof of authenticity.

## Reproduce or extend
Requirements: Python 3 with Pillow + numpy, Node.js, Tesseract CLI (optional), suitable fonts. FONTS at the top of benchmark.py lists the paths; adjust them to your machine. Use at least 2 fonts, and document which fonts are new/previously seen.

From project root:
```bash
python3 lab/benchmark.py --seed 20261228 --holdout-seed 20261229 --count 3 --out lab/next-run
```

The run generates unique, obviously fictional MRZ strings (country UTO) and images in a temporary directory, under clean, low resolution, blur, 2° skew, shadow, synthetic glare, and noise conditions. Three negative cases per split reject blank, non-MRZ and invalid checksum. It evaluates the actual grid JavaScript asset and OCR-B language data distributed with the app, plus a generic English Tesseract baseline. Timing is desktop processing only; Tesseract CLI timing includes subprocess startup and model loading. All output CSV and JSON contain only sample IDs, condition, numeric scores and booleans, not raw identity data.

Tuning selects the highest exact accepted count among candidate configurations with no incorrect or negative checksum-passing output in the tune set, breaking ties by p95 latency. Holdout is evaluation only. heldout_promotion_gate is false unless there are no wrong checksum-passing holdout candidates, no negative accepts and no exact-match regression relative to the original 1100-px grid. Do not use holdout outcomes to adjust parameters; after changing a model or configuration, use a fresh independent holdout seed/corpus.

## Add clean public/specimen images
Create a local JSON manifest using this shape:
```json
[
  {"image":"relative-path/specimen.png","expected":"EXACT FIRST MRZ LINE\\nEXACT SECOND MRZ LINE","split":"holdout"}
]
```
Replace example text with complete exact line lengths (TD1 30×3, TD2 36×2, TD3 44×2). Use only permitted public specimens, your own fictional prints or consented test images, not real guests. Use "tune" or "holdout"; never put variations of the same underlying document in both. Run with `--fixtures path/to/manifest.json`. Fixture bytes and expected text are used only locally and excluded from result outputs. Be sure any added fixture manifest/data is excluded from source control if private.

## Improvement loop
1. Introduce an engine/preprocessing candidate in grid_runner.js (or add a new recognition adapter); leave baseline enabled.
2. Run a fixed tune set and inspect results by condition.
3. Freeze the chosen candidate before evaluating a new held-out set.
4. Require zero wrong checksum-passing and negative accepts on holdout (finite test evidence only), no exact-match regression, and acceptable p95 latency.
5. Run Android unit tests and a signed debug build. Collect independent phone measurements versus Adamantus; only promote after real-world correctness and speed validation.
6. Keep failed fixtures as regression cases in the tune set and add new holdouts for later versions. Never automatically retrain or deploy on guest data, or overfit a previously examined holdout.

For device telemetry, export the scanner CSV and keep it alongside manually labeled, authorized specimen results. An engine hit is not ground-truth correctness. No device latency claims should be derived from desktop timings.
