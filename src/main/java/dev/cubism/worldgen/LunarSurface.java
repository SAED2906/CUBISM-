package dev.cubism.worldgen;

import dev.cubism.cube.SeamLayout;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Arrays;
import javax.imageio.ImageIO;
import net.minecraft.world.phys.Vec3;

/** Samples the same body-fixed lunar map for worldgen, block tint and the view from orbit. */
public final class LunarSurface {
	private static final String MAP = "/assets/cubism/textures/environment/lunar_surface.png";
	private static final int WIDTH = 256;
	private static final int HEIGHT = 128;
	private static final int[][] ROTATIONS = Arrays.stream(SeamLayout.FACES).map(SeamLayout::rotation).toArray(int[][]::new);

	// The Moon's locked orbit keeps the opposite of its initial orbital direction facing Earth.
	private static final Vec3 NEAR = new Vec3(-1.0, -0.75, -0.5).normalize();
	private static final Vec3 EAST = new Vec3(0, 1, 0).cross(NEAR).normalize();
	private static final Vec3 NORTH = NEAR.cross(EAST);

	private LunarSurface() {}

	private static final class Atlas {
		private static final int[] LIGHT = load();

		private static int[] load() {
			try (var in = LunarSurface.class.getResourceAsStream(MAP)) {
				if (in == null) {
					throw new IOException("Missing lunar surface map " + MAP);
				}
				var image = ImageIO.read(in);
				if (image == null || image.getWidth() != WIDTH || image.getHeight() != HEIGHT) {
					throw new IOException("Invalid lunar surface map dimensions");
				}
				return image.getRaster().getSamples(0, 0, WIDTH, HEIGHT, 0, (int[]) null);
			} catch (IOException error) {
				throw new UncheckedIOException(error);
			}
		}
	}

	public static int light(SeamLayout layout, int x, int z) {
		int face = layout.faceIndexAt(x);
		return light(face, x - layout.offsetX(face), z, layout.radius);
	}

	public static int light(int face, int u, int v, int radius) {
		int[] m = ROTATIONS[face];
		// Use the reference surface so that a crater's tint does not change with depth or draw distance.
		int x = m[0] * u + m[1] * radius + m[2] * v;
		int y = m[3] * u + m[4] * radius + m[5] * v;
		int z = m[6] * u + m[7] * radius + m[8] * v;
		double near = NEAR.x * x + NEAR.y * y + NEAR.z * z;
		double east = EAST.x * x + EAST.y * y + EAST.z * z;
		double north = NORTH.x * x + NORTH.y * y + NORTH.z * z;
		double longitude = Math.atan2(east, near);
		double latitude = Math.atan2(north, Math.hypot(near, east));
		int column = Math.floorMod((int) Math.floor((0.5 + longitude / (2.0 * Math.PI)) * WIDTH), WIDTH);
		int row = Math.clamp((int) ((0.5 - latitude / Math.PI) * HEIGHT), 0, HEIGHT - 1);
		return Atlas.LIGHT[row * WIDTH + column];
	}

	public static int orbitalColor(int light) {
		return rgb(Math.max(0, light - 5), light, Math.min(255, light + 12));
	}

	public static int dustTint(int light) {
		// Bright areas show the uploaded texture at full strength. Dark areas multiply it like a grass tint.
		int tint = Math.clamp(Math.round(light * (255.0F / 224.0F)), 0, 255);
		return 0xFF000000 | rgb(tint, tint, tint);
	}

	private static int rgb(int red, int green, int blue) {
		return red << 16 | green << 8 | blue;
	}
}
