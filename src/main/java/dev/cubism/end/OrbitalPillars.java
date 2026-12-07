package dev.cubism.end;

import com.mojang.serialization.Codec;
import dev.cubism.cube.SeamLayout;
import java.util.List;
import java.util.stream.IntStream;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Keeps vanilla fight entities on the orbital grids, using the north chart as their common entity frame. */
public final class OrbitalPillars {
	private static final String TAG = "cubism.end_orbit";
	private static final String[] SLOTS = IntStream.range(0, EndPillarGrids.COUNT)
		.mapToObj(i -> TAG + "." + i).toArray(String[]::new);
	private static final SavedDataType<State> STATE = new SavedDataType<>(
		ResourceLocation.fromNamespaceAndPath("cubism", "equatorial_end_pillars"),
		() -> new State(false), Codec.BOOL.fieldOf("initialized").codec().xmap(State::new, state -> state.initialized),
		DataFixTypes.SAVED_DATA_ENDER_DRAGON_FIGHT);

	private OrbitalPillars() {}

	public static void initialize(ServerLevel level, BlockPos origin) {
		if (!level.getDataStorage().computeIfAbsent(STATE).initialized) {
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
		State saved = level.getDataStorage().computeIfAbsent(STATE);
		saved.initialized = true;
		saved.setDirty();
	}

	public static void move(ServerLevel level, SeamLayout grid, BlockPos origin) {
		for (EndCrystal crystal : crystals(level, origin)) {
			int slot = slot(crystal);
			((OrbitalCrystal) crystal).cubism$orbitalSlot(slot);
			Vec3 top = position(grid, slot, level.getGameTime());
			crystal.setPos(top);
			crystal.needsSync = true;
		}
	}

	public static Vec3 position(SeamLayout grid, int slot, double tick) {
		Vec3 cap = EndPillarGrids.rotate(EndPillarGrids.pillar(slot).crystalFeet(), EndPillarGrids.angle(tick));
		return EndPillarGrids.storage(grid, 0, cap);
	}

	public static boolean isOrbital(Entity entity) {
		return entity.entityTags().contains(TAG);
	}

	public static List<EndCrystal> crystals(ServerLevel level, BlockPos origin) {
		int reach = EndPillarGrids.ORBIT_RADIUS + 8;
		return level.getEntitiesOfClass(EndCrystal.class, new AABB(origin).inflate(reach, 128, reach),
			crystal -> crystal.isAlive() && isOrbital(crystal) && slot(crystal) >= 0);
	}

	private static int slot(EndCrystal crystal) {
		for (int i = 0; i < SLOTS.length; i++) {
			if (crystal.entityTags().contains(SLOTS[i])) {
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
	}
}
