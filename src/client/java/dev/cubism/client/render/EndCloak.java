package dev.cubism.client.render;

import dev.cubism.cube.SeamLayout;
import dev.cubism.end.EndPlanet;
import net.minecraft.core.BlockPos;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;

/** The distant End's sky mesh fades out before orbit handoff to another planet. */
public final class EndCloak {
	public static final double TERRAIN_LIMIT = 200;
	public static final double FADE_START = 225;
	public static final double FADE_END = 330;

	private EndCloak() {}

	public static float visibility(double distance) {
		double fraction = Math.clamp((distance - FADE_START) / (FADE_END - FADE_START), 0, 1);
		return (float) (1 - fraction * fraction * (3 - 2 * fraction));
	}

	public static boolean useSkyMesh(Vec3 camera) {
		var level = Minecraft.getInstance().level;
		if (level == null || camera == null) {
			return false;
		}
		BlockPos pos = BlockPos.containing(camera);
		var layout = SeamLayout.at(level, pos);
		if (layout == null || !layout.gridId().equals(EndPlanet.ID)) {
			return false;
		}
		int face = layout.regionAt(pos.getX(), pos.getZ());
		return face >= 0 && layout.cubeOffset(face, camera.x, camera.y, camera.z).lengthSqr() >= TERRAIN_LIMIT * TERRAIN_LIMIT;
	}
}
