package com.oceandepths.command;

import com.oceandepths.OceanDepths;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.TicketType;

/**
 * Chunk ticket used by /scan and /oceandepths stats.
 *
 * It loads chunks to full status without ticking them, and it is never saved,
 * so a server that stops mid-command does not leave chunks force-loaded. It is
 * also separate from /forceload's tickets, so releasing it never unloads a
 * chunk the player force-loaded.
 */
public final class ChunkTickets {

    public static final TicketType LOAD_ONLY = new TicketType(TicketType.NO_TIMEOUT, TicketType.FLAG_LOADING);

    private ChunkTickets() {
    }

    public static void register() {
        Registry.register(BuiltInRegistries.TICKET_TYPE, Identifier.fromNamespaceAndPath(OceanDepths.MOD_ID, "command_load"), LOAD_ONLY);
    }
}
