package dev.cubism.cube;

import com.google.gson.JsonElement;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ExtraCodecs;

import java.util.Optional;

/** Data-pack settings. The resource location of the file supplies the planet's stable ID. */
public record PlanetDefinition(int slot, int radius, int rounding, double polarScale, Orbit orbit, double gravity, double gravityRange,
	Identifier noiseSettings, JsonElement biomeSource, Optional<Atmosphere> atmosphere, Optional<PlanetTerrain> terrain) {
	public static final int MAX_PLANETS = 32;

	public static final Codec<PlanetDefinition> CODEC = RecordCodecBuilder.create(i -> i.group(
		Codec.intRange(0, MAX_PLANETS - 1).fieldOf("storage_slot").forGetter(PlanetDefinition::slot),
		Codec.intRange(32, 4096).fieldOf("radius").forGetter(PlanetDefinition::radius),
		Codec.intRange(0, 192).optionalFieldOf("rounding", 8).forGetter(PlanetDefinition::rounding),
		Codec.doubleRange(0.35, 1.0).optionalFieldOf("polar_scale", 1.0).forGetter(PlanetDefinition::polarScale),
		Orbit.CODEC.fieldOf("orbit").forGetter(PlanetDefinition::orbit),
		Codec.doubleRange(0.0, 8.0).optionalFieldOf("gravity", 1.0).forGetter(PlanetDefinition::gravity),
		Codec.doubleRange(512.0, 3_000_000.0).optionalFieldOf("gravity_range", 2048.0).forGetter(PlanetDefinition::gravityRange),
		Identifier.CODEC.fieldOf("noise_settings").forGetter(PlanetDefinition::noiseSettings),
		ExtraCodecs.JSON.fieldOf("biome_source").forGetter(PlanetDefinition::biomeSource),
		Atmosphere.CODEC.optionalFieldOf("atmosphere").forGetter(PlanetDefinition::atmosphere),
		PlanetTerrain.CODEC.optionalFieldOf("terrain").forGetter(PlanetDefinition::terrain)
	).apply(i, PlanetDefinition::new));

	public int storageX() {
		return 12_000_000 + 500_000 * this.slot;
	}

	public record Orbit(Identifier parent, double radius, double earthOrbitScale, int period, double phase,
		double inclination, int rotationPeriod, double eccentricity) {
		public static final Identifier SUN = Identifier.withDefaultNamespace("sun");
		public static final Identifier EARTH = Identifier.withDefaultNamespace("overworld");
		public static final Codec<Orbit> CODEC = RecordCodecBuilder.create(i -> i.group(
			Identifier.CODEC.optionalFieldOf("parent", SUN).forGetter(Orbit::parent),
			Codec.doubleRange(0, 3_000_000).optionalFieldOf("radius", 0.0).forGetter(Orbit::radius),
			Codec.doubleRange(0, 4).optionalFieldOf("earth_orbit_scale", 0.0).forGetter(Orbit::earthOrbitScale),
			Codec.intRange(1_200, Integer.MAX_VALUE).fieldOf("period_ticks").forGetter(Orbit::period),
			Codec.doubleRange(-360, 360).optionalFieldOf("phase_degrees", 0.0).forGetter(Orbit::phase),
			Codec.doubleRange(-90, 90).optionalFieldOf("inclination_degrees", 0.0).forGetter(Orbit::inclination),
			Codec.intRange(0, Integer.MAX_VALUE).optionalFieldOf("rotation_ticks", 0).forGetter(Orbit::rotationPeriod),
			Codec.doubleRange(0, 0.75).optionalFieldOf("eccentricity", 0.0).forGetter(Orbit::eccentricity)
		).apply(i, Orbit::new));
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
