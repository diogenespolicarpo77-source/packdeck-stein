package dev.xavier.packdeck;

import dev.xavier.stein.loader.api.Render;
import dev.xavier.stein.loader.api.Theme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.resources.I18n;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public final class PackListView {

    public static final int ROW_HEIGHT = 40;
    private static final int CARD_GAP = 2;
    public static final int ARROW_RIGHT = 1;
    public static final int ARROW_LEFT = 2;
    public static final int ARROW_UP = 4;
    public static final int ARROW_DOWN = 8;

    private static final int SCROLLBAR_WIDTH = 3;
    private static final int ICON_SIZE = 48;
    private static final String VANILLA_ARROWS = "minecraft:textures/gui/resource_packs.png";
    private static final String FOLDER_ICON = "packdeck:textures/gui/icon/folder.png";
    private static final String HAMBURGER_ICON = "packdeck:textures/gui/icon/hamburger.png";

    private static final Map<String, Render.Texture> ICON_CACHE = new HashMap<String, Render.Texture>();
    private static final Set<String> ICON_MISSING = ConcurrentHashMap.newKeySet();
    private static final Set<String> ICON_PENDING = ConcurrentHashMap.newKeySet();
    private static final Map<String, int[]> ICON_PIXELS = new ConcurrentHashMap<String, int[]>();

    private static final ExecutorService ICON_EXECUTOR = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "PackDeck-Icons");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            return t;
        }
    });

    private static final class CachedRowText {
        final String title;
        final String line1;
        final String line2;
        final int widthKey;
        final boolean showBtn;

        CachedRowText(String title, String line1, String line2, int widthKey, boolean showBtn) {
            this.title = title;
            this.line1 = line1;
            this.line2 = line2;
            this.widthKey = widthKey;
            this.showBtn = showBtn;
        }
    }

    private final Minecraft mc = Minecraft.getMinecraft();
    private final boolean browsable;
    private final Map<String, CachedRowText> rowTextCache = new HashMap<String, CachedRowText>();

    public final List<PackEntry> packs = new ArrayList<PackEntry>();
    public final Set<PackEntry> selection = new HashSet<PackEntry>();
    public Predicate<PackEntry> filter = entry -> true;
    public Function<PackEntry, List<String>> badges = entry -> Collections.<String>emptyList();
    public Function<String, List<PackEntry>> children = folder -> Collections.<PackEntry>emptyList();
    public Function<PackEntry, Integer> arrows = entry -> Integer.valueOf(0);
    public Predicate<PackEntry> folderButton = entry -> false;

    public String folder = "";
    private boolean flat;
    private boolean reorderable;
    private List<PackEntry> view = Collections.emptyList();
    public GuiTextField search;
    public int x, y, width, height;
    private int scroll;
    private int focus = -1;
    private int anchor = -1;

    // Last hovered pack preview for crisp tooltip-free Lunar-style overlay info
    public PackEntry hoveredEntry;
    public int hoveredTop;

    public PackListView(boolean browsable) {
        this.browsable = browsable;
    }

    public static void clearIconCache() {
        ICON_MISSING.clear();
        ICON_PENDING.clear();
        ICON_PIXELS.clear();
        ICON_CACHE.clear();
        PackPreviewCache.clear();
    }

    public static void predecodeIconAsync(final PackEntry entry) {
        if (entry == null || entry.pack == null || entry.id == null) return;
        if (ICON_CACHE.containsKey(entry.id) || ICON_PIXELS.containsKey(entry.id)
                || ICON_MISSING.contains(entry.id) || !ICON_PENDING.add(entry.id)) {
            return;
        }
        final File file = entry.file();
        final String id = entry.id;
        ICON_EXECUTOR.submit(new Runnable() {
            @Override
            public void run() {
                decodePixels(id, file);
            }
        });
    }

    public void layout(int x, int y, int width, int height) {
        String prevQuery = this.search != null ? this.search.getText() : "";
        this.search = new GuiTextField(0, this.mc.fontRendererObj, x + 7, y - 22, Math.max(40, width - 14), 14);
        this.search.setEnableBackgroundDrawing(false);
        this.search.setMaxStringLength(64);
        this.search.setText(prevQuery);
        this.search.setTextColor(0xFFE8E2F5);
        this.search.setDisabledTextColour(0xFF707070);
        this.x = x;
        this.y = y;
        this.width = width;
        this.height = height;
        this.rowTextCache.clear();
        this.refresh();
    }

    public void refresh() {
        String query = this.search != null ? this.search.getText().toLowerCase(Locale.ROOT) : "";
        boolean opened = !this.folder.isEmpty();
        this.flat = !query.isEmpty() || (!opened && !this.browsable);
        boolean locked = false;

        List<PackEntry> filtered = new ArrayList<PackEntry>();
        if (this.flat) {
            for (int i = 0; i < this.packs.size(); i++) {
                PackEntry e = this.packs.get(i);
                if (e.transferable() && e.id.toLowerCase(Locale.ROOT).contains(query) && this.filter.test(e)) {
                    filtered.add(e);
                }
            }
        } else if (opened) {
            List<PackEntry> kids = this.children.apply(this.folder);
            Set<PackEntry> ownSet = new HashSet<PackEntry>(this.packs);
            for (int i = 0; i < kids.size(); i++) {
                if (kids.get(i).nested) {
                    locked = true;
                    break;
                }
            }
            for (int i = 0; i < kids.size(); i++) {
                PackEntry e = kids.get(i);
                boolean include = e.nested || (e.transferable() ? ownSet.contains(e) : this.hasContents(e));
                if (include && this.filter.test(e)) {
                    filtered.add(e);
                }
            }
        } else {
            for (int i = 0; i < this.packs.size(); i++) {
                PackEntry e = this.packs.get(i);
                if (e.parent().isEmpty() && (e.transferable() || this.hasContents(e)) && this.filter.test(e)) {
                    filtered.add(e);
                }
            }
        }

        final Comparator<PackEntry> sortComp = (this.browsable && !locked) ? PackDeckConfig.get().sort.comparator() : null;
        if (sortComp != null) {
            Collections.sort(filtered, new Comparator<PackEntry>() {
                @Override
                public int compare(PackEntry a, PackEntry b) {
                    int fa = a.isFolder() ? 0 : 1;
                    int fb = b.isFolder() ? 0 : 1;
                    if (fa != fb) return Integer.compare(fa, fb);
                    return sortComp.compare(a, b);
                }
            });
        }

        if (opened && !this.flat) {
            filtered.add(0, PackEntry.UP);
        }
        this.view = filtered;
        this.reorderable = opened && !this.flat && sortComp == null;
        this.selection.retainAll(this.view);
        if (this.focus >= this.view.size()) this.focus = this.view.size() - 1;
        if (this.anchor >= this.view.size()) this.anchor = this.view.size() - 1;
        this.rowTextCache.clear();
        this.scroll(0);
    }

    private boolean hasContents(PackEntry folderEntry) {
        for (int i = 0; i < this.packs.size(); i++) {
            PackEntry e = this.packs.get(i);
            if (e.transferable() && e.id.startsWith(folderEntry.id) && this.filter.test(e)) {
                return true;
            }
        }
        return false;
    }

    public List<PackEntry> view() {
        return this.view;
    }

    public List<PackEntry> rows() {
        List<PackEntry> out = new ArrayList<PackEntry>();
        for (int i = 0; i < this.view.size(); i++) {
            PackEntry e = this.view.get(i);
            if (e != PackEntry.UP) out.add(e);
        }
        return out;
    }

    public boolean isRoot() {
        return this.folder.isEmpty();
    }

    public boolean reorderable() {
        return this.reorderable;
    }

    public List<PackEntry> selected() {
        List<PackEntry> out = new ArrayList<PackEntry>();
        for (int i = 0; i < this.view.size(); i++) {
            PackEntry e = this.view.get(i);
            if (e != PackEntry.UP && this.selection.contains(e)) out.add(e);
        }
        return out;
    }

    public PackEntry focused() {
        return (this.focus >= 0 && this.focus < this.view.size()) ? this.view.get(this.focus) : null;
    }

    public boolean contains(int mx, int my) {
        return mx >= this.x && mx < this.x + this.width && my >= this.y && my < this.y + this.height;
    }

    public int indexAt(int my) {
        int idx = Math.floorDiv(my - this.y + this.scroll, ROW_HEIGHT);
        return (idx >= 0 && idx < this.view.size()) ? idx : -1;
    }

    public int arrowAt(int mx, int my) {
        int index = this.contains(mx, my) ? this.indexAt(my) : -1;
        if (index < 0) return 0;
        int relX = mx - this.x - 8;
        int relY = my - this.rowTop(index) - 5;
        if (relX < 0 || relX >= 28 || relY < 0 || relY >= 28) return 0;
        int mask = this.arrows.apply(this.view.get(index)).intValue();
        int side = mask & (ARROW_RIGHT | ARROW_LEFT);
        if ((mask & (ARROW_UP | ARROW_DOWN)) == 0) return side;
        return relX < 14 ? side : mask & (relY < 14 ? ARROW_UP : ARROW_DOWN);
    }

    private boolean hasScrollbar() {
        return this.view.size() * ROW_HEIGHT > this.height;
    }

    private int cardWidth() {
        return this.width - (this.hasScrollbar() ? SCROLLBAR_WIDTH + 9 : 6);
    }

    public boolean folderButtonAt(int mx, int my) {
        int index = this.contains(mx, my) ? this.indexAt(my) : -1;
        if (index < 0) return false;
        int bx = this.x + 3 + this.cardWidth() - 19;
        int by = this.rowTop(index) + 12;
        return mx >= bx && mx < bx + 16 && my >= by && my < by + 14 && this.folderButton.test(this.view.get(index));
    }

    private int thumbHeight() {
        int total = Math.max(1, this.view.size() * ROW_HEIGHT);
        return Math.max(18, (this.height * this.height) / total);
    }

    public boolean overScrollbar(int mx, int my) {
        return this.contains(mx, my) && mx >= this.x + this.width - SCROLLBAR_WIDTH - 4 && this.hasScrollbar();
    }

    public void dragScrollbar(int my) {
        int th = this.thumbHeight();
        int range = this.view.size() * ROW_HEIGHT - this.height;
        if (range <= 0 || th >= this.height) return;
        this.scroll((my - this.y - th / 2) * range / (this.height - th) - this.scroll);
    }

    public int dropRow(int my) {
        int r = Math.floorDiv(my - this.y + this.scroll + ROW_HEIGHT / 2, ROW_HEIGHT);
        return Math.max(0, Math.min(this.view.size(), r));
    }

    public int dropIndex(int my) {
        int row = this.dropRow(my);
        return row < this.view.size() ? this.packs.indexOf(this.view.get(row)) : this.packs.size();
    }

    public int rowTop(int row) {
        return this.y + row * ROW_HEIGHT - this.scroll;
    }

    public void scroll(int delta) {
        int max = Math.max(0, this.view.size() * ROW_HEIGHT - this.height);
        int next = this.scroll + delta;
        if (next < 0) next = 0;
        if (next > max) next = max;
        this.scroll = next;
    }

    public void click(int index, boolean toggle, boolean range) {
        if (index < 0 || index >= this.view.size()) {
            if (!toggle && !range) this.selection.clear();
            return;
        }
        if (range && this.anchor >= 0 && this.anchor < this.view.size()) {
            this.selection.clear();
            int from = Math.min(this.anchor, index);
            int to = Math.max(this.anchor, index);
            for (int i = from; i <= to; i++) {
                this.selection.add(this.view.get(i));
            }
        } else if (toggle) {
            PackEntry e = this.view.get(index);
            if (!this.selection.remove(e)) this.selection.add(e);
            this.anchor = index;
        } else {
            this.selection.clear();
            this.selection.add(this.view.get(index));
            this.anchor = index;
        }
        this.focus = index;
    }

    public void setFocus(int index) {
        this.focus = index;
    }

    public void moveFocus(int delta, boolean range) {
        if (this.view.isEmpty()) return;
        int idx = Math.max(0, Math.min(this.view.size() - 1, this.focus + delta));
        this.click(idx, false, range);
        int top = idx * ROW_HEIGHT;
        int bot = top + ROW_HEIGHT;
        if (top < this.scroll) this.scroll(top - this.scroll);
        else if (bot > this.scroll + this.height) this.scroll(bot - (this.scroll + this.height));
    }

    public void selectAll() {
        this.selection.addAll(this.view);
    }

    public void draw(int mouseX, int mouseY, boolean active, String title, String placeholder, boolean scanning) {
        boolean stein = PackDeckStyle.isStein();
        boolean trans = PackDeckStyle.isTransparent();
        boolean previewsOn = PackDeckConfig.get().packPreviews;
        FontRenderer fr = this.mc.fontRendererObj;

        this.hoveredEntry = null;

        // Section Header
        int count = 0;
        for (int i = 0; i < this.view.size(); i++) {
            if (this.view.get(i) != PackEntry.UP) count++;
        }
        String countText = String.valueOf(count);
        if (stein) {
            PackDeckStyle.drawTitle(title, this.x + 2, this.y - 38, active ? Theme.INK : Theme.MUTED);
            int cw = PackDeckStyle.monoWidth(countText);
            PackDeckStyle.drawMono(countText, this.x + this.width - cw - 2, this.y - 37, Theme.MUTED);
        } else {
            fr.drawStringWithShadow("\u00a7n" + title, this.x + 2, this.y - 38, 0xFFFFFFFF);
            int cw = fr.getStringWidth(countText);
            fr.drawStringWithShadow(countText, this.x + this.width - cw - 2, this.y - 38, 0xFFAAAAAA);
        }

        // Search input
        int searchY = this.y - 24;
        if (stein) {
            Render.roundRect(this.x, searchY, this.width, 18, 4, PackDeckStyle.searchBg());
            Render.rectOutline(this.x, searchY, this.width, 18, 0.7F, this.search.isFocused() ? Theme.ACCENT : Theme.RULE);
        } else {
            Render.rectOutline(this.x, searchY, this.width, 18, 1.0F, this.search.isFocused() ? 0xFFFFFFFF : 0xFF808080);
            Render.rect(this.x + 1, searchY + 1, this.width - 2, 16, PackDeckStyle.searchBg());
        }
        this.search.yPosition = searchY + 5;
        this.search.drawTextBox();
        if (this.search.getText().isEmpty() && !this.search.isFocused()) {
            String hint = this.folder.isEmpty() ? placeholder : ("/ " + this.folder);
            PackDeckStyle.drawSmall(hint, this.search.xPosition, searchY + 5, PackDeckStyle.faint());
        }

        // List container surface
        if (stein) {
            Render.roundRect(this.x, this.y, this.width, this.height, 4, PackDeckStyle.panelBg());
            Render.rectOutline(this.x, this.y, this.width, this.height, 0.7F, active ? Theme.RULE_STRONG : Theme.RULE);
        } else {
            Render.rect(this.x, this.y, this.width, this.height, PackDeckStyle.panelBg());
            Render.rect(this.x, this.y, this.width, 1, trans ? 0x66FFFFFF : 0xFF555555);
            Render.rect(this.x, this.y + this.height - 1, this.width, 1, trans ? 0x66FFFFFF : 0xFF555555);
        }

        Render.clip(this.x + 2, this.y + 2, this.width - 4, this.height - 4);

        boolean warn = !PackDeckConfig.get().hideIncompatibleWarnings;
        int cardW = this.cardWidth();
        int cardH = ROW_HEIGHT - CARD_GAP;
        int hovered = (this.contains(mouseX, mouseY) && mouseX < this.x + cardW + 6) ? this.indexAt(mouseY) : -1;
        int first = Math.max(0, this.scroll / ROW_HEIGHT);
        int last = Math.min(this.view.size(), (this.scroll + this.height) / ROW_HEIGHT + 1);

        if (this.view.isEmpty()) {
            String emptyMsg = scanning
                    ? "Scanning packs..."
                    : (this.browsable ? "No resource packs found" : "Drag or double-click a pack");
            PackDeckStyle.drawCenteredSmall(emptyMsg, this.x + this.width / 2.0F, this.y + this.height / 2.0F - 4, PackDeckStyle.faint());
        }

        String query = this.search.getText();
        boolean showPathInTitle = this.browsable && !query.isEmpty();

        for (int i = first; i < last; i++) {
            PackEntry entry = this.view.get(i);
            int top = this.y + i * ROW_HEIGHT - this.scroll + 2;
            int cardX = this.x + 3;
            boolean sel = this.selection.contains(entry);
            boolean isHov = (i == hovered);
            boolean bad = warn && entry.incompatible();

            if (isHov) {
                this.hoveredEntry = entry;
                this.hoveredTop = top;
            }

            if (stein) {
                if (sel) {
                    Render.roundRect(cardX, top, cardW, cardH, 3, active ? Theme.ACCENT_SOFT : 0x1A7C4FFF);
                    Render.rectOutline(cardX, top, cardW, cardH, 0.7F, active ? Theme.ACCENT : 0x667C4FFF);
                } else if (isHov) {
                    Render.roundRect(cardX, top, cardW, cardH, 3, bad ? 0x22E0706A : 0x16E8E2F5);
                } else if (bad) {
                    Render.roundRect(cardX, top, cardW, cardH, 3, 0x14E0706A);
                }
                // Subtle hairline rule between rows (Stein signature style)
                if (!sel && !isHov && i < last - 1) {
                    Render.rect(cardX + 38, top + cardH + 0.5F, cardW - 42, 0.6F, Theme.RULE);
                }
            } else {
                if (sel) {
                    Render.rect(cardX, top, cardW, cardH, 0xFF808080);
                    Render.rect(cardX + 1, top + 1, cardW - 2, cardH - 2, 0xFF000000);
                } else if (isHov) {
                    Render.rect(cardX, top, cardW, cardH, 0x33FFFFFF);
                }
            }

            // Pack / Folder Icon
            int ix = cardX + 5;
            int iy = top + 5;
            if (entry.pack != null) {
                Render.Texture tex = getPackIconTexture(entry);
                if (tex != null) {
                    tex.draw(ix, iy, 28, 28);
                } else {
                    Render.rect(ix, iy, 28, 28, stein ? 0xFF1A1228 : 0xFF222222);
                }
            } else {
                Render.image(FOLDER_ICON, ix, iy, 28, 28);
            }

            // Vanilla hover arrows over icon
            int arrowMask = isHov ? this.arrows.apply(entry).intValue() : 0;
            if (arrowMask != 0) {
                int hit = this.arrowAt(mouseX, mouseY);
                Render.rect(ix, iy, 28, 28, 0xAA000000);
                int[] us = {0, 32, 96, 64};
                for (int a = 0; a < 4; a++) {
                    if ((arrowMask & (1 << a)) == 0) continue;
                    float u0 = us[a] / 256.0F;
                    float v0 = ((hit == (1 << a)) ? 32.0F : 0.0F) / 256.0F;
                    Render.image(VANILLA_ARROWS, ix, iy, 28, 28, u0, v0, u0 + 32.0F / 256.0F, v0 + 32.0F / 256.0F, 0xFFFFFFFF);
                }
            }

            List<String> badgeList = this.badges.apply(entry);
            for (int b = 0; b < badgeList.size(); b++) {
                Render.image(badgeList.get(b), cardX + cardW - 15 - b * 13, top + 4, 11, 11);
            }

            boolean showBtn = this.folderButton.test(entry);
            boolean showHoverPreview = previewsOn && isHov && entry.pack != null && cardW >= 180;
            PackPreviewCache.PreviewData preview = null;
            if (showHoverPreview) {
                preview = PackPreviewCache.getOrQueue(entry);
            }

            if (showHoverPreview && preview != null) {
                drawInlineHoverPreview(preview, cardX + 38, top, cardW - 42, cardH);
            } else {
                int textAreaW = Math.max(24, cardW - 44 - (showBtn ? 18 : 0) - badgeList.size() * 13);
                int descAreaW = Math.max(24, cardW - 44 - (showBtn ? 18 : 0));

                String titleText;
                String line1;
                String line2;
                if (bad && isHov) {
                    titleText = I18n.format("resourcePack.incompatible");
                    line1 = PackDeckStyle.trimText(I18n.format("resourcePack.incompatible." + entry.incompatibility()), descAreaW);
                    line2 = "";
                } else {
                    CachedRowText cached = this.rowTextCache.get(entry.id);
                    int widthKey = (textAreaW << 16) ^ descAreaW ^ (showPathInTitle ? 0x10000000 : 0) ^ (stein ? 0x20000000 : 0);
                    if (cached == null || cached.widthKey != widthKey || cached.showBtn != showBtn) {
                        String rawName = showPathInTitle ? entry.id : entry.name();
                        String trimmedTitle = PackDeckStyle.trimText(rawName, textAreaW);
                        String rawDesc = entry.description();
                        String safeDesc = rawDesc != null ? rawDesc.replace('\n', ' ') : "";
                        String l1 = PackDeckStyle.trimText(safeDesc, descAreaW);
                        String l2 = "";
                        if (entry.isFolder() && entry != PackEntry.UP) {
                            l1 = safeDesc;
                        }
                        cached = new CachedRowText(trimmedTitle, l1, l2, widthKey, showBtn);
                        this.rowTextCache.put(entry.id, cached);
                    }
                    titleText = cached.title;
                    line1 = cached.line1;
                    line2 = cached.line2;
                }

                int titleColor = sel ? 0xFFFFFFFF : (bad ? PackDeckStyle.danger() : PackDeckStyle.ink());
                PackDeckStyle.drawText(titleText, cardX + 38, top + 6, titleColor);
                if (!line1.isEmpty()) {
                    PackDeckStyle.drawSmall(line1, cardX + 38, top + 18, PackDeckStyle.muted());
                }
                if (!line2.isEmpty()) {
                    PackDeckStyle.drawSmall(line2, cardX + 38, top + 27, PackDeckStyle.faint());
                }
            }

            if (showBtn) {
                boolean over = isHov && this.folderButtonAt(mouseX, mouseY);
                int bx = cardX + cardW - 19;
                int by = top + 12;
                if (stein) {
                    Render.roundRect(bx, by, 15, 14, 3, over ? Theme.ACCENT_SOFT : 0xFF1A1228);
                    Render.rectOutline(bx, by, 15, 14, 0.7F, over ? Theme.ACCENT : Theme.RULE);
                } else {
                    Render.rect(bx, by, 15, 14, over ? 0xFFFFFFFF : 0xFF606060);
                    Render.rect(bx + 1, by + 1, 13, 12, over ? 0xFF404040 : 0xFF202020);
                }
                Render.image(HAMBURGER_ICON, bx + 3, by + 2, 9, 9);
            }
        }

        Render.unclip();

        if (this.hasScrollbar()) {
            int contentHeight = this.view.size() * ROW_HEIGHT;
            int th = this.thumbHeight();
            int tt = this.y + 3 + (this.scroll * (this.height - 6 - th)) / (contentHeight - this.height);
            int sx = this.x + this.width - SCROLLBAR_WIDTH - 2;
            if (stein) {
                Render.roundRect(sx, tt, SCROLLBAR_WIDTH, th, 1.5F, active ? Theme.ACCENT : Theme.RULE_STRONG);
            } else {
                Render.rect(sx - 2, this.y + 2, 5, this.height - 4, 0xFF000000);
                Render.rect(sx - 2, tt, 5, th, 0xFFC0C0C0);
            }
        }
    }

    /**
     * Draws the exact hover-only in-row Pack Preview matching Screenshot 2026-12-16 220619:
     * - Row 1 (8 sprites): stone, wool, planks_oak, emerald_ore, bucket, golden apple, ender pearl, bow.
     * - Row 2 (9 sprites): diamond sword, diamond pickaxe, iron helmet, flint & steel, 3 hearts, 2 crit stars.
     * - Crisp vertical white divider line.
     * - 4 metadata lines: Res, Animations, Lightmap, Sounds.
     */
    private static void drawInlineHoverPreview(PackPreviewCache.PreviewData data, int startX, int rowTop, int availW, int cardH) {
        int metaW = 68;
        int spriteAreaW = Math.max(80, availW - metaW - 8);
        int gap = 2;
        // Fit 9 bottom sprites cleanly inside spriteAreaW
        int size = Math.min(13, Math.max(8, (spriteAreaW - gap * (PackPreviewCache.BOTTOM_COUNT - 1)) / PackPreviewCache.BOTTOM_COUNT));
        int topY = rowTop + Math.max(3, (cardH - (size * 2 + 3)) / 2);
        int botY = topY + size + 3;

        // Top row (8 sprites)
        for (int i = 0; i < PackPreviewCache.TOP_COUNT; i++) {
            Render.Texture t = data.textures[i];
            int sx = startX + i * (size + gap);
            if (t != null) {
                t.draw(sx, topY, size, size);
            }
        }

        // Bottom row (9 sprites)
        for (int i = 0; i < PackPreviewCache.BOTTOM_COUNT; i++) {
            Render.Texture t = data.textures[PackPreviewCache.TOP_COUNT + i];
            int sx = startX + i * (size + gap);
            if (t != null) {
                t.draw(sx, botY, size, size);
            }
        }

        // White vertical divider line
        int gridEndX = startX + PackPreviewCache.BOTTOM_COUNT * (size + gap) + 2;
        int divX = Math.min(startX + availW - metaW - 4, gridEndX);
        Render.rect(divX, rowTop + 3, 1.5F, cardH - 6, 0xFFFFFFFF);

        // 4 exact metadata lines right beside the divider
        int tx = divX + 5;
        int ty = rowTop + 3;
        int step = 8;

        String resVal = data.res + "x";
        int resColor = data.res <= 16 ? 0xFF55FF55 : (data.res <= 32 ? 0xFF55FFFF : 0xFFFFFF55);
        int okColor = 0xFF55FF55;
        int noColor = 0xFFFF5555;

        if (PackDeckStyle.isStein()) {
            PackDeckStyle.drawSmall("Res:", tx, ty, PackDeckStyle.ink());
            PackDeckStyle.drawSmall(resVal, tx + PackDeckStyle.smallWidth("Res: "), ty, resColor);
            PackDeckStyle.drawSmall("Animations:", tx, ty + step, PackDeckStyle.ink());
            PackDeckStyle.drawSmall(data.animations ? "✓" : "x", tx + PackDeckStyle.smallWidth("Animations: "), ty + step, data.animations ? okColor : noColor);
            PackDeckStyle.drawSmall("Lightmap:", tx, ty + step * 2, PackDeckStyle.ink());
            PackDeckStyle.drawSmall(data.lightmap ? "✓" : "x", tx + PackDeckStyle.smallWidth("Lightmap: "), ty + step * 2, data.lightmap ? okColor : noColor);
            PackDeckStyle.drawSmall("Sounds:", tx, ty + step * 3, PackDeckStyle.ink());
            PackDeckStyle.drawSmall(data.sounds ? "✓" : "x", tx + PackDeckStyle.smallWidth("Sounds: "), ty + step * 3, data.sounds ? okColor : noColor);
        } else {
            FontRenderer fr = Minecraft.getMinecraft().fontRendererObj;
            fr.drawStringWithShadow("Res: ", tx, ty, 0xFFFFFFFF);
            fr.drawStringWithShadow(resVal, tx + fr.getStringWidth("Res: "), ty, resColor);
            fr.drawStringWithShadow("Animations: ", tx, ty + step, 0xFFFFFFFF);
            fr.drawStringWithShadow(data.animations ? "✓" : "x", tx + fr.getStringWidth("Animations: "), ty + step, data.animations ? okColor : noColor);
            fr.drawStringWithShadow("Lightmap: ", tx, ty + step * 2, 0xFFFFFFFF);
            fr.drawStringWithShadow(data.lightmap ? "✓" : "x", tx + fr.getStringWidth("Lightmap: "), ty + step * 2, data.lightmap ? okColor : noColor);
            fr.drawStringWithShadow("Sounds: ", tx, ty + step * 3, 0xFFFFFFFF);
            fr.drawStringWithShadow(data.sounds ? "✓" : "x", tx + fr.getStringWidth("Sounds: "), ty + step * 3, data.sounds ? okColor : noColor);
        }
    }

    /**
     * Floating external card intentionally disabled — preview is rendered cleanly inside the hovered row itself.
     */
    public void drawHoveredPreviewCard(int mx, int my, int screenWidth, int screenHeight) {
        // Rendered inline inside the hovered row to match Screenshot 2026-12-16 220619 exactly.
    }

    private static Render.Texture getPackIconTexture(PackEntry entry) {
        if (entry == null || entry.id == null) return null;
        Render.Texture cached = ICON_CACHE.get(entry.id);
        if (cached != null) return cached;

        int[] pixels = ICON_PIXELS.remove(entry.id);
        if (pixels != null) {
            try {
                Render.Texture tex = Render.texture(ICON_SIZE, ICON_SIZE, false);
                tex.set(0, 0, ICON_SIZE, ICON_SIZE, pixels, 0);
                ICON_CACHE.put(entry.id, tex);
                return tex;
            } catch (Throwable ignored) {
                ICON_MISSING.add(entry.id);
                return null;
            }
        }

        if (!ICON_MISSING.contains(entry.id)) {
            predecodeIconAsync(entry);
        }
        return null;
    }

    private static void decodePixels(String id, File file) {
        try {
            if (file == null || !file.exists()) {
                ICON_MISSING.add(id);
                return;
            }
            BufferedImage img = null;
            if (file.isDirectory()) {
                File iconFile = new File(file, "pack.png");
                if (iconFile.isFile()) img = ImageIO.read(iconFile);
            } else if (file.getName().toLowerCase(Locale.ROOT).endsWith(".zip")) {
                ZipFile zip = new ZipFile(file);
                try {
                    ZipEntry ze = zip.getEntry("pack.png");
                    if (ze != null) {
                        InputStream in = zip.getInputStream(ze);
                        try {
                            img = ImageIO.read(in);
                        } finally {
                            in.close();
                        }
                    }
                } finally {
                    zip.close();
                }
            }
            if (img == null) {
                ICON_MISSING.add(id);
                return;
            }
            BufferedImage scaled = new BufferedImage(ICON_SIZE, ICON_SIZE, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = scaled.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(img, 0, 0, ICON_SIZE, ICON_SIZE, null);
            g.dispose();
            int[] pixels = new int[ICON_SIZE * ICON_SIZE];
            scaled.getRGB(0, 0, ICON_SIZE, ICON_SIZE, pixels, 0, ICON_SIZE);
            ICON_PIXELS.put(id, pixels);
        } catch (Throwable ignored) {
            ICON_MISSING.add(id);
        } finally {
            ICON_PENDING.remove(id);
        }
    }
}
