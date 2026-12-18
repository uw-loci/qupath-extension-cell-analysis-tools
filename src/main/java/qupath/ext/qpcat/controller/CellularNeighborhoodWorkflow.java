package qupath.ext.qpcat.controller;

import org.apposed.appose.NDArray;
import org.apposed.appose.Service.ResponseType;
import org.apposed.appose.Service.Task;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import qupath.ext.qpcat.model.AreaLevelSpec;
import qupath.ext.qpcat.model.CnWindow;
import qupath.ext.qpcat.service.ApposeClusteringService;
import qupath.ext.qpcat.service.CsvText;
import qupath.ext.qpcat.service.AreaResolver;
import qupath.ext.qpcat.service.SkippedImages;
import qupath.ext.qpcat.service.CellClasses;
import qupath.ext.qpcat.service.DetectionSelector;
import qupath.ext.qpcat.service.InputAudit;
import qupath.ext.qpcat.service.InputChecks;
import qupath.ext.qpcat.service.MeasurementExtractor;
import qupath.ext.qpcat.service.OperationLogger;
import qupath.ext.qpcat.service.PixelSizes;
import qupath.ext.qpcat.service.QpcatPaths;
import qupath.ext.qpcat.service.ResultApplier;
import qupath.lib.gui.QuPathGUI;
import qupath.lib.images.ImageData;
import qupath.lib.images.servers.ImageServer;
import qupath.lib.objects.PathObject;
import qupath.lib.objects.hierarchy.PathObjectHierarchy;
import qupath.lib.plugins.workflow.DefaultScriptableWorkflowStep;
import qupath.lib.projects.ProjectImageEntry;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javafx.application.Platform;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Cellular-neighborhood (CN) analysis: groups cells by the COMPOSITION of their
 * local spatial window rather than by their own measurements. For each cell it
 * takes the existing categorical label (a cluster or phenotype), builds a window
 * of the k nearest neighbors, turns the window into a cell-type fraction vector,
 * and k-means-clusters those vectors into N neighborhoods. Each cell's
 * neighborhood id is written as the measurement {@code "QPCAT CN"}, leaving the
 * cell-type classification (the analysis input) intact.
 *
 * <p>This is the scalable "default-A" spatial niche analysis -- O(n*k) with a
 * KD/Ball-tree neighbor search plus a small k-means, single-process, no
 * permutation machinery. It mirrors the neighborhood method of Goltsev et al.
 * (Cell 2018) and Schurch et al. (Cell 2020); see the Python script header and
 * references.md. It is distinct from BANKSY (expression-space kernel), which
 * QP-CAT offers as a clustering algorithm.</p>
 *
 * <p>The single-image entry point ({@link #run}) must be called off the JavaFX
 * application thread; it pushes the hierarchy-change event back onto FX.</p>
 */
public class CellularNeighborhoodWorkflow {

    private static final Logger logger = LoggerFactory.getLogger(CellularNeighborhoodWorkflow.class);


    private final QuPathGUI qupath;

    private volatile Task currentTask;
    private volatile boolean cancelled;

    public CellularNeighborhoodWorkflow(QuPathGUI qupath) {
        this.qupath = qupath;
    }

    /** Request cancellation of an in-flight run; no labels are applied if it
     *  is canceled before the apply step. Best-effort. */
    public void requestCancel() {
        cancelled = true;
        Task t = currentTask;
        if (t != null) {
            try {
                t.cancel();
            } catch (Exception ignored) {
                // best-effort
            }
        }
    }

    public boolean wasCancelled() {
        return cancelled;
    }

    /** Immutable summary returned to the dialog. */
    public static final class CnResult {
        private final boolean applied;
        private final int nNeighborhoods;
        private final int nCells;
        private final String countsJson;
        private final String heatmapPath;
        private final String runId;
        private final String paramsHash;

        CnResult(boolean applied, int nNeighborhoods, int nCells, String countsJson,
                 String heatmapPath, String runId, String paramsHash) {
            this.applied = applied;
            this.nNeighborhoods = nNeighborhoods;
            this.nCells = nCells;
            this.countsJson = countsJson;
            this.heatmapPath = heatmapPath;
            this.runId = runId;
            this.paramsHash = paramsHash;
        }

        public boolean isApplied() { return applied; }
        public int getNNeighborhoods() { return nNeighborhoods; }
        public int getNCells() { return nCells; }
        public String getCountsJson() { return countsJson; }
        public String getHeatmapPath() { return heatmapPath; }
        public String getRunId() { return runId; }
        public String getParamsHash() { return paramsHash; }

        private List<String> notes = List.of();

        /** What the run says about the data (e.g. fewer neighborhoods found than requested). */
        public List<String> getNotes() { return notes; }

        CnResult withNotes(List<String> n) {
            this.notes = n == null ? List.of() : List.copyOf(n);
            return this;
        }
    }

    /** Immutable summary returned for a joint multi-image (cohort) run. */
    public static final class CnProjectResult {
        private final boolean applied;
        private final int nNeighborhoods;
        private final int totalCells;
        private final int nImages;
        private final String resultsDir;
        private final String enrichmentHeatmapPath;
        private final String perSampleHeatmapPath;
        private final String groupHeatmapPath;
        private final String regionAdjacencyHeatmapPath;
        private final String perSampleJson;
        private final String groupJson;
        private final String regionAdjacencyJson;
        private final String divergenceWarning;
        private final String runId;
        private final String paramsHash;

        CnProjectResult(boolean applied, int nNeighborhoods, int totalCells, int nImages,
                        String resultsDir, String enrichmentHeatmapPath,
                        String perSampleHeatmapPath, String groupHeatmapPath,
                        String regionAdjacencyHeatmapPath,
                        String perSampleJson, String groupJson, String regionAdjacencyJson,
                        String divergenceWarning, String runId, String paramsHash) {
            this.applied = applied;
            this.nNeighborhoods = nNeighborhoods;
            this.totalCells = totalCells;
            this.nImages = nImages;
            this.resultsDir = resultsDir;
            this.enrichmentHeatmapPath = enrichmentHeatmapPath;
            this.perSampleHeatmapPath = perSampleHeatmapPath;
            this.groupHeatmapPath = groupHeatmapPath;
            this.regionAdjacencyHeatmapPath = regionAdjacencyHeatmapPath;
            this.perSampleJson = perSampleJson;
            this.groupJson = groupJson;
            this.regionAdjacencyJson = regionAdjacencyJson;
            this.divergenceWarning = divergenceWarning;
            this.runId = runId;
            this.paramsHash = paramsHash;
        }

        public boolean isApplied() { return applied; }
        public int getNNeighborhoods() { return nNeighborhoods; }
        public int getTotalCells() { return totalCells; }
        public int getNImages() { return nImages; }
        public String getResultsDir() { return resultsDir; }
        public String getEnrichmentHeatmapPath() { return enrichmentHeatmapPath; }
        public String getPerSampleHeatmapPath() { return perSampleHeatmapPath; }
        public String getGroupHeatmapPath() { return groupHeatmapPath; }
        public String getRegionAdjacencyHeatmapPath() { return regionAdjacencyHeatmapPath; }
        public String getPerSampleJson() { return perSampleJson; }
        public String getGroupJson() { return groupJson; }
        public String getRegionAdjacencyJson() { return regionAdjacencyJson; }
        /** Non-null when scope images do not share the same cell-type class set. */
        public String getDivergenceWarning() { return divergenceWarning; }

        private List<String> notes = List.of();

        /** What the run says about the data (e.g. fewer neighborhoods found than requested). */
        public List<String> getNotes() { return notes; }

        CnProjectResult withNotes(List<String> n) {
            this.notes = n == null ? List.of() : List.copyOf(n);
            return this;
        }
        public String getRunId() { return runId; }
        public String getParamsHash() { return paramsHash; }
    }

    /**
     * Run cellular-neighborhood analysis on the current image's detections.
     *
     * @param window          how each cell's window is defined
     * @param nNeighborhoods  number of neighborhoods for k-means
     * @param seed            random seed for k-means reproducibility
     * @param generateHeatmap render the CN x cell-type enrichment heatmap PNG
     * @param progress        optional progress callback (may be null)
     * @return summary of the run; {@link CnResult#isApplied()} is false if canceled
     * @throws IOException on extraction / Python failure
     */
    public CnResult run(CnWindow window, int nNeighborhoods, int seed,
                        boolean generateHeatmap,
                        List<AreaLevelSpec> areaLevels,
                        Consumer<String> progress) throws IOException {
        long startTime = System.currentTimeMillis();
        cancelled = false;

        ImageData<BufferedImage> imageData = qupath.getImageData();
        if (imageData == null) {
            throw new IOException("No image is open");
        }
        double pxUm = PixelSizes.umOrNaN(imageData.getServer());
        if (window.radiusMode()) {
            requirePixelSizes(List.of(
                    new PixelSizes.NamedPixelSize(imageNameOf(imageData), pxUm)));
        }
        PathObjectHierarchy hierarchy = imageData.getHierarchy();
        List<PathObject> detections = DetectionSelector.filterToCellsWhenPresent(
                hierarchy.getDetectionObjects(), "neighborhoods");
        if (detections.isEmpty()) {
            throw new IOException("No detection objects found. Run cell detection first.");
        }
        InputAudit audit = InputAudit.of(InputAudit.Workflow.CELLULAR_NEIGHBORHOODS).spatial(true);
        audit.addImage(openEntryId(imageData), imageNameOf(imageData), detections,
                imageData.getServer());
        InputAudit.InputReport input = audit.report().requireAccepted();

        // Read the existing categorical column from detection classifications.
        report(progress, "Reading cell types...");
        List<String> classKeys = new ArrayList<>();
        int[] typeLabels = readCategoricalLabels(detections, classKeys);
        long distinctRealClasses = classKeys.stream().filter(Objects::nonNull).count();
        List<String> classNames = new ArrayList<>(
                CellClasses.labelsFor(classKeys, CellClasses.UNCLASSIFIED_DISPLAY));
        if (distinctRealClasses < 2) {
            throw new IOException(
                    "Cellular neighborhoods need an existing cell-type column with at "
                    + "least two classes.\nFound " + distinctRealClasses + " class(es). "
                    + "Run clustering or phenotyping first, then run this.");
        }

        int nCells = detections.size();
        logger.info("Cellular neighborhoods: {} cells, {} cell-type classes",
                nCells, classNames.size());

        // Provenance.
        String runId = UUID.randomUUID().toString();
        String paramsHash = Integer.toHexString(
                java.util.Objects.hash(window.kNeighbors(), nNeighborhoods, seed, classNames,
                        window.radiusMode(), window.radiusMicrons()));

        if (cancelled) {
            return new CnResult(false, 0, nCells, "{}", "", runId, paramsHash);
        }

        // Build inputs and run the Python task.
        report(progress, "Sending " + nCells + " cells to Python...");
        Path heatmapDir = null;
        if (generateHeatmap) {
            try {
                heatmapDir = Files.createTempDirectory("qpcat-cn-");
            } catch (IOException e) {
                logger.warn("Could not create heatmap directory: {}", e.getMessage());
            }
        }
        final Path heatmapDirFinal = heatmapDir;

        Map<String, Object> resultMap = taskResultOrNullWhenCanceled(() ->
                executeTask(detections, typeLabels, classNames, window.kNeighbors(),
                        nNeighborhoods, seed, generateHeatmap, heatmapDirFinal,
                        window.radiusMode(), window.radiusMicrons(),
                        window.radiusMode() ? new double[]{pxUm} : null,
                        areaLevels, imageNameOf(imageData), imageData.getHierarchy(),
                        progress));
        if (resultMap == null) {
            report(progress, "Canceled -- no labels were applied.");
            return new CnResult(false, 0, nCells, "{}", "", runId, paramsHash);
        }

        int[] cnLabels = (int[]) resultMap.get("labels");
        int actualCn = (Integer) resultMap.get("n_neighborhoods");
        String countsJson = (String) resultMap.get("counts");
        String heatmapPath = (String) resultMap.getOrDefault("heatmap_path", "");

        // Honor a cancel that arrived during the Python run: write nothing.
        if (cancelled) {
            report(progress, "Canceled -- no labels were applied.");
            return new CnResult(false, actualCn, nCells, countsJson, "", runId, paramsHash);
        }

        // Store the neighborhood id as a MEASUREMENT, leaving each cell's
        // classification (the cell-type input to the analysis) intact. Color by
        // neighborhood with QuPath's measurement maps ("QPCAT CN").
        report(progress, "Applying neighborhood measurement...");
        new ResultApplier().applyNeighborhoodMeasurement(detections, cnLabels,
                ResultApplier.NEIGHBORHOOD_MEASUREMENT);

        Platform.runLater(() -> {
            ImageData<BufferedImage> current = qupath.getImageData();
            if (current != null) {
                current.getHierarchy().fireHierarchyChangedEvent(this);
            }
        });

        recordWorkflowStep(imageData, window, nNeighborhoods, actualCn, nCells,
                classNames.size(), runId, paramsHash);

        long elapsed = System.currentTimeMillis() - startTime;
        String completeMsg = "Cellular neighborhoods complete: " + actualCn
                + " neighborhoods over " + nCells + " cells.";
        report(progress, completeMsg);
        OperationLogger.getInstance().logOperation("CELLULAR NEIGHBORHOODS",
                Map.of("window", window.detail(),
                       "n_neighborhoods", String.valueOf(nNeighborhoods),
                       "cell_type_classes", String.valueOf(classNames.size()),
                       "cells", String.valueOf(nCells),
                       "run_id", runId,
                       "params_hash", paramsHash),
                completeMsg, elapsed);

        return new CnResult(true, actualCn, nCells, countsJson, heatmapPath, runId, paramsHash)
                .withNotes(withInputNotes(input, notesOf(resultMap)));
    }

    /** A project image loaded for a joint CN run: entry, data, detections. */
    private static final class LoadedImage {
        final ProjectImageEntry<BufferedImage> entry;
        final ImageData<BufferedImage> imageData;
        final List<PathObject> detections;
        // true when we opened this ImageData via readImageData() (must be closed);
        // false for the live open image, which the GUI owns.
        final boolean owned;
        LoadedImage(ProjectImageEntry<BufferedImage> entry,
                    ImageData<BufferedImage> imageData, List<PathObject> detections,
                    boolean owned) {
            this.entry = entry;
            this.imageData = imageData;
            this.detections = detections;
            this.owned = owned;
        }
    }

    /** Close the native reader behind each LoadedImage we opened via readImageData(). */
    private static void closeLoaded(List<LoadedImage> loaded) {
        for (LoadedImage li : loaded) {
            if (li != null && li.owned && li.imageData != null) {
                try {
                    li.imageData.getServer().close();
                } catch (Exception e) {
                    logger.warn("Failed to close image reader for {}: {}",
                            li.entry.getImageName(), e.getMessage());
                }
            }
        }
    }

    /**
     * Run JOINT cellular-neighborhood analysis across several project images.
     *
     * <p>Spatial windows are built independently within each image (cells in
     * different slides are never neighbors), the composition vectors are pooled,
     * and ONE k-means defines the neighborhoods so a {@code QPCAT CN} measurement value
     * means the same cell-type mixture in every image -- the prerequisite for
     * comparing per-sample CN proportions across the cohort (Goltsev 2018 /
     * Schurch 2020 / imcRtools). Labels are written back and saved per image, a
     * Workflow record is added to each, and the per-sample (and, when
     * {@code groupMetadataKey} is set, per-group) proportion tables + heatmaps
     * are written to a results folder under the project.</p>
     *
     * <p>The cell-type column is unioned across the scope images; if some images
     * carry classes others do not, the run still proceeds (the union keeps the
     * vectors comparable) but {@link CnProjectResult#getDivergenceWarning()} is
     * set so the dialog can flag the inconsistent panel.</p>
     *
     * @param imageEntries     project images to include
     * @param window           how each cell's window is defined
     * @param nNeighborhoods   number of neighborhoods for the joint k-means
     * @param seed             random seed for k-means reproducibility
     * @param generateHeatmap  render the enrichment + proportion heatmaps
     * @param groupMetadataKey image-metadata key to group images by (null = none)
     * @param progress         optional progress callback
     */
    public CnProjectResult runProject(List<ProjectImageEntry<BufferedImage>> imageEntries,
                                      CnWindow window, int nNeighborhoods, int seed,
                                      boolean generateHeatmap, String groupMetadataKey,
                                      List<AreaLevelSpec> areaLevels,
                                      Consumer<String> progress) throws IOException {
        long startTime = System.currentTimeMillis();
        cancelled = false;

        if (imageEntries == null || imageEntries.isEmpty()) {
            throw new IOException("No project images selected.");
        }

        ImageData<BufferedImage> openData = qupath.getImageData();
        ProjectImageEntry<BufferedImage> openEntry =
                (qupath.getProject() != null && openData != null)
                        ? qupath.getProject().getEntry(openData) : null;

        // A radius is in microns: refuse before loading anything if an image has no pixel size.
        if (window.radiusMode()) {
            report(progress, "Checking pixel sizes of " + imageEntries.size() + " images...");
            requirePixelSizes(readPixelSizes(imageEntries, openEntry, openData));
        }

        // 1. Load detections per image; skip images that fail or have none.
        report(progress, "Loading detections from " + imageEntries.size() + " images...");
        List<LoadedImage> loaded = new ArrayList<>();
        SkippedImages unreadable = new SkippedImages();
        // Reuse the LIVE ImageData for the currently-open image so applied CN
        // labels and region annotations appear in the viewer immediately. A
        // detached readImageData() copy is written to disk only, which forces the
        // user to "Reload data" to see anything (the bug this guards against).
        for (int idx = 0; idx < imageEntries.size(); idx++) {
            ProjectImageEntry<BufferedImage> entry = imageEntries.get(idx);
            report(progress, "Loading image " + (idx + 1) + "/" + imageEntries.size()
                    + ": " + entry.getImageName());
            boolean isOpenImage = openEntry != null && openEntry.equals(entry);
            ImageData<BufferedImage> imageData;
            try {
                imageData = isOpenImage ? openData : entry.readImageData();
            } catch (Exception e) {
                unreadable.unreadable(logger, entry.getImageName(), e);
                continue;
            }
            List<PathObject> dets = new ArrayList<>(imageData.getHierarchy().getDetectionObjects());
            if (dets.isEmpty()) {
                // Close the detached copy; a skipped image is never added to
                // `loaded`, so nothing else will. Never close the LIVE open image.
                if (!isOpenImage) {
                    ClusteringWorkflow.closeReadImageData(imageData);
                }
                logger.info("Skipping {} - no detections", entry.getImageName());
                continue;
            }
            dets = DetectionSelector.filterToCellsWhenPresent(dets, entry.getImageName());
            loaded.add(new LoadedImage(entry, imageData, dets, !isOpenImage));
            logger.info("Loaded {} detections from {}", dets.size(), entry.getImageName());
        }
        if (loaded.isEmpty()) {
            throw new IOException("No detection objects found in any selected image. "
                    + "Run cell detection (and clustering/phenotyping) first.");
        }
        try {

        // The cells as loaded, checked once before any work.
        InputAudit audit = InputAudit.of(InputAudit.Workflow.CELLULAR_NEIGHBORHOODS).spatial(true);
        for (LoadedImage li : loaded) {
            audit.addImage(li.entry.getID(), li.entry.getImageName(), li.detections,
                    li.imageData.getServer());
        }
        InputAudit.InputReport input = audit.report().requireAccepted();
        Map<String, Integer> dupNames = InputChecks.duplicateNames(
                loaded.stream().map(li -> li.entry.getImageName()).toList());

        // 2. Union the cell-type class set across all images; flag divergence.
        report(progress, "Unifying cell-type classes across images...");
        // Keyed by class name with null for "no class", which no real class can
        // equal; the word shown for it is chosen once every name is known.
        LinkedHashSet<String> globalKeys = new LinkedHashSet<>();
        Map<String, LinkedHashSet<String>> perImageKeys = new LinkedHashMap<>();
        for (LoadedImage li : loaded) {
            LinkedHashSet<String> here = new LinkedHashSet<>();
            for (PathObject det : li.detections) {
                here.add(CellClasses.nameOf(det));
            }
            perImageKeys.put(InputChecks.imageLabel(li.entry.getImageName(), li.entry.getID(),
                    dupNames), here);
            globalKeys.addAll(here);
        }
        List<String> classKeys = new ArrayList<>(globalKeys);
        List<String> classNames = new ArrayList<>(
                CellClasses.labelsFor(classKeys, CellClasses.UNCLASSIFIED_DISPLAY));
        long realClasses = classKeys.stream().filter(Objects::nonNull).count();
        if (realClasses < 2) {
            throw new IOException("Cellular neighborhoods need an existing cell-type column "
                    + "with at least two classes across the selected images.\nFound "
                    + realClasses + ". Run clustering or phenotyping on these images first.");
        }
        Map<String, LinkedHashSet<String>> perImageClasses = new LinkedHashMap<>();
        perImageKeys.forEach((image, keys) -> {
            LinkedHashSet<String> labels = new LinkedHashSet<>();
            for (String key : keys) labels.add(classNames.get(classKeys.indexOf(key)));
            perImageClasses.put(image, labels);
        });
        String divergenceWarning = buildDivergenceWarning(perImageClasses,
                new LinkedHashSet<>(classNames));

        // 3. Build combined arrays with per-image segment ids.
        int totalCells = loaded.stream().mapToInt(li -> li.detections.size()).sum();
        double[][] coords = new double[totalCells][2];
        int[] typeLabels = new int[totalCells];
        int[] imageIds = new int[totalCells];
        List<String> imageNames = new ArrayList<>(loaded.size());
        double[] pixelSizes = new double[loaded.size()];
        int pos = 0;
        for (int imgIdx = 0; imgIdx < loaded.size(); imgIdx++) {
            LoadedImage li = loaded.get(imgIdx);
            imageNames.add(li.entry.getImageName());
            pixelSizes[imgIdx] = PixelSizes.umOrNaN(li.imageData.getServer());
            if (window.radiusMode()) {
                requirePixelSizes(List.of(new PixelSizes.NamedPixelSize(
                        li.entry.getImageName(), pixelSizes[imgIdx])));
            }
            for (PathObject det : li.detections) {
                var roi = det.getROI();
                coords[pos][0] = roi.getCentroidX();
                coords[pos][1] = roi.getCentroidY();
                typeLabels[pos] = classKeys.indexOf(CellClasses.nameOf(det));
                imageIds[pos] = imgIdx;
                pos++;
            }
        }

        // 4. Optional grouping by an image-metadata key (work "B").
        int[] groupLabels = null;
        List<String> groupNames = null;
        if (groupMetadataKey != null && !groupMetadataKey.isBlank()) {
            LinkedHashMap<String, Integer> valueToIdx = new LinkedHashMap<>();
            groupLabels = new int[loaded.size()];
            for (int imgIdx = 0; imgIdx < loaded.size(); imgIdx++) {
                String val = readMetadata(loaded.get(imgIdx).entry, groupMetadataKey);
                if (val == null || val.isBlank()) val = "(unset)";
                groupLabels[imgIdx] = valueToIdx.computeIfAbsent(val, v -> valueToIdx.size());
            }
            groupNames = new ArrayList<>(valueToIdx.keySet());
        }

        String runId = UUID.randomUUID().toString();
        String paramsHash = Integer.toHexString(java.util.Objects.hash(
                window.kNeighbors(), nNeighborhoods, seed, classNames, imageNames,
                groupMetadataKey, window.radiusMode(), window.radiusMicrons()));

        if (cancelled) {
            return new CnProjectResult(false, 0, totalCells, loaded.size(), null,
                    "", "", "", "", "", "", "", divergenceWarning, runId, paramsHash);
        }

        // 5. Results folder under the project (heatmaps + tables land here).
        Path resultsDir = createResultsDir(runId, window, nNeighborhoods);

        // 6. Run the joint Python task.
        report(progress, "Sending " + totalCells + " cells from " + loaded.size()
                + " images to Python...");
        // Independent areas across the whole cohort. Built from the SAME
        // concatenated detection order the coords were built from, so
        // areaIds[i] describes coords[i] by construction.
        List<PathObject> allDetections = new ArrayList<>(totalCells);
        for (LoadedImage li : loaded) {
            allDetections.addAll(li.detections);
        }
        AreaResolver.AreaAssignment cohortAreas = null;
        if (AreaLevelSpec.hasSubImageLevels(areaLevels)) {
            List<PathObjectHierarchy> hierarchies = new ArrayList<>(loaded.size());
            for (LoadedImage li : loaded) {
                hierarchies.add(li.imageData.getHierarchy());
            }
            cohortAreas = AreaResolver.resolve(
                    allDetections, imageIds, imageNames, hierarchies, areaLevels);
        }
        final int[] areaIdsF = cohortAreas == null ? null : cohortAreas.getAreaIds();
        final List<String> areaNamesF = cohortAreas == null
                ? null : cohortAreas.getAreaNames();

        final int[] groupLabelsF = groupLabels;
        final List<String> groupNamesF = groupNames;
        Map<String, Object> resultMap = taskResultOrNullWhenCanceled(() ->
                runCnTask(coords, typeLabels, classNames, window.kNeighbors(), nNeighborhoods,
                        seed, generateHeatmap, resultsDir, imageIds, imageNames,
                        groupLabelsF, groupNamesF, window.radiusMode(),
                        window.radiusMicrons(), window.radiusMode() ? pixelSizes : null,
                        areaIdsF, areaNamesF, progress));
        if (resultMap == null) {
            report(progress, "Canceled -- no labels were applied.");
            return new CnProjectResult(false, 0, totalCells, loaded.size(), null,
                    "", "", "", "", "", "", "", divergenceWarning, runId, paramsHash);
        }

        int[] cnLabels = (int[]) resultMap.get("labels");
        int actualCn = (Integer) resultMap.get("n_neighborhoods");
        String enrichmentHeatmap = (String) resultMap.getOrDefault("heatmap_path", "");
        String perSampleHeatmap = (String) resultMap.getOrDefault("per_sample_heatmap_path", "");
        String groupHeatmap = (String) resultMap.getOrDefault("group_heatmap_path", "");
        String perSampleJson = (String) resultMap.getOrDefault("per_sample_json", "");
        String groupJson = (String) resultMap.getOrDefault("group_json", "");
        String adjacencyJson = (String) resultMap.getOrDefault("region_adjacency_json", "");
        String adjacencyHeatmap = (String) resultMap.getOrDefault("region_adjacency_heatmap_path", "");

        if (cancelled) {
            report(progress, "Canceled -- no labels were applied.");
            return new CnProjectResult(false, actualCn, totalCells, loaded.size(),
                    safePath(resultsDir), "", "", "", "", "", "", "", divergenceWarning,
                    runId, paramsHash);
        }

        // 7. Store the neighborhood id as a MEASUREMENT per image (leaving the
        //    cell-type classification intact), save, and record a Workflow step.
        report(progress, "Applying neighborhood measurement to " + loaded.size() + " images...");
        ResultApplier applier = new ResultApplier();
        int start = 0;
        for (LoadedImage li : loaded) {
            int end = start + li.detections.size();
            int[] segLabels = new int[end - start];
            System.arraycopy(cnLabels, start, segLabels, 0, end - start);
            applier.applyNeighborhoodMeasurement(li.detections, segLabels,
                    ResultApplier.NEIGHBORHOOD_MEASUREMENT);
            recordProjectWorkflowStep(li.imageData, window, nNeighborhoods, actualCn,
                    li.detections.size(), totalCells, loaded.size(), classNames.size(),
                    runId, paramsHash);
            try {
                li.entry.saveImageData(li.imageData);
                logger.info("Saved CN labels for {} ({} cells)",
                        li.entry.getImageName(), li.detections.size());
            } catch (Exception e) {
                logger.error("Failed to save image data for {}: {}",
                        li.entry.getImageName(), e.getMessage());
            }
            report(progress, "Saved results for " + li.entry.getImageName());
            start = end;
        }

        // Refresh the currently open image if it was one of the processed ones.
        Platform.runLater(() -> {
            ImageData<BufferedImage> current = qupath.getImageData();
            if (current != null) {
                current.getHierarchy().fireHierarchyChangedEvent(this);
            }
        });

        // 8. Write the cohort tables + a run-info file next to the heatmaps.
        writeCohortTables(resultsDir, perSampleJson, groupJson, adjacencyJson, runId, paramsHash,
                window, nNeighborhoods, actualCn, totalCells, loaded.size(),
                classNames, groupMetadataKey, divergenceWarning, unreadable.appendTo(input.notices()));

        long elapsed = System.currentTimeMillis() - startTime;
        String completeMsg = "Joint cellular neighborhoods complete: " + actualCn
                + " neighborhoods over " + totalCells + " cells across " + loaded.size()
                + " images." + (unreadable.isEmpty() ? "" : " " + unreadable.note());
        report(progress, completeMsg);
        OperationLogger.getInstance().logOperation("CELLULAR NEIGHBORHOODS (project)",
                Map.of("window", window.detail(),
                       "n_neighborhoods", String.valueOf(nNeighborhoods),
                       "cell_type_classes", String.valueOf(classNames.size()),
                       "images", String.valueOf(loaded.size()),
                       "cells", String.valueOf(totalCells),
                       "group_by", groupMetadataKey == null ? "(none)" : groupMetadataKey,
                       "run_id", runId,
                       "params_hash", paramsHash),
                completeMsg, elapsed);

        return new CnProjectResult(true, actualCn, totalCells, loaded.size(),
                safePath(resultsDir), enrichmentHeatmap, perSampleHeatmap, groupHeatmap,
                adjacencyHeatmap, perSampleJson, groupJson, adjacencyJson,
                divergenceWarning, runId, paramsHash)
                .withNotes(unreadable.appendTo(AreaResolver.AreaAssignment.withOverlapNote(
                        withInputNotes(input, notesOf(resultMap)), cohortAreas, null)));
        } finally {
            // Close every ImageData we read ourselves; leave the live open image alone.
            closeLoaded(loaded);
        }
    }

    /** The audit's notices first, then the worker's notes. */
    private static List<String> withInputNotes(InputAudit.InputReport input, List<String> notes) {
        List<String> all = new ArrayList<>(input.notices());
        all.addAll(notes);
        return all;
    }

    /** The open image's project entry id, or null. */
    private String openEntryId(ImageData<BufferedImage> imageData) {
        var project = qupath.getProject();
        var entry = project == null ? null : project.getEntry(imageData);
        return entry == null ? null : entry.getID();
    }

    @SuppressWarnings("unchecked")
    private static List<String> notesOf(Map<String, Object> resultMap) {
        Object n = resultMap.get("notes");
        return n instanceof List<?> ? (List<String>) n : List.of();
    }

    /**
     * The script's "notes" output (a JSON list of sentences), each logged at WARN.
     *
     * @param raw the output value, or null when the script sent none
     * @return the sentences; empty when there are none
     */
    static List<String> parseNotes(Object raw) {
        List<String> notes = new ArrayList<>();
        if (raw == null) return notes;
        try {
            for (var e : JsonParser.parseString(String.valueOf(raw)).getAsJsonArray()) {
                notes.add(e.getAsString());
            }
        } catch (Exception e) {
            logger.warn("Could not read the cellular-neighborhood notes: {}", e.getMessage());
        }
        for (String note : notes) logger.warn("Cellular neighborhoods: {}", note);
        return notes;
    }

    /** Build a human-readable warning if images do not share the same class set. */
    private static String buildDivergenceWarning(
            Map<String, LinkedHashSet<String>> perImageClasses, LinkedHashSet<String> global) {
        List<String> diverging = new ArrayList<>();
        for (Map.Entry<String, LinkedHashSet<String>> e : perImageClasses.entrySet()) {
            if (!e.getValue().containsAll(global)) {
                LinkedHashSet<String> missing = new LinkedHashSet<>(global);
                missing.removeAll(e.getValue());
                diverging.add(e.getKey() + " (missing: " + String.join(", ", missing) + ")");
            }
        }
        if (diverging.isEmpty()) return null;
        return "Cell-type panels differ across images. The union of "
                + global.size() + " classes is used so composition vectors stay comparable, "
                + "but proportions for absent classes will read as zero in those images:\n  "
                + String.join("\n  ", diverging.stream().limit(8).toList())
                + (diverging.size() > 8 ? "\n  ... (" + (diverging.size() - 8) + " more)" : "");
    }

    private static String readMetadata(ProjectImageEntry<BufferedImage> entry, String key) {
        try {
            Map<String, String> meta = entry.getMetadata();
            return meta == null ? null : meta.get(key);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Folder for one run's tables and figures, under {@code qpcat/cellular_neighborhoods}.
     * <p>
     * Named by timestamp and settings rather than by a slice of the run's UUID, which told
     * a reader nothing about when the run happened or what it was. The UUID stays in
     * {@code cn_RUN_INFO.txt} as the join key to the operation log.
     *
     * @param runId          the run's UUID, used only to break a same-second collision
     * @param window         the window definition, part of the folder name
     * @param nNeighborhoods requested neighborhood count, part of the folder name
     * @return the created directory, or a temp directory if the project has no path
     */
    private Path createResultsDir(String runId, CnWindow window, int nNeighborhoods) {
        try {
            if (qupath != null && qupath.getProject() != null
                    && qupath.getProject().getPath() != null) {
                String folder = QpcatPaths.cnRunFolderName(
                        java.time.LocalDateTime.now(), window, nNeighborhoods);
                Path parent = qupath.getProject().getPath().getParent()
                        .resolve(QpcatPaths.CELLULAR_NEIGHBORHOODS);
                Path base = parent.resolve(folder);
                if (Files.exists(base)) {
                    // Two runs in the same second with the same settings.
                    base = parent.resolve(folder + "_" + runId.substring(0, Math.min(4, runId.length())));
                }
                Files.createDirectories(base);
                return base;
            }
        } catch (Exception e) {
            logger.warn("Could not create project results dir: {}", e.getMessage());
        }
        try {
            return Files.createTempDirectory("qpcat-cn-");
        } catch (IOException e) {
            logger.warn("Could not create temp results dir: {}", e.getMessage());
            return null;
        }
    }

    private static String safePath(Path p) {
        return p == null ? null : p.toString();
    }

    /**
     * Read a categorical label index per detection from its PathClass.
     * Unclassified cells (null / null-class) form a category of their own so every
     * cell contributes to a window. Populates {@code classKeys} with the class
     * names in first-seen order, null standing for "no class".
     */
    private static int[] readCategoricalLabels(List<PathObject> detections,
                                               List<String> classKeys) {
        LinkedHashSet<String> unique = new LinkedHashSet<>();
        String[] assigned = new String[detections.size()];
        for (int i = 0; i < detections.size(); i++) {
            String name = CellClasses.nameOf(detections.get(i));
            assigned[i] = name;
            unique.add(name);
        }
        classKeys.addAll(unique);
        List<String> nameList = new ArrayList<>(classKeys);
        int[] labels = new int[detections.size()];
        for (int i = 0; i < detections.size(); i++) {
            labels[i] = nameList.indexOf(assigned[i]);
        }
        return labels;
    }

    private Map<String, Object> executeTask(List<PathObject> detections,
                                            int[] typeLabels, List<String> classNames,
                                            int kNeighbors, int nNeighborhoods, int seed,
                                            boolean generateHeatmap, Path heatmapDir,
                                            boolean radiusMode, double radiusMicrons,
                                            double[] pixelSizesUm,
                                            List<AreaLevelSpec> areaLevels,
                                            String imageName,
                                            PathObjectHierarchy hierarchy,
                                            Consumer<String> progress) throws IOException {
        double[][] centroids = MeasurementExtractor.extractCentroids(detections);
        // A single image can still hold several independent areas -- a TMA, or
        // a slide carrying more than one section -- so this resolves them even
        // though there is only one image.
        AreaResolver.AreaAssignment areas = resolveAreas(detections, areaLevels, imageName, hierarchy);
        return runCnTask(centroids, typeLabels, classNames, kNeighbors, nNeighborhoods,
                seed, generateHeatmap, heatmapDir, null, null, null, null,
                radiusMode, radiusMicrons, pixelSizesUm,
                areas == null ? null : areas.getAreaIds(),
                areas == null ? null : areas.getAreaNames(),
                progress);
    }

    /**
     * Resolves independent areas for a single image's detections, or null when
     * the configured levels cannot split below the image level.
     * <p>
     * Returning null keeps {@code area_ids} off the wire entirely, so an
     * ordinary single-section run takes exactly the previous Python path.
     */
    private static AreaResolver.AreaAssignment resolveAreas(
            List<PathObject> detections, List<AreaLevelSpec> areaLevels,
            String imageName, PathObjectHierarchy hierarchy) {
        if (areaLevels == null || !AreaLevelSpec.hasSubImageLevels(areaLevels)) {
            return null;
        }
        return AreaResolver.resolve(detections, (int[]) null,
                List.of(imageName == null ? "Current image" : imageName),
                List.of(hierarchy), areaLevels);
    }

    /** Best-effort display name for an open image. */
    private static String imageNameOf(ImageData<BufferedImage> imageData) {
        try {
            String name = imageData.getServer().getMetadata().getName();
            if (name != null && !name.isBlank()) return name;
        } catch (Exception ignored) {
            // fall through
        }
        return "Current image";
    }

    /**
     * Pixel size of each entry, read from its image server without loading its
     * objects. An entry whose server cannot be opened is left out: the run skips it.
     */
    private static List<PixelSizes.NamedPixelSize> readPixelSizes(
            List<ProjectImageEntry<BufferedImage>> entries,
            ProjectImageEntry<BufferedImage> openEntry, ImageData<BufferedImage> openData) {
        List<PixelSizes.NamedPixelSize> sizes = new ArrayList<>(entries.size());
        for (ProjectImageEntry<BufferedImage> entry : entries) {
            if (openEntry != null && openEntry.equals(entry)) {
                sizes.add(new PixelSizes.NamedPixelSize(entry.getImageName(),
                        PixelSizes.umOrNaN(openData.getServer())));
                continue;
            }
            try (ImageServer<BufferedImage> server = entry.getServerBuilder().build()) {
                sizes.add(new PixelSizes.NamedPixelSize(entry.getImageName(),
                        PixelSizes.umOrNaN(server)));
            } catch (Exception e) {
                logger.warn("Could not open {} to read its pixel size: {}",
                        entry.getImageName(), e.getMessage());
            }
        }
        return sizes;
    }

    /** Refuse a radius-window run when an image has no pixel size. */
    private static void requirePixelSizes(List<PixelSizes.NamedPixelSize> sizes) throws IOException {
        String refusal = PixelSizes.refusalMessage(
                "A radius window is in microns, so it", PixelSizes.uncalibrated(sizes));
        if (refusal != null) {
            throw new PixelSizes.MissingPixelSizeException(refusal
                    + "\nOr choose the Nearest neighbors (k) window, which needs no pixel size.");
        }
    }

    /**
     * Run the {@code cellular_neighborhoods} Python task on prebuilt arrays.
     * The {@code imageIds}/{@code imageNames}/{@code groupLabels}/{@code groupNames}
     * inputs are optional: pass them for joint multi-image (cohort) runs so the
     * windows are built per-image, neighborhoods are clustered jointly, and the
     * per-sample / per-group proportion summaries are produced. Pass nulls for a
     * single-image run.
     *
     * @param coords      cell XY centroids, {@code [nCells][2]}
     * @param typeLabels  per-cell cell-type index into {@code classNames}
     * @param imageIds    per-cell source-image index (null = single image)
     * @param imageNames  display name per image index (null when single image)
     * @param groupLabels per-image group index (null = no grouping)
     * @param groupNames  display name per group index (null when no grouping)
     */
    private Map<String, Object> runCnTask(double[][] coords, int[] typeLabels,
                                          List<String> classNames, int kNeighbors,
                                          int nNeighborhoods, int seed, boolean generateHeatmap,
                                          Path outputDir, int[] imageIds, List<String> imageNames,
                                          int[] groupLabels, List<String> groupNames,
                                          boolean radiusMode, double radiusMicrons,
                                          double[] pixelSizesUm,
                                          int[] areaIds, List<String> areaNames,
                                          Consumer<String> progress) throws IOException {
        int nCells = coords.length;

        NDArray.Shape spatialShape = new NDArray.Shape(NDArray.Shape.Order.C_ORDER, nCells, 2);
        NDArray spatialNd = new NDArray(NDArray.DType.FLOAT64, spatialShape);
        var sbuf = spatialNd.buffer().asDoubleBuffer();
        for (int i = 0; i < nCells; i++) {
            sbuf.put(coords[i]);
        }

        List<Integer> labelsList = new ArrayList<>(nCells);
        for (int v : typeLabels) labelsList.add(v);

        Map<String, Object> inputs = new java.util.HashMap<>();
        if (areaIds != null) {
            // Windows, region adjacency and the per-sample rows all key on
            // this. Absent, the image is the area -- the previous behavior,
            // and still correct, just the coarsest possible partition.
            List<Integer> areaIdList = new ArrayList<>(areaIds.length);
            for (int v : areaIds) areaIdList.add(v);
            inputs.put("area_ids", areaIdList);
            if (areaNames != null) inputs.put("area_names", areaNames);
        }
        inputs.put("spatial_coords", spatialNd);
        inputs.put("cell_type_labels", labelsList);
        inputs.put("class_names", classNames);
        inputs.put("k_neighbors", kNeighbors);
        inputs.put("n_neighborhoods", nNeighborhoods);
        inputs.put("seed", seed);
        inputs.put("generate_heatmap", generateHeatmap && outputDir != null);
        if (outputDir != null) {
            inputs.put("output_dir", outputDir.toString());
        }
        if (imageIds != null) {
            List<Integer> idList = new ArrayList<>(imageIds.length);
            for (int v : imageIds) idList.add(v);
            inputs.put("image_ids", idList);
        }
        if (imageNames != null) {
            inputs.put("image_names", imageNames);
        }
        if (groupLabels != null) {
            List<Integer> gList = new ArrayList<>(groupLabels.length);
            for (int v : groupLabels) gList.add(v);
            inputs.put("group_labels", gList);
        }
        if (groupNames != null) {
            inputs.put("group_names", groupNames);
        }
        // Window definition: kNN (default) or physical radius in microns. The
        // per-image pixel sizes let Python convert microns -> pixels per block (radius mode only).
        inputs.put("window_mode", radiusMode ? "radius" : "knn");
        if (radiusMode) {
            inputs.put("radius_microns", radiusMicrons);
        }
        if (pixelSizesUm != null) {
            List<Double> px = new ArrayList<>(pixelSizesUm.length);
            for (double v : pixelSizesUm) px.add(v);
            inputs.put("pixel_sizes_um", px);
        }

        NDArray labelsNd = null;
        try {
            Task task = ApposeClusteringService.getInstance().runTaskWithListener(
                    "cellular_neighborhoods", inputs,
                    event -> {
                        if (event.responseType == ResponseType.UPDATE && event.message != null) {
                            report(progress, event.message);
                        }
                    },
                    t -> currentTask = t);

            labelsNd = (NDArray) task.outputs.get("neighborhood_labels");
            int[] labels = new int[nCells];
            labelsNd.buffer().asIntBuffer().get(labels);

            Map<String, Object> result = new java.util.HashMap<>();
            result.put("labels", labels);
            result.put("n_neighborhoods", ((Number) task.outputs.get("n_neighborhoods")).intValue());
            result.put("counts", String.valueOf(task.outputs.get("neighborhood_counts")));
            result.put("heatmap_path", String.valueOf(task.outputs.getOrDefault("heatmap_path", "")));
            result.put("notes", parseNotes(task.outputs.get("notes")));
            result.put("per_sample_json", String.valueOf(task.outputs.getOrDefault("per_sample_proportions_json", "")));
            result.put("per_sample_heatmap_path", String.valueOf(task.outputs.getOrDefault("per_sample_heatmap_path", "")));
            result.put("group_json", String.valueOf(task.outputs.getOrDefault("group_proportions_json", "")));
            result.put("group_heatmap_path", String.valueOf(task.outputs.getOrDefault("group_heatmap_path", "")));
            result.put("region_adjacency_json", String.valueOf(task.outputs.getOrDefault("region_adjacency_json", "")));
            result.put("region_adjacency_heatmap_path", String.valueOf(task.outputs.getOrDefault("region_adjacency_heatmap_path", "")));
            return result;
        } finally {
            spatialNd.close();
            if (labelsNd != null) labelsNd.close();
            currentTask = null;
        }
    }

    /**
     * Runs the Python task under the extension's class loader.
     *
     * @param task the call that submits the task and reads its outputs
     * @return the task's results, or null when the task was canceled
     * @throws IOException when the task failed
     */
    static Map<String, Object> taskResultOrNullWhenCanceled(
            java.util.concurrent.Callable<Map<String, Object>> task) throws IOException {
        try {
            return ApposeClusteringService.withExtensionClassLoader(task);
        } catch (qupath.ext.qpcat.service.ApposeTaskRunner.CanceledException e) {
            return null;
        } catch (IOException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException("Cellular-neighborhood analysis failed: " + e.getMessage(), e);
        }
    }

    private void recordWorkflowStep(ImageData<BufferedImage> imageData, CnWindow window,
                                    int nNeighborhoods, int actualCn, int nCells,
                                    int nClasses, String runId, String paramsHash) {
        if (imageData == null) return;
        try {
            String script = String.join("\n",
                    "// QP-CAT cellular neighborhoods",
                    "// Window: " + window.detail() + "; k-means into "
                            + nNeighborhoods + " neighborhoods (" + actualCn + " produced)",
                    "// Cell-type classes used: " + nClasses,
                    "// Result: " + actualCn + " neighborhoods over " + nCells + " cells",
                    "// Neighborhood id written as measurement 'QPCAT CN'",
                    "// run_id: " + runId + "  params_hash: " + paramsHash);
            String stepName = "QP-CAT: cellular neighborhoods (" + actualCn
                    + " neighborhoods, " + window.summary() + ")";
            imageData.getHistoryWorkflow().addStep(
                    new DefaultScriptableWorkflowStep(stepName, script));
        } catch (Exception e) {
            logger.warn("Failed to record cellular-neighborhood workflow step: {}", e.getMessage());
        }
    }

    /**
     * Record the joint run on EVERY processed image's command-history Workflow,
     * scope-explicit, so each image carries an audit trail noting its CN labels
     * came from a cross-image run. Informational by design (not runnable): a
     * naive single-image re-run would recompute different neighborhoods.
     */
    private void recordProjectWorkflowStep(ImageData<BufferedImage> imageData, CnWindow window,
                                           int nNeighborhoods, int actualCn, int imageCells,
                                           int totalCells, int nImages, int nClasses,
                                           String runId, String paramsHash) {
        if (imageData == null) return;
        try {
            String script = String.join("\n",
                    "// QP-CAT cellular neighborhoods (JOINT, " + nImages + " images)",
                    "// Window: " + window.detail() + ", WITHIN each image; one",
                    "//   k-means over the pooled composition vectors into " + nNeighborhoods
                            + " neighborhoods (" + actualCn + " produced).",
                    "// Cell-type classes (union across images): " + nClasses,
                    "// This image contributed " + imageCells + " of " + totalCells
                            + " cells to the joint run.",
                    "// Neighborhood id written as measurement 'QPCAT CN'.",
                    "// WARNING: neighborhoods were defined jointly across " + nImages
                            + " images; re-running cellular neighborhoods on this image",
                    "//   alone would produce DIFFERENT labels (a CN id would no longer mean",
                    "//   the same mixture across the cohort). To reproduce, re-run with the",
                    "//   same image scope. run_id: " + runId + "  params_hash: " + paramsHash);
            String stepName = "QP-CAT: cellular neighborhoods (joint, " + nImages
                    + " images, " + actualCn + " neighborhoods, " + window.summary() + ")";
            imageData.getHistoryWorkflow().addStep(
                    new DefaultScriptableWorkflowStep(stepName, script));
        } catch (Exception e) {
            logger.warn("Failed to record cellular-neighborhood workflow step: {}", e.getMessage());
        }
    }

    /**
     * Write the cohort summary tables (per-sample, and per-group when grouping
     * is on) as CSV plus a run-info text file into {@code resultsDir}. The JSON
     * payloads come straight from the Python task. Best-effort; a write failure
     * is logged but never fails the run.
     */
    private void writeCohortTables(Path resultsDir, String perSampleJson, String groupJson,
                                   String adjacencyJson, String runId, String paramsHash,
                                   CnWindow window,
                                   int nNeighborhoods, int actualCn,
                                   int totalCells, int nImages, List<String> classNames,
                                   String groupMetadataKey, String divergenceWarning,
                                   List<String> inputNotes) {
        if (resultsDir == null) return;
        try {
            // The row header follows what the rows ACTUALLY are. Partitioned by
            // area, this file's rows are cores or sections, and calling the
            // column "image" made a correct table read as a wrong one.
            String perSampleCsv = proportionsJsonToCsv(
                    perSampleJson, sampleKind(perSampleJson), "image_names");
            if (perSampleCsv != null) {
                CsvText.writeCsvFile(resultsDir.resolve("cn_per_sample_proportions.csv"),
                        perSampleCsv);
            }
            String groupCsv = proportionsJsonToCsv(groupJson, "group", "group_names");
            if (groupCsv != null) {
                CsvText.writeCsvFile(resultsDir.resolve("cn_per_group_proportions.csv"),
                        groupCsv);
            }
            String adjCsv = adjacencyJsonToCsv(adjacencyJson);
            if (adjCsv != null) {
                CsvText.writeCsvFile(resultsDir.resolve("cn_neighborhood_adjacency.csv"),
                        adjCsv);
            }
            StringBuilder info = new StringBuilder();
            info.append("QP-CAT joint cellular-neighborhood run\n");
            info.append("run_id: ").append(runId).append('\n');
            info.append("params_hash: ").append(paramsHash).append('\n');
            info.append("window: ").append(window.detail()).append('\n');
            info.append("n_neighborhoods requested: ").append(nNeighborhoods)
                    .append(" (produced ").append(actualCn).append(")\n");
            info.append("images: ").append(nImages).append('\n');
            info.append("total cells: ").append(totalCells).append('\n');
            info.append("cell-type classes (union): ").append(classNames.size())
                    .append(" -> ").append(String.join(", ", classNames)).append('\n');
            info.append("classes read from: the classifications on the objects when this run "
                    + "started.\n  These may come from a clustering result, phenotyping, an "
                    + "imported classifier\n  or hand edits -- QP-CAT cannot tell which, so this "
                    + "run records no parent result.\n");
            info.append("grouped by metadata key: ")
                    .append(groupMetadataKey == null || groupMetadataKey.isBlank()
                            ? "(none)" : groupMetadataKey).append('\n');
            for (String note : inputNotes) {
                info.append("\nINPUT: ").append(note).append('\n');
            }
            if (divergenceWarning != null) {
                info.append("\nNOTE: ").append(divergenceWarning).append('\n');
            }
            info.append("\nNeighborhoods were defined JOINTLY across all images (windows are\n");
            info.append("within-image; one k-means over the pooled composition vectors), so a\n");
            info.append("'QPCAT CN' measurement value means the same cell-type mixture in every image\n");
            info.append("and the per-sample / per-group proportions are directly comparable.\n");
            Files.writeString(resultsDir.resolve("cn_RUN_INFO.txt"),
                    info.toString(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            logger.warn("Failed to write cohort tables: {}", e.getMessage());
        }
    }

    /**
     * Convert a {row x CN} proportions JSON payload into CSV. {@code rowHeader}
     * names the first column; {@code labelsKey} is the JSON array of row labels
     * ({@code image_names} or {@code group_names}). Returns null on empty input.
     */
    /**
     * What one row of the per-sample table is: {@code "area"} when the run was
     * partitioned below the image level, else {@code "image"}. Read from the
     * Python payload rather than inferred, so the two cannot disagree.
     */
    private static String sampleKind(String json) {
        if (json == null || json.isBlank()) return "image";
        try {
            JsonObject obj = JsonParser.parseString(json).getAsJsonObject();
            if (obj.has("sample_kind") && !obj.get("sample_kind").isJsonNull()) {
                String kind = obj.get("sample_kind").getAsString();
                if (kind != null && !kind.isBlank()) {
                    return kind;
                }
            }
        } catch (Exception e) {
            logger.debug("Could not read sample_kind: {}", e.getMessage());
        }
        return "image";
    }

    private static String proportionsJsonToCsv(String json, String rowHeader, String labelsKey) {
        if (json == null || json.isBlank()) return null;
        try {
            JsonObject obj = JsonParser.parseString(json).getAsJsonObject();
            JsonArray labels = obj.getAsJsonArray(labelsKey);
            JsonArray props = obj.getAsJsonArray("proportions");
            if (labels == null || props == null || props.size() == 0) return null;
            int nCn = props.get(0).getAsJsonArray().size();
            StringBuilder sb = new StringBuilder();
            sb.append(rowHeader);
            for (int cn = 0; cn < nCn; cn++) sb.append(",CN_").append(cn);
            sb.append('\n');
            for (int r = 0; r < props.size(); r++) {
                String label = r < labels.size() ? labels.get(r).getAsString() : (rowHeader + "_" + r);
                sb.append(CsvText.cell(label));
                JsonArray row = props.get(r).getAsJsonArray();
                for (int cn = 0; cn < row.size(); cn++) {
                    sb.append(',').append(String.format(java.util.Locale.US, "%.6f",
                            row.get(cn).getAsDouble()));
                }
                sb.append('\n');
            }
            return sb.toString();
        } catch (Exception e) {
            logger.warn("Could not convert proportions JSON to CSV: {}", e.getMessage());
            return null;
        }
    }

    /**
     * Convert a region-adjacency JSON payload ({@code {n_cn, matrix[CN][CN]}})
     * into a CN x CN CSV. Returns null on empty input.
     */
    private static String adjacencyJsonToCsv(String json) {
        if (json == null || json.isBlank()) return null;
        try {
            JsonObject obj = JsonParser.parseString(json).getAsJsonObject();
            JsonArray matrix = obj.getAsJsonArray("matrix");
            if (matrix == null || matrix.size() == 0) return null;
            int n = matrix.size();
            StringBuilder sb = new StringBuilder();
            sb.append("CN");
            for (int j = 0; j < n; j++) sb.append(",CN_").append(j);
            sb.append('\n');
            for (int i = 0; i < n; i++) {
                sb.append("CN_").append(i);
                JsonArray row = matrix.get(i).getAsJsonArray();
                for (int j = 0; j < row.size(); j++) {
                    var cell = row.get(j);
                    sb.append(',').append(cell.isJsonNull() ? ""
                            : String.format(java.util.Locale.US, "%.6f", cell.getAsDouble()));
                }
                sb.append('\n');
            }
            return sb.toString();
        } catch (Exception e) {
            logger.warn("Could not convert adjacency JSON to CSV: {}", e.getMessage());
            return null;
        }
    }

    private void report(Consumer<String> progress, String msg) {
        if (progress != null) progress.accept(msg);
        logger.info(msg);
    }
}
