package dev.cubism.mixin.entity;

import dev.cubism.cube.SeamLayout;
import dev.cubism.seam.SeamCrossing;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Rail slopes pull along the turned gravity over a rounded edge (SeamCrossing.slopePull) in place of the storage down. */
@Mixin(AbstractMinecart.class)
public abstract class OldMinecartBehaviorMixin {
	@ModifyExpressionValue(method = "moveAlongTrack", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/entity/vehicle/AbstractMinecart;getSlopeAdjustment()D"))
	private double cubism$noStraightSlide(double slideSpeed) {
		return this.cubism$turned() ? 0.0 : slideSpeed;
	}

	/**
	 * Vanilla also speeds a cart up by the drop of its storage height after a move. The rails across a cut corner drop
	 * toward the seam in the storage of both faces, so a cart sped up toward the seam and slowed down away from it,
	 * against the slope of {@link SeamCrossing#slopePull}.
	 */
	@ModifyConstant(method = "moveAlongTrack", require = 1, constant = @Constant(doubleValue = 0.05))
	private double cubism$noStraightDrop(double rate) {
		return this.cubism$turned() ? 0.0 : rate;
	}

	@Unique
	private boolean cubism$turned() {
		AbstractMinecart cart = (AbstractMinecart) (Object) this;
		SeamLayout layout = SeamLayout.of(cart);
		if (layout == null) {
			return false;
		}
		Vec3 center = cart.getBoundingBox().getCenter();
		return layout.gravity.airGravity(center.x, center.y, center.z) != null;
	}

	/** Before vanilla reads the speed: it keeps the speed in a local and sets it back after the slope. */
	@Inject(method = "moveAlongTrack", at = @At("HEAD"))
	private void cubism$turnedSlide(BlockPos pos, BlockState state, CallbackInfo ci) {
		AbstractMinecart cart = (AbstractMinecart) (Object) this;
		if (!(state.getBlock() instanceof BaseRailBlock rail)) {
			return;
		}
		Vec3 pull = SeamCrossing.slopePull(cart, rail.getRailDirection(state, cart.level(), pos, cart), cart.isInWater() ? cart.getSlopeAdjustment() * 0.2 : cart.getSlopeAdjustment());
		if (pull != null) {
			cart.setDeltaMovement(cart.getDeltaMovement().add(pull));
		}
	}
}
