package dev.cubism.network;

import dev.cubism.CubismMod;
import dev.cubism.client.CubismClient;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import dev.cubism.cube.CelestialWorlds;
import dev.cubism.cube.PlanetDefinition;
import dev.cubism.cube.MoonOrbit;
import dev.cubism.cube.HollowTerrain;
import dev.cubism.gravity.HollowGravity;
import net.minecraft.server.MinecraftServer;
import dev.cubism.seam.ItemAim;
import dev.cubism.worldgen.CubeSettings;
import dev.cubism.worldgen.PlanetMap;
import dev.cubism.worldgen.PlanetSurvey;
import dev.cubism.cube.SeamLayout;
import net.neoforged.neoforge.network.PacketDistributor;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

public final class CubeNetworking {
	private static final StreamCodec<ByteBuf, Vec3> POSITION_CODEC = StreamCodec.composite(
		ByteBufCodecs.DOUBLE, Vec3::x, ByteBufCodecs.DOUBLE, Vec3::y, ByteBufCodecs.DOUBLE, Vec3::z, Vec3::new
	);
	private CubeNetworking() {}

	/** The eye of the camera for one item use, as an offset from the feet. See {@link ItemAim}. */
	public record ItemEyePayload(int sequence, Vec3 offset) implements CustomPacketPayload {
		public static final Type<ItemEyePayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(CubismMod.MOD_ID, "item_eye"));
		public static final StreamCodec<RegistryFriendlyByteBuf, ItemEyePayload> CODEC = StreamCodec.composite(
			ByteBufCodecs.VAR_INT, ItemEyePayload::sequence,
			POSITION_CODEC, ItemEyePayload::offset,
			ItemEyePayload::new
		);

		@Override
		public Type<ItemEyePayload> type() {
			return TYPE;
		}
	}

	/**
	 * Tells the client the shape of the overworld cube, and whether the Nether is a cube too. Worlds made before the cube
	 * Nether have a vanilla Nether.
	 */
	public record SeamPayload(int diameterChunks, int edgeRounding, int deepslateDepth, int coreDepth, boolean cubeNether, boolean extended, List<CelestialWorlds.Definition> planets) implements CustomPacketPayload {
		public static final Type<SeamPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(CubismMod.MOD_ID, "extended_planet_catalog"));
		private static final StreamCodec<ByteBuf, List<CelestialWorlds.Definition>> PLANETS_CODEC =
			CelestialWorlds.Definition.STREAM_CODEC.apply(ByteBufCodecs.list(PlanetDefinition.MAX_PLANETS));

		public static final StreamCodec<RegistryFriendlyByteBuf, SeamPayload> CODEC = StreamCodec.of(
			(buffer, payload) -> {
				buffer.writeVarInt(payload.diameterChunks());
				buffer.writeVarInt(payload.edgeRounding());
				buffer.writeVarInt(payload.deepslateDepth());
				buffer.writeVarInt(payload.coreDepth());
				buffer.writeBoolean(payload.cubeNether());
				buffer.writeBoolean(payload.extended());
				PLANETS_CODEC.encode(buffer, payload.planets());
			},
			buffer -> new SeamPayload(buffer.readVarInt(), buffer.readVarInt(), buffer.readVarInt(), buffer.readVarInt(),
				buffer.readBoolean(), buffer.readBoolean(), PLANETS_CODEC.decode(buffer))
		);

		@Override
		public Type<SeamPayload> type() {
			return TYPE;
		}
	}

	/** Associates a vanilla teleport with an orbital frame change, using the server's handoff tick. */
	public record BodyTransferPayload(long tick, Vec3 destination) implements CustomPacketPayload {
		public static final Type<BodyTransferPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(CubismMod.MOD_ID, "body_transfer"));
		public static final StreamCodec<ByteBuf, BodyTransferPayload> CODEC = StreamCodec.composite(
			ByteBufCodecs.VAR_LONG, BodyTransferPayload::tick, POSITION_CODEC, BodyTransferPayload::destination,
			BodyTransferPayload::new);

		@Override
		public Type<BodyTransferPayload> type() {
			return TYPE;
		}
	}

	public record NovaPayload(long blast, long lastBlast, int remnantSeed) implements CustomPacketPayload {
		public static final Type<NovaPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(CubismMod.MOD_ID, "nova"));
		public static final StreamCodec<RegistryFriendlyByteBuf, NovaPayload> CODEC = StreamCodec.composite(
			ByteBufCodecs.VAR_LONG, NovaPayload::blast, ByteBufCodecs.VAR_LONG, NovaPayload::lastBlast,
			ByteBufCodecs.VAR_INT, NovaPayload::remnantSeed, NovaPayload::new);

		@Override
		public Type<NovaPayload> type() {
			return TYPE;
		}
	}

	public static void sendNova(ServerPlayer player, NovaPayload payload) {
		if (canSend(player, NovaPayload.TYPE)) PacketDistributor.sendToPlayer(player, payload);
	}

	public record MoonClockPayload(MoonOrbit.Clock clock) implements CustomPacketPayload {
		public static final Type<MoonClockPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(CubismMod.MOD_ID, "moon_clock"));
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
			if (canSend(player, MoonClockPayload.TYPE)) {
				PacketDistributor.sendToPlayer(player, payload);
			}
		}
	}

	/** The coarse map of the surface for the view from space, see {@link dev.cubism.worldgen.PlanetMap}. */
	public record PlanetPayload(ResourceLocation dimension, byte[] data) implements CustomPacketPayload {
		public static final Type<PlanetPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(CubismMod.MOD_ID, "planet"));
		public static final StreamCodec<RegistryFriendlyByteBuf, PlanetPayload> CODEC = StreamCodec.composite(
			ResourceLocation.STREAM_CODEC, PlanetPayload::dimension,
			ByteBufCodecs.BYTE_ARRAY, PlanetPayload::data,
			PlanetPayload::new
		);

		@Override
		public Type<PlanetPayload> type() {
			return TYPE;
		}
	}

	public record HollowMassPayload(ResourceLocation grid, byte[] data, boolean first, boolean last) implements CustomPacketPayload {
		private static final int PART_SIZE = 60_000;
		public static final Type<HollowMassPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(CubismMod.MOD_ID, "gravity_mass"));
		public static final StreamCodec<RegistryFriendlyByteBuf, HollowMassPayload> CODEC = StreamCodec.composite(
			ResourceLocation.STREAM_CODEC, HollowMassPayload::grid, ByteBufCodecs.byteArray(PART_SIZE), HollowMassPayload::data, ByteBufCodecs.BOOL, HollowMassPayload::first,
			ByteBufCodecs.BOOL, HollowMassPayload::last, HollowMassPayload::new
		);

		@Override
		public Type<HollowMassPayload> type() {
			return TYPE;
		}
	}

	private static void sendHollowMass(ServerPlayer player, ResourceLocation id, byte[] data) {
		if (!canSend(player, HollowMassPayload.TYPE)) {
			return;
		}
		int start = 0;
		do {
			int end = Math.min(data.length, start + HollowMassPayload.PART_SIZE);
			PacketDistributor.sendToPlayer(player, new HollowMassPayload(id, java.util.Arrays.copyOfRange(data, start, end),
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
	public record PlanetPatchPayload(ResourceLocation grid, byte[] samples) implements CustomPacketPayload {
		public static final Type<PlanetPatchPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(CubismMod.MOD_ID, "planet_patch"));
		public static final StreamCodec<RegistryFriendlyByteBuf, PlanetPatchPayload> CODEC = StreamCodec.composite(
			ResourceLocation.STREAM_CODEC, PlanetPatchPayload::grid,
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
		public static final Type<MovingBlockPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(CubismMod.MOD_ID, "moving_block"));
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

	public static boolean canSend(ServerPlayer player, CustomPacketPayload.Type<?> type) {
		return NetworkRegistry.hasChannel(player.connection, type.id());
	}

	public static void register(IEventBus bus) {
		bus.addListener((RegisterPayloadHandlersEvent event) -> {
			var registrar = event.registrar("1");
			registrar.playToServer(ItemEyePayload.TYPE, ItemEyePayload.CODEC,
				(payload, context) -> ItemAim.receive(context.player(), payload.sequence(), payload.offset()));
			registrar.playToClient(SeamPayload.TYPE, SeamPayload.CODEC, (payload, context) -> CubismClient.handle(payload, context));
			registrar.playToClient(BodyTransferPayload.TYPE, BodyTransferPayload.CODEC, (payload, context) -> CubismClient.handle(payload, context));
			registrar.playToClient(NovaPayload.TYPE, NovaPayload.CODEC, (payload, context) -> CubismClient.handle(payload, context));
			registrar.playToClient(MoonClockPayload.TYPE, MoonClockPayload.CODEC, (payload, context) -> CubismClient.handle(payload, context));
			registrar.playToClient(MovingBlockPayload.TYPE, MovingBlockPayload.CODEC, (payload, context) -> CubismClient.handle(payload, context));
			registrar.playToClient(PlanetPayload.TYPE, PlanetPayload.CODEC, (payload, context) -> CubismClient.handle(payload, context));
			registrar.playToClient(PlanetPatchPayload.TYPE, PlanetPatchPayload.CODEC, (payload, context) -> CubismClient.handle(payload, context));
			registrar.playToClient(HollowMassPayload.TYPE, HollowMassPayload.CODEC, (payload, context) -> CubismClient.handle(payload, context));
		});
		NeoForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> PlanetMap.clear());
		NeoForge.EVENT_BUS.addListener((LevelTickEvent.Post event) -> {
			if (!(event.getLevel() instanceof ServerLevel level)) return;
			flushHollowMass(level);
			PlanetSurvey.flush(level);
			if (PENDING_MOVING_BLOCKS.isEmpty()) {
				return;
			}
			PENDING_MOVING_BLOCKS.removeIf(pending -> {
				if (pending.level() != level) {
					return false;
				}
				PacketDistributor.sendToPlayersTrackingChunk(level,
					new net.minecraft.world.level.ChunkPos(pending.payload().pos()), pending.payload());
				return true;
			});
		});

		NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent event) -> {
			if (!(event.getEntity() instanceof ServerPlayer player)) return;
			var handler = player.connection;
			var server = player.serverLevel().getServer();
			dev.cubism.cube.Stargate.sync(server.overworld(), player);
			SeamLayout root = SeamLayout.of(server.overworld());
			if (root != null) {
				boolean extended = CelestialWorlds.EXTENSION != null;
				boolean hollow = root.grids().stream().anyMatch(HollowTerrain::hasMass);
				if (extended && (!canSend(handler.player, SeamPayload.TYPE)
					|| !canSend(handler.player, MoonClockPayload.TYPE)
					|| !canSend(handler.player, BodyTransferPayload.TYPE)
					|| hollow && !canSend(handler.player, HollowMassPayload.TYPE))) {
					handler.disconnect(net.minecraft.network.chat.Component.literal("Install the same version of Celestial Cubism as the server."));
					return;
				}
				CubeSettings settings = CubeSettings.of(server.overworld().getChunkSource().getGenerator());
				ServerLevel nether = server.getLevel(Level.NETHER);
				var planets = root.grids().stream().map(SeamLayout::celestialDefinition)
					.filter(java.util.Objects::nonNull).filter(body -> body.custom() != null).toList();
				PacketDistributor.sendToPlayer(player, new SeamPayload(settings.diameterChunks(), settings.edgeRounding(),
					settings.layerDepths()[0], settings.layerDepths()[1],
					nether != null && SeamLayout.of(nether) != null, extended, planets));
				if (extended) {
					PacketDistributor.sendToPlayer(handler.player, new MoonClockPayload(root.moonClock()));
				}
				sendPlanetMap(server.overworld(), root, handler);
				for (SeamLayout grid : root.grids()) {
					if (HollowTerrain.hasMass(grid)) {
						sendHollowMass(handler.player, grid.gridId(), HollowGravity.get(server.overworld(), grid.gridId()).snapshot());
					}
					sendPlanetMap(server.overworld(), grid, handler);
				}
			}
		});
	}

	private static void sendPlanetMap(ServerLevel level, SeamLayout grid, net.minecraft.server.network.ServerGamePacketListenerImpl handler) {
		PlanetMap.of(level, grid).thenAccept(data -> level.getServer().execute(() -> {
			ServerPlayer player = handler.player;
			if (player.connection == handler && canSend(player, PlanetPayload.TYPE)) {
				PacketDistributor.sendToPlayer(player, new PlanetPayload(grid.gridId(), PlanetSurvey.snapshot(level, grid.gridId(), data)));
			}
		})).exceptionally(error -> {
			org.slf4j.LoggerFactory.getLogger("cubism").error("Could not generate planet map for " + level.dimension().location(), error);
			return null;
		});
	}
}
