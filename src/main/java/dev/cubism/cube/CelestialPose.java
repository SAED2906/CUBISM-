package dev.cubism.cube;

import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;

/** The rigid transform of a body's fixed block grid into shared space. Time is measured in game ticks. */
public final class CelestialPose {
	public static final CelestialPose IDENTITY = new CelestialPose(Vec3.ZERO, Vec3.ZERO, new Vec3(0, 1, 0), 0.0, 0.0);

	private final Vec3 center;
	private final Vec3 velocity;
	private final Vec3 axis;
	private final double sin;
	private final double cos;
	private final double rate;

	private CelestialPose(Vec3 center, Vec3 velocity, Vec3 axis, double angle, double rate) {
		this.center = center;
		this.velocity = velocity;
		this.axis = axis;
		this.sin = Math.sin(angle);
		this.cos = Math.cos(angle);
		this.rate = rate;
	}

	static CelestialPose lockedOrbit(Vec3 initial, int period, double ticks, double speed) {
		if (period <= 0) {
			return new CelestialPose(initial, Vec3.ZERO, new Vec3(0, 1, 0), 0.0, 0.0);
		}
		Vec3 radial = initial.normalize();
		Vec3 pole = Math.abs(radial.y) < 0.99 ? new Vec3(0, 1, 0) : new Vec3(1, 0, 0);
		Vec3 axis = pole.subtract(radial.scale(pole.dot(radial))).normalize();
		double rate = 2.0 * Math.PI / period;
		double angle = (ticks % period) * rate;
		rate *= speed;
		Vec3 center = rotate(initial, axis, Math.sin(angle), Math.cos(angle));
		return new CelestialPose(center, axis.cross(center).scale(rate), axis, angle, rate);
	}

	static CelestialPose orbit(PlanetDefinition.Orbit orbit, double radius, double ticks) {
		double inclination = Math.toRadians(orbit.inclination());
		Vec3 axis = new Vec3(0.0, Math.cos(inclination), Math.sin(inclination));
		double rate = 2.0 * Math.PI / orbit.period();
		double angle = Math.toRadians(orbit.phase()) + (ticks % orbit.period()) * rate;
		double e = orbit.eccentricity();
		double anomaly = angle;
		for (int i = 0; i < 8 && e != 0; i++) {
			anomaly -= (anomaly - e * Math.sin(anomaly) - angle) / (1 - e * Math.cos(anomaly));
		}
		double sinAnomaly = Math.sin(anomaly), cosAnomaly = Math.cos(anomaly);
		double minor = Math.sqrt(1 - e * e);
		Vec3 along = new Vec3(1, 0, 0);
		Vec3 across = axis.cross(along);
		Vec3 center = along.scale(radius * (cosAnomaly - e)).add(across.scale(radius * minor * sinAnomaly));
		double anomalyRate = rate / (1 - e * cosAnomaly);
		Vec3 velocity = along.scale(-radius * sinAnomaly * anomalyRate).add(across.scale(radius * minor * cosAnomaly * anomalyRate));
		int rotation = orbit.rotationPeriod();
		double spin = rotation == 0 ? rate : 2.0 * Math.PI / rotation;
		double facing = rotation == 0 ? angle : (ticks % rotation) * spin;
		return new CelestialPose(center, velocity, axis, facing, spin);
	}

	public static CelestialPose orbitingEarth(double radius, double orbitalTicks, double solarTicks, double solarRate, int year) {
		Vec3 axis = new Vec3(1, 1, 1).normalize();
		Vec3 noon = new Vec3(-1, 2, -1).normalize();
		double rate = 2.0 * Math.PI / year;
		double angle = (orbitalTicks % year) * rate;
		Vec3 center = rotate(noon.scale(-radius), axis, Math.sin(angle), Math.cos(angle));
		double day = ((solarTicks - 6000.0) % 24_000.0) * (2.0 * Math.PI / 24_000.0);
		return new CelestialPose(center, axis.cross(center).scale(rate), axis, angle - day,
			rate - solarRate * (2.0 * Math.PI / 24_000.0));
	}

	/** Adds the parent orbit's translation and linear velocity, leaving these axes independent of the parent's spin. */
	CelestialPose around(CelestialPose parent) {
		return new CelestialPose(this.center.add(parent.center), this.velocity.add(parent.velocity), this.axis,
			Math.atan2(this.sin, this.cos), this.rate);
	}

	public Vec3 center() {
		return this.center;
	}

	public Vec3 toSpaceDirection(Vec3 direction) {
		return rotate(direction, this.axis, this.sin, this.cos);
	}

	public Vec3 toLocalDirection(Vec3 direction) {
		return rotate(direction, this.axis, -this.sin, this.cos);
	}

	/** Rotates vectors from the other body's axes to this body's local axes. */
	public Matrix4f localFrom(CelestialPose other) {
		Vec3 x = this.toLocalDirection(other.toSpaceDirection(new Vec3(1, 0, 0)));
		Vec3 y = this.toLocalDirection(other.toSpaceDirection(new Vec3(0, 1, 0)));
		Vec3 z = this.toLocalDirection(other.toSpaceDirection(new Vec3(0, 0, 1)));
		return new Matrix4f((float) x.x, (float) x.y, (float) x.z, 0, (float) y.x, (float) y.y, (float) y.z, 0,
			(float) z.x, (float) z.y, (float) z.z, 0, 0, 0, 0, 1);
	}

	public Vec3 toSpace(Vec3 position) {
		return this.center.add(this.toSpaceDirection(position));
	}

	public Vec3 toLocal(Vec3 position) {
		return this.toLocalDirection(position.subtract(this.center));
	}

	public Vec3 toSpaceVelocity(Vec3 position, Vec3 localVelocity) {
		return this.toSpaceDirection(localVelocity).add(this.frameVelocity(position));
	}

	public Vec3 toLocalVelocity(Vec3 position, Vec3 spaceVelocity) {
		return this.toLocalDirection(spaceVelocity.subtract(this.frameVelocity(position)));
	}

	private Vec3 frameVelocity(Vec3 localPosition) {
		return this.velocity.add(this.axis.cross(this.toSpaceDirection(localPosition)).scale(this.rate));
	}

	private static Vec3 rotate(Vec3 v, Vec3 axis, double sin, double cos) {
		if (sin == 0.0 && cos == 1.0) {
			return v;
		}
		return v.scale(cos).add(axis.cross(v).scale(sin)).add(axis.scale(axis.dot(v) * (1.0 - cos)));
	}
}
