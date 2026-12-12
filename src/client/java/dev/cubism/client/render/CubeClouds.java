package dev.cubism.client.render;


import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.cubism.cube.SeamLayout;
import dev.cubism.client.SeamClient;
import dev.cubism.seam.SeamInteraction;
import dev.cubism.time.CubeTime;
import net.minecraft.client.CloudStatus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;

/** The original drifting cloud belt, drawn in the six storage frames. */
public final class CubeClouds {
	private static final int CELL = 12;
	private static final double SPEED = 0.03;
	private static final double COVERAGE = 0.27;
	private static final long PATTERN_SEED = 0x636C6F7564L;
	private static final double CENTER = 0.5;
	private static final Layer[] LAYERS = new Layer[SeamLayout.FACES.length];
	private static boolean @Nullable [][] pattern;
	private static int firstRow;
	private static int loopCells;
	private static double patternHeight = -1.0;

	private CubeClouds() {}

	public static void render(ClientLevel level, SeamLayout layout, Vec3 camera, Matrix4f view, Matrix4f projection, float partialTick) {
		var atmosphere = layout.atmosphere();
		var options = Minecraft.getInstance().options;
		CloudStatus status = options.getCloudsType();
		if (atmosphere == null || !atmosphere.clouds() || status == CloudStatus.OFF || !CelestialShaders.CLOUD.ready()) return;

		float cloudY = level.effects().getCloudHeight();
		if (!Float.isFinite(cloudY)) cloudY = layout.surfaceY + 128;
		double height = Math.round((cloudY - layout.centerY - CENTER) / 1.5) * 1.5;
		int cameraFace = SeamInteraction.regionFace(layout, camera.x, camera.z);
		if (height <= 0 || cameraFace < 0) return;
		if (height != patternHeight) {
			close();
			patternHeight = height;
			loopCells = (int) Math.round(8.0 * height / CELL);
			int rows = 2 * Mth.ceil(3.0 * height / CELL) + 2;
			firstRow = -rows / 2;
			pattern = (long) rows * loopCells <= 2_000_000 ? buildPattern(rows, loopCells) : null;
		}
		long period = Math.round(8.0 * height / SPEED);
		double drift = (Math.floorMod(level.getGameTime(), period) + partialTick) * SPEED;
		int reach = Math.max(96, options.getEffectiveRenderDistance() * 16);
		boolean fancy = status == CloudStatus.FANCY;
		Vec3 cameraColor = CubeTime.at(level, camera.x, camera.y, camera.z, () -> level.getCloudColor(partialTick));
		float orbit = CubeSky.orbit();
		FogRenderer.levelFogColor();
		for (int face = 0; face < LAYERS.length; face++) {
			if (SeamClient.faceHidden(layout, camera, face)) continue;
			Vec3 eye = SeamInteraction.move(layout.motion(cameraFace, face), camera);
			double x = eye.x - layout.offsetX(face) - CENTER;
			double z = eye.z - CENTER;
			double y = height - (eye.y - layout.centerY - CENTER);
			if (Math.abs(y) > reach || Math.max(Math.abs(x), Math.abs(z)) > height + reach) continue;

			int[] axes = layout.rotation(face);
			double[] origin = patternAt(axes, height, CENTER, CENTER);
			double shiftX = gridShift(origin, patternAt(axes, height, CENTER + 1, CENTER), drift);
			double shiftZ = gridShift(origin, patternAt(axes, height, CENTER, CENTER + 1), drift);
			int shiftCellX = Mth.floor(shiftX / CELL);
			int shiftCellZ = Mth.floor(shiftZ / CELL);
			shiftX -= shiftCellX * CELL;
			shiftZ -= shiftCellZ * CELL;
			int minX = Mth.floor((Math.max(x - reach, -height) - shiftX) / CELL);
			int minZ = Mth.floor((Math.max(z - reach, -height) - shiftZ) / CELL);
			int maxX = Mth.floor((Math.min(x + reach, height) - shiftX) / CELL);
			int maxZ = Mth.floor((Math.min(z + reach, height) - shiftZ) / CELL);
			var key = new Bounds(minX, minZ, maxX, maxZ, shiftCellX, shiftCellZ, fancy);
			Layer mesh = LAYERS[face];
			if (mesh == null || !mesh.bounds.equals(key)) {
				if (mesh != null && mesh.mesh != null) mesh.mesh.close();
				mesh = build(key, axes, height, drift, shiftX, shiftZ);
				LAYERS[face] = mesh;
			}
			if (mesh.mesh == null) continue;
			int[] m = layout.motion(face, cameraFace);
			Matrix4f rotation = new Matrix4f(m[0], m[3], m[6], 0, m[1], m[4], m[7], 0,
				m[2], m[5], m[8], 0, 0, 0, 0, 1);
			Matrix4f modelView = new Matrix4f(view).mul(rotation).translate((float) (shiftX - x), (float) y, (float) (shiftZ - z));
			Vector4f bounds = new Vector4f((float) shiftX, (float) shiftZ, (float) height, reach);
			Vec3 color = cameraColor;
			if (orbit > 0.0F) {
				Vec3 faceColor = CubeTime.at(level, layout.offsetX(face) + CENTER, layout.surfaceY, CENTER,
					() -> level.getCloudColor(partialTick));
				color = cameraColor.lerp(faceColor, orbit);
			}
			if (fancy) draw(mesh, RenderType.cloudsDepthOnly(), modelView, projection, bounds, color);
			draw(mesh, RenderType.clouds(), modelView, projection, bounds, color);
		}
	}

	private static void draw(Layer layer, RenderType type, Matrix4f modelView, Matrix4f projection, Vector4f bounds, Vec3 color) {
		type.setupRenderState();
		try {
			var program = CelestialShaders.CLOUD.bind(modelView, projection, new Matrix4f(), bounds, color.toVector3f(), null);
			try {
				layer.mesh.bind();
				layer.mesh.draw(0, layer.vertices);
			} finally {
				CelestialMesh.unbind();
				program.clear();
			}
		} finally {
			type.clearRenderState();
		}
	}

	private record Bounds(int minX, int minZ, int maxX, int maxZ, int offsetX, int offsetZ, boolean fancy) {}
	private record Layer(Bounds bounds, @Nullable CelestialMesh mesh, int vertices) {}

	private static Layer build(Bounds bounds, int[] axes, double height, double drift, double sx, double sz) {
		try (ByteBufferBuilder bytes = new ByteBufferBuilder(8192)) {
			BufferBuilder b = new BufferBuilder(bytes, VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
			for (int z = bounds.minZ; z <= bounds.maxZ; z++) {
				for (int x = bounds.minX; x <= bounds.maxX; x++) {
					if (!cloud(axes, height, drift, sx, sz, x, z)) continue;
					int x0 = x * CELL, x1 = x0 + CELL, z0 = z * CELL, z1 = z0 + CELL;
					if (!bounds.fancy) {
						quad(b, x0, 0, z0, x1, 0, z0, x1, 0, z1, x0, 0, z1, 255);
						continue;
					}
					quad(b, x0, 4, z0, x1, 4, z0, x1, 4, z1, x0, 4, z1, 255);
					quad(b, x0, 0, z0, x0, 0, z1, x1, 0, z1, x1, 0, z0, 178);
					if (!cloud(axes, height, drift, sx, sz, x - 1, z)) quad(b, x0, 0, z0, x0, 4, z0, x0, 4, z1, x0, 0, z1, 229);
					if (!cloud(axes, height, drift, sx, sz, x + 1, z)) quad(b, x1, 0, z0, x1, 4, z0, x1, 4, z1, x1, 0, z1, 229);
					if (!cloud(axes, height, drift, sx, sz, x, z - 1)) quad(b, x0, 0, z0, x0, 4, z0, x1, 4, z0, x1, 0, z0, 204);
					if (!cloud(axes, height, drift, sx, sz, x, z + 1)) quad(b, x0, 0, z1, x0, 4, z1, x1, 4, z1, x1, 0, z1, 204);
				}
			}
			try (var data = b.build()) {
				if (data == null) return new Layer(bounds, null, 0);
				return new Layer(bounds, CelestialMesh.upload(DefaultVertexFormat.POSITION_COLOR, data.vertexBuffer()), data.drawState().vertexCount());
			}
		}
	}

	private static boolean cloud(int[] axes, double height, double drift, double sx, double sz, int x, int z) {
		double[] p = patternAt(axes, height, x * CELL + CELL / 2.0 + sx + CENTER, z * CELL + CELL / 2.0 + sz + CENTER);
		int row = Mth.floor(p[0] / CELL);
		int column = Math.floorMod(Mth.floor((p[1] - drift) / CELL), loopCells);
		if (pattern != null) {
			int index = row - firstRow;
			return index >= 0 && index < pattern.length && pattern[index][column];
		}
		// The belt can be millions of cells long, so large cubes sample it without allocating the entire texture.
		long k = Mth.getSeed(Math.floorDiv(row, 2), 0, column / 5);
		return (k & 15L) < 4L;
	}

	private static void quad(BufferBuilder b, int ax, int ay, int az, int bx, int by, int bz, int cx, int cy, int cz,
		int dx, int dy, int dz, int shade) {
		b.addVertex(ax, ay, az).setColor(shade, shade, shade, 204);
		b.addVertex(bx, by, bz).setColor(shade, shade, shade, 204);
		b.addVertex(cx, cy, cz).setColor(shade, shade, shade, 204);
		b.addVertex(ax, ay, az).setColor(shade, shade, shade, 204);
		b.addVertex(cx, cy, cz).setColor(shade, shade, shade, 204);
		b.addVertex(dx, dy, dz).setColor(shade, shade, shade, 204);
	}

	/**
	 * The pattern position of a point of the cloud layer of a face, from its local X and Z: the row coordinate, then
	 * the distance along the loop. On the belt the row coordinate is cube X, and the loop distance is zero at the center
	 * of UP and grows by twice the height per face, in the direction of X cross the face normal. A cap continues the
	 * rows of its belt face past their shared edge, with the same loop distance.
	 */
	private static double[] patternAt(int[] m, double height, double localX, double localZ) {
		double x = localX - CENTER;
		double z = localZ - CENTER;
		double cubeX = m[0] * x + m[1] * height + m[2] * z;
		double cubeY = m[3] * x + m[4] * height + m[5] * z;
		double cubeZ = m[6] * x + m[7] * height + m[8] * z;
		if (m[1] == 1) {
			return new double[] {2.0 * height - cubeY, cubeZ};
		}
		if (m[1] == -1) {
			return new double[] {-2.0 * height - cubeY, 4.0 * height - cubeZ};
		}
		double loopCenter = m[4] == 1 ? 0.0 : m[7] == 1 ? 2.0 * height : m[4] == -1 ? 4.0 * height : 6.0 * height;
		return new double[] {cubeX, loopCenter - m[7] * cubeY + m[4] * cubeZ};
	}

	/** The shift of the grid along one local axis, which runs along either the rows or the loop of the pattern. */
	private static double gridShift(double[] origin, double[] step, double drift) {
		double loop = step[1] - origin[1];
		return loop != 0.0 ? loop * (drift - origin[1]) : -(step[0] - origin[0]) * origin[0];
	}

	/**
	 * Clumps of short bars, longer along the loop than across it, like the clouds of the vanilla texture, which are
	 * longer along their motion.
	 */
	private static boolean[][] buildPattern(int rows, int columns) {
		RandomSource random = RandomSource.create(PATTERN_SEED);
		boolean[][] cells = new boolean[rows][columns];
		int filled = 0;
		int target = (int) (COVERAGE * rows * columns);
		while (filled < target) {
			int centerRow = random.nextInt(rows);
			int centerColumn = random.nextInt(columns);
			double spreadRow = 0.7 + random.nextDouble() * 1.5;
			double spreadColumn = spreadRow * (1.8 + random.nextDouble() * 0.8);
			int bars = 4 + random.nextInt(13);
			for (int bar = 0; bar < bars; bar++) {
				int row0 = (int) Math.round(centerRow + random.nextGaussian() * spreadRow);
				int column0 = (int) Math.round(centerColumn + random.nextGaussian() * spreadColumn);
				int thickness = 2 + random.nextInt(2);
				int length = 3 + random.nextInt(5);
				for (int row = row0; row < row0 + thickness; row++) {
					if (row < 0 || row >= rows) {
						continue;
					}
					for (int column = column0 - length / 2; column < column0 - length / 2 + length; column++) {
						int wrapped = Math.floorMod(column, columns);
						if (!cells[row][wrapped]) {
							cells[row][wrapped] = true;
							filled++;
						}
					}
				}
			}
		}
		return cells;
	}

	public static void close() {
		for (int i = 0; i < LAYERS.length; i++) {
			Layer layer = LAYERS[i];
			if (layer != null && layer.mesh != null) layer.mesh.close();
			LAYERS[i] = null;
		}
		pattern = null;
		patternHeight = -1.0;
	}
}
