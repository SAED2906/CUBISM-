package dev.cubism.mixin.entity;

import dev.cubism.gravity.GravityEntityAccess;
import dev.cubism.seam.SeamCrossing;
import dev.cubism.cube.SeamLayout;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Boats add their own pull in {@code floatBoat}, not in {@code applyGravity}. In the air over an edge, that pull turns
 * to the edge pull, as for other entities. Without it, a boat that falls off an edge crosses the diagonal back and
 * forth.
 */
@Mixin(Boat.class)
public abstract class AbstractBoatMixin {
	@Shadow private Boat.Status status;

	@Inject(method = "floatBoat", at = @At("TAIL"))
	private void cubism$edgeGravity(CallbackInfo ci) {
		Boat self = (Boat) (Object) this;
		if (this.status != Boat.Status.IN_AIR) {
			return;
		}
		SeamLayout layout = SeamLayout.of(self);
		if (layout == null) return;
		double gravity = self.getGravity();
		Vec3 pull = SeamCrossing.spacePull(layout, self);
		if (pull == null) {
			Vec3 direction = ((GravityEntityAccess) self).cubism$edgePull();
			double strength = layout.gravity.surfaceGravity();
			pull = direction == null ? new Vec3(0.0, -strength, 0.0) : direction.scale(strength);
		}
		self.setDeltaMovement(self.getDeltaMovement().add(pull.x * gravity, (pull.y + 1.0) * gravity, pull.z * gravity));
	}

	/**
	 * Over a rounded edge the sea stands in steps. Vanilla counts a boat as under water when water anywhere over its
	 * wide box reaches above its top, and the water of the next higher step did, so the boat sank at each step. On the
	 * curve only the water over the middle of the boat counts; the higher step then lifts the boat as a water level.
	 */
	@Inject(method = "isUnderwater", at = @At("HEAD"), cancellable = true)
	private void cubism$underwaterOnCurve(CallbackInfoReturnable<Boat.Status> cir) {
		Boat self = (Boat) (Object) this;
		SeamLayout layout = SeamLayout.of(self);
		if (layout == null || !layout.inRoundedEdgeBand(Mth.floor(self.getX()), Mth.floor(self.getZ()))) {
			return;
		}
		AABB box = self.getBoundingBox();
		BlockPos pos = BlockPos.containing(self.getX(), box.maxY, self.getZ());
		FluidState fluid = self.level().getFluidState(pos);
		if (fluid.is(FluidTags.WATER) && box.maxY + 0.001 < pos.getY() + fluid.getHeight(self.level(), pos)) {
			cir.setReturnValue(fluid.isSource() ? Boat.Status.UNDER_WATER : Boat.Status.UNDER_FLOWING_WATER);
		} else {
			cir.setReturnValue(null);
		}
	}
}
