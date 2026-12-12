package dev.cubism.worldgen;

import com.mojang.serialization.MapCodec;
import dev.cubism.cube.MarsTerrain;
import dev.cubism.cube.SeamLayout;
import java.util.EnumMap;
import java.util.stream.Stream;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeResolver;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;

/** Biome bands follow the same palette that tints the sand. */
final class MarsBiomeSource extends BiomeSource {
	private final SeamLayout layout;
	private final EnumMap<MarsTerrain.Region, Holder<Biome>> biomes = new EnumMap<>(MarsTerrain.Region.class);

	MarsBiomeSource(SeamLayout layout, HolderLookup<Biome> registry) {
		this.layout = layout;
		for (var region : MarsTerrain.Region.values()) {
			this.biomes.put(region, registry.getOrThrow(ResourceKey.create(Registries.BIOME, region.biome)));
		}
	}

	@Override
	protected MapCodec<MarsBiomeSource> codec() {
		return MapCodec.unit(this);
	}

	@Override
	protected Stream<Holder<Biome>> collectPossibleBiomes() {
		return this.biomes.values().stream();
	}

	@Override
	public BiomeResolver createResolver(Climate.Sampler ignored) {
		return (qx, qy, qz) -> {
			int x = QuartPos.toBlock(qx) + 2;
			int face = this.layout.faceIndexAt(x);
			int rgb = MarsTerrain.color(face, x - this.layout.offsetX(face), QuartPos.toBlock(qz) + 2, this.layout.radius);
			return this.biomes.get(MarsTerrain.region(rgb));
		};
	}
}
