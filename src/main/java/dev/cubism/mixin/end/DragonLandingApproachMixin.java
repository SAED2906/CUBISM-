package dev.cubism.mixin.end;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.phases.AbstractDragonPhaseInstance;
import net.minecraft.world.entity.boss.enderdragon.phases.DragonLandingApproachPhase;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(DragonLandingApproachPhase.class)
public abstract class DragonLandingApproachMixin extends AbstractDragonPhaseInstance {
	protected DragonLandingApproachMixin(EnderDragon dragon) {
		super(dragon);
	}

	@ModifyExpressionValue(method = "findNewTarget",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;getX()D"))
	private double cubism$localPlayerX(double x) {
		return x - this.dragon.getFightOrigin().getX();
	}

	@ModifyExpressionValue(method = "findNewTarget",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;getZ()D"))
	private double cubism$localPlayerZ(double z) {
		return z - this.dragon.getFightOrigin().getZ();
	}

	@WrapOperation(method = "findNewTarget",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/boss/enderdragon/EnderDragon;findClosestNode(DDD)I"))
	private int cubism$findApproachNode(EnderDragon dragon, double x, double y, double z, Operation<Integer> original) {
		BlockPos origin = dragon.getFightOrigin();
		return original.call(dragon, x + origin.getX(), y, z + origin.getZ());
	}
}
