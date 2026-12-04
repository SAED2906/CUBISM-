package dev.cubism.client.render;

import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.cubism.client.SeamClient;
import dev.cubism.client.compat.sodium.SeamFaces;
import dev.cubism.cube.SeamLayout;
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
	private static boolean rendering;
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
		extractGrid(level, root, camera, fill, current == root ? CubeSky.orbit() : 1.0F);
		if (SeamClient.VOXY) {
			for (SeamLayout grid : root.grids()) {
				extractGrid(level, grid, camera, fill, grid == current ? CubeSky.orbit() : 1.0F);
			}
		} else if (current != root) {
			extractGrid(level, current, camera, fill, CubeSky.orbit());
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

	/** Draws each body's lightmaps after Minecraft draws the camera lightmap. */
	public static void render() {
		if (rendering) {
			return;
		}
		rendering = true;
		try {
			for (Lighting lighting : GRIDS.values()) {
				if (!lighting.ready || !lighting.pending) {
					continue;
				}
				for (int face = 0; face < FACES; face++) {
					if (lighting.maps[face] == null) {
						lighting.maps[face] = new Lightmap();
					}
					lighting.maps[face].render(lighting.states[face]);
				}
				lighting.pending = false;
			}
		} finally {
			rendering = false;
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

	/** The lightmap of the face that draws now, where the one of the camera is asked for. */
	public static GpuTextureView view(GpuTextureView requested, GpuTextureView camera) {
		Lighting lighting = GRIDS.get(currentGrid());
		if (lighting == null || !lighting.ready || requested != camera || !SeamClient.SODIUM) {
			return requested;
		}
		int face = SeamFaces.currentFace();
		return face < 0 || face >= FACES || lighting.maps[face] == null ? requested : lighting.maps[face].getTextureView();
	}
}
