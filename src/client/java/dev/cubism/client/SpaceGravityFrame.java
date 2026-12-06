package dev.cubism.client;

import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Turns the player's up against the net field without snapping when the field changes direction. */
final class SpaceGravityFrame {
	private static final double MIN_PULL = 0.003;
	private static final double FULL_PULL = 0.12;
	static final float MAX_RADIANS_PER_TICK = (float) Math.toRadians(3.5);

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

	/** Returns whether the target is within the rate limit for this tick. */
	static boolean approach(Quaternionf frame, Quaternionf target) {
		float angle = angleBetween(frame, target);
		if (angle <= MAX_RADIANS_PER_TICK) {
			frame.set(target);
			return true;
		}
		frame.slerp(target, MAX_RADIANS_PER_TICK / angle).normalize();
		return false;
	}

	static boolean sameRotation(Quaternionf frame, Quaternionf target) {
		return angleBetween(frame, target) <= 0.001F;
	}

	private static float angleBetween(Quaternionf frame, Quaternionf target) {
		return 2.0F * (float) Math.acos(Math.min(1.0F, Math.abs(frame.dot(target))));
	}

	/** Projected gravity may pass through the look direction and reappear on the other side of the screen. */
	static void alignScreenUp(Vector3f screenUp, Vector3f look, Vector3f up) {
		float angle = screenAngle(screenUp, look, up);
		if (angle == 0.0F) {
			return;
		}
		float poleWeight = Math.clamp((0.985F - Math.abs(up.dot(look))) / 0.055F, 0.0F, 1.0F);
		float step = Math.clamp(angle, -MAX_RADIANS_PER_TICK, MAX_RADIANS_PER_TICK) * poleWeight;
		new Quaternionf().rotationAxis(step, look).transform(screenUp);
		screenUp.fma(-screenUp.dot(look), look).normalize();
	}

	static boolean screenSettled(Vector3f screenUp, Vector3f look, Vector3f up) {
		return Math.abs(screenAngle(screenUp, look, up)) < 0.001F;
	}

	private static float screenAngle(Vector3f screenUp, Vector3f look, Vector3f up) {
		if (Math.abs(up.dot(look)) >= 0.985F) {
			return 0.0F;
		}
		var desired = new Vector3f(up).fma(-up.dot(look), look).normalize();
		return (float) Math.atan2(new Vector3f(screenUp).cross(desired).dot(look), screenUp.dot(desired));
	}

	/** Compare the current and candidate chart up directions in the old chart. */
	static boolean prefersFace(Quaternionf frame, int[] motion) {
		Vector3f up = frame.transform(new Vector3f(0.0F, 1.0F, 0.0F));
		return motion[3] * up.x + motion[4] * up.y + motion[5] * up.z > up.y + 0.08F;
	}

}
