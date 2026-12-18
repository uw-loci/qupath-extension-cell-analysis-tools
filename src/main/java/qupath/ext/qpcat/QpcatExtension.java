package qupath.ext.qpcat;

import qupath.ext.qpcat.model.JobOutcome;
import qupath.ext.qpcat.ui.BackgroundJob;
import qupath.ext.qpcat.ui.SavedDataTracker;
import qupath.ext.qpcat.ui.VersionedTitle;
import qupath.ext.qpcat.ui.Tooltips;

import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.scene.control.*;
import javafx.scene.layout.GridPane;
import javafx.scene.text.Font;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import qupath.ext.qpcat.controller.ClusteringWorkflow;
import qupath.ext.qpcat.model.ClusteringConfig;
import qupath.ext.qpcat.model.ClusteringConfig.*;
import qupath.ext.qpcat.model.ClusteringResult;
import qupath.ext.qpcat.service.ApposeClusteringService;
import qupath.ext.qpcat.service.MeasurementExtractor;
import qupath.ext.qpcat.service.OperationLogger;
import qupath.ext.qpcat.service.SessionLogBuffer;
import qupath.ext.qpcat.ui.AnnDataImportDialog;
import qupath.ext.qpcat.ui.BackupWarningDialog;
import qupath.ext.qpcat.ui.BugReportDialog;
import qupath.ext.qpcat.ui.ApplySavedResultDialog;
import qupath.ext.qpcat.ui.CellularNeighborhoodDialog;
import qupath.ext.qpcat.ui.ClusterColorPaletteDialog;
import qupath.ext.qpcat.ui.SpatialStatsDialog;
import qupath.ext.qpcat.ui.ClusteringDialog;
import qupath.ext.qpcat.ui.ClusterManagementDialog;
import qupath.ext.qpcat.ui.McpServerWindow;
import qupath.ext.qpcat.mcp.McpServerController;
import qupath.ext.qpcat.ui.QpcatDocLinks;
import qupath.ext.qpcat.ui.EmbeddingDialog;
import qupath.ext.qpcat.preferences.QpcatPreferences;
import qupath.ext.qpcat.scripting.SpatialConnectionsScripts;
import qupath.ext.qpcat.ui.AutoencoderDialog;
import qupath.ext.qpcat.ui.BatchFigureExportDialog;
import qupath.ext.qpcat.ui.CropTableExportDialog;
import qupath.ext.qpcat.ui.VestExportDialog;
import qupath.ext.qpcat.service.VestLauncher;
import qupath.ext.qpcat.ui.PhenotypingDialog;
import qupath.ext.qpcat.ui.PlotAndGateDialog;
import qupath.ext.qpcat.ui.PythonConsoleWindow;
import qupath.ext.qpcat.ui.SetupEnvironmentDialog;
import qupath.ext.qpcat.ui.SentinelSpinner;
import qupath.fx.dialogs.Dialogs;
import qupath.lib.common.GeneralTools;
import qupath.lib.common.Version;
import qupath.lib.gui.QuPathGUI;
import qupath.lib.gui.extensions.GitHubProject;
import qupath.lib.gui.extensions.QuPathExtension;
import qupath.lib.objects.PathObject;

import java.io.File;
import java.util.*;
import java.util.function.Consumer;
import qupath.ext.qpcat.ui.UserErrors;

/**
 * Entry point for the QPCAT QuPath extension.
 * <p>
 * Provides Python-powered clustering and phenotyping for highly multiplexed
 * imaging data using an embedded Python environment via Appose.
 */
public class QpcatExtension implements QuPathExtension, GitHubProject {

    private static final Logger logger = LoggerFactory.getLogger(QpcatExtension.class);

    private static final ResourceBundle res = ResourceBundle.getBundle("qupath.ext.qpcat.ui.strings");
    private static final String EXTENSION_NAME = res.getString("name");
    private static final String EXTENSION_DESCRIPTION = res.getString("description");
    private static final Version EXTENSION_QUPATH_VERSION = Version.parse("v0.7.0");
    private static final GitHubRepo EXTENSION_REPOSITORY =
            GitHubRepo.create(EXTENSION_NAME, "uw-loci", "qupath-extension-cell-analysis-tools");

    private final BooleanProperty environmentReady = new SimpleBooleanProperty(false);

    @Override
    public String getName() { return EXTENSION_NAME; }

    @Override
    public String getDescription() { return EXTENSION_DESCRIPTION; }

    @Override
    public Version getQuPathVersion() { return EXTENSION_QUPATH_VERSION; }

    @Override
    public GitHubRepo getRepository() { return EXTENSION_REPOSITORY; }

    // Set once the in-session update advisory has shown, so it shows once per session
    private static final java.util.concurrent.atomic.AtomicBoolean UPDATE_ADVISORY_SHOWN =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    /**
     * Advises a restart in the session where this extension is updated. QuPath installs the
     * new jar but keeps running the classes it already loaded, and only runs the new version's
     * installExtension at the next launch, so a version check at startup would only ever fire
     * after the restart it asks for. Watches the installed-jar lists for a jar holding this
     * extension at another version instead. Unpackaged IDE/dev runs are skipped.
     */
    private void watchForInSessionUpdate(QuPathGUI qupath) {
        String current = GeneralTools.getPackageVersion(QpcatExtension.class);
        if (current == null || current.isBlank() || "dev".equals(current)) {
            return;
        }
        try {
            var manager = QuPathGUI.getExtensionCatalogManager();
            if (manager == null) {
                return;
            }
            javafx.collections.ListChangeListener<java.nio.file.Path> listener = change -> {
                while (change.next()) {
                    for (java.nio.file.Path jar : change.getAddedSubList()) {
                        Thread check = new Thread(() -> checkForUpdate(qupath, current, jar), "update-check");
                        check.setDaemon(true);
                        check.start();
                    }
                }
            };
            manager.getCatalogManagedInstalledJars().addListener(listener);
            manager.getManuallyInstalledJars().addListener(listener);
        } catch (LinkageError | RuntimeException e) {
            // The extension-manager API is QuPath-internal; never let it stop the extension loading
            logger.warn("Cannot watch for in-session updates: {}", e.toString());
        }
    }

    /**
     * Shows the advisory if {@code jar} holds this extension at another version. Retries while
     * the jar is unreadable: the folder watcher reports a file before a copy into it finishes.
     */
    private static void checkForUpdate(QuPathGUI qupath, String current, java.nio.file.Path jar) {
        for (int attempt = 0; attempt < 40; attempt++) {
            String installed;
            try {
                installed = versionOfThisExtensionIn(jar);
            } catch (java.io.IOException | RuntimeException e) {
                try {
                    Thread.sleep(250);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    return;
                }
                continue;
            }
            if (installed != null
                    && !installed.equals(current)
                    && UPDATE_ADVISORY_SHOWN.compareAndSet(false, true)) {
                logger.info(
                        "{} {} installed while {} is running; advising a restart",
                        EXTENSION_NAME,
                        installed,
                        current);
                Platform.runLater(() -> showUpdateAdvisory(qupath, current, installed));
            }
            return;
        }
        logger.debug("Could not read {} to check for an update", jar);
    }

    /** @return the version packaged in {@code jar} if it holds this extension, else null */
    private static String versionOfThisExtensionIn(java.nio.file.Path jar) throws java.io.IOException {
        String entry = QpcatExtension.class.getName().replace('.', '/') + ".class";
        try (java.util.jar.JarFile file = new java.util.jar.JarFile(jar.toFile())) {
            if (file.getEntry(entry) == null) {
                return null;
            }
            java.util.jar.Manifest manifest = file.getManifest();
            String version = manifest == null
                    ? null
                    : manifest.getMainAttributes().getValue("Implementation-Version");
            return version == null || version.isBlank() ? "unknown" : version;
        }
    }

    private static void showUpdateAdvisory(QuPathGUI qupath, String running, String installed) {
        javafx.scene.control.Alert alert = new javafx.scene.control.Alert(javafx.scene.control.Alert.AlertType.INFORMATION);
        alert.setTitle(EXTENSION_NAME + " - restart recommended");
        alert.setHeaderText(EXTENSION_NAME + " " + installed + " is installed");
        alert.setContentText("QuPath is still running " + EXTENSION_NAME + " " + running
                + ". Restart QuPath before you use it, so the new version loads; until then old "
                + "and new code can mix and cause confusing errors.\n\nIf you are updating other extensions or QuPath too, finish those first, then restart once.");
        alert.getButtonTypes().setAll(javafx.scene.control.ButtonType.OK);
        alert.getDialogPane().setMinWidth(500);
        javafx.scene.control.Label content = (javafx.scene.control.Label) alert.getDialogPane().lookup(".content");
        if (content != null) {
            content.setWrapText(true);
        }
        showStartupAlert(qupath, alert);
    }

    /**
     * Shows a startup alert owned by the QuPath main window and non-modal. An owned window
     * always stays above its owner, and a non-modal one can never block input to QuPath --
     * an unowned APPLICATION_MODAL alert fired during startup can land behind the main window
     * and leave QuPath accepting no input with nothing visible to explain why. Skipped when
     * the main window is not showing (headless run).
     */
    private static void showStartupAlert(QuPathGUI qupath, javafx.scene.control.Alert alert) {
        javafx.stage.Stage stage = qupath == null ? null : qupath.getStage();
        if (stage == null || !stage.isShowing()) {
            logger.info("Main window not showing; skipping startup alert '{}'", alert.getTitle());
            return;
        }
        alert.initOwner(stage);
        alert.initModality(javafx.stage.Modality.NONE);
        alert.show();
    }

    @Override
    public void installExtension(QuPathGUI qupath) {
        // Live-versus-saved state of the open image, for the dialogs' banner.
        SavedDataTracker.install(qupath);
        logger.info("Installing extension: {}", EXTENSION_NAME);
        // An administrator's -Dqpcat.mcp.disabled=true (launcher java-options, not a
        // preference) leaves both MCP menu items out; say so once, here.
        if (McpServerController.isDisabledByPolicy()) {
            logger.info("MCP server disabled by policy (qpcat.mcp.disabled=true)");
        }

        // Start capturing QuPath's live log in memory so the bug reporter can
        // attach it even when file logging is disabled (the default).
        SessionLogBuffer.init();

        updateEnvironmentState();
        QpcatPreferences.installPreferences(qupath);
        watchForInSessionUpdate(qupath);
        Platform.runLater(() -> {
            addMenuItem(qupath);

            // Track project changes for operation logging
            qupath.projectProperty().addListener((obs, oldProject, newProject) -> {
                OperationLogger.getInstance().setProject(newProject);
                ApposeClusteringService.getInstance()
                        .releaseReuseCache("another project was opened");
            });
            // Set initial project if already open
            OperationLogger.getInstance().setProject(qupath.getProject());
            // The MCP server serves the open project only: any project change stops it.
            McpServerController.getInstance().bindToProject(qupath);
        });

        // Wire the Python console UNCONDITIONALLY, not inside the environment-ready
        // branch below. The service is a singleton and reads this field at the
        // moment it emits a line, so wiring early always works -- but wiring it
        // only when the environment happens to be built at extension load meant
        // that a first run, or a rebuild, left the listener null for the rest of
        // the session and the console permanently blank, with the same output
        // still going to the QuPath log.
        ApposeClusteringService.getInstance().setDebugListener(
                PythonConsoleWindow.getInstance().asListener());

        if (environmentReady.get()) {
            // Check if environment dependencies have changed since last build
            if (ApposeClusteringService.isEnvironmentStale()) {
                logger.info("QPCAT environment is stale - dependencies changed");
                Platform.runLater(() ->
                        Dialogs.showInfoNotification(EXTENSION_NAME,
                                "Python environment needs updating (new dependencies).\n"
                                + "This will happen automatically and may take several minutes."));
            }
            startBackgroundInitialization();
        }
    }

    private void updateEnvironmentState() {
        if (ApposeClusteringService.isEnvironmentBuilt()) {
            environmentReady.set(true);
            logger.debug("QPCAT environment found on disk");
        } else {
            environmentReady.set(false);
            logger.info("QPCAT environment not found - setup required");
        }
    }

    private void startBackgroundInitialization() {
        Thread initThread = new Thread(() -> {
            try {
                ApposeClusteringService.getInstance().initialize();
                logger.info("QPCAT backend initialized (background)");
            } catch (Exception e) {
                logger.warn("Background init failed: {}", e.getMessage());
                Platform.runLater(() -> {
                    environmentReady.set(false);
                    Dialogs.showWarningNotification(EXTENSION_NAME,
                            "Python environment exists but failed to initialize.\n"
                            + "Use Setup or Rebuild to fix.");
                });
            }
        }, "QPCAT-BackgroundInit");
        initThread.setDaemon(true);
        initThread.start();
    }

    private void addMenuItem(QuPathGUI qupath) {
        var extensionMenu = qupath.getMenu("Extensions>" + EXTENSION_NAME, true);

        // Setup item (visible when environment not ready)
        MenuItem setupItem = new MenuItem(res.getString("menu.setupEnvironment"));
        setupItem.setOnAction(e -> showSetupDialog(qupath));
        BooleanBinding showSetup = environmentReady.not();
        setupItem.visibleProperty().bind(showSetup);

        // Run Clustering (main workflow)
        MenuItem runClusteringItem = new MenuItem(res.getString("menu.runClustering"));
        runClusteringItem.setOnAction(e -> {
            // No open image is required. With a project open the dialog asks
            // which images to work on and reads their measurements directly, so
            // demanding an open image here would refuse a workflow that works.
            boolean haveImage = qupath.getImageData() != null;
            boolean haveProject = qupath.getProject() != null
                    && !qupath.getProject().getImageList().isEmpty();
            if (!haveImage && !haveProject) {
                Dialogs.showWarningNotification(EXTENSION_NAME,
                        "Open an image, or a project containing images, first.");
                return;
            }
            // Only judge detections when the open image IS what will be used;
            // for a project scope the dialog reports what it finds per image.
            if (haveImage && !haveProject
                    && qupath.getImageData().getHierarchy().getDetectionObjects().isEmpty()) {
                Dialogs.showWarningNotification(EXTENSION_NAME,
                        "No detections found. Run cell detection first.");
                return;
            }
            if (!BackupWarningDialog.acknowledgeOnce()) return;
            new ClusteringDialog(qupath).show();
        });
        runClusteringItem.visibleProperty().bind(environmentReady);

        // Run Phenotyping
        MenuItem runPhenotypingItem = new MenuItem(res.getString("menu.runPhenotyping"));
        runPhenotypingItem.setOnAction(e -> {
            if (qupath.getImageData() == null) {
                Dialogs.showWarningNotification(EXTENSION_NAME, "No image is open.");
                return;
            }
            if (qupath.getImageData().getHierarchy().getDetectionObjects().isEmpty()) {
                Dialogs.showWarningNotification(EXTENSION_NAME,
                        "No detections found. Run cell detection first.");
                return;
            }
            if (!BackupWarningDialog.acknowledgeOnce()) return;
            new PhenotypingDialog(qupath).show();
        });
        runPhenotypingItem.visibleProperty().bind(environmentReady);
        runPhenotypingItem.disableProperty().bind(
                Bindings.createBooleanBinding(
                        () -> qupath.getProject() == null,
                        qupath.projectProperty()));

        // Find Cellular Neighborhoods (spatial niches over an existing cell-type column)
        MenuItem cellularNeighborhoodsItem = new MenuItem(res.getString("menu.cellularNeighborhoods"));
        cellularNeighborhoodsItem.setOnAction(e -> {
            if (qupath.getImageData() == null) {
                Dialogs.showWarningNotification(EXTENSION_NAME, "No image is open.");
                return;
            }
            if (qupath.getImageData().getHierarchy().getDetectionObjects().isEmpty()) {
                Dialogs.showWarningNotification(EXTENSION_NAME,
                        "No detections found. Run cell detection first.");
                return;
            }
            if (!BackupWarningDialog.acknowledgeOnce()) return;
            new CellularNeighborhoodDialog(qupath).show();
        });
        cellularNeighborhoodsItem.visibleProperty().bind(environmentReady);

        // Spatial statistics on existing clusters (post-hoc, ROI-scoped; no re-cluster).
        // The dialog does its own checking: it has a project scope, so what counts as
        // "nothing to run on" depends on the scope the user picks, which only it knows.
        // Gating here as well meant two different messages for one condition, and
        // refused a project-wide run that would never have touched the open image.
        MenuItem spatialStatsItem = new MenuItem(res.getString("menu.spatialStats"));
        spatialStatsItem.setOnAction(e -> new SpatialStatsDialog(qupath).show());
        spatialStatsItem.visibleProperty().bind(environmentReady);
        // Autoencoder Classifier
        MenuItem autoencoderItem = new MenuItem(res.getString("menu.autoencoderClassifier"));
        autoencoderItem.setOnAction(e -> {
            // No image required -- can train from project images without opening one
            if (qupath.getProject() == null && qupath.getImageData() == null) {
                Dialogs.showWarningNotification(EXTENSION_NAME,
                        "Open a project or image first.");
                return;
            }
            if (!BackupWarningDialog.acknowledgeOnce()) return;
            new AutoencoderDialog(qupath).show();
        });
        autoencoderItem.visibleProperty().bind(environmentReady);

        // Compute Embedding Only
        MenuItem computeEmbeddingItem = new MenuItem(res.getString("menu.computeEmbedding"));
        computeEmbeddingItem.setOnAction(e -> {
            if (qupath.getImageData() == null) {
                Dialogs.showWarningNotification(EXTENSION_NAME, "No image is open.");
                return;
            }
            if (qupath.getImageData().getHierarchy().getDetectionObjects().isEmpty()) {
                Dialogs.showWarningNotification(EXTENSION_NAME,
                        "No detections found. Run cell detection first.");
                return;
            }
            new EmbeddingDialog(qupath).show();
        });
        computeEmbeddingItem.visibleProperty().bind(environmentReady);

        MenuItem plotAndGateItem = new MenuItem(res.getString("menu.plotAndGate"));
        plotAndGateItem.setOnAction(e -> {
            if (qupath.getImageData() == null && qupath.getProject() == null) {
                Dialogs.showWarningNotification(EXTENSION_NAME,
                        "Open an image or a project first.");
                return;
            }
            if (!BackupWarningDialog.acknowledgeOnce()) return;
            new PlotAndGateDialog(qupath).show();
        });
        plotAndGateItem.visibleProperty().bind(environmentReady);

        // Quick Cluster submenu
        Menu quickClusterMenu = new Menu(res.getString("menu.quickCluster"));
        quickClusterMenu.visibleProperty().bind(environmentReady);

        MenuItem quickLeiden = new MenuItem(res.getString("menu.quickLeiden"));
        quickLeiden.setOnAction(e -> runQuickCluster(qupath, Algorithm.LEIDEN,
                Map.of("n_neighbors", 50, "resolution", 1.0), c -> {}));

        MenuItem quickKmeans = new MenuItem(res.getString("menu.quickKmeans"));
        quickKmeans.setOnAction(e -> runQuickCluster(qupath, Algorithm.KMEANS,
                Map.of("n_clusters", 10), c -> {}));

        MenuItem quickHdbscan = new MenuItem(res.getString("menu.quickHdbscan"));
        quickHdbscan.setOnAction(e -> runQuickCluster(qupath, Algorithm.HDBSCAN,
                Map.of("min_cluster_size", 15), c -> {}));

        // Quick Delaunay: Leiden over a Delaunay-graph spatial-smoothing pass.
        // Honors the user's existing qpcat.spatial.* preferences for the
        // Delaunay max-edge cutoff (microns or pixels per calibration) and
        // the same-class post-hoc edge filter; defaults are sensible (-1 =
        // no pruning, filter off) until the user sets them in
        // Edit > Preferences > QP-CAT: Run Clustering.
        MenuItem quickDelaunay = new MenuItem(res.getString("menu.quickDelaunay"));
        quickDelaunay.setOnAction(e -> runQuickCluster(qupath, Algorithm.LEIDEN,
                Map.of("n_neighbors", 50, "resolution", 1.0),
                c -> applyDelaunayPrefs(c, QpcatPreferences.getSpatialGraphDelaunayMaxEdge(),
                        QpcatPreferences.getSpatialDelaunayMaxEdgeUm(),
                        QpcatPreferences.isSpatialLimitEdgesBySameClass())));

        // Quick Delaunay (custom): one-shot override of the two values that
        // most often vary by tissue without dropping back into the full
        // Run Clustering dialog. Mini-dialog pops a Spinner<Double> for the
        // distance threshold (unit picked by image calibration) and a
        // CheckBox for the same-class filter.
        MenuItem quickDelaunayCustom = new MenuItem(res.getString("menu.quickDelaunayCustom"));
        quickDelaunayCustom.setOnAction(e -> {
            var imageData = qupath.getImageData();
            if (imageData == null) {
                Dialogs.showWarningNotification(EXTENSION_NAME, "No image is open.");
                return;
            }
            var cal = imageData.getServer().getPixelCalibration();
            boolean hasMicrons = cal != null && cal.hasPixelSizeMicrons();
            QuickDelaunayCustomOptions opts = promptQuickDelaunayCustom(hasMicrons);
            if (opts == null) return;
            double maxEdgeUm = hasMicrons ? opts.maxEdge() : -1.0;
            double maxEdgePx = hasMicrons ? -1.0 : opts.maxEdge();
            runQuickCluster(qupath, Algorithm.LEIDEN,
                    Map.of("n_neighbors", 50, "resolution", 1.0),
                    c -> applyDelaunayPrefs(c, maxEdgePx, maxEdgeUm, opts.limitBySameClass()));
        });

        quickClusterMenu.getItems().addAll(
                quickLeiden, quickKmeans, quickHdbscan, quickDelaunay, quickDelaunayCustom);

        // View Past Results
        MenuItem viewResultsItem = new MenuItem("View Past Results...");
        viewResultsItem.setOnAction(e -> ClusteringDialog.showPastResultsChooser(qupath));
        viewResultsItem.visibleProperty().bind(environmentReady);
        viewResultsItem.disableProperty().bind(
                Bindings.createBooleanBinding(
                        () -> qupath.getProject() == null,
                        qupath.projectProperty()));

        // Manage Saved Results (checkbox multi-delete + folder size)
        MenuItem manageResultsItem = new MenuItem("Manage Saved Results...");
        manageResultsItem.setOnAction(e -> ClusteringDialog.showManageResultsDialog(qupath));
        manageResultsItem.visibleProperty().bind(environmentReady);
        manageResultsItem.disableProperty().bind(
                Bindings.createBooleanBinding(
                        () -> qupath.getProject() == null,
                        qupath.projectProperty()));

        // Labels and measurements made in Python, back onto the cells they describe
        MenuItem importAnnDataItem = new MenuItem(res.getString("menu.importAnnData"));
        importAnnDataItem.setOnAction(e -> {
            if (!BackupWarningDialog.acknowledgeOnce()) return;
            AnnDataImportDialog.show(qupath);
        });
        importAnnDataItem.visibleProperty().bind(environmentReady);

        // Apply a saved result back onto detections (safety-checked write-back)
        MenuItem applySavedResultItem = new MenuItem(res.getString("menu.applySavedResult"));
        applySavedResultItem.setOnAction(e -> {
            if (!BackupWarningDialog.acknowledgeOnce()) return;
            ApplySavedResultDialog.show(qupath);
        });
        applySavedResultItem.visibleProperty().bind(environmentReady);
        applySavedResultItem.disableProperty().bind(
                Bindings.createBooleanBinding(
                        () -> qupath.getProject() == null,
                        qupath.projectProperty()));

        // Apply a named color palette to the cluster classes in bulk (project-wide)
        MenuItem applyPaletteItem = new MenuItem(res.getString("menu.applyPalette"));
        applyPaletteItem.setOnAction(e -> ClusterColorPaletteDialog.show(qupath));
        applyPaletteItem.visibleProperty().bind(environmentReady);

        // Manage Clusters
        MenuItem manageClustersItem = new MenuItem(res.getString("menu.manageClusters"));
        manageClustersItem.setOnAction(e -> {
            // The saved-result path works project-wide without an open image; the
            // dialog itself warns if neither a project nor an open image is present.
            if (qupath.getProject() == null && qupath.getImageData() == null) {
                Dialogs.showWarningNotification(EXTENSION_NAME, "Open a project or an image first.");
                return;
            }
            if (!BackupWarningDialog.acknowledgeOnce()) return;
            new ClusterManagementDialog(qupath).show();
        });
        manageClustersItem.visibleProperty().bind(environmentReady);

        // Analyze current classifications. Read-only, so no backup prompt: it is
        // the one analysis that cannot change a classification.
        MenuItem analyzeExistingItem = new MenuItem(res.getString("menu.analyzeExisting"));
        analyzeExistingItem.setOnAction(e -> {
            if (qupath.getProject() == null && qupath.getImageData() == null) {
                Dialogs.showWarningNotification(EXTENSION_NAME, "Open a project or an image first.");
                return;
            }
            ClusteringDialog.forExistingClassifications(qupath).show();
        });
        analyzeExistingItem.visibleProperty().bind(environmentReady);

        // Export AnnData
        MenuItem exportAnnDataItem = new MenuItem(res.getString("menu.exportAnnData"));
        exportAnnDataItem.setOnAction(e -> exportAnnData(qupath));
        exportAnnDataItem.visibleProperty().bind(environmentReady);

        // Export Figures (batch multi-figure exporter)
        MenuItem exportFiguresItem = new MenuItem(res.getString("menu.exportFigures"));
        exportFiguresItem.setOnAction(e -> new BatchFigureExportDialog(qupath).show());
        exportFiguresItem.visibleProperty().bind(environmentReady);
        exportFiguresItem.disableProperty().bind(
                Bindings.createBooleanBinding(
                        () -> qupath.getProject() == null,
                        qupath.projectProperty()));

        // Export one crop per cell plus a feature table over the same cells
        // (TraitHorizon's TSV shape, and/or CSV).
        MenuItem exportCropTableItem = new MenuItem(res.getString("menu.exportCropTable"));
        exportCropTableItem.setOnAction(e -> CropTableExportDialog.show(qupath));
        exportCropTableItem.visibleProperty().bind(environmentReady);
        exportCropTableItem.disableProperty().bind(
                Bindings.createBooleanBinding(
                        () -> qupath.getImageData() == null,
                        qupath.imageDataProperty()));

        // Export clustered cells as a VEST 3D-viewer bundle (embedding.csv + crops)
        MenuItem exportVestItem = new MenuItem(res.getString("menu.exportVest"));
        exportVestItem.setOnAction(e -> VestExportDialog.show(qupath));
        exportVestItem.visibleProperty().bind(environmentReady);

        // Stop a running VEST viewer (launched from the export dialog's "Open in VEST").
        MenuItem stopVestItem = new MenuItem(res.getString("menu.stopVest"));
        stopVestItem.setOnAction(e -> {
            if (VestLauncher.isRunning()) {
                VestLauncher.stop();
                Dialogs.showInfoNotification(EXTENSION_NAME, "VEST viewer stopped.");
            } else {
                Dialogs.showInfoNotification(EXTENSION_NAME, "No VEST viewer is running.");
            }
        });

        // Environment tools sit in "Setup & help" beside the setup / rebuild
        // actions they belong with, so there is one place to go when something
        // is wrong.

        // Python Console
        MenuItem pythonConsoleItem = new MenuItem(res.getString("menu.pythonConsole"));
        pythonConsoleItem.setOnAction(e -> PythonConsoleWindow.getInstance().show());

        // Clear cell connections (wipes ALL PathObjectConnectionGroups from
        // ImageData; useful when overlays stack across runs, or when a
        // QuPath Delaunay-clustering run left an unwanted group
        // behind). Bound to imageData != null. Confirms before wiping
        // when at least one group is currently attached.
        MenuItem clearConnectionsItem = new MenuItem(res.getString("menu.clearConnections"));
        clearConnectionsItem.setOnAction(e -> clearCellConnections(qupath));
        clearConnectionsItem.disableProperty().bind(
                Bindings.createBooleanBinding(
                        () -> qupath.getImageData() == null,
                        qupath.imageDataProperty()));

        // System Info
        MenuItem systemInfoItem = new MenuItem("System Info...");
        systemInfoItem.setOnAction(e -> showSystemInfo());
        systemInfoItem.visibleProperty().bind(environmentReady);

        // Rebuild Environment (always visible)
        MenuItem rebuildItem = new MenuItem(res.getString("menu.rebuildEnvironment"));
        rebuildItem.setOnAction(e -> rebuildEnvironment(qupath));

        // Report a Bug (always available -- files a GitHub issue via the shared
        // Cloudflare Worker; no GitHub account needed from the user)
        MenuItem reportBugItem = new MenuItem("Report a Bug...");
        reportBugItem.setOnAction(e -> BugReportDialog.show());

        // Documentation. The Results window links to the relevant chapter per tab,
        // but that only helps someone who already has a result open -- this is the
        // route in from a cold start. Always available: reading the guide is the
        // one thing that should not require a built environment.
        MenuItem documentationItem = new MenuItem(res.getString("menu.documentation"));
        documentationItem.setOnAction(e ->
                QuPathGUI.openInBrowser(QpcatDocLinks.pageUrl("README.md")));

        // MCP server for AI agents. A CheckMenuItem whose text carries the state
        // ("(off)" / "(ON - port N)"), so the submenu alone says whether a socket
        // is open. Always enabled: the off-switch must never be unreachable.
        // Both items are left out entirely when an administrator has disabled the
        // server for this installation; installExtension logged that once.
        List<MenuItem> mcpItems = McpServerController.isDisabledByPolicy() ? List.of() : List.of(
                McpServerWindow.createMenuItem(qupath),
                // Re-shows the window (address, token) while the server is on; the tick
                // above stops the server instead. Disabled while off, when the tick opens it.
                McpServerWindow.createShowWindowItem(qupath));

        // ---- Menu structure -------------------------------------------------
        // Six rows, not nineteen. The two things QP-CAT is FOR -- finding
        // populations and classifying cells -- stay at the top level; everything
        // else groups by when you would reach for it. Named submenus do the
        // grouping that separators only hinted at.

        Menu classifyMenu = new Menu(res.getString("menu.classifyCells"));
        classifyMenu.visibleProperty().bind(environmentReady);
        classifyMenu.getItems().addAll(
                runPhenotypingItem,
                autoencoderItem);

        Menu exploreMenu = new Menu(res.getString("menu.exploreSpatial"));
        exploreMenu.visibleProperty().bind(environmentReady);
        exploreMenu.getItems().addAll(
                quickClusterMenu,
                computeEmbeddingItem,
                plotAndGateItem,
                new SeparatorMenuItem(),
                cellularNeighborhoodsItem,
                spatialStatsItem);

        Menu resultsMenu = new Menu(res.getString("menu.resultsPopulations"));
        resultsMenu.visibleProperty().bind(environmentReady);
        resultsMenu.getItems().addAll(
                viewResultsItem,
                manageResultsItem,
                new SeparatorMenuItem(),
                manageClustersItem,
                analyzeExistingItem,
                applySavedResultItem,
                importAnnDataItem,
                applyPaletteItem);

        Menu exportMenu = new Menu(res.getString("menu.exportGroup"));
        exportMenu.visibleProperty().bind(environmentReady);
        exportMenu.getItems().addAll(
                exportFiguresItem,
                exportAnnDataItem,
                exportCropTableItem,
                new SeparatorMenuItem(),
                exportVestItem,
                stopVestItem);

        // Always visible: setup is how you get an environment in the first place,
        // and the docs / bug reporter must work before one exists.
        Menu setupHelpMenu = new Menu(res.getString("menu.setupHelp"));
        setupHelpMenu.getItems().addAll(
                setupItem,
                pythonConsoleItem,
                clearConnectionsItem,
                systemInfoItem,
                rebuildItem,
                new SeparatorMenuItem(),
                documentationItem,
                reportBugItem);
        setupHelpMenu.getItems().addAll(mcpItems);

        extensionMenu.getItems().addAll(
                // -- The two main tools --
                runClusteringItem,
                classifyMenu,
                new SeparatorMenuItem(),
                // -- Everything else, by when you need it --
                exploreMenu,
                resultsMenu,
                exportMenu,
                new SeparatorMenuItem(),
                setupHelpMenu
        );

        logger.info("Menu items added for extension: {}", EXTENSION_NAME);
    }

    private void showSetupDialog(QuPathGUI qupath) {
        SetupEnvironmentDialog dialog = new SetupEnvironmentDialog(
                qupath.getStage(),
                () -> {
                    environmentReady.set(true);
                    logger.info("Environment setup completed via dialog");
                    OperationLogger.getInstance().logEvent("ENVIRONMENT SETUP",
                            "Python environment built successfully at "
                            + ApposeClusteringService.getEnvironmentPath());
                }
        );
        dialog.show();
    }

    private void clearCellConnections(QuPathGUI qupath) {
        var imageData = qupath.getImageData();
        if (imageData == null) {
            Dialogs.showWarningNotification(EXTENSION_NAME, "No image is open.");
            return;
        }
        try {
            SpatialConnectionsScripts.ClearResult result =
                    SpatialConnectionsScripts.clearConnections(imageData);
            if (result.wasNoOp()) {
                Dialogs.showInfoNotification(EXTENSION_NAME,
                        "No cell connections were attached to this image.");
            } else {
                Dialogs.showInfoNotification(EXTENSION_NAME,
                        "Cleared " + result.getNGroupsRemoved()
                                + " connection group(s) ("
                                + result.getNEdgesRemoved() + " edges).");
            }
        } catch (Exception ex) {
            logger.error("clearCellConnections failed", ex);
            UserErrors.notify(logger, EXTENSION_NAME,
                    "Failed to clear connections: " + ex.getMessage());
        }
    }

    private void rebuildEnvironment(QuPathGUI qupath) {
        boolean confirm = Dialogs.showConfirmDialog(
                res.getString("menu.rebuildEnvironment"),
                "This will shut down the Python service, delete the current environment,\n"
                + "and re-download all dependencies (~1.5-2.5 GB).\n\nContinue?");
        if (!confirm) return;

        // Stopping the worker can wait 5 s and the delete removes a multi-GB tree, both behind
        // the service's lock: off the JavaFX thread.
        environmentReady.set(false);
        Dialogs.showInfoNotification(EXTENSION_NAME, "Removing the Python environment...");
        BackgroundJob.start("QPCAT-RebuildEnv", logger, () -> {
            ApposeClusteringService.getInstance().shutdown();
            ApposeClusteringService.getInstance().deleteEnvironment();
            return JobOutcome.ok();
        }, ended -> {
            if (!ended.isOk()) {
                UserErrors.notify(logger, EXTENSION_NAME,
                        "Failed to delete environment: " + ended.reason());
                return;
            }
            showSetupDialog(qupath);
        });
    }

    private void showSystemInfo() {
        StringBuilder sb = new StringBuilder();
        sb.append("=== QuPath / Extension ===\n");
        sb.append("QuPath version: ").append(GeneralTools.getVersion()).append("\n");
        String extVersion = GeneralTools.getPackageVersion(QpcatExtension.class);
        sb.append("Extension: ").append(EXTENSION_NAME)
                .append(extVersion != null ? " v" + extVersion : "").append("\n");
        qupath.ext.qpcat.model.ComputeVariant variant =
                qupath.ext.qpcat.model.ComputeVariant.fromId(QpcatPreferences.getEnvVariant());
        sb.append("Backend: Appose (embedded Python), variant ").append(variant.displayLabel()).append("\n");

        ApposeClusteringService service = ApposeClusteringService.getInstance();
        if (service.isAvailable()) {
            sb.append("Appose status: initialized\n");
        } else {
            String err = service.getInitError();
            sb.append("Appose status: NOT available");
            if (err != null) sb.append(" (").append(err).append(")");
            sb.append("\n");
        }
        sb.append("Environment path: ").append(ApposeClusteringService.getEnvironmentPath()).append("\n");
        qupath.ext.qpcat.service.ApposeGpu.WorkerGpu gpu = service.getWorkerGpu();
        sb.append("PyTorch / GPU: ").append(gpu == null ? "not checked (worker not started)" : gpu.describe())
                .append("\n");
        sb.append("Worker thread limit: ").append(qupath.ext.qpcat.service.WorkerThreads.describe(
                QpcatPreferences.isWorkerSingleOpenMpThread(), System.getenv(), gpu != null))
                .append("\n\n");

        sb.append("=== Java / OS ===\n");
        sb.append("OS: ").append(System.getProperty("os.name")).append(" ")
                .append(System.getProperty("os.version")).append(" (")
                .append(System.getProperty("os.arch")).append(")\n");
        sb.append("JVM: ").append(System.getProperty("java.vm.name")).append(" ")
                .append(System.getProperty("java.version")).append("\n");
        sb.append("Max heap: ").append(Runtime.getRuntime().maxMemory() / (1024 * 1024)).append(" MB\n");
        // The scale guard judges runs against this. When it reads "not detected"
        // the guard reports predictions without judging them -- so surfacing it
        // here is what makes that state diagnosable instead of mysterious.
        var totalRam = qupath.ext.qpcat.model.ScalingLimits.detectRamGb();
        sb.append("System memory: ")
                .append(totalRam.isPresent()
                        ? String.format("%.1f GB", totalRam.getAsDouble())
                        : "not detected (scale checks will report, not block)")
                .append("\n");

        String javaInfo = sb.toString();

        if (service.isAvailable() && service.isBusy()) {
            // A task that never returns would hold this dialog forever (issue #24).
            showInfoDialog(javaInfo + "=== Python ===\nSkipped: the Python worker is busy with '"
                    + service.getBusyScript() + "'. Open System Info again when it finishes; "
                    + "if it never does, restart QuPath and open System Info before running anything.\n");
        } else if (service.isAvailable()) {
            Dialogs.showInfoNotification(EXTENSION_NAME, "Collecting system information...");
            Thread infoThread = new Thread(() -> {
                String pythonInfo;
                try {
                    var task = service.runTask("system_info", java.util.Map.of());
                    pythonInfo = String.valueOf(task.outputs.get("info_text"));
                } catch (Exception ex) {
                    pythonInfo = "=== Python ===\nFailed: " + ex.getMessage() + "\n";
                }
                String fullInfo = javaInfo + pythonInfo;
                Platform.runLater(() -> showInfoDialog(fullInfo));
            }, "QPCAT-SystemInfo");
            infoThread.setDaemon(true);
            infoThread.start();
        } else {
            showInfoDialog(javaInfo + "=== Python ===\nService not available.\n");
        }
    }

    /** Configure a ClusteringConfig for a Delaunay-smoothed Leiden run.
     *  Shared by the two Quick Delaunay menu entries -- the regular one
     *  reads from QpcatPreferences, the custom one reads from the mini
     *  dialog. Both micron and pixel max-edge values are set; the
     *  workflow's resolveDelaunayMaxEdgePixels picks the right one based
     *  on PixelCalibration.hasPixelSizeMicrons. */
    private static void applyDelaunayPrefs(ClusteringConfig c,
                                            double maxEdgePixels,
                                            double maxEdgeUm,
                                            boolean limitBySameClass) {
        c.setEnableSpatialSmoothing(true);
        c.setSpatialSmoothingIterations(1);
        c.setSpatialGraphType("delaunay");
        c.setSpatialGraphDelaunayMaxEdge(maxEdgePixels);
        c.setDelaunayMaxEdgeUm(maxEdgeUm);
        c.setLimitEdgesBySameClass(limitBySameClass);
    }

    /** Two-field record returned by the Quick Delaunay (custom) prompt. */
    private record QuickDelaunayCustomOptions(double maxEdge, boolean limitBySameClass) {}

    /** Pop a small two-field dialog (max-edge spinner + same-class checkbox)
     *  and return the selection; null on cancel. Spinner unit follows the
     *  current image's calibration -- microns when present, pixels otherwise. */
    private static QuickDelaunayCustomOptions promptQuickDelaunayCustom(boolean hasMicrons) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(VersionedTitle.of("QP-CAT - Quick Delaunay (custom)"));
        dialog.setHeaderText("One-shot overrides for this Quick Delaunay run.\n"
                + "To persist, use Edit > Preferences > QP-CAT: Run Clustering.");
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);

        String unit = hasMicrons ? "microns" : "pixels";
        double prefValue = hasMicrons
                ? QpcatPreferences.getSpatialDelaunayMaxEdgeUm()
                : QpcatPreferences.getSpatialGraphDelaunayMaxEdge();

        // -1 stays the stored "no pruning"; a max edge of 0 or less prunes nothing.
        SentinelSpinner maxEdgeSpinner = new SentinelSpinner("No limit", -1.0, v -> v <= 0,
                0.1, 1_000_000.0, 50.0, 1.0, 90, prefValue);
        Tooltip maxEdgeTip = Tooltips.of(
                "Maximum Delaunay edge length in " + unit + "; longer edges are pruned.\n"
                + "Useful for tissues with large gaps. Tick No limit to skip pruning.");
        maxEdgeSpinner.spinner().setTooltip(maxEdgeTip);
        maxEdgeSpinner.checkBox().setTooltip(Tooltips.of("Keep every Delaunay edge, however long."));

        CheckBox limitClass = new CheckBox("Limit edges to same class");
        limitClass.setSelected(QpcatPreferences.isSpatialLimitEdgesBySameClass());
        limitClass.setTooltip(Tooltips.of(
                "Apply a post-hoc filter that hides edges connecting cells of\n"
                + "different classes. Useful when running on already-phenotyped\n"
                + "data; on unclassified data the filter empties the overlay."));

        GridPane grid = new GridPane();
        grid.setHgap(8);
        grid.setVgap(8);
        grid.setPadding(new javafx.geometry.Insets(15));
        grid.add(new Label("Distance threshold (" + unit + "):"), 0, 0);
        grid.add(maxEdgeSpinner.node(), 1, 0);
        grid.add(limitClass, 0, 1, 2, 1);
        dialog.getDialogPane().setContent(grid);

        var clicked = dialog.showAndWait();
        if (clicked.isEmpty() || clicked.get() != ButtonType.OK) return null;
        return new QuickDelaunayCustomOptions(
                maxEdgeSpinner.getValue(), limitClass.isSelected());
    }

    private void runQuickCluster(QuPathGUI qupath, Algorithm algorithm,
                                 Map<String, Object> params,
                                 Consumer<ClusteringConfig> configCustomiser) {
        var imageData = qupath.getImageData();
        if (imageData == null) {
            Dialogs.showWarningNotification(EXTENSION_NAME, "No image is open.");
            return;
        }

        Collection<PathObject> detections = imageData.getHierarchy().getDetectionObjects();
        if (detections.isEmpty()) {
            Dialogs.showWarningNotification(EXTENSION_NAME,
                    "No detections found. Run cell detection first.");
            return;
        }

        // Quick Cluster overwrites detection classifications; warn once first.
        if (!BackupWarningDialog.acknowledgeOnce()) return;

        // Auto-select "Mean" measurements, leaving out what QP-CAT wrote itself
        List<String> allMeasurements = MeasurementExtractor.getAllMeasurements(detections);
        List<String> meanMeasurements = MeasurementExtractor.presetMeasurements(allMeasurements);
        List<String> skipped = allMeasurements.stream()
                .filter(MeasurementExtractor::isMeanMeasurement)
                .filter(MeasurementExtractor::isQpcatMeasurement)
                .toList();
        if (!skipped.isEmpty()) {
            logger.info("{}: skipping {} QP-CAT output measurement(s) that match 'mean': {}",
                    algorithm, skipped.size(), skipped);
        }

        if (meanMeasurements.isEmpty()) {
            Dialogs.showWarningNotification(EXTENSION_NAME,
                    "No mean-intensity measurements found on these detections ("
                    + allMeasurements.size() + " measurement(s) present). Use "
                    + "'Find cell populations (clustering)...' to pick measurements "
                    + "by hand.");
            return;
        }

        // Build config with presets
        ClusteringConfig config = new ClusteringConfig();
        config.setAlgorithm(algorithm);
        config.setAlgorithmParams(new HashMap<>(params));
        config.setSelectedMeasurements(meanMeasurements);
        config.setNormalization(Normalization.ZSCORE);
        config.setEmbeddingMethod(EmbeddingMethod.UMAP);
        config.setGeneratePlots(true);
        // Per-quick-action customisation (e.g. Quick Delaunay enables
        // spatial smoothing with a Delaunay graph here).
        if (configCustomiser != null) configCustomiser.accept(config);

        String algoName = algorithm.getDisplayName();
        Dialogs.showInfoNotification(EXTENSION_NAME,
                "Starting Quick " + algoName + " on " + detections.size()
                + " detections with " + meanMeasurements.size() + " markers...");

        Thread thread = new Thread(() -> {
            try {
                ClusteringWorkflow workflow = new ClusteringWorkflow(qupath);
                Consumer<String> progress = msg ->
                        Platform.runLater(() -> logger.info("Quick {}: {}", algoName, msg));
                // runClustering already logs to OperationLogger internally
                ClusteringResult result = workflow.runClustering(config, progress);

                // Apply the post-hoc same-class edge filter on the FX thread
                // when the user opted in (via preferences or the custom prompt).
                // The filter mutates the PathObjectConnections we just attached
                // and fires a hierarchy event; must run on FX thread.
                if (config.isLimitEdgesBySameClass()) {
                    Platform.runLater(() -> {
                        try {
                            SpatialConnectionsScripts.applySameClassFilter(imageData, true);
                        } catch (Exception ex) {
                            logger.warn("Same-class filter could not be applied: {}",
                                    ex.getMessage());
                        }
                    });
                }

                Platform.runLater(() ->
                        Dialogs.showInfoNotification(EXTENSION_NAME,
                                "Quick " + algoName + " complete: " + result.clusterCountText()
                                + ", " + result.getNCells() + " cells."));
            } catch (Exception e) {
                logger.error("Quick clustering failed", e);
                OperationLogger.getInstance().logFailure("QUICK CLUSTERING",
                        Map.of("Algorithm", algoName,
                               "Measurements", meanMeasurements.size() + " markers",
                               "Cells", String.valueOf(detections.size())),
                        e.getMessage(), -1);
                Platform.runLater(() ->
                        UserErrors.notify(logger, EXTENSION_NAME,
                                "Quick " + algoName + " failed: " + e.getMessage()));
            }
        }, "QPCAT-Quick" + algoName);
        thread.setDaemon(true);
        thread.start();
    }

    private void exportAnnData(QuPathGUI qupath) {
        var imageData = qupath.getImageData();
        if (imageData == null) {
            Dialogs.showWarningNotification(EXTENSION_NAME, "No image is open.");
            return;
        }
        if (imageData.getHierarchy().getDetectionObjects().isEmpty()) {
            Dialogs.showWarningNotification(EXTENSION_NAME,
                    "No detections found. Run cell detection first.");
            return;
        }

        // File chooser for output path
        javafx.stage.FileChooser fileChooser = new javafx.stage.FileChooser();
        fileChooser.setTitle("Export AnnData (.h5ad)");
        fileChooser.getExtensionFilters().add(
                new javafx.stage.FileChooser.ExtensionFilter("AnnData files", "*.h5ad"));
        fileChooser.setInitialFileName("export.h5ad");

        // Default to project directory if available
        if (qupath.getProject() != null) {
            try {
                File projectDir = qupath.getProject().getPath().getParent().toFile();
                if (projectDir.isDirectory()) {
                    fileChooser.setInitialDirectory(projectDir);
                }
            } catch (Exception ignored) {}
        }

        File outputFile = fileChooser.showSaveDialog(qupath.getStage());
        if (outputFile == null) return;

        Dialogs.showInfoNotification(EXTENSION_NAME,
                "Exporting AnnData to " + outputFile.getName() + "...");

        Thread thread = new Thread(() -> {
            try {
                ClusteringWorkflow workflow = new ClusteringWorkflow(qupath);
                Consumer<String> progress = msg ->
                        Platform.runLater(() -> logger.info("AnnData export: {}", msg));
                // exportAnnData already logs to OperationLogger internally
                String note = workflow.exportAnnData(null, outputFile.getAbsolutePath(), progress);

                String done = "AnnData exported to " + outputFile.getName()
                        + (note != null ? "\n" + note : "");
                boolean gaps = note != null;
                Platform.runLater(() -> {
                    if (gaps) {
                        Dialogs.showWarningNotification(EXTENSION_NAME, done);
                    } else {
                        Dialogs.showInfoNotification(EXTENSION_NAME, done);
                    }
                });
            } catch (Exception e) {
                logger.error("AnnData export failed", e);
                OperationLogger.getInstance().logFailure("EXPORT ANNDATA",
                        Map.of("Output", outputFile.getAbsolutePath()),
                        e.getMessage(), -1);
                Platform.runLater(() ->
                        UserErrors.notify(logger, EXTENSION_NAME,
                                "Export failed: " + e.getMessage()));
            }
        }, "QPCAT-ExportAnnData");
        thread.setDaemon(true);
        thread.start();
    }

    private void showInfoDialog(String text) {
        TextArea textArea = new TextArea(text);
        textArea.setEditable(false);
        textArea.setWrapText(false);
        textArea.setFont(Font.font("monospace", 12));
        textArea.setPrefWidth(550);
        textArea.setPrefHeight(400);

        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle(VersionedTitle.of(EXTENSION_NAME + " - System Info"));
        dialog.getDialogPane().setContent(textArea);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);
        dialog.setResizable(true);
        dialog.showAndWait();
    }
}
