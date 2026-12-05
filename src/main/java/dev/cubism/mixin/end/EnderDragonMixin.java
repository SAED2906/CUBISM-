package dev.cubism.mixin.end;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cubism.end.EndPillarGrids;
import dev.cubism.end.EndDragonOrientation;
import dev.cubism.end.EndPlanet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.entity.boss.enderdragon.EnderDragonPart;
import org.joml.Vector3f;
import net.minecraft.world.entity.boss.enderdragon.phases.DragonPhaseInstance;
import net.minecraft.world.entity.boss.enderdragon.phases.EnderDragonPhase;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

@Mixin(EnderDragon.class)
public abstract class EnderDragonMixin {
	@Shadow private BlockPos fightOrigin;
	@Unique private Vec3 cubism$orbitTarget;
	@Unique private int cubism$orbitTicks;
	@Unique private boolean cubism$visitedSouth;

	@Inject(method = "aiStep", at = @At("HEAD"))
	private void cubism$restoreFightOrigin(CallbackInfo ci) {
		this.cubism$orbitTarget = null;
		EnderDragon dragon = (EnderDragon) (Object) this;
		if (this.fightOrigin.equals(BlockPos.ZERO) && dragon.level() instanceof ServerLevel level
			&& level.getDragonFight() != null && dragon.getUUID().equals(level.getDragonFight().dragonUUID())) {
			BlockPos origin = EndPlanet.fightOrigin(level);
			if (origin != null) {
				dragon.setFightOrigin(origin);
			}
		}
		if (dragon.getFightOrigin().equals(BlockPos.ZERO) || !(dragon.level() instanceof ServerLevel level)) {
			return;
		}
		var grid = EndPlanet.grid(level);
		if (grid == null || !dragon.getFightOrigin().equals(EndPlanet.origin(grid))) {
			return;
		}
		if (dragon.getPhaseManager().getCurrentPhase().getPhase() != EnderDragonPhase.HOLDING_PATTERN) {
			this.cubism$orbitTicks = 0;
			this.cubism$visitedSouth = false;
			return;
		}
		this.cubism$orbitTicks++;
		double altitude = dragon.getY() - grid.offsetY(0) - 0.5;
		this.cubism$visitedSouth |= altitude < -45;
		if (this.cubism$visitedSouth && this.cubism$orbitTicks >= 240 && altitude > 50) {
			dragon.getPhaseManager().setPhase(EnderDragonPhase.LANDING_APPROACH);
		}
	}

	@WrapOperation(method = "aiStep", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/entity/boss/enderdragon/phases/DragonPhaseInstance;getFlyTargetLocation()Lnet/minecraft/world/phys/Vec3;"))
	private Vec3 cubism$orbitBothHemispheres(DragonPhaseInstance phase, Operation<Vec3> original) {
		EnderDragon dragon = (EnderDragon) (Object) this;
		if (phase.getPhase() == EnderDragonPhase.HOLDING_PATTERN && dragon.level() instanceof ServerLevel level) {
			var grid = EndPlanet.grid(level);
			if (grid != null && dragon.getFightOrigin().equals(EndPlanet.origin(grid))) {
				Vec3 body = grid.cubeOffset(0, dragon.getX(), dragon.getY(), dragon.getZ());
				// A tilted loop stays clear of the rounded planet at both poles and crosses the equator twice.
				double projected = (body.y * 69 + body.z * 45) / (69 * 69 + 45 * 45);
				double angle = Math.atan2(projected, body.x / 74.0) + 0.24;
				double vertical = Math.sin(angle);
				this.cubism$orbitTarget = EndPillarGrids.storage(grid, 0, new Vec3(74 * Math.cos(angle), 69 * vertical, 45 * vertical));
				return this.cubism$orbitTarget;
			}
		}
		return original.call(phase);
	}

	/** The custom holding pattern owns yaw while it controls the dragon's movement. */
	@WrapOperation(method = "aiStep", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/entity/boss/enderdragon/EnderDragon;setYRot(F)V", ordinal = 2))
	private void cubism$avoidDoubleSteering(EnderDragon dragon, float yaw, Operation<Void> original) {
		if (this.cubism$orbitTarget == null) {
			original.call(dragon, yaw);
		}
	}

	@WrapOperation(method = "aiStep", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/entity/boss/enderdragon/EnderDragon;move(Lnet/minecraft/world/entity/MoverType;Lnet/minecraft/world/phys/Vec3;)V"))
	private void cubism$steerAroundEnd(EnderDragon dragon, MoverType type, Vec3 motion, Operation<Void> original) {
		if (this.cubism$orbitTarget != null) {
			Vec3 course = this.cubism$orbitTarget.subtract(dragon.position()).normalize();
			motion = dragon.getDeltaMovement().lerp(course.scale(1.05), 0.45);
			dragon.setDeltaMovement(motion);
			float yaw = 180.0F - (float) Math.toDegrees(Math.atan2(motion.x, motion.z));
			dragon.setYRot(dragon.getYRot() + Mth.clamp(Mth.wrapDegrees(yaw - dragon.getYRot()), -6, 6));
		}
		original.call(dragon, type, motion);
	}

	@WrapOperation(method = "tickPart", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/entity/boss/enderdragon/EnderDragonPart;setPos(DDD)V"))
	private void cubism$keepHitboxesWithDragon(EnderDragonPart part, double x, double y, double z, Operation<Void> original) {
		EnderDragon dragon = (EnderDragon) (Object) this;
		var layout = EndDragonOrientation.planet(dragon);
		if (layout != null) {
			var history = dragon.flightHistory;
			var attitude = EndDragonOrientation.attitude(history.get(7).yRot(), (float) (history.get(5).y() - history.get(10).y()) * 10);
			float roll = EndDragonOrientation.roll(layout, dragon.position(), attitude);
			var offset = new Vector3f((float) (x - dragon.getX()), (float) (y - dragon.getY()), (float) (z - dragon.getZ()));
			attitude.transformInverse(offset);
			offset.rotateZ(roll);
			attitude.transform(offset);
			x = dragon.getX() + offset.x;
			y = dragon.getY() + offset.y;
			z = dragon.getZ() + offset.z;
		}
		original.call(part, x, y, z);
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
