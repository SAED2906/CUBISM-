package dev.cubism.cube;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/** The fixed luminous cube at the origin of the heliocentric frame. */
public final class SolarPrimary {
	public static final double RADIUS = 384.0;
	public static final int EARTH_YEAR = 2_400_000;
	static final double HEAT_RANGE = 2048.0;
	static final double IGNITION_DISTANCE = 96.0;

	private SolarPrimary() {}

	public static double orbitRadius(SeamLayout earth) {
		return 8192.0 + 2.0 * earth.stratosphereTop();
	}

	public static Vec3 directionFrom(CelestialPose pose) {
		return pose.center().reverse().normalize();
	}

	/** Exact distance to the solar cube, including near its corners. */
	public static double surfaceDistance(Vec3 space) {
		double x = Math.max(0.0, Math.abs(space.x) - RADIUS);
		double y = Math.max(0.0, Math.abs(space.y) - RADIUS);
		double z = Math.max(0.0, Math.abs(space.z) - RADIUS);
		return Math.sqrt(x * x + y * y + z * z);
	}

	public static float exposure(Vec3 space) {
		double near = Math.clamp(1.0 - surfaceDistance(space) / HEAT_RANGE, 0.0, 1.0);
		return (float) (near * near);
	}

	public static void tick(ServerLevel level) {
		if (level != level.getServer().overworld()) {
			return;
		}
		SeamLayout root = SeamLayout.of(level);
		if (root == null) {
			return;
		}
		for (var player : level.players()) {
			if (!player.isAlive() || player.isSpectator()) {
				continue;
			}
			SeamLayout grid = root.gridAt(player.getBlockX(), player.getBlockZ());
			int region = grid.regionAt(player.getBlockX(), player.getBlockZ());
			if (region == SeamLayout.SPACE && surfaceDistance(grid.pose(level.getGameTime())
				.toSpace(grid.cubeOffset(region, player.getX(), player.getY(), player.getZ()))) <= IGNITION_DISTANCE) {
				player.igniteForSeconds(4.0F);
			}
		}
	}
}
