package dev.cubism.worldgen;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;

public final class MoonDust {
	public static final Identifier ID = Identifier.fromNamespaceAndPath("cubism", "moon_dust");
	public static final Identifier MOON = Identifier.fromNamespaceAndPath("cubism", "moon");
	private static final ResourceKey<Block> BLOCK_KEY = ResourceKey.create(Registries.BLOCK, ID);

	private MoonDust() {}

	public static BlockItem register() {
		Block block = Registry.register(BuiltInRegistries.BLOCK, BLOCK_KEY,
			new Block(BlockBehaviour.Properties.of().setId(BLOCK_KEY).mapColor(MapColor.COLOR_LIGHT_GRAY)
				.strength(0.5F).sound(SoundType.SAND)));
		var itemKey = ResourceKey.create(Registries.ITEM, ID);
		return Registry.register(BuiltInRegistries.ITEM, itemKey,
			new BlockItem(block, new Item.Properties().setId(itemKey).useBlockDescriptionPrefix()));
	}

	public static boolean isDust(BlockState state) {
		return state.is(BLOCK_KEY);
	}

	public static int mapColor(Biome biome, int x, int z) {
		int tint = biome.getGrassColor(x, z);
		// Average colour of the white concrete powder texture used by the dust model.
		return ((tint >> 16 & 255) * 226 / 255) << 16
			| ((tint >> 8 & 255) * 227 / 255) << 8
			| (tint & 255) * 228 / 255;
	}
}
