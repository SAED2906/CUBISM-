package dev.cubism.worldgen;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.cubism.cube.SeamLayout;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Climate and a shared surface biome palette for the six faces of a noise-generated body. */
public record PlanetClimate(int temperature, int humidity, int land, CubeSettings.ClimateMode mode, List<ResourceKey<Biome>> biomes) {
	public static final Codec<PlanetClimate> CODEC = RecordCodecBuilder.create(i -> i.group(
		CubeSettings.CLIMATE_SHIFT_CODEC.optionalFieldOf("temperature", 0).forGetter(PlanetClimate::temperature),
		CubeSettings.CLIMATE_SHIFT_CODEC.optionalFieldOf("humidity", 0).forGetter(PlanetClimate::humidity),
		CubeSettings.CLIMATE_SHIFT_CODEC.optionalFieldOf("land", 0).forGetter(PlanetClimate::land),
		CubeSettings.ClimateMode.CODEC.optionalFieldOf("mode", CubeSettings.ClimateMode.EVEN).forGetter(PlanetClimate::mode),
		ResourceKey.codec(Registries.BIOME).listOf(0, 32).optionalFieldOf("biomes", List.of()).forGetter(PlanetClimate::biomes)
	).apply(i, PlanetClimate::new));

	public PlanetClimate {
		biomes = List.copyOf(biomes);
	}

	public CubeSettings settings(CubeClimate.Source source) {
		if (this.biomes.isEmpty()) {
			return this.settings(Map.of());
		}
		var parameters = source.cubism$parameters();
		Set<Holder<Biome>> caves = CubeClimate.caveBiomes(parameters);
		var surface = parameters.values().stream().map(entry -> entry.getSecond())
			.filter(biome -> !caves.contains(biome)).flatMap(biome -> biome.unwrapKey().stream()).collect(Collectors.toSet());
		for (ResourceKey<Biome> key : this.biomes) {
			if (!surface.contains(key)) {
				throw new IllegalArgumentException("Biome is unavailable in the planet's surface biome source: " + key.identifier());
			}
		}
		return this.settings(Arrays.stream(SeamLayout.FACES)
			.collect(Collectors.toMap(Function.identity(), face -> this.biomes)));
	}

	private CubeSettings settings(Map<Direction, List<ResourceKey<Biome>>> palette) {
		return CubeSettings.DEFAULT.withTemperature(this.temperature).withHumidity(this.humidity)
			.withLand(this.land).withClimate(this.mode).withFaceBiomes(palette);
	}
}
