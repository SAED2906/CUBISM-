package dev.cubism.mixin.end;

import dev.cubism.end.EndPlanet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

@Mixin(EnderDragon.class)
public abstract class EnderDragonMixin {
	@Shadow private BlockPos fightOrigin;

	@Inject(method = "aiStep", at = @At("HEAD"))
	private void cubism$restoreFightOrigin(CallbackInfo ci) {
		EnderDragon dragon = (EnderDragon) (Object) this;
		if (this.fightOrigin.equals(BlockPos.ZERO) && dragon.level() instanceof ServerLevel level
			&& level.getDragonFight() != null && dragon.getUUID().equals(level.getDragonFight().dragonUUID())) {
			BlockPos origin = EndPlanet.fightOrigin(level);
			if (origin != null) {
				dragon.setFightOrigin(origin);
			}
		}
	}

	@ModifyArg(method = "findClosestNode()I",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getHeightmapPos(Lnet/minecraft/world/level/levelgen/Heightmap$Types;Lnet/minecraft/core/BlockPos;)Lnet/minecraft/core/BlockPos;"), index = 1)
	private BlockPos cubism$pathHeight(BlockPos local) {
		return local.offset(this.fightOrigin);
	}

	@ModifyArgs(method = "findClosestNode()I",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/pathfinder/Node;<init>(III)V"))
	private void cubism$pathNode(Args args) {
		args.set(0, (int) args.get(0) + this.fightOrigin.getX());
		args.set(2, (int) args.get(2) + this.fightOrigin.getZ());
	}
}
