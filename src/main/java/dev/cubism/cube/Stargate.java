package dev.cubism.cube;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.cubism.network.CubeNetworking;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.phys.Vec3;

/** One linked expedition per save. Both endpoints and the blast time survive a server restart. */
public final class Stargate extends SavedData {
	public static final int LIFETIME = 22 * 60 * 20;
	public static final int SWELL_TICKS = 1200;
	public static final int COLLAPSE_TICKS = 136;
	public static final int CORE_HOLD_TICKS = 108;
	public static final int SHOCKWAVE_TICKS = 100;
	private static final String DESTINATION_PREFIX = "expedition/";
	private static final ResourceLocation TITANIUM = ResourceLocation.fromNamespaceAndPath("cubism", "titanium_block");

	private record Frame(BlockPos base, boolean alongX) {
		private static final Codec<Frame> CODEC = RecordCodecBuilder.create(i -> i.group(
			BlockPos.CODEC.fieldOf("base").forGetter(Frame::base),
			Codec.BOOL.fieldOf("along_x").forGetter(Frame::alongX)
		).apply(i, Frame::new));

		BlockPos at(int x, int y, int depth) {
			return base.offset(alongX ? x : depth, y, alongX ? depth : x);
		}

		boolean contains(ServerPlayer player) {
			BlockPos pos = player.blockPosition();
			int width = alongX ? pos.getX() - base.getX() : pos.getZ() - base.getZ();
			int depth = alongX ? pos.getZ() - base.getZ() : pos.getX() - base.getX();
			int height = pos.getY() - base.getY();
			return depth == 0 && width >= 1 && width <= 2 && height >= 1 && height <= 3;
		}

		boolean intact(ServerLevel level, Block frameBlock) {
			for (int y = 0; y < 5; y++) {
				for (int x = 0; x < 4; x++) {
					BlockPos pos = at(x, y, 0);
					if (border(x, y) ? !level.getBlockState(pos).is(frameBlock) : !level.isEmptyBlock(pos)) return false;
				}
			}
			return true;
		}

		void build(ServerLevel level, Block frameBlock) {
			for (int y = 0; y < 5; y++) {
				for (int x = 0; x < 4; x++) {
					if (border(x, y)) level.setBlockAndUpdate(at(x, y, 0), frameBlock.defaultBlockState());
				}
			}
			for (int x = 0; x < 4; x++) {
				for (int depth = -1; depth <= 1; depth++) {
					if (depth != 0) level.setBlockAndUpdate(at(x, 0, depth), Blocks.STONE.defaultBlockState());
				}
			}
		}

		void destroy(ServerLevel level, Block frameBlock) {
			for (int y = 0; y < 5; y++) {
				for (int x = 0; x < 4; x++) {
					BlockPos pos = at(x, y, 0);
					if (border(x, y) && level.getBlockState(pos).is(frameBlock)) {
						level.destroyBlock(pos, false);
					}
				}
			}
			Vec3 center = Vec3.atCenterOf(at(1, 2, 0));
			level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, center.x, center.y, center.z, 1, 0, 0, 0, 0);
		}

		void show(ServerLevel level) {
			Vec3 center = Vec3.atCenterOf(at(1, 2, 0)).add(alongX ? 0.5 : 0, 0, alongX ? 0 : 0.5);
			level.sendParticles(ParticleTypes.REVERSE_PORTAL, center.x, center.y, center.z, 18,
				alongX ? 0.50 : 0.08, 0.72, alongX ? 0.08 : 0.50, 0.03);
		}

		private static boolean border(int x, int y) {
			return x == 0 || x == 3 || y == 0 || y == 4;
		}
	}

	private record Link(ResourceLocation destination, Frame home, Frame away, long blast) {
		private static final Codec<Link> CODEC = RecordCodecBuilder.create(i -> i.group(
			ResourceLocation.CODEC.fieldOf("destination").forGetter(Link::destination),
			Frame.CODEC.fieldOf("home").forGetter(Link::home),
			Frame.CODEC.fieldOf("away").forGetter(Link::away),
			Codec.LONG.fieldOf("blast").forGetter(Link::blast)
		).apply(i, Link::new));
	}

	private record State(Optional<Link> link, List<ResourceLocation> destroyed, long lastBlast) {
		private static final State EMPTY = new State(Optional.empty(), List.of(), -1);
		private static final Codec<State> CODEC = RecordCodecBuilder.create(i -> i.group(
			Link.CODEC.optionalFieldOf("link").forGetter(State::link),
			ResourceLocation.CODEC.listOf().fieldOf("destroyed").forGetter(State::destroyed),
			Codec.LONG.fieldOf("last_blast").forGetter(State::lastBlast)
		).apply(i, State::new));
	}

	private State state;

	private Stargate(State state) {
		this.state = state;
	}

	private static final String DATA_NAME = "cubism_stargate";
	private static final SavedData.Factory<Stargate> FACTORY = new SavedData.Factory<>(
		() -> new Stargate(State.EMPTY), (tag, registries) -> new Stargate(
			State.CODEC.parse(net.minecraft.nbt.NbtOps.INSTANCE, tag.getCompound("state")).getOrThrow()),
		net.minecraft.util.datafix.DataFixTypes.SAVED_DATA_COMMAND_STORAGE);

	@Override
	public net.minecraft.nbt.CompoundTag save(net.minecraft.nbt.CompoundTag tag, net.minecraft.core.HolderLookup.Provider registries) {
		tag.put("state", State.CODEC.encodeStart(net.minecraft.nbt.NbtOps.INSTANCE, this.state).getOrThrow());
		return tag;
	}

	private static Stargate get(ServerLevel home) {
		return home.getDataStorage().computeIfAbsent(FACTORY, DATA_NAME);
	}

	public static boolean destination(ResourceLocation id) {
		return id.getNamespace().equals("cubism") && id.getPath().startsWith(DESTINATION_PREFIX);
	}

	public static boolean activate(ServerLevel home, ServerPlayer player, BlockPos corner, ItemStack stack) {
		if (home.dimension() != Level.OVERWORLD || !stack.is(Items.AMETHYST_SHARD)) return false;
		Block frameBlock = BuiltInRegistries.BLOCK.get(TITANIUM);
		if (!home.getBlockState(corner).is(frameBlock)) return false;
		Stargate data = get(home);
		if (data.state.link().isPresent()) {
			player.displayClientMessage(Component.literal("A star gate is already linked."), true);
			return true;
		}
		Frame frame = null;
		for (boolean alongX : new boolean[] {true, false}) {
			Frame candidate = new Frame(corner.immutable(), alongX);
			if (candidate.intact(home, frameBlock)) {
				frame = candidate;
				break;
			}
		}
		if (frame == null) {
			player.displayClientMessage(Component.literal("Use the shard on the west or north bottom corner of a 4 by 5 titanium frame."), true);
			return true;
		}
		var server = home.getServer();
		var candidates = new ArrayList<ServerLevel>();
		for (ServerLevel level : server.getAllLevels()) {
			var id = level.dimension().location();
			if (destination(id) && !data.state.destroyed().contains(id)) candidates.add(level);
		}
		if (candidates.isEmpty()) {
			player.displayClientMessage(Component.literal("The gate has no reachable star systems."), true);
			return true;
		}
		candidates.sort(Comparator.comparing(level -> level.dimension().location().toString()));
		int index = Math.floorMod(Long.hashCode(home.getSeed()) + data.state.destroyed().size(), candidates.size());
		ServerLevel away = candidates.get(index);
		int ground = away.getSeaLevel();
		for (int x = 0; x < 4; x++) {
			for (int z = -1; z <= 1; z++) {
				away.getChunkAt(new BlockPos(x, ground, z));
				ground = Math.max(ground, away.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z));
			}
		}
		Frame far = new Frame(new BlockPos(0, ground + 1, 0), true);
		far.build(away, frameBlock);
		// Linking starts the clock. Generating the landing chunks first gives everyone the full 22 minutes.
		Link link = new Link(away.dimension().location(), frame, far, home.getGameTime() + LIFETIME);
		data.state = new State(Optional.of(link), data.state.destroyed(), data.state.lastBlast());
		data.setDirty();
		if (!player.getAbilities().instabuild) stack.shrink(1);
		cue(player, SoundEvents.BEACON_ACTIVATE, 1.0F, 0.8F);
		player.displayClientMessage(Component.literal("Star gate linked. Stellar collapse in 22 minutes."), true);
		data.broadcast(home);
		return true;
	}

	public static void tick(ServerLevel home) {
		if (home.dimension() != Level.OVERWORLD) return;
		Stargate data = get(home);
		Link link = data.state.link().orElse(null);
		long now = home.getGameTime();
		var server = home.getServer();
		if (link != null) {
			ServerLevel away = server.getLevel(ResourceKey.create(Registries.DIMENSION,
				link.destination()));
			Block frameBlock = BuiltInRegistries.BLOCK.get(TITANIUM);
			if (now >= link.blast()) {
				link.home().destroy(home, frameBlock);
				if (away != null) link.away().destroy(away, frameBlock);
				var destroyed = new ArrayList<>(data.state.destroyed());
				destroyed.add(link.destination());
				data.state = new State(Optional.empty(), List.copyOf(destroyed), now);
				data.setDirty();
				data.broadcast(home);
			} else if (away != null) {
				if (now % 6 == 0) {
					if (home.hasChunkAt(link.home().base()) && link.home().intact(home, frameBlock)) link.home().show(home);
					if (away.hasChunkAt(link.away().base()) && link.away().intact(away, frameBlock)) link.away().show(away);
				}
				for (ServerPlayer player : server.getPlayerList().getPlayers()) {
					if (!player.isAlive()) continue;
					if (player.level() == home && now < link.blast() - SHOCKWAVE_TICKS && link.home().contains(player)) {
						cross(player, home, link.home(), away, link.away(), frameBlock);
					} else if (player.level() == away && link.away().contains(player)) {
						cross(player, away, link.away(), home, link.home(), frameBlock);
					}
				}
				playSupernovaCues(away, link.blast() - now);
			}
		}
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			if (player.isAlive() && data.state.destroyed().contains(player.level().dimension().location())) player.kill();
		}
		if (now % 40 == 0 && (link != null || !data.state.destroyed().isEmpty())) data.broadcast(home);
	}

	private static void playSupernovaCues(ServerLevel away, long remaining) {
		if (remaining == SWELL_TICKS) {
			for (ServerPlayer player : away.players()) cue(player, SoundEvents.BEACON_DEACTIVATE, 0.75F, 0.54F);
		} else if (remaining == COLLAPSE_TICKS) {
			for (ServerPlayer player : away.players()) cue(player, SoundEvents.END_PORTAL_SPAWN, 0.7F, 0.70F);
		} else if (remaining == SHOCKWAVE_TICKS) {
			for (ServerPlayer player : away.players()) {
				cue(player, SoundEvents.WARDEN_SONIC_BOOM, 2.4F, 0.85F);
				cue(player, SoundEvents.LIGHTNING_BOLT_THUNDER, 2.1F, 0.58F);
			}
		} else if (remaining == SHOCKWAVE_TICKS - 20) {
			for (ServerPlayer player : away.players()) cue(player, SoundEvents.LIGHTNING_BOLT_THUNDER, 1.25F, 0.49F);
		}
	}

	private static void cue(ServerPlayer player, SoundEvent sound, float volume, float pitch) {
		player.connection.send(new ClientboundSoundPacket(Holder.direct(sound), SoundSource.AMBIENT,
			player.getX(), player.getY(), player.getZ(), volume, pitch, player.getRandom().nextLong()));
	}

	private static void cross(ServerPlayer player, ServerLevel from, Frame source, ServerLevel to, Frame target, Block block) {
		if (!source.intact(from, block) || !target.intact(to, block)) return;
		Vec3 feet = Vec3.atBottomCenterOf(target.at(1, 1, 1));
		if (!to.noCollision(player, player.getDimensions(Pose.STANDING).makeBoundingBox(feet))
			|| !to.getFluidState(BlockPos.containing(feet)).isEmpty()) {
			player.displayClientMessage(Component.literal("The gate exit is blocked."), true);
			return;
		}
		player.changeDimension(new DimensionTransition(to, feet, Vec3.ZERO, player.getYRot(), player.getXRot(), DimensionTransition.PLACE_PORTAL_TICKET));
	}

	public static void sync(ServerLevel home, ServerPlayer player) {
		Stargate data = get(home);
		if (data.state.link().isPresent() || !data.state.destroyed().isEmpty()) {
			CubeNetworking.sendNova(player, data.snapshot());
		}
	}

	private CubeNetworking.NovaPayload snapshot() {
		var destroyed = this.state.destroyed();
		int seed = destroyed.isEmpty() ? 0 : destroyed.get(destroyed.size() - 1).toString().hashCode();
		return new CubeNetworking.NovaPayload(this.state.link().map(Link::blast).orElse(-1L), this.state.lastBlast(), seed);
	}

	private void broadcast(ServerLevel home) {
		var payload = snapshot();
		for (ServerPlayer player : home.getServer().getPlayerList().getPlayers()) CubeNetworking.sendNova(player, payload);
	}
}
