package dev.hekzory.whitehour.client;

import com.terraformersmc.modmenu.api.ConfigScreenFactory;
import com.terraformersmc.modmenu.api.ModMenuApi;
import net.fabricmc.loader.api.FabricLoader;

/** Loaded through Mod Menu's entry point. Keep YACL types out of this class. */
public final class WhiteHourModMenu implements ModMenuApi {
    @Override
    public ConfigScreenFactory<?> getModConfigScreenFactory() {
        if (!FabricLoader.getInstance().isModLoaded("yet_another_config_lib_v3")) {
            return ModMenuApi.super.getModConfigScreenFactory();
        }
        return ClientSettingsScreen::create;
    }
}
