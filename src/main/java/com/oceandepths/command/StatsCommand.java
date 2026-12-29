package com.oceandepths.command;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Queue;

/** {@code /oceandepths stats}: measures generated chunks, a batch at a time across server ticks. */
final class StatsCommand {

    static final int DEFAULT_STATS_RADIUS = 32;
    static final int MAX_STATS_RADIUS = 128;
    private static final int STATS_BATCH_SIZE = 64;
    private static final int[][] SAMPLE_OFFSETS = {
        {4, 4}, {4, 12}, {12, 4}, {12, 12}
    };

    private StatsCommand() {
    }

    /** Called once at mod initialization. */
    static void registerEvents() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (statsJob != null && statsJob.server == server) {
                statsJob.tick();
            }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (statsJob != null && statsJob.server == server) {
                statsJob.releaseTickets();
                statsJob = null;
            }
        });
    }

    private static StatsJob statsJob;

    static int runStats(CommandSourceStack source, int radius) {
        if (statsJob != null) {
            source.sendFailure(Component.literal(String.format(Locale.ROOT,
                "A measurement is already running (%,d / %,d chunks). Use /oceandepths stats stop to cancel it.",
                statsJob.done, statsJob.total)));
            return 0;
        }
        var pos = source.getPosition();
        int centerChunkX = (int) Math.floor(pos.x) >> 4;
        int centerChunkZ = (int) Math.floor(pos.z) >> 4;
        statsJob = new StatsJob(source, centerChunkX, centerChunkZ, radius);
        source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
            "Measuring %,d chunks around chunk [%d, %d]...", statsJob.total, centerChunkX, centerChunkZ)), false);
        return 1;
    }

    static int stopStats(CommandSourceStack source) {
        if (statsJob == null) {
            source.sendFailure(Component.literal("No measurement is running."));
            return 0;
        }
        long done = statsJob.done;
        long total = statsJob.total;
        statsJob.releaseTickets();
        statsJob = null;
        source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT, "Measurement stopped after %,d / %,d chunks.", done, total)), false);
        return 1;
    }

    /** One /oceandepths stats run: loads chunks in batches and samples them as they finish generating. */
    private static final class StatsJob {
        final MinecraftServer server;
        final ServerLevel level;
        final ServerChunkCache chunks;
        final CommandSourceStack source;
        final Queue<ChunkPos> pending = new ArrayDeque<>();
        final List<ChunkPos> loading = new ArrayList<>();
        final OceanTally tally = new OceanTally();
        final long total;
        long done;
        long lastReport;
        long waterSurface;

        StatsJob(CommandSourceStack source, int centerChunkX, int centerChunkZ, int radius) {
            this.server = source.getServer();
            this.level = source.getLevel();
            this.chunks = level.getChunkSource();
            this.source = source;
            for (int chunkX = centerChunkX - radius; chunkX <= centerChunkX + radius; chunkX++) {
                for (int chunkZ = centerChunkZ - radius; chunkZ <= centerChunkZ + radius; chunkZ++) {
                    pending.add(new ChunkPos(chunkX, chunkZ));
                }
            }
            this.total = pending.size();
        }

        void tick() {
            Iterator<ChunkPos> it = loading.iterator();
            while (it.hasNext()) {
                ChunkPos pos = it.next();
                LevelChunk chunk = chunks.getChunkNow(pos.x(), pos.z());
                if (chunk != null) {
                    sample(pos);
                    chunks.removeTicketWithRadius(ChunkTickets.LOAD_ONLY, pos, 0);
                    it.remove();
                }
            }
            while (loading.size() < STATS_BATCH_SIZE && !pending.isEmpty()) {
                ChunkPos pos = pending.poll();
                if (chunks.getChunkNow(pos.x(), pos.z()) != null) {
                    sample(pos);
                } else {
                    chunks.addTicketWithRadius(ChunkTickets.LOAD_ONLY, pos, 0);
                    loading.add(pos);
                }
            }

            if (pending.isEmpty() && loading.isEmpty()) {
                statsJob = null;
                double water = OceanTally.percentage(waterSurface, tally.samples);
                source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                    "Ocean Depths stats (%s): %,d chunks. Water surface %.1f%%. %s",
                    CommandSupport.worldTypeName(level), total, water, tally.summary())), false);
            } else if (done - lastReport >= Math.max(1000, total / 10)) {
                lastReport = done;
                long snapshot = done;
                source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT, "Measured %,d / %,d chunks...", snapshot, total)), false);
            }
        }

        private void sample(ChunkPos pos) {
            int seaLevel = level.getSeaLevel();
            for (int[] offset : SAMPLE_OFFSETS) {
                int x = pos.getMinBlockX() + offset[0];
                int z = pos.getMinBlockZ() + offset[1];
                int surfaceY = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z) - 1;
                if (surfaceY >= seaLevel - 1 && level.getBlockState(new BlockPos(x, surfaceY, z)).is(Blocks.WATER)) {
                    waterSurface++;
                }
                tally.add(level.getBiome(new BlockPos(x, seaLevel, z)));
            }
            done++;
        }

        void releaseTickets() {
            for (ChunkPos pos : loading) {
                chunks.removeTicketWithRadius(ChunkTickets.LOAD_ONLY, pos, 0);
            }
            loading.clear();
            pending.clear();
        }
    }
}
