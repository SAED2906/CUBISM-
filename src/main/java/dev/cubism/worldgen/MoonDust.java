package dev.cubism.worldgen;

import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

public final class MoonDust {
	public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("cubism", "moon_dust");
	public static final ResourceLocation MOON = ResourceLocation.fromNamespaceAndPath("cubism", "moon");
	private static final ResourceKey<Block> BLOCK_KEY = ResourceKey.create(Registries.BLOCK, ID);

	private MoonDust() {}

	public static boolean isDust(BlockState state) {
		return state.is(BLOCK_KEY);
	}

	public static int mapColor(Biome biome, int x, int z) {
		int tint = biome.getGrassColor(x, z);
		// Average colour of the supplied 16×16 dust texture.
		return ((tint >> 16 & 255) * 131 / 255) << 16
			| ((tint >> 8 & 255) * 142 / 255) << 8
			| (tint & 255) * 148 / 255;
	}
}
