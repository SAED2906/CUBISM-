package dev.cubism.end;

import dev.cubism.cube.SeamLayout;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

public final class EndDragonOrientation {
	private EndDragonOrientation() {}

	public static @Nullable SeamLayout planet(EnderDragon dragon) {
		SeamLayout layout = SeamLayout.of(dragon);
		return layout != null && layout.gridId().equals(EndPlanet.ID) ? layout : null;
	}

	/** The vanilla attitude, plus the roll which points the dragon's belly toward the planet. */
	public static float roll(SeamLayout layout, Vec3 position, Quaternionf attitude) {
		Vec3 outward = layout.cubeOffset(0, position.x, position.y, position.z);
		if (outward.y > 0 && outward.horizontalDistanceSqr() < 16 * 16) {
			// The fountain perch and the flight immediately above it keep the vanilla north-facing frame.
			outward = new Vec3(0, 1, 0).lerp(outward.normalize(),
				Math.clamp((outward.horizontalDistance() - 6) / 10, 0, 1));
		}
		Vector3f localUp = attitude.transformInverse(new Vector3f((float) outward.x, (float) outward.y, (float) outward.z));
		return (float) Math.atan2(-localUp.x, localUp.y);
	}

	public static Quaternionf attitude(float yaw, float pitch) {
		return new Quaternionf().rotateY((float) Math.toRadians(-yaw)).rotateX((float) Math.toRadians(pitch));
	}
}
