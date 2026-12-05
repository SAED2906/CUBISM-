package dev.cubism.cube;

import dev.cubism.gravity.GravityStone;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.levelgen.Heightmap;

public final class HollowTerrain {
	public static final Identifier ID = Identifier.fromNamespaceAndPath("cubism", "hollow");
	public static final Identifier DRIFT = Identifier.fromNamespaceAndPath("cubism", "drift");
	public static final int CELL = 8;
	private static final int RELIEF = 12;

	private HollowTerrain() {}

	public static boolean isHollow(SeamLayout layout) {
		return layout != null && ID.equals(layout.gridId());
	}

	public static double outerHeight(double x, double y, double z) {
		return 4.0 * PlanetTerrain.Relief.sample(8345, x / 32, y / 32, z / 32)
			+ 2.2 * PlanetTerrain.Relief.sample(9427, x / 11, y / 11, z / 11);
	}

	public static boolean inBore(double x, double y, double z) {
		// Two mouths open into the central chamber, with asymmetric walls and a wider lip.
		double bx = x - 6.0 * Math.sin(z * 0.055);
		double by = y - 4.0 * Math.cos(z * 0.042);
		double opening = 17.0 + 4.0 * Math.sin(z * 0.043) + 2.0 * Math.cos(y * 0.16);
		return bx * bx + by * by < opening * opening;
	}

	private record Shaft(double x, double y, double z, double width) {
		private static Shaft toward(double x, double y, double z, double width) {
			double length = Math.sqrt(x * x + y * y + z * z);
			return new Shaft(x / length, y / length, z / length, width);
		}

		double distanceSquared(double px, double py, double pz, double lengthSquared) {
			double along = x * px + y * py + z * pz;
			return along > 0 ? lengthSquared - along * along : Double.POSITIVE_INFINITY;
		}
	}

	private static final Shaft[] SHAFTS = {
		Shaft.toward(0.5, 1, -0.42, 11), Shaft.toward(-0.47, 1, 0.45, 8),
		Shaft.toward(0.38, -1, 0.62, 14), Shaft.toward(-0.62, -1, -0.46, 10),
		Shaft.toward(1, 0.37, 0.49, 14), Shaft.toward(1, -0.64, -0.54, 9),
		Shaft.toward(-1, 0.39, 0.58, 12), Shaft.toward(-1, -0.55, -0.22, 14),
		Shaft.toward(0.72, 0.40, 1, 8), Shaft.toward(-0.53, -0.54, -1, 10)
	};

	private static final Shaft[] CRATERS = {
		Shaft.toward(0.24, 1, 0.3, 26), Shaft.toward(1, 0.31, -0.5, 22),
		Shaft.toward(-1, 0.28, -0.36, 18), Shaft.toward(0.39, -0.17, 1, 26),
		Shaft.toward(-0.38, 0.42, -1, 31), Shaft.toward(-0.48, -1, 0.41, 21)
	};

	public static boolean hasMass(SeamLayout layout) {
		return isHollow(layout) || layout != null && DRIFT.equals(layout.gridId());
	}

	public static double elevation(boolean drift, double x, double y, double z) {
		double relief = outerHeight(x, y, z);
		if (!drift) return relief;
		double lengthSquared = x * x + y * y + z * z;
		for (Shaft crater : CRATERS) {
			double d = Math.sqrt(crater.distanceSquared(x, y, z, lengthSquared)) / crater.width;
			if (d < 1.2) {
				relief -= 13 * Math.max(0, 1 - d * d);
				relief += 4 * Math.max(0, 1 - Math.abs(d - 1) * 5);
			}
		}
		return relief;
	}

	/** Signed distance across a broken shell. Negative cuts pass all the way into the chamber. */
	public static double cut(double x, double y, double z, double depth) {
		if (inBore(x, y, z)) return -8;
		double lengthSquared = x * x + y * y + z * z;
		double rough = PlanetTerrain.Relief.sample(1763, x / 12, y / 12, z / 12);
		for (Shaft shaft : SHAFTS) {
			double width = shaft.width + 4.2 * rough + Math.max(0, 5 - depth) * 0.34;
			if (shaft.distanceSquared(x, y, z, lengthSquared) < width * width) return -5;
		}

		// Two crossing stress fields trace sharp seams and branch as their noisy widths vary.
		double a = Math.abs(PlanetTerrain.Relief.sample(8472, x / 38, y / 38, z / 38) + 0.23 * rough);
		double b = Math.abs(PlanetTerrain.Relief.sample(6019, x / 55, y / 55, z / 55) - 0.18 * rough);
		double stress = PlanetTerrain.Relief.sample(3819, x / 28, y / 28, z / 28);
		double reach = 5 + 22 * Math.clamp((stress + 0.48) / 1.12, 0, 1);
		double gap = Math.min(a - 0.066, b - 0.037);
		return Math.max(gap * 52 + depth * 0.16, depth - reach);
	}

	private static boolean vein(int x, int y, int z) {
		int ix = Math.floorDiv(x, CELL), iy = Math.floorDiv(y, CELL), iz = Math.floorDiv(z, CELL);
		long seed = PlanetTerrain.Relief.hash(28051L, ix, iy, iz);
		int dx = Math.floorMod(x, CELL) - 3 - (int) (seed & 1);
		int dy = Math.floorMod(y, CELL) - 3 - (int) (seed >> 1 & 1);
		int dz = Math.floorMod(z, CELL) - 3 - (int) (seed >> 2 & 1);
		return dx * dx + dy * dy + dz * dz <= 5 + (seed >> 3 & 7);
	}

	public static boolean naturalStone(boolean drift, int radius, int x, int y, int z) {
		if (!vein(x, y, z)) return false;
		double depth = radius + elevation(drift, x, y, z) - Math.sqrt((double) x * x + (double) y * y + (double) z * z);
		return depth >= 6 && depth <= 15 && (drift || cut(x, y, z, depth) >= 0);
	}

	public static void fill(ChunkAccess chunk, SeamLayout layout) {
		int minX = chunk.getPos().getMinBlockX(), minZ = chunk.getPos().getMinBlockZ();
		int face = layout.faceIndexAt(minX + 8);
		int center = layout.offsetY(face), radius = layout.radius;
		boolean drift = DRIFT.equals(layout.gridId());
		int low = Math.max(center, chunk.getMinY());
		int high = Math.min(layout.surfaceY + RELIEF, chunk.getMaxY() - 1);
		var position = new BlockPos.MutableBlockPos();
		int[] cube = new int[3];
		for (int x = minX; x < minX + 16; x++) {
			for (int z = minZ; z < minZ + 16; z++) {
				int u = x - layout.offsetX(face);
				if (u * u + z * z > (radius + RELIEF) * (radius + RELIEF)) {
					continue;
				}
				for (int y = low; y <= high; y++) {
					layout.toCube(face, x, y, z, cube);
					int cx = cube[0], cy = cube[1] - center, cz = cube[2];
					if (layout.ownerFace(cube[0], cube[1], cube[2]) != face) continue;
					double distance = Math.sqrt(cx * cx + cy * cy + cz * cz);
					if (distance > radius + RELIEF || !drift && distance < radius - 34) continue;
					double depth = radius + elevation(drift, cx, cy, cz) - distance;
					if (depth < 0 || !drift && cut(cx, cy, cz, depth) < 0) continue;
					double thickness = 22 + 4 * PlanetTerrain.Relief.sample(51983,
						cube[0] / 29.0, (cube[1] - center) / 29.0, cube[2] / 29.0);
					if (!drift && depth > thickness) {
						continue;
					}
					BlockState state;
					if (depth >= 6 && depth <= 15 && vein(cube[0], cube[1] - center, cube[2])) {
						state = GravityStone.state();
					} else if (depth < 2.5) {
						state = (drift && cy > 0 && distance > radius - 4 ? Blocks.PACKED_ICE : Blocks.TUFF).defaultBlockState();
					} else if (!drift && depth > thickness - 2.5) {
						state = Blocks.SMOOTH_BASALT.defaultBlockState();
					} else {
						state = Blocks.DEEPSLATE.defaultBlockState();
					}
					chunk.setBlockState(position.set(x, y, z), state, 0);
				}
			}
		}
		Heightmap.primeHeightmaps(chunk, EnumSet.of(Heightmap.Types.WORLD_SURFACE_WG, Heightmap.Types.OCEAN_FLOOR_WG));
	}
}
