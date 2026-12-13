package dev.cubism.cube;

import com.google.gson.JsonElement;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.cubism.worldgen.PlanetClimate;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.ExtraCodecs;

import java.util.Optional;

/** Data-pack settings. The resource location of the file supplies the planet's stable ID. */
public record PlanetDefinition(int slot, int radius, int rounding, double polarScale, Orbit orbit, Optional<Double> gravity, double gravityRange,
	ResourceLocation noiseSettings, JsonElement biomeSource, Optional<Atmosphere> atmosphere, Optional<PlanetTerrain> terrain, Optional<Rings> rings,
	Optional<String> displayName, Optional<Long> seed, Optional<PlanetClimate> climate, boolean startingWorld) {
	public static final int MAX_PLANETS = 33;
	private static final Codec<String> NAME_CODEC = Codec.STRING.validate(name -> !name.isBlank() && name.length() <= 48
		? com.mojang.serialization.DataResult.success(name)
		: com.mojang.serialization.DataResult.error(() -> "display_name must contain 1 to 48 characters"));

	public static final Codec<PlanetDefinition> CODEC = RecordCodecBuilder.create(i -> i.group(
		Codec.intRange(0, MAX_PLANETS - 1).fieldOf("storage_slot").forGetter(PlanetDefinition::slot),
		Codec.intRange(32, 4096).fieldOf("radius").forGetter(PlanetDefinition::radius),
		Codec.intRange(0, 192).optionalFieldOf("rounding", 8).forGetter(PlanetDefinition::rounding),
		Codec.doubleRange(0.35, 1.0).optionalFieldOf("polar_scale", 1.0).forGetter(PlanetDefinition::polarScale),
		Orbit.CODEC.fieldOf("orbit").forGetter(PlanetDefinition::orbit),
		Codec.doubleRange(0.0, 8.0).optionalFieldOf("gravity").forGetter(PlanetDefinition::gravity),
		Codec.doubleRange(512.0, 3_000_000.0).optionalFieldOf("gravity_range", 2048.0).forGetter(PlanetDefinition::gravityRange),
		ResourceLocation.CODEC.fieldOf("noise_settings").forGetter(PlanetDefinition::noiseSettings),
		ExtraCodecs.JSON.fieldOf("biome_source").forGetter(PlanetDefinition::biomeSource),
		Atmosphere.CODEC.optionalFieldOf("atmosphere").forGetter(PlanetDefinition::atmosphere),
		PlanetTerrain.CODEC.optionalFieldOf("terrain").forGetter(PlanetDefinition::terrain),
		Rings.CODEC.optionalFieldOf("rings").forGetter(PlanetDefinition::rings),
		NAME_CODEC.optionalFieldOf("display_name").forGetter(PlanetDefinition::displayName),
		Codec.LONG.optionalFieldOf("seed").forGetter(PlanetDefinition::seed),
		PlanetClimate.CODEC.optionalFieldOf("climate").forGetter(PlanetDefinition::climate),
		Codec.BOOL.optionalFieldOf("starting_world", false).forGetter(PlanetDefinition::startingWorld)
	).apply(i, PlanetDefinition::new));

	PlanetDefinition withOrbitScale(double scale) {
		Orbit adjusted = new Orbit(this.orbit.parent(), this.orbit.radius() * scale, this.orbit.earthOrbitScale() * scale,
			this.orbit.period(), this.orbit.phase(), this.orbit.inclination(), this.orbit.rotationPeriod(), this.orbit.eccentricity());
		// Server overrides must also fit the codec used to send planet definitions to clients.
		Orbit.CODEC.encodeStart(com.mojang.serialization.JsonOps.INSTANCE, adjusted).getOrThrow();
		return new PlanetDefinition(this.slot, this.radius, this.rounding, this.polarScale, adjusted,
			this.gravity, this.gravityRange, this.noiseSettings, this.biomeSource, this.atmosphere, this.terrain, this.rings, this.displayName, this.seed, this.climate, this.startingWorld);
	}

	public int storageX() {
		return 12_000_000 + 500_000 * this.slot;
	}

	public record Orbit(ResourceLocation parent, double radius, double earthOrbitScale, int period, double phase,
		double inclination, int rotationPeriod, double eccentricity) {
		public static final ResourceLocation SUN = ResourceLocation.withDefaultNamespace("sun");
		public static final ResourceLocation EARTH = ResourceLocation.withDefaultNamespace("overworld");
		public static final Codec<Orbit> CODEC = RecordCodecBuilder.create(i -> i.group(
			ResourceLocation.CODEC.optionalFieldOf("parent", SUN).forGetter(Orbit::parent),
			Codec.doubleRange(0, 3_000_000).optionalFieldOf("radius", 0.0).forGetter(Orbit::radius),
			Codec.doubleRange(0, 4).optionalFieldOf("earth_orbit_scale", 0.0).forGetter(Orbit::earthOrbitScale),
			Codec.intRange(1_200, Integer.MAX_VALUE).fieldOf("period_ticks").forGetter(Orbit::period),
			Codec.doubleRange(-360, 360).optionalFieldOf("phase_degrees", 0.0).forGetter(Orbit::phase),
			Codec.doubleRange(-90, 90).optionalFieldOf("inclination_degrees", 0.0).forGetter(Orbit::inclination),
			Codec.intRange(0, Integer.MAX_VALUE).optionalFieldOf("rotation_ticks", 0).forGetter(Orbit::rotationPeriod),
			Codec.doubleRange(0, 0.75).optionalFieldOf("eccentricity", 0.0).forGetter(Orbit::eccentricity)
		).apply(i, Orbit::new));
	}

	/** An annulus in the body's rotating frame. Radii are multiples of the planet radius. */
	public record Rings(float innerRadius, float outerRadius, float tiltDegrees, int color, boolean physical,
		Optional<Integer> innerColor, Optional<Integer> outerColor, float opacity, float fill) {
		public static final Codec<Rings> CODEC = RecordCodecBuilder.<Rings>create(i -> i.group(
			Codec.floatRange(1.6F, 5.0F).fieldOf("inner_radius").forGetter(Rings::innerRadius),
			Codec.floatRange(1.7F, 6.0F).fieldOf("outer_radius").forGetter(Rings::outerRadius),
			Codec.floatRange(-90.0F, 90.0F).optionalFieldOf("tilt_degrees", 0.0F).forGetter(Rings::tiltDegrees),
			Codec.intRange(0, 0xFFFFFF).optionalFieldOf("color", 0xDCC9A2).forGetter(Rings::color),
			Codec.BOOL.optionalFieldOf("physical", false).forGetter(Rings::physical),
			Codec.intRange(0, 0xFFFFFF).optionalFieldOf("inner_color").forGetter(Rings::innerColor),
			Codec.intRange(0, 0xFFFFFF).optionalFieldOf("outer_color").forGetter(Rings::outerColor),
			Codec.floatRange(0.0F, 1.0F).optionalFieldOf("opacity", 1.0F).forGetter(Rings::opacity),
			Codec.floatRange(0.0F, 1.0F).optionalFieldOf("fill", 0.0F).forGetter(Rings::fill)
		).apply(i, Rings::new)).validate(rings -> rings.outerRadius > rings.innerRadius
			? com.mojang.serialization.DataResult.success(rings)
			: com.mojang.serialization.DataResult.error(() -> "outer_radius must exceed inner_radius"));
	}

	public record Atmosphere(int color, float density, int height, boolean clouds) {
		public static final Atmosphere EARTH = new Atmosphere(0xFFFFFF, 1.0F, 256, true);
		public static final Codec<Atmosphere> CODEC = RecordCodecBuilder.create(i -> i.group(
			Codec.intRange(0, 0xFFFFFF).optionalFieldOf("color", 0xFFFFFF).forGetter(Atmosphere::color),
			Codec.floatRange(0.01F, 4.0F).optionalFieldOf("density", 1.0F).forGetter(Atmosphere::density),
			Codec.intRange(16, 256).optionalFieldOf("height", 128).forGetter(Atmosphere::height),
			Codec.BOOL.optionalFieldOf("clouds", false).forGetter(Atmosphere::clouds)
		).apply(i, Atmosphere::new));
	}
}
