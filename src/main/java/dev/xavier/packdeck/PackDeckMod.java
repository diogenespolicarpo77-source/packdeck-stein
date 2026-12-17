package dev.xavier.packdeck;

import dev.xavier.stein.loader.api.ModContext;
import dev.xavier.stein.loader.api.SteinMod;
import dev.xavier.stein.loader.api.event.Events;
import dev.xavier.stein.loader.api.event.GameStopping;
import dev.xavier.stein.loader.api.event.ScreenOpen;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiScreenResourcePacks;

import java.io.File;
import java.lang.reflect.Field;

public final class PackDeckMod implements SteinMod {

    private final ModContext ctx = ModContext.of(this);
    private Field parentScreenField;
    private boolean parentFieldLookedUp;

    public PackDeckMod() {
        File dir = ctx.folder();
        PackDeckConfig.init(dir);
        PackDeckMetaConfig.init(dir);
        OverlayPacks.init(dir);

        // Pre-warm pack index & icons on a background daemon thread for 0ms instant open
        PackDeckScreen.prewarmAsync();

        Events.on(ScreenOpen.class, this::onScreenOpen);
        Events.on(GameStopping.class, e -> {
            PackDeckConfig.get().save();
            PackDeckMetaConfig.save();
        });
    }

    private void onScreenOpen(ScreenOpen event) {
        GuiScreen next = event.screen();
        if (next == null) {
            PackDeckScreen.clearBypass();
            return;
        }
        if (next.getClass() == GuiScreenResourcePacks.class
                && !PackDeckScreen.isBypassed(next)
                && PackDeckConfig.get().replaceOriginal) {
            GuiScreen parent = extractParent((GuiScreenResourcePacks) next, event.current());
            event.screen(new PackDeckScreen(parent));
        }
    }

    private GuiScreen extractParent(GuiScreenResourcePacks screen, GuiScreen fallback) {
        if (!parentFieldLookedUp) {
            parentFieldLookedUp = true;
            for (Field f : GuiScreenResourcePacks.class.getDeclaredFields()) {
                if (GuiScreen.class.isAssignableFrom(f.getType())) {
                    f.setAccessible(true);
                    parentScreenField = f;
                    break;
                }
            }
        }
        if (parentScreenField != null) {
            try {
                Object val = parentScreenField.get(screen);
                if (val instanceof GuiScreen) return (GuiScreen) val;
            } catch (Throwable ignored) {
            }
        }
        return fallback;
    }
}
