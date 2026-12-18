package qupath.ext.qpcat.service;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.DirectoryChooser;
import javafx.stage.Modality;
import javafx.stage.Window;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import qupath.fx.dialogs.Dialogs;

/**
 * Where an Appose environment is built, and what happens to the old one when
 * that changes.
 *
 * <h2>COPIED BETWEEN REPOS -- keep the copies identical</h2>
 *
 * The same file lives in {@code qupath-extension-cell-analysis-tools},
 * {@code -dl-pixel-classifier}, {@code -cellAPpose}, {@code -ppm} and
 * {@code -fiber-analysis}, differing only in the package line and the
 * {@link #TITLE} constant. {@code tools/check_appose_copies.py} compares the
 * copies by meaning, {@code --sync --from <repo>} pushes a change to the
 * others, and the pre-push hook refuses a push that leaves them apart. Record
 * why each change was made in {@code claude-reports/design/appose/SHARED_COPIES.md}.
 *
 * <p>Copies drift, and the project has paid for that: the bug reporter lives as
 * three separate copies, and a single path-scrubber defect leaked usernames
 * from all three at once. This code decides where multi-gigabyte installs land
 * and, in {@link #promptCleanup}, what gets deleted -- a divergence here
 * removes the wrong directory on somebody's cluster.
 *
 * <h2>Why the location is configurable</h2>
 *
 * Appose defaults to {@code ~/.local/share/appose}. On HPC and managed desktops
 * the home directory is quota-limited, and the install dies with
 * {@code Quota exceeded (os error 122)} (issue #15). Users need to redirect it
 * to scratch or project storage.
 *
 * <h2>Why cleanup is prompted, never automatic</h2>
 *
 * Changing the location does not move the old environment -- it builds a new
 * one and leaves the old behind, wasting several GB. Deleting it automatically
 * would be wrong twice over: the old environment is the only working one until
 * the new one is proven, and the directory may not be ours to remove (a shared
 * or symlinked location). So the old path is remembered, the new environment is
 * built and verified, and only then is the user ASKED, with the path and its
 * size on screen and "Keep" as the default.
 */
public final class ApposeEnvLocation {

    private static final Logger logger = LoggerFactory.getLogger(ApposeEnvLocation.class);

    /**
     * Name shown in this extension's dialogs.
     * <p>
     * This file is copied between the Appose extensions, so the one thing that
     * must differ per repo is pulled out here. Every copy shipped naming QP-CAT
     * instead, because the strings were inline and nothing pointed at them.
     */
    private static final String TITLE = "QP-CAT";

    private ApposeEnvLocation() {}

    /**
     * Directory an environment named {@code envName} should live in.
     *
     * @param baseDirPreference the configured base, or null/blank for the default
     */
    public static Path resolve(String baseDirPreference, String envName) {
        if (baseDirPreference != null && !baseDirPreference.isBlank()) {
            return Path.of(baseDirPreference.strip(), envName);
        }
        return Path.of(System.getProperty("user.home"), ".local", "share", "appose", envName);
    }

    /** Folder, beside the environments, that holds pixi's download cache when a location is chosen. */
    public static final String PIXI_CACHE_FOLDER = "pixi-cache";

    /**
     * Where pixi should keep its download cache for the environment at {@code envDir}.
     *
     * @param envDir an environment directory, as {@link #resolve} returns it
     * @return {@code <base>/pixi-cache} when the environment is outside the default location, or
     *     null to leave pixi's own cache (in the home folder) for the default location
     */
    public static Path pixiCacheDir(Path envDir) {
        if (envDir == null) {
            return null;
        }
        Path base = envDir.toAbsolutePath().normalize().getParent();
        Path defaultBase = resolve(null, "x").toAbsolutePath().normalize().getParent();
        if (base == null || base.equals(defaultBase)) {
            return null;
        }
        return base.resolve(PIXI_CACHE_FOLDER);
    }

    /**
     * Environment variables that point pixi's download cache at {@link #pixiCacheDir}.
     *
     * @param envDir an environment directory
     * @return {@code PIXI_CACHE_DIR} and {@code RATTLER_CACHE_DIR}, or an empty map for the default location
     */
    public static Map<String, String> pixiCacheEnv(Path envDir) {
        Path cache = pixiCacheDir(envDir);
        if (cache == null) {
            return Map.of();
        }
        return Map.of("PIXI_CACHE_DIR", cache.toString(), "RATTLER_CACHE_DIR", cache.toString());
    }

    /**
     * A row showing the folder environments are built in, with Change... and Use default. Call on the
     * FX thread.
     *
     * @param owner window that owns the folder chooser
     * @param getBase reads the location preference (blank = default)
     * @param setBase writes the location preference (blank = default)
     * @param onChange runs after the location changes; may be null
     * @return the row
     */
    public static Node locationRow(
            Window owner, Supplier<String> getBase, Consumer<String> setBase, Runnable onChange) {
        Label path = new Label();
        path.setWrapText(true);
        path.setStyle("-fx-font-family: monospace;");
        Runnable refresh = () -> {
            String base = getBase.get();
            path.setText(resolve(base, "x").getParent().toString());
            path.setTooltip(new Tooltip(
                    base == null || base.isBlank()
                            ? "The default location, in your home folder."
                            : "Chosen location. pixi's download cache goes beside it, in " + PIXI_CACHE_FOLDER + "."));
        };
        refresh.run();
        Button change = new Button("Change...");
        change.setTooltip(new Tooltip("Choose the folder to build in, e.g. a larger or shared disk."));
        change.setOnAction(e -> {
            DirectoryChooser chooser = new DirectoryChooser();
            chooser.setTitle(TITLE + " - Python environment location");
            String current = getBase.get();
            File start = current != null && !current.isBlank() ? new File(current.strip()) : null;
            if (start != null && start.isDirectory()) {
                chooser.setInitialDirectory(start);
            }
            File chosen = chooser.showDialog(owner);
            if (chosen != null) {
                setBase.accept(chosen.getAbsolutePath());
                logger.info("{} Python environment location set to {}", TITLE, chosen.getAbsolutePath());
                refresh.run();
                if (onChange != null) {
                    onChange.run();
                }
            }
        });
        Button useDefault = new Button("Use default");
        useDefault.setTooltip(new Tooltip("Build in the default location, in your home folder."));
        useDefault.setOnAction(e -> {
            setBase.accept("");
            refresh.run();
            if (onChange != null) {
                onChange.run();
            }
        });
        HBox buttons = new HBox(6, change, useDefault);
        buttons.setAlignment(Pos.CENTER_LEFT);
        return new VBox(4, path, buttons);
    }

    /**
     * Asks before a first build started from outside the setup window, showing where the
     * environment will go and letting the user change it. Call on the FX thread.
     *
     * @param owner owning window
     * @param getBase reads the location preference
     * @param setBase writes the location preference
     * @param sizeText what the build downloads, e.g. "about 700 MB"
     * @param buildLabel text of the button that builds, e.g. "Set up and run"
     * @return true to build now
     */
    public static boolean confirmFirstBuild(
            Window owner, Supplier<String> getBase, Consumer<String> setBase, String sizeText, String buildLabel) {
        Label intro = new Label(TITLE + " needs its Python environment, which is not set up yet. Setting it up "
                + "downloads " + sizeText + " (several minutes, once) into a folder inside:");
        intro.setWrapText(true);
        Label shared = new Label("On a shared or managed computer, choose a folder with space that is not "
                + "cleared, such as a data disk.");
        shared.setWrapText(true);
        VBox content = new VBox(8, intro, locationRow(owner, getBase, setBase, null), shared);
        content.setPadding(new Insets(4, 0, 0, 0));
        content.setPrefWidth(520);
        ButtonType build = new ButtonType(buildLabel, ButtonBar.ButtonData.OK_DONE);
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION, "", build, ButtonType.CANCEL);
        alert.initOwner(owner);
        alert.initModality(Modality.WINDOW_MODAL);
        alert.setTitle(TITLE + " - Python environment setup");
        alert.setHeaderText(null);
        alert.getDialogPane().setContent(content);
        return alert.showAndWait().map(b -> b == build).orElse(false);
    }

    /** Is an environment actually built at this path (as opposed to an empty dir)? */
    public static boolean isBuilt(Path envDir) {
        return envDir != null && Files.isDirectory(envDir.resolve(".pixi"));
    }

    /**
     * Ask whether to delete a superseded environment directory.
     *
     * <p>Call ONLY after the replacement is built and verified. Returns false --
     * keeping the old environment -- for every uncertain case: not built, same
     * path, user declined, no FX thread. Deleting on uncertainty is the one
     * outcome that cannot be undone.
     *
     * @return true if the directory was deleted
     */
    public static boolean promptCleanup(Path oldDir, Path newDir) {
        if (oldDir == null || !isBuilt(oldDir)) {
            return false;
        }
        try {
            if (newDir != null && Files.isSameFile(oldDir, newDir)) {
                return false; // nothing was superseded
            }
        } catch (IOException e) {
            // Cannot prove they differ -> do not delete.
            logger.warn("Could not compare env locations, keeping the old one: {}", e.getMessage());
            return false;
        }
        long bytes = sizeOf(oldDir);
        String size = bytes > 0 ? String.format("%.1f GB", bytes / 1e9) : "unknown size";
        boolean delete = Dialogs.showYesNoDialog(
                TITLE + " - remove the previous environment?",
                "A new Python environment has been built and verified at:\n\n"
                        + "    " + newDir + "\n\n"
                        + "The previous one is still on disk and is no longer used:\n\n"
                        + "    " + oldDir + "  (" + size + ")\n\n"
                        + "Delete it? Choosing No keeps it, which is safe -- it simply uses "
                        + "the space. Nothing else refers to it, and you can remove it by hand "
                        + "later.");
        if (!delete) {
            logger.info("Keeping the previous environment at {}", oldDir);
            return false;
        }
        return deleteRecursively(oldDir);
    }

    /**
     * After a VERIFIED build, offers to remove the environment this one replaced.
     *
     * <p>Records {@code current} as the last built location whatever the answer:
     * the question is asked once, and declining means keep. The prompt is shown
     * later on the FX thread and never blocks the caller; with no UI the old
     * directory is left alone.
     *
     * @param current      the environment that was just built and verified
     * @param lastBuilt    reads the extension's "last built location" preference
     * @param setLastBuilt writes that preference
     */
    public static void offerPreviousCleanup(Path current, Supplier<String> lastBuilt, Consumer<String> setLastBuilt) {
        offerPreviousCleanup(current, lastBuilt, setLastBuilt, javafx.application.Platform::runLater);
    }

    /**
     * {@link #offerPreviousCleanup(Path, Supplier, Consumer)} with the FX scheduler given.
     *
     * @param fxScheduler runs the prompt on the FX thread; throws
     *                    {@link IllegalStateException} when there is no UI
     */
    static void offerPreviousCleanup(
            Path current, Supplier<String> lastBuilt, Consumer<String> setLastBuilt, Consumer<Runnable> fxScheduler) {
        final String previous = lastBuilt.get();
        setLastBuilt.accept(current.toString());
        if (previous == null || previous.isBlank() || previous.equals(current.toString())) {
            return;
        }
        try {
            fxScheduler.accept(() -> {
                try {
                    promptCleanup(Path.of(previous), current);
                } catch (Exception e) {
                    logger.warn("Previous-environment cleanup prompt failed: {}", e.getMessage());
                }
            });
        } catch (IllegalStateException e) {
            logger.info("Previous environment at {} left in place (no UI available)", previous);
        }
    }

    /** Total size of a directory tree, or 0 if it cannot be measured. */
    public static long sizeOf(Path dir) {
        try (var walk = Files.walk(dir)) {
            return walk.filter(Files::isRegularFile)
                    .mapToLong(p -> {
                        try {
                            return Files.size(p);
                        } catch (IOException e) {
                            return 0L;
                        }
                    })
                    .sum();
        } catch (IOException e) {
            return 0L;
        }
    }

    /**
     * Delete a directory tree, deepest-first.
     *
     * <p>Reports what it could not remove rather than failing silently: a
     * half-deleted environment that still looks present is worse than one left
     * alone, because the next launch may try to use it.
     */
    private static boolean deleteRecursively(Path dir) {
        try (var walk = Files.walk(dir)) {
            long failed = walk.sorted(Comparator.reverseOrder())
                    .filter(p -> {
                        try {
                            Files.delete(p);
                            return false;
                        } catch (IOException e) {
                            return true;
                        }
                    })
                    .count();
            if (failed > 0) {
                logger.warn(
                        "Removed the previous environment at {} except {} item(s) "
                                + "-- delete the folder by hand if it is still there",
                        dir,
                        failed);
                Dialogs.showWarningNotification(
                        TITLE,
                        "Could not fully remove the previous environment; " + failed + " item(s) remain at " + dir);
                return false;
            }
            logger.info("Removed the previous environment at {}", dir);
            return true;
        } catch (IOException e) {
            logger.warn("Could not remove the previous environment at {}: {}", dir, e.getMessage());
            return false;
        }
    }
}
