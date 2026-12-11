package dev.cubism.mixin.worldgen;

import dev.cubism.cube.SeamLayout;
import dev.cubism.worldgen.SeamRandomState;
import dev.cubism.worldgen.SeamTerrainGraphs;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.RandomState;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(RandomState.class)
public abstract class RandomStateMixin implements SeamRandomState {
	@Shadow @Final private NoiseRouter router;
	@Shadow @Final private Climate.Sampler sampler;
	@Unique private volatile @Nullable SeamTerrainGraphs cubism$terrain;

	@Override
	public void cubism$enableSeams(SeamLayout layout, int temperature, int humidity) {
		this.cubism$terrain = SeamTerrainGraphs.create(this.router, this.sampler, layout, temperature, humidity);
	}

	@Inject(method = "router", at = @At("HEAD"), cancellable = true)
	private void cubism$router(CallbackInfoReturnable<NoiseRouter> cir) {
		var terrain = this.cubism$terrain;
		if (terrain != null) cir.setReturnValue(terrain.router());
	}

	@Inject(method = "sampler", at = @At("HEAD"), cancellable = true)
	private void cubism$sampler(CallbackInfoReturnable<Climate.Sampler> cir) {
		var terrain = this.cubism$terrain;
		if (terrain != null) cir.setReturnValue(terrain.climate());
	}
}
