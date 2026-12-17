package dev.xavier.packdeck;

import dev.xavier.stein.loader.api.Render;
import dev.xavier.stein.loader.api.Theme;
import dev.xavier.stein.loader.api.Typeface;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;

/**
 * Dual visual system:
 * - Stein Style: official Stein Loader Theme colors, Typeface.TITLE / TEXT / MONO, pure rounded pill switches.
 * - Minecraft Style: authentic vanilla MC 1.8.9 pixel font, dirt/truly translucent backdrop, beveled stone buttons.
 */
public final class PackDeckStyle {

    private static final String OPTIONS_BG = "minecraft:textures/gui/options_background.png";

    private PackDeckStyle() {}

    public static boolean isStein() {
        return PackDeckConfig.get().steinStyle;
    }

    public static boolean isTransparent() {
        return PackDeckConfig.get().transparentBackground;
    }

    // ---- Colors ----

    public static int bgTop() {
        if (isStein()) return isTransparent() ? 0x450A0614 : Theme.BACKGROUND;
        return isTransparent() ? 0x48000000 : 0xFF101010;
    }

    public static int bgBottom() {
        if (isStein()) return isTransparent() ? 0x62110A22 : 0xFF0E091A;
        return isTransparent() ? 0x5E000000 : 0xFF101010;
    }

    public static int chromeBg() {
        if (isStein()) return isTransparent() ? 0x660A0614 : 0xFF0D0819;
        return isTransparent() ? 0x44000000 : 0xCC000000;
    }

    public static int panelBg() {
        if (isStein()) return isTransparent() ? 0x4D090512 : 0xFF0C0816;
        return isTransparent() ? 0x38000000 : 0xAA000000;
    }

    public static int searchBg() {
        if (isStein()) return isTransparent() ? 0x550A0614 : 0xFF0E0919;
        return isTransparent() ? 0x44000000 : 0xFF000000;
    }

    public static int rule() {
        return isStein() ? Theme.RULE : 0xFF404040;
    }

    public static int ruleStrong() {
        return isStein() ? Theme.RULE_STRONG : 0xFF808080;
    }

    public static int accent() {
        return isStein() ? Theme.ACCENT : 0xFF55FF55;
    }

    public static int accentSoft() {
        return isStein() ? Theme.ACCENT_SOFT : 0x33FFFFFF;
    }

    public static int ink() {
        return isStein() ? Theme.INK : 0xFFFFFFFF;
    }

    public static int muted() {
        return isStein() ? Theme.MUTED : 0xFFAAAAAA;
    }

    public static int faint() {
        return isStein() ? Theme.FAINT : 0xFF707070;
    }

    public static int ok() {
        return isStein() ? Theme.OK : 0xFF55FF55;
    }

    public static int danger() {
        return isStein() ? Theme.DANGER : 0xFFFF5555;
    }

    // ---- Typography helpers ----

    public static void drawTitle(String text, float x, float y, int color) {
        if (isStein()) {
            Render.text(text, x, y - 1, color, Typeface.TITLE, 11.0F);
        } else {
            Minecraft.getMinecraft().fontRendererObj.drawStringWithShadow(text, (int) x, (int) y, color);
        }
    }

    public static void drawTitleLarge(String text, float x, float y, int color) {
        if (isStein()) {
            Render.text(text, x, y - 2, color, Typeface.TITLE, 14.0F);
        } else {
            Minecraft.getMinecraft().fontRendererObj.drawStringWithShadow(text, (int) x, (int) y, color);
        }
    }

    public static void drawText(String text, float x, float y, int color) {
        if (isStein()) {
            Render.text(text, x, y - 0.5F, color, Typeface.TEXT, 8.8F);
        } else {
            Minecraft.getMinecraft().fontRendererObj.drawStringWithShadow(text, (int) x, (int) y, color);
        }
    }

    public static void drawSmall(String text, float x, float y, int color) {
        if (isStein()) {
            Render.text(text, x, y, color, Typeface.TEXT, 7.6F);
        } else {
            Minecraft.getMinecraft().fontRendererObj.drawStringWithShadow(text, (int) x, (int) y, color);
        }
    }

    public static void drawMono(String text, float x, float y, int color) {
        if (isStein()) {
            Render.text(text, x, y, color, Typeface.MONO, 7.6F);
        } else {
            Minecraft.getMinecraft().fontRendererObj.drawStringWithShadow(text, (int) x, (int) y, color);
        }
    }

    public static void drawCenteredText(String text, float cx, float y, int color) {
        float w = textWidth(text);
        drawText(text, cx - w / 2.0F, y, color);
    }

    public static void drawCenteredTitle(String text, float cx, float y, int color) {
        float w = titleWidth(text);
        drawTitle(text, cx - w / 2.0F, y, color);
    }

    public static void drawCenteredSmall(String text, float cx, float y, int color) {
        float w = smallWidth(text);
        drawSmall(text, cx - w / 2.0F, y, color);
    }

    public static int textWidth(String text) {
        if (text == null || text.isEmpty()) return 0;
        if (isStein()) return Math.round(Render.textWidth(text, Typeface.TEXT, 8.8F));
        return Minecraft.getMinecraft().fontRendererObj.getStringWidth(text);
    }

    public static int titleWidth(String text) {
        if (text == null || text.isEmpty()) return 0;
        if (isStein()) return Math.round(Render.textWidth(text, Typeface.TITLE, 11.0F));
        return Minecraft.getMinecraft().fontRendererObj.getStringWidth(text);
    }

    public static int smallWidth(String text) {
        if (text == null || text.isEmpty()) return 0;
        if (isStein()) return Math.round(Render.textWidth(text, Typeface.TEXT, 7.6F));
        return Minecraft.getMinecraft().fontRendererObj.getStringWidth(text);
    }

    public static int monoWidth(String text) {
        if (text == null || text.isEmpty()) return 0;
        if (isStein()) return Math.round(Render.textWidth(text, Typeface.MONO, 7.6F));
        return Minecraft.getMinecraft().fontRendererObj.getStringWidth(text);
    }

    public static String trimText(String text, int maxWidth) {
        if (text == null || text.isEmpty()) return "";
        if (textWidth(text) <= maxWidth) return text;
        if (isStein()) {
            String ellipsis = "...";
            int ew = textWidth(ellipsis);
            int target = Math.max(4, maxWidth - ew);
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < text.length(); i++) {
                char c = text.charAt(i);
                if (c == '\u00a7' && i + 1 < text.length()) {
                    sb.append(c).append(text.charAt(++i));
                    continue;
                }
                String next = sb.toString() + c;
                if (textWidth(next) > target) break;
                sb.append(c);
            }
            return sb.toString() + ellipsis;
        }
        FontRenderer fr = Minecraft.getMinecraft().fontRendererObj;
        return fr.trimStringToWidth(text, Math.max(8, maxWidth - fr.getStringWidth("..."))) + "...";
    }

    // ---- Surface & Backdrop helpers ----

    public static void drawBackdrop(int width, int height) {
        if (!isStein() && !isTransparent()) {
            float tile = 32.0F;
            for (float y = 0; y < height; y += tile) {
                for (float x = 0; x < width; x += tile) {
                    Render.image(OPTIONS_BG, x, y, tile, tile, 0, 0, 1, 1, 0xFF404040);
                }
            }
            Render.rect(0, 0, width, height, 0x44000000);
        } else {
            Render.gradient(0, 0, width, height, bgTop(), bgBottom(), false);
        }
    }

    public static void drawTogglePill(float x, float y, float w, float h, boolean on) {
        if (isStein()) {
            // Pure rounded pill switch — ZERO rectangular outline
            float radius = h / 2.0F;
            int border = on ? 0xFFA78BFA : Theme.RULE_STRONG;
            int fill = on ? Theme.ACCENT : 0xFF282035;
            Render.roundRect(x, y, w, h, radius, border);
            Render.roundRect(x + 0.9F, y + 0.9F, w - 1.8F, h - 1.8F, Math.max(1.0F, radius - 0.9F), fill);
            float knob = h - 3.6F;
            float kx = on ? (x + w - knob - 1.8F) : (x + 1.8F);
            Render.roundRect(kx, y + 1.8F, knob, knob, knob / 2.0F, on ? 0xFFFFFFFF : 0xFFB8B0C8);
        } else {
            // Classic Minecraft / Lunar Client style ON/OFF badge
            int fill = on ? 0xFF3E8E41 : 0xFF6B2D2D;
            int border = on ? 0xFF55FF55 : 0xFFFF5555;
            Render.rect(x, y, w, h, border);
            Render.rect(x + 1, y + 1, w - 2, h - 2, fill);
            String label = on ? "ON" : "OFF";
            FontRenderer fr = Minecraft.getMinecraft().fontRendererObj;
            int lw = fr.getStringWidth(label);
            fr.drawStringWithShadow(label, (int) (x + (w - lw) / 2.0F), (int) (y + (h - 7) / 2.0F), 0xFFFFFFFF);
        }
    }
}
