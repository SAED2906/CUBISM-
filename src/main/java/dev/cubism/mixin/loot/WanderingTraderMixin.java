package dev.cubism.mixin.loot;

import dev.cubism.loot.ExtraItemSources;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.WanderingTrader;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(WanderingTrader.class)
public abstract class WanderingTraderMixin {
	@Inject(method = "updateTrades", at = @At("TAIL"))
	private void cubism$addExtraItemTrades(CallbackInfo ci) {
		WanderingTrader trader = (WanderingTrader) (Object) this;
		if (trader.level() instanceof ServerLevel level && ExtraItemSources.enabled(level)) {
			for (String set : new String[] {"common", "uncommon", "echo_shard"}) {
				ExtraItemSources.addTradeSet(level, trader.getOffers(), trader.getRandom(), "wandering_trader/" + set);
			}
		}
	}
}
