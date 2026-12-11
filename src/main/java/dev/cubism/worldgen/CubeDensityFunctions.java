package dev.cubism.worldgen;

import dev.cubism.cube.CubePlanetMath;
import dev.cubism.cube.SeamLayout;
import java.util.IdentityHashMap;
import java.util.Map;
import net.minecraft.util.KeyDispatchDataCodec;
import net.minecraft.util.Mth;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.DensityFunctions;
import net.minecraft.world.level.levelgen.Noises;
import net.minecraft.world.level.levelgen.NoiseRouter;
import net.minecraft.world.level.levelgen.synth.BlendedNoise;
import net.neoforged.fml.ModList;

/** Rewrites the seeded vanilla graph, leaving its interpolation and cache nodes in chunk coordinates. */
public final class CubeDensityFunctions {
	private CubeDensityFunctions() {}

	static NoiseRouter withClimateShift(NoiseRouter r, int temperature, int humidity) {
		return new NoiseRouter(r.barrierNoise(), r.fluidLevelFloodednessNoise(), r.fluidLevelSpreadNoise(), r.lavaNoise(),
			shifted(r.temperature(), temperature), shifted(r.vegetation(), humidity), r.continents(), r.erosion(),
			r.depth(), r.ridges(), r.initialDensityWithoutJaggedness(), r.finalDensity(), r.veinToggle(), r.veinRidged(), r.veinGap());
	}

	static Climate.Sampler sampler(Climate.Sampler original, SeamLayout layout, boolean storage, int temperature, int humidity) {
		DensityFunction.Visitor visitor = visitor(layout, storage);
		Climate.Sampler folded = new Climate.Sampler(shifted(original.temperature().mapAll(visitor), temperature),
			shifted(original.humidity().mapAll(visitor), humidity), original.continentalness().mapAll(visitor),
			original.erosion().mapAll(visitor), original.depth().mapAll(visitor), original.weirdness().mapAll(visitor),
			original.spawnTarget());
		// Forgified Fabric API seeds vanilla RandomState's sampler. Its biome hooks also read the seed on ours.
		if (ModList.get().isLoaded("fabric_biome_api_v1")) {
			try {
				long seed = (long) Climate.Sampler.class.getMethod("fabric_getSeed").invoke(original);
				Climate.Sampler.class.getMethod("fabric_setSeed", long.class).invoke(folded, seed);
			} catch (ReflectiveOperationException e) {
				throw new IllegalStateException("Could not copy the Forgified Fabric API biome sampler seed", e);
			}
		}
		return folded;
	}

	private static DensityFunction shifted(DensityFunction function, int hundredths) {
		return hundredths == 0 ? function : DensityFunctions.add(function, DensityFunctions.constant(hundredths / 100.0));
	}

	static DensityFunction.Visitor visitor(SeamLayout layout, boolean storage) {
		return new DensityFunction.Visitor() {
			private final Map<DensityFunction, DensityFunction> transformed = new IdentityHashMap<>();

			@Override
			public DensityFunction apply(DensityFunction function) {
				return this.transformed.computeIfAbsent(function, this::transform);
			}

			private DensityFunction transform(DensityFunction function) {
				if (function instanceof DensityFunctions.YClampedGradient gradient) {
					return new RadialGradient(gradient, layout, storage);
				}
				if (function instanceof DensityFunctions.Noise noise) {
					if (noise.yScale() == 0.0) {
						return new SurfaceNoise(noise, noise.noise(), noise.xzScale(), null, null, null, layout, storage);
					}
					return storage ? new SeamDensity(noise, layout, noise.yScale() != noise.xzScale()) : noise;
				}
				if (function instanceof DensityFunctions.ShiftedNoise noise && noise.yScale() == 0.0) {
					return new SurfaceNoise(noise, noise.noise(), noise.xzScale(), noise.shiftX(), noise.shiftY(), noise.shiftZ(), layout, storage);
				}
				if (storage && function instanceof BlendedNoise) {
					return new SeamDensity(function, layout, layout.nether);
				}
				return function;
			}
		};
	}

	private record RadialGradient(DensityFunctions.YClampedGradient original, SeamLayout layout, boolean storage)
		implements DensityFunction.SimpleFunction {
		@Override
		public double compute(DensityFunction.FunctionContext point) {
			int x = point.blockX(), y = point.blockY(), z = point.blockZ();
			if (storage) {
				int[] cube = new int[3];
				layout.toCube(layout.faceIndexAt(x), x, y, z, cube);
				x = cube[0];
				y = cube[1];
				z = cube[2];
			}
			int dy = y - layout.centerY;
			double height = layout.nether && Math.max(original.fromY(), original.toY()) <= 64
				? Math.max(Math.abs(x), Math.max(Math.abs(dy), Math.abs(z))) - layout.radius
				: CubePlanetMath.roundedCubeDistance(x, dy, z, layout.radius, layout.edgeRounding());
			int core = layout.radius - layout.innerBedrockRadius;
			double vanillaY = height >= 0 ? layout.surfaceY + height : layout.surfaceY
				- (height <= -core ? 128 : CubePlanetMath.vanillaDepth((float) -height, layout.deepslateDepth, core));
			return Mth.clampedMap(vanillaY, original.fromY(), original.toY(), original.fromValue(), original.toValue());
		}

		@Override public double minValue() { return original.minValue(); }
		@Override public double maxValue() { return original.maxValue(); }
		@Override public KeyDispatchDataCodec<? extends DensityFunction> codec() { return original.codec(); }
	}

	private record SurfaceNoise(DensityFunction original, DensityFunction.NoiseHolder noise, double scale,
		@org.jspecify.annotations.Nullable DensityFunction shiftX, @org.jspecify.annotations.Nullable DensityFunction shiftY,
		@org.jspecify.annotations.Nullable DensityFunction shiftZ, SeamLayout layout, boolean storage)
		implements DensityFunction.SimpleFunction {
		@Override
		public double compute(DensityFunction.FunctionContext point) {
			int x = point.blockX(), y = point.blockY(), z = point.blockZ();
			if (storage) {
				int[] cube = new int[3];
				layout.toCube(layout.faceIndexAt(x), x, y, z, cube);
				x = cube[0];
				y = cube[1];
				z = cube[2];
			}
			var surface = new double[3];
			int radius = layout.nether ? layout.radius + layout.openHeight / 2 : layout.radius;
			CubePlanetMath.roundedCubeSurfacePoint(x, y - layout.centerY, z, radius, layout.edgeRounding(), surface);
			double sx = 0, sy = 0, sz = 0;
			if (shiftX != null && shiftY != null && shiftZ != null) {
				var sample = new DensityFunction.SinglePointContext(Mth.floor(surface[0]), Mth.floor(surface[1]), Mth.floor(surface[2]));
				DensityFunction xShift = unwrapShift(shiftX);
				DensityFunction yShift = unwrapShift(shiftY);
				DensityFunction zShift = unwrapShift(shiftZ);
				sx = surfaceShift(xShift, sample, surface);
				sz = surfaceShift(zShift, sample, surface);
				DensityFunction.NoiseHolder warp = shiftNoise(xShift);
				// Vanilla has no Y warp for planar climate noise. The folded surface has three varying axes.
				sy = warp != null && yShift.minValue() == yShift.maxValue()
					? 4.0 * warp.getValue(surface[1] * 0.25, surface[2] * 0.25, surface[0] * 0.25)
					: surfaceShift(yShift, sample, surface);
			}
			double value = noise.getValue(surface[0] * scale + sx, surface[1] * scale + sy, surface[2] * scale + sz);
			return noise.noiseData().is(Noises.CONTINENTALNESS) || noise.noiseData().is(Noises.CONTINENTALNESS_LARGE)
				? land((float) value, layout.land()) : value;
		}

		@Override public double minValue() { return Math.min(-2, original.minValue()); }
		@Override public double maxValue() { return Math.max(2, original.maxValue()); }
		@Override public KeyDispatchDataCodec<? extends DensityFunction> codec() { return original.codec(); }
	}

	private static DensityFunction unwrapShift(DensityFunction shift) {
		while (true) {
			if (shift instanceof DensityFunctions.HolderHolder reference) shift = reference.function().value();
			else if (shift instanceof DensityFunctions.MarkerOrMarked marker) shift = marker.wrapped();
			else return shift;
		}
	}

	private static DensityFunction.@org.jspecify.annotations.Nullable NoiseHolder shiftNoise(DensityFunction shift) {
		if (shift instanceof DensityFunctions.ShiftA a) return a.offsetNoise();
		if (shift instanceof DensityFunctions.ShiftB b) return b.offsetNoise();
		return shift instanceof DensityFunctions.Shift full ? full.offsetNoise() : null;
	}

	private static double surfaceShift(DensityFunction shift, DensityFunction.FunctionContext sample, double[] surface) {
		DensityFunction.NoiseHolder warp = shiftNoise(shift);
		if (warp == null) return shift.compute(sample);
		double x = surface[0] * 0.25, y = surface[1] * 0.25, z = surface[2] * 0.25;
		return 4.0 * (shift instanceof DensityFunctions.ShiftB ? warp.getValue(z, x, y) : warp.getValue(x, y, z));
	}

	/** Biases continents toward sea or land while retaining the terrain's variation. */
	public static float land(float value, int land) {
		if (land == 0) return value;
		float end = land < 0 ? Math.min(-0.22F, value * 0.4F - 0.62F) : Math.max(0.05F, value * 0.4F + 0.5F);
		return Mth.lerp(Math.abs(land) / 100.0F, value, end);
	}
}
