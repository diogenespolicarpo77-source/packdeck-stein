package dev.xavier.packdeck;

import java.util.Comparator;
import java.util.Locale;

public enum SortMode {
    NONE,
    A_Z,
    Z_A,
    RECENT,
    OLDEST;

    public String langKey() {
        return "packdeck.sort." + name().toLowerCase(Locale.ROOT);
    }

    public SortMode next() {
        SortMode[] vals = values();
        return vals[(ordinal() + 1) % vals.length];
    }

    public Comparator<PackEntry> comparator() {
        final Comparator<PackEntry> byName = new Comparator<PackEntry>() {
            @Override
            public int compare(PackEntry a, PackEntry b) {
                return String.CASE_INSENSITIVE_ORDER.compare(a.id, b.id);
            }
        };
        final Comparator<PackEntry> byDate = new Comparator<PackEntry>() {
            @Override
            public int compare(PackEntry a, PackEntry b) {
                return Long.compare(a.lastModified(), b.lastModified());
            }
        };
        switch (this) {
            case A_Z:
                return byName;
            case Z_A:
                return byName.reversed();
            case RECENT:
                return byDate.reversed();
            case OLDEST:
                return byDate;
            default:
                return null;
        }
    }
}
