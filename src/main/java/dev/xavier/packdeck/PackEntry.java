package dev.xavier.packdeck;

import net.minecraft.client.resources.I18n;
import net.minecraft.client.resources.ResourcePackRepository;

import java.io.File;
import java.util.Collections;
import java.util.List;

public final class PackEntry {

    public static final PackEntry UP = new PackEntry("..", null, false, false);

    public final String id;
    public final ResourcePackRepository.Entry pack;
    public final boolean module;
    public final boolean nested;
    public List<ResourcePackRepository.Entry> packs = Collections.emptyList();
    private File file;
    private long lastModified = -1L;

    public PackEntry(String id, ResourcePackRepository.Entry pack, boolean module, boolean nested) {
        this.id = id;
        this.pack = pack;
        this.module = module;
        this.nested = nested;
    }

    private static String stripSlash(String id) {
        return id.endsWith("/") ? id.substring(0, id.length() - 1) : id;
    }

    public static String parentOf(String id) {
        String p = stripSlash(id);
        int idx = p.lastIndexOf('/');
        return idx >= 0 ? p.substring(0, idx + 1) : "";
    }

    public String parent() {
        return parentOf(id);
    }

    public String name() {
        String p = stripSlash(id);
        int idx = p.lastIndexOf('/');
        return idx >= 0 ? p.substring(idx + 1) : p;
    }

    public boolean isFolder() {
        return pack == null;
    }

    public boolean isLocked() {
        return module || nested;
    }

    public boolean transferable() {
        return !nested && (pack != null || module);
    }

    public boolean incompatible() {
        if (pack != null) return FolderIndex.packFormat(pack) != 1;
        for (int i = 0; i < packs.size(); i++) {
            if (FolderIndex.packFormat(packs.get(i)) != 1) return true;
        }
        return false;
    }

    public String incompatibility() {
        boolean old = false;
        if (pack != null) {
            old = FolderIndex.packFormat(pack) < 1;
        } else {
            for (int i = 0; i < packs.size(); i++) {
                if (FolderIndex.packFormat(packs.get(i)) < 1) {
                    old = true;
                    break;
                }
            }
        }
        return old ? "old" : "new";
    }

    public String description() {
        if (pack != null) return pack.getTexturePackDescription();
        if (this == UP) return "";
        if (module) {
            return I18n.format("packdeck.folder.locked") + " (" + packs.size() + ")";
        }
        return I18n.format("packdeck.folder");
    }

    public File file() {
        if (file == null && this != UP) {
            file = FolderIndex.fileOf(id);
        }
        return file;
    }

    public long lastModified() {
        if (lastModified < 0L) {
            lastModified = FolderIndex.lastModified(id);
        }
        return lastModified;
    }

    @Override
    public boolean equals(Object obj) {
        if (!(obj instanceof PackEntry)) return false;
        return id.equals(((PackEntry) obj).id);
    }

    @Override
    public int hashCode() {
        return id.hashCode();
    }
}
