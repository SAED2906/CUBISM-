package dev.cubism.mixin.entity;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cubism.seam.SeamCrossing;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Gives a cart one movement step per tick while crossing the gap between two faces. */
@Mixin(AbstractMinecart.class)
public abstract class AbstractMinecartMixin {
	@Unique private static final double MIN_REST = 0.25;

	@WrapOperation(method = "tick", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/entity/vehicle/AbstractMinecart;moveAlongTrack(Lnet/minecraft/core/BlockPos;Lnet/minecraft/world/level/block/state/BlockState;)V"))
	private void cubism$guideOnTrack(AbstractMinecart cart, BlockPos pos, BlockState state, Operation<Void> original) {
		double rest = SeamCrossing.guideAcross(cart);
		if (rest < 0.0) {
			original.call(cart, pos, state);
		} else if (rest >= MIN_REST) {
			cart.setDeltaMovement(cart.getDeltaMovement().scale(rest));
			BlockPos arrival = cart.blockPosition();
			BlockState rail = cart.level().getBlockState(arrival);
			if (!net.minecraft.world.level.block.BaseRailBlock.isRail(rail)) {
				arrival = arrival.below();
				rail = cart.level().getBlockState(arrival);
			}
			if (net.minecraft.world.level.block.BaseRailBlock.isRail(rail)) {
				original.call(cart, arrival, rail);
			}
			cart.setDeltaMovement(cart.getDeltaMovement().scale(1.0 / rest));
		}
	}

	@WrapOperation(method = "tick", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/entity/vehicle/AbstractMinecart;comeOffTrack()V"))
	private void cubism$guideOffTrack(AbstractMinecart cart, Operation<Void> original) {
		if (SeamCrossing.guideAcross(cart) < 0.0) {
			original.call(cart);
		}
	}
}
