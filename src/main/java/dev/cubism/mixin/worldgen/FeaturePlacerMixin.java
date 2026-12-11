package dev.cubism.mixin.worldgen;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import dev.cubism.worldgen.structure.FeatureTransaction;
import dev.cubism.core.CoreCavern;
import dev.cubism.cube.SeamLayout;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.feature.SnowAndFreezeFeature;
import net.minecraft.world.level.levelgen.feature.ConfiguredFeature;
import org.spongepowered.asm.mixin.Mixin;

@Mixin(ConfiguredFeature.class)
public abstract class FeaturePlacerMixin {
	@WrapMethod(method = "place")
	private boolean cubism$wholeOrNothing(WorldGenLevel level, ChunkGenerator generator, RandomSource random, BlockPos origin,
		Operation<Boolean> original) {
		Feature<?> feature = ((ConfiguredFeature<?, ?>) (Object) this).feature();
		SeamLayout layout = SeamLayout.at(level.getLevel(), origin);
		// Snow and ice cover a whole chunk, one block per column: nothing of it can float.
		// A flat cube has no features, as vanilla Superflat. Cold biomes still freeze and snow, and the core keeps its cavern.
		if (layout != null && layout.flat() != null && !(feature instanceof SnowAndFreezeFeature) && !(feature instanceof CoreCavern)) {
			return false;
		}
		if (layout == null || feature instanceof SnowAndFreezeFeature) {
			return original.call(level, generator, random, origin);
		}
		return FeatureTransaction.place(layout, origin, () -> original.call(level, generator, random, origin), level);
	}
}
