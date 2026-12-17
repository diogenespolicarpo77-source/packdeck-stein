package dev.xavier.packdeck;

import dev.xavier.stein.loader.api.Render;
import dev.xavier.stein.loader.api.Theme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiScreenResourcePacks;
import net.minecraft.client.gui.GuiYesNo;
import net.minecraft.client.gui.GuiYesNoCallback;
import net.minecraft.client.resources.I18n;
import net.minecraft.client.resources.ResourcePackRepository;
import org.apache.commons.io.FileUtils;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;
import org.lwjgl.opengl.Display;

import java.io.File;
import java.lang.reflect.Constructor;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

public final class PackDeckScreen extends GuiScreen {

    private static final String LOCK_ICON = icon("lock");
    private static final String EXIT_ICON = icon("exit");
    private static final String GEAR_ICON = icon("gear");
    private static final String INCOMPATIBLE_ICON = icon("incompatible");
    private static final String INCOMPATIBLE_HIDDEN_ICON = icon("incompatible_hidden");
    private static final String EYE_SLASH_ICON = icon("eye_slash");
    private static final String ARROW_UP_ICON = icon("arrow_up");
    private static final String ARROW_DOWN_ICON = icon("arrow_down");
    private static final String ALIAS_ICON = icon("alias");
    private static final String FILTER_ICON = icon("filter");
    private static final String HAMBURGER_ICON = icon("hamburger");
    private static final String FOLDER_ICON = icon("folder");

    private static final int RAIL_WIDTH = 36;
    private static final int HEADER_HEIGHT = 38;
    private static final int FOOTER_HEIGHT = 36;
    private static final int SIDEBAR_WIDTH = 128;
    private static final int TOGGLE_PANEL_H = 82;
    private static final int TOGGLE_ROW_H = 15;
    private static final String ALIAS_SEPARATOR = ";";
    private static final long DOUBLE_CLICK_MS = 300L;
    private static final int HISTORY_LIMIT = 100;

    private static final int PROFILE_BTN = 0;
    private static final int SORT_BTN = 1;
    private static final int ORIGINAL_BTN = 2;
    private static final int FOLDER_BTN = 3;
    private static final int APPLY_BTN = 4;
    private static final int DONE_BTN = 5;
    private static final int OPTIONS_BTN = 6;
    private static final int INCOMPATIBLE_BTN = 7;
    private static final int ACTIONBAR_BTN = 8;
    private static final int SIDEBAR_BTN = 9;
    private static final int TRANSFER_RIGHT_BTN = 10;
    private static final int TRANSFER_LEFT_BTN = 11;
    private static final int STYLE_BTN = 12;

    private static final String[] TOGGLE_LABELS = {
            "Clear Glass",
            "Show Incompatible Packs",
            "Colored String",
            "Transparent Background",
            "Pack Previews"
    };

    private static GuiScreen originalBypass;
    private static Constructor<ResourcePackRepository.Entry> entryConstructor;

    private static final class ScanResult {
        final Map<String, PackEntry> entries;
        final Map<String, PackEntry> owners;

        ScanResult(Map<String, PackEntry> entries, Map<String, PackEntry> owners) {
            this.entries = entries;
            this.owners = owners;
        }
    }

    private static final AtomicBoolean SCANNING = new AtomicBoolean(false);
    private static volatile ScanResult cachedScan = null;
    private static volatile ScanResult pendingScan = null;

    private final GuiScreen parent;
    private final PackDeckConfig config = PackDeckConfig.get();
    private final PackListView available = new PackListView(true);
    private final PackListView selected = new PackListView(false);
    private final Map<String, PackEntry> entries = new LinkedHashMap<String, PackEntry>();
    private final Map<String, PackEntry> owners = new HashMap<String, PackEntry>();
    private final Deque<Snapshot> undo = new ArrayDeque<Snapshot>();
    private final Deque<Snapshot> redo = new ArrayDeque<Snapshot>();

    private PackListView active = this.available;
    private boolean initialized;
    private boolean resizing;
    private boolean sidebar;
    private int center;
    private int ticks;
    private boolean changed;
    private ContextMenu menu;
    private String error;

    // Coordinates of the 5-toggle panel directly below the Selected list (exact video layout)
    private int toggleX, toggleY, toggleW;

    private PackListView dragSource;
    private PackListView scrolling;
    private boolean incompatibleConfirmed;
    private boolean dragging;
    private int pressX, pressY;
    private int collapseTo = -1;
    private PackEntry lastClicked;
    private long lastClickTime;

    public PackDeckScreen(GuiScreen parent) {
        this.parent = parent;
        if (!this.config.rememberLastViewedProfile) {
            this.config.activeProfile = null;
        }
        this.available.filter = entry -> isVisible(entry) && !(this.config.hideIncompatible && entry.incompatible());
        this.selected.filter = this::isVisible;
        this.available.badges = this::badges;
        this.selected.badges = this::badges;
        this.available.children = this::children;
        this.selected.children = this::children;
        this.available.arrows = entry -> Integer.valueOf(arrows(this.available, entry));
        this.selected.arrows = entry -> Integer.valueOf(arrows(this.selected, entry));
        this.available.folderButton = entry -> entry != PackEntry.UP && entry.isFolder() && this.config.pref("folder_pack");
        this.selected.folderButton = this.available.folderButton;
    }

    private static String icon(String name) {
        return "packdeck:textures/gui/icon/" + name + ".png";
    }

    public static boolean isBypassed(GuiScreen screen) {
        return screen != null && screen == originalBypass;
    }

    public static void clearBypass() {
        originalBypass = null;
    }

    public static void prewarmAsync() {
        if (!SCANNING.compareAndSet(false, true)) return;
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Minecraft mc = Minecraft.getMinecraft();
                    if (mc == null || mc.getResourcePackRepository() == null) return;
                    ScanResult result = scanRepository(mc.getResourcePackRepository(), false);
                    if (result != null) {
                        cachedScan = result;
                        pendingScan = result;
                        for (PackEntry e : result.entries.values()) {
                            if (e.pack != null) {
                                PackListView.predecodeIconAsync(e);
                                if (PackDeckConfig.get().packPreviews) {
                                    PackPreviewCache.getOrQueue(e);
                                }
                            }
                        }
                    }
                } catch (Throwable ignored) {
                } finally {
                    SCANNING.set(false);
                }
            }
        }, "PackDeck-Scanner");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    private static ScanResult scanRepository(ResourcePackRepository repo, boolean updateVanilla) {
        if (updateVanilla) {
            try {
                repo.updateRepositoryEntriesAll();
            } catch (Throwable ignored) {
            }
        }
        List<ResourcePackRepository.Entry> vanillaAll = new ArrayList<ResourcePackRepository.Entry>(repo.getRepositoryEntriesAll());
        Map<String, ResourcePackRepository.Entry> vanillaByName = new HashMap<String, ResourcePackRepository.Entry>();
        for (int i = 0; i < vanillaAll.size(); i++) {
            ResourcePackRepository.Entry e = vanillaAll.get(i);
            vanillaByName.put(e.getResourcePackName(), e);
        }

        List<File> discovered = FolderIndex.discoverPackFiles(repo.getDirResourcepacks());
        Map<String, ResourcePackRepository.Entry> byId = new LinkedHashMap<String, ResourcePackRepository.Entry>();

        for (int i = 0; i < discovered.size(); i++) {
            File file = discovered.get(i);
            String id = FolderIndex.idOf(file);
            ResourcePackRepository.Entry pack = null;
            if (!id.contains("/")) {
                pack = vanillaByName.get(file.getName());
            }
            if (pack == null) {
                pack = createEntryReflectively(repo, file);
            }
            if (pack != null) {
                byId.put(id, pack);
            }
        }

        for (int i = 0; i < vanillaAll.size(); i++) {
            ResourcePackRepository.Entry pack = vanillaAll.get(i);
            String name = pack.getResourcePackName();
            if (!byId.containsKey(name)) {
                byId.put(name, pack);
            }
        }

        Map<String, PackEntry> mapEntries = new LinkedHashMap<String, PackEntry>();
        Map<String, PackEntry> mapOwners = new HashMap<String, PackEntry>();

        for (Map.Entry<String, ResourcePackRepository.Entry> item : byId.entrySet()) {
            String id = item.getKey();
            ResourcePackRepository.Entry pack = item.getValue();
            PackEntry owner = null;
            for (int slash = id.indexOf('/'); slash >= 0; slash = id.indexOf('/', slash + 1)) {
                final boolean nested = owner != null;
                String folderId = id.substring(0, slash + 1);
                PackEntry folder = mapEntries.get(folderId);
                if (folder == null) {
                    File file = FolderIndex.fileOf(folderId);
                    boolean isMod = !nested && file != null && FolderIndex.meta(file).locked;
                    folder = new PackEntry(folderId, null, isMod, nested);
                    mapEntries.put(folderId, folder);
                }
                if (folder.module) owner = folder;
            }
            PackEntry entry = new PackEntry(id, pack, false, owner != null);
            mapEntries.put(id, entry);
            mapOwners.put(id, owner != null ? owner : entry);
            String baseName = pack.getResourcePackName();
            if (!mapOwners.containsKey(baseName)) {
                mapOwners.put(baseName, owner != null ? owner : entry);
            }
        }

        return new ScanResult(mapEntries, mapOwners);
    }

    private static ResourcePackRepository.Entry createEntryReflectively(ResourcePackRepository repo, File file) {
        try {
            if (entryConstructor == null) {
                Constructor<ResourcePackRepository.Entry> ctor =
                        ResourcePackRepository.Entry.class.getDeclaredConstructor(ResourcePackRepository.class, File.class);
                ctor.setAccessible(true);
                entryConstructor = ctor;
            }
            ResourcePackRepository.Entry entry = entryConstructor.newInstance(repo, file);
            entry.updateResourcePack();
            return entry;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private ResourcePackRepository repository() {
        return this.mc.getResourcePackRepository();
    }

    private PackListView other(PackListView list) {
        return list == this.available ? this.selected : this.available;
    }

    private PackDeckConfig.Profile profile() {
        return this.config.getActiveProfile();
    }

    private boolean isLocked() {
        PackDeckConfig.Profile p = this.profile();
        return p != null && p.locked;
    }

    private boolean isVisible(PackEntry entry) {
        return this.config.devMode || !this.config.isHidden(entry.id);
    }

    public void markChanged() {
        this.changed = true;
        if (!this.buttonList.isEmpty()) this.updateButtons();
    }

    private int arrows(PackListView list, PackEntry entry) {
        if (entry == PackEntry.UP) return 0;
        boolean movable = !this.isLocked() && entry.transferable();
        List<PackEntry> order = list.reorderable()
                ? list.rows()
                : (movable && list == this.selected ? list.packs : Collections.<PackEntry>emptyList());
        int idx = order.indexOf(entry);
        int mask = (idx > 0 ? PackListView.ARROW_UP : 0)
                | (idx >= 0 && idx < order.size() - 1 ? PackListView.ARROW_DOWN : 0);
        if (!movable) return mask;
        if (list == this.available) return mask | PackListView.ARROW_RIGHT;
        return mask | (this.config.isRequired(entry.id) ? 0 : PackListView.ARROW_LEFT);
    }

    private List<String> badges(PackEntry entry) {
        List<String> list = new ArrayList<String>();
        if (entry == PackEntry.UP) return list;
        PackDeckConfig.Position pos = this.config.position(entry.id);
        if (this.config.isHidden(entry.id)) list.add(EYE_SLASH_ICON);
        if (this.config.isRequired(entry.id)) list.add(LOCK_ICON);
        if (pos != null) list.add(pos == PackDeckConfig.Position.TOP ? ARROW_UP_ICON : ARROW_DOWN_ICON);
        if (this.config.devMode && PackDeckMetaConfig.get().aliases.containsValue(entry.id)) {
            list.add(ALIAS_ICON);
        }
        return list;
    }

    @Override
    public void initGui() {
        Keyboard.enableRepeatEvents(true);

        int contentStart = RAIL_WIDTH + (this.sidebar ? SIDEBAR_WIDTH : 0);
        int contentWidth = Math.max(240, this.width - contentStart);
        int padX = 16;
        int colGap = 14;
        int colWidth = Math.max(120, (contentWidth - padX * 2 - colGap) / 2);
        int left = contentStart + padX;
        int right = left + colWidth + colGap;
        this.center = left + colWidth + colGap / 2;

        boolean actionBarPref = this.config.pref("action_bar");
        boolean ribbon = actionBarPref && this.config.actionBar;
        int listTop = HEADER_HEIGHT + (ribbon ? 68 : 48);
        int availBottom = this.height - FOOTER_HEIGHT - 10;
        int selBottom = availBottom - TOGGLE_PANEL_H - 6;

        this.available.layout(left, listTop, colWidth, Math.max(80, availBottom - listTop));
        this.selected.layout(right, listTop, colWidth, Math.max(56, selBottom - listTop));

        // 5-toggle panel sits directly under Selected list (exact replica of the Lunar Client video)
        this.toggleX = right;
        this.toggleY = selBottom + 6;
        this.toggleW = colWidth;

        if (!this.resizing) {
            ScanResult snap = cachedScan;
            if (snap != null) {
                this.applyScanResult(snap);
            } else {
                prewarmAsync();
            }
        }

        int hiddenX = -1000;
        int rx = (RAIL_WIDTH - 24) / 2;
        int ry = 8;

        int styleW = 80;
        int sortW = Math.min(126, Math.max(80, colWidth * 3 / 5));
        int profileW = Math.min(126, Math.max(80, colWidth * 3 / 5));
        int sortX = this.width - 14 - sortW;
        int profileX = sortX - 6 - profileW;
        int styleX = profileX - 6 - styleW;

        int footerY = this.height - FOOTER_HEIGHT + 7;
        int doneW = 78;
        int applyW = 78;
        int folderW = 140;
        int doneX = this.width - 14 - doneW;
        int applyX = doneX - 6 - applyW;

        this.buttonList.clear();
        // 0: PROFILE_BTN
        this.buttonList.add(new DeckButton(PROFILE_BTN, profileX, 9, profileW, 20, ""));
        // 1: SORT_BTN
        this.buttonList.add(new DeckButton(SORT_BTN, sortX, 9, sortW, 20, ""));
        // 2: ORIGINAL_BTN (on rail)
        this.buttonList.add(new DeckButton(ORIGINAL_BTN, this.config.pref("original_screen") ? rx : hiddenX, ry + 28 * 4, 24, 24, "").flat(true));
        // 3: FOLDER_BTN (footer left)
        this.buttonList.add(new DeckButton(FOLDER_BTN, left, footerY, Math.min(folderW, colWidth), 21, I18n.format("resourcePack.openFolder")));
        // 4: APPLY_BTN (footer right)
        this.buttonList.add(new DeckButton(APPLY_BTN, applyX, footerY, applyW, 21, "Apply"));
        // 5: DONE_BTN (footer right)
        this.buttonList.add(new DeckButton(DONE_BTN, doneX, footerY, doneW, 21, I18n.format("gui.done")));
        // 6: OPTIONS_BTN (on rail)
        this.buttonList.add(new DeckButton(OPTIONS_BTN, this.config.pref("options") ? rx : hiddenX, ry + 28 * 3, 24, 24, "").flat(true));
        // 7: INCOMPATIBLE_BTN (on rail)
        this.buttonList.add(new DeckButton(INCOMPATIBLE_BTN, this.config.pref("toggle_incompatible") ? rx : hiddenX, ry + 28 * 2, 24, 24, "").flat(true));
        // 8: ACTIONBAR_BTN (on rail)
        this.buttonList.add(new DeckButton(ACTIONBAR_BTN, actionBarPref ? rx : hiddenX, ry + 28, 24, 24, "").flat(true));
        // 9: SIDEBAR_BTN (top of rail)
        this.buttonList.add(new DeckButton(SIDEBAR_BTN, rx, ry, 24, 24, "").flat(true));
        // 10: TRANSFER_RIGHT_BTN (ribbon)
        this.buttonList.add(new DeckButton(TRANSFER_RIGHT_BTN, ribbon ? this.center - 30 : hiddenX, HEADER_HEIGHT + 6, 26, 17, ">>"));
        // 11: TRANSFER_LEFT_BTN (ribbon)
        this.buttonList.add(new DeckButton(TRANSFER_LEFT_BTN, ribbon ? this.center + 4 : hiddenX, HEADER_HEIGHT + 6, 26, 17, "<<"));
        // 12: STYLE_BTN (header quick toggle: Stein Style / Minecraft Style)
        this.buttonList.add(new DeckButton(STYLE_BTN, styleX, 9, styleW, 20, ""));
        this.updateButtons();
    }

    private void relayout() {
        this.resizing = true;
        this.initGui();
        this.resizing = false;
    }

    private void toggleSidebar() {
        this.sidebar = !this.sidebar;
        this.relayout();
    }

    @Override
    public void onResize(Minecraft mcIn, int w, int h) {
        this.resizing = true;
        super.onResize(mcIn, w, h);
        this.resizing = false;
    }

    private DeckButton btn(int id) {
        return (DeckButton) this.buttonList.get(id);
    }

    private void updateButtons() {
        PackDeckConfig.Profile p = this.profile();
        btn(PROFILE_BTN).displayString = p != null ? p.name : I18n.format("packdeck.profile.none");
        btn(SORT_BTN).displayString = I18n.format("packdeck.sort") + ": " + I18n.format(this.config.sort.langKey());
        btn(STYLE_BTN).displayString = this.config.steinStyle ? "Style: Stein" : "Style: MC";

        DeckButton applyBtn = btn(APPLY_BTN);
        DeckButton doneBtn = btn(DONE_BTN);
        applyBtn.enabled = this.changed;
        applyBtn.accent(this.changed);
        doneBtn.accent(!this.changed);

        btn(TRANSFER_RIGHT_BTN).enabled = !this.isLocked();
        btn(TRANSFER_LEFT_BTN).enabled = !this.isLocked();
        btn(SIDEBAR_BTN).toggled(this.sidebar);
        btn(ACTIONBAR_BTN).toggled(this.config.actionBar);
        btn(INCOMPATIBLE_BTN).toggled(this.config.hideIncompatible);
        btn(STYLE_BTN).toggled(this.config.steinStyle);
    }

    private boolean getToggleState(int index) {
        switch (index) {
            case 0: return this.config.clearGlass;
            case 1: return !this.config.hideIncompatible; // Show Incompatible Packs
            case 2: return this.config.coloredString;
            case 3: return this.config.transparentBackground;
            case 4: return this.config.packPreviews;
            default: return false;
        }
    }

    private void flipToggle(int index) {
        switch (index) {
            case 0:
                this.config.clearGlass = !this.config.clearGlass;
                this.changed = true;
                break;
            case 1:
                this.config.hideIncompatible = !this.config.hideIncompatible;
                this.available.refresh();
                break;
            case 2:
                this.config.coloredString = !this.config.coloredString;
                this.changed = true;
                break;
            case 3:
                this.config.transparentBackground = !this.config.transparentBackground;
                break;
            case 4:
                this.config.packPreviews = !this.config.packPreviews;
                if (this.config.packPreviews) {
                    for (PackEntry e : this.entries.values()) {
                        if (e.pack != null) PackPreviewCache.getOrQueue(e);
                    }
                }
                break;
            default:
                break;
        }
        this.config.save();
        this.updateButtons();
    }

    private void reloadPacks(boolean async) {
        if (async) {
            prewarmAsync();
            return;
        }
        ScanResult result = scanRepository(this.repository(), true);
        cachedScan = result;
        this.applyScanResult(result);
    }

    private void applyScanResult(ScanResult result) {
        if (result == null) return;
        this.entries.clear();
        this.entries.putAll(result.entries);
        this.owners.clear();
        this.owners.putAll(result.owners);

        if (this.entries.get(this.available.folder) == null) this.available.folder = "";
        PackEntry selFolder = this.entries.get(this.selected.folder);
        if (selFolder == null || !selFolder.isLocked()) this.selected.folder = "";

        for (PackEntry e : this.entries.values()) {
            if (e.module) e.packs = this.contentsOf(e.id);
        }

        if (!this.initialized) {
            this.initialized = true;
            List<ResourcePackRepository.Entry> enabled = new ArrayList<ResourcePackRepository.Entry>(this.repository().getRepositoryEntries());
            Collections.reverse(enabled);
            for (int i = 0; i < enabled.size(); i++) {
                String name = enabled.get(i).getResourcePackName();
                if (name.startsWith("packdeck_")) continue;
                PackEntry entry = this.owners.get(name);
                if (entry != null && !this.selected.packs.contains(entry)) {
                    this.selected.packs.add(entry);
                }
            }
        }
        this.sync();
        if (this.enforce()) this.changed = true;
        this.available.refresh();
        this.selected.refresh();
        if (!this.buttonList.isEmpty()) this.updateButtons();
    }

    private List<ResourcePackRepository.Entry> contentsOf(String folderId) {
        Map<String, List<PackEntry>> byChild = new LinkedHashMap<String, List<PackEntry>>();
        for (PackEntry e : this.entries.values()) {
            if (!e.id.startsWith(folderId) || e.id.equals(folderId) || e.pack == null) continue;
            int slash = e.id.indexOf('/', folderId.length());
            String key = slash < 0 ? e.id : e.id.substring(0, slash + 1);
            List<PackEntry> bucket = byChild.get(key);
            if (bucket == null) {
                bucket = new ArrayList<PackEntry>();
                byChild.put(key, bucket);
            }
            bucket.add(e);
        }
        List<ResourcePackRepository.Entry> out = new ArrayList<ResourcePackRepository.Entry>();
        for (String child : FolderIndex.order(folderId, byChild.keySet())) {
            if (child.endsWith("/")) {
                out.addAll(contentsOf(child));
            } else {
                List<PackEntry> list = byChild.get(child);
                for (int i = 0; i < list.size(); i++) {
                    if (list.get(i).pack != null) out.add(list.get(i).pack);
                }
            }
        }
        return out;
    }

    private void sync() {
        for (int i = 0; i < this.selected.packs.size(); i++) {
            PackEntry e = this.selected.packs.get(i);
            PackEntry updated = this.entries.get(e.id);
            if (updated != null) this.selected.packs.set(i, updated);
        }
        for (int i = this.selected.packs.size() - 1; i >= 0; i--) {
            PackEntry e = this.selected.packs.get(i);
            if (!e.transferable() || !this.entries.containsKey(e.id)) {
                this.selected.packs.remove(i);
                this.changed = true;
            }
        }
        for (int i = 0; i < this.available.packs.size(); i++) {
            PackEntry e = this.available.packs.get(i);
            PackEntry updated = this.entries.get(e.id);
            if (updated != null) this.available.packs.set(i, updated);
        }
        Set<PackEntry> selectedSet = new HashSet<PackEntry>(this.selected.packs);
        for (int i = this.available.packs.size() - 1; i >= 0; i--) {
            PackEntry e = this.available.packs.get(i);
            if (e.nested || !this.entries.containsKey(e.id) || selectedSet.contains(e)) {
                this.available.packs.remove(i);
            }
        }
        Set<PackEntry> listed = new HashSet<PackEntry>(this.available.packs);
        for (PackEntry e : this.entries.values()) {
            if (!e.nested && !selectedSet.contains(e) && listed.add(e)) {
                this.available.packs.add(e);
            }
        }
    }

    private boolean enforce() {
        List<PackEntry> packs = this.selected.packs;
        List<PackEntry> before = new ArrayList<PackEntry>(packs);
        List<PackEntry> availCopy = new ArrayList<PackEntry>(this.available.packs);
        for (int i = 0; i < availCopy.size(); i++) {
            PackEntry e = availCopy.get(i);
            if (e.transferable() && this.config.isRequired(e.id)) {
                this.available.packs.remove(e);
                packs.add(e);
            }
        }
        List<PackEntry> top = new ArrayList<PackEntry>();
        List<PackEntry> bottom = new ArrayList<PackEntry>();
        for (int i = 0; i < packs.size(); i++) {
            PackEntry e = packs.get(i);
            PackDeckConfig.Position pos = this.config.position(e.id);
            if (pos == PackDeckConfig.Position.TOP) top.add(e);
            else if (pos == PackDeckConfig.Position.BOTTOM) bottom.add(e);
        }
        packs.removeAll(top);
        packs.removeAll(bottom);
        packs.addAll(0, top);
        packs.addAll(bottom);
        return !before.equals(packs);
    }

    @Override
    public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
        this.config.save();
    }

    private void close(boolean apply) {
        if (apply) this.apply();
        this.mc.displayGuiScreen(this.parent);
    }

    private List<ResourcePackRepository.Entry> enabledPacks() {
        List<ResourcePackRepository.Entry> enabled = new ArrayList<ResourcePackRepository.Entry>();
        for (int i = 0; i < this.selected.packs.size(); i++) {
            PackEntry e = this.selected.packs.get(i);
            if (e.pack != null) enabled.add(e.pack);
            else enabled.addAll(e.packs);
        }
        Collections.reverse(enabled);
        return enabled;
    }

    private void apply() {
        if (!this.changed) return;
        this.changed = false;

        ResourcePackRepository repo = this.repository();
        List<ResourcePackRepository.Entry> userEnabled = this.enabledPacks();
        List<ResourcePackRepository.Entry> activeWithOverlays = new ArrayList<ResourcePackRepository.Entry>(userEnabled);
        OverlayPacks.appendActiveOverlays(repo, activeWithOverlays);

        List<ResourcePackRepository.Entry> current = repo.getRepositoryEntries();
        for (int i = 0; i < current.size(); i++) {
            ResourcePackRepository.Entry old = current.get(i);
            if (!activeWithOverlays.contains(old)) old.closeResourcePack();
        }
        repo.setRepositories(activeWithOverlays);

        this.mc.gameSettings.resourcePacks.clear();
        this.mc.gameSettings.incompatibleResourcePacks.clear();
        for (int i = 0; i < userEnabled.size(); i++) {
            ResourcePackRepository.Entry e = userEnabled.get(i);
            this.mc.gameSettings.resourcePacks.add(e.getResourcePackName());
            if (FolderIndex.packFormat(e) != 1) {
                this.mc.gameSettings.incompatibleResourcePacks.add(e.getResourcePackName());
            }
        }
        this.mc.gameSettings.saveOptions();
        this.mc.refreshResources();
        this.updateButtons();
    }

    private static final class Snapshot {
        final List<PackEntry> available;
        final List<PackEntry> selected;

        Snapshot(List<PackEntry> available, List<PackEntry> selected) {
            this.available = new ArrayList<PackEntry>(available);
            this.selected = new ArrayList<PackEntry>(selected);
        }
    }

    private Snapshot snapshot() {
        return new Snapshot(this.available.packs, this.selected.packs);
    }

    private boolean beginChange() {
        if (this.isLocked()) return false;
        this.undo.push(this.snapshot());
        if (this.undo.size() > HISTORY_LIMIT) this.undo.removeLast();
        this.redo.clear();
        return true;
    }

    private void endChange() {
        this.enforce();
        this.available.refresh();
        this.selected.refresh();
        PackDeckConfig.Profile p = this.profile();
        if (p != null && !p.locked) {
            List<String> ids = new ArrayList<String>();
            for (int i = 0; i < this.selected.packs.size(); i++) {
                ids.add(this.selected.packs.get(i).id);
            }
            p.packs = ids;
        }
        this.changed = true;
        this.updateButtons();
    }

    private void overridesChanged() {
        if (this.enforce()) this.endChange();
        else {
            this.available.refresh();
            this.selected.refresh();
        }
    }

    private void clearHistory() {
        this.undo.clear();
        this.redo.clear();
    }

    private void restore(Deque<Snapshot> from, Deque<Snapshot> to) {
        if (from.isEmpty() || this.isLocked()) return;
        to.push(this.snapshot());
        this.setPacks(from.pop());
    }

    private void setPacks(Snapshot snap) {
        this.available.packs.clear();
        this.available.packs.addAll(snap.available);
        this.selected.packs.clear();
        this.selected.packs.addAll(snap.selected);
        this.sync();
        this.endChange();
    }

    private void transfer(final PackListView from, final PackListView to, final int index, final boolean follow) {
        List<PackEntry> sel = from.selected();
        List<PackEntry> moved = new ArrayList<PackEntry>();
        for (int i = 0; i < sel.size(); i++) {
            PackEntry e = sel.get(i);
            if (e.transferable() && (to != this.available || from == to || !this.config.isRequired(e.id))) {
                moved.add(e);
            }
        }
        if (moved.isEmpty() || (from == to && to == this.available) || this.isLocked()) return;

        PackEntry incompat = null;
        for (int i = 0; i < moved.size(); i++) {
            if (moved.get(i).incompatible()) {
                incompat = moved.get(i);
                break;
            }
        }
        if (incompat != null && from != to && to == this.selected
                && !this.incompatibleConfirmed && !this.config.hideIncompatibleWarnings) {
            final PackDeckScreen self = this;
            GuiYesNoCallback cb = new GuiYesNoCallback() {
                @Override
                public void confirmClicked(boolean result, int id) {
                    self.mc.displayGuiScreen(self);
                    self.incompatibleConfirmed = result;
                    if (result) self.transfer(from, to, index, follow);
                    self.incompatibleConfirmed = false;
                }
            };
            this.mc.displayGuiScreen(new GuiYesNo(
                    cb,
                    I18n.format("resourcePack.incompatible.confirm.title"),
                    I18n.format("resourcePack.incompatible.confirm." + incompat.incompatibility()),
                    0));
            return;
        }
        if (!this.beginChange()) return;

        int insert = index >= 0 ? index : (to == this.selected ? 0 : to.packs.size());
        if (from == to) {
            int subCount = 0;
            int limit = Math.min(insert, to.packs.size());
            for (int i = 0; i < limit; i++) {
                if (moved.contains(to.packs.get(i))) subCount++;
            }
            insert -= subCount;
        }
        from.packs.removeAll(moved);
        to.packs.addAll(Math.max(0, Math.min(insert, to.packs.size())), moved);
        this.endChange();

        if (follow) {
            this.active = to;
            from.selection.clear();
            to.selection.addAll(moved);
        } else {
            from.moveFocus(0, false);
        }
    }

    private void transferAll(PackListView list) {
        list.selection.clear();
        list.selectAll();
        this.transfer(list, this.other(list), -1, false);
    }

    private void resetEnabled() {
        if (!this.beginChange()) return;
        List<ResourcePackRepository.Entry> packs = new ArrayList<ResourcePackRepository.Entry>(this.repository().getRepositoryEntries());
        Collections.reverse(packs);
        List<PackEntry> enabled = new ArrayList<PackEntry>();
        for (int i = 0; i < packs.size(); i++) {
            String name = packs.get(i).getResourcePackName();
            if (name.startsWith("packdeck_")) continue;
            PackEntry e = this.owners.get(name);
            if (e != null && !enabled.contains(e)) enabled.add(e);
        }
        List<PackEntry> rest = new ArrayList<PackEntry>(this.available.packs);
        rest.addAll(this.selected.packs);
        rest.removeAll(enabled);
        this.setPacks(new Snapshot(rest, enabled));
    }

    private void shift(int direction) {
        List<PackEntry> moved = this.selected.selected();
        if (moved.isEmpty() || !this.beginChange()) return;
        shiftList(this.selected.packs, moved, direction);
        this.endChange();
    }

    private static void shiftList(List<PackEntry> list, List<PackEntry> moved, int direction) {
        if (direction > 0) {
            for (int i = moved.size() - 1; i >= 0; i--) {
                PackEntry e = moved.get(i);
                int idx = list.indexOf(e);
                int target = idx + direction;
                if (idx >= 0 && target >= 0 && target < list.size() && !moved.contains(list.get(target))) {
                    Collections.swap(list, idx, target);
                }
            }
        } else {
            for (int i = 0; i < moved.size(); i++) {
                PackEntry e = moved.get(i);
                int idx = list.indexOf(e);
                int target = idx + direction;
                if (idx >= 0 && target >= 0 && target < list.size() && !moved.contains(list.get(target))) {
                    Collections.swap(list, idx, target);
                }
            }
        }
    }

    private List<PackEntry> children(String folder) {
        List<String> ids = new ArrayList<String>();
        for (PackEntry e : this.entries.values()) {
            if (e.parent().equals(folder)) ids.add(e.id);
        }
        List<String> ordered = FolderIndex.order(folder, ids);
        List<PackEntry> out = new ArrayList<PackEntry>();
        for (int i = 0; i < ordered.size(); i++) {
            PackEntry e = this.entries.get(ordered.get(i));
            if (e != null) out.add(e);
        }
        return out;
    }

    private void openFolder(PackListView list, String folder) {
        list.folder = folder;
        list.selection.clear();
        list.refresh();
        this.active = list;
    }

    private boolean navigate(PackListView list, PackEntry entry) {
        if (entry == PackEntry.UP) {
            String parentFolder = PackEntry.parentOf(list.folder);
            PackEntry folderEntry = this.entries.get(parentFolder);
            String target = (list == this.selected && (folderEntry == null || !folderEntry.isLocked())) ? "" : parentFolder;
            this.openFolder(list, target);
            return true;
        } else if (entry != null && entry.isFolder() && !entry.transferable()) {
            this.openFolder(list, entry.id);
            return true;
        }
        return false;
    }

    private void reorder(PackListView list, List<PackEntry> rows) {
        List<ResourcePackRepository.Entry> enabledBefore = this.enabledPacks();
        PackEntry focused = list.focused();
        List<String> rowIds = new ArrayList<String>();
        for (int i = 0; i < rows.size(); i++) rowIds.add(rows.get(i).id);
        List<PackEntry> kids = this.children(list.folder);
        List<String> kidIds = new ArrayList<String>();
        for (int i = 0; i < kids.size(); i++) kidIds.add(kids.get(i).id);
        FolderIndex.setOrder(list.folder, rowIds, kidIds);
        this.reloadPacks(false);
        list.setFocus(list.view().indexOf(focused));
        if (!enabledBefore.equals(this.enabledPacks())) this.changed = true;
        this.updateButtons();
    }

    private void shiftInFolder(PackListView list, int direction) {
        List<PackEntry> rows = new ArrayList<PackEntry>(list.rows());
        List<PackEntry> moved = list.selected();
        if (moved.isEmpty()) return;
        shiftList(rows, moved, direction);
        this.reorder(list, rows);
    }

    private void dropInFolder(PackListView list, int mouseY) {
        List<PackEntry> rows = new ArrayList<PackEntry>(list.rows());
        List<PackEntry> moved = list.selected();
        List<PackEntry> view = list.view();
        int start = list.dropRow(mouseY);
        PackEntry next = null;
        for (int i = start; i < view.size(); i++) {
            PackEntry e = view.get(i);
            if (e != PackEntry.UP && !moved.contains(e)) {
                next = e;
                break;
            }
        }
        rows.removeAll(moved);
        int idx = next != null ? rows.indexOf(next) : rows.size();
        rows.addAll(Math.max(0, idx), moved);
        this.reorder(list, rows);
    }

    private void recall(String folder) {
        List<PackEntry> moved = new ArrayList<PackEntry>();
        for (int i = 0; i < this.selected.packs.size(); i++) {
            PackEntry e = this.selected.packs.get(i);
            if (e.id.startsWith(folder) && !this.config.isRequired(e.id)) moved.add(e);
        }
        if (moved.isEmpty() || !this.beginChange()) return;
        this.selected.packs.removeAll(moved);
        this.available.packs.addAll(moved);
        this.endChange();
    }

    private void setFolderLocked(PackEntry folder, boolean locked) {
        File file = folder.file();
        if (file == null) return;
        FolderIndex.setFolderLocked(file, locked);
        this.clearHistory();
        this.reloadPacks(false);
    }

    private PackEntry find(String id) {
        PackEntry e = this.entries.get(id);
        if (e == null || e.nested) {
            String resolved = PackDeckMetaConfig.get().resolve(id, this.owners.keySet());
            e = resolved != null ? this.owners.get(resolved) : null;
        }
        return (e != null && e.transferable()) ? e : null;
    }

    private void setProfile(PackDeckConfig.Profile p) {
        this.config.activeProfile = p != null ? p.name : null;
        this.clearHistory();
        if (p != null) {
            List<PackEntry> enabled = new ArrayList<PackEntry>();
            for (int i = 0; i < p.packs.size(); i++) {
                PackEntry e = this.find(p.packs.get(i));
                if (e != null && !enabled.contains(e)) enabled.add(e);
            }
            List<PackEntry> rest = new ArrayList<PackEntry>(this.available.packs);
            rest.addAll(this.selected.packs);
            rest.removeAll(enabled);
            boolean wasLocked = p.locked;
            p.locked = true;
            this.setPacks(new Snapshot(rest, enabled));
            p.locked = wasLocked;
        } else {
            this.overridesChanged();
        }
        this.updateButtons();
    }

    private String uniqueProfileName(String base) {
        String candidate = base;
        for (int i = 2; this.config.getProfile(candidate) != null; i++) {
            candidate = base + " (" + i + ")";
        }
        return candidate;
    }

    private void addProfile(PackDeckConfig.Profile p) {
        p.name = this.uniqueProfileName(p.name);
        this.config.profiles.add(p);
        this.setProfile(p);
    }

    private ContextMenu profileMenu(int x, int y, int width) {
        ContextMenu m = new ContextMenu(x, y, width);
        final PackDeckMetaConfig.Packs dev = PackDeckMetaConfig.get();
        final PackDeckConfig.Profile cur = this.profile();

        m.add((cur == null ? "\u25b8 " : "") + I18n.format("packdeck.profile.none"), () -> this.setProfile(null));
        for (int i = 0; i < this.config.profiles.size(); i++) {
            final PackDeckConfig.Profile p = this.config.profiles.get(i);
            String star = p.name.equals(dev.defaultProfile) ? " \u00a7d*" : "";
            m.add((p == cur ? "\u25b8 " : "") + p.name + star, () -> this.setProfile(p));
        }
        if (this.config.profiles.isEmpty()) {
            m.add(I18n.format("packdeck.profile.empty"), null);
        }
        m.add("+ " + I18n.format("packdeck.profile.new"), () -> {
            List<String> ids = new ArrayList<String>();
            for (int i = 0; i < this.selected.packs.size(); i++) ids.add(this.selected.packs.get(i).id);
            this.mc.displayGuiScreen(new TextInputScreen(
                    this,
                    I18n.format("packdeck.profile.new.info"),
                    I18n.format("packdeck.profile.unnamed"),
                    name -> this.addProfile(new PackDeckConfig.Profile(name, ids))));
        });
        if (cur != null) {
            final boolean isDef = cur.name.equals(dev.defaultProfile);
            m.add(I18n.format("packdeck.profile.edit"), () -> this.mc.displayGuiScreen(new TextInputScreen(
                    this,
                    I18n.format("packdeck.profile.edit"),
                    cur.name,
                    name -> {
                        if (!name.equals(cur.name)) {
                            cur.name = this.uniqueProfileName(name);
                            this.config.activeProfile = cur.name;
                            if (isDef) {
                                dev.defaultProfile = cur.name;
                                PackDeckMetaConfig.save();
                            }
                        }
                    })));
            m.add(I18n.format("packdeck.profile.copy"), () -> this.addProfile(cur.copy()));
            m.add(I18n.format(cur.locked ? "packdeck.profile.unlock" : "packdeck.profile.lock"), () -> cur.locked = !cur.locked);
            m.add(I18n.format("packdeck.profile.delete"), () -> {
                this.config.profiles.remove(cur);
                if (isDef) {
                    dev.defaultProfile = null;
                    PackDeckMetaConfig.save();
                }
                this.setProfile(null);
            });
            if (this.config.devMode) {
                m.add(I18n.format(isDef ? "packdeck.profile.default.unset" : "packdeck.profile.default.set"), () -> {
                    dev.defaultProfile = isDef ? null : cur.name;
                    PackDeckMetaConfig.save();
                    this.overridesChanged();
                });
            }
        }
        return m;
    }

    private void openPreferencesMenu(int x, int y) {
        ContextMenu m = new ContextMenu(x, y, 136);
        for (int i = 0; i < PackDeckConfig.PREFERENCES.size(); i++) {
            final String widget = PackDeckConfig.PREFERENCES.get(i);
            final boolean shown = this.config.pref(widget);
            m.add(I18n.format("packdeck.pref." + widget) + ": " + I18n.format(shown ? "options.on" : "options.off"), () -> {
                this.config.preferences.put(widget, Boolean.valueOf(!shown));
                this.relayout();
                this.openPreferencesMenu(x, y);
            });
        }
        m.add(I18n.format("packdeck.pref.reset"), () -> {
            this.config.preferences.clear();
            this.relayout();
        });
        this.menu = m;
    }

    private void promptRename(final PackEntry entry) {
        this.mc.displayGuiScreen(new TextInputScreen(
                this,
                I18n.format("packdeck.file.rename"),
                entry.name(),
                name -> this.rename(entry, name)));
    }

    private void confirmDelete(final List<PackEntry> packs) {
        final PackDeckScreen self = this;
        List<String> names = new ArrayList<String>();
        for (int i = 0; i < packs.size(); i++) names.add(packs.get(i).id);
        GuiYesNoCallback cb = new GuiYesNoCallback() {
            @Override
            public void confirmClicked(boolean result, int id) {
                if (result) self.delete(packs);
                self.mc.displayGuiScreen(self);
            }
        };
        this.mc.displayGuiScreen(new GuiYesNo(cb, I18n.format("packdeck.file.delete"), String.join(", ", names), 0));
    }

    private List<ResourcePackRepository.Entry> packsIn(PackEntry entry) {
        if (entry.pack != null) return Collections.singletonList(entry.pack);
        List<ResourcePackRepository.Entry> out = new ArrayList<ResourcePackRepository.Entry>();
        for (PackEntry e : this.entries.values()) {
            if (e.pack != null && e.id.startsWith(entry.id)) {
                out.add(e.pack);
            }
        }
        return out;
    }

    private void openPackMenu(final PackListView list, int mx, int my) {
        final List<PackEntry> packs = list.selected();
        ContextMenu m = new ContextMenu(mx, my, 128);
        boolean anyTransferable = false;
        for (int i = 0; i < packs.size(); i++) {
            if (packs.get(i).transferable()) {
                anyTransferable = true;
                break;
            }
        }
        if (anyTransferable) {
            m.add(I18n.format("packdeck.transfer"), () -> this.transfer(list, this.other(list), -1, false));
        }
        final File file = packs.size() == 1 ? packs.get(0).file() : null;
        if (file != null) {
            final PackEntry entry = packs.get(0);
            if (entry.isFolder()) {
                m.add(I18n.format("packdeck.folder.open"), () -> this.openFolder(list, entry.id));
                if (!entry.nested) {
                    m.add(I18n.format(entry.module ? "packdeck.folder.unlock" : "packdeck.folder.lock"),
                            () -> this.setFolderLocked(entry, !entry.module));
                }
            }
            m.add(I18n.format("packdeck.file.open"), () -> FolderIndex.openInOs(file));
            m.add(I18n.format("packdeck.file.rename"), () -> this.promptRename(entry));
            if (this.config.devMode) this.addDevItems(m, entry);
        }
        if (!packs.isEmpty()) {
            m.add(I18n.format("packdeck.file.delete"), () -> this.confirmDelete(packs));
        }
        final String opened = list.folder;
        if (list == this.available && !opened.isEmpty()) {
            boolean anyInSelected = false;
            for (int i = 0; i < this.selected.packs.size(); i++) {
                if (this.selected.packs.get(i).id.startsWith(opened)) {
                    anyInSelected = true;
                    break;
                }
            }
            if (anyInSelected) {
                m.add(I18n.format("packdeck.folder.recall"), () -> this.recall(opened));
            }
        }
        final File parentDir = file != null ? file.getParentFile() : this.repository().getDirResourcepacks();
        m.add(I18n.format("packdeck.file.parent.open"), () -> FolderIndex.openInOs(parentDir));
        m.add(I18n.format("packdeck.reset_enabled"), this.isLocked() ? null : this::resetEnabled);
        m.add(I18n.format("packdeck.refresh"), () -> {
            PackListView.clearIconCache();
            prewarmAsync();
        });
        if (this.config.devMode) {
            final int px = mx;
            final int py = my;
            m.add(I18n.format("packdeck.preferences"), () -> this.openPreferencesMenu(px, py));
        }
        this.menu = m;
    }

    private void addDevItems(ContextMenu m, final PackEntry entry) {
        final String id = entry.id;
        final PackDeckConfig.Profile cur = this.profile();
        if (cur != null && entry.transferable()) {
            PackDeckConfig.PackOverride global = this.config.globalOverride(id);
            PackDeckConfig.Position pos = this.config.position(id);
            String on = I18n.format("options.on");
            String off = I18n.format("options.off");
            m.add(I18n.format("packdeck.override.hidden") + ": " + (this.config.isHidden(id) ? on : off),
                    (global != null && global.hidden) ? null : () -> applyOverride(cur, id, ov -> ov.hidden = !ov.hidden));
            m.add(I18n.format("packdeck.override.required") + ": " + (this.config.isRequired(id) ? on : off),
                    (global != null && global.required) ? null : () -> applyOverride(cur, id, ov -> ov.required = !ov.required));
            String posLabel = pos == null ? off : (pos == PackDeckConfig.Position.TOP ? "TOP" : "BOTTOM");
            m.add(I18n.format("packdeck.override.fixed") + ": " + posLabel,
                    (global != null && global.position != null) ? null : () -> applyOverride(cur, id, ov -> ov.position =
                            ov.position == null ? PackDeckConfig.Position.TOP
                                    : (ov.position == PackDeckConfig.Position.TOP ? PackDeckConfig.Position.BOTTOM : null)));
            if (cur.overrides.containsKey(id)) {
                m.add(I18n.format("packdeck.override.remove"), () -> {
                    cur.overrides.remove(id);
                    this.overridesChanged();
                });
            }
        }
        m.add(I18n.format("packdeck.copy_id"), () -> setClipboardString(id));
        m.add(I18n.format("packdeck.aliases.edit"), () -> this.mc.displayGuiScreen(new TextInputScreen(
                this,
                I18n.format("packdeck.aliases.edit") + " (" + ALIAS_SEPARATOR + "): " + id,
                String.join(ALIAS_SEPARATOR, PackDeckMetaConfig.get().aliasesOf(id)),
                true,
                raw -> {
                    List<String> list = new ArrayList<String>();
                    for (String part : raw.split(ALIAS_SEPARATOR)) {
                        String t = part.trim();
                        if (!t.isEmpty()) list.add(t);
                    }
                    PackDeckMetaConfig.get().setAliases(id, list);
                    PackDeckMetaConfig.save();
                })));
    }

    private void applyOverride(PackDeckConfig.Profile p, String id, Consumer<PackDeckConfig.PackOverride> fn) {
        PackDeckConfig.PackOverride ov = p.overrides.get(id);
        if (ov == null) {
            ov = new PackDeckConfig.PackOverride();
            p.overrides.put(id, ov);
        }
        fn.accept(ov);
        if (ov.isEmpty()) p.overrides.remove(id);
        this.overridesChanged();
    }

    private void rename(PackEntry entry, String name) {
        File source = entry.file();
        if (source == null) return;
        File target = new File(source.getParentFile(), name);
        boolean valid = name.equals(target.getName()) && !".".equals(name) && !"..".equals(name) && !target.exists();
        List<ResourcePackRepository.Entry> affected = this.packsIn(entry);
        for (int i = 0; i < affected.size(); i++) affected.get(i).closeResourcePack();
        if (!valid || !source.renameTo(target)) {
            this.error = I18n.format("packdeck.file.rename.fail", entry.name(), name);
            return;
        }
        int idx = this.selected.packs.indexOf(entry);
        this.reloadPacks(false);
        this.clearHistory();
        PackEntry renamed = this.entries.get(entry.parent() + name + (entry.isFolder() ? "/" : ""));
        if (idx >= 0 && renamed != null && renamed.transferable() && this.available.packs.remove(renamed)) {
            this.selected.packs.add(Math.min(idx, this.selected.packs.size()), renamed);
            this.endChange();
        }
    }

    private void delete(List<PackEntry> list) {
        this.clearHistory();
        for (int i = 0; i < list.size(); i++) {
            PackEntry e = list.get(i);
            File f = e.file();
            List<ResourcePackRepository.Entry> affected = this.packsIn(e);
            for (int j = 0; j < affected.size(); j++) affected.get(j).closeResourcePack();
            if (f == null || !FileUtils.deleteQuietly(f)) {
                this.error = I18n.format("packdeck.file.delete.fail", e.id);
            } else if (this.selected.packs.contains(e)) {
                this.changed = true;
            }
        }
        prewarmAsync();
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        switch (button.id) {
            case PROFILE_BTN:
                this.menu = this.profileMenu(button.xPosition, button.yPosition + 22, button.width);
                break;
            case ACTIONBAR_BTN:
                this.config.actionBar = !this.config.actionBar;
                this.relayout();
                break;
            case SIDEBAR_BTN:
                this.toggleSidebar();
                break;
            case TRANSFER_RIGHT_BTN:
                this.transferAll(this.available);
                break;
            case TRANSFER_LEFT_BTN:
                this.transferAll(this.selected);
                break;
            case SORT_BTN:
                this.config.sort = this.config.sort.next();
                this.available.refresh();
                this.updateButtons();
                break;
            case ORIGINAL_BTN:
                originalBypass = new GuiScreenResourcePacks(this.parent);
                this.mc.displayGuiScreen(originalBypass);
                break;
            case FOLDER_BTN:
                FolderIndex.openInOs(this.repository().getDirResourcepacks());
                break;
            case APPLY_BTN:
                this.apply();
                break;
            case DONE_BTN:
                this.close(true);
                break;
            case OPTIONS_BTN:
                this.mc.displayGuiScreen(new DeckOptionsScreen(this));
                break;
            case INCOMPATIBLE_BTN:
                this.config.hideIncompatible = !this.config.hideIncompatible;
                this.available.refresh();
                this.updateButtons();
                break;
            case STYLE_BTN:
                this.config.steinStyle = !this.config.steinStyle;
                this.config.save();
                this.available.refresh();
                this.selected.refresh();
                this.updateButtons();
                break;
            default:
                break;
        }
    }

    @Override
    public void handleMouseInput() {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel != 0 && this.menu == null) {
            int mx = Mouse.getEventX() * this.width / this.mc.displayWidth;
            int my = this.height - Mouse.getEventY() * this.height / this.mc.displayHeight - 1;
            int step = -(Math.abs(wheel) < 120 ? Integer.signum(wheel) : wheel / 120) * PackListView.ROW_HEIGHT / 2;
            if (this.available.contains(mx, my)) this.available.scroll(step);
            else if (this.selected.contains(mx, my)) this.selected.scroll(step);
        }
    }

    @Override
    protected void mouseClicked(int mx, int my, int button) {
        this.error = null;
        if (this.menu != null) {
            ContextMenu m = this.menu;
            this.menu = null;
            m.click(mx, my);
            this.updateButtons();
            return;
        }
        // Check clicks inside the 5-toggle panel below the Selected list
        if (button == 0 && mx >= this.toggleX && mx < this.toggleX + this.toggleW
                && my >= this.toggleY + 3 && my < this.toggleY + 3 + TOGGLE_LABELS.length * TOGGLE_ROW_H) {
            int idx = (my - (this.toggleY + 3)) / TOGGLE_ROW_H;
            if (idx >= 0 && idx < TOGGLE_LABELS.length) {
                this.flipToggle(idx);
                return;
            }
        }
        if (this.sidebar) {
            ContextMenu panel = this.profileMenu(RAIL_WIDTH + 2, HEADER_HEIGHT + 20, SIDEBAR_WIDTH - 4);
            if (panel.indexAt(mx, my) >= 0) {
                if (button == 0) {
                    panel.click(mx, my);
                    this.updateButtons();
                }
                return;
            }
        }
        if (button == 3) {
            this.restore(this.undo, this.redo);
            return;
        }
        if (button == 4) {
            this.restore(this.redo, this.undo);
            return;
        }

        super.mouseClicked(mx, my, button);
        this.available.search.mouseClicked(mx, my, button);
        this.selected.search.mouseClicked(mx, my, button);

        PackListView list = this.available.contains(mx, my) ? this.available
                : (this.selected.contains(mx, my) ? this.selected : null);
        if (list == null || this.menu != null || this.mc.currentScreen != this) return;

        this.active = list;
        if (button == 0 && list.overScrollbar(mx, my)) {
            this.scrolling = list;
            list.dragScrollbar(my);
            return;
        }
        int idx = list.indexAt(my);
        PackEntry entry = idx >= 0 ? list.view().get(idx) : null;
        boolean toggle = isCtrlKeyDown();
        boolean range = isShiftKeyDown();

        if (button == 1) {
            if (entry == null || !list.selection.contains(entry)) list.click(idx, false, false);
            this.openPackMenu(list, mx, my);
        } else if (button == 0) {
            if (entry != null && list.folderButtonAt(mx, my)) {
                this.openFolder(list, entry.id);
                return;
            }
            int arrow = list.arrowAt(mx, my);
            if (arrow != 0) {
                list.click(idx, false, false);
                if (arrow == PackListView.ARROW_UP || arrow == PackListView.ARROW_DOWN) {
                    int dir = arrow == PackListView.ARROW_UP ? -1 : 1;
                    if (list.reorderable()) this.shiftInFolder(list, dir);
                    else this.shift(dir);
                } else {
                    this.transfer(list, this.other(list), -1, false);
                }
                return;
            }
            long now = Minecraft.getSystemTime();
            if (entry != null && entry.equals(this.lastClicked) && now - this.lastClickTime < DOUBLE_CLICK_MS && !toggle && !range) {
                this.lastClicked = null;
                if (!this.navigate(list, entry)) this.transfer(list, this.other(list), -1, false);
                return;
            }
            this.lastClicked = entry;
            this.lastClickTime = now;

            if (entry != null && list.selection.contains(entry) && !toggle && !range) {
                this.collapseTo = idx;
                list.setFocus(idx);
            } else {
                list.click(idx, toggle, range);
            }
            if (entry != null) {
                this.dragSource = list;
                this.pressX = mx;
                this.pressY = my;
            }
        }
    }

    @Override
    protected void mouseClickMove(int mx, int my, int button, long timeSinceLastClick) {
        if (this.scrolling != null) this.scrolling.dragScrollbar(my);
        if (this.dragSource != null && !this.isLocked() && (Math.abs(mx - this.pressX) > 3 || Math.abs(my - this.pressY) > 3)) {
            this.dragging = true;
        }
    }

    @Override
    protected void mouseReleased(int mx, int my, int button) {
        super.mouseReleased(mx, my, button);
        if (button != 0) return;

        PackListView source = this.dragSource;
        if (source != null && this.dragging) {
            PackListView target = this.dropTarget(mx, my);
            if (target == source && !target.isRoot()) {
                this.dropInFolder(target, my);
            } else if (target != null) {
                this.transfer(source, target, target.isRoot() ? target.dropIndex(my) : -1, true);
            }
        } else if (source != null && this.collapseTo >= 0) {
            source.click(this.collapseTo, false, false);
        }
        this.dragSource = null;
        this.scrolling = null;
        this.dragging = false;
        this.collapseTo = -1;
    }

    private PackListView dropTarget(int mx, int my) {
        PackListView list = this.selected.contains(mx, my) ? this.selected
                : (this.available.contains(mx, my) ? this.available : null);
        if (list != this.dragSource) return list;
        return (list == this.selected && list.isRoot()) || (list != null && list.reorderable()) ? list : null;
    }

    @Override
    protected void keyTyped(char chr, int key) {
        if (this.menu != null) {
            if (key == Keyboard.KEY_ESCAPE) this.menu = null;
            return;
        }

        PackListView[] lists = {this.available, this.selected};
        for (int i = 0; i < lists.length; i++) {
            PackListView list = lists[i];
            if (list.search.isFocused()) {
                if (key == Keyboard.KEY_ESCAPE || key == Keyboard.KEY_RETURN || key == Keyboard.KEY_TAB) {
                    list.search.setFocused(false);
                } else if (list.search.textboxKeyTyped(chr, key)) {
                    list.refresh();
                }
                return;
            }
        }

        boolean ctrl = isCtrlKeyDown();
        boolean shift = isShiftKeyDown();
        boolean alt = isAltKeyDown();
        List<PackEntry> chosen = this.active.selected();
        PackEntry single = chosen.size() == 1 ? chosen.get(0) : null;
        File file = single != null ? single.file() : null;

        if (key == Keyboard.KEY_ESCAPE) {
            this.close(this.config.applyOnClose);
        } else if (alt && shift && key == Keyboard.KEY_R) {
            if (file != null) FolderIndex.openInOs(file.getParentFile());
        } else if ((ctrl && key == Keyboard.KEY_R)
                || (key == Keyboard.KEY_F2 && this.mc.gameSettings.keyBindScreenshot.getKeyCode() != Keyboard.KEY_F2)) {
            if (file != null) this.promptRename(single);
        } else if (ctrl && (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER)) {
            if (file != null) FolderIndex.openInOs(file);
        } else if (key == Keyboard.KEY_DELETE) {
            if (!chosen.isEmpty()) this.confirmDelete(chosen);
        } else if (key == Keyboard.KEY_F1) {
            PackDeckConfig.Profile def = this.config.getDefaultProfile();
            if (def != null) this.setProfile(this.profile() == def ? null : def);
        } else if (key == Keyboard.KEY_F12 || (ctrl && shift && key == Keyboard.KEY_I)) {
            this.config.devMode = !this.config.devMode;
            this.available.refresh();
            this.selected.refresh();
        } else if (ctrl && key == Keyboard.KEY_GRAVE) {
            this.toggleSidebar();
        } else if (ctrl && key == Keyboard.KEY_Z) {
            this.restore(shift ? this.redo : this.undo, shift ? this.undo : this.redo);
        } else if (ctrl && key == Keyboard.KEY_Y) {
            this.restore(this.redo, this.undo);
        } else if (ctrl && key == Keyboard.KEY_A) {
            this.active.selectAll();
        } else if (ctrl && (key == Keyboard.KEY_F || key == Keyboard.KEY_K)) {
            this.active.search.setFocused(true);
        } else if (key == Keyboard.KEY_F5) {
            PackListView.clearIconCache();
            prewarmAsync();
        } else if (key == Keyboard.KEY_TAB) {
            this.focusList(this.other(this.active));
        } else if (key == Keyboard.KEY_LEFT) {
            this.focusList(this.available);
        } else if (key == Keyboard.KEY_RIGHT) {
            this.focusList(this.selected);
        } else if (key == Keyboard.KEY_BACK) {
            if (!this.active.isRoot()) this.navigate(this.active, PackEntry.UP);
        } else if (key == Keyboard.KEY_UP || key == Keyboard.KEY_DOWN) {
            int dir = key == Keyboard.KEY_UP ? -1 : 1;
            if (!ctrl && !alt) this.active.moveFocus(dir, shift);
            else if (this.active.reorderable()) this.shiftInFolder(this.active, dir);
            else if (this.active == this.selected) this.shift(dir);
        } else if (key == Keyboard.KEY_SPACE || key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) {
            if (!this.navigate(this.active, this.active.focused())) {
                this.transfer(this.active, this.other(this.active), -1, false);
            }
        }
    }

    private void focusList(PackListView list) {
        this.active = list;
        if (list.selection.isEmpty()) list.moveFocus(0, false);
    }

    @Override
    public void updateScreen() {
        this.available.search.updateCursorCounter();
        this.selected.search.updateCursorCounter();

        ScanResult fresh = pendingScan;
        if (fresh != null) {
            pendingScan = null;
            this.applyScanResult(fresh);
        }

        if (this.dragSource == null && Display.isActive() && (++this.ticks % 60 == 0) && FolderIndex.hasChanged()) {
            prewarmAsync();
        }
    }

    @Override
    public void drawScreen(int mx, int my, float partialTicks) {
        boolean stein = PackDeckStyle.isStein();
        boolean trans = PackDeckStyle.isTransparent();

        PackDeckStyle.drawBackdrop(this.width, this.height);

        // Full-height left rail
        Render.rect(0, 0, RAIL_WIDTH, this.height, PackDeckStyle.chromeBg());
        Render.rect(RAIL_WIDTH - 1, 0, 1, this.height, PackDeckStyle.rule());

        int contentStart = RAIL_WIDTH + (this.sidebar ? SIDEBAR_WIDTH : 0);

        // Header Bar
        Render.rect(contentStart, 0, this.width - contentStart, HEADER_HEIGHT, PackDeckStyle.chromeBg());
        Render.rect(contentStart, HEADER_HEIGHT - 1, this.width - contentStart, 1, PackDeckStyle.rule());
        PackDeckStyle.drawTitleLarge("PACKDECK", contentStart + 16, 14, PackDeckStyle.ink());
        if (stein) {
            Render.rect(contentStart + 16, 29, 24, 1.2F, Theme.ACCENT);
        }

        // Footer Bar
        Render.rect(contentStart, this.height - FOOTER_HEIGHT, this.width - contentStart, FOOTER_HEIGHT, PackDeckStyle.chromeBg());
        Render.rect(contentStart, this.height - FOOTER_HEIGHT, this.width - contentStart, 1, PackDeckStyle.rule());

        // Slide-out Profiles Sidebar
        if (this.sidebar) {
            Render.rect(RAIL_WIDTH, 0, SIDEBAR_WIDTH, this.height, trans ? 0xDD0A0614 : 0xFF0B0715);
            Render.rect(RAIL_WIDTH + SIDEBAR_WIDTH - 1, 0, 1, this.height, PackDeckStyle.rule());
            PackDeckStyle.drawTitle(I18n.format("packdeck.profile"), RAIL_WIDTH + 10, 14, PackDeckStyle.ink());
            Render.rect(RAIL_WIDTH, HEADER_HEIGHT - 1, SIDEBAR_WIDTH, 1, PackDeckStyle.rule());
        }

        int wmx = this.menu != null ? -1 : mx;
        int wmy = this.menu != null ? -1 : my;
        boolean isScanning = this.entries.isEmpty() && SCANNING.get();

        this.available.draw(wmx, wmy, this.active == this.available, I18n.format("resourcePack.available.title"), "Search packs...", isScanning);
        this.selected.draw(wmx, wmy, this.active == this.selected, I18n.format("resourcePack.selected.title"), "Filter active...", isScanning);

        // Draw the 5-toggle panel below the Selected list (exact replica of the Lunar Client video!)
        this.drawTogglePanel(wmx, wmy);

        super.drawScreen(wmx, wmy, partialTicks);

        // Rail icons
        drawIcon(HAMBURGER_ICON, btn(SIDEBAR_BTN).xPosition + 4, btn(SIDEBAR_BTN).yPosition + 4);
        drawIcon(FILTER_ICON, btn(ACTIONBAR_BTN).xPosition + 4, btn(ACTIONBAR_BTN).yPosition + 4);
        drawIcon(this.config.hideIncompatible ? INCOMPATIBLE_HIDDEN_ICON : INCOMPATIBLE_ICON,
                btn(INCOMPATIBLE_BTN).xPosition + 4, btn(INCOMPATIBLE_BTN).yPosition + 4);
        drawIcon(GEAR_ICON, btn(OPTIONS_BTN).xPosition + 4, btn(OPTIONS_BTN).yPosition + 4);
        drawIcon(EXIT_ICON, btn(ORIGINAL_BTN).xPosition + 4, btn(ORIGINAL_BTN).yPosition + 4);

        if (this.isLocked()) {
            DeckButton profBtn = btn(PROFILE_BTN);
            drawIcon(LOCK_ICON, profBtn.xPosition + 4, profBtn.yPosition + 2);
        }
        if (this.error != null) {
            PackDeckStyle.drawCenteredSmall(this.error, this.center, this.height - FOOTER_HEIGHT - 12, PackDeckStyle.danger());
        }

        if (this.sidebar) {
            this.profileMenu(RAIL_WIDTH + 2, HEADER_HEIGHT + 20, SIDEBAR_WIDTH - 4).draw(wmx, wmy);
        }

        if (this.dragSource != null && this.dragging) {
            drawDrag(this.dragSource, mx, my);
        } else if (this.menu != null) {
            this.menu.draw(mx, my);
        } else {
            // Lunar-style floating Pack Previews metadata box (Res, Animations, Lightmap, Sounds)
            if (this.available.contains(mx, my)) {
                this.available.drawHoveredPreviewCard(mx, my, this.width, this.height);
            } else if (this.selected.contains(mx, my)) {
                this.selected.drawHoveredPreviewCard(mx, my, this.width, this.height);
            }

            if (btn(ORIGINAL_BTN).isMouseOver()) {
                drawTooltip(I18n.format("packdeck.original_screen.info"), mx, my);
            } else if (btn(OPTIONS_BTN).isMouseOver()) {
                drawTooltip(I18n.format("packdeck.options"), mx, my);
            } else if (btn(INCOMPATIBLE_BTN).isMouseOver()) {
                drawTooltip(I18n.format("packdeck.hide_incompatible.info"), mx, my);
            } else if (btn(ACTIONBAR_BTN).isMouseOver()) {
                drawTooltip(I18n.format("packdeck.toggle_actionbar.info"), mx, my);
            } else if (btn(SIDEBAR_BTN).isMouseOver()) {
                drawTooltip(I18n.format("packdeck.profile"), mx, my);
            } else if (btn(STYLE_BTN).isMouseOver()) {
                drawTooltip("Switch between Stein Style and Minecraft Style", mx, my);
            } else if (btn(TRANSFER_RIGHT_BTN).isMouseOver() || btn(TRANSFER_LEFT_BTN).isMouseOver()) {
                drawTooltip(I18n.format("packdeck.transfer_all.info"), mx, my);
            } else if (this.available.folderButtonAt(mx, my) || this.selected.folderButtonAt(mx, my)) {
                drawTooltip(I18n.format("packdeck.folder.open"), mx, my);
            }
        }
    }

    private void drawTogglePanel(int mx, int my) {
        boolean stein = PackDeckStyle.isStein();
        boolean trans = PackDeckStyle.isTransparent();

        if (stein) {
            Render.roundRect(this.toggleX, this.toggleY, this.toggleW, TOGGLE_PANEL_H, 4, PackDeckStyle.panelBg());
            Render.rectOutline(this.toggleX, this.toggleY, this.toggleW, TOGGLE_PANEL_H, 0.7F, Theme.RULE);
        } else {
            Render.rect(this.toggleX, this.toggleY, this.toggleW, TOGGLE_PANEL_H, PackDeckStyle.panelBg());
            Render.rect(this.toggleX, this.toggleY, this.toggleW, 1, trans ? 0x66FFFFFF : 0xFF555555);
            Render.rect(this.toggleX, this.toggleY + TOGGLE_PANEL_H - 1, this.toggleW, 1, trans ? 0x66FFFFFF : 0xFF555555);
        }

        for (int i = 0; i < TOGGLE_LABELS.length; i++) {
            int ry = this.toggleY + 3 + i * TOGGLE_ROW_H;
            boolean hov = mx >= this.toggleX && mx < this.toggleX + this.toggleW && my >= ry && my < ry + TOGGLE_ROW_H;
            if (hov) {
                Render.rect(this.toggleX + 2, ry, this.toggleW - 4, TOGGLE_ROW_H, stein ? Theme.ACCENT_SOFT : 0x22FFFFFF);
            }
            boolean on = getToggleState(i);
            float switchW = stein ? 22.0F : 24.0F;
            float switchH = 11.0F;
            PackDeckStyle.drawTogglePill(this.toggleX + 6, ry + 2, switchW, switchH, on);
            PackDeckStyle.drawSmall(TOGGLE_LABELS[i], this.toggleX + 6 + switchW + 7, ry + 3, on ? PackDeckStyle.ink() : PackDeckStyle.muted());
        }
    }

    private void drawIcon(String icon, int x, int y) {
        if (x < -100) return;
        Render.image(icon, x, y, 16, 16);
    }

    private void drawDrag(PackListView source, int mx, int my) {
        PackListView target = this.dropTarget(mx, my);
        if (target != null) {
            if (my < target.y + 12) target.scroll(-6);
            if (my > target.y + target.height - 12) target.scroll(6);
            int accent = PackDeckStyle.accent();
            if (target == source || (target == this.selected && target.isRoot())) {
                int y = Math.max(target.y, Math.min(target.y + target.height - 2, target.rowTop(target.dropRow(my))));
                Render.roundRect(target.x + 4, y, target.width - 8, 2, 1, accent);
            } else {
                Render.roundRect(target.x + 2, target.y, target.width - 4, 2, 1, accent);
                Render.roundRect(target.x + 2, target.y + target.height - 2, target.width - 4, 2, 1, accent);
            }
        }
        List<PackEntry> packs = source.selected();
        if (!packs.isEmpty()) {
            String label = packs.size() == 1 ? packs.get(0).name() : (packs.size() + " packs");
            drawTooltip(label, mx, my);
        }
    }

    private void drawTooltip(String text, int mx, int my) {
        int w = PackDeckStyle.smallWidth(text);
        int x = Math.min(mx + 12, this.width - w - 12);
        int y = Math.max(6, my - 18);
        if (PackDeckStyle.isStein()) {
            Render.roundRect(x - 6, y - 3, w + 12, 14, 4, 0xF20D0819);
            Render.rectOutline(x - 6, y - 3, w + 12, 14, 0.7F, Theme.RULE_STRONG);
        } else {
            Render.rect(x - 5, y - 3, w + 10, 14, 0xFF000000);
            Render.rect(x - 4, y - 2, w + 8, 12, 0xE6101018);
        }
        PackDeckStyle.drawSmall(text, x, y, PackDeckStyle.ink());
    }

    private final class ContextMenu {
        private static final int ITEM_H = 15;
        private final List<String> labels = new ArrayList<String>();
        private final List<Runnable> actions = new ArrayList<Runnable>();
        private final int x, y;
        private int width;

        ContextMenu(int x, int y, int minWidth) {
            this.x = x;
            this.y = y;
            this.width = minWidth;
        }

        void add(String label, Runnable action) {
            this.labels.add(label);
            this.actions.add(action);
            int w = PackDeckStyle.smallWidth(label) + 18;
            if (w > this.width) this.width = w;
        }

        int left() {
            return Math.max(0, Math.min(this.x, PackDeckScreen.this.width - this.width));
        }

        int top() {
            return Math.max(0, Math.min(this.y, PackDeckScreen.this.height - this.labels.size() * ITEM_H - 6));
        }

        int indexAt(int mx, int my) {
            int l = left();
            int t = top();
            if (mx < l || mx >= l + this.width || my < t) return -1;
            int idx = (my - t) / ITEM_H;
            return (idx >= 0 && idx < this.labels.size()) ? idx : -1;
        }

        void click(int mx, int my) {
            int idx = indexAt(mx, my);
            if (idx >= 0 && this.actions.get(idx) != null) {
                this.actions.get(idx).run();
            }
        }

        void draw(int mx, int my) {
            int l = left();
            int t = top();
            int h = this.labels.size() * ITEM_H + 6;
            int hov = indexAt(mx, my);
            if (PackDeckStyle.isStein()) {
                Render.roundRect(l, t - 1, this.width, h - 2, 5, 0xF50C0816);
                Render.rectOutline(l, t - 1, this.width, h - 2, 0.7F, Theme.RULE_STRONG);
            } else {
                Render.rect(l - 1, t - 2, this.width + 2, h, 0xFF000000);
                Render.rect(l, t - 1, this.width, h - 2, 0xF5141414);
                Render.rectOutline(l, t - 1, this.width, h - 2, 0.8F, 0xFF606060);
            }
            for (int i = 0; i < this.labels.size(); i++) {
                int it = t + i * ITEM_H + 1;
                boolean en = this.actions.get(i) != null;
                if (i == hov && en) {
                    Render.roundRect(l + 3, it, this.width - 6, ITEM_H - 1, 3, PackDeckStyle.accentSoft());
                }
                PackDeckStyle.drawSmall(this.labels.get(i), l + 8, it + 3, en ? PackDeckStyle.ink() : PackDeckStyle.faint());
            }
        }
    }
}
