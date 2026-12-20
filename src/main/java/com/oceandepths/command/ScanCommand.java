package com.oceandepths.command;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandPermissionLevels;
import net.minecraft.commands.arguments.IntegerArgument;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundForgetLevelChunkPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundSetChunkCacheCenterPacket;
import net.minecraft.network.protocol.game.ClientboundSetChunkCacheRadiusPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;

/**
 * /scan — generates and streams chunks to the client so Xaero's World Map
 * can render them without the player having to travel.
 *
 * Design
 * ------
 * Each server tick:
 *   1. Send deferred ClientboundForgetLevelChunkPacket for chunks that have
 *      been on the client long enough for Xaero to save them (FORGET_DELAY ticks).
 *   2. Poll "loading" chunks with getChunkNow(); send packet for any that are FULL.
 *   3. Top up the loading pool (addTicketWithRadius) to BATCH_SIZE.
 *
 * Vanilla clients ignore chunk packets outside their current chunk-cache
 * radius.  A scan therefore temporarily expands and recenters the initiating
 * player's client chunk cache around the scanned square, then restores the
 * normal center/radius when the scan stops or finishes.
 *
 * Why polling instead of the previous future-based approach:
 *   The old code called addTicketAndLoadWithRadius().thenRunAsync(...) and then
 *   immediately sent ClientboundForgetLevelChunkPacket in the callback. Xaero's
 *   World Map processes chunks on its own background thread, so the forget packet
 *   raced with Xaero's save and chunks would be evicted before Xaero could record
 *   them. Polling + a delayed forget eliminates that race.
 *
 * Subcommands:
 *   /scan          — start at your current position
 *   /scan <radius> — start with a custom chunk radius
 *   /scan stop     — cancel
 *   /scan status   — print progress
 */
public class ScanCommand {

    private static final int DEFAULT_SCAN_RADIUS = 100;  // chunks from centre each direction
    private static final int MAX_SCAN_RADIUS     = 256;  // keeps the temporary client cache bounded
    private static final int BATCH_SIZE          = 32;   // max concurrent server-side loads
    private static final int MAX_CLIENT_PENDING  = 512;  // max sent chunks kept client-side awaiting forget
    private static final int REPORT_EVERY        = 500;  // chunks between auto-reports
    /**
     * Ticks to keep a chunk on the client before sending the forget packet.
     * Gives Xaero's background save thread time to finish writing the chunk.
     * 100 ticks = 5 seconds, enough for Xaero's async tile writer to flush.
     */
    private static final int FORGET_DELAY = 100;  // ~5 seconds

    private static boolean              scanning;
    private static long                 totalChunks;
    private static long                 processed;
    private static long                 lastReported;
    private static int                  scanRadius;

    /** Chunks not yet assigned a ticket. */
    private static Queue<ChunkPos>         pending;
    /** Ticket added; we poll each tick waiting for FULL status. */
    private static LinkedHashSet<ChunkPos> loading;
    /** Packet sent; value = server tick at which to send the forget packet. */
    private static Map<ChunkPos, Long>     pendingForget;

    private static int                  centerChunkX, centerChunkZ, startChunkX, startChunkZ, diameter;
    private static int                  scanClientChunkRadius;
    private static int                  originalClientChunkRadius;
    private static CommandSourceStack   progressTarget;
    private static MinecraftServer      activeServer;
    private static ServerLevel          scanLevel;
    private static ServerChunkCache     chunkCache;
    private static ServerPlayer         scanPlayer;

    // -----------------------------------------------------------------------

    /** Called once at mod initialization (commands are re-registered on /reload, events must not be). */
    public static void registerEvents() {
        ServerTickEvents.START_SERVER_TICK.register(server -> {
            if (scanning && server == activeServer) onTick(server);
        });
        // A scan's state is static: end it with its server, or a later world in the
        // same game session would find a stale "scan in progress".
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (scanning && server == activeServer) cleanUp();
        });
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
            Commands.literal("scan")
                .requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
                .executes(ctx -> startScan(ctx.getSource(), DEFAULT_SCAN_RADIUS))
                .then(Commands.literal("stop")
                    .executes(ctx -> stopScan(ctx.getSource())))
                .then(Commands.literal("status")
                    .executes(ctx -> scanStatus(ctx.getSource())))
                .then(Commands.argument("radius", IntegerArgument.integer(1, MAX_SCAN_RADIUS))
                    .executes(ctx -> startScan(ctx.getSource(), IntegerArgument.getInteger(ctx, "radius"))))
        );
    }

    // -----------------------------------------------------------------------

    private static int startScan(CommandSourceStack source, int radius) {
        if (scanning) {
            source.sendFailure(Component.literal(
                "A scan is already in progress. Use /scan stop or /scan status."));
            return 0;
        }

        try {
            scanPlayer = source.getPlayerOrException();
        } catch (CommandSyntaxException e) {
            source.sendFailure(Component.literal("/scan must be run by a player."));
            return 0;
        }

        var pos     = source.getPosition();
        int cx      = (int) Math.floor(pos.x) >> 4;
        int cz      = (int) Math.floor(pos.z) >> 4;

        scanRadius  = radius;
        centerChunkX = cx;
        centerChunkZ = cz;
        diameter    = scanRadius * 2 + 1;
        startChunkX = centerChunkX - scanRadius;
        startChunkZ = centerChunkZ - scanRadius;
        totalChunks = (long) diameter * diameter;
        processed   = 0;
        lastReported = -1;

        pending       = new ArrayDeque<>((int) totalChunks);
        loading       = new LinkedHashSet<>();
        pendingForget = new HashMap<>();

        for (int row = 0; row < diameter; row++) {
            for (int col = 0; col < diameter; col++) {
                pending.add(new ChunkPos(startChunkX + col, startChunkZ + row));
            }
        }

        scanLevel    = source.getLevel();
        activeServer = source.getServer();
        chunkCache   = scanLevel.getChunkSource();
        progressTarget = source;
        originalClientChunkRadius = activeServer.getPlayerList().getViewDistance();
        scanClientChunkRadius = Math.max(scanRadius, originalClientChunkRadius);
        configureClientChunkCacheForScan();
        scanning = true;

        source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
            "Scan started: %,d chunks, radius %d (%d\u00d7%d, %.1f\u00d7%.1f km). " +
            "Use /scan status or /scan stop.",
            totalChunks, scanRadius, diameter, diameter,
            diameter * 16 / 1000.0, diameter * 16 / 1000.0
        )), false);
        return 1;
    }

    private static int stopScan(CommandSourceStack source) {
        if (!scanning) {
            source.sendFailure(Component.literal("No scan is currently running."));
            return 0;
        }
        long done = processed, total = totalChunks;
        cleanUp();
        source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
            "Scan stopped. %,d / %,d chunks sent (%.1f%%).",
            done, total, 100.0 * done / Math.max(1, total)
        )), false);
        return 1;
    }

    private static int scanStatus(CommandSourceStack source) {
        if (!scanning) {
            source.sendSuccess(() -> Component.literal("No scan is currently running."), false);
            return 1;
        }
        long done = processed, total = totalChunks;
        source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
            "Scan: %,d / %,d chunks (%.2f%%) — %d loading, %d pending client-unload, radius %d",
            done, total, 100.0 * done / Math.max(1, total),
            loading.size(), pendingForget.size(), scanRadius
        )), false);
        return 1;
    }

    // -----------------------------------------------------------------------

    private static void onTick(MinecraftServer server) {
        long tick = server.getTickCount();

        // 0. Auto-stop if the player has disconnected.
        if (scanPlayer.isRemoved() || scanPlayer.connection == null) {
            cleanUp();
            return;
        }

        // The chunks belong to the level the scan started in. Sent to a client that
        // is now in another dimension, they would be drawn and mapped there.
        if (scanPlayer.level() != scanLevel) {
            long done = processed, total = totalChunks;
            CommandSourceStack target = progressTarget;
            cleanUp();
            target.sendFailure(Component.literal(String.format(Locale.ROOT,
                "Scan stopped because you changed dimension. %,d / %,d chunks sent.", done, total)));
            return;
        }

        // Player movement can make vanilla resend the real chunk-cache center.
        // Reassert the scan view before sending scan/forget packets this tick.
        configureClientChunkCacheForScan();

        // 1. Send forget packets for chunks Xaero has had time to process.
        pendingForget.entrySet().removeIf(e -> {
            if (tick >= e.getValue()) {
                forgetOnClient(e.getKey());
                chunkCache.removeTicketWithRadius(ChunkTickets.LOAD_ONLY, e.getKey(), 0);
                return true;
            }
            return false;
        });

        // 2. Check loading chunks — send packet for any that reached FULL status.
        Iterator<ChunkPos> it = loading.iterator();
        while (it.hasNext()) {
            ChunkPos cp = it.next();
            LevelChunk chunk = chunkCache.getChunkNow(cp.x(), cp.z());
            if (chunk != null) {
                it.remove();
                sendChunk(chunk, cp, tick);
            }
        }

        // 3. Top up the loading pool.
        while (loading.size() < BATCH_SIZE
            && loading.size() + pendingForget.size() < MAX_CLIENT_PENDING
            && !pending.isEmpty()) {
            ChunkPos cp = pending.poll();
            LevelChunk already = chunkCache.getChunkNow(cp.x(), cp.z());
            if (already != null) {
                // Already FULL (e.g. within view distance) — send immediately.
                sendChunk(already, cp, tick);
            } else {
                chunkCache.addTicketWithRadius(ChunkTickets.LOAD_ONLY, cp, 0);
                loading.add(cp);
            }
        }

        // 4. Progress report.
        if (processed != lastReported && processed % REPORT_EVERY == 0 && processed > 0) {
            lastReported = processed;
            long snap = processed, total = totalChunks;
            progressTarget.sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                "Scan: %,d / %,d chunks (%.2f%%)", snap, total, 100.0 * snap / total
            )), false);
        }

        // 5. Completion check (all three queues must be empty).
        if (pending.isEmpty() && loading.isEmpty() && pendingForget.isEmpty()) {
            long snap = processed;
            CommandSourceStack target = progressTarget;
            cleanUp();
            if (target != null) {
                target.sendSuccess(() -> Component.literal(String.format(Locale.ROOT,
                    "Scan complete! %,d chunks sent to Xaero's map.", snap
                )), false);
            }
        }
    }

    private static void sendChunk(LevelChunk chunk, ChunkPos pos, long tick) {
        if (scanPlayer.connection != null) {
            scanPlayer.connection.send(new ClientboundLevelChunkWithLightPacket(
                chunk, scanLevel.getLightEngine(), null, null));
        }
        // Keep chunk on client until Xaero's background thread has saved it.
        pendingForget.put(pos, tick + FORGET_DELAY);
        processed++;
    }

    /**
     * Tells the client to drop a chunk the scan sent, unless vanilla is also
     * tracking it for the player (it is in their normal view). Vanilla would
     * not send those chunks again, so forgetting them would leave holes in the
     * world around the player.
     */
    private static void forgetOnClient(ChunkPos pos) {
        if (scanPlayer == null || scanPlayer.connection == null || scanPlayer.getChunkTrackingView().contains(pos)) {
            return;
        }
        scanPlayer.connection.send(new ClientboundForgetLevelChunkPacket(pos));
    }

    private static void configureClientChunkCacheForScan() {
        if (scanPlayer.connection == null) return;
        scanPlayer.connection.send(new ClientboundSetChunkCacheRadiusPacket(scanClientChunkRadius));
        scanPlayer.connection.send(new ClientboundSetChunkCacheCenterPacket(centerChunkX, centerChunkZ));
    }

    private static void restoreClientChunkCacheView() {
        if (scanPlayer == null || scanPlayer.connection == null) return;
        ChunkPos current = scanPlayer.chunkPosition();
        scanPlayer.connection.send(new ClientboundSetChunkCacheCenterPacket(current.x(), current.z()));
        scanPlayer.connection.send(new ClientboundSetChunkCacheRadiusPacket(originalClientChunkRadius));
    }

    /**
     * Release all outstanding tickets and flush any pending forget packets,
     * then reset all state fields.
     */
    private static void cleanUp() {
        scanning = false;

        if (loading != null && chunkCache != null) {
            for (ChunkPos cp : loading)
                chunkCache.removeTicketWithRadius(ChunkTickets.LOAD_ONLY, cp, 0);
        }

        if (pendingForget != null) {
            for (ChunkPos cp : pendingForget.keySet()) {
                forgetOnClient(cp);
                if (chunkCache != null)
                    chunkCache.removeTicketWithRadius(ChunkTickets.LOAD_ONLY, cp, 0);
            }
        }

        restoreClientChunkCacheView();

        pending       = null;
        loading       = null;
        pendingForget = null;
        progressTarget = null;
        activeServer   = null;
        scanLevel      = null;
        chunkCache     = null;
        scanPlayer     = null;
        scanRadius     = 0;
        scanClientChunkRadius = 0;
        originalClientChunkRadius = 0;
    }
}
