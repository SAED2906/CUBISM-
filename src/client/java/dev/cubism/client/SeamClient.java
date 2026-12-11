package dev.cubism.client;

import dev.cubism.seam.SeamInteraction;
import dev.cubism.cube.SeamLayout;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;

public final class SeamClient {
	/** True when Sodium draws the terrain. Sodium replaces the vanilla section renderer that the seam renderer hooks. */
	public static final boolean SODIUM = net.neoforged.fml.ModList.get().isLoaded("sodium");
	public static final boolean IRIS = net.neoforged.fml.ModList.get().isLoaded("iris");
	public static final boolean VOXY = net.neoforged.fml.ModList.get().isLoaded("voxy");
	public static final boolean ENTITY_CULLING = net.neoforged.fml.ModList.get().isLoaded("entityculling");
	/** The seam layout of the level the client plays in, or null when the level has no seams. */
	public static volatile @Nullable SeamLayout layout;
	/**
	 * The turn from the frame of the face region of the camera to the up that the camera shows: the air frame in
	 * flight, and the turn that eases out after a crossing. Set by the camera each frame. Render thread only.
	 */
	public static final Quaternionf lightFrame = new Quaternionf();
	/** The chunk center and view radius that the server last gave the client chunk cache. */
	public static volatile int viewCenterX;
	public static volatile int viewCenterZ;
	public static volatile int serverViewRadius;

	private SeamClient() {}

	/**
	 * The motion that moves a position in another face region to where it shows from the camera, or null when the
	 * position is in the region of the camera or in no region, or on an opposite face out of view range.
	 */
	public static int @Nullable [] motionToCamera(double x, double z) {
		SeamLayout layout = SeamClient.layout;
		if (layout == null) {
			return null;
		}
		Vec3 camera = Minecraft.getInstance().gameRenderer.getMainCamera().getPosition();
		int[] m = SeamInteraction.regionMotion(layout, x, z, camera.x, camera.z);
		return m == null || m[4] == -1 && !seesOpposite(layout, camera, Minecraft.getInstance().options.getEffectiveRenderDistance() * 16.0) ? null : m;
	}

	/**
	 * True when the opposite face of the camera region can be within {@code reach} blocks of the camera. The opposite
	 * wedge meets the camera face only at the center of the cube, so from the surface of a large cube it is far out of
	 * range, and near the core it is close. Past the wedge (a Steadfast lock) and in space every face can be in view.
	 */
	public static boolean seesOpposite(SeamLayout layout, Vec3 camera, double reach) {
		int face = SeamInteraction.regionFace(layout, camera.x, camera.z);
		if (face == SeamLayout.SPACE || layout.crossingFace(camera.x, camera.y, camera.z, 0.0) >= 0) {
			return true;
		}
		if (face < 0) {
			return false;
		}
		Vec3 c = layout.cubeOffset(face, camera.x, camera.y, camera.z);
		Vec3 down = layout.faceDown(face);
		double up = -(down.x * c.x + down.y * c.y + down.z * c.z);
		double sides = (down.x == 0.0 ? Math.abs(c.x) : 0.0) + (down.y == 0.0 ? Math.abs(c.y) : 0.0) + (down.z == 0.0 ? Math.abs(c.z) : 0.0);
		// The opposite wedge is a cone from the center. From inside the camera wedge, its nearest point is the center, or a
		// point on its edge ray toward the camera's corner when the camera is closer to that corner than to the center.
		double along = (sides - up) / Math.sqrt(3.0);
		double distanceSqr = c.lengthSqr() - (along > 0.0 ? along * along : 0.0);
		return distanceSqr <= reach * reach;
	}

	/** True when the camera is in space, where the faces are in view from further away than the chunks reach. */
	public static boolean faceFarView(SeamLayout layout, Vec3 camera) {
		return SeamInteraction.regionFace(layout, camera.x, camera.z) == SeamLayout.SPACE;
	}

	/**
	 * True when the camera is in space and the planet hides the whole face, so nothing of it needs a draw or a trace. In
	 * space every face is in the frustum of the camera, but the far side of the planet cannot be seen.
	 */
	public static boolean faceHidden(SeamLayout layout, Vec3 camera, int face) {
		if (face == SeamLayout.SPACE || SeamInteraction.regionFace(layout, camera.x, camera.z) != SeamLayout.SPACE) {
			return false;
		}
		return !layout.faceCanBeSeen(face, layout.cubeOffset(SeamLayout.SPACE, camera.x, camera.y, camera.z));
	}

	/**
	 * True when a chunk belongs in the seam store, not in the vanilla store: it is outside the square around the
	 * center, or in the face region of another face. A large view distance makes the square reach into a neighbor
	 * region, and vanilla would draw those chunks flat at their storage position.
	 */
	public static boolean isSeamChunk(int chunkX, int chunkZ, int centerX, int centerZ, int radius) {
		SeamLayout layout = SeamClient.layout;
		return layout != null && (Math.abs(chunkX - centerX) > radius || Math.abs(chunkZ - centerZ) > radius
			|| region(layout, chunkX, chunkZ) != region(layout, centerX, centerZ));
	}

	/** The region of the middle of a chunk; a column in no region counts with the face strip nearest to it. */
	private static int region(SeamLayout layout, int chunkX, int chunkZ) {
		int x = SectionPos.sectionToBlockCoord(chunkX, 8);
		int region = layout.regionAt(x, SectionPos.sectionToBlockCoord(chunkZ, 8));
		return region < 0 ? layout.faceIndexAt(x) : region;
	}

	/**
	 * A turn about the up for the lights of entities and held items, for a frame of {@code region} whose up is
	 * {@code up}. The frames of two faces share the up on a diagonal, but differ by a turn about it of 0, 90 or 180
	 * degrees, as they come from other storage axes. The lights lean to the side, so at a crossing they came from
	 * another side at once and the held item went lighter or darker. Each face turns its lights by half that difference
	 * times the tilt toward the edge over 45 degrees. The tilt on one side is 90 degrees less the tilt on the other, so
	 * the lights of the two faces agree over the whole turn, and over the flat part of a face they are the lights of vanilla.
	 */
	public static Quaternionf lightTwist(@Nullable SeamLayout layout, int region, Vector3f up) {
		if (layout == null || region < 0 || region == SeamLayout.SPACE) {
			return new Quaternionf();
		}
		float tiltX = (float) Math.atan2(up.x, up.y);
		float tiltZ = (float) Math.atan2(up.z, up.y);
		float twist = edgeTwist(layout, region, new Vector3f(Math.signum(tiltX), 0.0F, 0.0F)) * Math.abs(tiltX)
			+ edgeTwist(layout, region, new Vector3f(0.0F, 0.0F, Math.signum(tiltZ))) * Math.abs(tiltZ);
		return new Quaternionf().rotationY(-twist / Mth.HALF_PI);
	}

	/**
	 * The turn about the up between the view frames of a region and of the face across its edge {@code edge} (a storage
	 * direction), on the diagonal. Of a 180 degree turn either sign is right, so it comes from the face of the lower
	 * index and the other face takes the negative: the two sides must turn half of it each in opposite ways.
	 */
	private static float edgeTwist(SeamLayout layout, int region, Vector3f edge) {
		if (edge.lengthSquared() == 0.0F) {
			return 0.0F;
		}
		int[] r = layout.rotation(region);
		Direction across = Direction.getNearest(
			r[0] * edge.x + r[1] * edge.y + r[2] * edge.z, r[3] * edge.x + r[4] * edge.y + r[5] * edge.z, r[6] * edge.x + r[7] * edge.y + r[8] * edge.z);
		int other = SeamLayout.indexOf(across);
		if (other < region) {
			// The edge seen from the other face points where the up of this face goes.
			Vector3f back = SeamInteraction.motionRotation(layout.motion(region, other)).transform(new Vector3f(0.0F, 1.0F, 0.0F));
			return -edgeTwist(layout, other, region, back);
		}
		return edgeTwist(layout, region, other, edge);
	}

	private static float edgeTwist(SeamLayout layout, int region, int other, Vector3f edge) {
		Quaternionf motion = SeamInteraction.motionRotation(layout.motion(region, other));
		Vector3f up = new Vector3f(edge).add(0.0F, 1.0F, 0.0F).normalize();
		Quaternionf here = new Quaternionf().rotationTo(new Vector3f(0.0F, 1.0F, 0.0F), up);
		Quaternionf there = new Quaternionf().rotationTo(new Vector3f(0.0F, 1.0F, 0.0F), motion.transform(new Vector3f(up)));
		Vector3f side = there.conjugate().mul(motion).mul(here).transform(new Vector3f(1.0F, 0.0F, 0.0F));
		return (float) Math.atan2(-side.z, side.x);
	}
}
