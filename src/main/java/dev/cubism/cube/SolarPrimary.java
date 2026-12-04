package dev.cubism.cube;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/** The fixed luminous cube at the origin of the heliocentric frame. */
public record SolarPrimary(int radius, double heatRange, double ignitionDistance, double gravity) {
	public Vec3 directionFrom(CelestialPose pose) {
		return pose.center().reverse().normalize();
	}

	CelestialBody body(Vec3 center, double orbitRadius) {
		return new CelestialBody("sun", center, this.radius, this.gravity, this.radius, orbitRadius, 2.0 * orbitRadius);
	}

	/** Exact distance to the solar cube, including near its corners. */
	public double surfaceDistance(Vec3 space) {
		double x = Math.max(0.0, Math.abs(space.x) - this.radius);
		double y = Math.max(0.0, Math.abs(space.y) - this.radius);
		double z = Math.max(0.0, Math.abs(space.z) - this.radius);
		return Math.sqrt(x * x + y * y + z * z);
	}

	public float exposure(Vec3 space) {
		double near = Math.clamp(1.0 - surfaceDistance(space) / this.heatRange, 0.0, 1.0);
		return (float) (near * near);
	}

	public void heatPlayers(ServerLevel level) {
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
				.toSpace(grid.cubeOffset(region, player.getX(), player.getY(), player.getZ()))) <= this.ignitionDistance) {
				player.igniteForSeconds(4.0F);
			}
		}
	}
}
