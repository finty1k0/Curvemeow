package io.fin1k0.curvemeow;

import io.fin1k0.curvemeow.item.ToolKind;
import io.fin1k0.curvemeow.server.Edits;
import io.fin1k0.curvemeow.sync.Wire;

import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

@Mod(CurveMeow.ID)
public final class CurveMeow {
    public static final String ID = "curvemeow";

    public CurveMeow() {
        ToolKind.register(ID, FMLJavaModLoadingContext.get().getModEventBus());
        Wire.init(Edits::handle);
    }
}
