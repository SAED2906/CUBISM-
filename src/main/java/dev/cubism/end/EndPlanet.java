package dev.cubism.end;

import dev.cubism.cube.SeamLayout;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.minecraft.advancements.CriteriaTriggers;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.core.HolderLookup;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.end.EndDragonFight;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

public final class EndPlanet {
	public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("cubism", "end");
	private static final String VISITED = "cubism.end_planet_visited";
	private static final String FIGHT_FILE = "cubism_end_planet_fight";
	private static final SavedData.Factory<FightState> FIGHT = new SavedData.Factory<>(
		FightState::new, (tag, registries) -> new FightState(
			EndDragonFight.Data.CODEC.parse(NbtOps.INSTANCE, tag).getOrThrow()),
		null);

	/** The encounter entities remain in the north chart while flying through the other wedges. */
	public static boolean isFightEntity(SeamLayout layout, Entity entity) {
		return layout.gridId().equals(ID) && (OrbitalPillars.isOrbital(entity)
			|| entity instanceof net.minecraft.world.entity.boss.enderdragon.EnderDragon dragon
				&& dragon.getFightOrigin().equals(origin(layout)));
	}

	private EndPlanet() {}

	public static void register() {
		NeoForge.EVENT_BUS.addListener((ServerStartedEvent event) -> {
			var server = event.getServer();
			ServerLevel level = server.overworld();
			SeamLayout grid = grid(level);
			if (grid != null) {
				FightState state = level.getDataStorage().computeIfAbsent(FIGHT, FIGHT_FILE);
				level.setDragonFight(new EndDragonFight(level, level.getSeed(), state.data, origin(grid)));
			}
		});
		NeoForge.EVENT_BUS.addListener((LevelTickEvent.Post event) -> {
			if (!(event.getLevel() instanceof ServerLevel level)) return;
			if (level.dimension() != Level.OVERWORLD || level.getDragonFight() == null) {
				return;
			}
			SeamLayout grid = grid(level);
			if (grid == null) {
				return;
			}
			BlockPos origin = origin(grid);
			if (level.getGameTime() % 20 == 0) {
				for (ServerPlayer player : level.players()) {
					if ((grid.inRegion(player.getBlockX(), player.getBlockZ()) || grid.inSpace(player.getBlockX(), player.getBlockZ()))
						&& player.addTag(VISITED)) {
						CriteriaTriggers.CHANGED_DIMENSION.trigger(player, Level.OVERWORLD, Level.END);
					}
				}
			}
			OrbitalPillars.move(level, grid, origin);
		});
	}

	public static @Nullable SeamLayout grid(ServerLevel level) {
		if (level.dimension() != Level.OVERWORLD) {
			return null;
		}
		SeamLayout root = SeamLayout.of(level);
		return root == null ? null : root.grids().stream().filter(grid -> grid.gridId().equals(ID)).findFirst().orElse(null);
	}

	public static BlockPos origin(SeamLayout grid) {
		return new BlockPos(grid.offsetX(0), 0, grid.offsetZ(0));
	}

	public static @Nullable BlockPos fightOrigin(ServerLevel level) {
		SeamLayout grid = level.getDragonFight() == null ? null : grid(level);
		return grid == null ? null : origin(grid);
	}

	public static boolean isArena(SeamLayout grid, BlockPos pos) {
		return grid.inRegion(pos.getX(), pos.getZ()) && grid.faceIndexAt(pos.getX()) == 0
			&& Math.abs(pos.getX() - grid.offsetX(0)) < 128 && Math.abs(pos.getZ() - grid.offsetZ(0)) < 128;
	}

	public static DimensionTransition arrive(ServerLevel level, SeamLayout grid) {
		BlockPos platform = origin(grid).offset(0, grid.surfaceY, 22);
		level.getChunkAt(platform);
		BlockPos feet = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, platform);
		return new DimensionTransition(level, Vec3.atBottomCenterOf(feet), Vec3.ZERO, Direction.NORTH.toYRot(), 0,
			DimensionTransition.PLAY_PORTAL_SOUND.then(DimensionTransition.PLACE_PORTAL_TICKET));
	}

	public static DimensionTransition leave(ServerLevel level, Entity entity) {
		if (entity instanceof ServerPlayer player) {
			return player.findRespawnPositionAndUseSpawnBlock(false, DimensionTransition.PLAY_PORTAL_SOUND);
		}
		BlockPos spawn = entity.adjustSpawnLocation(level, level.getSharedSpawnPos());
		return new DimensionTransition(level, Vec3.atBottomCenterOf(spawn), Vec3.ZERO,
			level.getSharedSpawnAngle(), 0, DimensionTransition.PLACE_PORTAL_TICKET);
	}

	public static void saveFight(ServerLevel level, EndDragonFight.Data data) {
		FightState state = level.getDataStorage().computeIfAbsent(FIGHT, FIGHT_FILE);
		state.data = data;
		state.setDirty();
	}

	private static final class FightState extends SavedData {
		private EndDragonFight.Data data;

		private FightState() {
			this(EndDragonFight.Data.DEFAULT);
		}

		private FightState(EndDragonFight.Data data) {
			this.data = data;
		}

		@Override
		public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
			return (CompoundTag) EndDragonFight.Data.CODEC.encodeStart(NbtOps.INSTANCE, this.data).getOrThrow();
		}
	}
}
