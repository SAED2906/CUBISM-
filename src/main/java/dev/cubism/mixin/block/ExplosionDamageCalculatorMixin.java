package dev.cubism.mixin.block;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cubism.cube.SeamLayout;
import dev.cubism.seam.SeamInteraction;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ExplosionDamageCalculator;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ExplosionDamageCalculator.class)
public abstract class ExplosionDamageCalculatorMixin {
	@WrapOperation(method = "getEntityDamageAmount", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/entity/Entity;distanceToSqr(Lnet/minecraft/world/phys/Vec3;)D"))
	private double cubism$damageDistanceAcrossSeam(Entity entity, Vec3 center, Operation<Double> original) {
		SeamLayout layout = SeamLayout.at(entity.level(), BlockPos.containing(center));
		return original.call(entity, layout == null ? center : SeamInteraction.intoRegionOf(layout, center, entity.getX(), entity.getZ()));
	}
}
