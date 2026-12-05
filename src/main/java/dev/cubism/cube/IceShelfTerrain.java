package dev.cubism.cube;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.cubism.cube.PlanetTerrain.Relief;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jspecify.annotations.Nullable;

/** A polar ocean beneath plates of sea ice. Heights are offsets from the rounded cube surface. */
public record IceShelfTerrain(int plateSize, int iceThickness, int oceanDepth) {
	public static final Codec<IceShelfTerrain> CODEC = RecordCodecBuilder.create(i -> i.group(
		Codec.intRange(36, 192).fieldOf("plate_size").forGetter(IceShelfTerrain::plateSize),
		Codec.intRange(12, 28).fieldOf("ice_thickness").forGetter(IceShelfTerrain::iceThickness),
		Codec.intRange(48, 100).fieldOf("ocean_depth").forGetter(IceShelfTerrain::oceanDepth)
	).apply(i, IceShelfTerrain::new));

	private static final double WATER_LEVEL = -9;
	public static final int OCEAN_COLOR = 0x123451;
	public static final int SNOW_COLOR = 0xD9E9F2;
	public static final int ICE_COLOR = 0x659DBC;
	public static final int RIDGE_COLOR = 0x88BEDC;
	public static final int MAX_HEIGHT = 26;

	public void fill(ChunkAccess chunk, SeamLayout layout, long seed, BlockState foundation) {
		int minX = chunk.getPos().getMinBlockX(), minZ = chunk.getPos().getMinBlockZ();
		int face = layout.faceIndexAt(minX + 8);
		int centreY = layout.offsetY(face);
		int radius = layout.radius, rounding = layout.edgeRounding();
		int core = radius - rounding;
		int top = Math.min(chunk.getMaxY() - 1, layout.surfaceY + MAX_HEIGHT);
		int[] cube = new int[3];
		double[] surface = new double[3];
		var position = new BlockPos.MutableBlockPos();
		double polarScale = layout.polarScale();
		for (int x = minX; x < minX + 16; x++) {
			for (int z = minZ; z < minZ + 16; z++) {
				int u = x - layout.offsetX(face);
				if (!layout.inRegion(x, z) || Math.abs(u) > radius + MAX_HEIGHT || Math.abs(z) > radius + MAX_HEIGHT) {
					continue;
				}
				// Along flat sections the whole column projects to the same point. On rounded edges project each
				// voxel to the common curved surface, so both face grids cut the same fracture at their boundary.
				boolean flat = Math.abs(u) <= core && Math.abs(z) <= core;
				Column column = null;
				if (flat) {
					layout.toCube(face, x, centreY + radius, z, cube);
					CubePlanetMath.roundedCubeSurfacePoint(cube[0], (cube[1] - centreY) / polarScale, cube[2],
						radius, rounding, surface);
					column = sample(seed, surface[0], surface[1], surface[2]);
				}
				for (int y = Math.max(chunk.getMinY(), centreY); y <= top; y++) {
					layout.toCube(face, x, y, z, cube);
					if (layout.ownerFace(cube[0], cube[1], cube[2]) != face) {
						continue;
					}
					double bodyY = (cube[1] - centreY) / polarScale;
					double height = CubePlanetMath.roundedCubeDistance(cube[0], bodyY, cube[2], radius, rounding);
					if (height > MAX_HEIGHT) {
						continue;
					}
					if (height < -this.oceanDepth - 9) {
						chunk.setBlockState(position.set(x, y, z), foundation, 0);
						continue;
					}
					if (!flat) {
						CubePlanetMath.roundedCubeSurfacePoint(cube[0], bodyY, cube[2], radius, rounding, surface);
						column = sample(seed, surface[0], surface[1], surface[2]);
					}
					BlockState state = column.block(height, foundation, flat);
					if (state != null) {
						chunk.setBlockState(position.set(x, y, z), state, 0);
					}
				}
			}
		}
		Heightmap.primeHeightmaps(chunk, EnumSet.of(Heightmap.Types.WORLD_SURFACE_WG, Heightmap.Types.OCEAN_FLOOR_WG));
	}

	public Column sample(long seed, double x, double y, double z) {
		// Turn the seed lattice obliquely to the face axes, then bend it at plate and shoreline scales.
		double px = (2 * x - y + 2 * z) / 3;
		double py = (2 * x + 2 * y - z) / 3;
		double pz = (-x + 2 * y + 2 * z) / 3;
		double warpedX = (px + displacement(seed + 11, px, py, pz)) / this.plateSize;
		double warpedY = (py + displacement(seed + 12, px, py, pz)) / this.plateSize;
		double warpedZ = (pz + displacement(seed + 13, px, py, pz)) / this.plateSize;
		double fracture = faultDistance(seed, warpedX, warpedY, warpedZ) * this.plateSize;
		double spreading = noise(seed + 21, x, y, z, 71);
		double shear = noise(seed + 22, x, y, z, 29);
		double width = 4.6 + 3.2 * spreading + 1.7 * shear;
		double shoulder = fracture - width;

		// Converging plates pile up into ridges. Eroded banks expose the blue ice below the snow.
		double ridge = Math.max(0, 1 - Math.abs(shoulder - 7 - 2 * shear) / 8);
		double drift = 0.72 * noise(seed + 31, x, y, z, 41) + 0.28 * noise(seed + 32, x, y, z, 13);
		double crest = 4 + 4 * drift + ridge * (9 - 5 * spreading + 3 * shear);
		double iceTop = Mth.lerp(smooth((shoulder + 1) / 6), WATER_LEVEL - 5, crest);
		double coldBottom = WATER_LEVEL - this.iceThickness * (0.52 + 0.23 * drift);
		boolean bareIce = ridge > 0.26 || shoulder < 12 || drift < -0.08;

		double seabed = noise(seed + 52, x, y, z, 51);
		double vent = noise(seed + 53, x, y, z, 22);
		double chimney = smooth((vent - 0.31) / 0.58);
		// Near the strongest vents, the underside forms a vaulted pocket that can rise above the water.
		double melt = smooth((vent - 0.14) / 0.53) * smooth(shoulder / 10);
		double iceBottom = Mth.lerp(melt, coldBottom, -3);
		double floor = -this.oceanDepth + 6 * seabed + 14 * chimney;
		int kelp = seabed > -0.12 && chimney < 0.25 && noise(seed + 54, x, y, z, 17) > 0.13
			&& Relief.hash(seed + 55, Mth.floor(x), Mth.floor(y), Mth.floor(z)) % 7 == 0
			? 5 + (int) (6 * (seabed + 1)) : 0;
		return new Column(iceTop, iceBottom, floor, bareIce, chimney, kelp);
	}

	/** Distance to the bisector of the two nearest seeded sites in the warped three-dimensional lattice. */
	private static double faultDistance(long seed, double x, double y, double z) {
		int cellX = Mth.floor(x), cellY = Mth.floor(y), cellZ = Mth.floor(z);
		double first = Double.POSITIVE_INFINITY, second = Double.POSITIVE_INFINITY;
		double nearX = 0, nearY = 0, nearZ = 0, nextX = 0, nextY = 0, nextZ = 0;
		for (int iz = cellZ - 2; iz <= cellZ + 2; iz++) {
			double dz = latticeGap(z - iz);
			for (int iy = cellY - 2; iy <= cellY + 2; iy++) {
				double dy = latticeGap(y - iy);
				for (int ix = cellX - 2; ix <= cellX + 2; ix++) {
					double dx = latticeGap(x - ix);
					if (squared(dx, dy, dz) >= second) {
						continue;
					}
					long hash = Relief.hash(seed, ix, iy, iz);
					double siteX = ix + jitter(hash), siteY = iy + jitter(hash >>> 16), siteZ = iz + jitter(hash >>> 32);
					double distance = squared(siteX - x, siteY - y, siteZ - z);
					if (distance < first) {
						second = first;
						nextX = nearX;
						nextY = nearY;
						nextZ = nearZ;
						first = distance;
						nearX = siteX;
						nearY = siteY;
						nearZ = siteZ;
					} else if (distance < second) {
						second = distance;
						nextX = siteX;
						nextY = siteY;
						nextZ = siteZ;
					}
				}
			}
		}
		return (second - first) / (2 * Math.sqrt(squared(nextX - nearX, nextY - nearY, nextZ - nearZ)));
	}

	private static double squared(double x, double y, double z) {
		return x * x + y * y + z * z;
	}

	private static double latticeGap(double offset) {
		return Math.max(Math.abs(offset - 0.5) - 0.36, 0);
	}

	private static double jitter(long hash) {
		return 0.14 + 0.72 * (hash & 0xFFFF) / 65535;
	}

	private static double displacement(long seed, double x, double y, double z) {
		return 28 * noise(seed, x, y, z, 110) + 10 * noise(seed + 101, x, y, z, 49)
			+ 3 * noise(seed + 102, x, y, z, 19);
	}

	private static double noise(long seed, double x, double y, double z, double length) {
		return Relief.sample(seed, x / length, y / length, z / length);
	}

	private static double smooth(double x) {
		double t = Math.clamp(x, 0, 1);
		return t * t * (3 - 2 * t);
	}

	public record Column(double iceTop, double iceBottom, double floor, boolean bareIce, double chimney, int kelp) {
		public int mapHeight() {
			return (int) Math.floor(Math.max(iceTop, WATER_LEVEL));
		}

		public int mapColor() {
			if (iceTop < WATER_LEVEL) return OCEAN_COLOR;
			if (iceTop < 0) return 0x3D7497;
			if (bareIce) return iceTop > 7 ? RIDGE_COLOR : ICE_COLOR;
			return SNOW_COLOR;
		}

		public @Nullable BlockState block(double height, BlockState foundation, boolean growsKelp) {
			if (height <= floor) {
				if (floor - height < 3) {
					if (chimney > 0.75 && floor - height < 1) return Blocks.MAGMA_BLOCK.defaultBlockState();
					if (chimney > 0.26) return Blocks.BASALT.defaultBlockState();
					if (floor - height < 1) return Blocks.GRAVEL.defaultBlockState();
				}
				return foundation;
			}
			if (height >= iceBottom && height <= iceTop) {
				if ((bareIce && iceTop - height < 3) || height - iceBottom < 2) return Blocks.BLUE_ICE.defaultBlockState();
				if (iceTop - height < 1 && iceTop > 0) return Blocks.SNOW_BLOCK.defaultBlockState();
				return Blocks.PACKED_ICE.defaultBlockState();
			}
			if (height <= WATER_LEVEL) {
				if (growsKelp && height <= floor + kelp) {
					return height + 1 > floor + kelp ? Blocks.KELP.defaultBlockState() : Blocks.KELP_PLANT.defaultBlockState();
				}
				return Blocks.WATER.defaultBlockState();
			}
			return null;
		}
	}
}
