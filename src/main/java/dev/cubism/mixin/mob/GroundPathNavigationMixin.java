package dev.cubism.mixin.mob;

import dev.cubism.cube.SeamLayout;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.Path;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(GroundPathNavigation.class)
public abstract class GroundPathNavigationMixin extends PathNavigation {
	protected GroundPathNavigationMixin(Mob mob, Level level) {
		super(mob, level);
	}

	/** The cleared storage column across the seam has no surface for vanilla's vertical search to find. */
	@Inject(method = "createPath(Lnet/minecraft/core/BlockPos;I)Lnet/minecraft/world/level/pathfinder/Path;",
		at = @At("HEAD"), cancellable = true)
	private void cubism$keepTargetAcrossSeam(BlockPos pos, int reachRange, CallbackInfoReturnable<Path> cir) {
		SeamLayout layout = SeamLayout.of(this.level);
		if (layout != null && !layout.insideWedge(pos.getX(), pos.getY(), pos.getZ())) {
			cir.setReturnValue(super.createPath(pos, reachRange));
		}
	}
}
