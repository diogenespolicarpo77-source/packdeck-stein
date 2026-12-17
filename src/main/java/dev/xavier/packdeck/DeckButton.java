package dev.xavier.packdeck;

import dev.xavier.stein.loader.api.Render;
import dev.xavier.stein.loader.api.Theme;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiButton;

public final class DeckButton extends GuiButton {

    private boolean accent;
    private boolean toggled;
    private boolean flat;

    public DeckButton(int id, int x, int y, int width, int height, String label) {
        super(id, x, y, width, height, label);
    }

    public DeckButton accent(boolean accent) {
        this.accent = accent;
        return this;
    }

    public DeckButton toggled(boolean toggled) {
        this.toggled = toggled;
        return this;
    }

    public DeckButton flat(boolean flat) {
        this.flat = flat;
        return this;
    }

    @Override
    public void drawButton(Minecraft mc, int mouseX, int mouseY) {
        if (!this.visible) return;
        this.hovered = mouseX >= this.xPosition
                && mouseY >= this.yPosition
                && mouseX < this.xPosition + this.width
                && mouseY < this.yPosition + this.height;

        if (PackDeckStyle.isStein()) {
            drawStein(mouseX, mouseY);
        } else {
            drawMinecraft(mc);
        }
    }

    private void drawStein(int mouseX, int mouseY) {
        int bg;
        int border;
        int textColor;

        if (!this.enabled) {
            bg = flat ? 0x00000000 : 0x44160F24;
            border = flat ? 0x00000000 : Theme.RULE;
            textColor = Theme.FAINT;
        } else if (accent) {
            bg = this.hovered ? 0xFF8F6BFF : Theme.ACCENT;
            border = this.hovered ? 0xFFB096FF : 0xFF916BFF;
            textColor = 0xFFFFFFFF;
        } else if (toggled) {
            bg = this.hovered ? 0x387C4FFF : Theme.ACCENT_SOFT;
            border = this.hovered ? 0xAA8F6BFF : 0x777C4FFF;
            textColor = Theme.INK;
        } else if (flat) {
            bg = this.hovered ? Theme.ACCENT_SOFT : 0x00000000;
            border = this.hovered ? Theme.RULE_STRONG : 0x00000000;
            textColor = this.hovered ? Theme.INK : Theme.MUTED;
        } else {
            bg = this.hovered ? 0xFF1F1633 : 0xCC140E22;
            border = this.hovered ? Theme.RULE_STRONG : Theme.RULE;
            textColor = this.hovered ? 0xFFFFFFFF : Theme.INK;
        }

        if ((border >>> 24) != 0) {
            Render.roundRect(this.xPosition, this.yPosition, this.width, this.height, 4, bg);
            Render.rectOutline(this.xPosition, this.yPosition, this.width, this.height, 0.7F, border);
        } else if ((bg >>> 24) != 0) {
            Render.roundRect(this.xPosition, this.yPosition, this.width, this.height, 4, bg);
        }

        if (this.displayString != null && !this.displayString.isEmpty()) {
            float cy = this.yPosition + (this.height - 9) / 2.0F;
            PackDeckStyle.drawCenteredText(this.displayString, this.xPosition + this.width / 2.0F, cy, textColor);
        }
    }

    private void drawMinecraft(Minecraft mc) {
        int x = this.xPosition;
        int y = this.yPosition;
        int w = this.width;
        int h = this.height;

        int fill;
        int topBevel;
        int botBevel;
        int textColor;

        if (!this.enabled) {
            fill = 0xFF282828;
            topBevel = 0xFF3A3A3A;
            botBevel = 0xFF1A1A1A;
            textColor = 0xFFA0A0A0;
        } else if (this.hovered) {
            fill = accent ? 0xFF4D6B4D : (toggled ? 0xFF4A6B4A : 0xFF6B77A8);
            topBevel = accent ? 0xFF70A070 : 0xFFA8B5E0;
            botBevel = accent ? 0xFF2E422E : 0xFF3B4470;
            textColor = 0xFFFFFFA0;
        } else {
            fill = accent ? 0xFF3D5A3D : (toggled ? 0xFF3E6340 : 0xFF6A6A6A);
            topBevel = accent ? 0xFF5D8A5D : 0xFF9C9C9C;
            botBevel = accent ? 0xFF263B26 : 0xFF3D3D3D;
            textColor = 0xFFE0E0E0;
        }

        if (flat && !this.hovered && !toggled) {
            // Subtle flat icon buttons in Minecraft style rail
            return;
        }

        // Authentic MC 1.8.9 beveled stone button
        Render.rect(x, y, w, h, 0xFF000000);
        Render.rect(x + 1, y + 1, w - 2, h - 2, fill);
        Render.rect(x + 1, y + 1, w - 2, 1, topBevel);
        Render.rect(x + 1, y + 1, 1, h - 2, topBevel);
        Render.rect(x + 1, y + h - 2, w - 2, 1, botBevel);
        Render.rect(x + w - 2, y + 1, 1, h - 2, botBevel);

        if (this.displayString != null && !this.displayString.isEmpty()) {
            this.drawCenteredString(
                    mc.fontRendererObj,
                    this.displayString,
                    x + w / 2,
                    y + (h - 8) / 2,
                    textColor);
        }
    }
}
