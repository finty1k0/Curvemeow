package io.finty.curvemeow.client;

import static io.finty.curvemeow.client.Labels.*;

import com.mojang.blaze3d.platform.InputConstants;

import io.finty.curvemeow.item.ToolKind;

import net.minecraft.world.InteractionHand;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.*;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = "curvemeow", value = Dist.CLIENT)
public final class Tool {
    private static volatile io.finty.curvemeow.forge.Selection active;
    private static volatile String dimension;

    public static io.finty.curvemeow.forge.Selection selection(String dim) {
        return dim.equals(dimension) ? active : null;
    }

    static void select(io.finty.curvemeow.forge.Selection box, String dim) {
        active = null;
        dimension = dim;
        active = box;
    }

    private static final Editor editor = Editor.INSTANCE;
    private static final EditSession session = editor.session;

    private static final ToolActions actions = new ToolActions(editor);
    private static final SelectionGrid grid = new SelectionGrid();
    private static boolean held, attacking;

    @Mod.EventBusSubscriber(
            modid = "curvemeow",
            value = Dist.CLIENT,
            bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class Keys {
        @SubscribeEvent
        public static void register(RegisterKeyMappingsEvent e) {
            GridControls.register(e);
            EditorKeys.register(e);
        }
    }

    @SubscribeEvent
    public static void tickEnd(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        if (!session.mc.options.keyUse.isDown()) held = false;
        if (!session.mc.options.keyAttack.isDown()) attacking = false;
        VoxelTool.tick(session);
        editor.tick();
        if (!session.enabled()) grid.clear();
    }

    @SubscribeEvent
    public static void leave(ClientPlayerNetworkEvent.LoggingOut e) {
        VoxelTool.unlock();
        editor.stop();
        grid.clear();
    }

    @SubscribeEvent
    public static void frame(RenderLevelStageEvent e) {
        if (e.getStage() != RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS) return;
        if (VoxelTool.active(session)) {
            if (session.mc.screen == null)
                VoxelOverlay.render(e, VoxelTool.view(session), session.mc.level);
            return;
        }
        if (!session.enabled()) return;
        // Sample the very same camera as the overlay, including between game ticks.
        editor.focus.updateFrame(e.getCamera());
        var view = EditorView.capture(session, editor.focus);
        EditorOverlay.render(e, view, grid.cells(session.mc.level, view));
    }

    @SubscribeEvent
    public static void hud(RenderGuiEvent.Post e) {
        if (session.mc.screen != null || session.mc.options.hideGui) return;
        if (VoxelTool.active(session)) {
            VoxelOverlay.hud(
                    e.getGuiGraphics(), VoxelTool.view(session), session.pending() != null);
            return;
        }
        if (!session.enabled()) return;
        boolean stale = session.volume() != null && !session.volume().current(session.mc.level);
        EditorHud.draw(e.getGuiGraphics(), EditorView.capture(session, editor.focus), stale);
    }

    @SubscribeEvent
    public static void mouse(InputEvent.MouseButton.Pre e) {
        if ((session.enabled() || VoxelTool.held(session))
                && GridControls.input(
                        InputConstants.Type.MOUSE.getOrCreate(e.getButton()),
                        e.getAction(),
                        e.getModifiers())) e.setCanceled(true);
    }

    @SubscribeEvent
    public static void use(InputEvent.InteractionKeyMappingTriggered e) {
        var mc = session.mc;
        if (mc.player == null || mc.screen != null) return;
        ToolKind kind = ToolKind.of(mc.player.getMainHandItem());
        if (kind == null || !e.isUseItem() && !(e.isAttack() && kind == ToolKind.VOXEL)) return;
        e.setCanceled(true);
        e.setSwingHand(false);
        if (e.getHand() != InteractionHand.MAIN_HAND || e.isUseItem() && held) return;
        if (e.isAttack()) {
            if (attacking) return;
            attacking = true;
        } else held = true;
        if (!mc.player.isCreative()) {
            editor.say(tr("hud.creative"));
            return;
        }
        if (kind == ToolKind.VOXEL) {
            editor.attempt(() -> VoxelTool.click(editor, e.isUseItem()));
            return;
        }
        editor.attempt(
                () ->
                        actions.use(
                                kind, mc.player.isShiftKeyDown() || mc.options.keyShift.isDown()));
    }
}
