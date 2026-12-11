package dev.cubism.mixin.worldgen;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cubism.cube.SeamLayout;
import net.minecraft.core.QuartPos;
import net.minecraft.world.level.biome.BiomeResolver;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(NoiseBasedChunkGenerator.class)
public abstract class ChunkGeneratorBiomesMixin {
	/** Reuse the lowest sampled biome below the wedge, where terrain is cleared. */
	@WrapOperation(method = "doCreateBiomes", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/level/chunk/ChunkAccess;fillBiomesFromNoise(Lnet/minecraft/world/level/biome/BiomeResolver;Lnet/minecraft/world/level/biome/Climate$Sampler;)V"))
	private void cubism$biomesFromGenerationFloor(ChunkAccess chunk, BiomeResolver resolver, Climate.Sampler sampler,
		Operation<Void> original) {
		SeamLayout layout = SeamLayout.of((NoiseBasedChunkGenerator) (Object) this);
		if (layout != null) {
			int floor = layout.generationFloor(chunk.getPos());
			if (floor != Integer.MIN_VALUE) {
				int from = QuartPos.fromBlock(Math.min(floor, chunk.getMaxBuildHeight() - 1));
				original.call(chunk, (BiomeResolver) (x, y, z, climate) -> resolver.getNoiseBiome(x, Math.max(y, from), z, climate), sampler);
				return;
			}
		}
		original.call(chunk, resolver, sampler);
	}
}
