package dev.xavier.packdeck;

import net.minecraft.client.resources.ResourcePackRepository;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Constructor;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public final class OverlayPacks {

    private static final String[] COLOR_NAMES = {"Red", "Cyan", "Lime", "Violet", "Gold"};
    private static final int[] STRING_COLORS = {
            0xFFFF3B30, // Red
            0xFF22D3EE, // Cyan
            0xFF4ADE80, // Lime
            0xFFA78BFA, // Violet
            0xFFFACC15  // Gold
    };

    private static final String[] STAINED_COLORS = {
            "white", "orange", "magenta", "light_blue",
            "yellow", "lime", "pink", "gray",
            "silver", "cyan", "purple", "blue",
            "brown", "green", "red", "black"
    };

    private static final int[] STAINED_RGB = {
            0xFFFFFF, 0xD87F33, 0xB24CD8, 0x6699D8,
            0xE5E533, 0x7FCC19, 0xF27FA5, 0x4C4C4C,
            0x999999, 0x4C7F99, 0x7F3FB2, 0x334CB2,
            0x664C33, 0x667F33, 0x993333, 0x191919
    };

    private static File overlayDir;
    private static int cachedStringColor = -1;
    private static ResourcePackRepository.Entry cachedGlassEntry;
    private static ResourcePackRepository.Entry cachedStringEntry;
    private static Constructor<ResourcePackRepository.Entry> entryCtor;

    private OverlayPacks() {}

    public static void init(File configDir) {
        overlayDir = new File(configDir, "overlays");
        if (!overlayDir.exists()) overlayDir.mkdirs();
    }

    public static String stringColorName(int index) {
        return COLOR_NAMES[clampColor(index)];
    }

    public static int stringColorCount() {
        return COLOR_NAMES.length;
    }

    private static int clampColor(int index) {
        if (index < 0) return 0;
        if (index >= STRING_COLORS.length) return STRING_COLORS.length - 1;
        return index;
    }

    public static File clearGlassFile() {
        if (overlayDir == null) return null;
        return new File(overlayDir, "packdeck_clear_glass.zip");
    }

    public static File coloredStringFile() {
        if (overlayDir == null) return null;
        return new File(overlayDir, "packdeck_colored_string.zip");
    }

    public static void appendActiveOverlays(ResourcePackRepository repo, List<ResourcePackRepository.Entry> enabled) {
        PackDeckConfig cfg = PackDeckConfig.get();
        if (overlayDir == null) return;

        if (cfg.clearGlass) {
            File glassZip = clearGlassFile();
            if (glassZip != null && !glassZip.isFile()) {
                generateClearGlassZip(glassZip);
            }
            if (glassZip != null && glassZip.isFile()) {
                if (cachedGlassEntry == null) {
                    cachedGlassEntry = createEntry(repo, glassZip);
                }
                if (cachedGlassEntry != null && !enabled.contains(cachedGlassEntry)) {
                    enabled.add(cachedGlassEntry);
                }
            }
        }

        if (cfg.coloredString) {
            int colorIdx = clampColor(cfg.coloredStringColor);
            File stringZip = coloredStringFile();
            if (stringZip != null && (!stringZip.isFile() || cachedStringColor != colorIdx)) {
                if (cachedStringEntry != null) {
                    try { cachedStringEntry.closeResourcePack(); } catch (Throwable ignored) {}
                    cachedStringEntry = null;
                }
                generateColoredStringZip(stringZip, colorIdx);
                cachedStringColor = colorIdx;
            }
            if (stringZip != null && stringZip.isFile()) {
                if (cachedStringEntry == null) {
                    cachedStringEntry = createEntry(repo, stringZip);
                }
                if (cachedStringEntry != null && !enabled.contains(cachedStringEntry)) {
                    enabled.add(cachedStringEntry);
                }
            }
        }
    }

    private static ResourcePackRepository.Entry createEntry(ResourcePackRepository repo, File file) {
        try {
            if (entryCtor == null) {
                Constructor<ResourcePackRepository.Entry> c =
                        ResourcePackRepository.Entry.class.getDeclaredConstructor(ResourcePackRepository.class, File.class);
                c.setAccessible(true);
                entryCtor = c;
            }
            ResourcePackRepository.Entry e = entryCtor.newInstance(repo, file);
            e.updateResourcePack();
            return e;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static void generateClearGlassZip(File target) {
        try {
            File parent = target.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(target))) {
                putText(zos, "pack.mcmeta",
                        "{\"pack\":{\"pack_format\":1,\"description\":\"PackDeck Clear Glass Overlay\"}}");

                // Crystal clear normal glass: completely transparent center + subtle 1px crisp border
                putPng(zos, "assets/minecraft/textures/blocks/glass.png", makeClearGlass(0xCBE9FF, 110, true));
                putPng(zos, "assets/minecraft/textures/blocks/glass_pane_top.png", makePaneTop(0xCBE9FF, 130));

                for (int i = 0; i < STAINED_COLORS.length; i++) {
                    String name = STAINED_COLORS[i];
                    int rgb = STAINED_RGB[i];
                    putPng(zos, "assets/minecraft/textures/blocks/glass_" + name + ".png", makeClearGlass(rgb, 140, false));
                    putPng(zos, "assets/minecraft/textures/blocks/glass_pane_top_" + name + ".png", makePaneTop(rgb, 160));
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void generateColoredStringZip(File target, int colorIdx) {
        try {
            File parent = target.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            int argb = STRING_COLORS[clampColor(colorIdx)];
            try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(target))) {
                putText(zos, "pack.mcmeta",
                        "{\"pack\":{\"pack_format\":1,\"description\":\"PackDeck Colored String Overlay\"}}");

                // High-visibility tripwire / placed string texture (16x16)
                putPng(zos, "assets/minecraft/textures/blocks/trip_wire.png", makeTripwire(argb));
                // Vivid string item icon (16x16)
                putPng(zos, "assets/minecraft/textures/items/string.png", makeStringItem(argb));
            }
        } catch (Throwable ignored) {
        }
    }

    private static BufferedImage makeClearGlass(int rgb, int borderAlpha, boolean glint) {
        BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        int border = (borderAlpha << 24) | (rgb & 0xFFFFFF);
        int corner = (Math.min(255, borderAlpha + 55) << 24) | (rgb & 0xFFFFFF);
        int fill = (18 << 24) | (rgb & 0xFFFFFF); // whisper-light tint for readability
        for (int y = 0; y < 16; y++) {
            for (int x = 0; x < 16; x++) {
                boolean edge = (x == 0 || x == 15 || y == 0 || y == 15);
                if (edge) {
                    boolean isCorner = (x == 0 || x == 15) && (y == 0 || y == 15);
                    img.setRGB(x, y, isCorner ? corner : border);
                } else {
                    img.setRGB(x, y, fill);
                }
            }
        }
        if (glint) {
            int sheen = 0x44FFFFFF;
            img.setRGB(2, 2, sheen);
            img.setRGB(3, 2, sheen);
            img.setRGB(2, 3, sheen);
        }
        return img;
    }

    private static BufferedImage makePaneTop(int rgb, int alpha) {
        BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        int c = (alpha << 24) | (rgb & 0xFFFFFF);
        for (int y = 0; y < 16; y++) {
            img.setRGB(7, y, c);
            img.setRGB(8, y, c);
        }
        return img;
    }

    private static BufferedImage makeTripwire(int argb) {
        BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        int rgb = argb & 0xFFFFFF;
        int main = 0xFF000000 | rgb;
        int dark = 0xFF000000 | darken(rgb, 0.72f);
        int bright = 0xFF000000 | brighten(rgb, 1.25f);
        // Thick, crisp high-visibility horizontal wire band (rows 6-9) matching MC 1.8.9 trip_wire.png layout
        for (int x = 0; x < 16; x++) {
            img.setRGB(x, 6, dark);
            img.setRGB(x, 7, (x % 4 == 0) ? bright : main);
            img.setRGB(x, 8, (x % 4 == 2) ? bright : main);
            img.setRGB(x, 9, dark);
            // Also fill rows 0-1 / 14-15 lightly for compatibility with angled string UVs
            img.setRGB(x, 1, (x % 2 == 0) ? main : dark);
        }
        return img;
    }

    private static BufferedImage makeStringItem(int argb) {
        BufferedImage img = new BufferedImage(16, 16, BufferedImage.TYPE_INT_ARGB);
        int rgb = argb & 0xFFFFFF;
        int main = 0xFF000000 | rgb;
        int dark = 0xFF000000 | darken(rgb, 0.65f);
        int bright = 0xFF000000 | brighten(rgb, 1.30f);
        int[][] pts = {
                {11, 2}, {10, 3}, {9, 4}, {8, 4}, {7, 5}, {6, 5}, {5, 6}, {5, 7},
                {6, 8}, {7, 8}, {8, 7}, {9, 7}, {10, 8}, {10, 9}, {9, 10}, {8, 10},
                {7, 11}, {6, 11}, {5, 12}, {4, 13}, {3, 13}
        };
        for (int i = 0; i < pts.length; i++) {
            int x = pts[i][0], y = pts[i][1];
            img.setRGB(x, y, i % 3 == 0 ? bright : main);
            if (y + 1 < 16 && img.getRGB(x, y + 1) == 0) {
                img.setRGB(x, y + 1, dark);
            }
        }
        return img;
    }

    private static int darken(int rgb, float factor) {
        int r = Math.max(0, Math.min(255, (int) (((rgb >> 16) & 0xFF) * factor)));
        int g = Math.max(0, Math.min(255, (int) (((rgb >> 8) & 0xFF) * factor)));
        int b = Math.max(0, Math.min(255, (int) ((rgb & 0xFF) * factor)));
        return (r << 16) | (g << 8) | b;
    }

    private static int brighten(int rgb, float factor) {
        int r = Math.max(0, Math.min(255, (int) (((rgb >> 16) & 0xFF) * factor)));
        int g = Math.max(0, Math.min(255, (int) (((rgb >> 8) & 0xFF) * factor)));
        int b = Math.max(0, Math.min(255, (int) ((rgb & 0xFF) * factor)));
        return (r << 16) | (g << 8) | b;
    }

    private static void putText(ZipOutputStream zos, String path, String content) throws Exception {
        zos.putNextEntry(new ZipEntry(path));
        zos.write(content.getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
    }

    private static void putPng(ZipOutputStream zos, String path, BufferedImage img) throws Exception {
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        ImageIO.write(img, "PNG", baos);
        zos.putNextEntry(new ZipEntry(path));
        zos.write(baos.toByteArray());
        zos.closeEntry();
    }
}
