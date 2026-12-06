package dev.cubism.extended;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.ColorRGBA;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ColoredFallingBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;

final class PlanetMaterials {
	private PlanetMaterials() {}

	static List<Item> register() {
		var materials = new ArrayList<Item>();
		materials.add(registerBlock("lunar_stone", MapColor.COLOR_LIGHT_GRAY, 1.5F));
		materials.add(registerBlock("lunar_basalt", MapColor.DEEPSLATE, 2.0F));
		materials.add(registerBlock("ilmenite_ore", MapColor.DEEPSLATE, 3.0F));
		materials.add(registerItem("raw_ilmenite"));
		materials.add(registerItem("titanium_ingot"));
		materials.add(registerBlock("lunar_bricks", MapColor.COLOR_LIGHT_GRAY, 1.5F));
		materials.add(registerBlock("titanium_block", MapColor.METAL, 4.0F));
		materials.add(registerBlock("martian_sand", MapColor.TERRACOTTA_ORANGE, 0.5F));
		materials.add(registerBlock("martian_sandstone", MapColor.TERRACOTTA_ORANGE, 0.8F));
		materials.add(registerBlock("martian_stone", MapColor.TERRACOTTA_RED, 1.5F));
		materials.add(registerBlock("martian_basalt", MapColor.TERRACOTTA_BLACK, 2.0F));
		materials.add(registerBlock("hematite_ore", MapColor.TERRACOTTA_RED, 3.0F));
		materials.add(registerItem("raw_hematite"));
		return List.copyOf(materials);
	}

	private static Item registerBlock(String path, MapColor color, float hardness) {
		var id = Identifier.fromNamespaceAndPath("cubism", path);
		var key = ResourceKey.create(Registries.BLOCK, id);
		var properties = BlockBehaviour.Properties.of().setId(key).mapColor(color);
		Block block = path.equals("martian_sand")
			? new ColoredFallingBlock(new ColorRGBA(0xFFA35B3C), properties.strength(hardness).sound(SoundType.SAND))
			: new Block(properties.strength(hardness, 6.0F).requiresCorrectToolForDrops()
				.sound(path.equals("titanium_block") ? SoundType.METAL : SoundType.STONE));
		Registry.register(BuiltInRegistries.BLOCK, key, block);
		var item = ResourceKey.create(Registries.ITEM, id);
		return Registry.register(BuiltInRegistries.ITEM, item,
			new BlockItem(block, new Item.Properties().setId(item).useBlockDescriptionPrefix()));
	}

	private static Item registerItem(String path) {
		var item = ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("cubism", path));
		return Registry.register(BuiltInRegistries.ITEM, item, new Item(new Item.Properties().setId(item)));
	}
}
