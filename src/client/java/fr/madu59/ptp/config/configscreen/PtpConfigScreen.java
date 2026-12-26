package fr.madu59.ptp.config.configscreen;

import fr.madu59.ptp.config.SettingsManager;
import fr.madu59.ptp.config.Option;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.*;
import com.mojang.brigadier.arguments.StringArgumentType;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

public class PtpConfigScreen extends Screen {
    
    private MyConfigListWidget list;
    private final Screen parent;

    public PtpConfigScreen(Screen parent) {
        super(Component.literal("Projectile Trajectory Preview Config"));
        this.parent = parent;
    }

    public static void registerCommand() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> {
            dispatcher.register(
                literal("ptpConfig")
                    .executes(context -> {
                        Minecraft.getInstance().execute(() -> Minecraft.getInstance().gui.setScreen(new PtpConfigScreen(null)));
                        return 1;
                    })
            );
            dispatcher.register(
                literal("ptpAimTargets")
                    .executes(context -> {
                        SettingsManager.AIM_TARGET_MODE.setToNextValue();
                        SettingsManager.saveSettings(SettingsManager.ALL_OPTIONS);
                        context.getSource().sendFeedback(Component.literal("[PTP] Aim targets: "
                            + SettingsManager.AIM_TARGET_MODE.getValue().toString().toLowerCase()));
                        return 1;
                    })
                    .then(argument("mode", StringArgumentType.word())
                        .suggests((context, builder) -> {
                            builder.suggest("excplayer");
                            builder.suggest("all");
                            builder.suggest("eneplayer");
                            builder.suggest("player");
                            builder.suggest("monster");
                            builder.suggest("ageable");
                            builder.suggest("neutral");
                            builder.suggest("mob");
                            builder.suggest("living");
                            builder.suggest("other");
                            return builder.buildFuture();
                        })
                        .executes(context -> {
                            String mode = StringArgumentType.getString(context, "mode").toLowerCase();
                            Option.AimTargetMode targetMode = switch (mode) {
                                case "excplayer" -> Option.AimTargetMode.EXCPLAYER;
                                case "all" -> Option.AimTargetMode.ALL;
                                case "eneplayer" -> Option.AimTargetMode.ENEPLAYER;
                                case "player" -> Option.AimTargetMode.PLAYER;
                                case "monster" -> Option.AimTargetMode.MONSTER;
                                case "ageable" -> Option.AimTargetMode.AGEABLE_MOB;
                                case "neutral" -> Option.AimTargetMode.NEUTRAL_MOB;
                                case "mob" -> Option.AimTargetMode.MOB;
                                case "living" -> Option.AimTargetMode.LIVING_ENTITY;
                                case "other" -> Option.AimTargetMode.OTHER_ENTITY;
                                default -> null;
                            };
                            if (targetMode == null) {
                                context.getSource().sendError(Component.literal(
                                    "Unknown aim target mode."));
                                return 0;
                            }
                            SettingsManager.AIM_TARGET_MODE.setValue(targetMode);
                            SettingsManager.saveSettings(SettingsManager.ALL_OPTIONS);
                            context.getSource().sendFeedback(Component.literal(
                                "[PTP] Aim targets: " + mode));
                            return 1;
                        }))
            );
            dispatcher.register(
                literal("ptpAimCenter")
                    .executes(context -> {
                        SettingsManager.AIM_ASSIST_CENTER.setToNextValue();
                        SettingsManager.saveSettings(SettingsManager.ALL_OPTIONS);
                        context.getSource().sendFeedback(Component.literal("[PTP] Aim at hitbox center: "
                            + (SettingsManager.AIM_ASSIST_CENTER.getValue() ? "enabled" : "disabled")));
                        return 1;
                    })
            );
            dispatcher.register(
                literal("ptpAimVisible")
                    .executes(context -> {
                        SettingsManager.AIM_ASSIST_ONLY_VISIBLE.setToNextValue();
                        SettingsManager.saveSettings(SettingsManager.ALL_OPTIONS);
                        context.getSource().sendFeedback(Component.literal("[PTP] Ignore entities behind walls: "
                            + (SettingsManager.AIM_ASSIST_ONLY_VISIBLE.getValue() ? "enabled" : "disabled")));
                        return 1;
                    })
            );
        });
    }

    @Override
    protected void init() {
        super.init();
        this.list = new MyConfigListWidget(this.minecraft, this.width, this.height - 80, 40, 26);

        list.category("ptp.config.trajectory-previsualization").build();
        list.button(SettingsManager.SHOW_TRAJECTORY).build();
        list.button(SettingsManager.TRAJECTORY_COLOR).indent().build();
        list.button(SettingsManager.TRAJECTORY_OPACITY).indent().build();
        list.button(SettingsManager.TRAJECTORY_STYLE).indent().build();
        list.button(SettingsManager.ENABLE_OFFHAND).indent().build();
        list.button(SettingsManager.ENABLE_OTHER_PLAYERS_TRAJECTORIES_IN_SPECTATOR).indent().build();
        list.category("ptp.config.target-outlining").build();
        list.button(SettingsManager.OUTLINE_TARGETS).build();
        list.button(SettingsManager.OUTLINE_COLOR).indent().build();
        list.button(SettingsManager.OUTLINE_OPACITY).indent().build();
        list.category("ptp.config.target-highlighting").build();
        list.button(SettingsManager.HIGHLIGHT_TARGETS).build();
        list.button(SettingsManager.HIGHLIGHT_COLOR).indent().build();
        list.button(SettingsManager.HIGHLIGHT_OPACITY).indent().build();
        list.category("ptp.config.projectile-toggle").build();
        list.button(SettingsManager.TOGGLE_BOW).build();
        list.button(SettingsManager.TOGGLE_CROSSBOW).build();
        list.button(SettingsManager.TOGGLE_TRIDENT).build();
        list.button(SettingsManager.TOGGLE_ENDERPEARL).build();
        list.button(SettingsManager.TOGGLE_SNOWBALL).build();
        list.button(SettingsManager.TOGGLE_EGG).build();
        list.button(SettingsManager.TOGGLE_WINDCHARGE).build();
        list.button(SettingsManager.TOGGLE_POTION).build();
        list.button(SettingsManager.TOGGLE_EXPPOTION).build();
        list.button(SettingsManager.TOGGLE_FISHINGROD).build();
        list.category("ptp.config.aim-assist").build();
        list.button(SettingsManager.AIM_ASSIST_CENTER).build();
        list.button(SettingsManager.AIM_ASSIST_ONLY_VISIBLE).build();
        list.button(SettingsManager.AIM_TARGET_MODE).build();


        Button doneButton = Button.builder(Component.literal("Done"), b -> {
            this.minecraft.gui.setScreen(this.parent);
            SettingsManager.saveSettings(SettingsManager.ALL_OPTIONS);
        }).bounds(this.width / 2 - 50, this.height - 30, 100, 20).build();

        this.addRenderableWidget(this.list);
        this.addRenderableWidget(doneButton);
    }

    @Override
    public void onClose() {
        this.minecraft.gui.setScreen(this.parent);
        SettingsManager.saveSettings(SettingsManager.ALL_OPTIONS);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor context) {
        this.list.extractRenderState(context);
        super.extractRenderState(context);
        context.centeredText(this.font, this.title, this.width / 2, 15, 0xFFFFFF);
    }
}