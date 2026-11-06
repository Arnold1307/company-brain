# Drift evaluation corpus

The repository contains 40 fully synthetic cases: 20 expected no-finding cases and five examples for each finding type. The examples are deliberately small and contain no customer or repository content.

Run the offline harness from `backend` with:

```powershell
./mvnw verify -Peval
```

This profile runs a deterministic no-finding baseline and writes `backend/target/eval/drift-report.md`. The report gives overall accuracy and per-type precision/recall. Since its predictor always returns no finding, it is a baseline for validating fixture loading, metric calculation and report generation; it is **not** an evaluation of the configured model. Ordinary `./mvnw verify` does not enable this report test.

No live provider is called by the profile. A live model evaluation is intentionally not run here because it needs an explicitly approved provider, credentials and cost budget. Before enabling one, wire an explicit `Predictor` adapter to `FindCandidates`, `DriftAnalyzer` and `EvidenceValidator`; load model settings from `open-brain.yaml`, require a separate opt-in, and retain the same evidence validation. Do not put credentials in the fixtures or report. Add reviewed, privacy-cleared cases from real work only after this synthetic baseline is stable.

The 0.90 contradiction precision target applies to a live-model evaluation and must not be inferred from the offline baseline report.
