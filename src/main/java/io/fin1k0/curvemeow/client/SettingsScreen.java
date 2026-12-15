package io.fin1k0.curvemeow.client;

import static io.fin1k0.curvemeow.forge.ClientConfig.*;

import io.fin1k0.curvemeow.CurveMeow;
import io.fin1k0.curvemeow.forge.Messages;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.ConfigScreenHandler.ConfigScreenFactory;
import net.minecraftforge.client.gui.widget.ForgeSlider;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.lifecycle.FMLClientSetupEvent;

/** Client preferences opened from Forge's Mods screen. */
@Mod.EventBusSubscriber(
        modid = CurveMeow.ID,
        value = Dist.CLIENT,
        bus = Mod.EventBusSubscriber.Bus.MOD)
public final class SettingsScreen extends Screen {
    private final Screen parent;
    private ForgeSlider slider;
    private Button reset;

    @SubscribeEvent
    public static void setup(FMLClientSetupEvent event) {
        ModList.get()
                .getModContainerById(CurveMeow.ID)
                .orElseThrow()
                .registerExtensionPoint(
                        ConfigScreenFactory.class,
                        () -> new ConfigScreenFactory(SettingsScreen::new));
    }

    private SettingsScreen(Screen parent) {
        super(Messages.text("settings.title"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        int value = slider == null ? MARKER_WIDTH.get() : slider.getValueInt();
        int x = width / 2 - 130, y = height / 2;
        slider =
                addRenderableWidget(
                        new ForgeSlider(
                                x,
                                y - 10,
                                260,
                                20,
                                Component.empty(),
                                Component.empty(),
                                MIN_WIDTH,
                                MAX_WIDTH,
                                value,
                                true) {
                            @Override
                            protected void updateMessage() {
                                setMessage(Messages.text("settings.width", getValueInt()));
                            }
                        });
        reset =
                addRenderableWidget(
                        Button.builder(
                                        Messages.text("settings.reset"),
                                        b -> slider.setValue(DEFAULT_WIDTH))
                                .bounds(x, y + 24, 126, 20)
                                .build());
        addRenderableWidget(
                Button.builder(CommonComponents.GUI_DONE, b -> onClose())
                        .bounds(x + 134, y + 24, 126, 20)
                        .build());
    }

    @Override
    public void onClose() {
        int value = slider.getValueInt();
        if (value != MARKER_WIDTH.get()) {
            MARKER_WIDTH.set(value);
            SPEC.save();
        }
        minecraft.setScreen(parent);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        renderBackground(g);
        int cx = width / 2, cy = height / 2;
        g.drawCenteredString(font, title, cx, cy - 70, 0xffffff);
        g.fill(cx - 130, cy - 50, cx + 130, cy - 16, 0xbb101b25);
        // The world shader uses physical pixels, independent of the GUI scale.
        double scale = minecraft.getWindow().getGuiScale();
        float pixel = (float) (1 / scale);
        int r = (int) Math.round(10 * scale);
        int line = slider.getValueInt();
        g.pose().pushPose();
        g.pose().scale(pixel, pixel, 1);
        int y = (int) Math.round((cy - 33) * scale);
        cross(g, (int) Math.round((cx - 68) * scale), y, r, line, 0xff67dfff);
        cross(g, (int) Math.round(cx * scale), y, r, line, 0xffffbf58);
        cross(g, (int) Math.round((cx + 68) * scale), y, r, line, 0xffff6347);
        g.pose().popPose();
        reset.active = line != DEFAULT_WIDTH;
        super.render(g, mouseX, mouseY, delta);
    }

    private static void cross(GuiGraphics g, int x, int y, int r, int w, int color) {
        int left = x - w / 2, top = y - w / 2;
        g.fill(x - r, top, x + r, top + w, color);
        g.fill(left, y - r, left + w, y + r, color);
    }
}
