package qupath.ext.qpcat.ui;

import qupath.ext.qpcat.service.QpcatPaths;
import static qupath.ext.qpcat.ui.UiLabels.tipLabel;

import javafx.animation.KeyFrame;
import javafx.animation.PauseTransition;
import javafx.animation.Timeline;
import javafx.application.Platform;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.scene.control.cell.CheckBoxListCell;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Modality;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.util.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import qupath.ext.qpcat.controller.ClusteringWorkflow;
import qupath.ext.qpcat.model.JobOutcome;
import qupath.ext.qpcat.model.FoldChanges;
import qupath.ext.qpcat.model.GateSet;
import qupath.ext.qpcat.model.ChooseKResult;
import qupath.ext.qpcat.model.ClusteringConfig;
import qupath.ext.qpcat.model.ClusteringConfig.*;
import qupath.ext.qpcat.model.ClusteringResult;
import qupath.ext.qpcat.model.RunCostSummary;
import qupath.ext.qpcat.model.SavedClusteringResult;
import qupath.ext.qpcat.model.ScalingLimits;
import qupath.ext.qpcat.model.ValidationReport;
import qupath.ext.qpcat.service.ImageDataResources;
import qupath.ext.qpcat.service.MeasurementSearch;
import qupath.ext.qpcat.service.AutocorrTables;
import qupath.ext.qpcat.service.NhoodTable;
import qupath.ext.qpcat.service.SpatialStatsCsv;
import qupath.ext.qpcat.service.ApposeClusteringService;
import qupath.ext.qpcat.service.CellClasses;
import qupath.ext.qpcat.service.CellCropService;
import qupath.ext.qpcat.service.ClusteringConfigManager;
import qupath.ext.qpcat.service.ClusterPalette;
import qupath.ext.qpcat.service.PlotRegenerator;
import qupath.ext.qpcat.service.ResultApplier;
import qupath.ext.qpcat.service.ClusteringResultManager;
import qupath.ext.qpcat.service.DetectionSelector;
import qupath.ext.qpcat.service.ExistingLabelReader;
import qupath.ext.qpcat.preferences.QpcatPreferences;
import qupath.ext.qpcat.service.MeasurementExtractor;
import qupath.ext.qpcat.service.OperationLogger;
import qupath.ext.qpcat.service.PixelSizes;
import qupath.ext.qpcat.scripting.SpatialConnectionsScripts;
import qupath.fx.dialogs.Dialogs;
import qupath.lib.common.ColorTools;
import qupath.lib.common.GeneralTools;
import qupath.lib.gui.QuPathGUI;
import qupath.lib.images.ImageData;
import qupath.lib.objects.PathObject;
import qupath.lib.objects.classes.PathClass;
import qupath.lib.projects.Project;
import qupath.lib.projects.ProjectImageEntry;

import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.image.ImageView;
import javafx.scene.image.WritableImage;
import javafx.scene.Parent;
import javafx.scene.SnapshotParameters;
import javafx.scene.transform.Transform;
import javafx.stage.FileChooser;
import javafx.embed.swing.SwingFXUtils;
import javax.imageio.ImageIO;
import qupath.ext.qpcat.service.FilenameSanitizer;
import qupath.ext.qpcat.service.CsvText;
import javafx.scene.paint.Color;

import java.awt.image.BufferedImage;
import java.io.File;
import java.util.*;
import java.util.function.Consumer;

/**
 * Main dialog for configuring and running clustering analysis.
 */
public class ClusteringDialog {

    private static final Logger logger = LoggerFactory.getLogger(ClusteringDialog.class);

    /** Delay before the 3D view starts reading, so a look-and-close session does not pay for it. */
    private static final int THREE_D_PREFETCH_SECONDS = 5;

    /** The Poisson reference: dashed and theme-neutral, so shape carries the meaning. */
    private static final String NULL_SERIES_STYLE =
            "-fx-stroke: -fx-text-base-color; -fx-stroke-dash-array: 6 4; -fx-stroke-width: 2px;";

    /** Series name of the Poisson reference on the Ripley charts. */
    private static final String POISSON_NULL_SERIES = "Poisson null";

    /** Legend label for the simulated complete-spatial-randomness band. */
    private static final String CSR_NULL_SERIES = "Random (simulated)";

    /**
     * Separator marking a series as one edge of a cluster's null band, e.g.
     * {@code "Cluster 3 \u2014 band lo"}. Derived from the cluster's own series name so
     * a band hides with its cluster and is drawn in its color.
     */
    private static final String BAND_SUFFIX = " -- band ";

    /** HDBSCAN cluster-selection labels, mapped to scikit-learn's ids on the wire. */
    private static final String HDBSCAN_SELECTION_EOM = "Excess of mass (default)";
    private static final String HDBSCAN_SELECTION_LEAF = "Leaf (finest clusters)";

    /** Results page; each Results-dialog tab appends its own anchor. */
    private static final String DOCS_BASE = QpcatDocLinks.pageUrl("results.md");

    /** Clustering page; the algorithm "Learn more" links append their anchor. */
    private static final String BEST_PRACTICES_BASE = QpcatDocLinks.pageUrl("clustering.md");

    private final QuPathGUI qupath;
    private final Stage owner;

    // Non-null puts the dialog in sub-cluster mode: it re-clusters only the cells
    // of this class and writes "<parent>.0 / .1" labels, instead of a top-level
    // run over every cell. Set by the Manage Clusters "Sub-cluster..." action.
    /**
     * What this dialog is about to run. A second boolean flag beside
     * {@code subclusterParentClass} would make the state ambiguous (four
     * combinations, one of them meaningless), so the mode is named once and the
     * class name is just its payload.
     */
    enum RunMode {
        /** Cluster the cells from their measurements. */
        CLUSTER,
        /** Re-cluster one class's cells into '<name>.N' sub-labels. */
        SUBCLUSTER,
        /** Analyze the classifications already on the cells. Writes nothing. */
        ANALYZE_EXISTING;

        /**
         * The preference slot this mode's last-used settings live in. A stable
         * string rather than the enum name, so renaming a constant cannot
         * silently orphan what a user has already stored.
         */
        String settingsKey() {
            switch (this) {
                case SUBCLUSTER: return "subcluster";
                case ANALYZE_EXISTING: return "analyze";
                default: return "cluster";
            }
        }
    }

    /** Shown in place of the settings while a run is in flight. */
    private Label collapsedNote;

    /** The settings window itself, so a finished run can close it. Null until shown. */
    private Dialog<ButtonType> settingsDialog;
    // Set when the "close after run" preference closes the dialog, which is the
    // middle of exploring rather than the end of it.
    private boolean closingAfterRun;

    private final RunMode mode;
    private final String subclusterParentClass;
    // Saved result the parent class came from, so the sub-cluster records a real
    // parent instead of naming the class in free text. Null when sub-clustering
    // was not launched from a saved result.
    private final String subclusterSourceResult;
    // Per-image counts of the parent class, gathered off the FX thread before the
    // confirmation prompt. Consumed once, so a later Run counts afresh.
    private Map<ProjectImageEntry<BufferedImage>, Integer> pendingSubclusterCounts;

    // UI components
    // Reusable 3-way image-scope control (current / all / specific subset).
    private ScopeSection scopeSection;
    private MeasurementSelectionPane measurementPane;
    private Label measurementStatusLabel;
    /** Scope the measurement list was last read for; skips a repeat disk read. */
    private String measurementScopeKey;
    /** Guards against a slow read landing after the user has changed scope again. */
    private long measurementLoadToken;
    /** Detections in the image the scope read sampled; 0 until that read lands. */
    private long scopeCellsPerImage;
    /** Images in the current scope, for scaling the per-image count. */
    private int scopeImageCount;
    private ComboBox<Normalization> normalizationCombo;
    private ComboBox<EmbeddingMethod> embeddingCombo;
    private ComboBox<String> embeddingDimCombo;
    private Spinner<Integer> umapNeighborsSpinner;
    private Spinner<Double> umapMinDistSpinner;
    private ComboBox<String> umapMetricCombo;
    private TextField embeddingNameField;
    private Spinner<Double> tsnePerplexitySpinner;
    private Spinner<Double> tsneLearningRateSpinner;
    private Spinner<Integer> tsneIterationsSpinner;
    private Spinner<Double> tsneEarlyExaggerationSpinner;
    private Spinner<Integer> embeddingSeedSpinner;
    private ComboBox<String> embeddingModeCombo;

    // Display labels for the UMAP reproducibility/speed choice, and their mapping
    // to the ids the Python side understands (see model_utils.resolve_umap_execution).
    private static final String EMBEDDING_MODE_AUTO =
            "Automatic (seed under 200,000 cells)";
    private static final String EMBEDDING_MODE_REPRODUCIBLE =
            "Reproducible (always seeded, 1 core)";
    private static final String EMBEDDING_MODE_FAST =
            "Fast (all cores, layout varies)";

    /** Display label -> the id sent to Python. */
    static String embeddingModeId(String label) {
        if (EMBEDDING_MODE_REPRODUCIBLE.equals(label)) return "reproducible";
        if (EMBEDDING_MODE_FAST.equals(label)) return "fast";
        return "auto";
    }

    /** The id sent to Python -> display label (for restoring a saved config). */
    static String embeddingModeLabel(String id) {
        if ("reproducible".equalsIgnoreCase(id)) return EMBEDDING_MODE_REPRODUCIBLE;
        if ("fast".equalsIgnoreCase(id)) return EMBEDDING_MODE_FAST;
        return EMBEDDING_MODE_AUTO;
    }
    // Refreshes the embedding "Advanced" pane's row visibility (incl. the shared
    // seed row). Set when the embedding section is built; called by the algorithm
    // section, which is built afterwards.
    /** Refreshes whether the random-seed row is enabled; set by the algorithm section. */
    private Runnable seedRelevanceUpdater;
    private ComboBox<Algorithm> algorithmCombo;
    private VBox algorithmParamsBox;
    private CheckBox generatePlotsCheck;
    private CheckBox pagaCheck;
    private CheckBox gpuGraphCheck;
    private CheckBox gpuUmapCheck;
    private SavedDataBanner savedDataBanner;
    private CheckBox stabilityCheck;
    private Spinner<Integer> stabilityRepeatsSpinner;
    private CheckBox compareResolutionsCheck;
    private TextField compareResolutionsField;

    /** Default list for "Compare Leiden resolutions". */
    static final String DEFAULT_COMPARE_RESOLUTIONS = "0.1, 0.2, 0.4, 0.6, 0.8, 1, 1.5, 2";

    // The Run Clustering dialog on screen, so a results window can set its
    // resolution. Weak: a closed dialog must not be kept alive by it.
    private static volatile java.lang.ref.WeakReference<ClusteringDialog> openRunDialog =
            new java.lang.ref.WeakReference<>(null);
    private CheckBox compareClassesCheck;
    private CheckBox spatialAnalysisCheck;
    /** Why the spatial statistics are grayed out; shown only while subsetting. */
    private Label spatialStatsSubsetNote;
    private CheckBox spatialSmoothingCheck;
    private Spinner<Integer> smoothingIterationsSpinner;
    private CheckBox pcaPrecursorCheck;

    // Live "what this run trades" line, refreshed whenever a cost-bearing option
    // changes. Sits directly above the Run button so it is the last thing read
    // before committing -- see model/RunCostSummary.
    private Label runCostLabel;
    private CheckBox batchCorrectionCheck;
    private ComboBox<String> batchKeyCombo;
    private ComboBox<String> harmonyVersionCombo;

    // Independent areas: which cells may share a spatial graph at all.
    private IndependentAreasSection areasSection;

    /**
     * Row cap for the "Composition by area" tab. A partition can legitimately
     * produce thousands of areas; a table with a row each is unusable, and the
     * per-area CSV is the right tool at that scale. 200 comfortably covers a
     * full TMA.
     */
    private static final int MAX_AREA_TABLE_ROWS = 200;

    private static final String BATCH_KEY_IMAGES_LABEL = "Images";
    private static final String BATCH_KEY_AREAS_LABEL = "Independent areas";
    static final String HARMONY_PORTABLE_LABEL =
            "harmonypy " + ClusteringConfig.HARMONYPY_PORTABLE + " - same on every platform";
    static final String HARMONY_FAST_LABEL =
            "harmonypy " + ClusteringConfig.HARMONYPY_FAST + " - faster, Linux and macOS only";

    // Spatial Statistics Expansion (v1) controls
    private ComboBox<String> spatialGraphTypeCombo;
    private Spinner<Integer> spatialGraphKSpinner;
    /** Radius graph distance; Auto stores -1. */
    private SentinelSpinner spatialGraphRadiusSpinner;
    /** Delaunay max edge in pixels; No limit stores -1. */
    private SentinelSpinner spatialGraphDelaunayMaxEdgeSpinner;
    private CheckBox enableRipleyCheck;
    private CheckBox enableGearyCheck;
    private CheckBox enableCoOccPairwiseCheck;
    private CheckBox enableCoOccOneVsRestCheck;
    /** Radius the pairwise co-occurrence matrix figure is drawn at; Auto stores -1. */
    private SentinelSpinner coOccMatrixRadiusSpinner;
    private Label permutationLabel;

    // Spatial graph overlay controls
    private CheckBox pushConnectionsCheck;
    private Spinner<Integer> connectionsPromptThresholdSpinner;
    /** Delaunay max edge in microns; No limit stores -1. */
    private SentinelSpinner spatialGraphDelaunayMaxEdgeUmSpinner;
    private HBox delaunayMaxEdgePxRow;
    private HBox delaunayMaxEdgeUmRow;
    private CheckBox writeNodeMeasurementsCheck;
    private CheckBox writeComponentMeasurementsCheck;
    private CheckBox limitEdgesBySameClassCheck;
    private Button pushNowButton;
    private Label statusLabel;
    private ProgressBar progressBar;
    private Button runButton;
    /** True between Run and completion; keeps the pre-flight from re-enabling Run. */
    private boolean runActive;
    private Button cancelButton;
    // All settings controls, grouped so they can be disabled during a run.
    private VBox settingsBox;
    // Phase checklist shown during a run (only the phases the config will run).
    private PhaseProgressPane phasePane;
    // Live pre-flight caution near the Run button (risky-config heuristics).
    private Label preflightLabel;
    // The workflow for the in-flight run, so the Cancel button can abort it.
    private volatile ClusteringWorkflow activeWorkflow;

    // Algorithm-specific parameter controls
    private Spinner<Integer> leidenNeighborsSpinner;
    private Spinner<Double> leidenResolutionSpinner;
    private Spinner<Integer> kmeansClusterSpinner;
    private Spinner<Integer> hdbscanMinClusterSpinner;
    private Spinner<Integer> hdbscanMinSamplesSpinner;
    private ComboBox<String> hdbscanSelectionCombo;
    private Spinner<Integer> aggClusterSpinner;
    private ComboBox<String> aggLinkageCombo;
    private Spinner<Double> banksyLambdaSpinner;
    private Spinner<Integer> banksyKGeomSpinner;
    private Spinner<Double> banksyResolutionSpinner;

    public ClusteringDialog(QuPathGUI qupath) {
        this(qupath, null, null);
    }

    /**
     * Sub-cluster constructor. When {@code subclusterParentClass} is non-null the
     * dialog re-clusters only the cells carrying that class and applies
     * hierarchical "&lt;parent&gt;.N" labels; pass null for a normal run.
     *
     * @param qupath                 the QuPath instance
     * @param subclusterParentClass  class to sub-cluster, or null for a normal run
     * @param subclusterSourceResult saved result the class came from, recorded as
     *                               the sub-cluster's parent; null when unknown
     */
    public ClusteringDialog(QuPathGUI qupath, String subclusterParentClass,
                            String subclusterSourceResult) {
        this.qupath = qupath;
        this.owner = qupath.getStage();
        this.mode = subclusterParentClass != null ? RunMode.SUBCLUSTER : RunMode.CLUSTER;
        this.subclusterParentClass = subclusterParentClass;
        this.subclusterSourceResult = subclusterSourceResult;
    }

    private ClusteringDialog(QuPathGUI qupath, RunMode mode) {
        this.qupath = qupath;
        this.owner = qupath.getStage();
        this.mode = mode;
        this.subclusterParentClass = null;
        this.subclusterSourceResult = null;
    }

    /**
     * A dialog that analyzes the classifications already on the cells.
     *
     * <p>Read-only: it computes the same heatmap, marker rankings, composition and
     * embedding as a clustering run, but over the classes the objects already
     * carry, and never writes a classification back. This is how a sub-cluster is
     * seen alongside the clusters it came from -- the combined labeling lives on
     * the objects, not in any one saved result.
     *
     * @param qupath the QuPath instance
     * @return a dialog in {@link RunMode#ANALYZE_EXISTING}
     */
    public static ClusteringDialog forExistingClassifications(QuPathGUI qupath) {
        return new ClusteringDialog(qupath, RunMode.ANALYZE_EXISTING);
    }

    public void show() {
        boolean subcluster = mode == RunMode.SUBCLUSTER;
        boolean analyzeExisting = mode == RunMode.ANALYZE_EXISTING;

        Dialog<ButtonType> dialog = new Dialog<>();
        // Held so the run callback can close it when the preference asks.
        this.settingsDialog = dialog;
        dialog.initOwner(owner);
        dialog.initModality(Modality.NONE);
        dialog.setTitle(VersionedTitle.of(subcluster
                ? "QPCAT - Sub-cluster '" + subclusterParentClass + "'"
                : analyzeExisting
                    ? "QPCAT - Analyze current classifications"
                    : "QPCAT - Run Clustering"));
        dialog.setHeaderText(subcluster
                ? "Re-cluster cells classified as '" + subclusterParentClass
                        + "' into sub-labels -- choose the scope below"
                : analyzeExisting
                    ? "Analyze the classifications already on the cells. Nothing is "
                      + "re-clustered and no classification is changed."
                    : "Configure clustering parameters");
        dialog.setResizable(true);

        // Sub-cluster mode uses the same scope picker as a normal run; it just
        // re-clusters the parent class's cells within the chosen scope rather
        // than every cell.
        Node scopeNode = createScopeSection();
        if (subcluster) {
            // Project-wide by DEFAULT here, unlike a normal run. Sub-clustering one
            // image at a time gives each image its own '.0' derived from its own
            // cells, so the sub-labels share a name without being the same
            // population -- the failure is silent, and the parent run these cells
            // came from was almost always project-wide itself.
            boolean pooled = scopeSection.preferAllImages();
            scopeSection.setScopeTooltip("Cells classified as '" + subclusterParentClass
                    + "' in each selected image are pooled and re-clustered into '"
                    + subclusterParentClass + ".N' sub-labels."
                    + (pooled
                        ? "  All project images is the default: one pooled run makes '"
                          + subclusterParentClass + ".0' mean the same population in every "
                          + "image, which per-image runs cannot."
                        : ""));
        }
        if (analyzeExisting) {
            // Project-wide by DEFAULT, for the same reason sub-clustering is: the
            // classes being analyzed almost always came from a project-wide run,
            // so opening on the current image would compare a SUBSET of each
            // population and say nothing about it. Reading one image would look
            // like a smaller but valid answer, which is the failure worth
            // preventing.
            boolean pooled = scopeSection.preferAllImages();
            scopeSection.setScopeTooltip(
                    "Which images to read classifications from. Counts in the list below "
                    + "follow this choice."
                    + (pooled
                        ? "  All project images is the default: the classes you are "
                          + "analyzing usually span the project, and reading one image "
                          + "would silently describe a subset of every population."
                        : ""));
        }

        // Settings live in their own box so the whole group can be disabled
        // during a run; the status row (with Cancel) stays interactive because
        // it is a sibling, not a child, of this box.
        settingsBox = new VBox(10);
        settingsBox.getChildren().add(QpcatDocLinks.linkBar("clustering.md", null));
        // Scope on the left, "start from a saved configuration" on the right: the two
        // decisions taken before any of the settings below them.
        HBox topRow = new HBox(16, scopeNode, createLoadConfigColumn());
        topRow.setAlignment(Pos.TOP_LEFT);
        HBox.setHgrow(scopeNode, javafx.scene.layout.Priority.ALWAYS);

        settingsBox.getChildren().addAll(
                topRow,
                new Separator());
        if (!analyzeExisting) {
            // Which cells, right after which images: both are scope decisions, and
            // the measurement list below depends on neither.
            settingsBox.getChildren().addAll(
                    createClassificationsSection(),
                    new Separator());
        }
        settingsBox.getChildren().addAll(
                createMeasurementSection(),
                new Separator(),
                createNormalizationSection(),
                new Separator(),
                createEmbeddingSection(),
                new Separator(),
                algorithmSectionNode(analyzeExisting),
                new Separator(),
                createAnalysisSection(),
                new Separator(),
                createConfigSection()
        );

        // The pre-run cost line. QP-CAT already estimates the spatial-statistics
        // time before committing to it; this covers the rest of the settings that
        // are not free, so the trades are visible at the moment of pressing Run
        // rather than only in the tooltips of the controls that caused them.
        collapsedNote = new Label(
                "Settings are hidden while this runs. They come back when it finishes, "
                + "with whatever you last ran still filled in.");
        collapsedNote.setWrapText(true);
        WrapHeight.bind(collapsedNote);
        collapsedNote.setStyle("-fx-font-size: 11px; "
                + "-fx-text-fill: derive(-fx-text-base-color, 25%);");
        collapsedNote.setVisible(false);
        collapsedNote.setManaged(false);

        runCostLabel = new Label();
        runCostLabel.setWrapText(true);
        WrapHeight.bind(runCostLabel);
        runCostLabel.setStyle("-fx-font-size: 11px;");
        refreshRunCostLabel();
        pcaPrecursorCheck.selectedProperty().addListener((o, ov, nv) -> refreshRunCostLabel());
        spatialSmoothingCheck.selectedProperty().addListener((o, ov, nv) -> refreshRunCostLabel());
        spatialAnalysisCheck.selectedProperty().addListener((o, ov, nv) -> refreshRunCostLabel());
        gpuUmapCheck.selectedProperty().addListener((o, ov, nv) -> refreshRunCostLabel());
        embeddingModeCombo.valueProperty().addListener((o, ov, nv) -> refreshRunCostLabel());
        embeddingCombo.valueProperty().addListener((o, ov, nv) -> refreshRunCostLabel());
        algorithmCombo.valueProperty().addListener((o, ov, nv) -> refreshRunCostLabel());

        VBox content = new VBox(10);
        content.setPadding(new Insets(10));
        content.setPrefWidth(550);
        content.getChildren().addAll(
                settingsBox, new Separator(), runCostLabel, collapsedNote,
                createStatusSection());

        ScrollPane scrollPane = new ScrollPane(content);
        scrollPane.setFitToWidth(true);
        scrollPane.setPrefHeight(650);

        // Above the scrolling content, so it stays in view: the open image and
        // its saved copy disagree (a script run for the project, unsaved edits).
        savedDataBanner = new SavedDataBanner(qupath);
        dialog.getDialogPane().setContent(savedDataBanner.wrap(scrollPane));
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.CLOSE);

        // Add Run button
        ButtonType runType = new ButtonType(
                subcluster ? "Run Sub-clustering"
                        : analyzeExisting ? "Analyze" : "Run Clustering",
                ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().add(runType);

        runButton = (Button) dialog.getDialogPane().lookupButton(runType);
        runButton.addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            event.consume();
            runClustering();
        });

        // Populate measurements from current image
        populateMeasurements();

        // Show algorithm params for default selection
        updateAlgorithmParams();

        // Keep the scope note honest: the selection can change while this dialog
        // is open, and the note is the only place that says a selection narrows
        // the run.
        if (qupath.getImageData() != null) {
            qupath.getImageData().getHierarchy().getSelectionModel()
                    .addPathObjectSelectionListener((prev, now, all) ->
                            Platform.runLater(this::updatePreflight));
        }

        // Restore whatever the last run used, now that the controls and the
        // measurement list exist.
        restoreLastRunSettings();

        // Closing the dialog ends the exploring that the kept neighbor graph and
        // embedding are for, so free them.
        if (mode == RunMode.CLUSTER) {
            openRunDialog = new java.lang.ref.WeakReference<>(this);
        }
        dialog.addEventHandler(DialogEvent.DIALOG_HIDDEN, e -> {
            if (openRunDialog.get() == this) {
                openRunDialog = new java.lang.ref.WeakReference<>(null);
            }
            if (!closingAfterRun) {
                ApposeClusteringService.getInstance()
                        .releaseReuseCache("the Run Clustering dialog was closed");
            }
        });

        dialog.show();
    }

    private ScopeSection createScopeSection() {
        scopeSection = new ScopeSection(qupath, pickerTitle(mode));
        return scopeSection;
    }

    /**
     * Title of the image picker, which names what this mode does to the images.
     *
     * @param mode the dialog's run mode
     * @return the picker window title
     */
    static String pickerTitle(RunMode mode) {
        switch (mode) {
            case SUBCLUSTER: return "QPCAT - Select images to sub-cluster";
            case ANALYZE_EXISTING: return "QPCAT - Select images to analyze";
            default: return "QPCAT - Select images to cluster";
        }
    }

    private TitledPane createMeasurementSection() {
        measurementPane = new MeasurementSelectionPane();
        measurementPane.setOnSelectionChanged(this::updatePreflight);
        measurementPane.addSelectionListener(this::refreshRunCostLabel);
        measurementStatusLabel = new Label();
        measurementStatusLabel.setWrapText(true);
        WrapHeight.bind(measurementStatusLabel);
        measurementStatusLabel.setStyle("-fx-font-size: 11px; -fx-text-fill: derive(-fx-text-base-color, 25%);");
        measurementStatusLabel.setVisible(false);
        measurementStatusLabel.setManaged(false);
        VBox body = new VBox(4, measurementStatusLabel, measurementPane);
        VBox.setVgrow(measurementPane, Priority.ALWAYS);
        TitledPane pane = new TitledPane("Measurements", body);
        pane.setExpanded(true);
        pane.setCollapsible(true);
        return pane;
    }

    private HBox createNormalizationSection() {
        normalizationCombo = new ComboBox<>(FXCollections.observableArrayList(Normalization.values()));
        normalizationCombo.setValue(Normalization.ZSCORE);
        normalizationCombo.setTooltip(Tooltips.of(
                "How to scale marker values before clustering:\n"
                + "  Z-score - zero mean, unit variance (recommended)\n"
                + "  Min-Max - scale to [0,1] range\n"
                + "  Percentile - robust min-max using 1st/99th percentiles\n"
                + "  None - use raw measurement values"));

        // One pre-flight caution depends on this: normalizing an embedding.
        normalizationCombo.valueProperty().addListener((o, ov, nv) -> updatePreflight());
        HBox box = new HBox(10, tipLabel("Normalization:", normalizationCombo), normalizationCombo);
        box.setAlignment(Pos.CENTER_LEFT);
        return box;
    }

    private TitledPane createEmbeddingSection() {
        embeddingCombo = new ComboBox<>(FXCollections.observableArrayList(EmbeddingMethod.values()));
        embeddingCombo.setValue(EmbeddingMethod.UMAP);
        embeddingCombo.setTooltip(Tooltips.of(
                "Dimensionality reduction for 2D visualization:\n"
                + "  UMAP - preserves local + global structure (McInnes et al. 2018)\n"
                + "  t-SNE - preserves local neighborhoods (van der Maaten & Hinton 2008)\n"
                + "  PCA - linear projection onto top 2 principal components\n"
                + "  None - skip embedding computation\n"
                + "See documentation/references.md for full citations."));

        umapNeighborsSpinner = new Spinner<>(2, 200, 15);
        umapNeighborsSpinner.setEditable(true);
        SpinnerUtils.commitOnFocusLoss(umapNeighborsSpinner);
        umapNeighborsSpinner.setPrefWidth(80);
        umapNeighborsSpinner.setTooltip(Tooltips.of(
                "Number of nearest neighbors for UMAP.\n"
                + "Range: 2-200. Default: 15.\n"
                + "Smaller values emphasize local structure (tight clusters),\n"
                + "larger values emphasize global structure (broad layout).\n"
                + "Ref: McInnes et al. (2018) arXiv:1802.03426"));

        umapMinDistSpinner = new Spinner<>(0.0, 1.0, 0.1, 0.05);
        umapMinDistSpinner.setEditable(true);
        SpinnerUtils.commitOnFocusLoss(umapMinDistSpinner);
        umapMinDistSpinner.setPrefWidth(80);
        umapMinDistSpinner.setTooltip(Tooltips.of(
                "Minimum distance between points in UMAP output.\n"
                + "Range: 0.0-1.0. Default: 0.1.\n"
                + "Smaller values create tighter, more separated clusters,\n"
                + "larger values spread points more evenly.\n"
                + "Ref: McInnes et al. (2018) arXiv:1802.03426"));

        // t-SNE basic param: perplexity (defaults to the QP-CAT preference so the
        // dialog matches headless / past runs unless the user overrides it here).
        double prefPerplexity = QpcatPreferences.getClusterTsnePerplexity();
        tsnePerplexitySpinner = new Spinner<>(2.0, 500.0,
                prefPerplexity > 0 ? prefPerplexity : 30.0, 1.0);
        tsnePerplexitySpinner.setEditable(true);
        SpinnerUtils.commitOnFocusLoss(tsnePerplexitySpinner);
        tsnePerplexitySpinner.setPrefWidth(90);
        tsnePerplexitySpinner.setTooltip(Tooltips.of(
                "Perplexity (typical: 5-50). The effective number of nearest neighbors\n"
                + "for each point. Scale up slightly for larger datasets; it must always\n"
                + "be smaller than the number of cells (it is clamped automatically if not).\n"
                + "Default comes from Preferences > QP-CAT > t-SNE Perplexity."));

        // t-SNE advanced params.
        tsneLearningRateSpinner = new Spinner<>(1.0, 5000.0, 200.0, 10.0);
        tsneLearningRateSpinner.setEditable(true);
        SpinnerUtils.commitOnFocusLoss(tsneLearningRateSpinner);
        tsneLearningRateSpinner.setPrefWidth(90);
        tsneLearningRateSpinner.setTooltip(Tooltips.of(
                "Learning rate (typical: 100-1000). The gradient-descent step size.\n"
                + "Too low (<10) bunches clusters in the center; too high disperses points\n"
                + "randomly. scikit-learn's classic default is 200."));

        tsneIterationsSpinner = new Spinner<>(250, 10000, 1000, 250);
        tsneIterationsSpinner.setEditable(true);
        SpinnerUtils.commitOnFocusLoss(tsneIterationsSpinner);
        tsneIterationsSpinner.setPrefWidth(90);
        tsneIterationsSpinner.setTooltip(Tooltips.of(
                "Iterations (typical: 1,000-5,000). The maximum number of optimization\n"
                + "steps. Many runs converge and stop improving before this cap."));

        tsneEarlyExaggerationSpinner = new Spinner<>(1.0, 50.0, 12.0, 1.0);
        tsneEarlyExaggerationSpinner.setEditable(true);
        SpinnerUtils.commitOnFocusLoss(tsneEarlyExaggerationSpinner);
        tsneEarlyExaggerationSpinner.setPrefWidth(90);
        tsneEarlyExaggerationSpinner.setTooltip(Tooltips.of(
                "Early exaggeration (typical: 4-12). How tightly groups are packed during\n"
                + "the initial optimization phase. Higher values push well-separated clusters\n"
                + "further apart; lower values tend to preserve more accurate embeddings."));

        // UMAP advanced param: distance metric.
        umapMetricCombo = new ComboBox<>(FXCollections.observableArrayList(
                "euclidean", "manhattan", "cosine", "correlation", "chebyshev"));
        umapMetricCombo.setValue("euclidean");
        umapMetricCombo.setTooltip(Tooltips.of(
                "Distance metric UMAP uses to find neighbors. 'euclidean' is the default;\n"
                + "'cosine' / 'correlation' compare profile shape rather than magnitude."));

        // The run's one random seed. BUILT here because the embedding is one of its
        // two consumers, but PLACED in the Clustering Algorithm section -- see the
        // comment at its row for why.
        embeddingSeedSpinner = new Spinner<>(0, Integer.MAX_VALUE, 42, 1);
        embeddingSeedSpinner.setEditable(true);
        SpinnerUtils.commitOnFocusLoss(embeddingSeedSpinner);
        embeddingSeedSpinner.setPrefWidth(110);
        embeddingSeedSpinner.setTooltip(Tooltips.of(
                "One seed for the whole run: the embedding (UMAP / t-SNE / PCA) AND the\n"
                + "stochastic clustering algorithms (KMeans, MiniBatch KMeans, GMM,\n"
                + "Leiden, BANKSY). Leiden is the default, so this normally decides\n"
                + "whether your cluster assignments are reproducible.\n\n"
                + "Keep it fixed to reproduce a result. CHANGE IT to check the result is\n"
                + "stable -- a cluster boundary that moves when only the seed moves was\n"
                + "never a real boundary. Default 42.\n\n"
                + "Grayed out only when the algorithm is deterministic (HDBSCAN,\n"
                + "Agglomerative) and no embedding is being computed."));

        // Reproducibility vs speed. umap-learn turns OFF all parallelism the moment
        // a random seed is supplied (it forces n_jobs=1 and drops numba prange from
        // the layout optimization), so the seed above is not free -- on 16 cores it
        // costs 6-8x, and the penalty grows with cell count. Rather than silently
        // pick one, let the user choose, and default to deciding by dataset size.
        embeddingModeCombo = new ComboBox<>(FXCollections.observableArrayList(
                EMBEDDING_MODE_AUTO, EMBEDDING_MODE_REPRODUCIBLE, EMBEDDING_MODE_FAST));
        embeddingModeCombo.setValue(EMBEDDING_MODE_AUTO);
        embeddingModeCombo.setTooltip(Tooltips.of(
                "How UMAP trades reproducibility against speed.\n\n"
                + "Automatic (default): use the random seed below 200,000 cells, and\n"
                + "  all CPU cores above it. Large runs finish; small ones stay exactly\n"
                + "  reproducible.\n"
                + "Reproducible: always honor the seed. Same input always gives the same\n"
                + "  layout -- but UMAP runs on ONE core, which on a million cells means\n"
                + "  hours.\n"
                + "Fast: always use all cores. Roughly 6-8x quicker; the layout differs\n"
                + "  slightly between runs (clusters are the same, their arrangement on\n"
                + "  the plot is not).\n\n"
                + "With 'UMAP on the GPU' ticked the same rule decides the GPU's seed. There a\n"
                + "  seeded layout repeats on the same card and costs little (35 s against 28 s\n"
                + "  at 1 million cells), but it is not the CPU's layout.\n\n"
                + "The mode actually used is recorded in the audit log."));

        // Measurement name (prefix NAME1/NAME2). Defaults to the method; change
        // it to keep two embeddings side by side instead of overwriting.
        embeddingNameField = new TextField(defaultEmbeddingName());
        embeddingNameField.setPrefWidth(130);
        embeddingNameField.setTooltip(Tooltips.of(
                "Prefix for the coordinate measurements (NAME1 / NAME2). Reusing a name\n"
                + "OVERWRITES those columns; give a unique name to keep two embeddings."));
        boolean[] embNameEdited = {false};
        embeddingNameField.textProperty().addListener((o, a, b) -> embNameEdited[0] = true);

        // Embedding dimensionality: 2D (default, NAME1/NAME2) or 3D (adds NAME3,
        // a genuine third axis for downstream 3D viewers).
        embeddingDimCombo = new ComboBox<>(FXCollections.observableArrayList("2D", "3D"));
        embeddingDimCombo.setValue("2D");
        embeddingDimCombo.setPrefWidth(70);
        // The dimensionality is part of the default name, so it has to follow the combo:
        // a 2D and a 3D run otherwise write to the same columns and overwrite each other.
        embeddingDimCombo.setOnAction(e -> {
            if (!embNameEdited[0] && embeddingCombo.getValue() != null
                    && embeddingCombo.getValue() != EmbeddingMethod.NONE) {
                embeddingNameField.setText(defaultEmbeddingName());
                embNameEdited[0] = false;
            }
        });
        embeddingDimCombo.setTooltip(Tooltips.of(
                "Number of embedding components written as measurements.\n"
                + "  2D - NAME1 / NAME2 (default; unchanged behavior).\n"
                + "  3D - NAME1 / NAME2 / NAME3 -- computes a genuine third axis\n"
                + "       so a downstream 3D viewer can read a real third coordinate.\n"
                + "Applies to UMAP / t-SNE / PCA."));

        FlowPane embRow = UiLabels.flowRow(10, tipLabel("Method:", embeddingCombo), embeddingCombo,
                tipLabel("Dimensions:", embeddingDimCombo), embeddingDimCombo,
                tipLabel("Name:", embeddingNameField), embeddingNameField);

        // Basic per-method rows (one shown at a time).
        HBox umapRow = new HBox(10,
                tipLabel("n_neighbors:", umapNeighborsSpinner), umapNeighborsSpinner,
                tipLabel("min_dist:", umapMinDistSpinner), umapMinDistSpinner);
        umapRow.setAlignment(Pos.CENTER_LEFT);
        // Its own tick, not the Leiden one: UMAP runs for every algorithm, and the
        // two GPU steps fail and fall back independently.
        gpuUmapCheck = GpuUmapOption.create(this::updatePreflight);
        HBox gpuUmapRow = new HBox(10, gpuUmapCheck);
        gpuUmapRow.setAlignment(Pos.CENTER_LEFT);
        HBox tsneRow = new HBox(10,
                tipLabel("perplexity:", tsnePerplexitySpinner), tsnePerplexitySpinner);
        tsneRow.setAlignment(Pos.CENTER_LEFT);

        // Advanced expander: method-specific deep knobs + the shared seed.
        HBox umapAdvRow = new HBox(10, tipLabel("metric:", umapMetricCombo), umapMetricCombo);
        umapAdvRow.setAlignment(Pos.CENTER_LEFT);
        HBox tsneAdvRow = new HBox(10,
                tipLabel("learning_rate:", tsneLearningRateSpinner), tsneLearningRateSpinner,
                tipLabel("iterations:", tsneIterationsSpinner), tsneIterationsSpinner,
                tipLabel("early_exag:", tsneEarlyExaggerationSpinner), tsneEarlyExaggerationSpinner);
        tsneAdvRow.setAlignment(Pos.CENTER_LEFT);
        FlowPane embModeRow = UiLabels.flowRow(10,
                tipLabel("UMAP speed vs reproducibility:", embeddingModeCombo), embeddingModeCombo);
        Label advNote = new Label("These match the t-SNE / UMAP inputs the backend "
                + "accepts; they apply to GUI and headless (YAML) runs alike.");
        advNote.setWrapText(true);
        WrapHeight.bind(advNote);
        advNote.setStyle("-fx-text-fill: derive(-fx-text-base-color, 25%); -fx-font-size: 10.5px;");
        // The random seed used to live here, two levels down a collapsed pane
        // belonging to a section the user may have set to None -- while it governs
        // whether the CLUSTERING is reproducible. It is now a visible row in the
        // Clustering Algorithm section, which owns its main consumer.
        VBox advBox = new VBox(6, umapAdvRow, tsneAdvRow, embModeRow, advNote);
        TitledPane advancedPane = new TitledPane("Advanced", advBox);
        advancedPane.setExpanded(false);
        advancedPane.setCollapsible(true);

        // Show only the rows relevant to the chosen method.
        Runnable updateVisibility = () -> {
            EmbeddingMethod m = embeddingCombo.getValue();
            boolean isUmap = m == EmbeddingMethod.UMAP;
            boolean isTsne = m == EmbeddingMethod.TSNE;
            // Dimensionality is meaningless with no embedding; disable for None.
            embeddingDimCombo.setDisable(m == EmbeddingMethod.NONE);
            setRowShown(umapRow, isUmap);
            setRowShown(gpuUmapRow, isUmap && GpuUmapOption.available());
            gpuUmapCheck.setVisible(isUmap && GpuUmapOption.available());
            setRowShown(tsneRow, isTsne);
            setRowShown(umapAdvRow, isUmap);
            setRowShown(tsneAdvRow, isTsne);
            // Hide the Advanced pane entirely when there is nothing to configure.
            // Only UMAP and t-SNE have anything here now that the seed has moved.
            boolean anyAdvanced = isUmap || isTsne;
            advancedPane.setVisible(anyAdvanced);
            advancedPane.setManaged(anyAdvanced);
            // The seed row lives in the algorithm section and its relevance
            // depends on this choice too, so refresh it. Null on the first pass:
            // that section is built after this one.
            if (seedRelevanceUpdater != null) {
                seedRelevanceUpdater.run();
            }
        };
        embeddingCombo.setOnAction(e -> {
            updateVisibility.run();
            // Track the method name until the user customizes it.
            if (!embNameEdited[0] && embeddingCombo.getValue() != null
                    && embeddingCombo.getValue() != EmbeddingMethod.NONE) {
                embeddingNameField.setText(defaultEmbeddingName());
                embNameEdited[0] = false;
            }
            // One pre-flight caution depends on the method: embedding an
            // embedding.
            updatePreflight();
        });
        updateVisibility.run();

        // Said HERE, while the choice is still open. None of the algorithms below
        // cluster the embedding -- they all cluster the measurements, or their
        // principal components -- so clusters need not look cohesive on the plot the
        // embedding produces. The two-step route that DOES cluster the embedding is
        // real and supported, and is only useful to know beforehand.
        Label embeddingUseNote = new Label(
                "The embedding is for viewing: every clustering algorithm here works on the "
                + "measurements (or their principal components), not on these coordinates, so "
                + "one cluster can appear in several places on the plot. To cluster the "
                + "embedding itself, compute it first with Explore & spatial > Map cells in "
                + "2D..., then run clustering with those columns as the measurements.");
        embeddingUseNote.setWrapText(true);
        embeddingUseNote.setMinHeight(Region.USE_PREF_SIZE);
        embeddingUseNote.setStyle("-fx-font-size: 11px; -fx-text-fill: derive(-fx-text-base-color, 25%);");

        VBox box = new VBox(5, embRow, umapRow, gpuUmapRow, tsneRow, advancedPane, embeddingUseNote);
        TitledPane pane = new TitledPane("Dimensionality Reduction", box);
        pane.setExpanded(true);
        pane.setCollapsible(true);
        return pane;
    }

    /** Toggle both visible and managed so a hidden row reclaims its layout space. */
    private static void setRowShown(javafx.scene.Node node, boolean shown) {
        node.setVisible(shown);
        node.setManaged(shown);
    }

    // --- Analyze current classifications --------------------------------

    /** One class found in the scope, with its cell count and whether to include it. */
    static final class ClassRow {
        final String name;
        final int count;
        /**
         * True for the synthetic "cells with no classification" row. A flag rather
         * than a reserved name, because QuPath calls the absence of a class
         * "Unclassified" and a project can hold a real class of that name.
         */
        final boolean unclassified;
        final javafx.beans.property.BooleanProperty included =
                new javafx.beans.property.SimpleBooleanProperty(true);

        ClassRow(String name, int count) {
            this(name, count, false);
        }

        ClassRow(String name, int count, boolean unclassified) {
            this.name = name;
            this.count = count;
            this.unclassified = unclassified;
        }

        @Override
        public String toString() {
            return (included.get() ? "[x] " : "[ ] ") + name + " (" + count + " cells)";
        }
    }

    /** One row of the "Cells to cluster" list: a checkbox carrying the class name and count. */
    static final class ClassRowCell extends ListCell<ClassRow> {
        private final CheckBox check = DataCheckBoxes.of("");
        /** The row this cell shows now; null while it is being re-pointed. */
        private ClassRow shown;

        ClassRowCell() {
            // One listener for the cell's lifetime, writing to whichever row it
            // shows. Cells are recycled across rows, so a listener per updateItem
            // wrote every tick to every row the cell had ever shown.
            check.selectedProperty().addListener((o, was, now) -> {
                if (shown != null) shown.included.set(now);
            });
        }

        @Override
        protected void updateItem(ClassRow row, boolean empty) {
            super.updateItem(row, empty);
            shown = null;
            if (empty || row == null) {
                setGraphic(null);
                return;
            }
            check.setText(row.name + "  (" + row.count + " cells)");
            check.setStyle(row.unclassified ? "-fx-font-style: italic;" : null);
            check.setSelected(row.included.get());
            shown = row;
            setGraphic(check);
        }
    }

    private ListView<ClassRow> classificationsList;
    private final ObservableList<ClassRow> classRows = FXCollections.observableArrayList();
    private Label classificationsStatus;
    /**
     * Classes on each project image (entry id -> class names, null for
     * unclassified) as of the last list read; null when the scope is the current image.
     */
    private Map<String, Set<String>> classesByEntry;
    /** Measurement names found on the project images in scope at the last list read; null for the current image. */
    private Set<String> scopeMeasurementNames;
    /**
     * Opt-in for restricting a clustering run to chosen classes. Null in
     * {@link RunMode#ANALYZE_EXISTING}, where choosing classes IS the mode rather
     * than a restriction on top of it.
     *
     * <p>Explicitly opt-in because an all-ticked list is not the same thing as no
     * restriction: a subset switches the spatial statistics off, so defaulting to
     * "restricted to everything" would take them away for no benefit.
     */
    private CheckBox restrictToClassesCheck;
    /** Classes a restored config asked for, held until the class list is read. */
    private Set<String> pendingClassSubset;
    private boolean pendingIncludeUnclassified;

    /**
     * The classes to analyze, in place of the algorithm picker.
     *
     * <p>This mode has no algorithm -- the groups already exist. What replaces that
     * choice is which of them to include, so the run is legible before it starts.
     */
    private TitledPane createClassificationsSection() {
        boolean subsetMode = mode != RunMode.ANALYZE_EXISTING;
        classificationsList = new ListView<>(classRows);
        // Pref is the collapsed size; Vgrow and an unbounded max let it use a
        // taller dialog. A fixed height showed about eight rows however big the
        // window got, which a sub-clustered project blows past easily.
        classificationsList.setPrefHeight(180);
        classificationsList.setMaxHeight(Double.MAX_VALUE);
        VBox.setVgrow(classificationsList, Priority.ALWAYS);
        classificationsList.setTooltip(Tooltips.of(
                "Every class found on the cells in the chosen scope, with its cell\n"
                + "count. Each ticked class becomes one population in the results:\n"
                + "a heatmap row, a marker-ranking group, a composition column.\n\n"
                + "Nothing here is written back -- unticking a class leaves it out\n"
                + "of the comparison, it does not change any cell."));
        classificationsList.setCellFactory(lv -> new ClassRowCell());

        classificationsStatus = new Label();
        classificationsStatus.setWrapText(true);
        WrapHeight.bind(classificationsStatus);
        classificationsStatus.setMaxWidth(Double.MAX_VALUE);
        classificationsStatus.setStyle("-fx-text-fill: derive(-fx-text-base-color, 25%); -fx-font-size: 11px;");

        Button selectAllClasses = new Button("Select all");
        selectAllClasses.setOnAction(e -> setAllClassesIncluded(true));
        selectAllClasses.setTooltip(Tooltips.of("Tick every class in the list."));
        Button selectNoClasses = new Button("Select none");
        selectNoClasses.setOnAction(e -> setAllClassesIncluded(false));
        selectNoClasses.setTooltip(Tooltips.of(
                "Untick every class. The run needs at least one, so this is a\n"
                + "starting point for picking a few by hand rather than a way to\n"
                + "run over nothing."));

        Button refresh = new Button("Refresh list");
        refresh.setTooltip(Tooltips.of(
                "Re-read the classes from the cells in the chosen scope. Use this after "
                + "changing the scope, or after renaming or sub-clustering."));
        refresh.setOnAction(e -> refreshClassifications());

        Label hint = new Label(subsetMode
                ? "Cluster only the cells you tick -- \"cluster the tumour cells only\" without "
                  + "deleting or hiding anything. Cells with no classification are a choice of "
                  + "their own, listed last. Nothing is written back: this chooses which cells "
                  + "ENTER the run."
                : "Cells with no classification are excluded -- an unclassified bucket is a "
                  + "mixture, not a population, and would distort every marker mean. Untick a "
                  + "class to leave it out of the comparison entirely.");
        hint.setWrapText(true);
        WrapHeight.bind(hint);
        hint.setMaxWidth(Double.MAX_VALUE);
        hint.setStyle("-fx-text-fill: derive(-fx-text-base-color, 25%); -fx-font-size: 11px;");

        HBox classButtons = new HBox(5, selectAllClasses, selectNoClasses, refresh);
        classButtons.setAlignment(Pos.CENTER_LEFT);
        VBox box = new VBox(6, hint, classificationsList, classificationsStatus, classButtons);
        if (subsetMode) {
            restrictToClassesCheck = new CheckBox("Restrict this run to chosen classifications");
            restrictToClassesCheck.setSelected(false);
            restrictToClassesCheck.setTooltip(Tooltips.of(
                    "Off, every cell in the scope is clustered -- the behavior when this\n"
                    + "option did not exist.\n\n"
                    + "On, only the cells whose classification you tick enter the run. This\n"
                    + "DISABLES the spatial statistics: removing cells changes the neighbor\n"
                    + "graph, so enrichment, Moran's I, Geary's C, Ripley and co-occurrence\n"
                    + "would describe the subset's own arrangement while reading as a\n"
                    + "statement about the tissue."));
            // The list is meaningless until the restriction is on, and leaving it
            // live would invite ticking classes that do nothing.
            hint.disableProperty().bind(restrictToClassesCheck.selectedProperty().not());
            classificationsList.disableProperty()
                    .bind(restrictToClassesCheck.selectedProperty().not());
            classificationsStatus.disableProperty()
                    .bind(restrictToClassesCheck.selectedProperty().not());
            classButtons.disableProperty()
                    .bind(restrictToClassesCheck.selectedProperty().not());
            restrictToClassesCheck.selectedProperty().addListener((o, was, now) -> {
                refreshSpatialStatsAvailability();
                refreshRunCostLabel();
            });
            box.getChildren().add(0, restrictToClassesCheck);
        }
        // Reading classes means opening every image in scope, so it is not done
        // while building the dialog; the first refresh is kicked off after it shows.
        Platform.runLater(this::refreshClassifications);
        if (scopeSection != null) {
            scopeSection.addScopeChangeListener(this::refreshClassifications);
        }

        TitledPane pane = new TitledPane(subsetMode
                ? "Cells to cluster (by classification)" : "Classifications to analyze", box);
        pane.setCollapsible(false);
        return pane;
    }

    /**
     * Gray out the spatial statistics while a class subset is in force, and say
     * why on the first one so the reason is on screen rather than in a tooltip.
     *
     * <p>{@code ClusteringWorkflow.enforceClassSubsetRules} refuses the same
     * combination, for configs that never passed through this dialog.
     */
    private void refreshSpatialStatsAvailability() {
        boolean restricted = restrictToClassesCheck != null
                && restrictToClassesCheck.isSelected();
        CheckBox[] spatialStats = {
                spatialAnalysisCheck, enableRipleyCheck, enableGearyCheck,
                enableCoOccPairwiseCheck, enableCoOccOneVsRestCheck,
        };
        for (CheckBox cb : spatialStats) {
            if (cb == null) {
                continue;
            }
            cb.setDisable(restricted);
            if (restricted) {
                // Untick as well as disable: a disabled-but-ticked box would still
                // reach buildConfig and the run would refuse instead of starting.
                cb.setSelected(false);
            }
        }
        if (spatialStatsSubsetNote != null) {
            spatialStatsSubsetNote.setVisible(restricted);
            spatialStatsSubsetNote.setManaged(restricted);
        }
    }

    /**
     * Tick or untick every class in the list.
     *
     * @param included true to include all, false to exclude all
     */
    private void setAllClassesIncluded(boolean included) {
        for (ClassRow r : classRows) {
            r.included.set(included);
        }
        rememberedClassChoice = included ? null : new LinkedHashSet<>();
        rememberedUnclassifiedTick = included;
        // The cells bind their checkbox on updateItem, so a model change needs a
        // refresh to reach rows that are already realised.
        if (classificationsList != null) {
            classificationsList.refresh();
        }
    }

    /**
     * The classes the user has ticked, kept across scope changes, or null while every
     * class is ticked (no choice made). Includes ticked classes the current scope does
     * not have, so a scope that lacks a class -- or has no images at all -- can neither
     * drop it from the choice nor reset the choice to every class.
     */
    private Set<String> rememberedClassChoice;
    private boolean rememberedUnclassifiedTick = true;

    /** Fold the list's current ticks into {@link #rememberedClassChoice}. */
    private void rememberClassChoice() {
        if (classRows.isEmpty()) {
            return;
        }
        Set<String> shown = new HashSet<>();
        Set<String> ticked = new LinkedHashSet<>();
        boolean anyUnticked = false;
        for (ClassRow r : classRows) {
            if (r.unclassified) {
                rememberedUnclassifiedTick = r.included.get();
            } else {
                shown.add(r.name);
                if (r.included.get()) ticked.add(r.name);
            }
            anyUnticked |= !r.included.get();
        }
        if (rememberedClassChoice != null) {
            for (String name : rememberedClassChoice) {
                if (!shown.contains(name)) ticked.add(name);
            }
            anyUnticked |= !ticked.equals(shown);
        }
        if (anyUnticked) {
            rememberedClassChoice = ticked;
        } else {
            rememberedClassChoice = null;
            rememberedUnclassifiedTick = true;
        }
    }

    /**
     * Re-read the classes in the current scope, off the FX thread.
     *
     * <p>Counting means opening every image in scope, which is why this is not done
     * inline: on a project-wide scope it would freeze the dialog with nothing on
     * screen saying why.
     */
    private void refreshClassifications() {
        if (classificationsList == null) return;
        rememberClassChoice();
        List<ProjectImageEntry<BufferedImage>> entries = null;
        Project<BufferedImage> project = qupath.getProject();
        if (scopeSection != null && !scopeSection.isCurrentImage() && project != null) {
            if (scopeSection.isSpecificButEmpty()) {
                classRows.clear();
                classificationsStatus.setText("Choose at least one image.");
                return;
            }
            entries = scopeSection.resolveEntries();
            if (entries == null) entries = project.getImageList();
        }

        final Set<String> choice = rememberedClassChoice == null
                ? null : new LinkedHashSet<>(rememberedClassChoice);
        final boolean keptUnclassified = rememberedUnclassifiedTick;

        classificationsStatus.setText("Reading classifications...");
        final List<ProjectImageEntry<BufferedImage>> scope = entries;
        Thread t = new Thread(() -> {
            Map<String, Integer> counts = new LinkedHashMap<>();
            Map<String, Set<String>> perEntry = scope == null ? null : new HashMap<>();
            Set<String> measurementNames = scope == null ? null : new HashSet<>();
            int unclassified = 0;
            try {
                if (scope == null) {
                    ImageData<BufferedImage> data = qupath.getImageData();
                    if (data != null) {
                        counts = ExistingLabelReader.countByClass(
                                DetectionSelector.filterToCellsWhenPresent(
                                        data.getHierarchy().getDetectionObjects(), "preview"));
                    }
                } else {
                    for (ProjectImageEntry<BufferedImage> en : scope) {
                        ImageData<BufferedImage> data = null;
                        try {
                            data = en.readImageData();
                            Map<String, Integer> one = ExistingLabelReader.countByClass(
                                    DetectionSelector.filterToCellsWhenPresent(
                                            data.getHierarchy().getDetectionObjects(), "preview"));
                            for (Map.Entry<String, Integer> e : one.entrySet()) {
                                counts.merge(e.getKey(), e.getValue(), Integer::sum);
                            }
                            perEntry.put(en.getID(), new HashSet<>(one.keySet()));
                            var dets = data.getHierarchy().getDetectionObjects();
                            if (!dets.isEmpty()) {
                                measurementNames.addAll(
                                        dets.iterator().next().getMeasurementList().getNames());
                            }
                        } catch (Exception ex) {
                            logger.warn("Could not read classes from {}: {}",
                                    en.getImageName(), ex.getMessage());
                        } finally {
                            // Never close the open image out from under the viewer.
                            ImageDataResources.closeUnless(data, qupath.getImageData());
                        }
                    }
                }
            } catch (Exception ex) {
                logger.error("Could not read classifications", ex);
            }
            // countByClass files unclassified cells under a null key.
            unclassified = counts.getOrDefault(null, 0);
            counts.remove(null);
            final Map<String, Integer> found = counts;
            final int unclassifiedCount = unclassified;
            Platform.runLater(() -> {
                classesByEntry = perEntry;
                scopeMeasurementNames = measurementNames;
                boolean subsetMode = mode != RunMode.ANALYZE_EXISTING;
                classRows.clear();
                for (Map.Entry<String, Integer> e : found.entrySet()) {
                    ClassRow row = new ClassRow(e.getKey(), e.getValue());
                    // Keep the user's ticks across a refresh. With no choice made
                    // every class is ticked; under a choice a class seen for the
                    // first time starts unticked.
                    row.included.set(choice == null || choice.contains(e.getKey()));
                    classRows.add(row);
                }
                // Subsetting treats "nothing has labeled these yet" as a
                // population you may want; analyzing existing classes cannot,
                // because a heterogeneous remainder is not a group to compare.
                if (subsetMode && unclassifiedCount > 0) {
                    ClassRow row = new ClassRow(CellClasses.UNCLASSIFIED_DISPLAY,
                            unclassifiedCount, true);
                    row.included.set(choice == null || keptUnclassified);
                    classRows.add(row);
                }
                StringBuilder sb = new StringBuilder();
                sb.append(found.size()).append(" class(es) found");
                if (unclassifiedCount > 0) {
                    sb.append("; ").append(unclassifiedCount).append(" unclassified cell(s)")
                      .append(subsetMode ? " listed last" : " will be excluded");
                }
                sb.append('.');
                boolean ticksMatter = mode == RunMode.ANALYZE_EXISTING
                        || (restrictToClassesCheck != null && restrictToClassesCheck.isSelected());
                if (choice != null && ticksMatter) {
                    List<String> absent = new ArrayList<>(choice);
                    absent.removeAll(found.keySet());
                    if (!absent.isEmpty()) {
                        sb.append(" Ticked, but on no cell in this scope: ")
                          .append(String.join(", ", absent))
                          .append(". The run covers only the ticked classes listed here.");
                    }
                }
                classificationsStatus.setText(sb.toString());
                // A config applied before this read finished could not tick rows
                // that did not exist; do it now.
                applyPendingClassSubset();
                refreshRunCostLabel();
            });
        }, "QPCAT-ReadClassifications");
        t.setDaemon(true);
        t.start();
    }

    /** Classes the user has ticked, or null when every class is included. */
    private Set<String> includedClasses() {
        Set<String> included = new LinkedHashSet<>();
        boolean all = true;
        for (ClassRow r : classRows) {
            if (r.included.get()) {
                included.add(r.name);
            } else {
                all = false;
            }
        }
        return all ? null : included;
    }

    private TitledPane createAlgorithmSection() {
        // EXISTING is not a clustering method -- it analyzes the classes already on
        // the cells, and is reached from its own menu item, not from this list.
        algorithmCombo = new ComboBox<>(FXCollections.observableArrayList(
                java.util.Arrays.stream(Algorithm.values())
                        .filter(a -> a != Algorithm.EXISTING)
                        .toList()));
        algorithmCombo.setValue(Algorithm.LEIDEN);
        algorithmCombo.setOnAction(e -> {
            updateAlgorithmParams();
            updatePreflight();
            // Whether the seed does anything depends on this choice.
            if (seedRelevanceUpdater != null) {
                seedRelevanceUpdater.run();
            }
        });
        algorithmCombo.setTooltip(Tooltips.of(
                "Clustering algorithm:\n"
                + "  Leiden - graph-based, auto-detects k (Traag et al. 2019)\n"
                + "  KMeans - centroid-based, requires k (Lloyd 1982)\n"
                + "  HDBSCAN - density-based, auto-detects + noise (Campello et al. 2013)\n"
                + "  Agglomerative - hierarchical, requires k\n"
                + "  GMM - Gaussian mixture, elliptical clusters; reports its posterior\n"
                + "  BANKSY - spatially-aware (Singhal et al. 2024, Nature Genetics)\n"
                + "  None - embedding only, no clustering\n"
                + "See documentation/references.md for full citations."));

        algorithmParamsBox = new VBox(5);

        // Create algorithm-specific parameter controls
        leidenNeighborsSpinner = new Spinner<>(2, 500, 50);
        leidenNeighborsSpinner.setEditable(true);
        SpinnerUtils.commitOnFocusLoss(leidenNeighborsSpinner);
        leidenNeighborsSpinner.setPrefWidth(80);
        leidenNeighborsSpinner.setTooltip(Tooltips.of(
                "Number of nearest neighbors for the k-NN graph.\n"
                + "Range: 2-500. Default: 50.\n"
                + "Higher values connect more distant cells, producing\n"
                + "broader, fewer clusters. Lower values find finer structure."));

        leidenResolutionSpinner = new Spinner<>(0.01, 10.0, 1.0, 0.1);
        leidenResolutionSpinner.setEditable(true);
        SpinnerUtils.commitOnFocusLoss(leidenResolutionSpinner);
        leidenResolutionSpinner.setPrefWidth(80);
        leidenResolutionSpinner.setTooltip(Tooltips.of(
                "Controls cluster granularity for Leiden.\n"
                + "Range: 0.01-10.0. Default: 1.0.\n"
                + "Higher values produce more, smaller clusters.\n"
                + "Lower values produce fewer, larger clusters.\n"
                + "Start at 1.0 and adjust based on heatmap inspection."));

        kmeansClusterSpinner = new Spinner<>(2, 200, 10);
        kmeansClusterSpinner.setEditable(true);
        SpinnerUtils.commitOnFocusLoss(kmeansClusterSpinner);
        kmeansClusterSpinner.setPrefWidth(80);
        kmeansClusterSpinner.setTooltip(Tooltips.of(
                "Number of clusters (k) to create.\n"
                + "Range: 2-200. Default: 10.\n"
                + "Must be specified in advance. If unsure, try Leiden\n"
                + "instead (auto-detects cluster count)."));

        // Ceiling raised from 500: on a 107,282-cell run 500 was 0.47% of the
        // cohort and the spinner was already at its maximum, so the one knob the
        // caution text tells you to reach for had nothing left to give.
        hdbscanMinClusterSpinner = new Spinner<>(2, 100000, 15);
        hdbscanMinClusterSpinner.setEditable(true);
        SpinnerUtils.commitOnFocusLoss(hdbscanMinClusterSpinner);
        hdbscanMinClusterSpinner.setPrefWidth(80);
        hdbscanMinClusterSpinner.setTooltip(Tooltips.of(
                "Minimum number of cells to form a cluster.\n"
                + "Default: 15.\n"
                + "Smaller values find more (and smaller) clusters.\n"
                + "Cells not assigned to any cluster are labeled\n"
                + "'Unclassified' (noise points)."));

        // 0 = follow scikit-learn, whose own default is min_samples =
        // min_cluster_size. QP-CAT used to force 5 regardless, which estimates
        // density over five neighbors while demanding clusters of hundreds.
        hdbscanMinSamplesSpinner = new Spinner<>(0, 100000,
                Math.max(0, QpcatPreferences.getClusterHdbscanMinSamples()));
        hdbscanMinSamplesSpinner.setEditable(true);
        SpinnerUtils.commitOnFocusLoss(hdbscanMinSamplesSpinner);
        hdbscanMinSamplesSpinner.setPrefWidth(80);
        hdbscanMinSamplesSpinner.setTooltip(Tooltips.of(
                "How many neighbors the density estimate is built from.\n"
                + "0 = auto, which follows scikit-learn and uses min_cluster_size.\n\n"
                + "A small value with a large min_cluster_size is the combination\n"
                + "that returns one giant cluster and almost no noise: density is\n"
                + "measured over a handful of points while whole regions are\n"
                + "required to be large, so no boundary survives.\n"
                + "Higher = smoother density, cleaner separation, more noise."));

        hdbscanSelectionCombo = new ComboBox<>(FXCollections.observableArrayList(
                HDBSCAN_SELECTION_EOM, HDBSCAN_SELECTION_LEAF));
        hdbscanSelectionCombo.setValue(HDBSCAN_SELECTION_EOM);
        hdbscanSelectionCombo.valueProperty().addListener((o, ov, nv) -> updatePreflight());
        hdbscanSelectionCombo.setTooltip(Tooltips.of(
                "How clusters are read off the density tree.\n\n"
                + "Excess of mass (scikit-learn's default): keeps the most\n"
                + "persistent clusters. It favors large ones, so where the lobes\n"
                + "of the space differ in density it returns their common parent --\n"
                + "one cluster holding almost everything, with very little noise.\n\n"
                + "Leaf: takes the leaves of the tree instead -- scikit-learn's own\n"
                + "wording is 'the most fine grained and homogeneous clusters'.\n"
                + "This is the setting to use when you can SEE separate groups in\n"
                + "an embedding and excess of mass returns one."));

        aggClusterSpinner = new Spinner<>(2, 200, 10);
        aggClusterSpinner.setEditable(true);
        SpinnerUtils.commitOnFocusLoss(aggClusterSpinner);
        aggClusterSpinner.setPrefWidth(80);
        aggClusterSpinner.setTooltip(Tooltips.of(
                "Number of clusters for agglomerative (hierarchical) clustering.\n"
                + "Range: 2-200. Default: 10."));

        aggLinkageCombo = new ComboBox<>(FXCollections.observableArrayList(
                "ward", "complete", "average", "single"));
        aggLinkageCombo.setValue("ward");
        aggLinkageCombo.setTooltip(Tooltips.of(
                "Linkage criterion for merging clusters:\n"
                + "  ward - minimizes within-cluster variance (most common)\n"
                + "  complete - uses max distance between cluster members\n"
                + "  average - uses mean distance between cluster members\n"
                + "  single - uses min distance (can produce elongated clusters)"));

        banksyLambdaSpinner = new Spinner<>(0.0, 1.0, 0.2, 0.05);
        banksyLambdaSpinner.setEditable(true);
        SpinnerUtils.commitOnFocusLoss(banksyLambdaSpinner);
        banksyLambdaSpinner.setPrefWidth(80);
        banksyLambdaSpinner.setTooltip(Tooltips.of(
                "Weight of spatial vs. expression information.\n"
                + "Range: 0.0-1.0. Default: 0.2.\n"
                + "0 = expression only, 1 = spatial only.\n"
                + "Values around 0.2 balance expression and spatial context.\n"
                + "Ref: Singhal et al. (2024) Nature Genetics"));

        banksyKGeomSpinner = new Spinner<>(2, 200, 15);
        banksyKGeomSpinner.setEditable(true);
        SpinnerUtils.commitOnFocusLoss(banksyKGeomSpinner);
        banksyKGeomSpinner.setPrefWidth(80);
        banksyKGeomSpinner.setTooltip(Tooltips.of(
                "Number of spatial nearest neighbors for BANKSY.\n"
                + "Range: 2-200. Default: 15.\n"
                + "Defines how many nearby cells contribute to\n"
                + "each cell's spatial context. Larger values\n"
                + "capture broader tissue patterns."));

        banksyResolutionSpinner = new Spinner<>(0.01, 10.0, 0.7, 0.1);
        banksyResolutionSpinner.setEditable(true);
        SpinnerUtils.commitOnFocusLoss(banksyResolutionSpinner);
        banksyResolutionSpinner.setPrefWidth(80);
        banksyResolutionSpinner.setTooltip(Tooltips.of(
                "Leiden resolution for the final BANKSY clustering step.\n"
                + "Range: 0.01-10.0. Default: 0.7.\n"
                + "Higher values produce more, smaller clusters."));

        HBox algoRow = new HBox(10, tipLabel("Algorithm:", algorithmCombo), algorithmCombo);
        algoRow.setAlignment(Pos.CENTER_LEFT);

        // The random seed, visible and in the section that owns it.
        //
        // Not inside a collapsed "Advanced" pane in the Dimensionality Reduction
        // section: there, the control deciding whether a Leiden / KMeans / GMM /
        // BANKSY run is reproducible would be two levels down a pane belonging to
        // a different section, one the user may have set to None. A workshop
        // reader told to "leave the random seed at 42" could not find it there.
        //
        // Shown always and DISABLED when it has no effect, rather than hidden: a
        // visible control that does nothing is a far smaller problem than a hidden
        // one that does, and the disabled tooltip says which case you are in.
        FlowPane seedRow = UiLabels.flowRow(10,
                tipLabel("Random seed (clustering + embedding):", embeddingSeedSpinner),
                embeddingSeedSpinner);
        Label seedNote = new Label();
        seedNote.setStyle("-fx-text-fill: derive(-fx-text-base-color, 25%); "
                + "-fx-font-size: 10.5px;");
        seedNote.setWrapText(true);
        WrapHeight.bind(seedNote);
        seedRow.getChildren().add(seedNote);

        Runnable refreshSeed = () -> {
            boolean stochasticAlgo = isStochasticAlgorithm(algorithmCombo.getValue());
            boolean stochasticEmbedding = embeddingCombo != null
                    && embeddingCombo.getValue() != null
                    && embeddingCombo.getValue() != EmbeddingMethod.NONE;
            boolean relevant = stochasticAlgo || stochasticEmbedding;
            embeddingSeedSpinner.setDisable(!relevant);
            if (relevant) {
                seedNote.setText(stochasticAlgo
                        ? "This run is reproducible only while this is fixed."
                        : "Fixes the embedding layout; this algorithm is deterministic.");
            } else {
                seedNote.setText("Not used: this algorithm is deterministic and no "
                        + "embedding is being computed.");
            }
        };
        this.seedRelevanceUpdater = refreshSeed;
        refreshSeed.run();

        VBox box = new VBox(5, createClusteringWarningBanner(), algoRow, seedRow,
                algorithmParamsBox);
        TitledPane pane = new TitledPane("Clustering Algorithm", box);
        pane.setExpanded(true);
        pane.setCollapsible(true);
        return pane;
    }

    /** Global, method-agnostic caution shown above the algorithm picker. A
     *  cluster label is a hypothesis: every algorithm here hard-assigns each
     *  cell to one cluster. GMM, HDBSCAN and KMeans also report HOW MARGINAL
     *  each call was (the Cluster confidence tab); Leiden, Agglomerative and
     *  BANKSY compute no such quantity. See clustering.md#cluster-labels-are-hypotheses. */
    private VBox createClusteringWarningBanner() {
        Label warn = new Label(
                "A cluster label is a hypothesis, not a measured cell type. Every method here "
                + "assigns each cell to exactly one cluster, which hides gradients (e.g. an "
                + "epithelial-mesenchymal transition, EMT). GMM, HDBSCAN and KMeans also report "
                + "how marginal each call was -- see the Cluster confidence tab in the results "
                + "-- but Leiden (the default), Agglomerative and BANKSY give hard labels only. "
                + "Either way, to trust a result: re-run with different seeds and parameters, "
                + "confirm boundary cells stay put, and read the marker heatmap rather than a "
                + "single labeling.");
        warn.setWrapText(true);
        WrapHeight.bind(warn);
        warn.setMaxWidth(520);
        warn.setStyle("-fx-font-size: 11px; -fx-text-fill: #6b4e00; "
                + "-fx-background-color: #fff8e1; -fx-padding: 8; "
                + "-fx-border-color: #e0c060; -fx-border-width: 1;");
        Hyperlink learn = new Hyperlink("Learn more");
        styleGuideHyperlink(learn);
        learn.setOnAction(e -> QuPathGUI.openInBrowser(
                BEST_PRACTICES_BASE + "#cluster-labels-are-hypotheses"));
        return new VBox(2, warn, learn);
    }

    /** Append a per-method info box (code-accurate caution + a "Learn more"
     *  link into clustering.md) to the algorithm parameter box. */
    /**
     * "Choose k..." -- sweep k and show the elbow, silhouette and gap curves.
     *
     * <p>Sits beside the k spinner because that is where the question arises. The
     * sweep runs on the matrix THIS configuration would cluster, so changing the
     * measurement list or the normalization and sweeping again gives a different
     * and correct answer; a k chosen on a different matrix is a k for a different
     * problem.
     *
     * @param target the spinner an applied suggestion is written back to
     * @return the button
     */
    private Button chooseKButton(Spinner<Integer> target) {
        Button btn = new Button("Choose k...");
        btn.setTooltip(Tooltips.of(
                "Fit KMeans across a range of k on the SAME matrix this run would\n"
                + "cluster (its cells, normalization, smoothing, batch correction and PCA\n"
                + "precursor, on the open image), and plot the three statistics people are told to\n"
                + "choose k with: the elbow (inertia), the mean silhouette, and the gap\n"
                + "statistic.\n\n"
                + "They regularly disagree. Measured on 400 cells of pure noise with no\n"
                + "clusters in it, over five seeds: the elbow said 3 or 4 every time, the\n"
                + "silhouette said 6 to 8 every time, and the gap statistic said k = 1\n"
                + "all five times -- it is the only one of the three that can tell you\n"
                + "there is nothing to divide.\n\n"
                + "Costs one KMeans fit per k, plus 10 more per k for the gap. The\n"
                + "silhouette is O(n^2) so it is computed on a capped subsample, and the\n"
                + "dialog says how many cells it used."));
        btn.setOnAction(e -> runChooseK(target));
        return btn;
    }

    /** Run the sweep off the FX thread, then show {@link ChooseKDialog}. */
    private void runChooseK(Spinner<Integer> target) {
        if (qupath == null || qupath.getImageData() == null) {
            Dialogs.showWarningNotification("QPCAT - Choose k",
                    "Open an image first: the sweep needs cells to read.");
            return;
        }
        ClusteringConfig config = buildConfig();
        if (config == null) {
            return;   // buildConfig already said what was missing
        }
        int current = target.getValue() == null ? 10 : target.getValue();
        // Range around the current choice, wide enough to show a curve and
        // starting at 1 so the gap statistic can report "no structure".
        final int kMin = 1;
        final int kMax = Math.max(current + 5, 12);

        final ImageData<BufferedImage> imageData = qupath.getImageData();
        final String parentClass = mode == RunMode.SUBCLUSTER ? subclusterParentClass : null;
        final int imagesInRun = imagesInRun(config);
        final Stage owner = chooseKOwner();
        Dialogs.showInfoNotification("QPCAT - Choose k",
                "Sweeping k = " + kMin + " to " + kMax + "; this runs "
                + (kMax - kMin + 1) + " fits plus the gap references.");
        Thread t = new Thread(() -> {
            ClassLoader previous = Thread.currentThread().getContextClassLoader();
            try {
                Thread.currentThread().setContextClassLoader(getClass().getClassLoader());
                ChooseKResult result = new ClusteringWorkflow(qupath).sweepK(
                        imageData, config, parentClass, imagesInRun, kMin, kMax,
                        QpcatPreferences.getChooseKSilhouetteCap(),
                        QpcatPreferences.getChooseKGapReferences(),
                        msg -> logger.info("Choose k: {}", msg));
                Platform.runLater(() -> {
                    if (result == null) {
                        UserErrors.show(logger, "QPCAT - Choose k",
                                "The sweep produced no result. See the log for details.");
                    } else {
                        ChooseKDialog.show(owner, result, k -> {
                            target.getValueFactory().setValue(k);
                            updatePreflight();
                        });
                    }
                });
            } catch (Exception ex) {
                logger.error("Choose k failed", ex);
                Platform.runLater(() -> UserErrors.show(logger, "QPCAT - Choose k",
                        "Could not sweep k:\n" + ex.getMessage()));
            } finally {
                Thread.currentThread().setContextClassLoader(previous);
            }
        }, "qpcat-choose-k");
        t.setDaemon(true);
        t.start();
    }

    /** How many images a run with this configuration clusters together. */
    private int imagesInRun(ClusteringConfig config) {
        if (!config.isClusterEntireProject() || qupath.getProject() == null) {
            return 1;
        }
        return scopeSection != null && scopeSection.isSpecificImages()
                ? scopeSection.resolveEntries().size()
                : qupath.getProject().getImageList().size();
    }

    /** The window the sweep dialog should be owned by, or null. */
    private Stage chooseKOwner() {
        try {
            return qupath == null ? null : qupath.getStage();
        } catch (Exception e) {
            return null;
        }
    }

    private void addMethodInfo(String text, String anchor) {
        Label info = new Label(text);
        info.setWrapText(true);
        WrapHeight.bind(info);
        info.setMaxWidth(520);
        info.setStyle(BannerStyles.GUIDE_TEXT + BannerStyles.GUIDE_BOX);
        Hyperlink learn = new Hyperlink("Learn more");
        styleGuideHyperlink(learn);
        learn.setOnAction(e -> QuPathGUI.openInBrowser(BEST_PRACTICES_BASE + "#" + anchor));
        algorithmParamsBox.getChildren().add(new VBox(2, info, learn));
    }

    private VBox createAnalysisSection() {
        generatePlotsCheck = UiLabels.wrapped(new CheckBox(
                "Generate analysis plots (dotplot, matrix plot, violin, embedding)"));
        generatePlotsCheck.setSelected(true);
        generatePlotsCheck.setTooltip(Tooltips.of(
                "Write the static PNG plots: dotplot, matrix plot, stacked violin\n"
                + "and the embedding scatter.\n\n"
                + "It does NOT gate the Marker Rankings or Marker Fingerprints tabs.\n"
                + "Those are computed either way -- the old label said 'marker\n"
                + "ranking', which read as though unticking this would remove them.\n\n"
                + "PAGA has its own box below, because it is the only thing that\n"
                + "needs a per-cell neighbor graph and that graph is the expensive\n"
                + "part. Its picture follows that box, not this one.\n\n"
                + "Applies to every run, including Analyze current classifications:\n"
                + "the plots do not depend on how the labels were produced."));

        // Its own control, NOT one of the spatial statistics: those are computed
        // from cell coordinates, this graph is in expression space. Filing it
        // there would put the slowest step of the run under a heading that has
        // nothing to do with it.
        pagaCheck = new CheckBox("Cluster connectivity graph (PAGA)");
        pagaCheck.setSelected(QpcatPreferences.isComputePaga());
        pagaCheck.setTooltip(Tooltips.of(
                "Build the PAGA graph: which clusters sit next to each other in\n"
                + "expression space, drawn as a node-and-edge diagram.\n\n"
                + "This is usually the slowest step after the clustering itself,\n"
                + "because it needs a nearest-neighbor graph over every cell -- and\n"
                + "NOTHING ELSE in the run uses that graph. The marker rankings, the\n"
                + "heatmap and the dendrogram are all computed without it.\n\n"
                + "Turn it off if you do not read the PAGA tab; the rest of the\n"
                + "results are identical and the run is measurably shorter.\n\n"
                + "The PAGA tab IS this picture -- nothing else reads the graph -- so\n"
                + "with 'Generate analysis plots' off there is no output to collect\n"
                + "and this box is disabled rather than computing it for nothing."));
        // PAGA's only output is its PNG, so it cannot do anything with the plots
        // switched off. Disabling says that, instead of letting someone tick a
        // box that silently does nothing.
        pagaCheck.disableProperty().bind(generatePlotsCheck.selectedProperty().not());
        pagaCheck.selectedProperty().addListener((o, a, b) -> {
            QpcatPreferences.setComputePaga(b);
            refreshRunCostLabel();
        });

        spatialAnalysisCheck = new CheckBox("Neighborhood enrichment + Moran's I");
        spatialAnalysisCheck.setSelected(false);
        spatialAnalysisCheck.setTooltip(Tooltips.of(
                "Compute spatial statistics using cell centroid coordinates:\n"
                + "  Neighborhood enrichment - which clusters co-localize?\n"
                + "  Moran's I - spatial autocorrelation per marker.\n"
                + "Powered by squidpy (Palla et al. 2022, Nature Methods).\n"
                + "See documentation/references.md for citations."));

        spatialSmoothingCheck = UiLabels.wrapped(new CheckBox(
                "Spatial feature smoothing (slower; not comparable to runs without it)"));
        spatialSmoothingCheck.setSelected(false);
        spatialSmoothingCheck.setTooltip(Tooltips.of(
                "Smooth features using spatial neighbors before clustering.\n"
                + "Each cell's features are averaged with its spatial neighbors\n"
                + "via graph convolution on a k-nearest neighbor graph.\n"
                + "Makes any algorithm spatially-aware (not just BANKSY).\n"
                + "Approach inspired by LazySlide (Zheng et al. 2026, Nature Methods)."));

        // Smoothing exists to make CLUSTERING spatially aware, and this mode does
        // not cluster. Worse, it would not be merely pointless: smoothing rewrites
        // the normalized matrix that the cluster means, heatmap and marker
        // rankings are computed from, so a class would report a marker its
        // NEIGHBORS carry. Those means are the entire output here, so the option
        // is closed rather than left as a trap.
        if (mode == RunMode.ANALYZE_EXISTING) {
            spatialSmoothingCheck.setSelected(false);
            spatialSmoothingCheck.setDisable(true);
            spatialSmoothingCheck.setTooltip(Tooltips.of(
                    "Not available when analyzing existing classifications.\n\n"
                    + "Smoothing blends each cell's markers with its neighbors'\n"
                    + "before clustering -- but nothing is clustered here, and the\n"
                    + "blended values would become the marker means this mode\n"
                    + "reports. A class would look positive for a marker its\n"
                    + "NEIGHBORS carry, which is the opposite of what you are\n"
                    + "asking the tool."));
        }

        smoothingIterationsSpinner = new Spinner<>(1, 5, 1);
        smoothingIterationsSpinner.setEditable(true);
        SpinnerUtils.commitOnFocusLoss(smoothingIterationsSpinner);
        smoothingIterationsSpinner.setPrefWidth(60);
        smoothingIterationsSpinner.setDisable(true);
        smoothingIterationsSpinner.setTooltip(Tooltips.of(
                "Number of smoothing iterations.\n"
                + "1 = average with direct neighbors only.\n"
                + "2+ = incorporate increasingly distant neighbors.\n"
                + "Default: 1. Higher values produce smoother results."));

        spatialSmoothingCheck.selectedProperty().addListener((obs, oldVal, newVal) -> {
            smoothingIterationsSpinner.setDisable(!newVal);
            updatePreflight();
        });

        HBox smoothingIterations = new HBox(8,
                tipLabel("Iterations:", smoothingIterationsSpinner), smoothingIterationsSpinner);
        smoothingIterations.setAlignment(Pos.CENTER_LEFT);
        smoothingIterations.setPadding(new Insets(0, 0, 0, 20));
        VBox smoothingRow = new VBox(3, spatialSmoothingCheck, smoothingIterations);

        // OFF by default. It is a real speed-up on wide panels, but it changes
        // cluster labels, so it has to be a decision the user makes before a run
        // rather than something that arrives switched on.
        // The parenthetical names the trade, following the convention the embedding
        // mode combo already uses. It says "not comparable to runs without it",
        // NOT "layout varies": the precursor is seeded and fully repeatable. The
        // two costs are different and must not be worded as if they were the same.
        pcaPrecursorCheck = UiLabels.wrapped(new CheckBox(
                "Reduce features with PCA before clustering (faster; not comparable to runs without it)"));
        pcaPrecursorCheck.setSelected(false);
        pcaPrecursorCheck.setTooltip(Tooltips.of(
                "OFF by default -- tick it before running if you want it.\n\n"
                + "Reduces a many-feature matrix to principal components before the\n"
                + "embedding and clustering step (the standard scanpy flow). On panels\n"
                + "with many marker x compartment combinations this is markedly faster\n"
                + "and usually less noisy; on an ordinary panel it does nothing at all,\n"
                + "because it only engages when there are more features than the\n"
                + "component count. BANKSY runs its own PCA and is never affected.\n\n"
                + "REPEATABLE: the same cells, settings and seed give the same clusters\n"
                + "every time. This does NOT make a run non-reproducible.\n\n"
                + "WHAT IT COSTS: the clusters differ from those of the same run with\n"
                + "this off, so the two are not comparable -- choose one per study\n"
                + "rather than per run. Every run records which it used, in the\n"
                + "operation log and in RUN_INFO.txt.\n\n"
                + "Marker rankings, the heatmap and the cluster means always use your\n"
                + "original measurements, so cluster identities stay interpretable.\n"
                + "Component count: QP-CAT preferences, 'PCA Precursor Components'."));

        batchCorrectionCheck = UiLabels.wrapped(
                new CheckBox("Batch correction (Harmony) - for multi-image clustering"));
        batchCorrectionCheck.setSelected(false);
        batchCorrectionCheck.setDisable(true);

        // Gray the checkbox out only when the Python environment has been
        // checked and lacks harmonypy. Before the environment has started
        // nothing is known yet; treating that as "missing" disabled Harmony
        // for the whole life of a dialog opened early in a session, whatever
        // the scope. A run that does reach a missing harmonypy fails with a
        // message naming the fix.
        boolean harmonypyMissing =
                ApposeClusteringService.getInstance().isHarmonypyMissing();

        Tooltip activeTooltip = Tooltips.of(
                "Apply Harmony batch correction to remove per-image\n"
                + "technical variation before clustering.\n"
                + "Needs more than one batch: two or more images in scope,\n"
                + "or independent areas within one image.\n\n"
                + "Note: correction is applied to the matrix the cluster means,\n"
                + "heatmap and marker rankings are read from, so those become\n"
                + "CORRECTED values rather than your raw measurements. That is\n"
                + "usually what you want when comparing across batches -- but say\n"
                + "so when you report the numbers.\n"
                + "Ref: Korsunsky et al. (2019) Nature Methods");
        Tooltip unavailableTooltip = Tooltips.of(
                "Harmony batch correction is not installed in this\n"
                + "Python environment. Use Setup & help > Rebuild analysis\n"
                + "Environment to refresh, or see the QP-CAT README for\n"
                + "the platform support matrix.");
        batchCorrectionCheck.setTooltip(harmonypyMissing ? unavailableTooltip : activeTooltip);

        // What Harmony corrects over. Images is the historical behavior;
        // areas lets a TMA inside ONE image be corrected core-by-core, which
        // per-image labels cannot express at all.
        batchKeyCombo = new ComboBox<>();
        batchKeyCombo.getItems().addAll(BATCH_KEY_IMAGES_LABEL, BATCH_KEY_AREAS_LABEL);
        batchKeyCombo.setValue(BATCH_KEY_IMAGES_LABEL);
        batchKeyCombo.setTooltip(Tooltips.of(
                "Which grouping Harmony treats as a batch.\n\n"
                + "Images: one batch per image (the default).\n\n"
                + "Independent areas: one batch per area, so a 55-core TMA in a single "
                + "image can be corrected core by core.\n\n"
                + "This is a separate decision from splitting the spatial graph. "
                + "Splitting the graph by core is about geometry and is almost always "
                + "right; treating each core as a batch is about technical variation, "
                + "and with small cores it can correct real biology away."));
        HBox batchKeyRow = new HBox(8, tipLabel("Batch key:", batchKeyCombo), batchKeyCombo);
        batchKeyRow.setAlignment(Pos.CENTER_LEFT);
        batchKeyRow.setPadding(new Insets(0, 0, 0, 20));
        batchKeyRow.visibleProperty().bind(batchCorrectionCheck.selectedProperty());
        batchKeyRow.managedProperty().bind(batchCorrectionCheck.selectedProperty());

        // Which harmonypy. The default is the same everywhere; the fast one has no
        // Windows build, so it is not offered there.
        harmonyVersionCombo = new ComboBox<>();
        harmonyVersionCombo.getItems().add(HARMONY_PORTABLE_LABEL);
        if (!GeneralTools.isWindows()) {
            harmonyVersionCombo.getItems().add(HARMONY_FAST_LABEL);
        }
        harmonyVersionCombo.setValue(HARMONY_PORTABLE_LABEL);
        harmonyVersionCombo.setTooltip(Tooltips.of(
                "harmonypy " + ClusteringConfig.HARMONYPY_PORTABLE + " (default): the same on "
                + "Windows, Linux and macOS. Can take tens of minutes on millions of cells "
                + "without a GPU.\n\n"
                + "harmonypy " + ClusteringConfig.HARMONYPY_FAST + ": a C++ rewrite, about 24x "
                + "faster on the CPU, with no Windows build. Downloaded from PyPI the first "
                + "time it is used (pinned and hash-checked). Both run with the same settings, "
                + "but the corrected values differ."
                + (GeneralTools.isWindows()
                        ? "\n\nNot offered here: harmonypy " + ClusteringConfig.HARMONYPY_FAST
                                + " has no Windows build."
                        : "")));
        FlowPane harmonyVersionRow = UiLabels.flowRow(8,
                tipLabel("Harmony version:", harmonyVersionCombo), harmonyVersionCombo);
        harmonyVersionRow.setPadding(new Insets(0, 0, 0, 20));
        harmonyVersionRow.visibleProperty().bind(batchCorrectionCheck.selectedProperty());
        harmonyVersionRow.managedProperty().bind(batchCorrectionCheck.selectedProperty());

        // Shown on every platform: a project corrected on one may be reproduced on another.
        Label harmonyVersionWarning = new Label(
                "The two harmonypy versions give different corrected values, and so different "
                + "clusters, for the same data. " + ClusteringConfig.HARMONYPY_PORTABLE
                + " is the only one that runs on Windows, so a run made with "
                + ClusteringConfig.HARMONYPY_FAST + " on Linux or macOS cannot be reproduced "
                + "exactly on Windows. The run record names the version used.");
        harmonyVersionWarning.setWrapText(true);
        WrapHeight.bind(harmonyVersionWarning);
        harmonyVersionWarning.setMaxWidth(520);
        harmonyVersionWarning.setStyle("-fx-font-size: 11px; -fx-text-fill: #6b4e00; "
                + "-fx-background-color: #fff8e1; -fx-padding: 8; "
                + "-fx-border-color: #e0c060; -fx-border-width: 1;");
        VBox.setMargin(harmonyVersionWarning, new Insets(0, 0, 0, 20));
        harmonyVersionWarning.visibleProperty().bind(batchCorrectionCheck.selectedProperty());
        harmonyVersionWarning.managedProperty().bind(batchCorrectionCheck.selectedProperty());

        // ---- Independent areas + spatial statistics expansion (v1) ----
        // Areas get their OWN top-level pane rather than living inside Spatial
        // statistics. They decide which cells may share a graph at all, which
        // governs BANKSY, spatial smoothing and the Harmony batch key -- not
        // only the statistics. Buried inside a collapsed pane named after one
        // of the things it affects, the control read as missing.
        TitledPane areasPane = createIndependentAreasPane();
        TitledPane spatialStatsPane = createSpatialStatsPane();

        // Enable batch correction when (a) harmonypy is present AND (b) there
        // is more than one batch to correct over -- either several images, or
        // independent areas within one image. Before areas existed only the
        // first was possible, so the gate was scope-only.
        // COUNT the images rather than testing for the "All project images"
        // radio: six images chosen under "Specific images..." are six batches,
        // and gating on the radio alone grayed Harmony out for exactly the
        // scope a user picks when they want to correct between chosen images.
        // If harmonypy is missing we keep the checkbox visibly disabled even
        // when scope changes, so the user can see the feature exists but
        // understands it is currently unusable.
        Runnable refreshBatchGate = () -> {
            boolean severalImages = scopeSection.scopeImageCount() > 1;
            boolean severalAreas = areasSection != null
                    && areasSection.hasSubImageLevels();
            boolean usable = !harmonypyMissing && (severalImages || severalAreas);
            batchCorrectionCheck.setDisable(!usable);
            if (!usable) {
                batchCorrectionCheck.setSelected(false);
            }
            if (!severalAreas) {
                batchKeyCombo.setValue(BATCH_KEY_IMAGES_LABEL);
            }
            batchKeyCombo.setDisable(!severalAreas);
        };
        scopeSection.addScopeChangeListener(() -> {
            refreshBatchGate.run();
            // The images decide which measurements exist, so the list follows
            // the scope rather than whatever image is open.
            populateMeasurements();
            // Same for the area classes and the preview count.
            if (areasSection != null) areasSection.refresh();
        });
        areasSection.addChangeListener(refreshBatchGate);
        refreshBatchGate.run();

        spatialStatsSubsetNote = new Label(
                "Spatial statistics are off because this run is restricted to chosen "
                + "classifications. Removing cells changes the neighbor graph, so these "
                + "statistics would describe the subset's own arrangement while reading as "
                + "a statement about the tissue. Clear the restriction above to use them.");
        spatialStatsSubsetNote.setWrapText(true);
        WrapHeight.bind(spatialStatsSubsetNote);
        spatialStatsSubsetNote.setMaxWidth(Double.MAX_VALUE);
        spatialStatsSubsetNote.setStyle(BannerStyles.GUIDE_TEXT + BannerStyles.GUIDE_BOX);
        spatialStatsSubsetNote.setVisible(false);
        spatialStatsSubsetNote.setManaged(false);

        VBox box = new VBox(5, generatePlotsCheck, pagaCheck, spatialStatsSubsetNote,
                spatialAnalysisCheck,
                smoothingRow, pcaPrecursorCheck, batchCorrectionCheck, batchKeyRow,
                harmonyVersionRow, harmonyVersionWarning,
                createValidationPane(), areasPane, spatialStatsPane);
        // The class picker is built before this section, so its listener could not
        // reach these controls yet; settle the gate now that they exist.
        refreshSpatialStatsAvailability();
        return box;
    }

    /**
     * The two optional checks of a run: stability across seeds and agreement with
     * the classifications the cells already carry. Both off by default.
     */
    private TitledPane createValidationPane() {
        stabilityCheck = new CheckBox("Stability across seeds (re-runs the clustering)");
        stabilityCheck.setSelected(false);
        stabilityCheck.setTooltip(Tooltips.of(
                "Run the same clustering again with other random seeds and report how\n"
                + "much the clusters move: the adjusted Rand index between every pair of\n"
                + "runs, and per cluster how many re-run clusters it takes to hold 95% of\n"
                + "its cells (Pixie's consistency score, Liu et al. 2023).\n\n"
                + "A cluster that falls apart when only the seed changes was never a\n"
                + "real population.\n\n"
                + "COST: the clustering step runs (repeats + 1) times. The embedding and\n"
                + "the statistics are not repeated.\n\n"
                + "Only for Leiden, KMeans, MiniBatch KMeans and GMM: HDBSCAN and\n"
                + "Agglomerative give the same clusters for the same data whatever the\n"
                + "seed, and BANKSY is not supported."));
        stabilityRepeatsSpinner = new Spinner<>(2, 20, 5);
        stabilityRepeatsSpinner.setEditable(true);
        SpinnerUtils.commitOnFocusLoss(stabilityRepeatsSpinner);
        stabilityRepeatsSpinner.setPrefWidth(70);
        stabilityRepeatsSpinner.setTooltip(Tooltips.of(
                "How many extra runs, each with another seed. Pixie used 5."));
        stabilityRepeatsSpinner.disableProperty().bind(
                stabilityCheck.selectedProperty().not().or(stabilityCheck.disableProperty()));
        Runnable refreshStabilityGate = () -> {
            ClusteringConfig.Algorithm a = effectiveAlgorithm();
            boolean usable = a != null && ClusteringConfig.isSeedStabilityApplicable(a);
            stabilityCheck.setDisable(!usable);
            if (!usable) stabilityCheck.setSelected(false);
        };
        algorithmCombo.valueProperty().addListener((o, ov, nv) -> refreshStabilityGate.run());
        refreshStabilityGate.run();
        stabilityCheck.selectedProperty().addListener((o, ov, nv) -> {
            refreshRunCostLabel();
            updatePreflight();
        });
        stabilityRepeatsSpinner.valueProperty().addListener((o, ov, nv) -> {
            refreshRunCostLabel();
            updatePreflight();
        });
        FlowPane stabilityRow = UiLabels.flowRow(8, UiLabels.whole(stabilityCheck),
                tipLabel("Extra runs:", stabilityRepeatsSpinner), stabilityRepeatsSpinner);

        compareClassesCheck = UiLabels.wrapped(new CheckBox(
                "Agreement with the classifications the cells already have"));
        compareClassesCheck.setSelected(false);
        compareClassesCheck.setTooltip(Tooltips.of(
                "Compare the new clusters with the classes the cells carry BEFORE this\n"
                + "run -- a prior phenotyping, a manual annotation, ground truth. Reports\n"
                + "the adjusted Rand index and normalized mutual information, a cluster x\n"
                + "class table, and Cohen's kappa after matching each cluster to at most\n"
                + "one class. Cells with no class are left out and counted.\n\n"
                + "If the cells still carry a previous run's 'Cluster N' classes, this\n"
                + "compares the two runs."));
        if (mode == RunMode.ANALYZE_EXISTING) {
            compareClassesCheck.setDisable(true);
            compareClassesCheck.setTooltip(Tooltips.of(
                    "Not available when analyzing existing classifications: the\n"
                    + "classes ARE the labels here, so they would agree perfectly."));
        }

        compareResolutionsCheck = UiLabels.whole(new CheckBox("Compare Leiden resolutions:"));
        compareResolutionsCheck.setSelected(false);
        compareResolutionsCheck.setTooltip(Tooltips.of(
                "Also partition this run's neighbor graph with Leiden at each listed\n"
                + "resolution, and show per resolution how many clusters it gives, the\n"
                + "smallest one, and how much the partition changes from one resolution\n"
                + "to the next (adjusted Rand index). The graph is built once.\n\n"
                + "COST: one more Leiden pass per resolution; nothing else is repeated.\n\n"
                + "Leiden only."));
        compareResolutionsField = new TextField(DEFAULT_COMPARE_RESOLUTIONS);
        compareResolutionsField.setPrefColumnCount(22);
        Tooltip resolutionsTip = Tooltips.of(
                "Resolutions separated by ';' or spaces, with '.' for decimals, at most "
                + ClusteringConfig.MAX_COMPARE_RESOLUTIONS + ". The run's own resolution\n"
                + "is computed anyway; list it to see it in the table.");
        compareResolutionsField.setTooltip(resolutionsTip);
        compareResolutionsField.disableProperty().bind(compareResolutionsCheck.selectedProperty()
                .not().or(compareResolutionsCheck.disableProperty()));
        Runnable refreshResolutionsGate = () -> {
            boolean leiden = effectiveAlgorithm() == Algorithm.LEIDEN;
            compareResolutionsCheck.setDisable(!leiden);
            if (!leiden) compareResolutionsCheck.setSelected(false);
        };
        algorithmCombo.valueProperty().addListener((o, ov, nv) -> refreshResolutionsGate.run());
        refreshResolutionsGate.run();
        compareResolutionsCheck.selectedProperty().addListener((o, ov, nv) -> refreshRunCostLabel());
        compareResolutionsField.textProperty().addListener((o, ov, nv) -> {
            String problem = null;
            try {
                ClusteringConfig.parseResolutions(nv);
            } catch (IllegalArgumentException ex) {
                problem = ex.getMessage();
            }
            compareResolutionsField.setStyle(problem == null ? "" : "-fx-border-color: #d9534f;");
            compareResolutionsField.setTooltip(problem == null ? resolutionsTip : Tooltips.of(problem));
            refreshRunCostLabel();
        });
        FlowPane resolutionsRow = UiLabels.flowRow(8, compareResolutionsCheck, compareResolutionsField);

        VBox body = new VBox(5, stabilityRow, compareClassesCheck, resolutionsRow);
        TitledPane pane = new TitledPane("Validation", body);
        pane.setCollapsible(true);
        pane.setExpanded(false);
        return pane;
    }

    /**
     * "Independent areas" as its own titled section: which cells may share a
     * spatial graph at all.
     * <p>
     * Starts EXPANDED when the auto-detect found something to split on -- a
     * dearrayed TMA -- because that is the case where the default silently
     * changes the result, and a collapsed pane would hide that it did.
     */
    private TitledPane createIndependentAreasPane() {
        areasSection = new IndependentAreasSection(qupath);
        areasSection.applyAutoDetectedDefault();
        areasSection.setHeadingVisible(false);   // the pane's title already says it

        TitledPane pane = new TitledPane("Independent areas", areasSection);
        pane.setCollapsible(true);
        pane.setExpanded(areasSection.hasSubImageLevels());
        pane.setTooltip(Tooltips.of(
                "Split cells into physically separate areas -- one per TMA core, per "
                + "tissue section, or per annotation of a chosen class. No spatial "
                + "graph is ever built across two areas."));
        return pane;
    }

    /**
     * v1 spatial-statistics surface. Builds the graph constructor sub-group
     * (kNN / Radius / Delaunay) plus the per-statistic checkboxes for
     * Ripley K/L, Geary's C, co-occurrence pairwise + one-vs-rest, and the
     * adaptive-permutation label. All controls default from
     * {@link QpcatPreferences} so the dialog round-trips with the prefs UI.
     */
    private TitledPane createSpatialStatsPane() {
        spatialGraphTypeCombo = new ComboBox<>();
        spatialGraphTypeCombo.getItems().addAll("kNN", "Radius", "Delaunay");
        String pref = QpcatPreferences.getSpatialGraphType();
        spatialGraphTypeCombo.setValue(
                "radius".equals(pref) ? "Radius"
                : "delaunay".equals(pref) ? "Delaunay" : "kNN");
        spatialGraphTypeCombo.setTooltip(Tooltips.of(
                "Type of spatial neighbor graph. kNN connects each cell to "
                + "its k closest neighbors;\nRadius connects all cells within "
                + "a fixed distance; Delaunay uses the Delaunay triangulation.\n"
                + "Default: kNN. These graph settings drive spatial smoothing "
                + "and the statistics\nin this section. BANKSY clustering "
                + "uses its own neighbor model and is unaffected."));
        spatialGraphTypeCombo.setAccessibleText(
                "Spatial neighbor graph type: kNN, Radius, or Delaunay");

        spatialGraphKSpinner = new Spinner<>(2, 200,
                QpcatPreferences.getSpatialGraphK());
        spatialGraphKSpinner.setEditable(true);
        SpinnerUtils.commitOnFocusLoss(spatialGraphKSpinner);
        spatialGraphKSpinner.setPrefWidth(80);
        spatialGraphKSpinner.setTooltip(Tooltips.of(
                "Number of nearest neighbors per cell (kNN graph only).\n"
                + "Range: 2-200. Default: 15. Higher values produce smoother\n"
                + "spatial structure but blur small features."));
        spatialGraphKSpinner.setAccessibleText(
                "Number of nearest neighbors k for kNN graph");

        // -1 stays the stored "auto": the analysis reads any radius below 0 as auto.
        spatialGraphRadiusSpinner = new SentinelSpinner("Auto", -1.0, v -> v < 0,
                0.1, 1.0e6, 50.0, 5.0, 90, QpcatPreferences.getSpatialGraphRadius());
        spatialGraphRadiusSpinner.spinner().setTooltip(Tooltips.of(
                "Maximum distance for two cells to be neighbors (Radius graph only).\n"
                + "In microns when every image in the run has a pixel size, otherwise\n"
                + "in pixels. Tick Auto to derive it (median nearest-neighbor\n"
                + "distance x 5)."));
        spatialGraphRadiusSpinner.spinner().setAccessibleText(
                "Maximum neighbor distance for Radius graph, in microns");
        spatialGraphRadiusSpinner.checkBox().setTooltip(Tooltips.of(
                "Auto: median nearest-neighbor distance x 5."));
        spatialGraphRadiusSpinner.checkBox().setAccessibleText(
                "Derive the Radius graph distance automatically");

        // -1 stays the stored "no pruning": a max edge of 0 or less prunes nothing.
        spatialGraphDelaunayMaxEdgeSpinner = new SentinelSpinner("No limit", -1.0, v -> v <= 0,
                0.1, 1.0e6, 100.0, 5.0, 90, QpcatPreferences.getSpatialGraphDelaunayMaxEdge());
        spatialGraphDelaunayMaxEdgeSpinner.spinner().setTooltip(Tooltips.of(
                "Maximum allowed edge length after Delaunay triangulation;\n"
                + "longer edges are pruned (Delaunay graph only). Tick No limit\n"
                + "to skip pruning. Useful for tissues with large gaps."));
        spatialGraphDelaunayMaxEdgeSpinner.spinner().setAccessibleText(
                "Maximum Delaunay edge length in pixels");
        spatialGraphDelaunayMaxEdgeSpinner.checkBox().setTooltip(Tooltips.of(
                "No limit: keep every Delaunay edge, however long."));
        spatialGraphDelaunayMaxEdgeSpinner.checkBox().setAccessibleText(
                "Keep every Delaunay edge");

        // Gate enable/disable on selected graph type so users see what each
        // type uses without losing the values when switching back.
        Runnable updateSpinnerEnablement = () -> {
            String t = spatialGraphTypeCombo.getValue();
            spatialGraphKSpinner.setDisable(!"kNN".equals(t));
            spatialGraphRadiusSpinner.node().setDisable(!"Radius".equals(t));
            spatialGraphDelaunayMaxEdgeSpinner.node().setDisable(!"Delaunay".equals(t));
        };
        spatialGraphTypeCombo.valueProperty().addListener((obs, oldV, newV) ->
                updateSpinnerEnablement.run());
        updateSpinnerEnablement.run();

        HBox typeRow = new HBox(8,
                tipLabel("Type:", spatialGraphTypeCombo), spatialGraphTypeCombo);
        typeRow.setAlignment(Pos.CENTER_LEFT);
        HBox kRow = new HBox(8,
                tipLabel("k:", spatialGraphKSpinner), spatialGraphKSpinner);
        kRow.setAlignment(Pos.CENTER_LEFT);
        HBox radiusRow = new HBox(8,
                tipLabel("Radius (um):", spatialGraphRadiusSpinner.spinner()),
                spatialGraphRadiusSpinner.node());
        radiusRow.setAlignment(Pos.CENTER_LEFT);
        delaunayMaxEdgePxRow = new HBox(8,
                tipLabel("Delaunay max edge (px):", spatialGraphDelaunayMaxEdgeSpinner.spinner()),
                spatialGraphDelaunayMaxEdgeSpinner.node());
        delaunayMaxEdgePxRow.setAlignment(Pos.CENTER_LEFT);

        VBox graphBox = new VBox(4,
                new Label("Graph constructor:"),
                typeRow, kRow, radiusRow, delaunayMaxEdgePxRow);
        graphBox.setPadding(new Insets(2, 0, 6, 0));

        // ---- Statistic checkboxes ----
        // Named for what the shipped environment produces. squidpy is pinned at
        // >= 1.6.6, which dropped mode='K', so a label promising K describes a
        // chart no user of this build will see.
        enableRipleyCheck = new CheckBox("Ripley L (point-pattern)");
        enableRipleyCheck.setTooltip(Tooltips.of(
                "Compute Ripley's L function per cluster against a Poisson null.\n"
                + "Under complete spatial randomness L(r) = r, the dashed diagonal.\n"
                + "Curves above it mean spatial clustering; below, inhibition."));
        enableRipleyCheck.setAccessibleText(
                "Enable Ripley L point-pattern statistics");

        enableGearyCheck = new CheckBox("Geary's C (local autocorrelation)");
        enableGearyCheck.setTooltip(Tooltips.of(
                "Compute Geary's C per marker as a local-pattern alternative to\n"
                + "Moran's I. Values near 0 indicate spatial clustering;\n"
                + "values near 2 indicate dispersion."));
        enableGearyCheck.setAccessibleText(
                "Enable Geary's C local spatial autocorrelation");

        enableCoOccPairwiseCheck = new CheckBox("Co-occurrence -- pairwise");
        enableCoOccPairwiseCheck.setTooltip(Tooltips.of(
                "For each pair of clusters, compute the ratio of observed vs\n"
                + "expected co-occurrence at multiple radii. Surfaces cluster pairs\n"
                + "that systematically appear together or avoid each other."));
        enableCoOccPairwiseCheck.setAccessibleText(
                "Enable pairwise co-occurrence at multiple radii");

        enableCoOccOneVsRestCheck = new CheckBox("Co-occurrence -- one vs rest");
        enableCoOccOneVsRestCheck.setTooltip(Tooltips.of(
                "For each cluster, compute its co-occurrence against all other\n"
                + "clusters combined. Faster than pairwise and useful when you only\n"
                + "want to flag one cluster's spatial behavior."));
        enableCoOccOneVsRestCheck.setAccessibleText(
                "Enable one-vs-rest co-occurrence");
        for (CheckBox stat : List.of(enableRipleyCheck, enableGearyCheck,
                enableCoOccPairwiseCheck, enableCoOccOneVsRestCheck)) {
            stat.selectedProperty().addListener((o, ov, nv) -> refreshRunCostLabel());
        }

        // The pairwise co-occurrence FIGURE has to be drawn at one radius: the
        // bins are cumulative discs, so averaging them is dominated by the large
        // radii where the ratio has already decayed toward 1.0. The table and the
        // CSV are unaffected -- they keep every bin.
        // -1 is the stored "auto" (as before); the analysis reads 0 or less as auto.
        coOccMatrixRadiusSpinner = new SentinelSpinner("Auto", -1.0, v -> v <= 0,
                0.1, 100000.0, 50.0, 5.0, 90, -1.0);
        coOccMatrixRadiusSpinner.spinner().setTooltip(Tooltips.of(
                "Radius the pairwise co-occurrence MATRIX is drawn at, in microns\n"
                + "(pixels only if an image in the run has no pixel size).\n\n"
                + "Auto: about five median nearest-neighbor distances, which keeps\n"
                + "the figure in the short-range part of the profile where the statistic\n"
                + "discriminates. The figure title always states the radius it used.\n\n"
                + "Affects the matrix figure only. The Co-occurrence tables, the CSV and\n"
                + "the curves figure keep every radius bin."));
        coOccMatrixRadiusSpinner.checkBox().setTooltip(Tooltips.of(
                "Auto: about five median nearest-neighbor distances."));
        coOccMatrixRadiusSpinner.node().disableProperty().bind(
                enableCoOccPairwiseCheck.selectedProperty().not());
        HBox matrixRadiusRow = new HBox(8,
                new Label("Matrix radius (um):"), coOccMatrixRadiusSpinner.node());
        matrixRadiusRow.setAlignment(Pos.CENTER_LEFT);

        VBox statsBox = new VBox(4,
                new Label("Statistics:"),
                enableRipleyCheck, enableGearyCheck,
                enableCoOccPairwiseCheck, enableCoOccOneVsRestCheck,
                matrixRadiusRow);

        // ---- Adaptive-permutation indicator ----
        permutationLabel = new Label(formatPermutationsLabel(-1));
        permutationLabel.setWrapText(true);
        WrapHeight.bind(permutationLabel);
        permutationLabel.setTooltip(Tooltips.of(
                "Number of random permutations for neighborhood enrichment, Moran's I\n"
                + "and Geary's C.\n"
                + "Higher = more accurate p-values, slower. Adaptive default\n"
                + "uses 1000 for projects under 50,000 cells, 100 for 50k-500k,\n"
                + "and 50 above. Override via Preferences > QP-CAT: Run Clustering."));
        permutationLabel.setAccessibleText(
                "Permutation count for spatial statistics significance testing");

        // BANKSY independence note (muted, ASCII only). No manual newline --
        // wrapText handles soft wrap at the dialog width.
        Label banksyNote = new Label(
                "Note: to run BANKSY, choose 'BANKSY (spatially-aware)' in the "
                + "Algorithm dropdown above. BANKSY uses its own spatial neighbor "
                + "model, so these graph controls (which drive spatial smoothing and "
                + "the statistics above) do not affect it.");
        banksyNote.setStyle("-fx-text-fill: derive(-fx-text-base-color, 25%);");
        banksyNote.setWrapText(true);
        WrapHeight.bind(banksyNote);

        // ---- Viewer overlay + measurements block ----
        VBox overlayBlock = createViewerOverlayBlock();

        VBox content = new VBox(6, graphBox, statsBox,
                permutationLabel, banksyNote, overlayBlock);

        TitledPane pane = new TitledPane("Spatial statistics", content);
        pane.setExpanded(false);
        pane.setCollapsible(true);
        return pane;
    }

    /**
     * Viewer-overlay block: the controls below the BANKSY note in the
     * Spatial Statistics TitledPane.
     */
    private VBox createViewerOverlayBlock() {
        pushConnectionsCheck = new CheckBox("Push graph edges to viewer");
        pushConnectionsCheck.setSelected(
                QpcatPreferences.isSpatialPushConnectionsToViewer());
        pushConnectionsCheck.setTooltip(Tooltips.of(
                "Push the spatial graph edges to QuPath's viewer overlay so "
                + "you can see the connections you are computing statistics on. "
                + "Use View -> Show object connections to toggle the overlay "
                + "on or off after pushing. Default: on."));
        pushConnectionsCheck.setAccessibleText(
                "Push spatial graph edges to viewer overlay");

        connectionsPromptThresholdSpinner = new Spinner<>(1, 100_000_000,
                QpcatPreferences.getSpatialConnectionsPromptThreshold(),
                10_000);
        connectionsPromptThresholdSpinner.setEditable(true);
        SpinnerUtils.commitOnFocusLoss(connectionsPromptThresholdSpinner);
        connectionsPromptThresholdSpinner.setPrefWidth(110);
        connectionsPromptThresholdSpinner.setTooltip(Tooltips.of(
                "Above this edge count, QP-CAT asks for confirmation before "
                + "pushing to the viewer. Large graphs (kNN with high k, "
                + "dense Delaunay) can slow viewer pan and zoom. Default: "
                + "250000 edges."));
        connectionsPromptThresholdSpinner.setAccessibleText(
                "Prompt threshold in edge count for the viewer push");

        HBox promptThresholdRow = new HBox(8,
                tipLabel("Prompt above:", connectionsPromptThresholdSpinner),
                connectionsPromptThresholdSpinner,
                new Label("edges"));
        promptThresholdRow.setAlignment(Pos.CENTER_LEFT);

        // Decide-once micron spinner (mirrors the pixel spinner in graphBox).
        // -1 stays the stored "no pruning": a max edge of 0 or less prunes nothing.
        spatialGraphDelaunayMaxEdgeUmSpinner = new SentinelSpinner("No limit", -1.0, v -> v <= 0,
                0.1, 1.0e6, 50.0, 1.0, 90, QpcatPreferences.getSpatialDelaunayMaxEdgeUm());
        spatialGraphDelaunayMaxEdgeUmSpinner.spinner().setTooltip(Tooltips.of(
                "Maximum allowed edge length after Delaunay triangulation, "
                + "in microns; longer edges are pruned. Useful for tissues "
                + "with large gaps. Tick No limit to skip pruning. Shown when "
                + "the current image has a pixel-size calibration."));
        spatialGraphDelaunayMaxEdgeUmSpinner.spinner().setAccessibleText(
                "Maximum Delaunay edge length in microns");
        spatialGraphDelaunayMaxEdgeUmSpinner.checkBox().setTooltip(Tooltips.of(
                "No limit: keep every Delaunay edge, however long."));
        spatialGraphDelaunayMaxEdgeUmSpinner.checkBox().setAccessibleText(
                "Keep every Delaunay edge");
        delaunayMaxEdgeUmRow = new HBox(8,
                tipLabel("Delaunay max edge (um):",
                        spatialGraphDelaunayMaxEdgeUmSpinner.spinner()),
                spatialGraphDelaunayMaxEdgeUmSpinner.node());
        delaunayMaxEdgeUmRow.setAlignment(Pos.CENTER_LEFT);

        // Decide-once visibility swap (pixel vs micron) based on current
        // image's pixel calibration. Both rows are also enable-gated on
        // graph type = Delaunay below.
        boolean hasMicrons = currentImageHasMicronCalibration();
        delaunayMaxEdgeUmRow.setVisible(hasMicrons);
        delaunayMaxEdgeUmRow.setManaged(hasMicrons);
        delaunayMaxEdgePxRow.setVisible(!hasMicrons);
        delaunayMaxEdgePxRow.setManaged(!hasMicrons);

        writeNodeMeasurementsCheck = new CheckBox("Write per-cell node measurements");
        writeNodeMeasurementsCheck.setSelected(
                QpcatPreferences.isSpatialWriteNodeMeasurements());
        writeNodeMeasurementsCheck.setTooltip(Tooltips.of(
                "After building the graph, write per-cell columns to the "
                + "measurement table: QPCAT spatial: Num neighbors, Mean / "
                + "Median / Max / Min distance. With Delaunay, also writes "
                + "Mean / Max triangle area. Default: on (matches the legacy "
                + "Delaunay clustering tool)."));
        writeNodeMeasurementsCheck.setAccessibleText(
                "Write per-cell graph measurements to the measurement table");

        writeComponentMeasurementsCheck = new CheckBox("Write component cluster measurements");
        writeComponentMeasurementsCheck.setSelected(
                QpcatPreferences.isSpatialWriteComponentMeasurements());
        writeComponentMeasurementsCheck.setTooltip(Tooltips.of(
                "For each graph-connected component (cells reachable from "
                + "each other through edges), write QPCAT component: size and "
                + "QPCAT component: mean: <X> for each existing measurement. "
                + "NOTE: graph components are NOT the same as QP-CAT's Leiden "
                + "clusters; see documentation/spatial-neighborhoods.md. Default: off."));
        writeComponentMeasurementsCheck.setAccessibleText(
                "Write connected-component measurements to the measurement table");

        limitEdgesBySameClassCheck = new CheckBox("Limit edges to same class (post-hoc filter)");
        limitEdgesBySameClassCheck.setSelected(
                QpcatPreferences.isSpatialLimitEdgesBySameClass());
        limitEdgesBySameClassCheck.setTooltip(Tooltips.of(
                "After phenotyping, hide edges that connect cells of "
                + "different classes. This is a post-hoc filter applied to "
                + "the existing graph; toggling rebuilds the displayed "
                + "connections in seconds and does not re-run clustering. "
                + "Useful because the graph is normally built before cells "
                + "are classified. Default: off."));
        limitEdgesBySameClassCheck.setAccessibleText(
                "Limit graph edges to same-class neighbors, post-hoc filter");

        pushNowButton = new Button("Push to viewer now");
        pushNowButton.setTooltip(Tooltips.of(
                "Rebuild the viewer overlay from the most recent "
                + "spatial-stats result without re-running clustering. Use "
                + "this when you opened a project that pre-dates this "
                + "feature, or after toggling 'Limit edges to same class'."));
        pushNowButton.setAccessibleText(
                "Push connections to viewer using the most recent spatial-stats result");
        // Enable when a saved result with a spatial-stats bundle exists.
        boolean canPushNow = hasSavedSpatialStatsResult();
        pushNowButton.setDisable(!canPushNow);
        if (!canPushNow) {
            pushNowButton.setTooltip(Tooltips.of(
                    "No saved spatial-stats result on this image yet -- "
                    + "run clustering with Push graph edges to viewer ticked first."));
        }
        pushNowButton.setOnAction(e -> runPushToViewerNow());

        Label overlayNote = new Label(
                "See View -> Show object connections to toggle the overlay.");
        overlayNote.setStyle("-fx-text-fill: derive(-fx-text-base-color, 25%);");
        overlayNote.setWrapText(true);
        WrapHeight.bind(overlayNote);

        // ---- Listeners ----
        pushConnectionsCheck.selectedProperty().addListener((obs, oldV, newV) ->
                connectionsPromptThresholdSpinner.setDisable(!newV));
        connectionsPromptThresholdSpinner.setDisable(!pushConnectionsCheck.isSelected());

        // Same-class filter listener: drive
        // SpatialConnectionsScripts.applySameClassFilter on the current
        // ImageData. Dispatched on a background thread; the script fires
        // the hierarchy event itself.
        limitEdgesBySameClassCheck.selectedProperty().addListener((obs, oldV, newV) ->
                runSameClassFilterToggle(newV));

        // Delaunay max-edge spinners gate on graph type. Update both rows;
        // only the visible one is interactive at any time.
        Runnable updateDelaunayEnable = () -> {
            boolean isDelaunay = "Delaunay".equals(spatialGraphTypeCombo.getValue());
            spatialGraphDelaunayMaxEdgeUmSpinner.node().setDisable(!isDelaunay);
            // The pixel spinner enablement is already maintained by the
            // existing updateSpinnerEnablement runnable in
            // createSpatialStatsPane(); we redundantly set it here for
            // safety.
            spatialGraphDelaunayMaxEdgeSpinner.node().setDisable(!isDelaunay);
        };
        spatialGraphTypeCombo.valueProperty().addListener((obs, oldV, newV) ->
                updateDelaunayEnable.run());
        updateDelaunayEnable.run();

        Separator sep = new Separator();
        VBox box = new VBox(6,
                sep,
                pushConnectionsCheck,
                promptThresholdRow,
                delaunayMaxEdgeUmRow,
                new Label("Measurements:"),
                writeNodeMeasurementsCheck,
                writeComponentMeasurementsCheck,
                limitEdgesBySameClassCheck,
                pushNowButton,
                overlayNote);
        box.setPadding(new Insets(8, 0, 4, 0));
        return box;
    }

    private boolean currentImageHasMicronCalibration() {
        try {
            ImageData<BufferedImage> imageData = qupath.getImageData();
            if (imageData == null || imageData.getServer() == null) return false;
            var cal = imageData.getServer().getPixelCalibration();
            return cal != null && cal.hasPixelSizeMicrons();
        } catch (Exception e) {
            logger.debug("Pixel calibration probe failed: {}", e.getMessage());
            return false;
        }
    }

    private boolean hasSavedSpatialStatsResult() {
        try {
            Project<BufferedImage> project = qupath.getProject();
            if (project == null) return false;
            for (String name : ClusteringResultManager.listResults(project)) {
                try {
                    var saved = ClusteringResultManager.loadSavedResult(project, name);
                    if (saved != null && saved.hasSpatialStats()) {
                        return true;
                    }
                } catch (Exception ignored) {
                    // best-effort scan
                }
            }
        } catch (Exception e) {
            logger.debug("Saved-result probe failed: {}", e.getMessage());
        }
        return false;
    }

    private void runPushToViewerNow() {
        ImageData<BufferedImage> imageData = qupath.getImageData();
        if (imageData == null) {
            Dialogs.showWarningNotification("QPCAT", "No image is open.");
            return;
        }
        Project<BufferedImage> project = qupath.getProject();
        if (project == null) {
            Dialogs.showWarningNotification("QPCAT",
                    "A project must be open to push saved spatial connections.");
            return;
        }
        // F8: collect every saved spatial-stats result name (not just the
        // first). If there is exactly one, use it; if there are several,
        // open a ChoiceDialog so the user picks explicitly. The previous
        // implementation silently picked the first.
        List<String> candidates = new ArrayList<>();
        try {
            for (String name : ClusteringResultManager.listResults(project)) {
                try {
                    var saved = ClusteringResultManager.loadSavedResult(project, name);
                    if (saved != null && saved.hasSpatialStats()) {
                        candidates.add(name);
                    }
                } catch (Exception ignored) {
                    // best-effort scan: skip unreadable entries
                }
            }
        } catch (Exception e) {
            UserErrors.notify(logger, "QPCAT",
                    "Failed to scan saved results: " + e.getMessage());
            return;
        }
        if (candidates.isEmpty()) {
            Dialogs.showWarningNotification("QPCAT",
                    "No saved spatial-stats result on this image yet -- "
                    + "run clustering with Push graph edges to viewer ticked first.");
            return;
        }
        final String resultName;
        if (candidates.size() == 1) {
            resultName = candidates.get(0);
        } else {
            String picked = Dialogs.showChoiceDialog(
                    "QP-CAT - choose saved result",
                    "Multiple saved spatial-stats results found. Choose which graph"
                            + " to push to the viewer:",
                    candidates,
                    candidates.get(0));
            if (picked == null || picked.isBlank()) {
                // User canceled the picker.
                return;
            }
            resultName = picked;
        }
        Thread t = new Thread(() -> {
            try {
                SpatialConnectionsScripts.PushResult outcome =
                        SpatialConnectionsScripts.pushConnectionsToViewer(
                                imageData, resultName);
                Platform.runLater(() -> {
                    if (outcome.isLegacyBundle()) {
                        // The saved bundle predates the edge COO write.
                        Dialogs.showWarningNotification("QPCAT",
                                "This saved result predates v0.3 and contains no"
                                        + " edge data. Re-run clustering once on v0.3"
                                        + " to populate the overlay.");
                    } else {
                        Dialogs.showInfoNotification("QPCAT",
                                "Pushed graph from '" + resultName + "' to viewer ("
                                        + outcome.getNEdges() + " edges).");
                    }
                });
            } catch (Exception e) {
                logger.error("Push-to-viewer-now failed", e);
                Platform.runLater(() ->
                        UserErrors.notify(logger, "QPCAT",
                                "Push-to-viewer-now failed: " + e.getMessage()));
            }
        }, "qpcat-push-connections");
        t.setDaemon(true);
        t.start();
    }

    private void runSameClassFilterToggle(boolean enabled) {
        ImageData<BufferedImage> imageData = qupath.getImageData();
        if (imageData == null) return;
        QpcatPreferences.setSpatialLimitEdgesBySameClass(enabled);
        Thread t = new Thread(() -> {
            try {
                SpatialConnectionsScripts.FilterResult outcome =
                        SpatialConnectionsScripts.applySameClassFilter(
                                imageData, enabled);
                // F9: surface the edge-count change as a transient
                // notification. Skip the toast on no-op toggles (no
                // attached connections, no stashed source) since the
                // user did not actually change anything visible.
                if (outcome.wasNoOp()) {
                    return;
                }
                Platform.runLater(() -> {
                    int before = outcome.getNEdgesBefore();
                    int after = outcome.getNEdgesAfter();
                    String message;
                    if (outcome.isEnabled() && after == 0) {
                        // F4 secondary: filter dropped every edge -- usually
                        // because the cells have no PathClass assigned.
                        message = "Same-class filter applied: 0 edges remain"
                                + " (cells may be un-classified).";
                    } else {
                        message = "Same-class filter "
                                + (outcome.isEnabled() ? "applied" : "removed")
                                + ": " + before + " edges -> " + after + " edges.";
                    }
                    Dialogs.showInfoNotification("QPCAT", message);
                });
            } catch (Exception e) {
                logger.warn("Same-class filter toggle failed: {}", e.getMessage());
            }
        }, "qpcat-same-class-filter");
        t.setDaemon(true);
        t.start();
    }

    /** Below this a chosen permutation count is flagged, as spatial_stats.FEW_PERMUTATIONS. */
    static final int FEW_PERMUTATIONS = 100;

    /**
     * Render the permutation label using the adaptive default. Pass -1
     * for cell count when no clustering scope is selected yet.
     */
    private String formatPermutationsLabel(int nCellsHint) {
        int override = QpcatPreferences.getSpatialPermutations();
        if (override > 0) {
            String text = "Permutations: " + override + " (manual override; "
                    + "edit in Preferences > QP-CAT: Run Clustering)";
            if (override < FEW_PERMUTATIONS) {
                double floor = 1.0 / (override + 1);
                text += String.format(floor >= 0.05
                        ? ". Too few: no p-value can fall below %.3f, so none can reach 0.05; "
                                + "use at least %d."
                        : ". Few: p-values cannot fall below %.3f; use at least %d for "
                                + "results you report.", floor, FEW_PERMUTATIONS);
            }
            return text;
        }
        if (nCellsHint <= 0) {
            return "Permutations: auto (1000 for <= 50k cells, 100 for 50k-500k, 50 above)";
        }
        int perms = nCellsHint <= 50_000 ? 1000
                : nCellsHint <= 500_000 ? 100 : 50;
        return "Permutations: " + perms + " (auto from " + nCellsHint + " cells; "
                + "override in Preferences)";
    }

    private VBox createStatusSection() {
        statusLabel = new Label("Ready");
        progressBar = new ProgressBar(0);
        progressBar.setVisible(false);
        HBox.setHgrow(progressBar, Priority.ALWAYS);
        progressBar.setMaxWidth(Double.MAX_VALUE);

        // Cancel aborts the in-flight run. Because results are only written to
        // objects AFTER the Python task returns, canceling leaves the project
        // untouched -- no partial measurements.
        cancelButton = new Button("Cancel");
        cancelButton.setVisible(false);
        cancelButton.setManaged(false);
        cancelButton.setTooltip(Tooltips.of(
                "Stop the running clustering / spatial analysis.\n"
                + "No measurements are written if you cancel."));
        cancelButton.setOnAction(e -> {
            ClusteringWorkflow wf = activeWorkflow;
            if (wf != null) {
                cancelButton.setDisable(true);
                statusLabel.setText("Canceling...");
                wf.requestCancel();
            }
        });

        HBox progressRow = new HBox(8, progressBar, cancelButton);
        progressRow.setAlignment(Pos.CENTER_LEFT);

        // Reproducibility note: make it explicit that a run is saved + repeatable,
        // with a direct link to the How-To chapter that explains the routes.
        Label reproNote = new Label(
                "Every run is auto-saved. After it finishes, use \"Open results folder\" "
                + "in the results window for the parameters, plots, and a reproducible "
                + "config (reload via \"Load Config from file...\"). Headless / scripted "
                + "runs use the YAML batch.");
        reproNote.setWrapText(true);
        WrapHeight.bind(reproNote);
        reproNote.setStyle("-fx-text-fill: derive(-fx-text-base-color, 25%); -fx-font-size: 11px;");

        HBox reproLinks = new HBox(12,
                QpcatDocLinks.page("How-To: Reproducing a run",
                        "reproducibility.md", "reproducing-a-run"),
                QpcatDocLinks.page("How-To: Headless YAML batch",
                        "batch.md", "running-one"));
        reproLinks.setAlignment(Pos.CENTER_LEFT);

        phasePane = new PhaseProgressPane();
        phasePane.setVisible(false);
        phasePane.setManaged(false);

        // Pre-flight caution: shown (amber) when the current config matches a
        // known under-clustering pattern. Hidden when there is nothing to flag.
        preflightLabel = new Label();
        preflightLabel.setWrapText(true);
        WrapHeight.bind(preflightLabel);
        preflightLabel.setVisible(false);
        preflightLabel.setManaged(false);
        preflightLabel.setStyle("-fx-text-fill: #7a5c00; -fx-background-color: #fff8e1; "
                + "-fx-padding: 6 8 6 8; -fx-border-color: #e0c060; "
                + "-fx-border-radius: 4; -fx-background-radius: 4;");

        return new VBox(5, preflightLabel, progressRow, phasePane, statusLabel,
                reproNote, reproLinks);
    }

    /**
     * Whether a measurement name looks like an embedding coordinate from an
     * earlier dimensionality-reduction run -- "UMAP1", "UMAP_Demo3",
     * "QPCAT 3D UMAP2", "PCA1", "tSNE2".
     * <p>
     * Name-matched rather than read from provenance, because the columns of a run
     * made before QP-CAT marked its own output carry no marker at all, and those
     * are exactly the results a user re-clusters. A user measurement that happens
     * to end in a digit after "PCA" will match; the consequence is one extra
     * caution, which is the safe direction.
     *
     * @param name a measurement name
     * @return true when the name reads as an embedding coordinate
     */
    static boolean looksLikeEmbeddingColumn(String name) {
        if (name == null || name.isBlank()) {
            return false;
        }
        // No compartment: an embedding column is a flat name, so "Cell: UMAP: Mean"
        // (a marker someone named UMAP) is not one of these.
        if (name.contains(":")) {
            return false;
        }
        // The digits need not follow the family token: a run's custom embedding name
        // sits between them ("UMAP_Demo3", "UMAP3D2"), and those are precisely the
        // columns a user re-clusters.
        return name.trim().matches("(?i).*\\b(umap|pca|t-?sne).*\\d$");
    }

    /**
     * Heuristic pre-flight check, surfaced as an amber caution near the Run
     * button, for configurations that commonly produce too few clusters -- so the user is
     * warned BEFORE a run that is likely to collapse to one giant cluster or a
     * few clusters plus a large noise pile. Config-only (no data needed): driven
     * by the algorithm, feature count + compartment redundancy, background
     * channels, and spatial smoothing.
     */
    private void updatePreflight() {
        if (preflightLabel == null) return;

        List<String> selected = measurementPane != null
                ? measurementPane.getSelected() : new ArrayList<>();
        int n = selected.size();
        java.util.Set<String> markers = new java.util.LinkedHashSet<>();
        List<String> priorEmbeddingCols = new ArrayList<>();
        boolean hasBackground = false;
        for (String s : selected) {
            if (looksLikeEmbeddingColumn(s)) {
                priorEmbeddingCols.add(s);
            }
            String[] parts = s.split(":\\s*");
            // A compartment is the part BEFORE a colon. A name with no colon --
            // "QPCAT 3D UMAP1", "Cell Area" -- has no compartment at all, and
            // reading the whole name as one turned three embedding columns into
            // "0 markers x 3 compartments (UMAP_Demo1, UMAP_Demo2, UMAP_Demo3)".
            if (parts.length >= 2) {
                String marker = parts[1].trim();
                markers.add(marker);
                String ml = marker.toLowerCase(Locale.ROOT);
                if (ml.startsWith("af_") || ml.equals("af") || ml.endsWith("_af")
                        || ml.contains("autofluor") || ml.contains("background")
                        || ml.startsWith("blank") || ml.startsWith("empty")) {
                    hasBackground = true;
                }
            }
        }

        List<String> warns = new ArrayList<>();
        Algorithm algo = algorithmCombo == null ? null : effectiveAlgorithm();
        // Most of what follows is advice about how clusters will FORM. Analyzing
        // current classifications forms none -- the labels are already on the
        // cells -- so those cautions are not merely unhelpful there, they
        // contradict what the dialog says it is doing. The ones that survive are
        // about what the RESULT can be read as, which is still at stake.
        boolean forming = mode != RunMode.ANALYZE_EXISTING;

        if (algo == Algorithm.HDBSCAN && n > 12) {
            warns.add("HDBSCAN clusters the full " + n + "-feature space; density-based "
                    + "clustering degrades in high dimensions and tends to collapse to one giant "
                    + "cluster (or a few clusters plus a large \"Unclassified\" noise pile). "
                    + "Consider Leiden, or compute UMAP first and cluster on the UMAP "
                    + "coordinates.");
        } else if ((algo == Algorithm.KMEANS || algo == Algorithm.GMM
                || algo == Algorithm.AGGLOMERATIVE || algo == Algorithm.MINIBATCHKMEANS) && n > 40) {
            warns.add(algo.getDisplayName() + " uses Euclidean distance on " + n + " features; "
                    + "distances concentrate in high dimensions, weakening the clusters. Leiden "
                    + "(graph-based) is more robust for large panels.");
        }

        // Only the markers taken in MORE THAN ONE compartment are redundant. The
        // old test was "more features than distinct markers", which is true the
        // moment any measurement without a colon is selected -- so a panel of
        // nuclear Ki67 and cytoplasmic CD45, which shares no marker at all, was
        // told it had a redundant cross-product.
        List<String> doubledMarkers = markersInSeveralCompartments(selected);
        if (forming && !doubledMarkers.isEmpty()) {
            String shown = doubledMarkers.size() <= 4
                    ? String.join(", ", doubledMarkers)
                    : String.join(", ", doubledMarkers.subList(0, 4)) + ", ...";
            warns.add(doubledMarkers.size() + " of the " + markers.size()
                    + " markers are selected in more than one compartment (" + shown
                    + "). A marker's compartments are highly correlated, so those add "
                    + "dimensions without adding information -- one compartment is usually "
                    + "cleaner. Markers taken in a single compartment are not affected.");
        }

        if (hasBackground) {
            warns.add("Selection includes likely background / autofluorescence channels "
                    + "(e.g. AF_*); these add noise -- consider removing them.");
        }

        // Clustering ON a previous run's embedding is a deliberate, useful
        // workflow -- it is what the HDBSCAN caution above recommends -- but it
        // changes what the result can tell you, and until the columns carried
        // the QPCAT marker nothing on screen said it was happening.
        if (!priorEmbeddingCols.isEmpty()) {
            EmbeddingMethod emb = embeddingCombo == null ? null : embeddingCombo.getValue();
            String cols = priorEmbeddingCols.size() <= 4
                    ? String.join(", ", priorEmbeddingCols)
                    : String.join(", ", priorEmbeddingCols.subList(0, 4)) + ", ...";
            boolean onlyEmbedding = priorEmbeddingCols.size() == n;
            String whichCols = (onlyEmbedding
                        ? "Every selected measurement is an embedding coordinate"
                        : priorEmbeddingCols.size() + " of the " + n
                                + " selected measurements are embedding coordinates")
                    + " from an earlier run (" + cols + "). ";
            warns.add(whichCols + (forming
                    ? "Clustering on them is a valid two-step route -- the point of it -- "
                      + "but the heatmap and marker rankings then describe the embedding "
                      + "axes, not your markers, so the clusters cannot be read as marker "
                      + "phenotypes. Add the markers you want to interpret by, or use "
                      + "Marker Rankings on a separate run over the markers themselves."
                    : "The heatmap and marker rankings describe whatever you select here, "
                      + "so as it stands they will describe the embedding axes rather than "
                      + "your markers -- which is the opposite of what this mode is usually "
                      + "opened for. Select the markers you want each class characterised "
                      + "by."));
            if (forming && onlyEmbedding && normalizationCombo != null
                    && normalizationCombo.getValue() != Normalization.NONE) {
                warns.add("Normalization is "
                        + normalizationCombo.getValue().getDisplayName()
                        + " and the input is an embedding. Z-scoring (or rescaling) each "
                        + "axis separately stretches the embedding along one axis and "
                        + "squashes it along another, and the geometry is the only thing "
                        + "an embedding carries. Set Normalization to None so the "
                        + "coordinates are clustered as they were drawn.");
            }
            if (onlyEmbedding && algo == Algorithm.HDBSCAN
                    && hdbscanSelectionCombo != null
                    && !HDBSCAN_SELECTION_LEAF.equals(hdbscanSelectionCombo.getValue())) {
                warns.add("HDBSCAN on embedding coordinates with Cluster selection set to "
                        + "excess of mass usually returns ONE cluster holding almost every "
                        + "cell, with very little noise -- even when the lobes are plainly "
                        + "visible in the plot -- because excess of mass prefers their "
                        + "common parent. Set Cluster selection to \"Leaf\" to cut at the "
                        + "lobes instead.");
            }
            if (onlyEmbedding && emb != null && emb != EmbeddingMethod.NONE) {
                warns.add("Embedding method is " + emb.getDisplayName() + " and the input is "
                        + "already an embedding, so this computes " + emb.getDisplayName()
                        + " of an embedding. It runs, and it is only used for the plot -- "
                        + "clustering uses the coordinates you selected either way -- but it "
                        + "cannot recover detail the first projection discarded. Set Method "
                        + "to None to cluster the coordinates as they are; the 3D View reads "
                        + "the existing columns off the cells regardless.");
            }
        }

        if (spatialSmoothingCheck != null && spatialSmoothingCheck.isSelected()) {
            warns.add("Spatial feature smoothing blends each cell's markers with its neighbors' -- "
                    + "good for spatial domains, but it blurs cell-type boundaries and can merge "
                    + "types into one cluster. Turn it off if you are after cell types.");
        }

        // A live selection silently narrows a current-image run to the selected
        // objects, and nothing on screen said so -- a stray single cell produced
        // a 1-row matrix whose only symptom was a log line about the shape.
        // That behavior is deliberate (selecting annotations to restrict a run
        // is useful), so this states it rather than removing it.
        String selectionNote = describeSelectionScope();

        // Scale hazards are a separate class of problem from under-clustering:
        // these do not give a poor answer, they give no answer at all. Shown in
        // the same box but under their own heading, and a BLOCK also disables
        // Run so the user cannot start something that must fail.
        List<ScalingLimits.Finding> scaling = checkScaling();
        boolean scalingBlocked = ScalingLimits.isBlocked(scaling);

        // A missing runtime capability is a third class of problem again: the
        // configuration is not slow and not poorly chosen, it simply cannot
        // start. Same treatment as a scale block -- red, Run disabled -- and
        // caught here rather than at launch, so the user finds out while
        // choosing the algorithm instead of after configuring a whole run.
        // Only assert this once the service is up: before that the flag is
        // false because nothing has been probed yet, not because banksy is
        // broken, and blocking on that would be a fabricated failure.
        String capabilityBlock = null;
        ApposeClusteringService svc = ApposeClusteringService.getInstance();
        if (algo == Algorithm.BANKSY && svc.isAvailable() && !svc.isBanksyAvailable()) {
            capabilityBlock = "BANKSY is selected, but pybanksy could not be imported in "
                    + "this Python environment, so this run cannot start. Choose another "
                    + "algorithm, or run Setup & help > Rebuild analysis environment -- the "
                    + "Python log records why the import failed.";
        }
        boolean blocked = scalingBlocked || capabilityBlock != null;

        if (warns.isEmpty() && scaling.isEmpty() && capabilityBlock == null
                && selectionNote == null) {
            preflightLabel.setVisible(false);
            preflightLabel.setManaged(false);
        } else {
            StringBuilder sb = new StringBuilder();
            if (selectionNote != null) {
                sb.append(selectionNote);
                if (capabilityBlock != null || !scaling.isEmpty() || !warns.isEmpty()) {
                    sb.append("\n\n");
                }
            }
            if (capabilityBlock != null) {
                sb.append(capabilityBlock);
                if (!scaling.isEmpty() || !warns.isEmpty()) sb.append("\n\n");
            }
            if (!scaling.isEmpty()) {
                sb.append(scalingBlocked
                        ? "This will not run at this size:"
                        : "This will be slow at this size:");
                for (var f : scaling) sb.append("\n- ").append(f.describe());
                if (!warns.isEmpty()) sb.append("\n\n");
            }
            if (!warns.isEmpty()) {
                sb.append(forming
                                ? "Heads up -- this configuration may produce too few clusters:"
                                : "Heads up -- this may limit what the analysis can tell you:")
                        .append("\n- ")
                        .append(String.join("\n- ", warns));
            }
            preflightLabel.setText(sb.toString());
            // Amber for "slow", red for "impossible" -- a block is not a caution.
            preflightLabel.setStyle(blocked
                    ? "-fx-text-fill: #7f1d1d; -fx-background-color: #fee2e2; "
                            + "-fx-padding: 6 8 6 8; -fx-border-color: #dc7070; "
                            + "-fx-border-radius: 4; -fx-background-radius: 4;"
                    : "-fx-text-fill: #7a5c00; -fx-background-color: #fff8e1; "
                            + "-fx-padding: 6 8 6 8; -fx-border-color: #e0c060; "
                            + "-fx-border-radius: 4; -fx-background-radius: 4;");
            preflightLabel.setVisible(true);
            preflightLabel.setManaged(true);
        }

        // Never re-enable Run while a run is in flight -- setRunActive owns that.
        if (runButton != null) runButton.setDisable(blocked || runActive);
    }

    /**
     * Predicted scale problems for the current configuration.
     *
     * <p>The cell count is exact for single-image scope and an estimate for
     * project scope (this image's count times the number of images), because
     * counting detections across a project means opening every image. The
     * estimate only drives this advisory box -- {@code ClusteringWorkflow}
     * re-checks with the true count once the measurements are extracted, and
     * that check is the one that can refuse the run.
     */
    private List<ScalingLimits.Finding> checkScaling() {
        try {
            return checkScalingImpl();
        } catch (Exception e) {
            // A guard must never be the thing that breaks the dialog it
            // protects. Failing open costs a prediction; failing closed costs
            // the user their whole configuration.
            logger.warn("Scale pre-flight failed, continuing without it: {}", e.getMessage());
            return List.of();
        }
    }

    private List<ScalingLimits.Finding> checkScalingImpl() {
        long nCells = estimateScopeCellCount();
        if (nCells == 0) return List.of();

        int nFeatures = measurementPane != null ? measurementPane.getSelected().size() : 0;
        ClusteringConfig probe = buildConfig(false);
        if (probe == null) {
            // Not a runnable configuration yet (typically no measurements ticked). There
            // is nothing to size, and dereferencing it here is what logged "Scale
            // pre-flight failed ... config is null" twice on every dialog open.
            return List.of();
        }
        return ScalingLimits.check(
                ClusteringWorkflow.scalingRequest(nCells, nFeatures, probe));
    }

    /**
     * Cells the configured run will process.
     *
     * <p>Uses the open image when that IS the scope. Otherwise it scales the
     * per-image count by the number of selected images -- and with no image
     * open, the per-image count comes from the last scope read rather than from
     * a viewer that is not there.</p>
     */
    private long estimateScopeCellCount() {
        var imageData = qupath.getImageData();
        boolean currentScope = scopeSection == null || scopeSection.isCurrentImage();

        if (imageData != null) {
            long perImage = imageData.getHierarchy().getDetectionObjects().size();
            if (currentScope || perImage == 0) return perImage;
            try {
                int nImages = scopeSection.resolveEntries().size();
                return nImages > 1 ? perImage * nImages : perImage;
            } catch (Exception e) {
                logger.debug("Could not resolve project scope for the scale check: {}",
                        e.getMessage());
                return perImage;
            }
        }

        // No image open: the count is whatever the scope read found, times the
        // image count. Zero until that read lands, which simply means the check
        // says nothing yet -- better than guessing a cell count.
        return scopeCellsPerImage <= 0 ? 0
                : scopeCellsPerImage * Math.max(1, scopeImageCount);
    }

    /**
     * The phases a run with this config will actually execute, in order -- so the
     * checklist omits steps that won't run (no embedding, no spatial stats, etc.).
     */
    private static List<PhaseProgressPane.Phase> expectedPhases(ClusteringConfig config) {
        boolean project = config.isClusterEntireProject();
        boolean embed = config.getEmbeddingMethod() != ClusteringConfig.EmbeddingMethod.NONE;
        boolean spatial = config.isEnableSpatialAnalysis();
        boolean plots = config.isGeneratePlots();
        List<PhaseProgressPane.Phase> phases = new ArrayList<>();
        if (project) phases.add(new PhaseProgressPane.Phase("load", "Load images"));
        phases.add(new PhaseProgressPane.Phase("extract", "Extract measurements"));
        phases.add(new PhaseProgressPane.Phase("normalize", "Normalize"));
        if (embed) phases.add(new PhaseProgressPane.Phase("embed", "Compute embedding"));
        // Nothing is clustered when the labels came off the objects, and nothing
        // is written back either -- so a checklist reading "Cluster" then "Apply
        // results" described a different run, and the Apply row could never tick
        // because that phase is never reported in this mode.
        boolean existing = config.getAlgorithm() == ClusteringConfig.Algorithm.EXISTING;
        phases.add(new PhaseProgressPane.Phase("cluster",
                existing ? "Read classifications" : "Cluster"));
        if (spatial) phases.add(new PhaseProgressPane.Phase("spatial", "Spatial statistics"));
        if (plots) phases.add(new PhaseProgressPane.Phase("plots", "Generate plots"));
        if (!existing) {
            phases.add(new PhaseProgressPane.Phase("apply", "Apply results"));
        }
        return phases;
    }

    private void setRunActive(boolean active) {
        runActive = active;
        progressBar.setVisible(active);
        cancelButton.setVisible(active);
        cancelButton.setManaged(active);
        cancelButton.setDisable(false);
        runButton.setDisable(active);
        // Lock AND collapse the settings during a run. Disabling alone left a
        // half-screen panel of controls nobody can use sitting over the image
        // the run is about to change. Hidden (and unmanaged, so the dialog
        // actually shrinks) it keeps only the progress, the phase list and
        // Cancel -- enough to say what is happening and to stop it.
        if (settingsBox != null) {
            settingsBox.setDisable(active);
            settingsBox.setVisible(!active);
            settingsBox.setManaged(!active);
        }
        if (runCostLabel != null) {
            // Its estimate is about a run you are no longer choosing.
            runCostLabel.setVisible(!active);
            runCostLabel.setManaged(!active);
        }
        if (collapsedNote != null) {
            collapsedNote.setVisible(active);
            collapsedNote.setManaged(active);
        }
        // Let the window shrink to what is left, and grow back afterwards.
        if (settingsDialog != null && settingsDialog.getDialogPane() != null) {
            javafx.stage.Window w = settingsDialog.getDialogPane().getScene() == null
                    ? null : settingsDialog.getDialogPane().getScene().getWindow();
            if (w != null) {
                Platform.runLater(w::sizeToScene);
            }
        }
        if (phasePane != null) {
            phasePane.setVisible(active);
            phasePane.setManaged(active);
        }
    }

    /**
     * The node for the algorithm slot, ALWAYS building the Algorithm section for
     * its side effects even when the Classifications list is what gets shown.
     * <p>
     * Building it on only one branch left {@code algorithmCombo} and every
     * algorithm spinner null in {@link RunMode#ANALYZE_EXISTING}, while five call
     * sites dereferenced them: opening the dialog, pressing Analyze, refreshing
     * the run-cost line, loading a saved configuration, and showing the results.
     * The dialog crashed before it could open. Constructing a handful of controls
     * that are never added to the scene costs less than keeping five null guards
     * correct for the life of the file.
     *
     * @param analyzeExisting true to show the Classifications list instead
     * @return the node to place in the layout
     */
    private Node algorithmSectionNode(boolean analyzeExisting) {
        Node algorithm = createAlgorithmSection();
        return analyzeExisting ? createClassificationsSection() : algorithm;
    }

    /**
     * The algorithm this run will actually use.
     * <p>
     * In {@link RunMode#ANALYZE_EXISTING} the labels come from the cells, so the
     * mode IS the algorithm. The Algorithm combo is still BUILT in that mode (so
     * its controls are never null) but is not shown and still holds its default,
     * so reading it directly is always wrong there -- it reported an analyze run
     * as a Leiden one in the saved result's metadata and in the suggested file
     * name. Every read of the algorithm goes through here.
     *
     * @return the algorithm, never null once the dialog is built
     */
    private Algorithm effectiveAlgorithm() {
        return mode == RunMode.ANALYZE_EXISTING
                ? Algorithm.EXISTING
                : algorithmCombo.getValue();
    }

    private void updateAlgorithmParams() {
        algorithmParamsBox.getChildren().clear();
        Algorithm algo = algorithmCombo.getValue();
        if (algo == null) return;

        switch (algo) {
            case LEIDEN -> {
                HBox row = new HBox(10,
                        tipLabel("n_neighbors:", leidenNeighborsSpinner), leidenNeighborsSpinner,
                        tipLabel("resolution:", leidenResolutionSpinner), leidenResolutionSpinner);
                row.setAlignment(Pos.CENTER_LEFT);
                algorithmParamsBox.getChildren().add(row);
                // Only offered once a RAPIDS Python is configured; otherwise the
                // option would always fall back and only confuse.
                if (!QpcatPreferences.getGpuGraphPython().isEmpty()) {
                    if (gpuGraphCheck == null) {
                        gpuGraphCheck = new CheckBox("Neighbor graph and Leiden on the GPU (RAPIDS)");
                        gpuGraphCheck.setSelected(QpcatPreferences.isGpuGraph());
                        gpuGraphCheck.setTooltip(Tooltips.of(
                                "Build the neighbor graph and run Leiden in the RAPIDS environment set "
                                + "under Edit > Preferences > QP-CAT: Python environment > GPU (RAPIDS): "
                                + "Python (on Windows inside WSL2, through wsl.exe). The matrix "
                                + "crosses as a file; the graph and labels come back the same way.\n\n"
                                + "The graph is built by an exact search up to 400,000 cells (NN-descent "
                                + "above) instead of scanpy's approximate one; a GPU run differs from a CPU run of "
                                + "the same settings about as much as two seeds differ (ARI 0.91-0.94 against "
                                + "0.93-0.94 on our ground-truth set). Repeat it with the same seed up to "
                                + "400,000 cells for the same answer. If the process cannot run, Leiden runs "
                                + "on the CPU and a notification says why. The run summary records which ran."));
                        gpuGraphCheck.selectedProperty().addListener((o, a, b) -> {
                            QpcatPreferences.setGpuGraph(b);
                            updatePreflight();
                        });
                    }
                    algorithmParamsBox.getChildren().add(gpuGraphCheck);
                }
                addMethodInfo(
                        "Joins each cell to its n_neighbors nearest neighbors, then finds groups "
                        + "that are more densely connected inside than out. It settles on the "
                        + "number of clusters itself, and scales to millions of cells. Every "
                        + "cell lands in exactly one group, so a gradual change between two "
                        + "states is reported as a boundary. Resolution has no single right "
                        + "value: raise it for more and smaller clusters, and expect "
                        + "n_neighbors to matter just as much.",
                        "caution-leiden");
            }
            case KMEANS, MINIBATCHKMEANS -> {
                HBox row = new HBox(10,
                        tipLabel("n_clusters:", kmeansClusterSpinner), kmeansClusterSpinner,
                        chooseKButton(kmeansClusterSpinner));
                row.setAlignment(Pos.CENTER_LEFT);
                algorithmParamsBox.getChildren().add(row);
                if (algo == Algorithm.MINIBATCHKMEANS) {
                    addMethodInfo(
                            "Approximates KMeans on small random batches: much faster, slightly "
                            + "noisier boundaries. Same caveats as KMeans (you set k; round, "
                            + "equal-size clusters; hard labels). Confirm important clusters with "
                            + "a full KMeans run.",
                            "caution-minibatch-kmeans");
                } else {
                    addMethodInfo(
                            "Partitions cells into k clusters around centroids. Fast, but assumes "
                            + "round, equal-size clusters and is sensitive to initialization "
                            + "(QP-CAT runs 10 inits). Use \"Choose k...\" for the elbow, "
                            + "silhouette and gap statistics computed on this run's own matrix -- "
                            + "they regularly disagree, and only the gap statistic can tell you "
                            + "there is no cluster structure at all. Then re-run with different "
                            + "seeds to confirm the boundaries hold.",
                            "caution-kmeans");
                }
            }
            case HDBSCAN -> {
                HBox row = new HBox(10,
                        tipLabel("min_cluster_size:", hdbscanMinClusterSpinner),
                        hdbscanMinClusterSpinner,
                        tipLabel("min_samples:", hdbscanMinSamplesSpinner),
                        hdbscanMinSamplesSpinner);
                row.setAlignment(Pos.CENTER_LEFT);
                HBox selRow = new HBox(10,
                        tipLabel("Cluster selection:", hdbscanSelectionCombo),
                        hdbscanSelectionCombo);
                selRow.setAlignment(Pos.CENTER_LEFT);
                algorithmParamsBox.getChildren().addAll(row, selRow);
                addMethodInfo(
                        "Finds clusters as dense regions; needs neither k nor a distance "
                        + "threshold. Cells in no dense region are labeled NOISE and left "
                        + "Unclassified in the viewer - they are not a cluster, and the "
                        + "composition charts exclude them. HDBSCAN only separates groups that "
                        + "have a GAP IN DENSITY between them, and cell morphometry (area, "
                        + "perimeter, caliper, OD means) is usually one continuous cloud with no "
                        + "such gap: on that data it returns one big cluster plus noise whatever "
                        + "min_cluster_size you pick. Use it when you expect genuinely distinct "
                        + "populations; otherwise Leiden or KMeans, which partition the data "
                        + "either way. Reduce dimensionality first - density estimates weaken in "
                        + "high dimensions.",
                        "caution-hdbscan");
            }
            case AGGLOMERATIVE -> {
                HBox row = new HBox(10,
                        tipLabel("n_clusters:", aggClusterSpinner), aggClusterSpinner,
                        tipLabel("linkage:", aggLinkageCombo), aggLinkageCombo,
                        chooseKButton(aggClusterSpinner));
                row.setAlignment(Pos.CENTER_LEFT);
                algorithmParamsBox.getChildren().add(row);
                addMethodInfo(
                        "Merges the most similar cells into a dendrogram you cut at k clusters. "
                        + "Results depend strongly on the linkage rule and distance metric (Ward "
                        + "+ Euclidean is a safe default); justify your choice. O(n^2), so "
                        + "subsample very large datasets; merges are greedy and never undone.",
                        "caution-agglomerative");
            }
            case GMM -> {
                HBox row = new HBox(10,
                        tipLabel("n_components:", kmeansClusterSpinner), kmeansClusterSpinner,
                        chooseKButton(kmeansClusterSpinner));
                row.setAlignment(Pos.CENTER_LEFT);
                algorithmParamsBox.getChildren().add(row);
                addMethodInfo(
                        "Fits elliptical, unequal-size clusters that defeat KMeans, so it helps "
                        + "when populations overlap. The cell's CLASS is still its most-likely "
                        + "component - a hard label - but GMM is the one algorithm here that "
                        + "also reports the posterior behind it: the Cluster confidence tab and "
                        + "a per-cell measurement show which cells were close to a coin flip, "
                        + "which is how 'partly A, partly B' shows up. You set n_components "
                        + "directly (not chosen by BIC/AIC). A skewed marker fits poorly, and "
                        + "no Normalization option removes skew (Percentile only clips the "
                        + "extreme 1% at each end): transform such measurements (e.g. arcsinh) "
                        + "before clustering.",
                        "caution-gmm");
            }
            case BANKSY -> {
                HBox row1 = new HBox(10,
                        tipLabel("lambda (spatial weight):", banksyLambdaSpinner), banksyLambdaSpinner,
                        tipLabel("k_geom (spatial neighbors):", banksyKGeomSpinner), banksyKGeomSpinner);
                row1.setAlignment(Pos.CENTER_LEFT);
                HBox row2 = new HBox(10,
                        tipLabel("resolution:", banksyResolutionSpinner), banksyResolutionSpinner);
                row2.setAlignment(Pos.CENTER_LEFT);
                Label note = new Label("Uses cell centroid coordinates for spatially-aware clustering");
                note.setStyle("-fx-font-style: italic; -fx-text-fill: derive(-fx-text-base-color, 25%);");
                algorithmParamsBox.getChildren().addAll(row1, row2, note);
                addMethodInfo(
                        "Augments each cell with a summary of its spatial neighborhood, then "
                        + "clusters - unifying cell typing and tissue-domain detection. lambda "
                        + "trades 'cell type' vs 'tissue domain' emphasis; over-weighting the "
                        + "spatial term smooths away true boundaries. Needs accurate coordinates "
                        + "and is still a hard partition.",
                        "caution-banksy");
            }
        }
    }

    /**
     * Fill the measurement list from whatever the user has chosen to work on.
     *
     * <p>Measurements come from the SELECTED SCOPE, not from whichever image
     * happens to be open. That is what lets the dialog run with no image at all:
     * pick the images first, and the channels and measurements follow from them.
     * Re-runs whenever the scope changes.</p>
     *
     * <p>The current image is the fast path -- its detections are already in
     * memory. Any other scope means opening a project entry, which is real disk
     * I/O, so it happens off the FX thread with the list showing its progress.</p>
     */
    private void populateMeasurements() {
        var imageData = qupath.getImageData();
        boolean useOpenImage = imageData != null
                && (scopeSection == null || scopeSection.isCurrentImage());

        if (useOpenImage) {
            var detections = imageData.getHierarchy().getDetectionObjects();
            if (detections.isEmpty()) {
                setMeasurementStatus("The open image has no detections. Run cell detection first.");
                return;
            }
            List<String> names = MeasurementExtractor.getAllMeasurements(detections);
            measurementPane.setMeasurements(names, null);
            // Issue #29: which measurements lack a value on which objects. The
            // recount over the ticked subset is what the headline's object count
            // needs; one pass over the open image's cells is cheap enough to redo
            // per selection change.
            final var dets = detections;
            measurementPane.setMissingValues(MeasurementExtractor.missingValues(dets, names),
                    sel -> MeasurementExtractor.missingValues(dets, sel), null);
            setMeasurementStatus(null);
            updatePreflight();
            return;
        }

        List<ProjectImageEntry<BufferedImage>> entries =
                scopeSection == null ? null : scopeSection.resolveEntries();
        if (entries == null || entries.isEmpty()) {
            setMeasurementStatus("Choose the images to cluster -- their measurements will "
                    + "be listed here.");
            measurementPane.setMeasurements(List.of(), null);
            updatePreflight();
            return;
        }

        // Same scope as last time? The read is expensive; do not repeat it.
        String key = entries.stream().map(ProjectImageEntry::getID).sorted()
                .collect(java.util.stream.Collectors.joining(","));
        if (key.equals(measurementScopeKey)) return;
        measurementScopeKey = key;

        setMeasurementStatus("Reading measurements from "
                + entries.size() + " image" + (entries.size() == 1 ? "" : "s") + "...");
        final long token = ++measurementLoadToken;
        Thread t = new Thread(() -> {
            List<String> found = List.of();
            String scanned = null;
            long cells = 0;
            MeasurementExtractor.MissingReport missing = null;
            for (ProjectImageEntry<BufferedImage> entry : entries) {
                ImageData<BufferedImage> data = null;
                try {
                    data = entry.readImageData();
                    var dets = data.getHierarchy().getDetectionObjects();
                    if (dets.isEmpty()) continue;
                    found = MeasurementExtractor.getAllMeasurements(dets);
                    cells = dets.size();
                    scanned = entry.getImageName();
                    // Issue #29: counted on this one image; the run counts every image.
                    missing = MeasurementExtractor.missingValues(dets, found);
                    break;   // measurement names are a property of the panel, not the slide
                } catch (Exception e) {
                    logger.debug("Could not read {} for measurements: {}",
                            entry.getImageName(), e.getMessage());
                } finally {
                    ImageDataResources.closeQuietly(data);
                }
            }
            final List<String> result = found;
            final String from = scanned;
            final long perImage = cells;
            final MeasurementExtractor.MissingReport missingReport = missing;
            Platform.runLater(() -> {
                // A newer scope change has superseded this read.
                if (token != measurementLoadToken) return;
                scopeCellsPerImage = perImage;
                scopeImageCount = entries.size();
                if (result.isEmpty()) {
                    setMeasurementStatus("No detections found in the selected images. "
                            + "Run cell detection on them first.");
                    measurementPane.setMeasurements(List.of(), null);
                } else {
                    measurementPane.setMeasurements(result, null);
                    measurementPane.setMissingValues(missingReport, null, from);
                    setMeasurementStatus(from == null ? null
                            : "Measurements read from " + from + ".");
                }
                updatePreflight();
            });
        }, "QPCAT-ReadMeasurements");
        t.setDaemon(true);
        t.start();
    }

    /** Show (or clear) a one-line note above the measurement list. */
    private void setMeasurementStatus(String text) {
        if (measurementStatusLabel == null) return;
        measurementStatusLabel.setText(text == null ? "" : text);
        measurementStatusLabel.setVisible(text != null);
        measurementStatusLabel.setManaged(text != null);
    }

    /**
     * True for clustering algorithms whose result depends on the random seed
     * (KMeans, MiniBatch KMeans, GMM, Leiden, BANKSY). HDBSCAN, Agglomerative
     * and None are deterministic. Used to decide whether the seed control is
     * relevant when no embedding is computed.
     */
    private static boolean isStochasticAlgorithm(Algorithm algo) {
        return algo == Algorithm.KMEANS
                || algo == Algorithm.MINIBATCHKMEANS
                || algo == Algorithm.GMM
                || algo == Algorithm.LEIDEN
                || algo == Algorithm.BANKSY;
    }

    /**
     * Config from the current controls, warning the user about anything missing.
     * <p>
     * Use ONLY for something the user just asked for (Run, Save config). Passive
     * refreshes must use {@link #buildConfig(boolean)} with {@code false}: this pops a
     * notification, and the cost line and the scale pre-flight both rebuild the config
     * whenever a control changes -- which is why simply opening the dialog produced three
     * "No measurements selected" warnings before anything had been chosen.
     *
     * @return the config, or null when the controls are not yet a runnable configuration
     */
    /**
     * Default name for the embedding columns, e.g. "2D UMAP" or "3D UMAP".
     * <p>
     * Carries the dimensionality because a 2D and a 3D run of the same method would
     * otherwise write the same column names and silently overwrite one another. QP-CAT
     * adds its own "QPCAT " marker when the measurements are written, so this is the
     * human half only -- the columns read "QPCAT 3D UMAP1".
     *
     * @return the default name for the current method and dimensionality
     */
    private String defaultEmbeddingName() {
        EmbeddingMethod method = embeddingCombo == null ? null : embeddingCombo.getValue();
        if (method == null || method == EmbeddingMethod.NONE) {
            return "";
        }
        String dims = (embeddingDimCombo == null || embeddingDimCombo.getValue() == null)
                ? "2D" : embeddingDimCombo.getValue();
        return dims + " " + ResultApplier.legacyEmbeddingPrefix(method.getId(), null);
    }

    /**
     * Set Leiden and a resolution in the Run Clustering dialog on screen.
     *
     * @param resolution the resolution to set
     * @return false when no Run Clustering dialog is open
     */
    static boolean useLeidenResolution(double resolution) {
        ClusteringDialog d = openRunDialog.get();
        if (d == null || d.settingsDialog == null || !d.settingsDialog.isShowing()) {
            return false;
        }
        d.algorithmCombo.setValue(Algorithm.LEIDEN);
        d.leidenResolutionSpinner.getValueFactory().setValue(resolution);
        javafx.stage.Window w = d.settingsDialog.getDialogPane().getScene().getWindow();
        if (w instanceof javafx.stage.Stage st) st.toFront();
        return true;
    }

    private ClusteringConfig buildConfig() {
        return buildConfig(true);
    }

    /**
     * @param notify whether to tell the user what is missing; false for passive refreshes
     * @return the config, or null when the controls are not yet a runnable configuration
     */
    /**
     * Copy the class restriction onto a config, leaving it null when the
     * restriction is off so the run behaves exactly as it did before the option
     * existed.
     *
     * @param config the config being built
     */
    private void applyClassSubsetToConfig(ClusteringConfig config) {
        if (restrictToClassesCheck == null || !restrictToClassesCheck.isSelected()) {
            config.setIncludedClasses(null);
            config.setIncludeUnclassified(false);
            return;
        }
        List<String> names = new ArrayList<>();
        boolean unclassified = false;
        for (ClassRow row : classRows) {
            if (!row.included.get()) {
                continue;
            }
            if (row.unclassified) {
                unclassified = true;
            } else {
                names.add(row.name);
            }
        }
        config.setIncludedClasses(names);
        config.setIncludeUnclassified(unclassified);
    }

    /**
     * Restore a saved config's class restriction.
     *
     * <p>The class list is read from the images asynchronously, so the rows may not
     * exist yet; this ticks whatever is present and re-applies once the read
     * finishes. A class named in the config that no longer exists on any cell is
     * reported rather than dropped silently -- the run would otherwise cover
     * different cells than the config says.
     *
     * @param config the config being applied
     */
    private void restoreClassSubset(ClusteringConfig config) {
        if (restrictToClassesCheck == null) {
            return;
        }
        List<String> wanted = config.getIncludedClasses();
        if (wanted == null) {
            restrictToClassesCheck.setSelected(false);
            return;
        }
        restrictToClassesCheck.setSelected(true);
        pendingClassSubset = new LinkedHashSet<>(wanted);
        pendingIncludeUnclassified = config.isIncludeUnclassified();
        applyPendingClassSubset();
    }

    /**
     * Tick exactly the classes a restored config asked for, if the list has been
     * read. Called again from {@link #refreshClassifications} so a config applied
     * before the first read still takes effect.
     */
    private void applyPendingClassSubset() {
        if (pendingClassSubset == null || classRows.isEmpty()) {
            return;
        }
        Set<String> found = new LinkedHashSet<>();
        for (ClassRow row : classRows) {
            boolean on = row.unclassified
                    ? pendingIncludeUnclassified : pendingClassSubset.contains(row.name);
            row.included.set(on);
            if (on && !row.unclassified) {
                found.add(row.name);
            }
        }
        rememberedClassChoice = new LinkedHashSet<>(pendingClassSubset);
        rememberedUnclassifiedTick = pendingIncludeUnclassified;
        List<String> missing = new ArrayList<>(pendingClassSubset);
        missing.removeAll(found);
        if (!missing.isEmpty()) {
            classificationsStatus.setText("The saved configuration restricts the run to "
                    + String.join(", ", missing)
                    + ", which no cell in this scope carries. Check the scope before running.");
        }
        if (classificationsList != null) {
            classificationsList.refresh();
        }
        pendingClassSubset = null;
        refreshSpatialStatsAvailability();
    }

    private ClusteringConfig buildConfig(boolean notify) {
        ClusteringConfig config = new ClusteringConfig();

        // Scope -- both the "all" and "specific images" options use the
        // multi-image (project) clustering path; runClustering() picks which
        // entries to pass.
        config.setClusterEntireProject(!scopeSection.isCurrentImage());
        config.setScopeImageNames(scopeSection.selectedImageNames());
        config.setScopeImageIds(scopeSection.selectedImageIds());
        applyClassSubsetToConfig(config);

        // Analysis options
        config.setGeneratePlots(generatePlotsCheck.isSelected());
        config.setEnableSpatialAnalysis(spatialAnalysisCheck.isSelected());
        config.setEnableSpatialSmoothing(spatialSmoothingCheck.isSelected());
        config.setSpatialSmoothingIterations(smoothingIterationsSpinner.getValue());
        config.setPcaPrecursor(pcaPrecursorCheck.isSelected());
        config.setEnableBatchCorrection(batchCorrectionCheck.isSelected());
        config.setComputePaga(pagaCheck.isSelected());
        config.setStabilityRepeats(stabilityCheck.isSelected() && !stabilityCheck.isDisabled()
                ? stabilityRepeatsSpinner.getValue() : 0);
        config.setCompareWithClasses(compareClassesCheck.isSelected()
                && !compareClassesCheck.isDisabled());
        if (compareResolutionsCheck.isSelected() && !compareResolutionsCheck.isDisabled()) {
            try {
                config.setCompareResolutions(
                        ClusteringConfig.parseResolutions(compareResolutionsField.getText()));
            } catch (IllegalArgumentException e) {
                if (notify) {
                    Dialogs.showWarningNotification("QPCAT",
                            "Compare Leiden resolutions: " + e.getMessage());
                }
                return null;
            }
        }
        config.setAreaLevels(areasSection.getAreaLevels());
        config.setBatchKey(BATCH_KEY_AREAS_LABEL.equals(batchKeyCombo.getValue())
                ? ClusteringConfig.BATCH_KEY_AREAS : ClusteringConfig.BATCH_KEY_IMAGES);
        config.setHarmonyVersion(HARMONY_FAST_LABEL.equals(harmonyVersionCombo.getValue())
                ? ClusteringConfig.HARMONYPY_FAST : ClusteringConfig.HARMONYPY_PORTABLE);

        // Spatial statistics expansion (v1)
        String graphTypeLabel = spatialGraphTypeCombo.getValue();
        if ("Radius".equals(graphTypeLabel)) {
            config.setSpatialGraphType("radius");
        } else if ("Delaunay".equals(graphTypeLabel)) {
            config.setSpatialGraphType("delaunay");
        } else {
            config.setSpatialGraphType("knn");
        }
        config.setSpatialGraphK(spatialGraphKSpinner.getValue());
        config.setSpatialGraphRadius(spatialGraphRadiusSpinner.getValue());
        config.setSpatialGraphDelaunayMaxEdge(
                spatialGraphDelaunayMaxEdgeSpinner.getValue());
        config.setEnableRipley(enableRipleyCheck.isSelected());
        config.setCoOccurrenceMatrixRadius(coOccMatrixRadiusSpinner.getValue());
        config.setEnableGeary(enableGearyCheck.isSelected());
        config.setEnableCoOccurrencePairwise(enableCoOccPairwiseCheck.isSelected());
        config.setEnableCoOccurrenceOneVsRest(enableCoOccOneVsRestCheck.isSelected());
        config.setSpatialPermutations(
                QpcatPreferences.getSpatialPermutations());

        // Spatial graph overlay
        config.setPushConnectionsToViewer(pushConnectionsCheck.isSelected());
        config.setConnectionsPromptThreshold(
                connectionsPromptThresholdSpinner.getValue());
        config.setDelaunayMaxEdgeUm(
                spatialGraphDelaunayMaxEdgeUmSpinner.getValue());
        config.setWriteNodeMeasurements(writeNodeMeasurementsCheck.isSelected());
        config.setWriteComponentMeasurements(
                writeComponentMeasurementsCheck.isSelected());
        config.setLimitEdgesBySameClass(limitEdgesBySameClassCheck.isSelected());

        // Selected measurements (checked items, in list order)
        List<String> selected = measurementPane.getSelected();
        if (selected.isEmpty()) {
            if (notify) {
                Dialogs.showWarningNotification("QPCAT", "No measurements selected.");
            }
            return null;
        }
        if (notify) {
            MeasurementSelectionPane.notifyIfQpcatSelected(selected);
        }
        config.setSelectedMeasurements(selected);

        // Normalization
        config.setNormalization(normalizationCombo.getValue());
        config.setMissingPolicy(measurementPane.getMissingPolicy());
        config.setGraphBackend(algorithmCombo.getValue() == Algorithm.LEIDEN
                && gpuGraphCheck != null && gpuGraphCheck.isSelected()
                && !QpcatPreferences.getGpuGraphPython().isEmpty() ? "gpu" : "cpu");
        config.setEmbeddingBackend(GpuUmapOption.backend(gpuUmapCheck));

        // Embedding
        EmbeddingMethod embMethod = embeddingCombo.getValue();
        config.setEmbeddingMethod(embMethod);
        config.setEmbeddingExecutionMode(embeddingModeId(embeddingModeCombo.getValue()));
        Map<String, Object> embeddingParams = new HashMap<>();
        if (embMethod != EmbeddingMethod.NONE) {
            embeddingParams.put("random_state", embeddingSeedSpinner.getValue());
            // Embedding dimensionality: 3 -> NAME1/NAME2/NAME3, else 2.
            embeddingParams.put("n_components",
                    "3D".equals(embeddingDimCombo.getValue()) ? 3 : 2);
            String embName = embeddingNameField.getText();
            if (embName != null && !embName.isBlank()) {
                embeddingParams.put("name", embName.trim());
            }
        }
        if (embMethod == EmbeddingMethod.UMAP) {
            embeddingParams.put("n_neighbors", umapNeighborsSpinner.getValue());
            embeddingParams.put("min_dist", umapMinDistSpinner.getValue());
            embeddingParams.put("metric", umapMetricCombo.getValue());
        } else if (embMethod == EmbeddingMethod.TSNE) {
            embeddingParams.put("perplexity", tsnePerplexitySpinner.getValue());
            embeddingParams.put("learning_rate", tsneLearningRateSpinner.getValue());
            embeddingParams.put("n_iter", tsneIterationsSpinner.getValue());
            embeddingParams.put("early_exaggeration", tsneEarlyExaggerationSpinner.getValue());
        }
        config.setEmbeddingParams(embeddingParams);

        Algorithm algo = effectiveAlgorithm();
        config.setAlgorithm(algo);
        Map<String, Object> algorithmParams = new HashMap<>();
        // The single GUI "Random seed" drives clustering as well as the embedding,
        // so stochastic algorithms (KMeans / MiniBatchKMeans / GMM / Leiden /
        // BANKSY) are reproducible from the UI. run_clustering.py reads this as
        // algorithm_params["random_state"], falling back to the embedding seed.
        algorithmParams.put("random_state", embeddingSeedSpinner.getValue());

        switch (algo) {
            case LEIDEN -> {
                algorithmParams.put("n_neighbors", leidenNeighborsSpinner.getValue());
                algorithmParams.put("resolution", leidenResolutionSpinner.getValue());
            }
            case KMEANS, MINIBATCHKMEANS -> {
                algorithmParams.put("n_clusters", kmeansClusterSpinner.getValue());
            }
            case HDBSCAN -> {
                algorithmParams.put("min_cluster_size", hdbscanMinClusterSpinner.getValue());
                algorithmParams.put("min_samples", hdbscanMinSamplesSpinner.getValue());
                algorithmParams.put("cluster_selection_method",
                        HDBSCAN_SELECTION_LEAF.equals(hdbscanSelectionCombo.getValue())
                                ? "leaf" : "eom");
            }
            case AGGLOMERATIVE -> {
                algorithmParams.put("n_clusters", aggClusterSpinner.getValue());
                algorithmParams.put("linkage", aggLinkageCombo.getValue());
            }
            case GMM -> {
                algorithmParams.put("n_components", kmeansClusterSpinner.getValue());
            }
            case BANKSY -> {
                algorithmParams.put("lambda_param", banksyLambdaSpinner.getValue());
                algorithmParams.put("k_geom", banksyKGeomSpinner.getValue());
                algorithmParams.put("resolution", banksyResolutionSpinner.getValue());
            }
        }
        config.setAlgorithmParams(algorithmParams);

        return config;
    }

    /**
     * The two "start from an existing configuration" buttons, as a column beside Scope.
     * <p>
     * Loading is something you do FIRST -- it replaces every setting below it -- so it
     * belongs at the top of the dialog next to the other opening decision, not at the
     * bottom past the settings it overwrites. Saving stays at the bottom, because it is
     * the last thing you do.
     */
    private VBox createLoadConfigColumn() {
        Label heading = UiLabels.whole(new Label("Start from a saved configuration:"));
        heading.setStyle("-fx-font-size: 11px; -fx-text-fill: derive(-fx-text-base-color, 25%);");

        Button loadBtn = UiLabels.whole(new Button("Load Config..."));
        loadBtn.setOnAction(e -> loadConfig());
        loadBtn.setMaxWidth(Double.MAX_VALUE);
        loadBtn.setTooltip(Tooltips.of(
                "Load a previously saved clustering configuration\n"
                + "and restore all settings in this dialog."));

        Button loadFileBtn = UiLabels.whole(new Button("Load Config from file..."));
        loadFileBtn.setOnAction(e -> loadConfigFromFile());
        loadFileBtn.setMaxWidth(Double.MAX_VALUE);
        loadFileBtn.setTooltip(Tooltips.of(
                "Load a '<name>_config.json' file -- the settings saved next to a\n"
                + "result -- to reproduce that exact run. The result itself\n"
                + "('<name>.json') is not a config; open that with View Past Results.\n"
                + "Restores all settings here; then pick the Scope and click Run Clustering."));

        VBox box = UiLabels.whole(new VBox(4, heading, loadBtn, loadFileBtn));
        box.setAlignment(Pos.TOP_LEFT);
        return box;
    }

    /** Saving the current settings, which is the last thing you do, not the first. */
    private HBox createConfigSection() {
        Button saveBtn = new Button("Save Config...");
        saveBtn.setOnAction(e -> saveConfig());
        saveBtn.setTooltip(Tooltips.of(
                "Save the current clustering configuration (algorithm,\n"
                + "parameters, measurements) to the project for reuse."));

        HBox box = new HBox(10, saveBtn);
        box.setAlignment(Pos.CENTER_LEFT);
        return box;
    }

    private void loadConfigFromFile() {
        javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
        chooser.setTitle("Load clustering config from file");
        // The results folder holds TWO json files per run -- '<name>.json' (the
        // result) and '<name>_config.json' (the config) -- and only the second one
        // loads here, so offer only that. macOS reduces every filter to the text
        // after the last dot, which would turn the glob into a type that matches
        // nothing; there the filter stays '*.json' and
        // ClusteringConfigManager.loadConfigFromFile refuses a result by content.
        if (GeneralTools.isMac()) {
            chooser.getExtensionFilters().add(
                    new javafx.stage.FileChooser.ExtensionFilter("JSON files", "*.json"));
        } else {
            chooser.getExtensionFilters().addAll(
                    new javafx.stage.FileChooser.ExtensionFilter(
                            "Clustering config (*" + ClusteringResultManager.CONFIG_SIDECAR_SUFFIX + ")",
                            "*" + ClusteringResultManager.CONFIG_SIDECAR_SUFFIX),
                    new javafx.stage.FileChooser.ExtensionFilter("All JSON files", "*.json"));
        }
        // Default to the project's results folder where *_config.json files live.
        try {
            if (qupath.getProject() != null) {
                java.io.File dir = ClusteringResultManager
                        .getResultsDirectory(qupath.getProject()).toFile();
                if (dir.isDirectory()) chooser.setInitialDirectory(dir);
            }
        } catch (Exception ignore) {
            // no initial dir
        }
        java.io.File file = chooser.showOpenDialog(owner);
        if (file == null) return;
        try {
            ClusteringConfig config = ClusteringConfigManager.loadConfigFromFile(file.toPath());
            applyConfig(config);
            Dialogs.showInfoNotification("QPCAT", "Config loaded from " + file.getName());
            OperationLogger.getInstance().logEvent("CONFIG LOADED",
                    "Loaded clustering config from file '" + file.getName() + "'");
            // Scope safety: a config from a multi-image run does NOT record which
            // images were used. Warn so the user does not accidentally re-run it on
            // the current image alone -- that clusters only this image's cells and
            // yields labels that will not match the original cross-image run.
            if (config.isClusterEntireProject()) {
                Dialogs.showWarningNotification("QPCAT - check the scope",
                        "This config came from a run across MULTIPLE images. The image set "
                        + "is not stored in the config -- the Scope was left unchanged. Before "
                        + "running, set the Scope deliberately (All / Specific images). Running "
                        + "on the current image alone will cluster only its cells and will NOT "
                        + "reproduce the original cross-image labels.");
            }
        } catch (Exception e) {
            logger.error("Failed to load config from file", e);
            // A dialog, not a notification: the message names the file to pick
            // instead, which is too long to read in a toast that fades.
            UserErrors.show(logger, "QPCAT - config not loaded", e.getMessage());
        }
    }

    private void saveConfig() {
        Project<BufferedImage> project = qupath.getProject();
        if (project == null) {
            Dialogs.showWarningNotification("QPCAT",
                    "A project must be open to save configs.");
            return;
        }

        ClusteringConfig config = buildConfig();
        if (config == null) return;

        TextInputDialog nameDialog = new TextInputDialog("my-config");
        nameDialog.setTitle("Save Clustering Config");
        nameDialog.setHeaderText("Enter a name for this configuration:");
        nameDialog.initOwner(owner);
        var result = nameDialog.showAndWait();
        if (result.isEmpty() || result.get().trim().isEmpty()) return;

        try {
            String requested = result.get().trim();
            var ifExists = FilenameSanitizer.IfExists.REFUSE;
            String taken = ClusteringConfigManager.takenConfigName(project, requested);
            if (taken != null) {
                var choice = SaveConflictPrompt.ask(owner, "Replace Saved Config",
                        "A saved configuration", taken,
                        ClusteringConfigManager.freeConfigName(project, requested));
                if (choice.isEmpty()) return;
                ifExists = choice.get();
            }
            String configName = ClusteringConfigManager.saveConfig(project, requested, config,
                    ifExists);
            Dialogs.showInfoNotification("QPCAT", "Config saved as '" + configName + "'");
            OperationLogger.getInstance().logEvent("CONFIG SAVED",
                    "Saved clustering config '" + configName + "' ("
                    + config.getAlgorithm().getDisplayName() + ", "
                    + config.getSelectedMeasurements().size() + " markers)");
        } catch (Exception e) {
            logger.error("Failed to save config", e);
            UserErrors.notify(logger, "QPCAT",
                    "Failed to save config: " + e.getMessage());
        }
    }

    private void loadConfig() {
        Project<BufferedImage> project = qupath.getProject();
        if (project == null) {
            Dialogs.showWarningNotification("QPCAT",
                    "A project must be open to load configs.");
            return;
        }

        try {
            if (ClusteringConfigManager.listConfigs(project).isEmpty()) {
                Dialogs.showWarningNotification("QPCAT", "No saved configs found.");
                return;
            }

            var result = new SavedItemChooser(owner, "Load Clustering Config",
                    "Select a saved configuration:", "configuration", "Delete Clustering Config",
                    () -> ClusteringConfigManager.listConfigs(project),
                    name -> {
                        boolean deleted = ClusteringConfigManager.deleteConfig(project, name);
                        if (deleted) {
                            OperationLogger.getInstance().logEvent("CONFIG DELETED",
                                    "Deleted clustering config '" + name + "'");
                        }
                        return deleted;
                    }).showAndWait();
            if (result.isEmpty()) return;

            String configName = result.get();
            ClusteringConfig config = ClusteringConfigManager.loadConfig(project, configName);
            applyConfig(config);
            Dialogs.showInfoNotification("QPCAT",
                    "Config loaded: " + configName);
            OperationLogger.getInstance().logEvent("CONFIG LOADED",
                    "Loaded clustering config '" + configName + "' ("
                    + config.getAlgorithm().getDisplayName() + ", "
                    + config.getSelectedMeasurements().size() + " markers)");
        } catch (Exception e) {
            logger.error("Failed to load config", e);
            UserErrors.notify(logger, "QPCAT",
                    "Failed to load config: " + e.getMessage());
        }
    }

    /**
     * Re-apply the settings of the last run, so the dialog opens where it was left.
     * <p>
     * The dialog is built fresh on every open, so before this every control that was not
     * backed by a preference reverted to its hard-coded default -- a KMeans run reopened
     * as Leiden. Rather than a preference per control, the last run's config is stored
     * whole and replayed through {@link #applyConfig(ClusteringConfig)}, the same path
     * "Load Config from file..." uses, so every setting that a saved config round-trips
     * is restored here too.
     * <p>
     * Only in the standard clustering mode: sub-clustering and "analyze current
     * classifications" are answering a different question, and one of them has no
     * algorithm section at all.
     */
    private void restoreLastRunSettings() {
        try {
            ClusteringConfig last = ClusteringConfigManager.loadLastRun(
                    qupath.getProject(), mode.settingsKey());
            if (last != null) {
                applyConfig(last);
            }
        } catch (RuntimeException e) {
            // Never let a stale or incompatible stored config stop the dialog opening.
            logger.debug("Could not restore the last run's settings: {}", e.getMessage());
        }
    }

    /**
     * Remember a config that is about to run, for the next time the dialog opens.
     * Stored with the project, so measurement and image names are read back in
     * the project they were chosen in.
     */
    private void rememberLastRunSettings(ClusteringConfig config) {
        ClusteringConfigManager.saveLastRun(qupath.getProject(), mode.settingsKey(), config);
    }

    /**
     * What to tell the user when a config asked for a Harmony version this platform
     * does not offer.
     *
     * @param config      the config being applied
     * @param fastOffered whether the dialog lists the fast version
     * @return the note, or null when the requested version will run
     */
    static String harmonyFallbackNote(ClusteringConfig config, boolean fastOffered) {
        if (fastOffered || !config.isEnableBatchCorrection()
                || !ClusteringConfig.HARMONYPY_FAST.equals(config.getHarmonyVersion())) {
            return null;
        }
        return "These settings used harmonypy " + ClusteringConfig.HARMONYPY_FAST
                + ", which has no Windows build. Using harmonypy "
                + ClusteringConfig.HARMONYPY_PORTABLE
                + " instead, so the corrected values and clusters can differ.";
    }

    private void applyConfig(ClusteringConfig config) {
        // Algorithm. Not in "analyze current classifications": the algorithm
        // there is always EXISTING, the combo is built but never shown, and
        // pushing a stored value into it would only give effectiveAlgorithm
        // something wrong to ignore.
        if (mode != RunMode.ANALYZE_EXISTING && config.getAlgorithm() != null) {
            algorithmCombo.setValue(config.getAlgorithm());
            updateAlgorithmParams();
        }

        // Normalization
        if (config.getNormalization() != null) {
            normalizationCombo.setValue(config.getNormalization());
        }

        // Embedding
        if (config.getEmbeddingMethod() != null) {
            embeddingCombo.setValue(config.getEmbeddingMethod());
        }

        // Embedding params
        Map<String, Object> embParams = config.getEmbeddingParams();
        if (embParams != null) {
            // Embedding dimensionality. Restored BEFORE "name" below, because
            // changing this combo rewrites the default embedding name, and the
            // saved name has to be the one that survives.
            // NOTE the key collides: embeddingParams["n_components"] is 2-or-3
            // here, while algorithmParams["n_components"] is GMM's cluster
            // count. Read each from its own map.
            if (embParams.get("n_components") instanceof Number dims) {
                embeddingDimCombo.setValue(dims.intValue() >= 3 ? "3D" : "2D");
            }
            if (embParams.containsKey("n_neighbors")) {
                umapNeighborsSpinner.getValueFactory().setValue(
                        ((Number) embParams.get("n_neighbors")).intValue());
            }
            if (embParams.containsKey("min_dist")) {
                umapMinDistSpinner.getValueFactory().setValue(
                        ((Number) embParams.get("min_dist")).doubleValue());
            }
            if (embParams.get("metric") != null) {
                umapMetricCombo.setValue(String.valueOf(embParams.get("metric")));
            }
            if (embParams.get("name") != null) {
                embeddingNameField.setText(String.valueOf(embParams.get("name")));
            }
            if (embParams.containsKey("perplexity")) {
                tsnePerplexitySpinner.getValueFactory().setValue(
                        ((Number) embParams.get("perplexity")).doubleValue());
            }
            if (embParams.containsKey("learning_rate")) {
                tsneLearningRateSpinner.getValueFactory().setValue(
                        ((Number) embParams.get("learning_rate")).doubleValue());
            }
            // t-SNE iterations may arrive under either key (sklearn renamed it).
            Object iters = embParams.containsKey("n_iter")
                    ? embParams.get("n_iter") : embParams.get("max_iter");
            if (iters instanceof Number) {
                tsneIterationsSpinner.getValueFactory().setValue(((Number) iters).intValue());
            }
            if (embParams.containsKey("early_exaggeration")) {
                tsneEarlyExaggerationSpinner.getValueFactory().setValue(
                        ((Number) embParams.get("early_exaggeration")).doubleValue());
            }
            if (embParams.containsKey("random_state")) {
                embeddingSeedSpinner.getValueFactory().setValue(
                        ((Number) embParams.get("random_state")).intValue());
            }
        }
        embeddingModeCombo.setValue(embeddingModeLabel(config.getEmbeddingExecutionMode()));

        Map<String, Object> algoParams = config.getAlgorithmParams();
        if (algoParams != null) {
            if (algoParams.containsKey("n_neighbors")) {
                leidenNeighborsSpinner.getValueFactory().setValue(
                        ((Number) algoParams.get("n_neighbors")).intValue());
            }
            if (algoParams.containsKey("resolution")) {
                leidenResolutionSpinner.getValueFactory().setValue(
                        ((Number) algoParams.get("resolution")).doubleValue());
            }
            if (algoParams.containsKey("n_clusters")) {
                kmeansClusterSpinner.getValueFactory().setValue(
                        ((Number) algoParams.get("n_clusters")).intValue());
            }
            if (algoParams.containsKey("min_cluster_size")) {
                hdbscanMinClusterSpinner.getValueFactory().setValue(
                        ((Number) algoParams.get("min_cluster_size")).intValue());
            }
            if (algoParams.containsKey("min_samples")) {
                hdbscanMinSamplesSpinner.getValueFactory().setValue(
                        ((Number) algoParams.get("min_samples")).intValue());
            }
            if (algoParams.containsKey("cluster_selection_method")) {
                hdbscanSelectionCombo.setValue(
                        "leaf".equals(String.valueOf(algoParams.get("cluster_selection_method")))
                                ? HDBSCAN_SELECTION_LEAF : HDBSCAN_SELECTION_EOM);
            }
            if (algoParams.containsKey("n_components")) {
                kmeansClusterSpinner.getValueFactory().setValue(
                        ((Number) algoParams.get("n_components")).intValue());
            }
            if (algoParams.containsKey("linkage")) {
                aggLinkageCombo.setValue((String) algoParams.get("linkage"));
            }
            if (algoParams.containsKey("lambda_param")) {
                banksyLambdaSpinner.getValueFactory().setValue(
                        ((Number) algoParams.get("lambda_param")).doubleValue());
            }
            if (algoParams.containsKey("k_geom")) {
                banksyKGeomSpinner.getValueFactory().setValue(
                        ((Number) algoParams.get("k_geom")).intValue());
            }
        }

        // Analysis options
        generatePlotsCheck.setSelected(config.isGeneratePlots());
        spatialAnalysisCheck.setSelected(config.isEnableSpatialAnalysis());
        if (coOccMatrixRadiusSpinner != null) {
            coOccMatrixRadiusSpinner.setValue(config.getCoOccurrenceMatrixRadius());
        }
        spatialSmoothingCheck.setSelected(config.isEnableSpatialSmoothing());
        smoothingIterationsSpinner.getValueFactory().setValue(config.getSpatialSmoothingIterations());
        // A config written before this option existed records no choice; leave it
        // OFF so reloading it reproduces the original clusters rather than
        // silently switching on a step that changes labels.
        pcaPrecursorCheck.setSelected(config.isPcaPrecursor());
        batchCorrectionCheck.setSelected(config.isEnableBatchCorrection());
        pagaCheck.setSelected(config.isComputePaga());
        if (config.getStabilityRepeats() > 0 && !stabilityCheck.isDisabled()) {
            stabilityRepeatsSpinner.getValueFactory().setValue(config.getStabilityRepeats());
            stabilityCheck.setSelected(true);
        } else {
            stabilityCheck.setSelected(false);
        }
        compareClassesCheck.setSelected(config.isCompareWithClasses()
                && !compareClassesCheck.isDisabled());
        List<Double> resolutions = config.getCompareResolutions();
        compareResolutionsCheck.setSelected(!resolutions.isEmpty()
                && !compareResolutionsCheck.isDisabled());
        compareResolutionsField.setText(resolutions.isEmpty() ? DEFAULT_COMPARE_RESOLUTIONS
                : ClusteringConfig.formatResolutions(resolutions));
        areasSection.setAreaLevels(config.getAreaLevels());
        batchKeyCombo.setValue(
                ClusteringConfig.BATCH_KEY_AREAS.equals(config.getBatchKey())
                        ? BATCH_KEY_AREAS_LABEL : BATCH_KEY_IMAGES_LABEL);
        // A config saved on Linux or macOS with the fast version falls back to the
        // portable one on Windows, where the fast one is not offered.
        boolean fastOffered = harmonyVersionCombo.getItems().contains(HARMONY_FAST_LABEL);
        harmonyVersionCombo.setValue(
                ClusteringConfig.HARMONYPY_FAST.equals(config.getHarmonyVersion()) && fastOffered
                        ? HARMONY_FAST_LABEL : HARMONY_PORTABLE_LABEL);
        String harmonyFallback = harmonyFallbackNote(config, fastOffered);
        if (harmonyFallback != null) {
            logger.warn(harmonyFallback);
            Dialogs.showWarningNotification("QPCAT", harmonyFallback);
        }

        // Spatial statistics expansion (v1) -- the saved-config schema may
        // pre-date these fields; the ClusteringConfig defaults cover that case.
        String gtype = config.getSpatialGraphType();
        if ("radius".equals(gtype)) {
            spatialGraphTypeCombo.setValue("Radius");
        } else if ("delaunay".equals(gtype)) {
            spatialGraphTypeCombo.setValue("Delaunay");
        } else {
            spatialGraphTypeCombo.setValue("kNN");
        }
        spatialGraphKSpinner.getValueFactory().setValue(config.getSpatialGraphK());
        spatialGraphRadiusSpinner.setValue(config.getSpatialGraphRadius());
        spatialGraphDelaunayMaxEdgeSpinner.setValue(config.getSpatialGraphDelaunayMaxEdge());
        enableRipleyCheck.setSelected(config.isEnableRipley());
        enableGearyCheck.setSelected(config.isEnableGeary());
        enableCoOccPairwiseCheck.setSelected(config.isEnableCoOccurrencePairwise());
        enableCoOccOneVsRestCheck.setSelected(config.isEnableCoOccurrenceOneVsRest());

        // Spatial graph overlay
        pushConnectionsCheck.setSelected(config.isPushConnectionsToViewer());
        if (config.getConnectionsPromptThreshold() > 0) {
            connectionsPromptThresholdSpinner.getValueFactory().setValue(
                    config.getConnectionsPromptThreshold());
        }
        spatialGraphDelaunayMaxEdgeUmSpinner.setValue(config.getDelaunayMaxEdgeUm());
        writeNodeMeasurementsCheck.setSelected(config.isWriteNodeMeasurements());
        writeComponentMeasurementsCheck.setSelected(config.isWriteComponentMeasurements());
        limitEdgesBySameClassCheck.setSelected(config.isLimitEdgesBySameClass());

        // Scope. Restored AFTER the mode defaults ran (sub-clustering and
        // analyze-existing both open on the whole project), so an explicit
        // choice the user made last time wins over the default -- but only
        // their choice, not an empty stored value.
        if (scopeSection != null) {
            scopeSection.restoreScope(config.isClusterEntireProject(),
                    config.getScopeImageIds(), config.getScopeImageNames());
        }

        restoreClassSubset(config);

        // Measurements - select matching items
        List<String> configMeasurements = config.getSelectedMeasurements();
        if (configMeasurements != null && !configMeasurements.isEmpty()) {
            measurementPane.setSelected(configMeasurements);
        }
        updatePreflight();
    }

    /**
     * True if {@code prefix}1 already exists on the cells in scope: the open image's,
     * or for a project scope, any image read for the class list.
     */
    private boolean embeddingColumnsExistInScope(String prefix) {
        if (scopeSection != null && !scopeSection.isCurrentImage()) {
            Set<String> known = scopeMeasurementNames;
            return known != null && known.contains(prefix + "1");
        }
        var imageData = qupath.getImageData();
        if (imageData == null) return false;
        var dets = imageData.getHierarchy().getDetectionObjects();
        if (dets.isEmpty()) return false;
        return MeasurementExtractor.getAllMeasurements(dets).contains(prefix + "1");
    }


    /**
     * Confirms replacing existing classifications, or returns true when there
     * is nothing to replace.
     * <p>
     * For a project scope the images are not opened just to count -- that would
     * mean reading every image to write a dialog -- so the prompt states the
     * consequence without a count, exactly as the phenotyping dialog does.
     * For the current image the count is cheap and worth showing, because
     * "1,203 of 45,000" reads very differently from "45,000 of 45,000".
     */
    /** True when a sub-cluster run needs scope-wide counts it does not yet hold. */
    /**
     * How many of {@code entries} hold a cell the class subset keeps, from the last
     * class-list read; null when that read did not cover every entry.
     */
    private Integer imagesHoldingClasses(List<ProjectImageEntry<BufferedImage>> entries,
                                         ClusteringConfig config) {
        Map<String, Set<String>> known = classesByEntry;
        if (known == null) return null;
        Set<String> wanted = config.getIncludedClasses() == null
                ? Set.of() : new HashSet<>(config.getIncludedClasses());
        int holding = 0;
        for (ProjectImageEntry<BufferedImage> entry : entries) {
            Set<String> classes = known.get(entry.getID());
            if (classes == null) return null;
            boolean any = classes.stream().anyMatch(c -> c == null
                    ? config.isIncludeUnclassified() : wanted.contains(c));
            if (any) holding++;
        }
        return holding;
    }

    private boolean needsSubclusterCount(List<ProjectImageEntry<BufferedImage>> subsetEntries) {
        if (mode != RunMode.SUBCLUSTER || pendingSubclusterCounts != null) {
            return false;
        }
        return scopeSection.isAllImages() || subsetEntries != null;
    }

    /**
     * Count the parent class across the scope off the FX thread, then re-enter
     * {@link #runClustering()} with the counts in hand.
     *
     * <p>Re-entering rather than restructuring the run: everything before the
     * confirmation only reads UI state, so running it twice costs nothing and
     * leaves the long, heavily-used clustering path untouched.
     */
    private void countSubclusterCellsThenRerun(
            List<ProjectImageEntry<BufferedImage>> subsetEntries) {
        Project<BufferedImage> project = qupath.getProject();
        List<ProjectImageEntry<BufferedImage>> entries = (subsetEntries != null)
                ? subsetEntries
                : (project != null ? project.getImageList() : List.<ProjectImageEntry<BufferedImage>>of());

        runButton.setDisable(true);
        progressBar.setProgress(-1);
        progressBar.setVisible(true);
        statusLabel.setText("Counting '" + subclusterParentClass + "' cells in "
                + entries.size() + " image(s)...");

        Thread t = new Thread(() -> {
            Map<ProjectImageEntry<BufferedImage>, Integer> counts;
            try {
                counts = new ClusteringWorkflow(qupath)
                        .countCellsWithClass(entries, subclusterParentClass);
            } catch (Exception e) {
                // Restore the dialog rather than leaving Run disabled forever with
                // a spinner that never stops.
                logger.error("Could not count '{}' cells", subclusterParentClass, e);
                Platform.runLater(() -> {
                    runButton.setDisable(false);
                    progressBar.setVisible(false);
                    statusLabel.setText("");
                    UserErrors.notify(logger, "QPCAT",
                            "Could not count cells classified as '" + subclusterParentClass
                            + "': " + e.getMessage());
                });
                return;
            }
            Platform.runLater(() -> {
                runButton.setDisable(false);
                progressBar.setVisible(false);
                statusLabel.setText("");
                pendingSubclusterCounts = counts;
                runClustering();
            });
        }, "QPCAT-SubclusterCount");
        t.setDaemon(true);
        t.start();
    }

    private boolean confirmClassificationOverwrite(
            List<ProjectImageEntry<BufferedImage>> subsetEntries, ClusteringConfig config) {
        boolean projectScope = scopeSection.isAllImages() || subsetEntries != null;

        if (mode == RunMode.ANALYZE_EXISTING) {
            // Nothing is written by this mode, so there is nothing to confirm.
            // Prompting anyway would teach users to click through a warning that
            // does not apply, which is how a real one gets clicked through too.
            return true;
        }
        if (mode == RunMode.SUBCLUSTER) {
            // Sub-clustering only rewrites cells that already carry the parent
            // class, so name that class rather than warning about "ALL
            // classifications". Matching is by class NAME, so an image whose cells
            // got that name from something other than this QP-CAT result would be
            // rewritten too -- hence the real per-image counts below rather than
            // "up to N images", which reads as a bound and hides the true scope.
            if (projectScope) {
                Project<BufferedImage> project = qupath.getProject();
                List<ProjectImageEntry<BufferedImage>> entries = (subsetEntries != null)
                        ? subsetEntries
                        : (project != null ? project.getImageList() : List.of());
                var counts = pendingSubclusterCounts != null
                        ? pendingSubclusterCounts
                        : new ClusteringWorkflow(qupath)
                                .countCellsWithClass(entries, subclusterParentClass);
                // Consumed either way: a later Run must see today's counts, not these.
                pendingSubclusterCounts = null;
                if (counts.isEmpty()) {
                    Dialogs.showWarningNotification("QPCAT",
                            "No cells classified as '" + subclusterParentClass
                            + "' in any of the " + entries.size() + " selected image(s).");
                    return false;
                }
                long totalCells = counts.values().stream().mapToLong(Integer::longValue).sum();
                StringBuilder perImage = new StringBuilder();
                counts.entrySet().stream().limit(10).forEach(en -> perImage
                        .append("\n  - ").append(en.getKey().getImageName())
                        .append(": ").append(en.getValue()).append(" cell(s)"));
                if (counts.size() > 10) {
                    perImage.append("\n  - ... and ").append(counts.size() - 10)
                            .append(" more image(s)");
                }
                return Dialogs.showConfirmDialog("QPCAT - sub-cluster?",
                        totalCells + " cell(s) classified as '" + subclusterParentClass
                        + "' in " + counts.size() + " of " + entries.size()
                        + " selected image(s) will be re-clustered into '"
                        + subclusterParentClass + ".0', '" + subclusterParentClass
                        + ".1', etc., replacing that classification on those cells."
                        + perImage + "\n\nResults are saved back to each image. Continue?");
            }
            var imageData = qupath.getImageData();
            if (imageData == null) {
                return true;
            }
            long matching = imageData.getHierarchy().getDetectionObjects().stream()
                    .filter(d -> d.getPathClass() != null
                            && d.getPathClass().toString().equals(subclusterParentClass))
                    .count();
            if (matching == 0) {
                Dialogs.showWarningNotification("QPCAT",
                        "No cells on this image are classified as '"
                        + subclusterParentClass + "'.");
                return false;
            }
            return Dialogs.showConfirmDialog("QPCAT - sub-cluster?",
                    matching + " cell(s) classified as '" + subclusterParentClass
                    + "' will be re-clustered into '" + subclusterParentClass + ".0', '"
                    + subclusterParentClass + ".1', etc., replacing that classification "
                    + "on those cells. Continue?");
        }

        if (projectScope) {
            int n = subsetEntries != null ? subsetEntries.size()
                    : (qupath.getProject() != null ? qupath.getProject().getImageList().size() : 0);
            String what = config != null && config.isClassSubsetActive()
                    ? "Only cells in " + config.describeClassSubset() + " enter this run. "
                            + "Their classification will be REPLACED by the cluster label; "
                            + "every other cell keeps its own. The results are saved back "
                            + "to each image. This cannot be undone."
                    : "Cluster labels are written as each cell's classification, so any "
                            + "existing classification in these images will be REPLACED and "
                            + "the results saved back to each image. This cannot be undone.";
            List<ProjectImageEntry<BufferedImage>> scoped = subsetEntries != null ? subsetEntries
                    : (qupath.getProject() != null ? qupath.getProject().getImageList() : List.of());
            Integer holding = config != null && config.isClassSubsetActive()
                    ? imagesHoldingClasses(scoped, config) : null;
            String question = holding == null || holding == n
                    ? "Cluster " + n + " project image(s)?"
                    : "Cluster " + holding + " of " + n + " project image(s)? The other "
                            + (n - holding) + " hold none of the chosen classes and are skipped.";
            return Dialogs.showConfirmDialog("QPCAT - replace classifications?",
                    question + "\n\n" + what);
        }

        var imageData = qupath.getImageData();
        if (imageData == null) {
            return true;
        }
        String message = replaceMessage(imageData.getHierarchy().getDetectionObjects(), config);
        return message == null
                || Dialogs.showConfirmDialog("QPCAT - replace classifications?", message);
    }

    /**
     * The current-image confirmation, or null when no classification would be replaced.
     * Counts only the cells that enter the run: with a class restriction the others are
     * never relabelled, and warning about them would misstate what Run does.
     */
    static String replaceMessage(Collection<PathObject> dets, ClusteringConfig config) {
        boolean restricted = config != null && config.isClassSubsetActive();
        List<PathObject> entering = restricted
                ? DetectionSelector.selectClasses(dets, config.getIncludedClasses(),
                        config.isIncludeUnclassified()).getObjects()
                : new ArrayList<>(dets);
        long classified = entering.stream()
                .filter(d -> d.getPathClass() != null
                        && d.getPathClass() != PathClass.getNullClass())
                .count();
        if (classified == 0) {
            return null;
        }
        // Name the classes being replaced. "Cluster 0, Cluster 1" is obviously a
        // re-run; "Tumor, Stroma" is the case worth stopping for.
        var names = new java.util.LinkedHashSet<String>();
        for (PathObject d : entering) {
            PathClass pc = d.getPathClass();
            if (pc != null && pc != PathClass.getNullClass()) {
                names.add(pc.toString());
                if (names.size() >= 6) break;
            }
        }
        String shown = String.join(", ", names);
        if (names.size() >= 6) {
            shown += ", ...";
        }
        String text = String.format("%,d of %,d detections already have a classification (%s).%n%n"
                + "Cluster labels are written as the classification, so these will be "
                + "REPLACED.", classified, entering.size(), shown);
        if (restricted) {
            text = String.format("%,d of %,d detections enter this run (%s). ",
                    entering.size(), dets.size(), config.describeClassSubset()) + text
                    + String.format(" The other %,d keep their classification.",
                            dets.size() - entering.size());
        }
        return text + " Continue?";
    }

    private void runClustering() {
        ClusteringConfig config = buildConfig();
        if (config == null) return;
        rememberLastRunSettings(config);

        // Resolve the image set for the "Specific images..." scope up front so
        // we can validate before kicking off the background run.
        final List<ProjectImageEntry<BufferedImage>> subsetEntries;
        if (scopeSection.isSpecificImages()) {
            if (scopeSection.isSpecificButEmpty()) {
                Dialogs.showWarningNotification("QPCAT",
                        "No images chosen. Click \"Choose images...\" to pick a subset.");
                return;
            }
            subsetEntries = scopeSection.resolveEntries();
        } else {
            subsetEntries = null;
        }

        // Warn before replacing existing classifications. Cluster labels are
        // written as the PathClass, so ANY earlier classification on these
        // cells -- a previous clustering run, phenotyping, a hand-drawn
        // classifier -- is overwritten. Mirrors the same confirmation the
        // phenotyping dialog has always shown, which clustering lacked.
        // The ticked classes, read on the FX thread before the run thread starts.
        final Set<String> chosenClasses =
                mode == RunMode.ANALYZE_EXISTING ? includedClasses() : null;
        if (mode == RunMode.ANALYZE_EXISTING && chosenClasses != null && chosenClasses.isEmpty()) {
            Dialogs.showWarningNotification("QPCAT",
                    "Tick at least one classification to analyze.");
            return;
        }

        // The sub-cluster confirmation reports real per-image counts, which means
        // opening every image in scope. Project scope is now the DEFAULT for a
        // sub-cluster, so doing that inline would freeze the dialog on every Run
        // click with nothing on screen saying why.
        if (needsSubclusterCount(subsetEntries)) {
            countSubclusterCellsThenRerun(subsetEntries);
            return;
        }

        if (!confirmClassificationOverwrite(subsetEntries, config)) {
            return;
        }

        // Warn before overwriting existing embedding coordinate columns. Not in
        // ANALYZE_EXISTING: that mode applies nothing to the objects, so no column
        // is overwritten and the prompt would be a false alarm.
        if (mode != RunMode.ANALYZE_EXISTING
                && config.getEmbeddingMethod() != EmbeddingMethod.NONE) {
            String embName = config.getEmbeddingParams() == null ? null
                    : (String) config.getEmbeddingParams().get("name");
            String prefix = ResultApplier.getEmbeddingPrefix(
                    config.getEmbeddingMethod().getId(), embName);
            String collision = ResultApplier.embeddingNameCollision(embName,
                    config.getEmbeddingMethod().getId(), this::embeddingColumnsExistInScope);
            if (collision != null) {
                Dialogs.showWarningNotification("QPCAT", collision);
                return;
            }
            if (embeddingColumnsExistInScope(prefix)) {
                boolean ok = Dialogs.showConfirmDialog("QPCAT - overwrite coordinates?",
                        prefix + "1 / " + prefix + "2 already exist on these cells and will be "
                        + "overwritten. Continue?\n\nTo keep both, cancel and set a different "
                        + "embedding Name.");
                if (!ok) return;
            }
        }

        // Persist spatial graph parameters so the dialog round-trips with
        // the Preferences UI. Per-statistic toggles are per-run, not
        // persisted (matches the existing spatialAnalysisCheck contract).
        QpcatPreferences.setSpatialGraphType(
                config.getSpatialGraphType());
        QpcatPreferences.setSpatialGraphK(
                config.getSpatialGraphK());
        QpcatPreferences.setSpatialGraphRadius(
                config.getSpatialGraphRadius());
        QpcatPreferences.setSpatialGraphDelaunayMaxEdge(
                config.getSpatialGraphDelaunayMaxEdge());

        // Disable UI during run; show the phase checklist + Cancel.
        setRunActive(true);
        progressBar.setProgress(-1);  // Indeterminate overall hint
        phasePane.configure(expectedPhases(config));

        Runnable clusterWork = () -> {
            try {
                ClusteringWorkflow workflow = new ClusteringWorkflow(qupath);
                activeWorkflow = workflow;
                Consumer<String> progress = msg -> Platform.runLater(() -> statusLabel.setText(msg));
                // Phase tokens advance the checklist on a channel separate from the
                // status text, so the user-facing message stays clean for every
                // consumer (this dialog, "Map cells in 2D", the YAML batch).
                workflow.setPhaseCallback(token ->
                        Platform.runLater(() -> phasePane.advanceTo(token)));
                // Determinate progress: drive the bar from the Python phase
                // fractions so it advances through the run instead of bouncing
                // indefinitely. The first fraction flips it from indeterminate.
                workflow.setProgressFractionCallback(frac ->
                        Platform.runLater(() -> progressBar.setProgress(frac)));
                // Spatial-stats time estimate + skip/cancel prompt (single-image
                // path). Runs the probe, then asks the user what to do.
                workflow.setSpatialEstimateDecider(est -> askSpatialEstimate(est));
                workflow.setInputNoticeDecider(this::askInputNotices);
                ClusteringResult result;
                // The clustered image scope, threaded to the results dialog so the
                // "3D View" tab reads exactly those images (no picker). null == the
                // single current image (the 3D pane falls back to the current image).
                final List<ProjectImageEntry<BufferedImage>> clusteredScope;

                // Sub-cluster completion messaging: whether the run was
                // project-wide (in which case each image was already saved) and
                // how many images the requested scope covered.
                int subclusterScopeImages = 1;
                boolean subclusterProjectWide = false;

                if (mode == RunMode.ANALYZE_EXISTING) {
                    // Read-only: the labels come from the classes already on the
                    // cells. Nothing is written back, which is why this path never
                    // touches ResultApplier.
                    List<ProjectImageEntry<BufferedImage>> entries = null;
                    if (config.isClusterEntireProject()) {
                        Project<BufferedImage> project = qupath.getProject();
                        if (project == null) {
                            throw new Exception("No project is open.");
                        }
                        entries = (subsetEntries != null)
                                ? subsetEntries : project.getImageList();
                    }
                    clusteredScope = entries;
                    result = workflow.runExistingLabelAnalysis(
                            config, entries, chosenClasses, progress);
                } else if (mode == RunMode.SUBCLUSTER && config.isClusterEntireProject()) {
                    // Project-wide sub-cluster: pool the parent class's cells across
                    // the selected images, re-cluster once so the sub-labels are
                    // comparable, then relabel and save each image.
                    Project<BufferedImage> project = qupath.getProject();
                    if (project == null) {
                        throw new Exception("No project is open.");
                    }
                    List<ProjectImageEntry<BufferedImage>> entries =
                            (subsetEntries != null) ? subsetEntries : project.getImageList();
                    subclusterScopeImages = entries.size();
                    subclusterProjectWide = true;
                    clusteredScope = entries;
                    result = workflow.runProjectSubclustering(
                            subclusterParentClass, entries, subclusterSourceResult,
                            config, progress);
                } else if (mode == RunMode.SUBCLUSTER) {
                    // Single-image sub-cluster: relabel the open image in place.
                    clusteredScope = null;
                    result = workflow.runSubclustering(
                            subclusterParentClass, subclusterSourceResult, config, progress);
                } else if (config.isClusterEntireProject()) {
                    // Multi-image project clustering: all images, or just the
                    // chosen subset under the "Specific images..." scope.
                    Project<BufferedImage> project = qupath.getProject();
                    if (project == null) {
                        throw new Exception("No project is open.");
                    }
                    List<ProjectImageEntry<BufferedImage>> entries =
                            (subsetEntries != null) ? subsetEntries : project.getImageList();
                    clusteredScope = entries;
                    result = workflow.runProjectClustering(entries, config, progress);
                } else {
                    // Single-image clustering
                    clusteredScope = null;
                    result = workflow.runClustering(config, progress);
                }

                final ClusteringResult finalResult = result;
                final int finalScopeImages = subclusterScopeImages;
                final boolean finalProjectWide = subclusterProjectWide;
                Platform.runLater(() -> {
                    progressBar.setProgress(1.0);
                    phasePane.complete();
                    setRunActive(false);
                    activeWorkflow = null;

                    if (subclusterParentClass != null) {
                        String scopeNote = finalProjectWide
                                ? " across up to " + finalScopeImages + " project image(s)"
                                : "";
                        // The project path already saved every processed image; the
                        // single-image path only relabels the open ImageData, so that
                        // one still needs a project save to persist the classes.
                        String persistNote = finalProjectWide
                                ? "Results were saved to each processed image."
                                : "Save the project to persist the new classes.";
                        String savedNote = finalResult.getSavedName() != null
                                ? " Saved as '" + finalResult.getSavedName()
                                        + "' -- rename or merge via \"Manage Clusters\"."
                                : "";
                        statusLabel.setText("Complete: " + finalResult.getNClusters()
                                + " sub-clusters of '" + subclusterParentClass + "'" + scopeNote);
                        Dialogs.showInfoNotification("QPCAT",
                                "Sub-clustering complete: " + finalResult.getNClusters()
                                + " sub-clusters of '" + subclusterParentClass + "'" + scopeNote
                                + " (labels '" + subclusterParentClass + ".0', '"
                                + subclusterParentClass + ".1', ...). " + persistNote + savedNote);
                    } else {
                        statusLabel.setText("Complete: " + finalResult.clusterCountText()
                                + ", " + finalResult.getNCells() + " cells");
                        Dialogs.showInfoNotification("QPCAT",
                                "Clustering complete: " + finalResult.clusterCountText()
                                + " found.");
                    }

                    // Always open the results interface so the run is
                    // inspectable -- even a bare clustering (no plots / spatial
                    // stats) now opens, since the result was auto-saved and is
                    // reloadable via "View Past Results".
                    showResultsDialog(finalResult, clusteredScope);
                    // The run rewrote classifications, so the class list is stale.
                    refreshClassifications();

                    // Only on SUCCESS, and only after the results window exists:
                    // a canceled or failed run leaves the dialog up, because the
                    // settings that produced it are what you want to change.
                    if (QpcatPreferences.isCloseDialogAfterRun() && settingsDialog != null) {
                        closingAfterRun = true;
                        settingsDialog.close();
                    }
                });
            } catch (Exception e) {
                // Cancellation is not a failure: nothing was written to objects.
                ClusteringWorkflow wf = activeWorkflow;
                if (wf != null && wf.wasCancelled()) {
                    logger.info("Clustering canceled by user; no measurements applied.");
                    Platform.runLater(() -> {
                        setRunActive(false);
                        activeWorkflow = null;
                        statusLabel.setText("Canceled -- no measurements were applied.");
                        Dialogs.showInfoNotification("QPCAT",
                                "Clustering canceled. No measurements were added to the objects.");
                    });
                    return;
                }
                logger.error("Clustering failed", e);
                // Best-effort input count for the audit log: the current image's
                // detection count (the common single-image case). A hardcoded 0
                // would read as "no data" and obscure diagnosis of failures on
                // real inputs.
                int inputCells = 0;
                try {
                    var failImageData = qupath.getImageData();
                    if (failImageData != null) {
                        inputCells = failImageData.getHierarchy().getDetectionObjects().size();
                    }
                } catch (Exception ignored) {
                    // leave inputCells = 0 if the count cannot be read
                }
                OperationLogger.getInstance().logFailure("CLUSTERING",
                        OperationLogger.clusteringParams(
                                config.getAlgorithm().getDisplayName(),
                                config.getAlgorithmParams(),
                                config.getNormalization().getId(),
                                config.getEmbeddingMethod().getId(),
                                config.getSelectedMeasurements().size(),
                                inputCells, config.isEnableSpatialAnalysis(),
                                ClusteringWorkflow.auditBatchCorrection(config, null)),
                        e.getMessage(), -1);
                Platform.runLater(() -> {
                    progressBar.setProgress(0);
                    setRunActive(false);
                    activeWorkflow = null;
                    if (e instanceof PixelSizes.MissingPixelSizeException) {
                        statusLabel.setText("Not run: an image has no pixel size.");
                        UserErrors.show(logger, "QP-CAT clustering: pixel size needed",
                                e.getMessage());
                        return;
                    }
                    statusLabel.setText("Error: " + e.getMessage());
                    UserErrors.notify(logger, "QPCAT",
                            "Clustering failed: " + e.getMessage());
                });
            }
        };
        // The handlers above report an Exception themselves. BackgroundJob covers what they
        // cannot: an Error, or a failure inside one of them, still ends the run in the dialog.
        BackgroundJob.start("QPCAT-Run", logger, () -> {
            clusterWork.run();
            return JobOutcome.ok();
        }, outcome -> {
            if (outcome.status() != JobOutcome.Status.FAILED) return;
            progressBar.setProgress(0);
            setRunActive(false);
            activeWorkflow = null;
            statusLabel.setText("Error: " + outcome.reason());
            UserErrors.notify(logger, "QPCAT", "Clustering failed: " + outcome.reason());
        });
    }

    /**
     * Show the spatial-stats time estimate and ask whether to run them, skip
     * them, or cancel the whole run. Called from the workflow's background
     * thread; shows a modal dialog on the FX thread and blocks for the choice.
     */
    /**
     * The run's non-spatial costs, for the spatial-estimate prompt. Empty when
     * there are none -- the prompt should not grow a heading with nothing under it.
     */
    private String otherRunCosts() {
        try {
            ClusteringConfig cfg = buildConfig(false);
            if (cfg == null) {
                return "";
            }
            java.util.List<String> costs = RunCostSummary.describe(cfg);
            costs.removeIf(c -> c.startsWith("Spatial statistics"));
            if (costs.isEmpty()) {
                return "";
            }
            return "Also set for this run:\n  - " + String.join("\n  - ", costs) + "\n";
        } catch (RuntimeException e) {
            logger.debug("Could not summarize run costs for the prompt: {}", e.getMessage());
            return "";
        }
    }

    /** Recompute the pre-run cost line from the current control state. */
    private void refreshRunCostLabel() {
        if (runCostLabel == null) {
            return;
        }
        try {
            ClusteringConfig cfg = buildConfig(false);
            runCostLabel.setText(cfg == null ? "" : RunCostSummary.describeLine(cfg));
        } catch (RuntimeException e) {
            // The dialog is still assembling, or a control is mid-edit. A cost
            // line is advisory; never let it break the dialog.
            logger.debug("Could not refresh the run cost line: {}", e.getMessage());
        }
    }

    private ClusteringWorkflow.SpatialDecision askSpatialEstimate(Double estimateSeconds) {
        // Don't interrupt a run to report a short wait. Below the threshold the
        // prompt is pure friction: the user reads "42 seconds" and clicks Run.
        if (estimateSeconds == null || estimateSeconds.isNaN()
                || estimateSeconds < SPATIAL_PROMPT_MIN_SECONDS) {
            logger.info("Spatial statistics estimated at {} -- running without prompting.",
                    formatDuration(estimateSeconds));
            return ClusteringWorkflow.SpatialDecision.CONTINUE;
        }

        java.util.concurrent.CompletableFuture<ClusteringWorkflow.SpatialDecision> fut =
                new java.util.concurrent.CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
                alert.initOwner(owner);
                alert.setTitle("Spatial statistics");
                alert.setHeaderText("Spatial statistics can be slow on large datasets");
                String body =
                        "Estimated time for the spatial statistics on this dataset: "
                        + formatDuration(estimateSeconds) + ".\n\n"
                        + "These permutation-based statistics scale poorly to very large cell "
                        + "counts. You can run them, skip them (clustering still completes), or "
                        + "cancel the whole run.\n\n"
                        + "You can also press Cancel at any time while it runs -- no measurements "
                        + "are written unless the run finishes.\n\n"
                        + otherRunCosts() + "\n";
                alert.setContentText(body + countdownLine(SPATIAL_PROMPT_TIMEOUT_SECONDS));

                ButtonType run = new ButtonType("Run spatial stats", ButtonBar.ButtonData.OK_DONE);
                ButtonType skip = new ButtonType("Skip spatial stats", ButtonBar.ButtonData.OTHER);
                ButtonType cancel = new ButtonType("Cancel run", ButtonBar.ButtonData.CANCEL_CLOSE);
                alert.getButtonTypes().setAll(run, skip, cancel);

                // Proceed by default. Blocking forever on an unattended run is the
                // worst outcome available here: this prompt fires BEFORE any
                // clustering is submitted, so a run left waiting computes nothing
                // and saves nothing. Someone who walks away wanted the run to
                // happen; the cost of continuing is time, and Cancel stays live
                // for the whole run.
                final int[] remaining = {SPATIAL_PROMPT_TIMEOUT_SECONDS};
                Timeline ticker = new Timeline(new KeyFrame(Duration.seconds(1), ev -> {
                    remaining[0]--;
                    if (remaining[0] > 0) {
                        alert.setContentText(body + countdownLine(remaining[0]));
                        return;
                    }
                    logger.info("Spatial-statistics prompt timed out after {}s with no "
                            + "answer -- continuing with spatial statistics.",
                            SPATIAL_PROMPT_TIMEOUT_SECONDS);
                    fut.complete(ClusteringWorkflow.SpatialDecision.CONTINUE);
                    alert.setResult(run);      // dismiss without re-completing
                    alert.close();
                }));
                ticker.setCycleCount(SPATIAL_PROMPT_TIMEOUT_SECONDS);
                ticker.play();

                var choice = alert.showAndWait();
                ticker.stop();
                if (fut.isDone()) {
                    return;                    // the timeout already decided
                }
                if (choice.isPresent() && choice.get() == run) {
                    fut.complete(ClusteringWorkflow.SpatialDecision.CONTINUE);
                } else if (choice.isPresent() && choice.get() == skip) {
                    fut.complete(ClusteringWorkflow.SpatialDecision.SKIP_SPATIAL);
                } else {
                    fut.complete(ClusteringWorkflow.SpatialDecision.CANCEL);
                }
            } catch (Exception ex) {
                fut.complete(ClusteringWorkflow.SpatialDecision.CANCEL);
            }
        });
        try {
            return fut.get();
        } catch (Exception e) {
            return ClusteringWorkflow.SpatialDecision.CANCEL;
        }
    }

    /** Below this estimate the prompt is not worth interrupting the run for. */
    private static final int SPATIAL_PROMPT_MIN_SECONDS = 120;

    /** How long the prompt waits before proceeding on its own. */
    private static final int SPATIAL_PROMPT_TIMEOUT_SECONDS = 60;

    /**
     * Show what the input audit noticed about the data before any work, and ask
     * whether to go on. Runs on the worker thread and waits for the FX answer;
     * proceeds after {@link #SPATIAL_PROMPT_TIMEOUT_SECONDS} without one, because
     * the notices are kept in the result either way.
     *
     * @param notices the audit's notices, one sentence each
     * @return true to continue, false to cancel the run
     */
    private boolean askInputNotices(List<String> notices) {
        java.util.concurrent.CompletableFuture<Boolean> fut =
                new java.util.concurrent.CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                Alert alert = new Alert(Alert.AlertType.WARNING);
                alert.initOwner(owner);
                alert.setTitle("QP-CAT - Clustering - About the input data");
                alert.setHeaderText("Before clustering: notes about the data");
                String body = "- " + String.join("\n- ", notices) + "\n\nThese notes are saved "
                        + "with the result.\n";
                alert.setContentText(body + countdownLine(SPATIAL_PROMPT_TIMEOUT_SECONDS));
                ButtonType go = new ButtonType("Continue", ButtonBar.ButtonData.OK_DONE);
                ButtonType stop = new ButtonType("Cancel run", ButtonBar.ButtonData.CANCEL_CLOSE);
                alert.getButtonTypes().setAll(go, stop);
                alert.getDialogPane().setPrefWidth(620);
                final int[] remaining = {SPATIAL_PROMPT_TIMEOUT_SECONDS};
                Timeline ticker = new Timeline(new KeyFrame(Duration.seconds(1), ev -> {
                    remaining[0]--;
                    if (remaining[0] > 0) {
                        alert.setContentText(body + countdownLine(remaining[0]));
                        return;
                    }
                    logger.info("Input notes prompt timed out with no answer -- continuing.");
                    fut.complete(true);
                    alert.setResult(go);
                    alert.close();
                }));
                ticker.setCycleCount(SPATIAL_PROMPT_TIMEOUT_SECONDS);
                ticker.play();
                var choice = alert.showAndWait();
                ticker.stop();
                if (!fut.isDone()) {
                    fut.complete(choice.isPresent() && choice.get() == go);
                }
            } catch (Exception ex) {
                logger.warn("Could not show the input notes: {}", ex.getMessage());
                fut.complete(true);
            }
        });
        try {
            return fut.get();
        } catch (Exception e) {
            return false;
        }
    }

    private static String countdownLine(int seconds) {
        return "No answer needed: spatial statistics will start on their own in "
                + seconds + "s, so leaving this open will not stall the run.";
    }

    /** Human-readable duration for the estimate prompt. */
    private static String formatDuration(Double seconds) {
        if (seconds == null || seconds.isNaN() || seconds < 0) {
            return "unknown (could not be estimated)";
        }
        double s = seconds;
        if (s < 1) return "under a second";
        if (s < 90) return Math.round(s) + " seconds";
        double mins = s / 60.0;
        if (mins < 90) return Math.round(mins) + " minutes";
        return String.format("%.1f hours", mins / 60.0);
    }

    /**
     * Embedding measurement names for the 3D view, or null when this result records no
     * prefix (an older save, or a run with no embedding).
     *
     * @param result the result being shown
     * @return {@code {<prefix>1, <prefix>2, <prefix>3}}, or null
     */
    /**
     * Wrap a spatial-stats tab with Copy / Copy CSV / Save CSV.
     * <p>
     * The tables on screen are fixed-width and built for reading: the pairwise
     * co-occurrence table is one column per ordered cluster pair, so the pair labels
     * scroll off the right long before you find the pair you want. CSV is written in long
     * form, one row per observation, so every pair is named on its own row.
     *
     * @param content    the tab's existing content
     * @param rawText    the on-screen text to offer as a plain copy, or null (charts)
     * @param csv        builds the CSV on demand
     * @param fileName   suggested file name for the save dialog
     * @return content plus an export bar
     */
    private static javafx.scene.Node withCsvExport(
            javafx.scene.Node content,
            java.util.function.Supplier<String> rawText,
            java.util.function.Supplier<String> csv,
            String fileName) {
        HBox bar = new HBox(6);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(4, 0, 0, 0));
        if (rawText != null) {
            Button copyText = new Button("Copy text");
            copyText.setTooltip(Tooltips.of("Copy the table exactly as shown, spacing and all."));
            copyText.setOnAction(e -> copyToClipboard(rawText.get()));
            bar.getChildren().add(copyText);
        }
        Button copyCsv = new Button("Copy CSV");
        copyCsv.setTooltip(Tooltips.of(
                "Copy as comma-separated rows, one row per observation, ready to paste\n"
                + "into a spreadsheet."));
        copyCsv.setOnAction(e -> copyToClipboard(csv.get()));
        Button saveCsv = new Button("Save CSV...");
        saveCsv.setTooltip(Tooltips.of("Write these numbers to a .csv file."));
        saveCsv.setOnAction(e -> saveCsvFile(csv.get(), fileName));
        bar.getChildren().addAll(copyCsv, saveCsv);

        VBox box = new VBox(4, content, bar);
        VBox.setVgrow(content, javafx.scene.layout.Priority.ALWAYS);
        return box;
    }

    private static void copyToClipboard(String text) {
        javafx.scene.input.ClipboardContent cc = new javafx.scene.input.ClipboardContent();
        cc.putString(text == null ? "" : text);
        javafx.scene.input.Clipboard.getSystemClipboard().setContent(cc);
    }

    private static void saveCsvFile(String csv, String fileName) {
        javafx.stage.FileChooser fc = new javafx.stage.FileChooser();
        fc.setTitle("Save CSV");
        ExportLocation.seed(fc, QuPathGUI.getInstance(), QpcatPaths.SPATIAL_STATS);
        fc.setInitialFileName(fileName);
        fc.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter("CSV", "*.csv"));
        java.io.File file = fc.showSaveDialog(null);
        if (file == null) {
            return;
        }
        try {
            CsvText.writeCsvFile(file.toPath(), csv);
            ExportLocation.announce(file.getParentFile(), file.getName());
        } catch (java.io.IOException ex) {
            logger.error("Failed to write CSV", ex);
            UserErrors.notify(logger, "QP-CAT", "Could not write CSV: " + ex.getMessage());
        }
    }

    /**
     * Why a cluster can be drawn in several places on an embedding.
     * <p>
     * Clustering runs on the measurements (or their principal components); the
     * embedding is a separate projection made for looking at. Nothing enforces that a
     * cluster maps to one connected blob here, and on one 132k-cell run 7 of 21
     * clusters were genuinely drawn in two separated places. Said on the plot rather
     * than left for the user to discover and mistrust the run over.
     *
     * @param result the result being shown
     * @return a sentence naming the space the clusters were computed in
     */
    private static String clusteringSpaceNote(ClusteringResult result) {
        String space = (result != null && result.getPcaPrecursor() != null
                && !result.getPcaPrecursor().isBlank())
                ? "the principal components of your measurements (" + result.getPcaPrecursor() + ")"
                : "your measurements";
        return "Clusters were computed in " + space + ", NOT from this layout. "
                + "A cluster can therefore appear in more than one place here, and that is "
                + "not a fault in the run. Distances between groups are not meaningful; "
                + "local neighborhoods are.";
    }

    /** True when the run made an embedding with at least three axes. */
    static boolean hasThreeDimensionalEmbedding(ClusteringResult result) {
        double[][] embedding = result == null ? null : result.getEmbedding();
        return embedding != null && embedding.length > 0 && embedding[0].length >= 3;
    }

    private static String[] embeddingAxisNames(ClusteringResult result) {
        String prefix = (result == null) ? null : result.getEmbeddingPrefix();
        if (prefix == null || prefix.isBlank()) {
            return null;
        }
        return new String[] {prefix + "1", prefix + "2", prefix + "3"};
    }

    private void showResultsDialog(ClusteringResult result) {
        showResultsDialog(result, null);
    }

    /**
     * Run-path results dialog: like {@link #showResultsDialog(ClusteringResult)} but also
     * threads the clustered image scope so the "3D View" tab reads exactly those images.
     *
     * @param clusteredEntries the images that were clustered (null == single current image)
     */
    private void showResultsDialog(ClusteringResult result,
                                    List<ProjectImageEntry<BufferedImage>> clusteredEntries) {
        showResultsDialog(qupath.getStage(), qupath, result,
                embeddingCombo.getValue() != null
                        ? embeddingCombo.getValue().getDisplayName() : "Embedding",
                effectiveAlgorithm() != null
                        ? effectiveAlgorithm().getDisplayName() : null,
                normalizationCombo.getValue() != null
                        ? normalizationCombo.getValue().getId() : null,
                null,
                clusteredEntries);
    }

    /**
     * Show the results dialog. Can be called from outside (e.g., View Past Results menu).
     *
     * @param result        the clustering result to display
     * @param embName       embedding method display name (e.g., "UMAP")
     * @param algorithm     algorithm name for save metadata (may be null for loaded results)
     * @param normalization normalization id for save metadata (may be null for loaded results)
     */
    public static void showResultsDialog(ClusteringResult result, String embName,
                                          String algorithm, String normalization) {
        showResultsDialog(result, embName, algorithm, normalization, null);
    }

    /**
     * As above, plus a label naming what this window is a result FOR -- e.g. the
     * image and area a post-hoc spatial run produced it from.
     * <p>
     * It goes in the title bar. Several of these windows are opened side by side
     * from one summary table, and without it they are identical down to the
     * cluster and cell counts, so there is no way to tell which image you are
     * looking at.
     *
     * @param contextLabel shown after the cluster / cell counts; null to omit
     */
    public static void showResultsDialog(ClusteringResult result, String embName,
                                          String algorithm, String normalization,
                                          String contextLabel) {
        // External / reload callers have no clustered-scope context -> null (the 3D tab
        // then reads the current image only, still without a picker).
        showResultsDialog(null, null, result, embName, algorithm, normalization, null, null,
                contextLabel);
    }

    /**
     * Full results dialog builder. Supports save to project and display of loaded results.
     *
     * @param clusteredEntries the images that were clustered (nullable); fed to the "3D View"
     *                         tab so it reads exactly that scope with no image picker. null ->
     *                         current image only.
     */
    private static void showResultsDialog(Stage ownerStage, QuPathGUI qupathRef,
                                           ClusteringResult result, String embName,
                                           String algorithm, String normalization,
                                           String loadedResultName,
                                           List<ProjectImageEntry<BufferedImage>> clusteredEntries) {
        showResultsDialog(ownerStage, qupathRef, result, embName, algorithm, normalization,
                loadedResultName, clusteredEntries, null);
    }

    private static void showResultsDialog(Stage ownerStage, QuPathGUI qupathRef,
                                           ClusteringResult result, String embName,
                                           String algorithm, String normalization,
                                           String loadedResultName,
                                           List<ProjectImageEntry<BufferedImage>> clusteredEntries,
                                           String contextLabel) {
        // Resolve owner and qupath from static context if needed
        Stage dialogOwner = ownerStage;
        QuPathGUI qupath = qupathRef;
        if (qupath == null) {
            qupath = QuPathGUI.getInstance();
        }
        if (dialogOwner == null && qupath != null) {
            dialogOwner = qupath.getStage();
        }

        // A decorated Stage (not a JavaFX Dialog) so the Results window can be
        // MINIMIZED / maximized like a normal window. Modeless by default; owned by the
        // QuPath window so it layers above it but stays independent.
        Stage stage = new Stage();
        if (dialogOwner != null) stage.initOwner(dialogOwner);
        stage.setTitle("QPCAT - Results"
                + (loadedResultName != null ? " [" + loadedResultName + "]" : "")
                + "  --  " + result.getNRealClusters() + " cluster(s), "
                + result.getNCells() + " cells"
                + (result.hasNoise() ? " (+" + result.getNNoiseCells() + " noise)" : "")
                // An edited result looks just like its parent in the title bar
                // otherwise, which is how the wrong one gets worked on.
                + (result.getDerivedFrom() != null
                    ? "  --  " + (result.getDerivedOp() != null ? result.getDerivedOp() : "edit")
                      + " of '" + result.getDerivedFrom() + "'"
                    : "")
                + (contextLabel != null && !contextLabel.isBlank()
                    ? "  --  " + contextLabel : ""));
        stage.setResizable(true);

        if (embName == null) embName = "Embedding";

        // Shared crop reader for plot-click previews + the representative gallery.
        // Only created when we can navigate (project image references present).
        final CellCropService cropService = (qupath != null && result.hasCellRefs())
                ? new CellCropService(qupath) : null;
        if (cropService != null) {
            stage.setOnHidden(ev -> cropService.close());
        }

        TabPane tabPane = new TabPane();

        // Held so the Cluster-colors panel can live-refresh the interactive plot
        // and reload the regenerated PNGs after a color edit (PathClass = truth).
        final EmbeddingScatterPanel[] scatterHolder = {null};
        // The Representative cells tab owns the per-cluster channel choice. The 3D
        // tab is built lazily, after this, so it reaches it through a holder.
        final RepresentativeGalleryPanel[] galleryHolder = {null};
        final Map<String, ImageView> pngViews = new LinkedHashMap<>();
        // Other panels that also draw with cluster colors (composition pies +
        // legend, fingerprints); the color editor calls these on every edit.
        final List<Runnable> colorRefreshers = new ArrayList<>();
        // Channel name -> Viewer color (packed RGB), read from the open image so
        // the Marker Fingerprints channel views can color-code channels even when
        // a channel is toggled off. Empty when no image/channels are available.
        final Map<String, Integer> channelColors = readChannelColors(qupath);

        // Interactive heatmap tab (cluster-marker means)
        if (result.getClusterStats() != null && result.getNClusters() > 1) {
            ClusterHeatmapPanel heatmap = new ClusterHeatmapPanel();
            // Only Z-scored values have a zero worth diverging about.
            heatmap.setNormalization(result.getNormalization());
            heatmap.setClusterNames(result.clusterNameFn());
            heatmap.setClusterCounts(clusterCellCounts(result));
            heatmap.setData(result.getClusterStats(), result.getMarkerNames());
            ScrollPane heatmapScroll = new ScrollPane(heatmap);
            heatmapScroll.setFitToWidth(true);
            Tab tab = new Tab("Heatmap", wrapWithGuide(heatmapScroll,
                    "Mean marker expression per cluster. Each row is a cluster, each "
                    + "column is a marker. The color bar under the map is the key: its "
                    + "right end is high, and with Z-score normalization its middle is zero "
                    + "(average for that marker). Scale: and Colors: above the map change "
                    + "the range and the colors. Hover over cells for exact values.\n"
                    + "Use this to identify which markers define each cluster and to guide "
                    + "cell type annotation in the Phenotyping dialog.",
                    "heatmap-tab",
                    java.util.List.of(makeCompareExpressionViewsLink())));
            tab.setClosable(false);
            tabPane.getTabs().add(tab);
        }

        // Dotplot and Matrix Plot live right after Heatmap so the three
        // expression-overview views are adjacent and comparable. Both come
        // from the Python plot_paths and are skipped in the generic loop below.
        if (result.hasPlots()) {
            String dotPath = result.getPlotPaths().get("dotplot");
            if (dotPath != null) {
                Tab dotTab = buildPlotTabFromPng("dotplot", dotPath, true);
                if (dotTab != null) tabPane.getTabs().add(dotTab);
            }
            String matrixPath = result.getPlotPaths().get("matrixplot");
            if (matrixPath != null) {
                Tab matrixTab = buildPlotTabFromPng("matrixplot", matrixPath, true);
                if (matrixTab != null) tabPane.getTabs().add(matrixTab);
            }
        }

        // Interactive embedding scatter tab
        if (result.hasEmbedding()) {
            EmbeddingScatterPanel scatter = new EmbeddingScatterPanel();
            // Names first: setData rebuilds the legend, and the class-name
            // resolver decides which PathClass the plot reads its colors from --
            // for a renamed result that is the custom name, not "Cluster N".
            scatter.setClusterDisplayNames(result.clusterNameFn());
            scatter.setClassNameResolver(result.clusterNameFn());
            scatter.setData(result.getEmbedding(), result.getClusterLabels(),
                    result.getNClusters(), embName);
            scatterHolder[0] = scatter;
            // Wire plot-click navigation + crop preview when references exist.
            if (cropService != null) {
                scatter.setNavigation(result.getCellRefs(), qupath, cropService);
            }
            // Wrap with the polygon-gating action bar (gate -> select / classify
            // cells across images) when we have references + a GUI to write back.
            // The gate bar needs to know what the axes ARE, so a saved gate can
            // later be checked against the plot it is dropped onto: an embedding
            // layout belongs to one run, and a gate replayed on another selects
            // other cells while looking identical.
            GateSet.Axes gateAxes = new GateSet.Axes(GateSet.MODE_EMBEDDING,
                    embName, embName + "1", embName + "2",
                    result.getNCells() + " clustered cell(s)");
            javafx.scene.Node scatterNode = (qupath != null && result.getCellRefs() != null)
                    ? GateActionBar.wrap(scatter, result.getCellRefs(), qupath, gateAxes)
                    : scatter;
            Tab tab = new Tab(EmbeddingScatterPanel.prettyEmbeddingName(embName) + " 2D",
                    wrapWithGuide(scatterNode,
                    "Each point is one cell, colored by cluster assignment. "
                    + "Cells close together have similar marker expression profiles.\n"
                    + "Well-separated groups indicate distinct cell populations. "
                    + "Scroll to zoom, middle-drag to pan, hover for details; click a point "
                    + "to open its image if needed, center on the cell and select it, with a "
                    + "crop preview beside the plot.\n"
                    + "Use Gate to lasso a region of the plot and select or classify the "
                    + "enclosed cells across their images.\n"
                    + clusteringSpaceNote(result),
                    "embedding-tab-interactive"));
            tab.setClosable(false);
            tabPane.getTabs().add(tab);
        }

        // Composition tabs -- simplified per-group cluster breakdowns (counts,
        // proportions, one pie per group). Inserted at the FRONT so they are the
        // first tabs shown. A cluster confined to a single group here is the
        // tell-tale of an image/region batch effect rather than a shared
        // phenotype.
        //
        // Four grouping axes, each appearing only when it can say something:
        //   by image      - always, given per-cell image references
        //   by area       - when a partition produced 2..MAX_AREA_TABLE_ROWS areas
        //   by class      - when >= 2 annotation classes are present
        //   by annotation - only when annotations were the clustering INPUT
        //
        // Area and class are complements, not alternatives: areas decide which
        // cells may share a spatial GRAPH, class decides how the results are
        // COMPARED. Compartments inside one area (Tumor / Stroma in a core) are
        // deliberately not separated spatially, so "by class" is where they are
        // read apart.
        if (result.hasCellRefs()) {
            final ClusteringResult colorResult = result;
            java.util.function.IntFunction<Color> clusterColorFn = id -> {
                Integer rgb = CellClasses.colorOf(clusterClassName(colorResult, id));
                return rgb != null
                        ? Color.rgb(ColorTools.red(rgb), ColorTools.green(rgb), ColorTools.blue(rgb))
                        : EmbeddingScatterPanel.clusterColorFor(id);
            };

            // Resolve any missing per-cell image names from the project by id
            // (reloaded results persist names, but be defensive).
            java.util.Map<String, String> idToName = new java.util.HashMap<>();
            if (qupath != null && qupath.getProject() != null) {
                for (ProjectImageEntry<BufferedImage> e : qupath.getProject().getImageList()) {
                    idToName.put(e.getID(), e.getImageName());
                }
            }
            qupath.ext.qpcat.model.CellRef[] cellRefs = result.getCellRefs();
            String[] imageGroups = new String[cellRefs.length];
            for (int i = 0; i < cellRefs.length; i++) {
                qupath.ext.qpcat.model.CellRef r = cellRefs[i];
                String name = r != null ? r.getImageName() : null;
                if ((name == null || name.isBlank()) && r != null) {
                    name = idToName.get(r.getImageId());
                }
                imageGroups[i] = (name == null || name.isBlank()) ? "(unknown image)" : name;
            }
            // Only when there is something to compare. A single-image run would
            // give one row restating the overall composition -- a tab that
            // exists but says nothing is worse than no tab, because it reads
            // as though the analysis found nothing to report.
            long distinctImages = java.util.Arrays.stream(imageGroups).distinct().count();
            if (distinctImages >= 2) {
                ClusterCompositionPanel byImage = new ClusterCompositionPanel(
                        result.getClusterLabels(), result.getNClusters(),
                        result.getNoiseRowIndex(), imageGroups,
                        "Image", clusterColorFn, result.clusterNameFn());
                Tab imgTab = new Tab("Composition by image", wrapWithGuide(byImage,
                        "Cluster counts and proportions per source image.\n"
                        + "Each row of the table is one image; the pie charts show the same "
                        + "proportions visually. Use the Counts / Row % toggle and Copy table "
                        + "for the raw numbers.\n"
                        + "IMPORTANT: if each cluster appears in only ONE image, the clustering "
                        + "separated cells by image rather than by cell phenotype -- a batch "
                        + "effect. Biologically meaningful clusters should span multiple images. "
                        + "Consider per-image differences in staining/exposure, and enable "
                        + "Batch correction (Harmony) on the next run.",
                        "composition-by-image-tab"));
                imgTab.setClosable(false);
                tabPane.getTabs().add(imgTab);
                colorRefreshers.add(byImage::refreshColors);
            }

            // "By group" -- the only tab that TESTS rather than describes. Built
            // here rather than at run time on purpose: the grouping is read live
            // from image metadata, so a result saved months ago can be compared
            // by a condition that was recorded afterwards, and by a different
            // condition tomorrow, without re-clustering. Nothing about the
            // comparison depends on the clustering parameters.
            if (distinctImages >= 2 && qupath != null && qupath.getProject() != null) {
                java.util.Set<String> idsInResult = new java.util.HashSet<>();
                String[] cellImageIds = new String[cellRefs.length];
                for (int i = 0; i < cellRefs.length; i++) {
                    cellImageIds[i] = cellRefs[i] != null ? cellRefs[i].getImageId() : null;
                    if (cellImageIds[i] != null) {
                        idsInResult.add(cellImageIds[i]);
                    }
                }
                java.util.Map<String, java.util.Map<String, String>> metaByImage =
                        new java.util.LinkedHashMap<>();
                for (ProjectImageEntry<BufferedImage> e : qupath.getProject().getImageList()) {
                    if (!idsInResult.contains(e.getID())) {
                        continue;
                    }
                    try {
                        java.util.Map<String, String> m = e.getMetadata();
                        metaByImage.put(e.getID(),
                                m == null ? java.util.Map.of() : new java.util.LinkedHashMap<>(m));
                    } catch (Exception ignored) {
                        // metadata is best-effort, as everywhere else we read it
                    }
                }
                // A tab offering a comparison the project cannot make is worse
                // than no tab: it reads as "the analysis found nothing".
                if (!ClusterGroupComparisonPanel.metadataKeysOf(metaByImage).isEmpty()) {
                    ClusterGroupComparisonPanel byGroup = new ClusterGroupComparisonPanel(
                            result.getClusterLabels(), result.getNClusters(), cellImageIds,
                            metaByImage, result.clusterNameFn());
                    Tab groupTab = new Tab("Composition by group", wrapWithGuide(byGroup,
                            "Tests whether a cluster is more or less abundant in one group of "
                            + "images than another, grouping the images by an image-metadata "
                            + "key (treatment, condition, responder status).\n"
                            + "The unit of replication is the IMAGE, not the cell: a thousand "
                            + "cells from one slide are one observation of that slide, so the "
                            + "test compares per-image proportions and a huge slide cannot "
                            + "outvote the rest.\n"
                            + "READ THE AMBER BOX FIRST. Small designs cannot reach "
                            + "significance however large the effect -- with three images per "
                            + "group the smallest two-sided p a rank test can return is 0.1 -- "
                            + "and cluster proportions sum to 1, so several \"significant\" "
                            + "clusters may be one real shift and its arithmetic shadow. For a "
                            + "model that handles that properly, export the table and use "
                            + "scCODA or propeller; this tab is a screen, not a publication "
                            + "analysis.\n"
                            + "No metadata keys? Set them in QuPath's project pane, or with "
                            + "the Project Metadata Browser extension.",
                            "composition-by-group-tab"));
                    groupTab.setClosable(false);
                    tabPane.getTabs().add(groupTab);
                } else {
                    logger.info("Composition by group tab omitted: no image-metadata keys on "
                            + "the {} clustered image(s)", idsInResult.size());
                }
            }

            // "By annotation" only when annotations were selected as the clustering
            // input (not merely when some cells happen to sit inside an annotation).
            if (result.isAnnotationInput() && result.hasCellParentNames()) {
                ClusterCompositionPanel byAnnotation = new ClusterCompositionPanel(
                        result.getClusterLabels(), result.getNClusters(),
                        result.getNoiseRowIndex(),
                        result.getCellParentNames(), "Annotation", clusterColorFn,
                        result.clusterNameFn());
                Tab annTab = new Tab("Composition by annotation", wrapWithGuide(byAnnotation,
                        "Cluster counts and proportions per parent annotation (the named / "
                        + "classified region each cell was inside when clustering ran).\n"
                        + "Cells outside any annotation are grouped under \"(none)\". Use this "
                        + "to compare cluster makeup across tissue regions or conditions you "
                        + "annotated.",
                        "composition-by-annotation-tab"));
                annTab.setClosable(false);
                tabPane.getTabs().add(annTab);
                colorRefreshers.add(byAnnotation::refreshColors);
            }

            // "By class" reads the compartments a partition deliberately did
            // NOT separate. With areas set per TMA core, Tumor and Stroma share
            // a graph -- they are continuous tissue and the interface between
            // them is usually the point -- but their cluster makeup is still
            // worth comparing, pooled across every core.
            //
            // Keyed on the annotation CLASS, never its name: a name is
            // per-object, so a slide with hundreds of named regions would make
            // that table unreadable. A class is a category, so this stays a
            // handful of rows however many regions there are.
            if (result.hasCellParentClasses()) {
                ClusterCompositionPanel byClass = new ClusterCompositionPanel(
                        result.getClusterLabels(), result.getNClusters(),
                        result.getNoiseRowIndex(),
                        result.getCellParentClasses(), "Class", clusterColorFn,
                        result.clusterNameFn());
                Tab classTab = new Tab("Composition by class", wrapWithGuide(byClass,
                        "Cluster counts and proportions per annotation CLASS -- the "
                        + "classified region each cell sits in (Tumor, Stroma, ...), "
                        + "pooled across every image and every independent area.\n"
                        + "This is the counterpart to Independent areas: areas decide "
                        + "which cells may share a spatial graph, this decides how the "
                        + "results are compared. Compartments inside one area are "
                        + "deliberately NOT separated spatially, so this is where you "
                        + "read them apart.\n"
                        + "\"(none)\" is not one of your classes: it is cells sitting "
                        + "inside no classified annotation at all -- typically inside a "
                        + "TMA core but in a gap the region-detection step left "
                        + "unannotated. It is the same set of cells the Composition by "
                        + "area tab shows as \"(unassigned)\".",
                        "composition-by-class-tab"));
                classTab.setClosable(false);
                tabPane.getTabs().add(classTab);
                colorRefreshers.add(byClass::refreshColors);
            }

            // "By area" -- one row per independent area. Bounded: a partition
            // can legitimately produce thousands of areas, and a table with a
            // row each would be unusable. Above the cap the per-area CSV
            // written next to the result is the right tool, and the guide text
            // says so rather than leaving the tab silently missing.
            int areaCount = result.getAreaCount();
            if (areaCount >= 2 && areaCount <= MAX_AREA_TABLE_ROWS) {
                ClusterCompositionPanel byArea = new ClusterCompositionPanel(
                        result.getClusterLabels(), result.getNClusters(),
                        result.getNoiseRowIndex(),
                        result.getCellAreaNames(), "Area", clusterColorFn,
                        result.clusterNameFn());
                Tab areaTab = new Tab("Composition by area", wrapWithGuide(byArea,
                        "Cluster counts and proportions per independent area -- one row "
                        + "per TMA core, tissue section, or whatever the area levels "
                        + "resolved to.\n"
                        + "This is the core-to-core comparison: 'CN 2 is 8% of core A-1 "
                        + "but 31% of A-4'. The same numbers are also written to "
                        + "<result>_areas_summary.csv next to the saved result.\n"
                        + "'(unassigned)' is not one of your classes: it is cells that "
                        + "fell inside no region at the level you chose -- e.g. inside a "
                        + "core but outside every annotation in it. It is scoped to the "
                        + "deepest level that DID match, so such cells are never pooled "
                        + "across cores.",
                        "composition-by-area-tab"));
                areaTab.setClosable(false);
                tabPane.getTabs().add(areaTab);
                colorRefreshers.add(byArea::refreshColors);
            } else if (areaCount > MAX_AREA_TABLE_ROWS) {
                logger.info("Composition by area tab omitted: {} areas exceeds the {}-row "
                        + "table limit; use the areas_summary.csv written next to the result",
                        areaCount, MAX_AREA_TABLE_ROWS);
            }
        }

        // 3D View tab -- the shared Apache-2.0 cluster3d-core viewer. It reads the
        // clustered images' detections + PathClass + embedding measurements (UMAP1/2/3
        // etc.) generically, so it just needs opening after the run wrote them; no
        // in-memory result plumbing. Built LAZILY on first selection so the cloud is
        // not read until the user opens the tab. Disposed when the window hides. The
        // scope is FIXED to the clustered images (initializeForHost, no image picker).
        if (qupath != null) {
            final QuPathGUI qupath3d = qupath;
            final List<ProjectImageEntry<BufferedImage>> scope3d = clusteredEntries;
            // The embedding this run actually wrote, so the view opens on it whatever the
            // user named it. The pane validates the names against the measurements present,
            // so a stale or missing prefix just falls back to auto-detection.
            final String[] axes3d = embeddingAxisNames(result);
            // Name -> cluster id, so the 3D pane can ask for a class's channels
            // without either side depending on the other's ordering.
            final Map<String, Integer> clusterIdByName = new LinkedHashMap<>();
            for (int c = 0; c < result.getNClusters(); c++) {
                clusterIdByName.put(result.clusterNameFn().apply(c), c);
            }
            final qupath.ext.cluster3d.ui.Cluster3DNavigatorPane[] pane3dHolder = {null};
            Label placeholder3d = new Label("Loading the interactive 3D view...");
            placeholder3d.setPadding(new Insets(12));
            Tab tab3d = new Tab("3D View", placeholder3d);
            tab3d.setClosable(false);
            tabPane.getTabs().add(tab3d);
            Runnable build3d = () -> {
                if (pane3dHolder[0] != null) {
                    return;
                }
                qupath.ext.cluster3d.ui.Cluster3DNavigatorPane pane3d =
                        new qupath.ext.cluster3d.ui.Cluster3DNavigatorPane(qupath3d);
                pane3dHolder[0] = pane3d;
                String placedBy = hasThreeDimensionalEmbedding(result)
                        ? "placed by the run's 3D embedding"
                        : "placed by three measurements (this run made no 3D embedding; "
                                + "choose them with Change axes...)";
                VBox with3dGuide = wrapWithGuide(pane3d,
                        "Each point is one cell, " + placedBy + " and colored by "
                        + "cluster; the mouse controls are listed under the view. Click a point "
                        + "to center the viewer on that cell and select it.\n"
                        + clusteringSpaceNote(result),
                        "3d-view-tab");
                tab3d.setContent(with3dGuide);
                // Offer the same per-cluster channels the Representative cells tab
                // uses. Keyed by display NAME: the pane indexes the classes it
                // finds in its own order, which this side cannot predict.
                if (galleryHolder[0] != null) {
                    pane3d.setPreviewChannels(name -> {
                        Integer id = clusterIdByName.get(name);
                        return id == null ? null
                                : galleryHolder[0].displayChannelsForCluster(id);
                    });
                }
                // Host owns the scope (the clustered images) -> no picker prompt,
                // and host owns the GROUPING too. Without the lookup the pane reads
                // each cell's current PathClass, so a result reopened after a later
                // run described that later run while the title bar named this one.
                pane3d.initializeForHost(scope3d, axes3d,
                        ResultApplier.labelLookup(result));
            };
            tabPane.getSelectionModel().selectedItemProperty().addListener((obs, oldTab, newTab) -> {
                if (newTab == tab3d) {
                    build3d.run();
                }
            });
            // Start the read shortly after the window opens rather than on first click.
            // Reading every cell of every clustered image takes minutes on a large run, and
            // doing it on click meant the wait started only once the user asked. The delay
            // keeps a look-and-close session from paying for a tab it never opens. The pane
            // reads off the FX thread and repaints when its tab is first laid out, so
            // building it while hidden is safe.
            PauseTransition prefetch3d = new PauseTransition(Duration.seconds(THREE_D_PREFETCH_SECONDS));
            prefetch3d.setOnFinished(ev -> {
                if (stage.isShowing()) {
                    build3d.run();
                }
            });
            prefetch3d.play();
            // Stacks with (does not clobber) any existing WINDOW_HIDDEN handler.
            stage.addEventHandler(javafx.stage.WindowEvent.WINDOW_HIDDEN, ev -> {
                prefetch3d.stop();
                if (pane3dHolder[0] != null) {
                    pane3dHolder[0].dispose();
                }
            });
        }

        // Representative cells gallery tab -- per-cluster montage of medoid +
        // nearest cells. Needs both the representative indices (from Python) and
        // the per-cell references (to crop / navigate).
        if (result.hasRepresentatives() && cropService != null) {
            RepresentativeGalleryPanel gallery =
                    new RepresentativeGalleryPanel(result, qupath, cropService);
            galleryHolder[0] = gallery;
            // The 2D preview can now render a clicked cell in the channels this
            // tab picked for ITS cluster. Built after the scatter, hence the field.
            if (scatterHolder[0] != null) {
                scatterHolder[0].setPreviewChannels(gallery::displayChannelsForCluster);
            }
            Tab tab = new Tab("Representative cells", wrapWithGuide(gallery,
                    "Image crops of the most representative cells per cluster -- the medoid "
                    + "(outlined) is the real cell closest to the cluster center, followed by "
                    + "its nearest neighbors.\n"
                    + "Switch between feature-space and embedding-space centers; adjust the crop "
                    + "size (a multiple of each cell's bounding box). Click a crop to open its "
                    + "image and center on the cell; Save montages writes one PNG per cluster.\n"
                    + "A representative cell is typical, not 'pure' -- overlapping clusters share "
                    + "borderline cells near their centers.",
                    "representative-cells-tab"));
            tab.setClosable(false);
            tabPane.getTabs().add(tab);
        }

        // Marker fingerprints tab -- glanceable small-multiples of each cluster's
        // top markers (one bar-chart card per cluster), built from the same
        // marker-rankings payload as the text table below. Placed first so the
        // at-a-glance view leads and the raw numbers follow.
        if (result.hasMarkerRankings()) {
            MarkerFingerprintPanel fingerprints = new MarkerFingerprintPanel(
                    result.getMarkerRankingsJson(), result.getClusterLabels(),
                    result.getNClusters(), result.getNoiseRowIndex(),
                    // Color follows the same class the rename moved the cells to.
                    id -> EmbeddingScatterPanel.clusterColorFor(id, result.clusterNameFn()),
                    channelColors, result.clusterNameFn());
            Tab fpTab = new Tab("Marker Fingerprints", wrapWithGuide(fingerprints,
                    "A quick, holistic read of what defines each cluster, with three views "
                    + "(toggle at the top):\n"
                    + "  Measurements -- one card per cluster, its top markers as bars (log2 "
                    + "fold-change vs. the rest); longer = more cluster-defining.\n"
                    + "  Channels -- one card per cluster, the imaging channels those markers "
                    + "come from, colored by the channel's Viewer color; \"Other\" = non-channel "
                    + "measurements (e.g. Area).\n"
                    + "  Channels -> clusters -- one card per channel, the clusters it defines.\n"
                    + "Use the spinner to change how many markers per cluster are considered.",
                    "marker-fingerprints-tab"));
            fpTab.setClosable(false);
            tabPane.getTabs().add(fpTab);
            colorRefreshers.add(fingerprints::refreshColors);
        }

        // Membership confidence tab -- only when the algorithm actually computed
        // one. Leiden, Agglomerative and BANKSY produce no such quantity, and an
        // empty tab would imply the run found every label certain.
        if (result.hasMembershipConfidence()) {
            var mc = result.getMembershipConfidence();
            ClusterConfidencePanel confPanel = new ClusterConfidencePanel(
                    mc, result.getClusterLabels(), result.getNClusters(),
                    result.getNoiseRowIndex(), result.clusterNameFn());
            Tab confTab = new Tab("Cluster confidence", wrapWithGuide(confPanel,
                    "How marginal each cell's cluster label was. Every algorithm here "
                    + "assigns one cluster per cell, so a cell at 0.51/0.49 reads "
                    + "exactly like one at 1.00/0.00 -- this tab is the difference, and "
                    + "it is how you tell a real boundary from a line drawn through the "
                    + "middle of a gradient (EMT, maturation, activation).\n"
                    + "READ THE AMBIGUOUS SHARE, NOT THE MEDIAN. Measured on a "
                    + "two-component GMM: separated blobs gave a median of 1.0000 and a "
                    + "uniform continuum gave 0.9925 -- indistinguishable -- while the "
                    + "share of cells below 0.90 was 0.0% against 22.5%.\n"
                    + "The number means different things per algorithm and the column "
                    + "says which: a GMM posterior is a probability, HDBSCAN's "
                    + "membership strength is a tree persistence, and a KMeans margin is "
                    + "a distance ratio with no calibration at all -- 0.8 there does NOT "
                    + "mean 80% confident.\n"
                    + "It is also written to every cell as a measurement, so Measure > "
                    + "Show measurement maps will show you WHERE the uncertain cells "
                    + "are. A band of them between two clusters is a gradient.",
                    "cluster-confidence-tab"));
            confTab.setClosable(false);
            tabPane.getTabs().add(confTab);
        }

        // Validation tab -- only when the run computed a stability or agreement check.
        ValidationReport validation = ValidationReport.parse(result.getValidationJson());
        if (validation != null) {
            Tab valTab = new Tab("Validation", wrapWithGuide(
                    new ValidationPanel(validation, result.clusterNameFn(),
                            ClusteringDialog::useLeidenResolution),
                    "Checks you can ask for under Validation in the clustering dialog.\n"
                    + "STABILITY: the same clustering re-run with other seeds. An adjusted "
                    + "Rand index near 1 and consistency near 1 mean the clusters do not "
                    + "depend on the seed; a cluster whose consistency is well above 1 splits or merges "
                    + "between runs and should not be named as a population.\n"
                    + "AGREEMENT: the clusters against the classes the cells had before the "
                    + "run. High agreement says the clustering recovers those classes; it "
                    + "says nothing about classes the cells did not carry.\n"
                    + "LEIDEN RESOLUTIONS: the run's graph partitioned at other resolutions. "
                    + "Select a row and Use selected resolution to run it; the graph and "
                    + "embedding are reused.",
                    "validation-tab"));
            valTab.setClosable(false);
            tabPane.getTabs().add(valTab);
        }

        // Marker rankings tab
        if (result.hasMarkerRankings()) {
            javafx.scene.Node rankingsPane = buildMarkerRankingsPane(result);
            Tab tab = new Tab("Marker Rankings", wrapWithGuide(rankingsPane,
                    "Which markers best separate each cluster from the rest, ranked by a Wilcoxon "
                    + "rank-sum statistic. This is how candidate cell types are found, and the "
                    + "ranking is standard practice.\n"
                    + "  Score: the rank-sum statistic. Its SIGN matters -- positive means higher in "
                    + "this cluster, negative means lower.\n"
                    + "  Log2FC: log2 fold change of mean raw intensity vs. all other clusters;\n"
                    + "    >=10.000 or <=-10.000 means one side's mean is about zero, so the\n"
                    + "    exact ratio means nothing.\n"
                    + "  Adj. P-val: what scanpy returns, kept so you can cross-reference it. "
                    + "It is NOT evidence that the cluster is real, and it is not a significance "
                    + "test of anything you did -- see the note above the table.\n"
                    + "Read the ranking, not the p-value: a cluster whose top markers are CD3 and "
                    + "CD8 is a cytotoxic-T-cell candidate to confirm, and the number that should "
                    + "convince you is an independent measurement, not a smaller p.",
                    "marker-rankings-tab"));
            tab.setClosable(false);
            tabPane.getTabs().add(tab);
        }

        // Spatial autocorrelation tab
        if (result.hasSpatialAutocorr()) {
            TextArea autocorrText = new TextArea(AutocorrTables.moranTable(result));
            autocorrText.setEditable(false);
            autocorrText.setWrapText(false);
            autocorrText.setPrefRowCount(30);
            autocorrText.setStyle("-fx-font-family: monospace; -fx-font-size: 12px;");
            Tab tab = new Tab("Spatial Autocorrelation", wrapWithGuide(withCsvExport(
                    autocorrText,
                    autocorrText::getText,
                    () -> SpatialStatsCsv.moranCsv(result),
                    "qpcat_moran_i.csv"),
                    "Which measurements vary with position in the tissue, ranked by Moran's I.\n"
                    + "  I near 0: no spatial pattern.  Larger I: nearby cells are more alike on "
                    + "this measurement.  Below 0: nearby cells differ.\n"
                    + "The Areas column counts the images (or cores, or sections) in which the "
                    + "measurement is structured on its own. Structure in one of many is a staining "
                    + "or sectioning effect, not a cohort finding. q guards against noise; it is not "
                    + "the ranking.\n"
                    + "Measurements high in I and consistent across areas are the candidates for a "
                    + "spatially-aware run (BANKSY), and the ones to check before trusting a "
                    + "spatial result.\n"
                    + "Reads the neighbor graph, so the graph constructor changes these numbers.",
                    "spatial-autocorrelation-tab"));
            tab.setClosable(false);
            tabPane.getTabs().add(tab);
        }

        // ---- Spatial Statistics Expansion (v1) tabs ----
        // Each tab is lazily added when the corresponding result is present.
        // Ripley K/L is rendered as a dual LineChart side-by-side (stacks
        // vertically when the dialog width drops below ~700 px). Geary's C
        // and co-occurrence use a monospaced TextArea mirroring the
        // Moran's I rendering style.
        if (result.hasRipley()) {
            boolean perArea = result.hasRipleyByArea();
            javafx.scene.Node ripleyNode = withCsvExport(
                    perArea
                        ? buildPerAreaPane(result.getRipleyByArea(),
                                r -> buildRipleyChartPane(r, result.getSpatialUnit(), result),
                                "curves")
                        : buildRipleyChartPane(result.getRipley(), result.getSpatialUnit(), result),
                    null,
                    perArea
                        ? () -> SpatialStatsCsv.ripleyCsvPerArea(result.getRipleyByArea(),
                                k -> clusterNameForKey(result, k))
                        : () -> SpatialStatsCsv.ripleyCsv(result.getRipley(),
                                k -> clusterNameForKey(result, k)),
                    "qpcat_ripley_l.csv");
            // Named for what it shows. Every shipped environment pins squidpy >= 1.6.6,
            // which dropped mode='K', so only L is ever measured -- and a tab called
            // "K and L" holding one curve is its own small lie.
            Tab tab = new Tab("Ripley L",
                    wrapWithGuide(ripleyNode,
                    "Ripley's L(r) cumulates each cluster's neighbor counts within\n"
                    + "radius r, variance-stabilised. Plotted RELATIVE TO RANDOM: each\n"
                    + "curve has had its own simulated-random median subtracted, so the\n"
                    + "flat line at zero is randomness.\n\n"
                    + "Above zero = spatial clustering at that radius; below = inhibition\n"
                    + "or dispersion; inside the cluster's own dashed band = not\n"
                    + "distinguishable from random.\n\n"
                    + "Randomness is SIMULATED, not the line L(r) = r: that diagonal is the\n"
                    + "expectation of an edge-corrected estimator, and this one is not, so\n"
                    + "random points fall below it at every radius. Each band comes from 99\n"
                    + "random patterns with that cluster's own cell count, in the same\n"
                    + "tissue outline, through the same estimator.\n\n"
                    + "Untick 'Relative to random' for the raw L(r) curves.",
                    "ripley-l-tab"));
            tab.setClosable(false);
            tabPane.getTabs().add(tab);
        }

        if (result.hasGeary()) {
            TextArea gearyText = new TextArea(AutocorrTables.gearyTable(result.getGeary()));
            gearyText.setEditable(false);
            gearyText.setWrapText(false);
            gearyText.setStyle("-fx-font-family: monospace; -fx-font-size: 12px;");
            Tab tab = new Tab("Geary's C", wrapWithGuide(withCsvExport(
                    gearyText,
                    gearyText::getText,
                    () -> SpatialStatsCsv.gearyCsv(result.getGeary()),
                    "qpcat_geary_c.csv"),
                    "Which measurements vary with position in the tissue, ranked by Geary's C.\n"
                    + "  C near 1: no spatial pattern.  Below 1: nearby cells are alike on this "
                    + "measurement.  Above 1: nearby cells differ.\n"
                    + "Sensitive to local detail; the global counterpart is Moran's I (Spatial "
                    + "Autocorrelation tab). The Areas column counts the images (or cores, or "
                    + "sections) in which the measurement is structured on its own; structure in one "
                    + "of many is a staining or sectioning effect. q guards against noise; it is not "
                    + "the ranking, and it is corrected separately from Moran's I.\n"
                    + "Reads the neighbor graph, so the graph constructor changes these numbers.",
                    "gearys-c-tab"));
            tab.setClosable(false);
            tabPane.getTabs().add(tab);
        }

        if (result.hasCoOccurrencePairwise()) {
            boolean getCoOccurrencePairwisePerArea = result.hasCoOccurrencePairwiseByArea();
            javafx.scene.Node cooNode = getCoOccurrencePairwisePerArea
                    ? buildPerAreaPane(result.getCoOccurrencePairwiseByArea(),
                            c -> coOccurrenceTextArea(formatCoOccurrence(c)), "table")
                    : coOccurrenceTextArea(formatCoOccurrence(result.getCoOccurrencePairwise()));
            Tab tab = new Tab("Co-occurrence (pairwise)", wrapWithGuide(withCsvExport(
                    cooNode,
                    getCoOccurrencePairwisePerArea ? null : () -> ((TextArea) cooNode).getText(),
                    getCoOccurrencePairwisePerArea
                        ? () -> SpatialStatsCsv.coOccurrencePerAreaCsv(result.getCoOccurrencePairwiseByArea(),
                                k -> clusterNameForKey(result, k))
                        : () -> SpatialStatsCsv.coOccurrenceCsv(
                                result.getCoOccurrencePairwise(), k -> clusterNameForKey(result, k)),
                    "qpcat_cooccurrence_pairwise.csv"),
                    "For each pair of clusters (A, B), the table reports the ratio\n"
                    + "P(neighbor is B | center is A) / P(neighbor is B | center is anything)\n"
                    + "at each radius. Values > 1 mean A's neighborhood is enriched for B at\n"
                    + "that radius; < 1 means depleted; 1.0 means no association.\n"
                    + "The Radius line above the table states the bins actually used.\n"
                    + "This is a descriptive ratio -- there is no permutation / significance test.",
                    "co-occurrence-tabs"));
            tab.setClosable(false);
            tabPane.getTabs().add(tab);
        }

        if (result.hasCoOccurrenceOneVsRest()) {
            boolean getCoOccurrenceOneVsRestPerArea = result.hasCoOccurrenceOneVsRestByArea();
            javafx.scene.Node cooNode = getCoOccurrenceOneVsRestPerArea
                    ? buildPerAreaPane(result.getCoOccurrenceOneVsRestByArea(),
                            c -> coOccurrenceTextArea(formatCoOccurrence(c)), "table")
                    : coOccurrenceTextArea(formatCoOccurrence(result.getCoOccurrenceOneVsRest()));
            Tab tab = new Tab("Co-occurrence (one vs rest)", wrapWithGuide(withCsvExport(
                    cooNode,
                    getCoOccurrenceOneVsRestPerArea ? null : () -> ((TextArea) cooNode).getText(),
                    getCoOccurrenceOneVsRestPerArea
                        ? () -> SpatialStatsCsv.coOccurrencePerAreaCsv(result.getCoOccurrenceOneVsRestByArea(),
                                k -> clusterNameForKey(result, k))
                        : () -> SpatialStatsCsv.coOccurrenceCsv(
                                result.getCoOccurrenceOneVsRest(), k -> clusterNameForKey(result, k)),
                    "qpcat_cooccurrence_one_vs_rest.csv"),
                    "For each cluster A, the table reports the ratio of A's neighborhood\n"
                    + "composition vs all-other-clusters combined, as a function of radius.\n"
                    + "Same scale interpretation as the pairwise table; smaller and easier\n"
                    + "to scan when you only care about one cluster's spatial behavior.\n"
                    + "This is a descriptive ratio -- there is no permutation / significance test.",
                    "co-occurrence-tabs"));
            tab.setClosable(false);
            tabPane.getTabs().add(tab);
        }

        if (result.hasNhoodEnrichment()) {
            TextArea nhoodText = coOccurrenceTextArea(
                    NhoodTable.text(result, k -> clusterNameForKey(result, k)));
            Tab tab = new Tab("Neighborhood Enrichment", wrapWithGuide(withCsvExport(
                    nhoodText,
                    nhoodText::getText,
                    () -> SpatialStatsCsv.nhoodCsv(result, k -> clusterNameForKey(result, k)),
                    "qpcat_neighborhood_enrichment.csv"),
                    "Each cell: how much more (z > 0) or less (z < 0) often a cell of the ROW\n"
                    + "cluster has a neighbor of the COLUMN cluster than when cluster labels are\n"
                    + "shuffled, and in brackets the number of graph edges that z rests on.\n"
                    + "A large z from a handful of edges is weak evidence; read the two together.\n"
                    + "The line above the table says how labels were shuffled: within each image\n"
                    + "(or core, or section) when the run had several, so differences in\n"
                    + "composition between images do not read as neighborhood structure.",
                    "neighborhood-enrichment-tab"));
            tab.setClosable(false);
            tabPane.getTabs().add(tab);
        }

        // Plot tabs (PNGs from Python). Iteration order = result.getPlotPaths
        // map order, which mirrors the order plots are produced in Python.
        // Dotplot and Matrix Plot are deliberately surfaced earlier (right
        // after the interactive Heatmap, see buildExpressionTrioTabs() below
        // -- not here -- per user request) so we skip them in this loop.
        if (result.hasPlots()) {
            // Per-image spatial scatters (keys "spatial_scatter::<name>", from multi-image
            // runs) are shown as ONE tab with an image dropdown, not N separate tabs.
            java.util.LinkedHashMap<String, String> spatialByImage = new java.util.LinkedHashMap<>();
            for (Map.Entry<String, String> entry : result.getPlotPaths().entrySet()) {
                if (entry.getKey().startsWith("spatial_scatter::")) {
                    spatialByImage.put(
                            entry.getKey().substring("spatial_scatter::".length()),
                            entry.getValue());
                }
            }
            for (Map.Entry<String, String> entry : result.getPlotPaths().entrySet()) {
                String pk = entry.getKey();
                // dotplot/matrixplot are surfaced earlier; ripley_k and ripley_l
                // are the SAME PNG and are already covered by the interactive
                // "Ripley K and L" chart tab above -- skip all four here.
                if ("dotplot".equals(pk) || "matrixplot".equals(pk)
                        || "ripley_l".equals(pk)) {
                    continue;
                }
                // Per-image spatial scatters are combined into one dropdown tab below;
                // when they exist, also skip the back-compat single "spatial_scatter"
                // key (it just duplicates the first image).
                if (pk.startsWith("spatial_scatter::")) continue;
                if ("spatial_scatter".equals(pk) && !spatialByImage.isEmpty()) continue;
                Tab tab = buildPlotTabFromPng(entry.getKey(), entry.getValue(), false, pngViews);
                if (tab != null) tabPane.getTabs().add(tab);
            }
            if (!spatialByImage.isEmpty()) {
                Tab spatialTab = buildSpatialScatterTab(spatialByImage);
                if (spatialTab != null) tabPane.getTabs().add(spatialTab);
            }
        }

        // Safety: a bare run (no plots / spatial stats and only one cluster)
        // could leave the tab pane empty. Always give the user something so the
        // dialog -- and the save-location footer below -- is never blank.
        if (tabPane.getTabs().isEmpty()) {
            Label summary = new Label("Clustering complete: " + result.clusterCountText()
                    + ", " + result.getNCells()
                    + " cells.\n\nNo plots or spatial statistics were generated for this "
                    + "run. The cluster labels were applied to the objects and the result "
                    + "was saved; enable analysis plots or spatial analysis to populate "
                    + "the richer tabs.");
            summary.setWrapText(true);
            WrapHeight.bind(summary);
            summary.setPadding(new Insets(12));
            Tab tab = new Tab("Summary", summary);
            tab.setClosable(false);
            tabPane.getTabs().add(tab);
        }

        // LLM Cluster Explainer tab -- LAST, deliberately. It is the only tab
        // whose output is generated rather than measured, and it has NOT been
        // successfully run end-to-end by us; putting it after the tabs that show
        // the actual data keeps it where an unproven tool belongs. Only built
        // when marker rankings are present; see ClusterExplainerPanel for its
        // state diagram and design contract.
        if (result.hasMarkerRankings()) {
            ClusterExplainerPanel explainerPanel =
                    new ClusterExplainerPanel(result, loadedResultName);
            Tab tab = new Tab("Cluster Explainer (LLM) [Experimental]",
                    wrapWithGuide(explainerPanel.build(),
                    // The experimental warning lives in the panel's own banner, which
                    // is more prominent and travels with the panel. Repeating it here
                    // put two near-identical warnings one above the other, which reads
                    // as a UI mistake and makes both easier to skip. This bar keeps
                    // only what it uniquely offers.
                    "Asks an LLM to suggest cell-type names for each cluster from its top "
                    + "markers. 'Any chatbot' needs no key: copy the prompt, paste it into "
                    + "the chatbot you already use, paste the reply back. The Anthropic "
                    + "API key, if you use that path instead, is held by this results "
                    + "window only and never saved: closing the window discards it, unless "
                    + "it came from QPCAT_ANTHROPIC_KEY in your shell.",
                    null,
                    // The explainer has its own page; results.md has no section for it.
                    java.util.List.of(QpcatDocLinks.page(
                            "Documentation", "llm-explainer.md", null))));
            tab.setClosable(false);
            tabPane.getTabs().add(tab);
            // Stacks with the other WINDOW_HIDDEN handlers: lets the panel stop
            // listening for explanations written over MCP to this saved result.
            stage.addEventHandler(javafx.stage.WindowEvent.WINDOW_HIDDEN,
                    ev -> explainerPanel.dispose());
        }

        // Save/manage controls at bottom
        final QuPathGUI qp = qupath;
        final String algo = algorithm;
        final String norm = normalization;
        final String emb = embName;

        // Save-location footer: always point the user at where the data lives
        // and how big this run is. Read-only + selectable so the path is
        // copyable. Falls back to the loaded-result path when viewing a past
        // result.
        String infoText = null;
        if (result.getSavedPath() != null) {
            infoText = "Auto-saved to: " + result.getSavedPath()
                    + "   (" + ClusteringResultManager.formatBytes(result.getSavedSizeBytes())
                    + ")";
        } else if (loadedResultName != null && qp != null && qp.getProject() != null) {
            try {
                java.nio.file.Path p = ClusteringResultManager.getResultsDirectory(qp.getProject())
                        .resolve(loadedResultName + ".json");
                long sz = ClusteringResultManager.resultSize(qp.getProject(), loadedResultName);
                infoText = "Loaded from: " + p + "   ("
                        + ClusteringResultManager.formatBytes(sz) + ")";
            } catch (Exception ignore) {
                // leave infoText null
            }
        }
        TextField locationField = null;
        if (infoText != null) {
            locationField = new TextField(infoText);
            locationField.setEditable(false);
            locationField.setStyle("-fx-background-color: transparent; -fx-border-color: transparent;");
            locationField.setTooltip(Tooltips.of(
                    "Where this result is stored on disk, and its size.\n"
                    + "Reopen any time via Extensions > QPCAT > View Past Results."));
            HBox.setHgrow(locationField, javafx.scene.layout.Priority.ALWAYS);
        }

        HBox buttonBar = new HBox(10);
        buttonBar.setAlignment(Pos.CENTER_LEFT);
        buttonBar.setPadding(new Insets(5, 0, 0, 0));

        Button saveBtn = new Button("Save a named copy...");
        saveBtn.setTooltip(Tooltips.of(
                "This result was already auto-saved with a timestamped name.\n"
                + "Use this to save an additional, user-named copy."));
        saveBtn.setOnAction(e -> {
            if (qp == null || qp.getProject() == null) {
                Dialogs.showWarningNotification("QPCAT",
                        "A project must be open to save results.");
                return;
            }
            TextInputDialog nameDialog = new TextInputDialog(
                    algo != null ? algo.toLowerCase(Locale.ROOT) + "-result" : "result");
            nameDialog.setTitle("Save Clustering Results");
            nameDialog.setHeaderText("Enter a name for this copy:");
            nameDialog.initOwner(saveBtn.getScene().getWindow());
            var nameResult = nameDialog.showAndWait();
            if (nameResult.isEmpty() || nameResult.get().trim().isEmpty()) return;

            try {
                String requested = nameResult.get().trim();
                var ifExists = FilenameSanitizer.IfExists.REFUSE;
                String taken = ClusteringResultManager.takenResultName(qp.getProject(), requested);
                if (taken != null) {
                    var choice = SaveConflictPrompt.ask(saveBtn.getScene().getWindow(),
                            "Replace Saved Result", "A saved result", taken,
                            ClusteringResultManager.freeResultName(qp.getProject(), requested));
                    if (choice.isEmpty()) return;
                    ifExists = choice.get();
                }
                String savedAs = ClusteringResultManager.saveResult(qp.getProject(),
                        requested, result, algo, norm, emb, ifExists);
                Dialogs.showInfoNotification("QPCAT", "Results saved as '" + savedAs + "'"
                        + (savedAs.equals(requested) ? "" : " (file name for '" + requested + "')"));
                OperationLogger.getInstance().logEvent("RESULTS SAVED",
                        "Saved '" + savedAs + "' ("
                        + result.clusterCountText() + ", "
                        + result.getNCells() + " cells"
                        + (ifExists == FilenameSanitizer.IfExists.REPLACE ? ", replaced" : "") + ")");
            } catch (Exception ex) {
                logger.error("Failed to save results", ex);
                UserErrors.notify(logger, "QPCAT",
                        "Failed to save results: " + ex.getMessage());
            }
        });

        Button manageBtn = new Button("Manage Saved Results...");
        manageBtn.setTooltip(Tooltips.of(
                "View, select, and delete saved clustering results.\n"
                + "Shows the results folder location and total size on disk."));
        manageBtn.setOnAction(e -> showManageResultsDialog(qp));

        // "Open results folder": the folder holds this run's result JSON, plots,
        // and the reproducibility files (<name>_config.json, <name>_RUN_INFO.txt).
        Button openFolderBtn = new Button("Open results folder");
        openFolderBtn.setTooltip(Tooltips.of(
                "Open the folder on disk holding this result, its plots, and the\n"
                + "reproducibility files (<name>_config.json -- reload via Load Config\n"
                + "from file -- and <name>_RUN_INFO.txt, a record of every parameter)."));
        final java.io.File resultsFolder = resolveResultsFolder(result, qp, loadedResultName);
        openFolderBtn.setDisable(resultsFolder == null);
        openFolderBtn.setOnAction(e -> openFolder(resultsFolder));

        // "Save plot": whatever tab is on top, exactly as shown. One button rather
        // than a bespoke exporter per tab, because the tabs mix live JavaFX views
        // (heatmap, marker fingerprints, embedding scatter, 3D view) with static
        // PNGs already on disk (dotplot, matrix plot, PAGA, violin) -- only the
        // former have no export at all, and a snapshot covers both uniformly.
        Button savePlotBtn = new Button("Save plot...");
        savePlotBtn.setTooltip(Tooltips.of(
                "Save the plot in the current tab as a PNG, exactly as displayed.\n"
                + "Resolution follows the 'Plot resolution (DPI)' preference, so it matches the\n"
                + "figures QP-CAT writes itself rather than being a screenshot."));
        savePlotBtn.setOnAction(e -> savePlotSnapshot(tabPane, stage, resultsFolder));

        Button closeResultsBtn = new Button("Close");
        closeResultsBtn.setOnAction(e -> stage.close());
        buttonBar.getChildren().addAll(openFolderBtn, saveBtn, manageBtn,
                savePlotBtn, closeResultsBtn);

        // Disable save/manage if no project
        if (qp == null || qp.getProject() == null) {
            saveBtn.setDisable(true);
            saveBtn.setTooltip(Tooltips.of("A project must be open to save results."));
            manageBtn.setDisable(true);
        }

        // Lead with the at-a-glance tabs: the composition views first (image,
        // group, area, class), then the two marker tabs, then everything else.
        // Composition by annotation (rare) stays adjacent to them when present.
        // "By group" sits directly after "by image" because its own guidance is
        // to read "by image" first -- a cluster confined to one slide makes the
        // group test a test of staining.
        reorderLeadingTabs(tabPane, "Composition by image", "Composition by group",
                "Composition by area", "Composition by class", "Composition by annotation",
                "Marker Fingerprints", "Marker Rankings");
        tabPane.getSelectionModel().selectFirst();

        // Cluster-colors panel: edit each cluster's color (the "Cluster N"
        // PathClass color is the single source of truth), recolor the viewer +
        // interactive plots live, and regenerate the static PNGs on demand.
        Node colorPanel = buildClusterColorPanel(result, qupath, scatterHolder,
                pngViews, embName, loadedResultName, colorRefreshers);

        VBox mainContent = new VBox(8);
        // A degenerate partition is the one failure the plots hide: everything
        // renders, so the only clue is the viewer looking wrong. Say it at the
        // top of the window instead.
        Node qualityBanner = buildQualityBanner(result);
        if (qualityBanner != null) mainContent.getChildren().add(qualityBanner);
        // A requested output that did not arrive is a different kind of news:
        // the result is fine, one tab or figure is missing. It gets its own,
        // calmer banner rather than the amber one above.
        Node omittedBanner = buildOmittedBanner(result);
        if (omittedBanner != null) mainContent.getChildren().add(omittedBanner);
        // What the input audit noted, unless it was already shown before the run.
        if (!result.getInputNotes().isEmpty() && !result.isInputNotesShown()) {
            Label inputNotes = new Label("About the input data: "
                    + String.join(" ", result.getInputNotes()));
            inputNotes.setWrapText(true);
            WrapHeight.bind(inputNotes);
            mainContent.getChildren().add(inputNotes);
        }
        // What the run reported when it finished, so a reopened result says it too.
        if (!result.runNotes().isEmpty()) {
            Label runNotes = new Label(String.join(" ", result.runNotes()));
            runNotes.setWrapText(true);
            WrapHeight.bind(runNotes);
            mainContent.getChildren().add(runNotes);
        }
        mainContent.getChildren().add(tabPane);
        if (colorPanel != null) mainContent.getChildren().add(colorPanel);
        if (locationField != null) mainContent.getChildren().add(locationField);
        mainContent.getChildren().add(buttonBar);
        VBox.setVgrow(tabPane, javafx.scene.layout.Priority.ALWAYS);

        mainContent.setPadding(new Insets(10));
        Scene scene = new Scene(mainContent, RESULTS_SCENE_WIDTH,
                resultsSceneHeight(screenHeightFor(ownerStage)));
        stage.setScene(scene);
        stage.show();

        // Over-5 warning: too many saved results for this scope. Fired after the
        // dialog opens so the notification does not race the window.
        int scopeCount = result.getSavedScopeCount();
        if (scopeCount > 5) {
            final QuPathGUI qpFinal = qp;
            String scopeLbl = result.getSavedScopeLabel() != null
                    ? result.getSavedScopeLabel() : "this scope";
            Platform.runLater(() -> {
                Dialogs.showWarningNotification("QPCAT",
                        scopeCount + " saved clustering results now exist for "
                        + scopeLbl + ". Use 'Manage Saved Results...' to remove old ones.");
                if (qpFinal != null && qpFinal.getProject() != null) {
                    OperationLogger.getInstance().logEvent("RESULTS OVER LIMIT",
                            scopeCount + " saved results for scope '" + scopeLbl + "'");
                }
            });
        }
    }

    /** Width of the results window's scene at open. */
    static final double RESULTS_SCENE_WIDTH = 850;

    /** Height the results window's scene asks for when the screen allows it. */
    static final double RESULTS_SCENE_HEIGHT = 840;

    /**
     * Room left between the scene and the screen's visual bounds (the area minus
     * the taskbar) for the window frame and title bar, so an 840 px scene opens as a
     * window under 900 px on a 1080 px screen.
     */
    static final double RESULTS_SCENE_SCREEN_MARGIN = 60;

    /**
     * Height of the results window's scene at open for a screen whose visual bounds
     * (height minus the taskbar) are {@code visualBoundsHeight} px: 840 where it
     * fits, less on a shorter screen, never below 500. 650 left the 3D View's class
     * list with five visible rows above 12 classes.
     */
    /** Visual height of the screen holding {@code window}, or the primary screen's. */
    static double screenHeightFor(javafx.stage.Window window) {
        if (window != null && window.getWidth() > 0) {
            var screens = Screen.getScreensForRectangle(window.getX(), window.getY(),
                    window.getWidth(), window.getHeight());
            if (!screens.isEmpty()) return screens.get(0).getVisualBounds().getHeight();
        }
        return Screen.getPrimary().getVisualBounds().getHeight();
    }

    static double resultsSceneHeight(double visualBoundsHeight) {
        return Math.max(500, Math.min(RESULTS_SCENE_HEIGHT,
                visualBoundsHeight - RESULTS_SCENE_SCREEN_MARGIN));
    }

    /**
     * Resolve the on-disk folder that holds a result (its JSON, plots, and the
     * reproducibility files). Uses the saved path for a fresh run, or the
     * project results directory for a loaded past result. Null if unknown.
     */
    private static java.io.File resolveResultsFolder(ClusteringResult result,
                                                     QuPathGUI qp, String loadedResultName) {
        try {
            if (result != null && result.getSavedPath() != null) {
                java.io.File parent = new java.io.File(result.getSavedPath()).getParentFile();
                if (parent != null && parent.isDirectory()) return parent;
            }
            if (qp != null && qp.getProject() != null) {
                java.io.File dir = ClusteringResultManager.getResultsDirectory(qp.getProject()).toFile();
                if (dir.isDirectory()) return dir;
            }
        } catch (Exception e) {
            logger.debug("Could not resolve results folder: {}", e.getMessage());
        }
        return null;
    }

    /** Open a folder in the OS file browser, off the FX thread (Desktop blocks). */
    private static void openFolder(java.io.File folder) {
        if (folder == null || !folder.isDirectory()) {
            Dialogs.showWarningNotification("QPCAT", "Results folder is not available.");
            return;
        }
        Thread t = new Thread(() -> {
            try {
                if (java.awt.Desktop.isDesktopSupported()) {
                    java.awt.Desktop.getDesktop().open(folder);
                }
            } catch (Exception e) {
                logger.warn("Could not open results folder: {}", e.getMessage());
            }
        }, "QPCAT-OpenResultsFolder");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Resolve the set of project images a saved result was clustered over, so a
     * reopened result can point the "3D View" tab at the same scope instead of
     * falling back to the current image only.
     *
     * <p>Prefers the exact set of image ids referenced by the saved per-cell
     * back-references (robust to images added/removed since the run). Falls back
     * to the scope key: whole project, or a single image id. Returns {@code null}
     * when nothing can be resolved (older saves with no cell ids and no scope
     * key), which keeps the prior current-image behavior.</p>
     */
    @SuppressWarnings("unchecked")
    private static List<ProjectImageEntry<BufferedImage>> resolveClusteredScope(
            Project<?> project, SavedClusteringResult saved) {
        if (project == null || saved == null) return null;
        List<ProjectImageEntry<BufferedImage>> all = new ArrayList<>();
        for (ProjectImageEntry<?> e : project.getImageList()) {
            all.add((ProjectImageEntry<BufferedImage>) e);
        }
        // Preferred: the exact images whose cells were clustered.
        String[] ids = saved.getCellImageIds();
        if (ids != null && ids.length > 0) {
            java.util.Set<String> want = new java.util.LinkedHashSet<>();
            for (String id : ids) {
                if (id != null) want.add(id);
            }
            List<ProjectImageEntry<BufferedImage>> matched = new ArrayList<>();
            for (ProjectImageEntry<BufferedImage> e : all) {
                if (want.contains(e.getID())) matched.add(e);
            }
            if (!matched.isEmpty()) return matched;
        }
        // Fallback: scope key (whole project, or a single source image id).
        String key = saved.getScopeKey();
        if (SavedClusteringResult.PROJECT_SCOPE_KEY.equals(key)) {
            return all;
        }
        if (key != null) {
            for (ProjectImageEntry<BufferedImage> e : all) {
                if (key.equals(e.getID())) return List.of(e);
            }
        }
        return null;
    }

    /**
     * Show a chooser dialog to load and view past clustering results from the project.
     */
    public static void showPastResultsChooser(QuPathGUI qupath) {
        Project<?> project = qupath.getProject();
        if (project == null) {
            Dialogs.showWarningNotification("QPCAT",
                    "A project must be open to view past results.");
            return;
        }

        try {
            Map<String, String> summaries = ClusteringResultManager.listResultSummaries(project);
            if (summaries.isEmpty()) {
                Dialogs.showWarningNotification("QPCAT",
                        "No saved results found in this project.");
                return;
            }

            // Build display strings: "name -- summary"
            List<String> names = new ArrayList<>(summaries.keySet());
            List<String> displayItems = new ArrayList<>();
            for (String name : names) {
                displayItems.add(name + "  --  " + summaries.get(name));
            }

            ChoiceDialog<String> chooser = new ChoiceDialog<>(displayItems.get(0), displayItems);
            chooser.setTitle("QPCAT - View Past Results");
            chooser.setHeaderText("Select a saved result to view:");
            chooser.initOwner(qupath.getStage());

            var chosen = chooser.showAndWait();
            if (chosen.isEmpty()) return;

            // Extract the name (before " -- ")
            String selectedDisplay = chosen.get();
            int idx = displayItems.indexOf(selectedDisplay);
            String selectedName = names.get(idx);

            // Load and display
            var saved = ClusteringResultManager.loadSavedResult(project, selectedName);

            // Resolve plot paths
            ClusteringResult result = ClusteringResultManager.loadResult(project, selectedName);

            // Reconstruct the exact set of images this result was clustered over
            // (from the saved per-cell image ids / scope key) so the "3D View" tab
            // reads ALL of them, not just the current image. Without this a
            // reloaded project-wide result showed only the open image's cells.
            List<ProjectImageEntry<BufferedImage>> clusteredScope =
                    resolveClusteredScope(project, saved);
            showResultsDialog(qupath.getStage(), qupath, result,
                    saved.getEmbeddingMethod(),
                    saved.getAlgorithm(),
                    saved.getNormalization(),
                    selectedName,
                    clusteredScope);

        } catch (Exception e) {
            logger.error("Failed to load past results", e);
            UserErrors.notify(logger, "QPCAT",
                    "Failed to load results: " + e.getMessage());
        }
    }

    /**
     * Show a checkbox list of all saved clustering results so the user can
     * select and delete several at once. The header shows the results folder
     * location and its total on-disk size; each row shows the per-result size.
     */
    public static void showManageResultsDialog(QuPathGUI qupath) {
        Project<?> project = qupath != null ? qupath.getProject() : null;
        if (project == null) {
            Dialogs.showWarningNotification("QPCAT",
                    "A project must be open to manage saved results.");
            return;
        }

        try {
            List<ClusteringResultManager.ResultEntry> entries =
                    ClusteringResultManager.listResultEntries(project);
            if (entries.isEmpty()) {
                Dialogs.showWarningNotification("QPCAT",
                        "No saved results found in this project.");
                return;
            }

            java.nio.file.Path dir = ClusteringResultManager.getResultsDirectory(project);
            long totalSize = ClusteringResultManager.totalResultsSize(project);

            Dialog<ButtonType> dialog = new Dialog<>();
            dialog.initOwner(qupath.getStage());
            dialog.setTitle(VersionedTitle.of("QPCAT - Manage Saved Results"));
            dialog.setHeaderText("Check results to remove, then click Delete selected.\n"
                    + "Folder: " + dir + "\n"
                    + "Total size: " + ClusteringResultManager.formatBytes(totalSize)
                    + "   (" + entries.size() + " result(s))");
            dialog.setResizable(true);

            VBox rows = new VBox(4);
            rows.setPadding(new Insets(8));
            List<CheckBox> checks = new ArrayList<>();
            for (ClusteringResultManager.ResultEntry entry : entries) {
                String scope = entry.scopeLabel != null ? entry.scopeLabel : "(unscoped)";
                String label = entry.name
                        + "   --   " + (entry.timestamp.isEmpty() ? "" : entry.timestamp + "  ")
                        + entry.summary
                        + "   [" + scope + (entry.autoSaved ? ", auto" : "") + "]"
                        + "   (" + ClusteringResultManager.formatBytes(entry.sizeBytes) + ")"
                        // Edit lineage: deleting the parent of a rename loses the
                        // version you would step back to, so say what came from what.
                        + (entry.derivedFrom != null && !entry.derivedFrom.isBlank()
                            ? "   <- " + (entry.derivedOp != null ? entry.derivedOp : "edit")
                              + " of '" + entry.derivedFrom + "'"
                            : "");
                CheckBox cb = UiLabels.wrapped(DataCheckBoxes.of(label));
                cb.setUserData(entry.name);
                checks.add(cb);
                rows.getChildren().add(cb);
            }

            ScrollPane scroll = new ScrollPane(rows);
            scroll.setFitToWidth(true);
            scroll.setPrefSize(720, 420);

            dialog.getDialogPane().setContent(scroll);
            ButtonType deleteType = new ButtonType("Delete selected", ButtonBar.ButtonData.OK_DONE);
            dialog.getDialogPane().getButtonTypes().addAll(deleteType, ButtonType.CANCEL);

            var choice = dialog.showAndWait();
            if (choice.isEmpty() || choice.get() != deleteType) return;

            List<String> toDelete = new ArrayList<>();
            for (CheckBox cb : checks) {
                if (cb.isSelected()) toDelete.add((String) cb.getUserData());
            }
            if (toDelete.isEmpty()) {
                Dialogs.showInfoNotification("QPCAT", "Nothing selected; no results removed.");
                return;
            }

            boolean confirm = Dialogs.showConfirmDialog("QPCAT - Confirm delete",
                    "Permanently delete " + toDelete.size()
                    + " saved result(s)? This cannot be undone.");
            if (!confirm) return;

            int deleted = 0;
            for (String name : toDelete) {
                try {
                    ClusteringResultManager.deleteResult(project, name);
                    deleted++;
                } catch (Exception ex) {
                    logger.warn("Failed to delete result '{}': {}", name, ex.getMessage());
                }
            }
            long remaining = ClusteringResultManager.totalResultsSize(project);
            Dialogs.showInfoNotification("QPCAT",
                    "Deleted " + deleted + " result(s). Folder now "
                    + ClusteringResultManager.formatBytes(remaining) + ".");
            OperationLogger.getInstance().logEvent("RESULTS DELETED",
                    "Removed " + deleted + " saved result(s); folder now "
                    + ClusteringResultManager.formatBytes(remaining));

        } catch (Exception e) {
            logger.error("Failed to manage saved results", e);
            UserErrors.notify(logger, "QPCAT",
                    "Failed to manage saved results: " + e.getMessage());
        }
    }

    /**
     * Wrap content with an interpretive guide label at the top of the tab.
     */
    /** Backward-compatible overload (no documentation link, no extras). */
    private static VBox wrapWithGuide(javafx.scene.Node content, String guideText) {
        return wrapWithGuide(content, guideText, null, java.util.List.of());
    }

    /** Adds a Documentation hyperlink pointing at results.md#docAnchor. */
    private static VBox wrapWithGuide(javafx.scene.Node content, String guideText,
                                      String docAnchor) {
        return wrapWithGuide(content, guideText, docAnchor, java.util.List.of());
    }

    /** Adds a Documentation hyperlink plus any extras (e.g. the
     *  "How do these compare?" link on the three expression-view tabs). */
    private static VBox wrapWithGuide(javafx.scene.Node content, String guideText,
                                      String docAnchor,
                                      java.util.List<Hyperlink> extras) {
        Label guide = new Label(guideText);
        guide.setWrapText(true);
        guide.setStyle(BannerStyles.GUIDE_TEXT);
        guide.setMaxWidth(Double.MAX_VALUE);
        // Same one-line trap as the banners: a wrapping Label reports its
        // preferred height as a single line, and BorderPane sizes the center by
        // that, so a two-line guide lost its second line. This bar is on every
        // results tab, so it was the most-seen instance of the bug.
        WrapHeight.bind(guide);
        HBox.setHgrow(guide, Priority.ALWAYS);

        // A BorderPane, not an HBox: the right-hand region is laid out at its
        // preferred width FIRST and the center gets what is left. An HBox instead
        // shares out shortfall by shrinking children toward their minimums, which
        // is how the Documentation link ended up as "..." (or clipped away
        // entirely) whenever the window was narrower than the guide text.
        BorderPane bar = new BorderPane();
        bar.setStyle(BannerStyles.GUIDE_BAR);
        bar.setCenter(guide);
        BorderPane.setAlignment(guide, Pos.TOP_LEFT);

        VBox links = new VBox(2);
        links.setAlignment(Pos.TOP_RIGHT);
        for (Hyperlink x : extras) {
            styleGuideHyperlink(x);
            links.getChildren().add(x);
        }
        if (docAnchor != null) {
            Hyperlink doc = new Hyperlink("Documentation");
            styleGuideHyperlink(doc);
            doc.setOnAction(e -> QuPathGUI.openInBrowser(DOCS_BASE + "#" + docAnchor));
            links.getChildren().add(doc);
        }
        if (!links.getChildren().isEmpty()) {
            links.setMinWidth(Region.USE_PREF_SIZE);
            BorderPane.setMargin(links, new Insets(0, 0, 0, 8));
            BorderPane.setAlignment(links, Pos.TOP_RIGHT);
            bar.setRight(links);
        }

        VBox box = new VBox(bar, content);
        VBox.setVgrow(content, Priority.ALWAYS);
        return box;
    }

    /**
     * The plot content of a tab, with the {@link #wrapWithGuide} banner stripped.
     * Every tab's content is either the {@code VBox(bar, content)} that method
     * returns (the bar is always a {@code BorderPane}), or -- for the few tabs
     * that skip it -- the tab content itself.
     * <p>
     * If a {@code ScrollPane} sits in that content, its {@code getContent()} is
     * returned instead: snapshotting the ScrollPane captures only the current
     * viewport, silently cropping anything scrolled out of view. An embedding
     * scatter, 3D view or composition panel returns the panel itself: their scroll
     * panes hold the legend, a side panel or the pies alone, and each builds its
     * own figure.
     */
    static Node plotContentOf(Tab tab) {
        Node content = tab.getContent();
        if (content instanceof VBox vbox && vbox.getChildren().size() >= 2
                && vbox.getChildren().get(0) instanceof BorderPane) {
            content = vbox.getChildren().get(1);
        }
        EmbeddingScatterPanel scatter = findFirst(content, EmbeddingScatterPanel.class);
        if (scatter != null) {
            return scatter;
        }
        ClusterCompositionPanel composition = findFirst(content, ClusterCompositionPanel.class);
        if (composition != null) {
            return composition;
        }
        var pane3d = findFirst(content, qupath.ext.cluster3d.ui.Cluster3DNavigatorPane.class);
        if (pane3d != null) {
            return pane3d;
        }
        ScrollPane scroll = findFirst(content, ScrollPane.class);
        return (scroll != null && scroll.getContent() != null) ? scroll.getContent() : content;
    }

    /**
     * First node of this type in this subtree (depth-first), or null.
     * <p>
     * Does NOT descend into other {@link Control}s. A {@code TableView} or
     * {@code ListView} builds its own scrolling machinery inside its skin, and
     * that machinery only realises the visible rows -- returning it would export
     * a table missing every row the user had not scrolled to. Stopping at the
     * control keeps the whole control in frame instead.
     */
    private static <T extends Node> T findFirst(Node node, Class<T> type) {
        if (type.isInstance(node)) {
            return type.cast(node);
        }
        if (node instanceof Control) {
            return null;
        }
        if (node instanceof Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) {
                T found = findFirst(child, type);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    /**
     * Save the currently selected results tab as a PNG, exactly as displayed.
     * <p>
     * Rendered at the "Plot resolution (DPI)" preference rather than 1:1, so the tabs with no
     * matplotlib equivalent (heatmap, marker fingerprints) do not end up as the
     * only screen-resolution figures in the folder.
     */
    private static void savePlotSnapshot(TabPane tabPane, Stage stage, File resultsFolder) {
        Tab tab = tabPane.getSelectionModel().getSelectedItem();
        if (tab == null) {
            return;
        }
        Node target = plotContentOf(tab);
        if (target == null) {
            Dialogs.showWarningNotification("QPCAT", "This tab has nothing to save.");
            return;
        }

        FileChooser chooser = new FileChooser();
        chooser.setTitle("Save plot as PNG");
        chooser.getExtensionFilters().add(
                new FileChooser.ExtensionFilter("PNG image", "*.png"));
        chooser.setInitialFileName(FilenameSanitizer.sanitize(tab.getText()) + ".png");
        // Default to this result's own folder, where its other plots already live,
        // rather than the OS default of the home directory.
        if (resultsFolder != null && resultsFolder.isDirectory()) {
            chooser.setInitialDirectory(resultsFolder);
        }
        File file = chooser.showSaveDialog(stage);
        if (file == null) {
            return;
        }

        try {
            double scale = QpcatPreferences.getSavedPlotSnapshotScale();
            BufferedImage buffered;
            if (target instanceof ClusterCompositionPanel composition) {
                // The composition tabs draw their figure (title, legend, pies) off
                // the scene graph, the same picture Export figure + table writes;
                // a snapshot of the tab held the pies with no legend.
                buffered = composition.renderFigure(scale);
            } else {
                SnapshotParameters params = new SnapshotParameters();
                params.setTransform(Transform.scale(scale, scale));
                Node figure = target instanceof EmbeddingScatterPanel scatter
                        ? scatter.exportView(scale)
                        : target instanceof qupath.ext.cluster3d.ui.Cluster3DNavigatorPane pane3d
                                ? pane3d.exportView(scale) : target;
                WritableImage image = figure.snapshot(params, null);
                buffered = SwingFXUtils.fromFXImage(image, null);
            }
            ImageIO.write(buffered, "png", file);
            // Same export convention as every other QP-CAT export: say where it
            // went and open the folder, rather than only naming the file.
            ExportLocation.announce(file.getParentFile(), "plot '" + tab.getText() + "'");
        } catch (Exception e) {
            logger.error("Failed to write plot snapshot", e);
            UserErrors.notify(logger, "QPCAT", "Could not write PNG: " + e.getMessage());
        }
    }

    private static void styleGuideHyperlink(Hyperlink h) {
        h.setStyle(BannerStyles.GUIDE_LINK);
        h.setBorder(null);
        // Never ellipsize a link the user is meant to find and click.
        h.setMinWidth(Region.USE_PREF_SIZE);
    }

    /** "Compare expression views" hyperlink shared by Heatmap, Dotplot,
     *  and Matrix Plot tabs. Each tab gets its own instance because a
     *  Hyperlink node can have only one parent. */
    private static Hyperlink makeCompareExpressionViewsLink() {
        Hyperlink link = new Hyperlink("Compare expression views");
        link.setOnAction(e -> showExpressionViewComparison());
        return link;
    }

    /** Build a Results-dialog tab from a PNG written by the Python clustering
     *  script. Returns null when the file cannot be loaded. When
     *  withCompareLink is true (Heatmap / Dotplot / Matrix Plot), the guide
     *  bar also exposes the "Compare expression views" hyperlink. */
    /** Turn a raw plot key like "spatial_scatter" into a readable tab label
     *  ("Spatial Scatter") as a fallback for any key without an explicit name. */
    private static String prettifyKey(String key) {
        if (key == null || key.isBlank()) return "Plot";
        StringBuilder sb = new StringBuilder();
        for (String p : key.split("[_\\s]+")) {
            if (p.isEmpty()) continue;
            if (sb.length() > 0) sb.append(' ');
            sb.append(Character.toUpperCase(p.charAt(0)));
            if (p.length() > 1) sb.append(p.substring(1));
        }
        return sb.length() == 0 ? "Plot" : sb.toString();
    }

    /**
     * One "Spatial Scatter" tab for a MULTI-IMAGE run: an image dropdown swaps the
     * displayed per-image spatial-distribution PNG. Spatial coordinates from different
     * images share no frame, so they are never overlaid -- the user picks one image.
     */
    private static Tab buildSpatialScatterTab(java.util.LinkedHashMap<String, String> byImage) {
        ZoomableImagePane pane = new ZoomableImagePane();

        ComboBox<String> imageBox = new ComboBox<>();
        imageBox.getItems().addAll(byImage.keySet());
        Runnable load = () -> {
            String name = imageBox.getValue();
            String path = (name != null) ? byImage.get(name) : null;
            if (path != null) {
                java.io.File f = new java.io.File(path);
                if (f.exists()) {
                    pane.setImage(new javafx.scene.image.Image(f.toURI().toString(), true));
                }
            }
        };
        imageBox.valueProperty().addListener((o, a, b) -> load.run());
        imageBox.getSelectionModel().selectFirst();
        load.run();

        HBox picker = new HBox(8, new Label("Image:"), imageBox,
                new Label("(" + byImage.size() + " images -- coordinates are per image, "
                        + "not overlaid)"));
        picker.setAlignment(Pos.CENTER_LEFT);
        picker.setPadding(new Insets(6));

        VBox box = new VBox(4, picker, pane);
        VBox.setVgrow(pane, Priority.ALWAYS);
        return new Tab("Spatial Scatter", box);
    }

    private static Tab buildPlotTabFromPng(String key, String filePath, boolean withCompareLink) {
        return buildPlotTabFromPng(key, filePath, withCompareLink, null);
    }

    /**
     * Move the named tabs to the front of the TabPane, in the given order,
     * skipping any that are absent. Used so the at-a-glance tabs lead.
     */
    /**
     * Banner listing this run's degenerate-partition warnings, or null when the
     * partition looks usable. The text comes from
     * {@code run_clustering.cluster_quality_warnings} -- kept Python-side because
     * that is where the label array and the algorithm name both live.
     */
    static Node buildQualityBanner(ClusteringResult result) {
        return buildNoticeBanner(result.getQualityWarnings(),
                "This result may not be usable",
                "#7a2e00", "#6b4e00", "#fff3cd", "#d9a400");
    }

    /**
     * Banner for outputs the run was asked for and did not produce. Neutral
     * styling on purpose: everything else in the result stands.
     */
    static Node buildOmittedBanner(ClusteringResult result) {
        return buildNoticeBanner(result.getOmittedOutputs(),
                "Not produced in this run",
                "#2b4a6f", "#3d5570", "#eef3f8", "#9fb3c8");
    }

    /**
     * One banner shape for both notice kinds, so the wrap-height handling below
     * is written once.
     *
     * @param items lines to list; null banner when empty
     * @param heading bold first line
     * @param headColor heading text color
     * @param textColor item text color
     * @param background banner background
     * @param border banner border
     * @return the banner, or null when there is nothing to say
     */
    private static Node buildNoticeBanner(List<String> items, String heading,
                                          String headColor, String textColor,
                                          String background, String border) {
        if (items == null || items.isEmpty()) return null;

        Label head = new Label(heading);
        head.setStyle("-fx-font-weight: bold; -fx-text-fill: " + headColor + ";");

        VBox details = new VBox(4);
        for (String w : items) {
            Label l = new Label("- " + w);
            l.setWrapText(true);
            l.setStyle("-fx-text-fill: " + textColor + ";");
            // The tab pane below takes all the spare height, so the VBox shrinks this
            // banner to its MINIMUM, and a warning that cannot be read in full is not
            // a warning.
            //
            // USE_PREF_SIZE alone does NOT fix this, which is why the sentence was
            // still ellipsizing after that was tried: it resolves to
            // computePrefHeight(-1), and a wrapped Label asked for its preferred
            // height at an UNKNOWN width answers with ONE LINE. The height has to be
            // recomputed against the width the label actually got, so it is set from
            // a width listener instead.
            WrapHeight.bind(l);
            details.getChildren().add(l);
        }

        // Collapsible, because it is the one banner that cannot be dismissed by acting
        // on it: the run has already happened. The heading stays when collapsed, so the
        // caveat does not disappear from a window someone screenshots.
        Button toggle = new Button("Hide");
        toggle.setStyle("-fx-font-size: 10px;");
        toggle.setOnAction(e -> {
            boolean show = !details.isVisible();
            details.setVisible(show);
            details.setManaged(show);
            toggle.setText(show ? "Hide" : "Show");
        });
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox headRow = new HBox(8, head, spacer, toggle);
        headRow.setAlignment(Pos.CENTER_LEFT);

        VBox box = new VBox(4, headRow, details);
        // Same trap one level up, but USE_PREF_SIZE is the right answer HERE: a
        // VBox re-evaluates the sentinel on every layout pass and computes its
        // preferred height from its children, whose own minimum heights the
        // listeners above keep correct for the width they were given.
        box.setMinHeight(Region.USE_PREF_SIZE);
        box.setStyle("-fx-font-size: 11px; -fx-background-color: " + background
                + "; -fx-padding: 8; -fx-border-color: " + border + "; -fx-border-width: 1;");
        return box;
    }

    /**
     * Cells per cluster, index-aligned to the heatmap rows.
     *
     * @param result the run to count
     * @return counts indexed by cluster id, or null when the labels are absent
     */
    private static int[] clusterCellCounts(ClusteringResult result) {
        int[] labels = result.getClusterLabels();
        if (labels == null || result.getNClusters() <= 0) {
            return null;
        }
        int[] counts = new int[result.getNClusters()];
        for (int label : labels) {
            if (label >= 0 && label < counts.length) {
                counts[label]++;
            }
        }
        return counts;
    }

    /**
     * What the current object selection does to a current-image run, or null
     * when it does nothing.
     * <p>
     * {@code runClustering} narrows to the selection when there is one: selected
     * annotations contribute the detections inside them, selected detections are
     * used directly. That is deliberate and useful, but it happened silently --
     * a single cell left selected produced a one-row matrix, and the only sign
     * was a log line about the matrix shape.
     *
     * @return a sentence for the pre-flight box, or null when the whole image
     *         will be used
     */
    private String describeSelectionScope() {
        if (mode == RunMode.ANALYZE_EXISTING || scopeSection == null
                || !scopeSection.isCurrentImage() || qupath.getImageData() == null) {
            return null;   // project scopes ignore the viewer selection entirely
        }
        var hierarchy = qupath.getImageData().getHierarchy();
        var selected = hierarchy.getSelectionModel().getSelectedObjects();
        if (selected == null || selected.isEmpty()) {
            return null;
        }
        long annotations = selected.stream().filter(PathObject::isAnnotation).count();
        long detections = selected.stream().filter(PathObject::isDetection).count();
        int total = hierarchy.getDetectionObjects().size();
        if (annotations > 0) {
            return String.format(
                    "Scope: %,d annotation(s) are selected, so this run uses only the "
                    + "detections inside them, not all %,d in the image. Clear the "
                    + "selection to use the whole image.", annotations, total);
        }
        if (detections > 0) {
            return String.format(
                    "Scope: %,d of the %,d detections in this image are SELECTED, so this "
                    + "run uses only those.%s Clear the selection to use the whole image.",
                    detections, total,
                    detections < 3 ? "  That is too few to cluster." : "");
        }
        return null;
    }

    /**
     * Markers that were selected in more than one compartment.
     * <p>
     * Redundancy is the SAME marker measured twice -- {@code Nucleus: Ki67 mean}
     * beside {@code Cytoplasm: Ki67 mean} -- because a marker's compartments are
     * highly correlated. Two DIFFERENT markers from different compartments,
     * nuclear Ki67 and cytoplasmic CD45, share nothing and are not redundant.
     * <p>
     * The earlier test was "more selected features than distinct markers", which
     * is true the moment any measurement without a colon is selected (a shape
     * ratio, an embedding column), so a panel with no shared marker at all was
     * told it had a redundant cross-product.
     *
     * @param selected measurement names as they appear in the list
     * @return markers appearing in 2+ compartments, in selection order
     */
    static List<String> markersInSeveralCompartments(List<String> selected) {
        Map<String, java.util.Set<String>> byMarker = new LinkedHashMap<>();
        if (selected != null) {
            for (String s : selected) {
                if (s == null) {
                    continue;
                }
                String[] parts = s.split(":\\s*");
                if (parts.length >= 2) {
                    byMarker.computeIfAbsent(parts[1].trim(),
                            k -> new java.util.LinkedHashSet<>()).add(parts[0].trim());
                }
            }
        }
        List<String> out = new ArrayList<>();
        for (var e : byMarker.entrySet()) {
            if (e.getValue().size() > 1) {
                out.add(e.getKey());
            }
        }
        return out;
    }

    private static void reorderLeadingTabs(TabPane tabPane, String... orderedTitles) {
        int target = 0;
        for (String title : orderedTitles) {
            for (int i = target; i < tabPane.getTabs().size(); i++) {
                Tab t = tabPane.getTabs().get(i);
                if (title.equals(t.getText())) {
                    if (i != target) {
                        tabPane.getTabs().remove(i);
                        tabPane.getTabs().add(target, t);
                    }
                    target++;
                    break;
                }
            }
        }
    }

    /**
     * Channel name -> packed RGB color from the open image's metadata. The color
     * is the channel's assigned color, independent of whether it is toggled on in
     * the Viewer. Empty when no image / no channels are available.
     */
    private static Map<String, Integer> readChannelColors(QuPathGUI qupath) {
        Map<String, Integer> out = new LinkedHashMap<>();
        if (qupath == null) return out;
        try {
            var data = qupath.getImageData();
            if (data == null) return out;
            for (qupath.lib.images.servers.ImageChannel ch
                    : data.getServer().getMetadata().getChannels()) {
                if (ch == null) continue;
                String name = ch.getName();
                Integer color = ch.getColor();
                if (name != null && !name.isBlank() && color != null) {
                    out.putIfAbsent(name, color);
                }
            }
        } catch (Exception e) {
            logger.debug("Could not read channel colors: {}", e.getMessage());
        }
        return out;
    }

    /**
     * The PathClass that carries a cluster's color. For a renamed / merged result
     * this is the custom name -- the detections were relabelled to it, so looking
     * up "Cluster N" would read (and edit) a class nothing is classified as, and
     * the viewer overlay would silently ignore every color change.
     */
    private static String clusterClassName(ClusteringResult result, int id) {
        return result != null ? result.clusterName(id) : "Cluster " + id;
    }

    /**
     * Display name for a cluster identified by its label as a STRING, which is how
     * the Python-side spatial results and marker rankings key their clusters.
     * A non-numeric key is already a display name (the post-hoc spatial route keys
     * by PathClass name), so it is returned as-is rather than prefixed again.
     *
     * @param result source of renamed cluster labels; may be null
     * @param key    cluster label, either a plain integer or a class name
     * @return the name to show
     */
    static String clusterNameForKey(ClusteringResult result, String key) {
        if (key == null) {
            return "Cluster null";
        }
        String trimmed = key.trim();
        try {
            int label = Integer.parseInt(trimmed);
            return result != null ? result.clusterName(label) : "Cluster " + label;
        } catch (NumberFormatException ignore) {
            // Not a plain label -- it is already a name.
        }
        return trimmed.isEmpty() ? "Cluster " + key : trimmed;
    }

    /**
     * Build the collapsible "Cluster colors" panel for the Results dialog. Each
     * cluster gets a ColorPicker seeded from its "Cluster N" PathClass color (the
     * single source of truth). Editing a color updates the class, repaints the
     * viewer overlay, and live-recolors the interactive scatter. A bulk "Apply
     * palette..." button recolors every cluster from a named palette, and a
     * "Regenerate static plots" button (plus the auto-regenerate preference)
     * rebuilds the color-dependent PNGs. Returns null when there are no non-noise
     * clusters.
     *
     * <p>The swatch grid wraps and sits in a scroll area that grows with the
     * panel, so a large cluster count (e.g. 25) is not crammed into a fixed
     * sliver above the buttons.</p>
     */
    private static Node buildClusterColorPanel(ClusteringResult result, QuPathGUI qupath,
            EmbeddingScatterPanel[] scatterHolder, Map<String, ImageView> pngViews,
            String embName, String loadedResultName, List<Runnable> colorRefreshers) {
        int[] labels = result.getClusterLabels();
        if (labels == null) return null;
        java.util.TreeSet<Integer> ids = new java.util.TreeSet<>();
        for (int v : labels) if (v >= 0) ids.add(v);
        if (ids.isEmpty()) return null;

        // A single compact bar. The docked results window has no vertical room for
        // 20+ color pickers (the tab area takes it all), so editing happens in a
        // dedicated resizable dialog instead of a thin scroll sliver.
        Button editBtn = new Button("Edit cluster colors (" + ids.size() + ")...");
        editBtn.setOnAction(e -> {
            javafx.stage.Window w = editBtn.getScene() != null ? editBtn.getScene().getWindow() : null;
            Stage owner = (w instanceof Stage) ? (Stage) w : (qupath != null ? qupath.getStage() : null);
            showClusterColorEditor(owner, result, qupath, scatterHolder, pngViews,
                    embName, loadedResultName, colorRefreshers);
        });

        // Rename / merge clusters, scoped to the SAME images this result covers.
        // Pre-selects the loaded result (or, for a fresh run, its auto-saved name)
        // in the manage dialog so the relabel reaches exactly the run's images.
        Button manageBtn = new Button("Modify clusters...");
        manageBtn.setTooltip(Tooltips.of("Rename, merge, sub-cluster or split these populations, across "
                + "the same images this result was clustered over."));
        manageBtn.setDisable(qupath == null);
        final String presetName = loadedResultName != null
                ? loadedResultName : result.getSavedName();
        manageBtn.setOnAction(e -> new ClusterManagementDialog(qupath, presetName).show());

        Label hint = new Label("Cluster colors are the QuPath \"Cluster N\" class colors "
                + "(one source of truth). Editing recolors the image overlay and the plots; "
                + "the palette is saved with this result and restored when you reopen it. "
                + "Renaming, merging and sub-clustering apply across the same images this "
                + "result covers.");
        hint.setStyle("-fx-font-size: 10px; -fx-text-fill: derive(-fx-text-base-color, 25%);");
        hint.setWrapText(true);
        WrapHeight.bind(hint);

        HBox bar = new HBox(10, new Label("Cluster colors:"), editBtn, manageBtn);
        bar.setAlignment(Pos.CENTER_LEFT);
        VBox box = new VBox(3, bar, hint);
        box.setPadding(new Insets(2, 0, 0, 0));
        return box;
    }

    /**
     * Roomy, resizable editor for per-cluster colors. Shows every cluster's
     * ColorPicker in a wrapping grid that fills the window (resize for more), plus
     * bulk "Apply palette...", "Reset to defaults", and "Regenerate static plots".
     * Editing a color updates the "Cluster N" PathClass (the source of truth),
     * live-recolors the viewer + interactive scatter, and (for a reopened saved
     * result) persists the palette to the result JSON.
     */
    private static void showClusterColorEditor(Stage owner, ClusteringResult result,
            QuPathGUI qupath, EmbeddingScatterPanel[] scatterHolder,
            Map<String, ImageView> pngViews, String embName, String loadedResultName,
            List<Runnable> colorRefreshers) {
        int[] labels = result.getClusterLabels();
        if (labels == null) return;
        java.util.TreeSet<Integer> ids = new java.util.TreeSet<>();
        for (int v : labels) if (v >= 0) ids.add(v);
        if (ids.isEmpty()) return;

        // Recolor the other cluster-colored panels (composition pies + legend,
        // fingerprints) after any edit. The scatter is refreshed by applyClusterColor.
        Runnable refreshPanels = () -> {
            if (colorRefreshers != null) {
                for (Runnable r : colorRefreshers) {
                    try {
                        r.run();
                    } catch (Exception ex) {
                        logger.trace("Color refresher skipped (panel may be gone): {}", ex.getMessage());
                    }
                }
            }
        };

        final Map<Integer, ColorPicker> pickers = new java.util.LinkedHashMap<>();

        Runnable persist = () -> {
            if (loadedResultName != null && qupath != null && qupath.getProject() != null) {
                try {
                    ClusteringResultManager.persistCurrentPalette(
                            qupath.getProject(), loadedResultName, result.getClusterLabels());
                } catch (Exception ex) {
                    logger.warn("Could not persist palette to result '{}': {}",
                            loadedResultName, ex.getMessage());
                }
            }
        };

        Button regenBtn = new Button("Regenerate static plots");
        regenBtn.setTooltip(Tooltips.of("Rebuild the static embedding / spatial PNGs "
                + "using the current cluster colors. The interactive plots already "
                + "recolor instantly; this refreshes the saved PNG images too."));

        FlowPane swatches = new FlowPane(14, 10);
        swatches.setPadding(new Insets(10));
        for (int id : ids) {
            Integer rgb = CellClasses.colorOf(clusterClassName(result, id));
            Color init = rgb != null
                    ? Color.rgb(ColorTools.red(rgb), ColorTools.green(rgb), ColorTools.blue(rgb))
                    : EmbeddingScatterPanel.clusterColorFor(id);
            ColorPicker picker = new ColorPicker(init);
            picker.setStyle("-fx-color-label-visible: false;");
            pickers.put(id, picker);
            final int cid = id;
            picker.setOnAction(e -> {
                applyClusterColor(clusterClassName(result, cid), cid, picker.getValue(),
                        qupath, scatterHolder);
                refreshPanels.run();
                persist.run();
                if (QpcatPreferences.isClusterAutoRegeneratePlots() && !regenBtn.isDisabled()) {
                    regenerateStaticPlots(result, qupath, pngViews, embName,
                            loadedResultName, regenBtn, false);
                }
            });
            HBox row = new HBox(5, picker, new Label(clusterClassName(result, id)));
            row.setAlignment(Pos.CENTER_LEFT);
            row.setMinWidth(150);
            swatches.getChildren().add(row);
        }

        // Nothing to regenerate unless the color-dependent PNGs were saved.
        boolean hasColorPngs = result.getPlotPaths() != null
                && (result.getPlotPaths().containsKey("embedding")
                    || result.getPlotPaths().containsKey("spatial_scatter"));
        regenBtn.setDisable(!hasColorPngs);
        regenBtn.setOnAction(e -> regenerateStaticPlots(result, qupath, pngViews, embName,
                loadedResultName, regenBtn, true));

        // Reseed every picker from the live PathClasses (after a bulk change).
        Runnable reseed = () -> {
            for (Map.Entry<Integer, ColorPicker> en : pickers.entrySet()) {
                Integer c = CellClasses.colorOf(
                        clusterClassName(result, en.getKey()));
                if (c != null) {
                    en.getValue().setValue(Color.rgb(
                            ColorTools.red(c), ColorTools.green(c), ColorTools.blue(c)));
                }
            }
            if (scatterHolder[0] != null) scatterHolder[0].refreshColors();
            refreshPanels.run();
            persist.run();
        };

        Button paletteBtn = new Button("Apply palette...");
        paletteBtn.setTooltip(Tooltips.of("Recolor every cluster at once from a named "
                + "color palette (viridis, tab20, ...)."));
        paletteBtn.setDisable(qupath == null);
        paletteBtn.setOnAction(e -> {
            ClusterColorPaletteDialog.show(qupath);
            reseed.run();
        });

        Button resetBtn = new Button("Reset to defaults");
        resetBtn.setTooltip(Tooltips.of("Restore the default (tab20) palette color for every cluster."));
        resetBtn.setOnAction(e -> {
            for (int id : ids) {
                int def = EmbeddingScatterPanel.defaultClusterRgb(id);
                applyClusterColor(clusterClassName(result, id), id, Color.rgb(
                        ColorTools.red(def), ColorTools.green(def), ColorTools.blue(def)),
                        qupath, scatterHolder);
            }
            reseed.run();
        });

        Label hint = new Label("Each cluster's color is its QuPath class color (\"Cluster N\", or "
                + "the name you gave it) -- editing here recolors the image overlay and every "
                + "plot. The palette is saved with this result and restored when you reopen it.");
        hint.setStyle("-fx-font-size: 11px; -fx-text-fill: derive(-fx-text-base-color, 25%);");
        hint.setWrapText(true);
        WrapHeight.bind(hint);

        ScrollPane scroll = new ScrollPane(swatches);
        scroll.setFitToWidth(true);
        VBox.setVgrow(scroll, javafx.scene.layout.Priority.ALWAYS);

        Button closeBtn = new Button("Close");
        javafx.scene.layout.Region spacer = new javafx.scene.layout.Region();
        HBox.setHgrow(spacer, javafx.scene.layout.Priority.ALWAYS);
        HBox buttons = new HBox(10, paletteBtn, resetBtn, regenBtn, spacer, closeBtn);
        buttons.setAlignment(Pos.CENTER_LEFT);

        VBox content = new VBox(8, hint, scroll, buttons);
        content.setPadding(new Insets(12));

        Stage dlg = new Stage();
        if (owner != null) dlg.initOwner(owner);
        dlg.setTitle("Cluster colors (" + ids.size() + ")");
        dlg.setScene(new Scene(content, 640, 560));
        dlg.setResizable(true);
        closeBtn.setOnAction(e -> dlg.close());
        dlg.show();
    }

    /**
     * Set a cluster's PathClass color (the source of truth), repaint the viewer
     * overlay, and live-recolor the interactive scatter.
     */
    private static void applyClusterColor(String className, int clusterId, Color c,
                                          QuPathGUI qupath,
                                          EmbeddingScatterPanel[] scatterHolder) {
        if (c == null) return;
        int rgb = ColorTools.packRGB(
                (int) Math.round(c.getRed() * 255),
                (int) Math.round(c.getGreen() * 255),
                (int) Math.round(c.getBlue() * 255));
        try {
            CellClasses.forName(className, "Cluster name").setColor(rgb);
        } catch (CellClasses.ClassNameException ex) {
            UserErrors.notify(logger, "QPCAT", ex.getMessage());
            return;
        }
        if (qupath != null) {
            try {
                // "Cluster N" colors are QuPath-wide, so refresh EVERY open viewer, not
                // just the active one -- otherwise other open images keep stale colors.
                // repaintEntireImage() alone reuses the cached detection-overlay tiles
                // (keyed by class color), so the recolor would not show until the
                // hierarchy fires a change event that invalidates that cache.
                for (var viewer : qupath.getAllViewers()) {
                    if (viewer == null) continue;
                    var hierarchy = viewer.getHierarchy();
                    if (hierarchy != null) {
                        hierarchy.fireHierarchyChangedEvent(ClusteringDialog.class);
                    }
                    viewer.repaintEntireImage();
                }
            } catch (Exception ignore) { /* no open viewer */ }
        }
        if (scatterHolder[0] != null) scatterHolder[0].refreshColors();
    }

    /**
     * Regenerate the color-dependent PNGs (embedding / spatial scatter) with the
     * current palette, off the FX thread, then reload them in place. When
     * {@code userInitiated} is false the call came from the auto-regenerate
     * preference, so we first show an informational notice explaining why the
     * plots are changing.
     */
    private static void regenerateStaticPlots(ClusteringResult result, QuPathGUI qupath,
            Map<String, ImageView> pngViews, String embName, String loadedResultName,
            Button regenBtn, boolean userInitiated) {
        Map<String, String> plotPaths = result.getPlotPaths();
        if (plotPaths == null) return;
        boolean wantEmbedding = plotPaths.containsKey("embedding");
        // Skip spatial regen for multi-image runs: the shown spatial plots are the
        // per-image "spatial_scatter::<name>" PNGs (which the regenerator, lacking image
        // labels, cannot rebuild), and we must not resurrect a misleading overlaid one.
        boolean hasPerImageSpatial = plotPaths.keySet().stream()
                .anyMatch(k -> k.startsWith("spatial_scatter::"));
        boolean wantSpatial = plotPaths.containsKey("spatial_scatter") && !hasPerImageSpatial;
        if (!wantEmbedding && !wantSpatial) return;
        if (result.getEmbedding() == null || result.getClusterLabels() == null) return;

        String anyPath = wantEmbedding ? plotPaths.get("embedding") : plotPaths.get("spatial_scatter");
        java.io.File dir = new java.io.File(anyPath).getParentFile();
        if (dir == null) return;

        // Palette indexed by cluster id, from the source-of-truth PathClasses.
        int maxId = 0;
        for (int v : result.getClusterLabels()) if (v > maxId) maxId = v;
        java.util.List<String> colors = new java.util.ArrayList<>();
        for (int i = 0; i <= maxId; i++) {
            Integer rgb = CellClasses.colorOf(clusterClassName(result, i));
            colors.add(rgb != null ? ClusterPalette.toHex(rgb) : ClusterPalette.hexFor(i));
        }

        // Spatial-scatter coordinates come from the per-cell references.
        // Drawn in microns when every cell's image has a known pixel size.
        double[][] coords = null;
        String coordUnit = "px";
        if (wantSpatial && result.getCellRefs() != null) {
            var refs = result.getCellRefs();
            boolean microns = true;
            for (int i = 0; microns && i < refs.length; i++) {
                microns = refs[i] == null || result.pixelSizeUmOf(refs[i]) != null;
            }
            coords = new double[refs.length][2];
            for (int i = 0; i < refs.length; i++) {
                double f = microns && refs[i] != null ? result.pixelSizeUmOf(refs[i]) : 1.0;
                coords[i][0] = refs[i] != null ? refs[i].getX() * f : 0;
                coords[i][1] = refs[i] != null ? refs[i].getY() * f : 0;
            }
            coordUnit = microns ? "um" : "px";
        }

        if (!userInitiated) {
            Dialogs.showInfoNotification("QPCAT",
                    "Regenerating static plots to match the new cluster colors "
                    + "(auto-regenerate preference is on).");
        }

        final double[][] fCoords = coords;
        final String fCoordUnit = coordUnit;
        final java.util.List<String> fColors = colors;
        final int dpi = QpcatPreferences.getClusterPlotDpi();
        final String prevText = regenBtn.getText();
        regenBtn.setDisable(true);
        regenBtn.setText("Regenerating...");
        if (regenBtn.getScene() != null) {
            regenBtn.getScene().setCursor(javafx.scene.Cursor.WAIT);
        }

        Thread t = new Thread(() -> {
            Map<String, String> newPaths;
            try {
                newPaths = PlotRegenerator.regenerate(result.getEmbedding(),
                        result.getClusterLabels(), fCoords, fCoordUnit, fColors, embName, dpi,
                        dir.toPath(), null);
            } catch (Exception ex) {
                logger.error("Plot regeneration failed", ex);
                Platform.runLater(() -> {
                    restoreRegenButton(regenBtn, prevText);
                    UserErrors.notify(logger, "QPCAT",
                            "Could not regenerate plots: " + ex.getMessage());
                });
                return;
            }
            Platform.runLater(() -> {
                for (var e : newPaths.entrySet()) {
                    ImageView iv = pngViews.get(e.getKey());
                    if (iv != null) {
                        iv.setImage(new javafx.scene.image.Image(
                                new java.io.File(e.getValue()).toURI().toString()));
                    }
                }
                restoreRegenButton(regenBtn, prevText);
                if (userInitiated) {
                    Dialogs.showInfoNotification("QPCAT",
                            "Static plots regenerated (" + newPaths.size() + ").");
                }
            });
        }, "QPCAT-RegeneratePlots");
        t.setDaemon(true);
        t.start();
    }

    private static void restoreRegenButton(Button regenBtn, String text) {
        regenBtn.setDisable(false);
        regenBtn.setText(text);
        if (regenBtn.getScene() != null) {
            regenBtn.getScene().setCursor(javafx.scene.Cursor.DEFAULT);
        }
    }

    /**
     * As {@link #buildPlotTabFromPng(String, String, boolean)} but, when
     * {@code viewSink} is non-null, registers the created ImageView under
     * {@code key} so the caller can reload the image in place after the PNG is
     * regenerated with a new palette (see the "Regenerate static plots" action).
     */
    private static Tab buildPlotTabFromPng(String key, String filePath, boolean withCompareLink,
                                           Map<String, ImageView> viewSink) {
        try {
            javafx.scene.image.Image img = new javafx.scene.image.Image(
                    new File(filePath).toURI().toString());
            ZoomableImagePane plotBox = new ZoomableImagePane();
            plotBox.setImage(img);
            if (viewSink != null) viewSink.put(key, plotBox.getView());

            String tabName;
            String guide;
            String docAnchor;
            switch (key) {
                case "dotplot" -> {
                    tabName = "Dotplot";
                    // The dot SIZE is scanpy's `obs_tidy > expression_cutoff` over
                    // adata.X, which here is the NORMALIZED matrix -- so what it
                    // means depends on the Normalization setting, and under
                    // z-score it is not "expressing" at all. The figure's own
                    // caption states the cutoff and the units for the run that
                    // produced it; this text cannot, because it is shared.
                    guide = "Dot size = fraction of the cluster's cells above the cutoff named "
                            + "in the caption under the figure. Dot color = the cluster's mean, "
                            + "rescaled per marker so the column's highest cluster takes the "
                            + "top of the color scale (1) -- colors are not comparable across "
                            + "columns.\n"
                            + "What the size means follows the Normalization setting, and the "
                            + "caption says which. Min-Max or None: a large dot means most of the "
                            + "cluster has any signal above the marker's minimum. Percentile: above "
                            + "the marker's 1st percentile. Z-score, the default: above the marker's "
                            + "MEAN OVER EVERY CELL IN THIS RUN, which is not the same as expressing "
                            + "it -- a marker present in every cell can show a half-size dot.\n"
                            + "Large dots at the top of the color scale indicate markers that are "
                            + "both highly expressed and broadly active in that cluster -- strong "
                            + "candidate markers for cell type identity.";
                    docAnchor = "dotplot-tab";
                }
                case "matrixplot" -> {
                    tabName = "Matrix Plot";
                    guide = "Mean expression of each marker per cluster shown as a color grid, "
                            + "with hierarchical clustering of rows and columns. Each marker is "
                            + "rescaled to 0-1 across the clusters, so a color compares clusters "
                            + "within one marker, not one marker with another.\n"
                            + "Markers and clusters that are grouped together by the dendrogram "
                            + "have similar expression patterns. Publication-quality version of the "
                            + "interactive Heatmap tab.";
                    docAnchor = "matrix-plot-tab";
                }
                case "stacked_violin" -> {
                    tabName = "Stacked Violin";
                    guide = "Distribution of expression values for each marker within each cluster. "
                            + "Wider regions indicate more cells at that expression level. Values "
                            + "are in the run's normalized units, which the color-scale title "
                            + "names, and are NOT rescaled per marker. Color = each violin's median. "
                            + "A flat base is not cut off: each violin stops at the lowest value a "
                            + "cell has, and many cells sit exactly there.\n"
                            + "Bimodal (double-peaked) distributions within a single cluster suggest "
                            + "the cluster may contain two distinct subpopulations -- consider "
                            + "Sub-cluster... under Modify clusters... at the bottom of this window.";
                    docAnchor = "stacked-violin-tab";
                }
                case "paga" -> {
                    tabName = "PAGA Trajectory";
                    guide = "Cluster connectivity in the nearest-neighbor graph. Thicker edges "
                            + "mean two clusters' cells are ADJACENT IN EXPRESSION SPACE; node size "
                            + "is cell count.\n"
                            + "PAGA was built for developmental scRNA-seq, where cells occupy a "
                            + "continuum. A tissue of discrete cell types has no trajectory, and PAGA "
                            + "cannot say so -- it always returns a confident-looking graph. A strong "
                            + "edge is evidence of SIMILARITY; reading it as differentiation is a "
                            + "claim you bring, not one this figure supplies. For plain similarity, "
                            + "the Heatmap's dendrogram makes no claim about process.";
                    docAnchor = "paga-trajectory-tab";
                }
                case "embedding" -> {
                    tabName = "Embedding Plot";
                    guide = "Publication-quality embedding plot generated by scanpy, colored by cluster. "
                            + "Same data as the interactive embedding tab but with consistent styling.\n"
                            + "Distances between clusters in this layout are not interpretable; "
                            + "only local neighborhoods are. Clusters were computed from the "
                            + "measurements, not from this layout.\n"
                            + "Save plot... at the bottom of this window exports it as a PNG.";
                    docAnchor = "embedding-plot-tab";
                }
                case "nhood_enrichment" -> {
                    tabName = "Neighborhood Enrichment (plot)";
                    guide = "Z-score matrix of spatial co-localization between cluster pairs. "
                            + "Brighter (toward yellow) = clusters found as spatial neighbors "
                            + "more often; darker (toward purple) = less often. Only a positive "
                            + "z-score means more often than chance and a negative one less "
                            + "often: the color scale is not centered on zero, so read the color "
                            + "bar to see where zero falls.\n"
                            + "Diagonal values show self-enrichment (spatial clustering). "
                            + "Use this to identify tissue microenvironment compositions.";
                    docAnchor = "neighborhood-enrichment-tab";
                }
                case "spatial_scatter" -> {
                    tabName = "Spatial Scatter";
                    guide = "Cells plotted at their physical tissue coordinates (X/Y centroids), "
                            + "colored by cluster assignment.\n"
                            + "Shows the spatial distribution of cell types across the tissue section. "
                            + "Compare with the embedding plot -- clusters that overlap in the embedding "
                            + "but are spatially separated may represent the same cell type in "
                            + "different tissue regions.";
                    docAnchor = "spatial-scatter-tab";
                }
                case "geary_c" -> {
                    tabName = "Geary's C (plot)";
                    guide = "Geary's C local spatial autocorrelation per marker. C < 1 = nearby "
                            + "cells have similar values; ~ 1 = random; > 1 = dissimilar.";
                    docAnchor = "gearys-c-tab";
                }
                case "cooc_pairwise" -> {
                    tabName = "Co-occurrence pairwise (plot)";
                    // This figure is NOT per-radius: it is one number per pair,
                    // averaged over every bin. Saying "as a function of radius"
                    // described the TABLE and sent people looking for a radius
                    // axis that is not there.
                    guide = "One co-occurrence ratio per cluster pair AT A SINGLE RADIUS, "
                            + "named in the title: > 1 = enriched as neighbors, < 1 = "
                            + "depleted, 1.0 = no association (white on the diverging scale). "
                            + "Set it with 'Matrix radius' under Spatial statistics; 0 picks "
                            + "about five median nearest-neighbor distances. For the whole "
                            + "profile see the Co-occurrence curves tab or the pairwise "
                            + "TABLE.";
                    docAnchor = "co-occurrence-tabs";
                }
                case "cooc_curves" -> {
                    tabName = "Co-occurrence curves";
                    guide = "Co-occurrence against distance, one panel per cluster, with a "
                            + "dashed line at 1.0 (no association). This is how squidpy "
                            + "presents the statistic and how its tutorials read it: a "
                            + "conclusion is quoted AT a distance. Read a pair's curve here, "
                            + "then use the matrix for the overview at one radius.";
                    docAnchor = "co-occurrence-tabs";
                }
                case "cooc_one_vs_rest" -> {
                    tabName = "Co-occurrence one-vs-rest (plot)";
                    guide = "Each cluster's neighborhood composition vs all other clusters "
                            + "combined, one column per radius bin. > 1 = enriched, "
                            + "< 1 = depleted, 1.0 = no association. The title states the "
                            + "radius bins used.";
                    docAnchor = "co-occurrence-tabs";
                }
                default -> {
                    tabName = prettifyKey(key);
                    guide = null;
                    docAnchor = null;
                }
            }

            Tab tab;
            if (guide != null) {
                java.util.List<Hyperlink> extras = withCompareLink
                        ? java.util.List.of(makeCompareExpressionViewsLink())
                        : java.util.List.of();
                tab = new Tab(tabName, wrapWithGuide(plotBox, guide, docAnchor, extras));
            } else {
                tab = new Tab(tabName, plotBox);
            }
            tab.setClosable(false);
            return tab;
        } catch (Exception e) {
            logger.warn("Failed to load plot {}: {}", key, e.getMessage());
            return null;
        }
    }

    /** Modal explanation of how Heatmap, Dotplot, and Matrix Plot differ. */
    private static void showExpressionViewComparison() {
        String body =
                "QP-CAT renders three complementary views of marker expression per cluster:\n\n"
                + "Heatmap (interactive)\n"
                + "  - Column-normalized mean expression per cluster.\n"
                + "  - Hover for exact values, zoom, pan.\n"
                + "  - Use when exploring live in the dialog.\n\n"
                + "Matrix Plot (matplotlib PNG)\n"
                + "  - Publication-quality heatmap of mean expression with row/column dendrograms.\n"
                + "  - Same underlying data as Heatmap; static for export.\n"
                + "  - Use when assembling figures.\n\n"
                + "Dotplot (matplotlib PNG)\n"
                + "  - Two channels per cell: dot size = fraction of cells expressing,\n"
                + "    dot color = mean expression.\n"
                + "  - Distinguishes 'low marker in most cells' from 'high marker in few cells' --\n"
                + "    something a heatmap cannot show.\n"
                + "  - Use when fraction-expressing affects interpretation (e.g. low-prevalence markers).\n\n"
                + "Rule of thumb: Matrix Plot for figures, Heatmap for exploration,\n"
                + "Dotplot when fraction-expressing matters.";
        Dialogs.showPlainMessage("Compare expression views", body);
    }

    /**
     * Build the dual K(r) + L(r) chart pane for the Ripley result tab.
     * Responsive layout: side-by-side above ~700 px width, stacked
     * vertically below.
     */
    /**
     * The Ripley tab for a run that was partitioned into areas: one chart at a
     * time, chosen from a list of the areas.
     * <p>
     * There is deliberately no "all areas" curve. Pooling separate pieces of
     * tissue into one point pattern measures the layout of the slide rather than
     * the biology of any piece, so a combined curve here would be a number with
     * no meaning, offered as the default.
     */
    /** The monospaced, non-wrapping view both co-occurrence tabs render into. */
    private static TextArea coOccurrenceTextArea(String text) {
        TextArea area = new TextArea(text);
        area.setEditable(false);
        area.setWrapText(false);
        area.setStyle("-fx-font-family: monospace; -fx-font-size: 12px;");
        return area;
    }

    private static <T> javafx.scene.Node buildPerAreaPane(
            java.util.Map<String, T> byArea,
            java.util.function.Function<T, javafx.scene.Node> builder,
            String what) {
        ComboBox<String> areaCombo = new ComboBox<>();
        areaCombo.getItems().addAll(byArea.keySet());
        areaCombo.getSelectionModel().selectFirst();
        areaCombo.setTooltip(Tooltips.of(
                "Which area's " + what + " to show. Each area -- an image, a TMA core,\n"
                + "a section -- is measured on its own, because a distance between two\n"
                + "separate pieces of tissue is not a distance through tissue. Save CSV\n"
                + "writes every area in one file."));

        Label countLabel = new Label(byArea.size() + " area(s) measured separately");
        countLabel.setStyle(BannerStyles.GUIDE_TEXT);

        HBox bar = new HBox(8, new Label("Area:"), areaCombo, countLabel);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(6, 8, 0, 8));

        BorderPane host = new BorderPane();
        host.setTop(bar);
        Runnable draw = () -> {
            String area = areaCombo.getValue();
            T v = area == null ? null : byArea.get(area);
            host.setCenter(v == null ? new Label("No result for this area.") : builder.apply(v));
        };
        areaCombo.valueProperty().addListener((o, a, b) -> draw.run());
        draw.run();
        return host;
    }

    private static javafx.scene.Node buildRipleyChartPane(
            qupath.ext.qpcat.model.RipleyResult ripley, String unit,
            ClusteringResult result) {
        if (ripley == null || ripley.getRadii() == null
                || ripley.getRadii().length == 0) {
            return new Label("No Ripley L data available.");
        }
        String u = (unit == null || unit.isBlank()) ? "px" : unit;

        javafx.scene.chart.NumberAxis xAxisK = new javafx.scene.chart.NumberAxis();
        javafx.scene.chart.NumberAxis yAxisK = new javafx.scene.chart.NumberAxis();
        xAxisK.setLabel("r (" + u + ")");
        yAxisK.setLabel("K(r)");
        xAxisK.setAccessibleText("Radius r in " + u);
        yAxisK.setAccessibleText("Ripley K of r");
        javafx.scene.chart.LineChart<Number, Number> kChart =
                new javafx.scene.chart.LineChart<>(xAxisK, yAxisK);
        kChart.setTitle("Ripley K(r)");
        kChart.setCreateSymbols(false);
        // Animation OFF, and not for looks. The visibility checkboxes take series
        // out of the chart and put the SAME instances back. An animated removal
        // finishes on a later pulse, so toggling two clusters in quick succession
        // lets a pending remove-timeline fire against a series that has already
        // been re-added; XYChart.removeSeriesFromDisplay then unboxes a null out
        // of its color map and throws NPE on the FX thread, once per pulse. The
        // aborted removal also leaves the line node drawn, which is where the
        // stray dashed curves came from. Non-animated, removal is synchronous
        // inside the list change and the window does not exist.
        kChart.setAnimated(false);
        kChart.setAccessibleText(
                "Ripley K function chart per cluster with Poisson null overlay (dashed)");

        javafx.scene.chart.NumberAxis xAxisL = new javafx.scene.chart.NumberAxis();
        javafx.scene.chart.NumberAxis yAxisL = new javafx.scene.chart.NumberAxis();
        xAxisL.setLabel("r (" + u + ")");
        yAxisL.setLabel("L(r)");
        xAxisL.setAccessibleText("Radius r in " + u);
        yAxisL.setAccessibleText("Ripley L of r");
        javafx.scene.chart.LineChart<Number, Number> lChart =
                new javafx.scene.chart.LineChart<>(xAxisL, yAxisL);
        lChart.setTitle("Ripley L(r)");
        lChart.setCreateSymbols(false);
        lChart.setAnimated(false);  // see kChart above
        lChart.setAccessibleText(
                "Ripley L function chart per cluster with Poisson null overlay (dashed)");

        double[] radii = ripley.getRadii();
        double[][] kValues = ripley.getKValues();
        double[][] lValues = ripley.getLValues();
        List<String> clusterNames = ripley.getClusterNames();

        // Every series in the order it was added, per chart, so the visibility
        // checkboxes can put one back exactly where it was. JavaFX has no "hide a
        // series" -- the only way is to take it out of the chart's data and add it
        // again later, which means the full list has to be held somewhere.
        Set<String> hexByNameEnvelope = new LinkedHashSet<>();
        List<javafx.scene.chart.XYChart.Series<Number, Number>> kSeries = new ArrayList<>();
        List<javafx.scene.chart.XYChart.Series<Number, Number>> lSeries = new ArrayList<>();
        List<String> seriesNames = new ArrayList<>();

        boolean showK = !ripley.isKUnavailable();
        if (showK && kValues != null && clusterNames != null) {
            for (int i = 0; i < clusterNames.size() && i < kValues.length; i++) {
                javafx.scene.chart.XYChart.Series<Number, Number> series =
                        new javafx.scene.chart.XYChart.Series<>();
                series.setName(clusterNameForKey(result, clusterNames.get(i)));
                for (int r = 0; r < radii.length && r < kValues[i].length; r++) {
                    series.getData().add(new javafx.scene.chart.XYChart.Data<>(
                            radii[r], kValues[i][r]));
                }
                kChart.getData().add(series);
                kSeries.add(series);
            }
        }
        // Build (and rebuild) the L chart. Two views of the same numbers:
        //
        //   CENTERED (default) -- plot L(r) minus that cluster's own simulated
        //   median, so zero IS randomness and the whole y-axis is signal.
        //   ABSOLUTE -- the raw L(r) curves.
        //
        // The absolute view is close to unreadable with several clusters, which is
        // why it is not the default. L(r) is dominated by r itself, so every curve
        // climbs the diagonal together and the deviation that carries the meaning
        // is a few percent of the height; worse, each cluster's null band sits on
        // that same diagonal, so seven clusters draw fourteen dashed lines through
        // one another and no band can be matched to its curve.
        final boolean[] centred = {ripley.hasEnvelope()};
        double[][] envLo = ripley.getEnvelopeLow();
        double[][] envMid = ripley.getEnvelopeMedian();
        double[][] envHi = ripley.getEnvelopeHigh();

        Runnable buildLSeries = () -> {
            lChart.getData().clear();
            lSeries.clear();
            seriesNames.clear();
            hexByNameEnvelope.clear();

            boolean useCentred = centred[0] && ripley.hasEnvelope();
            yAxisL.setLabel(useCentred ? "L(r) - random" : "L(r)");
            lChart.setTitle(useCentred ? "Ripley L(r), relative to random" : "Ripley L(r)");

            if (lValues != null && clusterNames != null) {
                for (int i = 0; i < clusterNames.size() && i < lValues.length; i++) {
                    String label = clusterNameForKey(result, clusterNames.get(i));
                    seriesNames.add(label);

                    javafx.scene.chart.XYChart.Series<Number, Number> series =
                            new javafx.scene.chart.XYChart.Series<>();
                    series.setName(label);
                    boolean haveMid = useCentred && envMid != null && i < envMid.length;
                    for (int r = 0; r < radii.length && r < lValues[i].length; r++) {
                        double v = lValues[i][r];
                        if (haveMid && r < envMid[i].length) {
                            v -= envMid[i][r];
                        }
                        series.getData().add(
                                new javafx.scene.chart.XYChart.Data<>(radii[r], v));
                    }
                    lChart.getData().add(series);
                    lSeries.add(series);

                    // Each cluster's band in ITS OWN color, so "is this curve
                    // outside its band" is answerable with several drawn at once.
                    if (useCentred && envLo != null && envHi != null
                            && i < envLo.length && i < envHi.length && haveMid) {
                        for (int side = 0; side < 2; side++) {
                            double[] edge = side == 0 ? envLo[i] : envHi[i];
                            javafx.scene.chart.XYChart.Series<Number, Number> band =
                                    new javafx.scene.chart.XYChart.Series<>();
                            // Named from the cluster so the band hides with it.
                            band.setName(label + BAND_SUFFIX + (side == 0 ? "lo" : "hi"));
                            for (int r = 0; r < radii.length && r < edge.length
                                    && r < envMid[i].length; r++) {
                                band.getData().add(new javafx.scene.chart.XYChart.Data<>(
                                        radii[r], edge[r] - envMid[i][r]));
                            }
                            lChart.getData().add(band);
                            lSeries.add(band);
                            hexByNameEnvelope.add(band.getName());
                        }
                    }
                }
            }

            if (useCentred) {
                // Randomness is a flat line at zero once centered; draw it so the
                // reading is "above this line = clustering" with nothing to infer.
                javafx.scene.chart.XYChart.Series<Number, Number> zero =
                        new javafx.scene.chart.XYChart.Series<>();
                zero.setName(CSR_NULL_SERIES);
                for (double radius : radii) {
                    zero.getData().add(new javafx.scene.chart.XYChart.Data<>(radius, 0.0));
                }
                lChart.getData().add(zero);
                lSeries.add(zero);
                stylePoissonNullSeries(zero);
            } else if (ripley.hasEnvelope() && envLo != null && envHi != null) {
                for (int i = 0; i < envLo.length && i < envHi.length; i++) {
                    String label = i < seriesNames.size() ? seriesNames.get(i) : ("band " + i);
                    for (int side = 0; side < 2; side++) {
                        double[] edge = side == 0 ? envLo[i] : envHi[i];
                        javafx.scene.chart.XYChart.Series<Number, Number> band =
                                new javafx.scene.chart.XYChart.Series<>();
                        band.setName(label + BAND_SUFFIX + (side == 0 ? "lo" : "hi"));
                        for (int r = 0; r < radii.length && r < edge.length; r++) {
                            band.getData().add(
                                    new javafx.scene.chart.XYChart.Data<>(radii[r], edge[r]));
                        }
                        lChart.getData().add(band);
                        lSeries.add(band);
                        hexByNameEnvelope.add(band.getName());
                    }
                }
            } else if (ripley.getPoissonL() != null && ripley.getPoissonL().length > 0) {
                // Pre-envelope result: no simulated null exists, so the old
                // diagonal is all there is. Named so it is not read as the null.
                javafx.scene.chart.XYChart.Series<Number, Number> nullSeries =
                        new javafx.scene.chart.XYChart.Series<>();
                nullSeries.setName(POISSON_NULL_SERIES);
                double[] poissonL = ripley.getPoissonL();
                for (int r = 0; r < radii.length && r < poissonL.length; r++) {
                    nullSeries.getData().add(new javafx.scene.chart.XYChart.Data<>(
                            radii[r], poissonL[r]));
                }
                lChart.getData().add(nullSeries);
                lSeries.add(nullSeries);
                stylePoissonNullSeries(nullSeries);
            }
        };
        buildLSeries.run();

        // Color both charts from the shared cluster palette. Without this JavaFX cycles
        // eight default colors, so a 20-cluster run repeats colors and the null blends in.
        Map<String, String> hexByName = new LinkedHashMap<>();
        if (clusterNames != null) {
            for (int i = 0; i < clusterNames.size(); i++) {
                hexByName.put(
                        clusterNameForKey(result, clusterNames.get(i)),
                        ripleySeriesHex(result, clusterNames.get(i), i));
            }
        }
        hexByName.put(POISSON_NULL_SERIES, "-fx-text-base-color");
        hexByName.put(CSR_NULL_SERIES, "-fx-text-base-color");
        // A band takes its cluster's color, so several can be on screen at once
        // and each still belongs to something visible.
        for (String n : hexByNameEnvelope) {
            int cut = n.indexOf(BAND_SUFFIX);
            String owner = cut > 0 ? n.substring(0, cut) : null;
            String hex = owner == null ? null : hexByName.get(owner);
            hexByName.put(n, hex != null ? hex : "-fx-text-base-color");
        }
        applySeriesColors(kChart, hexByName, POISSON_NULL_SERIES);
        applySeriesColors(lChart, hexByName, POISSON_NULL_SERIES);

        // Per-cluster visibility. With twenty clusters the chart is a thicket and
        // the one curve being read is lost in it; hiding the rest also re-scales
        // the axes onto what is left, which is most of the value.
        Set<String> hidden = new LinkedHashSet<>();
        Runnable refreshVisible = () -> {
            syncChartSeries(kChart, kSeries, hidden);
            syncChartSeries(lChart, lSeries, hidden);
            applySeriesColors(kChart, hexByName, POISSON_NULL_SERIES);
            applySeriesColors(lChart, hexByName, POISSON_NULL_SERIES);
        };
        Node clusterChecks = buildSeriesVisibilityPane(
                seriesNames, hexByName, hidden, refreshVisible);
        // The pane starts with everything but the first cluster hidden, and it
        // populated `hidden` while building. The charts still hold every series
        // from the build above, so they have to be brought into line once here.
        refreshVisible.run();

        Node visibilityControls = clusterChecks;
        if (ripley.hasEnvelope()) {
            CheckBox relative = new CheckBox("Relative to random");
            relative.setSelected(centred[0]);
            relative.setTooltip(Tooltips.of(
                    "Plot each curve minus its OWN simulated-random median, so the\n"
                    + "flat line at zero is randomness.\n\n"
                    + "On: the whole y-axis is signal. Above zero = clustering at that\n"
                    + "radius, below = inhibition, inside the dashed band = random.\n\n"
                    + "Off: the raw L(r). Every curve climbs with r, so they bunch along\n"
                    + "the diagonal and each cluster's band lies on top of the others --\n"
                    + "honest, but hard to read with more than a cluster or two."));
            relative.selectedProperty().addListener((obs, was, now) -> {
                centred[0] = Boolean.TRUE.equals(now);
                buildLSeries.run();
                refreshVisible.run();
            });
            VBox withToggle = new VBox(6, relative, clusterChecks);
            VBox.setVgrow(clusterChecks, javafx.scene.layout.Priority.ALWAYS);
            visibilityControls = withToggle;
        }

        if (!showK) {
            // No K from this squidpy build. Its curves would be zero padding, and a chart
            // of zeros reads exactly like a measured "no clustering at any radius" result,
            // so L is shown alone -- without commentary about a missing statistic, which
            // is not the user's problem to reason about.
            HBox lOnly = new HBox(8, lChart, visibilityControls);
            HBox.setHgrow(lChart, javafx.scene.layout.Priority.ALWAYS);
            return lOnly;
        }

        // Responsive container -- side-by-side or stacked depending on width.
        HBox sideBySide = new HBox(8, kChart, lChart);
        HBox.setHgrow(kChart, javafx.scene.layout.Priority.ALWAYS);
        HBox.setHgrow(lChart, javafx.scene.layout.Priority.ALWAYS);

        VBox stacked = new VBox(8, kChart, lChart);
        VBox.setVgrow(kChart, javafx.scene.layout.Priority.ALWAYS);
        VBox.setVgrow(lChart, javafx.scene.layout.Priority.ALWAYS);

        // Default to side-by-side; the wrapping VBox in wrapWithGuide
        // takes care of vertical growth. A simple width listener swaps
        // children based on a 700-px breakpoint.
        VBox responsive = new VBox(sideBySide);
        responsive.widthProperty().addListener((obs, oldW, newW) -> {
            boolean narrow = newW != null && newW.doubleValue() < 700.0;
            responsive.getChildren().clear();
            if (narrow) {
                // Remove from prior parent to avoid duplicate-child errors.
                sideBySide.getChildren().clear();
                stacked.getChildren().setAll(kChart, lChart);
                responsive.getChildren().add(stacked);
            } else {
                stacked.getChildren().clear();
                sideBySide.getChildren().setAll(kChart, lChart);
                responsive.getChildren().add(sideBySide);
            }
        });

        HBox withControls = new HBox(8, responsive, visibilityControls);
        HBox.setHgrow(responsive, javafx.scene.layout.Priority.ALWAYS);
        return withControls;
    }

    /**
     * Put exactly the not-hidden series back on a chart, in their original order.
     * <p>
     * JavaFX offers no per-series visibility, so hiding one means removing it from
     * the chart's data and adding it back later. Re-adding re-assigns the default
     * {@code .default-colorN} style class, so the caller must re-apply the palette
     * afterwards or the survivors take JavaFX's eight-color cycle instead.
     *
     * @param chart  the chart to update
     * @param all    every series in the order they were first added
     * @param hidden names of the series to leave off
     */
    private static void syncChartSeries(
            javafx.scene.chart.LineChart<Number, Number> chart,
            List<javafx.scene.chart.XYChart.Series<Number, Number>> all,
            Set<String> hidden) {
        List<javafx.scene.chart.XYChart.Series<Number, Number>> wanted = new ArrayList<>();
        for (javafx.scene.chart.XYChart.Series<Number, Number> sr : all) {
            String name = sr.getName();
            int cut = name.indexOf(BAND_SUFFIX);
            // A band belongs to a cluster, so unticking the cluster takes its
            // band with it -- otherwise "None" leaves a chart of bare references.
            String owner = cut > 0 ? name.substring(0, cut) : name;
            if (!hidden.contains(owner)) {
                wanted.add(sr);
            }
        }
        if (!chart.getData().equals(wanted)) {
            chart.getData().setAll(wanted);
        }
    }

    /**
     * The checkbox column beside the Ripley charts: one tick per cluster, in the
     * chart's own color, plus All / None.
     *
     * @param names      series names in chart order (clusters only, not the null)
     * @param hexByName  series name -&gt; CSS color, for the swatches
     * @param hidden     the live set of hidden names, mutated in place
     * @param onChange   run after every change, to re-sync the charts
     * @return a node to place beside the charts
     */
    private static Node buildSeriesVisibilityPane(
            List<String> names, Map<String, String> hexByName,
            Set<String> hidden, Runnable onChange) {
        VBox boxes = new VBox(2);
        List<CheckBox> checks = new ArrayList<>();
        for (int i = 0; i < names.size(); i++) {
            String name = names.get(i);
            // One curve to start with. Each cluster brings its own dashed band,
            // so seven clusters is twenty-one lines and the question the chart
            // answers -- is THIS curve outside ITS band -- cannot be read off
            // it. The checkboxes are how you add the next one deliberately.
            boolean show = i == 0;
            if (!show) {
                hidden.add(name);
            }
            CheckBox cb = DataCheckBoxes.of(name);
            cb.setSelected(show);
            String hex = hexByName.get(name);
            if (hex != null && hex.startsWith("#")) {
                // A swatch in the curve's own color, so the list reads as the
                // legend rather than as an unrelated set of names.
                Region swatch = new Region();
                swatch.setMinSize(10, 10);
                swatch.setPrefSize(10, 10);
                swatch.setMaxSize(10, 10);
                swatch.setStyle("-fx-background-color: " + hex + ";");
                cb.setGraphic(swatch);
            }
            cb.selectedProperty().addListener((obs, was, now) -> {
                if (Boolean.TRUE.equals(now)) {
                    hidden.remove(name);
                } else {
                    hidden.add(name);
                }
                onChange.run();
            });
            checks.add(cb);
            boxes.getChildren().add(cb);
        }

        Button all = new Button("All");
        Button none = new Button("None");
        all.setStyle("-fx-font-size: 10px;");
        none.setStyle("-fx-font-size: 10px;");
        all.setTooltip(Tooltips.of(
                "Show every cluster at once. Useful for spotting which clusters differ\n"
                + "from the rest, but each one also draws its own dashed band, so\n"
                + "matching a curve to its band gets hard past two or three."));
        none.setTooltip(Tooltips.of(
                "Hide every cluster, then tick the one or two you want to read.\n"
                + "The axes rescale onto what is left, which is most of the point.\n"
                + "The simulated-random reference stays either way."));
        all.setOnAction(e -> checks.forEach(c -> c.setSelected(true)));
        // Leaves the Poisson null in place: it is the reference the curves are read
        // against, not one of the things being compared, so "None" clearing it would
        // make the empty chart unreadable rather than empty.
        none.setOnAction(e -> checks.forEach(c -> c.setSelected(false)));
        HBox buttons = new HBox(4, all, none);

        Label head = new Label("Show clusters");
        head.setStyle("-fx-font-weight: bold; -fx-font-size: 11px;");
        Label hint = new Label("Recommend 1 at a time");
        hint.setStyle("-fx-font-size: 10px; -fx-opacity: 0.75;");
        hint.setTooltip(Tooltips.of(
                "Each cluster draws its curve plus the two dashed edges of its own\n"
                + "simulated-random band, so every extra tick adds three lines.\n\n"
                + "With one cluster shown the axes rescale onto it and the reading is\n"
                + "direct: outside the dashed band at a radius means the pattern is\n"
                + "not random at that radius."));

        ScrollPane scroll = new ScrollPane(boxes);
        scroll.setFitToWidth(true);
        scroll.setPrefViewportHeight(260);
        scroll.setStyle("-fx-background-color: transparent;");

        VBox pane = new VBox(4, head, hint, buttons, scroll);
        pane.setMinWidth(150);
        pane.setPrefWidth(170);
        pane.setPadding(new Insets(4, 0, 0, 0));
        return pane;
    }

    /**
     * Apply the dashed gray style to a Poisson null overlay series once
     * its line node is rendered. JavaFX assigns the .chart-series-line
     * node lazily; the listener fires on the first non-null assignment.
     * Colorblind-safe: shape (dash pattern) carries the "this is the null
     * reference" meaning, not color alone.
     */
    private static void stylePoissonNullSeries(
            javafx.scene.chart.XYChart.Series<Number, Number> series) {
        // Apply NOW as well as on change. The chart assigns the line node synchronously
        // inside getData().add(...), and this is called after that, so a listener alone
        // never fired and the dash never landed -- the panel text promised a dashed line
        // that was never drawn.
        styleNullNode(series.getNode());
        series.nodeProperty().addListener((obs, oldNode, newNode) -> styleNullNode(newNode));
    }

    private static void styleNullNode(javafx.scene.Node node) {
        if (node != null) {
            node.setStyle(NULL_SERIES_STYLE);
        }
    }

    /**
     * Color each series' line and its legend swatch from the same cluster palette the
     * rest of QP-CAT uses.
     * <p>
     * JavaFX's default chart palette has eight colors and repeats, so a 20-cluster run
     * gave several clusters the same color and handed the Poisson null one of them.
     * Legend swatches are matched by LABEL TEXT, not by index: {@code lookupAll} returns
     * an unordered set, so position cannot be trusted.
     *
     * @param chart      the chart to color
     * @param hexByName  series name -> CSS color
     * @param nullName   the Poisson null series name, drawn dashed instead of solid
     */
    private static void applySeriesColors(
            javafx.scene.chart.LineChart<Number, Number> chart,
            Map<String, String> hexByName,
            String nullName) {
        Runnable apply = () -> {
            for (javafx.scene.chart.XYChart.Series<Number, Number> series : chart.getData()) {
                String hex = hexByName.get(series.getName());
                if (hex == null || series.getNode() == null) {
                    continue;
                }
                String name = series.getName();
                if (nullName.equals(name) || CSR_NULL_SERIES.equals(name)) {
                    series.getNode().setStyle(NULL_SERIES_STYLE);
                } else if (name.contains(BAND_SUFFIX)) {
                    // Dashed and thin, in the cluster's color: the shape says
                    // "this is a reference", the color says whose.
                    series.getNode().setStyle("-fx-stroke: " + hex
                            + "; -fx-stroke-dash-array: 4 4; -fx-stroke-width: 1px;"
                            + " -fx-opacity: 0.85;");
                } else {
                    series.getNode().setStyle("-fx-stroke: " + hex + ";");
                }
            }
            // The simulated band is two series per cluster, so a 7-cluster run
            // would put fourteen identical entries in the legend. Keep one.
            boolean keptBand = false;
            for (javafx.scene.Node n : chart.lookupAll(".chart-legend-item")) {
                if (!(n instanceof Label label)) {
                    continue;
                }
                if (label.getText() != null && label.getText().contains(BAND_SUFFIX)) {
                    label.setVisible(false);
                    label.setManaged(false);
                    continue;
                }
                if (label.getText() != null && label.getText().startsWith(CSR_NULL_SERIES)) {
                    if (keptBand) {
                        label.setVisible(false);
                        label.setManaged(false);
                        continue;
                    }
                    keptBand = true;
                    label.setVisible(true);
                    label.setManaged(true);
                    label.setText(CSR_NULL_SERIES);
                }
                String hex = hexByName.get(label.getText());
                if (hex != null && label.getGraphic() != null) {
                    label.getGraphic().setStyle("-fx-background-color: " + hex + ";");
                }
            }
        };
        apply.run();
        // Legend nodes do not exist until the chart has been laid out.
        chart.sceneProperty().addListener((obs, old, scene) -> {
            if (scene != null) {
                Platform.runLater(apply);
            }
        });
        Platform.runLater(apply);
    }

    /**
     * CSS color for a Ripley series, from the cluster's own color where the key is a
     * plain label, so the chart agrees with the heatmap, the scatter and the viewer.
     */
    private static String ripleySeriesHex(ClusteringResult result, String key, int fallbackIndex) {
        try {
            Color c = EmbeddingScatterPanel.clusterColorFor(
                    Integer.parseInt(key.trim()), result == null ? null : result.clusterNameFn());
            return String.format("#%02X%02X%02X",
                    (int) Math.round(c.getRed() * 255),
                    (int) Math.round(c.getGreen() * 255),
                    (int) Math.round(c.getBlue() * 255));
        } catch (NumberFormatException e) {
            return ClusterPalette.hexFor(fallbackIndex);
        }
    }

    /**
     * Render a co-occurrence matrix (pairwise or one-vs-rest) as a
     * monospace table. For each interval the table prints the per-pair
     * ratio; intervals are listed in rows for compactness when there are
     * many of them.
     */
    private static String formatCoOccurrence(qupath.ext.qpcat.model.CoOccurrenceResult coo) {
        if (coo == null || coo.getData() == null || coo.getIntervals() == null
                || coo.getClusterNames() == null) {
            return "No co-occurrence data available.";
        }
        double[][][] data = coo.getData();
        double[] intervals = coo.getIntervals();
        List<String> names = coo.getClusterNames();
        boolean isOneVsRest = "oneVsRest".equals(coo.getMode());

        StringBuilder sb = new StringBuilder();
        sb.append("Mode: ").append(coo.getMode() == null ? "pairwise" : coo.getMode())
                .append("\n");
        if (intervals != null && intervals.length > 0) {
            sb.append(String.format("Radius: %.1f to %.1f %s, %d bins",
                    intervals[0], intervals[intervals.length - 1],
                    coo.getCoordUnit() == null ? "px" : coo.getCoordUnit(),
                    intervals.length)).append("\n");
        }
        if (coo.getNPermutations() > 0) {
            sb.append("Permutations: ").append(coo.getNPermutations()).append("\n");
        }
        sb.append("\n");

        // Per-interval table: rows are intervals, columns are cluster pairs.
        // For pairwise we show the diagonal-major flat list of (A -> B) pairs;
        // for one-vs-rest we show A -> rest.
        sb.append(String.format("%-12s", "r"));
        if (isOneVsRest) {
            for (String name : names) {
                sb.append(String.format("%12s", name + " vs rest"));
            }
        } else {
            for (String a : names) {
                for (String b : names) {
                    sb.append(String.format("%12s", a + ">" + b));
                }
            }
        }
        sb.append("\n");
        sb.append("-".repeat(12 + 12 * (isOneVsRest ? names.size()
                : names.size() * names.size()))).append("\n");

        for (int r = 0; r < intervals.length; r++) {
            sb.append(String.format("%-12.2f", intervals[r]));
            if (isOneVsRest) {
                for (int a = 0; a < names.size() && a < data.length; a++) {
                    double v = (data[a].length > 0 && data[a][0].length > r)
                            ? data[a][0][r] : Double.NaN;
                    sb.append(String.format("%12.3f", v));
                }
            } else {
                for (int a = 0; a < names.size() && a < data.length; a++) {
                    for (int b = 0; b < names.size() && b < data[a].length; b++) {
                        double v = data[a][b].length > r ? data[a][b][r] : Double.NaN;
                        sb.append(String.format("%12.3f", v));
                    }
                }
            }
            sb.append("\n");
        }
        return sb.toString();
    }

    @SuppressWarnings("deprecation")  // GsonBuilder.setLenient() vs the 2.11+ Strictness API
    /**
     * The Marker Rankings tab: a find-marker box over the monospace table.
     *
     * <p>A dialog has no Ctrl-F, so without this the only way to answer "is CD8
     * a top marker anywhere" in a several-hundred-line dump is to read it.</p>
     */
    private static javafx.scene.Node buildMarkerRankingsPane(ClusteringResult result) {
        TextArea rankingsText = new TextArea();
        rankingsText.setEditable(false);
        rankingsText.setWrapText(false);
        rankingsText.setPrefRowCount(30);
        rankingsText.setStyle("-fx-font-family: monospace; -fx-font-size: 12px;");

        TextField field = new TextField();
        field.setPromptText("Find a marker (e.g. CD8)");
        field.setPrefColumnCount(18);
        field.setTooltip(Tooltips.of(
                "Show only the rows whose measurement name contains this text. Matching is "
                + "on the whole name as shown in the Marker column, so you can paste one "
                + "straight off the screen -- for example \"Membrane: 18_Ki-67\", or just "
                + "\"Ki-67\" to catch every compartment and statistic at once."));

        Button clear = new Button("Clear");
        clear.setOnAction(e -> field.clear());
        clear.disableProperty().bind(field.textProperty().isEmpty());

        Label count = new Label();
        count.setStyle("-fx-font-size: 11px; -fx-text-fill: derive(-fx-text-base-color, 25%);");

        Runnable refresh = () -> {
            String q = field.getText();
            RankingsText rt = formatMarkerRankings(result, q);
            rankingsText.setText(rt.text());
            if (q == null || q.isBlank()) {
                count.setText("");
            } else if (rt.rows() == 0) {
                count.setStyle("-fx-font-size: 11px; -fx-text-fill: #a33;");
                count.setText("no matches");
            } else {
                count.setStyle("-fx-font-size: 11px; -fx-text-fill: derive(-fx-text-base-color, 25%);");
                count.setText(rt.rows() + (rt.rows() == 1 ? " row in " : " rows in ")
                        + rt.clusters() + (rt.clusters() == 1 ? " cluster" : " clusters"));
            }
        };
        field.textProperty().addListener((o, was, now) -> refresh.run());
        refresh.run();

        HBox bar = new HBox(8, new Label("Find marker:"), field, clear, count);
        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(0, 0, 6, 0));

        VBox box = new VBox(bar, rankingsText);
        VBox.setVgrow(rankingsText, Priority.ALWAYS);
        box.setPadding(new Insets(8));
        return box;
    }

    /**
     * Header printed above every marker-ranking table.
     * <p>
     * The clusters were defined from the same measurements this test compares, so the
     * p-value's null hypothesis was already false before it ran. The 47% figure was
     * measured on scanpy 1.11.5 in the shipped environment, not estimated.
     */
    private static final String MARKER_RANKING_CAVEAT =
            "The ranking is the useful part. The p-value is not a significance test."
            + System.lineSeparator()
            + "These clusters were built FROM these measurements, so a test of whether the"
            + System.lineSeparator()
            + "same measurements differ between them cannot be valid -- its null hypothesis"
            + System.lineSeparator()
            + "was already false. Measured on 600 cells of pure noise with no clusters in it:"
            + System.lineSeparator()
            + "Leiden still found 11-13 groups and 47% of the rows a table like this would"
            + System.lineSeparator()
            + "show came back at adj p < 0.05, the smallest at 2e-14. Use the ranking to pick"
            + System.lineSeparator()
            + "candidate markers; confirm a cluster with measurements held out of clustering,"
            + System.lineSeparator()
            + "or on a second sample. Note the SIGN of Score: negative means lower here."
            + System.lineSeparator() + System.lineSeparator();

    /** Formatted rankings plus what the current filter kept, for the count readout. */
    private record RankingsText(String text, int rows, int clusters) {}

    /**
     * Render the marker-ranking table, optionally filtered to one marker.
     *
     * <p>Filtered rather than highlighted: this is a monospace dump that can run
     * to hundreds of lines, and a highlight you have to scroll to find is not an
     * answer. The match is on the marker part of each measurement name, so
     * matching is a plain substring test on the whole name -- see
     * {@link MeasurementSearch}.</p>
     */
    private static RankingsText formatMarkerRankings(ClusteringResult result, String query) {
        String json = result.getMarkerRankingsJson();
        if (json == null) return new RankingsText("No marker rankings available.", 0, 0);

        try {
            com.google.gson.Gson gson = new com.google.gson.GsonBuilder()
                    .serializeNulls().setLenient().create();
            java.lang.reflect.Type type = new com.google.gson.reflect.TypeToken<
                    Map<String, List<Map<String, Object>>>>(){}.getType();
            Map<String, List<Map<String, Object>>> rankings = gson.fromJson(json, type);

            StringBuilder sb = new StringBuilder();
            // The caveat is part of the TEXT, not just the guide bar: this pane is
            // read by copying out of it, and a warning that does not travel with
            // the numbers is a warning that will be separated from them.
            sb.append(MARKER_RANKING_CAVEAT);
            sb.append(String.format("%-12s  %-30s  %10s  %10s  %12s%n",
                    "Cluster", "Marker", "Score", "Log2FC", "Adj. P-val"));
            sb.append("-".repeat(80)).append(System.lineSeparator());

            int rows = 0;
            int clusters = 0;
            for (Map.Entry<String, List<Map<String, Object>>> cluster : rankings.entrySet()) {
                int before = rows;
                for (Map<String, Object> marker : cluster.getValue()) {
                    String name = String.valueOf(marker.get("name"));
                    if (!MeasurementSearch.matches(name, query)) continue;
                    sb.append(String.format("%-12s  %-30s  %10s  %10s  %12s%n",
                            clusterNameForKey(result, cluster.getKey()),
                            name,
                            formatDouble(marker.get("score"), "%.2f"),
                            formatFoldChange(marker.get("logfoldchange")),
                            formatDouble(marker.get("pval_adj"), "%.2e")));
                    rows++;
                }
                if (rows > before) {
                    clusters++;
                    sb.append(System.lineSeparator());
                }
            }
            if (rows == 0 && query != null && !query.isBlank()) {
                sb.append("(no marker matches \"").append(query.trim()).append("\")")
                  .append(System.lineSeparator());
            }
            return new RankingsText(sb.toString(), rows, clusters);
        } catch (Exception e) {
            logger.warn("Failed to format marker rankings: {}", e.getMessage());
            return new RankingsText("Marker rankings could not be parsed: " + e.getMessage()
                    + System.lineSeparator() + System.lineSeparator()
                    + "Raw payload:" + System.lineSeparator() + json, 0, 0);
        }
    }

    /** Format a numeric JSON value defensively -- null, NaN, and non-Number
     *  inputs render as "n/a" instead of throwing. */
    private static String formatFoldChange(Object value) {
        if (!(value instanceof Number)) return formatDouble(value, "%.3f");
        double d = ((Number) value).doubleValue();
        return Double.isInfinite(d) ? "n/a" : FoldChanges.format(d, "%.3f");
    }

    private static String formatDouble(Object value, String fmt) {
        if (value == null) return "n/a";
        if (!(value instanceof Number)) return String.valueOf(value);
        double d = ((Number) value).doubleValue();
        if (Double.isNaN(d) || Double.isInfinite(d)) return "n/a";
        return String.format(fmt, d);
    }
}
