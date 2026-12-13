package dev.cubism.gravity;

import com.mojang.serialization.Codec;
import dev.cubism.cube.CelestialPose;
import dev.cubism.cube.HollowTerrain;
import dev.cubism.cube.SeamLayout;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.phys.Vec3;

public final class HollowGravity extends SavedData {
	private static SavedDataType<HollowGravity> dataType(String name) {
		return new SavedDataType<>(Identifier.fromNamespaceAndPath("cubism", name), HollowGravity::new,
			Codec.BYTE_BUFFER.xmap(HollowGravity::decode, data -> ByteBuffer.wrap(data.snapshot())),
			DataFixTypes.SAVED_DATA_COMMAND_STORAGE);
	}

	private static final SavedDataType<HollowGravity> HOLLOW = dataType("hollow_gravity");
	private static final SavedDataType<HollowGravity> DRIFT = dataType("drift_gravity");
	private static final double RANGE = 1600;
	private record Body(boolean drift, int radius) {}
	private static final Map<Body, Map<Long, Mass>> NATURAL = new ConcurrentHashMap<>();
	private static final Map<Identifier, HollowGravity> CLIENT = new HashMap<>();
	private static final java.io.ByteArrayOutputStream CLIENT_BUFFER = new java.io.ByteArrayOutputStream();

	private final Map<Long, Mass> changes = new HashMap<>();
	private Field field;
	private Body body;
	private boolean dirty;

	private record Mass(int count, int x, int y, int z) {
		Mass plus(Mass other) {
			return new Mass(count + other.count, x + other.x, y + other.y, z + other.z);
		}

		Vec3 center() {
			return new Vec3((double) x / count, (double) y / count, (double) z / count);
		}
	}

	private record Source(Vec3 center, int count) {}
	private record Field(Source[] sources, Mass total, int naturalCount) {}

	private HollowGravity() {}

	public static HollowGravity get(ServerLevel level, Identifier id) {
		return level.getDataStorage().computeIfAbsent(HollowTerrain.DRIFT.equals(id) ? DRIFT : HOLLOW);
	}

	public static void loadClient(Identifier id, byte[] bytes, boolean first, boolean last) {
		if (first) CLIENT_BUFFER.reset();
		CLIENT_BUFFER.writeBytes(bytes);
		if (last) {
			CLIENT.put(id, decode(ByteBuffer.wrap(CLIENT_BUFFER.toByteArray())));
			CLIENT_BUFFER.reset();
		}
	}

	public static void clearClient() {
		CLIENT.clear();
		CLIENT_BUFFER.reset();
	}

	private static HollowGravity decode(ByteBuffer raw) {
		var result = new HollowGravity();
		var input = raw.duplicate();
		while (input.remaining() >= Long.BYTES + 4 * Integer.BYTES) {
			long key = input.getLong();
			result.changes.put(key, new Mass(input.getInt(), input.getInt(), input.getInt(), input.getInt()));
		}
		return result;
	}

	public byte[] snapshot() {
		var output = ByteBuffer.allocate(changes.size() * (Long.BYTES + 4 * Integer.BYTES));
		changes.forEach((key, mass) -> output.putLong(key).putInt(mass.count).putInt(mass.x).putInt(mass.y).putInt(mass.z));
		return output.array();
	}

	public boolean takeDirty() {
		boolean result = dirty;
		dirty = false;
		return result;
	}

	public static void blockChanged(ServerLevel level, BlockPos pos, BlockState before, BlockState after) {
		boolean wasStone = GravityStone.isSource(before), isStone = GravityStone.isSource(after);
		if (wasStone == isStone) {
			return;
		}
		SeamLayout grid = SeamLayout.at(level, pos);
		if (!HollowTerrain.hasMass(grid)) {
			return;
		}
		int region = grid.regionAt(pos.getX(), pos.getZ());
		if (region >= 0) {
			Vec3 point = grid.cubeOffset(region, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5);
			get(level, grid.gridId()).change(Mth.floor(point.x), Mth.floor(point.y), Mth.floor(point.z), isStone ? 1 : -1);
		}
	}

	private void change(int x, int y, int z, int amount) {
		long cell = cell(x, y, z);
		Mass delta = changes.merge(cell, new Mass(amount, x * amount, y * amount, z * amount), Mass::plus);
		if (delta.count == 0 && delta.x == 0 && delta.y == 0 && delta.z == 0) {
			changes.remove(cell);
		}
		field = null;
		dirty = true;
		setDirty();
	}

	private static long cell(int x, int y, int z) {
		int size = HollowTerrain.CELL;
		return BlockPos.asLong(Math.floorDiv(x, size), Math.floorDiv(y, size), Math.floorDiv(z, size));
	}

	private static Map<Long, Mass> natural(Body body) {
		int radius = body.radius;
		var masses = new HashMap<Long, Mass>();
		int outer = radius + 12, inner = Math.max(0, radius - (body.drift ? 36 : 23));
		for (int x = -outer; x <= outer; x++) {
			for (int y = -outer; y <= outer; y++) {
				for (int z = -outer; z <= outer; z++) {
					int r2 = x * x + y * y + z * z;
					if (r2 < inner * inner || r2 > outer * outer || !HollowTerrain.naturalStone(body.drift, radius, x, y, z)) {
						continue;
					}
					masses.merge(cell(x, y, z), new Mass(1, x, y, z), Mass::plus);
				}
			}
		}
		return Map.copyOf(masses);
	}

	private Field field(Body body) {
		if (field != null && body.equals(this.body)) {
			return field;
		}
		Map<Long, Mass> natural = NATURAL.computeIfAbsent(body, HollowGravity::natural);
		var masses = new HashMap<>(natural);
		changes.forEach((key, value) -> masses.merge(key, value, Mass::plus));
		var total = new Mass(0, 0, 0, 0);
		var sources = new java.util.ArrayList<Source>();
		for (Mass mass : masses.values()) {
			if (mass.count > 0) {
				total = total.plus(mass);
				sources.add(new Source(mass.center(), mass.count));
			}
		}
		this.body = body;
		return field = new Field(sources.toArray(Source[]::new), total, natural.values().stream().mapToInt(Mass::count).sum());
	}

	private Vec3 pull(Body body, Vec3 position) {
		int radius = body.radius;
		double distance = position.length();
		if (distance >= RANGE) {
			return Vec3.ZERO;
		}
		Field gravity = field(body);
		if (gravity.total.count == 0 || gravity.naturalCount == 0) {
			return Vec3.ZERO;
		}
		double coefficient = 0.5 * radius * radius / gravity.naturalCount;
		// Beyond the shell, use its center of mass. Inside it, nearby veins dominate the net pull.
		Vec3 offset = gravity.total.center().subtract(position);
		double fade = 1.0 - ease((distance - 640) / (RANGE - 640));
		Vec3 radial = offset.normalize().scale(coefficient * gravity.total.count * fade
			/ Math.max(radius * radius * 0.8, offset.lengthSqr()));
		if (distance >= radius + 20) {
			return radial;
		}
		double inside = body.drift ? 0 : 1.0 - ease((distance - radius + 22) / 16);
		double px = 0, py = 0, pz = 0;
		for (Source source : gravity.sources) {
			double x = source.center.x - position.x;
			double y = source.center.y - position.y;
			double z = source.center.z - position.z;
			double r2 = x * x + y * y + z * z + 36;
			double force = source.count / (r2 * Math.sqrt(r2) * (1 + inside * r2 / 1900));
			px += x * force;
			py += y * force;
			pz += z * force;
		}
		Vec3 local = new Vec3(px, py, pz).scale(coefficient);
		double length = local.length();
		if (length > 0.95) {
			local = local.scale(0.95 / length);
		}
		return local.lerp(radial, ease((distance - radius - 2) / 18));
	}

	private static double ease(double value) {
		double t = Math.clamp(value, 0, 1);
		return t * t * (3 - 2 * t);
	}

	public static Vec3 inStorage(Level level, SeamLayout layout, int region, Vec3 position, double ticks) {
		if (region < 0) {
			return Vec3.ZERO;
		}
		Vec3 cube = layout.cubeOffset(region, position.x, position.y, position.z);
		CelestialPose observer = layout.pose(ticks);
		Vec3 global = observer.toSpace(cube);
		Vec3 pull = Vec3.ZERO;
		for (SeamLayout source : layout.systemRoot().grids()) {
			if (!HollowTerrain.hasMass(source)) continue;
			CelestialPose pose = source == layout ? observer : source.pose(ticks);
			Vec3 query = source == layout ? cube : pose.toLocal(global);
			if (query.lengthSqr() >= RANGE * RANGE) continue;
			Identifier id = source.gridId();
			HollowGravity data = level instanceof ServerLevel server ? get(server, id)
				: CLIENT.computeIfAbsent(id, key -> new HollowGravity());
			Vec3 local = data.pull(new Body(HollowTerrain.DRIFT.equals(id), source.radius), query);
			if (local.lengthSqr() != 0.0) {
				Vec3 contribution = source == layout ? local : observer.toLocalDirection(pose.toSpaceDirection(local));
				pull = pull == Vec3.ZERO ? contribution : pull.add(contribution);
			}
		}
		if (pull == Vec3.ZERO) return Vec3.ZERO;
		int[] m = layout.rotation(region);
		return new Vec3(m[0] * pull.x + m[3] * pull.y + m[6] * pull.z,
			m[1] * pull.x + m[4] * pull.y + m[7] * pull.z, m[2] * pull.x + m[5] * pull.y + m[8] * pull.z);
	}
}
