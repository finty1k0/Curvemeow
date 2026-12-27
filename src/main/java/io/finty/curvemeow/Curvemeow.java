package io.finty.curvemeow;

import io.finty.curvemeow.forge.ClientConfig;
import io.finty.curvemeow.forge.ServerConfig;
import io.finty.curvemeow.item.ToolKind;
import io.finty.curvemeow.server.Edits;
import io.finty.curvemeow.sync.Wire;

import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

@Mod(Curvemeow.ID)
public final class Curvemeow {
    public static final String ID = "curvemeow";

    public Curvemeow() {
        var context = FMLJavaModLoadingContext.get();
        context.registerConfig(ModConfig.Type.CLIENT, ClientConfig.SPEC);
        context.registerConfig(ModConfig.Type.SERVER, ServerConfig.SPEC);
        ToolKind.register(ID, context.getModEventBus());
        Wire.init(Edits::handle);
    }
}
