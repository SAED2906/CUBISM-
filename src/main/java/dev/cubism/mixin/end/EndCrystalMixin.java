package dev.cubism.mixin.end;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cubism.end.OrbitalCrystal;
import dev.cubism.end.OrbitalPillars;
import dev.cubism.end.EndPlanet;
import dev.cubism.cube.SeamLayout;
import net.minecraft.core.BlockPos;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EndCrystal.class)
public abstract class EndCrystalMixin implements OrbitalCrystal {
	@Unique
	private static final EntityDataAccessor<Integer> cubism$SLOT =
		SynchedEntityData.defineId(EndCrystal.class, EntityDataSerializers.INT);

	@Inject(method = "defineSynchedData", at = @At("TAIL"))
	private void cubism$defineSlot(SynchedEntityData.Builder builder, CallbackInfo ci) {
		builder.define(cubism$SLOT, -1);
	}

	@Override
	public int cubism$orbitalSlot() {
		return ((EndCrystal) (Object) this).getEntityData().get(cubism$SLOT);
	}

	@Override
	public void cubism$orbitalSlot(int slot) {
		((EndCrystal) (Object) this).getEntityData().set(cubism$SLOT, slot);
	}

	@Inject(method = "tick", at = @At("HEAD"))
	private void cubism$positionBeforeCombat(CallbackInfo ci) {
		int slot = this.cubism$orbitalSlot();
		if (slot < 0) {
			return;
		}
		EndCrystal crystal = (EndCrystal) (Object) this;
		SeamLayout layout = SeamLayout.of(crystal);
		if (layout != null && layout.gridId().equals(EndPlanet.ID)) {
			crystal.setPos(OrbitalPillars.position(layout, slot, crystal.level().getGameTime()));
		}
	}

	@WrapOperation(method = "tick",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;setBlockAndUpdate(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)Z"))
	private boolean cubism$noFireTrail(ServerLevel level, BlockPos pos, BlockState fire, Operation<Boolean> original) {
		// A moving crystal would otherwise leave a ring of floating fire. Preserve vanilla crystals in the End.
		return level.dimension() != Level.OVERWORLD && original.call(level, pos, fire);
	}
}
