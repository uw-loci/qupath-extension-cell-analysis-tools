# Changelog

All notable changes to QP-CAT (Cell Analysis Tools for QuPath) are recorded here.

The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/); QP-CAT is in pre-release so no formal semver compatibility commitment is made yet. Breaking changes within `0.x` are called out explicitly.

## [Unreleased]

### Added

- **UMAP on the GPU.** With the **GPU (RAPIDS): Python** preference set, the Clustering dialog
  (for any algorithm) and **Map cells in 2D...** offer **UMAP on the GPU (RAPIDS)**: cuML's UMAP
  in the same RAPIDS environment as the GPU graph, as its own process, on the matrix and with the
  settings the CPU UMAP uses (2D or 3D); cells with identical measurements share one point. The
  *UMAP speed vs reproducibility* setting applies unchanged: seeded, the GPU layout repeats bit
  for bit on one card (measured from 11,306 to 4 million cells); it is a different layout from the
  CPU's. Measured on a 16 GB RTX 5060 Ti under WSL2 (25 features, `n_neighbors` 15): 1 million
  cells in 35 s seeded or 28 s unseeded against 5.1 min for the CPU on 16 threads; 2 million in
  1.9 min / 48 s against 8.7 min; 4 million in 6.5 min / 87 s. Any failure runs UMAP on the CPU
  with a notification, and the run record's embedding `execution` line names the device (or
  `cpu (gpu requested; <reason>)`). Batch files: `embedding_backend: gpu` on the `clustering`
  block (W015 when the embedding is not UMAP). The pre-run check estimates the card and host
  memory. The two GPU preferences are now named **GPU (RAPIDS): Python** and **GPU (RAPIDS):
  scratch folder** (their keys are unchanged). Setup: *UMAP on the GPU*.

- **Non-square pixels are reported in runs that measure distances.** Cellular neighborhoods,
  spatial statistics and clustering with spatial smoothing, BANKSY or spatial analysis note the
  images whose pixel width and height differ by more than 1 %, with both sizes, and say that
  distances use the average of the two (QuPath's own convention); nothing changes in the numbers.

- **Every run checks the data it reads before any work (input audit).** Clustering (dialog,
  presets, sub-clustering, existing labels, batch), phenotyping (dialog and batch), cellular
  neighborhoods, spatial statistics, AnnData export and import, VEST export and crop/table
  export all make one check of the loaded objects: objects without an outline, detections that
  repeat an object id, cells on several z-slices or time points, tiles among the cells,
  same-named images, look-alike or reserved measurement names and class names spelled like
  "no class". What would change a result stops the run with one message; the rest is shown
  (a **QP-CAT - Clustering - About the input data** box before clustering, the completion
  message or results summary elsewhere), printed as `W014` by the batch, and saved with a
  clustering result (`inputNotes`, results window, run record). The batch dry run makes the same
  check (`E027` refuses, `W014` notes). The table is in Troubleshooting, "What QP-CAT checks
  before a run".

- **Saved clustering configurations and phenotype rule sets can be deleted.** **Load Config...**
  (Clustering) and **Load Rules...** (Phenotyping) now open a list of the saved names instead of
  a drop-down, with a **Delete** button beside it. Select a name, click Delete, and confirm
  ("Delete the saved configuration 'X'? This cannot be undone."); the file is removed from the
  project and the list is re-read. Load, or a double-click on a name, loads it as before.
  Until now a saved name could only be removed by deleting its file by hand.
- **Phenotyping rules can match one component of a composite classifier's class.** Next to
  "class is" and "class is not", **+ Add class condition...** now offers **has component** and
  **lacks component**: QuPath writes a composite classifier's output as `CD45: Ki67`, so a rule
  for "CD45+ and Ki67-" is `has component CD45, lacks component Ki67`, with the marker gates left
  at `--` (a class condition now counts as a condition, in the dialog and in batch files),
  instead of one whole-name condition per derived class. The chooser lists the
  components found in the project's classes, the Class column shows them, saved rule sets keep
  them, and batch files write them as `class_has` / `class_lacks` (#28).
- **A banner when the open image and its saved copy disagree.** The Clustering, Phenotyping
  and Cellular Neighborhood dialogs keep a one-line strip above their scrolling content that
  appears when the project's saved copy of the open image changed while it was open (a script
  run for the project, another QuPath) or when the viewer has unsaved edits, with QuPath's own Save and
  Reload (which side to keep is the user's call) and an Ignore button. Checked when a dialog opens or regains focus, never
  polled. Asked for after a working-group member removed cells with a script run for the
  project and the dialog, reading the viewer, still counted them.
- **Neighbor graph and Leiden on the GPU (RAPIDS), optional.** A Leiden run can build its
  neighbor graph on the GPU and partition it with cuGraph in a separate RAPIDS environment you
  install from the shipped manifest (`documentation/gpu-graph/`), on Linux or inside WSL2 from a
  Windows QuPath; the matrix, the graph and the labels cross as files. Two new preferences under
  QP-CAT: Python environment (the environment's Python and a scratch folder), a tick in the
  Clustering dialog that appears once the Python is set, `graph_backend: gpu` in batch files, a
  card-memory estimate in the pre-run check, and a CPU fallback with the reason in a
  notification and the run summary. Details, measurements and limits in Setup.

### Changed

- **The environment location is offered before every first download.** A script or batch run
  that would build the Python environment for the first time now asks first, showing where it
  will go with **Change...** / **Use default** (headless runs build at the configured location
  as before). **Open in VEST** asks the same before its first ~165 MB download, and the VEST
  environment now follows the clustering environment's location instead of always going to the
  home folder (its own location, if changed in that question, is kept separately, so it never
  moves the clustering environment). With a chosen location, pixi's download cache goes in
  `pixi-cache` beside the environments. The setup window uses the same location row as the other
  Appose extensions.

- **The GPU graph and Leiden now run as two processes, with NN-descent above 400,000 cells.**
  Based on the GPU pipeline benchmarked by Clement Cazorla (INSERM): the neighbor graph and
  Leiden each run in a fresh process, so the search's card memory is free before Leiden starts;
  above 400,000 cells the search is NN-descent (cuVS, through rapids-singlecell) instead of
  IVF-flat, with his checks on the result; the graph reaches cuGraph as a sparse matrix (CSR)
  rather than an edge list; and on native Linux a Leiden step that runs out of card memory is
  retried once with CUDA managed memory (WSL2 cannot do that, so there the run falls back to
  the CPU with the reason). Each partition's modularity is also recomputed from the graph and
  logged beside cuGraph's own figure, which can be higher than the partition really has. Two
  deliberate departures from his version, both measured on a 16 GB card at k=50: the CSR is
  handed to pylibcugraph directly rather than through `cugraph.Graph.from_cudf_adjlist`,
  which kept a second copy of the graph on the card (37 against 57 bytes per nonzero at the
  Leiden peak, 2 million cells, same partitions); and the exact brute-force search is kept up
  to 400,000 cells (it was 200,000), because there it is the faster of the two and repeatable.
  **NN-descent is not repeatable:** two runs above 400,000 cells share about two thirds of
  their neighbor lists, and on the 11,306-cell synthetic ground-truth set two NN-descent runs
  agree at ARI 0.83 where the exact search agrees at 1.0. The run summary's graph note now
  names the search and whether it repeats, and the memory mode. The pre-run check's card
  estimate drops from 60 to 45 bytes per nonzero and its host-RAM estimate rises from 40 to
  47, both from a new measurement of this path at 0.5-3 million cells; under WSL2 host RAM is
  the practical ceiling (near 4 million cells at k=50 on a 19 GB WSL2). With nothing else
  running (measured on the version with the adjacency-list hand-over, otherwise the same):
  55 s at 1 million cells and 2.6 min at 3 million, against 70 s and 5.3 min before.

- **Every class name QP-CAT writes passes one check.** A name you type (a rename or merge in
  Modify cell populations, a gate's class, a phenotype cell type, an answer in the
  uncertain-cell review) is refused when it is empty, holds a line break or tab, holds `:`, or
  is `Unclassified`, `Unknown` or `(Unclassified)` in any capitalization; the message says why
  and, for a colon, what QuPath would have made of it, and the box is prefilled with a spelling
  that works (`CD8:T` becomes `CD8-T`). A name that comes from data (an AnnData category, a
  saved result, the classifier, the LLM explainer's suggestions) keeps QuPath's meaning of `:`
  and is stored in QuPath's spelling (`CD8:T` is saved as `CD8: T`); an unusable one (`A::B`,
  a line break) is refused with a message before any cell changes. Phenotype cell types are
  checked the same way in the dialog, in batch files (the dry run reports **E026**) and in
  saved rule sets, and two that
  differ only in capitalization (`CD8`, `cd8`) are refused. Rules in *Names you can give a
  class* in `clusters.md`.
- **The Autoencoder classifier refuses a real class called `Unclassified`** in its training
  labels (on a detection, a locked annotation or a point), because it uses that word for cells
  with no class, and a cell it predicts as `Unclassified` is now left with no class rather than
  given a class of that name. The uncertain-cell review no longer offers `Unclassified` as an
  answer.

- **Clustering runs: one pixel size rule for spatial outputs, and a current-image run is now in
  microns.** Checked what a run did with pixel sizes in three cases, then fixed what was wrong.
  **Images with different pixel sizes in one run were handled correctly** (since 0.22.0 for the
  statistics, since 0.3.4 for the per-cell columns): each image's positions are scaled by its
  own pixel size, so earlier multi-image results with differing pixel sizes do **not** have
  wrong values. Two things were wrong:
  - **A clustering run on the current image reported pixels on a calibrated image** (0.22.0
    through 0.26.0-dev.5). The radius of a Radius graph, Ripley radii and co-occurrence
    distances were taken and reported in pixels (labeled px), and a Delaunay max edge set in
    microns was ignored in favor of the pixel setting; only the per-cell `QPCAT spatial:`
    columns were in microns. A current-image run on a calibrated image is now in microns
    throughout, as the documentation said. **Re-run a current-image result from those versions
    if its Radius graph, Delaunay max edge or co-occurrence radius was set as microns:** the
    value was applied as pixels. Runs over several images were not affected.
  - **A run over images with and without a pixel size** wrote the per-cell `QPCAT spatial:`
    distance columns in microns on the calibrated images and in pixels on the others, under one
    column name, and converted a micron Delaunay max edge with the first image's pixel size.
    Such a run is now refused before anything is computed, with a message naming the images
    without a pixel size (five, then "and N more") and where to set it. Only a run that would
    write a micron output is refused (per-cell node measurements ticked, or a micron Delaunay
    max edge, in a run that uses cell positions); unticking **Write per-cell node measurements**
    runs it in pixels, as before. A run where no image has a pixel size stays in pixels and is
    not refused, and a clustering run with no spatial output runs on any images.
  The pixel size sent to Python no longer has a stand-in: a multi-image run with no calibrated
  image used to send the pixel size of whatever image was open in the viewer (the value was
  discarded for multi-image runs, so no result changed), and the Python side used 1.0 when
  none arrived. A run in microns that reaches Python without a pixel size now stops with an
  error.

- **A saved result keeps the full record of the run.** Thirteen things a run reported were held
  only while its results window was open and were gone when the result was reopened from
  **View Past Results**: the per-cell membership confidence (so a reopened GMM, HDBSCAN or
  KMeans result had no **Cluster confidence** tab), how the embedding was run, what was reused
  from an earlier run, the graph backend (CPU or GPU), the PCA precursor, what batch correction
  did, the missing-values note and the number of objects left out, the count of cells with
  identical measurements, the annotations or detections a single-image run was narrowed to, how
  the independent areas resolved, and the two per-area tables. All are now written to the
  result's JSON file and read back. A reopened result shows the same notes under its banners
  that the run showed when it finished (missing values, "Graph and Leiden on the GPU",
  identical cells), and a project run's completion message now carries them too. `RUN_INFO.txt`
  gains **Missing**, **Identical**, **Confidence**, **Graph backend** and embedding
  **execution** lines. Results saved by earlier versions open as before, without these (they
  were never written). The membership confidence adds to the file: measured at 11,421 cells,
  about 0.27 MB (HDBSCAN, one value per cell), 0.63 MB (KMeans) and 0.91 MB (GMM, four values
  per cell) on a file of roughly 4 MB.

- **One cleaning rule and one wording for an MCP agent's label.** The label an agent gives for
  itself was cleaned by two functions that disagreed: the audit log and saved suggestions cut it
  at 60 characters silently and recorded an empty one as "(unnamed agent)"; the Cluster
  Explainer tab added "..." and said "an unnamed agent". Both now use the same rule: control
  characters removed, trimmed, cut at 60 characters with "..." added, and "an unnamed agent"
  when nothing is left. Labels in results saved earlier are shown as they were stored.
- **One measurement normalization for every analysis.** Clustering, phenotyping, the threshold
  preview (Compute Thresholds), the VEST 3D embedding and the geosketch cell selection each had
  their own copy of z-score / min-max / percentile; they now share one function. **Clustering,
  the embedding and the geosketch selection give the same numbers as before, to the last bit**
  (tested against the old code on a fixed random matrix, with constant, partly missing and
  entirely missing markers). **Phenotyping can change in one case only:** under **z-score**, a
  marker that has a value on fewer than two cells in the run (measured on exactly one cell, or a
  run of a single cell). Such a marker has no standard deviation; the old code divided by it, so
  the one cell that did have a value lost it and matched neither a "positive" nor a "negative"
  condition for that marker. That cell now scores 0 (its own mean), so it is called positive
  when the marker's gate is 0 or below (0 is the z-score default) and negative when the gate is
  above 0. Cells with no value for a marker are unchanged: still neither positive nor negative.
  Min-max, percentile (still the 1st to 99th percentile) and no normalization are unchanged in
  phenotyping, and so is every marker with two or more values under z-score.
- **Cellular neighborhoods refuse a radius window on an image with no pixel size.** A radius is
  in microns. Until now an image with no pixel size had the radius read as pixels (a pixel size
  of 1), noted only in `cn_RUN_INFO.txt` and the Workflow step. The run now stops before any
  image is loaded, names the images with no pixel size (the first five, then "and N more") and
  says where to set it (Image tab, double-click Pixel width or Pixel height). In a multi-image
  run one such image refuses the whole run. A nearest-neighbors window needs no pixel size and
  runs as before.
- **A number typed into a box is the number used, without pressing Enter.** The number boxes
  of Spatial Statistics, the VEST export and the autoencoder's uncertain-cell review now behave
  like the ones in every other QP-CAT dialog when you click elsewhere: the typed value is kept,
  brought inside the box's range, and text that is not a number (or an emptied box) goes back to
  the last value instead of leaving the box with no value. Decimal boxes in these dialogs and in
  the crop/table export show up to four decimals, so a typed 0.005 stays 0.005.
- **American spelling in every dialog, tooltip, preference description and log line.** "Colour map",
  "centred", "cancelled", "neighbour", "labelled", "analyse" and the like now read "color map",
  "centered", "canceled", "neighbor", "labeled", "analyze". Text only: no preference key,
  measurement name, saved-file field, YAML key or script name changed.
- **The GMM threshold says when two populations is the wrong count.** The method still fits
  two components and gates where they cross, but it now also fits one and three components to
  the same values (at most 50,000 of them) and compares the three by BIC. When one or three
  win by a BIC difference of at least 6, a second orange line under the histogram's counts
  says so: one population ("the gate splits a single distribution; this marker may have no
  positive cells", or, past a spike of no-signal cells, that those cells may all be positive)
  or three (the three means and which pair of groups the gate separates, with a manual
  threshold suggested between the other pair). **Apply to All Markers** names the markers
  with a note. The suggested gate itself does not move, so earlier runs and saved rule sets
  are unchanged. Raised on 2026-11-09 from the threshold-preview figure, where a marker
  absent from an image was still split in two.
- **The between-run graph cache holds CPU graphs only.** A GPU-built graph is never reused
  (a cached copy would be partitioned by igraph with a different answer from cuGraph's, and
  the GPU search costs seconds), and a GPU run that fell back stores its CPU graph under the
  CPU key, so the next GPU-ticked run tries the GPU again and the run summary always says
  where the graph came from. The GPU path also compares rows in float32 before deduplicating,
  refuses a Windows preference path that is not a plain absolute path inside WSL2, reads
  wsl.exe's output leniently, and keeps only the small files of a failed hand-over.
- **Leiden clusters cells with identical measurements once per distinct row.** Before the
  neighbor search, exact duplicate rows are collapsed to one; the graph is built and
  partitioned over the distinct rows, on the CPU and on the GPU, and every cell takes its
  row's label. Identical rows broke both neighbor searches: the approximate CPU search
  split them into islands (the 11,306-cell synthetic ground-truth dataset, 2,903 cells
  sharing 56 rows, gave a 37-component graph and 76-83 clusters for 8 cell types at
  `n_neighbors` 15, ARI 0.47 and 0.36 at resolutions 0.5 and 1.0; now 8 components, 20-30
  clusters, ARI 0.68 and 0.61), and the exact GPU search made hubs on which cuGraph Leiden
  returned every cell as its own cluster (now a normal partition; at `n_neighbors` 50 both
  paths give 13-14 clusters with ARI 0.77-0.78 against the truth). The completion message and the Workflow-tab record say how many cells it
  concerned; nothing changes when no two cells share a row. Stability replicates and the
  between-run graph cache follow the same rows. Other algorithms are unaffected. Documented
  under *Cells with identical measurements* in `clustering.md`.

### Fixed

- **The Python worker watches QuPath itself, so it can exit when QuPath is force-killed.** The worker watched
  its parent process, which is the pixi launcher and not QuPath, checked every 3 seconds and could
  leave without a word. It now watches the QuPath process itself (with a check against a reused
  process ID), checks every second, and writes `QPCAT WORKER EXIT: host process N is gone` as its
  last line. Not yet checked on Windows with a force-killed QuPath.

- **Cancel in Cellular Neighborhoods is reported as a cancel.** Pressing Cancel while the
  Python step was running ended with "Cellular-neighborhood analysis failed: ... Task canceled"
  and an error entry in the operation log. It now ends with "Canceled -- no labels were
  applied.", as it already did for a cancel before or after the Python step.

- **Bug reports now hide a Windows user name with accented or other non-English letters even when its letter case differs.** A path such as `C:\USERS\MÜLLER` for the account `Müller` was left unredacted.

- **A broken GPU Leiden result is caught even when cuGraph misreports its modularity.**
  cuGraph 26.10 sometimes reports only the share of edge weight inside clusters and leaves out
  the resolution term, so the number it returns can never be negative. The check that sends a
  broken GPU partition (every cell its own cluster, or modularity below zero) to igraph now uses
  QP-CAT's own recomputed modularity. Correct GPU results are unaffected; the run log still
  shows both values.

- **Python workers run in UTF-8 mode on every host.** The worker now starts with `PYTHONUTF8=1`
  (unless QuPath was started with `PYTHONUTF8` set), so on Windows the files it reads and writes
  without an explicit encoding, its paths and its error output use UTF-8 like the Linux and macOS
  workers, instead of the ANSI code page. The Appose task protocol itself already escapes
  non-ASCII text in both directions, so a measurement name such as `Area um^2` with a real micro
  sign reached Python intact before; this makes the rest of the worker's text handling match.
  Shared Appose plumbing, so the DL Pixel Classifier, cellAPpose, PPM and Fiber Analysis
  extensions carry the same change.

- **An independent-areas class that only other images carry can be chosen (H48).** The class
  picker offered the open image's annotation classes and the project's class list, so a class
  present only on images that were not open (imported GeoJSON) could not be picked, and a
  saved configuration naming such a class lost it on load without a word. **Add class...**
  beside the picker takes a typed class name (checked like every other class name), and a
  loaded configuration keeps its classes.
- **AnnData import reports what it could not place, and refuses a blank class (H54).** Rows
  with no image id while no image was open, and rows whose image id was missing in the file
  (read as the text `nan`), were reported as "cells in image(s) not in this project". The
  first are now reported as "N cells name no image, and no image is open", and a missing id
  is read as no id. A blank class category (`""` or spaces), which QuPath reads as no class
  and so would have stripped those cells of theirs while counting them as reclassified, is
  refused with the number of cells it holds. Spaces around a category are trimmed, as QuPath
  does, so those cells no longer count as changing class.
- **Classes and measurements a run replaces are counted where you read the result (H36).**
  Clustering and phenotyping write each cell's class, and an embedding writes `UMAP1`-style
  columns; when cells already carried a class (an imported label, a classifier's output) or
  such a column (from another tool or an earlier run), only the log said so. The completion
  message and the result's notes (results window, run record, phenotyping warnings, batch
  `W014` rows) now give the count and the names, for example "1,204 of 3,000 cell(s) already
  had a class (Tumor, Stroma), which this run replaced." Sub-clustering reports the columns
  only, since its cells carry the parent cluster's class by design.
- **Images a project run could not read are named, not just logged (H37).** Clustering over
  project images (and sub-clustering, analyzing existing classifications), project
  phenotyping, Compute Thresholds over the project, cellular neighborhoods over the project,
  spatial statistics, the phenotyping channel check, and autoencoder training, evaluation and
  apply left out an image that failed to open with only a WARN in the log. The completion
  message and the saved notes (results window, run record, cohort run info, phenotyping
  warnings, the threshold notes, the autoencoder status line and evaluation summary) now say
  which images were left out and why, as Apply saved result already did.
- **The autoencoder and the VEST export say how many cells a missing value left out, and the
  autoencoder keeps its labels on the right cells.** These extractions leave out cells with a
  missing or infinite value in a selected (for VEST, in any marker) measurement, and nothing
  said how many. Training, evaluation, apply and the VEST export now give the count (status
  line, evaluation summary, VEST completion text and README). Two defects behind it are
  fixed: training built its class labels from every cell while the measurement rows held only
  the kept ones, so a run with a missing value failed or trained on shifted labels; and
  evaluation and apply checked only for absent values, not NaN or infinite ones, so such a
  value made apply skip the whole image and evaluation compare the wrong rows. Training also
  saved each image's results to the next image's entry when an earlier image could not be
  read; it now saves to the entry each image was read from.
- **Cells inside overlapping annotations of one area level are counted, and go to the inner
  one (H40).** With independent areas by annotation, a cell inside two annotations of an
  allowed class (two overlapping `Tissue` regions, or one drawn inside another) was put in
  whichever annotation's id sorted first, and nothing said so. It now goes to the smaller
  region, and the count appears in the area preview, in the notes of the clustering result,
  the cellular-neighborhood summary and the spatial-statistics summary, and in the log.
- **A real class called "Unclassified" is kept apart in two more places.** The input line of
  a clustering run (results window, run record, Workflow-tab record, audit log) counted
  selected annotations without a class and annotations of a real class named `Unclassified`
  as one group, and the uncertain-cell review listed a cell predicted to have no class under
  the same word as a cell predicted to be that real class. Both now key on "no class" itself
  and show it as `Unclassified (no class)` when a real class has the name, as the other
  outputs have since the class-name check.
- **A cell type absent from a neighborhood is drawn as absent, not as -19.** The
  cellular-neighborhood enrichment heatmap computed log2 with a 1e-6 guard, so a cell type
  with no cell in a neighborhood scored about -19 and that one value set the color range,
  washing the real enrichments out to white. Absent pairs are now gray, outside the color
  scale, with a caption under the plot, and `null` in `enrichment_json`. The adjacency
  heatmap's gray cells (the hidden diagonal) are captioned too.
- **A name with `$` in it no longer makes a figure go missing (H52).** A class, cluster,
  marker or image name holding two `$` with `^` or `{` between them was read as a matplotlib
  formula, `savefig` raised, and the figure was reported as "plot failed". The worker now
  draws text literally; the bold marker labels still draw bold and show a `$` as written.
  Troubleshooting, *Names in figures*, also notes that names in Chinese, Japanese or Korean
  script draw as empty boxes in figures.
- **Batch progress rows stay one line (H57).** A field value holding a quote, a backslash, a
  line break or another control character (an image named `slide "A"`, or one with a newline)
  broke the one-line `[qpcat-batch] ... image="..."` row that log parsers read. Values with
  whitespace, `"`, `\` or control characters are now quoted with `\"`, `\\`, `\n`, `\r`, `\t`
  and `\uXXXX` escapes. The message after the fields is unchanged (a refusal still lists its
  reasons on indented lines).
- **A hand-edited neighborhood-enrichment matrix that is not square is refused (H57).** The
  Neighborhood Enrichment tab threw an index error on a ragged matrix; it now says which row is
  short and shows nothing else, and the CSV exports leave the matrix out.
- **The Cluster Explainer finds the JSON array however the reply wraps it (H44).** A reply with
  a bracket before the array ("Here is my answer [1]:") or an unmatched bracket inside a
  rationale ("cf. 12]") was read as having no JSON array, a false "unexpected response shape".
  The parser now drops code-fence lines and takes the first JSON array of objects it can read,
  the same rule in the worker and in the MCP tool. A cluster the reply answers twice no longer
  keeps the last row silently: it gets no suggestion, and the status line, the MCP reply and
  the audit log's new `Reply notes:` row name it. A `cluster_id` that is not a whole number
  (`3.7` used to become cluster 3, `true` cluster 1) is not used and is counted the same way.
  Marker names with a line break are sent on one prompt line.
- **The LLM audit log no longer records a password in an Ollama URL (H53).** The `Endpoint:`,
  `Model:`/`Agent:` and `Client:` rows, and the label saved with the suggestions, go through
  the same scrubber as the prompt and reply, which now also replaces the `user:password@` part
  of any URL with `[REDACTED]@` (in the worker's error text too).
- **The PAGA graph is drawn when the clusters do not touch.** When no nearest-neighbor edge
  joined two clusters (a clean separation), python-igraph 1.0 failed inside scanpy's PAGA
  ("mismatching number of index arrays for shape; got 0, expected 2") and the PAGA tab was
  missing with that message. Such a graph is now recorded as having no edges, drawn with the
  clusters on a circle, and the results summary says that every cluster stands alone. A graph
  whose edges are all weaker than the PAGA edge threshold is drawn the same way instead of
  failing in the layout.
- **The same objects imported twice no longer get labels by whichever copy came first (H11).**
  QuPath's GeoJSON import keeps object ids, so a repeated import repeats them. Applying a saved
  result, a rename or a gate labeled the first copy, never the second, and still reported every
  cell as applied (a result listing a cell twice counted it twice); the AnnData import wrote the
  last copy only; gates and the post-hoc label source disagreed on which copy won. Every lookup
  by id now sees a repeated id and matches neither copy; an image with repeated ids is left
  unchanged with a message that counts them and gives a script to remove them, and the input
  audit refuses analyses on such images.
- **A gated cell that carries an id is never matched to a neighbor (H38).** When a gated cell's
  id was no longer in the image (re-segmented), **Assign class** still searched by position and
  could classify the cell next to it; a cell with an id is now found by that id alone, as saved
  results already were.
- **Images with the same name are told apart (H23, H15, H14).** Two project entries can share a
  name. Pixel sizes (`pixelSizeUmByImageId`, saved beside the old name-keyed map), the cell
  counts per image, the channel check and the cellular-neighborhood class check were keyed by
  name, so one image's value replaced the other's; a "Specific images" scope restored both
  (`scopeImageIds` is now stored); crops, gates and plot-click navigation for the other image
  were read from the open one at the wrong cell's coordinates; and **Batch Figure Export** used
  a result for an image by name, falling back to the newest result of any image, so an image
  without a result of its own got another run's figures. It now uses only a result whose scope
  or cells are that image, and records a failure otherwise. The image picker shows same-named
  entries with their id.
- **Objects without an outline no longer crash a run or share the position (0, 0) (H26).** A
  GeoJSON feature with no geometry gave a NullPointerException naming no object in six places,
  and an empty outline's NaN centroid matched every other at (0, 0) in position lookups. Runs
  that need positions now refuse with a count and a removal script; the exports leave them out
  and say how many.
- **z-stacks and time series (H19).** Cells on different z-slices or time points were pooled in
  x and y: neighbors across planes in every spatial statistic, collisions in position lookups,
  and crops and navigation at the default plane. Cell references now carry the plane (saved as
  `cellZ`/`cellT` when any cell is off the default plane), position lookups, crops and
  navigation use it, spatial runs across planes are refused, and other runs say the planes were
  pooled. A full plane-by-plane analysis is not offered yet.
- **Tiles were analyzed as cells without a word (H39).** An image whose only detections are
  tiles is still analyzed, and the run now says how many of the objects are tiles.
- **AnnData export left out every cell that lacked any one measurement.** The export read the
  cells with "exclude objects" while the file is meant to carry gaps as NaN; every cell is now
  exported and the notice counts the gaps.

- **A name with `:` became a different class than the one shown, and a second rename did
  nothing.** Before this release a typed or imported name such as `CD8:T` was handed to QuPath
  as it was. QuPath read it as the derived class `CD8: T`, while the saved result kept `CD8:T`,
  so post-hoc statistics, cellular neighborhoods and the saved-labels reader saw a different
  name than the result showed, and renaming those cells again in Modify cell populations
  matched nothing. `A::B` or a name with a line break threw part-way through applying a result,
  leaving an image partly relabelled. Names are now checked (see Changed) and every class is
  resolved before the first cell is written.
- **A real class called `Unclassified`, `Unknown` or `(Unclassified)` was merged with cells
  that had no class.** Imported classifiers and cell-type columns often use these words.
  Before this release cellular neighborhoods counted a real `Unclassified` class together with
  unclassified cells (and did not count it toward the two-class minimum), Modify cell
  populations listed a real `(Unclassified)` class in the no-class row and cleared its cells'
  classes on a merge, and the AnnData export wrote unclassified cells as `Unknown` next to a
  real `Unknown` class (and cells carrying QuPath's null class as `Unclassified`). No-class
  cells are now kept apart by a value no class name can equal; where a word has to be shown,
  they read `Unclassified` or `Unknown` as before unless a real class has that name, in which
  case they read `Unclassified (no class)` or `Unknown (no class)`. A phenotype label with no
  name now leaves the cell with no class instead of the class `Unknown`, and the Autoencoder
  evaluation no longer counts two cells with no prediction as a correct match.
- **Classes that only started with "Cluster" were read as QP-CAT's own.** A locked annotation
  of class `Clustered tumor` was skipped as a training label, a class `Cluster of stroma` was
  treated as a cluster without a number by the AnnData export (so it could be left out of the
  phenotype column), and a class `Cluster 99999999999` threw in the cluster
  palette dialog (which then never opened) and in the VEST export. QP-CAT now reads only its
  own names (`Cluster 7`, `Cluster 07`, the sub-cluster `Cluster 3.1` and its noise
  `Cluster 3.-1`, at most nine digits).
- **Two custom embedding names could share columns.** Characters other than letters, digits,
  spaces, `_` and `-` are replaced by `_` in a custom embedding name, so `CD8/CD4` wrote to
  the columns of an earlier run named `CD8_CD4` and overwrote its coordinates, with only a log
  line in a batch run. A name that lands on existing columns only because characters were
  replaced is now refused, in the dialogs before the run and in batch and scripted runs before
  anything is written; re-running under the same name still asks before overwriting.

- **Saves could overwrite earlier work without a word.** Before this release:
  - **Save a named copy**, **Save Config** and **Save Rule Set** wrote over an existing file of
    the same name. Because characters Windows cannot hold were deleted from the name, `A:B` and
    `AB`, or `CD3/CD8` and `CD3CD8`, were one file, and so (on Windows) were `Tumor` and
    `tumor`; the notification named what you typed, not the file written. The autoencoder
    **Save Model** turned every character other than letters, digits, `-` and `_` into `_`
    (`model v1`, `model_v1` and `model/v1` were one model) and also wrote over it.
  - Two runs that finished within the same second auto-saved under one name, and two gates
    assigned to one class within a second wrote one gate file; the second replaced the first.
  - A batch run replaced a saved result of the same name (`yaml_<image>` from an earlier run
    of the same file) silently.
  - **Export cell crops + feature table** wrote straight into `qpcat/crop_tables`, so a second
    export overwrote the first's table, README and crops and left stale crops from a larger
    earlier export beside the new table.
  - The per-image spatial scatter plots of two images whose names differed only in those
    characters (`Slide:1`, `Slide/1`) were saved as one PNG, so the results showed one image
    with the other's plot.
  - The composition export's per-group pies collided the same way.

  Now every save names its file with one rule (illegal characters replaced with `_`, control
  characters removed, trailing dots and spaces trimmed) and checks before it writes. The dialogs
  ask **Replace** or **Save as '<name>_2'**; automatic saves take the next free name; each crop
  export writes a new `crop_table_<date>_<time>` folder; per-image plots get unique file names; a
  batch run refuses before clustering unless `clustering.overwrite_existing: true` (new key). Files
  saved before keep their names and still load, also by the name you typed. See [Files QP-CAT
  writes](documentation/exporting.md#files-qp-cat-writes).
- **NaN gates and empty files.** A rule set whose gate spinner held NaN (a threshold computed from
  a marker with no spread) failed to save with Gson's own message, "NaN is not a valid double value
  as per JSON specification", naming no marker; running phenotyping with it failed the same way. A
  config or gate set with NaN or Infinity did the same. Saves now refuse with the marker or field
  named (`gates > CD3`). An empty or `null` rule set file crashed loading with a
  NullPointerException, and an empty config loaded as nothing; both now say the file is empty.
- **Tables could break or run as formulas in a spreadsheet.** A cluster, class or area name
  containing a line break (common in imported GeoJSON) split its row in two in the per-area Ripley
  and co-occurrence CSVs, and in the post-hoc spatial CSV, which also left a name with a line break
  unquoted; the composition CSV left a bare carriage return unquoted. A text cell starting with `=`,
  `+`, `-` or `@` (an annotation named `=HYPERLINK(...)`) ran as a formula when the CSV or TSV was
  opened in Excel, LibreOffice or Google Sheets. Every CSV and TSV now quotes line breaks, and such
  text gets a leading apostrophe (numbers keep their sign). The spatial statistics, composition,
  post-hoc and cellular-neighborhood CSVs now start with a UTF-8 byte-order mark like the crop
  table's CSV, so Excel no longer mangles non-ASCII names; the per-area summary no longer writes
  two columns with one header when two clusters share a name or one is named `Noise`.
- **The crop/feature table rounded measurements to 6 significant digits** while its README said
  they were unchanged (123.456789 was written as 123.457). They are now written at full precision.
- **The autoencoder model's metadata broke on a quote or backslash.** It was written by hand
  with names pasted between quotes and read back by pattern matching, so a class or measurement
  name holding `"` or `\` produced a damaged file and "Apply to project" fed the model the wrong
  measurement list, and a downsample of `1.0E-4` read back as 1.0. It is now real JSON both ways;
  files from earlier versions without those characters read as before, and a damaged one says so.
- **The AnnData export left out QP-CAT's own embedding.** It looked only for `UMAP1/UMAP2`,
  `PCA1/PCA2` and `tSNE1/tSNE2`, which QP-CAT has not written since it marked its columns `QPCAT
  UMAP1`; a foreign `UMAP1` column was exported instead, always under `X_umap`, and cells without
  the pair were written at (0, 0), which put them at the origin of every plot. The export now takes
  QP-CAT's columns first (the unmarked ones as a fallback), files PCA and t-SNE under `X_pca` and
  `X_tsne`, writes NaN for a cell without the pair and says how many there were. Infinity in the
  matrix is written as NaN, as the export's own message already said.
- **Pasted scripts could break or run more than the name.** The sub-cluster script in a run's
  `_RUN_INFO.txt` and the replay step of "push spatial connections" put class and result names
  between double quotes, so a name with `"`, `\` or `$` broke the script or was interpolated, and
  a name with a line break in a Workflow-tab comment turned the rest of the name into code. Names
  are now single-quoted and escaped, and comments are kept to one line. A batch config passed to
  `YamlBatchScripts` as text that started with a `# comment` was taken for a file path; any text
  with a line break is now read as YAML.
- **Typed decimals could be misread on decimal-comma systems.** Before this release, on a
  system set to a decimal comma (German, French and most of Europe), a number typed with a
  point was cut at the point: UMAP `min_dist` typed as `0.5` ran as 0, and `2.5` ran as 2. On
  any system `1e3` was read as 1 and `1.5abc` as 1.5, and `1,000` as 1 on an English system.
  The wrong number was clamped into range and shown, with no warning. Most decimal boxes also
  rounded to two decimals and wrote the rounded value back the next time focus left them
  (Autoencoder noise 0.005 became 0.01, a raw-units default gate 0.0045 became 0, a Leiden
  resolution 0.015 became 0.01). Every number box in QP-CAT now takes `.` or `,` as the decimal
  separator, reads exponents, keeps what was typed (up to four decimals shown, more when four
  would change the value), and refuses anything that could be read two ways (`1,000.5`,
  `1.000,5`, `1,000`) or has text after the number: the box goes back to its last value and gets a red
  border whose tooltip says why. A number outside a box's range is clamped and marked the same
  way. The Autoencoder learning rate no longer turns unreadable text into 0.001. **Compare
  Leiden resolutions** split `1,5; 2,5` into the resolutions 1, 2 and 5; a comma between two
  digits is now refused with a message to separate values with `;` or spaces and use `.` for
  decimals.
- **Radius, Delaunay max edge, matrix radius and VEST perplexity have an Auto / No limit tick
  box** instead of a -1 or 0 typed into the number box, which also let through values that were
  neither (a radius of -0.5 or 0, a perplexity of 0.3). The number box now starts at the
  smallest valid value (0.1, or 2 for perplexity). Saved configurations, preferences, batch files
  and scripts keep the same numbers (-1, or 0 for perplexity), so a saved configuration reopens
  with the box ticked and means what it meant.
- **Spatial warnings that went only to the log now reach the results window.** A statistic
  skipped because it would not fit in memory, neighborhood enrichment or co-occurrence that
  failed, a figure that could not be saved, areas whose neighbor count was reduced to fit their
  size (spatial graph, smoothing, BANKSY), BANKSY areas too small for a neighbor graph, and the
  cellular-neighborhood heatmaps and adjacency table that could not be produced are now listed
  with the results. The notes from spatial smoothing and BANKSY were also being cleared before
  the results were assembled. If the connected-component count fails, every cell is no longer
  put in component 0 for the `QPCAT component:` measurements, which read as one connected
  piece of tissue.
- **No invented lengths when every cell sits at one position.** With a radius graph on its
  automatic radius, cells that were all at the same position (or one cell per area) got a
  radius of 50 in whatever unit the coordinates were in, and co-occurrence fell back to distance
  bins cut from the bounding box. Both now stop with a message saying why and what to change
  (set the radius by hand, or use the k-nearest-neighbor graph); in a clustering run the
  results window says that no spatial statistic was computed and why, where before only the log
  did. Threshold, validation and autoencoder outputs can no longer carry a bare NaN, which is
  not valid JSON.
- **Spatial statistics on existing classes: the results window now says what was left out and
  why.** Every note this workflow wrote (a statistic that did not run, measurements that could
  not be tested) went only to the QuPath log; they now appear under "Not produced in this run".
  Measurements that do not vary across the cells of an area were dropped from Moran's I and
  Geary's C without a word, and when all of them were dropped the run said "no measurements
  were selected to test", which was false; the note now names them. Since 0.25.0 a single cell
  missing a value for any candidate measurement silently switched Moran's I and Geary's C off
  for the whole area (the measurement table came back one row per complete cell, which no
  longer matched the cell positions, and was ignored); now only the measurements with missing
  or infinite values are left out, and they are named.
- **Ripley's L no longer draws a "random" curve for a cluster too small to measure.** A
  cluster with one or two cells (a rare imported label, a small area) gave an L curve and a
  simulated-random band of zero, which the chart and the PNG center to the flat line that
  reads as "spatially random". Clusters with fewer than 5 cells, or whose cells lie on one line
  or at one point, now get no curve, and the results window names them. When Ripley's L
  produces nothing at all, or produces nothing for some areas of a per-area run, the results
  window now says so and why instead of only the log; per-area notes name their area. Earlier
  Ripley charts showed such clusters as random.
- **Two measurements with the same name are refused, and a figure that cannot be drawn says
  why.** A batch file or an imported AnnData can list the same measurement name twice (or two
  names that differ only in case or surrounding spaces). Results are listed by name, so the
  second column's fold change, gate or threshold replaced the first's, and the dot plot,
  matrix plot and stacked violin were refused by the plotting library with the error in the log
  only. Every analysis now stops at the start with a message naming the clashing names. Any
  clustering figure that fails for another reason (dot plot, matrix plot, PAGA graph, stacked
  violin, embedding, neighborhood enrichment heatmap, spatial scatter) is now listed under "Not
  produced in this run" with the reason, instead of being silently absent.
- **A measurement named `cluster` no longer breaks a clustering run.** Clustering stored its
  labels in a column called `cluster` next to the measurements, so a measurement of that name
  (from a CSV import, for example) was overwritten and the run failed with a shape error after
  the embedding and the clustering had already run, and the plots would have refused the name
  as ambiguous. The labels are now kept apart from the measurements and the run, its plots and
  its statistics treat `cluster` like any other measurement name.
- **No made-up fold changes for measurements with negative values.** The marker rankings'
  log2 fold change is a ratio of mean raw values, and negative values were silently set to 0
  first, so a signed measurement (an imported z-score, a PCA axis, a background-subtracted
  intensity, skewness) showed a fold change of 0 or about +-30 that meant nothing. Such a
  measurement now has no fold change: the Marker Fingerprints bar and label show its Wilcoxon
  score, its tooltip says the fold change is not available, and the results window names the
  measurements. Fold changes from any earlier version for a measurement with negative values
  were wrong.
- **Cellular neighborhoods: no more empty neighborhoods reported as real.** When the windows
  held fewer distinct cell-type mixtures than the number of neighborhoods asked for (two cell
  types and a window of 5 give at most 6, against the default 10), k-means formed fewer groups,
  but the results still listed the requested number: the extra neighborhoods had no cells, a
  composition of zero and an enrichment of about -19 for every cell type, and that -19 set the
  heatmap's color range so the real neighborhoods looked almost white. The neighborhoods found
  are now numbered without gaps, the count reported is the count found, and the dialog says how
  many were found against how many were requested. Earlier runs where this happened listed
  empty neighborhoods and washed-out heatmaps; the labels on the cells were correct.
- **Moran's I and Geary's C: a measurement with no statistic no longer gets the strongest
  p-value in the table.** A measurement that is constant over the cells tested (common in a
  small area, or a marker no cell expresses) has no Moran's I or Geary's C, yet its row showed
  an empty statistic beside a p-value of about 0.0015 at 1,000 permutations, the permutation
  floor. Its NaN also made the library's corrected z-score p-values NaN for every other
  measurement, so the whole table fell back to the floor-bound permutation p-values, and the
  caption could name a p-value column some rows did not use. Such a row now has no value and
  no p-value, a note in the results window names the measurements, and the Benjamini-Hochberg
  correction is redone over the measurements that do have a statistic, from one column whose
  name the caption gives for every row. A Geary's C run or chart that fails now says so in the
  results window instead of only in the log, and the post-hoc spatial CSV no longer loses every
  Moran's I row when one of them is empty. Spatial autocorrelation tables from earlier versions
  that included a constant measurement reported a false p-value for it, and floor-bound
  p-values for the rest.
- **Values too large for the arithmetic are refused, naming the measurement.** A measurement
  holding a value around 1e154 or larger (often a "missing" placeholder such as 1e300 written by
  another program) made its z-score spread infinite, so every cell normalized to 0 and the
  marker silently dropped out of the clustering, the phenotyping gate and the threshold preview;
  min-max and percentile scaling did the same for a range wider than about 1.8e308. Such a run
  now stops with a message naming the measurement and its largest value. Values above about
  3.4e38 likewise stop BANKSY, the GPU graph and the autoencoder at the point where they are
  converted to 32-bit numbers, instead of becoming infinite (the autoencoder trained on NaN and
  reported a NaN loss). Any earlier result on data with such values ignored that measurement.
- **An infinite measurement value is now missing, everywhere.** A value of Infinity (a CSV
  `Infinity` cell, a script that divides by zero) used to count as present: the missing-values
  badge and the run's missing-values note ignored it, "Exclude objects" kept the object, and the
  clustering then quietly replaced the value with the column median. Infinite values are now
  counted, badged and handled by the missing-values choice exactly like absent ones, and the
  dialog and the result say "missing or infinite". Phenotyping was worse: one infinite value
  under z-score made every other value of that marker minus infinity, so the marker called no
  cell positive (or every cell, for minus infinity), and min-max scaled every cell to 0.
  Normalization statistics now ignore infinite values, phenotyping gates such a cell negative
  for that marker and says so in the results window, and Compute Thresholds no longer drops a
  marker with an infinite value: it is fitted on the finite values, and a note under the
  histogram says what was left out, or why a marker has no histogram or threshold at all (too
  few finite values, every cell the same value, a method that could not be fitted). Phenotypes
  and thresholds from any earlier version on data holding an infinite value were wrong for that
  marker; clustering results were imputed without notice.
- **Dark theme:** the missing-values choices were pale gray on the amber box, and the saved-data
  strip cut its sentence to "..." at the default dialog width with three buttons; both now read in
  full (found from dark-theme screenshots, 2026-11-22).
- A batch file's `missing_values` was ignored unless `normalization` was also set.
- **Cluster 20 is no longer Cluster 0's blue.** The default palette repeated every 20 classes,
  so a 40-cluster figure had look-alike pairs the legend could not separate. Clusters 20-39 now
  get twenty deeper tones (navy, dark orange, forest green, ...), chosen so every pair among the
  first 40 is at least as far apart as the closest pair inside tab20; Clusters 0-19 keep their
  colors. The run's own PNGs use the same 40 colors by cluster number: the embedding scatter and
  the PAGA graph had been using scanpy's default palette (its cluster 7 is olive, ours gray;
  past 28 clusters an unrelated 102-color list), and the spatial scatter a tab20 colormap
  resampled to the cluster count, which gave neighboring clusters the same color past 20.
- **Save plot... on a composition tab saved the pies with no legend**, because the pies are the
  tab's scroll pane. It now writes the same figure as **Export figure + table...** (title, cluster
  legend, pies) at the plot-resolution preference.
- **The results window opens taller (840 px scene, under 900 px as a window) where the screen
  allows it**, shorter on a small screen. At 650 px the 3D View's class list showed five rows
  above 12 classes, two with the cell preview open.
- **A phenotyping rule whose marker is not in the data no longer claims cells.** A `pos` or
  `neg` marker that was not a measurement of the cells (renamed since the rule set was saved, or
  absent from the images) was skipped with a log line, so "CD3 pos, CD8 neg" ran as "CD3 pos"
  and labeled cells the rule was never meant to. Such a rule now matches no cells, and every
  missing marker is reported: a notification and a **Warnings** section in the Phenotyping
  results, and a WARN row in a batch run. Phenotyping runs from earlier versions that applied a
  saved rule set to images missing one of its markers could have labeled too many cells with
  that rule.
- **Batch files: a value of the wrong type is refused, never replaced or retyped.** A number
  written `0,5` silently became the default (`require_min_zscore: 0,5` gated at 1.0, `resolution:
  0,5` ran at the default resolution), `k: 2.7` ran as 2, `pca_n_components: 010` as 8 and
  `random_seed: 1:30` as 90 (YAML 1.1 octal and base-60). An unquoted `- Nucleus: Area` became the
  name `{Nucleus=Area}` and was dropped, `- yes` became `true`, a repeated key kept its last value,
  and an unreadable switch fell back to its default. Each is now refused with the key and value
  named (E003; E022 for a repeated key, E023 for a name listed twice), and names such as `yes` or
  `010` stay as typed. `qpcat_batch.groovy` refuses an unknown option with exit code 2: a mistyped
  `--dryrun` used to run the whole batch for real and write results, and `--workers=abc` was
  ignored. Batch runs from earlier versions whose files used a decimal comma, a leading zero, a
  `:` in a number, a fraction for a whole-number key or a repeated key ran with values other
  than the ones written. The YAML reference now says to quote names containing `: `.
- **Batch phenotyping now normalizes the way the batch file says.** Phenotyping took
  `clustering.normalization` exactly as typed, and the phenotyping task recognizes only `zscore`,
  `minmax` and `percentile`, so `ZSCORE`, `Percentile` or `percentile_99` (all accepted by the
  validator) gated the raw intensities against the z-score default with no normalization at
  all. Phenotyping now resolves the name the same way clustering does. `log1p`, which was
  accepted and then run as z-score, is refused (E005) for clustering and phenotyping alike.
  Batch phenotyping runs from earlier versions with any spelling other than lower-case
  `zscore`, `minmax` or `percentile` labeled cells on unnormalized values; batch runs with
  `log1p` were z-scored.
- **Batch files: `scope.images: <one name>` runs that image only.** Any single string other
  than `all` selected every image in the project, so `images: slide_01.tif` (or a typo, or
  `none`) ran the whole project. A single string is now one image name, and a name the project
  does not have is refused (E008). Two images sharing a name in the scope are refused too
  (E024): only the last one could be selected by name, and their saved results and figures
  would overwrite each other. Batch runs from earlier versions with a single string under
  `scope.images` processed (and wrote results to) every image in the project.
- **Batch figure export reads the result the run saved.** Figure export looked the result up
  by the raw `yaml_<image>` name, while the result had been saved under that name with the
  characters a file name cannot hold removed, so an image named with `:` or `/` failed with
  "Result file not found"; after a `joint: true` run it looked for `yaml_<image>` rather than
  the `yaml_joint` result just saved, and could export an older result of that image. It now
  uses the name the save returned. Per-image clustering of several images under one
  `clustering.result_name` is refused (E025): each image replaced the previous one's saved
  result, so earlier batch runs kept only the last image's result. Batch figure exports from
  earlier `joint: true` runs without `figure_export.result_name` may have come from an older
  saved result.
- **Batch files: rule markers and measurement names are checked against the images before the
  run.** A rule marker was passed to phenotyping exactly as written, and the YAML reference's own
  examples wrote short names (`CD3`) where the measurements are `Cell: CD3 mean`, so the condition
  was skipped and the first such rule labeled every remaining cell, with an OK row and exit code
  0. Every name in a rule and in `clustering.measurements` is now resolved against the images'
  measurements (exactly, or by the short name the Phenotyping dialog shows when that is unique,
  printed as it resolves); a name that is missing, ambiguous (a bare `CD3` names every compartment
  and statistic, which are listed), or a rule marker some images lack, is refused (E010), in the
  dry run too. A clustering measurement some images lack warns (W010). Phenotyping now reads only
  the measurements its rules name, so a gap in an unrelated measurement no longer excludes cells,
  and headless phenotyping no longer fails after writing labels when `clustering.measurements` is
  not set. The YAML reference examples now use full measurement names. Batch phenotyping runs
  from earlier versions whose rules named a marker that was not an exact measurement name labeled
  cells as if that condition were not there.
- **Batch clustering with `measurements` left out uses the documented default.** It clustered on
  every measurement of the cells, centroids, areas, shape and QP-CAT's own outputs from an
  earlier run (`QPCAT UMAP1`, `QPCAT spatial: ...`) included, although the reference said "all
  Mean measurements". It now uses every "mean" measurement QP-CAT did not write that is present
  in every image, and prints the list at the start of the run and in the dry run. Batch
  clustering runs from earlier versions without `clustering.measurements` clustered on position,
  size and earlier results as well as intensities.
- **Batch runs report what did not run, and a phenotyping failure fails the run.** A
  `spatial_stats` block without a clustering run (`mode: reuse_saved`, `type: skip`, or no
  `clustering` block) computed nothing and said "deferred" at INFO; an enabled
  `llm_explainer` was checked and never run, without a word; `type: louvain` ran Leiden with a
  log line only. Each now warns in the validator and the dry run (W011, W012, W013) and
  spatial rows say `NOT RUN`. A phenotyping failure printed an ERROR and still exited 0 and
  ignored `on_error: stop`; it now fails the project's images (exit 1, or 3 and a stop under
  `on_error: stop`). `phenotyping.missing_values` is checked before anything runs, as
  `clustering.missing_values` is. Phenotyping now runs after every image of the project is
  clustered, as the reference says: it used to run before per-image clustering, whose cluster
  labels then replaced the phenotype labels. Batch runs from earlier versions that clustered
  each image on its own and phenotyped in the same file left the cells with cluster labels, not
  phenotypes, although phenotyping reported success.

## [0.25.0] - 2026-11-19

### Changed

- **Objects with missing measurements are left out of a run instead of being given the
  median (#29).** Until now a cell lacking a value for a selected measurement (InstanSeg
  leaves cells without a nucleus, so every `Nucleus:` measurement is absent on them) got the
  measurement's median, silently. Now the measurement picker shows, as soon as any object
  lacks any value, a **missing 37 (2.4%)** badge on each affected measurement, a **Missing
  values** sort, and a box with the choice for the run: **Exclude objects with missing
  measurements (leave unclassified)**, the default; **Exclude measurements containing missing
  values (keep all objects)**; or **Replace missing values with the median**, the old
  behavior. Nothing appears when nothing is missing. The completion message and the saved
  result say what was left out. Batch files: `missing_values` on the `clustering` and
  `phenotyping` blocks. Asked for by the working group; design and mockups in the issue.
- **The Cluster Explainer's default Anthropic model is now `claude-sonnet-5-5`**, the current
  Sonnet, at the same per-token price as `claude-sonnet-5`. The Model box suggests
  `claude-sonnet-5-5`, `claude-opus-5-5` and `claude-haiku-5-5`. A model you typed or chose
  earlier is kept; only the untouched default changes. The request sends no thinking, sampling
  or tool settings, so it runs unchanged on the 5.5 models.

### Documentation

- The README said the Anthropic provider returns structured output via tool use. It does not:
  the prompt asks for a JSON array and the reply text is parsed.

## [0.24.2] - 2026-11-11

### Changed

- **The measurement picker hides QP-CAT's own output by default.** A new checkbox, **Hide
  QP-CAT's own measurements** (ticked by default), replaces the **Deselect QPCAT** button in the
  Clustering, Phenotyping, Embedding and crop-export dialogs. Embedding coordinates, `QPCAT
  spatial:`, `QPCAT component:` and `QPCAT CN` columns stay out of the list, so **Select 'Mean'
  only** no longer picks up `QPCAT spatial: Mean distance` from an earlier run. Untick the box to
  select them deliberately (a second pass on the UMAP coordinates, say); hidden rows keep their
  ticks, and the box unticks itself when a restored selection includes one of them.
- **The Quick clustering presets skip QP-CAT's own output.** Their "mean" selection no longer
  includes a previous run's `QPCAT spatial: Mean distance`; skipped names are logged.
- **A run on QP-CAT's own output warns instead of staying silent.** Clustering, Phenotyping and
  Embedding show one notification naming the measurements and the log gets a warning (batch runs
  too); the run goes ahead.

### Fixed

- The preference tooltip, setup.md and the 0.24.1 changelog said HDBSCAN was unaffected by the
  Windows one-thread limit. QP-CAT's HDBSCAN is scikit-learn's, so it is affected; only UMAP runs
  on numba's own pool.

## [0.24.1] - 2026-11-11

### Fixed

- **Windows: the Python worker starts with `OMP_NUM_THREADS=1` (#24).** Compute Thresholds
  still hung on Windows in 0.23.6, with the one-thread limit applied inside the task. The
  reporter's workaround, the variable set before QuPath starts, is what works, so QP-CAT now sets
  it on the worker process itself, before any OpenMP runtime loads. On Windows the worker loads
  two of them: MSVC's (`vcomp140.dll`, scikit-learn) and LLVM's (`libomp.dll`, which MKL and
  PyTorch depend on; conda-forge's `llvm-openmp` also ships `libiomp5md.dll`, a forwarder to
  it, which is why System Info lists it as a third entry). The cost is that
  scikit-learn (including its HDBSCAN), MKL and CPU PyTorch run on one thread there; UMAP runs
  on numba's own pool and is unaffected. New preference **Edit > Preferences > QP-CAT: Python environment >
  Limit the Python worker to one OpenMP thread**, default on for Windows and off elsewhere; a
  value you set yourself in the system environment is left alone. **System Info...** reports
  what the worker was started with ("Worker thread limit").
- **System Info... no longer waits behind a running (or hung) task.** When the worker is busy
  it shows the QuPath-side information at once and says which task holds the worker.
- **Compute Thresholds logs each step** (the three library loads, then triangle, Gaussian
  mixture and gamma per marker), so a hang names the step that never returned.

## [0.24.0] - 2026-11-11

### Added

- **Phenotyping rules can require a class (#27).** Select a rule and click **+ Add class
  condition...** to require that the cell's current class, from a QuPath object classifier, the
  QP-CAT classifier or an earlier run, *is* or *is not* one of the classes you name. The
  condition ANDs with the marker gates, so a rule can read "class is Tumor and Ki67 positive".
  A **Class** column appears only while a rule has one. Saved rule sets keep the conditions;
  batch files take `class_is` and `class_is_not`. Classes are read just before phenotyping
  replaces them.

### Fixed

- **Works when QuPath's language or number format is Turkish, German, French or another
  non-English locale.** The post-hoc spatial statistics CSV and the composition CSV no longer
  write the local decimal comma (`12,5000` split one value across two columns), the marker
  fingerprint cards keep their tint (the CSS color was written `0,07`), and crop file names never
  use local digits. With QuPath's language set to Turkish, a YAML batch with `log_level: info`
  or `type: LEIDEN` is no longer refused with E005, and the composition figure is no longer
  saved as `composition_by_<dotless i>mage.png`. Every case conversion now uses `Locale.ROOT`.

## [0.23.6] -- 2026-11-10 -- Compute Thresholds no longer hangs on Windows

### Added

- **Review Uncertain Cells (experimental, in the autoencoder classifier).** It lists the cells the
  classifier was least sure about (lowest `AE_confidence`), opens each one in the viewer, and
  saves your answer as a classified point on the cell. **Train again with these answers** trains
  with those points as labels. Not yet tried on real data.

### Fixed

- **Compute Thresholds could hang forever on Windows (#24).** The per-marker fits now run
  with every BLAS and OpenMP pool at one thread, the guard the spatial permutation statistics
  (0.4.1) and Choose k already use; the work takes a fraction of a second, so nothing is lost.
  The limit is lifted when the fits finish.
- **Choose k left the worker single-threaded.** Its guard was a bare `threadpool_limits(1)`
  at script level, which threadpoolctl never restores, so every clustering run after a Choose k
  sweep ran BLAS and OpenMP on one thread until QuPath restarted. The guard is now scoped to
  the sweep.
- **System Info said "CPU only" whatever the variant.** It now names the selected variant
  (CPU or GPU / CUDA), what the worker's PyTorch found, each loaded BLAS and OpenMP library
  with its thread count, and the `*_NUM_THREADS` variables, which is what a hang report needs.
- **The few-permutations warning named the wrong setting.** A spatial statistics run on saved
  clusters takes its count from the dialog's **Permutations (0 = adaptive)** field (or
  `permutations:` in a batch file), but the warning told you to change the preference. It now
  names the setting the count came from, and the preference's path is given in full: **Edit >
  Preferences > QP-CAT: Run Clustering > Spatial Stats Permutations**.
- **A selected point or line annotation emptied a Current image run.** With an annotation
  selected, a Current image run clusters only the cells inside it. A selected point (a
  ground-truth point, say) or line contains no cell, so the run stopped with no cells left. Only
  annotations that enclose an area narrow the run now.

### Changed

- **Autoencoder training labels: a point on a cell now wins.** When sources disagree, a classified
  point beats a locked region, which beats the detection's own class. Previously the detection's
  class won, so a correction placed as a point was overwritten by the cell's cluster label.
  Points classed "Cluster N" now count as labels, so a clustering run can be corrected in its own
  class names. Locked regions classed "Cluster N" are still ignored. Training, evaluation and the
  dialog's label count now share one implementation. The label count used to count every point,
  including points that matched no cell, and could count a cell twice.
- **Autoencoder dialog text.** The **Existing detection classifications** tooltip and the
  documentation said "Cluster N" labels were ignored; they have been used since 0.2.10.

## [0.23.5] -- 2026-11-01 -- a 3D View that copes with many classes

### Changed

- **The 3D View class list gets the side column.** **Cell preview** used to reserve most of the
  column before any cell was clicked, which left room for two classes. It now stays folded until
  you first click a cell, its crop shrinks to fit, and its contents scroll, so it no longer runs
  under the bar below the view. Click its header to fold it again.
- **Find a class among many.** Above 12 classes a **Filter classes...** box appears over the list;
  **All** and **None** then act on the classes listed. Classes are now listed by name, with numbers
  in order.
- **Saved figures carry the whole legend.** **Save plot...** on **3D View** now saves the cloud
  redrawn at the **Plot resolution (DPI)** preference beside the classes it shows, without the
  tab's controls, on white unless you chose a background color. On it and on **UMAP 2D** a long
  legend wraps into columns no taller than the plot. Classes you hid are left out, and the title
  says so (`Classes (30 of 40)`).
- **3D View no longer mixes axes from two embeddings.** With both a 2D and a 3D UMAP on the
  cells and no 3D embedding in the run, the view could pick X and Y from the 2D UMAP and Z from
  the 3D one, and still label it "(auto-detected: UMAP)". Every axis now comes from one embedding,
  a 3D one for the 3D view and a 2D one for the 2D view. The warning about plotting two axes of a
  3D embedding no longer fires for a real 2D UMAP stored beside a 3D one.
- **The bug report dialog asks for a way to reach you first.** Without a GitHub username a
  report cannot be answered, because it is filed by the reporting service, not your account. The
  contact fields now come first, say so, and keep their hint visible; if you submit without a
  username, the confirmation says how to follow the issue on GitHub.

## [0.23.4] -- 2026-11-01 -- UMAP figures save whole, neighborhood runs name their radius

### Fixed

- **Save plot... on the UMAP tab wrote only the cluster legend (#21).** It saved the first
  scroll pane it found in the tab, which there is the legend. It now saves the plot beside the
  whole legend, redrawn at the **Plot resolution (DPI)** preference rather than enlarged from the
  screen, and dark on white in any theme. The **3D View** tab had the same fault, and saved a
  side panel instead of the view.
- **A cellular-neighborhood run with a window radius was recorded as k = 20 (#19).** The radius
  was always applied, so results were right, but the folder name, `cn_RUN_INFO.txt`, the Workflow
  step and the audit log gave only the k setting, which that run did not use, and never the
  radius. They now say what ran: `cn_..._r50um_n10`, and `window: every cell within 50 um`. Runs
  already made keep their old records. Where an image has no pixel size the radius is read as
  pixels, and `cn_RUN_INFO.txt` and that image's Workflow step now say so.
- **Opening harmonypy 2.1.0 settings on Windows changed version silently.** A saved config, or a
  project last run on Linux or macOS with 2.1.0, switches to 0.2.0 on Windows, which has no 2.1.0
  build. QP-CAT now says so in a notification and the log.

## [0.23.3] -- 2026-10-30 -- see a gate on the cells, a faster Harmony to opt into, and Harmony that fits the GPU

### Added

- **See a marker's gate on the cells while you set it (#22).** In the Phenotyping dialog, tick
  **Show on the open image** under the histogram: each cell of the open image is colored by which
  side of the gate it falls on, and the colors and the count follow the red line as you drag it.
  Nothing is written to the cells. Cells are judged exactly as the run judges them: the positive
  count equaled a real run's for all four normalizations, on one image and on a pooled scope. At
  2 million cells a redraw took 50-70 ms. QuPath's detections are hidden while the preview is on,
  because QuPath draws them over it, and come back when you untick it or close the dialog. With
  **GMM (Gaussian)** selected, the histogram also draws the two fitted components.
- **Harmony version** (Run Clustering > Batch correction, and `harmony_version` in a YAML
  batch). **harmonypy 0.2.0** stays the default and is the same on every platform.
  **harmonypy 2.1.0**, a C++ rewrite, is offered on Linux and macOS: about 24 times faster on
  the CPU (7 s against 170 s for 500,000 cells, with 0.2.0's convergence settings). It has no
  Windows build. harmonypy is GPL-3.0, so QP-CAT does not ship it: the first run that asks
  for it downloads it from PyPI, checked against pinned file hashes, into a folder inside the
  analysis environment. The two versions give different corrected values for the same data
  (KMeans clusters on 4,226 cells agreed at an adjusted Rand index of 0.72), so a note under
  the dropdown says so on every platform, every Harmony run logs which version ran, and
  `RUN_INFO.txt`, the audit log and the Workflow tab name it (`harmonypy 2.1.0`).

### Fixed

- **Phenotyping thresholds could outlive what they described.** Changing the scope, or opening
  another image under **Current image**, kept the old histogram and suggestions, which came from
  other cells than the run would normalize. They now clear, and **Compute Thresholds** recomputes
  them.
- **Text no longer gets cut off in the dialogs.** Row labels, buttons and long checkboxes read "..."
  or lost their last line at the default window size, for example **Load Config from file...**,
  **Browse...**, the two help links in Phenotyping, and every row of **Manage Saved Results**.
  Labels now keep their full width, long text wraps, and crowded rows continue on a second line.

### Changed

- **QP-CAT's Python worker no longer picks up packages and libraries from outside its
  environment.** A `pip install --user` package in `~/.local`, a `PYTHONPATH` or `PYTHONHOME`
  QuPath was started with, and `LD_LIBRARY_PATH` folders a QuPath launch script added (for
  example another environment's PyTorch and cuDNN for DJL) all reached the worker ahead of the
  locked packages. On a GPU cluster this brought back a crash the lock had fixed. The worker now
  starts with user site-packages off, `PYTHONPATH`/`PYTHONHOME` empty, and on Linux
  `LD_LIBRARY_PATH` set to the environment's own `lib` folder plus any folder holding the NVIDIA
  driver. Whatever was not passed on is named in the QuPath log.
- **Harmony runs on the CPU when it would not fit in GPU memory.** In the GPU environment,
  Harmony needs about 2.6 KB of GPU memory per cell (measured on an RTX 3090: 1.3 GiB at
  500,000 cells, 5.2 GiB at 2 million, 12.6 GiB at 4.9 million, where it took 49 s). QP-CAT now
  compares that estimate with the GPU's free memory, uses the CPU when the run would not fit,
  and says so in the log and the result's warnings. The run record names the device
  (`Harmony over 17 images on the GPU, harmonypy 0.2.0`), because the GPU and the CPU can
  converge after a different number of iterations and give slightly different corrected values.

- **The main QP-CAT windows show the running version in their title bar**, for example
  *QPCAT - Run Clustering  v. 0.23.3*: clustering, phenotyping, embedding, Plot & Gate,
  neighborhoods, spatial statistics, Modify Clusters, Manage Saved Results, the import and
  export dialogs, environment setup, the Python console, the MCP server window and System
  Info. A screenshot or a bug report then says which release it came from, and a second,
  older copy of QP-CAT that QuPath loaded instead of the new one shows at a glance. Dialog
  Position Manager 0.4.3 and later ignore the version, so saved window positions survive an
  upgrade; with an older Position Manager each upgrade starts these windows at their default
  position once.

## [0.23.2] -- 2026-10-29 -- records that name every image and annotation

### Changed

- **Run records name what a run used.** `RUN_INFO.txt` and the project audit log list every
  image of a multi-image run with its cell count, and every selected annotation of a run
  narrowed by a selection: class, name (or `(unnamed)`), QuPath object ID and the detections
  inside it. Before, they gave only a count, and an annotation-restricted run recorded no
  more than the fact that one was selected. Each image's Workflow tab entry reads like
  `Input: 2 annotations (Tumor x1, Stroma x1), 775 cells clustered` and names the
  `RUN_INFO.txt` that holds the full lists.

## [0.23.1] -- 2026-10-28 -- Harmony on every scope, and records that say what it did

**Results that change from 0.23.0:** a run on the current image with an annotation selected
now clusters only the cells inside it; neighborhood enrichment follows the permutation
setting, so above 50,000 cells it runs 100 (or 50) permutations by default instead of 1000.

### Fixed

- **Batch correction (Harmony) could stay grayed out for the life of the Run Clustering
  dialog** when the dialog was opened before QP-CAT's Python environment had started, as on
  the first run of a session. Its tooltip then said Harmony was not installed, whatever the
  scope; reopening the dialog later enabled it. The checkbox is now grayed out only when the
  environment has started and lacks harmonypy. Reported for **Specific images...**; it
  affected every scope.
- **Records of a batch-corrected run now say what Harmony did.** `RUN_INFO.txt`, the audit
  log and each image's Workflow tab read `Harmony over 3 images` (or `areas`) instead of
  `true` / `enabled`, and say that cluster means, the heatmap and marker rankings are
  corrected values. A correction requested on a run with one batch (possible from a YAML
  batch file) no longer skips silently: the result carries a warning and the record reads
  `requested, NOT applied`.
- **The Workflow tab of a multi-image run named no saved result.** Every image read
  `View Past Results -> '(not saved - no project open)'`; it now names the result.
- **Selecting an annotation now limits the run to the cells inside it.** With only an
  annotation selected (what clicking one in QuPath does), every cell in the image was
  clustered while the *Composition by annotation* tab was still offered. Measured on a
  1,530-cell image: 1,530 clustered, 409 inside the annotation; now 409. Choose k uses the
  same selection. Cells inside two overlapping annotations are counted once.
- **Neighborhood enrichment ignored the permutation setting** and always ran 1000. It now
  uses the same count as Moran's I and Geary's C. A count you set below 100 is flagged in
  the Run Clustering dialog and in the result's warnings: a permutation p-value cannot fall
  below 1 / (permutations + 1), so 19 or fewer can never reach 0.05. `RUN_INFO.txt` records
  the count used (`perms=1000 (auto)`), not the setting `0`.
- **Marker rankings:** log2 fold-changes such as +37 or -33, which came from dividing by a
  zero guard when the other cells' mean was exactly zero, now read `>=10.000` /
  `<=-10.000` in the table, the fingerprint bars and the LLM prompt, also for results saved
  earlier.
- **Cluster Explainer:** a cancelled call, and one that fails inside QP-CAT, is now written
  to the project audit log (`LLM EXPLAIN [CANCELLED]` / `[FAILED]`) with the provider, model,
  endpoint and how long it ran, so a call stopped because it hung leaves a record. The
  status line counts only the clusters the reply answered (*Done. 5 of 7 clusters
  explained*).
- **Run Clustering dialog:** the class list refreshes after a run from the dialog; a run
  restricted to classes only some images hold says how many images it covers (*Cluster 1 of
  8 project image(s)?*); **Current image** becomes available when an image is opened while
  the dialog is open; the run-cost line follows the spatial statistics and measurement
  choices; and the "overwrite coordinates?" question is asked for multi-image runs too, not
  only when the open image has the columns.
- **3D View tab:** without a 3D embedding its guide said points were placed by one; it now
  says they are placed by three measurements you choose.
- YAML `spatial_stats.persist_plots` had no effect; it now decides whether the spatial
  statistics save PNGs, overriding the preference for that run.
- Dialog titles: the rename, merge and save prompts in Modify Clusters carry the `QPCAT - `
  prefix, so the Dialog Position Manager does not confuse them with another extension's.

### Changed

- **The MCP server can no longer be started, or its token read, by a script.** Only its own
  window can; a Groovy script gets *Only QP-CAT's own MCP server window can start the MCP
  server; scripts cannot.* Code that sets out to get around this can, by reflection.

## [0.23.0] -- 2026-10-24 -- check your clusters, and bring scanpy labels back

**Upgrade if you export to AnnData or run neighborhood enrichment on several images.** The
AnnData export has failed on save in every release since 0.3.5 (fixed below), and
neighborhood enrichment on a multi-image run shuffled labels across images, so a difference
in composition between images read as neighborhood structure. Also new: importing labels
and measurements back from AnnData, stability and known-class validation, a Leiden
resolution comparison, and Leiden runs that reuse the neighbor graph and need about half the
memory.

**Results that change from 0.22.0:** neighborhood enrichment z-scores on multi-image runs;
Choose k's suggestions, which now come from the matrix the run clusters; and AnnData exports,
which name each cell by its QuPath object id instead of 0, 1, 2...

### Added

- **Import labels and measurements from AnnData (.h5ad)** (issue #20), under *Results &
  populations*. Pick an `obs` column to become the classification, and numeric columns and
  `obsm` embeddings to become `AnnData: ...` measurements; scanpy's colors for the column
  come along. Cells are matched by QuPath object id, which the export now writes as the
  cell names together with the image id, so labels made in Python after filtering or
  joining images still find their cells. Before anything is written, the dialog reports
  how many cells matched in each image; unmatched cells are left alone. Tested end to end:
  two exported images, joined and clustered in scanpy, came back with every cell's
  cluster and values matching the file.

- **Validation: stability across seeds, and agreement with known classes.** Two optional
  checks in a new *Validation* section of the Clustering dialog, both off by default, shown
  in a new **Validation** results tab and saved with the result.
  - *Stability across seeds* re-runs the clustering (Leiden, KMeans, MiniBatch KMeans or
    GMM) with other seeds -- 5 extra runs by default, with seeds seed+1 to seed+N, recorded
    with the result -- and reports the adjusted Rand index between every pair of runs and,
    per cluster, Pixie's consistency score (how many re-run clusters it takes to hold 95% of
    a cluster's cells; [Liu et al. 2023](documentation/references.md#validation-stability-across-seeds-and-agreement-with-known-classes)).
    It multiplies the clustering time, so the pre-run cost line says so and the scale guard
    counts it.
  - *Agreement with the classifications the cells already have* compares the clusters with
    a prior phenotyping or ground truth: adjusted Rand index, normalized mutual information,
    a cluster x class table, purity, and Cohen's kappa after matching each cluster to at most
    one class (Hungarian algorithm). Unclassified cells are left out and counted.
  - Neither check is available in YAML batch runs. *Agreement* is off in *Analyze current
    cell classifications*, where the classes are the labels.
- **The 3D View tab has the guide bar and Documentation link every other results tab has**,
  and the Embedding Plot tab now says that distances between clusters in the layout are not
  interpretable, as the 2D tab did. The Matrix Plot and Stacked Violin guides say how values
  are scaled (Matrix Plot: each marker 0-1 across clusters; Stacked Violin: not rescaled).
- **Compare Leiden resolutions.** A third option in the Clustering dialog's *Validation*
  section, Leiden only: the run's neighbor graph is partitioned again at each resolution in a
  list (default `0.1, 0.2, 0.4, 0.6, 0.8, 1, 1.5, 2`), and the **Validation** tab gains a table
  of cluster count, smallest and largest cluster, and adjusted Rand index with this run and
  with the next resolution. The graph is built once, so each resolution costs one Leiden pass.
  No resolution is suggested; ranges where the partition holds steady are what to look for
  ([Zappia & Oshlack 2018; Lambiotte et al. 2014](documentation/references.md#comparing-leiden-resolutions)).
  **Use selected resolution** sets it in the open Run Clustering dialog, and that run reuses
  the graph and embedding. On the synthetic dataset (11,421 cells) the first run, comparing
  eight resolutions, took 47-73 s and the re-run at the chosen one 7.5-8.4 s. Not in YAML batch runs.
- **Changing only the Leiden resolution no longer rebuilds the neighbor graph or the
  embedding.** QP-CAT keeps the last run's graph and embedding in memory and reuses them
  when the next run has the same cells, in the same order, the same preprocessing and the
  same `n_neighbors` and seed; the embedding is reused for any algorithm. Results are
  identical to a rebuild. At 300,000 cells (`n_neighbors` 50) the graph took 107 s, and a
  seeded UMAP took 60 s at 100,000 cells (synthetic data). At most a tenth of RAM is kept;
  it is freed when the Run Clustering dialog closes, another project opens or another kind
  of analysis starts, and the pre-run memory check counts it. `RUN_INFO.txt` and the audit
  log record what was reused. Preference: **Reuse the neighbor graph between runs** (on).
  Suggested by Clément Cazorla ([@koopa31](https://github.com/koopa31)).
- **A suggested threshold that marks more than 95% or fewer than 5% of cells positive is
  flagged** under the histogram counts, and **Apply to All Markers** names the markers it
  flagged, so a poor suggestion shows up whichever method made it.

### Changed

- **Leiden needs about half the memory.** QP-CAT now builds Leiden's igraph graph from the
  neighbor graph's arrays instead of through scanpy, which made a Python tuple per edge; the
  labels are identical (tested against `sc.tl.leiden` at several resolutions). On the same
  300,000-cell, `n_neighbors` 50 graph, Leiden's peak memory was 2.34 GB against 5.05 GB through
  scanpy, in about the same time (50-57 s against 47 s). The pre-run memory check was refitted
  to new measurements (3.01 GB for the neighbor search plus Leiden at that size), so it no
  longer warns about Leiden runs that fit.
- **RUN_INFO.txt has a *Validation* line** naming the checks a run asked for (stability across
  seeds and its runs, agreement with existing classes, compared Leiden resolutions).

- **The Neighborhood Enrichment tab is now a table with the edge count behind every
  z-score**, e.g. `7.3 (6061)`, so a large z from a handful of edges reads as such, and the
  line above it says how labels were shuffled. It has the same **Copy text / Copy CSV /
  Save CSV...** buttons as the other spatial tables. The heatmap moved to **Neighborhood
  Enrichment (plot)**. Results saved before this version show z without counts.
- **Stacked violin: twice the row height, angled labels, the marker in bold.** At 34
  measurements the rows were too flat to read a shape, an inch above the plot was empty, and
  the marker was hard to find in vertical labels such as "Nucleus: CD3 std dev". Rows are now
  twice scanpy's height with no empty strip, labels sit at 45 degrees, the marker part of
  each label is bold, and the color scale moved under the dendrogram, which makes the
  figure narrower. The tab guide and results.md now explain the flat-based violins: each
  violin stops at the lowest value a cell has, and most cells often sit exactly there.
- **Marker names in bold everywhere QP-CAT lists measurements, not just the violin.** The
  marker part of a name ("Nucleus: **CD3** mean") is now bold in the dotplot, matrix plot and
  Geary's C figures, the Heatmap tab's column labels, the Marker Fingerprints cards, the
  measurement lists of the Clustering, Phenotyping, Compute Embedding and crop/table export
  dialogs, the phenotyping column headers and histogram title, and the axis titles of a
  two-marker plot. QuPath's "Cell: PCNA: Mean" names and the channel-first "CD3: Nucleus:
  Mean" names of the cell-detection extensions are recognized, and a hyphenated marker such
  as Ki-67 now draws with a hyphen in the figures rather than a spaced minus sign ("Ki - 67").
  The Marker Rankings, Spatial Autocorrelation and Geary's C text tables, tooltips and every
  CSV stay plain text. A highlighted Marker Fingerprints row is also readable in the dark
  theme now (it was light text on pale yellow).
- **The expression figures' color scales name their units.** scanpy's titles, "Median
  expression in group" on the stacked violin and "Mean expression in group" on the dotplot and
  matrix plot, never said that these figures draw the run's normalized values, so a violin
  scale running to 2 read as raw intensity. They now read "Median in cluster (z-score)" (or
  min-max 0-1, p1-p99 scaled 0-1, raw values, by Normalization) and "Mean in cluster (each
  marker scaled 0-1)". The dotplot's size legend reads "% of cluster above 0 (see note
  below)" instead of "Fraction of cells in group". The Heatmap tab names the units under its
  color bar and in the hover, and its end labels read "low" / "high", with "per marker" moved
  into the caption, so they no longer overlap.

### Fixed

- **AnnData export failed on save, in every release since 0.3.5.** The analysis
  environment has locked pandas 3 with anndata 0.12.6 since then, which cannot write pandas 3's string
  type, so writing any `.h5ad` raised *No method registered for writing ArrowStringArray*
  (the 0.22.0 script fails the same way in that environment). The export now builds the
  file with pandas' older string handling, scoped to that task.

- **Choose k swept the raw measurements, not the matrix a run clusters.** Its docs said it
  used the run's normalization and PCA precursor; it used neither, and it read every cell
  of the image whatever the selection or sub-cluster target. It now selects cells the way
  the run does and prepares them with the run's own code (normalization, spatial smoothing,
  batch correction, PCA precursor), and the dialog lists what was applied. On a test set
  where one loud noise marker sits beside two markers that separate three groups (five
  seeds), the elbow now says 3 every time where it said 2 on the raw values, and the
  silhouette says 3 every time where it said 2 in four runs of five. The sweep still reads
  only the open image: for a run over several images it says so, since batch correction
  then has one image to correct.

- **Class names lost their underscores in check-box lists.** "b_cell" showed as "bcell" in the
  Clustering dialog's **Cells to cluster** list, and the same applied to the spatial-statistics
  class picker, the result picker and the figure-export plot list. They now show names as
  written.
- **The dotplot and matrix plot had an empty band across the top**, the inch scanpy reserves
  for labels above the plot; the stacked violin already dropped it. All three now give that
  height to the rows.
- **The figure-export dialog promised the interactive plots "in v1.1".** It now says those
  plots are drawn in the Results window and points to **Save plot...** there.
- **Reproducibility guide: fewer spatial permutations are not free.** The guide listed the
  permutation count among settings that cost nothing but the output. A permutation p-value
  cannot be smaller than 1 / (permutations + 1) -- 0.001 at 1000, about 0.01 at 100 -- so
  fewer permutations coarsen every p-value. It now has its own group saying so.
- **Closing Modify Clusters threw away staged names without asking.** Names typed in, or
  sent over by the Cluster Explainer's *Use as cluster names...*, were lost if you pressed
  Close (or the window's X) before Apply. Closing with unapplied names now asks first, and
  says how many would be lost.
- **Different windows shared one title.** The per-image spatial-graph summary was titled
  like the question before it ("QP-CAT - spatial graph overlay"); it is now "QP-CAT -
  spatial graph summary". The image picker in *Analyze current classifications* said
  "Select images to cluster" (now "...to analyze"; sub-clustering says "...to sub-cluster"),
  and three confirmation prompts in Phenotyping and Cellular Neighborhoods were titled just
  "QPCAT". QuPath remembers a window's position by its title, so these shared positions too.
- **The MCP server window could show a tool call after "stopped".** A call the agent made
  just before the server stopped (a project change, the idle timeout, or Stop) could finish
  afterwards and replace "stopped: ..." with "tool call: ...", so the window looked as if
  the server were still answering. Calls from a run that has ended are no longer shown.
- **The Cluster Explainer said "claude.ai" wrote suggestions pasted from any chatbot.** With
  *Any chatbot*, the Model box started on "claude.ai", and that label was saved as the author
  unless you changed it. It now starts empty each time; left empty, the record says the
  chatbot was not named. The source line under Suggestions now reads, for example, "written
  by ChatGPT, as you named it (reply pasted in)" or "an AI agent that called itself ... (over
  MCP)", not "via CHATBOT". The audit log's `Image:` row names the result's images ("8
  images") rather than whichever image was open.
- **HDBSCAN noise was counted as a cluster in several places.** A run that found 5 clusters
  and 606 noise cells was listed as "6 clusters" in View Past Results and in the composition
  tabs, whose Noise column read 0 in every row, as did the Noise card in Marker Fingerprints.
  Noise now has its real count in those tables and cards, and every cluster count, including
  the completion messages, reads "5 clusters (+606 noise)".
- **After a run on several images, the Clustering dialog reopened with no measurements
  ticked.** Every other setting came back. Ticks are now kept when the list of measurement
  names is re-read from the images, so they also survive a change
  of scope; the same applies to the Analyze current classifications dialog.
- **The composition pies used JavaFX's default colors, not the cluster colors.** The legend
  above them showed the cluster palette, so a wedge could not be matched to its cluster. The
  pies now use the cluster colors. The exported composition figure was not affected; it is
  drawn separately.
- **Embedding plots drew cells past the plot frame after a pan or zoom.** Cells at the edge of
  the view painted across the axes. Points and gate outlines are now clipped to the plot box.
- **GMM and Triangle auto-thresholds sat on the spike of zero-intensity cells.** Most
  marker-negative cells have an intensity of exactly 0; fitted with that spike, GMM gave it
  one of its two components and Triangle took the first bin past it, so both thresholds
  landed at its edge. On the synthetic TME image tme_01 (*Cell: CD3 mean*, Percentile, 24.3%
  T cells by ground truth) GMM suggested 0.0045 and Triangle 0.0059, marking 37.8% and 37.2%
  of cells positive; they now suggest 0.129 (24.5%) and 0.033 (30.2%). Both now fit only the
  values between a spike of identical values at either end of the range (a spike: at least
  0.5% of cells at exactly the end value). Across the 8 images
  x 6 lineage markers of that dataset, GMM's mean balanced accuracy against ground truth went
  from 92.2% to 99.1% (Percentile; the other scalings move the same way) and Triangle's from
  93.0% to 95.4%. Gamma is unchanged.
- **The histogram's Pos/Neg counts were wrong for a threshold inside a bar.** Cells were
  counted a whole bar at a time, by the bar's center, so the GMM threshold above (0.0045,
  inside the first bar, 0 to 0.02) read "Pos: 1568 (100.0%)" while it marked 37.8% of cells
  positive. The counts are now exact to 0.1% of cells.
- **The threshold boxes showed a small gate as 0.** They rounded to two decimals, so the
  0.0045 above read "0", and clicking into the box and out again set the threshold to 0,
  which marks every cell positive. The histogram's Threshold box and each marker's gate box
  now show up to four decimals, the precision the suggestions are computed to.
- **Neighborhood enrichment shuffled labels across images.** The neighbor graph is built
  per image (or core, or section), but the permutation null behind each z-score shuffled
  cluster labels across every cell in the run, so a difference in composition between
  images read as neighborhood structure. Labels are now shuffled within each image or area.
  On the 8-image synthetic TME dataset (11,416 cells labeled by ground-truth type, kNN
  graph, k = 15, 1000 permutations, seed 0) this moved z by 3.0 on average over the 36 cluster pairs and by at most 8.9;
  no pair changed sign, and three crossed |z| = 2 (fibroblast-to-helper-T went from 0.3 to
  7.3). A single-image run is unchanged.
- **The post-hoc spatial CSV left out most of the enrichment matrix.** It wrote one
  direction of each cluster pair and no diagonal (a cluster next to itself), although a
  kNN graph makes A-to-B and B-to-A different numbers. It now writes every ordered pair, as
  `nhood_z` and `nhood_edges` rows keyed `A > B`.
- **Marker Fingerprints' "Markers per cluster" went to 12** while the run keeps the top 5
  markers of each cluster, so 6 to 12 changed nothing. It now stops at the number ranked.
- **Tooltips and help text pointed at documentation pages that have moved.** Five tooltips
  named `documentation/REFERENCES.md`, and others `GPU_ACCELERATION.md`, `BEST_PRACTICES.md`,
  `YAML_SCHEMA.md` and `HOW_TO_GUIDE`, all of which are now one-paragraph "Moved" notes. They
  name the live pages (`references.md`, `setup.md`, `spatial-neighborhoods.md`,
  `yaml-reference.md`, `batch.md`).
- **Results-window guide text described controls and colors that are not there.** The UMAP
  2D guide and the in-plot help said a double-click opens the image; one click already opens
  it, centers on the cell and selects it. The Stacked Violin guide sent you to a "Cluster
  Management dialog" (the button is **Modify clusters...**, then **Sub-cluster...**), the
  Embedding Plot guide to a right-click menu (use **Save plot...**), and the GMM note to an
  arcsinh option Normalization does not have. The Dotplot guide said dark means highest,
  which is backwards on the default Viridis map, and the Heatmap guide said red is high and
  blue low, true for one color map; both now point at the color bar. The Cluster Explainer
  said its API key lasts a QuPath session; it lasts one results window, and its
  Documentation link now opens the explainer's own page instead of the spatial tabs.
- **Export figures (batch) promised formats it does not write.** The dialog showed
  "SVG / PDF / EPS planned for v1.1" and said vector formats ignore the DPI; it writes PNG
  and TIFF only, and now says "No vector formats (SVG, PDF, EPS): raster only." A skipped interactive plot now points to **Save plot...**
  in the Results window instead of a "GUI exporter" that cannot export it either. The YAML
  batch's `workers` warning and the in-memory-config error no longer promise a v1.1.
- **The MCP server window described its idle stop and its reach too narrowly.** It said the
  server stops after "60 minutes with no tool calls"; any request carrying the token resets
  the clock, so it now says that. Its REACH line said "programs running on this computer as
  you"; any program on the machine that has the token can connect, under any account, so it
  now says that and where to keep the token. The client examples gave one JSON block for
  Cursor, Codex and Gemini CLI; Codex reads TOML and Gemini CLI uses `httpUrl`, and each
  now has its own. Nothing about the server's behavior changed.
- **The Cluster Explainer reported "Done" for replies it could not read.** A reply with no
  JSON array naming the clusters (prose, or the wrong shape) showed "Done. N clusters
  explained" over a table of "(no suggestion)"; it now reads "Failed: provider returned an
  unexpected response shape." An Anthropic reply was capped at 2,048 tokens, which a
  20-cluster run exceeds, and a cut-off reply looked the same; the cap is now 16,000, and a
  reply the provider stopped early (Anthropic `max_tokens`, Ollama's length limit) reads
  "Failed: the reply was cut off at the model's output limit". An Anthropic refusal is
  reported as one. Every failure shown in the tab is also written to the QuPath log at
  ERROR, and the cut-off or refused reply is kept in the audit log.
- **Smaller text fixes.** **Push to viewer now** now says to tick **Push graph edges to
  viewer**, not a "Viewer overlay" option that no longer goes by that name; the
  spatial-plots preference names **Export figures (batch)...**; Modify clusters lists
  **Split...** with rename, merge and sub-cluster. The Cluster Explainer no longer calls an
  empty cluster selection a too-large prompt, and an Anthropic "prompt is too long" error
  reads as one instead of a generic failure.

## [0.22.0] -- 2026-10-17 -- name clusters with any chatbot or agent; spatial results in microns

**Upgrade if you use 0.21.0 on several images at once:** a multi-image run while one of its
images was open in the viewer could lose that image's labels on save (fixed below). Also new:
naming clusters through any chatbot or an AI agent with no API key, Moran's I that actually
works, cluster confidence, Choose k, gates that save and replay, crop + feature-table export,
and every spatial distance from a clustering run reported in microns.

**One behaviour change to know about:** the Radius graph and co-occurrence Matrix radius
settings are now microns. A saved config that set either in pixels builds a different graph
on 0.22.0 (the automatic values are unaffected).

### Changed

- **Spatial results from a clustering run are in microns.** Each image's cell centroids are
  scaled by that image's own pixel size before any spatial statistic runs, so co-occurrence
  radii, Ripley's r, the radius graph, the spatial scatter's axes and the graph-distance
  measurements all come out in um -- as *Spatial statistics on existing clusters* already
  did. Before, a clustering run reported the same image in pixels ("49.7 to 717.0 px" where
  the post-hoc path said "24.2 to 349.4 um"), so the two could not be compared, and images
  scanned at different resolutions were measured on different scales. A run that includes
  an image with no pixel size stays in pixels and logs why. **The Radius graph and Matrix
  radius settings are now read as microns**: a saved config that set either in pixels gives
  a different graph on 0.22.0; the auto value (-1 / 0) is unaffected. Results save their
  unit, so reopened Ripley tabs label their axis correctly, and a regenerated spatial scatter
  is drawn in microns too. The Autoencoder's tile-size hint gives microns beside pixels.
  `SpatialFrameTest`.

### Fixed

- **In a run over several images, the co-occurrence "Matrix radius" was ignored.** Those runs
  compute statistics per image, and that path never passed the setting on, so the matrix
  figure always used the automatic radius.

- **Ticking a class in "Cells to cluster" ticked others too.** The list reuses its rows as
  it scrolls, and each reuse added another listener that was never removed. A tick then
  reached every class that row had shown, and scrolling copied one class's tick onto
  others, so a run restricted to chosen classes could quietly cluster a different set of
  cells. In the real dialog, ticking only the unclassified row also ticked four clusters.
  Present since 0.12.0 (the list first belonged to *Analyze current cell classifications*,
  which has the same bug), in every release up to 0.21.0. `ClassRowCellTest` fails on the
  old cell: scrolling alone turned 16 ticked rows of 31 into 31.

- **In a narrow window the Cluster Explainer's Provider rows cut their labels to "...".**
  At 640 px wide, "Provider:", "Endpoint:", "API key:", "(Ollama only)", the **Clear**
  button and "How do I set that?" were squeezed to an ellipsis while the fields beside them
  kept their width -- the "text that does not wrap" reported in September. The banner and
  guide text above were never the problem; screenshots at 926 and 640 px showed both
  wrapping. Labels, the button and the link now keep their width and the fields give way.

- **The figure DPI was in the preferences twice, with different defaults.** *QP-CAT: Run
  Clustering* listed **Plot DPI** ("default: 150, range 72-300") and **Plot resolution
  (DPI)** ("default: 300, range 100-600") -- one setting, registered twice. 0.18.0 added the
  second believing the first did not exist. One entry remains, *Plot resolution (DPI)*, with
  the true default (300); `results.md`, `reproducibility.md` and the Save plot tooltip now
  use that name, and `reproducibility.md` no longer says the default is 150. Checked over
  MCP: a change to 200 survives a QuPath restart.

- **Neighborhood enrichment from *Spatial statistics on existing clusters* appeared
  nowhere.** It is ticked by default and was computed, but the post-hoc path drew no
  heatmap and the results window has no other view of the matrix, so the window showed
  Ripley and co-occurrence only. It now gets the same Neighborhood Enrichment tab as a
  clustering run. Found running the queue check "Ripley and co-occurrence no longer claim a
  graph" over MCP (k=6 vs k=30: enrichment changed in all 55 pairs, Ripley in none -- as it
  should).

- **The enrichment tab and `spatial-statistics.md` described a red/blue map.** The figure is
  squidpy's viridis (purple to yellow), scaled to the matrix's own range rather than centred
  on zero, so "red = enriched, white = random" matched nothing on screen. Both now say which
  way the colours run and to read zero off the colour bar.

- **Changing the scope could drop or reset the classes you ticked.** The "Cells to cluster"
  ticks were rebuilt from whatever the new scope contained. A ticked class absent from the
  new images vanished from the choice without a word, and did not come back when the scope
  did; and choosing **Specific images...**, which shows no images until you pick some,
  turned every class back on, so the run covered every cell. The dialog now remembers the
  choice across scope changes, and a ticked class the scope lacks is named in the status
  line ("Ticked, but on no cell in this scope: ..."). Before, that line appeared only when a
  saved config was loaded. Found by the manual-queue check "The subset survives a save and
  reload", run over MCP.

- **"Replace classifications?" counted cells that the run never touches.** With a class
  restriction, the current-image prompt counted every classified cell on the image: ticking
  only the 120 unclassified cells warned that "1,410 of 1,530 detections ... will be
  REPLACED", and the run then left all 1,410 alone. It now counts the cells that enter the
  run and says how many keep their classification. The project-scope prompt, which said
  "any existing classification in these images will be REPLACED", now names the restriction.
  `ReplaceMessageTest`.

- **Every error dialog is now in the log.** All 55 error dialogs and notifications go through
  one helper, `ui/UserErrors`, which writes the title and text to the log at ERROR (a line
  starting `Error dialog "<title>"`) before showing it. 18 of them had no log line before, so
  a bug report or the log could not show what the user had been told. `UserErrorsTest` fails
  the build on a direct `Dialogs.showErrorMessage` / `showErrorNotification` call. Same helper
  and test as QPSC and the DL classifier.

- **A run over several images no longer loses the open image's labels.** The run wrote
  its labels into a second copy of each image read from disk, including the one open in the
  viewer, so the viewer kept showing the old labels while being marked as changed. Answering
  Yes to "Save changes?" then wrote the old labels and embedding back over the run's. The open
  image is now clustered in place and saved, and left marked unchanged. The same applied to
  project-scope phenotyping, thresholds, sub-clustering and the analysis of existing
  classifications. An open image that was NOT in the run is no longer marked as changed. Found
  re-walking the BINA workshop guide; `harness/QpcatOpenImageWriteBackScenario.java` reproduces
  it (3 failures on the old build, 0 on the new).

- **Nine things a documentation review found in the text shipped above**, every one of them
  verified against code before being counted. Two Documentation links -- Stacked Violin and
  Spatial Scatter -- still landed on the wrong section, because the new sections were added
  without deleting the old anchors and a browser takes the first. A menu path that does not
  exist (*Analyze > Post-hoc spatial statistics*; it is **Explore & spatial > Spatial
  statistics on existing clusters...**). Seven references to a version, 0.21.1, that has never
  been released. A description of the post-hoc measurement filter that the code never
  implemented (it does not drop shape or size columns; the docs now say what it does drop).
  The results-window table for Percentile normalization grouped it with Min-Max as "the
  measurement's own zero" while the figure's own caption, correctly, said the 1st
  percentile. The Stacked Violin description had its axes backwards and claimed widths were
  comparable; scanpy draws every violin to the same width by design. "Cohort mean" in the
  Dotplot caption -- a pathologist reads cohort as patients -- is now "mean over all cells
  in this run". The Dotplot's colour, "mean expression level", is a per-marker 0-1 rescale and
  is labelled as such. And the statistical inference above, corrected in place.

- **A failed optional statistic no longer raises the "This result may not be usable"
  banner.** Its note went into the quality-warning channel and so appeared under a heading
  that contradicted it. Requested-but-missing outputs now have their own neutral banner,
  "Not produced in this run", their own saved field, and their own line in the run record.
  The note itself no longer quotes the exception -- which for the original defect rendered
  as `(IndexError: )`, an empty parenthesis -- and names the menu item to retry from.

- **A long applied-class name squeezed the 3D View legend's cell count down to an
  ellipsis** (`cluster3d-core` 0.1.13). `SavedResultApplier.apply` namespaces every applied
  class with the result name, so the legend's ~160 px name column gets
  `auto_20260927_015057_hdbscan: Cluster 0`. Measured at that width with a four-digit
  count: the name was drawn at 178 px against a 286 px preference, and the **count at 13 px
  against 33** -- inside the row, but rendered as an ellipsis where a cell count should be.
  HBox shrinks every shrinkable child proportionally, so the count gave up two thirds of its
  width to a name with far more to give. The name now absorbs the whole squeeze and the
  count is pinned at its preferred size, because the count is how you check an apply landed
  on the number of cells you expected. The name also elides from the LEFT -- a trailing
  ellipsis left every row reading `auto_20260927_015057...`, which is the part they share --
  with the full name on a tooltip.

  **Worth recording: QP-CAT's own 3D View had already stopped showing this**, because the
  previous fix in this section hands the pane the result's grouping rather than reading each
  cell's class, and that grouping uses bare `Cluster N`. Verified by applying a namespaced
  result to the harness project -- the cells carry
  `auto_20261009_215650_kmeans: Cluster 1` and the legend reads `Cluster 1  1932`. The
  defect was still live anywhere the pane reads classes directly, which is the standalone
  Cluster 3D Navigator and any class name longer than the column.

- **Moran's I has never worked, in either place it is computed.** The Spatial
  Autocorrelation tab could not appear, and nothing said so. Two defects in the same
  `sq.gr.spatial_autocorr` call, written out twice -- inline in `run_clustering.py` and
  again inline in `spatial_stats_standalone.py` -- each sufficient on its own:

  1. `copy` was left at its default `False`, so squidpy returns `None` and writes to
     `adata.uns`; the next line read `df.index`. Present since the feature was written.
  2. `genes` was omitted, so squidpy does `genes = adata.var_names.values` and indexes
     AnnData with it. Under the pinned pandas 3.0.5 that is an `ArrowStringArray`, which
     anndata's `_normalize_index` rejects with a bare `IndexError` carrying no message.

  Both were swallowed by `except Exception` and logged, so the tab was simply absent --
  indistinguishable from not having ticked the box. Corroborated before fixing: of 12
  saved results across four projects whose JSON carries `nhoodEnrichment` (computed a few
  lines above, under the same gate), not one carries `spatialAutocorrJson`.

  The call now lives once, in `spatial_stats.run_moran_i`, where `genes` and `copy=True`
  are the contract rather than optional arguments. Verified end to end on a fresh
  eight-image synthetic TME project through the hidden-GUI harness: before, the log read
  `Spatial autocorrelation failed:` with an empty message and no tab; after,
  `Moran's I computed for 8 markers (p from pval_sim_fdr_bh)` with CD20 highest
  (I = 0.568, the B-cell follicles) and PanCK next (0.369, the tumour nests).

- **A spatial statistic that was requested and did not arrive now says so.** Each one is
  computed inside its own `except Exception`, so a failure left no tab and no message.
  `quality_warnings` could not carry the news either, because it was written before the
  spatial section ran; it is now assembled once, last, after the spatial and plot
  sections. The post-hoc summary's Statistics column names what was asked for and is
  missing, instead of only listing what arrived.

- **Moran's I and Geary's C reported an uncorrected, normal-theory p-value and discarded
  the ones they paid for.** Geary ran up to 1000 permutations and then picked `pval_norm`
  first out of squidpy's nine result columns (six of them p-values), so `pval_sim` was
  computed and thrown away, and the Benjamini-Hochberg column squidpy produces by default
  was never read at all.

  Measured on 34 markers x 2000 cells of i.i.d. noise (seed 7, kNN k = 15, 1000
  permutations), where no spatial structure exists: `pval_norm` flagged 3 markers below
  0.05, `pval_sim` flagged 9, and either FDR column flagged none. The two are not
  refinements of each other (Spearman 0.60, maximum difference 0.315).

  *Corrected 2026-10-10 after review.* An earlier version of this entry, and the guide
  bars, read the 3 as evidence against the analytic p. It is not. Both p-values are
  **one-sided** (`two_tailed` defaults off and QP-CAT leaves it), so under the null each is
  uniform on (0, 0.5] and 3 of 34 below 0.05 is exactly nominal. The 9 is the anomaly -- the
  permutation null running about three times hot on this data -- and it went unremarked.
  The case for the corrected column rests on the multiple-comparison argument alone.

  *Also found in review:* the permutation p has a floor of 1 / (permutations + 1), and
  the adaptive count drops to 100 above 50,000 cells. After BH across 20 measurements the
  lead column cannot read below m / (k x (permutations + 1)) -- 0.198 when one marker
  carries the structure, 0.040 when five do -- so the floor bit hardest in exactly the case
  worth finding. Resolved by the entry below, which stops the p-value being the lead at all.

  Both tables printed a line naming the exact column; the Geary CSV carried both p-values
  and the method; a result saved earlier says the method was not recorded rather than
  implying its number was corrected. Moran's I is given the same permutation count as
  Geary's C (3.2 s for 8 markers over 3,098 cells).

### Added

- **Choose the GPU on a multi-GPU machine.** A new preference, *Edit > Preferences > QP-CAT:
  Python environment > GPU device (all Appose extensions)*, pins the Python worker to one
  NVIDIA card. The default `auto` picks the card with the most free memory when the worker
  starts and keeps the allocation of a cluster scheduler that sets `CUDA_VISIBLE_DEVICES`.
  The cards found and the one chosen are written to the log. Restart QuPath to move a
  running worker. See [setup](documentation/setup.md#which-gpu-on-a-multi-gpu-machine).

- **The Cluster Explainer works with any chatbot, with no API key.** A new provider, *Any
  chatbot (copy prompt, paste reply)*, replaces the Run button with three steps: copy the
  prompt to the clipboard, paste it into claude.ai / ChatGPT / Gemini / Copilot / a local
  model you already use, paste the reply back, read it. The prompt is the one the API
  providers get -- built in one place in `run_llm_explainer.py`, from the same marker
  rankings, with the same no-p-value rule -- and the reply goes through the same parser,
  fences and chat around the JSON included. The Model box becomes a label for the record;
  the saved result and the audit log carry provider `CHATBOT`, that label, and the prompt and
  reply verbatim; token counts are recorded as unknown. Run end-to-end on 2026-10-12 in a
  real QuPath: prompt copied off the system clipboard (3,124 characters, six clusters),
  answered by a Claude model outside QuPath, pasted back, six rows in the table.

- **An AI agent you already use can name the clusters, with no API key and no copying.**
  QP-CAT can open a small local [MCP](https://modelcontextprotocol.io)
  server offering exactly three tools -- `qpcat_list_results`, `qpcat_explain_prompt`,
  `qpcat_set_explanations` -- so "explain the clusters in my latest QP-CAT result" in Claude
  Code, Codex, Cursor or Gemini CLI does the whole round trip: the agent reads the prompt out of
  QuPath, answers it on your subscription, and writes the explanations into the saved result,
  the Cluster Explainer tab, and the project audit log with provider `MCP` and the agent's own
  label. The suggestions remain what they are on every provider -- proposals to check against
  the markers, for research use, not labels to publish or act on clinically. One prompt, one
  parser, one scrubber, shared with the clipboard and Anthropic paths;
  the prompt is built in one place in `run_llm_explainer.py` and the reply goes through the
  same `parse_response`. MCP is not an entry in the Provider box, because the agent initiates,
  not the tab; the tab shows a line saying which agent wrote the table and when. If a result
  already has explanations the tool refuses unless the agent passes `overwrite: true`, naming
  the existing source and date; the refusal is recorded in the project audit log as an
  `=== LLM EXPLAIN [REFUSED] ===` block, and an accepted overwrite adds an `Overwrite: replaced ...` row, so the choice is in
  the lab's record and not only in the agent's transcript.

  Four things the persona tests changed before release. `qpcat_set_explanations` requires the
  `prompt_hash` (and takes the `top_n` / `cluster_ids`) the agent got from
  `qpcat_explain_prompt`, rebuilds the prompt and refuses on a mismatch, so the audit log
  records the prompt actually answered -- the first draft recorded the default prompt whenever
  the agent had asked for fewer markers or clusters. Its success text counts honestly --
  `Saved N suggestions (K with a phenotype, M the model declined or did not answer) to the
  clustering result "<name>"` -- and names rows whose cluster id matched nothing instead of
  dropping them in silence; unknown argument names and a string where `overwrite` wants a
  boolean are each refused with a message naming the accepted form, before the rate limiter
  runs; cluster ids the result does not have are refused once the result is read, with the ids
  it does have listed; a blocked interface thread is reported as that, not as "no project is
  open". `qpcat_list_results` sorts by each result's own timestamp rather than file date (a
  copied project had put a two-day-old result first under a "newest first" promise), and
  reports a coarse scope -- `1 image`, `8 images` -- never the image's name, which the first
  draft had sent as the scope label. And the audit entry carries the client's `User-Agent` and
  that coarse scope beside the agent label, which stays self-reported and is recorded as such.

  **The server is off on every installation and after every restart**, because there is no
  preference that can remember "on" -- the state is in memory only. Turning it on is two steps,
  a menu item that opens a window and a **Start server** button inside it, so the window's
  explanation is read before any port is bound; turning it off is one click. It binds
  `127.0.0.1` on port 51516, falling through to 51517-51525 if that is taken and saying which
  one it bound (`qupath-mcp` holds 51515, so both can run), refuses any request whose `Origin`
  or `Host` is not loopback (the one MUST in the specification's transport security warning,
  and a loopback bind alone does not stop a web page you visit from posting to the port),
  requires a
  token minted fresh on each start and shown in the window only for as long as that server runs
  (QP-CAT never logs or persists that token; the agent's own configuration does hold it, which
  is why it dies at Stop), rate-limits to 120 tool calls a minute with `qpcat_list_results`
  exempt and a retry-after in the refusal, and stops itself when the project changes or after
  60 minutes with no authenticated request; start and stop each write a line to the project
  audit log. A managed install can remove the feature with `-Dqpcat.mcp.disabled=true` in the
  launcher's Java options: both menu items disappear and a start attempt refuses with a message
  naming the property. It is not a preference, so nothing can persist "on". No tool takes a
  path, a URL or a filename -- a result is named only by exact membership in the list the agent
  was given -- and no tool runs Groovy, reads an image, or reads a cell. That last point is the deliberate difference from
  `earthmover-support/qupath-mcp`, which inspired the transport and whose own security page
  states that its tools can run any code in QuPath with the user's privileges. The transport is
  a raw `java.net.ServerSocket`, not `com.sun.net.httpserver`, because the official 0.7.0
  Windows build's jlinked runtime has 24 modules and `jdk.httpserver` is not one of them. The
  maintainer section of the new page records why.

  Also new, and the reason this could be wired at all: **explanations are now persisted, for
  every provider.** `toBundle`, `setLlmExplanations` and `hasLlmExplanations` had been written,
  documented and called from nowhere since the explainer shipped, so explanations lived in the
  open window and the audit log and died with the window. A single new
  `persistLlmExplanations` writes them into the saved result atomically (temp file, then
  `ATOMIC_MOVE` -- a saved result can be hundreds of megabytes of per-cell arrays and a
  truncating write would destroy it), and the MCP tool, the clipboard path and the API paths
  all call it. Covered by a Gson round-trip test, because that bundle had never been through
  one.

  **Measured:** the module list of the official QuPath 0.7.0 Windows runtime, read on
  2026-10-12 -- 24 modules, no `jdk.httpserver` -- which decided the transport. Then, on
  2026-10-13 on Linux, 84 new Java tests across ten files (55 in the `mcp` package) and 8 new
  Python tests (7 for the MCP provider); the suite passes. They include raw-socket cases for a chunked body (411), a body over 1 MB (413), `Expect:
  100-continue` (417), a non-loopback `Origin` (403) and a missing token (401); and one
  hidden-`QuPathGUI` harness scenario against a real project with a Python client over HTTP:
  start, 401 without the token, `tools/list` names three tools, six saved results listed, a
  traversal name refused with no path echoed, the prompt returned (3,494 characters), six
  suggestions saved with provider `MCP` and the agent label as model, the second write refused
  without `overwrite`, `overwrite: true` replacing and saying so, a project change stopping the
  server and clearing the token, and the port refusing connections after the stop. The project
  audit log of that run does not contain the token. **Not run: the jpackaged QuPath runtime**
  of the official Windows and macOS builds -- its module list was read, the code has not been
  executed on it. The 60-minute idle stop has never fired either.

  **Clients that have connected: Claude Code, on Linux, on 2026-10-13** -- registered with
  the documented one-liner, `claude mcp list` reported `Connected`, and the connection was
  refused after Stop server; Claude Code never drove a tool. A Python MCP client drove all three
  tools in the harness run above and, by hand, against a real QuPath window; the Explainer
  tab's live update was seen in the UI designer's walks on that real window (the harness opens
  no window). No agent has yet run the three calls on its own from one typed sentence. **Not Codex, not
  Cursor, not Gemini CLI, not VS Code, not Claude Desktop, on any platform**: their
  configuration snippets are written from each client's published format and are each
  labeled unverified. The specification
  requires clients to accept the plain-JSON responses this server returns. Also unverified: whether a loopback-only Java listener raises a
  firewall prompt on Windows or macOS. New documentation page: `documentation/mcp-server.md`.

### Changed

- **The Moran's I and Geary's C tables now lead with the statistic, ranked, and show a
  per-image consistency count; the p-value is a guard, not the ranking.** Three reasons,
  each measured. At cohort scale the p saturates (at a million cells I = 0.001 is
  "significant") and a column of zeros ranks nothing. A pooled p cannot tell tissue from
  a slide: on a two-image construction where one image carries a gradient and the other is
  noise, the pooled I is 0.17 with q < 1e-9, and only recomputing I inside each image shows
  0.50 in one and -0.02 in the other. And the empirical permutation p has the floor
  described above. A field-practice review (per-marker Moran's I is not standard in
  multiplex antibody imaging; where spatial transcriptomics uses it, it is a ranking and
  feature-selection device, and the benchmarks find it among the best rankers and the
  worst-calibrated p-values) pointed the same way.

  So: each table is sorted by I (or C). An **Areas** column counts in how many of the run's
  independent areas (images, cores, sections) the measurement's own I reaches the cut, with
  a measurement-by-area grid under the table (up to twelve areas; past that, the CSV). The
  cut is a new preference, **Spatial Autocorrelation Threshold**, default 0.05 -- the filter
  10x Genomics' Loupe Browser applies to its spatial enrichment table (I >= 0.05 and BH
  p <= 0.05), the same shape. Areas under 50 cells do not vote. The **q** column reads
  squidpy's `pval_z_sim_fdr_bh`, the normal tail of the permutation distribution, which has
  no floor; the empirical p moves to the CSV as `p_value_uncorrected`. The uncorrected p
  column is gone from the screen. The Spatial Autocorrelation tab gains the same Copy/Save
  CSV buttons as Geary's C (`qpcat_moran_i.csv`), and both CSVs are long form with one row
  per (measurement, area). Guide bars and both docs rewritten around "which measurements vary
  with position, and in how many images". Results saved before this show no Areas column
  and say so.

- **The Dotplot's dot size was labelled "fraction of cells expressing", which under the
  default normalization it is not.** scanpy sizes each dot by `obs_tidy > expression_cutoff`
  with the cutoff at 0.0, reading `adata.X` -- which here holds the NORMALISED matrix, so
  the cutoff moves with the Normalization setting. With Min-Max, Percentile or None it
  lands on the measurement's own zero and the usual reading holds. With **Z-score**, the
  default, it lands on the marker's mean over every cell in the run instead: measured on
  3,098 real cells,
  DAPI read 0.495 against 1.000 actually carrying signal, CD3 0.258 against 0.352.

  No cutoff is invented per mode. The figure's caption now states the cutoff and the
  units, and says plainly under z-score that this is not the fraction expressing; the tab
  guide and `results.md` say the same. The figure is skipped, with a warning naming the
  measured spread, only when the dot size genuinely encodes nothing -- which happens on
  measurements with no zero floor, where Min-Max puts every cell but one above the cutoff.

- **Geary's C plotted a marker with no finite C as a bar at zero.** The null for this
  statistic is C = 1, so a zero bar is the tallest "positive autocorrelation" bar on the
  chart and reads as the strongest result rather than a missing one. Such markers are now
  omitted and the title counts them.

- **Captions collided with the figure's own tick labels.** `save_scanpy_plot` stamped the
  caption at a fixed offset below the axes, but a dotplot's marker names are rotated
  vertical and run far past them. The caption is now placed below the measured extent of
  the tick labels, and soft-wrapped.

- **Five Documentation links resolved without describing their tab.** Anchor resolution
  was never the question -- `DocLinkAnchorsTest` passed throughout. Moran's I, Geary's C
  and Neighborhood Enrichment all landed on one shared table row (and the table had no row
  for Neighborhood Enrichment at all); Stacked Violin landed on a section where the word
  "violin" appeared only as the anchor; Spatial Scatter landed on the Embedding section,
  and "spatial scatter" appeared nowhere in `results.md`. All five now have their own
  sections.

- **The 3D View tab described a different run from the one named in its title bar.** The
  tab asked each cell what it was classified as, rather than asking the result what it had
  grouped that cell into. Those are the same thing right after a run and nothing afterwards:
  reopening a saved result does not restore the classifications it produced. On a project
  where a later run had been applied to four of eight images, the CLASSES panel listed six
  ground-truth cell types beside four `Cluster N` labels while the window claimed to show
  one seven-cluster result. The counts matched the live hierarchy exactly -- 5,980 cells
  under the cell types, 5,423 under the cluster labels, 18 unclassified -- so nothing about
  the display looked broken.

  The results window now hands the 3D pane the result's own grouping, through a new
  `labelOverride` on `cluster3d-core`'s host entry point (0.1.12). Nothing is written to
  the hierarchy; a cell the result does not cover reads as ungrouped rather than being
  guessed at. Checked by opening a six-cluster result on cells carrying a seven-cluster
  run's labels and confirming the panel reports the six-cluster counts.

### Added

- **A saved result now records each cell's object id**, not just its position. Matching a
  saved cell back to a detection was keyed on the centroid quantised to half a pixel. That
  is exact while the detections are untouched -- measured across 11,421 cells in eight
  images, zero collisions -- but it is positional: re-segmenting an image moves centroids,
  and a moved centroid can quantise onto a **different** cell's key. That labels the wrong
  cell, and because a match was found, nothing is reported. `PathObject.getID()` cannot
  collide that way; QuPath persists it, confirmed stable across reload on all eight images.

  Written as `cellObjectIds` beside the existing per-cell columns, and omitted entirely
  rather than stored as a column of nulls. A result saved before this still matches on its
  centroid, and an older QP-CAT reading a newer result ignores the field. The one matcher
  lives in `CellMatcher`, which `SavedResultApplier`, the post-hoc spatial workflow and the
  3D View all share; gate application takes the same id-first path, where its fallback
  search was tolerant enough to return a *neighbouring* cell.

- **Gates can be saved, reloaded, and are recorded when they classify anything.** A gate
  assigns a classification to thousands of cells, which is an analysis decision someone
  will be asked to justify; until now it lived only in the dialog that drew it. There are
  **Save gates... / Load gates...** buttons on both gate bars, and -- separately --
  **every Assign class... writes its polygon into `<project>/qpcat/gates/` unasked**, with
  an operation-log line naming the file. The file is readable JSON: the axis mode, the two
  column names, the scope, a coordinate fingerprint, and the data-space vertices.

  **The design came out of a measurement that the plan had not anticipated.** The backlog
  entry asked for "export and re-import of the gate definition". That is only safe for one
  of the two axis kinds. 600 cells in three well-separated blobs, a gate drawn around one
  blob holding about 200 of them. Re-lay the same cells -- reflect, rotate 37 degrees,
  rescale 1.1, which changes no neighbour and no cluster -- and drop the same polygon back:

  | | original layout | same gate, re-laid layout |
  |---|---|---|
  | cells held | ~200 | 53 to 85 |
  | of which were in the original selection | 200 | **0** |

  Zero overlap in five of five seeds. The gate does not fail, does not empty, and reports a
  plausible count -- there is nothing on screen to see. That is what an embedding re-run is
  free to do, because the layout belongs to the run and not to the cells (Kobak &
  Linderman 2021: the initialization, not the data, fixes the arrangement).

  So **no load is silent.** QP-CAT fingerprints the coordinates -- order-insensitively,
  since pooling the same cells across images in another order is the same plot -- and
  reports one of three verdicts: *same axes and same coordinates* (stated plainly, no
  warning); *same axis columns, different coordinates* (the ordinary useful case for a
  biaxial gate on raw measurements, a loud WARNING for an embedding); *different axis
  columns* (**refused** -- there is no reading of the polygon that means anything over
  different quantities). Either way the load dialog lists every gate's cells **here**
  against its cells **when saved** and flags the ones that changed, before you can assign
  a class from it.

- **Export one crop per cell plus a feature table** -- *Export > "Export cell crops +
  feature table (TraitHorizon / CSV)..."*. Writes `images/cell_NNNNNN.png` plus a table
  whose first column names that PNG, which is
  [TraitHorizon](https://github.com/choosehappy/TraitHorizon)'s input format: a
  parallel-coordinates plot over every column at once, with each cell's image beside its
  feature vector. That answers a question QP-CAT's own Representative Cells gallery does
  not -- the gallery shows medoids, i.e. what is *typical*, and this shows what is
  *broken*. The same table is written as CSV for Excel / R / pandas, and the crops can be
  switched off for a numbers-only export.

  **Two things in their contract turned out to matter more than the file writer.**
  TraitHorizon requires **no missing values**, and QuPath measurements are routinely
  missing on some cells, so a cell missing any chosen measurement has to be dropped --
  which means a measurement present on 3% of cells would delete 97% of the export with
  nothing on screen to say why. The dialog therefore **measures per-measurement coverage
  before the export runs** and reports, in cells, what each one would cost. And the byte
  order mark: the CSV needs one or Excel mangles the non-ASCII characters ordinary QuPath
  measurement names carry ("um", "^2"), while the TSV must *not* have one, because d3 does
  not strip it and TraitHorizon's required `filename` column would arrive renamed to
  something it does not recognise. Both directions are tested.

  One file per cell means the filesystem carries the export, so it takes a total cell
  budget (default 2,000) spread by abundance with a floor per classification (default 30),
  seeded. `README.txt` states what was left out and why, and gives the exact
  `traithorizon ... --hide_axes ...` command -- which the dialog also shows before you run.

  QP-CAT writes the file format and uses **none** of TraitHorizon's code. Its own licence
  statement is inconsistent (README says The Clear BSD License, the docs index says MIT,
  GitHub reports NOASSERTION); that is upstream's to resolve and does not reach us.
  **Its paper is still under review at JOSS** (joss-reviews#10793, opened 2026-06-24, open
  as of 2026-10-04), so it has no DOI and `references.md` cites the software rather than an
  article.

### Changed

- **A failed export now names the measurement that caused it.** Found by running
  `CropTableExporter` against a real project for the first time: a measurement name that
  is on none of the detections drops every cell, and the message read *"No cell carried
  every chosen measurement"* followed by five measurements at **100%** coverage, truncated
  before reaching the one at 0%. It named nothing that explained the failure. Coverage is
  now reported worst-first, and a measurement present on no cell is its own case with its
  own advice. Invisible to 21 unit tests, because every one of them passed measurements
  that existed.

- **The VEST export's subsampling policy moved to `service/StratifiedSample`** and is now
  shared with the crops/table export, rather than a second exporter growing its own rules.
  Two exporters sampling differently would make the same cluster look differently abundant
  in two files written from the same data. The inline seeded shuffle became
  `StratifiedSample.draw`, which a test now pins against the index stride it replaced:
  on a tiled slide, detection order is spatial, so every n-th cell samples a few stripes.

- **One point-in-polygon implementation.** `EmbeddingScatterPanel.pointInPolygon` became
  `GateSet.contains`, so the plot that draws a gate and the replay that reloads one cannot
  drift apart on which cells a polygon holds.

### Fixed

- **The marker p-value was labelled as significance, and it cannot be.** The Marker Rankings
  tab ran scanpy's Wilcoxon test on clusters built from the same measurements the test
  compares, then told the user "Adj. P-val: Benjamini-Hochberg corrected p-value -- smaller is
  more significant". That is circular: the null hypothesis was already false before the test
  ran.

  **Measured in the shipped environment** (scanpy 1.11.5) rather than argued: 600 cells, 20
  markers, every value i.i.d. standard normal, so no clusters exist. Leiden found 11-13 of
  them, and across five seeds **47% of the rows a Marker Rankings table would display came
  back at adjusted p < 0.05**, the smallest at 2e-14.

  The ranking stays -- it is how candidate markers get found, and it is standard practice.
  What changed is every place the number was presented as evidence: the tab guide, a caveat
  printed **above the table** so it travels with anything copied out, the Marker Fingerprints
  tooltips, `clusters.md`, `results.md`, and a new section in `clustering.md` with the
  measurement and the honest alternatives. The guide now also says the Score is **signed** --
  a large magnitude with a tiny p can mean strongly *depleted*.

  **The LLM explainer no longer receives the p-value at all.** Handing an invalid number to a
  language model invites "significantly enriched", and our own docs contained an example
  rationale citing p-values. The prompt now states that the clusters were defined from these
  measurements and forbids significance language; the template id moved to
  `cluster_phenotype_v2`, because two different prompts under one id would make every archived
  run ambiguous.

- **The random seed was filed under the wrong section.** One spinner drives both the embedding
  and the stochastic algorithms, but it lived two levels down a collapsed **Advanced** pane
  inside **Dimensionality Reduction** -- a section the user may have set to *None* -- while it
  governed whether a Leiden / KMeans / GMM / BANKSY run was reproducible. Found when a
  workshop reader was told "leave the random seed at 42" and could not find it.

  It is now a visible row in the **Clustering Algorithm** section, which owns its main
  consumer. Still one control, not two: nobody wants a different seed for the embedding than
  for the clustering, and splitting it would have raised a config-compatibility question for
  no gain. It is **disabled rather than hidden** when it has no effect (deterministic algorithm
  and no embedding), with a line saying which case you are in -- a visible control that does
  nothing is a far smaller problem than a hidden one that does.

### Added

- **Cluster confidence: how marginal each cell's label was.** Every algorithm here assigns one
  cluster per cell, so a cell the method thought was 51/49 reads exactly like one it thought
  was 100/0. That is how an EMT-like gradient becomes an arbitrary line through the middle of a
  continuum. Three algorithms already computed a per-cell quantity saying which a cell was, and
  QP-CAT discarded all three.

  | Algorithm | Quantity | Probability? |
  |---|---|---|
  | GMM | posterior of the assigned component, plus normalised entropy | yes |
  | HDBSCAN | condensed-tree membership strength | no, but bounded |
  | KMeans / MiniBatch | separation margin `(d2-d1)/d2` | **no** -- a distance ratio |
  | Leiden, Agglomerative, BANKSY | none exists | -- |

  The three are **not merged into one column** and the measurement name says which you have, so
  a distance ratio cannot be read as "80% confident". For the bottom row the tab does not
  appear and nothing is invented.

  New **Cluster confidence** results tab, and a per-cell `QPCAT confidence: ...` measurement so
  it can be mapped in the viewer -- a *band* of uncertain cells between two clusters is a
  gradient, scattered uncertainty is noise.

  **The headline statistic is the ambiguous share, not an average**, and that was measured
  before it was chosen. A two-component GMM on two separated blobs versus one uniform
  continuum: medians 1.0000 and 0.9925 (indistinguishable), means 1.0000 and 0.9293, **share
  below 0.90 of 0.0% against 22.5%**. Most points on a line are still nearer one end, so the
  informative cells are a minority and any average buries them.

- **Colour map choice for the heatmap, offered per family.** Every map was hard-coded. The
  heatmap now has a **Colours** box listing QuPath's installed maps, including any `.tsv` you
  added to its `colormaps` directory, remembered per family.

  **Only the correct family is offered.** Z-scored values have a meaningful zero and get
  diverging maps; raw, min-max and percentile values get sequential ones, because a diverging
  map's pale midpoint would land on an arbitrary number and invite reading it as "average" --
  a false statement made in colour. QuPath ships no diverging map at all (Viridis, Inferno,
  Magma, Plasma, Svidro2 are all sequential), so QP-CAT registers Blue-White-Red (the
  historical default, unchanged so no existing figure is recoloured), Red-Blue (RdBu) and
  Orange-Purple (PuOr).

  The choice also reaches the figures Python renders -- scanpy dot plot and matrix plot, and
  the co-occurrence heatmaps -- wherever matplotlib has the same map. A map of your own has no
  matplotlib equivalent, so the input is **omitted** and those figures keep their defaults
  rather than raising. Co-occurrence still picks its *family* from the data, never from the
  preference: diverging only when the values straddle the null of 1.0.

### Testing

- 34 new Java tests and 14 new Python tests; 714 Java and 276 Python now pass.
- `MembershipConfidenceTest` pins the statistic choice itself: a test asserts that the median
  does **not** separate a continuum from separated populations while the share does, so a later
  "simplification" to a mean would fail rather than quietly stop working.
- `test_cluster_confidence.py` verifies the library contracts the feature rests on against real
  sklearn -- that `fit_predict` is the argmax of `predict_proba` (or the confidence column would
  describe a different cluster), that `KMeans.transform` returns distances in cluster-index
  order, and that HDBSCAN scores noise as 0.
- `test_llm_prompt_no_pvalues.py` holds the prompt contract: no p-value in the data rows, the
  anti-significance instruction present, and the template id bumped alongside the text.
- `QpcatColorMapsTest` checks the diverging maps are actually pale in the middle and saturated
  at both ends, rather than trusting that they were entered correctly, and that no translatable
  name is missing from what the picker offers.
- `test_colour_map_choice.py` asserts there is **no** parameter that can force a diverging map
  onto one-sided data.

- **The dialog contradicted itself about soft membership.** Adding the Cluster confidence
  feature left five copies of the old claim in place -- including the amber banner above the
  algorithm picker, which every user reads before running, still saying "QP-CAT does not
  export soft/continuous membership" while the results window showed a posterior. The banner,
  the GMM info box, the algorithm tooltip, `clustering.md` and `references.md` now say which
  three algorithms report it and which three do not.

### Added

- **"Choose k..." -- the elbow, silhouette and gap statistics, computed.** QP-CAT's KMeans
  note recommended choosing k "with elbow/silhouette/gap methods" and provided none of them,
  which a user reasonably read as a claim the tool did. The button sits beside the
  `n_clusters` / `n_components` spinner (KMeans, MiniBatch KMeans, Agglomerative, GMM) and
  sweeps k on **the matrix this configuration would cluster** -- same measurements, same
  normalization, same PCA precursor, because a k chosen on a different matrix is a k chosen
  for a different problem.

  **The measurement worth knowing, and what the dialog leads with.** Run on 400 cells of
  5-feature Gaussian noise -- data with no clusters in it at all -- over five seeds:

  | | pure noise | three clean blobs |
  |---|---|---|
  | Elbow | said k = 3 or 4, every run | k = 3, 5/5 |
  | Silhouette | said k = 6 to 8, every run | k = 3, 5/5 |
  | **Gap statistic** | **k = 1, 5 of 5 runs** | k = 3, 5/5 |

  So on structureless data the elbow and the silhouette both confidently name a k and nothing
  in their output hints the answer is meaningless. The gap statistic is the only one of the
  three that can say there is nothing to divide, which is why it is on by default despite
  costing ten extra fits per k.

  Honest about each statistic rather than presenting three equal options: the elbow curve
  **has no optimum** (inertia falls monotonically, so the "elbow" is a kink read off a shape),
  and the dialog links Schubert's *Stop using the elbow criterion for k-means* alongside it.
  The gap uses **Tibshirani's rule** -- the smallest k reaching the next k's gap less its
  standard error, not the argmax, which overestimates k -- and reports **no suggestion** when
  no k satisfies it, rather than naming k_max and turning a boundary artifact into a result.
  The silhouette is O(n^2) in memory as well as time (10,000 cells needs 0.8 GB; 300,000 would
  need 720 GB), so it runs on a seeded subsample whose size the dialog states.

  **Directly clickable sources in the dialog footer**, and a full review in
  [`documentation/references.md`](documentation/references.md#choosing-k): Thorndike 1953,
  Rousseeuw 1987, Tibshirani/Walther/Hastie 2001, Schubert 2023, Fu and Perry 2019, plus where
  these are used in single-cell and imaging practice (Kiselev 2019, Duo 2020, Windhager 2023),
  the scikit-learn and R `clusGap` implementation guides, and StatQuest's K-means video. Every
  DOI was resolved against Crossref and checked for retractions and corrections; the one paper
  carrying an editorial notice (a publisher correction) has it named. 3Blue1Brown has no
  clustering video, so none is cited -- several "3Blue1Brown-style" imitations circulate and
  are unaffiliated.

### Fixed (tooling)

- **`check_citations.py` reported two correct citations as wrong.** Both were false positives
  of the kind the tool's own history warns about, since a false DEAD invites deleting a good
  citation.
  - Its DOI pattern excluded `)`, so any DOI *containing* parentheses was truncated at the
    first one. Rousseeuw's silhouette paper is `10.1016/0377-0427(87)90125-7`; the checker
    resolved only the part before the parenthesis and called the whole citation dead.
    Elsevier minted a great many DOIs in that shape. Parentheses are now matched and only an
    *unbalanced* trailing one is stripped.
  - Its DOI pattern also allowed a backtick, so a DOI written as markdown inline code
    resolved with the closing backtick attached and 404ed. Found by this very changelog:
    the entry describing the parenthesis fix was itself reported DEAD. Same false-DEAD
    class, one layer out.
  - Its author check used a 4-line context window, so a wrapped docstring citation that names
    its author further above the DOI read as a mismatch -- `ppm_library`'s PS-TACS reference
    names "Qian et al. (2025)" five lines up. It now retries against a 10-line window **only
    when the narrow one fails**, so the narrow window still decides every citation that
    already agrees and cannot absorb a neighbouring reference's author.
  - It also no longer scans itself. Its own source necessarily contains DOI-shaped text, and
    it had always reported its internal arXiv prefix as a dead DOI on a full run.

### Fixed (build)

- **A docs-only push skipped the in-app documentation-link check.** `DocLinkAnchorsTest` reads
  `documentation/` at runtime and `build.gradle.kts` has declared it a test input since
  `0812431`, so a markdown edit does invalidate the task -- verified by touching a page and
  watching `:test` re-run. What was missing is upstream of that: `tools/pre-push-checks.sh`
  phase 1e only invoked gradle when the push range touched a `.java` file or a build script, so
  a docs-only push never ran the suite and the input never got the chance. A renamed heading
  silently breaks every in-app Documentation link pointing at it, and a docs-only commit was
  the likeliest way to do that. The trigger now includes `documentation/` and `docs/`.

  An earlier draft of this changelog described the Gradle input as the missing piece. That was
  wrong -- I had misread a cached task result as a skipped one.

## [0.21.0] -- 2026-10-03 -- does a cluster differ between conditions?

### Added

- **"Composition by group" results tab -- the between-condition comparison QP-CAT could
  not make.** Every other composition tab describes where a cluster sits; this one tests
  whether a cluster is more or less abundant in one group of images than another (control
  versus treated, responder versus not). Pick the image-metadata key that carries the
  condition and the tab reports, per cluster, each group's median proportion, the test
  statistic, p, and a Benjamini-Hochberg q.

  Design decisions worth knowing, because each one is a way the answer could have been
  wrong:

  - **The unit of replication is the image, not the cell.** A thousand cells from one
    slide are one observation of that slide, so the test runs on per-image proportions. A
    section with 100,000 cells cannot outvote three with 10,000 each. Pooling cells is the
    standard way significance gets inflated in this kind of work
    ([Lazic et al. 2018](https://doi.org/10.1371/journal.pbio.2005282)).
  - **The grouping is read live from the project, not stored in the result.** A run saved
    months ago can be compared by a condition recorded afterwards, and by a different
    condition tomorrow, without re-clustering. Nothing about the comparison depends on the
    clustering parameters, so nothing needed to be added to the clustering config.
  - **Both tests are exact at these sample sizes.** Mann-Whitney U for two groups,
    Kruskal-Wallis H for more, with every arrangement of the group labels enumerated
    (normal approximation only above 200,000 arrangements).
  - **The tab states what the design cannot do, above the numbers.** With three images per
    group there are 20 label arrangements, so the smallest two-sided p a rank test can
    return is 0.1: nothing in the table can cross 0.05 however large the real effect. Five
    per group is the first size that can reach 0.05 at all. It also says, every time, that
    cluster proportions sum to 1 and so the per-cluster tests are not independent, and
    points at [scCODA](https://doi.org/10.1038/s41467-021-27150-6) and
    [propeller](https://doi.org/10.1093/bioinformatics/btac582) for a model that handles
    that properly. This tab is a screen, not a publication analysis.
  - **Images with no value for the key are left out and counted, never pooled into an
    "unset" group** -- missing metadata is not a condition. Same for an image that
    contributed no clustered cell at all: a row of zero proportions would be a fabricated
    observation rather than an empty one.
  - **It cannot tell biology from batch**, and says so: the clustering never saw the group
    labels, so the test is not circular, but a cluster confined to one slide makes this a
    test of staining. The tab sits directly after Composition by image for that reason.

  Full description, including the caveats in prose, in
  [`documentation/results.md`](documentation/results.md#composition-by-group-tab);
  citations in [`documentation/references.md`](documentation/references.md#unit-of-replication).

- **Documentation for the trajectory methods we expose.** The PAGA tab now points at the
  Galaxy Training Network's trajectory tutorial as the place to learn the method, and
  quotes its own warning -- these methods "can pretty easily force branches to appear even
  if they are not biologically real" -- rather than paraphrasing it.

### Fixed

- **The exact Mann-Whitney test fell back to the normal approximation whenever two images
  tied, which is the common case.** Three control images at the same proportion and three
  treated images at the same proportion is the cleanest result a small study can produce,
  and it is all ties. The approximation returned **p = 0.047** there -- an apparently
  significant value printed directly underneath the warning saying a three-versus-three
  design cannot reach 0.05. The exact enumeration now runs on the observed mid-ranks, so
  ties stay on the exact branch and the same case returns 0.1. Found by a test, not by
  reading: verified against `scipy.stats.permutation_test`, which agrees to 16 digits on
  partially tied samples where `scipy.stats.mannwhitneyu(method='exact')` declines to run.
  The approximation is still used above 200,000 arrangements.

### Testing

- 48 new tests. `CompositionComparisonTest` (38) pins every statistic against scipy 1.17.0
  output rather than against this implementation: exact Mann-Whitney at three sizes and on
  tied samples, Kruskal-Wallis with and without ties, Benjamini-Hochberg against
  `false_discovery_control`, and a sweep asserting that no p from any
  three-versus-three split can fall below what the design allows.
  `ClusterGroupComparisonPanelTest` (9) drives the tab through the real JavaFX toolkit and
  checks the wiring a test of the maths cannot see -- that the warning box is populated and
  visible, that a key which does not split the images is refused with an explanation rather
  than compared, and that switching keys recomputes instead of leaving stale numbers.
- `DocLinkAnchorsTest` now also resolves **cross-document** links (`page.md#anchor`), not
  just within-page ones. 69 such links existed and were unchecked; all resolve. The gap
  surfaced because this release adds three links into `references.md`.

## [0.20.0] -- 2026-10-02 -- co-occurrence at a radius you can name, and squidpy's curves

### Fixed

- **Every co-occurrence radius label was off by one bin, and each table and CSV ended in a
  row of NaN.** squidpy returns one fewer bin than it is given interval points:
  `_co_occurrence_helper` sets `l_val = len(interval) - 1` and squares `interval[1:]`, so bin
  `i` is the disc of radius `interval[i+1]`. QP-CAT stored all the edges, so the results
  table, the exported CSV's `radius` column and the one-vs-rest heatmap's x labels each named
  a bin with the radius of the one before it, and the extra edge produced a trailing all-NaN
  row. The `Radius:` caption also counted 50 bins where there were 49 and reported a low
  bound that was not a bin at all. Python now stores one radius per bin, and
  `ClusteringWorkflow.parseCoOccurrence` normalises results saved before this, so old saved
  runs are corrected on load rather than keeping the shifted labels.

### Changed

- **The pairwise co-occurrence figure is now drawn at one named radius instead of averaged
  over every bin.** The title states it: `within r = 58.3 um (bin 10 of 49; 1.0 = no
  association)`. Set it with **Spatial statistics > Matrix radius**; left at 0 it picks about
  five median nearest-neighbour distances, the near end of the profile where the ratio still
  discriminates. The tables, the CSV and the curves keep every bin. This replaces a summary
  that no published work uses and that measurement showed retained only ~18% of a short-range
  signal.
- **Both co-occurrence heatmaps now use a diverging colour scale centred on 1.0.** The null of
  this statistic is 1.0, and on a sequential map the eye can only read "more" and "less", not
  enrichment versus depletion. Falls back to the sequential map when the data lies entirely on
  one side of the null.

### Added

- **A "Co-occurrence curves" tab and figure** (`co_occurrence_curves.png`): score against
  distance, one panel per cluster, one line per partner, with a dashed line at 1.0. This is
  the presentation `squidpy.pl.co_occurrence` uses and the one squidpy's tutorials interpret,
  where a conclusion is quoted *at a distance*. Drawn by QP-CAT rather than by calling
  squidpy's plotting function so the panel count, figure size and DPI match the other figures;
  capped at 12 panels, and the caption says so when it truncates.
- `ClusteringConfig.coOccurrenceMatrixRadius`, so the chosen radius round-trips through saved
  configs and `RUN_INFO.txt` like every other parameter.
- The curves figure is registered in `PlotKind`, so **Batch Figure Export** writes it
  alongside the other spatial-stats PNGs.

### Worth knowing

- **The first bins are noisy.** Few pairs fall inside the smallest discs, so the leftmost
  points of a curve swing on small counts. Judge a curve by its shape over several bins.
- **Choosing the radius RANGE** (as opposed to which radius the matrix shows) remains a
  scripting-API option -- `SpatialStatsScripts.coOccurrence` takes `minRadius`, `maxRadius`
  and `nIntervals`. 0.19.1's documentation implied a dialog control for it that has never
  existed; that is corrected.

## [0.19.2] -- 2026-10-02 -- what the averaged co-occurrence heatmap is actually worth

### Fixed

- **0.19.1 described a failure mode that cannot happen, and I had not measured it.** It said
  the mean-over-radius pairwise figure "hides a pair that is enriched at short range and
  depleted at long range; the table is where that shows up". squidpy counts cumulative discs
  (`d2 <= thresholds[r]`), not rings, so bin 30 contains everything bins 1-29 counted: the
  profile decays monotonically toward 1.0 and a ring of depletion outside a cluster cannot
  appear as a dip below 1 in the table either. Ring-shaped structure is Ripley's L's question,
  not this one. The docs and the tab guide now say what the cumulative binning does mean.

### Changed

- **The averaged pairwise heatmap is now documented as a screen, with the cost measured.** On a
  synthetic tissue with one partner tightly wrapped around the reference type, the short-range
  ratio was **1.75** and the mean over the 50 auto-chosen bins was **1.13** -- about **18% of
  the excess over 1 retained**. Only about **4% of the auto-derived bins** sit at or below
  twice the median nearest-neighbour distance, so the mean is dominated by radii of 2 to 20
  cell spacings. Ranking was preserved across five partners of graded association, so the
  figure is useful for spotting which pairs deserve a look; its absolute values are not
  comparable with a published co-occurrence ratio, which is always quoted at a distance.
- **The compositional caveat is now stated.** `p(exp|cond)` is a share of a neighbourhood, so
  enriching some partners dilutes the others. In the same test a partner distributed
  **uniformly at random** read as **0.81** -- apparent depletion -- purely because the
  reference type's neighbourhoods were crowded with genuinely enriched partners. Depletion of
  one type is not independent evidence of avoidance when another is strongly enriched.
- **The docs now say how co-occurrence is conventionally shown**: `squidpy.pl.co_occurrence`
  plots the score against distance, one panel per cluster, and squidpy's API and examples
  contain no mean-over-radii matrix. The established cluster-by-cluster matrix in this field is
  neighbourhood enrichment, which QP-CAT already computes and shows in its own tab, and which
  is the tab to read associations off a square matrix.

## [0.19.1] -- 2026-10-02 -- the co-occurrence tabs now link to a description of co-occurrence

### Changed

- **The four co-occurrence tabs' "Documentation" link now lands on an actual description.**
  All four already pointed at `results.md#co-occurrence-tabs`, but that anchor sat on a
  one-row table in the spatial-tabs summary. It now opens
  **"Co-occurrence: the value, the radius, and what each view aggregates"**, which states:
  the ratio and that **1.0 means no association**; that it is descriptive with no p-value;
  that **no neighbour graph is involved**, so changing the kNN k, radius or Delaunay
  pruning does not move these numbers (and that the pre-0.18.0 `graph: knn` line was
  simply untrue); where the 50 radius bins come from
  (`median_nn` to `min(20 x median_nn, max(2 x median_nn, 0.5 x diagonal))`, derived from
  cell density because a fraction of a bounding-box diagonal degenerates on thin or sparse
  regions); and that the figure title and table header state the bins actually used.

### Fixed

- **The pairwise co-occurrence PLOT tab described the table's behaviour, not its own.** Its
  guide read "ratio for each cluster pair as a function of radius", but that figure is a
  cluster-by-cluster heatmap **meaned over every radius bin** -- one number per pair, with
  no radius axis to look for. A pair enriched at short range and depleted at long range
  averages away there and only shows up in the table. The guide now says so and points at
  the table as the per-radius view; the one-vs-rest plot, which genuinely is per bin, says
  that instead of "as a function of radius".
- Both co-occurrence text tabs now name the `Radius:` line they have carried since 0.18.0,
  and say `1.0 means no association` rather than `~ 1 means random`.
- `QpcatDocLinks` cited a `tools/check_doc_links.py` that does not exist; the validator is
  `DocLinkAnchorsTest`.

## [0.19.0] -- 2026-10-02 -- cluster the tumour cells only

### Added

- **Run a clustering on a subset of cells chosen by classification.** The Run Clustering
  dialog gained a **Cells to cluster (by classification)** section: tick *Restrict this run to
  chosen classifications* and pick from every class found in the scope, with cell counts.
  Until now the only scope controls were which images and which measurements, so
  "cluster the tumour cells only" meant deleting or hiding every other detection first.
  - **Off by default.** Leaving it off runs exactly as before, and a config saved before
    this option existed reads as unrestricted rather than as an empty selection.
  - **Cells with no classification are a choice of their own**, listed last in italics --
    "the ones nothing has labelled yet" is a legitimate population. This is deliberately
    the opposite of *Analyze current classifications*, which must exclude them, because
    there they would be a group to compare markers across and a heterogeneous remainder
    cannot be one. The two share one class picker, configured per mode.
  - **Nothing is written back** by the choice itself: it selects which cells enter the run.
  - **`RUN_INFO.txt` states the subset beside the scope**, not among the parameters,
    because it changes which cells were clustered and two results can otherwise differ for
    a reason no parameter explains. The saved `_config.json` carries it, so **Load Config
    from file...** restores the same ticks -- and says so if a class it names is no longer
    on any cell in scope.
- **Spatial statistics are disabled while subsetting**, with the reason on screen rather
  than in a tooltip. Removing cells punches holes in the neighbour graph, so enrichment,
  Moran's I, Geary's C, Ripley and co-occurrence would describe the subset's own
  arrangement while reading as a statement about the tissue. `ClusteringWorkflow` refuses
  the combination as well as the dialog preventing it, because a hand-edited
  `_config.json` or a scripted config never passes through the dialog. BANKSY and spatial
  feature smoothing stay allowed -- their output is cluster labels, not a number reported
  about the tissue -- and `RUN_INFO.txt` then notes that the graph spanned only the subset.

### Fixed

- **Manage Clusters listed cells with no classification twice, and merging into that row
  created a real class called "Unclassified".** A detection can lack a class two ways: a
  null `PathClass`, or `PathClass.getNullClass()`, which is a singleton object and not
  null. Its `toString()` is `"Unclassified"`, so the dialog's `pc != null` test read those
  cells as carrying a class of that name while genuinely-null cells went to the
  `(Unclassified)` row. The parenthesised name is also the sentinel that means "clear the
  classification", so cells in the wrong row were relabelled with `PathClass.fromString`
  instead of being reset -- producing a genuine class named "Unclassified" that then
  appeared as a population in every class-based tool, and a real label instead of noise
  (`-1`) in the labels snapshot.
- **Phenotyping's overwrite prompt could fire when nothing was classified**, counting
  null-class cells as classified through the same half-test.
- The test now has one home: `CellClasses.isUnclassified` / `nameOf` / `displayNameOf`.
  Seven call sites across six files route through it, including the five that were already
  correct. The remaining half-tests elsewhere were checked and are harmless -- a regex or
  an `equals` against a cluster name rejects `"Unclassified"` anyway -- but they are gone
  too rather than left as a trap.

## [0.18.1] -- 2026-10-02 -- a gate now belongs to the data, not to the window

### Fixed

- **A gate drifted away from its points as soon as you zoomed or panned the 2D scatter.**
  Gate vertices in `EmbeddingScatterPanel` were stored as canvas pixels, so scrolling to zoom
  or middle-dragging to pan moved every point while the outline stayed nailed to the window.
  Vertices are now held in **data coordinates** and projected at paint time, which is what the
  committed gate outlines already did, so a gate stays around the cells it encloses through
  zoom, pan and window resize. Three consequences of the old storage, worst first:
  - **Adding vertices after a zoom mixed two coordinate frames.** The earlier vertices meant
    their old screen positions, which now pointed at different cells, so closing the polygon
    selected a region nobody had drawn. The same applied to resizing the window mid-polygon.
    You can now sketch a rough gate, zoom in, and keep adding vertices.
  - **"Assign class..." could file the labelled outline in the wrong place.** The outline was
    converted to data coordinates at commit time, so zooming between closing a gate and
    naming it left "Gate 1" drawn around cells that were never in Gate 1.
  - **The outline no longer matched the highlight.** The cell count and the cells that got
    classified were always correct -- `gatedMask` is stored per cell index and computed once
    when the polygon closes -- so this part was cosmetic, but it made a correct selection look
    broken.
  The membership test now runs in data space against the data coordinates directly, so no view
  transform takes part in deciding which cells are gated. `PlotTransform` holds the one
  definition of the data-to-pixel mapping, replacing the six copies of that arithmetic the
  panel had grown.
- **New scatter data no longer leaves a stale gate behind.** `setData` dropped neither the
  active gate nor the committed outlines, so a `gatedMask` sized to the previous cell count
  would have been indexed against the new one.

## [0.18.0] -- 2026-10-01 -- plots you can zoom into, and two labels that were not true

### Fixed

- **Ripley and co-occurrence claimed a spatial graph they never used.** Both figures and the
  co-occurrence text tab printed `graph: knn`, and both payloads carried `graph_type`. But
  `sq.gr.ripley` and `sq.gr.co_occurrence` (squidpy 1.6.6) take `spatial_key` and distance
  parameters and have **no `connectivity_key`** -- verified against the installed signatures --
  and our own `run_ripley` / `run_co_occurrence` accepted `graph_type` and never passed it on.
  So changing the kNN k and re-running produced an identical curve while the label said the
  graph had shaped it. The parameter, the payload field and the label are gone from both
  statistics, and from `RipleyResult` / `CoOccurrenceResult`. Neighborhood enrichment, Moran's I
  and Geary's C do take `connectivity_key`, so they keep theirs.
- **A post-hoc spatial result labelled every Ripley series `Cluster Cluster 0`.**
  `clusterNameForKey` parsed the key as an integer to look up a renamed cluster and, on failure,
  prefixed `"Cluster "` again -- but that route keys by PathClass name, which is already a
  display name. A renamed cluster suffered worse: `CD8 T cell` became `Cluster CD8 T cell`.

### Changed

- **Saved figures now render at 300 DPI, up from 150, and the setting is finally reachable.**
  At 150 a stacked violin over 34 markers gave about 42 pixels per violin, which no amount of
  zooming recovers; 300 gives about 85. Measured across panel sizes: 34, 60 and 100 markers
  land at 85, 78 and 74 pixels per violin, because scanpy already scales the figure with the
  data. The cost is file size, roughly 0.7 MB to 2.1 MB per figure. `qpcat.cluster.plotDpi`
  existed but appeared in no preferences pane, so nobody could change it; it is now under
  **QP-CAT: Run Clustering** as *Plot resolution (DPI)*.
- **Co-occurrence figures now say which radii they used.** The one-vs-rest plot already had a
  radius axis; the pairwise plot has none because it averages over every bin, and said so only
  in passing. Both titles now carry `radius <min> to <max> <unit>, <n> bins`, the pairwise title
  states plainly that it is a MEAN over every radius bin, and the payload carries `coord_unit`
  so the text tab can print the same line. Unless a min and max are set in the dialog, those
  bins are derived per run from the median nearest-neighbour distance, so two runs on different
  tissue were never comparable and nothing said so.

## [0.17.1] -- 2026-09-28 -- the clustering dialog stops forgetting three settings

### Fixed

- **Dimensionality Reduction fell back from 3D to 2D every time the dialog reopened.**
  `buildConfig` writes the choice as `embeddingParams["n_components"]`, and `applyConfig`
  restored `n_neighbors`, `min_dist`, `metric`, `name`, `perplexity`, `learning_rate`,
  `n_iter`, `early_exaggeration` and `random_state` from that map -- but never this one, so the
  combo showed its constructor default. It is restored first in the block, because changing it
  rewrites the default embedding name and the saved name has to be the one that survives.
- **BANKSY's `lambda_param` and `k_geom` were forgotten the same way.**

### Added

- `ConfigRoundTripCoverageTest` asserts that every key `buildConfig` writes into
  `embeddingParams` / `algorithmParams` is read back by `applyConfig`. A source-level test,
  because both are private members of a JavaFX dialog and this repo has no FX toolkit in its
  test runtime -- but the failure is otherwise invisible, since a forgotten setting just shows
  its default, which looks like a choice. It found `lambda_param` and `k_geom` on its first
  run.

### Worth knowing

The two parameter maps share the key `n_components` for different things: embedding
dimensionality in `embeddingParams`, GMM's cluster count in `algorithmParams`. They are read
from their own maps and the test attributes them separately.

## [0.17.0] -- 2026-09-28 -- an image is an area, whether or not you say so

### Fixed

- **A clustering run over several images pooled them into one coordinate frame unless the
  Independent areas control had a row in it.** Cell centroids are per-image pixel coordinates
  with no offset between images, so pooling stacks the images on top of each other. Measured on
  two 500-cell images: **49.3% of the kNN graph's edges joined cells in different images** --
  neighbours that exist only because of how the files were laid out.

  The gate was `resolveAreas`, which asked `hasSubImageAreaLevels()`: "did the user configure a
  level BELOW the image?" An empty control answered no, and `area_ids` never reached Python, so
  `area_slices` fell back to one slice over everything. Configuring a TMA-core or annotation
  level worked; leaving the box empty on a multi-image run did not -- and an empty box is what
  the control's own preview line describes as "one area per image". It now resolves areas
  whenever there is more than one image OR a sub-image level is configured. A single image with
  no levels still sends nothing, so those runs take byte-for-byte the previous path.

  Everything that reads the graph moves with it: the neighbour graph itself, Geary's C,
  Moran's I, neighbourhood enrichment and spatial smoothing. Ripley L and co-occurrence, which
  read the coordinates directly, are now computed per area.

- **The per-area spatial results were computed and then thrown away.** Python has written
  `ripley_per_area`, `co_occurrence_pairwise_per_area` and `co_occurrence_one_vs_rest_per_area`
  since independent areas shipped, and nothing on the Java side ever read them -- so a run with
  configured area levels showed an *empty* Ripley tab. All three are now parsed, persisted with
  the saved result, and rendered.

- **"Composition by area" did not appear for a multi-image run.** Same cause: the tab is built
  from `cellAreaNames`, which was only filled when areas resolved.

### Added

- **An `Area:` picker on the Ripley L and both co-occurrence tabs** when a run was partitioned.
  One area at a time, with no combined curve offered -- pooling separate pieces of tissue into
  one point pattern measures the layout of the slide, not the biology of any piece, so a
  combined curve would be a number with no meaning presented as the default.
- **`Save CSV...` on those tabs writes every area in one file**, area as the first column, so
  the rows concatenate with the post-hoc spatial CSVs. Both per-area writers prefix the
  single-area writer's own output rather than re-deriving the columns.

### Note for existing results

A saved result from an earlier version keeps whatever it stored. Re-run a multi-image analysis
to get the corrected, per-area numbers; the pooled ones cannot be repaired after the fact.

## [0.16.3] -- 2026-09-28 -- the restart advice comes when you update, not after you restart

### Fixed

- **"QP-CAT - restart recommended" appeared on the launch after an update, i.e. after you had
  already restarted.** QuPath installs an updated jar in the running session but keeps running
  the classes it has already loaded, and only runs the new version's start-up code at the next
  launch, so a version check at start-up could only ever fire after the restart it asked for.
  QP-CAT now watches for its own jar being replaced while QuPath runs and advises the restart
  then, once. Nothing shows at start-up any more, including after a fresh install (a fresh
  install has no old code loaded to mix with). The first update *to* 0.16.3 still gets one stray
  notice on the next launch, from the old version's check.

## [0.16.2] -- 2026-09-27 -- a post-hoc spatial result says which image it is

### Fixed

- **A results window opened from the spatial-statistics summary now names its image and area
  in the title bar**, after the cluster and cell counts. Open three rows of the summary side by
  side and the windows were identical down to those counts, with nothing to tell them apart.
  The identity was being passed all along -- as the `algorithm` argument, which is save
  metadata and never reaches the title -- so `showResultsDialog` gained a `contextLabel` for
  what the window is a result FOR, and the three post-hoc callers pass
  `<image> / <area>` to it.

## [0.16.1] -- 2026-09-27 -- spatial statistics without an open image; honest per-provider LLM status

### Fixed

- **"Spatial statistics on existing clusters..." no longer requires an open image.** The
  dialog has a full project scope and `PostHocSpatialWorkflow` reads each chosen entry itself
  (`buildTargets`), using the open image only as a fast path for the one entry that happens to
  be loaded -- so a project-wide run was being refused over an image it would never have
  touched. Three things enforced it and only one was real:
  - the menu handler gated on `getImageData() != null` and on that image having detections,
    then the dialog gated again with a different message for the same condition. The menu
    handler now just opens the dialog: what counts as "nothing to run on" depends on the scope,
    which only the dialog knows.
  - the dialog refuses now only when there is neither an open image nor a project, or when the
    open image is the only possible scope and has no detections.
  - the **Exclude cells inside annotation classes** list was built from the open image's
    annotations. It now offers the project's classes as well, with the ones actually on
    annotations in the open image listed first and labelled as such -- the same problem, and
    the same fix, that `IndependentAreasSection` already had for its own class list. That
    logic now has one definition (`AnnotationClasses`) instead of two.
  - *Selected annotations (current image)* is offered only when an image is open, which is the
    one option that genuinely needs one.

### Changed

- **The Cluster Explainer's status is now stated per provider, because it differs per
  provider.** Anthropic (Claude API) has been run end-to-end against the live API with a real
  key. Ollama has never been run by anyone. The banner, the provider tooltip, the provider list
  itself ("Ollama (local) -- never run"), the README and `llm-explainer.md` all say which is
  which, and all keep the separate point that the *output* is unvalidated either way -- "never
  run" is a claim about the code path, "unvalidated" a claim about the answer.

## [0.16.0] -- 2026-09-27 -- violins that are actually violins, a filterable heatmap, readable banners

### Fixed

- **Every violin in the stacked violin plot was drawn as a hairline.** Not a resolution
  problem: at 20 clusters x 34 features each violin had a 62 x 60 px cell to itself and used
  about 2 px of it. scanpy passes `hue=<the same variable as x>` to `seaborn.violinplot` so it
  can colour each column, and seaborn 0.13's `dodge="auto"` asks `_dodge_needed()`, which
  compares the number of distinct x values with the number of distinct (x, hue) pairs -- and for
  a pandas Categorical the second counts unobserved combinations too (12 against 144 on a
  12-feature panel). So seaborn splits every slot n ways although the hue is redundant. That
  count is pandas-version-dependent -- measured dodging under pandas 3.0.5, which the shipped
  Appose env has, and not under 2.3.3, which CI has, on the same scanpy 1.11.5 / seaborn 0.13.2.
  The
  call now passes `dodge=False`: full width at the same figure size and DPI, and the figure no
  longer varies with a detail of dependency resolution. The contract tests MEASURE the drawn
  width, and one of them prints which way the running environment goes.
- **The results-tab guide bar was near-white on near-white under the dark theme.** The bar
  painted a fixed light background while its text used `derive(-fx-text-base-color, 25%)`, which
  the dark theme resolves to almost white. Background and foreground are now set together, in
  one place (`BannerStyles`), for the bar, its hyperlinks, the clustering-dialog info box and the
  phenotyping header -- the four places that had the same mismatch.

### Added

- **Heatmap: choose which rows and columns it draws.** A "Rows/columns..." button opens a picker
  with one checkbox per cluster and one per measurement, each list with a text filter and
  All / None / "Only these". Toggling redraws immediately. Hiding the rest brings the two
  measurements you are comparing next to each other instead of ten rows apart in a
  40-measurement panel. Nothing is recomputed -- the same means are shown alone -- and the title
  says "showing N of M" whenever a filter is on, so a filtered map cannot be mistaken for the
  whole panel. Unticking the last row or column is undone, because an empty map has nothing to
  click back.

### Changed

- The 3D View tab keeps its class selection when you change an axis measurement
  (`cluster3d-core` 0.1.11). Changing an axis re-reads the detections and rebuilt the legend,
  which turned every class back on.

### Not a defect

- **The heatmap does not ignore size or shape measurements.** It draws exactly the measurement
  set the run clustered on, whatever is in it: `marker_names` reaches the heatmap unfiltered
  from the selection, and `MeasurementExtractor.getAllMeasurements` offers every measurement the
  detections carry with nothing pre-ticked. A map showing only `...: Mean` columns is a run in
  which only those were selected. The new row/column picker names every one of them, and says so.
- **Dotplot, matrix plot and violin already hold a constant pixel budget per element.** Measured
  across 34 / 100 / 200 features: 62, 58 and 57 px per column at 150 DPI, because scanpy sizes
  the figure from the data. No minimum-resolution floor, pyramid or paging is needed.

## [0.15.6] -- 2026-09-27 -- "Load Config from file..." offers only config files

**Never released.** The version was bumped again before a tag was cut, so everything
below shipped in 0.16.0. There is no v0.15.6 tag, release or catalog entry, and
nothing was installed at that version.

### Fixed

- **The config file chooser no longer offers saved results.** It opens in the project's
  `cluster_results/` folder, which holds two JSON files per run -- `<name>.json` (the result)
  and `<name>_config.json` (the settings) -- and its filter was `*.json`, so both were on offer
  and only one of them loads. The filter is now `*_config.json`, with an "All JSON files" entry
  for a config saved elsewhere. macOS reduces a filter to the text after the last dot, so the
  glob would match nothing there; on macOS the filter stays `*.json` and the content check below
  does the work.
- **Picking the wrong file now says so.** Gson fills a `ClusteringConfig` from any JSON object,
  so loading a result silently restored a default config with no error at all --
  `algorithm` and `normalization` appear in both shapes, which is why it looked plausible.
  `ClusteringConfigManager.loadConfigFromFile` now refuses anything carrying result-only keys
  (`clusterLabels`, `clusterStats`, `markerNames`, `nClusters`, `nCells`) and names the
  `_config.json` to pick instead, and refuses a JSON file that is not a config at all. The
  refusal is a dialog rather than a notification, because the message names the file to use.

### Changed

- `ClusteringResultManager.CONFIG_SIDECAR_SUFFIX` is public and is now the single definition of
  the `_config.json` naming shared by the results listing and the chooser filter.

## [0.15.5] -- 2026-09-27 -- PAGA is not computed when there is nothing to write it to

### Changed

- **PAGA, and the neighbour graph it needs, are skipped entirely when "Generate analysis plots"
  is off.** PAGA's only consumer is its PNG: the "PAGA Trajectory" tab IS that image, and
  nothing reads the connectivity matrix itself. With plots off there was no output to collect,
  so the slowest step in the run was being paid for nothing. Its checkbox is now disabled in
  that state rather than letting it be ticked to no effect.
- **PAGA appears in one place, not two.** 0.15.4 gave it its own box but left it listed in the
  "Generate analysis plots" label as well, which read as two controls for one thing. The plots
  label now reads "(dotplot, matrix plot, violin, embedding)".

### Known remaining

Four result fields are written and never read: `pagaConnectivity`, `pagaClusterNames`,
`representativesJson` (the gallery uses the typed accessors instead) and `triangleAreas`. They
cost little now that PAGA is gated, and removing them changes the saved-result schema, so they
are recorded here rather than cut.

## [0.15.4] -- 2026-09-27 -- The neighbour graph is only built when something needs it

### Changed

- **PAGA is now a checkbox, and it is the only thing that builds the per-cell nearest-neighbour
  graph.** That graph was computed on every run, and measured on 4,000 cells x 30 markers it
  costs **7.4 s** -- more than the marker ranking it was assumed to serve. It does not serve it:
  `rank_genes_groups` reads `adata.X` and the group labels (5.7 s without any graph), and
  `sc.tl.dendrogram` correlates group means in the chosen representation (0.03 s without one).
  Only `sc.tl.paga` needs it, and it fails outright without it.

  The box is **on by default**, so nothing changes for anyone who has not looked. Unticking it
  removes the PAGA tab and nothing else, and makes the run measurably shorter -- which matters
  most in "Analyze current classifications", where there is no clustering to hide the cost
  behind.

  It is deliberately NOT filed under Spatial statistics: those are computed from cell
  coordinates, and this graph lives in expression space.

### Fixed

- **The "Generate analysis plots" label listed the wrong things.** It read "(marker ranking,
  PAGA, dotplot)", which implied unticking it would remove the Marker Rankings tab -- it does
  not, that tab is computed either way. It now names what it actually gates: dotplot, matrix
  plot, violin, embedding, PAGA. (This is also the answer to "why no violin plot": the box was
  unticked. The plots do not depend on how the labels were produced, so
  Analyze current classifications gets exactly the same set.)

## [0.15.3] -- 2026-09-27 -- "Analyze current classifications" stops calling itself clustering

### Fixed

- **The progress line read "Running existing clustering..."** in the one mode whose whole point
  is that nothing is re-clustered -- and whose banner says so two inches above it. It now says
  "Reading existing classifications".
- **The phase checklist said "Cluster" and "Apply results".** Neither happens: the labels come
  off the objects, and the mode writes nothing back. The first is now "Read classifications",
  and the second is gone -- that phase is never reported in this mode, so the row could never
  tick and sat unfinished for the whole run.

Note that time spent after that phase begins is real work, just misattributed: the marker
statistics, the neighbour graph behind the rankings, and any embedding still chosen in the
Dimensionality Reduction section. Setting **Method: None** there is what skips the embedding --
it is not skipped automatically, because the plot it produces is sometimes wanted.

## [0.15.2] -- 2026-09-27 -- Viridis when there is no centre, and two plots that were silently lost

### Fixed

- **The Spatial Scatter plot never rendered**, with only
  `module 'matplotlib.cm' has no attribute 'get_cmap'` in the log. `plt.cm.get_cmap` was
  removed in matplotlib 3.9; the shipped environment has 3.11. `plt.get_cmap` is the supported
  spelling and works on older versions too.
- **The neighborhood-enrichment heatmap logged a failure when nothing had failed.** The matrix
  is computed only when "Neighborhood enrichment + Moran's I" is ticked, but the PLOT was
  attempted whenever spatial coordinates existed -- so a run with Ripley on and enrichment off
  asked squidpy to draw something nobody had computed. It now checks the data is there and
  says plainly that the box was not ticked.
- **56 wrapping labels reported their height as one line**, so a parent sizing them by
  preferred height clipped everything after the first. The guide bar at the top of every
  results tab was among them, which is why it kept turning up. All now recompute against the
  width they are given.

### Changed

- **The heatmap uses viridis, and says "no centre", when the values are not Z-scored.** A
  blue-white-red diverging scale promises a meaningful midpoint; raw or min-max values have
  none. Diverging-and-centred is now used only where zero means something, which is the rule
  scanpy follows by defaulting `matrixplot` to viridis and exposing `vcenter` separately.

## [0.15.1] -- 2026-09-27 -- Zero is white on the heatmap

### Fixed

- **The heatmap put white at the MIDPOINT of each column, not at zero.** It rescaled every
  marker between its own lowest and highest cluster mean, so white landed wherever that
  midpoint happened to be. With the default Z-score normalization zero is the one value that
  means something -- this cluster is average for this marker -- and it was being painted an
  arbitrary colour. A column of entirely below-average values still showed a pure red cell.

  This is also a palette/normalization mismatch, and the mismatch is the part that is contrary
  to practice: a blue-white-red diverging scale promises a meaningful midpoint, and a min-max
  rescale to 0..1 has none. (The convention is sequential for min-max, diverging for signed
  data centred at zero -- which is why scanpy's `matrixplot` defaults to `viridis` and offers
  `vcenter` separately. QP-CAT's own matrixplot PNG pairs `standard_scale="var"` with viridis
  and was already correct.)

  Both modes are now symmetric about zero.

### Added

- **A Scale control on the Heatmap tab**, and a matching preference, choosing what the colour
  reaches to:
  - **Per marker** (default): each column uses its own strongest value, so a weakly varying
    marker still shows its pattern. Comparable down a column, not across columns.
  - **Shared across markers**: one reach for the whole map, so the same colour is the same
    number anywhere in it -- and a marker that barely varies correctly looks almost white.

  The legend now prints the numbers rather than "Low"/"High" when there is a single scale to
  put numbers on.

## [0.15.0] -- 2026-09-27 -- Typed spinner values respect their own range

A round number after a long testing session: 0.14.4 through 0.14.17 shipped the
"Analyze current cell classifications" mode and the run of fixes that made it, and the
results window around it, actually usable.

### Fixed

- **`n_neighbors=0` reached scikit-learn and killed the run** with "The 'n_neighbors' parameter
  of KNeighborsTransformer must be an int in the range [1, inf) or None. Got 0 instead" -- an
  error naming neither the control nor the dialog, arriving only after the whole measurement
  extraction had been paid for. `SpinnerValueFactory.setValue` does NOT enforce the min/max it
  was built with: those constrain the up/down arrows and nothing else, so text typed into a
  2-to-500 box committed whatever was in it. Every editable spinner in the extension commits
  through one helper, so clamping there fixes all 49 of them at once.
- **A second guard on the Python side**, because a bad neighbour count could also arrive from a
  saved config or a YAML batch. It now refuses with a message naming the box to look in, says
  explicitly when too few cells are in scope that a viewer selection may be the cause, and
  reduces rather than refuses when more neighbours are asked for than the cell count can
  support.

### Changed

- **Marker Fingerprints bars diverge from a zero line.** They previously all grew rightward
  from the left edge with depletion shown only as a paler fill, so a negative fold-change read
  as a positive one at a glance. Negative now goes left, positive right, and the zero line sits
  at the same x on every card -- the gutter is sized from the largest depletion across all
  clusters, so two cards can be compared without re-reading the numbers.

## [0.14.17] -- 2026-09-27 -- Per-cluster channels in 3D, a visible selection scope, and a console that fills

Requires `cluster3d-core` 0.1.10.

### Fixed

- **The Python Console was blank for a whole session.** Its listener was wired only inside
  `if (environmentReady.get())` at extension load, so a first run, or any session where the
  environment was not yet built at that moment, left it null for good -- while the same output
  kept going to the QuPath log. It is now wired unconditionally, at one site.
- **A live object selection silently narrowed a current-image run**, and nothing on screen said
  so: a single cell left selected produced a one-row matrix whose only symptom was a log line
  about the matrix shape. The behaviour is deliberate and useful -- selecting annotations to
  restrict a run is a feature -- so the pre-flight box now states what the selection will do,
  updates as the selection changes, and says outright when fewer than three detections are
  selected that it is too few to cluster.

### Added

- **"Use per-cluster channels" on the 3D View**, the counterpart to the 2D option added in
  0.14.16. `cluster3d-core` gained a channel override on its crop reader and a host hook;
  QP-CAT supplies the same channels the Representative cells tab picked, keyed by class display
  name because the pane indexes the classes it finds in its own order.

### Changed

- **The clustering dialog collapses while a run is in flight.** Disabling the settings left a
  half-screen panel of unusable controls over the image the run is about to change. They are
  now hidden and unmanaged, so the window shrinks to the progress bar, the phase list and
  Cancel, with a line saying the settings come back when it finishes.

## [0.14.16] -- 2026-09-27 -- Representative cells pick channels you can actually see

### Added

- **A preference, on by default: pick display channels only from mean / average / median
  markers.** A standard deviation, max or range can be the single most cluster-defining
  measurement while the channel itself is blank where that cluster lives -- so a cluster
  defined by "PanCK std dev" rendered as an empty crop, which reads as a broken image rather
  than as a result. Turn it off to let any top-ranked marker supply a channel.
- **"Use Representative Cells tab channels" on the 2D embedding.** The clicked-cell preview
  otherwise renders in whatever the viewer is showing, so every cluster is drawn in the same
  channels and one defined by a channel you have hidden looks blank. On, each cell is previewed
  in the channels that tab picked for ITS cluster. Hidden when there are no marker rankings to
  pick from, and it re-reads the crop immediately so the change is visible without another
  click.

### Known remaining

The same option is not yet on the **3D View**. Its crop reader lives in `cluster3d-core` and
has no channel override at all, so that half needs an API change and a release of that library
rather than a setting here.

## [0.14.15] -- 2026-09-27 -- The Cluster Explainer banner wraps, and stops claiming it was never run

### Fixed

- **The EXPERIMENTAL banner on the Cluster Explainer tab did not wrap.** A `Label` with
  `wrapText` set still reports its preferred height as ONE LINE -- `computePrefHeight(-1)` is
  asked at an unknown width and has nothing better to answer -- so a parent that sizes it by
  preferred height gives it one line and clips the rest. `Region.USE_PREF_SIZE` does not help;
  it resolves to the same call. The height is now recomputed against the width the label
  actually got, which is the same fix the results-window quality banner needed in 0.13.1.
  Both sites now share one `WrapHeight` helper rather than a copied listener.
- **That banner still said the explainer "has never been run end-to-end by the QP-CAT
  developers".** 0.14.10 corrected that claim in the README and the feature page and missed the
  one place a user actually reads it. It now says what is true: run once, against one provider
  on one dataset, with the OUTPUT unvalidated.

## [0.14.14] -- 2026-09-27 -- Two layout bugs in the results tabs

### Fixed

- **"Channels -> clusters" drew its cards on top of each other.** Each card holds a wrapping
  row of chips, and a JavaFX FlowPane computes its preferred height for its preferred WIDTH,
  which is unbounded -- so it reported the height of a single row, the card was laid out that
  tall, and the chips then wrapped inside it and spilled over the card below. The chip rows now
  wrap at the width they are actually given. The same latent bug was in the other two views; it
  showed here first because these chips carry a cluster name AND a fold-change, so they wrap,
  while bare channel names usually fit one row.
- **The Heatmap was cut off at the bottom and right, and the colour-scale legend never
  appeared.** Its bottom and right margins were fixed at 100px and 15px, but the column labels
  are drawn at 45 degrees, so a label of width L reaches L x cos(45) BOTH down and to the right
  -- past both edges for anything longer than about 90px. The legend, drawn in that same bottom
  band, had its "Low"/"High" text placed 4px BELOW the canvas, so only the bare tip of the
  colour bar was ever visible. Both margins are now measured from the longest label, as the
  left gutter already was, and the legend sits inside a reserved strip.

## [0.14.13] -- 2026-09-27 -- Five things from a testing session

### Fixed

- **A missing Marker Rankings tab now says why.** Every path that skips the marker ranking --
  only one group analysed, too few cells, or the ranking itself throwing -- did so with nothing
  but a log line, so the tabs were simply absent and the user had to guess. The reasons are now
  added to the quality warnings the results window already shows. The single-group case is
  named explicitly, because it is the likely one: the ranking compares each group with all the
  others, so one group has nothing to compare against.
- **No generated plot could be enlarged.** They scaled to fit the window, and because the
  image was always smaller than the viewport the scrollbars never engaged -- so a forty-marker
  dotplot or a twenty-node PAGA graph shrank to unreadable with no way back. Every PNG plot tab
  (Dotplot, Matrix Plot, PAGA, violin, neighborhood, Geary's C, co-occurrence, embedding) now
  has Zoom -/+/Fit/100% and Ctrl + scroll, through one shared `ZoomableImagePane`. Fit remains
  the default; past the window size the scrollbars take over.
- **Spatial Scatter had the same clamp** -- its image width was bound to the scroll width --
  and now uses the same pane.
- **The Heatmap was a fixed 25px per cell**, so a 262-measurement panel became a canvas
  thousands of pixels wide that could only be scrolled. It has its own zoom, and deliberately
  zooms out past the point where labels are legible, because the pattern across the whole panel
  is what that view is for.
- **The compartment-redundancy caution fired when nothing was redundant.** It tested "more
  selected features than distinct markers", which is true the moment any measurement without a
  compartment is selected -- a shape ratio, an embedding column -- so a panel of nuclear Ki67
  and cytoplasmic CD45, which shares no marker at all, was told it had a redundant
  cross-product. It now names the markers actually taken in more than one compartment, and says
  that single-compartment markers are unaffected.
- **The Heatmap did not respond to Ctrl+scroll**, which `results.md` had claimed since before
  the zoom buttons existed. It does now.
- **PAGA drew almost every edge.** scanpy's default threshold (0.01) keeps very nearly all of
  them, and PAGA can connect every cluster to every other, so a run with many clusters arrives
  as a solid black mass. A new preference sets the weakest edge to draw (default 0.05; 0
  restores scanpy's behaviour).

### Changed

- **The Leiden description said it "splits the graph into connected communities".** Connected
  components are a different thing, and a tooltip in the same dialog exists specifically to say
  they are NOT Leiden clusters. Rewritten to what it does: joins each cell to its `n_neighbors`
  nearest neighbors, then finds groups more densely connected inside than out.
- British spellings in 12 UI strings ("neighbour", "neighbourhood") now match the American
  spelling used by the controls beside them, which are labelled `n_neighbors`.

### Added

- **Cell counts in the heatmap hover.** A mean over 40 cells and a mean over 4,000 look
  identical in a heatmap and are not equally trustworthy.
- **"Use as cluster names..." in the Cluster Explainer.** Takes the suggested phenotypes into
  Modify cell populations with the rename boxes pre-filled, after a preview of every
  old -> new pair. It writes nothing itself: the rename path there already writes a renamed
  COPY, asks what to call it, and relabels across every image, and reproducing any of that
  would be a second way to do one thing. Names are cleaned for use as classes -- a trailing
  "(CD4+ T cell, inferred)" is dropped, since the rationale keeps it, and `:` and `/` are
  replaced because a colon makes QuPath read the name as a DERIVED class. Colliding
  suggestions get a numeric suffix rather than silently merging two populations into one name.
- **A preference to close the clustering dialog when a run finishes** (off by default, under
  QP-CAT: Run Clustering). A cancelled or failed run never closes it -- the settings that
  produced it are what you want to change.

## [0.14.12] -- 2026-09-27 -- Readable hint text in dark mode, and a way out of the pop-out

### Fixed

- **Grey-on-grey hint text.** 61 labels across 20 dialogs set `-fx-text-fill` to a hardcoded
  mid-grey (`#444` to `#999`), which is unreadable on a dark theme. All of them now use
  `derive(-fx-text-base-color, 25%)`, the theme-aware form already used elsewhere in the
  codebase. None of the 61 sat on an explicitly-coloured background, so none of them were
  correct as they were.
- **The measurement buttons' scope note was the worst of them**, because it explains the one
  genuinely surprising thing about that panel: the five bulk buttons act on the rows currently
  SHOWN, not on everything. It now reads "These five buttons act only on the rows shown above,
  after filtering", in bold, on its own line under the buttons rather than wrapped in among
  them, with a tooltip saying what to do about it.

### Added

- **An "Accept N measurements" button on the popped-out measurement window.** Closing it with
  the window X was the only way out, which reads as unfinished. The count is live, so the
  button says what you are about to take back. Nothing is committed by it -- the window holds
  the real list, not a copy -- and the tooltip says so.
- `SelectionListeners`, a small multicast registry, because the pane has a single
  `onSelectionChanged` slot that the clustering dialog owns: it is what refreshes the
  pre-flight caution and the run-cost line. Had the pop-out taken that slot, the pre-flight
  would have stopped updating for the rest of the session with nothing on screen to say so.
  Separated from the pane so it can be tested without a JavaFX toolkit.

### Known remaining

Ten labels use a semantic colour (amber caution, red error, green success) with no background
behind it, so they are still dark-on-dark in a dark theme. Fixing those needs a theme-aware
palette rather than a substitution, so they are listed rather than guessed at:
`AutoencoderDialog:586`, `BatchFigureExportDialog:434`, `CellularNeighborhoodDialog:585`,
`ClusteringDialog:5158`, `:5164`, `:6504`, `MarkerFingerprintPanel:285`, `PhaseProgressPane:206`,
`:209`, `VestExportDialog:197`.

## [0.14.11] -- 2026-09-27 -- The exported Ripley PNG draws the same null as the chart

### Fixed

- **The saved `ripley_k_l.png` disagreed with the Ripley L tab it came from.** The chart plots
  each curve relative to that cluster's own simulated-CSR median, so zero is randomness; the
  PNG still drew the raw curve against the analytical Poisson diagonal. A figure exported for a
  paper therefore contradicted the screen it was exported from, and the diagonal is the weaker
  reference -- it assumes an unbounded plane with no edge correction, which is why the
  simulated envelope was added in 0.14.0. The PNG now draws the centred curves, each cluster's
  band in its own colour, and a flat "Random (simulated)" line at zero. A result with no
  envelope (saved before 0.14.0) still falls back to the diagonal, labelled
  "Poisson null (analytical)" so it cannot be mistaken for the simulated one.
- The one-panel figure drew a suptitle and an axis title that repeated each other. Parameters
  now sit under the axis title, and the suptitle is used only for the two-panel layout.

### Added

- `centre_on_median` is a top-level function with its own tests. The subtraction is one line,
  but it lives inside a broad try/except whose failure mode is a silently missing PNG.

## [0.14.10] -- 2026-09-27 -- Cluster Explainer: current models, and how to set the key

### Fixed

- **A model typed into the Model box was silently ignored.** The box is editable, but an
  editable JavaFX ComboBox only commits its text to the value on Enter -- type an id, click
  Explain without pressing Enter, and the run used the PREVIOUS model. It now commits on focus
  loss and again when the run starts, which is the case a person typing a model id is trying
  to get right.
- **The model list was two generations old** (`claude-sonnet-4-5`, `claude-opus-4-7`), and
  nothing said the box was editable, so it read as the only choice available. The list is now
  current, the tooltip says outright that it is a set of suggestions rather than a whitelist,
  and the default preference moves to `claude-sonnet-5`.
- **The key warning named `QPCAT_ANTHROPIC_KEY` and offered nowhere to learn how to set one.**
  There is now a "How do I set that?" link beside it, and a documentation link on the panel.

### Added

- Per-platform instructions for setting the environment variable in
  `documentation/llm-explainer.md`: `setx` on Windows and why it does not affect the window you
  typed it in, `~/.zshrc` / `~/.bashrc` on macOS and Linux and why a Dock launch does not read
  them, how to verify it took, and a note that a key stored this way sits in plain text.
  QuPath reads the variable once at launch, which the page now states where it matters.

### Documentation

- **The explainer has now been run end-to-end**, once: Anthropic, `claude-sonnet-5`, seven
  clusters, 23 seconds, on the synthetic demo dataset. The README and the feature page both
  said it never had. Corrected to what is now true, and no further: one run, one provider, one
  dataset, and the *output* still unvalidated. The troubleshooting page's warning is narrowed
  rather than removed, because a successful run exercised none of the error states it lists.
- A screenshot of that run, with the two rows worth checking called out: cluster 6 came back
  at `MD` confidence reading "CD4+ T cell, **inferred**" -- CD4 was never measured, so the
  call rests on CD3 present and CD8 absent -- and clusters 0 and 3 both read as tumor,
  separated by proliferation rather than lineage.
- Stale `claude-sonnet-4-5` / `claude-opus-4-7` ids replaced in the README table, two YAML
  examples, an audit-log javadoc, and the preference description, which claimed a default the
  code no longer has.

### Note

`documentation/spatial-statistics.md` now records that the exported `ripley_k_l.png` draws the
analytical Poisson diagonal while the in-app Ripley L tab draws a simulated envelope. The two
have disagreed since 0.14.0; the PNG is the weaker reference.

## [0.14.9] -- 2026-09-27 -- Ripley K is gone, including from the places it still promised itself

> **Never released as its own version.** The version was bumped and committed, then the
> Cluster Explainer work landed before a tag was cut, so everything below shipped in
> **0.14.10**. Recorded separately because it is a distinct change, not because there is
> a 0.14.9 to install.

Both shipped environments pin `squidpy >= 1.6.6`, and 1.6.6 dropped `mode='K'`. K therefore
never arrives, and the leftover references were promising a statistic that cannot appear.

### Fixed

- **"Computing Ripley K and L..." on every run**, in the progress line and in the standalone
  spatial-statistics script. It computes L.
- **A `Ripley K` checkbox in Multi-Figure Batch Export** that exported the L plot: both
  scripts registered the one PNG under a `ripley_k` slug as well.
- **A warning in the log on every Ripley run** -- "Ripley K unavailable in this squidpy" --
  from an attempt that could only ever fail. The attempt is gone.
- The results tab, the spatial-statistics checkbox, the "no data" label, the statistic's
  tooltip, the figure title, the preference description and four log lines all named K.

### Changed

- YAML: `ripley_k` is no longer a statistic or figure slug, and `ripley` is shorthand for
  `ripley_l` rather than for both.
- The tooltip still explains that L is the variance-stabilised form of Ripley's K, because
  that is what L *is*; what it no longer does is offer K as something QP-CAT can give you.

### Known remaining

`RipleyResult` still carries `kValues` / `poissonK` / `kUnavailable`, the K chart branch is
still compiled but unreachable, and the saved PNG is still named `ripley_k_l.png`. None of it
is reachable from the UI. Removing it touches the saved-result schema and a filename, so it is
a deliberate change rather than one to slip in mid-testing.

## [0.14.8] -- 2026-09-27 -- Last-used settings are a file, not a preference

0.14.7 made the clustering dialog remember what you last ran with. It stored that in a single
`java.util.prefs` string, which refuses any value over 8192 characters -- and a real run's 262
selected measurements are far past it.

### Fixed

- **`IllegalArgumentException: Value too long` on every run, with the entire config in the log
  message.** The refusal comes from a property listener, so the calling code's own try/catch
  never saw it: the run itself was unaffected, the log filled with the whole config, and
  nothing was remembered. Last-used settings now live in a file under
  `<project>/qpcat/.last_run/`, which has no size limit.

### Changed

- **These settings are now per project**, one file per dialog mode. The bulk of them is
  measurement names and image names, and neither means anything in a different project --
  restoring `tme_01.tif` into a project that has never heard of it was never useful. A
  consequence: settings stored by an earlier version are not carried over, so the first run in
  each project starts from the defaults again.
- The stored files are not offered in the load-config list. They are not configurations anyone
  named, and a hidden folder keeps them out of the way.
- `ClusteringConfigManager.toJson` / `fromJson` are gone. They existed only to feed the
  preference, and leaving them would leave two ways to store one thing.

## [0.14.7] -- 2026-09-27 -- The analyse run completes, and the Ripley chart stops throwing

Five reports from one testing session, four of them distinct defects.

### Fixed

- **`NameError: name 'validate_supplied_labels' is not defined` killed every analyse run**,
  after 0.14.6 got it past the previous failure. The validator was defined BELOW the
  module-level code that calls it, so it did not exist yet when the dispatch ran. Its eight
  tests all load it by AST and never execute the module, so they proved the function correct
  while the script could not reach it. Moved above the dispatch, with a test that walks every
  shipped script for the same shape.
- **Hiding a Ripley cluster threw NPE repeatedly on the FX thread** and left stray dashed
  curves behind. The visibility checkboxes remove series and add the same instances back; with
  chart animation on, a removal finishes on a later pulse, so toggling two clusters in quick
  succession let a pending remove-timeline fire against a series that had already been
  re-added. `XYChart.removeSeriesFromDisplay` then unboxed a null and threw, and the aborted
  removal left the line node drawn. Both Ripley charts are now non-animated, which makes
  removal synchronous.
- **"Analyze current classifications" remembered nothing** -- not the measurements, not the
  scope -- so "Specific images..." had to be re-picked on every open. Remembering was gated to
  normal clustering runs only. Each mode now has its own settings slot, because sharing one
  would let a normal run overwrite the scope with images chosen for a different question.
  Scope itself was never stored in any mode; it is now, including which images a subset held.
- **Pre-flight warned that the configuration "may produce too few clusters"** in a mode that
  forms no clusters. The advice that is only about how clusters form is gone there, the
  heading says what is actually at stake, and the embedding-columns caution is reworded for a
  mode where nothing is being clustered on them.

### Changed

- **The Ripley chart opens on one cluster** rather than all of them, with "Recommend 1 at a
  time" under Show clusters. Each cluster draws its curve plus the two edges of its own
  simulated-random band, so seven clusters is twenty-one lines and the question the chart
  answers -- is this curve outside its band -- cannot be read off it.
## [0.14.6] -- 2026-09-26 -- Analyze current classifications actually runs

The mode opened, accepted a scope and a class list, then died in Python before analysing
anything. Reported with two runs, one over 25 classes and one over 6; both failed identically,
so the class set was never the problem.

### Fixed

- **`TypeError: int() argument must be ... not 'NDArray'` on every analyse run.** The cluster
  labels Java sends arrive as an Appose `NDArray` -- a wrapper around a shared-memory buffer --
  and the script read it as if it were already a numpy array. `np.asarray()` on the wrapper
  builds a 0-d object array instead of failing, so the error surfaced later, naming neither the
  input nor the line. It now calls `.ndarray()` like every other array input.

### Added

- **A guard for that whole bug class**, in two parts: every input a script's own docstring
  declares as `NDArray` must be dereferenced with `.ndarray()`, and every array `inputs.put`
  on the Java side must be dereferenced by some shipped script. The second is what would have
  caught this one -- the input was undocumented, so a doc-driven check passed it. The pair
  found two further discrepancies on the first run.

### Changed

- **`train_autoencoder.py` and `infer_autoencoder.py` documented an input that does not
  exist.** Both listed a `tile_images` NDArray; tile mode has never read one, it memory-maps a
  raw float32 file Java writes and deletes. The docstrings now describe the real contract
  (`tile_file_path` plus the memmap shape, and the optional `tile_measurements` array).
- `run_clustering.py`'s docstring now lists `supplied_labels` and the `existing` algorithm id.

## [0.14.5] -- 2026-09-26 -- Analyze-existing reviewed end to end

Found by reviewing the mode's inputs against how it is actually used, after 0.14.4 made it
open at all.

### Fixed

- **Spatial feature smoothing is closed in this mode.** It rewrites the normalized matrix the
  cluster means, heatmap and marker rankings are read from, so a class would have reported a
  marker its NEIGHBOURS carry. Those means are the entire output of this mode, and nothing
  was being clustered for smoothing to help.
- **A saved analyse run recorded itself as a Leiden run.** The Algorithm combo is built but
  not shown here, and the results window read its default for the save metadata and the
  suggested file name. Every read now goes through one resolver that returns the mode's own
  algorithm.
- **The dialog defaults to all project images**, as sub-clustering already does. The classes
  being analysed usually span the project, so opening on the current image would have
  described a subset of every population and looked like a smaller but valid answer.

### Added

- **Select all / Select none for the classifications list**, and the list grows with the
  dialog instead of showing eight rows however tall the window is.
- Tooltips on the classifications list, its bulk buttons, and the Ripley chart's All / None.

### Changed

- The Harmony tooltip now says the reported means become CORRECTED values, since it rewrites
  the same matrix. That is usually what you want across batches, but it should be stated when
  the numbers are reported.

## [0.14.4] -- 2026-09-26 -- "Analyze current cell classifications" opens

### Fixed

- **"Analyze current cell classifications..." crashed instead of opening**, with
  `NullPointerException: ... because "this.algorithmCombo" is null`. That mode swaps the
  Algorithm section for a Classifications list, and the section was only BUILT on the other
  branch -- so `algorithmCombo` and every algorithm spinner stayed null while five call sites
  dereferenced them: opening the dialog, pressing Analyze, refreshing the run-cost line,
  loading a saved configuration, and showing the results. It failed on the first.

  The Algorithm section is now always built and only conditionally shown, so none of those
  fields can be null and the other four crashes go with the first. In this mode the algorithm
  comes from the mode itself rather than from the (unshown) combo.

## [0.14.3] -- 2026-09-26 -- A Ripley chart you can read

### Changed

- **The Ripley L chart plots relative to random by default.** Each curve has its own
  simulated-random median subtracted, so the flat line at zero IS randomness and the whole
  y-axis is signal. The fix in 0.14.0 made the numbers right but left them unreadable: L(r) is
  dominated by r, so seven clusters climbed the diagonal in a bundle with their deviations a
  few percent of the height, and seven null bands drew fourteen dashed lines through one
  another with no way to tell which belonged to which curve.
- **Each band is drawn in its cluster's own colour** and hides when that cluster is unticked,
  so "is this curve outside its band" is answerable with several on screen.
- **Untick "Relative to random"** for the raw curves; nothing is hidden, only re-centred.

## [0.14.2] -- 2026-09-25 -- Room to read the measurement list

### Added

- **"Expand..." on the measurement list** opens it in a resizable window, so a 60-marker panel
  is something you can scroll through rather than peer at. The list is **moved**, not copied:
  the filter, every button and every check you make in the window are already applied when you
  close it, because they are the same controls.

### Fixed

- **The measurement list showed about six rows however tall the dialog got.** Its preferred
  height was doing all the work and nothing told the section which child should absorb the
  extra space, so growing the window grew everything except the list. It now fills the height
  it is given.

- **The measurement button row no longer clips.** Six controls plus the "Applies to visible
  selection" hint did not fit one line at the dialog's width, and an HBox squeezes labels to
  ellipses rather than wrapping. They wrap now.

## [0.14.1] -- 2026-09-25 -- The 3D view recognises your embedding's name

### Fixed

- **"(no embedding detected -- pick 3 axes)" beside three correctly-chosen axes.** The 3D View
  opened on `3DUMAP1/2/3` and then told you it had found nothing. Axis auto-detection allowed
  only a `QPCAT ` marker in front of the family token, but QP-CAT's default embedding name
  carries the dimensionality, so a 3D run writes `3DUMAP1`. A run name between the family and
  the component digit -- `UMAP_Demo1` -- was invisible for the same reason. Both are now
  recognised (cluster3d-core 0.1.9).

## [0.14.0] -- 2026-09-25 -- Ripley L was measuring cluster size

### Fixed

- **Ripley's L was wrong, and the chart said so in the wrong direction.** A 7-cluster run
  plotted every curve far below the null and read as universal dispersion, on tissue
  containing tumour nests and B-cell follicles. Two independent causes:

  **squidpy normalises each cluster's K by the TOTAL cell count.** Its `_ripley.py` takes
  cluster *i*'s pairwise distances but passes the global `N` to the estimator, so every
  cluster's L comes out scaled by `n_cluster / N`. On complete spatial randomness -- where
  the answer must be `L(r) = r` -- squidpy returned `0.10 * r` for a cluster holding 15% of
  the points. The curves were ordered by cluster **size**, not by clustering. squidpy's own
  docstring gives the right formula, so this is an implementation slip. QP-CAT now computes
  L itself, per cluster, with that cluster's own intensity.

  **The analytical diagonal was the wrong reference anyway.** `L(r) = r` is the expectation
  of an edge-corrected estimator; this one has no edge correction, so part of every disc
  near the tissue boundary falls outside the study region and random points sit *below* the
  diagonal at every radius. Measured: 0.70 * r at the largest radius on pure randomness.

- **The null is now simulated, per cluster.** A dashed band from 99 complete-spatial-
  randomness realisations with that cluster's own cell count, in the same tissue outline,
  through the same estimator -- so whatever the estimator does to random data it does to the
  band too. Above the band = clustering, below = inhibition, inside = indistinguishable from
  random. Verified: random points now sit inside their own band at 50 of 50 radii, where the
  diagonal called them dispersed at every one.

- **Exports default to the project folder.** Seven file and folder choosers opened wherever
  the OS last left one, so montages, figures and CSVs scattered across the disk. They now
  open under `<project>/qpcat/` in the subfolder that matches what is being saved
  (`figures/`, `spatial_stats/`, `logs/`).

### Changed

- Results saved before 0.14.0 have no envelope; their Ripley tab still draws the old
  diagonal, now labelled so it is not mistaken for the null. **Re-run to get a readable
  chart** -- the curves in those results are mis-scaled and cannot be compared to anything.

## [0.13.1] -- 2026-09-25 -- Ripley L is what it is

### Changed

- **The Ripley statistic is named "Ripley L" everywhere.** squidpy is pinned at `>= 1.6.6`,
  which dropped `mode="K"`, so every shipped environment computes L and only L. A checkbox
  reading "Ripley K and L (point-pattern, dual plot)" promised a chart no user of this build
  can produce. The checkbox, the results tab, the CSV filename (`qpcat_ripley_l.csv`), the
  README and the documentation now say L.

### Fixed

- **The documentation gave the wrong Ripley L formula.** `documentation/spatial-statistics.md`
  described `L(r) = sqrt(K(r)/pi) - r`, "centred at 0 under the Poisson null" -- the *centred*
  form, which squidpy does not return. This was the same error the chart carried until 0.13.0:
  read against a zero null, every curve sits far above it and reads as clustering at every
  radius. The null is `L(r) = r`, the diagonal.

### Added

- **Troubleshooting: "HDBSCAN returns one giant cluster and almost no noise"**, which is the
  opposite failure from the documented one and takes the opposite fix. Cross-linked from the
  recipe for clustering on an embedding.

## [0.13.0] -- 2026-09-25 -- Clustering on an embedding, and reading the result

### Added

- **HDBSCAN cluster selection: "Excess of mass" or "Leaf".** Excess of mass is
  scikit-learn's default and prefers large, persistent clusters, so where the lobes of a
  space differ in density it returns their common parent. On a 3D UMAP of 107,282 cells
  with plainly separated lobes it gave 4 clusters, one holding **97.0%** of them, and
  only 0.9% noise. "Leaf" reads the leaves of the density tree instead -- scikit-learn's
  own wording is "the most fine grained and homogeneous clusters" -- and is the setting
  to use when you can see groups in an embedding and excess of mass returns one.
- **HDBSCAN `min_samples` is exposed, and defaults to auto.** scikit-learn's own default
  is `min_samples = min_cluster_size`; QP-CAT forced 5 regardless, so a run asking for
  clusters of 500 still estimated density over 5 neighbours. `0` now means auto.
- **Per-cluster visibility on the Ripley charts**, with All / None. Twenty curves on one
  axis is a thicket; hiding the rest also re-scales the axes onto what is left.
- **Cluster names are zero-padded past nine clusters** -- `Cluster 00` .. `Cluster 20`,
  and `Cluster 000` past ninety-nine. Names sort as text everywhere they are shown, so a
  21-cluster run listed itself as 0, 1, 10, 11 ... 19, 2, 20, 3 and put cluster 2 near
  the end of its own legend. Ten or fewer clusters are unchanged, because they already
  sort correctly.
- **The pre-flight says when you are clustering on a previous run's embedding**, and what
  that costs: the heatmap and marker rankings then describe the embedding axes rather
  than your markers. With HDBSCAN it names the cluster-selection setting, and it says to
  turn normalization off -- z-scoring each axis separately stretches the embedding that
  the density estimate is measured in.

### Fixed

- **Batch correction (Harmony) is available under "Specific images..."**. The control was
  gated on the "All project images" radio rather than on how many images were in scope, so
  choosing six images by hand -- the scope you pick when you want to correct between chosen
  images -- grayed it out.
- **Choosing a subset of images now counts as a scope change.** The measurement list and
  the area preview followed the radio buttons only, so picking six images left the
  measurements listed for whatever image happened to be open.
- **The pre-flight no longer reads whole measurement names as compartments.** A name with
  no colon has no compartment, so selecting three embedding columns reported "3 features =
  0 markers x 3 compartments (UMAP_Demo1, UMAP_Demo2, UMAP_Demo3)".
- **The quality banner shows its full text.** A wrapped label asked for its preferred
  height at an unknown width answers with one line, so `USE_PREF_SIZE` -- the previous fix
  -- could not work and the second warning still ended in an ellipsis.
- **HDBSCAN's post-run advice distinguishes the two failures.** Low noise beside one
  dominant cluster means no split was found at all, not that sparse fringes were written
  off, and the standing advice described only the second.
- **`min_cluster_size` is no longer capped at 500**, which on a 107,282-cell run was 0.47%
  of the cohort and already at the spinner's maximum.

### Changed

- The saved colour map and the classes on the cells are keyed by the padded name. A result
  saved before 0.13.0 whose colours were customised will fall back to the standard palette
  when re-applied; re-set those colours once and they persist again.

## [0.12.3] -- 2026-09-24 -- Run Clustering remembers what you ran

### Added

- **"Deselect QPCAT" in the measurement picker**, which unticks every shown measurement
  QP-CAT wrote itself and leaves your own alone.
- **QP-CAT marks the embedding columns it writes**: they are now named `QPCAT UMAP1`
  rather than `UMAP1`, matching `QPCAT spatial:`, `QPCAT component:` and `QPCAT CN`.
  Without a marker they were indistinguishable from your own measurements in the picker,
  so a later run could cluster on a previous run's embedding -- one run came back with a
  cluster whose defining feature was its own `UMAP1`.
- **The embedding name defaults to include the dimensionality**, e.g. `2D UMAP` or
  `3D UMAP` (written as `QPCAT 3D UMAP1`), so a 2D and a 3D run of the same method no
  longer write the same columns and overwrite one another.
- **The progress checklist shows how long each step took**, with the running step
  ticking, so a long run says which step is the expensive one.

### Fixed

- **Run Clustering reopens with the settings you last ran.** The dialog is built fresh
  each time, so every control not backed by a preference reverted to its default -- a
  KMeans run reopened as Leiden. The last run's configuration is now stored whole and
  replayed through the same path "Load Config from file..." uses, which covers the
  algorithm and its parameters, normalization, embedding and its parameters, analysis
  options and the spatial-statistics settings.
- **The spatial run-time estimate no longer under-reports by two orders of magnitude.**
  The first probe pays one-time import and JIT cost, so the smallest sample was the
  slowest; fitting through it implied "bigger is faster" and estimated 1.2 seconds for a
  run whose spatial statistics took about 11 minutes -- and because the estimate was
  small, the warning prompt was skipped. The warm-up point is dropped, a fit implying no
  growth is rejected, and no estimate can come in below the slowest measured probe.
- **A NaN produced mid-run now names the step that produced it.** It previously
  surfaced as `ValueError: Input contains NaN` from inside UMAP, naming neither the step
  nor the column. Normalization, spatial smoothing and Harmony batch correction are each
  checked, and the z-score guard now covers an undefined standard deviation as well as a
  zero one.

## [0.12.2] -- 2026-09-24 -- everything QP-CAT writes lives under one folder

### Changed

- **Everything QP-CAT writes now lives under one `qpcat/` folder in the project.**
  Cellular-neighborhood runs used to write to a top-level
  `qpcat-cellular-neighborhoods/`, and the scratch directory sat beside
  `project.qpproj` as `.qpcat_temp/`. They are now `qpcat/cellular_neighborhoods/` and
  `qpcat/.temp/`. Existing folders are left where they are; nothing is moved.
- **Cellular-neighborhood runs are named by time and settings**, e.g.
  `cn_20260628_173500_k20_n10`, instead of by eight characters of the run's UUID
  (`737ac095`), which said nothing about when the run happened or what it covered. The
  UUID is still recorded in `cn_RUN_INFO.txt`, where it remains the join key to the
  operation log, and run folders now sort chronologically.
- **`cn_RUN_INFO.txt` says where its cell-type classes came from** -- the classifications
  on the objects when the run started -- and states plainly that QP-CAT cannot tell
  whether those came from a clustering result, phenotyping, an imported classifier or
  hand edits, so the run records no parent result.

### Fixed

- **Opening Run Clustering no longer warns three times that no measurements are selected.**
  The config builder both assembled the configuration and validated it with a popup, and
  three passive refreshes rebuilt it on open (the scale pre-flight, which runs twice, plus
  the run-cost line and the cost summary). Only actions you take -- Run, Save config --
  warn now. This also removes the two "Scale pre-flight failed ... config is null" log
  lines.

## [0.12.1] -- 2026-09-24 -- the 3D view opens on the right axes

### Added

- **CSV export for spatial statistics tables.** The Geary's C, Ripley K and L, and
  Co-occurrence tabs now have **Copy CSV** and **Save CSV...** buttons that export the
  on-screen table in long form (one row per observation, every column named), ready for
  re-analysis in a spreadsheet or stats package. The fixed-width on-screen layout is
  optimized for reading; the long form is optimized for data re-use.
- **"Select 'Median' only" in the measurement picker**, beside Select All / Select None /
  Select 'Mean' only. Matches "median" case-insensitively, the same way the mean button
  does, because detection engines disagree on capitalisation.
- **The measurement picker now says what its buttons act on** -- "Applies to visible
  selection, after filtering", next to the buttons. That has always been the behaviour;
  nothing said so in the dialog.

### Fixed

- **The Ripley "K(r)" chart showed a measured-looking result where nothing was measured.**
  squidpy 1.6.6 dropped Ripley K (only F, G and L remain), so QP-CAT zero-pads the K
  curves and logs "using L only". Nothing read that flag, so the chart drew every cluster
  flat on zero, which is indistinguishable from a genuine "no clustering at any radius"
  finding. The K chart and the K half of the PNG are now omitted when K was not computed,
  with a line saying why, and the CSV leaves those cells empty instead of writing zeros.
- **The Poisson null was never actually dashed.** The dashed style was applied through a
  node listener registered after the series had been added to the chart, but JavaFX
  assigns that node during the add, so the listener never fired. It now styles the node
  directly, and the reference is drawn thicker and in a theme-neutral colour.
- **Ripley charts use QP-CAT's cluster colours.** They previously used JavaFX's default
  palette, which has eight colours and repeats, so a 20-cluster run gave several clusters
  the same colour and handed the Poisson null one of them. Lines and legend swatches now
  match the colours used by the heatmap, the scatter and the viewer.
- **Total system memory is read with PowerShell before `wmic` on Windows.** `wmic` is
  deprecated and recent Windows 11 builds no longer install it, so memory detection failed
  outright and scale checks reported predictions without judging them ("Could not
  determine total system memory by any method"). `wmic` is still tried afterwards for
  older Windows.
- **Results saved before the embedding prefix was recorded now recover it from their
  config sidecar.** Old results opened for 3D viewing can now find and display their
  original embedding measurements without re-running clustering. The sidecar file
  (`<result_name>_config.json`) has always been written and always named the embedding
  exactly, so the 3D view reads it from there rather than guessing or requiring a re-run.
- **The 3D View opened on the wrong axes when the embedding had a custom name.** A run
  whose embedding was named, say, `UMAP_Demo` writes `UMAP_Demo1..3`, which the viewer's
  name-matching could not parse (it reads `UMAP1`, `UMAP 2` and the like), so it fell back
  to the first three measurements -- morphology columns -- after a read that takes minutes.
  The run now records the prefix it wrote and hands those names to the view, whatever they
  are called. An axis choice you make yourself still wins.
- **The 3D View remembered guesses as though you had chosen them.** The remembered
  per-project axes were saved on every render, including an auto-detected or fallback pick,
  and that remembered guess then outranked auto-detection next time. Only the axis dialog
  remembers now, and only when you tick the box.
- **The 3D View starts reading when the results window opens**, about five seconds in,
  instead of waiting for the first click on the tab. Nothing was happening before that
  click, so the whole read landed on the user as dead time.
- **Project-scope 3D reads no longer leak an image reader per image**, and run concurrently
  rather than one image after another.
- **The 3D View rotates all the way round.** Vertical rotation stopped just short of the
  pole; it now carries on through, as horizontal rotation already did.

## [0.12.0] -- 2026-09-09 -- see a sub-cluster next to the clusters it came from

### Added

- **Analyze current cell classifications.** *Extensions > QP-CAT > Results & populations >
  Analyze current cell classifications...* computes the full analysis -- heatmap, marker
  rankings, composition, embedding -- over the classes the cells already carry, whatever
  produced them. This is how a sub-cluster is seen **alongside the clusters it came from**: a
  sub-cluster result contains only the sub-clustered population, so it can never show
  `Cluster 0` and `Cluster 2` next to `Cluster 1.0 ... N` -- those cells were not in the
  extraction. The combined labelling lives on the objects, and this reads it. Also works over
  phenotyping output, hand-edited classes and imported classifiers. **It writes nothing**: no
  classification is created, changed or removed, which is the point -- it reads classes QP-CAT
  did not create.

- **Split a merged cluster back apart.** *Modify cell populations* -> select a merged
  cluster -> **Split...** lists the clusters it was made from and separates out the ones
  you choose: all of them to undo the merge, or some to take those out and leave the rest
  merged. A merge only ever mapped several clusters to one name -- the labels underneath
  were never rewritten -- so this needs no re-run and recovers nothing; it just stops the
  merge from being a one-way door. Works on a staged merge and on one applied in an earlier
  session. Requested by @mikemcka (#18).

- **Sub-cluster results now record their parent run**, not just the parent class in a free-text
  scope label. `derivedFrom` points at the saved result whose cluster was split and the class is
  stored as its own field, so the chain is navigable and **Step back** works on a sub-cluster --
  re-applying the parent restores `Cluster 1` over `Cluster 1.0 ... N`.
- **`RUN_INFO.txt` for a sub-cluster carries a runnable Groovy script.** The generic "reproduce
  this run" steps were a false promise there: loading the config and re-running would re-cluster
  everything, not the one class. The record now names the parent result and class and emits a
  script that calls the sub-cluster entry point directly, loading the config sidecar so it cannot
  drift from what ran. Sub-clustering is not expressible in the YAML batch, so this is the
  headless route.
- **A rename/merge/split copy gets a record too.** Previously only auto-saved runs got sidecars,
  so an edit landed on disk with none and the only way to see what it did was to diff two JSON
  files. The copy now inherits the parent's `_config.json` (the labels are unchanged, so it still
  describes them) and gets a `_RUN_INFO.txt` listing every name that changed, the names now
  covering more than one cluster, and how to undo it.

- **Sub-clustering now defaults to All project images.** It used the shared scope picker but
  inherited its "current image" default, so the common case silently produced per-image
  sub-labels: each image gets its own `.0` from its own cells, sharing a name without being the
  same population. The pooled run was always available; it just was not what you got by default.
  Counting the parent class for the confirmation prompt opens every image in scope, so that now
  runs off the UI thread with the status row live rather than freezing the dialog on the Run
  click.

- **Step back is live after a merge or rename.** Applying an edit refreshed the saved-result
  list but never selected the copy it had just written, so the dialog stayed pointed at the
  PARENT -- whose own Step back is correctly disabled, because a parent has no parent. The edit
  looked un-undoable the moment it was made. The chooser now retargets the copy, as the
  "Put this version on the cells" path already did.
- **The Cluster Explainer showed the same warning twice**, once in the panel's banner and once
  in the tab's guide bar. The banner keeps the warning; the guide bar keeps only what it
  uniquely says.
- **"Choose images manually" is hidden rather than greyed out** when a saved result exists. The
  two paths are mutually exclusive by construction -- the manual one unlocks solely when there
  is no saved result -- so the dialog was spending about a quarter of its height on a control
  that could never be clicked, and a radio pair with one dead option reads as a choice the user
  is failing to understand rather than an absent alternative.

- **`tools/qpcat_check_dlls.py`**, for Windows setup failures of the form
  `DLL load failed while importing <module>: %1 is not a valid Win32 application`. Windows
  raises that when a binary in the load chain is not a valid 64-bit PE, and names the module
  you imported rather than the file that is actually broken -- so checking the `.pyd` reports
  it healthy while a DLL it depends on is the corrupt one. The script scans every binary in
  the environment and names the empty, truncated or wrong-architecture file. Setup docs now
  also say to clear the pixi/rattler package cache, not just `.pixi`: the environment is
  rebuilt from cached downloads, so deleting the environment alone re-extracts the same
  corrupt bytes.

- **Modify Clusters opened from a Results window now lists only that result and its versions**
  -- what it derives from and what derives from it -- instead of every saved result in the
  project with the right one merely pre-selected. Applying an edit writes a copy of whichever
  result is selected *and* relabels detections across the images that result covers, so a
  stray click on an unrelated run was a data change rather than a wrong view, with nothing on
  screen to say the target had moved. Opened from the menu, with no result in mind, the full
  list is still shown.

**Bug reporter: optional contact fields, and an honest note about anonymity**
- Reports are filed by a shared reporting service, not from your GitHub account, so GitHub has
  nobody to notify -- you would never see a reply unless you went back and commented yourself.
  The dialog now says this at the top, before you write anything.
- Two optional contact fields let you stay in the loop: a **GitHub username** (mentioned on the
  issue, which does notify you) and an **image.sc forum username** (linked to your profile).
  "alice", "@alice" and a pasted profile URL are all accepted; leave both blank to stay anonymous.
  Both appear publicly in the issue.
- New **"Open the issue in my browser after submitting"** checkbox, on by default.

### Fixed

- **Lineage set on a result now survives being saved.** `SavedClusteringResult.fromResult`
  copied every other field and silently dropped `derivedFrom` / `derivedOp`, so a run that
  recorded where it came from showed that in the live results window and then reopened from
  disk with no lineage at all -- and with **Step back** disabled, since that button keys off
  `isDerived()`. Affected "Analyze current classifications" and any re-save of a derived
  result.
- **An edit is recorded as what it was.** A rename/merge copy hardcoded its lineage as
  `"rename/merge"`, which cannot describe a split. The op is now derived from what actually
  changed -- `rename`, `merge`, `split`, or a slash-joined combination when one Apply did
  several -- so a chain of edits can be read back.
- **Sub-clustering: cluster within a cluster.** *Manage Clusters* -> select one cluster ->
  **Sub-cluster...** re-clusters only that population into `<name>.0`, `<name>.1`, ...
  Cluster on lineage markers first, then split one lineage on its functional markers,
  without raising the resolution globally and over-splitting everything else. Works on the
  current image or pooled across project images (one run, so `.0` means the same thing in
  every image), and the result is auto-saved like any other -- it opens the full results
  window and its sub-clusters can be renamed or merged in turn. Contributed by @mikemcka;
  the engine existed and `BEST_PRACTICES.md` already recommended the feature, but nothing
  in the UI could invoke it.
- **"Save plot..." in the results window** exports whichever tab is on top as a PNG,
  exactly as displayed. The Heatmap, Marker Fingerprints, Embedding and 3D View tabs are
  drawn live and previously had no export at all, so the results folder held figures from
  some tabs and not others. Resolution follows the **Plot DPI** preference, so these match
  the figures QP-CAT writes itself rather than being screenshots. Contributed by @mikemcka.
- **"Reduce features with PCA before clustering"** in the Run Clustering dialog, for panels
  with many marker x compartment combinations (2 markers across 34 compartments is 442
  features). Reduces to principal components before embedding and clustering -- the standard
  scanpy flow -- which is both faster and less noisy. Only engages when there are more
  features than the **PCA Precursor Components** preference (default 50), so ordinary panels
  are untouched; BANKSY is exempt because it runs its own PCA. Marker rankings, the heatmap
  and the cluster means still use your original measurements, so cluster identities stay
  interpretable. Contributed by @mikemcka.
  - **Off by default, and chosen per run before it starts.** It is fully repeatable -- the
    same cells, settings and seed give the same clusters every time -- but the result differs
    from the same run with it off, so two runs differing only in this setting are not
    comparable. That is a decision to make deliberately, not one to inherit from an upgrade.
    Every run records whether it ran, in the operation log, the Workflow tab entry and
    `RUN_INFO.txt`, and a config saved before the option existed loads with it off so those
    runs still reproduce exactly.
- **`PCA Precursor Components`** and **`Plot Feature Limit`** preferences
  (*Edit > Preferences > QP-CAT: Clustering*), so neither the component count nor the
  point at which plots switch to a feature subset is a constant only the source reveals.

- **The Python environment location is configurable**
  ([#15](https://github.com/uw-loci/qupath-extension-cell-analysis-tools/issues/15)).
  **Edit > Preferences > QP-CAT: Python environment > Environment location**. Appose
  defaults to `~/.local/share/appose`, which on HPC and managed desktops sits under a
  home-directory quota, so a multi-gigabyte install dies with `Quota exceeded (os error
  122)` and the extension cannot be used at all. Reported by @mikemcka while deploying on
  a cluster. Changing it builds a NEW environment and leaves the old one alone; QP-CAT
  offers to remove the old one only **after** the new one is built and verified, and only
  by asking -- never automatically, since the old environment is the only working one
  until the new one is proven and the directory may not be ours to delete.
- **CPU and GPU environment variants**, selected in the same preference group. These
  cannot be one environment: a lockfile pins exact package builds, a CPU build of PyTorch
  cannot use a GPU, and pixi validates the `__cuda` virtual package on EVERY install --
  so a CUDA-pinned environment does not merely run slowly on a machine without an NVIDIA
  GPU, **it refuses to start**. CPU is the default because it works everywhere. New
  [Setup guide section on CPU vs GPU](documentation/setup.md#cpu-or-gpu) says plainly
  what is accelerated: today, only the autoencoder. If your work is clustering and spatial
  statistics, stay on CPU -- the GPU variant costs a several-GB download and buys nothing.

### Changed

- **The dot plot, matrix plot and stacked violin no longer draw one column per feature on
  wide panels.** Above the `Plot Feature Limit` (default 40) they show the most
  cluster-discriminative features, an even share per cluster so no population is left out.
  This was the dominant cost of the plotting step on large panels -- the stacked violin fits
  a curve per feature *per cluster*. **The figure states how many of how many it is
  showing**, so an exported PNG is never mistaken for the full panel. The heatmap and the
  marker ranking table still cover every feature.
- **The cluster embedding scatter is rasterized**, so writing it no longer scales with cell
  count (matching the spatial scatter). Axes, labels and legend stay vector.

- **`spatialdata` and `zarr` are pinned** (`>=0.4`, `>=2.18,<3`). A fresh re-solve drifts
  to zarr 3, which removed `zarr.storage.BaseStore` -- imported at load time by
  `multiscale_spatial_image` (squidpy -> spatialdata), so `import squidpy` dies. Diagnosed
  by @mikemcka; the same class of failure as the squidpy 1.6.6 -> 1.5.0 downgrade a loose
  floor allowed here previously.

## [0.11.2] -- 2026-08-30 -- read each cluster in the channels that define it

### Fixed

- **"Use per-cluster channels" had no effect on the images.**
  `DirectServerChannelInfo.getName()` appends the channel index -- it returns
  `3_SYTOX (C3)` where the server metadata says `3_SYTOX` -- so the channel match never
  succeeded, and the crops silently fell back to the viewer's channels. The fallback
  ("nothing matched, so use the viewer rather than render black") turned a hard failure
  into a no-op, which is why the control looked wired up and did nothing. Matches on
  `getOriginalChannelName()` now.
- **The "Channels:" count was greyed out and changing it redrew nothing.** It was gated on
  the legend checkbox rather than on per-cluster channels.
- **Greyed-out channel controls explained nothing, and could not recover.** Both causes now
  say which applies and what to do, and the channel list is re-read on every rebuild --
  opening an image *after* the results window previously left every channel control dead
  until the window was closed and reopened.

### Changed

- **"Show channels from Marker Rankings" is gone**, and the feature is renamed **"Show each
  cluster's top channels"**. The old checkbox only moved the legend, which read as a broken
  image control; the legend is not optional when each cluster is drawn in different
  channels, because it is the only way to read them.
- **A `(none)` fixed-channel option**, so a cluster can be drawn in its ranked markers
  alone. It is also the default when no nuclear-looking channel is present, instead of an
  empty combo.
- **Nuclear-channel defaults widened** to DAPI, Hoechst, SYTOX, DRAQ5, TO-PRO, PI, Nucleus,
  Nuclear and DNA, matched as substrings -- the previous list missed real panel names like
  `3_SYTOX`.
- **The spatial-statistics estimate prompt no longer stalls an unattended run.** It fires
  before any clustering is submitted and blocked indefinitely, so a run left waiting
  computed nothing and saved nothing. It now counts down 60 s and **proceeds** on timeout
  (never cancels -- someone who walks away wanted the run to happen), and does not appear
  at all when the estimate is under two minutes. Cancel stays available throughout.

### Removed

- **`timm` and `huggingface-hub` are out of the bundled Python environment.** They existed
  only for foundation-model feature extraction, deleted in the previous release entry, so
  every user was installing two packages for code that is gone.

### Changed

- **Three dependency pins tightened, because regenerating the lock exposed that they were
  too loose to be safe.** A routine regeneration -- whose only intent was dropping the two
  packages above -- resolved **squidpy BACKWARDS from 1.6.6 to 1.5.0**. `spatial_stats.py`
  reads Ripley's L from `uns[...]["L_stat"]`, which is the 1.6.6 shape; on older squidpy that
  read returns an EMPTY payload while logging success, which is exactly the bug fixed in
  0.9.x. The floor is now `>=1.6.6`. The same regeneration moved **anthropic 0.107 -> 1.2**,
  a major bump the LLM explainer has never been tested against; held at `<1`, to be lifted
  deliberately with a test rather than as a side effect. **pybanksy** is now `>=1.3.4,<1.4`
  as a standing TODO had specified for the next regeneration: `run_clustering.py` drives its
  low-level API, which is not stable across minor releases.
- Remaining environment drift from the same regeneration, none of it requested but all of it
  forward: pytorch 2.11 -> 2.13, torchvision 0.26 -> 0.28, numba 0.65 -> 0.67, matplotlib
  3.10 -> 3.11, pandas/pillow/python patch bumps, pybanksy 1.3.4 -> 1.3.5. squidpy, scanpy,
  anndata, numpy, requests and setuptools (still capped below 81) are unchanged. **The
  pybanksy contract tests cannot verify 1.3.5 here** -- they need the Appose env and skip
  without it -- so BANKSY is owed a rig smoke test before release.

### Added

- **Representative cells can be rendered in each cluster's own marker channels**
  ([#16](https://github.com/uw-loci/qupath-extension-cell-analysis-tools/issues/16)). Crops
  previously used whatever channels the viewer happened to be showing, which in a highly
  multiplexed panel is rarely the ones that define a cluster -- and the existing "Show channels
  from Marker Rankings" legend could therefore NAME channels the crop was not actually drawn in.
  **Use per-cluster channels** renders each cluster in its own top-ranked marker channels plus a
  **Fixed channel** shown everywhere (normally the nuclear stain; defaults to the first channel
  matching DAPI / Hoechst / Nucleus). The fixed channel does not consume one of the "Channels:"
  slots. Because this makes the montages non-comparable, the panel carries an all-caps warning
  while it is on and **Save montages** writes a `WARNING.txt` beside the PNGs, citing the
  community checklists for publishing images (Schmied et al., Nat Methods 21, 170-181, 2024).
  The gallery's control bar became a wrapping FlowPane in the process: it wants 1,479 px and the
  results window opens at 850, so as an HBox the checkbox labels would have ellipsized.

### Removed

- **Foundation-model feature extraction is deleted, not just unwired.** The
  "Extract Foundation Model Features..." command (embeddings from pathology vision models
  stored as `FM_*` measurements, for clustering cells by appearance rather than marker
  expression) was taken off the menu in v0.7.0 and has now been removed outright:
  `FeatureExtractionDialog`, `runFeatureExtraction`, `readTilesAroundCentroids`,
  `extract_features.py`, the `FOUNDATION_MODELS` registry, and the two `qpcat.fm.*`
  preferences. The decisive reason is not disuse -- it is that **the Java half was never
  run end to end by anyone**, as `HOW_TO_GUIDE` section 8 already recorded. It was an
  unvalidated path, not a working feature set aside, so section 8 no longer offers it for
  revival. The autoencoder is unaffected: it has its own tile preferences and its own
  `torch` use, and `detect_device()` stays in `model_utils.py`.

### Fixed

- **Python bytecode caches were shipping inside the jar.** Running the Python test suite
  leaves a `__pycache__` beside the shipped scripts, and `processResources` packaged it:
  19 `.pyc` files in every release jar, including bytecode for scripts that had since been
  deleted. The directory is gitignored, so this was invisible in a diff and visible only
  in the jar. Now excluded.

- **Two QP-CAT analyses run at once could silently corrupt each other's plots.**
  Appose runs one Python thread per task inside ONE interpreter and the service is a
  singleton, so starting a second workflow from another dialog executed it concurrently
  in the same process. Four of the shipped scripts (`run_clustering`,
  `cellular_neighborhoods`, `spatial_stats`, `regenerate_plots`) drive matplotlib through
  pyplot's GLOBAL current-figure state and three of them call `plt.close("all")` -- so a
  concurrent run closed the other's figures, or wrote the other's figure under its own
  filename. No error was raised, which means the first sign of it was a plot that did not
  match its result. Task execution is now serialized on a fair, reentrant lock, with a log
  line when a run has to queue so the wait is not mistaken for a hang. Serializing rather
  than locking pyplot specifically also covers any other shared-global hazard in these
  scripts, not only the one we found.
- **Shared-memory (`/dev/shm`) leaks when applying autoencoder results.** Every Appose
  `NDArray` owns a shared-memory segment that must be closed. Two were never closed on any
  path -- the hybrid-mode training measurement buffer (`nCells * nMeasurements * 8` bytes,
  leaked on every successful run) and the post-hoc neighbourhood-enrichment matrix -- and
  nine more were closed only on the success path, so they leaked whenever a run was already
  failing. All 28 close sites are now covered by `finally` or try-with-resources. The
  clustering path was already correct; this was confined to the autoencoder and post-hoc
  spatial paths.
- **A broken pybanksy passed startup verification and only failed when you picked BANKSY.**
  `init_services.py` imported banksy as a hard requirement, but the Java-side verification
  task never probed it, so an environment whose pybanksy was unusable still verified as
  healthy. Worse, because that import sat ahead of the harmonypy probe in the same `try`,
  a banksy failure also left `HARMONYPY_AVAILABLE` false -- reporting Harmony as missing
  when the real casualty was banksy -- and took the whole init into an `init_error` that
  nothing on the Java side reads. banksy is now probed like harmonypy, through the four
  entry points the call sites actually import (including `banksy_utils.umap_pca`, which
  ships as a separate distribution and a top-level `import banksy` would never touch). The
  result is exported as a capability flag, logged at init, and surfaced in the Clustering
  dialog: choosing BANKSY without a usable pybanksy now blocks Run with an explanation
  instead of failing mid-run.
- **Tile extraction for the autoencoder could overflow its own array length.**
  `readTilesAroundCentroids` sized its buffer with all-int arithmetic
  (`nCells * tileSize * tileSize * 3`), which wraps at 14,267 cells for the default 224 px
  tile -- allocating a short array and then indexing it with a negative offset. The path is
  currently unreachable (the dialog has been unwired since v0.7.0), so this is a trap
  removed rather than a bug observed; it now fails with the same explicit `long` guard and
  actionable message its sibling `readMultiChannelTilesAroundCentroids` already used.

### Changed

- **Corrected the `--frozen` comments in `ApposeClusteringService`.** Three places claimed
  the environment is built with `--frozen`. It is not, and deliberately so: Appose injects
  builder flags as global pixi args (`pixi --frozen install ...`), which pixi rejects. The
  reproducibility guarantee is real but comes from a different mechanism -- staging the
  bundled manifest together with the lock generated from it, leaving pixi nothing to
  re-resolve -- which the comments now describe, including the condition that keeps it
  true.

## [0.11.0] -- 2026-08-22 -- trustworthy results for TMA cores and subregions

### Fixed

- **The Independent areas class picker always read "Any class", whatever you ticked.**
  Introduced the same day as the picker's other fixes: setting a fixed ControlsFX
  `title` masks the selection permanently, because `CheckComboBoxSkin.getTextString()`
  returns the title whenever it is non-null. It now shows "Any class" only while nothing
  is ticked, and the ticked classes otherwise. The row numbers also get a left inset so
  they are not flush against the pane border.

- **A clustering run that finds nothing now says so.** HDBSCAN on a 304,083-cell TMA
  returned ONE real population (77.9% of cells), a 15-cell cluster and 22.1% noise --
  and reported it as "3 clusters over 304083 cells", because the noise group was counted
  as a cluster. Every plot rendered; the only clue was the viewer showing one colour.
  Three changes: `run_clustering.cluster_quality_warnings` inspects the label array and
  flags a single cluster, a cluster holding >= 80% of the clustered cells, clusters
  below 0.1% of the cohort, and >= 10% noise -- with algorithm-specific advice; those
  warnings appear as a banner at the top of the results window, in the log, and in
  `*_RUN_INFO.txt`. Noise is no longer counted or named as a cluster anywhere: the
  window title, `RUN_INFO`, the saved-result summary and `n_clusters_present` in
  `*_areas_summary.csv` all report clusters only, the CSV column is `Noise` rather than
  `Cluster -1`, and the `clusterStats` noise row is labeled "Noise (unclustered)" in the
  heatmap instead of naming a "Cluster 2" that matches no cell in the viewer. The row
  itself is kept -- its marker profile is worth reading. One residue: the static scanpy
  PNGs (dotplot, matrix plot, stacked violin, PAGA) still label the noise group by its
  numeric index, because renaming the AnnData category would change the
  `marker_rankings` JSON keys the Java panels look up by cluster id.
- **Latent log floods at every per-object classification site.** A monorepo-wide sweep
  (`tools/qupath_api_nags.py`, new) found 6 `setPathClass` call sites across all 20
  extension repos, 5 of them inside a loop and all in QP-CAT. Three could pass the NULL
  class: `PathClass.fromString(null)` returns the NULL-class SINGLETON rather than null,
  so a single null cluster / gate / phenotype name is worth one WARN per cell --
  `GateApplier` builds its class from a user-supplied gate name. All five now route
  through `ResultApplier.setClassification`, one choke point that clears rather than
  warns. (A BLANK name is safe by contrast: `fromString` throws on it. Both facts are
  pinned in `SafeClassificationTest` so a QuPath release that changes either turns a test
  red instead of a user's log into 300,000 lines.)
- **Log flood when applying cluster labels.** Noise cells were classified with
  `setPathClass(PathClass.getNullClass())`, which draws a QuPath deprecation WARN per
  object: 67,228 lines on the run above, burying every real message. Now
  `resetPathClass()`. Same fix in "Manage Clusters" when merging a cluster to
  Unclassified.
- **HDBSCAN guidance overstated the cause.** A degenerate HDBSCAN result says nothing
  about the measurement set, and the first draft of this advice implied it did. Measured
  on the run above: KMeans over the IDENTICAL 12-measurement matrix separated the TMA
  cores 91-99% cleanly, and HDBSCAN's discarded noise was spread evenly across all four
  KMeans clusters (27/25/24/23%) -- every population's sparse fringe, not a set of
  outliers. So the populations were separable; there was simply no density valley between
  them for HDBSCAN to cut on. The advice now says change the algorithm first, names
  evenly-distributed noise as the tell, and no longer implies more measurements are the
  fix.
- **HDBSCAN guidance was wrong about what QP-CAT does with noise.** The dialog and
  BEST_PRACTICES said low-density cells "are kept and labeled, not discarded"; they are
  in fact left Unclassified and excluded from the composition charts. Both now say that,
  and both now name the failure mode that actually bites: HDBSCAN needs a gap in density,
  and cell morphometry usually has none, so on morphology-only measurement sets it
  returns one cluster plus noise whatever `min_cluster_size` is set to.

### Changed

- **Build moved to Gradle 9.2.1** (from 8.12), matching the seven monorepo repos already
  there. QP-CAT no longer needs a pinned JDK to build: 317 tests pass identically on
  JDK 21 and JDK 25. Two changes were needed and neither is optional --
  `com.gradleup.shadow` 9.6.1 (8.3.5's Groovy relocation remapper dies under Gradle 9,
  and QP-CAT is the only repo here that relocates a dependency), and an explicit
  `junit-platform-launcher` test runtime dependency (Gradle 9 stopped supplying it). The
  shaded jar is unchanged: same 9,335 entries as the 8.12-built release jar, minus a
  stray `META-INF/versions/9/module-info.class` shadow 9 drops.

### Added

- **`anypos` / `anyneg` phenotyping conditions.** All markers marked `anypos` in a rule
  form ONE group of which at least one must be positive, ANDed with the row's other
  conditions -- so "Macrophage = CD68 **or** CD163 **or** CD206" is a single rule instead
  of three rules sharing a name. Available in the rules table and headless as
  `rules[].any_markers`; a rule may supply `any_markers` instead of `require_markers`.
  Deliberately a Boolean operator, not SCIMAP's averaged score: a rule stays readable as
  one statement, and "it met these conditions" stays the answer to why a cell got its
  label. Rationale, and what we chose NOT to borrow, in
  `claude-reports/design/2026-08-20_phenotyping-expressiveness.md`.

- **The phenotyping rule cells explain themselves, including against SCIMAP.** Hovering
  a `pos` / `neg` / `ignore` dropdown now states the semantics, and warns about the one
  that silently differs: **QP-CAT's `pos` is SCIMAP's `allpos`.** SCIMAP averages the
  listed `pos` markers into a score, so a cell can be labelled while failing one of them
  (it flags those `likely-<type>`); QP-CAT requires every listed marker to clear its gate.
  Rules copied across without that change give different counts, and QP-CAT's will be
  stricter.

### Fixed

- **Phenotype counts under-reported when two rules shared a cell type.** Writing the
  same name on two rows is how an OR is expressed today ("Macrophage = CD68 pos" on one
  row, "= CD163 pos" on the next), and both rows classify correctly to the same
  PathClass. But the summary was built as `counts[name] = c` keyed on the rule INDEX,
  so the second row's count replaced the first's instead of adding to it. The
  classification was right while the reported number was low -- the worse way round,
  because nothing looks wrong. `n_phenotypes` likewise counted rule indices, so two
  rules named `Macrophage` reported as two phenotypes.


## [0.10.0] -- 2026-08-19 -- independent areas: no spatial graph across separate tissue

### Added

- **Composition by area and Composition by class tabs.** The clustering Results
  window gains two new composition tabs alongside the existing "by image" and "by
  annotation" views:
  - **Composition by area**: one row per independent area (TMA core, tissue section,
    image) -- the core-to-core comparison showing how cluster makeup varies across
    physically separate regions. Appears when a run resolves 2-200 areas; above that
    the numbers are written to `<result>_areas_summary.csv` instead.
  - **Composition by class**: clusters grouped by annotation **class** (Tumor,
    Stroma, ...) pooled across every image and area -- the way to read apart
    compartments that share a spatial graph. Appears whenever at least two classes
    are present. Keyed on class, never annotation name, so the table stays readable
    however many named regions there are.

  These complement the independent areas feature: areas decide which cells may
  share a spatial graph; class decides how the results are compared.

- **Independent areas.** An *area* is a piece of tissue physically separate from
  every other piece: a TMA core, one of several sections on a slide, an image. No
  spatial graph is now ever built across two areas. Configure them in the
  **Independent areas** block of the Clustering dialog's *Spatial statistics*
  section, or in the Cellular Neighborhoods dialog; a live preview reports the
  resolved area count and any unassigned cells before the run starts. A dearrayed
  TMA defaults to one area per core. Also available headless as
  `clustering.area_levels` in the batch YAML.

  Areas are keyed on the annotation **object**, not its class -- three sections on
  one slide commonly share a single `Tissue` class, and grouping by class would
  merge them back together. Levels read outermost-first, and everything below the
  deepest level stays together: with `Images > TMA cores`, Tumor and Stroma inside
  a core still share a graph, so the interface between them is preserved.

- **Per-area output.** `<name>_areas_summary.csv` (wide: one row per area with columns
  for area name, area type, cell count, cluster count, then cluster fraction and count
  per column) and `<name>_areas_statistics.csv` (long: one row per area / statistic / key)
  are written next to the saved result. Area types are named from the deepest resolution
  level ("Image", "TMA Core", "Annotation-<class>") so a name alone is not
  self-describing once a project mixes cores and annotations. Cluster-level measurements
  stay global and are reported once -- a cluster's marker profile is a property of the
  cluster, not of an area.

- **TMA cores flagged missing are excluded from areas.** A dearrayed grid is
  rectangular, so a slide with a ragged edge carries cores holding no tissue; the
  dearrayer flags those, and a user can flag more by hand on a folded or torn core.
  Those cores are no longer areas and produce no row in `<name>_areas_summary.csv`
  or `<name>_areas_statistics.csv` -- one blank row per core, per statistic, is
  what turns a 55-core spreadsheet into one that has to be filtered before it can
  be read. Detections inside a missing core are still analysed (labels map back by
  position, so cells are never dropped) but fall into the image's `unassigned`
  area. The dialog preview, the run log and the run record all state how many
  cores were skipped, so a mis-dearrayed slide is visible rather than silent.

- **Harmony batch key.** Choose whether Harmony corrects over images (the default
  and previous behaviour) or over independent areas, so a TMA inside a *single*
  image can be corrected core by core. Batch correction is no longer restricted to
  the "All project images" scope.

- **Confirm before replacing classifications.** When running **Find cell populations
  (clustering)...**, if detections already have classifications, a confirmation dialog
  appears. For the current image it counts them and lists the classes being replaced; for a project scope it states the consequence without a count.
  Cluster labels are written as classifications, so any prior label (from phenotyping,
  a previous clustering run, or hand-drawn classification) will be overwritten. The
  dialog lets you confirm or cancel before proceeding.

### Fixed

- **Bug reporter leaked usernames on Windows in some path forms.** Before a report
  is submitted, `scrubPaths()` replaces the user's home directory with `~`. It
  matched the home path as a literal, which is only the single-backslash filesystem
  form (`C:\Users\alice`). The same path reaches a log in other forms that the
  literal never matched: doubled backslashes, which is what `repr()` produces for
  any list or dict a Python log line formats (`C:\\Users\\alice`), and forward
  slashes, from URIs and normalized paths (`file:/C:/Users/alice`) -- and QuPath
  logs image and project URIs constantly, so this was live on the QuPath log that
  every report can attach. A submitted report therefore showed the username in
  clear on some lines while redacting it correctly on the lines around it.
  Scrubbing now splits the home directory on the native separator and rejoins it
  with a pattern admitting one or two characters of either slash, so every form is
  caught (case-insensitive matching was already in place and is retained). Tested
  per form, plus a mixed log asserting the username survives nowhere in it, and
  that non-home paths -- lab shares, install directories -- are left intact, since
  those carry no user identity and are usually the most diagnostic part of a
  report. Invariants INV-3 and INV-4 in
  `claude-reports/design/2026-08-19_bug-reporter-architecture.md`.

- **The guide's own cross-references had rotted, and a shipped feature had no
  section at all.** The contents page still called chapter 10 "(Beta)" after the
  heading became "[Experimental]" -- not the same claim, since "Experimental" here
  means the path has never been run end-to-end. A "report them" link pointed at a
  "Reporting a bug" section that had never been written, even though **Report a Bug...**
  has been in the menu since 0.9.x. That chapter now exists (chapter 30), documenting
  exactly what each attachment sends and, more importantly, what is NOT redacted. The
  doc-link test covers in-document cross-references as well as in-app links.

- **Two in-app "Documentation" links pointed at sections that do not exist.** Both
  Cellular Neighborhoods links used `#22-cellular-neighborhoods` while the heading's
  anchor is `#22-finding-cellular-neighborhoods-spatial-niches`. A dead anchor does
  not fail or log -- GitHub just serves the top of a 2,200-line page -- so a new test
  now checks every in-app documentation link against the shipped guide.

- **The KMeans note recommended methods QP-CAT does not provide.** It said to choose
  k with "elbow/silhouette/gap methods" next to a dialog whose only KMeans control is
  `n_clusters`. The tooltip and BEST_PRACTICES now say plainly that QP-CAT does not
  compute those statistics and what to do instead. (Providing them is tracked in
  `claude-reports/TODO_LIST.md`.)

- **The post-hoc spatial dialog explained none of its statistics.** The clustering
  dialog has a tooltip for every statistic and graph constructor; the dialog offering
  the same six statistics had none. The wording now lives in one shared place, used by
  both, so they cannot drift into describing the same statistic differently.

- **"Select 'Mean' only" selected nothing, and Quick Cluster refused to start.**
  Both matched the literal string `Mean`, but QuPath's own cell measurements are
  lower case (`Nucleus: DAPI mean`) -- so on a standard project the button checked
  nothing and Quick Cluster reported "No 'Mean' measurements found" on data made
  almost entirely of them. Both now use one case-insensitive predicate, matching the
  measurement filter box, which was already case-insensitive. Quick Cluster's warning
  also now says how many measurements it did find and what to do instead. An unused
  `filterMeasurementsBySuffix` helper carrying the same latent bug was removed.

- **Post-hoc spatial statistics called an area a "window" and a "region".** Three
  words for one concept, across the dialog, the summary table, the persisted metadata
  and the docs -- and its long CSV's first column was `region` while clustering wrote
  `area`, so the two files could not be concatenated as intended. Everything
  user-facing now says **area**; `window` is reserved for the per-cell neighborhood
  window in Cellular Neighborhoods, which is a genuinely different thing. The
  "Analysis regions" dropdown is now labelled "If no areas are configured:" and is
  disabled while any area level is set, since areas already took precedence over it
  silently.

- **Cellular Neighborhoods wrote `image` as the first CSV column even when the rows
  were areas.** `cn_per_sample_proportions.csv` hardcoded the header while the payload
  already carried `sample_kind`; a per-core run produced a table whose column said
  `image` and whose values were `A-1`, `A-2`. The header now follows the data.

- **QP-CAT's own "no region" label was indistinguishable from a user's class.**
  The area label for cells matching no region was the bare word `unassigned`, which
  sat in the same column as real annotation classes -- next to a pixel classifier's
  `Unclassified` output the only difference was a capital letter. It is now
  `(unassigned)`, parenthesised so it reads as ours, and both the Composition by area
  and Composition by class tabs now say what it means: cells inside no region at the
  chosen level, typically inside a TMA core but in a gap the region-detection step
  left unannotated. (Composition by class shows the same cells as `(none)`.)

- **Area labels read `image | A-1 | ...` instead of naming the image.** A
  current-image run carries no project entry, and the image-name helper fell
  straight through to the literal string `"image"` -- so every area label, every
  pie-chart caption and every CSV row was prefixed with it. It now asks the open
  image for its own name. Separately, the image token is dropped from the label
  when the run covers only one image: it is still the outermost level and still
  part of the area's identity, but repeating one constant token across 39 rows
  costs a third of the label and distinguishes nothing.

- **The Independent areas control was effectively hidden in the clustering dialog,
  and its annotation-class picker could never populate.** Two separate problems with
  the same symptom -- no way to choose which annotation classes mark an area:
  - The control lived inside the *Spatial statistics* pane, which opens collapsed. It
    governs BANKSY, spatial smoothing and the Harmony batch key as well, so naming its
    home after one of the things it affects buried it. It is now its own **Independent
    areas** section, expanded automatically when a dearrayed TMA is detected -- the case
    where the default silently changes the result.
  - The class list was read once when a level row was built, and only from the open
    image. Opening the dialog, noticing the regions are not classified yet, classifying
    them and coming back therefore left an empty dropdown forever. The list now refreshes
    whenever the picker is shown or the scope changes, includes the project's class list
    (so a multi-image run can select a class absent from whichever image is open), is
    labelled `classes:`, and says `(none in this image or project)` instead of rendering
    as an empty control.

- **Scope options were unreadable in a single-image project.** The reason an option
  was unavailable ("requires project with multiple images") was appended to the radio
  button's own label. Radio text lays out on one line, so at the clustering dialog's
  550px content width JavaFX ellipsized every label to `...` -- the options became
  unreadable in order to explain one of them. The reason now lives on its own wrapped
  hint line and in a tooltip, and the row wraps instead of squeezing. Affects every
  dialog with a scope control: clustering, phenotyping, cellular neighborhoods,
  post-hoc spatial statistics, cluster management, plot and gate.

- **"Select All" in the measurement picker was very slow.** Each row toggled fired the
  selection callback, and that callback runs the pre-flight: it counts every detection
  in the image and re-probes system RAM. Selecting all of a 60-marker panel therefore
  ran 60 full pre-flights. Bulk operations (Select All / Select None / Select 'Mean',
  and restoring a saved selection) now fire one event at the end, and the RAM figure is
  measured once per session instead of once per edit -- it is a property of the machine,
  and on Windows the last-resort probe spawns a `wmic` process. Restoring a saved
  configuration now also refreshes the pre-flight, which it previously never did.

- **The Cellular Neighborhoods dialog carried its own copy of the scope control.**
  It now uses the shared `ScopeSection` like every other dialog, so the layout fix
  above only had to be made once. Its run-in-progress disable also no longer decides
  which options to re-enable by string-matching the radio button's label text.

- **Areas were resolved from parent links, which cannot be trusted.** Membership was
  found by walking each cell's `getParent()` chain. On a project where cell detection
  ran before dearraying -- or whose hierarchy the user has edited since -- every cell
  is parented to the root, so a 12-core TMA resolved to **one** area with every cell
  reported unassigned, on completely well-formed data. Areas and the by-class grouping
  are now matched **geometrically** (the cell's centroid falls inside the region), and
  the same slide resolves to 12 areas. QP-CAT never reparents objects and never calls
  `resolveHierarchy()`; it only reads.

- **Spatial graphs joined physically separate tissue.** Every spatial method --
  BANKSY, spatial feature smoothing, Ripley's L, co-occurrence, Moran's I, Geary's
  C, neighbourhood enrichment -- built one graph over one flat coordinate array.
  Cells in different TMA cores or sections became neighbours whenever their pixel
  coordinates happened to be close. **Across images the failure was total:**
  centroids were concatenated with no offset, so (100,100) in one image was
  coincident with (100,100) in another. Measured on two blobs 1000 units apart, an
  un-partitioned kNN graph built 40 cross-blob edges out of a possible 90.

- **Ripley's L returned empty results and reported success.** On the pinned
  squidpy 1.6.6 the L payload is stored under `L_stat`, not `stats`, so every
  curve came back empty; a zero-padding step then emitted a well-formed result
  while logging "Ripley K/L computed". **Anyone who ran Ripley on this version got
  nothing and was not told.** An empty extraction is now an error. p-values are
  reported as per-cluster curves, since squidpy computes significance per radius
  and collapsing that to one number per cluster would be a summary we invented.

- **BANKSY `k_geom` was capped incorrectly.** BANKSY requests `k_geom * (m + 1)`
  neighbours internally, so the real bound is `2 * k_geom <= n - 1`. A 20-cell run
  with the default `k_geom` raised inside scikit-learn. Now capped correctly, and
  per area.

- **A BANKSY `lambda` of `0` or `1` produced no clusters.** Passed as an integer it
  was silently skipped, surfacing one step later as "BANKSY did not produce cluster
  labels".

- **Cellular Neighborhoods windowed per image.** A cell in the next core counted
  toward a cell's local mixture, and on a single-image TMA the per-sample
  proportions table had one row for the whole slide.

- **Spatial scaling limits over-predicted.** Ripley and co-occurrence run once per
  area, so their cost is set by the largest area, not the cohort. The guard now
  keys on that and no longer refuses runs that comfortably fit.

## [0.9.13] -- 2026-08-05 -- clustering without an image open

### Changed

- **"Find cell populations (clustering)..." no longer requires an open image.**
  It refused to open at all without one, which is backwards: the images decide
  which channels and measurements exist, so choosing them is the *first* step,
  not a precondition. With a project open the dialog now launches and asks.

  - `Scope` disables **Current image** when nothing is open, says so, and starts
    from the widest project scope available. A single-image project resolves to
    that image rather than to nothing.
  - The **measurement list is read from the selected scope**, not from whatever
    image is in the viewer, and re-reads whenever the scope changes. Reading a
    project entry is real disk I/O, so it happens off the UI thread with a
    one-line status above the list; a superseded read is discarded rather than
    landing late over a newer one, and an unchanged scope is not re-read.
  - The scale pre-flight takes its cell count from the same read, so it stays
    accurate with no image open -- and reports nothing at all until that read
    lands, rather than guessing a count.
  - The menu still refuses when there is neither an image nor a project with
    images, and the "no detections" check now applies only when the open image
    is what would actually be used.

### Notes

- Measurement names are a property of the panel, not of an individual slide, so
  the scope read stops at the first selected image that has detections rather
  than opening every one. If none of them have detections, it says so.

## [0.9.12] -- 2026-08-05 -- read the machine's memory properly, and say small numbers properly

### Fixed

- **Memory detection failed inside QuPath even where it worked standalone.**
  0.9.11 stopped the guard blocking against an invented number, but users still
  saw "QP-CAT could not read this machine's total memory" on machines with
  plenty of it. The cause was the `instanceof com.sun.management.OperatingSystemMXBean`
  cast: that interface lives in the `jdk.management` module, and whether it
  resolves depends on the runtime image and on which classloader loaded the
  extension -- neither of which is a property of the machine. Verified here: the
  shipped class returns 19.5 GB from a plain JVM on a box where QuPath reported
  it could not read the memory at all.

  Detection is now layered and no longer depends on that cast:
  1. the management bean read **reflectively** (also trying the pre-JDK-14
     `getTotalPhysicalMemorySize` name), so the object's own method is used
     whether or not the interface resolves;
  2. `/proc/meminfo` on Linux and WSL -- the kernel's own figure, no JDK classes
     involved;
  3. `sysctl hw.memsize` on macOS, `wmic` on Windows;
  4. and only then "unknown", which still never blocks.

- **A 0.43 GB prediction rendered as "needs about 0 GB".** Sizes below 1 GB now
  read in MB, and single-digit GB figures keep one decimal: `440 MB`, `7.8 GB`,
  `47 GB`.

- **Every run on an unreadable machine drew a warning, however small.** A
  13,286-cell Leiden needs about 0.4 GB and was warning about it. On a machine
  whose memory is unknown the guard now stays silent below 4 GB -- a prediction
  smaller than QuPath's own working set cannot be what exhausts a machine, so
  saying so is noise. This is a policy about when to speak, not a claim about
  the machine, and it never blocks.

### Added

- **System Info now reports the detected system memory**, or "not detected
  (scale checks will report, not block)". That state was previously invisible,
  which is why it took a user report to find it.

### Changed

- The Leiden memory model is now backed by measurement across five points
  (50k/100k/200k cells at k=15 and k=50, 2026-08-05) rather than a single
  fitted figure. The prediction was close -- 3.7 GB predicted against 4.2 GB
  measured at 200k/k=50 -- so the coefficient stands; the measurements are
  recorded at the call site. Worth noting the stored kNN graph is only ~21
  bytes/edge; the memory is pynndescent's transient candidate arrays, which is
  why peak scales with `n_neighbors` far more steeply than the final sparse
  matrix would suggest.

## [0.9.11] -- 2026-08-05 -- never block a run against a memory figure we do not have

### Fixed

- **The scale guard blocked runs on machines whose memory it could not read.**
  A user was refused a 429,536-cell Leiden run with "This machine has 8 GB" --
  8 GB being, exactly, the hardcoded number `detectRamGb()` returned when
  detection failed. It is not a coincidence that the message matched the
  fallback: the guard was comparing a real prediction against an invented total
  and disabling the Run button on the result.

  Detection can fail for reasons that have nothing to do with the machine --
  `com.sun.management.OperatingSystemMXBean` is not resolvable on every packaged
  runtime, and the failure was swallowed by a `catch (Throwable)`.

  `ScalingLimits.detectRamGb()` now returns `OptionalDouble`, empty when the
  machine cannot be read, and **there is no fallback value**. On an unreadable
  machine the guard states the predicted requirement, says plainly that it could
  not read the total, and **warns instead of blocking**. The same fix is applied
  to the Python side (`spatial_stats.py`), where `_total_ram_gb()` returned 8.0
  and a spatial analysis was then *skipped* against it -- it now returns `None`
  and never skips on an unknown machine.

### Notes

- **RAM is a physical property of the user's machine, and this code should never
  have had a default for it.** Anything that gates behaviour on a measurement
  must distinguish "measured X" from "could not measure", because those demand
  opposite responses: act on the number, or admit the gap and defer to the user.
  A plausible-looking constant erases that distinction, and it is undetectable
  from the outside -- an 8 GB reading on a 512 GB workstation looks exactly like
  a small machine.
- The honest patterns already in this codebase are the model: `getMicroscopeName()`
  returns `"Unknown"`, `getGPUInfo()` returns `"Unknown (backend unavailable)"`.
  Both say what they do not know rather than inventing an answer.

## [0.9.10] -- 2026-08-04 -- searching for a marker actually finds it, and tooltips wrap

### Fixed

- **"Find marker" reported no matches for a name you could see on screen**
  ([#13](https://github.com/uw-loci/qupath-extension-cell-analysis-tools/issues/13)).
  Typing `Membrane: 18_Ki-67` -- a real field in the result being searched --
  found nothing. So did `18_Ki-67`. Only `Ki-67` or `18 Ki-67` (with a space
  instead of the underscore) worked, neither of which is what anyone types.

  The search reduced the *measurement name* to its marker, stripping compartment
  and statistic words, but matched the *raw query* against that reduction. The
  needle never got the same treatment as the haystack, so two things broke
  independently: a query containing `Membrane:` could never match, and the
  underscore was a separator in the reduction, so `18_Ki-67` missed even with no
  filtered word in the query.

  Matching is now a plain case-insensitive substring test on the whole
  measurement name -- Ctrl-F semantics. Paste a field name off the screen and it
  finds it.

  That reduction existed for the UI originally sketched, where a marker would be
  **picked** from a generated list and compartment words would have been noise in
  it. The feature shipped as free-text search instead, and the same logic then
  fought the user. `MarkerNameTokens` is gone, replaced by `MeasurementSearch`.

  **Deliberate consequence:** searching `Mean` now matches every mean
  measurement, and `Membrane` every membrane one. For a free-text box that is
  correct -- you typed it, and the match count says how many. Search the marker
  alone to get it across all compartments.


- **Long tooltips stretched across the screen instead of wrapping.** A JavaFX
  `Tooltip` lays its text out on one line however long that is, and QP-CAT's
  tooltips are explanatory by design -- they carry the "why", not just the
  "what". The reported case was the **Spatial Smoothing: Use Squidpy Graph**
  preference: 418 characters on a single line.

  Two fixes, because there are two situations:
  - **Tooltips QP-CAT builds** (195 of them, across 26 files) now go through
    `Tooltips.of(...)`, which sets `wrapText` and a 420 px maximum. Soft
    wrapping, so it adapts to the actual font and a short tooltip still sits on
    one line.
  - **Preference descriptions** are rendered by QuPath through ControlsFX's
    `PropertySheet`, so we never see that `Tooltip` instance and cannot set
    `wrapText` on it. All 47 are now hard-wrapped at 72 columns via
    `Tooltips.wrap(...)` -- inserting real newlines is the only lever available,
    and they are honoured regardless of who built the tooltip.

### Notes

- `Tooltips.wrap` breaks on spaces only, so a long unbroken token -- a file path
  or a preference key -- overflows its line rather than being split somewhere
  that makes it wrong to copy.
- Newlines already in the text are preserved, so the tooltips that deliberately
  use a blank line between paragraphs keep it.
- Wrapping is idempotent, so re-wrapping already-wrapped text does not
  accumulate breaks.

## [0.9.9] -- 2026-08-04 -- composition figures export, renamed clusters stay renamed, six-row menu, marker search

Addresses [issue #12](https://github.com/uw-loci/qupath-extension-cell-analysis-tools/issues/12).

The issue asked for three things. Two of them already shipped and are covered in
the docs -- the answer there is discoverability, not a missing feature:

- **Reopening the results window** -- **Extensions > QP-CAT > Results & populations >
  View Past Results...** (that path is new in this release; see the menu change below).
  Every clustering run is auto-saved, so any past run reopens with all its tabs,
  including the composition pies and table.
- **Renaming and merging clusters from the results window** -- the
  **"Rename or merge clusters..."** button in the "Cluster colors:" bar below the
  tabs. Opened from there it pre-selects the result you are viewing, so the
  rename is already scoped to exactly the images that result covers.

The third was a real gap: those pies and tables were the only results view with
no export path except copying the table to the clipboard. That is fixed here.

### Added

- **Cluster composition is now a first-class export**, alongside the dotplot,
  PAGA and the rest. Four new plot kinds in **Export figures (batch)**, in the
  Groovy scripting API and in the YAML batch:
  `composition_pie_image`, `composition_table_image`,
  `composition_pie_annotation`, `composition_table_annotation`.
  The two by-image kinds are on by default; the by-annotation pair is off,
  because it only applies to a result that was clustered on annotation input and
  ticking it by default would manufacture a failure row for everyone else.
- **An "Export figure + table..." button** on the Composition by image /
  Composition by annotation tabs, for exporting just the tab in front of you.
- `FigureExportScripts.headlessKinds()` -- every plot kind a headless call can
  actually produce (matplotlib PNGs plus composition). `matplotlibKinds()` is
  unchanged and remains the PNG-only set.
- In YAML, `figure_export.figures: all` now means matplotlib **plus** composition.
  `all_matplotlib` keeps its old PNG-only meaning, so existing YAML is unaffected.

### Changed

- The composition figures render through `java.awt` rather than a JavaFX
  snapshot. Three consequences, all intended: they export identically from the
  GUI and from a headless batch; the output does not depend on the window's
  size, scroll position or theme; and they work with no image open, because
  everything they need (cluster labels, per-cell image ids, per-cell annotation
  names) is already persisted with the saved result. Cluster colors still come
  from the live `Cluster N` classes, so recoloring in the Results window changes
  the exported figure.
- `ClusterCompositionPanel` now reads its numbers from the shared
  `CompositionFigure` model instead of tallying independently, so what is on
  screen and what is in an exported CSV cannot drift apart.
- Composition files are written **once per result**, not once per selected
  image -- they describe the whole result, so a per-image loop would write N
  copies of one picture. `{image}` expands to `all-images` in their filenames,
  and the dialog's "Expected files" count accounts for it. The table kinds
  always write `.csv` whatever raster format is ticked.

### Fixed

- **A renamed cluster now reads as its name everywhere in the Results window.**
  Renaming or merging clusters saved correctly -- onto the detections and into a
  new saved result -- but reopening that result relabelled everything back to
  `Cluster 0`, `Cluster 1`, ..., because the names were never carried from the
  saved JSON into the in-memory result and every panel hardcoded the label. They
  now flow through the heatmap rows, embedding legend and hover text, composition
  legend / pies / table headers, marker fingerprints, representative gallery,
  Cluster Explainer, Ripley and co-occurrence series, and the marker-ranking
  table -- and into exported composition figures and CSVs.
- **The Results window's colour editor follows a rename.** It edited the
  `Cluster N` class while the cells were classified as `Tumor`, so on a reopened
  renamed result colour changes did nothing visible. It now edits the class the
  cells actually carry.
- **Re-applying a renamed result no longer loses its names or its colours.**
  `Apply saved result` named classes `<result>: Cluster N` regardless of the
  rename, while the palette saved beside it is keyed by the display name -- so
  the names were dropped and the restored colours landed on classes nothing was
  classified as. It now applies as `<result>: Tumor`. This is also what makes
  stepping backwards restore a version faithfully.

### Added -- iterating on cluster names, and undoing it

Refining phenotypes is rarely one pass, so the rename/merge flow is now built to
be repeated and reversed.

- **Edit lineage is recorded and shown.** Each renamed copy stores what it was
  derived from and by what operation. That parent is displayed in Manage Saved
  Results (`<- rename/merge of '<parent>'`), the View Past Results picker, the
  Results-window title bar and the Manage Clusters status line -- so a chain of
  near-identical names reads as a history instead of five unrelated results.
- **"Step back to '<parent>'..."** in the rename dialog re-applies the previous
  version's cluster names to the detections across the same images. Nothing is
  deleted; both versions stay saved.
- **"Put this version on the cells"** does the same for whichever saved result is
  selected -- the forward direction, and a way to jump between any two versions.
  Neither button writes a copy, so switching versions does not grow the chain.
- A merge remains reversible because it never rewrites the raw integer labels: it
  maps several labels to one display name, so the pre-merge version restores
  exactly. There is now a test pinning that.

### Added -- finding a marker

- **A "Find marker" box on the Marker Rankings and Marker Fingerprints tabs.**
  A JavaFX dialog has no Ctrl-F, so answering "is CD8 a top marker anywhere"
  previously meant reading a several-hundred-line table, or every card.
  - **Marker Rankings** *filters*: only the matching rows are shown, with a count
    (`14 rows in 6 clusters`). A long monospace dump does not benefit from a
    highlight you have to scroll to find.
  - **Marker Fingerprints** *highlights*: matching rows, chips and cards get an
    amber tint and everything else stays put, because that tab exists to give an
    overview and hiding the non-matches would destroy what you are searching. The
    highlight persists across the three views, so you can search in Measurements
    and switch to Channels -> clusters without re-typing. Readout: `7 matches in
    4 cards`.
  - Both report **no matches** explicitly, so a typo does not read as "that
    marker is unimportant".

- **`MarkerNameTokens`** -- reduces a QuPath measurement name to the marker it is
  about by dropping compartment and statistic words (`cell`, `cytoplasm`,
  `membrane`, `nucleus`, `mean`, `max`, `min`, `median`, `std.dev` / `stddev`,
  `variance`). `Cell: CD8 mean`, `Nucleus: CD8: Max` and `Mean_CD8` all reduce to
  `CD8`.

  Searching is done against that reduced name, which is what makes the exclusion
  list meaningful: `CD8` matches in every compartment and every statistic, while
  `mean` or `nucleus` match nothing -- they say where or how a measurement was
  taken, not what it measured.

### Changed -- interface

- **The menu is six rows instead of nineteen.** `Find cell populations
  (clustering)...` stays at the top level, `Classify cells` joins it as a named
  group (phenotyping and the deep-learning classifier were four rows apart with
  unrelated items between them), and the rest group into `Explore & spatial`,
  `Results & populations`, `Export` and `Setup & help`. The old `Utilities`
  submenu is folded into `Setup & help` beside the setup and rebuild actions it
  belongs with. `Find cell populations (quick presets)` is renamed **Quick
  clustering presets** -- two adjacent rows both beginning "Find cell
  populations" read as a duplicate. A menu map is at the top of the how-to guide,
  and every menu path in the docs is updated.
- **A Documentation item** under `Setup & help` opens the how-to guide. The
  Results window links to the relevant chapter per tab, but that only helps
  someone who already has a result open.
- **`Export figure + table...` now also writes the individual pies.** Alongside
  the combined figure and the CSV it creates a `<name>_panels/` folder holding
  one PNG per image or annotation plus a single shared `legend.png`. QP-CAT
  deliberately offers few layout knobs, so this hands you the pieces to lay out
  in your own figure editor rather than adding grid / ordering / legend-placement
  options. One legend, not one per pie.
- **The Cluster Explainer tab moved to the end** of the results window and is
  relabelled `[Experimental]`. It is the only tab whose content is generated
  rather than measured, so it now sits after the tabs that show actual data.

### Fixed -- interface

- **The Documentation link in the Results window could disappear.** The guide bar
  was an `HBox`, which shares out a shortfall by shrinking children toward their
  minimum widths -- and a `Hyperlink`'s minimum is an ellipsis. On a window
  narrower than the guide text, the only route to the documentation collapsed to
  `...` or vanished. The bar is now a `BorderPane`, which lays the link out at its
  preferred width first and lets the (wrapping) guide prose give way instead.

### Changed -- feature status labels

- **The Autoencoder Cell Classifier is no longer marked `[TEST]`.** It has been
  tested and works. Two facts about it are now stated instead, because they
  matter more than a "test" tag did: it is an **original QP-CAT implementation**
  rather than a wrapper around a published Python library (the VAE, the
  semi-supervised classifier head, the KL annealing schedule and the tile-mode
  masking were written for this extension), and it is **unpublished and not peer
  reviewed**. The design draws on published methods, listed in REFERENCES.md, but
  this combination has not been through review -- validate it on your own data,
  and describe it as software rather than citing it as a method. The `[TEST]`
  prefix is also gone from its log lines.

### Notes

- **Whole-word removal, never substring.** A marker that merely contains an
  excluded word -- `MinK`, `Maximum`, `Cellulose`, `Meanwell` -- is left intact
  and stays searchable. Substring stripping would have turned `MinK` into `K`.
- `Std.Dev.` is treated as one word, so a marker legitimately called `Dev` is
  unaffected.
- A measurement whose every token is boilerplate (`Nucleus: Mean`) keeps its full
  original name rather than reducing to an empty, unfindable label.
- There is no single measurement-naming convention -- `ChannelMatcher` documents
  four seen in the wild, with the compartment before, after, or absent -- so the
  reduction splits on `: ; , _ /` and whitespace and drops whole tokens, rather
  than parsing positionally. All four schemas are pinned by tests.
- Unlike the two Channels views, this needs no open image: it works from the
  saved rankings alone, so it is available on a reopened past result.
- **Foundation-model feature extraction: status checked, not guessed.** The
  removed-in-v0.7.0 feature's docs said only that it was "never validated
  end-to-end on real data", which conflated three different things. Checked on
  2026-08-04 by running the shipped `extract_features.py` directly: the Python
  side **works** (dinov2-large, 12 tiles -> a finite, non-degenerate 12x1024
  float32 array whose width matches the registry). What is genuinely unverified
  is (a) the other four models, all gated on HuggingFace and so never loaded by
  anyone, and (b) the Java round trip -- detections to tiles to `FM_*`
  measurements -- which the unwired dialog means has never been exercised. The
  guide now says exactly that.
- **"Experimental" on the Cluster Explainer means unproven, not unvalidated.**
  No QP-CAT developer has completed a successful end-to-end run of that feature
  against a live provider. The docs previously implied only that its output was
  unchecked, which understated it. The tab, the how-to chapter, the
  troubleshooting page and the README now say so plainly.
- Step back needs the earlier result to still exist. Deleting a parent in Manage
  Saved Results removes that rung of the ladder, which is why the listing now
  shows which results are parents of others.
- The exported CSV carries **both** counts and row percentages
  (`Cluster 0 (n)`, `Cluster 0 (%)`, ... `Total`), one row per group plus an
  all-groups row, so the file answers both questions the on-screen
  Counts / Row % toggle does.
- The four JavaFX-only plot kinds (heatmap, interactive embedding, autoencoder
  pie, histogram) are still GUI-only; this release does not change that.

## [0.9.8] -- 2026-08-03 -- refuse runs that cannot finish, instead of crashing partway

v0.9.7 fixed the specific slowdown behind [issue #11](https://github.com/uw-loci/qupath-extension-cell-analysis-tools/issues/11).
This release audits the rest of the pipeline for the same class of problem and
**stops doomed configurations before they start**. Full analysis, measurements and
what is still open in
`claude-reports/2026-08-03_qpcat-scale-hazard-audit-and-preflight-guard.md`.

### Added

- **A pre-flight scale check that refuses impossible runs.** Three analyses in
  QP-CAT do not merely get slow on large data -- they cannot complete at all, and
  until now the only way to find out was an out-of-memory kill (which takes
  QuPath down with it) or an overnight hang. Each is now predicted and refused up
  front, with the reason and an alternative.

  The check runs against **this machine's actual RAM**, not a fixed cell-count
  cap. "Too many cells" is not a property of the data: agglomerative clustering
  that dies at 50,000 cells in 8 GB is comfortable at 200,000 in 512 GB. A fixed
  limit would either block work a workstation can do or fail to protect a laptop.

  What is guarded, and why (measured on 16 cores, 20 features, 20 clusters, peak
  RSS sampled from `/proc`):

  - **Agglomerative (hierarchical) clustering** holds every pairwise distance at
    once, so memory grows with the SQUARE of the cell count -- 3.2 GB at 20,000
    cells, out of memory by 50,000, about 7,450 GB at a million. It is offered as
    one of eight equal-looking menu choices, with nothing to distinguish it from
    KMeans beside it. Points users at Leiden or MiniBatch KMeans.
  - **HDBSCAN** is bounded by TIME, not memory (its footprint never exceeded
    0.27 GB). Runtime grows about as N^2.13: 34 s at 50,000 cells, 151 s at
    100,000, roughly 5.7 hours at a million. A memory-only check would have
    called this safe.
  - **Co-occurrence** allocates one counter per cell per distance interval per
    cluster PAIR, so its memory grows with the square of the cluster count as
    well as the cell count -- **50,000 cells with 60 clusters needs 34 GB**, which
    is not a configuration anyone would flag as large. Note that squidpy's own
    `n_splits` guard no longer bounds this: in squidpy 1.6.6 the parameter
    survives only in a log message.
  - **Ripley's L** computes every pairwise distance WITHIN each cluster, so the
    largest cluster sets the peak, not the total cell count -- and one dominant
    cluster is a normal clustering outcome. squidpy's `n_observations` caps only
    the simulated patterns.

  KMeans, MiniBatch KMeans and GMM are deliberately **not** guarded: all three
  measured flat to 250,000 cells (1.4-2.3 s, under 0.3 GB). Warning about safe
  methods is how the real warnings get ignored.

  The check runs at three points, because the deciding information arrives at
  three different times. The clustering dialog shows it live and disables Run on
  a block. `ClusteringWorkflow` re-checks with the exact extracted cell count
  before any data reaches Python -- this is the authoritative gate, and the GUI,
  project and headless YAML paths all pass through it. Co-occurrence and Ripley
  are checked in `spatial_stats.py` immediately before they run, because their
  cost depends on cluster labels that do not exist until clustering has finished;
  a breach there **skips that one sub-analysis** rather than discarding a
  clustering run that may already have taken ten minutes.

  Every coefficient is fitted to a measurement and pinned by a test naming the
  measurement it reproduces, in both languages -- the model is written twice (Java
  for what is knowable up front, Python for what needs the labels), so
  `python_tests/test_scaling_guard.py` also asserts the two halves agree
  numerically.

### Fixed

- The clustering dialog's pre-flight box could not previously say anything about
  dataset size at all; it only flagged configurations likely to *under-cluster*.
  Those warnings remain, now shown alongside the scale findings rather than in
  place of them, and a blocking finding renders red instead of amber -- a block is
  not a caution.

### Known limitations -- scaling work still outstanding

The guard covers the analyses that **cannot finish**. The audit also turned up
places that are slow, wasteful or fragile at a million cells but do complete, and
those are **not** guarded or fixed in this release. None is reachable as a
"choose this from a menu and it dies" hazard, which is why they are documented
rather than blocked -- but they are real, and they are the next work:

- **`compute_thresholds.py` fits a Gaussian mixture and a gamma MLE per marker on
  the full cell count.** Both are 1-D distribution fits whose parameters are
  indistinguishable on a 100,000-cell subsample, so at 40 markers this is a
  multi-hour dialog freeze for no statistical gain. Highest-value, lowest-risk
  subsampling target in the repo.
- **Four independent neighbour structures get built over the same coordinates**
  in a spatial run (two `spatial_neighbors` calls in radius-auto mode, a
  `cKDTree`, a fresh `Delaunay`, plus a throwaway graph for smoothing), and the
  per-cluster summary tables build a third full kNN graph over every cell to
  produce a roughly 20x40 table.
- **Known hot spots carried over unfixed from the 2026-07-31 audit:**
  `geosketch_select.py:104-125` (reallocates an N x M table per bisection
  iteration, up to 200 times), `spatial_stats.py:863` (`.tolil()` on an N x N
  sparse matrix that is immediately `.nonzero()`-ed, which works on CSR
  directly), `spatial_stats.py:168-173` (Delaunay pruning with two LIL scalar
  assignments per edge), `train_autoencoder.py:1067-1069` (moves the entire
  matrix and a full decode output to the GPU for a diagnostic that is printed and
  discarded, while every other part of the script is batched), and
  `cellular_neighborhoods.py:220,241` (radius mode returns a ragged object array
  with no degree cap).
- **`export_anndata.py`** writes float64 with no compression -- about 800 MB for
  1M x 100 -- and both it and `spatial_stats_standalone.py` build a Python string
  object per cell where `pd.Categorical.from_codes` would do.

Detail, measurements and the reasoning for each in
`claude-reports/2026-08-03_qpcat-scale-hazard-audit-and-preflight-guard.md`.

## [0.9.7] -- 2026-07-31 -- large-dataset scaling: UMAP parallelism, working Cancel, plot decimation

Fixes [issue #11](https://github.com/uw-loci/qupath-extension-cell-analysis-tools/issues/11)
("UMAP computation issue with large cell datasets"), reported against a >1M-cell
multiplex dataset that never completed even on a 512 GB machine. Memory was never
the constraint -- the run was single-threaded, could not be cancelled, and would
have frozen the UI on arrival anyway. Full analysis with measurements in
`claude-reports/archive/2026-07/2026-07-31_qpcat-million-cell-scaling-audit.md`.

### Fixed

- **UMAP no longer runs single-threaded.** QP-CAT always passed the GUI's random
  seed to `umap.UMAP`, and umap-learn responds by forcing `n_jobs=1` **and**
  compiling the layout optimisation without numba `prange` -- so a fixed seed
  silently cost every CPU core in both halves of UMAP. Measured on 16 cores /
  30 markers: **100k cells 62.5 s -> 10.2 s; 250k cells 175 s -> 22.4 s.** Above
  100k cells the non-reproducible path also swaps UMAP's spectral initialisation
  (a single-threaded ARPACK eigensolve that scales ~N^1.9 and can fail to
  converge after burning the time) for PCA initialisation.

  This is a genuine trade-off, so it is now an explicit choice under
  **Dimensionality Reduction > Advanced > "UMAP speed vs reproducibility"**:
  - *Automatic* (default) -- seeded below 200,000 cells, all cores above it.
  - *Reproducible* -- always seeded. **Byte-identical to 0.9.6 at every cell
    count**, so existing analyses reproduce exactly.
  - *Fast* -- always all cores; cluster membership is unchanged but the layout
    differs slightly between runs.

  The mode actually used is written to the audit log as `Embedding execution`.
  Headless runs set `clustering.embedding_execution_mode` in the YAML.

- **Cancel now actually cancels.** Appose cancellation is cooperative -- a CANCEL
  request only sets `task.cancel_requested` in the Python worker, and no QP-CAT
  script ever looked at it. Pressing Cancel therefore did nothing: the task ran to
  completion while the UI stayed blocked, and a retry stacked a second concurrent
  run in the same worker. `run_clustering.py` now checks the flag at every phase
  boundary and calls `task.cancel()`. (A single long library call -- one UMAP fit,
  one Leiden partition -- still has to finish before the check is reached.)

- **The results window no longer freezes on large results.** The embedding scatter
  drew one `fillOval` per cell per repaint, and resolved the fill through a string
  concatenation plus a `PathClass` lookup **per point** -- repeated on every zoom,
  pan, resize and colour edit. Colours are now resolved once per repaint, and above
  150,000 cells the plot draws a cluster-stratified subsample (minimum 500 points
  per cluster, so rare populations stay visible) and says so in the title; zooming
  in past the budget restores every point. Gating, hover and selection continue to
  use all cells. Subsampling for *display* is standard practice in this field --
  see CATALYST's `runDR(cells = 1000)` and umap-learn's own `umap.plot`, which
  switches representation above `width * height / 10` points.

- **The scatter canvas no longer paints while hidden.** JavaFX buffers every
  `GraphicsContext` call until the render thread drains it at the end of a pulse;
  a canvas on an unselected tab never gets that pulse, so the buffer grows without
  bound (JDK-8092801). With a million-point scatter that is an `OutOfMemoryError`.

- **Writing results back no longer de-pools a million measurement lists.**
  `ResultApplier.applyEmbedding` / `applyNeighborhoodMeasurement` added new
  measurement names without calling `MeasurementList.close()`. QuPath closes these
  lists on load so every detection shares one interned name list; writing to a
  closed list re-opens it and gives that object a **private** copy of every name --
  roughly 200-500 MB of retained heap at a million cells, and it drops the name
  lookup to a linear scan, so every later measurement read in the project is slower
  too. Both writers now close, matching what the spatial-measurement writer already
  did. Cluster / phenotype / sub-cluster labels also resolve one `PathClass` per
  distinct label instead of one per cell.

- **Saved results no longer build the whole JSON in memory.** A result carries
  eight per-cell arrays and is pretty-printed; at a million cells that is a ~250 MB
  `String` (~500 MB as UTF-16, plus StringBuilder growth) re-encoded into a second
  ~250 MB byte array, on **every** run because results are auto-saved. Reads had
  the same problem: `loadMeta`'s scalar-only fast path still pulled the entire file
  into a `String` first. Both directions now stream. The on-disk format is
  unchanged.

- **`estimateSpatialSeconds` leaked its shared memory.** It allocated the full
  measurement and coordinate `NDArray`s with no `try`/`finally` -- about 336 MB of
  `/dev/shm` per spatial-enabled run, never reclaimed. Every sibling task method
  already closed correctly.

- **`embed_3d.py` had the identical `random_state` bug**, latent only because its
  sole caller sketches to ~1000 cells first. Fixed at the same time so raising that
  cap cannot resurrect it.

- **`./gradlew test` runs again.** It had been dying before a single test
  executed with `java.lang.module.FindException: Module javafx.base not found`.
  `tasks.test` passed `--add-modules javafx.base,...`, but JavaFX reaches the
  tests on the **classpath** (`testImplementation("org.openjfx:...")`), and
  `--add-modules` only resolves modules from the module path or the JDK's own
  platform modules -- which no plain OpenJDK build provides for JavaFX. Both that
  flag and the accompanying `--add-opens` are gone (classpath classes are in the
  unnamed module, which is already open). This is unrelated to the Java 21 vs 25
  note further down `build.gradle.kts`; separately, note that Gradle 8.12 cannot
  run *on* Java 25, so the build JVM stays 21.

  With the suite able to start, three `SpatialConnectionsScriptsTest` cases were
  found failing on `new ImageData<>(null)`, which QuPath 0.7 rejects ("Cannot
  create ImageData without a server or server builder"). That arrived with the
  0.6 -> 0.7 bump and had been invisible for as long as the tests could not boot.
  They now use a mock server. **147 tests across 20 classes, 0 failures.**

- **Headless (`QuPath script`) fixes**, groundwork for a small demo dataset.
  `HeadlessClusteringWorkflow` now initializes the Appose service on demand --
  the GUI normally does this at startup and nothing did so headlessly, so batch
  clustering failed before reaching Python. `PostHocSpatialWorkflow` no longer
  assumes a `QuPathGUI`: `persistToProject` and `resolveTargets` dereferenced
  `qupath.getProject()` / `getImageData()` unconditionally and NPE'd when null;
  a headless caller now supplies the project via `setHeadlessProject()`.

- **Ripley `mode="K"` is optional again.** Newer squidpy (`RipleyStat`) ships only
  F/G/L and raises on `mode="K"`. K is now logged and skipped rather than failing
  the whole Ripley step -- L is the variance-stabilized transform of K and carries
  the same clustering-vs-dispersion signal.

- **Measurement transfer drops to float32, bit-identically.** QuPath stores
  detection measurements as float32 (`PathDetectionObject` uses
  `MeasurementListType.FLOAT`; `PathCellObject` extends it), so shipping float64
  over Appose doubled the shared segment to carry 29 bits of guaranteed zeros.
  The matrix is now sent as float32 **when every value round-trips exactly** --
  checked per value rather than assumed, so a double-backed list from an older
  project or another extension falls back to float64 and says so. Measured at
  1M cells x 40 markers: shared segment 320 MB -> 160 MB, for 63 ms of guard
  scan (the narrower fill is itself ~7 ms faster, so net cost is ~56 ms).

  Verified bit-identical end-to-end: the same clustering run on the phantom
  dataset, in `reproducible` mode, produced identical cluster labels, identical
  embedding coordinates, and identical cluster statistics (max abs diff 0.0)
  before and after.

  Python widens back to float64 before any arithmetic. Most scripts got that
  free via `impute_nonfinite`; `run_phenotyping`, `compute_thresholds` and
  `export_anndata` read the matrix directly and now widen explicitly with
  `copy=True` (a plain `asarray` would alias the shared segment, which Appose
  frees when the task returns). Doing the maths in float32 is the change that
  flipped up to 28% of cluster labels in the 2026-06-26 perf pass; this is
  deliberately not that change.

- **Headless phenotyping now actually runs.** The YAML batch used to log
  `phenotyping dispatch deferred to v1.1 (headless entry point pending)` and do
  nothing. `runPhenotypingProject` needed exactly one fix to work without a GUI --
  its `Platform.runLater` block dereferenced a null `QuPathGUI`, the same guard
  `runProjectClustering` already had. New `HeadlessPhenotypingWorkflow` mirrors
  `HeadlessClusteringWorkflow` and converts the YAML rules into the two JSON
  payloads the Python task expects.

  It runs **once per project rather than per image**, deliberately: the rules are
  z-score gates, and a z-score is only comparable across images when the cells are
  normalized together. A per-image loop would silently give every image its own
  thresholds.

  Validated against the synthetic TME dataset's ground truth: 6 rules over 5,743
  cells, **94.1% accuracy** (tumor 100%, macrophage 99.9%, B cell 98.8%,
  fibroblast 97.2%; the T-cell subsets sit at 82-85% because a z >= 1.0 gate is
  strict for small cells whose per-cell mean is diluted -- the misses go to
  Unknown, not to a wrong phenotype).

  This also closes the coverage gap flagged with the float32 work: `run_phenotyping.py`
  is now reachable from the CLI, so the phantom smoke test exercises it.

- **E021 rejects rules that gate one marker at two thresholds.** The YAML carries
  `require_min_zscore` / `exclude_max_zscore` per rule, but the engine keeps one
  gate per marker for all rules, so the schema is more expressive than the engine.
  Because rules are first-match-wins, approximating would reroute cells and still
  report plausible counts; the config is refused instead, naming the marker and
  the rules that disagree. Same stance as E011 on JavaFX-only plot kinds. Default
  configs never trip it.

### Changed

- **README catches up with the foundation-model removal.** `FeatureExtractionDialog`
  was unwired from the menu in v0.7.0 and HOW_TO_GUIDE section 8 already covered
  it, but the README still documented "Extract Foundation Model Features..." as a
  live feature with a supported-model table. `open-clip-torch` is also dropped
  from the bundled pixi manifest (lock regenerated to match) -- it existed only for
  zero-shot phenotyping, which no longer has any code referencing `open_clip`.

### Added

- `python_tests/test_resolve_umap_execution.py` -- pins the umap-learn
  parallelism contract. Following the rule added after issue #10 ("when a script
  calls into a third-party library, pin the library's contract with a test"), it
  asserts both that umap-learn still couples `random_state` to serial execution
  and that QP-CAT never asks for a seeded-and-parallel run.

## [0.9.6] -- 2026-07-09 -- Manage Clusters, Harmony + NaN + foundation-model fixes

### Changed

- **Subcellular detections are no longer analyzed as cells.** QuPath's
  `getDetectionObjects()` returns a flattened set that includes subcellular spots
  (detections nested inside cells) alongside the cells themselves, so they were
  being clustered / phenotyped / spatially analyzed as if each spot were a cell.
  QP-CAT now applies one rule at every analysis gather point: **if any cell
  objects are present, analyze only cells; if there are no cells (a nucleus-only
  detection pipeline), analyze every detection.** Subcellular spots effectively
  always coexist with the cells they sit in, so "cells present -> cells only"
  removes them reliably, while nucleus-only projects are never emptied (which is
  why a plain "cells only" filter would be wrong). Applies to Run Clustering
  (single + multi-image), Quick Cluster, Compute Embedding, Run Phenotyping,
  Find Cellular Neighborhoods, Spatial statistics, Plot & Gate, and AnnData
  export. When cells are present the number of ignored non-cell detections is
  logged. Projects without subcellular objects see no change. The Autoencoder
  Classifier is unaffected -- it keeps its own explicit "All detections / Cell
  objects only" choice. New unit-tested helper `DetectionSelector`.

- **"Manage Clusters" (rename / merge cell populations) now works across every image
  the clustering run covered, not just the open image.** Previously a rename or merge
  only touched the current image's detections, so in a multi-image project the other
  images silently kept the old labels. The dialog is now built around a **saved
  clustering result** as the target: it reads the run's per-cell references and relabels
  the matching cells across all referenced images (matched by source image id + centroid,
  the same mechanism as "Apply saved result").
- **Rename / merge is non-destructive.** Applying an edit against a saved result **writes
  a NEW copy** (you name it) carrying the custom cluster names and a recolored palette;
  the original saved result and its plots are never modified or deleted. Merges map two or
  more cluster labels to one name while leaving the underlying label ids intact.
- The dialog **strongly steers you to the saved-result path**: the "choose images
  manually" option is disabled whenever any saved result exists, and unlocks only when no
  saved-result JSON is found (relabels by class name, with an optional "save as a new
  result" to bootstrap a reusable result). Edits are now staged and applied together via
  an **Apply** button (with a busy indicator), instead of taking effect one at a time.

### Added

- `SavedClusteringResult` gains an optional `clusterNames` map (cluster label -> display
  name) so a renamed/merged copy persists its names and reopens correctly.
- **One-time "back up your project" warning.** The first time you open any tool that can
  overwrite detection classifications -- Run Clustering, the Quick Cluster actions, Run
  Phenotyping, Find Cellular Neighborhoods, the Autoencoder Classifier, Plot & Gate, Manage
  Clusters, or Apply saved result -- a modal warning recommends duplicating your project
  folder (e.g. to a zip) before continuing. It appears once; the acknowledgement is
  persistent and can be re-armed from Edit > Preferences > QP-CAT (General > "Backup
  Warning Acknowledged"). Read-only tools (View Past Results, Spatial statistics, Compute
  Embedding, Apply palette) do not trigger it.
- **Representative cells: optional "Show channels from Marker Rankings" legend.** A new
  checkbox appends a small legend to the end of each cluster's row showing the image
  channels behind that cluster's top-ranked markers -- each a colored swatch (the
  channel's display color) plus its name -- with a **Channels** spinner for how many to
  show (default 4). Channels are resolved by matching the cluster's top measurements back
  to image channels via the channel name appearing inside the measurement name, so it
  works across detection engines with different measurement naming schemas. If channels or
  measurements were renamed so nothing matches, the legend shows no channels rather than
  erroring; the checkbox is disabled when the result has no Marker Rankings or no image is
  open. Matching lives in the unit-tested `ChannelMatcher`.

### Removed

- **Zero-shot phenotyping (BiomedCLIP) is removed entirely.** The feature scored an RGB
  crop of each cell against free-text prompts, but it only made sense for brightfield
  H&E / IHC and was unreliable-to-meaningless on multiplex fluorescence: the crop was a
  raw `getRGB()` dump with no display transform applied, the channel labels
  (DAPI/Cy5/Cy3/FITC...) were never passed to the model, and the model had no way to map
  a fluorophore to a marker -- yet it still emitted confident-looking labels. Rather than
  leave that trap in place it has been removed: the "Zero-Shot Phenotyping" menu item,
  its dialog, the `zero_shot_phenotyping.py` Appose task, the workflow method, the
  `zsTileSize`/`zsBatchSize`/`zsMinSimilarity` preferences, and all documentation of it
  are gone. For multiplex fluorescence use **rule-based Phenotyping** (marker-intensity
  gates) or **clustering** instead. The `open-clip-torch` Python dependency, used only by
  this feature, is now dead and will be dropped from the pixi environment in a follow-up.

### Fixed

- **Missing measurements silently corrupted the autoencoders.** `MeasurementExtractor`
  now leaves a measurement QuPath could not compute as `NaN` (it used to substitute
  `0.0`, a fake extreme value that biased normalization) so that Python can impute it
  per-column. But only four of the nine scripts fed that matrix actually sanitized it.
  The autoencoders were the dangerous case: `numpy`'s `mean`/`std` are **not**
  NaN-aware and the usual `std[std == 0] = 1` guard does not catch NaN, so a single
  missing measurement turned a whole column of normalization statistics into NaN and
  trained/applied the model on NaN **without ever raising**. All six scripts that need
  a dense finite matrix (`run_clustering`, `embed_3d`, `geosketch_select`,
  `train_autoencoder`, `infer_autoencoder`, `estimate_spatial_time`) now route through
  one shared `model_utils.impute_nonfinite()` helper, replacing three copy-pasted
  inline guards. Introduced unreleased in this cycle; no released version is affected.
- **Two scripts deliberately do not impute, and now say so.** `export_anndata` preserves
  NaN (fabricating a median in a file meant for external analysis would be worse) and
  warns; `run_phenotyping` gates a cell NEGATIVE for a marker it is missing rather than
  inventing a value, and warns. `compute_thresholds` already filtered non-finite values
  per marker and is unchanged.
- **Feature extraction could never load either ungated foundation model.**
  `dinov2-large` pointed at `hf_hub:facebook/dinov2-large`, which is a *transformers*
  repo: its `config.json` carries `architectures` (plural), so `timm.create_model`
  died with a bare `KeyError: 'architecture'`. It now points at
  `hf_hub:timm/vit_large_patch14_dinov2.lvd142m` -- the same Apache-2.0 weights in a
  timm-loadable repo. `midnight` (`kaiko-ai/midnight`) has the same problem and has been
  **removed** from the registry until a transformers loader exists; it never worked.
  `extract_features.py` now translates that `KeyError` into a message that names the
  model and says it is a registry bug, not an environment problem. The four gated models
  (`h-optimus-0`, `virchow`, `hibou-l`, `hibou-b`) could not be verified without an HF
  token. Reported in
  [#8](https://github.com/uw-loci/qupath-extension-cell-analysis-tools/issues/8).
- **The bug reporter now asks for a one-line Summary**, used as the GitHub issue title.
  Previously the title was the first line of the description, so a report opening with a
  greeting produced an issue titled "[bug] Hi," ([#8]). The dialog never said the first
  line mattered. The Worker prefers the new `summary` field and falls back to the old
  behaviour for jars that do not send one.

- **Harmony batch correction crashed every multi-image run** with
  `ValueError: Shape of passed values is (n_markers, n_cells), indices imply ...`.
  `run_clustering.py` transposed `harmonypy`'s `Harmony.Z_corr` before handing it to
  the pandas constructor, but the public `Z_corr` property has returned
  `(n_cells, n_features)` since harmonypy 0.2.0 -- only the 0.0.x releases exposed the
  internal `(n_features, n_cells)` matrix. Our pin moved to `>=0.2.0,<2` without the
  call site being revisited, so batch correction was broken for every user on every
  run (the pandas constructor raised whenever `n_cells != n_markers`, i.e. always).
  The result is now oriented through a new `_orient_batch_corrected` helper that
  accepts either layout and raises when neither axis matches, so a future harmonypy
  flip cannot silently transpose the feature matrix. The corrected frame also keeps
  `df_norm`'s index instead of dropping it.
  Diagnosed and reported by [@koopa31](https://github.com/koopa31) in
  [#10](https://github.com/uw-loci/qupath-extension-cell-analysis-tools/issues/10),
  who also proposed the shape-tolerant fix adopted here.

### Added

- **`model_utils.impute_nonfinite()`** -- the single shared non-finite guard for the
  measurements matrix, exec'd into every task script's globals alongside `detect_device()`.
  Replaces three copy-pasted inline guards. Rows are never dropped (callers index cells by
  row against spatial coordinates and CellRefs); an all-NaN column imputes to 0.0.

- **Python test suite + CI for the Appose scripts** (`python_tests/`, run by
  `.github/workflows/python-tests.yml`). The scripts under `scripts/` are exec'd by
  Appose with injected globals and are never importable, so tests pull individual
  top-level helpers out of the shipped source with `ast` (`load_script_symbol`).
  Beyond covering `_orient_batch_corrected`, the suite pins the *harmonypy contract*
  itself -- asserting `Z_corr` is cells-by-markers and that correction shrinks the
  between-batch mean gap -- which is the check that would have caught the bug above,
  since the break was a silent orientation change in a dependency rather than in our
  code. Tests that need harmonypy skip cleanly when it is absent.

## [0.9.4] -- 2026-07-05 -- 3D View: configurable background color

> Rides cluster3d-core 0.1.2 (shaded, relocated to `qupath.ext.qpcat.internal.cluster3d`).

### Added

- **3D View: background color control.** Display options gains a "Background" color picker
  plus an "Auto (theme)" checkbox (default on = matches the QuPath light/dark theme). Uncheck
  "Auto" to choose a custom background; point/tripod/text colors follow the background luminance
  so labels stay readable on any color.

## [0.9.3] -- 2026-07-05 -- 3D View: display-all-cells, per-image cell limit, populating banner

> Picks up `cluster3d-core` **0.1.1** (shaded, relocated to `qupath.ext.qpcat.internal.cluster3d`).

### Added

- **Per-image cell limit + seed** (3D View top strip). "Cell limit per image" caps how many cells
  per image are loaded (0 = no limit) -- a performance option for slower machines that trades data
  completeness for speed. Cells are chosen per image so every cluster stays represented (each
  cluster keeps at least its farthest-point representatives; the rest of the budget is filled at
  random using the seed). A "?" button explains the selection. Points counter shows "(limited)".
- **Per-cluster representative thumbnails** shown even when zoomed far out ("Representative cells
  per cluster", 0-5), so the initial view has cell images without needing to zoom/interact.
- **"Image still populating"** top-center banner while thumbnails load in gradually.

### Changed

- **Crops render with the current viewer display for ALL images** (not just the open one), when
  the source image's channel count matches the viewer's -- a multi-image cloud now shows every
  cell with the viewer's brightness/contrast/channel settings.
- Loading responsiveness: crops nearest the cursor load first; more loader threads / throughput;
  representatives pre-warm on load.

## [0.9.2] -- 2026-07-04 -- native 3D View tab + 3-component embedding

> Part of the `cluster-3d-navigator` + `cluster3d-core` effort (see
> `claude-reports/archive/2026-07/2026-07-04_cluster-3d-navigator-and-shared-core.md`). Distinct from the
> 0.9.1 VEST *export* / "Open in VEST" work below. Build order: `cluster3d-core`
> publishToMavenLocal before this repo's shadowJar (see THIRD_PARTY_NOTICES.md / CLAUDE.md).

### Added

- **Native "3D View" results tab.** The clustering Results window gains a **"3D View"** tab
  (next to the 2D embedding scatter) with an interactive 3D point cloud of your clustered
  cells; **click a point to select and center that cell** in the QuPath viewer, hover/click
  for a crop preview, optional in-cloud cell thumbnails when zoomed in. Backed by the shared
  Apache-2.0 `cluster3d-core` library (shaded into the jar; `isTransitive=false` keeps
  host-provided JavaFX out). Lazy -- the cloud is not read until the tab is opened. Renders on
  a portable JavaFX Canvas (works on WSL/remote where hardware JavaFX-3D does not). This is the
  in-app, bidirectional complement to the browser-based VEST export.
- **Embedding "Dimensions: 2D / 3D" option.** The Dimensionality Reduction section can now
  compute a true **3-component** embedding and write **UMAP1/UMAP2/UMAP3** (or PCA/tSNE 1/2/3)
  back as per-cell measurements -- giving the "3D View" tab (and any external 3D viewer) a real
  third axis. Default 2D; 2D output is byte-for-byte unchanged. Note: a 3D UMAP is a fresh fit,
  so it yields a new UMAP1/2/3 set (not the 2D UMAP1/2 plus a third component). `run_clustering.py`
  is a scripts/ file, so no Appose version bump was required.

## [0.9.1] -- 2026-07-03

### Added

- **"Open in VEST" -- launch the 3D viewer with one click.** The VEST export dialog now
  has an "Open in VEST" button that builds a small, ISOLATED Appose environment
  (`qpcat-vest`: Flask + pandas + VEST, ~165 MB, one-time) the first time it is used and
  then starts VEST on the exported bundle -- VEST opens your browser automatically. The
  env is deliberately separate from the clustering env so VEST's pandas/numpy never
  conflict with the scanpy/squidpy stack. One viewer at a time; "QP-CAT > Stop VEST
  viewer" stops it, and it is always killed when QuPath exits. Running VEST by hand
  (pip + `vest`) still works and is documented in the export folder's README.

### Fixed

- Clustering dialog: **"Select 'Mean' only" now acts on the visible (filtered) rows only**,
  matching "Select All" / "Select None". So filtering to e.g. "cell" then "Select 'Mean'
  only" checks just the cell Mean measurements; filtered-out rows keep their state.
- Spatial-graph overlay: **a multi-image run now asks about the dense/large overlay ONCE
  for the whole set instead of once per image**. The decision is made up front and applied
  to every image; after the run, a single dialog lists the average connections per cell
  for each image plus the run mean.
- The **Results window can now be minimized / maximized** -- it is a normal decorated
  window instead of a JavaFX dialog (which could not minimize).
- **Spatial distribution ("Spatial Scatter") no longer overlays multiple images.** Cells
  from different images share no coordinate frame, so a multi-image run now renders one
  spatial plot PER IMAGE and the Results tab shows an **image dropdown** to pick which one
  to view (single-image runs are unchanged). Per-image spatial PNGs are named/saved safely
  on all platforms.

### Changed

- The **Cluster Explainer** tab now shows a prominent "EXPERIMENTAL / UNTESTED" banner at
  the top: its LLM-based suggestions are unvalidated hints, to be confirmed against the
  marker evidence.

## [0.9.0] -- 2026-07-03

### Added

- **Export clustered cells for the VEST 3D viewer.** New menu item "Export clustered
  cells for VEST (3D viewer)...". Writes a self-contained bundle -- `embedding.csv`
  (`filename,x,y,z,cluster`) plus an `images/` folder of per-cell crop PNGs -- that the
  standalone [VEST](https://github.com/scads/vest) tool renders as an interactive 3D
  point cloud of your clustered cells. The 3D layout is a true 3-component embedding
  (UMAP / PCA / t-SNE) computed from the cells' marker measurements; cells are taken
  from the open image's `Cluster N` classes and drawn under a **global cell budget**
  (Low/Medium/High presets, default Low, with count-scaled warnings) spread across
  clusters by abundance with a **per-class floor** (default 30) so class imbalance never
  hides a cluster. Two sampling modes: **Stratified** (default -- seeded uniform-random
  within each cluster) and **Representative sketch (geosketch)**, a density-aware
  geometric sketch that also preserves rare structure *within* clusters (algorithm
  vendored from geosketch, Hie et al. 2019, MIT -- no new environment dependency; see
  REFERENCES.md and the `geosketch_select.py` header). A live estimate shows how many
  cells the current settings will export. All embedding knobs
  (method, normalization, sampling mode, global budget, min-per-class, crop scale, seed,
  UMAP neighbors/min_dist, t-SNE perplexity, percentile clip bounds) are exposed in the
  dialog (less-common ones under an "Advanced" section). This is a one-way export --
  VEST runs in a browser and does not navigate back into QuPath. Requires no new
  QP-CAT dependencies; the user installs VEST separately
  (`pip install vision-embedding-space-travelling`). A separate in-QuPath 3D navigator
  with click-to-cell is planned.

### Changed

- **Appose Java client bumped 0.11.0 -> 0.12.0.** Verified backward-compatible: the
  entire API surface QP-CAT uses is byte-identical, 0.12.0 is purely additive, and the
  wire protocol is unchanged so the Python worker stays at appose 0.11.0.

### Fixed

- Audit-driven robustness pass: closed leaked `ImageData`/`ImageServer` in every
  project-scope loop; atomic writes for saved results/configs; Ripley no longer reports
  zero-filled curves as a successful result; PCA embedding clamped to 2 components;
  autoencoder training no longer double-reads detections; GMM auto-threshold uses the
  real two-Gaussian crossing; co-occurrence interval derived from median NN distance;
  Appose init tears down a partially-started worker before the env wipe; several
  FX-thread / batch-YAML / hover-perf hardening fixes. See
  `claude-reports/archive/2026-07/2026-07-02_qpcat-code-audit-and-fixes.md`.

## [0.8.2] -- 2026-07-02

### Changed

- **Post-hoc spatial statistics now report in microns for calibrated images.** Cell
  coordinates are scaled by each image's pixel size (um/px) before analysis, so the
  graph radius, Ripley radii, co-occurrence intervals, and distances all come out in
  microns -- and are directly comparable across images (previously everything was in
  pixels). The "Radius" and "Delaunay max edge" inputs are now in microns; results,
  plot axes ("r (um)"), the summary table, the exported CSV, and the metadata JSON
  carry a per-window unit. Uncalibrated images fall back to pixels and are labeled
  as such. (The clustering flow's spatial graph is intentionally left in pixels --
  it feeds cluster labels, so changing its units would alter reproducibility.)

## [0.8.1] -- 2026-07-02

### Added

- **Apply cluster color palette (bulk, project-wide).** New menu item "Apply
  cluster color palette...". Recolors the `Cluster N` classes in one step from a
  chosen named palette -- tab20, tab10, Okabe-Ito (colorblind-safe), Set1, Dark2,
  Paired, or evenly-spaced "Distinct hues" for any cluster count. Because PathClass
  colors are QuPath-wide, the palette applies across every image the clusters were
  created from; all open viewers repaint at once. The target is the current
  `Cluster N` classes or a saved QP-CAT result (whose stored palette is updated too,
  so reopening it restores the palette). A live swatch preview shows the palette
  before applying.

## [0.8.0] -- 2026-07-01

Interactive spatial workflow additions from user testing feedback (Alex): manage
cluster colors, run spatial statistics inside ROIs without re-clustering, and
re-apply a saved result to detections. See REFERENCES.md (CytoMAP, Stoltzfus
et al. 2020) for the ROI-window spatial-analysis lineage.

### Added

- **Cluster color management.** The QuPath "Cluster N" PathClass color is now the
  single source of truth for cluster color. A collapsible "Cluster colors" panel
  in the Results window lets you edit each cluster's color; the change updates the
  image overlay and the interactive plots (embedding scatter, representative-cell
  swatches) live, with no re-run. QP-CAT seeds the canonical tab20 palette on the
  classes when it applies labels, and the palette is saved with the result and
  restored when you reopen it. A "Regenerate static plots" button (and an
  optional "Auto-regenerate static plots on color change" preference, with a
  notice while it runs) rebuilds the color-dependent matplotlib PNGs (embedding /
  spatial scatter) from cached data via a fast standalone task -- no re-cluster.
- **Spatial statistics on existing clusters (post-hoc, per image / per annotation
  across a project).** New menu item "Spatial statistics on existing clusters...".
  Runs Ripley K/L, co-occurrence, neighborhood enrichment, Geary's C and Moran's I
  over cells that already carry a classification -- no clustering/embedding is
  recomputed. Each analysis **window** (whole image, an annotation class, or a
  single annotation) is computed **independently with its own spatial graph**, so
  cells from different images/regions are never joined; results are compared
  per-window across the scope (current / all / selected images). Label source is
  the cells' current PathClass **or a saved QP-CAT result** (matched in memory by
  image id + centroid, without writing PathClasses). Analysis annotations are
  windows only (never reparent detections); Ignore/Necrosis-style classes can be
  excluded per image. Many windows open a summary table with per-window drill-in;
  every run auto-saves a long-format CSV + metadata JSON linked to the source
  result and per-window ROI identity under `<project>/qpcat/spatial_stats/`.
  Geary's C / Moran's I use the cells' marker measurements (coordinate / spatial /
  embedding / cluster columns and zero-variance columns are filtered out).
- **Apply a saved result to detections.** New menu item "Apply saved result to
  detections...". Writes a saved result's labels back onto detections, matching by
  source image id + centroid (robust to reordering; unmatched cells reported, never
  mislabeled). Applied classes are **namespaced by the result name** (`<result>:
  Cluster N`) so labels from different results coexist without colliding on a shared
  "Cluster N"; the saved palette and embedding are applied under that namespace. The
  pre-flight shows a **dry-run predicted match count** for the open image. Applies
  to the current image or every referenced image, and fires a hierarchy-changed
  event so labels appear without a manual "Reload data".

### Notes / limitations

- Each spatial-stats window uses its own graph (correct for multi-image); results
  are per-window, not pooled across images.
- Ripley K/L on an irregular annotation has no edge correction and uses a
  bounding-box intensity + unbounded-plane null, and graph neighbors are truncated
  at the ROI edge -- interpret K/L only at small radii relative to window size and
  do not compare across windows of different size/shape (documented in the guide).
- Co-occurrence is descriptive (squidpy runs no permutation/significance test); the
  misleading "permutations" label was removed from its output + plots.
- Spatial coordinates are in pixels; windows from images with different pixel
  calibration are not directly comparable.
- `Cluster N` remains a QuPath-wide shared class for the live clustering run; only
  applied saved results are namespaced. Broader per-run identity (stamping run_id on
  the clustering flow itself) is deferred.

## [0.7.1] -- 2026-06-29

### Fixed

- **Autoencoder "training" pre-run dialog no longer claims VAE training is
  CPU-bound.** That text predated GPU support; the env now ships the CUDA torch
  build and training uses the GPU when present. The dialog now says training uses
  the GPU when available (and is much slower on CPU) and points at the
  "Training on ..." status line for the actual device.
- **Clearer device logging** (`detect_device`): on a CPU fallback it distinguishes
  a CPU-only torch build from a CUDA build that cannot see a usable GPU, and it
  names the GPU + torch/CUDA versions when CUDA is used. The autoencoder reports
  the chosen device up front so a silent CPU fallback is obvious.

## [0.7.0] -- 2026-06-29

Closes the main gaps surfaced by reviewing the 2020 QuPath<->CytoMAP image.sc
guides against QP-CAT (gating on the embedding; physical-radius neighborhoods;
regions as QuPath objects; region connectivity). See REFERENCES.md (CytoMAP,
Stoltzfus et al. 2020).

### Added

- **Polygon gating on the embedding scatter -> select / classify cells.** The
  clustering Results "Embedding" tab gained a **Gate** tool: click to draw a
  polygon, double-click (or right-click) to close, Esc to cancel. Gated cells can
  be **selected in the open image** or **assigned a persistent classification**
  (e.g. "Gate 1") across **all** of their source images (saved per image, colors
  everywhere, survives reload). New `EmbeddingScatterPanel` gate mode +
  `GateApplier` (resolves cells by centroid, mirrors the project write-back loop)
  + shared `GateActionBar`.
- **New tool: "Plot & gate cells (2D)"** (Extensions > QP-CAT, after "Map cells in
  2D"). Plots cells across an image **scope** (Current / All / Specific, via the
  reusable picker) on either an existing 2D embedding (UMAP/t-SNE/PCA) or any two
  marker measurements (**biaxial**), colored by current classification, with the
  same gate/select/classify actions. Reads existing coordinates; for embeddings,
  run "Map cells in 2D" first. New `PlotAndGateDialog` + reusable `ScopeSection`.
- **Radius (micron) neighborhood windows** for cellular neighborhoods, alongside
  kNN. "Window by: Nearest neighbors (k) / Radius (um)" -- the radius window is
  the CytoMAP-style fixed physical neighborhood (density-aware, more
  interpretable). Microns are converted to pixels per image via pixel
  calibration (treated as pixels if uncalibrated).
- **Neighborhood id stored as a measurement** (`QPCAT CN`), NOT a classification:
  cellular neighborhoods no longer overwrite each cell's cell-type class (the
  input to the analysis). Color cells by neighborhood with Measure > Show
  measurement maps.
- **Neighborhood adjacency enrichment** for joint runs: a CN x CN
  **log2(observed/expected)** matrix of how often neighborhoods border each other,
  computed from the cell spatial-neighbor graph (NOT from any annotation). The
  observed/expected form divides out neighborhood frequency and centers at 0
  (>0 = more contact than expected, <0 = avoided); the heatmap hides the diagonal
  (within-CN contact always dominates) and uses a diverging colormap
  (`cn_neighborhood_adjacency.csv` + heatmap in the cohort results dialog).

- **Multiple gates / manual annotation.** After assigning a class, the gate stays
  on the plot as a labelled outline (stored in data coords, so it tracks zoom/pan)
  and resets for the next selection -- so you can hand-annotate many populations in
  turn without losing track of earlier gates. "Clear" drops the active gate;
  "Clear all" removes the outlines.
- **Click-to-center.** Clicking a point on any embedding scatter now centers the
  viewer on that cell (opening its image if needed) and selects it, not just
  selects-if-already-open.
- **Custom embedding names + overwrite warning.** Embeddings are written as
  `NAME1`/`NAME2` (default the method name). Compute/clustering dialogs now expose
  a **Name** field, so two runs (e.g. different settings) can coexist as
  `UMAP_k15_*` and `UMAP_k50_*` instead of silently overwriting; reusing a name
  prompts a confirm. "Plot & gate" lists **any** `*1/*2` coordinate pair present
  (including renamed ones) instead of a fixed UMAP/t-SNE/PCA list, and reports how
  many cells were skipped for missing coordinates.

### Changed (clustering UX)

- **Phase checklist instead of a single progress bar.** The clustering run now
  shows the phases it will actually execute (Load / Extract / Normalize /
  Compute embedding / Cluster / Spatial statistics / Generate plots / Apply --
  omitting any the config skips) and fills each in as it completes. Phase
  durations are very uneven, so "on phase: Cluster" reads far better than a bar
  that sits still then lurches. Driven by a phase token derived from the Python
  progress fractions (new `PhaseProgressPane`; phase channel kept separate from
  the status message so "Map cells in 2D" and the YAML batch are unaffected).
- **Settings lock during a run** so parameters can't be changed mid-run (Cancel
  stays live).
- **BANKSY note clarified** -- BANKSY is runnable from the Algorithm dropdown
  ("BANKSY (spatially-aware)"); the spatial-section note now points there.

### Fixed (cellular neighborhoods)

- **Live viewer now updates after a run.** A project-scope (joint) run was applied
  to detached `readImageData()` copies and saved to disk, so the open image showed
  nothing until a manual "Reload data". It now reuses the open image's live data
  (mirroring the clustering workflow), so neighborhood measurements appear at once.
- **Results dialog is non-modal** -- you can inspect the image (and the new
  measurement) while the cohort results are open.
- **Cell-type summary wraps** instead of overflowing off the right edge.

### Removed

- **Convex-hull region annotations dropped before release.** The opt-in "Create
  region annotations" feature produced giant overlapping convex hulls (a
  spatially pervasive neighborhood's "patch" connects across the whole tissue),
  so it was removed along with `RegionAnnotationBuilder`. Neighborhoods are shown
  by coloring cells (the `QPCAT CN` measurement); the cell-based adjacency output
  is unaffected.
- **"Add AI appearance features to cells..." (foundation-model feature
  extraction)** removed from the menu -- it saw little use and pulled in a heavy
  on-demand model download. The backend code is retained but unwired and can be
  reinstated on request; see HOW_TO_GUIDE "Removed features".

### Performance / internal

All output-preserving (verified numerically equivalent against the prior code on
synthetic data before adoption); no change to results or reproducibility.

- **Cellular-neighborhood region adjacency vectorized** (`cellular_neighborhoods.py`).
  The CN-CN border tally was a pure-Python double loop over every cell's neighbors;
  it is now a memory-bounded chunked `np.bincount` (numerically identical, incl. the
  diagonal and edge cases; ~10-20x faster on the tally). Chunked rather than a single
  bincount so cohorts of millions of cells do not materialize a giant edge array.
- **CN neighbor graph fit once per image and reused** between the windowing and
  region-adjacency passes (one `NearestNeighbors` fit per image instead of two;
  ~2-3x less NN work). Identical for sub-pixel float centroids; could differ only for
  exactly-tied integer coordinates.
- **Spatial-statistics per-cell loops vectorized** (`spatial_stats.py`): neighbor
  counts via `np.diff(indptr)`, CSR distance aggregates (mean/median/max/min) via
  segment-grouped `reduceat` + a lexsort median, and Delaunay per-vertex area
  aggregation via `np.add.at` / `np.maximum.at`. Exact match to the old loops
  (max abs diff ~1e-15); large speedups at high cell counts.
- **Foundation-model / autoencoder tile reads parallelized** (`ClusteringWorkflow`).
  Per-cell `readRegion` calls now run on a small bounded pool (disjoint output
  offsets, no locking). Falls back to sequential for small jobs. Concurrent reads
  are safe for the common large-image readers (verified against QuPath 0.7 source):
  BioFormats hands each call its own pooled reader under `synchronized(reader)`;
  OpenSlide relies on the native library's single-handle thread-safety; and
  `AbstractTileableImageServer` coalesces tiles through a concurrent cache.
- **Internal de-duplication:** the `tipLabel` helper (copy-pasted in 6 dialogs) is now
  one shared `UiLabels.tipLabel`; the inline image-scope block in the clustering and
  phenotyping dialogs now uses the shared `ScopeSection` control (behavior preserved,
  incl. the phenotyping scope tooltips and the batch-correction "all images" gating).

### Notes

- The gate writes a classification, so gating across a multi-image plot persists
  on every image -- arguably more useful than CytoMAP's transient selection.
- "Plot & gate" does not compute embeddings (use "Map cells in 2D" / clustering);
  it plots existing coordinates so it never needs the Python backend.

## [0.6.0] -- 2026-06-25

### Added

- **Joint cellular neighborhoods across a project (cohort analysis).** "Find
  cellular neighborhoods" gained a **Scope** (Current image / All project images /
  Specific images), reusing the shared image picker. A joint run builds spatial
  windows *within* each image (cells in different slides are never neighbors) but
  **pools the composition vectors and runs one k-means**, so a `QPCAT CN: <id>`
  means the same cell-type mixture in every image -- the prerequisite for
  comparing neighborhoods across samples (Goltsev 2018 / Schurch 2020 /
  imcRtools). Labels are written back and **saved to every selected image**, and
  each image gets a scope-explicit Workflow record noting the labels came from a
  joint run (informational, not runnable -- a single-image re-run would produce
  different labels).
- **Per-sample neighborhood proportions.** Joint runs produce a per-image
  CN-proportion table (`cn_per_sample_proportions.csv` + an image x CN heatmap)
  shown in a results dialog -- the table you compare across samples.
- **Group-by-condition comparison.** A **Group images by** image-metadata key
  (e.g. `treatment`) adds per-group mean proportions (`cn_per_group_proportions.csv`
  + a group x CN heatmap) for direct condition-vs-condition comparison.
- **Cell-type panel divergence check.** When scope images do not share the same
  cell-type classes, the run proceeds on the union of classes (keeping vectors
  comparable) but the results dialog flags which images have a divergent panel.
- Joint results land in `qpcat-cellular-neighborhoods/<run-id>/` under the
  project (CSVs, heatmap PNGs, `cn_RUN_INFO.txt`); an **Open results folder**
  button and a How-To link are in the results dialog.
- **Advanced embedding settings (t-SNE / UMAP) in the clustering dialog.** The
  Dimensionality Reduction section now exposes, per **currently selected** method,
  the parameters the backend already accepted but the GUI hid: **t-SNE**
  perplexity (beside the dropdown) plus learning_rate, iterations, and
  early_exaggeration under an **Advanced** expander; **UMAP** metric under
  Advanced; and a shared embedding **random seed** (was hardcoded to 42).
  Perplexity defaults to the existing Preferences value. These persist in the
  saved config (round-trip via **Load Config from file...**) and have YAML
  headless parity (`umap_metric`, `tsne_learning_rate`, `tsne_iterations`,
  `tsne_early_exaggeration`, `embedding_seed`). t-SNE perplexity is clamped below
  the cell count automatically. PCA still exposes nothing (the embedding is 2-D).

### Documentation

- New **Recipes (worked examples)** chapter in the How-To guide. First recipe:
  cluster *on* a UMAP / t-SNE embedding ("UMAP + HDBSCAN on UMAP1/UMAP2") via the
  existing two-step path (compute embedding, then cluster with only UMAP1/UMAP2
  selected, HDBSCAN, normalization None), with the seed/repro and over-splitting
  caveats. Cross-linked from "Computing Embeddings Only".

### Changed

- The cellular-neighborhood Python task (`cellular_neighborhoods.py`) now accepts
  optional `image_ids`/`image_names` (per-image windowing + per-sample
  proportions) and `group_labels`/`group_names` (per-group proportions). With
  none supplied it behaves exactly as before (single-image, global window).
- Corrected the prior framing that cellular neighborhoods are "single-image by
  design": only the spatial **window** is within-image; neighborhoods are now
  definable jointly across the cohort, which is the standard CODEX/imcRtools
  workflow.

## [0.5.1] -- 2026-06-24

### Fixed

- **Compute Thresholds now pools across the selected Scope (phenotyping).** With
  an "All project images" or "Specific images" scope, **Compute Thresholds**
  previously built its histograms and auto-gates from the **open image only**,
  even though the run normalizes and gates across all scope images together --
  so the gates you set could mismatch what the run actually applied. It now pools
  the cells of the chosen scope (all / subset), exactly like the run, so the
  thresholds match. Single-image scope is unchanged. (New
  `ClusteringWorkflow.computeThresholdsProject`, sharing one image-loading helper
  with `runPhenotypingProject` so both pool the same cells.)

### Audited (no change needed)

- Checked every QP-CAT tool for the same "preview computed on the current image
  only" mismatch. Clustering already pools across scope in-run; the autoencoder
  computes normalization across its training set and bakes it into the model
  checkpoint (reused on apply); zero-shot phenotyping, feature extraction, embedding,
  and cellular neighborhoods are single-image by design (no multi-image gating
  step). Phenotyping's Compute Thresholds (above) was the only gap.

## [0.5.0] -- 2026-06-24

### Added

- **Run clustering and phenotyping on a chosen subset of project images.** The
  **Scope** control now offers a third option, **Specific images...**, alongside
  *Current image* and *All project images*. Picking it opens a reusable image
  picker: a checkbox list of every project image with a **name filter**, a
  **metadata key/value filter**, and **Select all / Select none** (which act on
  whatever the filters currently show). Choose two images to test quickly, or one
  cohort/condition at a time, instead of being forced to run the whole project.
  The chosen images go through the existing multi-image path (cells combined +
  normalized together, results saved back per image).
- **Reusable `ProjectImageSelector` component.** The picker above is a
  self-contained, dependency-light JavaFX class (QuPath core + JavaFX only, no
  QP-CAT-specific imports) so it can be copied verbatim into any QuPath extension
  that needs a "run on a subset of the project" selector. Embed it as a node or
  pop it modally via `ProjectImageSelector.showDialog(...)`. Generalized from the
  image-selection pane in the QuIET export toolkit.

- **Reproducibility is now explicit and self-contained per run.** Every
  clustering run writes two files next to its auto-saved result:
  `<name>_config.json` (the exact configuration) and `<name>_RUN_INFO.txt` (a
  human-readable record of all parameters + how to reproduce). The results window
  gained an **Open results folder** button, the Run Clustering dialog gained a
  **Load Config from file...** button (reload any `<name>_config.json` to repeat a
  run -- pick the Scope, click Run), and a note by the Run button points at all
  this. A new How-To section 23 documents the four reproduction routes.
- **Workflow record now lands on every processed image, with explicit scope.**
  A multi-image (project / subset) clustering run previously recorded a Workflow
  step only on the open image; now **every** image it processed gets one. Each
  step states the scope, and for a joint run adds an explicit warning that the
  labels were computed *across N images* and that re-clustering this image alone
  would produce different labels. The step is an informational **record by
  design**, not a runnable command (an extension *could* embed a runnable command
  -- InstanSeg does -- but a naive re-run would silently re-cluster a single image
  when the original was multi-image; the record documents the scope instead). The
  multi-image scope label is also now accurate ("N project images" rather than
  always "Entire project").
- **Scope-safety warning when loading a config from a multi-image run.** Load
  Config from file now warns if the config came from a cross-image run: the image
  set is not stored, so you must set the Scope deliberately rather than
  accidentally re-running on the current image alone.
- **Joint multi-image clustering in the headless YAML batch (Linux servers).**
  The YAML batch gained `clustering.joint: true`, which clusters all of a
  project's resolved images **together** in one run -- globally consistent cluster
  IDs across images, the headless equivalent of the GUI's project scope -- instead
  of clustering each image independently (still the default). The image set comes
  from `scope.images`, so `images: all` clusters the whole project jointly and an
  explicit list/regex clusters a chosen **subset** jointly. The combined result is
  saved once under `result_name` (default `yaml_joint`) and labels + scope-aware
  Workflow records are written back to each image. Dispatched once per project;
  per-image steps (figure export) follow. See YAML_SCHEMA.md (`clustering.joint`).

## [0.4.1] -- 2026-06-23

Follow-up to 0.4.0 from a large BANKSY + spatial-statistics run (13k cells x 72 markers).

### Fixed

- **BANKSY no longer floods the Appose channel / risks stalling.** BANKSY prints a large volume of diagnostics via `print()`, which lands in Appose's stdout *protocol* channel (the `[SERVICE-0] <INVALID>` lines) and on a full pipe can stall the worker. The BANKSY pipeline calls are now wrapped in `redirect_stdout`, so the noise is suppressed while progress messages (sent outside the redirect) still get through.
- **Cluster marker log fold-changes are valid again.** Marker ranking runs on normalized data; under signed normalization (z-score / percentile) scanpy computed `log2` of negative means, producing `NaN` (the repeated `invalid value encountered in log2` warnings) so the logFC column was garbage. We now compute interpretable log2 fold-changes of mean **raw** intensity (cluster vs rest); the Wilcoxon scores and p-values (which drive the ranking) are unchanged. The noisy warning is also silenced.
- **Spatial statistics no longer deadlock (clustering hung indefinitely).** squidpy's neighborhood-enrichment / Ripley / Geary / co-occurrence permutation tests use numba (and joblib) parallel loops that **deadlock inside the Appose worker subprocess on Windows** -- a clustering run would wedge forever at `nhood_enrichment` with no way to recover but restarting QuPath. These spatial *permutation* statistics now run single-threaded (numba serialized for the section, `n_jobs=1`, progress bars off). This is scoped to the spatial stats only: clustering, UMAP, t-SNE, PCA and BANKSY keep full parallelism, so throughput on large clustering jobs is unaffected (threads give those stats a constant-factor speedup, not better scaling, and they are small-data/ROI tools anyway).
- **Neighborhood enrichment + Moran's I are no longer triggered uninvited.** They previously ran whenever spatial coordinates were present -- which is *always* true for BANKSY -- so every BANKSY run launched the (deadlock-prone) neighborhood-enrichment step even if you never enabled spatial analysis. They are now gated on the explicit "Neighborhood enrichment + Moran's I" choice.

### Added

- **Phenotyping now has a project-wide scope.** The phenotyping dialog gained the
  same **Scope** control as clustering: **Current image** (default) or
  **All project images**. With the project scope the same rules and gates are
  applied to every image, all cells are normalized together (global gating, so a
  `pos` threshold means the same thing across the project), labels are written
  back, and each image is saved. Markers and gates are read from the current
  image (consistent-panel assumption, as in multi-image clustering).
- **Find cellular neighborhoods (spatial niches).** A new command --
  `Extensions > QP-CAT > Find cellular neighborhoods (spatial niches)...` --
  groups cells by the *cell-type composition of their local window* rather than
  by their own measurements, surfacing recurring micro-environments (tumor-immune
  boundaries, stroma, lymphoid aggregates) on top of an existing cluster or
  phenotype column. For each cell it builds a window of the k nearest neighbors,
  turns it into a per-type fraction vector, and k-means-clusters the vectors into
  N neighborhoods; cells are classified `QPCAT CN: <id>`. This is the *scalable*
  spatial-niche path -- a nearest-neighbor tree plus a small k-means, O(n*k),
  single-process -- so it works on very large slides where the permutation-based
  spatial statistics do not. Optional CN x cell-type log2-enrichment heatmap; a
  busy indicator and a **Cancel** that applies no labels if cancelled before it
  finishes; provenance `run_id` / `params_hash` recorded in the Workflow history
  and audit log. Mirrors the neighborhood method of Goltsev et al. (Cell 2018)
  and Schurch et al. (Cell 2020) and the windowed-composition workflow of
  Windhager et al. (Nat Protoc 2023); distinct from BANKSY (expression-space
  kernel). See REFERENCES.md and How-To chapter 22.
- **Spatial-statistics time estimate + skip/cancel.** When spatial statistics are enabled, clustering first probes their cost on small subsamples (100 / 1000 / 2000 cells, shown as "Testing estimated time..."), extrapolates to the full cell count, and prompts with the estimate and three choices: **Run spatial stats**, **Skip spatial stats** (clustering still completes), or **Cancel run**. A **Cancel** button is also available throughout the run. Because results are only written to objects after the task finishes, cancelling -- before or during -- leaves the project untouched (no partial measurements). The clustering progress bar is now determinate (see below) so a long run reads as progress, not a hang.

### Changed

- **Representative-cell crops now use the image's display settings.** In the clustering Results "Representative cells" gallery, crops were read as raw pixels, so multichannel / fluorescence cells rendered as washed-out junk. They are now colorized with the image's brightness/contrast and channel settings -- the LIVE viewer display for the open image -- so they match what you see in the viewer. A new **"Update from viewer"** button re-renders the crops after you adjust the viewer (brightness/contrast/channels).
- **Warn before pushing a dense spatial-graph overlay.** When the graph averages more than ~4 connections per cell (kNN with k>4, or Delaunay at ~6), the viewer overlay renders as an unhelpful solid white mass -- and QP-CAT cannot yet colour-code edges or nodes to make it readable. The push now prompts with the average connections-per-cell and lets you decline the on-screen overlay; the graph and its measurements are still computed and saved either way. (The previous prompt only fired on a very high total edge count, so typical dense graphs whited out the view with no warning.)
- **Clearer phenotyping rule semantics (docs + dialog).** Clarified, in both the rules dialog and the How-To guide, that matching is **first-match-wins** (a cell matching several rules takes the topmost -- it is *not* marked Unknown for matching more than one) and that a rule is an **AND** of its conditions. The common surprise is spelled out: setting the other markers to `neg` makes a rule *exclusive*, so a cell positive for two markers matches neither single-marker rule and becomes "Unknown"; to label every cell positive for a marker, set only that marker to `pos` and leave the rest as `--`. No behavior change -- the matching logic was already correct (addresses issue #6, which was a rule-authoring/expectations mismatch). The phenotyping results summary now also breaks the **Unknown** bucket into *negative for all rule markers* / *positive for exactly one* / *positive for >= 2 markers*, so an over-strict rule set (a large "positive for >= 2" count) is obvious at a glance.
- **Phenotyping marker columns now have an explicit `ignore` state, and `--` means "unselected".** Following a user suggestion (issue #6), the per-marker dropdown offers `pos` / `neg` / `ignore` / `--`. `--` is the survey-style "not chosen yet" placeholder: Run Phenotyping prompts you to confirm any columns still left as `--` (they will be ignored), while `ignore` is the deliberate, silent choice. Both `--` and `ignore` leave the marker out of matching; only `pos`/`neg` gate.
- **Clustering now shows real, determinate progress.** Instead of a perpetually bouncing bar with a single static "Running spatial analysis..." label, the progress bar advances through the actual phases (normalize -> embed -> cluster -> marker ranking -> spatial graph -> neighborhood enrichment -> Moran's I -> Ripley -> Geary -> co-occurrence -> packaging), and the status text names the current step with cell/permutation counts -- e.g. "Computing Ripley K and L (1000 permutations on 13286 cells) -- this can take several minutes...". This makes long permutation-test phases (which are genuinely slow on large datasets) read as *working*, not hung.

## [0.4.0] -- 2026-06-22

Bug-fix release closing two user-reported issues (phenotyping thresholds #5, BANKSY #4) plus a systemic JavaFX spinner fix that affects every dialog.

### Fixed

- **Phenotyping auto-thresholding now respects user input (#5).** Four related bugs, all surfacing most clearly under `Normalization: None (raw values)`:
  - The histogram threshold spinner was hardcoded to a `[0, 5]` range, so any raw-intensity (or negative Z-score) threshold was silently clamped -- e.g. it parked at `5` and every auto-threshold method looked identical. The spinner range/step now adapt to each marker's actual data extent.
  - **Apply to All Markers** always applied the Triangle method regardless of the dropdown, because it read the first key of the thresholds map (always `triangle`) instead of the selected method. It now uses the method actually selected in the histogram panel.
  - Switching `Normalization` no longer overwrites the user's **Default gate** with the per-mode default; the value is preserved and only clamped into the new valid range.
  - The selected auto-threshold method is kept (and shown per-marker) when stepping between marker columns instead of resetting to `Manual`.
  - The rules table now seeds one starter rule when markers are selected. The per-marker gate spinners live in the column headers, but a JavaFX `TableView` with zero rows never shows its horizontal scrollbar -- so with many markers the off-screen columns (and their gates) were unreachable until you manually added a rule. A starter row makes every column scrollable immediately.
  - **Visible "busy" feedback** for phenotyping operations (Compute Thresholds, Run Phenotyping, Validate Channels). The progress bar lives at the bottom of a long scrolling dialog and was easy to miss -- e.g. Compute Thresholds takes a few seconds to compute and plot, and looked like nothing was happening. These now set a wait cursor (visible wherever the pointer is) and disable the triggering button (Compute Thresholds reads "Computing...") for the duration.
- **Editable spinners now commit typed values on focus loss (project-wide).** A long-standing JavaFX behaviour (JDK-8150946) means an editable `Spinner` only commits typed text when Enter is pressed; clicking a button (Run / Apply / Compute) moves focus away without committing, so the code read the previous value and the typed input was ignored. A new `SpinnerUtils.commitOnFocusLoss` helper is wired into all ~40 editable spinners across the clustering, autoencoder, feature-extraction, phenotyping, embedding, and figure-export dialogs.
- **BANKSY clustering works again (#4).** The code imported `run_banksy_search` from `banksy.run_banksy`, which does not exist in the published pybanksy 1.3.4 (`ImportError`). The BANKSY branch now drives pybanksy's documented low-level pipeline (`initialize_banksy` -> `generate_banksy_matrix` -> `pca_umap` -> `run_Leiden_partition`), validated against the real package. `k_geom`/`pca_dims` are capped to what the dataset supports.
- **Non-finite measurements no longer abort clustering (#4).** NaN/Inf values (e.g. a marker QuPath could not compute for some cells) caused `ValueError: Input contains NaN` in UMAP. Measurements are now imputed per-column with the column median before normalization, keeping every cell row-aligned with its spatial coordinates.
- **Spatial analysis no longer crashes with `No module named 'spatial_stats'`.** Task scripts run via `exec("<string>")`, so they have no `__file__` and the bundled sibling scripts are not on `sys.path`; `import spatial_stats` (spatial smoothing + spatial statistics) failed, and the old `__file__`-based fallback raised `NameError: name '__file__' is not defined`. `spatial_stats` is now registered as an importable module in the persistent Appose worker at init. No environment rebuild needed. This also reaches the headless / YAML-batch clustering path, which shares the same service.
- **Honest input-cell count in the failure audit log.** A failed clustering run logged `Input: 0 cells` (a hardcoded placeholder) instead of the real count; it now reports the current image's detection count.

### Changed

- **Find cell populations (clustering): the Measurements list now uses checkboxes plus a text filter.** Previously it was a multi-select list where a single plain click silently cleared every other selection. Each measurement now has its own checkbox (toggling one never affects the others), and a filter box above the list narrows it case-insensitively as you type. Checked items stay checked even while filtered out, so you can narrow, check, clear the filter, and repeat. "Select All"/"Select None" act on the currently shown rows; "Select 'Mean' only" still applies across all measurements.

## [0.3.9] -- 2026-06-19

Minor release. Every tool dialog now carries a "Help: Documentation" link to the HOW_TO_GUIDE chapter that describes it, so the docs are one click away from inside each tool.

### Added

- **Per-tool documentation links.** A shared `QpcatDocLinks.linkBar(anchor)` adds a compact, right-aligned "Help: Documentation" row at the top of each dialog, opening the relevant HOW_TO_GUIDE chapter in the browser. Wired into: Find cell populations (clustering), Map cells in 2D (embedding), Add AI appearance features (feature extraction), Classify cells by appearance (autoencoder), Rename or merge cell populations (cluster management), Export figures, and Set up analysis environment. The Rule-Based and Zero-Shot phenotyping dialogs (links added in 0.3.7) and the clustering results dialog (per-tab links) already had them, so every QP-CAT tool now links to its docs.

## [0.3.8] -- 2026-06-18

Minor release. Goal-first renaming and regrouping of the QP-CAT menu so each command says *why you'd use it* (the outcome), not which algorithm it is. Biologists/pathologists were skipping items like "Autoencoder Classifier" because the name described the technique, not the task.

### Changed

- **Menu items renamed to lead with the goal**, technique kept in parentheses:
  - Setup Clustering Environment -> **Set up analysis environment (first run)...** (it powers every tool, not just clustering)
  - Run Clustering... -> **Find cell populations (clustering)...**
  - Quick Cluster -> **Find cell populations (quick presets)**
  - Compute Embedding Only... -> **Map cells in 2D (UMAP / PCA / t-SNE)...**
  - Run Phenotyping... -> **Label cells by marker rules (phenotyping)...**
  - Zero-Shot Phenotyping (BiomedCLIP)... -> **Label cells from a text description (AI / zero-shot)...**
  - Extract Foundation Model Features... -> **Add AI appearance features to cells...**
  - Autoencoder Classifier... -> **Classify cells by appearance (deep learning)...**
  - Manage Clusters... -> **Rename or merge cell populations...**
  - Export AnnData (.h5ad)... -> **Export cells for Python / scanpy (AnnData)...**
  - Export Figures... -> **Export figures (batch)...**
  - Rebuild Clustering Environment -> **Rebuild analysis environment**
- **Menu regrouped by intent** with separators: explore (clustering / quick presets / 2D map) -> label (marker rules / text-AI) -> appearance (AI features / deep-learning classifier) -> manage & results -> export -> utilities & help. Previously phenotyping was separated from clustering by the quick-cluster submenu and the two AI tools sat mid-list.
- HOW_TO_GUIDE and YAML-batch troubleshooting updated to the new menu paths (section titles / anchors and in-dialog button names are unchanged).

## [0.3.7] -- 2026-06-17

Minor release. Phenotyping-dialog clarity fixes, plus per-tool documentation links and explicit image-type support across the phenotyping tools.

### Fixed

- **Marker columns in Run Phenotyping were indistinguishable.** `shortenMarkerName` returned only the channel segment, so selecting several statistics of one channel (e.g. `Cell: PCNA: Mean` and `Cell: PCNA: Median`) produced multiple identical `PCNA` column headers and the only way to tell them apart was the hover tooltip. Headers now show **channel + statistic** (e.g. `PCNA Mean`, `PCNA Median`, `Nucleus PCNA Max`); only a generic leading `Cell`/`Detection` compartment is dropped. The full QuPath name remains in the header tooltip.
- **Gate spinner range did not match the normalization.** The threshold spinners were hardcoded to `0.0-5.0` regardless of scaling -- so Min-Max/Percentile (which produce `[0, 1]`) let you type an out-of-range `5`, and Z-score (centered at 0) could not take a negative gate. Ranges are now normalization-aware: Min-Max / Percentile `0.0-1.0`, Z-score `-3.0 to 3.0`, None = raw units. Both the default-gate and per-marker spinners (and their bounds) update when you change normalization.

### Added

- **Prominent gate range/units banner + pos/neg legend.** The previously faint gray `[0,1]` hint is now a highlighted box that states, for the selected normalization, the valid gate range and that a cell is `pos` when its value is `>= the gate`. The rules section explains the columns (channel + statistic), the `pos` / `neg` / `--` choices, and where the gate spinner lives, and points to **Compute Thresholds** for data-driven gates.
- **Per-tool documentation links.** A new shared `QpcatDocLinks` helper adds a "Documentation" link (and, for phenotyping, an "Auto-thresholding" link) opening the relevant HOW_TO_GUIDE chapter. Wired into the Run Phenotyping and Zero-Shot Phenotyping dialogs; the clustering results dialog now shares the same base URL.
- **Explicit "supported image types" guidance in each dialog.** Rule-Based Phenotyping states it works on any image with per-cell intensity measurements (multiplex IF, fluorescence, brightfield/IHC, H&E after stain separation) because it reads measurements, not pixels. Zero-Shot Phenotyping states it scores RGB tile crops with BiomedCLIP -- best for brightfield H&E / IHC, with fluorescence/multiplex flagged as experimental (false-color RGB rendering is out-of-distribution).

### Docs

- HOW_TO_GUIDE chapters 6 and 9 gain "Supported image types" notes and the normalization-dependent gate-range explanation; chapter 9 now documents the actual prompt **table** (name + prompt columns) and settings, replacing the stale "text area, one per line" description.

## [0.3.6] -- 2026-06-17

Minor release. Clustering results are now always reloadable and every run is recorded, closing a gap where a bare clustering run (no analysis plots / no spatial statistics) silently left nothing on disk: the cluster labels were applied to the objects, but the rich results interface could not be reopened because the results dialog -- the only place with a "Save Results" button -- never appeared, so `qpcat/cluster_results/` stayed empty and "View Past Results" reported no saved data.

### Added

- **Auto-save every clustering / embedding run.** On a successful run the result is now persisted automatically to `<project>/qpcat/cluster_results/` with a timestamped, scope-tagged name (e.g. `auto_20260617_193235_leiden`), so it is always reopenable via Extensions > QPCAT > View Past Results -- no button click required. The previous manual "Save Results..." button remains as "Save a named copy..." for saving an additional, user-named copy.
- **Results dialog now always opens** after a run, even when no plots or spatial statistics were generated (previously gated on `hasPlots() || hasMarkerRankings() || hasSpatialAutocorr() || hasAnySpatialStats()`). Bare runs get a Summary tab plus the save-location footer.
- **Save-location footer** in the results dialog: a read-only, copyable field showing exactly where the result is stored on disk and this run's size (and, when viewing a past result, where it was loaded from + its size).
- **Native QuPath Workflow step.** Each run appends a `DefaultScriptableWorkflowStep` to the open image's command-history Workflow (the Workflow tab, exportable as a script), recording the algorithm, parameters, normalization, embedding, cluster/cell counts, and how to reopen the saved result. The existing per-project audit log under `qpcat/logs/` is unchanged.
- **Manage Saved Results dialog** (Extensions > QPCAT > Manage Saved Results...): a checkbox list of all saved results -- name, timestamp, summary, scope, origin (auto vs named), and per-result size -- with multi-select delete. The header shows the results folder path and its total on-disk size.
- **Over-5 warning per scope.** When more than five saved results accumulate for the same scope (a single image, or "Entire project" for project-wide runs), a notification points the user to "Manage saved results..." to prune old ones. Auto-saves are never deleted automatically -- removal is always the user's explicit choice.

### Notes

This release does not recover results from runs made before 0.3.6: only the cluster labels were persisted on those objects (not the embedding coordinates or marker rankings), so the rich interface for an old run cannot be reconstructed. Re-running clustering on the same objects with the same parameters reproduces an equivalent result (graph-based methods are deterministic given a fixed seed), and from 0.3.6 onward it auto-saves.

## [0.3.5] -- 2026-06-15

Patch release. Makes the Appose Python environment reproducible so an extension update installs the exact tested package versions instead of re-resolving against whatever conda-forge / PyPI published that day. This permanently closes the `pkg_resources` / `setuptools` failure family that recurred whenever the resolver floated `setuptools` to a `pkg_resources`-less 81+.

### Fixed

- **Environment no longer re-resolves on update (root cause of the recurring `No module named 'pkg_resources'`).** The env was rebuilt from scratch whenever `pixi.toml` changed (which an update does), so loose `>=` bounds let the resolver pull the day's latest. `setuptools` (a transitive dep, not one we list) drifted past 81, which removed `pkg_resources`, breaking the `squidpy -> spatialdata -> xarray_schema` import. v0.3.5 bundles a committed `pixi.lock` pinning the full transitive tree and installs the env with `pixi install --frozen`, so it installs the locked versions and never re-resolves. `setuptools` is also explicitly capped `>=65,<81` as a belt-and-suspenders bound.
- **`syncManifest` now stages the lockfile alongside the manifest** (it no longer deletes the lock to force a re-resolve), and the cause-chain detector that surfaces the Windows `os error 32` file-lock recovery steps now walks the full exception cause chain instead of only the top-level `pixi build failed` message, so it actually fires.

### Notes

Editing the on-disk `pixi.toml` by hand does not persist: the extension re-stages both `pixi.toml` and `pixi.lock` from the bundled jar resources on every launch (this is by design -- the bundled manifest is the source of truth). The fix is to run this version, not to edit the staged file. On first run after updating, delete the partially-built env (`~/.local/share/appose/qupath-qpcat/`, especially its `.pixi/` folder) so the new locked env builds clean.

## [0.3.4] -- 2026-05-31

Patch release. Closes the D1 known-limitation from v0.3.0 (project-clustering produced cross-image phantom neighbour counts in per-cell measurements) and adds a Windows file-lock detector that gives the user actionable recovery steps instead of a raw `pixi build failed` stack trace.

### Fixed

- **D1: project clustering per-cell aggregates were global, not per-image.** `MeasurementExtractor.extractMultiImage` concatenates per-image pixel coordinates into a single global array, so a cell at (100, 100) in image A and a cell at (100, 100) in image B became spatial neighbours in the global Delaunay / kNN graph. `SpatialGraphPayload.slice` correctly dropped cross-image *edges*, so the rendered overlay was always per-image-correct, but the per-cell `QPCAT spatial: Num neighbors` and `Mean / Median / Max / Min distance` were copied verbatim from the global aggregates -- they included the phantom edges. Fix: `slice()` now leaves per-cell aggregates null (with a Javadoc note explaining why), and `applySpatialGraphPayload` recomputes them per-image from the sliced edge COO + this image's centroids + this image's pixel calibration. Triangle areas (Delaunay-only) and component labels remain global-graph values on multi-image runs -- recomputing triangle areas would require per-image Delaunay re-triangulation, which is deferred to a future release. Single-image clustering is unchanged (bypasses `slice` entirely).

### Added

- **Windows file-lock recovery instructions when the Pixi build fails with `os error 32`.** Distinct failure mode from the `pkg_resources` / `xarray_schema` family v0.3.2 self-heals: Pixi cannot replace a file inside `.pixi/envs/default/Library/share/proj/proj.db` (or any other DB / SQLite file in the env) because another process is holding it open. Common causes: an orphan Java/Python process from the prior QuPath session, antivirus scanning the file, or an interrupted previous install. v0.3.4 detects the canonical "failed to link" + "os error 32" / "being used by another process" signature and emits a six-step PowerShell recovery script to the log + a short notification pointing at it. Does NOT auto-wipe -- the blocking process may still be writing to the env, and a mid-install wipe risks corruption.

### Notes

D1 fix is fully transparent: existing projects pick up correct per-cell aggregates on the next clustering run; no rerun-from-scratch needed unless you saved out measurements you want to recompute. The CHANGELOG known-limitation entry for D1 in v0.3.0 is now closed.

## [0.3.3] -- 2026-05-29

Patch release. Adds a one-click way to wipe the spatial-graph overlay from the current image.

### Added

- **`Extensions > QP-CAT > Utilities > Clear cell connections...`** -- removes every `PathObjectConnectionGroup` attached to the current image (QP-CAT's own overlay, a legacy QuPath core Delaunay Clustering run, or anything else that wrote to QuPath's `PathObjectConnections` slot) and clears QP-CAT's same-class filter stash. QuPath core has no built-in clear action -- the only way to drop these groups was to re-run cell detection (which discards the detections that carry the edges). Reports the number of groups and edges removed via an info notification, records a workflow step (`SpatialConnectionsScripts.clearConnections(getCurrentImageData())`), and writes a `SPATIAL OVERLAY CLEAR` row to the operation audit log.
- **Public scripting facade**: `SpatialConnectionsScripts.clearConnections(ImageData)` returns a `ClearResult` with `getNGroupsRemoved()` and `getNEdgesRemoved()` for batch scripts. See [Spatial graph overlay section](documentation/spatial-neighborhoods.md#the-viewer-overlay).

### Notes

The action is reversible -- re-running clustering with Viewer overlay enabled or clicking "Push to viewer now" on any saved result repopulates the connection group. The overlay payload lives in `ImageData` properties only; saved results on disk are untouched.

## [0.3.2] -- 2026-05-29

Patch release. Quick Delaunay learns to honor your preferences, gains a "(custom)..." sibling for per-invoke overrides, and auto-recovers from a class of stale-Pixi-env failures that v0.2.8's setuptools pin doesn't always reach.

### Added

- **`Extensions > QP-CAT > Quick Cluster > Quick Delaunay (custom)...`** -- a new sibling to the existing one-click Quick Delaunay. Pops a small two-field dialog (Distance threshold with unit auto-selected by the current image's pixel calibration + Limit edges to same class), then runs the same Leiden + Delaunay-smoothing code path with those overrides. Use the one-click `Quick Delaunay` for muscle-memory runs and `Quick Delaunay (custom)...` for per-tissue tweaks.
- **Auto-recovery from stale Pixi environments.** The init verify step now also imports `squidpy`, catching the `xarray_schema -> pkg_resources` failure (the well-known signature where the env's `pixi.toml` says `setuptools >= 65` but the resolved env never installed it). When detected, QP-CAT wipes `~/.local/share/appose/qupath-qpcat/.pixi/` + `pixi.lock` automatically and tells the user to restart QuPath; the next launch rebuilds the env cleanly. Other stale-env signatures covered: `No module named 'setuptools'`, `'xarray_schema'`, `'spatialdata'`, `'squidpy'`.

### Fixed

- **Quick Delaunay ignored `qpcat.spatial.delaunayMaxEdge*` and `qpcat.spatial.limitEdgesBySameClass` preferences** -- it hard-coded `delaunayMaxEdge = -1` (no pruning) and never applied the same-class filter even when the preference was set. Now reads both from `QpcatPreferences` (microns when the image is calibrated, pixels otherwise) and applies the same-class filter after the run via `SpatialConnectionsScripts.applySameClassFilter`. Configure once in `Edit > Preferences > QP-CAT: Run Clustering` and every subsequent Quick Delaunay run respects the values.

### Upgrade

If your Windows or macOS workstation is currently stuck on the `ModuleNotFoundError: No module named 'pkg_resources'` error from squidpy import, install v0.3.2 and launch QuPath. The init verify will catch the stale env, wipe it automatically, and ask you to restart -- second launch rebuilds and clustering works again.

Manual workaround (if for any reason the auto-wipe doesn't run): close QuPath, delete `~/.local/share/appose/qupath-qpcat/.pixi/` and `pixi.lock`, relaunch.

## [0.3.1] -- 2026-05-29

Patch release. Three coordinated fixes pulled from a v0.2.x training-run log: the VAE training pathway also dropped `Cluster N` labels (v0.2.10 only fixed the pie chart display path), residual `[TEST FEATURE]` strings the v0.2.8 cleanup missed, and two noisy Dask + scanpy FutureWarnings worth silencing in the Python console.

### Fixed

- **VAE training pathway dropped `Cluster N` detection classifications** even after the user explicitly opted into "Existing detection classifications." `ClusteringWorkflow.extractClassLabels` (the actual training-data extraction path) still carried the same `name.startsWith("Cluster ")` skip the v0.2.10 pie chart fix removed from `AutoencoderDialog.refreshClassDistribution`. Symptoms in the Python log: `Received N cells, 0 classes` / `Labeled: 0, Unlabeled: N, Classes: 0` even though the pie chart correctly showed the cluster classes. Drop the skip in the `useDetections` branch to match v0.2.10. The skip is retained in the Locked Annotations and Point Annotations branches where cluster annotations would be contamination.
- **Residual `[TEST FEATURE]` / `[TEST]` strings** in Python log messages (`train_autoencoder.py` module docstring + final "training complete" log; `infer_autoencoder.py` module docstring + final "inference complete" log), the menu item (`strings.properties` `menu.autoencoderClassifier`), the preference category name (`QpcatPreferences.CATEGORY_VAE`), and three Java comments / docstrings in `SetupQPCAT` and `ClusteringWorkflow`. The v0.2.8 cleanup only addressed the live dialog title / notification surface; these leaked through.

### Changed

- **Silenced two FutureWarnings** that fire on every Appose worker init and clutter the Python console without conveying anything actionable:
  - Dask `legacy DataFrame implementation is deprecated` -- now opts into `dataframe.query-planning = True` at init.
  - scanpy `__version__ is deprecated` -- warnings filter.
  Both wired in `init_services.py`. The Appose numpy / Windows hang warning is from Appose itself (https://github.com/apposed/appose/issues/23) and remains visible -- known harmless noise.

### Upgrade

No Appose env rebuild required. Both Python and Java changes ship inside the JAR (`init_services.py`, `train_autoencoder.py`, `infer_autoencoder.py` are JAR-bundled scripts loaded fresh from resources every task).

## [0.3.0] -- 2026-05-29

Minor release. Spatial graph overlay -- QP-CAT now writes its spatial neighbor graph back into QuPath's `PathObjectConnections` slot so the legacy **View -> Show object connections** menu item renders the kNN / Radius / Delaunay graphs that drive every Spatial Statistics call. Includes legacy Delaunay-clustering parity for per-cell node measurements, per-component aggregate measurements, the post-hoc same-class edge filter, and the micron-aware Delaunay edge-pruning threshold.

### Added

- **Spatial graph overlay** -- every Spatial Statistics run pushes the spatial neighbor graph (kNN, Radius, or Delaunay) to QuPath's `PathObjectConnections` slot so **View -> Show object connections** renders the edges. New "Viewer overlay" sub-section in the Run Clustering dialog's Spatial Statistics pane (default on; 250000-edge prompt threshold). Inspired by the image.sc Delauney-clustering thread (https://forum.image.sc/t/qupath-delauney-clustering/49959/5). See [HOW_TO_GUIDE chapter 21](documentation/spatial-neighborhoods.md#the-viewer-overlay), [BEST_PRACTICES](documentation/spatial-neighborhoods.md#when-the-overlay-helps), and [REFERENCES](documentation/references.md#spatial-graph-overlay-pathobjectconnections).
- **Per-cell node measurements** -- `QPCAT spatial: Num neighbors`, `QPCAT spatial: Mean / Median / Max / Min distance` written to every cell on every Spatial Statistics run (default on; toggle via `qpcat.spatial.writeNodeMeasurements`). For Delaunay graphs only, `QPCAT spatial: Mean / Max triangle area` are also written. Distances scale to microns when the image has pixel calibration; otherwise they stay in pixels (matching the v0.2.7 spatial-stats unit treatment). One-for-one drop-in for the legacy QuPath core Delaunay Clustering plugin's `Delaunay: ...` columns.
- **Per-component aggregate measurements** -- opt-in (default off, `qpcat.spatial.writeComponentMeasurements`). For each graph-connected component, writes `QPCAT component: size` and `QPCAT component: mean: <existing measurement>` to every cell in the component. Deliberately uses the `component` namespace to disambiguate from Leiden phenotype clusters; see the [Component vs Cluster](documentation/spatial-neighborhoods.md#component-vs-cluster-naming) worked example.
- **Limit edges to same class (post-hoc filter)** -- toggleable filter in the Viewer-overlay sub-section that rebuilds the displayed connections to within-class edges only. Mirrors the legacy plugin's `Limit by class` option but applied post-hoc so users can phenotype first, then filter, without re-running the graph build.
- **Micron-aware Delaunay max-edge threshold** -- new `qpcat.spatial.delaunayMaxEdgeUm` preference; the dialog shows the micron spinner on calibrated images and the existing pixel spinner on uncalibrated ones (decide-once at dialog open).
- **Push to viewer now** button on the Run Clustering dialog -- rebuilds the viewer overlay from the most recent saved spatial-stats result without re-running clustering. Useful when opening projects that pre-date v0.3 or after toggling the same-class filter.
- **Public Groovy scripting facade** at `qupath.ext.qpcat.scripting.SpatialConnectionsScripts` with `pushConnectionsToViewer(ImageData, String)` and `applySameClassFilter(ImageData, boolean)`. See [SCRIPTING.md](documentation/scripting.md#spatialconnectionsscripts).

### Changed

- **`spatial_graph_delaunay_max_edge` passed to Python is now resolved Java-side** -- the canonical micron value (`qpcat.spatial.delaunayMaxEdgeUm`) is converted to pixels using the current image's pixel calibration; on uncalibrated images the existing pixel preference still applies. Zero change to the Python contract.

### Fixed during pre-release testing

- F1: per-cell `QPCAT spatial:` distance + triangle-area columns now scale to microns when pixel calibration is present; unchanged in pixels when uncalibrated. Docs previously claimed micron-aware behaviour that the code did not implement.
- F2: edge-count prompt threshold (default 250000) now triggers an actual confirmation dialog when crossed. Previously it logged a warning and silently skipped the viewer push.
- F3: component-measurement feedback-loop guard now skips QP-CAT's other prefixes (UMAP, tSNE, PCA, Cluster, FM_, ZS_, AE_) in addition to `QPCAT spatial:` and `QPCAT component:`. Prevents nonsense `QPCAT component: mean: UMAP1` columns on rerun.
- F4: pushing a saved spatial-stats result that predates v0.3 (no edge COO on disk) now shows a clear warning instead of a misleading success notification.
- F5: `SpatialConnectionsScripts.pushConnectionsToViewer` and `applySameClassFilter` now write to the project-wide OperationLogger audit trail alongside the per-image workflow step.
- F8: "Push to viewer now" surfaces the saved-result name when one result is present and opens a picker when multiple results are saved. Previously silently iterated and picked the first.
- F9: same-class filter toggle now surfaces the edge-count change as a transient notification, with an explicit "cells may be un-classified" message when the filter empties the overlay.

### Known limitations

- The underlying QuPath `PathObjectConnections` API is marked `@Deprecated` in 0.7. QP-CAT uses it deliberately because the planned `DelaunayTools.Subdivision` replacement cannot represent kNN or Radius graphs. v0.3 ships an "uses today's API while it exists" overlay; the next major QuPath release that removes the deprecated API will need QP-CAT to ship either a custom overlay or wait for an `Subdivision` superset. See [HOW_TO_GUIDE chapter 21 -- API deprecation note](documentation/spatial-neighborhoods.md#api-deprecation-note).
- macOS and Windows have not yet been smoke-tested in v0.3; the release was developed and statically verified on Linux WSL2.
- Saved-result push-to-viewer in v0.3 attaches an empty connection group when the saved bundle predates the edge-COO write path (legacy `SavedClusteringResult` JSON does not yet persist the COO). Re-run clustering once on v0.3 to populate the new payload.
- Project clustering builds a single global spatial graph from concatenated per-image pixel coordinates. Cells at the same coordinate in different images can become spurious neighbours in the global graph; per-segment edges are filtered out by `SpatialGraphPayload.slice` but per-cell measurement aggregates remain global. Use single-image clustering for v0.3 if cross-image neighbours would distort your analysis. Targeted fix in v0.3.1.

## [0.2.10] -- 2026-05-28

Patch release. Results-dialog UX pass, Autoencoder preflight + cleanup, Quick Cluster Delaunay entry.

### Added

- **Heatmap, Dotplot, and Matrix Plot tabs are now adjacent** in the Results dialog (previously Dotplot / Matrix Plot landed several tabs later). The three expression-overview tabs each carry a "Compare expression views" hyperlink that opens a popup explaining when to use each (Heatmap for live exploration, Matrix Plot for figures, Dotplot when fraction-expressing matters).
- **"Documentation" hyperlink on every Results-dialog tab** opens the relevant subsection of the new `documentation/HOW_TO_GUIDE.md` Chapter 20 ("Results dialog reference"), which adds one subsection per tab.
- **Quick Cluster -> Quick Delaunay (Leiden + Delaunay smoothing)** menu entry runs Leiden clustering with spatial smoothing backed by a squidpy Delaunay graph. Useful as a one-click "graph-aware" alternative to Quick Leiden for users coming off QuPath core's legacy Delaunay clustering tool.
- **VAE training preflight checks** in the Autoencoder dialog:
  - One-time-per-session reminder that VAE training is CPU-bound and slow vs. QuPath's regular ML classifiers.
  - Confirmation prompt with diagnostic copy when the class-distribution scan returned zero labeled cells.
  - "Save before training?" prompt when the current image has unsaved hierarchy edits (offers to call `ProjectImageEntry.saveImageData`).
- **VAE temp-file cleanup**: dialog open sweeps `<project>/.qpcat_temp/qpcat_*.bin` files older than 1 hour. Catches orphan tile buffers from crashed training / apply / eval runs without touching files belonging to a concurrent run on another QuPath instance.

### Fixed

- **VAE classifier "Existing detection classifications" reported "No labeled cells found" when the project contained `Cluster N` classifications from a prior QP-CAT run.** The label scan dropped any class name starting with `Cluster ` even when the user had explicitly opted into using existing detection classes. The skip is retained in the Locked Annotations and Point Annotations paths (where cluster annotations would be contamination) and dropped from the existing-detection-classifications path.
- **PAGA Trajectory tab said "transcriptional similarity / transcriptionally distinct"**; QP-CAT is primarily used with fluorescent antibody / IF / IMC intensities, not scRNA-seq. Reworded to "expression similarity / distinct expression profiles".

### Changed

- **Autoencoder dialog parameter controls now lock during training, apply, and evaluate.** Spinners, combos, radios, and checkboxes bind their `disableProperty` to a new `trainingInProgress` `BooleanProperty`. Buttons keep their existing imperative `setDisable()` (their enable state depends on whether a trained model exists).

## [0.2.9] -- 2026-05-28

Patch release. Four Results-dialog bugs surfaced by v0.2.8 testing.

### Fixed

- **Marker Rankings tab rendered as a single line.** `scanpy.tl.rank_genes_groups` produces NaN/Inf `logfoldchanges` whenever a marker is absent from a comparison group; Python's `json.dumps` writes these as bare `NaN` / `Infinity` tokens, which Gson's strict parser rejects, and the catch fell back to returning the raw single-line JSON dump. Sanitized NaN/Inf to `null` Python-side (new `_sanitize_json_tree` helper, applied to `marker_rankings` and `spatial_autocorr` outputs), added Gson lenient parsing + null-safe formatting on the Java side as defense-in-depth (so existing saved results with the old NaN-emitting payloads still display), and bumped the TextArea `prefRowCount` to 30.
- **Dotplot and Matrix Plot outputs were drastically smaller than the Heatmap tab.** The plot-loading loop hardcoded `ImageView.setFitWidth(800)` for every PNG, which made `ScrollPane.setFitToWidth(true)` a no-op. Narrow-aspect plots (dotplot, matrixplot) ended up much shorter than wide-aspect plots (heatmap) at the same nominal width. Image-view width now binds to the ScrollPane viewport width with an 800 px floor, so every plot scales with the dialog.
- **Embedding Plot cluster colors disagreed with the interactive UMAP / embedding panel.** `pd.Categorical(cluster_labels_str)` without an explicit `categories=` argument defaulted to lexicographic order (`0, 1, 10, 11, 12, 13, 2, 3, ...`); scanpy then assigned palette colors in that order, while the interactive Java panel uses `CLUSTER_COLORS[cluster_id % 20]` (numeric). Pinned the Categorical's category order to numeric so both views agree.

## [0.2.8] -- 2026-05-28

Small patch release for remote-system testing. Fixes a Pixi env regression that blocked spatial-stats on Windows, plus an Autoencoder dialog polish pass.

### Fixed

- **Spatial-stats failed on Windows with `ModuleNotFoundError: No module named 'pkg_resources'`.** `xarray_schema` (transitive: `squidpy` -> `spatialdata` -> `xarray_schema`) still imports `pkg_resources` at module load, and modern Pixi envs do not preinstall `setuptools` (which provides it). Pinned `setuptools >= 65` in `pixi.toml`; `syncPixiToml()` detects the change and triggers a one-time incremental env rebuild on next launch.
- **Autoencoder dialog warning banner was unreadable in dark mode.** The "WARNING: Applying the classifier will REPLACE..." banner had a hardcoded pink background (`#F8D7DA`) but no explicit text color, so dark-theme default light-gray text washed out. Pinned `-fx-text-fill: #721C24` (the dark-red companion to the alert-danger background) so it reads cleanly in both themes.

### Changed

- **Dropped `[TEST]` / `[TEST FEATURE]` framing across the Autoencoder Cell Classifier dialog.** The classifier has been working well in practice; the experimental-feature signposting is no longer warranted. Affected surfaces: dialog title, header text, standalone yellow `TEST FEATURE` banner (removed entirely), Apply confirmation prompt, Save/Load/Evaluate dialog titles, and all six toast notifications (train ok/err, apply ok/err, save ok/err, load ok/err).

## [0.2.7] -- 2026-05-14

Four substantial features added since v0.2.4. All [Beta] markers reflect first-release scope; user feedback welcome.

### Added

- **Cluster Explainer (LLM) [Beta]** -- new tab on the cluster results dialog that turns each cluster's top-marker statistics into a plain-English phenotype suggestion with rationale. Anthropic Claude (BYO key, in-memory only, with a `QPCAT_ANTHROPIC_KEY` env-var fallback) and local Ollama are supported in v1; OpenAI is intentionally not supported. The full prompt + response are captured in the project audit log on every call, with `Authorization:` headers and `sk-ant-*` keys scrubbed on both the Java and Python sides before logging. Result rows are persisted to `SavedClusteringResult` so reopening past results does not re-pay the API call. Inspired by [OpenIMC](https://github.com/dean-tessone/OpenIMC). See [HOW_TO_GUIDE chapter 10](documentation/README.md), [BEST_PRACTICES](documentation/llm-explainer.md#when-it-is-worth-using), and [TROUBLESHOOTING_LLM_EXPLAINER.md](documentation/llm-explainer.md#troubleshooting).
- **Spatial Statistics Expansion** -- Ripley K/L (dual-panel chart with Poisson null overlay), Geary's C, and co-occurrence (pairwise + one-vs-rest), all backed by squidpy. Explicit graph constructors -- kNN (default), Radius, Delaunay -- replace the previous hidden defaults; the same graph backs every post-clustering statistic so results are apples-to-apples. BANKSY keeps its own internal neighbor model. Adaptive permutation defaults (1000 / 100 / 50 by cell count) with override via the `qpcat.spatial.permutations` preference. Matplotlib PNG output gated by `qpcat.spatial.persistPlots` (default `true`) so the Multi-Figure Batch Export dialog can pick them up. Public Groovy-callable scripting facades at `qupath.ext.qpcat.scripting.SpatialGraphScripts` and `SpatialStatsScripts`. Inspired by [OpenIMC](https://github.com/dean-tessone/OpenIMC). See [HOW_TO_GUIDE chapter 17](documentation/spatial-statistics.md), [BEST_PRACTICES](documentation/spatial-statistics.md#which-statistic-answers-which-question), and [SCRIPTING.md](documentation/scripting.md#spatialstatsscripts).
- **Multi-Figure Batch Export** -- new **Extensions > QP-CAT > Export Figures...** dialog. Pick images, plot kinds, format (PNG or TIFF), DPI, output directory, and a filename pattern with `{image}` / `{plot}` / `{result_name}` / `{date}` / `{ext}` tokens. Image-subset selection is mandatory (current / all / checkbox-list-of-images). Saved matplotlib plots (dotplot, matrix plot, PAGA, stacked violin, scanpy embedding, neighborhood enrichment, spatial scatter, Ripley K/L, Geary's C, co-occurrence) export headlessly; JavaFX-only kinds (heatmap canvas, embedding scatter canvas, autoencoder pie, histogram) require the interactive dialog. SVG / PDF / EPS are deferred to v1.1. Public Groovy facade at `qupath.ext.qpcat.scripting.FigureExportScripts`. Inspired by [OpenIMC](https://github.com/dean-tessone/OpenIMC). See [HOW_TO_GUIDE chapter 18](documentation/exporting.md#figure-export), [BEST_PRACTICES](documentation/exporting.md#when-to-batch-export), and [SCRIPTING.md `FigureExportScripts`](documentation/scripting.md#figureexportscripts).
- **YAML Headless Batch** -- the first headless-mode feature in QP-CAT. Run clustering + phenotyping + spatial-stats + figure-export from a single YAML config via QuPath's `script` subcommand: `QuPath script qpcat_batch.groovy --args=<config.yaml>`. `--args=--dry-run` validates the schema + scope without dispatching work. The schema (`version: "1.0"`) covers `audit`, `scope`, `clustering`, `phenotyping` (with optional `llm_explainer`), `spatial_stats`, `figure_export`, `on_error`, and `workers`. The `figure_export.figures` slug `ripley` is shorthand that expands to both `ripley_k` and `ripley_l`. 18 of 21 validation error codes implemented in v1 (3 deferred to v1.1: marker-not-found, ambiguous-project, override-out-of-scope). Workers > 1 warns and coerces to 1 in v1. Public Groovy facade at `qupath.ext.qpcat.scripting.YamlBatchScripts`. Inspired by [OpenIMC](https://github.com/dean-tessone/OpenIMC)'s `openimc workflow <config.yaml>` command. See [HOW_TO_GUIDE chapter 19](documentation/batch.md#running-one), [YAML_SCHEMA.md](documentation/yaml-reference.md), [TROUBLESHOOTING_YAML_BATCH.md](documentation/batch.md#when-it-fails), [BEST_PRACTICES](documentation/batch.md#when-to-use-a-batch-instead-of-the-dialog), and [SCRIPTING.md `YamlBatchScripts`](documentation/scripting.md#yamlbatchscripts).

### Changed

- Python environment version bumped to `0.2.6` (the Appose env version, distinct from the extension version). The pixi.toml gained two pure-Python dependencies (`anthropic`, `requests`) for the LLM explainer; Appose performs a one-time incremental rebuild (~30 seconds to 2 minutes) on first launch after upgrade -- the full ~1.5-2.5 GB clustering env is not re-downloaded.
- Anthropic default model strings updated to `claude-sonnet-4-5` (default) and `claude-opus-4-7` (dropdown alternative); reflected throughout the dialog and docs.

### Documentation

- New files: `documentation/SCRIPTING.md`, `documentation/YAML_SCHEMA.md`, `documentation/TROUBLESHOOTING_LLM_EXPLAINER.md`, `documentation/TROUBLESHOOTING_YAML_BATCH.md`.
- Updated files: `README.md`, `documentation/HOW_TO_GUIDE.md` (new chapters 10, 17, 18, 19), `documentation/BEST_PRACTICES.md` (new sections for LLM explainer, spatial stats, batch figure export, YAML batch), `documentation/REFERENCES.md` (Ripley 1976, Geary 1954, Delaunay 1934, expanded squidpy entry).

### Known limitations

- macOS and Windows have not yet been smoke-tested in v1; the release was developed and statically verified on Linux.
- Headless phenotyping is deferred to v1.1 (the YAML batch surfaces a WARN row per image).
- The headless figure-export path is inline-parallel to `BatchFigureExporter`; v1.1 will fold it into the single path.
- JavaFX-source plot rows in the batch-export dialog are visible-but-disabled with a `(GUI-only -- not exportable in v1)` tag.
- Several smaller persona-test findings deferred to v1.1: Groovy scripting beyond the spatial-stats / figure-export / YAML-batch surfaces, CMD+Enter on macOS, `QPCAT_ANTHROPIC_KEY_FILE` fallback, per-cluster async LLM calls.

## [0.2.4] -- 2025

The last release before the v0.2.7 feature wave. See the [GitHub release notes](https://github.com/uw-loci/qupath-extension-cell-analysis-tools/releases/tag/v0.2.4) for the changeset.
