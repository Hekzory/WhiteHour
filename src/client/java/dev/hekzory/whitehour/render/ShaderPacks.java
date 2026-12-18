package dev.hekzory.whitehour.render;

import net.fabricmc.loader.api.FabricLoader;
import net.irisshaders.iris.api.v0.IrisApi;

/** Query the live pipeline. Iris can reload or disable the pack without a world change. */
final class ShaderPacks {
    private static final boolean IRIS = FabricLoader.getInstance().isModLoaded("iris");

    private ShaderPacks() {}

    static boolean active() {
        return IRIS && IrisApi.getInstance().isShaderPackInUse();
    }

    static boolean shadows() {
        return IRIS && IrisApi.getInstance().isRenderingShadowPass();
    }
}
