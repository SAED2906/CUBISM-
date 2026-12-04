package dev.cubism.end;

import dev.cubism.cube.SeamLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Two voxel grids in the End's equatorial plane. All positions are relative to the planet's centre. */
public final class EndPillarGrids {
	public static final int COUNT = 10;
	public static final int ORBIT_RADIUS = 66;
	public static final int PERIOD = 9600;
	private static final int COLLISION_SLICES = 4;

	// Heights of the same parity share a vertical block lattice. Each lattice has one guarded spike.
	private static final int[] NORTH_SIZES = {0, 6, 2, 4, 8};
	private static final int[] SOUTH_SIZES = {5, 3, 7, 1, 9};
	public static final List<Grid> GRIDS = List.of(createGrid(NORTH_SIZES, 0), createGrid(SOUTH_SIZES, 1));

	private EndPillarGrids() {}

	public enum Material { OBSIDIAN, BEDROCK, IRON_BARS }

	public record Piece(AABB bounds, Material material) {}

	public record Grid(List<Pillar> pillars) {}

	public static Pillar pillar(int slot) {
		return GRIDS.get(slot % 2).pillars.get(slot / 2);
	}

	private static Grid createGrid(int[] sizes, int parity) {
		return new Grid(IntStream.range(0, sizes.length)
			.mapToObj(i -> createPillar(i * 2 + parity, sizes[i])).toList());
	}

	public record Pillar(Vec3 centre, int direction, int height, List<Piece> pieces) {
		public Vec3 crystalFeet() {
			// The entity origin is the bottom of its two-block-tall hitbox.
			return this.centre.add(0, this.direction * (this.height * 0.5 + 1) - (this.direction < 0 ? 2 : 0), 0);
		}
	}

	private static Pillar createPillar(int slot, int size) {
		int height = 76 + size * 3 - 64;
		int radius = 2 + size / 3;
		int direction = slot % 2 == 0 ? 1 : -1;
		double angle = slot * (Math.TAU / COUNT);
		Vec3 centre = new Vec3(Math.round(ORBIT_RADIUS * Math.cos(angle)), 0, Math.round(ORBIT_RADIUS * Math.sin(angle)));
		List<Piece> pieces = new ArrayList<>();
		double tip = height * 0.5;
		for (int x = -radius; x <= radius; x++) {
			for (int z = -radius; z <= radius; z++) {
				if (x * x + z * z <= radius * radius + 1) {
					// Each column represents one obsidian block at every integer step along its height.
					pieces.add(new Piece(new AABB(x - 0.5, -tip, z - 0.5, x + 0.5, tip, z + 0.5), Material.OBSIDIAN));
				}
			}
		}
		pieces.add(new Piece(orientedBox(-0.5, tip, -0.5, 0.5, tip + 1, 0.5, direction), Material.BEDROCK));
		if (size == 1 || size == 2) {
			double low = -2.5;
			double high = 2.5;
			double bar = 1.0 / 8;
			for (int sign : new int[] {-1, 1}) {
				double edge = sign * 2;
				pieces.add(new Piece(orientedBox(edge - bar, tip, low, edge + bar, tip + 3, high, direction), Material.IRON_BARS));
				pieces.add(new Piece(orientedBox(low, tip, edge - bar, high, tip + 3, edge + bar, direction), Material.IRON_BARS));
			}
			pieces.add(new Piece(orientedBox(low, tip + 3, low, high, tip + 3 + bar, high, direction), Material.IRON_BARS));
		}
		return new Pillar(centre, direction, height, List.copyOf(pieces));
	}

	private static AABB orientedBox(double x0, double y0, double z0, double x1, double y1, double z1, int direction) {
		return new AABB(x0, direction * y0, direction * z0, x1, direction * y1, direction * z1);
	}

	public static double angle(double ticks) {
		return (ticks % PERIOD) * (Math.TAU / PERIOD);
	}

	public static Vec3 rotate(Vec3 point, double angle) {
		double sin = Math.sin(angle);
		double cos = Math.cos(angle);
		return new Vec3(point.x * cos + point.z * sin, point.y, -point.x * sin + point.z * cos);
	}

	public static Vec3 storage(SeamLayout layout, int face, Vec3 body) {
		int[] m = layout.rotation(face);
		return new Vec3(
			m[0] * body.x + m[3] * body.y + m[6] * body.z + layout.offsetX(face) + 0.5,
			m[1] * body.x + m[4] * body.y + m[7] * body.z + layout.offsetY(face) + 0.5,
			m[2] * body.x + m[5] * body.y + m[8] * body.z + layout.offsetZ(face) + 0.5);
	}

	public static List<VoxelShape> addCollisions(SeamLayout layout, int face, AABB query, double ticks, List<VoxelShape> vanilla) {
		Vec3 middle = query.getCenter();
		Vec3 body = layout.cubeOffset(face, middle.x, middle.y, middle.z);
		double reach = Math.max(query.getXsize(), Math.max(query.getYsize(), query.getZsize())) * 0.5;
		if (Math.abs(Math.hypot(body.x, body.z) - ORBIT_RADIUS) > reach + 8 || Math.abs(body.y) > reach + 26) {
			return vanilla;
		}
		double angle = angle(ticks);
		List<VoxelShape> result = vanilla;
		for (int slot = 0; slot < COUNT; slot++) {
			Pillar pillar = pillar(slot);
			Vec3 centre = storage(layout, face, rotate(pillar.centre, angle));
			double broad = 25;
			if (!query.intersects(centre.x - broad, centre.y - broad, centre.z - broad,
				centre.x + broad, centre.y + broad, centre.z + broad)) {
				continue;
			}
			for (Piece piece : pillar.pieces) {
				AABB bounds = piece.bounds;
				AABB world = rotatedBounds(layout, face, centre, bounds, angle);
				if (!query.intersects(world)) {
					continue;
				}
				// Minecraft's collision solver uses axis-aligned boxes. Approximate each rotated block
				// with an array of smaller boxes so a grazing hit follows the visible pillar closely.
				int slices = COLLISION_SLICES;
				double dx = bounds.getXsize() / slices;
				double dz = bounds.getZsize() / slices;
				for (int x = 0; x < slices; x++) {
					for (int z = 0; z < slices; z++) {
						double x0 = bounds.minX + x * dx;
						double z0 = bounds.minZ + z * dz;
						AABB part = rotatedBounds(layout, face, centre,
							new AABB(x0, bounds.minY, z0, x0 + dx, bounds.maxY, z0 + dz), angle);
						if (query.intersects(part)) {
							if (result == vanilla) {
								result = new ArrayList<>(vanilla);
							}
							result.add(Shapes.create(part));
						}
					}
				}
			}
		}
		return result;
	}

	private static AABB rotatedBounds(SeamLayout layout, int face, Vec3 centre, AABB bounds, double angle) {
		Vec3 midpoint = rotate(bounds.getCenter(), angle);
		int[] m = layout.rotation(face);
		double x = bounds.getXsize() * 0.5;
		double y = bounds.getYsize() * 0.5;
		double z = bounds.getZsize() * 0.5;
		double cos = Math.abs(Math.cos(angle));
		double sin = Math.abs(Math.sin(angle));
		double rx = cos * x + sin * z;
		double rz = sin * x + cos * z;
		double cx = centre.x + m[0] * midpoint.x + m[3] * midpoint.y + m[6] * midpoint.z;
		double cy = centre.y + m[1] * midpoint.x + m[4] * midpoint.y + m[7] * midpoint.z;
		double cz = centre.z + m[2] * midpoint.x + m[5] * midpoint.y + m[8] * midpoint.z;
		double hx = Math.abs(m[0]) * rx + Math.abs(m[3]) * y + Math.abs(m[6]) * rz;
		double hy = Math.abs(m[1]) * rx + Math.abs(m[4]) * y + Math.abs(m[7]) * rz;
		double hz = Math.abs(m[2]) * rx + Math.abs(m[5]) * y + Math.abs(m[8]) * rz;
		return new AABB(cx - hx, cy - hy, cz - hz, cx + hx, cy + hy, cz + hz);
	}
}
