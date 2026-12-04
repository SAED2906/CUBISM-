package dev.cubism.end;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.cubism.cube.SeamLayout;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.feature.EndSpikeFeature;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** The vanilla spike shapes move on the block grid, with each crystal kept above its own bedrock cap. */
public final class OrbitalPillars {
	public static final int COUNT = 10;
	private static final int PERIOD = 9600;
	private static final int BASE_CLEARANCE = 5;
	private static final int FLAGS = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE;
	private static final String TAG = "cubism.end_orbit";
	private static final String[] SLOTS = IntStream.range(0, COUNT).mapToObj(i -> TAG + "." + i).toArray(String[]::new);
	private static final Codec<State> CODEC = RecordCodecBuilder.create(i -> i.group(
		Codec.intRange(0, PERIOD - 1).fieldOf("phase").forGetter(state -> state.phase),
		BlockPos.CODEC.listOf(COUNT, COUNT).fieldOf("anchors").forGetter(state -> state.anchors)
	).apply(i, State::new));
	private static final SavedDataType<State> STATE = new SavedDataType<>(
		Identifier.fromNamespaceAndPath("cubism", "solid_end_pillars"),
		() -> new State(0, Collections.nCopies(COUNT, BlockPos.ZERO)), CODEC,
		DataFixTypes.SAVED_DATA_ENDER_DRAGON_FIGHT);

	private OrbitalPillars() {}

	public static void initialize(ServerLevel level, BlockPos origin) {
		SeamLayout grid = EndPlanet.grid(level);
		if (grid != null) {
			State saved = level.getDataStorage().computeIfAbsent(STATE);
			if (saved.anchors.contains(BlockPos.ZERO)) {
				rebuild(level, origin);
			}
		}
	}

	public static void rebuild(ServerLevel level, BlockPos origin) {
		SeamLayout grid = EndPlanet.grid(level);
		if (grid == null) {
			return;
		}
		State saved = level.getDataStorage().computeIfAbsent(STATE);
		List<Spike> spikes = saved.spikes(level);
		EndCrystal[] crystals = crystalsBySlot(level, origin);
		for (int slot = 0; slot < COUNT; slot++) {
			BlockPos anchor = saved.anchors.get(slot);
			if (anchor.equals(BlockPos.ZERO)) {
				anchor = anchor(grid, origin, slot, saved.phase);
			}
			Spike spike = spikes.get(slot);
			for (Voxel voxel : spike.voxels) {
				BlockPos pos = anchor.offset(voxel.offset);
				if (level.getBlockState(pos).isAir()) {
					level.setBlock(pos, voxel.state, FLAGS);
				}
			}
			saved.anchors.set(slot, anchor);
			if (crystals[slot] == null && level.getBlockState(anchor.above(spike.height)).is(Blocks.BEDROCK)) {
				Vec3 top = Vec3.atBottomCenterOf(anchor.above(spike.height + 1));
				EndCrystal crystal = new EndCrystal(level, top.x, top.y, top.z);
				crystal.setNoGravity(true);
				crystal.setShowBottom(false);
				crystal.addTag(TAG);
				crystal.addTag(SLOTS[slot]);
				level.addFreshEntity(crystal);
			}
		}
		saved.setDirty();
	}

	public static void move(ServerLevel level, SeamLayout grid, BlockPos origin) {
		State saved = level.getDataStorage().computeIfAbsent(STATE);
		if (saved.anchors.contains(BlockPos.ZERO)) {
			return;
		}
		saved.phase = (saved.phase + 1) % PERIOD;
		List<Spike> spikes = saved.spikes(level);
		EndCrystal[] crystals = crystalsBySlot(level, origin);
		for (int slot = 0; slot < COUNT; slot++) {
			BlockPos before = saved.anchors.get(slot);
			BlockPos next = anchor(grid, origin, slot, saved.phase);
			Spike spike = spikes.get(slot);
			if (!before.equals(next) && relocate(level, spike, before, next)) {
				saved.anchors.set(slot, next);
			}
			EndCrystal crystal = crystals[slot];
			Vec3 cap = Vec3.atBottomCenterOf(saved.anchors.get(slot).above(spike.height + 1));
			// Blocks and entities are saved separately, so rebind a loaded crystal even between orbit steps.
			if (crystal != null && crystal.position().distanceToSqr(cap) > 1.0E-8) {
				crystal.snapTo(cap);
				crystal.needsSync = true;
				crystal.syncPosition = true;
			}
		}
		saved.setDirty();
	}

	/** Move only owned blocks. Holes travel with the pillar and player builds stop it instead of being overwritten. */
	private static boolean relocate(ServerLevel level, Spike spike, BlockPos oldOrigin, BlockPos newOrigin) {
		if (!level.hasChunkAt(newOrigin.offset(-spike.width, 0, -spike.width))
			|| !level.hasChunkAt(newOrigin.offset(-spike.width, 0, spike.width))
			|| !level.hasChunkAt(newOrigin.offset(spike.width, 0, -spike.width))
			|| !level.hasChunkAt(newOrigin.offset(spike.width, 0, spike.width))) {
			return false;
		}
		Map<BlockPos, BlockState> before = new HashMap<>();
		Map<BlockPos, BlockState> after = new HashMap<>();
		for (Voxel voxel : spike.voxels) {
			BlockPos oldPos = oldOrigin.offset(voxel.offset);
			BlockState state = level.getBlockState(oldPos);
			if (state.is(voxel.state.getBlock())) {
				before.put(oldPos, state);
				after.put(newOrigin.offset(voxel.offset), state);
			}
		}
		for (BlockPos pos : after.keySet()) {
			if (!before.containsKey(pos) && !level.getBlockState(pos).isAir()) {
				return false;
			}
		}
		before.forEach((pos, state) -> {
			if (!after.containsKey(pos)) {
				level.setBlock(pos, Blocks.AIR.defaultBlockState(), FLAGS);
			}
		});
		after.forEach((pos, state) -> {
			if (before.get(pos) != state) {
				level.setBlock(pos, state, FLAGS);
			}
		});
		return true;
	}

	public static boolean isOrbital(Entity entity) {
		return entity.entityTags().contains(TAG);
	}

	public static List<EndCrystal> crystals(ServerLevel level, BlockPos origin) {
		SeamLayout grid = EndPlanet.grid(level);
		int reach = grid == null ? 96 : grid.radius + 8;
		var bounds = new AABB(origin).inflate(reach, 0, reach).expandTowards(0, 180, 0);
		return level.getEntitiesOfClass(EndCrystal.class, bounds, crystal -> crystal.isAlive() && isOrbital(crystal));
	}

	private static EndCrystal[] crystalsBySlot(ServerLevel level, BlockPos origin) {
		EndCrystal[] crystals = new EndCrystal[COUNT];
		for (EndCrystal crystal : crystals(level, origin)) {
			for (int slot = 0; slot < COUNT; slot++) {
				if (crystal.entityTags().contains(SLOTS[slot])) {
					crystals[slot] = crystal;
					break;
				}
			}
		}
		return crystals;
	}

	private static BlockPos anchor(SeamLayout grid, BlockPos origin, int slot, int phase) {
		double angle = 2 * Math.PI * (phase / (double) PERIOD + slot / (double) COUNT);
		return origin.offset((int) Math.round(grid.radius * Math.cos(angle)), grid.surfaceY + BASE_CLEARANCE,
			(int) Math.round(grid.radius * Math.sin(angle)));
	}

	private static Spike spike(EndSpikeFeature.EndSpike vanilla, int surface) {
		int radius = vanilla.getRadius();
		int height = vanilla.getHeight() - surface;
		List<Voxel> voxels = new ArrayList<>();
		for (int x = -radius; x <= radius; x++) {
			for (int z = -radius; z <= radius; z++) {
				if (x * x + z * z <= radius * radius + 1) {
					for (int y = 0; y < height; y++) {
						voxels.add(new Voxel(new BlockPos(x, y, z), Blocks.OBSIDIAN.defaultBlockState()));
					}
				}
			}
		}
		voxels.add(new Voxel(new BlockPos(0, height, 0), Blocks.BEDROCK.defaultBlockState()));
		if (vanilla.isGuarded()) {
			for (int x = -2; x <= 2; x++) {
				for (int z = -2; z <= 2; z++) {
					for (int y = 0; y <= 3; y++) {
						boolean edgeX = Math.abs(x) == 2;
						boolean edgeZ = Math.abs(z) == 2;
						boolean roof = y == 3;
						if (edgeX || edgeZ || roof) {
							BlockState bars = Blocks.IRON_BARS.defaultBlockState()
								.setValue(IronBarsBlock.NORTH, (edgeX || roof) && z > -2)
								.setValue(IronBarsBlock.SOUTH, (edgeX || roof) && z < 2)
								.setValue(IronBarsBlock.WEST, (edgeZ || roof) && x > -2)
								.setValue(IronBarsBlock.EAST, (edgeZ || roof) && x < 2);
							voxels.add(new Voxel(new BlockPos(x, height + y, z), bars));
						}
					}
				}
			}
		}
		return new Spike(height, Math.max(2, radius), List.copyOf(voxels));
	}

	private record Voxel(BlockPos offset, BlockState state) {}
	private record Spike(int height, int width, List<Voxel> voxels) {}

	private static final class State extends SavedData {
		private int phase;
		private final List<BlockPos> anchors;
		private List<Spike> spikes;

		private State(int phase, List<BlockPos> anchors) {
			this.phase = phase;
			this.anchors = new ArrayList<>(anchors);
		}

		private List<Spike> spikes(ServerLevel level) {
			if (this.spikes == null) {
				int surface = java.util.Objects.requireNonNull(EndPlanet.grid(level)).surfaceY;
				this.spikes = EndSpikeFeature.getSpikesForLevel(level).stream().map(spike -> spike(spike, surface)).toList();
			}
			return this.spikes;
		}
	}
}
