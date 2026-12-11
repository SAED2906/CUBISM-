package dev.cubism.mixin.loot;

import dev.cubism.loot.ExtraItemSources;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.npc.Villager;
import net.minecraft.world.entity.npc.VillagerData;
import net.minecraft.world.entity.npc.VillagerProfession;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(Villager.class)
public abstract class VillagerMixin {
	@Inject(method = "updateTrades", at = @At("TAIL"))
	private void cubism$addExtraItemTrades(CallbackInfo ci) {
		Villager villager = (Villager) (Object) this;
		if (!(villager.level() instanceof ServerLevel level)) {
			return;
		}
		VillagerData data = villager.getVillagerData();
		if (ExtraItemSources.enabled(level)) {
			var profession = BuiltInRegistries.VILLAGER_PROFESSION.getKey(data.getProfession());
			if (profession != null) {
				ExtraItemSources.addTradeSet(level, villager.getOffers(), villager.getRandom(),
					profession.getPath() + "/level_" + data.getLevel());
			}
		}
		if (data.getLevel() == 2 && data.getProfession() == VillagerProfession.ARMORER) {
			ExtraItemSources.addTradeSet(level, villager.getOffers(), villager.getRandom(), "armorer/heavy_upgrade_smithing_template");
		}
	}
}
