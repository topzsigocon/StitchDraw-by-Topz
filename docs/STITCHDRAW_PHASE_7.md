# StitchDraw by Topz — Phase 7: Professional Stitch Editing Foundation

This additive update introduces a validated, immutable professional stitch-parameter editor model.

## Included
- Per-object and multi-selection parameter editing.
- Stitch length, density, satin width, fill angle, underlay enable/disable, and pull compensation.
- Angle normalization to 0–180 degrees.
- Locked-layer protection and reporting of stale/missing object IDs.
- Immutable design replacement, suitable for one-step workspace undo/redo integration.
- Unit tests for settings, geometry preservation, locked layers, and invalid values.

## Integration notes
- Additive source file under `embroidery-engine`; no existing model or file format is rewritten.
- The settings map directly to existing `StitchParams`, so existing `.STD` serialization remains the source of persistence.
- The current stitch generators expose a single underlay toggle. This phase intentionally does not claim separate center-walk / edge-walk / zigzag underlay algorithms; those require a later generator-level implementation and dedicated stitch simulation tests.
- UI panels can call `ProfessionalStitchEditor.apply(...)` and record the returned `design` as one undo transaction.

## Safety
No keystore, signing configuration, Gradle wrapper, workflow, or existing project file is included in this patch. Apply it over the current repository root; do not replace the repository with this patch archive.
