package org.bsdevelopment.servermaster.config;

import lombok.Getter;
import lombok.Setter;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
public class AppSettings {
    private int appConfigVersion = -1;

    private int port = 25565;

    private long memory = 4;
    private Path serverPath;
    private Path javaPath;

    private boolean checkForUpdates = true;

    private boolean forceStopDefault = false;
    private boolean quickRestartDefault = false;
    private boolean flatWorldEnabled = false;

    private boolean developerMode = false;
    private boolean mavenDeployEnabled = false;
    private String mavenRepoUrl = "";
    private String mavenRepoId = "";
    private String mavenUsername = "";
    private String mavenPassword = "";
    private List<String> mavenDeployArtifacts = new ArrayList<>();

    private List<String> recentCommands = new ArrayList<>();

    public boolean isMavenDeployReady() {
        return developerMode
                && mavenDeployEnabled
                && mavenRepoUrl != null && !mavenRepoUrl.isBlank()
                && mavenRepoId != null && !mavenRepoId.isBlank();
    }

    public boolean isInitialized() {
        return appConfigVersion != -1;
    }
}
