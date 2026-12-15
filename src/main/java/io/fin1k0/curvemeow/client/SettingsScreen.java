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
    private ForgeSlider stroke, side;
    private Button style;
    private boolean dots = SQUARE_DOTS.get();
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
        int x = width / 2 - 130, y = height / 2;
        style =
                addRenderableWidget(
                        Button.builder(Component.empty(), b -> setStyle(!dots))
                                .bounds(x, y - 20, 260, 20)
                                .build());
        stroke =
                slider(
                        x,
                        y + 4,
                        MIN_WIDTH,
                        MAX_WIDTH,
                        stroke == null ? MARKER_WIDTH.get() : stroke.getValueInt(),
                        "settings.width");
        side =
                slider(
                        x,
                        y + 4,
                        MIN_DOT,
                        MAX_DOT,
                        side == null ? DOT_SIZE.get() : side.getValueInt(),
                        "settings.side");
        setStyle(dots);
        reset =
                addRenderableWidget(
                        Button.builder(
                                        Messages.text("settings.reset"),
                                        b -> {
                                            stroke.setValue(DEFAULT_WIDTH);
                                            side.setValue(DEFAULT_DOT);
                                            setStyle(false);
                                        })
                                .bounds(x, y + 38, 126, 20)
                                .build());
        addRenderableWidget(
                Button.builder(CommonComponents.GUI_DONE, b -> onClose())
                        .bounds(x + 134, y + 38, 126, 20)
                        .build());
    }

    private ForgeSlider slider(int x, int y, int min, int max, int value, String label) {
        return addRenderableWidget(
                new ForgeSlider(
                        x,
                        y,
                        260,
                        20,
                        Component.empty(),
                        Component.empty(),
                        min,
                        max,
                        value,
                        true) {
                    @Override
                    protected void updateMessage() {
                        setMessage(Messages.text(label, getValueInt()));
                    }
                });
    }

    private void setStyle(boolean square) {
        dots = square;
        style.setMessage(Messages.text(square ? "settings.dots" : "settings.cross"));
        stroke.visible = !square;
        side.visible = square;
    }

    @Override
    public void onClose() {
        if (dots != SQUARE_DOTS.get()
                || stroke.getValueInt() != MARKER_WIDTH.get()
                || side.getValueInt() != DOT_SIZE.get()) {
            SQUARE_DOTS.set(dots);
            MARKER_WIDTH.set(stroke.getValueInt());
            DOT_SIZE.set(side.getValueInt());
            SPEC.save();
        }
        minecraft.setScreen(parent);
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        renderBackground(g);
        int cx = width / 2, cy = height / 2;
        g.drawCenteredString(font, title, cx, cy - 80, 0xffffff);
        g.fill(cx - 130, cy - 60, cx + 130, cy - 26, 0xbb101b25);
        // The world shader uses physical pixels, independent of the GUI scale.
        double scale = minecraft.getWindow().getGuiScale();
        float pixel = (float) (1 / scale);
        int r = (int) Math.round(10 * scale);
        int line = (dots ? side : stroke).getValueInt();
        g.pose().pushPose();
        g.pose().scale(pixel, pixel, 1);
        int y = (int) Math.round((cy - 43) * scale);
        sample(g, (int) Math.round((cx - 68) * scale), y, r, line, 0xff67dfff);
        sample(g, (int) Math.round(cx * scale), y, r, line, 0xffffbf58);
        sample(g, (int) Math.round((cx + 68) * scale), y, r, line, 0xffff6347);
        g.pose().popPose();
        reset.active =
                dots || stroke.getValueInt() != DEFAULT_WIDTH || side.getValueInt() != DEFAULT_DOT;
        super.render(g, mouseX, mouseY, delta);
    }

    private void sample(GuiGraphics g, int x, int y, int r, int w, int color) {
        int left = x - w / 2, top = y - w / 2;
        if (dots) {
            g.fill(left, top, left + w, top + w, color);
            return;
        }
        g.fill(x - r, top, x + r, top + w, color);
        g.fill(left, y - r, left + w, y + r, color);
    }
}
