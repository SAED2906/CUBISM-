package dev.cubism.client.render;

import com.mojang.blaze3d.systems.RenderSystem;

import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.cubism.client.SeamClient;
import dev.cubism.client.compat.sodium.SeamFaces;
import dev.cubism.cube.SeamLayout;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.textures.GpuTexture;
import dev.cubism.client.compat.iris.CubeShaderPatch;
import dev.cubism.client.compat.sodium.FaceLightBlend;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.function.BiConsumer;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.Lightmap;
import net.minecraft.client.renderer.state.LightmapRenderState;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.world.attribute.EnvironmentAttributes;
import org.joml.Vector4fc;
import net.minecraft.world.attribute.EnvironmentAttributeProbe;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.jspecify.annotations.Nullable;

/**
 * The lightmap of vanilla is one texture for the frame, read at the local time under the camera. From orbit the faces
 * of the cube have different local times, so each face gets a lightmap of its own, read at the middle of the face, and
 * it is bound while the terrain and the levels of detail of that face draw. The lightmaps turn from the one of the camera
 * to these with {@link CubeSky#orbit()}, so there is no change on the ground.
 */
public final class FaceLightmaps {
	private static final int FACES = SeamLayout.FACES.length;
	private static final Map<SeamLayout, Lighting> GRIDS = new IdentityHashMap<>();
	private static boolean rendering, features;
	private static final int WEIGHT_STEPS = 31;
	private static int drawing;
	private static @Nullable SeamLayout renderingGrid;
	private static @Nullable GpuTexture stacked;
	private static @Nullable GpuTextureView stackedView;
	private static @Nullable SeamLayout drawingGrid;

	private static final class Lighting {
		final Lightmap[] maps = new Lightmap[FACES];
		final LightmapRenderState[] states = new LightmapRenderState[FACES];
		final EnvironmentAttributeProbe[] probes = new EnvironmentAttributeProbe[FACES];
		boolean ready;
		boolean pending;
	}
	/** The probe that the camera gives to the extractor of the lightmap while it reads a face. */
	private static @Nullable EnvironmentAttributeProbe override;

	private FaceLightmaps() {}

	public static @Nullable EnvironmentAttributeProbe probeOverride() {
		return override;
	}

	public static boolean extracting() {
		return override != null;
	}

	/** Called after the extractor filled the state of the camera. {@code fill} reads a state, with the probe that it gets from the camera. */
	public static void extract(ClientLevel level, LightmapRenderState camera, BiConsumer<LightmapRenderState, EnvironmentAttributeProbe> fill) {
		SeamLayout root = SeamLayout.of(level);
		SeamLayout current = SeamClient.layout;
		GRIDS.values().forEach(lighting -> lighting.ready = false);
		if (root == null || current == null) {
			return;
		}
		float own = SeamClient.IRIS && CubeShaderPatch.packInUse() ? CubeSky.orbit() : 1.0F;
		extractGrid(level, current, camera, fill, own);
		if (SeamClient.VOXY) {
			if (root != current) extractGrid(level, root, camera, fill, 1.0F);
			for (SeamLayout grid : root.grids()) {
				if (grid != current) extractGrid(level, grid, camera, fill, 1.0F);
			}
		}
	}

	private static void extractGrid(ClientLevel level, SeamLayout grid, LightmapRenderState camera,
		BiConsumer<LightmapRenderState, EnvironmentAttributeProbe> fill, float amount) {
		if (amount <= 0.0F) {
			return;
		}
		Lighting lighting = GRIDS.computeIfAbsent(grid, key -> new Lighting());
		for (int face = 0; face < FACES; face++) {
			if (lighting.probes[face] == null) {
				lighting.probes[face] = new EnvironmentAttributeProbe();
				lighting.states[face] = new LightmapRenderState();
			}
			EnvironmentAttributeProbe probe = lighting.probes[face];
			probe.tick(level, new Vec3(grid.offsetX(face) + 0.5, grid.surfaceY, 0.5));
			override = probe;
			LightmapRenderState state = lighting.states[face];
			try {
				fill.accept(state, probe);
			} finally {
				override = null;
			}
			Vector3fc sky = state.skyLightColor;
			Vector3fc ambient = state.ambientColor;
			if (!grid.hasAtmosphere() && grid.hasSpace()) {
				sky = neutral(sky);
				ambient = neutral(ambient);
			}
			state.skyFactor = Mth.lerp(amount, camera.skyFactor, state.skyFactor);
			state.skyLightColor = lerp(amount, camera.skyLightColor, sky);
			state.ambientColor = lerp(amount, camera.ambientColor, ambient);
			state.blockFactor = camera.blockFactor;
			state.blockLightTint = camera.blockLightTint;
			state.brightness = camera.brightness;
			state.darknessEffectScale = camera.darknessEffectScale;
			state.nightVisionEffectIntensity = camera.nightVisionEffectIntensity;
			state.nightVisionColor = camera.nightVisionColor;
			state.bossOverlayWorldDarkening = camera.bossOverlayWorldDarkening;
			state.needsUpdate = true;
		}
		lighting.ready = true;
		lighting.pending = true;
	}

	private static Vector3fc neutral(Vector3fc color) {
		float brightness = color.x() * 0.2126F + color.y() * 0.7152F + color.z() * 0.0722F;
		return new Vector3f(brightness);
	}

	private static Vector3fc lerp(float t, Vector3fc from, Vector3fc to) {
		return new Vector3f(Mth.lerp(t, from.x(), to.x()), Mth.lerp(t, from.y(), to.y()), Mth.lerp(t, from.z(), to.z()));
	}

	/**
	 * Called after a lightmap drew: copies it into its rows of {@link #stacked}, and after the one of the camera draws
	 * the lightmaps of the faces.
	 */
	public static void rendered(GpuTexture texture) {
		if (!ready()) {
			return;
		}
		var device = RenderSystem.getDevice();
		if (stacked == null) {
			stacked = device.createTexture("Cubism face lightmaps", GpuTexture.USAGE_COPY_DST | GpuTexture.USAGE_TEXTURE_BINDING,
				GpuFormat.RGBA8_UNORM, Lightmap.TEXTURE_SIZE, Lightmap.TEXTURE_SIZE * slot(FACES, 0), 1, 1);
			stackedView = device.createTextureView(stacked);
		}
		// The copy needs GlCommandEncoderMixin under OpenGL, which vanilla otherwise draws to a wrong place at an offset.
		if (rendering) {
			if (renderingGrid == SeamClient.layout) copyFace(texture, drawing);
		} else {
			copy(texture, 0);
		}
		render();
	}

	/**
	 * The light of an entity, a block entity or a particle at {@code x y z}, with what the shaders of vanilla need to
	 * blend it in {@link #stacked} as the terrain blends toward the diagonals (see TerrainShaderPatch), in the bits that
	 * the light leaves free. Over the sky light: its face, and whether the nearer edge in x and in z is the one at -x or
	 * -z. Over the block light and the top of the sky light: the weights of the faces across those two edges, 5 bits
	 * each. A shader pack reads the light of its own, so there it stays as it is. A light that vanilla packs again loses
	 * all this and takes the light of the camera.
	 */
	public static int tag(int lightCoords, double x, double y, double z) {
		return tagging() ? tagTerrain(lightCoords, x, y, z) : lightCoords;
	}

	/**
	 * The light of a vertex of the vanilla terrain, tagged as in {@link #tag}. The mesh keeps it from frame to frame, and a
	 * lightmap with one row reads only the light bits, so it is tagged whether or not the lightmaps of the faces are ready.
	 */
	public static int tagTerrain(int lightCoords, double x, double y, double z) {
		SeamLayout layout = SeamClient.layout;
		int bx = Mth.floor(x), bz = Mth.floor(z);
		if (layout == null || !layout.inRegion(bx, bz)) {
			return lightCoords;
		}
		int face = layout.faceIndexAt(bx);
		double lx = x - layout.offsetX(face), ly = y - layout.centerY;
		int xSide = lx >= 0 ? 0 : 1, zSide = z >= 0 ? 0 : 1;
		int wx = weight(layout, face, xSide, ly - Math.abs(lx)), wz = weight(layout, face, 2 + zSide, ly - Math.abs(z));
		return lightCoords & 0x00FF00FF | face + 1 << 24 | xSide << 27 | zSide << 28
			| wx << 8 | (wz & 7) << 13 | (wz >> 3) << 29;
	}

	/** The weight of the face across a side at {@code height} over the diagonal: {@link #WEIGHT_STEPS} for a half. */
	private static int weight(SeamLayout layout, int face, int side, double height) {
		if (height >= FaceLightBlend.WIDTH || neighbor(layout, face, side) < 0) {
			return 0;
		}
		return (int) Math.round((1.0 - Mth.clamp(height / FaceLightBlend.WIDTH, 0.0, 1.0)) * WEIGHT_STEPS);
	}

	/** The rows of {@link #stacked} where the lightmap of a face goes: its own, and the side of each face it is across. */
	private static void copyFace(GpuTexture texture, int face) {
		SeamLayout layout = SeamClient.layout;
		copy(texture, slot(face, 0));
		if (layout == null) {
			return;
		}
		for (int other = 0; other < FACES; other++) {
			for (int side = 0; side < 4; side++) {
				if (neighbor(layout, other, side) == face) {
					copy(texture, slot(other, side + 1));
				}
			}
		}
	}

	/** Slot 0 is the lightmap of the camera; then for each face its own and the ones across +X, -X, +Z and -Z. */
	private static int slot(int face, int part) {
		return 1 + face * 5 + part;
	}

	private static void copy(GpuTexture texture, int slot) {
		int size = Lightmap.TEXTURE_SIZE;
		RenderSystem.getDevice().createCommandEncoder().copyTextureToTexture(texture, stacked, 0, 0, slot * size, 0, 0, size, size);
	}

	private static boolean tagging() {
		return ready() && stackedView != null && !(SeamClient.IRIS && CubeShaderPatch.packInUse());
	}

	/** Set while vanilla prepares the entities, block entities and particles of a frame, which then get {@link #stacked}. */
	public static void preparingFeatures(boolean preparing) {
		features = preparing;
	}

	/** Draws each body's lightmaps after Minecraft draws the camera lightmap. */
	public static void render() {
		if (rendering) {
			return;
		}
		rendering = true;
		try {
			for (var entry : GRIDS.entrySet()) {
				Lighting lighting = entry.getValue();
				renderingGrid = entry.getKey();
				if (!lighting.ready || !lighting.pending) {
					continue;
				}
				for (int face = 0; face < FACES; face++) {
					if (lighting.maps[face] == null) {
						lighting.maps[face] = new Lightmap();
					}
					drawing = face;
					lighting.maps[face].render(lighting.states[face]);
				}
				lighting.pending = false;
			}
		} finally {
			rendering = false;
			renderingGrid = null;
		}
	}

	public static void setDrawingGrid(@Nullable SeamLayout grid) {
		drawingGrid = grid;
	}

	private static @Nullable SeamLayout currentGrid() {
		return drawingGrid == null ? SeamClient.layout : drawingGrid;
	}

	public static void clear() {
		for (Lighting lighting : GRIDS.values()) {
			for (Lightmap map : lighting.maps) {
				if (map != null) {
					map.close();
				}
			}
		}
		GRIDS.clear();
		if (stackedView != null) stackedView.close();
		if (stacked != null) stacked.close();
		stackedView = null;
		stacked = null;
		drawingGrid = null;
	}

	/** Blends the cloud layer toward the sky color of its own face. */
	public static int cloudColor(int face, int cameraColor, float partialTicks) {
		float orbit = CubeSky.orbit();
		Lighting lighting = GRIDS.get(SeamClient.layout);
		if (lighting == null || !lighting.ready || orbit <= 0.0F || face < 0 || face >= FACES) {
			return cameraColor;
		}
		Vector4fc own = lighting.probes[face].getValue(EnvironmentAttributes.CLOUD_COLOR, partialTicks);
		return ARGB.colorFromFloat(
			Mth.lerp(orbit, ARGB.alphaFloat(cameraColor), own.w()),
			Mth.lerp(orbit, ARGB.redFloat(cameraColor), own.x()),
			Mth.lerp(orbit, ARGB.greenFloat(cameraColor), own.y()),
			Mth.lerp(orbit, ARGB.blueFloat(cameraColor), own.z())
		);
	}

	public static boolean ready() {
		Lighting lighting = GRIDS.get(currentGrid());
		return lighting != null && lighting.ready;
	}

	/**
	 * The lightmaps of the faces across the +X, -X, +Z and -Z edges of a face in its storage frame, for the terrain
	 * shader to blend toward near the diagonals. A face without a lightmap gets {@code fallback}.
	 */
	public static GpuTextureView[] neighbors(int face, GpuTextureView fallback) {
		GpuTextureView[] views = {fallback, fallback, fallback, fallback};
		SeamLayout layout = currentGrid();
		Lighting lighting = GRIDS.get(layout);
		if (layout == null || lighting == null || !lighting.ready || face < 0 || face >= FACES) {
			return views;
		}
		int[] m = layout.rotation(face);
		int[][] sides = {{m[0], m[3], m[6]}, {-m[0], -m[3], -m[6]}, {m[2], m[5], m[8]}, {-m[2], -m[5], -m[8]}};
		for (int side = 0; side < 4; side++) {
			for (int other = 0; other < FACES; other++) {
				int[] n = layout.rotation(other);
				if (lighting.maps[other] != null && n[1] == sides[side][0] && n[4] == sides[side][1] && n[7] == sides[side][2]) {
					views[side] = lighting.maps[other].getTextureView();
				}
			}
		}
		return views;
	}

	/** The face across the +X, -X, +Z or -Z edge of a face in its storage frame, or -1. */
	private static int neighbor(SeamLayout layout, int face, int side) {
		int[] m = layout.rotation(face);
		int sign = side % 2 == 0 ? 1 : -1, column = side < 2 ? 0 : 2;
		for (int other = 0; other < FACES; other++) {
			int[] n = layout.rotation(other);
			if (n[1] == sign * m[column] && n[4] == sign * m[3 + column] && n[7] == sign * m[6 + column]) {
				return other;
			}
		}
		return -1;
	}

	public static GpuTextureView of(int face, GpuTextureView fallback) {
		var light = GRIDS.get(currentGrid());
		return light == null || !light.ready || face < 0 || face >= FACES || light.maps[face] == null
			? fallback : light.maps[face].getTextureView();
	}

	public static GpuTextureView view(GpuTextureView requested, GpuTextureView camera) {
		if (requested != camera) return requested;
		if (tagging() && (features || !SeamClient.SODIUM)) return stackedView;
		return SeamClient.SODIUM ? of(SeamFaces.working(), requested) : requested;
	}
}
