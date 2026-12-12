package dev.cubism.client.render;

import dev.cubism.client.SeamClient;
import dev.cubism.cube.SeamLayout;
import dev.cubism.time.CubeTime;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.CardinalLighting;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Shades block faces near an edge by their direction to a rounded surface over the edge, not to the face. Vanilla shades
 * each face by its direction in its own face frame, so near the diagonal a top face of one face sits in the same plane as
 * a side face of the next, and the two get different shades. Here the frame of the shade turns over the edge, and the
 * two side shades meet at their mean on the diagonal, where the two faces then agree. On the flat part of a face the
 * shade is the one of vanilla.
 *
 * <p>Vanilla and the Indigo renderer of Fabric both read the shade of a face from the {@link CardinalLighting} of the
 * level, so a block gets its own table.
 */
public final class CubeShade {
	// Face lighting is static in storage coordinates. A small worker-local cache survives nearby mesh rebuilds.
	private static final int CACHE_SIZE = 2048;
	private static final ThreadLocal<ShadeCache> CACHE = ThreadLocal.withInitial(ShadeCache::new);

	private static final class ShadeCache {
		private SeamLayout layout;
		private CardinalLighting lighting;
		private final long[] positions = new long[CACHE_SIZE];
		private final CardinalLighting[] shades = new CardinalLighting[CACHE_SIZE];
	}

	private CubeShade() {}

	/** The shade table for the faces of the block at a position. */
	public static CardinalLighting at(CardinalLighting lighting, BlockPos pos) {
		SeamLayout layout = SeamClient.layout;
		if (layout == null || !layout.inRegion(pos.getX(), pos.getZ())) {
			return lighting;
		}
		int face = layout.faceIndexAt(pos.getX());
		int radius = layout.edgeRounding();
		int x = pos.getX() - layout.offsetX(face);
		int dy = pos.getY() - layout.centerY;
		if (dy > 0 && dy - Math.max(Math.abs(x), Math.abs(pos.getZ())) >= radius) {
			return lighting;
		}

		ShadeCache cache = CACHE.get();
		if (cache.layout != layout || !lighting.equals(cache.lighting)) {
			cache.layout = layout;
			cache.lighting = lighting;
			java.util.Arrays.fill(cache.shades, null);
		}
		long key = pos.asLong();
		int slot = (int) it.unimi.dsi.fastutil.HashCommon.mix(key) & (CACHE_SIZE - 1);
		CardinalLighting cached = cache.shades[slot];
		if (cached != null && cache.positions[slot] == key) {
			return cached;
		}
		Vec3 gravity = layout.gravity.airGravity(pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, radius);
		CardinalLighting shaded = gravity == null ? lighting : shadeTable(lighting, gravity);
		cache.positions[slot] = key;
		cache.shades[slot] = shaded;
		return shaded;
	}

	private static CardinalLighting shadeTable(CardinalLighting lighting, Vec3 gravity) {
		Vector3f up = new Vector3f((float) -gravity.x, (float) -gravity.y, (float) -gravity.z);
		// Turns a normal into a frame whose up is the surface, the shortest way from the face frame.
		Quaternionf toSurface = new Quaternionf().rotationTo(0.0F, 1.0F, 0.0F, up.x, up.y, up.z).conjugate();
		// The tilt is 45 degrees on the diagonal of an edge and more toward a corner.
		float tilt = Mth.clamp((float) Math.acos(Mth.clamp(up.y, -1.0F, 1.0F)) / Mth.HALF_PI * 2.0F, 0.0F, 1.0F);
		float side = (lighting.east() + lighting.north()) / 2.0F;
		float sideX = Mth.lerp(tilt, lighting.east(), side);
		float sideZ = Mth.lerp(tilt, lighting.north(), side);
		float down = shade(lighting, toSurface, Direction.DOWN, sideX, sideZ);
		float upShade = shade(lighting, toSurface, Direction.UP, sideX, sideZ);
		float north = shade(lighting, toSurface, Direction.NORTH, sideX, sideZ);
		float south = shade(lighting, toSurface, Direction.SOUTH, sideX, sideZ);
		float west = shade(lighting, toSurface, Direction.WEST, sideX, sideZ);
		float east = shade(lighting, toSurface, Direction.EAST, sideX, sideZ);
		// Over the diagonal the ground is a staircase whose faces all lean 45 degrees from the surface, which made it
		// darker than flat ground (0.85 for 1.0). The face that leans least takes the shade of up, as flat ground does.
		float scale = lighting.up() / Math.max(Math.max(Math.max(down, upShade), Math.max(north, south)), Math.max(west, east));
		return new CardinalLighting(down * scale, upShade * scale, north * scale, south * scale, west * scale, east * scale);
	}

	private static float shade(CardinalLighting lighting, Quaternionf toSurface, Direction direction, float sideX, float sideZ) {
		Vector3f normal = toSurface.transform(new Vector3f(direction.getStepX(), direction.getStepY(), direction.getStepZ()));
		float above = Math.max(normal.y, 0.0F);
		float below = Math.max(-normal.y, 0.0F);
		return above * above * lighting.up() + below * below * lighting.down() + normal.x * normal.x * sideX + normal.z * normal.z * sideZ;
	}
}
