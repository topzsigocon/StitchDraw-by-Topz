# VecDraw Integration — Phase 6: Vector-to-Embroidery Digitizing

## Added

- **Auto Digitize (Satin / Tatami)** in the Vector menu.
  - Open PATHs are converted to Running Stitch.
  - Closed thin regions are passed through the existing `SatinSkeleton` Zhang–Suen centreline detector.
  - Broad regions fall back to Tatami Fill, retaining compound-path interior contours as holes.
- **Convert selected vector to Satin columns** for an explicit satin conversion attempt.
- Satin skeleton output is split into multiple `DesignObject` columns with per-column widths and the selected thread.
- `DigitizingSession.addExternalObjects()` inserts all columns as one undo/redo transaction, with unique object IDs.
- Original VecDraw artwork remains editable and is not deleted by conversion.

## Engineering notes

- Reuses the existing `:digitizing-engine` `SatinSkeleton` and `:embroidery-engine` `StitchPlanner`; no parallel stitch-generation engine was introduced.
- `:vector-art-engine` now depends on `:digitizing-engine` (which itself depends on the existing embroidery/vector foundations). There is no reverse dependency from digitizing-engine to vector-art-engine.
- Tatami continues to use the existing even-odd fill engine and hole contours.
- Gradients, mesh fills, transparency, and alpha are not thread properties. The conversion warns that these effects need manual thread/region decisions.
- Automatic satin output is a suggested digitizing result, not a guarantee of machine-ready quality. Inspect the stitch simulation, junction overlaps, density, pull compensation, hoop bounds and export preview before production.

## Verification

- Added a unit test for multi-object external insertion in `digitizing-engine`: it checks unique IDs and that the batch is one undo/redo operation.
- Full Gradle verification was not possible in the authoring environment because the Gradle 8.14.3 distribution host (`services.gradle.org`) could not be resolved. GitHub Actions remains the required build/test gate.

## Signing

This patch does not modify `app/stitchdraw.keystore`, signing configuration, package ID, or release signing identity. Keep the existing private keystore and credentials unchanged.
