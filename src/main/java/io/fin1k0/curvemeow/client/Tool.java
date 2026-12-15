package io.fin1k0.curvemeow.client;

import static io.fin1k0.curvemeow.client.Labels.*;

import com.mojang.blaze3d.platform.InputConstants;

import io.fin1k0.curvemeow.item.ToolKind;

import net.minecraft.world.InteractionHand;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.*;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = "curvemeow", value = Dist.CLIENT)
public final class Tool {
    private static final Editor editor = Editor.INSTANCE;
    private static final EditSession session = editor.session;

    private static boolean held;

    @Mod.EventBusSubscriber(
            modid = "curvemeow",
            value = Dist.CLIENT,
            bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class Keys {
        @SubscribeEvent
        public static void register(RegisterKeyMappingsEvent e) {
            EditorKeys.register(e);
        }
    }

    @SubscribeEvent
    public static void tickEnd(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        if (!session.mc.options.keyUse.isDown()) held = false;
        editor.tick();
    }

    @SubscribeEvent
    public static void leave(ClientPlayerNetworkEvent.LoggingOut e) {
        editor.focus.clear();
        session.stop();
    }

    @SubscribeEvent
    public static void mouse(InputEvent.MouseButton.Pre e) {
        if (session.enabled()
                && GridControls.input(
                        InputConstants.Type.MOUSE.getOrCreate(e.getButton()),
                        e.getAction(),
                        e.getModifiers())) e.setCanceled(true);
    }

    @SubscribeEvent
    public static void use(InputEvent.InteractionKeyMappingTriggered e) {
        var mc = session.mc;
        if (mc.player == null || mc.screen != null || !e.isUseItem()) return;
        ToolKind kind = ToolKind.of(mc.player.getMainHandItem());
        if (kind == null) return;
        e.setCanceled(true);
        e.setSwingHand(false);
        if (e.getHand() != InteractionHand.MAIN_HAND || held) return;
        held = true;
        if (!mc.player.isCreative()) {
            editor.say(tr("hud.creative"));
            return;
        }
        editor.attempt(
                () ->
                        ToolActions.use(
                                kind, mc.player.isShiftKeyDown() || mc.options.keyShift.isDown()));
    }
}
