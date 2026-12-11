package dev.cubism.end;

import dev.cubism.cube.SeamLayout;
import java.util.List;
import java.util.stream.IntStream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Keeps vanilla fight entities on the orbital grids, using the north chart as their common entity frame. */
public final class OrbitalPillars {
	private static final String TAG = "cubism.end_orbit";
	private static final String[] SLOTS = IntStream.range(0, EndPillarGrids.COUNT)
		.mapToObj(i -> TAG + "." + i).toArray(String[]::new);
	private static final String STATE_FILE = "cubism_equatorial_end_pillars";
	private static final SavedData.Factory<State> STATE = new SavedData.Factory<>(
		() -> new State(false), (tag, registries) -> new State(tag.getBoolean("initialized")), null);

	private OrbitalPillars() {}

	public static void initialize(ServerLevel level, BlockPos origin) {
		if (!level.getDataStorage().computeIfAbsent(STATE, STATE_FILE).initialized) {
			rebuild(level, origin);
		}
	}

	public static void rebuild(ServerLevel level, BlockPos origin) {
		SeamLayout grid = EndPlanet.grid(level);
		if (grid == null) {
			return;
		}
		boolean[] present = new boolean[EndPillarGrids.COUNT];
		crystals(level, origin).forEach(crystal -> present[slot(crystal)] = true);
		for (int i = 0; i < present.length; i++) {
			if (present[i]) {
				continue;
			}
			Vec3 top = position(grid, i, level.getGameTime());
			level.getChunkAt(BlockPos.containing(top));
			EndCrystal crystal = new EndCrystal(level, top.x, top.y, top.z);
			crystal.setNoGravity(true);
			crystal.setShowBottom(false);
			crystal.addTag(TAG);
			crystal.addTag(SLOTS[i]);
			((OrbitalCrystal) crystal).cubism$orbitalSlot(i);
			level.addFreshEntity(crystal);
		}
		State saved = level.getDataStorage().computeIfAbsent(STATE, STATE_FILE);
		saved.initialized = true;
		saved.setDirty();
	}

	public static void move(ServerLevel level, SeamLayout grid, BlockPos origin) {
		for (EndCrystal crystal : crystals(level, origin)) {
			int slot = slot(crystal);
			((OrbitalCrystal) crystal).cubism$orbitalSlot(slot);
			Vec3 top = position(grid, slot, level.getGameTime());
			crystal.setPos(top);
			crystal.hasImpulse = true;
		}
	}

	public static Vec3 position(SeamLayout grid, int slot, double tick) {
		Vec3 cap = EndPillarGrids.rotate(EndPillarGrids.pillar(slot).crystalFeet(), EndPillarGrids.angle(tick));
		return EndPillarGrids.storage(grid, 0, cap);
	}

	public static boolean isOrbital(Entity entity) {
		return entity.getTags().contains(TAG);
	}

	public static List<EndCrystal> crystals(ServerLevel level, BlockPos origin) {
		int reach = EndPillarGrids.ORBIT_RADIUS + 8;
		return level.getEntitiesOfClass(EndCrystal.class, new AABB(origin).inflate(reach, 128, reach),
			crystal -> crystal.isAlive() && isOrbital(crystal) && slot(crystal) >= 0);
	}

	private static int slot(EndCrystal crystal) {
		for (int i = 0; i < SLOTS.length; i++) {
			if (crystal.getTags().contains(SLOTS[i])) {
				return i;
			}
		}
		return -1;
	}

	private static final class State extends SavedData {
		private boolean initialized;

		private State(boolean initialized) {
			this.initialized = initialized;
		}

		@Override
		public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
			tag.putBoolean("initialized", this.initialized);
			return tag;
		}
	}
}
