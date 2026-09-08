package org.bsdevelopment.servermaster.components;

import atlantafx.base.theme.Styles;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyStringProperty;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.bsdevelopment.servermaster.Constants;
import org.bsdevelopment.servermaster.LogViewer;
import org.bsdevelopment.servermaster.ServerMasterApp;
import org.bsdevelopment.servermaster.config.AppSettings;
import org.bsdevelopment.servermaster.config.SettingsService;
import org.bsdevelopment.servermaster.instance.WorldInstanceManager;
import org.bsdevelopment.servermaster.instance.server.ServerHandlerAPI;
import org.bsdevelopment.servermaster.instance.server.ServerLaunchConfig;
import org.bsdevelopment.servermaster.instance.server.gamerule.GameRuleFileApplier;
import org.bsdevelopment.servermaster.instance.server.thread.ServerOutputListener;
import org.bsdevelopment.servermaster.ui.dialog.ConfirmDialog;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

public final class ServerSelectionPane extends VBox {
    private final ComboBox<String> type;
    private final ComboBox<String> version;
    private final ComboBox<String> build;
    private final CheckBox flatWorld;
    private final Button start;

    private final ServerSelection selection;
    private final ServerOutputListener outputListener;
    private final Runnable onStart;

    private final BooleanProperty serverRunning;
    private final BooleanProperty versionEnabled = new SimpleBooleanProperty(false);
    private final BooleanProperty buildEnabled = new SimpleBooleanProperty(false);
    private final BooleanProperty startEnabled = new SimpleBooleanProperty(false);
    private final ReadOnlyStringWrapper summary = new ReadOnlyStringWrapper("No server selected");

    public ServerSelectionPane(ServerSelection selection, BooleanProperty serverRunning, ServerOutputListener outputListener, Runnable onStart) throws IOException {
        this.selection = Objects.requireNonNull(selection, "selection");
        this.serverRunning = Objects.requireNonNull(serverRunning, "serverRunning");
        this.outputListener = Objects.requireNonNull(outputListener, "outputListener");
        this.onStart = Objects.requireNonNull(onStart, "onStart");

        setSpacing(10);
        setAlignment(Pos.TOP_CENTER);

        type = combo("Server Type", ServerMasterApp.instanceCatalog.listServerTypes());
        version = blankCombo("Server Version");
        build = blankCombo("Server Build");
        build.setVisible(false);

        flatWorld = new CheckBox("Super Flat World");
        flatWorld.setSelected(SettingsService.get().isFlatWorldEnabled());
        flatWorld.setMaxWidth(Double.MAX_VALUE);

        start = new Button("START SERVER");
        start.getStyleClass().addAll(Styles.ACCENT, "hero-button");
        start.setMaxWidth(Double.MAX_VALUE);

        var locked = ServerMasterApp.applicationLockedProperty();
        type.disableProperty().bind(serverRunning.or(locked));
        version.disableProperty().bind(Bindings.or(serverRunning.or(locked), versionEnabled.not()));
        build.disableProperty().bind(Bindings.or(serverRunning.or(locked), buildEnabled.not()));
        start.disableProperty().bind(Bindings.or(serverRunning.or(locked), startEnabled.not()));
        flatWorld.disableProperty().bind(serverRunning.or(locked));

        flatWorld.selectedProperty().addListener((obs, o, selected) -> {
            SettingsService.get().setFlatWorldEnabled(selected);
            SettingsService.save();
        });

        // Refresh lists when the user OPENS the dropdown
        type.setOnShowing(e -> refreshTypes());
        version.setOnShowing(e -> refreshVersions());
        build.setOnShowing(e -> refreshBuilds());

        type.setOnAction(actionEvent -> {
            version.getItems().clear();
            build.getItems().clear();
            build.setVisible(false);
            buildEnabled.set(false);
            startEnabled.set(false);

            String selectedType = type.getValue();
            if (selectedType == null || selectedType.isBlank()) {
                versionEnabled.set(false);
                return;
            }

            versionEnabled.set(true);
            try {
                version.getItems().setAll(ServerMasterApp.instanceCatalog.listVersions(selectedType));
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        });

        version.setOnAction(actionEvent -> {
            build.getItems().clear();
            build.setVisible(false);
            buildEnabled.set(false);
            startEnabled.set(false);

            String selectedType = type.getValue();
            String selectedVersion = version.getValue();
            if (selectedType == null || selectedType.isBlank() || selectedVersion == null || selectedVersion.isBlank()) {
                return;
            }

            try {
                List<Integer> builds = ServerMasterApp.instanceCatalog.listBuilds(selectedType, selectedVersion);
                if (builds.isEmpty()) {
                    startEnabled.set(true);
                } else {
                    build.setVisible(true);
                    buildEnabled.set(true);
                    build.getItems().setAll(builds.stream().map(Object::toString).toList());
                }
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        });

        build.setOnAction(actionEvent -> {
            String b = build.getValue();
            startEnabled.set(b != null && !b.isBlank());
        });

        restoreSelectionFromModel();

        type.valueProperty().addListener((obs, o, v) -> {
            selection.setServerType(v == null ? "" : v);
            updateSummary();
        });
        version.valueProperty().addListener((obs, o, v) -> {
            selection.setServerVersion(v == null ? "" : v);
            updateSummary();
        });
        build.valueProperty().addListener((obs, o, v) -> {
            selection.setServerBuild(v == null ? "" : v);
            updateSummary();
        });

        var regenerate = new Button("Regenerate World");
        regenerate.getStyleClass().addAll(Styles.BUTTON_OUTLINED, Styles.DANGER);
        regenerate.setMaxWidth(Double.MAX_VALUE);
        regenerate.disableProperty().bind(Bindings.or(serverRunning.or(locked),
                Bindings.createBooleanBinding(() -> {
                    String t = type.getValue();
                    String v = version.getValue();
                    return t == null || t.isBlank() || v == null || v.isBlank();
                }, type.valueProperty(), version.valueProperty())));
        regenerate.setOnAction(actionEvent -> confirmRegenerate());

        getChildren().addAll(type, version, build, flatWorld, start, regenerate);
        VBox.setVgrow(start, Priority.NEVER);

        updateSummary();
        start.setOnAction(actionEvent -> startSelectedServer());
    }

    private void confirmRegenerate() {
        String selectedType = type.getValue();
        String selectedVersion = version.getValue();
        if (selectedType == null || selectedType.isBlank() || selectedVersion == null || selectedVersion.isBlank()) return;

        Stage owner = getScene() != null && getScene().getWindow() instanceof Stage s ? s : null;
        boolean flatSelected = flatWorld.isSelected();
        String worldLabel = selectedType + " " + selectedVersion + (flatSelected ? " (super flat)" : "");

        new ConfirmDialog(owner,
                "Regenerate World",
                "This permanently deletes the saved world for " + worldLabel
                        + ". A brand-new world is generated the next time you start it. This cannot be undone.",
                "DELETE & REGENERATE",
                () -> {
                    try {
                        WorldInstanceManager.regenerateWorld(Constants.WORKING_PATH, selectedType, selectedVersion, flatSelected);
                    } catch (IOException ex) {
                        LogViewer.system("Failed to regenerate world: " + ex.getMessage());
                    }
                }).show();
    }

    public ReadOnlyStringProperty summaryProperty() {
        return summary.getReadOnlyProperty();
    }

    public void startSelectedServer() {
        if (serverRunning.get()) return;

        String selectedType = type.getValue();
        String selectedVersion = version.getValue();
        String selectedBuild = build.isVisible() ? build.getValue() : "";

        if (selectedType == null || selectedType.isBlank()) return;
        if (selectedVersion == null || selectedVersion.isBlank()) return;
        if (build.isVisible() && (selectedBuild == null || selectedBuild.isBlank())) return;

        onStart.run();
        serverRunning.set(true);

        AppSettings settings = SettingsService.get();
        ServerLaunchConfig config = new ServerLaunchConfig(
                settings.getJavaPath(),
                settings.getMemory(),
                settings.getPort(),
                true,
                flatWorld.isSelected(),
                List.of()
        );

        Path gameruleFile = ServerMasterApp.resolveDataFile("gamerules.json");
        ServerOutputListener wrapped = GameRuleFileApplier.wrap(outputListener, gameruleFile);

        ServerHandlerAPI.startServer(
                selectedType,
                selectedVersion,
                selectedBuild == null ? "" : selectedBuild,
                config,
                wrapped,
                (server, statusCode) -> Platform.runLater(() -> serverRunning.set(false))
        );
    }

    private void refreshTypes() {
        if (type.isDisabled()) return;

        String keep = type.getValue();
        try {
            List<String> types = ServerMasterApp.instanceCatalog.listServerTypes();
            type.getItems().setAll(types);

            if (keep != null && !keep.isBlank() && types.contains(keep)) {
                type.setValue(keep);
            }
        } catch (IOException ignored) {
            // don't blow up UI on show
        }
    }

    private void refreshVersions() {
        if (version.isDisabled()) return;

        String selectedType = type.getValue();
        if (selectedType == null || selectedType.isBlank()) return;

        String keep = version.getValue();
        try {
            List<String> versions = ServerMasterApp.instanceCatalog.listVersions(selectedType);
            version.getItems().setAll(versions);

            if (keep != null && !keep.isBlank() && versions.contains(keep)) {
                version.setValue(keep);
            }
        } catch (IOException ignored) {
        }
    }

    private void refreshBuilds() {
        if (build.isDisabled()) return;

        String selectedType = type.getValue();
        String selectedVersion = version.getValue();
        if (selectedType == null || selectedType.isBlank()) return;
        if (selectedVersion == null || selectedVersion.isBlank()) return;

        String keep = build.getValue();
        try {
            List<Integer> builds = ServerMasterApp.instanceCatalog.listBuilds(selectedType, selectedVersion);

            if (builds.isEmpty()) {
                build.getItems().clear();
                build.setVisible(false);
                buildEnabled.set(false);
                startEnabled.set(true);
                return;
            }

            build.setVisible(true);
            buildEnabled.set(true);

            List<String> buildStrings = builds.stream().map(Object::toString).toList();
            build.getItems().setAll(buildStrings);

            if (keep != null && !keep.isBlank() && buildStrings.contains(keep)) {
                build.setValue(keep);
                startEnabled.set(true);
            } else {
                startEnabled.set(false);
            }
        } catch (IOException ignored) {
        }
    }

    private void restoreSelectionFromModel() throws IOException {
        if (!selection.getServerType().isBlank()) {
            type.setValue(selection.getServerType());
        }

        if (!selection.getServerVersion().isBlank()) {
            versionEnabled.set(true);
            version.getItems().setAll(ServerMasterApp.instanceCatalog.listVersions(type.getValue()));
            version.setValue(selection.getServerVersion());
        }

        if (!selection.getServerBuild().isBlank()) {
            List<Integer> builds = ServerMasterApp.instanceCatalog.listBuilds(type.getValue(), version.getValue());
            if (!builds.isEmpty()) {
                build.setVisible(true);
                buildEnabled.set(true);
                build.getItems().setAll(builds.stream().map(Object::toString).toList());
                build.setValue(selection.getServerBuild());
                startEnabled.set(true);
            }
        } else {
            if (!selection.getServerType().isBlank() && !selection.getServerVersion().isBlank()) {
                List<Integer> builds = ServerMasterApp.instanceCatalog.listBuilds(type.getValue(), version.getValue());
                if (builds.isEmpty()) {
                    startEnabled.set(true);
                }
            }
        }
    }

    private void updateSummary() {
        String selectedType = type.getValue();
        if (selectedType == null || selectedType.isBlank()) {
            summary.set("No server selected");
            return;
        }

        StringBuilder builder = new StringBuilder(selectedType);

        String selectedVersion = version.getValue();
        if (selectedVersion != null && !selectedVersion.isBlank()) {
            builder.append("  ·  ").append(selectedVersion);
        }

        String selectedBuild = build.isVisible() ? build.getValue() : null;
        if (selectedBuild != null && !selectedBuild.isBlank()) {
            builder.append("  ·  build ").append(selectedBuild);
        }

        summary.set(builder.toString());
    }

    private static ComboBox<String> combo(String prompt, List<String> items) {
        var cb = new ComboBox<String>();
        cb.getItems().addAll(items);
        cb.setPromptText(prompt);
        cb.setMaxWidth(Double.MAX_VALUE);
        return cb;
    }

    private static ComboBox<String> blankCombo(String prompt) {
        var cb = new ComboBox<String>();
        cb.setPromptText(prompt);
        cb.setMaxWidth(Double.MAX_VALUE);
        return cb;
    }
}
