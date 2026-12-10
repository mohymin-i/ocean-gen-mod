package com.oceandepths.mixin;

import net.minecraft.server.commands.LocateCommand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;

/**
 * Increases the /locate structure search radius from 100 chunks to 1000 chunks,
 * giving a 2001×2001 chunk search area instead of the default 201×201.
 */
@Mixin(LocateCommand.class)
public class LocateCommandMixin {

    @ModifyConstant(method = "locateStructure", constant = @Constant(intValue = 100))
    private static int increaseLocateRadius(int original) {
        return 1000;
    }
}
