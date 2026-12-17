package dev.xavier.packdeck;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.PatternSyntaxException;

public final class PackDeckMetaConfig {

    public static final String REGEX_PREFIX = "regex:";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static PackDeckMetaConfig instance;
    private static File metaFile;

    public Packs resourcepacks = new Packs();

    public static void init(File dir) {
        metaFile = new File(dir, "config.meta.json");
        instance = load();
    }

    public static Packs get() {
        if (instance == null) {
            instance = new PackDeckMetaConfig();
        }
        if (instance.resourcepacks == null) {
            instance.resourcepacks = new Packs();
        }
        return instance.resourcepacks;
    }

    private static PackDeckMetaConfig load() {
        if (metaFile != null && metaFile.isFile()) {
            try (FileReader reader = new FileReader(metaFile)) {
                PackDeckMetaConfig cfg = GSON.fromJson(reader, PackDeckMetaConfig.class);
                if (cfg != null) {
                    if (cfg.resourcepacks == null) cfg.resourcepacks = new Packs();
                    if (cfg.resourcepacks.aliases == null) cfg.resourcepacks.aliases = new LinkedHashMap<String, String>();
                    if (cfg.resourcepacks.loadDefaultCondition == null) {
                        cfg.resourcepacks.loadDefaultCondition = LoadDefaultCondition.NO_OPTIONS_FILE;
                    }
                    return cfg;
                }
            } catch (Throwable ignored) {
            }
        }
        PackDeckMetaConfig fresh = new PackDeckMetaConfig();
        fresh.resourcepacks.loadDefaultCondition = LoadDefaultCondition.NO_OPTIONS_OR_VERSION_FILE;
        return fresh;
    }

    public static void save() {
        if (metaFile == null) return;
        File parent = metaFile.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        try (FileWriter writer = new FileWriter(metaFile)) {
            GSON.toJson(instance != null ? instance : new PackDeckMetaConfig(), writer);
        } catch (Throwable ignored) {
        }
    }

    public enum LoadDefaultCondition {
        NO_OPTIONS_FILE,
        NO_OPTIONS_OR_VERSION_FILE
    }

    public static final class Packs {
        public Map<String, String> aliases = new LinkedHashMap<String, String>();
        public String defaultProfile = null;
        public LoadDefaultCondition loadDefaultCondition = LoadDefaultCondition.NO_OPTIONS_FILE;

        private static boolean matches(String pattern, String id) {
            if (pattern == null || !pattern.startsWith(REGEX_PREFIX)) return false;
            try {
                return id.matches(pattern.substring(REGEX_PREFIX.length()));
            } catch (PatternSyntaxException ignored) {
                return false;
            }
        }

        public String resolve(String id, Collection<String> ids) {
            if (id == null) return null;
            if (ids.contains(id)) return id;
            String target = aliases.get(id);
            if (target == null) {
                for (Map.Entry<String, String> entry : aliases.entrySet()) {
                    if (matches(entry.getKey(), id)) {
                        target = entry.getValue();
                        break;
                    }
                }
            }
            if (target == null) return null;
            for (String existing : ids) {
                if (existing.equals(target) || matches(target, existing)) {
                    return existing;
                }
            }
            return null;
        }

        public List<String> aliasesOf(String id) {
            List<String> out = new ArrayList<String>();
            for (Map.Entry<String, String> e : aliases.entrySet()) {
                if (id.equals(e.getValue())) out.add(e.getKey());
            }
            return out;
        }

        public void setAliases(String id, List<String> newAliases) {
            Iterator<Map.Entry<String, String>> it = aliases.entrySet().iterator();
            while (it.hasNext()) {
                if (id.equals(it.next().getValue())) it.remove();
            }
            for (String alias : newAliases) {
                if (alias != null && !alias.isEmpty()) {
                    aliases.put(alias, id);
                }
            }
        }
    }
}
