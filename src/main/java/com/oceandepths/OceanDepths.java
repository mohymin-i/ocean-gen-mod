package com.oceandepths;

import com.oceandepths.command.ChunkTickets;
import com.oceandepths.command.OceanDepthsCommand;
import com.oceandepths.command.ScanCommand;
import com.oceandepths.worldgen.ContinentsBiomeSource;
import com.oceandepths.worldgen.ContinentsDecoration;
import com.oceandepths.worldgen.ContinentsOnlyFilter;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Ocean Depths adds the "Continents" world type (see ContinentsWorldType).
 * Nothing here changes Default or other vanilla world types.
 */
public class OceanDepths implements ModInitializer {

    public static final String MOD_ID = "oceandepths";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    @Override
    public void onInitialize() {
        ContinentsBiomeSource.register();
        ContinentsOnlyFilter.register();
        ContinentsDecoration.register();
        ChunkTickets.register();
        ScanCommand.registerEvents();
        OceanDepthsCommand.registerEvents();
        CommandRegistrationCallback.EVENT.register(
            (dispatcher, registryAccess, environment) -> {
                ScanCommand.register(dispatcher);
                OceanDepthsCommand.register(dispatcher);
            }
        );
    }
}
