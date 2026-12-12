package io.fin1k0.curvemeow.client;

import static io.fin1k0.curvemeow.client.Labels.*;

import static org.lwjgl.glfw.GLFW.*;

import net.minecraft.client.KeyMapping;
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

    static final KeyMapping PANEL =
            new KeyMapping("key.curvemeow.open", GLFW_KEY_K, "key.categories.curvemeow");

    @Mod.EventBusSubscriber(
            modid = "curvemeow",
            value = Dist.CLIENT,
            bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class Keys {
        @SubscribeEvent
        public static void register(RegisterKeyMappingsEvent e) {
            e.register(PANEL);
            EditorKeys.register(e);
        }
    }

    @SubscribeEvent
    public static void tickEnd(TickEvent.ClientTickEvent e) {
        if (e.phase != TickEvent.Phase.END) return;
        editor.tick();
        while (PANEL.consumeClick()) {
            if (session.mc.player == null || session.mc.screen != null) continue;
            if (!session.mc.player.isCreative()) {
                editor.say(tr("hud.creative"));
                continue;
            }
            session.enabled = true;
            editor.tick();
            session.mc.setScreen(new Panel());
        }
    }

    @SubscribeEvent
    public static void leave(ClientPlayerNetworkEvent.LoggingOut e) {
        session.stop();
    }

    @SubscribeEvent
    public static void use(InputEvent.InteractionKeyMappingTriggered e) {
        if (!session.enabled || session.mc.screen != null || !e.isUseItem()) return;
        e.setCanceled(true);
        e.setSwingHand(false);
        if (e.getHand() == InteractionHand.MAIN_HAND) editor.attempt(editor::right);
    }

    @SubscribeEvent
    public static void scroll(InputEvent.MouseScrollingEvent e) {
        if (!session.enabled || session.mc.screen != null) return;
        e.setCanceled(true);
        session.draft.changeGrid(e.getScrollDelta() > 0 ? 1 : -1);
    }
}
