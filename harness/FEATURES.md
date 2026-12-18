# QP-CAT feature map

Read on 2026-12-01 (re-checked 2026-12-09: no later commit touches the menu, labels, dialogs or scripting classes) from the working tree at version `0.26.0-dev.8` (`build.gradle.kts`):
the menu built in `QpcatExtension.addMenuItem`, its labels in
`src/main/resources/qupath/ext/qpcat/ui/strings.properties`, the buttons that open their own
windows in `ui/`, the preference categories in `QpcatPreferences`, and the public static
methods in `scripting/`. The menu tree in `documentation/README.md` ("The menu") matches the
code as of this reading.

Scenarios are in this folder (`harness/`); how to run each is in
[`README.md`](README.md).
"Calls `X`" means the scenario calls the method behind the button, not the dialog. Unit
tests are not counted as coverage here, except tier-3 FX tests that drive a real window.

**Totals: 42 features. 12 covered, 26 uncovered, 4 manual.**

No maintenance pass has been run against this map yet. The dates in the scenario index
at the end are the last recorded passes in `harness/README.md`.

## Extensions > QP-CAT (top level)

| # | Feature | Driven by | Proof | Status | Gaps / notes |
|---|---|---|---|---|---|
| F1 | Find cell populations (clustering)... | `QpcatOpenImageWriteBackScenario`, `QpcatValidationScenario`, `QpcatAutocorrProbeScenario`, `QpcatImportedIdentityScenario` (all call `ClusteringWorkflow.runProjectClustering`); `QpcatTicksReopenScenario` (opens the real `ClusteringDialog`) | Every cell carries a new cluster label in the viewer and on disk, viewer and file agree, the open image is not marked unsaved; repeated object ids are refused before any work; a reopened dialog has the last run's measurement ticks | covered | The dialog's Run button is never pressed: scenarios build `ClusteringConfig` themselves, so a control that fails to reach the config would go unseen. An MCP run (open the dialog, set k, Run, read classes back with `qupath_run_groovy`) would close that. |

## Extensions > QP-CAT > Classify cells

| # | Feature | Driven by | Proof | Status | Gaps / notes |
|---|---|---|---|---|---|
| F2 | Label cells by marker rules (phenotyping)... | -- | -- | uncovered | Disabled with no project open. Only the batch path checks rule names (F41). Manual queue, Windows: "Phenotyping class conditions on Windows: the chooser, the Class column, a saved rule set"; "Compute Thresholds on a Windows machine with 0.24.1"; "QP-CAT threshold preview on a real whole slide and on Windows". |
| F3 | Classify cells by appearance (deep learning)... | -- | -- | uncovered | Train, apply, save/load model, evaluate, "Review Uncertain Cells..." all undriven. Manual queue: "QP-CAT Review Uncertain Cells on real cells, and on Windows"; "Feature extraction with the DINOv2 ViT-L model". |

## Extensions > QP-CAT > Explore & spatial

| # | Feature | Driven by | Proof | Status | Gaps / notes |
|---|---|---|---|---|---|
| F4 | Quick clustering presets > Quick Leiden (auto), Quick KMeans (k=10), Quick HDBSCAN (auto), Quick Delaunay (Leiden + Delaunay smoothing), Quick Delaunay (custom)... | -- | -- | uncovered | One code path (`QpcatExtension.runQuickCluster`) with preset parameters. The Delaunay presets read `qpcat.spatial.*` preferences; nothing checks that they do. |
| F5 | Map cells in 2D (UMAP / PCA / t-SNE)... | -- | -- | uncovered | Manual queue, Windows: "UMAP on the GPU from the Windows QuPath (WSL2) and the dialog tick". |
| F6 | Plot & gate cells (2D)... | `QpcatExportAndGateScenario` (calls `GateStore`, `GateApplier`); FX tests `GateInteractionTest`, `GateReplayTest` (real panel, synthetic clicks) | A CD3/CD8 quadrant gate holds 471 cells, saves, reloads, selects the same cells, is refused on a different Y measurement; assigning a class reaches all 471 across 3 images, confirmed by re-reading the project from disk | covered | `PlotAndGateDialog` itself is never opened by a scenario. |
| F7 | Find cellular neighborhoods (spatial niches)... | -- | -- | uncovered | Records a workflow step; nothing reads it. Manual queue: "CN neighbour search with n_jobs=-1 inside the real Appose worker" (waits on an Appose update). |
| F8 | Spatial statistics on existing clusters... | `QpcatSpatialShotScenario` (calls `PostHocSpatialWorkflow`, opens `SpatialStatsSummaryDialog` and one image's results window) | No image is skipped; the summary window appears; the image's window has a "Ripley L" tab; both snapshots are non-blank | covered | The statistics' values are not asserted, only that every window produced a result. The dialog's "Run spatial statistics" button is not pressed. |

## Extensions > QP-CAT > Results & populations

| # | Feature | Driven by | Proof | Status | Gaps / notes |
|---|---|---|---|---|---|
| F9 | View Past Results... | `QpcatDialogShotScenario` with a `<figure>=<result>=<tab>` spec (opens the real chooser) | The chooser appears, offers the named result, and the reopened tab renders non-blank | covered | Runs only when given a saved-result spec; the repo has no fixed invocation. |
| F10 | Manage Saved Results... | -- | -- | uncovered | Multi-delete writes to disk; worth a scenario on a project copy. |
| F11 | Modify cell populations (rename, merge, split, sub-cluster)... | -- | -- | uncovered | Rename, Merge Selected, Sub-cluster, Split, Step back, "Put this version on the cells". |
| F12 | Analyze current cell classifications... | -- | -- | uncovered | Read-only path (`ClusteringDialog.forExistingClassifications`). |
| F13 | Apply saved result to detections... | `QpcatDialogShotScenario` spec `apply:ns:<result>` (calls `SavedResultApplier.apply`); `QpcatImportedIdentityScenario` (refusal path) | Cells matched and 0 unmatched across the project; on an image with repeated ids the image is refused, left unchanged, and the report says "not changed" | covered | `ApplySavedResultDialog` is not opened. |
| F14 | Import labels and measurements from AnnData (.h5ad)... | -- | -- | uncovered | Manual queue, Windows: "AnnData round trip on Windows, with a file from your own Python". A Linux round trip (F17 then F14) is scriptable. |
| F15 | Apply cluster color palette... | -- | -- | uncovered | Manual queue: "QP-CAT: a 40-cluster legend with the new second ring of colors" (reads the legend, not the palette dialog). |

## Extensions > QP-CAT > Export

| # | Feature | Driven by | Proof | Status | Gaps / notes |
|---|---|---|---|---|---|
| F16 | Export figures (batch)... | -- | -- | uncovered | File count, names and sizes are scriptable; legibility is not. Manual queue: "Violins are legible at 300 DPI"; "BINA guide: read the regenerated QP-CAT figures". Same engine as F40. |
| F17 | Export cells for Python / scanpy (AnnData)... | -- | -- | uncovered | See F14. |
| F18 | Export cell crops + feature table (TraitHorizon / CSV)... | `QpcatExportAndGateScenario` (calls `CropTableExporter`); `QpcatDialogShotScenario` spec `crop-table` opens the dialog | Every rule of TraitHorizon's contract on real output (filename first, unique columns and filenames, no empty cell, all values numeric, every crop on disk); no BOM in TSV, BOM in CSV; crops decode and are not blank; same seed gives a byte-identical table; a measurement on no cell is named in the error | covered | Manual queue: "Crops + feature table: does TraitHorizon actually open it?" (outside tool). |
| F19 | Export clustered cells for VEST (3D viewer)... | -- | -- | uncovered | Writes `embedding.csv` + crops; "Open in VEST" launches an outside viewer. |
| F20 | Stop VEST viewer | -- | -- | uncovered | Two outcomes (stopped / none running), both notifications. |

## Extensions > QP-CAT > Setup & help

| # | Feature | Driven by | Proof | Status | Gaps / notes |
|---|---|---|---|---|---|
| F21 | Set up analysis environment (first run)... | -- | -- | uncovered | Hidden once the environment exists. Every Python scenario assumes a built environment and calls `ApposeClusteringService.initialize`, which is not this dialog. A run under a separate home folder is possible, but QuPath then offers to remove the "previous" environment, and that prompt points at the real one. |
| F22 | Python Console | -- | -- | uncovered | |
| F23 | Clear cell connections... | -- | -- | uncovered | Same action as `SpatialConnectionsScripts.clearConnections` (F39). |
| F24 | System Info... | -- | -- | uncovered | Shown once the environment is ready. |
| F25 | Rebuild analysis environment | Manual queue: "Shared Appose copies: the Windows file-lock advice and the .pixi rename fallback" | A person sees the rebuild finish, or the file-lock advice on Windows | manual | Destroys the environment every Python scenario needs, and the failure it guards against is Windows-only. |
| F26 | Documentation (How-to guide)... | `tools/check_doc_links.py`, `DocLinkAnchorsTest` (every `QpcatDocLinks` call site in the Java) | The page each in-app link opens exists, and its anchor matches a heading | covered | The browser opening is not checked. |
| F27 | Report a Bug... | Manual queue: "Deploy the bug-reporter Cloudflare Worker, then file a test report from each extension"; "Report a bug: every note wraps in full, in light and dark themes" | A test issue appears on GitHub; the notes are readable in both themes | manual | Needs the deployed Worker (outside service). |
| F28 | MCP server for AI agents (off / ON - port N) | `QpcatMcpScenario` (calls `McpServerController.start`, then the stand-alone Python client) | list -> explain_prompt -> set_explanations writes the bundle to the saved JSON with the right hash; refusals are answered and audited; overwrite is audited; the rate limit answers at 120; changing project stops the server; with `--policy-disabled` start() refuses | covered | Manual queue: "QP-CAT MCP server: the clients nobody has connected, and the idle stop"; "QP-CAT MCP server on the jpackaged runtime, and the Windows firewall". |
| F29 | Show MCP server window (address and token) | FX test `McpServerWindowTest` | The window renders both server states; the menu tick and text follow the server | covered | Manual queue, screenshots: "QP-CAT MCP server: two documented screenshots not yet taken". |

## Windows opened from inside a dialog

| # | Feature | Driven by | Proof | Status | Gaps / notes |
|---|---|---|---|---|---|
| F30 | "Choose k..." button (clustering dialog) | Manual queue: "Choose k on a real panel: do the three statistics agree, and is the sweep fast enough?" | A person judges agreement and speed on real data | manual | That the sweep runs and returns three curves is scriptable and is not checked. |
| F31 | Results window: Neighborhood Enrichment, Spatial Autocorrelation (Moran's I) and Geary's C tabs from a clustering run | `QpcatAutocorrProbeScenario` (calls `runProjectClustering`, then `AutocorrTables`) | All three payloads arrive; on a multi-image run the Moran's I consistency count covers every image | covered | Payload level, not the tab. Manual queue: "Moran's I on a real marker panel, now that the tab can appear at all". |
| F32 | Results window: Validation tab (stability across seeds, agreement with known classes) | `QpcatValidationScenario` (calls `runProjectClustering` with both checks on) | Both checks arrive; six runs compared; compared + excluded = every cell, excluded = cells with no ground truth; compared against the true types; checks saved with the result | covered | The tab's rendering is not checked. |
| F33 | Results window: figure tabs (Heatmap, 2D embedding, Composition by image / group / annotation / class / area, 3D View, Representative cells, Marker Fingerprints, Cluster confidence, Marker Rankings, Summary) | `QpcatDialogShotScenario` renders any of them to PNG for reading; manual queue: "The heatmap colour maps...", "Composition by group on a real cohort...", "Cluster confidence on real tissue...", "The Dotplot caption on a real panel...", "QP-CAT imported-data fixes: the views nobody has looked at" | A person reads the figure | manual | FX tests cover pieces (`ClusterConfidencePanelTest`, `ClusterGroupComparisonPanelTest`, `CompositionPieColorsTest`, `MarkerFingerprintSpinnerTest`). Counts behind each tab could be asserted and are not. |
| F34 | Results window: Ripley L and Co-occurrence (pairwise, one vs rest) tabs from a clustering run | -- | -- | uncovered | F8 renders Ripley L from the post-hoc path only. Manual queue: "Co-occurrence on real data: matrix radius, curves, and the corrected labels". |
| F35 | Results window: "Cluster Explainer (LLM) [Experimental]" tab with an API-key provider | -- | -- | uncovered | The MCP provider is covered through F28 and `ClusterExplainerPanelMcpTest`. A key-based provider needs a credential and has no manual queue item; add one. |
| F36 | Edit > Preferences: "QP-CAT: Run Clustering", "QP-CAT: Run Phenotyping", "QP-CAT: Autoencoder Classifier", "QP-CAT: [Experimental] LLM Cluster Explainer", "QP-CAT: Python environment" | -- | -- | uncovered | A preference round trip is scriptable. Manual queue, Windows: "Preference page and dialog text after the American-spelling pass". |

## Scripting and command line

| # | Entry point | Driven by | Proof | Status | Gaps / notes |
|---|---|---|---|---|---|
| F37 | `SpatialGraphScripts.buildGraph(Map)`, `buildGraph()` | -- | -- | uncovered | `SpatialGraphScriptsTest` pins option keys only; nothing runs it against a project. |
| F38 | `SpatialStatsScripts.ripley`, `gearyC`, `moranI`, `coOccurrence`, `neighborhoodEnrichment` | -- | -- | uncovered | `SpatialStatsScriptsTest` pins names and option keys only. |
| F39 | `SpatialConnectionsScripts.pushConnectionsToViewer`, `applySameClassFilter`, `clearConnections` | -- | -- | uncovered | `SpatialConnectionsScriptsTest` is a unit test. |
| F40 | `FigureExportScripts.exportFigures(Map)` | -- | -- | uncovered | `FigureExportScriptsTest` pins option keys only. See F16. |
| F41 | YAML batch, dry run: `QuPath script qpcat_batch.groovy --args config.yaml --args=--dry-run`, or `YamlBatchScripts.runBatch([config: ..., dryRun: true])` | `QpcatBatchDryRunScenario`, `QpcatImportedIdentityScenario` (call `YamlBatchOrchestrator.runBatch` with dry run on) | A bare marker name stops the run (exit 2) with E010 listing its measurements; an omitted measurement list prints the default; one image name selects one image; repeated ids give E027; same-named images give E024 | covered | Neither goes through the shipped `qpcat_batch.groovy` or `YamlBatchScripts`, so argument parsing on that path is unchecked. |
| F42 | YAML batch, real run (same entry points without dry run) | -- | -- | uncovered | Nothing runs a batch to completion and reads the results back. |

## Scenario index

Which features each scenario reaches, and its last recorded pass in `harness/README.md`.

| Scenario | Features | Last recorded pass |
|---|---|---|
| `QpcatBatchDryRunScenario` | F41 | 2026-11-24, `qupath-work/bina-clustered` |
| `QpcatImportedIdentityScenario` | F1, F13, F41 | 2026-11-24, `qupath-work/bina-clustered` |
| `QpcatTicksReopenScenario` | F1 | 2026-10-19, against 2b9c290 |
| `QpcatAutocorrProbeScenario` | F1, F31 | not dated (Moran's I finding written up 2026-10-11) |
| `QpcatValidationScenario` | F1, F32 | not recorded |
| `QpcatOpenImageWriteBackScenario` | F1 | not dated ("all five pass now") |
| `QpcatExportAndGateScenario` | F6, F18 | not dated (40 checks) |
| `QpcatDialogShotScenario` | F9, F13, F18 (dialog only), F33 (renders) | not recorded |
| `QpcatSpatialShotScenario` | F8 | not recorded |
| `QpcatMcpScenario` | F28 | not recorded |
| `InjectSingleImageGradient.groovy` | none directly; prepares a known-answer measurement for F31 | not applicable |

## Biggest gaps, by what a user would lose

1. **F2 phenotyping** and **F3 autoencoder**: the second of the two top-level jobs QP-CAT
   is for has no end-to-end check at all.
2. **F42 real YAML batch**: the headless path users put in CI is checked only up to the
   dry run.
3. **F11 Modify cell populations** and **F10 Manage Saved Results**: both write to the
   project or delete saved results, and neither is driven.
4. **F1 dialog wiring**: every clustering scenario bypasses the dialog, so the controls
   that build the config are unchecked. The MCP driver is the cheapest way to cover it.

## Pass log

| Date | Build | Result | Mismatches (class: what was done) |
|---|---|---|---|
| -- | -- | no pass yet | -- |

Convention: "Feature maps" in `tools/qp-harness/README.md` of the QPSC monorepo.
