package dev.cubism.network;

import dev.cubism.CubismMod;
import dev.cubism.cube.CelestialWorlds;
import dev.cubism.cube.PlanetDefinition;
import dev.cubism.cube.MoonOrbit;
import dev.cubism.cube.HollowTerrain;
import dev.cubism.gravity.HollowGravity;
import net.minecraft.server.MinecraftServer;
import dev.cubism.seam.ItemAim;
import dev.cubism.worldgen.PlanetMap;
import dev.cubism.worldgen.PlanetSurvey;
import dev.cubism.cube.SeamLayout;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerConfigurationConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerConfigurationNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class CubeNetworking {
	private CubeNetworking() {}

	/**
	 * The version of the payloads of this class. Raise it when a payload changes its format, so that a client and a
	 * server with different formats refuse the join with a message, instead of failing to read a payload in play.
	 */
	public static final int PROTOCOL_VERSION = 2;

	/** Sent while a client configures. A client with another protocol version leaves, see {@link #PROTOCOL_VERSION}. */
	public record ProtocolPayload(int version, String modVersion) implements CustomPacketPayload {
		public static final Type<ProtocolPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(CubismMod.MOD_ID, "protocol"));
		public static final StreamCodec<ByteBuf, ProtocolPayload> CODEC = StreamCodec.composite(
			ByteBufCodecs.VAR_INT, ProtocolPayload::version,
			ByteBufCodecs.STRING_UTF8, ProtocolPayload::modVersion,
			ProtocolPayload::new
		);

		@Override
		public Type<ProtocolPayload> type() {
			return TYPE;
		}
	}

	public static String modVersion() {
		return FabricLoader.getInstance().getModContainer(CubismMod.MOD_ID).orElseThrow().getMetadata().getVersion().getFriendlyString();
	}

	/** The eye of the camera for one item use, as an offset from the feet. See {@link ItemAim}. */
	public record ItemEyePayload(int sequence, Vec3 offset) implements CustomPacketPayload {
		public static final Type<ItemEyePayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(CubismMod.MOD_ID, "item_eye"));
		public static final StreamCodec<RegistryFriendlyByteBuf, ItemEyePayload> CODEC = StreamCodec.composite(
			ByteBufCodecs.VAR_INT, ItemEyePayload::sequence,
			Vec3.STREAM_CODEC, ItemEyePayload::offset,
			ItemEyePayload::new
		);

		@Override
		public Type<ItemEyePayload> type() {
			return TYPE;
		}
	}

	/**
	 * Tells the client the shape of the cube of every cube level of the server. A level that is not in it has no cube,
	 * such as the vanilla Nether of a world made before the cube Nether.
	 */
	public record SeamPayload(Map<ResourceKey<Level>, SeamLayout.Shape> cubes, List<CelestialWorlds.Definition> planets) implements CustomPacketPayload {
		public static final Type<SeamPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(CubismMod.MOD_ID, "seam"));
		private static final StreamCodec<ByteBuf, SeamLayout.Shape> SHAPE_CODEC = StreamCodec.composite(
			ByteBufCodecs.VAR_INT, SeamLayout.Shape::diameterChunks,
			ByteBufCodecs.VAR_INT, SeamLayout.Shape::edgeRounding,
			ByteBufCodecs.VAR_INT, SeamLayout.Shape::deepslateDepth,
			ByteBufCodecs.VAR_INT, SeamLayout.Shape::coreDepth,
			ByteBufCodecs.BOOL, SeamLayout.Shape::nether,
			SeamLayout.Shape::new
		);
		private static final StreamCodec<RegistryFriendlyByteBuf, Map<ResourceKey<Level>, SeamLayout.Shape>> SHAPES =
			ByteBufCodecs.map(HashMap::new, ResourceKey.streamCodec(Registries.DIMENSION), SHAPE_CODEC);
		public static final StreamCodec<RegistryFriendlyByteBuf, SeamPayload> CODEC = StreamCodec.composite(
			SHAPES, SeamPayload::cubes,
			ByteBufCodecs.collection(ArrayList::new, CelestialWorlds.Definition.STREAM_CODEC, PlanetDefinition.MAX_PLANETS), SeamPayload::planets,
			SeamPayload::new
		);

		/** Rebuilds the dimensions and the shared-space planet catalog from the same snapshot. */
		public Map<ResourceKey<Level>, SeamLayout> layouts() {
			Map<ResourceKey<Level>, SeamLayout> layouts = new HashMap<>();
			this.cubes.forEach((dimension, shape) -> layouts.put(dimension, SeamLayout.of(shape)));
			var shape = this.cubes.get(Level.OVERWORLD);
			if (shape != null) {
				var home = new SeamLayout(shape.diameterChunks(), shape.edgeRounding(), shape.deepslateDepth(),
					shape.coreDepth(), dev.cubism.cube.PlanetCatalog.validate(this.planets));
				layouts.put(Level.OVERWORLD, home);
				for (var definition : CelestialWorlds.COMPANIONS) {
					if (home.grids().stream().anyMatch(grid -> grid.gridId().equals(definition.id()))) {
						layouts.put(definition.dimension(), SeamLayout.companion(definition, home));
					}
				}
			}
			return layouts;
		}

		@Override
		public Type<SeamPayload> type() {
			return TYPE;
		}
	}

	/** Associates a vanilla teleport with an orbital frame change, using the server's handoff tick. */
	public record BodyTransferPayload(long tick, Vec3 destination) implements CustomPacketPayload {
		public static final Type<BodyTransferPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(CubismMod.MOD_ID, "body_transfer"));
		public static final StreamCodec<ByteBuf, BodyTransferPayload> CODEC = StreamCodec.composite(
			ByteBufCodecs.VAR_LONG, BodyTransferPayload::tick, Vec3.STREAM_CODEC, BodyTransferPayload::destination,
			BodyTransferPayload::new);

		@Override
		public Type<BodyTransferPayload> type() {
			return TYPE;
		}
	}

	public record NovaPayload(long blast, long lastBlast, int remnantSeed) implements CustomPacketPayload {
		public static final Type<NovaPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(CubismMod.MOD_ID, "nova"));
		public static final StreamCodec<RegistryFriendlyByteBuf, NovaPayload> CODEC = StreamCodec.composite(
			ByteBufCodecs.VAR_LONG, NovaPayload::blast, ByteBufCodecs.VAR_LONG, NovaPayload::lastBlast,
			ByteBufCodecs.VAR_INT, NovaPayload::remnantSeed, NovaPayload::new);

		@Override
		public Type<NovaPayload> type() {
			return TYPE;
		}
	}

	public static void sendNova(ServerPlayer player, NovaPayload payload) {
		if (ServerPlayNetworking.canSend(player, NovaPayload.TYPE)) ServerPlayNetworking.send(player, payload);
	}

	public record MoonClockPayload(MoonOrbit.Clock clock) implements CustomPacketPayload {
		public static final Type<MoonClockPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(CubismMod.MOD_ID, "moon_clock"));
		public static final StreamCodec<RegistryFriendlyByteBuf, MoonClockPayload> CODEC = StreamCodec.composite(
			ByteBufCodecs.VAR_LONG, MoonOrbit.Clock::anchorTick,
			ByteBufCodecs.DOUBLE, MoonOrbit.Clock::phaseTicks,
			ByteBufCodecs.DOUBLE, MoonOrbit.Clock::speed, MoonOrbit.Clock::new
		).map(MoonClockPayload::new, MoonClockPayload::clock).cast();

		@Override
		public Type<MoonClockPayload> type() {
			return TYPE;
		}
	}

	public static void broadcastMoonClock(MinecraftServer server, MoonOrbit.Clock clock) {
		MoonClockPayload payload = new MoonClockPayload(clock);
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			if (ServerPlayNetworking.canSend(player, MoonClockPayload.TYPE)) {
				ServerPlayNetworking.send(player, payload);
			}
		}
	}

	/** The coarse map of the surface for the view from space, see {@link dev.cubism.worldgen.PlanetMap}. */
	public record PlanetPayload(Identifier dimension, byte[] data) implements CustomPacketPayload {
		public static final Type<PlanetPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(CubismMod.MOD_ID, "planet"));
		public static final StreamCodec<RegistryFriendlyByteBuf, PlanetPayload> CODEC = StreamCodec.composite(
			Identifier.STREAM_CODEC, PlanetPayload::dimension,
			ByteBufCodecs.BYTE_ARRAY, PlanetPayload::data,
			PlanetPayload::new
		);

		@Override
		public Type<PlanetPayload> type() {
			return TYPE;
		}
	}

	public record HollowMassPayload(Identifier grid, byte[] data, boolean first, boolean last) implements CustomPacketPayload {
		private static final int PART_SIZE = 60_000;
		public static final Type<HollowMassPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(CubismMod.MOD_ID, "gravity_mass"));
		public static final StreamCodec<RegistryFriendlyByteBuf, HollowMassPayload> CODEC = StreamCodec.composite(
			Identifier.STREAM_CODEC, HollowMassPayload::grid, ByteBufCodecs.byteArray(PART_SIZE), HollowMassPayload::data, ByteBufCodecs.BOOL, HollowMassPayload::first,
			ByteBufCodecs.BOOL, HollowMassPayload::last, HollowMassPayload::new
		);

		@Override
		public Type<HollowMassPayload> type() {
			return TYPE;
		}
	}

	private static void sendHollowMass(ServerPlayer player, Identifier id, byte[] data) {
		if (!ServerPlayNetworking.canSend(player, HollowMassPayload.TYPE)) {
			return;
		}
		int start = 0;
		do {
			int end = Math.min(data.length, start + HollowMassPayload.PART_SIZE);
			ServerPlayNetworking.send(player, new HollowMassPayload(id, java.util.Arrays.copyOfRange(data, start, end),
				start == 0, end == data.length));
			start = end;
		} while (start < data.length);
	}

	private static void flushHollowMass(ServerLevel level) {
		SeamLayout root = level.dimension() == Level.OVERWORLD ? SeamLayout.of(level) : null;
		if (root == null) return;
		for (SeamLayout grid : root.grids()) {
			if (!HollowTerrain.hasMass(grid)) continue;
			HollowGravity gravity = HollowGravity.get(level, grid.gridId());
			if (gravity.takeDirty()) {
				byte[] data = gravity.snapshot();
				for (ServerPlayer player : level.getServer().getPlayerList().getPlayers()) {
					sendHollowMass(player, grid.gridId(), data);
				}
			}
		}
	}

	/** Replaces the sampled surface columns that changed since the previous update. */
	public record PlanetPatchPayload(Identifier grid, byte[] samples) implements CustomPacketPayload {
		public static final Type<PlanetPatchPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(CubismMod.MOD_ID, "planet_patch"));
		public static final StreamCodec<RegistryFriendlyByteBuf, PlanetPatchPayload> CODEC = StreamCodec.composite(
			Identifier.STREAM_CODEC, PlanetPatchPayload::grid,
			ByteBufCodecs.byteArray(PlanetMap.NODE_COUNT * PlanetMap.PATCH_BYTES), PlanetPatchPayload::samples,
			PlanetPatchPayload::new
		);

		@Override
		public Type<PlanetPatchPayload> type() {
			return TYPE;
		}
	}

	/**
	 * A moving piston block next to a seam. The client runs piston moves itself, but it does not see the blocks across a
	 * seam, so it cannot make the moving blocks that come from or go to the next face.
	 */
	public record MovingBlockPayload(BlockPos pos, BlockState pistonState, BlockState movedState, Direction direction, boolean extending, boolean source)
		implements CustomPacketPayload {
		public static final Type<MovingBlockPayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(CubismMod.MOD_ID, "moving_block"));
		private static final StreamCodec<ByteBuf, BlockState> STATE = ByteBufCodecs.idMapper(Block.BLOCK_STATE_REGISTRY);
		public static final StreamCodec<RegistryFriendlyByteBuf, MovingBlockPayload> CODEC = StreamCodec.composite(
			BlockPos.STREAM_CODEC, MovingBlockPayload::pos,
			STATE, MovingBlockPayload::pistonState,
			STATE, MovingBlockPayload::movedState,
			Direction.STREAM_CODEC, MovingBlockPayload::direction,
			ByteBufCodecs.BOOL, MovingBlockPayload::extending,
			ByteBufCodecs.BOOL, MovingBlockPayload::source,
			MovingBlockPayload::new
		);

		@Override
		public Type<MovingBlockPayload> type() {
			return TYPE;
		}
	}

	private record PendingMovingBlock(ServerLevel level, MovingBlockPayload payload) {}

	private static final List<PendingMovingBlock> PENDING_MOVING_BLOCKS = new ArrayList<>();

	/**
	 * Sends the moving block at the end of the level tick. The piston block event goes out when it runs, and the client
	 * runs the move itself, which ends or removes the moving blocks that it finds in front of the piston. A moving block
	 * that came before the event would be lost.
	 */
	public static void sendMovingBlock(ServerLevel level, PistonMovingBlockEntity moving) {
		PENDING_MOVING_BLOCKS.add(new PendingMovingBlock(level, new MovingBlockPayload(
			moving.getBlockPos(), moving.getBlockState(), moving.getMovedState(), moving.getDirection(), moving.isExtending(), moving.isSourcePiston()
		)));
	}

	private static Map<ResourceKey<Level>, SeamLayout.Shape> cubes(MinecraftServer server) {
		Map<ResourceKey<Level>, SeamLayout.Shape> cubes = new HashMap<>();
		for (ServerLevel level : server.getAllLevels()) {
			SeamLayout layout = SeamLayout.of(level);
			if (layout != null && layout.shape() != null) {
				cubes.put(level.dimension(), layout.shape());
			}
		}
		return cubes;
	}

	/**
	 * Sends the shape of the cube with the level info of a join, a respawn or a change of dimension. ServerReplay builds
	 * each snapshot of a recording as a join of its own that the join event does not see, and it records only what goes
	 * through the connection of the player. A replay without this payload shows six wedges in a row.
	 */
	public static void sendSeam(ServerPlayer player, MinecraftServer server) {
		Map<ResourceKey<Level>, SeamLayout.Shape> cubes = cubes(server);
		if (cubes.isEmpty() || !ServerPlayNetworking.canSend(player, SeamPayload.TYPE)) {
			return;
		}
		var root = SeamLayout.of(server.overworld());
		var planets = root == null ? List.<CelestialWorlds.Definition>of() : root.grids().stream()
			.map(SeamLayout::celestialDefinition).filter(java.util.Objects::nonNull).filter(body -> body.custom() != null).toList();
		ServerPlayNetworking.send(player, new SeamPayload(cubes, planets));
	}

	public static void register() {
		PayloadTypeRegistry.clientboundConfiguration().register(ProtocolPayload.TYPE, ProtocolPayload.CODEC);
		ServerConfigurationConnectionEvents.CONFIGURE.register((handler, server) -> {
			if (cubes(server).isEmpty()) {
				return;
			}
			if (!ServerConfigurationNetworking.canSend(handler, ProtocolPayload.TYPE)) {
				// Not translated: a client without Cubism has none of its translations.
				handler.disconnect(Component.literal("This server needs Cubism " + modVersion() + " on your client too."));
				return;
			}
			ServerConfigurationNetworking.send(handler, new ProtocolPayload(PROTOCOL_VERSION, modVersion()));
		});
		PayloadTypeRegistry.serverboundPlay().register(ItemEyePayload.TYPE, ItemEyePayload.CODEC);
		ServerPlayNetworking.registerGlobalReceiver(ItemEyePayload.TYPE, (payload, context) -> ItemAim.receive(context.player(), payload.sequence(), payload.offset()));
		PayloadTypeRegistry.clientboundPlay().register(SeamPayload.TYPE, SeamPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(BodyTransferPayload.TYPE, BodyTransferPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(NovaPayload.TYPE, NovaPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(MoonClockPayload.TYPE, MoonClockPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(MovingBlockPayload.TYPE, MovingBlockPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(PlanetPayload.TYPE, PlanetPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(PlanetPatchPayload.TYPE, PlanetPatchPayload.CODEC);
		PayloadTypeRegistry.clientboundPlay().register(HollowMassPayload.TYPE, HollowMassPayload.CODEC);
		ServerTickEvents.END_LEVEL_TICK.register(CubeNetworking::flushHollowMass);
		ServerTickEvents.END_LEVEL_TICK.register(PlanetSurvey::flush);
		ServerLifecycleEvents.SERVER_STOPPED.register(server -> PlanetMap.clear());

		ServerTickEvents.END_LEVEL_TICK.register(level -> {
			if (PENDING_MOVING_BLOCKS.isEmpty()) {
				return;
			}
			PENDING_MOVING_BLOCKS.removeIf(pending -> {
				if (pending.level() != level) {
					return false;
				}
				for (ServerPlayer player : PlayerLookup.tracking(level, pending.payload().pos())) {
					ServerPlayNetworking.send(player, pending.payload());
				}
				return true;
			});
		});

		ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
			dev.cubism.cube.Stargate.sync(server.overworld(), handler.getPlayer());
			SeamLayout root = SeamLayout.of(server.overworld());
			if (root != null) {
				boolean extended = CelestialWorlds.EXTENSION != null;
				boolean hollow = root.grids().stream().anyMatch(HollowTerrain::hasMass);
				if (extended && (!ServerPlayNetworking.canSend(handler.getPlayer(), SeamPayload.TYPE)
					|| !ServerPlayNetworking.canSend(handler.getPlayer(), MoonClockPayload.TYPE)
					|| !ServerPlayNetworking.canSend(handler.getPlayer(), BodyTransferPayload.TYPE)
					|| hollow && !ServerPlayNetworking.canSend(handler.getPlayer(), HollowMassPayload.TYPE))) {
					handler.disconnect(net.minecraft.network.chat.Component.literal("Install the same version of Cubism Extended and its required Cubism base as the server."));
					return;
				}

				if (extended) {
					ServerPlayNetworking.send(handler.getPlayer(), new MoonClockPayload(root.moonClock()));
				}
				sendPlanetMap(server.overworld(), root, handler);
				for (SeamLayout grid : root.grids()) {
					if (HollowTerrain.hasMass(grid)) {
						sendHollowMass(handler.getPlayer(), grid.gridId(), HollowGravity.get(server.overworld(), grid.gridId()).snapshot());
					}
					sendPlanetMap(server.overworld(), grid, handler);
				}
			}
		});
	}

	private static void sendPlanetMap(ServerLevel level, SeamLayout grid, net.minecraft.server.network.ServerGamePacketListenerImpl handler) {
		PlanetMap.of(level, grid).thenAccept(data -> level.getServer().execute(() -> {
			ServerPlayer player = handler.getPlayer();
			if (player.connection == handler && ServerPlayNetworking.canSend(player, PlanetPayload.TYPE)) {
				ServerPlayNetworking.send(player, new PlanetPayload(grid.gridId(), PlanetSurvey.snapshot(level, grid.gridId(), data)));
			}
		})).exceptionally(error -> {
			org.slf4j.LoggerFactory.getLogger("cubism").error("Could not generate planet map for " + level.dimension().identifier(), error);
			return null;
		});
	}
}
