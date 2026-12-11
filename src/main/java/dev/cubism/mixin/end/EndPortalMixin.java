package dev.cubism.mixin.end;

import dev.cubism.end.EndPlanet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.EndPortalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EndPortalBlock.class)
public abstract class EndPortalMixin {
	@Inject(method = "getPortalDestination", at = @At("HEAD"), cancellable = true)
	private void cubism$planetPortal(ServerLevel source, Entity entity, BlockPos pos, CallbackInfoReturnable<DimensionTransition> cir) {
		if (source.dimension() == Level.END) {
			return;
		}
		ServerLevel overworld = source.getServer().overworld();
		var grid = EndPlanet.grid(overworld);
		if (grid != null) {
			cir.setReturnValue(source == overworld && EndPlanet.isArena(grid, pos)
				? EndPlanet.leave(overworld, entity) : EndPlanet.arrive(overworld, grid));
		}
	}

	@Inject(method = "entityInside", at = @At("HEAD"), cancellable = true)
	private void cubism$planetCredits(BlockState state, Level level, BlockPos pos, Entity entity, CallbackInfo ci) {
		if (entity instanceof ServerPlayer player && !player.seenCredits && player.canUsePortal(false)
			&& level instanceof ServerLevel serverLevel) {
			var grid = EndPlanet.grid(serverLevel);
			if (grid != null && EndPlanet.isArena(grid, pos) && Shapes.joinIsNotEmpty(
				Shapes.create(entity.getBoundingBox().move(-pos.getX(), -pos.getY(), -pos.getZ())),
				state.getShape(level, pos), BooleanOp.AND)) {
				player.showEndCredits();
				ci.cancel();
			}
		}
	}
}
