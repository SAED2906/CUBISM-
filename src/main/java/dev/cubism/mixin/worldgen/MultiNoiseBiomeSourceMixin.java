package dev.cubism.mixin.worldgen;

import dev.cubism.worldgen.CubeClimate;
import net.minecraft.core.Holder;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Chunk generation and structure searches share the face rules of the cube.
 */
@Mixin(MultiNoiseBiomeSource.class)
public abstract class MultiNoiseBiomeSourceMixin implements CubeClimate.Source {
	@Unique
	private volatile @Nullable CubeClimate cubism$climate;

	@Shadow
	protected abstract Climate.ParameterList<Holder<Biome>> parameters();

	@Override
	public @Nullable CubeClimate cubism$climate() {
		return this.cubism$climate;
	}

	@Override
	public void cubism$setClimate(@Nullable CubeClimate climate) {
		this.cubism$climate = climate;
	}

	@Override
	public Climate.ParameterList<Holder<Biome>> cubism$parameters() {
		return this.parameters();
	}

	@Inject(method = "getNoiseBiome(IIILnet/minecraft/world/level/biome/Climate$Sampler;)Lnet/minecraft/core/Holder;",
		at = @At("HEAD"), cancellable = true)
	private void cubism$faceBiome(int x, int y, int z, Climate.Sampler sampler, CallbackInfoReturnable<Holder<Biome>> cir) {
		CubeClimate climate = this.cubism$climate;
		if (climate != null) cir.setReturnValue(climate.atStorage(x, y, z, sampler.sample(x, y, z)));
	}
}
