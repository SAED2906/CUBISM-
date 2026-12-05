package dev.cubism.gravity;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.MapColor;

public final class GravityStone {
	public static final Identifier ID = Identifier.fromNamespaceAndPath("cubism", "gravity_stone");
	private static final ResourceKey<Block> BLOCK = ResourceKey.create(Registries.BLOCK, ID);

	private GravityStone() {}

	public static BlockItem register() {
		var block = Registry.register(BuiltInRegistries.BLOCK, BLOCK,
			new Block(BlockBehaviour.Properties.of().setId(BLOCK).mapColor(MapColor.COLOR_CYAN)
				.sound(SoundType.DEEPSLATE).strength(3.5F, 6.0F).requiresCorrectToolForDrops()));
		var item = ResourceKey.create(Registries.ITEM, ID);
		return Registry.register(BuiltInRegistries.ITEM, item,
			new BlockItem(block, new Item.Properties().setId(item).useBlockDescriptionPrefix()));
	}

	public static boolean isStone(BlockState state) {
		return state.is(BLOCK);
	}

	public static BlockState state() {
		return BuiltInRegistries.BLOCK.getValue(BLOCK).defaultBlockState();
	}
}
