package dev.cubism.cube;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;

import java.util.List;

/** A flat block profile with optional craters authored in face-local block coordinates. */
public record PlanetTerrain(Block surface, Block subsurface, Block foundation, List<Crater> craters) {
	public static final Codec<PlanetTerrain> CODEC = RecordCodecBuilder.create(i -> i.group(
		BuiltInRegistries.BLOCK.byNameCodec().fieldOf("surface").forGetter(PlanetTerrain::surface),
		BuiltInRegistries.BLOCK.byNameCodec().fieldOf("subsurface").forGetter(PlanetTerrain::subsurface),
		BuiltInRegistries.BLOCK.byNameCodec().fieldOf("foundation").forGetter(PlanetTerrain::foundation),
		Crater.CODEC.listOf(0, 96).optionalFieldOf("craters", List.of()).forGetter(PlanetTerrain::craters)
	).apply(i, PlanetTerrain::new));

	public int elevation(int face, int x, int z) {
		double floor = 0;
		double rim = 0;
		for (Crater crater : this.craters) {
			if (crater.face != face) {
				continue;
			}
			double d = Math.hypot(x - crater.x, z - crater.z) / crater.radius;
			if (d < 1.0) {
				floor = Math.min(floor, -crater.depth * (1.0 - d * d));
			}
			rim = Math.max(rim, crater.rim * Math.max(0.0, 1.0 - Math.abs(d - 1.0) / 0.22));
		}
		return (int) Math.round(floor + rim);
	}

	public record Crater(int face, int x, int z, int radius, int depth, int rim) {
		public static final Codec<Crater> CODEC = RecordCodecBuilder.create(i -> i.group(
			Codec.intRange(0, 5).fieldOf("face").forGetter(Crater::face),
			Codec.intRange(-4096, 4096).fieldOf("x").forGetter(Crater::x),
			Codec.intRange(-4096, 4096).fieldOf("z").forGetter(Crater::z),
			Codec.intRange(4, 1024).fieldOf("radius").forGetter(Crater::radius),
			Codec.intRange(1, 96).fieldOf("depth").forGetter(Crater::depth),
			Codec.intRange(0, 32).optionalFieldOf("rim", 0).forGetter(Crater::rim)
		).apply(i, Crater::new));
	}
}
