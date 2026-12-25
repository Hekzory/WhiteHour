package dev.hekzory.whitehour.render;

import net.fabricmc.loader.api.FabricLoader;

/** Use the same version check for mixin selection and player diagnostics. */
public final class SodiumSupport {
    public static final String VERSION = FabricLoader.getInstance().getModContainer("sodium")
            .map(mod -> mod.getMetadata().getVersion().getFriendlyString()).orElse("");
    public static final boolean SUPPORTED = VERSION.startsWith("0.9.");

    private SodiumSupport() {}
}
