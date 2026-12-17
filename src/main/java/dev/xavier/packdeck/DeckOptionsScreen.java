package dev.xavier.packdeck;

import dev.xavier.stein.loader.api.Render;
import dev.xavier.stein.loader.api.Theme;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.resources.I18n;
import org.lwjgl.input.Keyboard;

import java.util.ArrayList;
import java.util.List;

public final class DeckOptionsScreen extends GuiScreen {

    private final GuiScreen parent;
    private final PackDeckConfig config = PackDeckConfig.get();
    private final List<OptionRow> rows = new ArrayList<OptionRow>();
    private boolean overlayChanged;

    private static final class OptionRow {
        final String label;
        final Runnable onClick;

        OptionRow(String label, Runnable onClick) {
            this.label = label;
            this.onClick = onClick;
        }
    }

    public DeckOptionsScreen(GuiScreen parent) {
        this.parent = parent;
        rebuildRows();
    }

    private void rebuildRows() {
        rows.clear();
        // Column 1: Overlays & Appearance
        rows.add(toggleRow("Clear Glass", config.clearGlass, () -> {
            config.clearGlass = !config.clearGlass;
            overlayChanged = true;
        }));
        rows.add(toggleRow("Colored String", config.coloredString, () -> {
            config.coloredString = !config.coloredString;
            overlayChanged = true;
        }));
        rows.add(new OptionRow(
                "String Color: " + OverlayPacks.stringColorName(config.coloredStringColor),
                () -> {
                    config.coloredStringColor = (config.coloredStringColor + 1) % OverlayPacks.stringColorCount();
                    overlayChanged = true;
                }));
        rows.add(toggleRow("Transparent Background", config.transparentBackground, () -> {
            config.transparentBackground = !config.transparentBackground;
        }));
        rows.add(toggleRow("Pack Previews", config.packPreviews, () -> {
            config.packPreviews = !config.packPreviews;
        }));
        rows.add(new OptionRow(
                "UI Style: " + (config.steinStyle ? "Stein" : "Minecraft"),
                () -> {
                    config.steinStyle = !config.steinStyle;
                }));

        // Column 2: Behavior
        rows.add(toggleRow(I18n.format("packdeck.options.replace_screen"), config.replaceOriginal, () -> {
            config.replaceOriginal = !config.replaceOriginal;
        }));
        rows.add(toggleRow(I18n.format("packdeck.options.apply_on_close"), config.applyOnClose, () -> {
            config.applyOnClose = !config.applyOnClose;
        }));
        rows.add(toggleRow(I18n.format("packdeck.options.hide_incompatible_warnings"), config.hideIncompatibleWarnings, () -> {
            config.hideIncompatibleWarnings = !config.hideIncompatibleWarnings;
        }));
        rows.add(toggleRow(I18n.format("packdeck.options.folders_locked_by_default"), config.foldersLockedByDefault, () -> {
            config.foldersLockedByDefault = !config.foldersLockedByDefault;
        }));
        rows.add(toggleRow(I18n.format("packdeck.options.remember_last_viewed_profile"), config.rememberLastViewedProfile, () -> {
            config.rememberLastViewedProfile = !config.rememberLastViewedProfile;
        }));
        rows.add(toggleRow(I18n.format("packdeck.options.dev_mode"), config.devMode, () -> {
            config.devMode = !config.devMode;
        }));
    }

    private static OptionRow toggleRow(String title, boolean enabled, Runnable action) {
        return new OptionRow(title + ": " + (enabled ? "ON" : "OFF"), action);
    }

    @Override
    public void initGui() {
        rebuildRows();
        this.buttonList.clear();
        int colW = 166;
        int gap = 10;
        int leftX = this.width / 2 - colW - gap / 2;
        int rightX = this.width / 2 + gap / 2;
        int startY = this.height / 2 - 62;

        // Column 1: Overlays & Appearance (0..5)
        for (int i = 0; i < 6; i++) {
            DeckButton b = new DeckButton(i, leftX, startY + i * 23, colW, 20, rows.get(i).label);
            if (i == 0 && config.clearGlass) b.toggled(true);
            if (i == 1 && config.coloredString) b.toggled(true);
            if (i == 3 && config.transparentBackground) b.toggled(true);
            if (i == 4 && config.packPreviews) b.toggled(true);
            if (i == 5 && config.steinStyle) b.toggled(true);
            this.buttonList.add(b);
        }

        // Column 2: Behavior (6..11)
        for (int i = 6; i < rows.size(); i++) {
            int r = i - 6;
            this.buttonList.add(new DeckButton(i, rightX, startY + r * 23, colW, 20, rows.get(i).label));
        }

        this.buttonList.add(new DeckButton(rows.size(), this.width / 2 - 70, startY + 6 * 23 + 12, 140, 21, I18n.format("gui.done")).accent(true));
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        if (button.id < rows.size()) {
            rows.get(button.id).onClick.run();
            config.save();
            this.initGui();
        } else {
            config.save();
            if (overlayChanged && parent instanceof PackDeckScreen) {
                ((PackDeckScreen) parent).markChanged();
            }
            this.mc.displayGuiScreen(this.parent);
        }
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) {
        if (keyCode == Keyboard.KEY_ESCAPE) {
            this.actionPerformed((GuiButton) this.buttonList.get(rows.size()));
        }
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        PackDeckStyle.drawBackdrop(this.width, this.height);

        int cx = this.width / 2;
        int panelW = 372;
        int panelH = 240;
        int px = cx - panelW / 2;
        int py = this.height / 2 - 104;

        if (PackDeckStyle.isStein()) {
            Render.roundRect(px, py, panelW, panelH, 6, PackDeckStyle.isTransparent() ? 0xE60C0816 : 0xFF0C0816);
            Render.rectOutline(px, py, panelW, panelH, 0.8F, Theme.RULE_STRONG);
            Render.rect(px + 14, py + 29, 24, 1.2F, Theme.ACCENT);
        } else {
            Render.rect(px, py, panelW, panelH, 0xFF000000);
            Render.rect(px + 1, py + 1, panelW - 2, panelH - 2, 0xE6141414);
            Render.rectOutline(px + 1, py + 1, panelW - 2, panelH - 2, 1.0F, 0xFF606060);
        }

        PackDeckStyle.drawTitleLarge("PACKDECK SETTINGS", px + 14, py + 11, PackDeckStyle.ink());
        Render.rect(px + 1, py + 30, panelW - 2, 1, PackDeckStyle.rule());

        int leftX = cx - 166 - 5;
        int rightX = cx + 5;
        PackDeckStyle.drawSmall("Appearance & overlays", leftX, py + 35, PackDeckStyle.muted());
        PackDeckStyle.drawSmall("Behavior", rightX, py + 35, PackDeckStyle.muted());

        if (overlayChanged) {
            PackDeckStyle.drawCenteredSmall("Press Apply or Done to reload overlays", cx, py + 188, PackDeckStyle.accent());
        }

        super.drawScreen(mouseX, mouseY, partialTicks);
    }
}
