package dev.cubism.cube;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Arrays;
import javax.imageio.ImageIO;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;

/** Body-fixed Mars palette and terrain shared by world generation and both render distances. */
public final class MarsTerrain {
	public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("cubism", "mars");
	private static final int[][] ROTATIONS = Arrays.stream(SeamLayout.FACES).map(SeamLayout::rotation).toArray(int[][]::new);

	public enum Region {
		DUNES("martian_dunes"), BASALT("martian_basalt_plains"), POLAR("martian_polar_desert");

		public final ResourceLocation biome;

		Region(String name) {
			this.biome = ResourceLocation.fromNamespaceAndPath("cubism", name);
		}
	}

	private MarsTerrain() {}

	private static final class Atlas {
		private static final java.awt.image.BufferedImage IMAGE = read();

		private static java.awt.image.BufferedImage read() {
			try (var stream = MarsTerrain.class.getResourceAsStream("/assets/cubism/textures/environment/martian_surface.png")) {
				if (stream == null) throw new IOException("Missing Martian colour map");
				var image = ImageIO.read(stream);
				if (image == null) throw new IOException("Invalid Martian colour map");
				return image;
			} catch (IOException error) {
				throw new UncheckedIOException(error);
			}
		}
	}

	public static boolean isMars(SeamLayout layout) {
		return ID.equals(layout.gridId());
	}

	public static int color(int face, int u, int v, int radius) {
		int[] m = ROTATIONS[face];
		double x = m[0] * u + m[1] * radius + m[2] * v;
		double y = m[3] * u + m[4] * radius + m[5] * v;
		double z = m[6] * u + m[7] * radius + m[8] * v;
		var image = Atlas.IMAGE;
		int width = image.getWidth(), height = image.getHeight();
		double col = (0.5 + Math.atan2(z, x) / (2 * Math.PI)) * width - 0.5;
		double row = Math.clamp((0.5 - Math.atan2(y, Math.hypot(x, z)) / Math.PI) * height - 0.5, 0, height - 1);
		int left = Mth.floor(col), top = Mth.floor(row);
		int a = image.getRGB(Math.floorMod(left, width), top);
		int b = image.getRGB(Math.floorMod(left + 1, width), top);
		int c = image.getRGB(Math.floorMod(left, width), Math.min(top + 1, height - 1));
		int d = image.getRGB(Math.floorMod(left + 1, width), Math.min(top + 1, height - 1));
		return channel(a, b, c, d, col - left, row - top, 16) << 16
			| channel(a, b, c, d, col - left, row - top, 8) << 8
			| channel(a, b, c, d, col - left, row - top, 0);
	}

	private static int channel(int a, int b, int c, int d, double u, double v, int shift) {
		return (int) Math.round(Mth.lerp(v, Mth.lerp(u, a >> shift & 255, b >> shift & 255),
			Mth.lerp(u, c >> shift & 255, d >> shift & 255)));
	}

	public static Region region(int rgb) {
		int red = rgb >> 16 & 255;
		int blue = rgb & 255;
		if (blue > 130 && red - blue < 38) return Region.POLAR;
		return red < 135 || red - blue < 37 ? Region.BASALT : Region.DUNES;
	}

	static double height(long seed, double x, double y, double z) {
		double uplands = noise(seed, x, y, z, 73);
		double mesas = CelestialBody.smoothstep((uplands + 0.05) / 0.42) * 19;
		double dunes = 4 * noise(seed + 2, x, y, z, 14) + 2 * noise(seed + 3, x, y, z, 5);
		double channel = Math.abs(noise(seed + 4, x, y, z, 102) + 0.17 * noise(seed + 5, x, y, z, 28));
		double canyon = 23 * (1 - CelestialBody.smoothstep(channel / 0.20));
		return mesas + dunes - canyon;
	}

	public static double relief(long seed, double[] point) {
		return height(seed, point[0], point[1], point[2]);
	}

	/** Intersections between two smooth 3-D fields form connected tubes without face-boundary cuts. */
	public static boolean cave(long seed, int x, int y, int z, double depth, boolean mars) {
		if (depth < 1 || depth > (mars ? 83 : 64)) return false;
		double shaft = Math.abs(noise(seed + 101, x, y * 0.20, z, 39));
		double entrance = 1 - CelestialBody.smoothstep(shaft / 0.11);
		double roof = CelestialBody.smoothstep((depth - 5 + entrance * 9) / 13);
		double floor = CelestialBody.smoothstep(((mars ? 83 : 64) - depth) / 18);
		double first = noise(seed + 106, x, y, z, mars ? 30 : 37);
		double second = noise(seed + 112, x, y, z, mars ? 23 : 28);
		double radius = (mars ? 0.27 : 0.24) * roof * floor;
		if (first * first + second * second < radius * radius) return true;
		return mars && depth > 14 && depth < 72 && noise(seed + 115, x, y, z, 22) > 0.62;
	}

	/** Hematite forms broken bands in the upper rock instead of following global Y across faces. */
	public static boolean hematite(long seed, int x, int y, int z, double depth) {
		if (depth < 4 || depth > 49) return false;
		double bedding = noise(seed + 421, x, y * 2.4, z, 18);
		if (Math.abs(bedding) > 0.14) return false;
		return noise(seed + 436, x, y, z, 12) > 0.50;
	}

	private static double noise(long seed, double x, double y, double z, double wavelength) {
		return PlanetTerrain.Relief.sample(seed, x / wavelength, y / wavelength, z / wavelength);
	}
}
