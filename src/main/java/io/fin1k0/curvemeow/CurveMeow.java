package io.fin1k0.curvemeow;

import io.fin1k0.curvemeow.server.Edits;
import io.fin1k0.curvemeow.sync.Wire;

import net.minecraftforge.fml.common.Mod;

@Mod(CurveMeow.ID)
public final class CurveMeow {
    public static final String ID = "curvemeow";

    public CurveMeow() {
        Wire.init(Edits::handle);
    }
}
