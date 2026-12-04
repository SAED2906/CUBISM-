package dev.cubism.cube;

import dev.cubism.CubismMod;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

import java.util.List;

/** Binds physical celestial bodies to dimension storage and independent noise generators. */
public final class CelestialWorlds {
	public static final Definition MOON = new Definition("moon", 96, 8, 1_048_576, "lunar_highlands", false, new Vec3(1.0, 0.75, 0.5), 1.0, 48_000);
	public static final List<Definition> COMPANIONS = List.of(MOON);

	private CelestialWorlds() {}

	public record Definition(String name, int radius, int rounding, int storageX, String biomeName, boolean atmosphere, Vec3 direction, double distanceScale, int orbitalPeriod) {
		public Identifier id() {
			return Identifier.fromNamespaceAndPath(CubismMod.MOD_ID, this.name);
		}

		public ResourceKey<Level> dimension() {
			return ResourceKey.create(Registries.DIMENSION, this.id());
		}

		public ResourceKey<Biome> biome() {
			return ResourceKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath(CubismMod.MOD_ID, this.biomeName));
		}

		public ResourceKey<NoiseGeneratorSettings> noiseSettings() {
			return ResourceKey.create(Registries.NOISE_SETTINGS, this.id());
		}

		public CelestialPose pose(SeamLayout home, double ticks, MoonOrbit.Clock clock) {
			double phase = this == MOON ? clock.phaseAt(ticks) : ticks;
			double speed = this == MOON ? clock.speed() : 1.0;
			return CelestialPose.lockedOrbit(this.body(home).center(), this.orbitalPeriod, phase, speed);
		}

		public CelestialBody body(SeamLayout home) {
			double top = home.stratosphereTop();
			double separation = (3.5 * top + 640.0) * this.distanceScale;
			double range = separation - Math.sqrt(3.0) * (top + SolarSystem.RADIAL_TRANSITION_SPAN);
			Vec3 point = this.direction.normalize().scale(separation);
			Vec3 center = new Vec3(Math.round(point.x), Math.round(point.y), Math.round(point.z));
			return new CelestialBody(this.name, center, this.radius, 1.0, this.radius, range * 0.65, range);
		}
	}

	public static @Nullable Definition forGenerator(NoiseBasedChunkGenerator generator) {
		for (Definition definition : COMPANIONS) {
			if (generator.generatorSettings().is(definition.noiseSettings())) {
				return definition;
			}
		}
		return null;
	}
}
