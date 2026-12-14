package com.litejava.launcher.core;

import java.io.File;

public class PathManager {
    private final File rootDir;
    private final File profilesDir;
    private final File configDir;
    private final File logsDir;

    public PathManager(File baseStorageDir) {
        rootDir = new File(baseStorageDir, "LiteJavaLauncherData");
        profilesDir = new File(rootDir, "profiles");
        configDir = new File(rootDir, "config");
        logsDir = new File(rootDir, "logs");
    }

    public File getRootDir() { return rootDir; }
    public File getProfilesDir() { return profilesDir; }
    public File getConfigDir() { return configDir; }
    public File getLogsDir() { return logsDir; }
    public File getWeakProfileConfigFile() { return new File(configDir, "weak_device_config.properties"); }
    public File getLogFile() { return new File(logsDir, "launcher.log"); }

    public boolean ensureDirectoriesExist() {
        return createIfMissing(rootDir) && createIfMissing(profilesDir)
                && createIfMissing(configDir) && createIfMissing(logsDir);
    }

    private boolean createIfMissing(File dir) {
        return dir.isDirectory() || dir.mkdirs();
    }
}
