package qupath.ext.qpcat.preferences;

import qupath.ext.qpcat.service.ApposeGpu;

import javafx.beans.property.*;
import javafx.collections.ObservableList;
import qupath.ext.qpcat.service.QpcatColorMaps;
import qupath.ext.qpcat.ui.Tooltips;
import qupath.fx.prefs.controlsfx.PropertyItemBuilder;
import qupath.lib.gui.QuPathGUI;
import qupath.lib.common.GeneralTools;
import qupath.lib.gui.prefs.PathPrefs;

/**
 * Persistent preferences for the QP-CAT extension.
 * All preferences are stored using QuPath's preference system and persist across sessions.
 */
public final class QpcatPreferences {

    // Categories match the menu item names so users can associate preferences with tools
    private static final String CATEGORY_VAE = "QP-CAT: Autoencoder Classifier";
    private static final String CATEGORY_CLUSTERING = "QP-CAT: Run Clustering";
    private static final String CATEGORY_PHENOTYPING = "QP-CAT: Run Phenotyping";
    private static final String CATEGORY_LLM = "QP-CAT: [Experimental] LLM Cluster Explainer";
    private static final String CATEGORY_GENERAL = "QP-CAT";
    private static final String CATEGORY_ENV = "QP-CAT: Python environment";

    private QpcatPreferences() {}

    // ==================== Autoencoder Training ====================

    // ==================== Python environment ====================
    //
    // DUPLICATED ACROSS THE APPOSE EXTENSIONS. The same two preferences and the
    // same ApposeEnvLocation helper exist in qupath-extension-cellAPpose,
    // -dl-pixel-classifier, -ppm and -fiber-analysis. There is no shared library
    // yet (see claude-reports/TODO_LIST.md, "shared Appose env-location
    // library"), so a change here must be made in all five or they diverge --
    // which is how the bug-reporter triplication produced one privacy defect in
    // three places at once. Keep the keys spelled the same except for the
    // extension prefix.

    /**
     * Base directory the Appose environment is built under, or blank for the
     * Appose default ({@code ~/.local/share/appose}). Configurable because that
     * default sits under the home-directory quota on managed and HPC machines,
     * where a multi-gigabyte env fails with "Quota exceeded (os error 122)".
     * Reported in issue #15.
     */
    /**
     * Close the Run Clustering dialog once a run finishes and its results open.
     * <p>
     * Off by default: the dialog reopens on what it last ran, so leaving it up is
     * how you change one setting and go again. On, for the case where the results
     * window is the thing you want and the settings dialog is now in front of it.
     */
    private static final BooleanProperty closeDialogAfterRun = PathPrefs.createPersistentPreference(
            "qpcat.cluster.closeDialogAfterRun", false);

    /**
     * Start the Python worker with {@code OMP_NUM_THREADS=1}. Default on for Windows,
     * where Compute Thresholds hung until the variable was set (issue #24), and off
     * elsewhere. Read at worker start; see {@link qupath.ext.qpcat.service.WorkerThreads}.
     */
    private static final BooleanProperty workerSingleOpenMpThread = PathPrefs.createPersistentPreference(
            "qpcat.env.workerSingleOpenMpThread", GeneralTools.isWindows());

    /**
     * The RAPIDS environment's Python for the GPU neighbor graph, Leiden and UMAP; "" = none.
     * On Windows a path inside WSL2 ("/home/you/rapids/.pixi/envs/default/bin/python").
     * Read by the worker at run time (_gpu_job_run in run_clustering.py).
     */
    private static final StringProperty gpuGraphPython = PathPrefs.createPersistentPreference(
            "qpcat.env.gpuGraphPython", "");

    /** Folder for the GPU hand-over files; "" = $TMPDIR, else beside the RAPIDS environment. */
    private static final StringProperty gpuGraphScratchDir = PathPrefs.createPersistentPreference(
            "qpcat.env.gpuGraphScratchDir", "");

    /** The Clustering dialog's "on the GPU" tick for Leiden; off until the user turns it on. */
    private static final BooleanProperty gpuGraph = PathPrefs.createPersistentPreference(
            "qpcat.cluster.gpuGraph", false);

    /** The "UMAP on the GPU" tick of the Clustering and Embedding dialogs; off by default. */
    private static final BooleanProperty gpuUmap = PathPrefs.createPersistentPreference(
            "qpcat.cluster.gpuUmap", false);

    /**
     * Default for the PAGA cluster-connectivity graph.
     * <p>
     * On, to match the behavior every earlier version had. It is worth knowing
     * that PAGA is the ONLY consumer of the per-cell nearest-neighbor graph,
     * and building that graph is the slowest step of a run after the clustering
     * itself.
     */
    private static final BooleanProperty computePaga =
            PathPrefs.createPersistentPreference("qpcat.cluster.computePaga", true);

    /**
     * Keep the last Leiden neighbor graph and embedding in the Python worker
     * so a run on the same cells and settings reuses them (knn_cache.py). On:
     * a reused graph is byte-identical to a rebuilt one on the same machine,
     * so results do not change, and what is kept is capped at
     * {@code ScalingLimits.REUSE_RAM_FRACTION} of RAM.
     */
    private static final BooleanProperty reuseBetweenRuns =
            PathPrefs.createPersistentPreference("qpcat.cluster.reuseBetweenRuns", true);

    /**
     * Heatmap color scale: one shared scale centered on zero, or each marker
     * rescaled between its own extremes.
     * <p>
     * Per marker is the default because it answers "which cluster is highest for
     * this marker" at a glance. It is also the one that misleads: every marker's
     * extremes land on pure blue and pure red whatever the spread, so the same
     * color means different numbers in different columns.
     */
    private static final BooleanProperty heatmapSharedScale =
            PathPrefs.createPersistentPreference("qpcat.heatmap.sharedScale", false);

    /**
     * Remembered heatmap color map, per family.
     * <p>
     * Two preferences rather than one, because only the matching FAMILY may be
     * offered for a given display: a diverging map promises a meaningful midpoint,
     * and un-normalized intensities have none. A single remembered name would
     * carry a diverging choice over to raw data, which is the mismatch the split
     * exists to prevent. Defaults are the maps QP-CAT drew before the choice
     * existed, so an upgrade does not recolour an existing figure.
     */
    private static final StringProperty heatmapColorMapSequential =
            PathPrefs.createPersistentPreference("qpcat.heatmap.colorMap.sequential",
                    QpcatColorMaps.DEFAULT_SEQUENTIAL);

    /**
     * Cell cap for the silhouette inside the "Choose k..." sweep.
     * <p>
     * The silhouette needs the full pairwise distance matrix, so it is O(n^2) in
     * time AND memory: at 300,000 cells that is 720 GB, which is not a slow
     * computation but an impossible one. 10,000 cells is 0.8 GB and runs in
     * seconds, and the dialog states the subsample size beside the number so the
     * reader knows what it was computed on.
     */
    private static final IntegerProperty chooseKSilhouetteCap =
            PathPrefs.createPersistentPreference("qpcat.chooseK.silhouetteCap", 10000);

    /**
     * Reference datasets per k for the gap statistic; 0 skips it.
     * <p>
     * Tibshirani's B. Each one costs a full KMeans fit, so this multiplies the
     * sweep's run time by roughly B -- and the gap is the only statistic in the
     * sweep that can report "no cluster structure at all", which is why the
     * default is 10 rather than 0.
     */
    private static final IntegerProperty chooseKGapReferences =
            PathPrefs.createPersistentPreference("qpcat.chooseK.gapReferences", 10);

    /** @see #heatmapColorMapSequential */
    private static final StringProperty heatmapColorMapDiverging =
            PathPrefs.createPersistentPreference("qpcat.heatmap.colorMap.diverging",
                    QpcatColorMaps.DEFAULT_DIVERGING);

    /**
     * Pick display channels only from markers whose value implies something
     * visible -- a mean, average or median.
     * <p>
     * On by default. A standard deviation or a max can be highly discriminative
     * while the channel is blank where that cluster lives, so a crop rendered in
     * it shows nothing and reads as a broken image. Off lets any ranked marker
     * supply a channel.
     */
    private static final BooleanProperty repVisualChannelsOnly =
            PathPrefs.createPersistentPreference("qpcat.representative.visualChannelsOnly", true);

    /**
     * Weakest PAGA edge to draw. scanpy's own default is 0.01, which keeps very
     * nearly every edge; PAGA can connect every cluster to every other, so a run
     * with many clusters draws k(k-1)/2 lines and arrives as a solid black mass.
     * 0 restores every edge.
     */
    private static final DoubleProperty pagaEdgeThreshold = PathPrefs.createPersistentPreference(
            "qpcat.plot.pagaEdgeThreshold", 0.05);

    private static final StringProperty envBaseDir = PathPrefs.createPersistentPreference(
            "qpcat.env.baseDir", "");

    /**
     * Which bundled environment to install: {@code CPU} or {@code GPU}. See
     * {@link qupath.ext.qpcat.model.ComputeVariant} for why this cannot be one
     * environment that simply uses a GPU when present.
     */
    private static final StringProperty envVariant = PathPrefs.createPersistentPreference(
            "qpcat.env.variant", "CPU");


    /**
     * The directory an environment was last successfully built at. Bookkeeping,
     * not a setting -- deliberately absent from the preference pane.
     *
     * <p>This is the "buffer" that makes cleanup possible at all: once the
     * location preference changes, the OLD path is gone from the preferences and
     * nothing would know which directory had been superseded. Recorded only
     * after a build verifies, so a failed build never marks a location as the
     * one to clean up FROM.
     */
    private static final StringProperty envLastBuiltDir = PathPrefs.createPersistentPreference(
            "qpcat.env.lastBuiltDir", "");

    /**
     * Base directory for the VEST viewer's small environment, or blank to build it beside the
     * clustering environment. Its own setting so that changing it in the VEST setup prompt does
     * not move the clustering environment. Not in the preference pane.
     */
    private static final StringProperty vestEnvBaseDir = PathPrefs.createPersistentPreference(
            "qpcat.env.vestBaseDir", "");

    private static final IntegerProperty aeLatentDim = PathPrefs.createPersistentPreference(
            "qpcat.ae.latentDim", 16);

    private static final IntegerProperty aeEpochs = PathPrefs.createPersistentPreference(
            "qpcat.ae.epochs", 100);

    private static final DoubleProperty aeLearningRate = PathPrefs.createPersistentPreference(
            "qpcat.ae.learningRate", 0.001);

    private static final IntegerProperty aeBatchSize = PathPrefs.createPersistentPreference(
            "qpcat.ae.batchSize", 128);

    private static final DoubleProperty aeSupervisionWeight = PathPrefs.createPersistentPreference(
            "qpcat.ae.supervisionWeight", 1.0);

    private static final DoubleProperty aeValSplit = PathPrefs.createPersistentPreference(
            "qpcat.ae.valSplit", 0.2);

    private static final IntegerProperty aeEarlyStopPatience = PathPrefs.createPersistentPreference(
            "qpcat.ae.earlyStopPatience", 15);

    private static final BooleanProperty aeClassWeights = PathPrefs.createPersistentPreference(
            "qpcat.ae.classWeights", true);

    private static final BooleanProperty aeAugmentation = PathPrefs.createPersistentPreference(
            "qpcat.ae.augmentation", true);

    private static final StringProperty aeInputMode = PathPrefs.createPersistentPreference(
            "qpcat.ae.inputMode", "measurements");

    private static final IntegerProperty aeTileSize = PathPrefs.createPersistentPreference(
            "qpcat.ae.tileSize", 32);

    private static final BooleanProperty aeIncludeMask = PathPrefs.createPersistentPreference(
            "qpcat.ae.includeMask", true);

    private static final DoubleProperty aeDownsample = PathPrefs.createPersistentPreference(
            "qpcat.ae.downsample", 1.0);

    private static final StringProperty aeNormalization = PathPrefs.createPersistentPreference(
            "qpcat.ae.normalization", "zscore");

    // ==================== Label Sources ====================

    private static final BooleanProperty aeLabelFromLockedAnnotations = PathPrefs.createPersistentPreference(
            "qpcat.ae.labelFromLockedAnnotations", true);

    private static final BooleanProperty aeLabelFromPoints = PathPrefs.createPersistentPreference(
            "qpcat.ae.labelFromPoints", true);

    private static final BooleanProperty aeLabelFromDetections = PathPrefs.createPersistentPreference(
            "qpcat.ae.labelFromDetections", false);

    private static final BooleanProperty aeCellsOnly = PathPrefs.createPersistentPreference(
            "qpcat.ae.cellsOnly", false);

    // One-time acknowledgment of the "back up your project before running
    // classification-changing tools" warning. Set true the first time the user
    // continues past that modal; kept persistent so the warning shows once.
    private static final BooleanProperty acknowledgedBackupWarning =
            PathPrefs.createPersistentPreference("qpcat.acknowledgedBackupWarning", false);

    // ==================== Advanced VAE Training ====================

    private static final DoubleProperty aeKlBetaMax = PathPrefs.createPersistentPreference(
            "qpcat.ae.klBetaMax", 0.5);

    private static final IntegerProperty aeKlCycles = PathPrefs.createPersistentPreference(
            "qpcat.ae.klCycles", 4);

    private static final DoubleProperty aeKlRampFraction = PathPrefs.createPersistentPreference(
            "qpcat.ae.klRampFraction", 0.8);

    private static final DoubleProperty aeFreeBits = PathPrefs.createPersistentPreference(
            "qpcat.ae.freeBits", 0.25);

    private static final DoubleProperty aePretrainFraction = PathPrefs.createPersistentPreference(
            "qpcat.ae.pretrainFraction", 0.1);

    private static final DoubleProperty aeAugNoise = PathPrefs.createPersistentPreference(
            "qpcat.ae.augNoise", 0.02);

    private static final DoubleProperty aeAugScale = PathPrefs.createPersistentPreference(
            "qpcat.ae.augScale", 0.1);

    private static final DoubleProperty aeAugDropout = PathPrefs.createPersistentPreference(
            "qpcat.ae.augDropout", 0.1);

    // Tile-mode augmentation (same pattern as DL pixel classifier)
    private static final BooleanProperty aeAugFlipH = PathPrefs.createPersistentPreference(
            "qpcat.ae.augFlipH", true);

    private static final BooleanProperty aeAugFlipV = PathPrefs.createPersistentPreference(
            "qpcat.ae.augFlipV", true);

    private static final BooleanProperty aeAugRotation90 = PathPrefs.createPersistentPreference(
            "qpcat.ae.augRotation90", true);

    private static final BooleanProperty aeAugElastic = PathPrefs.createPersistentPreference(
            "qpcat.ae.augElastic", false);

    private static final DoubleProperty aeAugElasticAlpha = PathPrefs.createPersistentPreference(
            "qpcat.ae.augElasticAlpha", 120.0);

    private static final StringProperty aeAugIntensityMode = PathPrefs.createPersistentPreference(
            "qpcat.ae.augIntensityMode", "none");

    private static final DoubleProperty aeAugIntensityAmount = PathPrefs.createPersistentPreference(
            "qpcat.ae.augIntensityAmount", 0.2);

    private static final DoubleProperty aeAugGaussNoise = PathPrefs.createPersistentPreference(
            "qpcat.ae.augGaussNoise", 0.05);

    private static final DoubleProperty aeGradClipNorm = PathPrefs.createPersistentPreference(
            "qpcat.ae.gradClipNorm", 1.0);

    private static final DoubleProperty aeLrSchedulerFactor = PathPrefs.createPersistentPreference(
            "qpcat.ae.lrSchedulerFactor", 0.5);

    private static final IntegerProperty aeLrSchedulerPatience = PathPrefs.createPersistentPreference(
            "qpcat.ae.lrSchedulerPatience", 10);

    private static final IntegerProperty aePointMatchDistance = PathPrefs.createPersistentPreference(
            "qpcat.ae.pointMatchDistance", 50);

    private static final IntegerProperty aeTileBatchSize = PathPrefs.createPersistentPreference(
            "qpcat.ae.tileBatchSize", 500);

    // ==================== Run Clustering ====================

    private static final IntegerProperty clusterSpatialKnn = PathPrefs.createPersistentPreference(
            "qpcat.cluster.spatialKnn", 15);

    private static final DoubleProperty clusterTsnePerplexity = PathPrefs.createPersistentPreference(
            "qpcat.cluster.tsnePerplexity", 30.0);

    // 0 = auto, which is scikit-learn's own behavior (min_samples = min_cluster_size).
    // A fixed value is applied whatever min_cluster_size is set to, so a default
    // of 5 would make a run asking for clusters of 500 estimate density over 5 neighbors.
    private static final IntegerProperty clusterHdbscanMinSamples = PathPrefs.createPersistentPreference(
            "qpcat.cluster.hdbscanMinSamples", 0);

    private static final IntegerProperty clusterMiniBatchSize = PathPrefs.createPersistentPreference(
            "qpcat.cluster.miniBatchKmeansBatchSize", 1024);

    private static final IntegerProperty clusterBanksyPcaDims = PathPrefs.createPersistentPreference(
            "qpcat.cluster.banksyPcaDims", 20);

    private static final IntegerProperty clusterPlotDpi = PathPrefs.createPersistentPreference(
            "qpcat.cluster.plotDpi", 300);

    // How many principal components the PCA precursor keeps when the "Reduce
    // features with PCA before clustering" option is on. Doubles as the engage
    // floor: the precursor only runs when the feature count exceeds this.
    private static final IntegerProperty clusterPcaPrecursorComponents =
            PathPrefs.createPersistentPreference("qpcat.cluster.pcaPrecursorComponents", 50);

    // Upper bound on how many features the per-feature plots (dotplot, matrix
    // plot, stacked violin) draw before they switch to the most discriminative
    // subset. A preference rather than a constant because the readable limit
    // depends on the panel and on the figure size the user is aiming for.
    private static final IntegerProperty clusterPlotMaxFeatures =
            PathPrefs.createPersistentPreference("qpcat.cluster.plotMaxFeatures", 40);

    // When on, editing a cluster color in the Results dialog automatically
    // regenerates the static matplotlib PNGs (embedding / spatial scatter, etc.)
    // so they match the new colors. Default off: the interactive Java plots
    // recolor instantly for free, and PNG regeneration costs a Python round-trip.
    private static final BooleanProperty clusterAutoRegeneratePlots = PathPrefs.createPersistentPreference(
            "qpcat.cluster.autoRegeneratePlots", false);

    // ==================== Spatial Statistics Expansion (v1) ====================
    //
    // Graph constructor + per-statistic prefs. Used by spatial smoothing
    // and the new Ripley K/L, Geary's C, co-occurrence calls. Shared so
    // smoothing and stats round-trip through the same graph definition.

    private static final StringProperty spatialGraphType = PathPrefs.createPersistentPreference(
            "qpcat.spatial.graphType", "knn");  // "knn" | "radius" | "delaunay"

    private static final IntegerProperty spatialGraphK = PathPrefs.createPersistentPreference(
            "qpcat.spatial.knnNeighbors", 15);

    private static final DoubleProperty spatialGraphRadius = PathPrefs.createPersistentPreference(
            "qpcat.spatial.radius", -1.0);  // -1 = auto

    private static final DoubleProperty spatialGraphDelaunayMaxEdge = PathPrefs.createPersistentPreference(
            "qpcat.spatial.delaunayMaxEdge", -1.0);  // -1 = no pruning

    // 0 = adaptive default; positive = fixed user override.
    private static final IntegerProperty spatialPermutations = PathPrefs.createPersistentPreference(
            "qpcat.spatial.permutations", 0);

    // Effect-size cut the Moran's I / Geary's C tables lead with: an area counts
    // as structured when I >= this (Geary: C <= 1 - this). 0.05 is the filter
    // 10x Genomics' Loupe Browser applies to its spatial enrichment table.
    private static final DoubleProperty spatialAutocorrThreshold = PathPrefs.createPersistentPreference(
            "qpcat.spatial.autocorrThreshold", 0.05);

    // Smoothing-rewrite feature flag. Off by default so existing cluster
    // labels are preserved bit-for-bit until the numerical-equivalence check
    // has been run in this environment. Enable in Preferences to opt into
    // the squidpy-backed smoothing path (reuses the spatial graph).
    private static final BooleanProperty spatialUseSquidpyGraphForSmoothing = PathPrefs.createPersistentPreference(
            "qpcat.spatial.useSquidpyGraphForSmoothing", false);

    // Persist Ripley K/L, Geary's C, and co-occurrence as matplotlib PNGs
    // alongside the clustering plots. Default true so Export figures
    // (batch)... can pick them up out of the box. Disable to skip the
    // savefig step and keep JSON-only output.
    private static final BooleanProperty spatialPersistPlots = PathPrefs.createPersistentPreference(
            "qpcat.spatial.persistPlots", true);

    // ---- Spatial graph overlay ----
    // The overlay pushes the spatial neighbor graph into QuPath's
    // PathObjectConnections slot after a Spatial Statistics run so QuPath's
    // View -> Show object connections menu item renders it.

    private static final BooleanProperty spatialPushConnectionsToViewer =
            PathPrefs.createPersistentPreference(
                    "qpcat.spatial.pushConnectionsToViewer", true);

    private static final IntegerProperty spatialConnectionsPromptThreshold =
            PathPrefs.createPersistentPreference(
                    "qpcat.spatial.connectionsPromptThreshold", 250_000);

    private static final DoubleProperty spatialDelaunayMaxEdgeUm =
            PathPrefs.createPersistentPreference(
                    "qpcat.spatial.delaunayMaxEdgeUm", -1.0);

    private static final BooleanProperty spatialWriteNodeMeasurements =
            PathPrefs.createPersistentPreference(
                    "qpcat.spatial.writeNodeMeasurements", true);

    private static final BooleanProperty spatialWriteComponentMeasurements =
            PathPrefs.createPersistentPreference(
                    "qpcat.spatial.writeComponentMeasurements", false);

    private static final BooleanProperty spatialLimitEdgesBySameClass =
            PathPrefs.createPersistentPreference(
                    "qpcat.spatial.limitEdgesBySameClass", false);

    // ==================== Run Phenotyping ====================

    private static final IntegerProperty phenoHistogramBins = PathPrefs.createPersistentPreference(
            "qpcat.pheno.histogramBins", 50);

    private static final IntegerProperty phenoMinValidValues = PathPrefs.createPersistentPreference(
            "qpcat.pheno.minValidValues", 10);

    private static final IntegerProperty phenoGmmMaxIter = PathPrefs.createPersistentPreference(
            "qpcat.pheno.gmmMaxIter", 200);

    private static final DoubleProperty phenoGammaStdMultiplier = PathPrefs.createPersistentPreference(
            "qpcat.pheno.gammaStdMultiplier", 1.0);

    private static final DoubleProperty phenoGateMax = PathPrefs.createPersistentPreference(
            "qpcat.pheno.gateMax", 5.0);

    // ==================== LLM Cluster Explainer ====================
    // The API key is intentionally NOT persisted (in-memory + env-var fallback only).

    private static final StringProperty llmProvider = PathPrefs.createPersistentPreference(
            "qpcat.llm.provider", "NONE");

    private static final StringProperty llmAnthropicModel = PathPrefs.createPersistentPreference(
            "qpcat.llm.anthropicModel", "claude-sonnet-5-5");

    private static final StringProperty llmOllamaModel = PathPrefs.createPersistentPreference(
            "qpcat.llm.ollamaModel", "llama3.1:8b");

    private static final StringProperty llmOllamaEndpoint = PathPrefs.createPersistentPreference(
            "qpcat.llm.ollamaEndpoint", "http://localhost:11434");

    private static final IntegerProperty llmTopMarkers = PathPrefs.createPersistentPreference(
            "qpcat.llm.topMarkers", 10);

    private static final IntegerProperty llmTimeoutSec = PathPrefs.createPersistentPreference(
            "qpcat.llm.timeoutSec", 60);

    // ==================== General / Services ====================

    private static final IntegerProperty taskMaxRetries = PathPrefs.createPersistentPreference(
            "qpcat.service.taskMaxRetries", 3);

    private static final IntegerProperty taskRetrySleepMs = PathPrefs.createPersistentPreference(
            "qpcat.service.taskRetrySleepMs", 200);

    private static final IntegerProperty shutdownTimeoutMs = PathPrefs.createPersistentPreference(
            "qpcat.service.shutdownTimeoutMs", 5000);

    // ==================== Getters / Setters ====================

    /** Base dir for the Appose env, or "" for the Appose default. */
    public static String getEnvBaseDir() { return envBaseDir.get(); }
    public static void setEnvBaseDir(String v) { envBaseDir.set(v == null ? "" : v.strip()); }
    public static StringProperty envBaseDirProperty() { return envBaseDir; }

    /** Base dir for the VEST environment: its own setting if made, else {@link #getEnvBaseDir()}. */
    public static String getVestEnvBaseDir() {
        String v = vestEnvBaseDir.get();
        return v == null || v.isBlank() ? getEnvBaseDir() : v;
    }
    /** Sets the VEST environment's base dir; "" builds it beside the clustering environment. */
    public static void setVestEnvBaseDir(String v) { vestEnvBaseDir.set(v == null ? "" : v.strip()); }

    /** Directory an environment was last successfully built at; "" if none. */
    public static String getEnvLastBuiltDir() { return envLastBuiltDir.get(); }
    public static void setEnvLastBuiltDir(String v) {
        envLastBuiltDir.set(v == null ? "" : v);
    }

    /** Selected environment variant id ("CPU" or "GPU"). */
    public static String getEnvVariant() { return envVariant.get(); }
    public static void setEnvVariant(String v) { envVariant.set(v); }

    /** Default for the PAGA graph, which alone needs the neighbor graph. */
    public static boolean isComputePaga() { return computePaga.get(); }
    public static void setComputePaga(boolean v) { computePaga.set(v); }

    /** Whether a run may reuse the last run's neighbor graph and embedding. */
    public static boolean isReuseBetweenRuns() { return reuseBetweenRuns.get(); }
    public static void setReuseBetweenRuns(boolean v) { reuseBetweenRuns.set(v); }

    /** True when the heatmap uses one shared scale centered on zero. */
    public static boolean isHeatmapSharedScale() { return heatmapSharedScale.get(); }
    public static void setHeatmapSharedScale(boolean v) { heatmapSharedScale.set(v); }

    /** @see #chooseKSilhouetteCap */
    public static int getChooseKSilhouetteCap() { return chooseKSilhouetteCap.get(); }

    /** @see #chooseKSilhouetteCap */
    public static void setChooseKSilhouetteCap(int v) { chooseKSilhouetteCap.set(v); }

    /** @see #chooseKGapReferences */
    public static int getChooseKGapReferences() { return chooseKGapReferences.get(); }

    /** @see #chooseKGapReferences */
    public static void setChooseKGapReferences(int v) { chooseKGapReferences.set(v); }

    /**
     * Remembered color map for one family.
     *
     * @param centred true for data with a meaningful zero (diverging family)
     * @return the remembered map name; never null or blank
     */
    public static String getHeatmapColorMap(boolean centred) {
        StringProperty p = centred ? heatmapColorMapDiverging : heatmapColorMapSequential;
        String v = p.get();
        return (v == null || v.isBlank()) ? QpcatColorMaps.defaultFor(centred) : v;
    }

    /**
     * Remembers a color map for one family.
     *
     * @param centred true for data with a meaningful zero (diverging family)
     * @param name    the map name, or null to go back to the default
     */
    public static void setHeatmapColorMap(boolean centred, String name) {
        StringProperty p = centred ? heatmapColorMapDiverging : heatmapColorMapSequential;
        p.set(name == null || name.isBlank() ? QpcatColorMaps.defaultFor(centred) : name);
    }

    /** True when display channels come only from mean/average/median markers. */
    public static boolean isRepVisualChannelsOnly() { return repVisualChannelsOnly.get(); }
    public static void setRepVisualChannelsOnly(boolean v) { repVisualChannelsOnly.set(v); }

    /** Weakest PAGA edge to draw; 0 draws every edge. */
    public static double getPagaEdgeThreshold() { return pagaEdgeThreshold.get(); }
    public static void setPagaEdgeThreshold(double v) { pagaEdgeThreshold.set(v); }

    /** True when the Run Clustering dialog should close as its results open. */
    public static boolean isCloseDialogAfterRun() { return closeDialogAfterRun.get(); }
    public static void setCloseDialogAfterRun(boolean v) { closeDialogAfterRun.set(v); }

    /** @see #gpuGraphPython */
    public static String getGpuGraphPython() { return gpuGraphPython.get() == null ? "" : gpuGraphPython.get().trim(); }
    public static void setGpuGraphPython(String v) { gpuGraphPython.set(v == null ? "" : v); }
    /** @see #gpuGraphScratchDir */
    public static String getGpuGraphScratchDir() { return gpuGraphScratchDir.get() == null ? "" : gpuGraphScratchDir.get().trim(); }
    public static void setGpuGraphScratchDir(String v) { gpuGraphScratchDir.set(v == null ? "" : v); }
    /** @see #gpuGraph */
    public static boolean isGpuGraph() { return gpuGraph.get(); }
    public static void setGpuGraph(boolean v) { gpuGraph.set(v); }
    /** @see #gpuUmap */
    public static boolean isGpuUmap() { return gpuUmap.get(); }
    public static void setGpuUmap(boolean v) { gpuUmap.set(v); }

    /** @see #workerSingleOpenMpThread */
    public static boolean isWorkerSingleOpenMpThread() { return workerSingleOpenMpThread.get(); }
    /** @see #workerSingleOpenMpThread */
    public static void setWorkerSingleOpenMpThread(boolean v) { workerSingleOpenMpThread.set(v); }

    public static int getAeLatentDim() { return aeLatentDim.get(); }
    public static void setAeLatentDim(int v) { aeLatentDim.set(v); }

    public static int getAeEpochs() { return aeEpochs.get(); }
    public static void setAeEpochs(int v) { aeEpochs.set(v); }

    public static double getAeLearningRate() { return aeLearningRate.get(); }
    public static void setAeLearningRate(double v) { aeLearningRate.set(v); }

    public static int getAeBatchSize() { return aeBatchSize.get(); }
    public static void setAeBatchSize(int v) { aeBatchSize.set(v); }

    public static double getAeSupervisionWeight() { return aeSupervisionWeight.get(); }
    public static void setAeSupervisionWeight(double v) { aeSupervisionWeight.set(v); }

    public static double getAeValSplit() { return aeValSplit.get(); }
    public static void setAeValSplit(double v) { aeValSplit.set(v); }

    public static int getAeEarlyStopPatience() { return aeEarlyStopPatience.get(); }
    public static void setAeEarlyStopPatience(int v) { aeEarlyStopPatience.set(v); }

    public static boolean isAeClassWeights() { return aeClassWeights.get(); }
    public static void setAeClassWeights(boolean v) { aeClassWeights.set(v); }

    public static boolean isAeAugmentation() { return aeAugmentation.get(); }
    public static void setAeAugmentation(boolean v) { aeAugmentation.set(v); }

    public static String getAeInputMode() { return aeInputMode.get(); }
    public static void setAeInputMode(String v) { aeInputMode.set(v); }

    public static int getAeTileSize() { return aeTileSize.get(); }
    public static void setAeTileSize(int v) { aeTileSize.set(v); }

    public static boolean isAeIncludeMask() { return aeIncludeMask.get(); }
    public static void setAeIncludeMask(boolean v) { aeIncludeMask.set(v); }

    public static double getAeDownsample() { return aeDownsample.get(); }
    public static void setAeDownsample(double v) { aeDownsample.set(v); }

    public static String getAeNormalization() { return aeNormalization.get(); }
    public static void setAeNormalization(String v) { aeNormalization.set(v); }

    public static boolean isAeLabelFromLockedAnnotations() { return aeLabelFromLockedAnnotations.get(); }
    public static void setAeLabelFromLockedAnnotations(boolean v) { aeLabelFromLockedAnnotations.set(v); }

    public static boolean isAeLabelFromPoints() { return aeLabelFromPoints.get(); }
    public static void setAeLabelFromPoints(boolean v) { aeLabelFromPoints.set(v); }

    public static boolean isAeLabelFromDetections() { return aeLabelFromDetections.get(); }
    public static void setAeLabelFromDetections(boolean v) { aeLabelFromDetections.set(v); }

    public static boolean isAeCellsOnly() { return aeCellsOnly.get(); }
    public static void setAeCellsOnly(boolean v) { aeCellsOnly.set(v); }

    public static boolean hasAcknowledgedBackupWarning() { return acknowledgedBackupWarning.get(); }
    public static void setAcknowledgedBackupWarning(boolean v) { acknowledgedBackupWarning.set(v); }

    /**
     * Saves all current dialog values to persistent preferences.
     */
    public static void saveFromDialog(int latentDim, int epochs, double learningRate,
                                       int batchSize, double supervisionWeight,
                                       double valSplit, int earlyStopPatience,
                                       boolean classWeights, boolean augmentation,
                                       String inputMode, int tileSize, double downsample,
                                       boolean includeMask, String normalization,
                                       boolean labelLocked, boolean labelPoints,
                                       boolean labelDetections, boolean cellsOnly) {
        setAeLatentDim(latentDim);
        setAeEpochs(epochs);
        setAeLearningRate(learningRate);
        setAeBatchSize(batchSize);
        setAeSupervisionWeight(supervisionWeight);
        setAeValSplit(valSplit);
        setAeEarlyStopPatience(earlyStopPatience);
        setAeClassWeights(classWeights);
        setAeAugmentation(augmentation);
        setAeInputMode(inputMode);
        setAeTileSize(tileSize);
        setAeDownsample(downsample);
        setAeIncludeMask(includeMask);
        setAeNormalization(normalization);
        setAeLabelFromLockedAnnotations(labelLocked);
        setAeLabelFromPoints(labelPoints);
        setAeLabelFromDetections(labelDetections);
        setAeCellsOnly(cellsOnly);
    }

    // ==================== Advanced VAE Getters ====================

    public static double getAeKlBetaMax() { return aeKlBetaMax.get(); }
    public static int getAeKlCycles() { return aeKlCycles.get(); }
    public static double getAeKlRampFraction() { return aeKlRampFraction.get(); }
    public static double getAeFreeBits() { return aeFreeBits.get(); }
    public static double getAePretrainFraction() { return aePretrainFraction.get(); }
    // Measurement-mode augmentation
    public static double getAeAugNoise() { return aeAugNoise.get(); }
    public static void setAeAugNoise(double v) { aeAugNoise.set(v); }
    public static double getAeAugScale() { return aeAugScale.get(); }
    public static void setAeAugScale(double v) { aeAugScale.set(v); }
    public static double getAeAugDropout() { return aeAugDropout.get(); }
    public static void setAeAugDropout(double v) { aeAugDropout.set(v); }

    // Tile-mode augmentation
    public static boolean isAeAugFlipH() { return aeAugFlipH.get(); }
    public static void setAeAugFlipH(boolean v) { aeAugFlipH.set(v); }
    public static boolean isAeAugFlipV() { return aeAugFlipV.get(); }
    public static void setAeAugFlipV(boolean v) { aeAugFlipV.set(v); }
    public static boolean isAeAugRotation90() { return aeAugRotation90.get(); }
    public static void setAeAugRotation90(boolean v) { aeAugRotation90.set(v); }
    public static boolean isAeAugElastic() { return aeAugElastic.get(); }
    public static void setAeAugElastic(boolean v) { aeAugElastic.set(v); }
    public static double getAeAugElasticAlpha() { return aeAugElasticAlpha.get(); }
    public static void setAeAugElasticAlpha(double v) { aeAugElasticAlpha.set(v); }
    public static String getAeAugIntensityMode() { return aeAugIntensityMode.get(); }
    public static void setAeAugIntensityMode(String v) { aeAugIntensityMode.set(v); }
    public static double getAeAugIntensityAmount() { return aeAugIntensityAmount.get(); }
    public static void setAeAugIntensityAmount(double v) { aeAugIntensityAmount.set(v); }
    public static double getAeAugGaussNoise() { return aeAugGaussNoise.get(); }
    public static void setAeAugGaussNoise(double v) { aeAugGaussNoise.set(v); }
    public static double getAeGradClipNorm() { return aeGradClipNorm.get(); }
    public static double getAeLrSchedulerFactor() { return aeLrSchedulerFactor.get(); }
    public static int getAeLrSchedulerPatience() { return aeLrSchedulerPatience.get(); }
    public static int getAePointMatchDistance() { return aePointMatchDistance.get(); }
    public static int getAeTileBatchSize() { return aeTileBatchSize.get(); }

    // Clustering getters
    public static int getClusterSpatialKnn() { return clusterSpatialKnn.get(); }
    public static double getClusterTsnePerplexity() { return clusterTsnePerplexity.get(); }
    public static int getClusterHdbscanMinSamples() { return clusterHdbscanMinSamples.get(); }
    public static int getClusterMiniBatchSize() { return clusterMiniBatchSize.get(); }
    public static int getClusterBanksyPcaDims() { return clusterBanksyPcaDims.get(); }
    public static int getClusterPlotDpi() { return clusterPlotDpi.get(); }
    public static int getClusterPcaPrecursorComponents() { return clusterPcaPrecursorComponents.get(); }
    public static int getClusterPlotMaxFeatures() { return clusterPlotMaxFeatures.get(); }

    /**
     * Scale factor for "Save plot..." snapshots of the live JavaFX result tabs,
     * derived from {@link #getClusterPlotDpi()} against the 96 DPI a JavaFX
     * logical pixel represents. Snapshotting at 1:1 would hand the user a
     * screen-resolution PNG for exactly the tabs (heatmap, marker fingerprints)
     * that have no matplotlib equivalent, so they would be the worst figures in
     * the folder. One knob covers both kinds of plot rather than two that can
     * disagree.
     */
    public static double getSavedPlotSnapshotScale() {
        return Math.max(1.0, clusterPlotDpi.get() / 96.0);
    }
    public static boolean isClusterAutoRegeneratePlots() { return clusterAutoRegeneratePlots.get(); }
    public static void setClusterAutoRegeneratePlots(boolean v) { clusterAutoRegeneratePlots.set(v); }

    // Spatial Stats Expansion (v1) getters / setters
    public static String getSpatialGraphType() { return spatialGraphType.get(); }
    public static void setSpatialGraphType(String v) { spatialGraphType.set(v); }
    public static int getSpatialGraphK() { return spatialGraphK.get(); }
    public static void setSpatialGraphK(int v) { spatialGraphK.set(v); }
    public static double getSpatialGraphRadius() { return spatialGraphRadius.get(); }
    public static void setSpatialGraphRadius(double v) { spatialGraphRadius.set(v); }
    public static double getSpatialGraphDelaunayMaxEdge() { return spatialGraphDelaunayMaxEdge.get(); }
    public static void setSpatialGraphDelaunayMaxEdge(double v) { spatialGraphDelaunayMaxEdge.set(v); }
    public static int getSpatialPermutations() { return spatialPermutations.get(); }
    public static void setSpatialPermutations(int v) { spatialPermutations.set(v); }
    public static double getSpatialAutocorrThreshold() { return spatialAutocorrThreshold.get(); }
    public static void setSpatialAutocorrThreshold(double v) { spatialAutocorrThreshold.set(v); }
    public static boolean isSpatialUseSquidpyGraphForSmoothing() {
        return spatialUseSquidpyGraphForSmoothing.get();
    }
    public static void setSpatialUseSquidpyGraphForSmoothing(boolean v) {
        spatialUseSquidpyGraphForSmoothing.set(v);
    }
    public static boolean isSpatialPersistPlots() {
        return spatialPersistPlots.get();
    }
    public static void setSpatialPersistPlots(boolean v) {
        spatialPersistPlots.set(v);
    }

    // Spatial graph overlay getters / setters
    public static boolean isSpatialPushConnectionsToViewer() {
        return spatialPushConnectionsToViewer.get();
    }
    public static void setSpatialPushConnectionsToViewer(boolean v) {
        spatialPushConnectionsToViewer.set(v);
    }
    public static int getSpatialConnectionsPromptThreshold() {
        return spatialConnectionsPromptThreshold.get();
    }
    public static void setSpatialConnectionsPromptThreshold(int v) {
        spatialConnectionsPromptThreshold.set(v);
    }
    public static double getSpatialDelaunayMaxEdgeUm() {
        return spatialDelaunayMaxEdgeUm.get();
    }
    public static void setSpatialDelaunayMaxEdgeUm(double v) {
        spatialDelaunayMaxEdgeUm.set(v);
    }
    public static boolean isSpatialWriteNodeMeasurements() {
        return spatialWriteNodeMeasurements.get();
    }
    public static void setSpatialWriteNodeMeasurements(boolean v) {
        spatialWriteNodeMeasurements.set(v);
    }
    public static boolean isSpatialWriteComponentMeasurements() {
        return spatialWriteComponentMeasurements.get();
    }
    public static void setSpatialWriteComponentMeasurements(boolean v) {
        spatialWriteComponentMeasurements.set(v);
    }
    public static boolean isSpatialLimitEdgesBySameClass() {
        return spatialLimitEdgesBySameClass.get();
    }
    public static void setSpatialLimitEdgesBySameClass(boolean v) {
        spatialLimitEdgesBySameClass.set(v);
    }

    // Phenotyping getters
    public static int getPhenoHistogramBins() { return phenoHistogramBins.get(); }
    public static int getPhenoMinValidValues() { return phenoMinValidValues.get(); }
    public static int getPhenoGmmMaxIter() { return phenoGmmMaxIter.get(); }
    public static double getPhenoGammaStdMultiplier() { return phenoGammaStdMultiplier.get(); }
    public static double getPhenoGateMax() { return phenoGateMax.get(); }



    // LLM Cluster Explainer getters / setters
    public static String getLlmProvider() { return llmProvider.get(); }
    public static void setLlmProvider(String v) { llmProvider.set(v); }
    public static String getLlmAnthropicModel() { return llmAnthropicModel.get(); }
    public static void setLlmAnthropicModel(String v) { llmAnthropicModel.set(v); }
    public static String getLlmOllamaModel() { return llmOllamaModel.get(); }
    public static void setLlmOllamaModel(String v) { llmOllamaModel.set(v); }
    public static String getLlmOllamaEndpoint() { return llmOllamaEndpoint.get(); }
    public static void setLlmOllamaEndpoint(String v) { llmOllamaEndpoint.set(v); }
    public static int getLlmTopMarkers() { return llmTopMarkers.get(); }
    public static void setLlmTopMarkers(int v) { llmTopMarkers.set(v); }
    public static int getLlmTimeoutSec() { return llmTimeoutSec.get(); }
    public static void setLlmTimeoutSec(int v) { llmTimeoutSec.set(v); }

    // Service getters
    public static int getTaskMaxRetries() { return taskMaxRetries.get(); }
    public static int getTaskRetrySleepMs() { return taskRetrySleepMs.get(); }
    public static int getShutdownTimeoutMs() { return shutdownTimeoutMs.get(); }

    // ==================== Preferences Pane ====================

    /**
     * Installs QP-CAT preferences into QuPath's Edit > Preferences dialog.
     */
    public static void installPreferences(QuPathGUI qupath) {
        if (qupath == null) return;

        ObservableList<org.controlsfx.control.PropertySheet.Item> items =
                qupath.getPreferencePane().getPropertySheet().getItems();

        // --- KL Annealing ---
        items.add(new PropertyItemBuilder<>(aeKlBetaMax, Double.class)
                .name("KL Beta Max")
                .category(CATEGORY_VAE)
                .description(Tooltips.wrap("Maximum KL divergence weight per annealing cycle (default: 0.5). "
                        + "Controls reconstruction vs regularization balance. "
                        + "Lower = better reconstruction, higher = smoother latent space. Range: 0.1-1.0."))
                .build());

        items.add(new PropertyItemBuilder<>(aeKlCycles, Integer.class)
                .name("KL Annealing Cycles")
                .category(CATEGORY_VAE)
                .description(Tooltips.wrap("Number of cyclical KL annealing cycles (default: 4). "
                        + "More cycles = more exploration before regularization. "
                        + "Set to 1 for monotonic annealing. Range: 1-10."))
                .build());

        items.add(new PropertyItemBuilder<>(aeKlRampFraction, Double.class)
                .name("KL Ramp Fraction")
                .category(CATEGORY_VAE)
                .description(Tooltips.wrap("Fraction of each cycle spent ramping KL from 0 to beta_max (default: 0.8). "
                        + "The remaining fraction holds at beta_max. Range: 0.5-1.0."))
                .build());

        items.add(new PropertyItemBuilder<>(aeFreeBits, Double.class)
                .name("Free Bits (nats)")
                .category(CATEGORY_VAE)
                .description(Tooltips.wrap("Minimum KL per latent dimension to prevent posterior collapse (default: 0.25). "
                        + "Higher = stronger anti-collapse but less smooth latent space. Range: 0.0-1.0."))
                .build());

        items.add(new PropertyItemBuilder<>(aePretrainFraction, Double.class)
                .name("Unsupervised Pre-train Fraction")
                .category(CATEGORY_VAE)
                .description(Tooltips.wrap("Fraction of epochs to train without classification loss (default: 0.1). "
                        + "Gives the latent space structure before labels are introduced. Range: 0.0-0.5."))
                .build());

        // Augmentation settings are in the dialog's collapsible section, not here.

        // --- Training ---
        items.add(new PropertyItemBuilder<>(aeGradClipNorm, Double.class)
                .name("Gradient Clip Max Norm")
                .category(CATEGORY_VAE)
                .description(Tooltips.wrap("Maximum gradient norm for clipping (default: 1.0). "
                        + "Prevents exploding gradients. Range: 0.5-5.0."))
                .build());

        items.add(new PropertyItemBuilder<>(aeLrSchedulerFactor, Double.class)
                .name("LR Scheduler Reduction Factor")
                .category(CATEGORY_VAE)
                .description(Tooltips.wrap("Factor to reduce learning rate on plateau (default: 0.5 = halve). "
                        + "Range: 0.1-0.9."))
                .build());

        items.add(new PropertyItemBuilder<>(aeLrSchedulerPatience, Integer.class)
                .name("LR Scheduler Patience")
                .category(CATEGORY_VAE)
                .description(Tooltips.wrap("Epochs without improvement before reducing LR (default: 10). "
                        + "Range: 5-50."))
                .build());

        // --- Operational ---
        items.add(new PropertyItemBuilder<>(aePointMatchDistance, Integer.class)
                .name("Point Annotation Match Distance (px)")
                .category(CATEGORY_VAE)
                .description(Tooltips.wrap("Maximum distance in pixels to match a point annotation to the nearest "
                        + "detection (default: 50). Increase for low-resolution images or large cells."))
                .build());

        items.add(new PropertyItemBuilder<>(aeTileBatchSize, Integer.class)
                .name("Tile I/O Batch Size")
                .category(CATEGORY_VAE)
                .description(Tooltips.wrap("Number of tiles read/written per batch during tile-mode training (default: 500). "
                        + "Higher values use more memory but fewer I/O operations. Range: 100-2000."))
                .build());

        // --- Run Clustering ---

        items.add(new PropertyItemBuilder<>(clusterSpatialKnn, Integer.class)
                .name("Spatial Smoothing K-NN")
                .category(CATEGORY_CLUSTERING)
                .description(Tooltips.wrap("Number of spatial neighbors for graph convolution smoothing (default: 15). "
                        + "Higher = more smoothing across nearby cells. Range: 5-50."))
                .build());

        items.add(new PropertyItemBuilder<>(clusterTsnePerplexity, Double.class)
                .name("t-SNE Perplexity")
                .category(CATEGORY_CLUSTERING)
                .description(Tooltips.wrap("Perplexity for t-SNE embedding (default: 30). "
                        + "Controls local vs global structure balance. Range: 5-100."))
                .build());

        items.add(new PropertyItemBuilder<>(clusterHdbscanMinSamples, Integer.class)
                .name("HDBSCAN Min Samples")
                .category(CATEGORY_CLUSTERING)
                .description(Tooltips.wrap("Starting value of the HDBSCAN min_samples spinner "
                        + "(default: 0 = auto, which follows scikit-learn and uses min_cluster_size). "
                        + "Higher = a smoother density estimate, cleaner separation and more noise; "
                        + "a small value with a large min_cluster_size returns one giant cluster."))
                .build());

        items.add(new PropertyItemBuilder<>(clusterMiniBatchSize, Integer.class)
                .name("MiniBatch KMeans Batch Size")
                .category(CATEGORY_CLUSTERING)
                .description(Tooltips.wrap("Batch size for MiniBatch KMeans algorithm (default: 1024). "
                        + "Larger = more accurate but slower. Range: 256-8192."))
                .build());

        items.add(new PropertyItemBuilder<>(clusterBanksyPcaDims, Integer.class)
                .name("BANKSY PCA Dimensions")
                .category(CATEGORY_CLUSTERING)
                .description(Tooltips.wrap("Number of PCA dimensions for BANKSY spatial clustering "
                        + "(default: 20). Higher captures more variance but is slower. Range: 5-50. "
                        + "Runs stay repeatable either way, but changing it changes the resulting "
                        + "clusters, so BANKSY runs at different values are not comparable with "
                        + "each other."))
                .build());

        items.add(new PropertyItemBuilder<>(clusterPcaPrecursorComponents, Integer.class)
                .name("PCA Precursor Components")
                .category(CATEGORY_CLUSTERING)
                .description(Tooltips.wrap("How many principal components to keep when you tick 'Reduce "
                        + "features with PCA before clustering' in the Run Clustering dialog "
                        + "(default: 50). That option is OFF unless you turn it on for a run. "
                        + "This count is also the threshold at which it does anything: with "
                        + "fewer features than this, clustering uses the full matrix. "
                        + "Clamped to below the feature and cell counts. More components "
                        + "retain more variance and reduce the speed-up. Runs stay repeatable "
                        + "either way, but changing this changes the resulting clusters, so runs "
                        + "record the count they used."))
                .build());

        items.add(new PropertyItemBuilder<>(clusterPlotMaxFeatures, Integer.class)
                .name("Plot Feature Limit")
                .category(CATEGORY_CLUSTERING)
                .description(Tooltips.wrap("Most features the dot plot, matrix plot and stacked violin will "
                        + "draw (default: 40). These plots use one column per feature, so a "
                        + "compartment-heavy panel (say 2 markers x 34 compartments = 442 "
                        + "features) becomes both unreadable and slow -- the stacked violin fits "
                        + "a curve per feature per cluster. Above this limit they show the most "
                        + "cluster-discriminative features instead, taking an even share from "
                        + "each cluster, and the figure states how many of how many it is "
                        + "showing. Set it above your feature count to always plot everything. "
                        + "The heatmap and marker rankings always cover the full panel."))
                .build());

        items.add(new PropertyItemBuilder<>(clusterAutoRegeneratePlots, Boolean.class)
                .name("Auto-Regenerate Static Plots on Color Change")
                .category(CATEGORY_CLUSTERING)
                .description(Tooltips.wrap("When enabled, editing a cluster color in the Results window "
                        + "automatically regenerates the static matplotlib PNGs (embedding "
                        + "and spatial scatter) so they match the new colors; QP-CAT shows a "
                        + "brief notice while it runs. Default off: the interactive plots "
                        + "recolor instantly, and PNG regeneration costs a short Python "
                        + "round-trip. You can always regenerate on demand with the "
                        + "'Regenerate static plots' button."))
                .build());

        // --- Python environment ---

        items.add(new PropertyItemBuilder<>(envBaseDir, String.class)
                .name("Environment location")
                .category(CATEGORY_ENV)
                // DIRECTORY gives QuPath's own folder chooser, the same control
                // used by other path preferences -- rather than making the user
                // type or paste an absolute path.
                .propertyType(PropertyItemBuilder.PropertyType.DIRECTORY)
                .description(Tooltips.wrap(
                        "Directory the Python environment is built under. Leave blank for the "
                        + "default (~/.local/share/appose), which is right for most machines.\n\n"
                        + "Set this when the home directory is quota-limited -- on HPC and "
                        + "managed desktops a multi-gigabyte environment fails there with "
                        + "'Quota exceeded (os error 122)'. Point it at scratch or project "
                        + "storage instead.\n\n"
                        + "Changing this builds a NEW environment; the old one is left in place "
                        + "and QP-CAT offers to remove it only after the new one works."))
                .build());

        items.add(new PropertyItemBuilder<>(envVariant, String.class)
                .name("Compute variant")
                .category(CATEGORY_ENV)
                // A closed choice: any other value would silently fall back to
                // CPU, which is worse than not offering it.
                .propertyType(PropertyItemBuilder.PropertyType.CHOICE)
                .choices(java.util.List.of("CPU", "GPU"))
                .description(Tooltips.wrap(
                        "Which environment to install: 'CPU' (default, installs anywhere) or "
                        + "'GPU' (CUDA, and REQUIRES an NVIDIA GPU -- it cannot be installed "
                        + "without one).\n\n"
                        + "These cannot be one environment: a lockfile pins exact package "
                        + "builds, and a CPU build of PyTorch cannot use a GPU. Today the autoencoder "
                        + "and Harmony batch correction benefit; see documentation/setup.md "
                        + "(\"CPU or GPU\") for what is and is not accelerated.\n\n"
                        + "Switching builds a separate environment and re-downloads several GB."))
                .build());

        items.add(new PropertyItemBuilder<>(ApposeGpu.preferenceProperty(), String.class)
                .propertyType(PropertyItemBuilder.PropertyType.CHOICE)
                .choices(ApposeGpu.preferenceChoices())
                .name(ApposeGpu.PREFERENCE_NAME)
                .category(CATEGORY_ENV)
                .description(Tooltips.wrap(ApposeGpu.preferenceDescription()))
                .build());

        items.add(new PropertyItemBuilder<>(gpuGraphPython, String.class)
                .name("GPU (RAPIDS): Python")
                .category(CATEGORY_ENV)
                .description(Tooltips.wrap(
                        "The Python of a RAPIDS environment you installed yourself (cuML, cuGraph, "
                        + "rapids-singlecell, cupy, umap-learn, scipy, numpy; the manifest ships in "
                        + "the documentation). "
                        + "With it set, the Clustering dialog offers 'Neighbor graph and Leiden on the "
                        + "GPU' for Leiden runs, and the Clustering and Embedding dialogs offer 'UMAP "
                        + "on the GPU'.\n\n"
                        + "On Windows this is a path inside WSL2, for example "
                        + "/home/you/rapids/.pixi/envs/default/bin/python; QP-CAT starts it through "
                        + "wsl.exe and hands the matrix over as a file. On Linux it is a local path. "
                        + "Leave blank for the CPU path. QP-CAT never installs or changes this environment."))
                .build());

        items.add(new PropertyItemBuilder<>(gpuGraphScratchDir, String.class)
                .name("GPU (RAPIDS): scratch folder")
                .category(CATEGORY_ENV)
                .description(Tooltips.wrap(
                        "Where the hand-over files go (the matrix in; the graph and labels, or the "
                        + "UMAP coordinates, out; removed after the run). Blank: on Linux, $TMPDIR when the "
                        + "scheduler sets one, else a folder beside the RAPIDS environment; on Windows, "
                        + "~/.cache/qpcat-gpu inside WSL2. On a networked home directory, point this at "
                        + "scratch. On Windows this is a path inside WSL2."))
                .build());

        items.add(new PropertyItemBuilder<>(workerSingleOpenMpThread, Boolean.class)
                .name("Limit the Python worker to one OpenMP thread")
                .category(CATEGORY_ENV)
                .description(Tooltips.wrap(
                        "Start the Python worker with OMP_NUM_THREADS=1. Default on for Windows, "
                        + "off elsewhere.\n\n"
                        + "On Windows the worker loads two OpenMP runtimes (MSVC's for scikit-learn, "
                        + "LLVM's for MKL and PyTorch) and Compute Thresholds hung until this variable "
                        + "was set (issue #24). With it, scikit-learn (including its HDBSCAN), MKL and "
                        + "CPU PyTorch run on one thread; UMAP runs on numba's own pool and is not affected.\n\n"
                        + "Takes effect the next time the worker starts (restart QuPath). A value "
                        + "you set yourself in the system environment is left alone."))
                .build());

        // --- Spatial Statistics Expansion (v1) ---

        items.add(new PropertyItemBuilder<>(spatialGraphType, String.class)
                .name("Spatial Graph Type")
                .category(CATEGORY_CLUSTERING)
                .description(Tooltips.wrap("Graph constructor used by spatial feature smoothing and the new "
                        + "Ripley/Geary/co-occurrence statistics. One of 'knn', 'radius', or "
                        + "'delaunay'. Default: knn. Pick in the Run Clustering dialog as well; "
                        + "this preference is the persisted default."))
                .build());

        items.add(new PropertyItemBuilder<>(spatialGraphK, Integer.class)
                .name("Spatial Graph kNN k")
                .category(CATEGORY_CLUSTERING)
                .description(Tooltips.wrap("Number of nearest neighbors when graph type is kNN (default: 15). "
                        + "Range: 2-200. Higher values produce smoother spatial structure but "
                        + "blur small features."))
                .build());

        items.add(new PropertyItemBuilder<>(spatialGraphRadius, Double.class)
                .name("Spatial Graph Radius (um)")
                .category(CATEGORY_CLUSTERING)
                .description(Tooltips.wrap("Maximum distance for two cells to be neighbors when graph type is "
                        + "radius, in microns (pixels only when an image in the run has no pixel "
                        + "size). -1 = auto-derive from "
                        + "median nearest-neighbor distance."))
                .build());

        items.add(new PropertyItemBuilder<>(spatialGraphDelaunayMaxEdge, Double.class)
                .name("Spatial Graph Delaunay Max Edge (px)")
                .category(CATEGORY_CLUSTERING)
                .description(Tooltips.wrap("Maximum allowed edge length after Delaunay triangulation; longer "
                        + "edges are pruned. -1 = keep all edges. Useful when the tissue has "
                        + "large empty regions that should not be bridged."))
                .build());

        items.add(new PropertyItemBuilder<>(spatialPermutations, Integer.class)
                .name("Spatial Stats Permutations")
                .category(CATEGORY_CLUSTERING)
                .description(Tooltips.wrap("Number of random permutations for neighborhood "
                        + "enrichment, Moran's I and Geary's C. "
                        + "0 = adaptive default (1000 for <= 50k cells, 100 for 50k-500k, "
                        + "50 above). Positive values override the adaptive default. Below 100 "
                        + "the run warns: a permutation p-value cannot fall below "
                        + "1 / (permutations + 1), so 19 or fewer can never reach 0.05."))
                .build());

        items.add(new PropertyItemBuilder<>(spatialAutocorrThreshold, Double.class)
                .name("Spatial Autocorrelation Threshold")
                .category(CATEGORY_CLUSTERING)
                .description(Tooltips.wrap("Moran's I at or above this counts a measurement as spatially "
                        + "structured in an image (Geary's C: at or below 1 minus this). The "
                        + "Spatial Autocorrelation and Geary's C tables count the images that "
                        + "pass it. Default 0.05, the cut 10x Genomics' Loupe Browser uses for "
                        + "its spatial enrichment table."))
                .build());

        items.add(new PropertyItemBuilder<>(spatialUseSquidpyGraphForSmoothing, Boolean.class)
                .name("Spatial Smoothing: Use Squidpy Graph")
                .category(CATEGORY_CLUSTERING)
                .description(Tooltips.wrap("Route spatial feature smoothing through squidpy's spatial_neighbors "
                        + "so the same graph backs both smoothing and the new statistics. "
                        + "Default: off. The v0 smoothing path uses an inline sklearn kNN graph "
                        + "with (A + I) row-normalization; the squidpy path uses pure-A "
                        + "connectivity, which can produce subtly different cluster labels at "
                        + "boundaries. Enable only after verifying numerical equivalence on a "
                        + "representative project."))
                .build());

        items.add(new PropertyItemBuilder<>(chooseKSilhouetteCap, Integer.class)
                .name("Choose k: silhouette cell cap")
                .category(CATEGORY_CLUSTERING)
                .description(Tooltips.wrap("Cells the silhouette is computed on inside "
                        + "\"Choose k...\". It needs the full pairwise distance matrix, so it "
                        + "is O(n^2) in memory as well as time: 10,000 cells needs 0.8 GB, "
                        + "300,000 would need 720 GB. The subsample is seeded, so the answer "
                        + "is reproducible, and the dialog says how many cells it used. 0 "
                        + "removes the cap, which on a large run will exhaust memory."))
                .build());

        items.add(new PropertyItemBuilder<>(chooseKGapReferences, Integer.class)
                .name("Choose k: gap-statistic reference datasets")
                .category(CATEGORY_CLUSTERING)
                .description(Tooltips.wrap("Tibshirani's B: how many uniform reference "
                        + "datasets to fit per k. Each costs a KMeans fit, so the sweep takes "
                        + "roughly B times longer with the gap than without it. Worth paying: "
                        + "the gap is the only statistic in the sweep that can report NO "
                        + "cluster structure -- measured on pure noise it said k = 1 in five "
                        + "runs out of five, while the elbow and silhouette both named a k. "
                        + "0 skips it."))
                .build());

        // Color maps are offered PER FAMILY, so there are two preferences rather
        // than one. Listing them as free-text is deliberate: the available names
        // depend on what the user has dropped in QuPath's colormaps directory,
        // which cannot be enumerated at the time this list is built. The heatmap's
        // own combo is the discoverable control; this is for persistence and for
        // headless runs.
        items.add(new PropertyItemBuilder<>(heatmapColorMapSequential, String.class)
                .name("Heatmap color map: sequential (no meaningful zero)")
                .category(CATEGORY_CLUSTERING)
                .description(Tooltips.wrap("Color map for values with no center -- raw, "
                        + "min-max or percentile-normalized intensities, and the scanpy "
                        + "dotplot / matrixplot, which rescale each marker to 0-1. "
                        + "Default Viridis. Pick from the Colors box in the heatmap "
                        + "instead of typing here; a name that is not installed falls "
                        + "back to the default rather than failing."))
                .build());

        items.add(new PropertyItemBuilder<>(heatmapColorMapDiverging, String.class)
                .name("Heatmap color map: diverging (zero means something)")
                .category(CATEGORY_CLUSTERING)
                .description(Tooltips.wrap("Color map for values with a meaningful "
                        + "center -- Z-scored means, and co-occurrence ratios whose null "
                        + "is 1.0. Default Blue-White-Red, which is what QP-CAT has "
                        + "always drawn. A diverging map is only ever offered for data "
                        + "that HAS a center: on raw intensities its pale midpoint would "
                        + "land on an arbitrary number and invite reading it as average."))
                .build());

        items.add(new PropertyItemBuilder<>(heatmapSharedScale, Boolean.class)
                .name("Heatmap: shared color scale centered on 0")
                .category(CATEGORY_CLUSTERING)
                .description(Tooltips.wrap("Off (default), each marker is stretched between "
                        + "its own lowest and highest cluster, so every marker's extremes are "
                        + "pure blue and pure red whatever the spread -- and the same color "
                        + "means different numbers in different columns. On, the whole map "
                        + "uses ONE scale symmetric about zero, so white is zero and a color "
                        + "means the same number everywhere. With the default Z-score "
                        + "normalization those numbers are standard deviations from each "
                        + "marker's mean across all cells. Also switchable per results window "
                        + "from the Scale box on the Heatmap tab."))
                .build());

        items.add(new PropertyItemBuilder<>(repVisualChannelsOnly, Boolean.class)
                .name("Representative cells: only mean/median channels")
                .category(CATEGORY_CLUSTERING)
                .description(Tooltips.wrap("When picking which channels to render a cluster's "
                        + "crops in, use only markers whose name mentions a mean, an average "
                        + "or a median. On by default. A standard deviation, max or range can "
                        + "rank highly for a cluster while the channel is blank where that "
                        + "cluster lives -- the crop then shows nothing, which reads as a "
                        + "broken image rather than as a result. Turn off to let any "
                        + "top-ranked marker supply a channel."))
                .build());

        items.add(new PropertyItemBuilder<>(pagaEdgeThreshold, Double.class)
                .name("PAGA: weakest edge to draw")
                .category(CATEGORY_CLUSTERING)
                .description(Tooltips.wrap("PAGA can connect every cluster to every other, "
                        + "so a run with many clusters draws hundreds of lines and arrives as "
                        + "a solid black mass. Edges weaker than this are not drawn. "
                        + "Default 0.05. Set 0 to draw every edge (scanpy's own default is "
                        + "0.01, which keeps very nearly all of them); raise it to keep only "
                        + "the strongest connections."))
                .build());

        items.add(new PropertyItemBuilder<>(reuseBetweenRuns, Boolean.class)
                .name("Reuse the neighbor graph between runs")
                .category(CATEGORY_CLUSTERING)
                .description(Tooltips.wrap("Keep the last run's Leiden neighbor graph and "
                        + "embedding in memory, so a run that changes only the resolution "
                        + "(or anything else downstream of them) skips rebuilding them. On "
                        + "by default. Results are the same either way: a graph is reused "
                        + "only for the same cells, in the same order, after the same "
                        + "normalization, batch correction and PCA, with the same "
                        + "n_neighbors and seed. At most a tenth of this machine's memory is "
                        + "kept, and it is freed when you close the Run Clustering dialog, "
                        + "open another project, or start another kind of analysis. Turn "
                        + "off to keep nothing between runs."))
                .build());

        items.add(new PropertyItemBuilder<>(closeDialogAfterRun, Boolean.class)
                .name("Close the clustering dialog when a run finishes")
                .category(CATEGORY_CLUSTERING)
                .description(Tooltips.wrap("When a run completes and its results window "
                        + "opens, also close the Run Clustering dialog. Off by default: the "
                        + "dialog reopens on whatever you last ran in that project, so "
                        + "leaving it up is how you change one setting and go again. Turn it "
                        + "on if you would rather not have it sitting in front of the "
                        + "results. A canceled or failed run never closes the dialog."))
                .build());

        items.add(new PropertyItemBuilder<>(spatialPersistPlots, Boolean.class)
                .name("Spatial Stats: Save Matplotlib PNGs")
                .category(CATEGORY_CLUSTERING)
                .description(Tooltips.wrap("When enabled (default), each spatial statistic that runs "
                        + "(Ripley L, Geary's C, co-occurrence) also writes a matplotlib PNG "
                        + "into the per-result plot directory. Filenames: ripley_k_l.png, "
                        + "geary_c.png, co_occurrence_pairwise.png, co_occurrence_one_vs_rest.png. "
                        + "Required for Export > Export figures (batch)... to include these "
                        + "plots; disable only to skip the savefig step entirely."))
                .build());

        // --- Spatial Graph Overlay ---

        items.add(new PropertyItemBuilder<>(spatialPushConnectionsToViewer, Boolean.class)
                .name("Spatial Overlay: Push Connections to Viewer")
                .category(CATEGORY_CLUSTERING)
                .description(Tooltips.wrap("When enabled (default), the spatial neighbor graph is "
                        + "pushed to QuPath's PathObjectConnections slot after every "
                        + "Spatial Statistics run so View -> Show object connections "
                        + "renders the edges. Disable to keep the graph internal to "
                        + "QP-CAT."))
                .build());

        items.add(new PropertyItemBuilder<>(spatialConnectionsPromptThreshold, Integer.class)
                .name("Spatial Overlay: Prompt Above N Edges")
                .category(CATEGORY_CLUSTERING)
                .description(Tooltips.wrap("Above this undirected edge count (default 250000), "
                        + "QP-CAT prompts before pushing the spatial graph to the "
                        + "viewer. Large graphs can slow pan and zoom. Raise on a "
                        + "fast workstation, lower on a remote-desktop session."))
                .build());

        items.add(new PropertyItemBuilder<>(spatialDelaunayMaxEdgeUm, Double.class)
                .name("Spatial Overlay: Delaunay Max Edge (microns)")
                .category(CATEGORY_CLUSTERING)
                .description(Tooltips.wrap("Maximum allowed edge length after Delaunay "
                        + "triangulation, in microns; longer edges are pruned. "
                        + "-1 = no pruning. Used when the current image has a "
                        + "pixel-size calibration; otherwise the pixel-based "
                        + "delaunayMaxEdge preference applies."))
                .build());

        items.add(new PropertyItemBuilder<>(spatialWriteNodeMeasurements, Boolean.class)
                .name("Spatial Overlay: Write Node Measurements")
                .category(CATEGORY_CLUSTERING)
                .description(Tooltips.wrap("When enabled (default), every Spatial Statistics run "
                        + "writes QPCAT spatial: Num neighbors, Mean/Median/Max/Min "
                        + "distance to each cell's measurement table. With Delaunay "
                        + "graphs, Mean/Max triangle area are also written."))
                .build());

        items.add(new PropertyItemBuilder<>(spatialWriteComponentMeasurements, Boolean.class)
                .name("Spatial Overlay: Write Component Measurements")
                .category(CATEGORY_CLUSTERING)
                .description(Tooltips.wrap("Opt-in (default off). For each graph-connected "
                        + "component, write QPCAT component: size and "
                        + "QPCAT component: mean: <X> for every existing numeric "
                        + "measurement. NOTE: graph components are NOT Leiden "
                        + "clusters; see documentation/spatial-neighborhoods.md."))
                .build());

        items.add(new PropertyItemBuilder<>(spatialLimitEdgesBySameClass, Boolean.class)
                .name("Spatial Overlay: Limit Edges to Same Class")
                .category(CATEGORY_CLUSTERING)
                .description(Tooltips.wrap("Post-hoc filter on the displayed spatial graph "
                        + "(default off). Hides edges connecting cells of different "
                        + "classes. Toggle on after phenotyping to visualize "
                        + "same-type neighborhoods; toggle off to restore the full "
                        + "graph. Does not re-run clustering."))
                .build());

        // --- Run Phenotyping ---

        items.add(new PropertyItemBuilder<>(phenoHistogramBins, Integer.class)
                .name("Histogram Bins")
                .category(CATEGORY_PHENOTYPING)
                .description(Tooltips.wrap("Number of bins for marker histograms and threshold computation (default: 50). "
                        + "More bins = finer resolution but noisier for small datasets. Range: 20-200."))
                .build());

        items.add(new PropertyItemBuilder<>(phenoMinValidValues, Integer.class)
                .name("Min Valid Values for Threshold")
                .category(CATEGORY_PHENOTYPING)
                .description(Tooltips.wrap("Minimum non-zero values per marker to compute auto-threshold (default: 10). "
                        + "Markers with fewer values are skipped. Range: 2-100."))
                .build());

        items.add(new PropertyItemBuilder<>(phenoGmmMaxIter, Integer.class)
                .name("GMM Max Iterations")
                .category(CATEGORY_PHENOTYPING)
                .description(Tooltips.wrap("Maximum iterations for Gaussian Mixture Model threshold fitting (default: 200). "
                        + "Increase if GMM fails to converge. Range: 50-1000."))
                .build());

        items.add(new PropertyItemBuilder<>(phenoGammaStdMultiplier, Double.class)
                .name("Gamma Threshold Std Multiplier")
                .category(CATEGORY_PHENOTYPING)
                .description(Tooltips.wrap("Threshold = mode + N*std for gamma distribution method (default: 1.0). "
                        + "Higher = stricter positive threshold. Range: 0.5-3.0."))
                .build());

        items.add(new PropertyItemBuilder<>(phenoGateMax, Double.class)
                .name("Gate Threshold Max")
                .category(CATEGORY_PHENOTYPING)
                .description(Tooltips.wrap("Maximum value for per-marker gate threshold spinners (default: 5.0). "
                        + "Increase if your normalized values exceed this range."))
                .build());

        // --- LLM Cluster Explainer ---

        items.add(new PropertyItemBuilder<>(llmProvider, String.class)
                .name("Provider")
                .category(CATEGORY_LLM)
                .description(Tooltips.wrap("LLM provider used by the Cluster Explainer tab "
                        + "(NONE / ANTHROPIC / OLLAMA / CHATBOT). CHATBOT carries the prompt to any chatbot by clipboard and needs no key. Pick a provider, then enter "
                        + "your API key or Ollama endpoint inside the tab itself. "
                        + "The API key is held in memory only and is never written "
                        + "to this preferences file."))
                .build());

        items.add(new PropertyItemBuilder<>(llmAnthropicModel, String.class)
                .name("Anthropic Model")
                .category(CATEGORY_LLM)
                .description(Tooltips.wrap("Anthropic model id used when Provider is ANTHROPIC "
                        + "(default: claude-sonnet-5-5). The Model box in the tab is editable, so any id the provider accepts can be typed there."))
                .build());

        items.add(new PropertyItemBuilder<>(llmOllamaModel, String.class)
                .name("Ollama Model")
                .category(CATEGORY_LLM)
                .description(Tooltips.wrap("Local Ollama model id used when Provider is OLLAMA "
                        + "(default: llama3.1:8b). Run 'ollama pull <name>' first."))
                .build());

        items.add(new PropertyItemBuilder<>(llmOllamaEndpoint, String.class)
                .name("Ollama Endpoint")
                .category(CATEGORY_LLM)
                .description(Tooltips.wrap("Base URL of your local Ollama server "
                        + "(default: http://localhost:11434)."))
                .build());

        items.add(new PropertyItemBuilder<>(llmTopMarkers, Integer.class)
                .name("Top Markers Per Cluster")
                .category(CATEGORY_LLM)
                .description(Tooltips.wrap("Default number of top markers per cluster sent in the "
                        + "prompt (default: 10). The dialog clamps to the number of "
                        + "markers actually available in the marker rankings JSON."))
                .build());

        items.add(new PropertyItemBuilder<>(llmTimeoutSec, Integer.class)
                .name("Request Timeout (seconds)")
                .category(CATEGORY_LLM)
                .description(Tooltips.wrap("Timeout for a single LLM HTTP request "
                        + "(default: 60). Increase for slow local models on CPU."))
                .build());

        // --- General ---

        items.add(new PropertyItemBuilder<>(taskMaxRetries, Integer.class)
                .name("Task Max Retries")
                .category(CATEGORY_GENERAL)
                .description(Tooltips.wrap("Attempts for a task whose Python worker went stale (Appose 'thread death' "
                        + "before any Python ran). The worker is replaced before each retry, so a retry never "
                        + "runs beside a zombie copy of the task (default: 3). Range: 1-10."))
                .build());

        items.add(new PropertyItemBuilder<>(taskRetrySleepMs, Integer.class)
                .name("Task Retry Sleep (ms)")
                .category(CATEGORY_GENERAL)
                .description(Tooltips.wrap("Milliseconds to wait after replacing the worker, times the attempt "
                        + "number, before the retry (default: 200). Range: 100-2000."))
                .build());

        items.add(new PropertyItemBuilder<>(shutdownTimeoutMs, Integer.class)
                .name("Python Shutdown Timeout (ms)")
                .category(CATEGORY_GENERAL)
                .description(Tooltips.wrap("Milliseconds to wait for Python service shutdown (default: 5000). "
                        + "Increase if Python tasks take longer to stop gracefully."))
                .build());

        items.add(new PropertyItemBuilder<>(clusterPlotDpi, Integer.class)
                .name("Plot resolution (DPI)")
                .category(CATEGORY_CLUSTERING)
                .description(Tooltips.wrap("Resolution of the saved analysis figures "
                        + "(default: 300). At 150 a stacked violin on 34 markers gives only "
                        + "about 42 pixels per violin, which no amount of zooming recovers. "
                        + "Higher costs disk and render time. Range: 100-600. Also scales "
                        + "the results window's 'Save plot...' export, which snapshots the "
                        + "on-screen tab, so it matches these figures."))
                .build());

        items.add(new PropertyItemBuilder<>(acknowledgedBackupWarning, Boolean.class)
                .name("Backup Warning Acknowledged")
                .category(CATEGORY_GENERAL)
                .description(Tooltips.wrap("When checked, the one-time 'back up your project before running "
                        + "classification-changing tools' warning has been dismissed and will "
                        + "not show again. Uncheck to see the warning again the next time you "
                        + "open a clustering / phenotyping tool."))
                .build());
    }
}
