package io.fin1k0.curvemeow;

import net.minecraftforge.fml.common.Mod;

@Mod(CurveMeow.ID)
public final class CurveMeow {
    public static final String ID = "curvemeow";

    public CurveMeow() {
        io.fin1k0.curvemeow.sync.Wire.init();
    }
}
