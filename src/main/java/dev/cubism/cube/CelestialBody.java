package dev.cubism.cube;

import net.minecraft.world.phys.Vec3;

/**
 * A body in the shared space frame, measured from the home cube's center in blocks.
 * Gravity is expressed as a multiple of the entity's normal Minecraft gravity.
 */
public record CelestialBody(
	String id, Vec3 center, int radius, double gravity,
	double referenceDistance, double fadeStart, double fadeEnd
) {
	/** The default surface pull, normalized to a 192-block Earth. */
	public static double gravityForRadius(int radius) {
		return Math.clamp(radius / 192.0, 0.25, 2.0);
	}

	CelestialBody at(Vec3 position) {
		return new CelestialBody(this.id, position, this.radius, this.gravity,
			this.referenceDistance, this.fadeStart, this.fadeEnd);
	}

	/** An inverse-square field with a bounded core and a smooth finite range. */
	public Vec3 radialPull(Vec3 position) {
		double x = this.center.x - position.x;
		double y = this.center.y - position.y;
		double z = this.center.z - position.z;
		return this.radialPullOffset(x, y, z, x * x + y * y + z * z);
	}

	Vec3 radialPullOffset(double x, double y, double z, double distanceSquared) {
		if (this.gravity == 0.0 || distanceSquared == 0.0 || distanceSquared >= this.fadeEnd * this.fadeEnd) {
			return Vec3.ZERO;
		}
		double distance = Math.sqrt(distanceSquared);
		double ratio = distance / this.referenceDistance;
		// Inside the reference sphere the pull drops linearly to zero, so the center has no singularity.
		double strength = ratio < 1.0 ? ratio : 1.0 / (ratio * ratio);
		double fade = smoothstep((distance - this.fadeStart) / (this.fadeEnd - this.fadeStart));
		double scale = this.gravity * strength * (1.0 - fade) / distance;
		return new Vec3(x * scale, y * scale, z * scale);
	}

	static double smoothstep(double value) {
		double t = Math.clamp(value, 0.0, 1.0);
		return t * t * (3.0 - 2.0 * t);
	}
}
