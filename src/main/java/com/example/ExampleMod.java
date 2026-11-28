package com.example;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LevelEvent;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.io.InputStream;
import java.io.OutputStream;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;

/**
 * ماد DirtHammer 3x3 - ارتقای کلنگ و بیل با خاک در انویل برای حفاری ۳×۳ (نسخه 26.3 فابریک)
 */
public class ExampleMod implements ModInitializer {

    private static final String UPGRADE_KEY = "dirt_3x3_upgraded";
    private static final String LORE_TEXT = "★ حفاری 3×3 (ارتقا یافته با خاک)";
    private static final Path CONFIG_PATH = FabricLoader.getInstance().getConfigDir().resolve("dirthammer.properties");

    // بلاک‌های کاربردی، ایستگاه‌های کاری و خاص که نباید باعث حفاری ۳×۳ شوند یا در اثر ۳×۳ شکسته شوند
    private static final Set<String> EXCLUDED_BLOCK_PATHS = Set.of(
            "stonecutter", "grindstone", "smithing_table", "cartography_table",
            "loom", "crafting_table", "fletching_table",
            "lodestone", "respawn_anchor", "composter",
            "piston", "sticky_piston", "piston_head", "moving_piston",
            "observer", "redstone_lamp", "lever", "lightning_rod",
            "lantern", "soul_lantern", "chain", "iron_chain", "iron_bars",
            "pointed_dripstone", "budding_amethyst", "amethyst_cluster",
            "large_amethyst_bud", "medium_amethyst_bud", "small_amethyst_bud",
            "dirt_path", "farmland", "dragon_egg", "turtle_egg", "sniffer_egg"
    );

    // وضعیت فعال یا غیرفعال بودن ماد (ذخیره در فایل تنظیمات)
    private static volatile boolean modEnabled = true;

    // جلوگیری از حلقه بی‌نهایت هنگام شکستن ۸ بلاک اطراف
    private static final Set<UUID> ACTIVE_MINERS = new HashSet<>();

    // ذخیره دقیق جهتی که بازیکن به بلاک ضربه زده تا صفحه ۳×۳ همیشه دقیق باشد
    private static final Map<UUID, Direction> LAST_HIT_FACE = new HashMap<>();

    // کش کردن فیلدهای انویل برای مصرف دقیق ۱ عدد خاک و پشتیبانی از تغییر نام
    private static Field anvilRepairItemCountCostField;
    private static Field anvilItemNameField;

    static {
        try {
            anvilRepairItemCountCostField = AnvilMenu.class.getDeclaredField("repairItemCountCost");
            anvilRepairItemCountCostField.setAccessible(true);
        } catch (Exception ignored) {
            anvilRepairItemCountCostField = null;
        }

        try {
            anvilItemNameField = AnvilMenu.class.getDeclaredField("itemName");
            anvilItemNameField.setAccessible(true);
        } catch (Exception ignored) {
            anvilItemNameField = null;
        }
    }

    @Override
    public void onInitialize() {
        // بارگذاری وضعیت روشن/خاموش ماد از فایل تنظیمات
        loadConfig();

        // همگام‌سازی مجدد تنظیمات هنگام ورود به دنیا (در صورت تغییر از منوی اصلی در My Mod)
        ServerLifecycleEvents.SERVER_STARTING.register(server -> loadConfig());

        // دستور کمکی /dirthammer در چت برای روشن و خاموش کردن سریع ماد
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
            dispatcher.register(Commands.literal("dirthammer")
                    .then(Commands.literal("on").executes(ctx -> {
                        setModEnabled(true);
                        ctx.getSource().sendSuccess(() -> Component.literal("ماد DirtHammer 3x3 روشن شد.").withStyle(ChatFormatting.GREEN), false);
                        return 1;
                    }))
                    .then(Commands.literal("off").executes(ctx -> {
                        setModEnabled(false);
                        ctx.getSource().sendSuccess(() -> Component.literal("ماد DirtHammer 3x3 خاموش شد.").withStyle(ChatFormatting.RED), false);
                        return 1;
                    }))
                    .executes(ctx -> {
                        boolean next = !isModEnabled();
                        setModEnabled(next);
                        ctx.getSource().sendSuccess(() -> Component.literal(next ? "ماد DirtHammer 3x3 روشن شد." : "ماد DirtHammer 3x3 خاموش شد.")
                                .withStyle(next ? ChatFormatting.GREEN : ChatFormatting.RED), false);
                        return 1;
                    }));
        });

        // ۱. مدیریت ترکیب کلنگ/بیل + خاک داخل انویل (Anvil)
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (!isModEnabled()) {
                return;
            }
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                if (player.containerMenu instanceof AnvilMenu anvilMenu) {
                    handleAnvilUpgrade(anvilMenu);
                }
            }
        });

        // ۲. ثبت دقیق وجه (Face) بلاکی که بازیکن در حال کندن آن است
        AttackBlockCallback.EVENT.register((player, level, hand, pos, direction) -> {
            if (!level.isClientSide() && player != null && direction != null) {
                LAST_HIT_FACE.put(player.getUUID(), direction);
            }
            return InteractionResult.PASS;
        });

        // ۳. اجرای حفاری ۳×۳ پس از کنده شدن بلاک مرکزی
        PlayerBlockBreakEvents.AFTER.register((level, player, pos, centerState, blockEntity) -> {
            if (level.isClientSide() || !(player instanceof ServerPlayer serverPlayer)) {
                return;
            }

            UUID playerId = serverPlayer.getUUID();

            // جلوگیری از اجرای مجدد روی بلاک‌های فرعی
            if (ACTIVE_MINERS.contains(playerId)) {
                return;
            }

            Direction hitFace = LAST_HIT_FACE.remove(playerId);

            // اگر ماد از بخش تنظیمات خاموش شده باشد، فقط همان ۱ بلاک عادی کنده می‌شود
            if (!isModEnabled()) {
                return;
            }

            // اگر بازیکن دکمه Shift را نگه دارد، فقط همان ۱ بلاک عادی کنده می‌شود
            if (serverPlayer.isShiftKeyDown()) {
                return;
            }

            ItemStack tool = serverPlayer.getMainHandItem();
            if (!isSupportedTool(tool) || !has3x3Upgrade(tool)) {
                return;
            }

            // اگر بلاک اصلی اصلاً مربوط به این ابزار نبوده (مثلاً با کلنگ خاک کنده)، ۳×۳ فعال نشود
            if (!canToolMineBlock(tool, centerState)) {
                return;
            }

            // تشخیص دقیق جهت سطح در صورت نبودن اطلاعات ضربه
            if (hitFace == null) {
                hitFace = resolveFallbackFace(serverPlayer);
            }

            ACTIVE_MINERS.add(playerId);
            try {
                mine3x3Area(level, serverPlayer, pos, centerState, hitFace, tool);
            } finally {
                ACTIVE_MINERS.remove(playerId);
            }
        });

        // ۴. پاکسازی حافظه هنگام خروج بازیکن از سرور/دنیا
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            UUID id = handler.player.getUUID();
            ACTIVE_MINERS.remove(id);
            LAST_HIT_FACE.remove(id);
        });
    }

    /**
     * منطق ترکیب ابزار با خاک در انویل + حفظ ارتقا هنگام تعمیر دو ابزار با هم
     */
    private static void handleAnvilUpgrade(AnvilMenu anvilMenu) {
        ItemStack leftSlot = anvilMenu.getSlot(0).getItem();
        ItemStack rightSlot = anvilMenu.getSlot(1).getItem();
        ItemStack resultSlot = anvilMenu.getSlot(2).getItem();

        // حالت اول: کلنگ یا بیل در خانه اول + خاک (Dirt) در خانه دوم انویل
        if (isSupportedTool(leftSlot) && rightSlot.is(Items.DIRT) && !has3x3Upgrade(leftSlot)) {
            String customName = getAnvilItemName(anvilMenu);
            String currentHoverName = leftSlot.getHoverName().getString();
            boolean isRenamed = customName != null && !customName.isBlank() && !customName.equals(currentHoverName);
            int expectedCost = isRenamed ? 2 : 1;

            // تعیین نام خودکار برای ابزار ارتقایافته (اگر بازیکن نام دلخواه تایپ نکرده باشد)
            String expectedName;
            if (isRenamed) {
                expectedName = customName.trim();
            } else if (leftSlot.has(DataComponents.CUSTOM_NAME)) {
                expectedName = currentHoverName.endsWith("[3×3]") ? currentHoverName : currentHoverName + " [3×3]";
            } else if (leftSlot.is(ItemTags.PICKAXES)) {
                expectedName = "کلنگ حفاری 3×3";
            } else {
                expectedName = "بیل حفاری 3×3";
            }

            String currentResultName = resultSlot.has(DataComponents.CUSTOM_NAME)
                    ? resultSlot.getHoverName().getString()
                    : null;

            boolean needsUpdate = resultSlot.isEmpty()
                    || !has3x3Upgrade(resultSlot)
                    || anvilMenu.getCost() != expectedCost
                    || !expectedName.equals(currentResultName);

            if (needsUpdate) {
                ItemStack upgraded = leftSlot.copy();
                apply3x3Upgrade(upgraded);

                if (isRenamed) {
                    upgraded.set(DataComponents.CUSTOM_NAME, Component.literal(expectedName));
                } else {
                    upgraded.set(DataComponents.CUSTOM_NAME, Component.literal(expectedName).withStyle(ChatFormatting.GOLD));
                }

                anvilMenu.getSlot(2).set(upgraded);
                anvilMenu.setData(0, expectedCost);
                setAnvilRepairItemCountCost(anvilMenu, 1);
                anvilMenu.broadcastChanges();
            }
            return;
        }

        // حالت دوم: تعمیر یا ترکیب دو کلنگ/بیل در انویل که حداقل یکی از آن‌ها ارتقای ۳×۳ دارد
        if (isSupportedTool(leftSlot) && isSupportedTool(rightSlot)
                && (has3x3Upgrade(leftSlot) || has3x3Upgrade(rightSlot))) {
            if (!resultSlot.isEmpty() && !has3x3Upgrade(resultSlot)) {
                ItemStack fixedResult = resultSlot.copy();
                apply3x3Upgrade(fixedResult);
                anvilMenu.getSlot(2).set(fixedResult);
                anvilMenu.broadcastChanges();
            }
        }
    }

    /**
     * اعمال تگ ارتقا، درخشش و متن توضیح روی کلنگ یا بیل
     */
    private static void apply3x3Upgrade(ItemStack stack) {
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> tag.putBoolean(UPGRADE_KEY, true));
        stack.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);

        ItemLore currentLore = stack.getOrDefault(DataComponents.LORE, ItemLore.EMPTY);
        boolean alreadyHasLore = false;
        for (Component line : currentLore.lines()) {
            if (line.getString().equals(LORE_TEXT)) {
                alreadyHasLore = true;
                break;
            }
        }

        if (!alreadyHasLore) {
            List<Component> newLines = new ArrayList<>(currentLore.lines());
            newLines.add(Component.literal(LORE_TEXT).withStyle(ChatFormatting.GREEN));
            stack.set(DataComponents.LORE, new ItemLore(newLines));
        }
    }

    /**
     * تنظیم تعداد آیتم مصرفی از خانه دوم انویل (فقط ۱ عدد خاک کم شود نه کل استک)
     */
    private static void setAnvilRepairItemCountCost(AnvilMenu menu, int count) {
        if (anvilRepairItemCountCostField != null) {
            try {
                anvilRepairItemCountCostField.setInt(menu, count);
            } catch (Exception ignored) {
            }
        }
    }

    /**
     * خواندن نام جدید تایپ‌شده در انویل
     */
    private static String getAnvilItemName(AnvilMenu menu) {
        if (anvilItemNameField != null) {
            try {
                Object val = anvilItemNameField.get(menu);
                return val instanceof String str ? str : null;
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    /**
     * تشخیص وجه بلاک با Raycast در صورتی که رویداد ضربه ثبت نشده باشد
     */
    private static Direction resolveFallbackFace(ServerPlayer player) {
        HitResult hit = player.pick(player.blockInteractionRange(), 0.0f, false);
        if (hit instanceof BlockHitResult blockHit && hit.getType() == HitResult.Type.BLOCK) {
            return blockHit.getDirection();
        }
        return Direction.orderedByNearest(player)[0].getOpposite();
    }

    /**
     * کندن ۸ بلاک اطراف مرکز در صفحه ۳×۳ مطابق با وجه ضربه‌خورده
     */
    private static void mine3x3Area(Level level, ServerPlayer player, BlockPos centerPos,
                                    BlockState centerState, Direction hitFace, ItemStack tool) {
        float centerHardness = centerState.getDestroySpeed(level, centerPos);

        for (int a = -1; a <= 1; a++) {
            for (int b = -1; b <= 1; b++) {
                // بلاک مرکزی قبلاً شکسته شده است
                if (a == 0 && b == 0) {
                    continue;
                }

                // اگر در حالت Survival دوام ابزار تمام شد و شکست، بلافاصله متوقف شو
                if (!player.isCreative() && (tool.isEmpty() || !isSupportedTool(tool))) {
                    return;
                }

                BlockPos targetPos;
                if (hitFace.getAxis() == Direction.Axis.Y) {
                    // ضربه به سقف یا کف (UP / DOWN) -> صفحه افقی X و Z
                    targetPos = centerPos.offset(a, 0, b);
                } else if (hitFace.getAxis() == Direction.Axis.Z) {
                    // ضربه به دیوار شمالی یا جنوبی (NORTH / SOUTH) -> صفحه عمودی X و Y
                    targetPos = centerPos.offset(a, b, 0);
                } else {
                    // ضربه به دیوار شرقی یا غربی (EAST / WEST) -> صفحه عمودی Y و Z
                    targetPos = centerPos.offset(0, b, a);
                }

                // احترام به محدوده محافظت‌شده اسپاون و مرز دنیا
                if (!level.mayInteract(player, targetPos)) {
                    continue;
                }

                BlockState targetState = level.getBlockState(targetPos);

                // نادیده گرفتن هوا و بلاک‌های نشکن مثل بدراک
                if (targetState.isAir()) {
                    continue;
                }

                float targetHardness = targetState.getDestroySpeed(level, targetPos);
                if (targetHardness < 0) {
                    continue;
                }

                // جلوگیری از باگ شکستن آنی بلاک‌های خیلی سخت (مثل آبسیدین) هنگام کندن سنگ نرم
                if (centerHardness > 0 && targetHardness > centerHardness * 5.0f) {
                    continue;
                }

                // بررسی سازگاری نوع ابزار و سطح ابزار با بلاک هدف (جلوگیری از نابود شدن الماس با کلنگ سنگی)
                if (!canToolMineBlock(tool, targetState)) {
                    continue;
                }

                // شکستن استاندارد بلاک از طریق سیستم بازی بازیکن (پشتیبانی کامل از XP، Fortune، Silk Touch و دوام ابزار)
                boolean broken = player.gameMode.destroyBlock(targetPos);
                if (broken) {
                    level.levelEvent(LevelEvent.PARTICLES_DESTROY_BLOCK, targetPos, Block.getId(targetState));
                }
            }
        }
    }

    /**
     * بررسی اینکه آیتم کلنگ یا بیل باشد
     */
    private static boolean isSupportedTool(ItemStack stack) {
        return !stack.isEmpty() && (stack.is(ItemTags.PICKAXES) || stack.is(ItemTags.SHOVELS));
    }

    /**
     * بررسی اینکه ابزار قبلاً با خاک در انویل ارتقا داده شده باشد
     */
    private static boolean has3x3Upgrade(ItemStack stack) {
        CustomData customData = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
        CompoundTag tag = customData.copyTag();
        return tag.getBooleanOr(UPGRADE_KEY, false);
    }

    /**
     * بررسی مجاز بودن ابزار برای کندن بلاک بدون نابود کردن آیتم‌های آن
     * و جلوگیری از فعال شدن ۳×۳ روی بلاک‌های کاربردی مثل انویل، کوره و غیره
     */
    private static boolean canToolMineBlock(ItemStack tool, BlockState state) {
        if (isExcludedFunctionalBlock(state)) {
            return false;
        }

        if (tool.is(ItemTags.PICKAXES)) {
            if (!state.is(BlockTags.MINEABLE_WITH_PICKAXE) && !tool.isCorrectToolForDrops(state)) {
                return false;
            }
            return !state.requiresCorrectToolForDrops() || tool.isCorrectToolForDrops(state);
        }

        if (tool.is(ItemTags.SHOVELS)) {
            if (!state.is(BlockTags.MINEABLE_WITH_SHOVEL) && !tool.isCorrectToolForDrops(state)) {
                return false;
            }
            return !state.requiresCorrectToolForDrops() || tool.isCorrectToolForDrops(state);
        }

        return false;
    }

    /**
     * تشخیص تمام بلاک‌های کاربردی، ذخیره‌سازی، رداستونی و خاص (مثل انویل، کوره، چست، اسپاونر، ریل و...)
     */
    private static boolean isExcludedFunctionalBlock(BlockState state) {
        // تمام بلاک‌های دارای BlockEntity (کوره، بلاست فرنس، اسموکر، چست، شالکر، هاپر، اسپاونر، اینچنتینگ تیبل، بیکن، بروئینگ استند و...)
        if (state.hasBlockEntity()) {
            return true;
        }

        // دسته‌های استاندارد بلاک‌های کاربردی، مکانیکی و ریل‌ها
        if (state.is(BlockTags.ANVIL)
                || state.is(BlockTags.CAULDRONS)
                || state.is(BlockTags.RAILS)
                || state.is(BlockTags.DOORS)
                || state.is(BlockTags.TRAPDOORS)
                || state.is(BlockTags.BUTTONS)
                || state.is(BlockTags.PRESSURE_PLATES)
                || state.is(BlockTags.SHULKER_BOXES)) {
            return true;
        }

        // بررسی نام شناسه بلاک برای ابزارها و اجزای بدون BlockEntity (مثل کرفتینگ تیبل، استون‌کاتر، پیستون، فانوس، زنجیر و...)
        String path = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
        if (EXCLUDED_BLOCK_PATHS.contains(path)) {
            return true;
        }

        return path.endsWith("_anvil")
                || path.endsWith("_cauldron")
                || path.endsWith("_lantern")
                || path.endsWith("_chain")
                || path.endsWith("_bars")
                || path.endsWith("_bulb")
                || path.endsWith("_rail");
    }

    public static boolean isModEnabled() {
        return modEnabled;
    }

    public static void setModEnabled(boolean enabled) {
        modEnabled = enabled;
        saveConfig();
    }

    /**
     * خواندن وضعیت فعال/غیرفعال از فایل config/dirthammer.properties
     */
    private static void loadConfig() {
        try {
            if (Files.exists(CONFIG_PATH)) {
                Properties props = new Properties();
                try (InputStream in = Files.newInputStream(CONFIG_PATH)) {
                    props.load(in);
                }
                modEnabled = Boolean.parseBoolean(props.getProperty("enabled", "true"));
            } else {
                saveConfig();
            }
        } catch (Exception ignored) {
        }
    }

    /**
     * ذخیره وضعیت فعال/غیرفعال در فایل تنظیمات تا بعد از بستن بازی حفظ شود
     */
    private static void saveConfig() {
        try {
            Files.createDirectories(CONFIG_PATH.getParent());
            Properties props = new Properties();
            props.setProperty("enabled", Boolean.toString(modEnabled));
            try (OutputStream out = Files.newOutputStream(CONFIG_PATH)) {
                props.store(out, "DirtHammer 3x3 Configuration");
            }
        } catch (Exception ignored) {
        }
    }
}
