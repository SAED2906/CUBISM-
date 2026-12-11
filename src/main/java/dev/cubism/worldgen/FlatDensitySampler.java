package dev.cubism.worldgen;

import dev.cubism.cube.SeamLayout;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;

/** Provides the flat terrain surface to vanilla height, spawn and structure sampling. */
public record FlatDensitySampler(SeamLayout layout) implements DensityFunction.SimpleFunction {
	@Override public double compute(DensityFunction.FunctionContext point) {
		return layout.inRegion(point.blockX(), point.blockZ()) ? layout.depthAt(point.blockX(), point.blockY(), point.blockZ()) : -1.0;
	}

	@Override public double minValue() { return Integer.MIN_VALUE; }
	@Override public double maxValue() { return Integer.MAX_VALUE; }
	@Override public KeyDispatchDataCodec<? extends DensityFunction> codec() { return DensityFunctions.zero().codec(); }
}
