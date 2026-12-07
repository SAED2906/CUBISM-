package dev.cubism.client.debug;

import dev.cubism.client.SeamClient;
import dev.cubism.client.render.CubeSky;
import dev.cubism.cube.CelestialBody;
import dev.cubism.cube.CubeGravity;
import dev.cubism.cube.SeamLayout;
import dev.cubism.gravity.GravityLock;
import dev.cubism.seam.SeamCrossing;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.commands.Commands;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.common.NeoForge;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class GravityHud {
	private static final int WHITE = 0xFFF4F7FC;
	private static final int DIM = 0xFFBEC9DA;
	private static final int HOME = 0xFF72BCFF;
	private static final int TRANSITION = 0xFFFFCE73;
	private static final int COMPANION = 0xFFD1AAFF;

	private static boolean visible;
	private static List<Line> lines = List.of();

	private GravityHud() {}

	public static void register(IEventBus bus) {
		bus.addListener((RegisterGuiLayersEvent event) -> event.registerBelow(VanillaGuiLayers.CHAT,
			ResourceLocation.fromNamespaceAndPath("cubism", "gravity_debug"), GravityHud::extract));
		NeoForge.EVENT_BUS.addListener((RegisterClientCommandsEvent event) -> event.getDispatcher().register(
			Commands.literal("cubegravity").executes(context -> {
				visible = !visible;
				return 1;
			}).then(Commands.literal("atmosphere").executes(context -> {
				CubeSky.setAtmosphereVisible(!CubeSky.atmosphereVisible());
				context.getSource().sendSuccess(() -> Component.literal(CubeSky.atmosphereVisible()
					? "Cubism atmosphere enabled" : "Vanilla sky rendering enabled"), false);
				return 1;
			})).then(Commands.literal("meshes").executes(context -> {
				CubeSky.setPlanetMeshesVisible(!CubeSky.planetMeshesVisible());
				context.getSource().sendSuccess(() -> Component.literal(CubeSky.planetMeshesVisible()
					? "Coarse sky meshes enabled" : "Coarse sky meshes hidden"), false);
				return 1;
			}))));
	}

	public static void tick(Minecraft client) {
		if (!visible || client.player == null) {
			lines = List.of();
			return;
		}
		LocalPlayer player = client.player;
		SeamLayout layout = SeamLayout.of(player);
		if (layout == null || !layout.hasSpace()) {
			lines = List.of(new Line("Cubism gravity", WHITE), new Line("Enter a Cubism overworld", DIM));
			return;
		}

		int region = layout.regionAt(player.getBlockX(), player.getBlockZ());
		if (region < 0) {
			lines = List.of(new Line("Cubism gravity", WHITE), new Line("Outside the Cubism regions", DIM));
			return;
		}

		Vec3 center = player.getBoundingBox().getCenter();
		Vec3 position = layout.cubeOffset(region, center.x, center.y, center.z);
		CubeGravity gravity = layout.gravity;
		double level = Math.max(Math.abs(position.x), Math.max(Math.abs(position.y), Math.abs(position.z)));
		double blend = gravity.radialBlend(position);
		int fields = 0;
		List<Line> bodyLines = new ArrayList<>();
		for (CubeGravity.Contribution source : gravity.contributions(position, player.level().getGameTime())) {
			CelestialBody body = source.body();
			double distance = source.distance();
			boolean home = body.id().equals(gravity.solarSystem().home().id());
			if (source.pull().lengthSqr() > 0.0) {
				fields++;
			}
			bodyLines.add(new Line(String.format(Locale.ROOT, "%s   %5.3f g   %,.0f blocks   %s",
				body.id(), source.pull().length(), distance, home && blend < 1.0 ? "local" : radialStage(body, distance)),
				home ? HOME : COMPANION));
			bodyLines.add(new Line(String.format(Locale.ROOT, "  Radial fade   %,.0f to %,.0f blocks",
				body.fadeStart(), body.fadeEnd()), DIM));
		}

		String stage;
		int stageColor;
		if (blend <= 0.0) {
			stage = "Cube gravity";
			stageColor = HOME;
		} else if (blend < 1.0) {
			stage = "Cube to radial   " + Math.round(100.0 * blend) + "% blended";
			stageColor = TRANSITION;
		} else if (fields == 0) {
			stage = "Free space   beyond gravity range";
			stageColor = DIM;
		} else {
			stage = fields > 1 ? "Radial gravity   overlapping fields" : "Radial gravity   one field";
			stageColor = COMPANION;
		}

		List<Line> panel = new ArrayList<>(10);
		panel.add(new Line("Cubism gravity   /cubegravity", WHITE));
		panel.add(new Line(stage, stageColor));
		panel.add(new Line(String.format(Locale.ROOT, "Cube level   %,.0f   blend %,.0f to %,.0f",
			level, gravity.radialTransitionStart(), gravity.radialTransitionEnd()), DIM));
		panel.addAll(bodyLines);
		Vec3 net = SeamCrossing.spacePull(layout, player);
		if (net != null) {
			panel.add(new Line(String.format(Locale.ROOT, "Net field in local axes   %5.3f g   (%+.3f, %+.3f, %+.3f)",
				net.length(), net.x, net.y, net.z), WHITE));
		}
		boolean flying = player.getAbilities().flying;
		boolean locked = GravityLock.locked(player);
		if (flying || locked) {
			panel.add(new Line(flying ? "Creative or spectator flight" : "Steadfast overrides the field", TRANSITION));
		}
		panel.add(new Line(String.format(Locale.ROOT, "%d FPS   Voxy %s   meshes %s   air %s", client.getFps(),
			SeamClient.VOXY ? "loaded" : "absent", CubeSky.planetMeshesVisible() ? "on" : "off",
			CubeSky.atmosphereVisible() ? "on" : "off"), DIM));
		lines = List.copyOf(panel);
	}

	private static String radialStage(CelestialBody body, double distance) {
		if (distance >= body.fadeEnd()) {
			return "out of range";
		}
		return distance >= body.fadeStart() ? "fading" : "radial";
	}

	private static void extract(GuiGraphics graphics, DeltaTracker tickCounter) {
		if (!visible || lines.isEmpty()) {
			return;
		}
		var font = Minecraft.getInstance().font;
		int width = 0;
		for (Line line : lines) {
			width = Math.max(width, font.width(line.text()));
		}
		graphics.fill(6, 6, width + 18, 18 + lines.size() * 11, 0xDA101822);
		int y = 12;
		for (Line line : lines) {
			graphics.drawString(font, line.text(), 12, y, line.color());
			y += 11;
		}
	}

	private record Line(String text, int color) {}
}
