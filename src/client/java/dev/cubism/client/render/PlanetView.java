package dev.cubism.client.render;

import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import dev.cubism.worldgen.PlanetMap;
import dev.cubism.cube.SeamLayout;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import org.jspecify.annotations.Nullable;
import org.slf4j.LoggerFactory;

/**
 * The cube from space as a coarse mesh, for where the levels of detail draw nothing and for a game without them. The
 * heights and colors come from the server ({@link PlanetMap}). Each node sits on the rounded cube surface, pushed out
 * along its normal by the height of the ground, so the faces meet at the diagonals without a gap.
 */
public final class PlanetView {
	/** In the sky pass, drawn after the stars and before the air. */
	static final RenderPipeline PIPELINE = RenderPipelines.register(
		RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
			.withLocation(ResourceLocation.fromNamespaceAndPath("cubism", "pipeline/planet"))
			.withVertexShader(ResourceLocation.fromNamespaceAndPath("cubism", "core/extended_planet"))
			.withFragmentShader(ResourceLocation.fromNamespaceAndPath("cubism", "core/extended_planet"))
			.withVertexBinding(0, DefaultVertexFormat.POSITION_COLOR)
			.withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
			.withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT))
			.build()
	);

	/** Blocks that each column top sits under the lowest of its nodes. */
	private static final int SINK = 6;
	private static final int ROWS_PER_RANGE = 8;
	/** Maximum orbital vertex data written during one frame. */
	private static final int UPLOAD_BYTES_PER_FRAME = 512 * 1024;

	/**
	 * The columns for a shader pack, bound by the pack properties (see IrisShaderPackMixin). The mesh writes no depth, so the
	 * clouds of the pack find where a ray meets it here. Face k of the cube frame (+X, -X, +Y, -Y, +Z, -Z) is the block of
	 * 64 by 64 texels from x = 64k. Its texels run along the two other axes in order, from -radius to +radius. Red and
	 * green hold the top of the column over the top of the face plus {@link #TEXTURE_OFFSET}, low byte first, and blue is
	 * 255 over a cold biome. Row 64 holds the edge rounding of the mesh at x 0 and the highest top at x 1, in the same
	 * two bytes.
	 */
	public static final ResourceLocation TEXTURE = ResourceLocation.fromNamespaceAndPath("cubism", "dynamic/planet");
	private static final int TEXTURE_OFFSET = 1024;
	private static @Nullable DynamicTexture texture;

	private static final Map<ResourceLocation, byte[]> MAPS = new HashMap<>();
	private static final Map<ResourceLocation, Mesh> MESHES = new HashMap<>();
	private static final Map<ResourceLocation, CompletableFuture<PreparedMesh>> BUILDS = new HashMap<>();
	private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(task -> {
		Thread thread = new Thread(task, "Cubism planet meshes");
		thread.setDaemon(true);
		return thread;
	});
	private static @Nullable Mesh textureSource;
	private static @Nullable MeshUpload upload;
	private static int uploadBytesLeft;

	record Mesh(SeamLayout layout, byte[] source, GpuBuffer buffer, MeshRange[][] faces,
		int[][] top, boolean[][] cold) {}

	/** Consecutive vertices in the original face draw order. */
	record MeshRange(int start, int end, float minX, float minY, float minZ, float maxX, float maxY, float maxZ) {
		static MeshRange bounds(ByteBuffer vertices, int start, int end) {
			int stride = DefaultVertexFormat.POSITION_COLOR.getVertexSize();
			float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY, minZ = Float.POSITIVE_INFINITY;
			float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY, maxZ = Float.NEGATIVE_INFINITY;
			for (int vertex = start; vertex < end; vertex++) {
				int offset = vertices.position() + vertex * stride;
				float x = vertices.getFloat(offset), y = vertices.getFloat(offset + 4), z = vertices.getFloat(offset + 8);
				minX = Math.min(minX, x);
				minY = Math.min(minY, y);
				minZ = Math.min(minZ, z);
				maxX = Math.max(maxX, x);
				maxY = Math.max(maxY, y);
				maxZ = Math.max(maxZ, z);
			}
			// A small margin protects against different GPU/CPU rounding at a clip plane.
			return new MeshRange(start, end, minX - 2, minY - 2, minZ - 2, maxX + 2, maxY + 2, maxZ + 2);
		}
	}

	private record PreparedMesh(SeamLayout layout, byte[] source, ByteBufferBuilder allocation, MeshData vertices,
		MeshRange[][] faces, int[][] top, boolean[][] cold) implements AutoCloseable {
		@Override
		public void close() {
			try {
				this.vertices.close();
			} finally {
				this.allocation.close();
			}
		}
	}

	/** Keeps the previous complete mesh visible until every byte of its replacement reaches the GPU. */
	private static final class MeshUpload {
		private final PreparedMesh mesh;
		private final GpuBuffer buffer;
		private final ByteBuffer payload;
		private int copied;

		MeshUpload(PreparedMesh mesh) {
			this.mesh = mesh;
			this.payload = mesh.vertices().vertexBuffer().slice();
			this.buffer = RenderSystem.getDevice().createBuffer(() -> "Cube planet " + mesh.layout().gridId(),
				GpuBuffer.USAGE_VERTEX | GpuBuffer.USAGE_COPY_DST, (long) this.payload.remaining());
		}

		void cancel() {
			try {
				this.buffer.close();
			} finally {
				this.mesh.close();
			}
		}
	}

	static void beginFrame() {
		uploadBytesLeft = UPLOAD_BYTES_PER_FRAME;
		advanceUpload();
	}

	private static void advanceUpload() {
		MeshUpload pending = upload;
		if (pending == null || uploadBytesLeft == 0) {
			return;
		}
		try {
			int count = Math.min(uploadBytesLeft, pending.payload.capacity() - pending.copied);
			ByteBuffer data = pending.payload.slice(pending.copied, count);
			RenderSystem.getDevice().createCommandEncoder().writeToBuffer(pending.buffer.slice(pending.copied, count), data);
			pending.copied += count;
			uploadBytesLeft -= count;
		} catch (RuntimeException | Error error) {
			upload = null;
			pending.cancel();
			throw error;
		}
		if (pending.copied == pending.payload.capacity()) {
			PreparedMesh ready = pending.mesh;
			Mesh replacement = new Mesh(ready.layout(), ready.source(), pending.buffer, ready.faces(), ready.top(), ready.cold());
			Mesh old = MESHES.put(ready.layout().gridId(), replacement);
			upload = null;
			try {
				if (old != null && !old.buffer().isClosed()) {
					old.buffer().close();
				}
			} finally {
				ready.close();
			}
		}
	}

	private PlanetView() {}

	public static void load(ResourceLocation grid, byte[] bytes) {
		if (bytes.length != PlanetMap.MAP_BYTES) {
			LoggerFactory.getLogger("cubism").warn("Invalid planet map size for {}", grid);
			return;
		}
		MAPS.put(grid, bytes);
	}

	public static void patch(ResourceLocation grid, byte[] bytes) {
		byte[] map = MAPS.get(grid);
		if (map == null || bytes.length % PlanetMap.PATCH_BYTES != 0 || bytes.length > PlanetMap.NODE_COUNT * PlanetMap.PATCH_BYTES) {
			return;
		}
		byte[] updated = map;
		ByteBuffer input = ByteBuffer.wrap(bytes);
		while (input.hasRemaining()) {
			int node = input.getInt();
			if (node < 0 || node >= PlanetMap.NODE_COUNT) {
				return;
			}
			int offset = node * PlanetMap.BYTES_PER_NODE;
			int start = input.position();
			int end = start + PlanetMap.BYTES_PER_NODE;
			if (!java.util.Arrays.equals(updated, offset, offset + PlanetMap.BYTES_PER_NODE, bytes, start, end)) {
				if (updated == map) {
					updated = map.clone();
				}
				input.get(updated, offset, PlanetMap.BYTES_PER_NODE);
			} else {
				input.position(end);
			}
		}
		if (updated != map) {
			MAPS.put(grid, updated);
		}
	}

	public static void close() {
		if (upload != null) {
			try {
				upload.cancel();
			} finally {
				upload = null;
			}
		}
		for (Mesh mesh : MESHES.values()) {
			if (!mesh.buffer().isClosed()) {
				mesh.buffer().close();
			}
		}
		MESHES.clear();
		BUILDS.values().forEach(build -> build.thenAccept(PreparedMesh::close));
		BUILDS.clear();
		textureSource = null;
	}

	public static void clear() {
		close();
		MAPS.clear();
	}

	static @Nullable Mesh mesh(SeamLayout layout) {
		Mesh mesh = MESHES.get(layout.gridId());
		return mesh != null && mesh.layout() == layout && !mesh.buffer().isClosed() ? mesh : null;
	}

	static @Nullable Mesh prepareMesh(SeamLayout layout) {
		ResourceLocation id = layout.gridId();
		byte[] data = MAPS.get(id);
		if (data == null) {
			return null;
		}
		Mesh mesh = MESHES.get(id);
		boolean uploading = upload != null && upload.mesh.layout().gridId().equals(id);
		var build = BUILDS.get(id);
		if (upload == null && uploadBytesLeft > 0 && build != null && build.isDone()) {
			BUILDS.remove(id);
			try {
				PreparedMesh ready = build.join();
				if (ready.layout() != layout) {
					ready.close();
				} else {
					try {
						upload = new MeshUpload(ready);
					} catch (RuntimeException | Error error) {
						ready.close();
						throw error;
					}
					advanceUpload();
					mesh = MESHES.get(id);
					uploading = upload != null;
				}
			} catch (CompletionException error) {
				LoggerFactory.getLogger("cubism").error("Could not build planet mesh for {}", id, error);
				return mesh;
			}
			build = null;
		}
		if (!uploading && build == null && (mesh == null || mesh.buffer().isClosed() || mesh.layout() != layout || mesh.source() != data)) {
			BUILDS.put(id, CompletableFuture.supplyAsync(() -> build(layout, data), WORKER));
		}
		return mesh != null && mesh.layout() == layout && !mesh.buffer().isClosed() ? mesh : null;
	}

	/** The shader pack samples the atmospheric body's columns. */
	static void prepare(SeamLayout layout) {
		Mesh mesh = prepareMesh(layout);
		if (mesh != null && mesh != textureSource) {
			fillTexture(layout, mesh.top(), mesh.cold());
			textureSource = mesh;
		}
	}

	/** Cells are columns: a flat top at one height, and a wall on each side where the next cell is lower. */
	private static PreparedMesh build(SeamLayout layout, byte[] bytes) {
		int cells = PlanetMap.CELLS;
		int nodes = cells + 1;
		int faces = SeamLayout.FACES.length;
		ByteBuffer in = ByteBuffer.wrap(bytes);
		short[][] nodeHeight = new short[faces][nodes * nodes];
		int[][] nodeColor = new int[faces][nodes * nodes];
		boolean[][] nodeCold = new boolean[faces][nodes * nodes];
		boolean[][] surveyed = new boolean[faces][nodes * nodes];
		boolean[][] openNode = new boolean[faces][nodes * nodes];
		for (int face = 0; face < faces; face++) {
			for (int n = 0; n < nodes * nodes; n++) {
				nodeHeight[face][n] = in.getShort();
				nodeColor[face][n] = (in.get() & 0xFF) << 16 | (in.get() & 0xFF) << 8 | (in.get() & 0xFF);
				int flags = in.get();
				nodeCold[face][n] = (flags & 1) != 0;
				surveyed[face][n] = (flags & PlanetMap.SURVEYED) != 0;
				openNode[face][n] = (flags & PlanetMap.OPEN) != 0;
			}
		}
		int[][] top = new int[faces][cells * cells];
		int[][] cellColor = new int[faces][cells * cells];
		boolean[][] openCell = new boolean[faces][cells * cells];
		for (int face = 0; face < faces; face++) {
			for (int i = 0; i < cells; i++) {
				for (int j = 0; j < cells; j++) {
					int a = i * nodes + j;
					// A full coarse cell is supported only where all four samples reach that height.
					// An isolated tall sample represents a thin feature such as a pillar. Voxy can
					// draw that feature; the backdrop must not widen it into a solid tower.
					int[] corners = {a, a + 1, a + nodes, a + nodes + 1};
					int lowest = a;
					boolean allSurveyed = true;
					boolean allOpen = true;
					for (int corner : corners) {
						if (nodeHeight[face][corner] < nodeHeight[face][lowest]) {
							lowest = corner;
						}
						allSurveyed &= surveyed[face][corner];
						allOpen &= openNode[face][corner];
					}
					top[face][i * cells + j] = nodeHeight[face][lowest] - (allSurveyed ? 1 : SINK);
					openCell[face][i * cells + j] = allOpen;
					cellColor[face][i * cells + j] = cellTint(nodeColor[face], lowest, corners);
				}
			}
		}
		int rangeCount = Mth.positiveCeilDiv(cells, ROWS_PER_RANGE);
		int[][] ranges = new int[faces][rangeCount + 1];
		Corners corners = new Corners(layout);
		// The columns on the two sides of a diagonal share the two nodes of their common edge. Their tops differ, and the
		// higher one gets a wall down to the lower, found by the position of that edge.
		Map<EdgeKey, List<int[]>> edges = new HashMap<>();
		for (int face = 0; face < faces; face++) {
			for (int i = 0; i < cells; i++) {
				for (int j = 0; j < cells; j++) {
					if (i + 1 == cells) {
						edges.computeIfAbsent(edge(corners, face, i + 1, j, i + 1, j + 1), k -> new ArrayList<>()).add(new int[] {face, top[face][i * cells + j]});
					}
					if (i == 0) {
						edges.computeIfAbsent(edge(corners, face, i, j, i, j + 1), k -> new ArrayList<>()).add(new int[] {face, top[face][i * cells + j]});
					}
					if (j + 1 == cells) {
						edges.computeIfAbsent(edge(corners, face, i, j + 1, i + 1, j + 1), k -> new ArrayList<>()).add(new int[] {face, top[face][i * cells + j]});
					}
					if (j == 0) {
						edges.computeIfAbsent(edge(corners, face, i, j, i + 1, j), k -> new ArrayList<>()).add(new int[] {face, top[face][i * cells + j]});
					}
				}
			}
		}
		ByteBufferBuilder buffer = new ByteBufferBuilder(1 << 20);
		try {
			BufferBuilder builder = new BufferBuilder(buffer, PrimitiveTopology.TRIANGLES, DefaultVertexFormat.POSITION_COLOR);
			int total = 0;
			float[] t00 = new float[3], t01 = new float[3], t10 = new float[3], t11 = new float[3];
			float[] wallA = new float[3], wallB = new float[3];
			for (int face = 0; face < faces; face++) {
				ranges[face][0] = total;
				for (int i = 0; i < cells; i++) {
					for (int j = 0; j < cells; j++) {
						if (openCell[face][i * cells + j]) continue;
						int height = top[face][i * cells + j];
						int color = cellColor[face][i * cells + j];
						corners.at(face, i, j, height, t00);
						corners.at(face, i, j + 1, height, t01);
						corners.at(face, i + 1, j, height, t10);
						corners.at(face, i + 1, j + 1, height, t11);
						// Counterclockwise seen from outside: u runs along X of the face, v along Z, and the outside is +Y.
						total += emit(builder, color, t00, t01, t10);
						total += emit(builder, color, t10, t01, t11);
						int low0 = i + 1 < cells ? top[face][(i + 1) * cells + j] : across(edges, edge(corners, face, i + 1, j, i + 1, j + 1), face, height);
						if (low0 < height) {
							corners.at(face, i + 1, j, low0, wallA);
							corners.at(face, i + 1, j + 1, low0, wallB);
							total += wall(builder, color, t10, t11, wallA, wallB, true);
						}
						int low1 = i > 0 ? top[face][(i - 1) * cells + j] : across(edges, edge(corners, face, i, j, i, j + 1), face, height);
						if (low1 < height) {
							corners.at(face, i, j, low1, wallA);
							corners.at(face, i, j + 1, low1, wallB);
							total += wall(builder, color, t00, t01, wallA, wallB, false);
						}
						int low2 = j + 1 < cells ? top[face][i * cells + j + 1] : across(edges, edge(corners, face, i, j + 1, i + 1, j + 1), face, height);
						if (low2 < height) {
							corners.at(face, i, j + 1, low2, wallA);
							corners.at(face, i + 1, j + 1, low2, wallB);
							total += wall(builder, color, t01, t11, wallA, wallB, false);
						}
						int low3 = j > 0 ? top[face][i * cells + j - 1] : across(edges, edge(corners, face, i, j, i + 1, j), face, height);
						if (low3 < height) {
							corners.at(face, i, j, low3, wallA);
							corners.at(face, i + 1, j, low3, wallB);
							total += wall(builder, color, t00, t10, wallA, wallB, true);
						}
					}
					if ((i + 1) % ROWS_PER_RANGE == 0) ranges[face][(i + 1) / ROWS_PER_RANGE] = total;
				}
				ranges[face][rangeCount] = total;
			}
			MeshData mesh = builder.buildOrThrow();
			try {
				ByteBuffer vertices = mesh.vertexBuffer().order(java.nio.ByteOrder.nativeOrder());
				MeshRange[][] bounds = new MeshRange[faces][rangeCount];
				for (int face = 0; face < faces; face++) {
					for (int range = 0; range < rangeCount; range++) {
						bounds[face][range] = MeshRange.bounds(vertices, ranges[face][range], ranges[face][range + 1]);
					}
				}
				return new PreparedMesh(layout, bytes, buffer, mesh, bounds, top, nodeCold);
			} catch (RuntimeException | Error error) {
				mesh.close();
				throw error;
			}
		} catch (RuntimeException | Error error) {
			buffer.close();
			throw error;
		}
	}

	private static int cellTint(int[] colors, int lowest, int[] corners) {
		int rgb = 0xFF000000;
		// Give the supporting sample half the weight and use its neighbours to soften hard colour boundaries.
		for (int shift = 0; shift <= 16; shift += 8) {
			int total = 4 * (colors[lowest] >> shift & 255);
			for (int corner : corners) {
				total += colors[corner] >> shift & 255;
			}
			rgb |= (total / 8) << shift;
		}
		return rgb;
	}

	private static void fillTexture(SeamLayout layout, int[][] top, boolean[][] nodeCold) {
		int cells = PlanetMap.CELLS;
		DynamicTexture target = texture;
		if (target == null) {
			target = new DynamicTexture(() -> "Cube planet columns", cells * SeamLayout.FACES.length, cells + 1, false);
			Minecraft.getInstance().getTextureManager().register(TEXTURE, target);
			texture = target;
		}
		int radius = layout.radius;
		int highest = Integer.MIN_VALUE;
		for (int face = 0; face < SeamLayout.FACES.length; face++) {
			int[] m = layout.rotation(face);
			for (int i = 0; i < cells; i++) {
				double u = -radius + 2.0 * radius * (i + 0.5) / cells;
				for (int j = 0; j < cells; j++) {
					double v = -radius + 2.0 * radius * (j + 0.5) / cells;
					double[] c = {m[0] * u + m[1] * radius + m[2] * v, m[3] * u + m[4] * radius + m[5] * v, m[6] * u + m[7] * radius + m[8] * v};
					int axis = Math.abs(c[0]) >= Math.abs(c[1]) && Math.abs(c[0]) >= Math.abs(c[2]) ? 0 : Math.abs(c[1]) >= Math.abs(c[2]) ? 1 : 2;
					int x = (axis * 2 + (c[axis] < 0.0 ? 1 : 0)) * cells + texel(c[axis == 0 ? 1 : 0], radius);
					int y = texel(c[axis == 2 ? 1 : 2], radius);
					int height = top[face][i * cells + j];
					highest = Math.max(highest, height);
					target.getPixels().setPixel(x, y, packed(height, nodeCold[face][i * (cells + 1) + j]));
				}
			}
		}
		target.getPixels().setPixel(0, cells, packed(layout.edgeRounding(), false));
		target.getPixels().setPixel(1, cells, packed(highest, false));
		target.upload();

	}

	private static int texel(double along, int radius) {
		return Mth.clamp((int) Math.floor((along + radius) / (2.0 * radius) * PlanetMap.CELLS), 0, PlanetMap.CELLS - 1);
	}

	private static int packed(int value, boolean cold) {
		int stored = Mth.clamp(value + TEXTURE_OFFSET, 0, 0xFFFF);
		return 0xFF000000 | (stored & 0xFF) << 16 | (stored >> 8) << 8 | (cold ? 0xFF : 0);
	}

	private record EdgeKey(int ax, int ay, int az, int bx, int by, int bz) {}

	/** The edge between two nodes of a face, by the positions of its ends on the ground of height 0, in half blocks. */
	private static EdgeKey edge(Corners corners, int face, int i0, int j0, int i1, int j1) {
		float[] a = corners.at(face, i0, j0, 0);
		float[] b = corners.at(face, i1, j1, 0);
		int[] ka = {Math.round(a[0] * 2), Math.round(a[1] * 2), Math.round(a[2] * 2)};
		int[] kb = {Math.round(b[0] * 2), Math.round(b[1] * 2), Math.round(b[2] * 2)};
		boolean swap = ka[0] != kb[0] ? ka[0] > kb[0] : ka[1] != kb[1] ? ka[1] > kb[1] : ka[2] > kb[2];
		int[] first = swap ? kb : ka;
		int[] second = swap ? ka : kb;
		return new EdgeKey(first[0], first[1], first[2], second[0], second[1], second[2]);
	}

	/** The top of the column of the other face on an edge. Without one, no wall. */
	private static int across(Map<EdgeKey, List<int[]>> edges, EdgeKey key, int face, int height) {
		for (int[] other : edges.getOrDefault(key, List.of())) {
			if (other[0] != face) {
				return other[1];
			}
		}
		return height;
	}

	private static int emit(BufferBuilder builder, int color, float[] a, float[] b, float[] c) {
		builder.addVertex(a[0], a[1], a[2]).setColor(color);
		builder.addVertex(b[0], b[1], b[2]).setColor(color);
		builder.addVertex(c[0], c[1], c[2]).setColor(color);
		return 3;
	}

	/**
	 * A wall along one side of a cell, from the top edge ({@code a}, {@code b}) down to ({@code lowA}, {@code lowB}).
	 * {@code b} is the end that is further along the edge. {@code positive} picks the winding that faces +u or -v, the
	 * other one faces -u or +v.
	 */
	private static int wall(BufferBuilder builder, int color, float[] a, float[] b, float[] lowA, float[] lowB, boolean positive) {
		if (positive) {
			emit(builder, color, a, b, lowA);
			emit(builder, color, b, lowB, lowA);
		} else {
			emit(builder, color, a, lowA, b);
			emit(builder, color, b, lowA, lowB);
		}
		return 6;
	}

	/** The position in the cube frame of a node of a face at a height over the top of the face. */
	private static final class Corners {
		private final SeamLayout layout;
		private final int radius;
		private final int cells;
		private final double rounding;
		private final double core;

		Corners(SeamLayout layout) {
			this(layout, layout.radius, layout.edgeRounding(), PlanetMap.CELLS);
		}

		Corners(SeamLayout layout, int radius, int rounding, int cells) {
			this.layout = layout;
			this.radius = radius;
			this.cells = cells;
			this.rounding = rounding;
			this.core = radius - rounding;
		}

		float[] at(int face, int i, int j, int height) {
			float[] result = new float[3];
			at(face, i, j, height, result);
			return result;
		}

		void at(int face, int i, int j, int height, float[] result) {
			double u = -this.radius + 2.0 * this.radius * i / this.cells;
			double v = -this.radius + 2.0 * this.radius * j / this.cells;
			double qx = Mth.clamp(u, -this.core, this.core);
			double qz = Mth.clamp(v, -this.core, this.core);
			double nx = u - qx;
			double ny = this.radius - this.core;
			double nz = v - qz;
			double length = Math.sqrt(nx * nx + ny * ny + nz * nz);
			// Once a column sinks below the rounded edge, inset the core as well. A negative rounding
			// radius would turn the corner normals inside out and leave overlapping faces.
			double out = Math.max(0.5, this.rounding + height);
			double inset = Math.min(0.0, this.rounding + height - out);
			double scale = this.core > 0.0 ? Math.max(0.0, this.core + inset) / this.core : 1.0;
			double x = qx * scale + nx / length * out;
			double y = this.core * scale + ny / length * out;
			double z = qz * scale + nz / length * out;
			int[] m = this.layout.rotation(face);
			result[0] = (float) (m[0] * x + m[1] * y + m[2] * z);
			result[1] = (float) ((m[3] * x + m[4] * y + m[5] * z) * this.layout.polarScale());
			result[2] = (float) (m[6] * x + m[7] * y + m[8] * z);
		}
	}
}
