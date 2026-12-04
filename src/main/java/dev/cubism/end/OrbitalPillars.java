package dev.cubism.end;

import com.mojang.math.Transformation;
import com.mojang.serialization.Codec;
import dev.cubism.mixin.end.BlockDisplayAccess;
import dev.cubism.mixin.end.DisplayAccess;
import java.util.List;
import java.util.stream.IntStream;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/** Orbiting obsidian displays carry ordinary, damageable End Crystals. */
public final class OrbitalPillars {
	public static final int COUNT = 10;
	private static final int PERIOD = 2400;
	private static final String TAG = "cubism.end_orbit";
	private static final String[] SLOTS = IntStream.range(0, COUNT).mapToObj(i -> TAG + "." + i).toArray(String[]::new);
	private static final SavedDataType<State> STATE = new SavedDataType<>(Identifier.fromNamespaceAndPath("cubism", "end_pillars"),
		() -> new State(false), Codec.BOOL.fieldOf("initialized").codec().xmap(State::new, state -> state.initialized),
		DataFixTypes.SAVED_DATA_ENDER_DRAGON_FIGHT);

	private OrbitalPillars() {}

	public static void initialize(ServerLevel level, BlockPos origin) {
		State saved = level.getDataStorage().computeIfAbsent(STATE);
		if (!saved.initialized) {
			rebuild(level, origin);
			saved.initialized = true;
			saved.setDirty();
		}
	}

	public static void rebuild(ServerLevel level, BlockPos origin) {
		boolean[] displays = new boolean[COUNT];
		for (Display.BlockDisplay display : displays(level, origin)) {
			int slot = slot(display);
			if (slot >= 0) {
				displays[slot] = true;
			}
		}
		boolean[] crystals = new boolean[COUNT];
		for (EndCrystal crystal : crystals(level, origin)) {
			int slot = slot(crystal);
			if (slot >= 0) {
				crystals[slot] = true;
			}
		}
		for (int slot = 0; slot < COUNT; slot++) {
			Vec3 anchor = anchor(level, origin, slot);
			if (!displays[slot]) {
				Display.BlockDisplay display = EntityTypes.BLOCK_DISPLAY.create(level, EntitySpawnReason.EVENT);
				if (display != null) {
					((BlockDisplayAccess) display).cubism$block(Blocks.OBSIDIAN.defaultBlockState());
					DisplayAccess data = (DisplayAccess) display;
					data.cubism$transform(new Transformation(new Vector3f(-1.5F, 0, -1.5F), null,
						new Vector3f(3, height(slot), 3), null));
					data.cubism$movementInterpolation(3);
					data.cubism$width(4);
					data.cubism$height(height(slot) + 2);
					data.cubism$viewRange(3);
					spawn(level, display, slot, anchor);
				}
			}
			if (!crystals[slot]) {
				Vec3 top = anchor.add(0, height(slot), 0);
				EndCrystal crystal = new EndCrystal(level, top.x, top.y, top.z);
				spawn(level, crystal, slot, top);
			}
		}
	}

	private static void spawn(ServerLevel level, Entity entity, int slot, Vec3 pos) {
		entity.setNoGravity(true);
		entity.addTag(TAG);
		entity.addTag(SLOTS[slot]);
		entity.setPos(pos.x, pos.y, pos.z);
		level.addFreshEntity(entity);
	}

	public static void move(ServerLevel level, BlockPos origin) {
		for (Display.BlockDisplay display : displays(level, origin)) {
			move(level, origin, display, false);
		}
		for (EndCrystal crystal : crystals(level, origin)) {
			move(level, origin, crystal, true);
		}
	}

	private static void move(ServerLevel level, BlockPos origin, Entity entity, boolean crystal) {
		int slot = slot(entity);
		if (slot >= 0) {
			Vec3 pos = anchor(level, origin, slot);
			entity.setPos(pos.x, pos.y + (crystal ? height(slot) : 0), pos.z);
		}
	}

	public static boolean isOrbital(Entity entity) {
		return entity.entityTags().contains(TAG);
	}

	private static List<Display.BlockDisplay> displays(ServerLevel level, BlockPos origin) {
		return level.getEntitiesOfClass(Display.BlockDisplay.class, bounds(origin), OrbitalPillars::isOrbital);
	}

	public static List<EndCrystal> crystals(ServerLevel level, BlockPos origin) {
		return level.getEntitiesOfClass(EndCrystal.class, bounds(origin), crystal -> crystal.isAlive() && isOrbital(crystal));
	}

	private static int slot(Entity entity) {
		for (int slot = 0; slot < COUNT; slot++) {
			if (entity.entityTags().contains(SLOTS[slot])) {
				return slot;
			}
		}
		return -1;
	}

	private static AABB bounds(BlockPos origin) {
		return new AABB(origin).inflate(72, 0, 72).expandTowards(0, 180, 0);
	}

	private static int height(int slot) {
		return 9 + (slot * 5 % 13) + slot / 2;
	}

	private static Vec3 anchor(ServerLevel level, BlockPos origin, int slot) {
		double angle = 2 * Math.PI * (Math.floorMod(level.getGameTime(), PERIOD) / (double) PERIOD + slot / (double) COUNT);
		double radius = 50 + slot % 3 * 6;
		return new Vec3(origin.getX() + 0.5 + radius * Math.cos(angle), 69 + slot % 4 * 3,
			origin.getZ() + 0.5 + radius * Math.sin(angle));
	}

	private static final class State extends SavedData {
		private boolean initialized;

		private State(boolean initialized) {
			this.initialized = initialized;
		}
	}
}
