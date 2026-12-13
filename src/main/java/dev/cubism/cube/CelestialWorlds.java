package dev.cubism.cube;

import dev.cubism.CubismMod;
import net.fabricmc.loader.api.FabricLoader;
import io.netty.buffer.ByteBuf;
import com.mojang.serialization.JsonOps;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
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
	public static final @Nullable CelestialExtension EXTENSION = FabricLoader.getInstance()
		.getEntrypoints("cubism:celestial", CelestialExtension.class).stream().findFirst().orElse(null);
	public static final List<Definition> COMPANIONS = EXTENSION == null ? List.of() : List.copyOf(EXTENSION.companions());
	public static final @Nullable SolarPrimary SUN = EXTENSION == null ? null : EXTENSION.sun();

	private CelestialWorlds() {}

	public record Definition(String name, int radius, int rounding, int storageX, String biomeName, boolean atmosphere, Vec3 direction, double distanceScale, int orbitalPeriod, Identifier id, @Nullable PlanetDefinition custom) {
		public Definition(String name, int radius, int rounding, int storageX, String biomeName, boolean atmosphere,
			Vec3 direction, double distanceScale, int orbitalPeriod) {
			this(name, radius, rounding, storageX, biomeName, atmosphere, direction, distanceScale, orbitalPeriod,
				Identifier.fromNamespaceAndPath(CubismMod.MOD_ID, name), null);
		}

		public static Definition custom(Identifier id, PlanetDefinition settings) {
			return new Definition(id.toString(), settings.radius(), settings.rounding(), settings.storageX(),
				"", settings.atmosphere().isPresent(), Vec3.ZERO, 0.0, settings.orbit().period(), id, settings);
		}

		private static final StreamCodec<ByteBuf, PlanetDefinition> SETTINGS_CODEC = ByteBufCodecs.lenientJson(32_768)
			.map(json -> PlanetDefinition.CODEC.parse(JsonOps.INSTANCE, json).getOrThrow(),
				planet -> {
					var json = PlanetDefinition.CODEC.encodeStart(JsonOps.INSTANCE, planet).getOrThrow().getAsJsonObject();
					json.remove("seed");
					return json;
				});
		public static final StreamCodec<ByteBuf, Definition> STREAM_CODEC = StreamCodec.composite(
			Identifier.STREAM_CODEC, Definition::id, SETTINGS_CODEC, definition -> java.util.Objects.requireNonNull(definition.custom()),
			Definition::custom);

		public ResourceKey<Level> dimension() {
			return ResourceKey.create(Registries.DIMENSION, this.id());
		}

		public ResourceKey<Biome> biome() {
			return ResourceKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath(CubismMod.MOD_ID, this.biomeName));
		}

		public ResourceKey<NoiseGeneratorSettings> noiseSettings() {
			return ResourceKey.create(Registries.NOISE_SETTINGS, this.custom == null ? this.id : this.custom.noiseSettings());
		}

		public CelestialPose pose(SeamLayout home, double ticks, MoonOrbit.Clock clock) {
			if (this.custom != null) {
				var orbit = this.custom.orbit();
				double radius = orbit.radius() + orbit.earthOrbitScale() * home.pose(ticks).center().length();
				CelestialPose local = CelestialPose.orbit(orbit, radius, ticks);
				return orbit.parent().equals(PlanetDefinition.Orbit.SUN) ? local : local.around(home.orbitParent(orbit.parent()).pose(ticks));
			}
			double phase = this.name.equals("moon") ? clock.phaseAt(ticks) : ticks;
			double speed = this.name.equals("moon") ? clock.speed() : 1.0;
			return CelestialPose.lockedOrbit(this.body(home).center(), this.orbitalPeriod, phase, speed).around(home.pose(ticks));
		}

		public CelestialBody body(SeamLayout home) {
			if (this.custom != null) {
				double range = this.custom.gravityRange();
				return new CelestialBody(this.name, Vec3.ZERO, this.radius, this.custom.gravity().orElseGet(() -> CelestialBody.gravityForRadius(this.radius)), this.radius + 48.0,
					range * 0.75, range);
			}
			double top = home.stratosphereTop();
			double separation = (3.5 * top + 640.0) * this.distanceScale;
			double range = separation - Math.sqrt(3.0) * (top + SolarSystem.RADIAL_TRANSITION_SPAN);
			Vec3 point = this.direction.normalize().scale(separation);
			Vec3 center = new Vec3(Math.round(point.x), Math.round(point.y), Math.round(point.z));
			return new CelestialBody(this.name, center, this.radius,
				this.name.equals("moon") ? 0.5 * CelestialBody.gravityForRadius(home.radius) : CelestialBody.gravityForRadius(this.radius),
				this.radius, range * 0.65, range);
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
