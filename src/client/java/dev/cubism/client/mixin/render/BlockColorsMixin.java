package dev.cubism.client.mixin.render;

import dev.cubism.client.render.MoonDustTint;
import dev.cubism.worldgen.MoonDust;
import net.minecraft.resources.ResourceLocation;
import java.util.List;
import net.minecraft.client.color.block.BlockColors;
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
			cir.getReturnValue().register(List.of(new MoonDustTint(false)), dust));
		BuiltInRegistries.BLOCK.getOptional(ResourceLocation.fromNamespaceAndPath("cubism", "martian_sand")).ifPresent(sand ->
			cir.getReturnValue().register(List.of(new MoonDustTint(true)), sand));
	}
}
