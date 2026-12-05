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

	private static double depth(int radius, int x, int y, int z) {
		return radius + outerHeight(x, y, z) - Math.sqrt((double) x * x + (double) y * y + (double) z * z);
	}

	private static boolean vein(int x, int y, int z) {
		int ix = Math.floorDiv(x, CELL), iy = Math.floorDiv(y, CELL), iz = Math.floorDiv(z, CELL);
		long seed = PlanetTerrain.Relief.hash(28051L, ix, iy, iz);
		int dx = Math.floorMod(x, CELL) - 3 - (int) (seed & 1);
		int dy = Math.floorMod(y, CELL) - 3 - (int) (seed >> 1 & 1);
		int dz = Math.floorMod(z, CELL) - 3 - (int) (seed >> 2 & 1);
		return dx * dx + dy * dy + dz * dz <= 5 + (seed >> 3 & 7);
	}

	public static boolean naturalStone(int radius, int x, int y, int z) {
		if (!vein(x, y, z) || inBore(x, y, z)) {
			return false;
		}
		double depth = depth(radius, x, y, z);
		return depth >= 6 && depth <= 15;
	}

	public static void fill(ChunkAccess chunk, SeamLayout layout) {
		int minX = chunk.getPos().getMinBlockX(), minZ = chunk.getPos().getMinBlockZ();
		int face = layout.faceIndexAt(minX + 8);
		int center = layout.offsetY(face), radius = layout.radius;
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
					if (layout.ownerFace(cube[0], cube[1], cube[2]) != face || inBore(cube[0], cube[1] - center, cube[2])) {
						continue;
					}
					double depth = depth(radius, cube[0], cube[1] - center, cube[2]);
					double thickness = 22 + 4 * PlanetTerrain.Relief.sample(51983,
						cube[0] / 29.0, (cube[1] - center) / 29.0, cube[2] / 29.0);
					if (depth < 0 || depth > thickness) {
						continue;
					}
					BlockState state;
					if (depth >= 6 && depth <= 15 && vein(cube[0], cube[1] - center, cube[2])) {
						state = GravityStone.state();
					} else if (depth < 2.5) {
						state = Blocks.TUFF.defaultBlockState();
					} else if (depth > thickness - 2.5) {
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
