package com.example;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.Options;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.network.chat.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * بخش کلاینت ماد DirtHammer 3x3 - افزودن دکمه و صفحه تنظیمات در منوی Options ماینکرفت 26.3
 */
@Environment(EnvType.CLIENT)
public class ExampleModClient implements ClientModInitializer {

    @Override
    public void onInitializeClient() {
        ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
            if (screen instanceof OptionsScreen) {
                Screens.getButtons(screen).add(
                        Button.builder(Component.literal("DirtHammer 3x3..."), button ->
                                client.gui.setScreen(new DirtHammerOptionsScreen(screen, client.options))
                        ).bounds(scaledWidth - 134, 6, 128, 20).build()
                );
            }
        });
    }

    /**
     * صفحه تنظیمات اختصاصی DirtHammer 3x3 داخل منوی Options بازی
     */
    private static class DirtHammerOptionsScreen extends OptionsSubScreen {
        private static final Component TITLE = Component.literal("تنظیمات DirtHammer 3x3");

        DirtHammerOptionsScreen(final Screen lastScreen, final Options options) {
            super(lastScreen, options, TITLE);
        }

        @Override
        protected void addOptions() {
            List<AbstractWidget> widgets = new ArrayList<>();
            widgets.add(
                    CycleButton.onOffBuilder(ExampleMod.isModEnabled())
                            .create(Component.literal("ماد DirtHammer"), (button, value) -> ExampleMod.setModEnabled(value))
            );
            this.list.addSmall(widgets);
        }
    }
}
