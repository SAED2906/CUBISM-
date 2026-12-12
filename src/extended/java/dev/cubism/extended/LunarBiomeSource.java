package dev.cubism.extended;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.cubism.cube.SeamLayout;
import dev.cubism.worldgen.LunarSurface;
import java.util.stream.Stream;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.util.ExtraCodecs;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeResolver;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;

/** Keeps the broad maria and highland biomes aligned with the surface map. */
final class LunarBiomeSource extends BiomeSource {
	static final MapCodec<LunarBiomeSource> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
		Biome.CODEC.fieldOf("highlands").forGetter(source -> source.highlands),
		Biome.CODEC.fieldOf("maria").forGetter(source -> source.maria),
		Codec.INT.fieldOf("first_face_x").forGetter(source -> source.firstFaceX),
		ExtraCodecs.POSITIVE_INT.fieldOf("face_spacing").forGetter(source -> source.spacing),
		ExtraCodecs.POSITIVE_INT.fieldOf("radius").forGetter(source -> source.radius)
	).apply(instance, LunarBiomeSource::new));

	private final Holder<Biome> highlands;
	private final Holder<Biome> maria;
	private final int firstFaceX;
	private final int spacing;
	private final int radius;

	LunarBiomeSource(Holder<Biome> highlands, Holder<Biome> maria, int firstFaceX, int spacing, int radius) {
		this.highlands = highlands;
		this.maria = maria;
		this.firstFaceX = firstFaceX;
		this.spacing = spacing;
		this.radius = radius;
	}

	@Override
	protected MapCodec<LunarBiomeSource> codec() {
		return CODEC;
	}

	@Override
	protected Stream<Holder<Biome>> collectPossibleBiomes() {
		return Stream.of(this.highlands, this.maria);
	}

	@Override
	public BiomeResolver createResolver(Climate.Sampler ignored) {
		return (quartX, quartY, quartZ) -> {
			int x = QuartPos.toBlock(quartX) + 2 - this.firstFaceX;
			int face = Math.floorDiv(x + this.spacing / 2, this.spacing);
			if (face < 0 || face >= SeamLayout.FACES.length) {
				return this.highlands;
			}
			int light = LunarSurface.light(face, x - face * this.spacing, QuartPos.toBlock(quartZ) + 2, this.radius);
			return light < 157 ? this.maria : this.highlands;
		};
	}
}
