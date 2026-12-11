package dev.cubism.loot;

import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.cubism.CubismMod;
import dev.cubism.worldgen.CubeSettings;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;
import net.minecraft.world.level.storage.loot.predicates.LootItemConditionType;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.RegisterEvent;
import org.slf4j.Logger;

/** Trades, gifts and drops for items that can be missing from a finite cube. */
public final class ExtraItemSources {
	private static final Logger LOGGER = LogUtils.getLogger();
	private static final ResourceLocation CONDITION_ID = ResourceLocation.fromNamespaceAndPath(CubismMod.MOD_ID, "extra_item_sources");
	private static final LootItemConditionType CONDITION = new LootItemConditionType(MapCodec.unit(new Condition()));

	public static boolean enabled(ServerLevel level) {
		return CubeSettings.of(level.getServer().overworld().getChunkSource().getGenerator()).extraItemSources();
	}

	/** Reads the same trade definitions as newer releases, through the 1.21.1 item stack codecs. */
	public static void addTradeSet(ServerLevel level, MerchantOffers offers, RandomSource random, String path) {
		ResourceLocation id = ResourceLocation.fromNamespaceAndPath(CubismMod.MOD_ID, path);
		Optional<TradeSet> trades = read(level, id.withPrefix("trade_set/").withSuffix(".json"), TradeSet.CODEC);
		if (trades.isEmpty()) {
			return;
		}
		List<MerchantOffer> available = new ArrayList<>();
		for (ResourceLocation trade : trades.get().trades()) {
			read(level, trade.withPrefix("villager_trade/").withSuffix(".json"), Trade.CODEC)
				.map(Trade::createOffer).ifPresent(available::add);
		}
		for (int i = 0; i < trades.get().amount() && !available.isEmpty(); i++) {
			offers.add(available.remove(random.nextInt(available.size())));
		}
	}

	private static <T> Optional<T> read(ServerLevel level, ResourceLocation file, Codec<T> codec) {
		var resource = level.getServer().getResourceManager().getResource(file);
		if (resource.isEmpty()) {
			return Optional.empty();
		}
		try (var reader = resource.get().openAsReader()) {
			var ops = level.registryAccess().createSerializationContext(JsonOps.INSTANCE);
			// A trade for an item introduced after 1.21.1 is left out of its available pool.
			return codec.parse(ops, JsonParser.parseReader(reader)).resultOrPartial(
				error -> LOGGER.debug("Ignoring unavailable or invalid Cubism trade in {}: {}", file, error));
		} catch (IOException | com.google.gson.JsonParseException e) {
			LOGGER.warn("Could not read Cubism trade resource {}", file, e);
			return Optional.empty();
		}
	}

	private record TradeSet(int amount, List<ResourceLocation> trades) {
		private static final Codec<TradeSet> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			Codec.intRange(0, Integer.MAX_VALUE).fieldOf("amount").forGetter(TradeSet::amount),
			ResourceLocation.CODEC.listOf().fieldOf("trades").forGetter(TradeSet::trades)
		).apply(instance, TradeSet::new));
	}

	private record Trade(ItemCost wants, ItemStack gives, int maxUses, int xp, float reputationDiscount) {
		private static final Codec<Trade> CODEC = RecordCodecBuilder.create(instance -> instance.group(
			ItemCost.CODEC.fieldOf("wants").forGetter(Trade::wants),
			ItemStack.CODEC.fieldOf("gives").forGetter(Trade::gives),
			Codec.intRange(1, Integer.MAX_VALUE).fieldOf("max_uses").forGetter(Trade::maxUses),
			Codec.intRange(0, Integer.MAX_VALUE).fieldOf("xp").forGetter(Trade::xp),
			Codec.FLOAT.fieldOf("reputation_discount").forGetter(Trade::reputationDiscount)
		).apply(instance, Trade::new));

		private MerchantOffer createOffer() {
			return new MerchantOffer(this.wants, this.gives, this.maxUses, this.xp, this.reputationDiscount);
		}
	}

	private record Condition() implements LootItemCondition {
		@Override
		public LootItemConditionType getType() {
			return CONDITION;
		}

		@Override
		public boolean test(LootContext context) {
			return enabled(context.getLevel());
		}
	}

	public static void register(IEventBus bus) {
		bus.addListener((RegisterEvent event) ->
			event.register(Registries.LOOT_CONDITION_TYPE, CONDITION_ID, () -> CONDITION));
	}

	private ExtraItemSources() {}
}
