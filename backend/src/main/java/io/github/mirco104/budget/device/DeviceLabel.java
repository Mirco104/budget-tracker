package io.github.mirco104.budget.device;

import java.util.List;
import java.util.Map;

/**
 * A rough name for a device from its User-Agent, only to recognise it in the list (decision 102): browser and system,
 * no version and no IP.
 */
public final class DeviceLabel {

    static final String UNKNOWN = "Unbekanntes Gerät";

    // Order matters: Edge, Opera and Samsung also say Chrome, Chrome also says Safari
    private static final List<Map.Entry<String, String>> BROWSERS = List.of(
            Map.entry("Edg/", "Edge"),
            Map.entry("EdgiOS/", "Edge"),
            Map.entry("OPR/", "Opera"),
            Map.entry("SamsungBrowser/", "Samsung Internet"),
            Map.entry("Firefox/", "Firefox"),
            Map.entry("FxiOS/", "Firefox"),
            Map.entry("CriOS/", "Chrome"),
            Map.entry("Chrome/", "Chrome"),
            Map.entry("Safari/", "Safari"));

    // iPhone and iPad before Mac OS X, Android before Linux
    private static final List<Map.Entry<String, String>> SYSTEMS = List.of(
            Map.entry("iPhone", "iPhone"),
            Map.entry("iPad", "iPad"),
            Map.entry("Android", "Android"),
            Map.entry("Windows", "Windows"),
            Map.entry("Mac OS X", "macOS"),
            Map.entry("CrOS", "ChromeOS"),
            Map.entry("Linux", "Linux"));

    private DeviceLabel() {
    }

    public static String of(String userAgent) {
        if (userAgent == null || userAgent.isBlank()) {
            return UNKNOWN;
        }
        String browser = first(BROWSERS, userAgent);
        String system = first(SYSTEMS, userAgent);
        if (browser == null && system == null) {
            return UNKNOWN;
        }
        if (browser == null || system == null) {
            return browser != null ? browser : system;
        }
        return browser + " · " + system;
    }

    private static String first(List<Map.Entry<String, String>> markers, String userAgent) {
        return markers.stream().filter(marker -> userAgent.contains(marker.getKey()))
                .map(Map.Entry::getValue).findFirst().orElse(null);
    }
}
