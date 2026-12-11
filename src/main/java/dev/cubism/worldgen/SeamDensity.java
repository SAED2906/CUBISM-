package dev.cubism.worldgen;

import dev.cubism.cube.SeamLayout;
import net.minecraft.core.Direction;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.world.level.levelgen.DensityFunction;

/** Samples a seeded density leaf in cube coordinates or blends upright samples near a seam. */
public record SeamDensity(DensityFunction input, SeamLayout layout, boolean upright) implements DensityFunction.SimpleFunction {
	private static final int BLEND = 16;

	@Override
	public double compute(DensityFunction.FunctionContext point) {
		int[] cube = new int[3];
		int face = layout.faceIndexAt(point.blockX());
		layout.toCube(face, point.blockX(), point.blockY(), point.blockZ(), cube);
		if (!upright) {
			return input.compute(new DensityFunction.SinglePointContext(cube[0], cube[1], cube[2]));
		}
		int[] relative = {cube[0], cube[1] - layout.centerY, cube[2]};
		int largest = Math.max(Math.abs(relative[0]), Math.max(Math.abs(relative[1]), Math.abs(relative[2])));
		int[] storage = new int[3];
		double sum = 0.0;
		int weights = 0;
		for (int axis = 0; axis < 3; axis++) {
			int weight = BLEND - (largest - Math.abs(relative[axis]));
			if (weight <= 0) continue;
			Direction owner = Direction.fromAxisAndDirection(Direction.Axis.values()[axis],
				relative[axis] < 0 ? Direction.AxisDirection.NEGATIVE : Direction.AxisDirection.POSITIVE);
			int source = SeamLayout.indexOf(owner);
			double value;
			if (source == face) {
				value = input.compute(point);
			} else {
				layout.toStorage(source, cube[0], cube[1], cube[2], storage);
				value = input.compute(new DensityFunction.SinglePointContext(storage[0], storage[1], storage[2]));
			}
			sum += weight * value;
			weights += weight;
		}
		return sum / weights;
	}

	@Override public double minValue() { return input.minValue(); }
	@Override public double maxValue() { return input.maxValue(); }
	@Override public KeyDispatchDataCodec<? extends DensityFunction> codec() { return input.codec(); }
}
