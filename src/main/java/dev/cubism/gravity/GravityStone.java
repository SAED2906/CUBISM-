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
	private static final ResourceKey<Block> BLOCK = blockKey("gravity_stone");
	private static final ResourceKey<Block> FRACTURED = blockKey("fractured_gravity_stone");
	private static final ResourceKey<Block> CORE = blockKey("gravity_core");
	private static final ResourceKey<Block> INDUCER = blockKey("stabilised_gravity_inducer");

	private GravityStone() {}

	public static java.util.List<BlockItem> register() {
		registerBlock(BLOCK);
		return java.util.List.of(registerItem(FRACTURED), registerItem(CORE), registerItem(INDUCER));
	}

	private static ResourceKey<Block> blockKey(String path) {
		return ResourceKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath("cubism", path));
	}

	private static Block registerBlock(ResourceKey<Block> key) {
		return Registry.register(BuiltInRegistries.BLOCK, key, new Block(BlockBehaviour.Properties.of().setId(key)
			.mapColor(MapColor.COLOR_CYAN).sound(SoundType.DEEPSLATE).strength(3.5F, 6.0F).requiresCorrectToolForDrops()));
	}

	private static BlockItem registerItem(ResourceKey<Block> key) {
		Block block = registerBlock(key);
		var item = ResourceKey.create(Registries.ITEM, key.identifier());
		return Registry.register(BuiltInRegistries.ITEM, item,
			new BlockItem(block, new Item.Properties().setId(item).useBlockDescriptionPrefix()));
	}

	public static boolean isInducer(BlockState state) {
		return state.is(INDUCER);
	}

	public static boolean isSource(BlockState state) {
		return state.is(BLOCK) || isInducer(state);
	}

	public static BlockState state() {
		return BuiltInRegistries.BLOCK.getValue(BLOCK).defaultBlockState();
	}
}
