package dev.cubism.client.mixin.render;

import dev.cubism.worldgen.MoonDust;
import java.util.List;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.color.block.BlockTintSources;
import net.minecraft.core.registries.BuiltInRegistries;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(BlockColors.class)
public abstract class BlockColorsMixin {
	@Inject(method = "createDefault", at = @At("RETURN"))
	private static void cubism$moonDustTint(CallbackInfoReturnable<BlockColors> cir) {
		BuiltInRegistries.BLOCK.getOptional(MoonDust.ID).ifPresent(dust ->
			cir.getReturnValue().register(List.of(BlockTintSources.grassBlock()), dust));
	}
}
