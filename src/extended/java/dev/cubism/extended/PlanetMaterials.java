package dev.cubism.extended;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.minecraft.util.ColorRGBA;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ColoredFallingBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;

final class PlanetMaterials {
	private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks("cubism");
	private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems("cubism");
	private static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, "cubism");

	private PlanetMaterials() {}

	static void register(IEventBus bus) {
		var materials = new ArrayList<Supplier<? extends Item>>();
		var dust = block("moon_dust", () -> new Block(BlockBehaviour.Properties.of()
			.mapColor(MapColor.COLOR_LIGHT_GRAY).strength(0.5F).sound(SoundType.SAND)));
		materials.add(dust);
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
		BLOCKS.register("gravity_stone", PlanetMaterials::gravityStone);
		materials.add(block("fractured_gravity_stone", PlanetMaterials::gravityStone));
		materials.add(block("gravity_core", PlanetMaterials::gravityStone));
		materials.add(block("stabilised_gravity_inducer", PlanetMaterials::gravityStone));

		var contents = List.copyOf(materials);
		TABS.register("celestial", () -> CreativeModeTab.builder()
			.title(Component.translatable("itemGroup.cubism.celestial"))
			.icon(() -> new ItemStack(dust.get()))
			.displayItems((parameters, output) -> contents.forEach(item -> output.accept(item.get())))
			.build());
		BLOCKS.register(bus);
		ITEMS.register(bus);
		TABS.register(bus);
	}

	private static Supplier<? extends Item> registerBlock(String path, MapColor color, float hardness) {
		return block(path, () -> {
			var properties = BlockBehaviour.Properties.of().mapColor(color);
			return path.equals("martian_sand")
				? new ColoredFallingBlock(new ColorRGBA(0xFFA35B3C), properties.strength(hardness).sound(SoundType.SAND))
				: new Block(properties.strength(hardness, 6.0F).requiresCorrectToolForDrops()
					.sound(path.equals("titanium_block") ? SoundType.METAL : SoundType.STONE));
		});
	}

	private static Supplier<? extends Item> block(String path, Supplier<Block> factory) {
		var block = BLOCKS.register(path, factory);
		return ITEMS.register(path, () -> new BlockItem(block.get(), new Item.Properties()));
	}

	private static Supplier<? extends Item> registerItem(String path) {
		return ITEMS.register(path, () -> new Item(new Item.Properties()));
	}

	private static Block gravityStone() {
		return new Block(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_CYAN)
			.sound(SoundType.DEEPSLATE).strength(3.5F, 6.0F).requiresCorrectToolForDrops());
	}
}
