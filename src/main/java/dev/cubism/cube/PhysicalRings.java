package dev.cubism.cube;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/** Seeded rock clusters stored in normal chunks in a planet's rotating space frame. */
public record PhysicalRings(double inner, double outer, double sin, double cos) {
	private static final int CELL_SIZE = 12;
	private static final double MAX_ROCK_RADIUS = 5.0;
	private static final double HALF_THICKNESS = 6.0;
	private static final int STORAGE_MARGIN = 16;

	public static @Nullable PhysicalRings of(CelestialWorlds.@Nullable Definition definition) {
		if (definition == null || definition.custom() == null) return null;
		var rings = definition.custom().rings().orElse(null);
		if (rings == null || !rings.physical()) return null;
		double tilt = Math.toRadians(rings.tiltDegrees());
		return new PhysicalRings(rings.innerRadius() * definition.radius(), rings.outerRadius() * definition.radius(),
			Math.sin(tilt), Math.cos(tilt));
	}

	static void validate(CelestialWorlds.Definition definition) {
		var ring = of(definition);
		if (ring == null) return;
		double span = Math.abs(ring.sin) * ring.outer + HALF_THICKNESS * ring.cos;
		int center = CubePlanetMath.TOP_SURFACE_Y - definition.radius();
		if (ring.cos < 0.86 || center - span < CubePlanetMath.COLUMN_MIN_Y + STORAGE_MARGIN
			|| center + span > CubePlanetMath.BUILD_TOP_Y - STORAGE_MARGIN
			|| ring.outer + 128 > definition.radius() + 384 || ring.outer - ring.inner < CELL_SIZE) {
			throw new IllegalArgumentException("Physical ring does not fit the space around " + definition.id()
				+ ". Reduce the body radius, ring size or tilt, and keep the ring at least 12 blocks wide.");
		}
	}

	/** A buffer around the ring keeps any nearby entity in the rock chunks' coordinate frame. */
	public boolean near(Vec3 position, double margin) {
		double vertical = position.y * this.cos - position.z * this.sin;
		if (Math.abs(vertical) > HALF_THICKNESS + margin) return false;
		double radial = Math.hypot(position.x, position.y * this.sin + position.z * this.cos);
		return radial >= this.inner - margin && radial <= this.outer + margin;
	}

	public void generate(ChunkAccess chunk, SeamLayout layout) {
		int originX = layout.offsetX(SeamLayout.SPACE);
		int originZ = layout.offsetZ(SeamLayout.SPACE);
		int originY = layout.offsetY(SeamLayout.SPACE);
		ChunkPos pos = chunk.getPos();
		int minX = pos.getMinBlockX() - originX;
		int minZ = pos.getMinBlockZ() - originZ;
		double farX = this.outer + MAX_ROCK_RADIUS;
		if (minX > farX || minX + 15 < -farX || minZ > farX || minZ + 15 < -farX) return;
		double farZ = farX * this.cos + HALF_THICKNESS * Math.abs(this.sin);
		double nearZ = Math.max(Math.max(minZ, -minZ - 15) - HALF_THICKNESS * Math.abs(this.sin), 0);
		double nearX = Math.max(Math.max(minX, -minX - 15), 0);
		if (minZ > farZ || minZ + 15 < -farZ || Math.hypot(nearX, nearZ / this.cos) > farX) return;
		var gaps = this.moonGaps(layout);
		long seed = layout.gridId().hashCode();
		var cursor = new BlockPos.MutableBlockPos();
		for (int x = minX; x < minX + 16; x++) {
			for (int z = minZ; z < minZ + 16; z++) {
				int bottom = (int) Math.ceil((z * this.sin - HALF_THICKNESS) / this.cos);
				int top = (int) Math.floor((z * this.sin + HALF_THICKNESS) / this.cos);
				for (int y = bottom; y <= top; y++) {
					double vertical = y * this.cos - z * this.sin;
					double across = y * this.sin + z * this.cos;
					double radial = Math.hypot(x, across);
					if (radial < this.inner || radial > this.outer || inMoonGap(gaps, radial)) continue;
					long rock = rockAt(seed, x, vertical, across, radial);
					if (rock == 0) continue;
					var block = (rock & 31) == 1 ? Blocks.IRON_ORE : (rock & 3) == 0 ? Blocks.TUFF : Blocks.STONE;
					chunk.setBlockState(cursor.set(originX + x, originY + y, originZ + z), block.defaultBlockState(), false);
				}
			}
		}
	}

	private static long rockAt(long seed, int x, double height, double z, double radial) {
		int cellX = Math.floorDiv(x, CELL_SIZE);
		int cellZ = (int) Math.floor(z / CELL_SIZE);
		double localX = x - cellX * CELL_SIZE;
		double localZ = z - cellZ * CELL_SIZE;
		long key = mix(seed + cellX * 0x9E3779B97F4A7C15L + cellZ * 0xD1B54A32D192ED03L);
		if ((key & 255) > 110.0 + 72.0 * Math.sin(radial * 0.12)) return 0;
		double rocksX = 5 + (key >>> 8 & 3);
		double rocksZ = 5 + (key >>> 10 & 3);
		double rocksY = (key >>> 12 & 7) - 3.5;
		double radius = 2.1 + (key >>> 15 & 7) * 0.4;
		double dx = localX - rocksX;
		double dy = (height - rocksY) * 1.6;
		double dz = localZ - rocksZ;
		double roughness = (mix(key + Double.doubleToLongBits(height) + x) & 3) * 0.2;
		return dx * dx + dy * dy + dz * dz <= radius * radius + roughness ? key : 0;
	}

	private static long mix(long n) {
		n = (n ^ n >>> 30) * 0xBF58476D1CE4E5B9L;
		n = (n ^ n >>> 27) * 0x94D049BB133111EBL;
		return n ^ n >>> 31;
	}

	private record Gap(double min, double max) {}

	private List<Gap> moonGaps(SeamLayout layout) {
		var gaps = new ArrayList<Gap>();
		SeamLayout root = layout.systemRoot();
		double earthOrbit = root.pose(0).center().length();
		for (SeamLayout moon : root.grids()) {
			var definition = moon.celestialDefinition();
			if (definition == null || definition.custom() == null) continue;
			var orbit = definition.custom().orbit();
			if (!orbit.parent().equals(layout.gridId())) continue;
			double axis = orbit.radius() + orbit.earthOrbitScale() * earthOrbit;
			double padding = Math.sqrt(3.0) * moon.radius + 32.0;
			double min = Math.max(0.0, axis * (1.0 - orbit.eccentricity()) - padding);
			double max = axis * (1.0 + orbit.eccentricity()) + padding;
			if (min <= this.outer && max >= this.inner) gaps.add(new Gap(min, max));
		}
		return gaps;
	}

	private static boolean inMoonGap(List<Gap> gaps, double radial) {
		for (Gap gap : gaps) {
			if (radial >= gap.min && radial <= gap.max) return true;
		}
		return false;
	}
}
