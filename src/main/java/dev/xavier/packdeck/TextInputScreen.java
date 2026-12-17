package dev.xavier.packdeck;

import dev.xavier.stein.loader.api.Render;
import dev.xavier.stein.loader.api.Theme;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.resources.I18n;
import org.lwjgl.input.Keyboard;

import java.util.function.Consumer;

public final class TextInputScreen extends GuiScreen {

    private final GuiScreen parent;
    private final String title;
    private final Consumer<String> onDone;
    private final boolean allowEmpty;
    private String text;
    private GuiTextField field;

    public TextInputScreen(GuiScreen parent, String title, String initial, Consumer<String> onDone) {
        this(parent, title, initial, false, onDone);
    }

    public TextInputScreen(GuiScreen parent, String title, String initial, boolean allowEmpty, Consumer<String> onDone) {
        this.parent = parent;
        this.title = title;
        this.text = initial != null ? initial : "";
        this.allowEmpty = allowEmpty;
        this.onDone = onDone;
    }

    @Override
    public void initGui() {
        Keyboard.enableRepeatEvents(true);
        this.field = new GuiTextField(0, this.fontRendererObj, this.width / 2 - 106, this.height / 2 - 8, 212, 14);
        this.field.setEnableBackgroundDrawing(false);
        this.field.setMaxStringLength(512);
        this.field.setText(this.text);
        this.field.setTextColor(0xFFE8E2F5);
        this.field.setFocused(true);

        this.buttonList.clear();
        this.buttonList.add(new DeckButton(0, this.width / 2 - 110, this.height / 2 + 16, 106, 20, I18n.format("gui.done")).accent(true));
        this.buttonList.add(new DeckButton(1, this.width / 2 + 4, this.height / 2 + 16, 106, 20, I18n.format("gui.cancel")));
    }

    @Override
    public void onGuiClosed() {
        Keyboard.enableRepeatEvents(false);
    }

    @Override
    protected void actionPerformed(GuiButton button) {
        String result = this.field.getText().trim();
        if (button.id == 0 && (this.allowEmpty || !result.isEmpty())) {
            this.onDone.accept(result);
        }
        this.mc.displayGuiScreen(this.parent);
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) {
        if (keyCode == Keyboard.KEY_RETURN || keyCode == Keyboard.KEY_NUMPADENTER) {
            this.actionPerformed((GuiButton) this.buttonList.get(0));
        } else if (keyCode == Keyboard.KEY_ESCAPE) {
            this.actionPerformed((GuiButton) this.buttonList.get(1));
        } else {
            this.field.textboxKeyTyped(typedChar, keyCode);
            this.text = this.field.getText();
        }
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) {
        super.mouseClicked(mouseX, mouseY, mouseButton);
        this.field.mouseClicked(mouseX, mouseY, mouseButton);
    }

    @Override
    public void updateScreen() {
        this.field.updateCursorCounter();
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        PackDeckStyle.drawBackdrop(this.width, this.height);
        int cx = this.width / 2;
        int cy = this.height / 2;
        if (PackDeckStyle.isStein()) {
            Render.roundRect(cx - 126, cy - 44, 252, 92, 6, PackDeckStyle.isTransparent() ? 0xE60C0816 : 0xFF0C0816);
            Render.rectOutline(cx - 126, cy - 44, 252, 92, 0.8F, Theme.RULE_STRONG);
            Render.roundRect(cx - 112, cy - 13, 224, 20, 4, 0xFF0E0919);
            Render.rectOutline(cx - 112, cy - 13, 224, 20, 0.7F, this.field.isFocused() ? Theme.ACCENT : Theme.RULE);
        } else {
            Render.rect(cx - 126, cy - 44, 252, 92, 0xFF000000);
            Render.rect(cx - 125, cy - 43, 250, 90, 0xE6141414);
            Render.rect(cx - 112, cy - 13, 224, 20, this.field.isFocused() ? 0xFFFFFFFF : 0xFF808080);
            Render.rect(cx - 111, cy - 12, 222, 18, 0xFF000000);
        }

        PackDeckStyle.drawCenteredTitle(this.title, cx, cy - 32, PackDeckStyle.ink());
        this.field.drawTextBox();
        super.drawScreen(mouseX, mouseY, partialTicks);
    }
}
