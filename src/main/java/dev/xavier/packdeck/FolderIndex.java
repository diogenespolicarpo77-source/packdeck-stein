package dev.xavier.packdeck;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.minecraft.client.resources.ResourcePackRepository;
import org.lwjgl.Sys;

import java.awt.Desktop;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class FolderIndex {

    public static final String META_FILENAME = "packdeck.folderpack.json";
    private static final String RELATIVE_PREFIX = "relative/";
    private static final int MAX_DEPTH = 4;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static final Map<File, Meta> METAS = new HashMap<File, Meta>();
    private static final Map<String, Long> MODIFIED_BY_ID = new HashMap<String, Long>();
    private static List<File> roots = Collections.emptyList();
    private static List<Path> rootPaths = Collections.emptyList();
    private static List<File> scannedDirs = Collections.emptyList();
    private static long scannedStamp = 0L;

    private FolderIndex() {}

    public static final class Meta {
        public final boolean locked;
        public final List<String> packIds;

        public Meta(boolean locked, List<String> packIds) {
            this.locked = locked;
            this.packIds = packIds;
        }
    }

    public static void scanRoots(File mainDir) {
        List<File> list = new ArrayList<File>();
        if (mainDir != null) list.add(mainDir);
        for (String extra : PackDeckConfig.get().additionalFolders) {
            File f = new File(extra);
            if (f.isDirectory()) list.add(f);
        }
        roots = list;
        List<Path> paths = new ArrayList<Path>();
        for (File f : list) {
            paths.add(f.toPath().toAbsolutePath().normalize());
        }
        rootPaths = paths;
        METAS.clear();
        MODIFIED_BY_ID.clear();

        List<File> dirs = new ArrayList<File>();
        for (File root : roots) {
            Set<Object> seen = new HashSet<Object>();
            collect(root.toPath().toAbsolutePath().normalize(), 0, seen, dirs);
        }
        scannedDirs = dirs;
        scannedStamp = computeStamp(dirs);
    }

    private static void collect(Path dir, int depth, Set<Object> ancestors, List<File> dirs) {
        dirs.add(dir.toFile());
        List<Path> children = new ArrayList<Path>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
            for (Path p : stream) children.add(p);
        } catch (Throwable ignored) {
            return;
        }
        for (Path child : children) {
            try {
                BasicFileAttributes attrs = Files.readAttributes(child, BasicFileAttributes.class);
                if (attrs.isDirectory()) {
                    Path mcmeta = child.resolve("pack.mcmeta");
                    if (Files.isRegularFile(mcmeta)) {
                        String id = idOf(child.toFile());
                        MODIFIED_BY_ID.put(id, Math.max(Files.getLastModifiedTime(mcmeta).toMillis(), attrs.lastModifiedTime().toMillis()));
                    } else if (depth < MAX_DEPTH) {
                        Object key = attrs.fileKey();
                        if (key == null || ancestors.add(key)) {
                            String folderId = idOf(child.toFile());
                            if (!folderId.endsWith("/")) folderId += "/";
                            MODIFIED_BY_ID.put(folderId, attrs.lastModifiedTime().toMillis());
                            collect(child, depth + 1, ancestors, dirs);
                        }
                    }
                } else if (attrs.isRegularFile() && child.getFileName().toString().toLowerCase().endsWith(".zip")) {
                    MODIFIED_BY_ID.put(idOf(child.toFile()), attrs.lastModifiedTime().toMillis());
                }
            } catch (Throwable ignored) {
            }
        }
    }

    public static List<File> discoverPackFiles(File mainDir) {
        scanRoots(mainDir);
        List<File> out = new ArrayList<File>();
        for (File root : roots) {
            collectPackFiles(root.toPath().toAbsolutePath().normalize(), 0, new HashSet<Object>(), out);
        }
        return out;
    }

    private static void collectPackFiles(Path dir, int depth, Set<Object> ancestors, List<File> out) {
        List<Path> children = new ArrayList<Path>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
            for (Path p : stream) children.add(p);
        } catch (Throwable ignored) {
            return;
        }
        Collections.sort(children);
        for (Path child : children) {
            try {
                BasicFileAttributes attrs = Files.readAttributes(child, BasicFileAttributes.class);
                if (attrs.isDirectory()) {
                    if (Files.isRegularFile(child.resolve("pack.mcmeta"))) {
                        out.add(child.toFile());
                    } else if (depth < MAX_DEPTH) {
                        Object key = attrs.fileKey();
                        if (key == null || ancestors.add(key)) {
                            collectPackFiles(child, depth + 1, ancestors, out);
                        }
                    }
                } else if (attrs.isRegularFile() && child.getFileName().toString().toLowerCase().endsWith(".zip")) {
                    out.add(child.toFile());
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private static long computeStamp(List<File> dirs) {
        long stamp = 17L;
        for (int i = 0; i < dirs.size(); i++) {
            File d = dirs.get(i);
            stamp = stamp * 31L + d.lastModified();
        }
        return stamp;
    }

    public static boolean hasChanged() {
        return computeStamp(scannedDirs) != scannedStamp;
    }

    public static String idOf(File file) {
        Path p = file.toPath().toAbsolutePath().normalize();
        for (int i = 0; i < rootPaths.size(); i++) {
            Path root = rootPaths.get(i);
            if (p.startsWith(root)) {
                return root.relativize(p).toString().replace('\\', '/');
            }
        }
        return file.getName();
    }

    public static File fileOf(String id) {
        if (id == null || id.isEmpty()) return null;
        String clean = id.endsWith("/") ? id.substring(0, id.length() - 1) : id;
        for (int i = 0; i < roots.size(); i++) {
            File f = new File(roots.get(i), clean);
            if (f.exists()) return f;
        }
        return null;
    }

    public static long lastModified(String id) {
        Long cached = MODIFIED_BY_ID.get(id);
        if (cached != null) return cached.longValue();
        File f = fileOf(id);
        return f != null ? f.lastModified() : 0L;
    }

    public static int packFormat(ResourcePackRepository.Entry entry) {
        if (entry == null) return 1;
        try {
            return entry.func_183027_f();
        } catch (Throwable ignored) {
            return 1;
        }
    }

    public static Meta meta(File folder) {
        Meta m = METAS.get(folder);
        if (m == null) {
            m = readMeta(folder);
            METAS.put(folder, m);
        }
        return m;
    }

    private static Meta readMeta(File folder) {
        File mf = new File(folder, META_FILENAME);
        if (mf.isFile()) {
            try (FileReader reader = new FileReader(mf)) {
                JsonObject json = GSON.fromJson(reader, JsonObject.class);
                if (json != null) {
                    boolean locked = !json.has("module") || json.get("module").getAsBoolean();
                    List<String> ids = new ArrayList<String>();
                    if (json.has("packIds") && json.get("packIds").isJsonArray()) {
                        JsonArray arr = json.getAsJsonArray("packIds");
                        for (int i = 0; i < arr.size(); i++) {
                            ids.add(arr.get(i).getAsString());
                        }
                    }
                    return new Meta(locked, ids);
                }
            } catch (Throwable ignored) {
            }
        }
        return new Meta(PackDeckConfig.get().foldersLockedByDefault, Collections.<String>emptyList());
    }

    private static void saveMeta(File folder, Meta meta) {
        METAS.put(folder, meta);
        JsonObject json = new JsonObject();
        json.addProperty("module", meta.locked);
        JsonArray arr = new JsonArray();
        for (int i = 0; i < meta.packIds.size(); i++) {
            arr.add(new JsonPrimitive(meta.packIds.get(i)));
        }
        json.add("packIds", arr);
        try (FileWriter writer = new FileWriter(new File(folder, META_FILENAME))) {
            GSON.toJson(json, writer);
        } catch (Throwable ignored) {
        }
    }

    public static void setFolderLocked(File folder, boolean locked) {
        if (folder == null) return;
        saveMeta(folder, new Meta(locked, meta(folder).packIds));
    }

    private static String stripSlash(String id) {
        return id.endsWith("/") ? id.substring(0, id.length() - 1) : id;
    }

    private static String normalize(String folderId, String savedId) {
        if (savedId.startsWith(RELATIVE_PREFIX)) {
            return stripSlash(folderId + savedId.substring(RELATIVE_PREFIX.length()));
        }
        String s = savedId.startsWith("file/") ? savedId.substring(5) : savedId;
        return stripSlash(s);
    }

    public static List<String> order(String folderId, Collection<String> children) {
        File folder = fileOf(folderId);
        final Map<String, Integer> saved = new HashMap<String, Integer>();
        if (folder != null) {
            List<String> ids = meta(folder).packIds;
            for (int i = 0; i < ids.size(); i++) {
                String norm = normalize(folderId, ids.get(i));
                if (!saved.containsKey(norm)) saved.put(norm, Integer.valueOf(saved.size()));
            }
        }
        List<String> sorted = new ArrayList<String>(children);
        Collections.sort(sorted, new Comparator<String>() {
            @Override
            public int compare(String a, String b) {
                Integer ia = saved.get(stripSlash(a));
                Integer ib = saved.get(stripSlash(b));
                int va = ia != null ? ia.intValue() : Integer.MAX_VALUE;
                int vb = ib != null ? ib.intValue() : Integer.MAX_VALUE;
                return Integer.compare(va, vb);
            }
        });
        return sorted;
    }

    public static void setOrder(String folderId, List<String> visible, Collection<String> children) {
        File folder = fileOf(folderId);
        if (folder == null) return;
        Meta meta = meta(folder);
        Set<String> visiblePaths = new HashSet<String>();
        Set<String> childPaths = new HashSet<String>();
        for (String id : visible) visiblePaths.add(stripSlash(id));
        for (String id : children) childPaths.add(stripSlash(id));

        List<String> packIds = new ArrayList<String>();
        for (String id : visible) {
            String stripped = stripSlash(id);
            if (stripped.startsWith(folderId)) {
                packIds.add(RELATIVE_PREFIX + stripped.substring(folderId.length()));
            }
        }
        int insertAt = 0;
        for (String id : meta.packIds) {
            String path = normalize(folderId, id);
            if (!visiblePaths.contains(path) && childPaths.contains(path)) {
                packIds.add(insertAt, id);
            }
            insertAt = Math.min(insertAt + 1, packIds.size());
        }
        if (!packIds.equals(meta.packIds)) {
            saveMeta(folder, new Meta(meta.locked, packIds));
        }
    }

    public static List<ResourcePackRepository.Entry> contents(String folderId, Collection<ResourcePackRepository.Entry> packs) {
        Map<String, List<ResourcePackRepository.Entry>> byChild = new LinkedHashMap<String, List<ResourcePackRepository.Entry>>();
        for (ResourcePackRepository.Entry pack : packs) {
            String id = pack.getResourcePackName();
            if (!id.startsWith(folderId)) continue;
            int slash = id.indexOf('/', folderId.length());
            String key = slash < 0 ? id : id.substring(0, slash + 1);
            List<ResourcePackRepository.Entry> bucket = byChild.get(key);
            if (bucket == null) {
                bucket = new ArrayList<ResourcePackRepository.Entry>();
                byChild.put(key, bucket);
            }
            bucket.add(pack);
        }
        List<ResourcePackRepository.Entry> out = new ArrayList<ResourcePackRepository.Entry>();
        for (String child : order(folderId, byChild.keySet())) {
            List<ResourcePackRepository.Entry> list = byChild.get(child);
            if (child.endsWith("/")) {
                out.addAll(contents(child, list));
            } else {
                out.addAll(list);
            }
        }
        return out;
    }

    public static void openInOs(File file) {
        if (file == null) return;
        try {
            if (Desktop.isDesktopSupported()) {
                Desktop.getDesktop().open(file);
                return;
            }
        } catch (Throwable ignored) {
        }
        try {
            Sys.openURL(file.toURI().toString());
        } catch (Throwable ignored) {
        }
    }
}
