package dev.cubism.client;

import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Turns the player's up against the net field without snapping when the field changes direction. */
final class SpaceGravityFrame {
	private static final double MIN_PULL = 0.003;
	private static final double FULL_PULL = 0.12;
	private static final float MAX_RADIANS_PER_TICK = (float) Math.toRadians(5.0);

	private SpaceGravityFrame() {}

	static float authority(Vec3 pull) {
		double weight = Math.clamp((pull.length() - MIN_PULL) / (FULL_PULL - MIN_PULL), 0.0, 1.0);
		return (float) (weight * weight * (3.0 - 2.0 * weight));
	}

	static void align(Quaternionf frame, Vec3 pull, float authority) {
		if (authority <= 0.0F) {
			return;
		}
		Vector3f up = frame.transform(new Vector3f(0.0F, 1.0F, 0.0F));
		Vector3f target = new Vector3f((float) -pull.x, (float) -pull.y, (float) -pull.z).normalize();
		float angle = (float) Math.acos(Math.clamp(up.dot(target), -1.0F, 1.0F));
		if (angle < 1.0E-4F) {
			return;
		}
		Vector3f axis = up.cross(target, new Vector3f());
		if (axis.lengthSquared() < 1.0E-8F) {
			frame.transform(axis.set(1.0F, 0.0F, 0.0F));
		} else {
			axis.normalize();
		}
		float step = Math.min(angle, Math.min(MAX_RADIANS_PER_TICK, angle * 0.2F) * authority);
		frame.premul(new Quaternionf().rotationAxis(step, axis)).normalize();
	}
}
