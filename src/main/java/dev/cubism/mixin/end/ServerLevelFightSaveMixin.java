package dev.cubism.mixin.end;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cubism.end.EndPlanet;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.dimension.end.EndDragonFight;
import net.minecraft.world.level.storage.WorldData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ServerLevel.class)
public abstract class ServerLevelFightSaveMixin {
	@WrapOperation(method = "saveLevelData", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/level/storage/WorldData;setEndDragonFightData(Lnet/minecraft/world/level/dimension/end/EndDragonFight$Data;)V"))
	private void cubism$savePlanetFight(WorldData worldData, EndDragonFight.Data state, Operation<Void> original) {
		ServerLevel level = (ServerLevel) (Object) this;
		if (EndPlanet.fightOrigin(level) != null) {
			EndPlanet.saveFight(level, state);
		} else {
			original.call(worldData, state);
		}
	}
}
