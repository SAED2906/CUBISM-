package dev.cubism.mixin.end;

import dev.cubism.end.EndPlanet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.EndGatewayBlock;
import net.minecraft.world.level.block.entity.TheEndGatewayBlockEntity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.feature.configurations.EndGatewayConfiguration;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(EndGatewayBlock.class)
public abstract class EndGatewayMixin {
	@Inject(method = "getPortalDestination", at = @At("HEAD"), cancellable = true)
	private void cubism$outerEndConnection(ServerLevel source, Entity entity, BlockPos pos, CallbackInfoReturnable<DimensionTransition> cir) {
		ServerLevel overworld = source.getServer().overworld();
		var grid = EndPlanet.grid(overworld);
		if (grid == null || !(source.getBlockEntity(pos) instanceof TheEndGatewayBlockEntity gateway)) {
			return;
		}
		BlockPos exit = ((EndGatewayAccess) gateway).cubism$exit();
		BlockPos origin = EndPlanet.origin(grid);
		if (source == overworld && EndPlanet.isArena(grid, pos)) {
			ServerLevel end = source.getServer().getLevel(Level.END);
			if (end == null) {
				cir.setReturnValue(null);
				return;
			}
			if (exit == null) {
				exit = EndGatewayAccess.cubism$outerIsland(end, pos.subtract(origin)).above(10);
				EndGatewayAccess.cubism$spawnGateway(end, exit, EndGatewayConfiguration.knownExit(pos, false));
				gateway.setExitPosition(exit, false);
			}
			Vec3 destination = gateway.getPortalPosition(end, pos.subtract(origin));
			cir.setReturnValue(transition(entity, end, destination));
		} else if (source.dimension() == Level.END && exit != null && EndPlanet.isArena(grid, exit)) {
			BlockPos column = exit.offset(4 * Integer.signum(origin.getX() - exit.getX()), 0,
				4 * Integer.signum(origin.getZ() - exit.getZ()));
			overworld.getChunkAt(column);
			BlockPos feet = overworld.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING, column);
			cir.setReturnValue(transition(entity, overworld, Vec3.atBottomCenterOf(feet)));
		}
	}

	private static DimensionTransition transition(Entity entity, ServerLevel target, Vec3 destination) {
		return new DimensionTransition(target, destination, Vec3.ZERO, entity.getYRot(), entity.getXRot(),
			DimensionTransition.PLACE_PORTAL_TICKET);
	}
}
