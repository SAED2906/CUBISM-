package dev.cubism.cube;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/** Server-side handoff between the shared space frame and a body's own chunk storage dimension. */
public final class CelestialTravel {
	// Both boundaries are outside the build height and the cube-to-radial transition. Their gap prevents bouncing
	// between dimensions when the player turns around, or when the destination ticks later in the same server tick.
	private static final double ARRIVAL_HEIGHT = 240.0;
	private static final double DEPARTURE_HEIGHT = 272.0;

	private CelestialTravel() {}

	public static void tick(ServerLevel level) {
		SeamLayout current = SeamLayout.of(level);
		ServerLevel homeLevel = level.getServer().overworld();
		SeamLayout home = SeamLayout.of(homeLevel);
		if (home == null || current == null || !current.hasSpace() || level.players().isEmpty()) {
			return;
		}
		for (CelestialWorlds.Definition definition : CelestialWorlds.COMPANIONS) {
			ServerLevel companionLevel = level.getServer().getLevel(definition.dimension());
			if (companionLevel == null || SeamLayout.of(companionLevel) == null) {
				continue;
			}
			CelestialBody body = definition.body(home);
			if (level.dimension() == Level.OVERWORLD) {
				transfer(level, current, companionLevel, body.center(), body.radius() + ARRIVAL_HEIGHT, true);
			} else if (level == companionLevel) {
				transfer(level, current, homeLevel, body.center(), body.radius() + DEPARTURE_HEIGHT, false);
			}
		}
	}

	private static void transfer(ServerLevel source, SeamLayout sourceLayout, ServerLevel destination,
		Vec3 bodyCenter, double boundary, boolean arriving) {
		SeamLayout destinationLayout = SeamLayout.of(destination);
		if (destinationLayout == null) {
			return;
		}
		for (ServerPlayer player : List.copyOf(source.players())) {
			if (player.level() != source || player.isPassenger() || player.isSleeping() || !player.isAlive()
				|| !player.canTeleport(source, destination)
				|| sourceLayout.regionAt(player.getBlockX(), player.getBlockZ()) != SeamLayout.SPACE) {
				continue;
			}
			Vec3 position = sourceLayout.cubeOffset(SeamLayout.SPACE, player.getX(), player.getY(), player.getZ());
			Vec3 local = arriving ? position.subtract(bodyCenter) : position;
			double radius = Math.max(Math.abs(local.x), Math.max(Math.abs(local.y), Math.abs(local.z)));
			if (arriving ? radius > boundary : radius < boundary) {
				continue;
			}

			// Both space storage frames use the same axes. Only their origins differ, so look and motion carry over.
			Vec3 offset = arriving ? local : position.add(bodyCenter);
			Vec3 target = new Vec3(offset.x + destinationLayout.offsetX(SeamLayout.SPACE) + 0.5,
				offset.y + destinationLayout.centerY + 0.5, offset.z + 0.5);
			player.teleport(new TeleportTransition(destination, target, player.getDeltaMovement(),
				player.getYRot(), player.getXRot(), TeleportTransition.PLACE_PORTAL_TICKET));
		}
	}
}
