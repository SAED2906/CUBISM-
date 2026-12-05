package dev.cubism.cube;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.util.Mth;

import java.util.List;
import java.util.Optional;

/** An authored block profile with optional face craters and seam-continuous surface relief. */
public record PlanetTerrain(Block surface, Block subsurface, Block foundation, List<Crater> craters, Optional<Relief> noise, Optional<IceShelfTerrain> iceShelf) {
	public static final Codec<PlanetTerrain> CODEC = RecordCodecBuilder.create(i -> i.group(
		BuiltInRegistries.BLOCK.byNameCodec().fieldOf("surface").forGetter(PlanetTerrain::surface),
		BuiltInRegistries.BLOCK.byNameCodec().fieldOf("subsurface").forGetter(PlanetTerrain::subsurface),
		BuiltInRegistries.BLOCK.byNameCodec().fieldOf("foundation").forGetter(PlanetTerrain::foundation),
		Crater.CODEC.listOf(0, 96).optionalFieldOf("craters", List.of()).forGetter(PlanetTerrain::craters),
		Relief.CODEC.optionalFieldOf("noise").forGetter(PlanetTerrain::noise),
		IceShelfTerrain.CODEC.optionalFieldOf("ice_shelf").forGetter(PlanetTerrain::iceShelf)
	).apply(i, PlanetTerrain::new));

	public int elevation(int face, int x, int z) {
		double floor = 0;
		double rim = 0;
		for (Crater crater : this.craters) {
			if (crater.face != face) {
				continue;
			}
			double d = Math.hypot(x - crater.x, z - crater.z) / crater.radius;
			if (d < 1.0) {
				floor = Math.min(floor, -crater.depth * (1.0 - d * d));
			}
			rim = Math.max(rim, crater.rim * Math.max(0.0, 1.0 - Math.abs(d - 1.0) / 0.22));
		}
		return (int) Math.round(floor + rim);
	}

	public record Relief(double amplitude, double wavelength, int northPoleClearance) {
		private static final Codec<Relief> CODEC = RecordCodecBuilder.create(i -> i.group(
			Codec.doubleRange(0, 32).fieldOf("amplitude").forGetter(Relief::amplitude),
			Codec.doubleRange(4, 512).fieldOf("wavelength").forGetter(Relief::wavelength),
			Codec.intRange(0, 32).optionalFieldOf("north_pole_clearance", 0).forGetter(Relief::northPoleClearance)
		).apply(i, Relief::new));

		/** Sample the same surface point from either side of a face boundary. */
		public double height(long seed, double x, double y, double z) {
			double frequency = 1.0 / this.wavelength;
			double terrain = 0.66 * sample(seed, x * frequency, y * frequency, z * frequency)
				+ 0.24 * sample(seed + 1, x * frequency * 2.1, y * frequency * 2.1, z * frequency * 2.1)
				+ 0.10 * sample(seed + 2, x * frequency * 5.3, y * frequency * 5.3, z * frequency * 5.3);
			double mask = y > 0 && this.northPoleClearance > 0
				? fade(Math.clamp((Math.hypot(x, z) - this.northPoleClearance) / 10.0, 0, 1)) : 1;
			return terrain * this.amplitude * mask;
		}

		static double sample(long seed, double x, double y, double z) {
			int ix = Mth.floor(x), iy = Mth.floor(y), iz = Mth.floor(z);
			double u = fade(x - ix), v = fade(y - iy), w = fade(z - iz);
			return Mth.lerp(w,
				Mth.lerp(v, Mth.lerp(u, lattice(seed, ix, iy, iz), lattice(seed, ix + 1, iy, iz)),
					Mth.lerp(u, lattice(seed, ix, iy + 1, iz), lattice(seed, ix + 1, iy + 1, iz))),
				Mth.lerp(v, Mth.lerp(u, lattice(seed, ix, iy, iz + 1), lattice(seed, ix + 1, iy, iz + 1)),
					Mth.lerp(u, lattice(seed, ix, iy + 1, iz + 1), lattice(seed, ix + 1, iy + 1, iz + 1))));
		}

		private static double lattice(long seed, int x, int y, int z) {
			return (hash(seed, x, y, z) >>> 11) * 0x1.0p-52 - 1;
		}

		static long hash(long seed, int x, int y, int z) {
			long hash = seed ^ (x * 0x9E3779B97F4A7C15L) ^ (y * 0xD1B54A32D192ED03L) ^ (z * 0x94D049BB133111EBL);
			hash = (hash ^ hash >>> 30) * 0xBF58476D1CE4E5B9L;
			hash = (hash ^ hash >>> 27) * 0x94D049BB133111EBL;
			return hash ^ hash >>> 31;
		}

		private static double fade(double x) {
			return x * x * x * (x * (x * 6 - 15) + 10);
		}
	}

	public record Crater(int face, int x, int z, int radius, int depth, int rim) {
		public static final Codec<Crater> CODEC = RecordCodecBuilder.create(i -> i.group(
			Codec.intRange(0, 5).fieldOf("face").forGetter(Crater::face),
			Codec.intRange(-4096, 4096).fieldOf("x").forGetter(Crater::x),
			Codec.intRange(-4096, 4096).fieldOf("z").forGetter(Crater::z),
			Codec.intRange(4, 1024).fieldOf("radius").forGetter(Crater::radius),
			Codec.intRange(1, 96).fieldOf("depth").forGetter(Crater::depth),
			Codec.intRange(0, 32).optionalFieldOf("rim", 0).forGetter(Crater::rim)
		).apply(i, Crater::new));
	}
}
