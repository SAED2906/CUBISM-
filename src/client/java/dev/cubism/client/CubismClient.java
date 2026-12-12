package dev.cubism.client;

import dev.cubism.client.debug.GravityHud;
import dev.cubism.client.debug.LoadTraceClient;
import dev.cubism.client.gui.CustomizeCubismScreen;
import dev.cubism.CubismMod;
import dev.cubism.client.render.CubeSky;
import dev.cubism.client.render.NovaSky;
import dev.cubism.client.render.EndPillarRenderer;
import dev.cubism.client.render.SeamTerrainRenderer;
import dev.cubism.cube.CelestialWorlds;
import dev.cubism.cube.SeamLayout;
import dev.cubism.debug.LoadTrace;
import dev.cubism.network.CubeNetworking;
import dev.cubism.gravity.HollowGravity;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.fml.loading.FMLEnvironment;
import net.minecraft.client.Screenshot;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.Commands;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RegisterColorHandlersEvent;
import net.neoforged.neoforge.client.event.RegisterPresetEditorsEvent;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.event.level.LevelEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import dev.cubism.client.render.MoonDustTint;
import dev.cubism.client.render.CelestialShaders;
import dev.cubism.worldgen.MoonDust;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.piston.MovingPistonBlock;
import net.minecraft.world.level.block.piston.PistonMovingBlockEntity;

import java.io.File;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

@Mod(value = "cubism", dist = Dist.CLIENT)
public class CubismClient {
	private static final ResourceLocation MARTIAN_SAND = ResourceLocation.fromNamespaceAndPath("cubism", "martian_sand");
	private static final MoonDustTint LUNAR_TINT = new MoonDustTint(false);
	private static final MoonDustTint MARS_TINT = new MoonDustTint(true);

	public CubismClient(IEventBus bus) {
		GravityHud.register(bus);
		bus.addListener((net.neoforged.neoforge.client.event.RegisterGuiLayersEvent event) ->
			event.registerBelow(net.neoforged.neoforge.client.gui.VanillaGuiLayers.CHAT,
				ResourceLocation.fromNamespaceAndPath("cubism", "nova"), NovaSky::hud));
		bus.addListener((RegisterPresetEditorsEvent event) ->
			event.register(CubismMod.CUBE_PRESET, CustomizeCubismScreen::new));
		bus.addListener((RegisterShadersEvent event) -> {
			try {
				CelestialShaders.register(event);
			} catch (java.io.IOException e) {
				throw new java.io.UncheckedIOException("Failed to load Cubism sky shaders", e);
			}
		});
		bus.addListener((RegisterColorHandlersEvent.Block event) -> {
			BuiltInRegistries.BLOCK.getOptional(MoonDust.ID).ifPresent(block -> event.register(LUNAR_TINT, block));
			BuiltInRegistries.BLOCK.getOptional(MARTIAN_SAND).ifPresent(block -> event.register(MARS_TINT, block));
		});
		bus.addListener((RegisterColorHandlersEvent.Item event) -> {
			BuiltInRegistries.ITEM.getOptional(MoonDust.ID).ifPresent(item -> event.register((stack, index) -> LUNAR_TINT.itemColor(), item));
			BuiltInRegistries.ITEM.getOptional(MARTIAN_SAND).ifPresent(item -> event.register((stack, index) -> MARS_TINT.itemColor(), item));
		});
		bus.addListener((FMLClientSetupEvent event) -> event.enqueueWork(this::onInitializeClient));
	}
	private void onInitializeClient() {
		LoadTrace.enabled |= ClientConfig.traceLoads;
		CubeSky.init();
		NeoForge.EVENT_BUS.addListener((RenderLevelStageEvent event) -> {
			if (event.getStage() == RenderLevelStageEvent.Stage.AFTER_CUTOUT_BLOCKS) {
				var camera = event.getCamera().getPosition();
				EndPillarRenderer.prepare(camera);
				EndPillarRenderer.draw(event.getModelViewMatrix(), event.getProjectionMatrix(), camera);
			}
		});
		NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post event) -> GravityHud.tick(Minecraft.getInstance()));
		// Debug: writes a trace of the next seconds to logs/cubism-load-<time>.log, with the lines of DebugTrace.
		NeoForge.EVENT_BUS.addListener((RegisterClientCommandsEvent event) -> event.getDispatcher().register(
			Commands.literal("cubetrace").then(Commands.argument("seconds", IntegerArgumentType.integer(1, 600)).executes(context -> {
				LoadTrace.enabled = true;
				LoadTraceClient.begin("/cubetrace");
				LoadTrace.endAfter(IntegerArgumentType.getInteger(context, "seconds") * 1000L);
				context.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal("Tracing to logs/cubism-load-*.log"), false);
				return 1;
			}))));
		if (ClientConfig.debugCommands) {
			NeoForge.EVENT_BUS.addListener((RegisterClientCommandsEvent event) -> event.getDispatcher().register(
				Commands.literal("cubevoxy").then(Commands.literal("hide").then(
					Commands.argument("mode", IntegerArgumentType.integer(0, 2)).executes(context -> {
						ClientConfig.voxyHide = IntegerArgumentType.getInteger(context, "mode");
						return 1;
					}))).then(Commands.literal("only").then(
					Commands.argument("face", IntegerArgumentType.integer(-1, 6)).executes(context -> {
						ClientConfig.voxyOnly = IntegerArgumentType.getInteger(context, "face");
						return 1;
					})))));
		}


		NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> {
			CubeFlight.clearGravityView();
			HollowGravity.clearClient();
			dev.cubism.client.render.PlanetView.clear();
			EndPillarRenderer.close();
		});

		// The seam chunks of the old level are of another cube, or of none.
		NeoForge.EVENT_BUS.addListener((LevelEvent.Load event) -> {
			if (!(event.getLevel() instanceof ClientLevel level)) return;
			SeamTerrainRenderer.clear();
			SeamClient.layout = SeamLayout.of(level);
			if (SeamClient.layout != null) {
				SeamClient.layout.bindSolarLevel(level);
			}
		});


		if (!FMLEnvironment.production) {
			// Lets test scripts take a screenshot of the game without a keypress: create screenshot.request in the game directory.
			NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post event) -> {
				var client = Minecraft.getInstance();
				File request = new File(client.gameDirectory, "screenshot.request");
				if (request.delete()) {
					Screenshot.grab(client.gameDirectory, client.getMainRenderTarget(), client.gui.getChat()::addMessage);
				}
			});
		}

		NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> {
			LoadTrace.end("disconnected");
			SeamClient.layout = null;
			NovaSky.clear();
			SeamLayout.setClient(null, null, Map.of());
			SeamTerrainRenderer.clear();
		});
		// A vanilla world once opened with the cube of the world before it, so DISCONNECT alone is not enough. INIT
		// comes before the server can send the layout of a cube world.
		NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingIn event) -> {
			SeamClient.layout = null;
			NovaSky.clear();
			SeamLayout.setClient(null, null, Map.of());
			SeamTerrainRenderer.clear();
			dev.cubism.client.render.PlanetView.clear();
		});
	}

	public static void handle(CubeNetworking.NovaPayload payload, IPayloadContext context) {
		context.enqueueWork(() -> NovaSky.set(payload));
	}

	public static void handle(CubeNetworking.SeamPayload payload, IPayloadContext context) {
		if (payload.extended() != (CelestialWorlds.EXTENSION != null)) {
			context.disconnect(net.minecraft.network.chat.Component.literal(
				payload.extended() ? "Install Cubism Extended to join this world."
					: "This world uses the Cubism base without Cubism Extended."));
			return;
		}
		SeamLayout overworld = new SeamLayout(payload.diameterChunks(), payload.edgeRounding(), payload.deepslateDepth(), payload.coreDepth(),
			dev.cubism.cube.PlanetCatalog.validate(payload.planets()));
		Map<ResourceKey<Level>, SeamLayout> companions = new HashMap<>();
		for (CelestialWorlds.Definition definition : CelestialWorlds.COMPANIONS) {
			if (overworld.grids().stream().anyMatch(grid -> grid.gridId().equals(definition.id()))) {
				companions.put(definition.dimension(), SeamLayout.companion(definition, overworld));
			}
		}
		SeamLayout.setClient(overworld, payload.cubeNether() ? SeamLayout.nether(overworld) : null, companions);
		ClientLevel level = Minecraft.getInstance().level;
		if (level != null) {
			overworld.bindSolarLevel(level);
		}
		SeamClient.layout = level == null ? null
			: SeamLayout.at(level, (SeamClient.viewCenterX << 4) + 8, (SeamClient.viewCenterZ << 4) + 8);
	}

	public static void handle(CubeNetworking.BodyTransferPayload payload, IPayloadContext context) {
		((SpaceHandoffReceiver) context.listener()).cubism$receiveBodyTransfer(payload);
	}

	public static void handle(CubeNetworking.MoonClockPayload payload, IPayloadContext context) {
		SeamLayout root = SeamLayout.clientOverworld();
		if (root != null) root.setMoonClock(payload.clock());
	}

	public static void handle(CubeNetworking.HollowMassPayload payload, IPayloadContext context) {
		HollowGravity.loadClient(payload.grid(), payload.data(), payload.first(), payload.last());
	}

	public static void handle(CubeNetworking.PlanetPatchPayload payload, IPayloadContext context) {
		dev.cubism.client.render.PlanetView.patch(payload.grid(), payload.samples());
	}

	public static void handle(CubeNetworking.PlanetPayload payload, IPayloadContext context) {
		dev.cubism.client.render.PlanetView.load(payload.dimension(), payload.data());
	}

	public static void handle(CubeNetworking.MovingBlockPayload payload, IPayloadContext context) {
		ClientLevel level = Minecraft.getInstance().level;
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
	}

}
