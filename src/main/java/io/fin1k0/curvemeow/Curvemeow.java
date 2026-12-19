package io.fin1k0.curvemeow;

import io.fin1k0.curvemeow.forge.ClientConfig;
import io.fin1k0.curvemeow.item.ToolKind;
import io.fin1k0.curvemeow.server.Edits;
import io.fin1k0.curvemeow.sync.Wire;

import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

@Mod(Curvemeow.ID)
public final class Curvemeow {
    public static final String ID = "curvemeow";

    public Curvemeow() {
        var context = FMLJavaModLoadingContext.get();
        context.registerConfig(ModConfig.Type.CLIENT, ClientConfig.SPEC);
        ToolKind.register(ID, context.getModEventBus());
        Wire.init(Edits::handle);
    }
}
