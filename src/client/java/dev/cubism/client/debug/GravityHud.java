package dev.cubism.client.debug;

import dev.cubism.client.SeamClient;
import dev.cubism.client.render.CubeSky;
import dev.cubism.cube.CelestialBody;
import dev.cubism.cube.CubeGravity;
import dev.cubism.cube.SeamLayout;
import dev.cubism.gravity.GravityLock;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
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

	public static void register() {
		HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT,
			Identifier.fromNamespaceAndPath("cubism", "gravity_debug"), GravityHud::extract);
		ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) -> dispatcher.register(
			ClientCommands.literal("cubegravity").executes(context -> {
				visible = !visible;
				return 1;
			}).then(ClientCommands.literal("atmosphere").executes(context -> {
				CubeSky.setAtmosphereVisible(!CubeSky.atmosphereVisible());
				context.getSource().sendFeedback(Component.literal(CubeSky.atmosphereVisible()
					? "Cubism atmosphere enabled" : "Vanilla sky rendering enabled"));
				return 1;
			})).then(ClientCommands.literal("meshes").executes(context -> {
				CubeSky.setPlanetMeshesVisible(!CubeSky.planetMeshesVisible());
				context.getSource().sendFeedback(Component.literal(CubeSky.planetMeshesVisible()
					? "Coarse sky meshes enabled" : "Coarse sky meshes hidden"));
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
		Vec3 home = gravity.homePull(position);
		Vec3 net = home;
		int fields = home.lengthSqr() > 0.0 ? 1 : 0;
		List<Line> bodyLines = new ArrayList<>();
		CelestialBody homeBody = gravity.solarSystem().home();
		bodyLines.add(new Line(String.format(Locale.ROOT, "%s   %5.3f g   %,.0f blocks   %s",
			homeBody.id(), home.length(), position.length(), blend < 1.0 ? "local" : radialStage(homeBody, position.length())), HOME));
		for (CelestialBody body : gravity.solarSystem(player.level().getGameTime()).companions()) {
			Vec3 pull = body.radialPull(position).scale(blend);
			if (pull.lengthSqr() > 0.0) {
				fields++;
			}
			net = net.add(pull);
			double distance = body.center().subtract(position).length();
			bodyLines.add(new Line(String.format(Locale.ROOT, "%s   %5.3f g   %,.0f blocks   %s",
				body.id(), pull.length(), distance, radialStage(body, distance)), COMPANION));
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
		panel.add(new Line(String.format(Locale.ROOT, "Net field   %5.3f g   (%+.3f, %+.3f, %+.3f)",
			net.length(), net.x, net.y, net.z), WHITE));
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

	private static void extract(GuiGraphicsExtractor graphics, DeltaTracker tickCounter) {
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
			graphics.text(font, line.text(), 12, y, line.color());
			y += 11;
		}
	}

	private record Line(String text, int color) {}
}
