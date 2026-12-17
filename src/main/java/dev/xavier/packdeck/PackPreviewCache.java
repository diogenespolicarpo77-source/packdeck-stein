package dev.xavier.packdeck;

import dev.xavier.stein.loader.api.Render;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.IResource;
import net.minecraft.util.ResourceLocation;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.InputStream;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Asynchronous Pack Preview extractor matching the exact hover preview layout:
 * - Row 1 (8 sprites): stone, wool, oak planks, emerald ore, bucket, golden apple, ender pearl, bow.
 * - Row 2 (9 sprites): diamond sword, diamond pickaxe, iron helmet, flint & steel,
 *   full heart, half heart, empty heart (gui/icons.png), crit star, sharp star (particle/particles.png).
 * - Metadata: Res, Animations, Lightmap, Sounds.
 */
public final class PackPreviewCache {

    public static final int TOP_COUNT = 8;
    public static final int BOTTOM_COUNT = 9;
    public static final int SLOT_COUNT = TOP_COUNT + BOTTOM_COUNT;
    private static final int SPRITE_SIZE = 32;

    // Indices 0..11 are standalone PNGs; 12..14 are cropped from gui/icons.png; 15..16 from particle/particles.png
    private static final String[][] CANDIDATES = {
            // Top row (8)
            {"assets/minecraft/textures/blocks/stone.png"},
            {"assets/minecraft/textures/blocks/wool_colored_white.png", "assets/minecraft/textures/blocks/wool_colored_red.png"},
            {"assets/minecraft/textures/blocks/planks_oak.png"},
            {"assets/minecraft/textures/blocks/emerald_ore.png", "assets/minecraft/textures/blocks/diamond_ore.png"},
            {"assets/minecraft/textures/items/bucket_empty.png", "assets/minecraft/textures/items/bucket_water.png"},
            {"assets/minecraft/textures/items/apple_golden.png", "assets/minecraft/textures/items/apple.png"},
            {"assets/minecraft/textures/items/ender_pearl.png", "assets/minecraft/textures/items/snowball.png"},
            {"assets/minecraft/textures/items/bow_standby.png", "assets/minecraft/textures/items/arrow.png"},
            // Bottom row (9) - first 4 standalone items
            {"assets/minecraft/textures/items/diamond_sword.png", "assets/minecraft/textures/items/iron_sword.png"},
            {"assets/minecraft/textures/items/diamond_pickaxe.png", "assets/minecraft/textures/items/iron_pickaxe.png"},
            {"assets/minecraft/textures/items/iron_helmet.png", "assets/minecraft/textures/items/diamond_helmet.png"},
            {"assets/minecraft/textures/items/flint_and_steel.png", "assets/minecraft/textures/items/fishing_rod_uncast.png"}
    };

    private static final String ICONS_PATH = "assets/minecraft/textures/gui/icons.png";
    private static final String PARTICLES_PATH = "assets/minecraft/textures/particle/particles.png";

    public static final class PreviewData {
        public final int res;
        public final boolean animations;
        public final boolean lightmap;
        public final boolean sounds;
        final int[][] pixels;
        public final Render.Texture[] textures = new Render.Texture[SLOT_COUNT];
        public boolean uploaded;

        PreviewData(int res, boolean animations, boolean lightmap, boolean sounds, int[][] pixels) {
            this.res = res;
            this.animations = animations;
            this.lightmap = lightmap;
            this.sounds = sounds;
            this.pixels = pixels;
        }

        public void ensureUploaded() {
            if (this.uploaded) return;
            this.uploaded = true;
            for (int i = 0; i < SLOT_COUNT; i++) {
                int[] px = this.pixels[i];
                if (px != null) {
                    try {
                        Render.Texture tex = Render.texture(SPRITE_SIZE, SPRITE_SIZE, false);
                        tex.set(0, 0, SPRITE_SIZE, SPRITE_SIZE, px, 0);
                        this.textures[i] = tex;
                    } catch (Throwable ignored) {
                    }
                }
            }
        }
    }

    private static final Map<String, PreviewData> CACHE = new ConcurrentHashMap<String, PreviewData>();
    private static final Set<String> PENDING = ConcurrentHashMap.newKeySet();

    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "PackDeck-Previews");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            return t;
        }
    });

    private PackPreviewCache() {}

    public static void clear() {
        CACHE.clear();
        PENDING.clear();
    }

    public static PreviewData getOrQueue(final PackEntry entry) {
        if (entry == null || entry.pack == null || entry.id == null) return null;
        PreviewData data = CACHE.get(entry.id);
        if (data != null) {
            data.ensureUploaded();
            return data;
        }
        if (PENDING.add(entry.id)) {
            final String id = entry.id;
            final File file = entry.file();
            EXECUTOR.submit(new Runnable() {
                @Override
                public void run() {
                    try {
                        PreviewData built = extract(file);
                        if (built != null) CACHE.put(id, built);
                    } catch (Throwable ignored) {
                    } finally {
                        PENDING.remove(id);
                    }
                }
            });
        }
        return null;
    }

    private static PreviewData extract(File file) {
        if (file == null || !file.exists()) return null;
        int[][] px = new int[SLOT_COUNT][];
        int detectedRes = 16;
        boolean foundRes = false;
        boolean animations = false;
        boolean lightmap = false;
        boolean sounds = false;
        BufferedImage iconsSheet = null;
        BufferedImage particlesSheet = null;

        if (file.isDirectory()) {
            for (int slot = 0; slot < CANDIDATES.length; slot++) {
                for (String path : CANDIDATES[slot]) {
                    File f = new File(file, path);
                    if (f.isFile()) {
                        try {
                            BufferedImage img = ImageIO.read(f);
                            if (img != null) {
                                if (!foundRes && img.getWidth() > 0 && (slot == 8 || slot == 0)) {
                                    detectedRes = img.getWidth();
                                    foundRes = true;
                                }
                                px[slot] = scaleNearest(img);
                                break;
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }
            iconsSheet = readImageFile(new File(file, ICONS_PATH));
            particlesSheet = readImageFile(new File(file, PARTICLES_PATH));
            animations = hasMcmetaInDir(new File(file, "assets/minecraft/textures/blocks"))
                    || hasMcmetaInDir(new File(file, "assets/minecraft/textures/items"));
            lightmap = hasFilesInDir(new File(file, "assets/minecraft/mcpatcher/lightmap"))
                    || hasFilesInDir(new File(file, "assets/minecraft/optifine/lightmap"));
            sounds = hasFilesInDir(new File(file, "assets/minecraft/sounds"));
        } else if (file.getName().toLowerCase(Locale.ROOT).endsWith(".zip")) {
            ZipFile zip = null;
            try {
                zip = new ZipFile(file);
                Map<String, ZipEntry> index = new HashMap<String, ZipEntry>();
                Enumeration<? extends ZipEntry> entries = zip.entries();
                while (entries.hasMoreElements()) {
                    ZipEntry ze = entries.nextElement();
                    if (ze.isDirectory()) continue;
                    String name = ze.getName().replace('\\', '/');
                    index.put(name, ze);
                    if (!animations && name.endsWith(".mcmeta")
                            && (name.startsWith("assets/minecraft/textures/blocks/")
                            || name.startsWith("assets/minecraft/textures/items/"))) {
                        animations = true;
                    }
                    if (!lightmap && (name.startsWith("assets/minecraft/mcpatcher/lightmap/")
                            || name.startsWith("assets/minecraft/optifine/lightmap/"))) {
                        lightmap = true;
                    }
                    if (!sounds && name.startsWith("assets/minecraft/sounds/")
                            && name.toLowerCase(Locale.ROOT).endsWith(".ogg")) {
                        sounds = true;
                    }
                }

                for (int slot = 0; slot < CANDIDATES.length; slot++) {
                    for (String path : CANDIDATES[slot]) {
                        ZipEntry ze = index.get(path);
                        if (ze != null) {
                            BufferedImage img = readZipImage(zip, ze);
                            if (img != null) {
                                if (!foundRes && img.getWidth() > 0 && (slot == 8 || slot == 0)) {
                                    detectedRes = img.getWidth();
                                    foundRes = true;
                                }
                                px[slot] = scaleNearest(img);
                                break;
                            }
                        }
                    }
                }
                if (index.containsKey(ICONS_PATH)) {
                    iconsSheet = readZipImage(zip, index.get(ICONS_PATH));
                }
                if (index.containsKey(PARTICLES_PATH)) {
                    particlesSheet = readZipImage(zip, index.get(PARTICLES_PATH));
                }
            } catch (Throwable ignored) {
                return null;
            } finally {
                if (zip != null) {
                    try { zip.close(); } catch (Throwable ignored) {}
                }
            }
        }

        // Fall back to vanilla resource manager for missing standalone textures
        for (int slot = 0; slot < CANDIDATES.length; slot++) {
            if (px[slot] == null) {
                BufferedImage fallback = readVanillaTexture(CANDIDATES[slot][0]);
                if (fallback != null) {
                    px[slot] = scaleNearest(fallback);
                }
            }
        }

        // Hearts (indices 12=full, 13=half, 14=empty) from gui/icons.png
        if (iconsSheet == null) {
            iconsSheet = readVanillaTexture(ICONS_PATH);
        }
        if (iconsSheet != null && iconsSheet.getWidth() >= 64 && iconsSheet.getHeight() >= 16) {
            BufferedImage emptyHeart = cropNormalized(iconsSheet, 16, 0, 9, 9, 256);
            BufferedImage fullHeart = cropNormalized(iconsSheet, 52, 0, 9, 9, 256);
            BufferedImage halfHeart = cropNormalized(iconsSheet, 61, 0, 9, 9, 256);
            px[12] = compositeScaleNearest(emptyHeart, fullHeart);
            px[13] = compositeScaleNearest(emptyHeart, halfHeart);
            px[14] = scaleNearest(emptyHeart);
        }

        // Crit / Sharpness stars (indices 15=crit, 16=sharp) from particle/particles.png
        if (particlesSheet == null) {
            particlesSheet = readVanillaTexture(PARTICLES_PATH);
        }
        if (particlesSheet != null && particlesSheet.getWidth() >= 64 && particlesSheet.getHeight() >= 64) {
            BufferedImage crit = cropNormalized(particlesSheet, 16, 64, 8, 8, 128);
            BufferedImage sharp = cropNormalized(particlesSheet, 24, 64, 8, 8, 128);
            px[15] = scaleNearest(crit);
            px[16] = scaleNearest(sharp);
        }

        // Normalize resolution to standard power-of-2 pack tiers
        if (detectedRes <= 16) detectedRes = 16;
        else if (detectedRes <= 32) detectedRes = 32;
        else if (detectedRes <= 64) detectedRes = 64;
        else if (detectedRes <= 128) detectedRes = 128;
        else if (detectedRes <= 256) detectedRes = 256;
        else detectedRes = 512;

        return new PreviewData(detectedRes, animations, lightmap, sounds, px);
    }

    private static BufferedImage readImageFile(File f) {
        if (f == null || !f.isFile()) return null;
        try {
            return ImageIO.read(f);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static BufferedImage readZipImage(ZipFile zip, ZipEntry ze) {
        InputStream in = null;
        try {
            in = zip.getInputStream(ze);
            return ImageIO.read(in);
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (in != null) {
                try { in.close(); } catch (Throwable ignored) {}
            }
        }
    }

    private static BufferedImage readVanillaTexture(String assetPath) {
        try {
            // Convert "assets/minecraft/textures/..." -> ResourceLocation("minecraft", "textures/...")
            String rel = assetPath.startsWith("assets/minecraft/")
                    ? assetPath.substring("assets/minecraft/".length())
                    : assetPath;
            IResource res = Minecraft.getMinecraft().getResourceManager().getResource(new ResourceLocation("minecraft", rel));
            InputStream in = res.getInputStream();
            try {
                return ImageIO.read(in);
            } finally {
                in.close();
            }
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static BufferedImage cropNormalized(BufferedImage sheet, int x, int y, int w, int h, int base) {
        float scaleX = sheet.getWidth() / (float) base;
        float scaleY = sheet.getHeight() / (float) base;
        int sx = Math.max(0, Math.round(x * scaleX));
        int sy = Math.max(0, Math.round(y * scaleY));
        int sw = Math.max(1, Math.min(sheet.getWidth() - sx, Math.round(w * scaleX)));
        int sh = Math.max(1, Math.min(sheet.getHeight() - sy, Math.round(h * scaleY)));
        return sheet.getSubimage(sx, sy, sw, sh);
    }

    private static int[] compositeScaleNearest(BufferedImage bg, BufferedImage fg) {
        BufferedImage out = new BufferedImage(SPRITE_SIZE, SPRITE_SIZE, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        if (bg != null) g.drawImage(bg, 0, 0, SPRITE_SIZE, SPRITE_SIZE, null);
        if (fg != null) g.drawImage(fg, 0, 0, SPRITE_SIZE, SPRITE_SIZE, null);
        g.dispose();
        int[] pixels = new int[SPRITE_SIZE * SPRITE_SIZE];
        out.getRGB(0, 0, SPRITE_SIZE, SPRITE_SIZE, pixels, 0, SPRITE_SIZE);
        return pixels;
    }

    private static int[] scaleNearest(BufferedImage src) {
        if (src == null) return null;
        int w = src.getWidth();
        int h = src.getHeight();
        BufferedImage frame = (h > w && w > 0) ? src.getSubimage(0, 0, w, w) : src;
        BufferedImage out = new BufferedImage(SPRITE_SIZE, SPRITE_SIZE, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        g.drawImage(frame, 0, 0, SPRITE_SIZE, SPRITE_SIZE, null);
        g.dispose();
        int[] pixels = new int[SPRITE_SIZE * SPRITE_SIZE];
        out.getRGB(0, 0, SPRITE_SIZE, SPRITE_SIZE, pixels, 0, SPRITE_SIZE);
        return pixels;
    }

    private static boolean hasMcmetaInDir(File dir) {
        if (dir == null || !dir.isDirectory()) return false;
        File[] files = dir.listFiles();
        if (files == null) return false;
        for (File f : files) {
            if (f.isFile() && f.getName().endsWith(".mcmeta")) return true;
        }
        return false;
    }

    private static boolean hasFilesInDir(File dir) {
        if (dir == null || !dir.isDirectory()) return false;
        File[] files = dir.listFiles();
        return files != null && files.length > 0;
    }
}
