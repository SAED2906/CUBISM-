package dev.cubism.end;

import dev.cubism.cube.SeamLayout;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.IntStream;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Two voxel grids in the End's equatorial plane. All positions are relative to the planet's centre. */
public final class EndPillarGrids {
	public static final int COUNT = 10;
	public static final int ORBIT_RADIUS = 88;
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

	// Chunk workers, the server and the client each have their own collision queries.
	private static final ThreadLocal<CollisionFrames> COLLISIONS = ThreadLocal.withInitial(CollisionFrames::new);
	private static final double ORBIT_BAND = 8;
	private static final double SUPPORT_GAP = 0.08;

	private static boolean nearRing(SeamLayout layout, int face, AABB query) {
		Vec3 middle = query.getCenter();
		Vec3 body = layout.cubeOffset(face, middle.x, middle.y, middle.z);
		double reach = Math.max(query.getXsize(), Math.max(query.getYsize(), query.getZsize())) * 0.5;
		double min = Math.max(0, ORBIT_RADIUS - reach - ORBIT_BAND);
		double max = ORBIT_RADIUS + reach + ORBIT_BAND;
		double radial = body.horizontalDistanceSqr();
		return radial >= min * min && radial <= max * max && Math.abs(body.y) <= reach + 26;
	}

	public static List<VoxelShape> addCollisions(SeamLayout layout, int face, AABB query, double ticks, List<VoxelShape> vanilla) {
		if (!nearRing(layout, face, query)) {
			return vanilla;
		}
		Frame current = COLLISIONS.get().at(layout, ticks);
		List<VoxelShape> result = vanilla;
		for (int slot = 0; slot < COUNT; slot++) {
			PillarFrame pillar = current.pillar(face, slot);
			if (!query.intersects(pillar.bounds)) {
				continue;
			}
			for (Collider collider : pillar.near(query)) {
				if (result == vanilla) {
					result = new ArrayList<>(vanilla);
				}
				result.add(collider.shape());
			}
		}
		return result;
	}

	/** Carry a supported entity in the orbit frame and separate shallow overlaps caused by advancing sides. */
	public static Vec3 carry(SeamLayout layout, int face, AABB box, double ticks) {
		if (!nearRing(layout, face, box)) {
			return Vec3.ZERO;
		}
		CollisionFrames frames = COLLISIONS.get();
		Frame current = frames.at(layout, ticks);
		Frame previous = frames.at(layout, ticks - 1);
		AABB feet = new AABB(box.minX + 0.015, box.minY - SUPPORT_GAP, box.minZ + 0.015,
			box.maxX - 0.015, box.minY + 0.012, box.maxZ - 0.015);
		Vec3 middle = box.getCenter();
		Vec3 body = layout.cubeOffset(face, middle.x, middle.y, middle.z);
		Vec3 transported = storage(layout, face, rotate(body, Math.TAU / PERIOD));
		Vec3 drift = transported.subtract(middle);
		for (int slot = 0; slot < COUNT; slot++) {
			PillarFrame before = previous.pillar(face, slot);
			PillarFrame after = current.pillar(face, slot);
			boolean supported = false;
			if (feet.intersects(before.bounds)) {
				for (Collider surface : before.near(feet)) {
					if (Math.abs(surface.box.maxY - box.minY) <= SUPPORT_GAP) {
						supported = true;
						break;
					}
				}
			}
			Vec3 carry = supported ? drift : Vec3.ZERO;
			AABB shifted = box.move(carry);
			if (!after.bounds.intersects(shifted)) {
				if (supported) {
					return carry;
				}
				continue;
			}
			net.minecraft.core.Direction.Axis axis = net.minecraft.core.Direction.getApproximateNearest(drift.x, drift.y, drift.z).getAxis();
			double speed = drift.get(axis);
			double push = 0;
			for (Collider collider : after.near(shifted)) {
				double distance = speed >= 0 ? collider.box.max(axis) - shifted.min(axis) : shifted.max(axis) - collider.box.min(axis);
				push = Math.max(push, distance);
			}
			if (push > 0 && push <= 0.38) {
				double step = Math.copySign(push + 1e-5, speed);
				return switch (axis) {
					case X -> carry.add(step, 0, 0);
					case Y -> carry.add(0, step, 0);
					case Z -> carry.add(0, 0, step);
				};
			}
			if (supported) {
				return carry;
			}
		}
		return Vec3.ZERO;
	}

	private static final class CollisionFrames {
		private Frame newest;
		private Frame previous;

		Frame at(SeamLayout layout, double ticks) {
			if (this.newest != null && this.newest.layout == layout && this.newest.tick == ticks) {
				return this.newest;
			}
			if (this.previous != null && this.previous.layout == layout && this.previous.tick == ticks) {
				return this.previous;
			}
			Frame frame = new Frame(layout, ticks);
			if (this.newest != null && ticks < this.newest.tick) {
				this.previous = frame;
			} else {
				this.previous = this.newest;
				this.newest = frame;
			}
			return frame;
		}
	}

	private static final class Frame {
		private final SeamLayout layout;
		private final double tick;
		private final double cosine;
		private final double sine;
		private final Map<Integer, PillarFrame> pillars = new HashMap<>();

		Frame(SeamLayout layout, double tick) {
			this.layout = layout;
			this.tick = tick;
			this.cosine = Math.cos(angle(tick));
			this.sine = Math.sin(angle(tick));
		}

		PillarFrame pillar(int face, int slot) {
			return this.pillars.computeIfAbsent(face * COUNT + slot,
				key -> new PillarFrame(this, face, EndPillarGrids.pillar(slot)));
		}
	}

	private static final class PillarFrame {
		private final Frame frame;
		private final int[] axes;
		private final Vec3 centre;
		private final AABB bounds;
		private final List<Piece> pieces;
		private final PieceFrame[] cells;

		PillarFrame(Frame frame, int face, Pillar pillar) {
			this.frame = frame;
			this.pieces = pillar.pieces;
			this.cells = new PieceFrame[this.pieces.size()];
			this.axes = frame.layout.rotation(face);
			Vec3 p = pillar.centre;
			this.centre = storage(frame.layout, face,
				new Vec3(p.x * frame.cosine + p.z * frame.sine, p.y, -p.x * frame.sine + p.z * frame.cosine));
			this.bounds = rotatedBounds(-6, -25, -6, 6, 25, 6);
		}

		List<Collider> near(AABB query) {
			List<Collider> hits = new ArrayList<>();
			for (int i = 0; i < this.cells.length; i++) {
				PieceFrame cell = this.cells[i];
				AABB b = this.pieces.get(i).bounds;
				if (cell == null) {
					cell = new PieceFrame(rotatedBounds(b.minX, b.minY, b.minZ, b.maxX, b.maxY, b.maxZ));
					this.cells[i] = cell;
				}
				if (!query.intersects(cell.bounds)) {
					continue;
				}
				if (cell.colliders == null) {
					// Subdivide only the columns actually touched by a query. Later queries reuse the same boxes.
					int slices = Math.min(Math.abs(this.frame.sine), Math.abs(this.frame.cosine)) < 1e-7 ? 1 : COLLISION_SLICES;
					cell.colliders = new Collider[slices * slices];
					double dx = b.getXsize() / slices;
					double dz = b.getZsize() / slices;
					for (int x = 0; x < slices; x++) {
						for (int z = 0; z < slices; z++) {
							double x0 = b.minX + x * dx;
							double z0 = b.minZ + z * dz;
							cell.colliders[x * slices + z] = new Collider(rotatedBounds(x0, b.minY, z0, x0 + dx, b.maxY, z0 + dz));
						}
					}
				}
				for (Collider collider : cell.colliders) {
					if (query.intersects(collider.box)) {
						hits.add(collider);
					}
				}
			}
			return hits;
		}

		private AABB rotatedBounds(double x0, double y0, double z0, double x1, double y1, double z1) {
			double x = (x0 + x1) * 0.5;
			double y = (y0 + y1) * 0.5;
			double z = (z0 + z1) * 0.5;
			int[] m = this.axes;
			double cos = this.frame.cosine;
			double sin = this.frame.sine;
			double hx = (x1 - x0) * 0.5;
			double hy = (y1 - y0) * 0.5;
			double hz = (z1 - z0) * 0.5;
			double px = cos * x + sin * z;
			double pz = -sin * x + cos * z;
			double rx = Math.abs(cos) * hx + Math.abs(sin) * hz;
			double rz = Math.abs(sin) * hx + Math.abs(cos) * hz;
			double cx = this.centre.x + m[0] * px + m[3] * y + m[6] * pz;
			double cy = this.centre.y + m[1] * px + m[4] * y + m[7] * pz;
			double cz = this.centre.z + m[2] * px + m[5] * y + m[8] * pz;
			double sx = Math.abs(m[0]) * rx + Math.abs(m[3]) * hy + Math.abs(m[6]) * rz;
			double sy = Math.abs(m[1]) * rx + Math.abs(m[4]) * hy + Math.abs(m[7]) * rz;
			double sz = Math.abs(m[2]) * rx + Math.abs(m[5]) * hy + Math.abs(m[8]) * rz;
			return new AABB(cx - sx, cy - sy, cz - sz, cx + sx, cy + sy, cz + sz);
		}
	}

	private static final class PieceFrame {
		private final AABB bounds;
		private Collider[] colliders;

		PieceFrame(AABB bounds) {
			this.bounds = bounds;
		}
	}

	private static final class Collider {
		private final AABB box;
		private VoxelShape shape;

		Collider(AABB box) {
			this.box = box;
		}

		VoxelShape shape() {
			if (this.shape == null) {
				this.shape = Shapes.create(this.box);
			}
			return this.shape;
		}
	}
}
