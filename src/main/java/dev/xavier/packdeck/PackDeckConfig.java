package dev.xavier.packdeck;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class PackDeckConfig {

    public static final List<String> PREFERENCES = Arrays.asList(
            "original_screen",
            "options",
            "action_bar",
            "toggle_incompatible",
            "folder_pack"
    );

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static PackDeckConfig instance;
    private static File configFile;

    public boolean replaceOriginal = true;
    public boolean applyOnClose = true;
    public boolean devMode = false;
    public boolean hideIncompatible = false;
    public boolean hideIncompatibleWarnings = false;
    public boolean foldersLockedByDefault = false;
    public boolean rememberLastViewedProfile = false;
    public boolean clearGlass = false;
    public boolean coloredString = false;
    public int coloredStringColor = 0;
    public boolean transparentBackground = true;
    public boolean packPreviews = true;
    public boolean steinStyle = true;
    public SortMode sort = SortMode.NONE;
    public List<String> additionalFolders = new ArrayList<String>();
    public boolean actionBar = false;
    public Map<String, Boolean> preferences = new HashMap<String, Boolean>();
    public String activeProfile = null;
    public List<Profile> profiles = new ArrayList<Profile>();

    public static void init(File dir) {
        configFile = new File(dir, "config.json");
        instance = load();
    }

    public static PackDeckConfig get() {
        if (instance == null) {
            instance = new PackDeckConfig();
        }
        return instance;
    }

    private static PackDeckConfig load() {
        if (configFile != null && configFile.isFile()) {
            try (FileReader reader = new FileReader(configFile)) {
                PackDeckConfig cfg = GSON.fromJson(reader, PackDeckConfig.class);
                if (cfg != null) {
                    cfg.repair();
                    return cfg;
                }
            } catch (Throwable ignored) {
            }
        }
        PackDeckConfig fresh = new PackDeckConfig();
        fresh.repair();
        return fresh;
    }

    private void repair() {
        if (sort == null) sort = SortMode.NONE;
        if (coloredStringColor < 0 || coloredStringColor >= OverlayPacks.stringColorCount()) coloredStringColor = 0;
        if (additionalFolders == null) additionalFolders = new ArrayList<String>();
        if (preferences == null) preferences = new HashMap<String, Boolean>();
        if (profiles == null) profiles = new ArrayList<Profile>();
        List<Profile> clean = new ArrayList<Profile>();
        for (int i = 0; i < profiles.size(); i++) {
            Profile p = profiles.get(i);
            if (p != null && p.name != null) {
                if (p.packs == null) p.packs = new ArrayList<String>();
                if (p.overrides == null) p.overrides = new HashMap<String, PackOverride>();
                clean.add(p);
            }
        }
        profiles = clean;
    }

    public void save() {
        if (configFile == null) return;
        File parent = configFile.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        try (FileWriter writer = new FileWriter(configFile)) {
            GSON.toJson(this, writer);
        } catch (Throwable ignored) {
        }
    }

    public boolean pref(String widget) {
        Boolean val = preferences.get(widget);
        return val == null || val.booleanValue();
    }

    public Profile getProfile(String name) {
        if (name == null) return null;
        for (int i = 0; i < profiles.size(); i++) {
            Profile p = profiles.get(i);
            if (name.equals(p.name)) return p;
        }
        return null;
    }

    public Profile getActiveProfile() {
        return getProfile(activeProfile);
    }

    public Profile getDefaultProfile() {
        return getProfile(PackDeckMetaConfig.get().defaultProfile);
    }

    public PackOverride globalOverride(String id) {
        Profile def = getDefaultProfile();
        if (def != null && def != getActiveProfile()) {
            return def.overrides.get(id);
        }
        return null;
    }

    public boolean isHidden(String id) {
        PackOverride defOv = overrideOf(getDefaultProfile(), id);
        if (defOv != null && defOv.hidden) return true;
        PackOverride actOv = overrideOf(getActiveProfile(), id);
        return actOv != null && actOv.hidden;
    }

    public boolean isRequired(String id) {
        PackOverride defOv = overrideOf(getDefaultProfile(), id);
        if (defOv != null && defOv.required) return true;
        PackOverride actOv = overrideOf(getActiveProfile(), id);
        return actOv != null && actOv.required;
    }

    public Position position(String id) {
        PackOverride defOv = overrideOf(getDefaultProfile(), id);
        if (defOv != null && defOv.position != null) return defOv.position;
        PackOverride actOv = overrideOf(getActiveProfile(), id);
        return actOv != null ? actOv.position : null;
    }

    private static PackOverride overrideOf(Profile p, String id) {
        if (p == null || p.overrides == null) return null;
        return p.overrides.get(id);
    }

    public enum Position {
        TOP,
        BOTTOM
    }

    public static final class PackOverride {
        public boolean hidden;
        public boolean required;
        public Position position;

        public boolean isEmpty() {
            return !hidden && !required && position == null;
        }

        public PackOverride copy() {
            PackOverride c = new PackOverride();
            c.hidden = hidden;
            c.required = required;
            c.position = position;
            return c;
        }
    }

    public static final class Profile {
        public String name;
        public boolean locked;
        public List<String> packs = new ArrayList<String>();
        public Map<String, PackOverride> overrides = new HashMap<String, PackOverride>();

        public Profile() {}

        public Profile(String name, List<String> packs) {
            this.name = name;
            this.packs = new ArrayList<String>(packs);
        }

        public Profile copy() {
            Profile c = new Profile(name, packs);
            for (Map.Entry<String, PackOverride> e : overrides.entrySet()) {
                if (e.getValue() != null) {
                    c.overrides.put(e.getKey(), e.getValue().copy());
                }
            }
            return c;
        }
    }
}
