package copper.loader.version;

/**
 * Mindustry game version parsed from {@code version.properties}.
 *
 * <p>Tracks the release channel ({@link Type}), major version number (e.g. {@code 7}, {@code 8}),
 * build number (release build such as {@code 146}, or bleeding-edge build such as {@code 27179}),
 * and optional release revision (e.g. {@code 1} in {@code 146.1}).</p>
 */
public class GameVersion extends Version {
    /** Game release type. */
    public enum Type {
        Release,
        BleedingEdge,
        CustomBuild
    }

    /** Release channel of the game build. */
    public Type type;
    /** Major version number (e.g. {@code 7} for v7, {@code 8} for v8). */
    public int major;
    /** Build number ({@code <= 4000} for releases, {@code > 4000} for bleeding-edge, {@code -1} for custom builds). */
    public int build;
    /** Release revision after the decimal point (e.g. {@code 1} in {@code 146.1}), or {@code 0}. */
    public int revision;

    public GameVersion(Type type, int major, int build, int revision) {
        this.type = type;
        this.major = major;
        this.build = build;
        this.revision = revision;
    }

    /**
     * Parses Mindustry's {@code version.properties} fields ({@code type}, {@code number}, {@code build}).
     */
    public GameVersion(String typeStr, String numberStr, String buildStr) {
        this.major = parseInt(numberStr, 0);
        this.build = -1;
        this.revision = 0;

        if ("official".equals(typeStr)) {
            this.type = Type.Release;
            parseBuild(buildStr);
        } else if ("bleeding-edge".equals(typeStr)) {
            this.type = Type.BleedingEdge;
            this.build = parseInt(buildStr, 0);
        } else {
            this.type = Type.CustomBuild;
            if (buildStr != null && !buildStr.trim().isEmpty())
                parseBuild(buildStr);
        }
    }

    private void parseBuild(String buildStr) {
        if (buildStr == null)
            return;
        String trimmed = buildStr.trim();
        if (trimmed.isEmpty())
            return;
        String[] parts = trimmed.split("\\.");
        this.build = parseInt(parts[0], -1);
        if (parts.length > 1)
            this.revision = parseInt(parts[1], 0);
    }

    private static int parseInt(String s, int fallback) {
        if (s == null)
            return fallback;
        try {
            return Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    @Override
    public boolean equals(Version other) {
        if (other instanceof GameVersion v)
            return type == v.type && major == v.major && build == v.build && revision == v.revision;
        return false;
    }

    @Override
    public String toString() {
        if (type == Type.Release)
            return revision > 0 ? "v" + major + " " + build + "." + revision : "v" + major + " " + build;
        if (type == Type.BleedingEdge)
            return "v" + major + " BE " + build;
        return "v" + major + " custom";
    }
}
