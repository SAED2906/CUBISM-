package dev.cubism.client;

import dev.cubism.client.debug.DebugLight;
import dev.cubism.client.debug.GravityHud;
import dev.cubism.client.debug.LoadTraceClient;
import dev.cubism.client.render.CubeSky;
import dev.cubism.client.render.EndPillarRenderer;
import dev.cubism.client.render.SeamRenderer;
import dev.cubism.cube.CubePlanetMath;
import dev.cubism.cube.CelestialWorlds;
import dev.cubism.cube.SeamLayout;
import dev.cubism.debug.LoadTrace;
import dev.cubism.network.CubeNetworking;
import dev.cubism.gravity.HollowGravity;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Screenshot;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.multiplayer.ClientLevel;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.piston.MovingPistonBlock;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;

import java.io.File;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

public class CubismClient implements ClientModInitializer {
	@Override
	public void onInitializeClient() {
		LoadTrace.enabled |= ClientConfig.traceLoads;
		CubeSky.init();
		EndPillarRenderer.init();
		GravityHud.register();
		ClientTickEvents.END_CLIENT_TICK.register(GravityHud::tick);
		// Debug: writes a trace of the next seconds to logs/cubism-load-<time>.log, with the lines of DebugTrace.
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> dispatcher.register(
			ClientCommands.literal("cubetrace").then(ClientCommands.argument("seconds", IntegerArgumentType.integer(1, 600)).executes(context -> {
				LoadTrace.enabled = true;
				LoadTraceClient.begin("/cubetrace");
				LoadTrace.endAfter(IntegerArgumentType.getInteger(context, "seconds") * 1000L);
				context.getSource().sendFeedback(net.minecraft.network.chat.Component.literal("Tracing to logs/cubism-load-*.log"));
				return 1;
			}))));
		if (ClientConfig.debugCommands) {
			ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> dispatcher.register(
				ClientCommands.literal("cubelight").executes(context -> DebugLight.print())));
			ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> dispatcher.register(
				ClientCommands.literal("cubevoxy").then(ClientCommands.literal("hide").then(
					ClientCommands.argument("mode", IntegerArgumentType.integer(0, 2)).executes(context -> {
						ClientConfig.voxyHide = IntegerArgumentType.getInteger(context, "mode");
						return 1;
					}))).then(ClientCommands.literal("only").then(
					ClientCommands.argument("face", IntegerArgumentType.integer(-1, 6)).executes(context -> {
						ClientConfig.voxyOnly = IntegerArgumentType.getInteger(context, "face");
						return 1;
					})))));
		}

		ClientPlayNetworking.registerGlobalReceiver(CubeNetworking.SeamPayload.TYPE, (payload, context) -> {
			if (payload.extended() != (CelestialWorlds.EXTENSION != null)) {
				context.player().connection.getConnection().disconnect(net.minecraft.network.chat.Component.literal(
					payload.extended() ? "Install Cubism Extended to join this world."
						: "This world uses the Cubism base without Cubism Extended."));
				return;
			}
			CubePlanetMath.setEdgeRounding(payload.edgeRounding());
			SeamLayout overworld = new SeamLayout(payload.diameterChunks(), payload.deepslateDepth(), payload.coreDepth(),
				dev.cubism.cube.PlanetCatalog.validate(payload.planets()));
			Map<ResourceKey<Level>, SeamLayout> companions = new HashMap<>();
			for (CelestialWorlds.Definition definition : CelestialWorlds.COMPANIONS) {
				if (overworld.grids().stream().anyMatch(grid -> grid.gridId().equals(definition.id()))) {
					companions.put(definition.dimension(), SeamLayout.companion(definition, overworld));
				}
			}
			SeamLayout.setClient(overworld, payload.cubeNether() ? SeamLayout.nether(overworld) : null, companions);
			ClientLevel level = context.client().level;
			if (level != null) {
				overworld.bindSolarLevel(level);
			}
			SeamClient.layout = level == null ? null
				: SeamLayout.at(level, (SeamClient.viewCenterX << 4) + 8, (SeamClient.viewCenterZ << 4) + 8);
		});

		if (CelestialWorlds.EXTENSION != null) {
			ClientPlayNetworking.registerGlobalReceiver(CubeNetworking.BodyTransferPayload.TYPE,
				(payload, context) -> ((SpaceHandoffReceiver) context.player().connection).cubism$receiveBodyTransfer(payload));
			ClientPlayNetworking.registerGlobalReceiver(CubeNetworking.MoonClockPayload.TYPE, (payload, context) -> {
				SeamLayout root = SeamLayout.clientOverworld();
				if (root != null) {
					root.setMoonClock(payload.clock());
				}
			});
		}

		ClientPlayNetworking.registerGlobalReceiver(CubeNetworking.HollowMassPayload.TYPE, (payload, context) ->
			HollowGravity.loadClient(payload.grid(), payload.data(), payload.first(), payload.last()));
		ClientPlayNetworking.registerGlobalReceiver(CubeNetworking.PlanetPatchPayload.TYPE,
			(payload, context) -> context.client().execute(() -> dev.cubism.client.render.PlanetView.patch(payload.grid(), payload.samples())));
		ClientPlayNetworking.registerGlobalReceiver(CubeNetworking.PlanetPayload.TYPE, (payload, context) -> context.client().execute(() -> dev.cubism.client.render.PlanetView.load(payload.dimension(), payload.data())));
		net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			CubeFlight.clearGravityView();
			HollowGravity.clearClient();
			dev.cubism.client.render.PlanetView.clear();
			dev.cubism.client.render.FaceLightmaps.clear();
		});

		// The seam chunks of the old level are of another cube, or of none.
		ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register((client, level) -> {
			SeamRenderer.clear();
			SeamClient.layout = SeamLayout.of(level);
			if (SeamClient.layout != null) {
				SeamClient.layout.bindSolarLevel(level);
			}
		});

		ClientPlayNetworking.registerGlobalReceiver(CubeNetworking.MovingBlockPayload.TYPE, (payload, context) -> {
			ClientLevel level = context.client().level;
			if (level == null) {
				return;
			}
			BlockPos pos = payload.pos();
			// A move that the client ran itself already has its moving block. A new one would restart the animation.
			if (level.getBlockEntity(pos) instanceof PistonMovingBlockEntity own && own.getMovedState() == payload.movedState()
				&& own.getDirection() == payload.direction() && own.isExtending() == payload.extending()) {
				return;
			}
			// The payload comes before the block update of the same tick.
			level.setBlock(pos, payload.pistonState(), Block.UPDATE_CLIENTS);
			level.setBlockEntity(MovingPistonBlock.newMovingBlockEntity(
				pos, payload.pistonState(), payload.movedState(), payload.direction(), payload.extending(), payload.source()
			));
		});

		if (FabricLoader.getInstance().isDevelopmentEnvironment()) {
			// Lets test scripts take a screenshot of the game without a keypress: create screenshot.request in the game directory.
			ClientTickEvents.END_CLIENT_TICK.register(client -> {
				File request = new File(client.gameDirectory, "screenshot.request");
				if (request.delete()) {
					Screenshot.grab(client, false);
				}
			});
		}

		ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
			LoadTrace.end("disconnected");
			SeamClient.layout = null;
			SeamLayout.setClient(null, null, Map.of());
			SeamRenderer.clear();
		});
		// A vanilla world once opened with the cube of the world before it, so DISCONNECT alone is not enough. INIT
		// comes before the server can send the layout of a cube world.
		ClientPlayConnectionEvents.INIT.register((handler, client) -> {
			SeamClient.layout = null;
			SeamLayout.setClient(null, null, java.util.Map.of());
			SeamRenderer.clear();
			dev.cubism.client.render.PlanetView.clear();
		});
	}
}
