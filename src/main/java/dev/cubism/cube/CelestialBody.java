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
	CelestialBody relativeTo(Vec3 origin) {
		return new CelestialBody(this.id, this.center.subtract(origin), this.radius, this.gravity,
			this.referenceDistance, this.fadeStart, this.fadeEnd);
	}

	/** An inverse-square field with a bounded core and a smooth finite range. */
	public Vec3 radialPull(Vec3 position) {
		Vec3 offset = this.center.subtract(position);
		double distanceSquared = offset.lengthSqr();
		if (distanceSquared == 0.0 || distanceSquared >= this.fadeEnd * this.fadeEnd) {
			return Vec3.ZERO;
		}
		double distance = Math.sqrt(distanceSquared);
		double ratio = distance / this.referenceDistance;
		// Inside the reference sphere the pull drops linearly to zero, so the center has no singularity.
		double strength = ratio < 1.0 ? ratio : 1.0 / (ratio * ratio);
		double fade = smoothstep((distance - this.fadeStart) / (this.fadeEnd - this.fadeStart));
		return offset.scale(this.gravity * strength * (1.0 - fade) / distance);
	}

	static double smoothstep(double value) {
		double t = Math.clamp(value, 0.0, 1.0);
		return t * t * (3.0 - 2.0 * t);
	}
}
