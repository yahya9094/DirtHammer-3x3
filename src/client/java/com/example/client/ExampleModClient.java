package com.example;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsScreen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/**
 * بخش کلاینت ماد DirtHammer 3x3 - افزودن دکمه و صفحه تنظیمات در منوی Options ماینکرفت 26.3
 */
@Environment(EnvType.CLIENT)
public class ExampleModClient implements ClientModInitializer {

    @Override
    public void onInitializeClient() {
        // اگر بخش یکپارچه My Mod نصب باشد، دکمه تکراری در Options ساخته نمی‌شود
        if (FabricLoader.getInstance().isModLoaded("mymod")) {
            return;
        }

        ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
            if (screen instanceof OptionsScreen) {
                // در Fabric API 26.3 نام متد getButtons به getWidgets تغییر کرده است
                Screens.getWidgets(screen).add(
                        Button.builder(Component.literal("DirtHammer 3x3..."), button ->
                                client.gui.setScreen(new DirtHammerOptionsScreen(screen))
                        ).bounds(scaledWidth - 134, 6, 128, 20).build()
                );
            }
        });
    }

    /**
     * صفحه تنظیمات اختصاصی DirtHammer 3x3 داخل منوی Options بازی
     */
    private static class DirtHammerOptionsScreen extends Screen {
        private final Screen lastScreen;

        DirtHammerOptionsScreen(Screen lastScreen) {
            super(Component.literal("تنظیمات DirtHammer 3x3"));
            this.lastScreen = lastScreen;
        }

        @Override
        protected void init() {
            this.addRenderableWidget(
                    CycleButton.onOffBuilder(ExampleMod.isModEnabled())
                            .create(
                                    this.width / 2 - 110,
                                    this.height / 2 - 15,
                                    220,
                                    20,
                                    Component.literal("ماد DirtHammer 3x3"),
                                    (button, value) -> ExampleMod.setModEnabled(value)
                            )
            );

            this.addRenderableWidget(
                    Button.builder(CommonComponents.GUI_DONE, button -> this.onClose())
                            .bounds(this.width / 2 - 100, this.height - 30, 200, 20)
                            .build()
            );
        }

        @Override
        public void onClose() {
            if (this.minecraft != null) {
                this.minecraft.gui.setScreen(this.lastScreen);
            }
        }
    }
}
