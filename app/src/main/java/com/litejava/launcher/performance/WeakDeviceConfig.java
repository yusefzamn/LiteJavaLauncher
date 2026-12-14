package com.litejava.launcher.performance;

import java.util.Properties;

public class WeakDeviceConfig {
    private final String profileName;
    private final int ramMb;
    private final String renderer;
    private final int renderDistance;
    private final int resolutionScalePercent;

    public WeakDeviceConfig(String profileName, int ramMb, String renderer,
                            int renderDistance, int resolutionScalePercent) {
        this.profileName = profileName;
        this.ramMb = Math.max(256, ramMb);
        this.renderer = renderer == null ? "auto" : renderer;
        this.renderDistance = Math.max(2, Math.min(16, renderDistance));
        this.resolutionScalePercent = Math.max(25, Math.min(100, resolutionScalePercent));
    }

    public static WeakDeviceConfig createDefaultWeakPreset(String profileName, int availableRamMb) {
        int allocation = Math.max(512, Math.min(1150, availableRamMb / 3));
        return new WeakDeviceConfig(profileName, allocation, "gl4es", 4, 65);
    }

    public static WeakDeviceConfig createBalancedPreset(int availableRamMb) {
        int allocation = Math.max(768, Math.min(2048, availableRamMb / 2));
        return new WeakDeviceConfig("Balanced", allocation, "gl4es", 6, 80);
    }

    public String getProfileName() { return profileName; }
    public int getRamMb() { return ramMb; }
    public String getRenderer() { return renderer; }
    public int getRenderDistance() { return renderDistance; }
    public int getResolutionScalePercent() { return resolutionScalePercent; }

    public String getSummary() {
        return "الملف: " + profileName + " | RAM: " + ramMb + "MB"
                + " | Renderer: " + renderer + " | الرؤية: " + renderDistance
                + " | الدقة: " + resolutionScalePercent + "%";
    }

    public Properties toProperties() {
        Properties p = new Properties();
        p.setProperty("profileName", profileName);
        p.setProperty("ramMb", String.valueOf(ramMb));
        p.setProperty("renderer", renderer);
        p.setProperty("renderDistance", String.valueOf(renderDistance));
        p.setProperty("resolutionScalePercent", String.valueOf(resolutionScalePercent));
        return p;
    }

    public static WeakDeviceConfig fromProperties(Properties p, int availableRamMb) {
        try {
            return new WeakDeviceConfig(
                    p.getProperty("profileName", "Weak"),
                    Integer.parseInt(p.getProperty("ramMb", "768")),
                    p.getProperty("renderer", "gl4es"),
                    Integer.parseInt(p.getProperty("renderDistance", "4")),
                    Integer.parseInt(p.getProperty("resolutionScalePercent", "65")));
        } catch (RuntimeException e) {
            return createDefaultWeakPreset("Weak", availableRamMb);
        }
    }
}
