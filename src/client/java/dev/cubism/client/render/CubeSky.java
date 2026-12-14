package dev.cubism.client.render;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.CommandEncoder;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.device.GpuDevice;
import net.minecraft.client.renderer.BindGroupLayouts;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.textures.FilterMode;
import com.mojang.renderpearl.api.textures.GpuTexture;
import com.mojang.renderpearl.api.textures.GpuTextureView;
import dev.cubism.time.CubeTime;
import dev.cubism.time.CubeTimeLevel;
import dev.cubism.client.SeamClient;
import dev.cubism.cube.CelestialBody;
import dev.cubism.cube.CelestialPose;
import dev.cubism.cube.CubePlanetMath;
import dev.cubism.cube.PlanetDefinition;
import dev.cubism.cube.SeamLayout;
import dev.cubism.cube.SolarPrimary;
import dev.cubism.cube.CelestialWorlds;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import net.minecraft.util.Mth;
import net.minecraft.world.attribute.EnvironmentAttributes;
import net.minecraft.world.phys.Vec3;
import org.joml.FrustumIntersection;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector2f;
import org.joml.Vector2fc;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.joml.Vector4f;
import org.joml.Vector4fc;
import org.jspecify.annotations.Nullable;
import java.util.Optional;

/**
 * The air of the cube: a shell around the rounded cube, thick at the ground and thin at the build limit. The shader
 * walks each view ray through the shell. Every bit of air on the ray has the vanilla sky and fog color of the time
 * that the sun gives it there, so the sky over a neighbor face shows the day or night of that face. Where the ray
 * leaves the shell, space with its stars shows through.
 *
 * <p>Vanilla tints the fog with the sunrise and sunset glow when the camera looks toward the sun. That look changes
 * with the face the camera is on, so here each bit of air gets the glow toward the sun on its own horizon.
 *
 * <p>The colors come from a table of the vanilla timeline over one day, sampled each frame at the camera, so biome
 * and weather change them as in vanilla. All state here is used on the render thread only.
 */
public final class CubeSky {
	private static final int TABLE_SIZE = 96;

	private static final RenderPipeline.Snippet SNIPPET = RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
		.withVertexShader(Identifier.fromNamespaceAndPath("cubism", "core/extended_air"))
		.withFragmentShader(Identifier.fromNamespaceAndPath("cubism", "core/extended_air"))
		.withBindGroupLayout(BindGroupLayouts.SAMPLER0)
		.withVertexBinding(0, DefaultVertexFormat.POSITION)
		.withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
		.withCull(false)
		.buildSnippet();
	/** Black space under the stars. */
	private static final RenderPipeline SPACE = RenderPipelines.register(
		RenderPipeline.builder(SNIPPET)
			.withLocation(Identifier.fromNamespaceAndPath("cubism", "pipeline/space"))
			.withShaderDefine("SPACE")
			.withColorTargetState(ColorTargetState.DEFAULT)
			.build()
	);
	/** The air over the stars. Its alpha is how much of the starlight the air hides. */
	private static final RenderPipeline AIR = RenderPipelines.register(
		RenderPipeline.builder(SNIPPET)
			.withLocation(Identifier.fromNamespaceAndPath("cubism", "pipeline/air"))
			.withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA))
			.build()
	);

	private static final RenderPipeline AIR_OFFSCREEN = RenderPipelines.register(
		RenderPipeline.builder(SNIPPET)
			.withLocation(Identifier.fromNamespaceAndPath("cubism", "pipeline/air_offscreen"))
			.withColorTargetState(new ColorTargetState(Optional.of(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA), GpuFormat.RGBA16_FLOAT, ColorTargetState.WRITE_ALL))
			.build()
	);
	private static final RenderPipeline AIR_BLIT = RenderPipelines.register(
		RenderPipeline.builder()
			.withLocation(Identifier.fromNamespaceAndPath("cubism", "pipeline/air_blit"))
			.withVertexShader(Identifier.withDefaultNamespace("core/screenquad"))
			.withFragmentShader(Identifier.fromNamespaceAndPath("cubism", "core/air_blit"))
			.withBindGroupLayout(BindGroupLayouts.GLOBALS)
			.withBindGroupLayout(BindGroupLayouts.IN_SAMPLER)
			.withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
			.withCull(false)
			.withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA))
			.build()
	);
	private static final Vector4f ZERO_CLEAR = new Vector4f(0.0F, 0.0F, 0.0F, 0.0F);

	private static final RenderPipeline SUN_GLOW = RenderPipelines.register(
		RenderPipeline.builder(SNIPPET)
			.withLocation(Identifier.fromNamespaceAndPath("cubism", "pipeline/sun_glow"))
			.withShaderDefine("SUN_GLOW")
			.withColorTargetState(new ColorTargetState(BlendFunction.ADDITIVE))
			.build()
	);

	private static @Nullable GpuBuffer box;
	private static @Nullable DynamicTexture table;
	private static @Nullable SeamLayout paletteLayout;
	private static long paletteTick = Long.MIN_VALUE;
	private static final AirTarget SURFACE_AIR = new AirTarget();
	private static final AirTarget ORBITAL_AIR = new AirTarget();
	private static @Nullable GpuTextureView pendingAir;
	private static int airFullWidth;
	private static int airFullHeight;
	// The colors of the table change at most once a tick. 96 times 4 attribute samples each frame were 7% of the
	// render thread (#19).
	private static long tableTick = Long.MIN_VALUE;
	private static float tableOrbit;
	private static @Nullable ClientLevel tableLevel;
	private static boolean active;
	private static boolean planetMeshesVisible = true;
	private static boolean atmosphereVisible = true;
	private static boolean hasAtmosphere;
	private static @Nullable SeamLayout cameraGrid;
	private static final Matrix4f FRAME = new Matrix4f();
	private static final Vector3f SUN = new Vector3f();
	private static final Vector3f AIR_SUN = new Vector3f();
	private static Vec3 spaceCamera = Vec3.ZERO;
	private static int skySeed;
	private static CelestialPose cameraPose = CelestialPose.IDENTITY;
	private static double orbitTicks;
	private static final Matrix4f AIR_FRAME = new Matrix4f();
	private static final Matrix4f LEVEL_PROJECTION = new Matrix4f();
	private static final Matrix4f SKY_CLIP = new Matrix4f();
	private static final Vector4f AIR_CORNER = new Vector4f();
	private static final Matrix4f PLANET_CLIP = new Matrix4f();
	private static final FrustumIntersection PLANET_FRUSTUM = new FrustumIntersection();
	private static final int SKY_SIDE_PLANES = FrustumIntersection.PLANE_MASK_NX | FrustumIntersection.PLANE_MASK_PX
		| FrustumIntersection.PLANE_MASK_NY | FrustumIntersection.PLANE_MASK_PY;
	private static @Nullable SeamLayout airGrid;
	private static float airOrbit;
	/** The air turns from the one of the face under the camera to the one of the whole planet over this height range. */
	private static final double ORBIT_START = 64.0;
	private static final double ORBIT_SPAN = 400.0;
	/** 0 on the ground, 1 well above the air: how much the sky is that of the planet seen from afar. */
	private static float orbit;
	/** The sky fog distance read at the middle of a face, the same wherever the camera is. */
	private static float planetSkyEnd = 1.0F;
	/** 0 below the top of the stratosphere, 1 {@link #FOG_CLEAR_SPAN} blocks above it or near the side limit to space: how far the weather is cleared. */
	private static float fogClear;
	/** Less than the height over the stratosphere where the camera goes to space (SeamLayout), which has no weather. */
	private static final double FOG_CLEAR_SPAN = 20.0;
	private static double sq(double v) {
		return v * v;
	}
	private static float starMax;

	private static @Nullable Matrix3f celestial;
	private static final Matrix3f TILT = new Matrix3f();
	private static final Vector3f SURFACE_UP = new Vector3f(0.0F, 1.0F, 0.0F);
	private static final Matrix4f CUBE_FROM_FEET = new Matrix4f();
	private static final Vector3f LAST_CUBE_CAMERA = new Vector3f();
	private static final Vector2f PLANE_SCROLL = new Vector2f();
	private static final Vector3f VIEW_UP = new Vector3f(0.0F, 1.0F, 0.0F);
	private static boolean cubeLevel;
	private static float core;
	/** The sky color of the full day at the camera, the brightest of the day. */
	private static final Vector3f DAY_SKY = new Vector3f();
	/** The brightest channel of {@link #DAY_SKY}. */
	private static float daySkyMax = 1.0E-4F;
	private static float centerY;

	private CubeSky() {}

	/** The sky frame in the camera face from the last extract, whose columns are the side, the sun and the axis of the sun. */
	public static @Nullable Matrix3f celestial() {
		return celestial;
	}

	/**
	 * The sky frame for shader packs that place the sun around +Y of the face frame. That up turns a quarter turn at an
	 * edge, so the frame is tilted until the surface normal under the camera is +Y. The elevation of the sun then agrees
	 * with the local time, but the sun turns in view where the camera crosses an edge.
	 */
	public static @Nullable Matrix3f tiltedCelestial() {
		return celestial == null ? null : new Matrix3f(TILT).mul(celestial);
	}

	/** How far along the ground the shadow map of a pack reaches at most, past the farthest shadow distance of the presets. */
	private static final float SHADOW_REACH = 256.0F;
	private static final float REACH_STEP = 8.0F;
	private static final int REACH_DIRECTIONS = 8;

	/**
	 * Which light a patched shader pack casts its one shadow map from: +1 for the sun, -1 for the moon opposite it. The pack
	 * lights each point by its own time of day, and a point lit by the other light than the map reads no shadows. Sunlight
	 * without shadows is a harsh glare, while moonlight without them hardly shows. So the map stays with the sun while any
	 * ground within its reach is lit by the sun. Near an edge that is ground on the next face, which can have day while
	 * the camera has night.
	 */
	public static float shadowLightSign() {
		if (celestial == null) {
			return 1.0F;
		}
		Vector3f sun = celestial.getColumn(1, new Vector3f());
		Vector3f axis = celestial.getColumn(2, new Vector3f());
		if (packLightIsSun(sun, axis, SURFACE_UP)) {
			return 1.0F;
		}
		// Walk away from the camera over the rounded shell at the height of the camera, in the directions around it.
		Matrix3f cubeFromFace = CUBE_FROM_FEET.get3x3(new Matrix3f());
		Matrix3f faceFromCube = new Matrix3f(cubeFromFace).transpose();
		Vector3f camera = CUBE_FROM_FEET.getTranslation(new Vector3f());
		Vector3f up = cubeFromFace.transform(new Vector3f(SURFACE_UP));
		float height = Math.max(camera.distance(clampToCore(camera)), 1.0F);
		Vector3f first = up.cross(Math.abs(up.y) < 0.9F ? new Vector3f(0.0F, 1.0F, 0.0F) : new Vector3f(1.0F, 0.0F, 0.0F), new Vector3f()).normalize();
		Vector3f second = up.cross(first, new Vector3f());
		Vector3f point = new Vector3f();
		Vector3f direction = new Vector3f();
		Vector3f normal = new Vector3f();
		Vector3f faceNormal = new Vector3f();
		for (int i = 0; i < REACH_DIRECTIONS; i++) {
			double angle = i * 2.0 * Math.PI / REACH_DIRECTIONS;
			point.set(camera);
			direction.set(first).mul((float) Math.cos(angle)).fma((float) Math.sin(angle), second);
			for (float walked = REACH_STEP; walked <= SHADOW_REACH; walked += REACH_STEP) {
				point.fma(REACH_STEP, direction);
				Vector3f base = clampToCore(point);
				normal.set(point).sub(base).normalize();
				point.set(base).fma(height, normal);
				direction.fma(-direction.dot(normal), normal).normalize();
				if (packLightIsSun(sun, axis, faceFromCube.transform(normal, faceNormal))) {
					return 1.0F;
				}
			}
		}
		return -1.0F;
	}

	private static Vector3f clampToCore(Vector3f point) {
		return new Vector3f(Mth.clamp(point.x, -core, core), Mth.clamp(point.y, -core, core), Mth.clamp(point.z, -core, core));
	}

	/**
	 * Whether the pack lights ground with this up by the sun rather than the moon, in the face frame of the camera. It
	 * takes the time of day as cubismSunAngle and the timeAngle of the pack do. The pack turns its light over about 12
	 * degrees past sunset and before sunrise, not at the horizon.
	 */
	private static boolean packLightIsSun(Vector3f sun, Vector3f axis, Vector3f up) {
		double axial = axis.dot(up);
		double local = Math.acos(Mth.clamp(sun.dot(up) / Math.max(Math.sqrt(Math.max(1.0 - axial * axial, 0.0)), 0.5), -1.0, 1.0));
		if (sun.dot(axis.cross(up, new Vector3f())) < 0.0F) {
			local = -local;
		}
		double d = Mth.frac(local / (2.0 * Math.PI));
		double sunAngle = Mth.frac((2.0 * d + 0.5 - Math.cos(d * Math.PI) * 0.5) / 3.0 + 0.25);
		double tAmin = Mth.frac(sunAngle - 0.033333333);
		double tAlin = tAmin < 0.433333333 ? tAmin * 1.15384615385 : tAmin * 0.882352941176 + 0.117647058824;
		double hA = tAlin > 0.5 ? 1.0 : 0.0;
		double tAfrc = Mth.frac(tAlin * 2.0);
		double tAfrs = tAfrc * tAfrc * (3.0 - 2.0 * tAfrc);
		double tAmix = hA < 0.5 ? 0.3 : -0.1;
		double timeAngle = (tAfrc * (1.0 - tAmix) + tAfrs * tAmix + hA) * 0.5;
		return timeAngle < 0.5325 || timeAngle > 0.9675;
	}

	public static void setCelestial(@Nullable Matrix3f frame) {
		celestial = frame;
	}

	/** The unit surface normal under the camera, in the face frame of the camera. */
	public static Vector3f surfaceUp() {
		return SURFACE_UP;
	}

	/**
	 * Sets the surface normal at a point of the camera face. It is set in every level, also where the cube has no sun,
	 * as the Nether shaders read it. Off the cube it is straight up.
	 */
	public static void setSurfaceUp(@Nullable SeamLayout layout, Vec3 body) {
		if (layout == null) {
			SURFACE_UP.set(0.0F, 1.0F, 0.0F);
			return;
		}
		double[] up = CubeTime.surfaceNormal(layout, body.x, body.y, body.z);
		SURFACE_UP.set((float) up[0], (float) up[1], (float) up[2]).normalize();
	}

	/**
	 * Sets the turn from the frame of the camera face to the one of the cube, the camera in the cube frame, and the up of
	 * the view. It is set in every cube level, as the Nether shaders read it.
	 */
	public static void setCubeFrame(SeamLayout layout, Vec3 camera, Vector3fc viewUp) {
		cubeLevel = true;
		VIEW_UP.set(viewUp);
		int face = layout.regionOfX(Mth.floor(camera.x));
		int[] m = layout.rotation(face);
		FRAME.identity();
		for (int row = 0; row < 3; row++) {
			for (int column = 0; column < 3; column++) {
				FRAME.setRowColumn(row, column, m[row * 3 + column]);
			}
		}
		// About the center of the cube, which is the center of a block (see CubeTime.surfaceNormal).
		double x = camera.x - layout.offsetX(face) - 0.5;
		double y = camera.y - layout.offsetY(face) - 0.5;
		double z = camera.z - layout.offsetZ(face) - 0.5;
		Vector3f cube = new Vector3f((float) (m[0] * x + m[1] * y + m[2] * z), (float) (m[3] * x + m[4] * y + m[5] * z), (float) (m[6] * x + m[7] * y + m[8] * z));
		FRAME.setColumn(3, new Vector4f(cube, 1.0F));
		CUBE_FROM_FEET.set(FRAME);
		// The step of the camera, in the frame turned so that the up of the view is y. That frame turns smoothly over an
		// edge, while the frame of the camera face turns at once at a crossing. A jump of a teleport does not count.
		Vector3f step = cube.sub(LAST_CUBE_CAMERA, new Vector3f());
		if (step.lengthSquared() < 16.0F * 16.0F) {
			FRAME.get3x3(new Matrix3f()).transpose().transform(step);
			new Quaternionf().rotationTo(VIEW_UP, new Vector3f(0.0F, 1.0F, 0.0F)).transform(step);
			PLANE_SCROLL.add(step.x, step.z);
		}
		LAST_CUBE_CAMERA.set(cube);
	}

	/**
	 * How far the camera went over the ground, in the frame turned so that the up of the view is y. Effects of a shader
	 * pack that lie on a plane over the camera scroll with it in place of the x and z of the camera, which jump at a
	 * crossing.
	 */
	public static Vector2fc planeScroll() {
		return PLANE_SCROLL;
	}

	/**
	 * The up of the view in the face frame of the camera, as the edge camera turns it over an edge. The plane effects lie
	 * under it, so that they turn with the ground the view shows. The up of the time of day turns over a much wider band.
	 */
	public static Vector3fc viewUp() {
		return VIEW_UP;
	}

	/** True in every level of the cube, the Nether too, from the last frame. */
	public static boolean cubeLevel() {
		return cubeLevel;
	}

	/** Off the cube the plane is the flat ground, and the scroll is the x and z of the camera, as the pack has them. */
	public static void setFlatScroll(Vec3 camera) {
		cubeLevel = false;
		VIEW_UP.set(0.0F, 1.0F, 0.0F);
		PLANE_SCROLL.set((float) camera.x, (float) camera.z);
		// The next cube level starts from a jump, which does not count.
		LAST_CUBE_CAMERA.set(Float.MAX_VALUE);
	}

	/** Takes a position relative to the camera in the face frame of the camera to cube coordinates about the center. */
	public static Matrix4f cubeFromFeet() {
		return CUBE_FROM_FEET;
	}

	/** Half the size of the box whose rounded shells are the levels of equal height over the cube. */
	public static float core() {
		return core;
	}

	public static float centerY() {
		return centerY;
	}

	/** Loads the class, so that the pipelines are registered before the shaders compile. */
	public static void init() {}

	public static boolean active() {
		return active;
	}

	public static boolean hasAtmosphere() {
		return hasAtmosphere;
	}

	public static boolean customSky() {
		return !hasAtmosphere || atmosphereVisible;
	}

	public static boolean atmosphereVisible() {
		return atmosphereVisible;
	}

	public static void setAtmosphereVisible(boolean visible) {
		atmosphereVisible = visible;
	}

	public static boolean planetMeshesVisible() {
		return planetMeshesVisible;
	}

	public static void setPlanetMeshesVisible(boolean visible) {
		planetMeshesVisible = visible;
	}

	/** The brightest sky color in the current palette. */
	public static Vector3fc daySky() {
		return DAY_SKY;
	}

	/** 0 on the ground, 1 well above the air: how far the camera is into orbit. */
	public static float orbit() {
		return orbit;
	}

	public static float fogClear() {
		return fogClear;
	}

	/** The direction toward the sun in the cube frame. */
	public static Vector3fc sun() {
		return SUN;
	}

	public static float starMax() {
		return starMax;
	}

	private static void fillTable(ClientLevel level, CubeTime.State time, DynamicTexture texture, Vec3 sample, Vec3 planet) {
		float maxStars = 0.0F;
		float maxSky = 1.0E-4F;
		for (int i = 0; i < TABLE_SIZE; i++) {
			// The middle of the texel, where the linear filter of the shaders gives it in full. From its start, a reading of
			// the table lagged vanilla by half a texel, which is not the same at the mirrored times of the dawn and the dusk.
			long sampleTicks = (2L * i + 1) * CubeTime.DAY_TICKS / (2 * TABLE_SIZE);
			Vector3fc sky = time.sampleAt(sampleTicks, () -> level.environmentAttributes().getValue(EnvironmentAttributes.SKY_COLOR, sample, null));
			Vector3fc fog = time.sampleAt(sampleTicks, () -> level.environmentAttributes().getValue(EnvironmentAttributes.FOG_COLOR, sample, null));
			float stars = time.sampleAt(sampleTicks, () -> level.environmentAttributes().getValue(EnvironmentAttributes.STAR_BRIGHTNESS, sample, null));
			Vector4fc glow = time.sampleAt(sampleTicks, () -> level.environmentAttributes().getValue(EnvironmentAttributes.SUNRISE_SUNSET_COLOR, sample, null));
			if (orbit > 0.0F) {
				// The colors of a biome belong to the ground under the camera. The planet seen from afar has one set, read
				// at the same place whatever the camera is over, or the whole sky changes where the camera crosses a biome.
				Vector3fc planetSky = time.sampleAt(sampleTicks, () -> level.environmentAttributes().getValue(EnvironmentAttributes.SKY_COLOR, planet, null));
				Vector3fc planetFog = time.sampleAt(sampleTicks, () -> level.environmentAttributes().getValue(EnvironmentAttributes.FOG_COLOR, planet, null));
				float planetStars = time.sampleAt(sampleTicks, () -> level.environmentAttributes().getValue(EnvironmentAttributes.STAR_BRIGHTNESS, planet, null));
				Vector4fc planetGlow = time.sampleAt(sampleTicks, () -> level.environmentAttributes().getValue(EnvironmentAttributes.SUNRISE_SUNSET_COLOR, planet, null));
				sky = new Vector3f(sky).lerp(planetSky, orbit);
				fog = new Vector3f(fog).lerp(planetFog, orbit);
				stars = Mth.lerp(orbit, stars, planetStars);
				glow = new org.joml.Vector4f(glow).lerp(planetGlow, orbit);
			}
			texture.getPixels().setPixel(i, 0, ARGB.colorFromFloat(stars, sky.x(), sky.y(), sky.z()));
			texture.getPixels().setPixel(i, 1, ARGB.colorFromFloat(1.0F, fog.x(), fog.y(), fog.z()));
			texture.getPixels().setPixel(i, 2, ARGB.colorFromFloat(glow.w(), glow.x(), glow.y(), glow.z()));
			maxStars = Math.max(maxStars, stars);
			float brightest = Math.max(sky.x(), Math.max(sky.y(), sky.z()));
			if (brightest > maxSky) {
				maxSky = brightest;
				DAY_SKY.set(sky);
			}
		}
		texture.upload();
		starMax = Math.max(maxStars, 0.01F);
		daySkyMax = maxSky;
	}

	/**
	 * Samples the colors of the day and the position of the camera and the sun for the next frame. The local time and
	 * the up come from the body center, the same point as the attribute probe of the camera (see CameraMixin).
	 */
	public static void extract(ClientLevel level, Vec3 camera, Vec3 body, double ticks, double flightTicks) {
		SeamLayout layout = SeamLayout.at(level, Mth.floor(camera.x), Mth.floor(camera.z));
		CubeTime.State time = ((CubeTimeLevel) level).cubism$cubeTime();
		cameraGrid = layout;
		skySeed = level.dimension().identifier().toString().hashCode();
		active = layout != null && time != null;
		if (!active) {
			return;
		}
		PlanetView.beginFrame();
		hasAtmosphere = layout.hasAtmosphere();
		orbitTicks = flightTicks;
		cameraPose = layout.pose(orbitTicks);
		// A shader pack reads the columns below the atmosphere even on the ground.
		if (hasAtmosphere && SeamClient.IRIS && dev.cubism.client.compat.iris.CubeShaderPatch.packInUse()) {
			PlanetView.prepare(layout);
		}
		double[] up = CubeTime.surfaceNormal(layout, body.x, body.y, body.z);
		SURFACE_UP.set((float) up[0], (float) up[1], (float) up[2]).normalize();
		TILT.rotation(new org.joml.Quaternionf().rotationTo(SURFACE_UP, new Vector3f(0.0F, 1.0F, 0.0F)));
		core = layout.radius - layout.edgeRounding();
		centerY = layout.centerY;

		int face = layout.regionOfX(Mth.floor(camera.x));
		int[] m = layout.rotation(face);
		FRAME.identity();
		for (int row = 0; row < 3; row++) {
			for (int column = 0; column < 3; column++) {
				FRAME.setRowColumn(row, column, m[row * 3 + column]);
			}
		}
		// About the center of the cube, which is the center of a block (see CubeTime.surfaceNormal).
		double x = camera.x - layout.offsetX(face) - 0.5;
		double y = camera.y - layout.offsetY(face) - 0.5;
		double z = camera.z - layout.offsetZ(face) - 0.5;
		// The fog of vanilla at the camera follows the local time there, which the shader needs to match the horizon.
		long cameraTicks = Math.floorMod((long) ticks + CubeTime.offsetTicks(layout, body.x, body.y, body.z, orbitTicks, ticks), CubeTime.DAY_TICKS);
		double cubeX = m[0] * x + m[1] * y + m[2] * z;
		double cubeY = m[3] * x + m[4] * y + m[5] * z;
		double cubeZ = m[6] * x + m[7] * y + m[8] * z;
		FRAME.setColumn(3, new Vector4f((float) cubeX, (float) cubeY, (float) cubeZ, cameraTicks));
		// How high the camera is over the rounded cube, from cloud height to well past the top of the air.
		double over = Math.sqrt(sq(cubeX - Math.clamp(cubeX, -core, core)) + sq(cubeY - Math.clamp(cubeY, -core, core))
			+ sq(cubeZ - Math.clamp(cubeZ, -core, core))) - layout.edgeRounding() - ORBIT_START;
		orbit = Mth.smoothstep(Mth.clamp((float) (over / ORBIT_SPAN), 0.0F, 1.0F));
		double airTop = layout.stratosphereTop() - layout.radius;
		if (layout.isCompanion() && layout.atmosphere() != null) {
			airTop = layout.atmosphere().height();
		}
		double aboveAir = over + ORBIT_START - airTop;
		// Near an edge an entity moves to space by its side distance, before it is over the stratosphere.
		double ax = Math.abs(cubeX);
		double ay = Math.abs(cubeY);
		double az = Math.abs(cubeZ);
		double side = Math.max(Math.min(ax, ay), Math.min(Math.max(ax, ay), az));
		double toSide = side - layout.sideSpaceLevel() + 4.0 + FOG_CLEAR_SPAN;
		fogClear = Mth.smoothstep(Mth.clamp((float) (Math.max(aboveAir, toSide) / FOG_CLEAR_SPAN), 0.0F, 1.0F));
		if (!hasAtmosphere) {
			orbit = 1.0F;
			fogClear = 1.0F;
		}
		CUBE_FROM_FEET.set(FRAME).m33(1.0F);
		spaceCamera = cameraPose.toSpace(new Vec3(cubeX, cubeY, cubeZ));
		setSun(SUN, cameraPose, layout);

		// The atmospheric shell stays at its body's origin when the camera changes storage frames.
		SeamLayout earth = SeamLayout.clientOverworld();
		airGrid = layout.hasAtmosphere() ? layout : earth;
		if (airGrid == null || !atmosphereVisible) {
			return;
		}
		CelestialPose airPose = airGrid.pose(orbitTicks);
		Vec3 cameraInAir = airPose.toLocal(cameraPose.toSpace(new Vec3(cubeX, cubeY, cubeZ)));
		AIR_FRAME.set(bodyFrame(airPose, cameraInAir));
		setSun(AIR_SUN, airPose, airGrid);
		airOrbit = airGrid == layout ? orbit : 1.0F;
		if (paletteLayout != airGrid || paletteTick != level.getGameTime()) {
			Vec3 planet = new Vec3(airGrid.offsetX(0) + 0.5, airGrid.surfaceY, 0.5);
			Vec3 sample = airOrbit >= 1.0F ? planet : airGrid.ownerStorage(camera);
			updatePalette(time, level, sample, planet);
			planetSkyEnd = level.environmentAttributes().getValue(EnvironmentAttributes.SKY_FOG_END_DISTANCE, planet, null);
			paletteLayout = airGrid;
			paletteTick = level.getGameTime();
		}
	}

	public static double orbitTicks() {
		return orbitTicks;
	}

	private static Matrix4f bodyFrame(CelestialPose pose, Vec3 local) {
		return pose.localFrom(cameraPose).mul(FRAME)
			.setColumn(3, new Vector4f((float) local.x, (float) local.y, (float) local.z, FRAME.m33()));
	}

	private static void setSun(Vector3f result, CelestialPose pose, SeamLayout layout) {
		Vec3 direction = pose.toLocalDirection(CubeTime.sunDirection(layout, orbitTicks));
		result.set(direction.x, direction.y, direction.z);
	}

	private record SkySample(Vector3fc sky, Vector3fc fog, float stars, Vector4fc glow) {
		private static SkySample read(ClientLevel level, Vec3 position) {
			var attributes = level.environmentAttributes();
			return new SkySample(
				attributes.getValue(EnvironmentAttributes.SKY_COLOR, position, null),
				attributes.getValue(EnvironmentAttributes.FOG_COLOR, position, null),
				attributes.getValue(EnvironmentAttributes.STAR_BRIGHTNESS, position, null),
				attributes.getValue(EnvironmentAttributes.SUNRISE_SUNSET_COLOR, position, null)
			);
		}

		private SkySample blend(SkySample planet, float amount) {
			return new SkySample(new Vector3f(this.sky).lerp(planet.sky, amount),
				new Vector3f(this.fog).lerp(planet.fog, amount), Mth.lerp(amount, this.stars, planet.stars),
				new Vector4f(this.glow).lerp(planet.glow, amount));
		}
	}

	private static void updatePalette(CubeTime.State time, ClientLevel level, Vec3 sample, Vec3 planet) {
		DynamicTexture texture = skyTexture();
		NativeImage pixels = texture.getPixels();
		boolean changed = false;
		float maxStars = 0.0F;
		float maxSky = 1.0E-4F;
		boolean blendPlanet = airOrbit > 0.0F && airOrbit < 1.0F;
		for (int i = 0; i < TABLE_SIZE; i++) {
			long sampleTicks = (2L * i + 1) * CubeTime.DAY_TICKS / (2 * TABLE_SIZE);
			SkySample colors = time.sampleAt(sampleTicks, () -> {
				SkySample cameraColors = SkySample.read(level, sample);
				return blendPlanet ? cameraColors.blend(SkySample.read(level, planet), airOrbit) : cameraColors;
			});
			Vector3fc sky = colors.sky();
			Vector3fc fog = colors.fog();
			Vector4fc glow = colors.glow();
			changed |= setPalettePixel(pixels, i, 0, ARGB.colorFromFloat(colors.stars(), sky.x(), sky.y(), sky.z()));
			changed |= setPalettePixel(pixels, i, 1, ARGB.colorFromFloat(1.0F, fog.x(), fog.y(), fog.z()));
			changed |= setPalettePixel(pixels, i, 2, ARGB.colorFromFloat(glow.w(), glow.x(), glow.y(), glow.z()));
			maxStars = Math.max(maxStars, colors.stars());
			float brightest = Math.max(sky.x(), Math.max(sky.y(), sky.z()));
			if (brightest > maxSky) {
				maxSky = brightest;
				DAY_SKY.set(sky);
			}
		}
		if (changed) {
			texture.upload();
		}
		starMax = Math.max(maxStars, 0.01F);
	}

	private static boolean setPalettePixel(NativeImage pixels, int column, int row, int color) {
		if (pixels.getPixel(column, row) == color) {
			return false;
		}
		pixels.setPixel(column, row, color);
		return true;
	}

	/** Runs before SkyRenderer opens its pass. Loading a texture or uploading a finished mesh submits commands. */
	public static void prepareRender() {
		skyTexture();
		if (box == null || box.isClosed()) {
			box = buildBox();
		}
		if (CelestialWorlds.SUN != null) {
			SolarView.prepare(CelestialWorlds.SUN.radius());
		}
		if (planetMeshesVisible && cameraGrid != null) {
			SeamLayout root = cameraGrid.systemRoot();
			prepareBodyMesh(root);
			for (SeamLayout grid : root.grids()) {
				prepareBodyMesh(grid);
			}
			if (cameraGrid != root && !root.grids().contains(cameraGrid)) {
				prepareBodyMesh(cameraGrid);
			}
		}
	}

	private static void prepareBodyMesh(SeamLayout layout) {
		var rings = rings(layout);
		if (rings != null) {
			PlanetRings.prepare(rings);
		}
		if (layout == cameraGrid) {
			Vec3 local = cameraPose.toLocal(spaceCamera);
			double altitude = layout.terrainDistance(local.x, local.y, local.z);
			// The main terrain completely covers this body's backdrop on the ground. Warm it before the fade starts.
			if (altitude < (SeamClient.VOXY ? 96 : 8)) {
				return;
			}
		}
		PlanetView.prepareMesh(layout);
	}

	/** Draws the seeded star field in the inertial frame before the atmosphere. */
	public static void renderSpace(RenderPass renderPass) {
		var skyFrame = CelestialPose.IDENTITY.localFrom(cameraPose).mul(FRAME);
		draw(renderPass, SPACE, "Procedural night sky", skyFrame, new Vector4f(skySeed & 4095, Math.min(1.0F, 2.0F * starMax()), NovaSky.remnant(), NovaSky.flash()), SUN);
	}

	public static void renderExpedition(RenderPass pass) {
		draw(pass, SPACE, "Expedition sky", new Matrix4f(), new Vector4f(NovaSky.expeditionSeed(), 1, 0, -1 - NovaSky.stellarPhase()), SUN);
	}

	private static void renderSolarGlow(RenderPass pass, SolarPrimary sun, float exposure, float visibility) {
		Vec3 faceDirection = cameraPose.toLocalDirection(spaceCamera.reverse().normalize());
		Vector3f ray = new Matrix3f(FRAME).transpose().transform((float) faceDirection.x, (float) faceDirection.y,
			(float) faceDirection.z, new Vector3f());
		float size = (float) (sun.radius() / Math.max(sun.radius(), spaceCamera.length()));
		draw(pass, SUN_GLOW, "Solar glare", FRAME, new Vector4f(size, exposure, visibility, 0.0F), ray);
	}

	/** Captures the projection actually uploaded by GameRenderer, including view effects. */
	public static void setLevelProjection(Matrix4f projection) {
		LEVEL_PROJECTION.set(projection);
	}

	private static final class AirTarget {
		private @Nullable GpuTextureView view;

		GpuTextureView get(int width, int height) {
			if (this.view == null || this.view.isClosed() || this.view.texture().isClosed()) {
				this.close();
				GpuDevice device = RenderSystem.getDevice();
				GpuTexture texture = device.createTexture(
					"Cube air lowres",
					GpuTexture.USAGE_RENDER_ATTACHMENT | GpuTexture.USAGE_TEXTURE_BINDING,
					GpuFormat.RGBA16_FLOAT,
					width, height, 1, 1
				);
				try {
					this.view = device.createTextureView(texture);
				} catch (RuntimeException | Error error) {
					texture.close();
					throw error;
				}
			}
			return this.view;
		}

		void close() {
			if (this.view != null) {
				GpuTexture texture = this.view.texture();
				this.view.close();
				texture.close();
				this.view = null;
			}
		}
	}

	public static void renderAirOffscreen(int fullWidth, int fullHeight) {
		pendingAir = null;
		if (!active || !atmosphereVisible || cameraGrid == null || table == null || fullWidth <= 0 || fullHeight <= 0) {
			return;
		}
		if (airFullWidth != fullWidth || airFullHeight != fullHeight) {
			closeOffscreenAir();
			airFullWidth = fullWidth;
			airFullHeight = fullHeight;
		}
		// A player crossing the quality threshold can reuse both targets without reallocating GPU textures.
		boolean orbital = orbit > 0.1F;
		int scale = orbital ? 2 : 4;
		int w = (fullWidth + scale - 1) / scale;
		int h = (fullHeight + scale - 1) / scale;
		GpuTextureView view = (orbital ? ORBITAL_AIR : SURFACE_AIR).get(w, h);
		CommandEncoder encoder = RenderSystem.getDevice().createCommandEncoder();
		try (RenderPass pass = encoder.createRenderPass(() -> "Cube air lowres", view, Optional.of(ZERO_CLEAR))) {
			drawAtmospheres(pass, AIR_OFFSCREEN, w, h);
		}
		pendingAir = view;
	}

	public static void clearOffscreenAir() {
		pendingAir = null;
	}

	public static void closeOffscreenAir() {
		pendingAir = null;
		SURFACE_AIR.close();
		ORBITAL_AIR.close();
		airFullWidth = 0;
		airFullHeight = 0;
	}

	/** Draws the air over the space and stars. */
	public static void renderAir(RenderPass renderPass) {
		GpuTextureView view = pendingAir;
		if (view != null) {
			pendingAir = null;
			renderPass.pushDebugGroup(() -> "Cube air blit");
			renderPass.setPipeline(RenderSystem.getCompiledPipeline(AIR_BLIT));
			RenderSystem.bindDefaultUniforms(renderPass);
			renderPass.setUniform("InSampler", view, RenderSystem.getSamplerCache().getClampToEdge(FilterMode.LINEAR));
			renderPass.draw(3, 1, 0, 0);
			renderPass.popDebugGroup();
			return;
		}
		var target = Minecraft.getInstance().gameRenderer.mainRenderTarget();
		drawAtmospheres(renderPass, AIR, target.width, target.height);
	}

	private static void drawAtmospheres(RenderPass renderPass, RenderPipeline pipeline, int targetWidth, int targetHeight) {
		if (!atmosphereVisible || cameraGrid == null) {
			return;
		}
		SeamLayout root = cameraGrid.systemRoot();
		SKY_CLIP.set(LEVEL_PROJECTION).mul(RenderSystem.getModelViewStack());
		// Clipping a directional sky box assumes the projection has no screen-space translation.
		boolean boundAir = !SeamClient.IRIS
			&& SKY_CLIP.m30() == 0 && SKY_CLIP.m31() == 0 && SKY_CLIP.m33() == 0;
		var distant = java.util.stream.Stream.concat(java.util.stream.Stream.of(root), root.grids().stream())
			.filter(grid -> grid != airGrid && grid.atmosphere() != null)
			.sorted(java.util.Comparator.comparingDouble((SeamLayout grid) ->
				grid.pose(orbitTicks).center().distanceToSqr(spaceCamera)).reversed()).toList();
		for (SeamLayout grid : distant) {
			CelestialPose pose = grid.pose(orbitTicks);
			Vector3f sun = new Vector3f();
			setSun(sun, pose, grid);
			drawAtmosphere(renderPass, pipeline, grid, bodyFrame(pose, pose.toLocal(spaceCamera)), 1.0F, sun, boundAir, targetWidth, targetHeight);
		}
		if (airGrid != null && airGrid.atmosphere() != null) {
			drawAtmosphere(renderPass, pipeline, airGrid, AIR_FRAME, airOrbit, AIR_SUN, boundAir, targetWidth, targetHeight);
		}
	}

	private static void drawAtmosphere(RenderPass pass, RenderPipeline pipeline, SeamLayout grid, Matrix4f frame, float orbit, Vector3f sun,
		boolean boundAir, int targetWidth, int targetHeight) {
		var air = java.util.Objects.requireNonNull(grid.atmosphere());
		float extent = grid.radius + air.height();
		// The ray marcher integrates only within this box. Restrict distant draws to its projected bounds.
		int scissor = boundAir ? boundAtmosphere(pass, frame, extent + 2.0F, targetWidth, targetHeight) : 0;
		if (scissor < 0) {
			return;
		}
		try {
			// The shader uses the first three columns as a mat3. Their final components hold shell settings.
			var params = new Matrix4f(frame).m03(air.color()).m13(air.density()).m23(air.height());
			draw(pass, pipeline, "Cube air", params, new Vector4f(grid.radius, grid.edgeRounding(), orbit, planetSkyEnd), sun);
		} finally {
			if (scissor > 0) {
				pass.disableScissor();
			}
		}
	}

	/** Returns -1 for invisible air, 0 for a full draw, and 1 when a scissor was set. */
	private static int boundAtmosphere(RenderPass pass, Matrix4f frame, float extent, int targetWidth, int targetHeight) {
		float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY;
		float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;
		int front = 0;
		for (int corner = 0; corner < 8; corner++) {
			float x = ((corner & 1) == 0 ? -extent : extent) - frame.m30();
			float y = ((corner & 2) == 0 ? -extent : extent) - frame.m31();
			float z = ((corner & 4) == 0 ? -extent : extent) - frame.m32();
			// Transpose the shader's orthonormal face-to-body rotation to project back into the face frame.
			SKY_CLIP.transform(AIR_CORNER.set(
				frame.m00() * x + frame.m01() * y + frame.m02() * z,
				frame.m10() * x + frame.m11() * y + frame.m12() * z,
				frame.m20() * x + frame.m21() * y + frame.m22() * z, 0.0F));
			if (AIR_CORNER.w <= 0.0F) {
				continue;
			}
			front++;
			float screenX = AIR_CORNER.x / AIR_CORNER.w;
			float screenY = AIR_CORNER.y / AIR_CORNER.w;
			minX = Math.min(minX, screenX);
			minY = Math.min(minY, screenY);
			maxX = Math.max(maxX, screenX);
			maxY = Math.max(maxY, screenY);
		}
		if (front != 8) {
			// A box that straddles the eye plane can cover pixels outside its projected corners.
			return front == 0 ? -1 : 0;
		}
		int left = Mth.floor(Mth.clamp((minX * 0.5F + 0.5F) * targetWidth - 2, 0, targetWidth));
		int bottom = Mth.floor(Mth.clamp((minY * 0.5F + 0.5F) * targetHeight - 2, 0, targetHeight));
		int right = Mth.ceil(Mth.clamp((maxX * 0.5F + 0.5F) * targetWidth + 2, 0, targetWidth));
		int top = Mth.ceil(Mth.clamp((maxY * 0.5F + 0.5F) * targetHeight + 2, 0, targetHeight));
		if (left >= right || bottom >= top) {
			return -1;
		}
		if (left == 0 && right == targetWidth && bottom == 0 && top == targetHeight) {
			return 0;
		}
		pass.enableScissor(left, bottom, right - left, top - bottom);
		return 1;
	}

	/** Draws solid celestial bodies far to near because the sky pass has no depth buffer. */
	public static void renderCelestialBodies(RenderPass pass, float rainBrightness) {
		SolarPrimary sun = CelestialWorlds.SUN;
		float visibility = Mth.lerp(fogClear, rainBrightness, 1.0F);
		boolean sunPending = sun != null && visibility > 0.0F;
		float exposure = sunPending ? sun.exposure(spaceCamera) : 0.0F;
		if (sunPending) {
			renderSolarGlow(pass, sun, exposure, visibility);
		}

		SKY_CLIP.set(LEVEL_PROJECTION).mul(RenderSystem.getModelViewStack());
		var level = Minecraft.getInstance().level;
		SeamLayout activeGrid = cameraGrid;
		SeamLayout root = level == null ? null : SeamLayout.of(level);
		if (planetMeshesVisible && activeGrid != null && root != null) {
			Vec3 localCamera = cameraPose.toLocal(spaceCamera);
			var system = activeGrid.gravity.solarSystem(orbitTicks);
			var bodies = java.util.stream.Stream.concat(java.util.stream.Stream.of(system.home()), system.companions().stream())
				.filter(body -> !body.id().equals("sun"))
				.sorted(java.util.Comparator.comparingDouble((CelestialBody body) ->
					cameraPose.toSpace(body.center()).distanceToSqr(spaceCamera)).reversed()).toList();
			double sunDistance = spaceCamera.lengthSqr();
			for (CelestialBody body : bodies) {
				SeamLayout grid;
				if (body == system.home()) {
					grid = activeGrid;
				} else if (body.id().equals("home")) {
					grid = root.isCompanion() ? SeamLayout.clientOverworld() : root;
				} else {
					grid = root.grids().stream().filter(other -> other.celestialDefinition() != null
						&& other.celestialDefinition().name().equals(body.id())).findFirst().orElse(null);
				}
				if (grid == null) {
					continue;
				}
				CelestialPose pose = grid.pose(orbitTicks);
				if (sunPending && pose.center().distanceToSqr(spaceCamera) <= sunDistance) {
					SolarView.draw(pass, bodyFrame(CelestialPose.IDENTITY, spaceCamera), exposure, visibility);
					sunPending = false;
				}
				Vec3 local = pose.toLocal(spaceCamera);
				var rings = rings(grid);
				var physical = grid.physicalRings();
				if (physical != null && grid == activeGrid && physical.near(local, 64)) rings = null;
				Matrix4f ringFrame = rings == null ? null : bodyFrame(pose, local);
				if (ringFrame != null && !SeamClient.IRIS) {
					float extent = rings.outerRadius() * grid.radius + 2.0F;
					setPlanetFrustum(ringFrame);
					if (PLANET_FRUSTUM.intersectAab(-extent, -extent, -extent, extent, extent, extent, SKY_SIDE_PLANES) >= 0) {
						ringFrame = null;
					}
				}
				Vector3f ringSun = ringFrame == null ? null : new Vector3f();
				if (ringFrame != null) {
					setSun(ringSun, pose, grid);
					PlanetRings.draw(pass, ringFrame, ringSun, grid, rings, false);
				}
				renderBody(pass, grid, pose, local);
				if (ringFrame != null) {
					PlanetRings.draw(pass, ringFrame, ringSun, grid, rings, true);
				}
			}
		}
		if (sunPending) {
			SolarView.draw(pass, bodyFrame(CelestialPose.IDENTITY, spaceCamera), exposure, visibility);
		}
	}

	private static void renderBody(RenderPass renderPass, SeamLayout layout, CelestialPose pose, Vec3 local) {
		double altitude = layout.terrainDistance(local.x, local.y, local.z);
		float visibility = layout.gridId().equals(dev.cubism.end.EndPlanet.ID) ? EndCloak.visibility(local.length()) : 1;
		if (visibility <= 0) {
			return;
		}
		// Distance is measured from this body in every camera frame. Terrain passes cover the backdrop wherever they
		// have geometry, and the backdrop fades out close to the surface, where a coarse column can obscure a skyline.
		double near = layout == cameraGrid && SeamClient.VOXY ? 128.0 : 16.0;
		float opacity = Mth.smoothstep(Mth.clamp((float) ((altitude - near) / 80.0), 0.0F, 1.0F));
		PlanetView.Mesh mesh = opacity > 0.0F ? PlanetView.mesh(layout) : null;
		if (mesh == null) {
			return;
		}
		Matrix4f frame = bodyFrame(pose, local);
		setPlanetFrustum(frame);
		long[] visibleRanges = new long[mesh.faces().length];
		boolean visible = false;
		for (int face = 0; face < mesh.faces().length; face++) {
			var ranges = mesh.faces()[face];
			for (int i = 0; i < ranges.length; i++) {
				var range = ranges[i];
				if (range.end() > range.start() && (SeamClient.IRIS || planetRangeVisible(range))) {
					visibleRanges[face] |= 1L << i;
					visible = true;
				}
			}
		}
		if (!visible) {
			return;
		}
		frame.m03((float) layout.polarScale()).m13(visibility);
		Vector3f sun = new Vector3f();
		setSun(sun, pose, layout);
		var transforms = RenderSystem.getDynamicUniforms().writeTransform(
			RenderSystem.getModelViewMatrixCopy(), new Vector4f(layout.radius, layout.edgeRounding(), opacity, layout.hasAtmosphere() ? 1.0F : 0.0F), sun, frame
		);
		renderPass.pushDebugGroup(() -> "Cube planet " + layout.gridId());
		renderPass.setPipeline(RenderSystem.getCompiledPipeline(PlanetView.PIPELINE));
		RenderSystem.bindDefaultUniforms(renderPass);
		renderPass.setUniform("DynamicTransforms", transforms);
		renderPass.setVertexBuffer(0, mesh.buffer().slice());
		// The pass has no depth, so the faces draw from the farthest to the nearest.
		Integer[] order = new Integer[SeamLayout.FACES.length];
		double[] distance = new double[order.length];
		for (int face = 0; face < order.length; face++) {
			int[] m = layout.rotation(face);
			double dx = m[1] * layout.radius - local.x;
			double dy = m[4] * layout.radius - local.y;
			double dz = m[7] * layout.radius - local.z;
			distance[face] = dx * dx + dy * dy + dz * dz;
			order[face] = face;
		}
		java.util.Arrays.sort(order, (a, b) -> Double.compare(distance[b], distance[a]));
		for (int face : order) {
			drawPlanetRanges(renderPass, mesh.faces()[face], visibleRanges[face]);
		}
		renderPass.popDebugGroup();
	}

	private static PlanetDefinition.@Nullable Rings rings(SeamLayout layout) {
		var definition = layout.celestialDefinition();
		return definition == null || definition.custom() == null ? null : definition.custom().rings().orElse(null);
	}

	private static void setPlanetFrustum(Matrix4f frame) {
		// Match the vertex shader's body-to-camera transform, including its scale into the sky pass.
		float x = frame.m30(), y = frame.m31(), z = frame.m32();
		float scale = 40.0F / Math.max((float) Math.sqrt(x * x + y * y + z * z), 1.0F);
		PLANET_CLIP.set(new Matrix3f(frame).transpose()).scale(scale).translate(-x, -y, -z);
		PLANET_FRUSTUM.set(SKY_CLIP.mul(PLANET_CLIP, PLANET_CLIP), false);
	}

	private static boolean planetRangeVisible(PlanetView.MeshRange range) {
		return PLANET_FRUSTUM.intersectAab(range.minX(), range.minY(), range.minZ(),
			range.maxX(), range.maxY(), range.maxZ(), SKY_SIDE_PLANES) < 0;
	}

	private static void drawPlanetRanges(RenderPass pass, PlanetView.MeshRange[] ranges, long visible) {
		while (visible != 0) {
			int first = Long.numberOfTrailingZeros(visible);
			int length = Long.numberOfTrailingZeros(~(visible >>> first));
			int start = ranges[first].start();
			int end = ranges[first + length - 1].end();
			pass.draw(end - start, 1, start, 0);
			visible &= -1L << (first + length);
		}
	}

	private static DynamicTexture skyTexture() {
		if (table == null) {
			table = new DynamicTexture(() -> "Cube sky colors", TABLE_SIZE, 3, false);
		}
		return table;
	}

	private static void draw(RenderPass renderPass, RenderPipeline pipeline, String label, Matrix4f frame, Vector4f parameters, Vector3f sun) {
		DynamicTexture texture = table;
		GpuBuffer vertices = box;
		if (texture == null || vertices == null) {
			return;
		}
		var transforms = RenderSystem.getDynamicUniforms().writeTransform(
			RenderSystem.getModelViewMatrixCopy(), parameters, new Vector3f(sun).mul(starMax()), frame
		);
		renderPass.pushDebugGroup(() -> label);
		renderPass.setPipeline(RenderSystem.getCompiledPipeline(pipeline));
		RenderSystem.bindDefaultUniforms(renderPass);
		renderPass.setUniform("DynamicTransforms", transforms);
		renderPass.setUniform("Sampler0", texture.getTextureView(), RenderSystem.getSamplerCache().getRepeat(FilterMode.LINEAR));
		renderPass.setVertexBuffer(0, vertices.slice());
		renderPass.draw(36, 1, 0, 0);
		renderPass.popDebugGroup();
	}

	/** A box around the camera. The shader turns each pixel of it into a view ray. */
	private static GpuBuffer buildBox() {
		try (ByteBufferBuilder bytes = ByteBufferBuilder.exactlySized(36 * DefaultVertexFormat.POSITION.getVertexSize())) {
			BufferBuilder builder = new BufferBuilder(bytes, PrimitiveTopology.TRIANGLES, DefaultVertexFormat.POSITION);
			float s = 50.0F;
			for (int axis = 0; axis < 3; axis++) {
				for (int sign = -1; sign <= 1; sign += 2) {
					Vector3f[] corners = new Vector3f[4];
					for (int c = 0; c < 4; c++) {
						float u = (c == 1 || c == 2) ? s : -s;
						float v = c >= 2 ? s : -s;
						float[] p = new float[3];
						p[axis] = sign * s;
						p[(axis + 1) % 3] = u;
						p[(axis + 2) % 3] = v;
						corners[c] = new Vector3f(p[0], p[1], p[2]);
					}
					for (int index : new int[] {0, 1, 2, 0, 2, 3}) {
						builder.addVertex(corners[index].x, corners[index].y, corners[index].z);
					}
				}
			}
			try (MeshData mesh = builder.buildOrThrow()) {
				return RenderSystem.getDevice().createBuffer(() -> "Cube sky box", 32, mesh.vertexBuffer());
			}
		}
	}
}