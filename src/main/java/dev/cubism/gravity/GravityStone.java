package dev.cubism.gravity;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

public final class GravityStone {
	public static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("cubism", "gravity_stone");
	private static final ResourceKey<Block> BLOCK = blockKey("gravity_stone");
	private static final ResourceKey<Block> INDUCER = blockKey("stabilised_gravity_inducer");

	private GravityStone() {}

	private static ResourceKey<Block> blockKey(String path) {
		return ResourceKey.create(Registries.BLOCK, ResourceLocation.fromNamespaceAndPath("cubism", path));
	}

	public static boolean isInducer(BlockState state) {
		return state.is(INDUCER);
	}

	public static boolean isSource(BlockState state) {
		return state.is(BLOCK) || isInducer(state);
	}

	public static BlockState state() {
		return BuiltInRegistries.BLOCK.get(BLOCK.location()).defaultBlockState();
	}
}
