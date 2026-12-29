package com.oceandepths.command;

import com.oceandepths.OceanDepths;
import com.oceandepths.worldgen.ContinentsWorldType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Util;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;

/** Helpers shared by the /oceandepths subcommands. */
final class CommandSupport {

    static final int MAX_IMAGE_PIXELS = 2048;

    private CommandSupport() {
    }

    static String worldTypeName(ServerLevel level) {
        return ContinentsWorldType.isContinents(level.getChunkSource().getGenerator()) ? "Continents world" : "not a Continents world";
    }

    interface ImageJob {
        String render() throws Exception;
    }

    static Path outputPath(CommandSourceStack source, String fileName) {
        return source.getServer().getWorldPath(LevelResource.ROOT).resolve(OceanDepths.MOD_ID).resolve(fileName).normalize();
    }

    static int renderInBackground(CommandSourceStack source, Path out, String what, ImageJob job) {
        MinecraftServer server = source.getServer();
        String worldType = worldTypeName(source.getLevel());
        CompletableFuture.supplyAsync(() -> {
            try {
                String summary = job.render();
                return Component.literal(String.format(Locale.ROOT, "Saved %s (%s). %s", out, worldType, summary));
            } catch (Exception e) {
                OceanDepths.LOGGER.error("Failed to render {}", what, e);
                return Component.literal(what + " rendering failed: " + e.getMessage());
            }
        }, Util.backgroundExecutor()).thenAcceptAsync(message -> source.sendSuccess(() -> message, false), server);
        return 1;
    }
}
