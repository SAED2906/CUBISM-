package dev.cubism.core;

import dev.cubism.CubismMod;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/** The blocks of the core cavern, see {@link CoreCavern}. */
public final class CoreBlocks {
	private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(CubismMod.MOD_ID);
	private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(CubismMod.MOD_ID);

	/** Acts as bedrock in every way except that it grows heavy cores. */
	public static final DeferredBlock<Block> BUDDING_BEDROCK = BLOCKS.register("budding_bedrock",
		() -> new BuddingBedrockBlock(BlockBehaviour.Properties.ofFullCopy(Blocks.BEDROCK).randomTicks()));
	private static final DeferredItem<BlockItem> BUDDING_BEDROCK_ITEM = ITEMS.register("budding_bedrock",
		() -> new BlockItem(BUDDING_BEDROCK.get(), new Item.Properties()));

	private CoreBlocks() {}

	public static void register(IEventBus bus) {
		BLOCKS.register(bus);
		ITEMS.register(bus);
		bus.addListener((BuildCreativeModeTabContentsEvent event) -> {
			if (event.getTabKey().equals(CreativeModeTabs.NATURAL_BLOCKS)) {
				event.insertAfter(Items.BUDDING_AMETHYST.getDefaultInstance(), BUDDING_BEDROCK_ITEM.get().getDefaultInstance(),
					CreativeModeTab.TabVisibility.PARENT_AND_SEARCH_TABS);
			}
		});
	}
}
