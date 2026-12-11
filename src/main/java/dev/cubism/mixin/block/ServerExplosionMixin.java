package dev.cubism.mixin.block;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.cubism.cube.SeamLayout;
import dev.cubism.seam.SeamInteraction;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

import java.util.List;

/** Applies explosion damage and knockback across a face seam. */
@Mixin(Explosion.class)
public abstract class ServerExplosionMixin {
	@Shadow @Final private Level level;
	@Shadow public abstract Vec3 center();

	@WrapOperation(method = "explode", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/level/Level;getEntities(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"))
	private List<Entity> cubism$entitiesAcrossSeams(Level level, @Nullable Entity except, AABB box, Operation<List<Entity>> original) {
		Vec3 center = this.center();
		SeamLayout layout = SeamLayout.at(level, BlockPos.containing(center));
		return layout == null ? original.call(level, except, box)
			: SeamInteraction.acrossSeams(layout, center.x, center.z, box, area -> original.call(level, except, area));
	}

	@WrapOperation(method = "explode", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/entity/Entity;distanceToSqr(Lnet/minecraft/world/phys/Vec3;)D"))
	private double cubism$distanceAcrossSeam(Entity entity, Vec3 center, Operation<Double> original) {
		SeamLayout layout = SeamLayout.at(this.level, BlockPos.containing(center));
		return original.call(entity, layout == null ? center : SeamInteraction.intoRegionOf(layout, center, entity.getX(), entity.getZ()));
	}

	@WrapOperation(method = "explode", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getX()D"))
	private double cubism$shownX(Entity entity, Operation<Double> original) {
		return this.cubism$shownPosition(entity).x;
	}

	@WrapOperation(method = "explode", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getZ()D"))
	private double cubism$shownZ(Entity entity, Operation<Double> original) {
		return this.cubism$shownPosition(entity).z;
	}

	@WrapOperation(method = "explode", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getY()D"))
	private double cubism$shownY(Entity entity, Operation<Double> original) {
		return this.cubism$shownPosition(entity).y;
	}

	@WrapOperation(method = "explode", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getEyeY()D"))
	private double cubism$shownEyeY(Entity entity, Operation<Double> original) {
		return this.cubism$shownPosition(entity).y + original.call(entity) - entity.getY();
	}

	@Unique
	private Vec3 cubism$shownPosition(Entity entity) {
		Vec3 center = this.center();
		SeamLayout layout = SeamLayout.at(this.level, BlockPos.containing(center));
		return layout == null ? entity.position() : SeamInteraction.intoRegionOf(layout, entity.position(), center.x, center.z);
	}

	@WrapOperation(method = "getSeenPercent", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/level/Level;clip(Lnet/minecraft/world/level/ClipContext;)Lnet/minecraft/world/phys/BlockHitResult;"))
	private static BlockHitResult cubism$exposureRayAcrossSeam(Level level, ClipContext context, Operation<BlockHitResult> original, @Local(argsOnly = true) Entity entity) {
		Vec3 center = context.getTo();
		SeamLayout layout = SeamLayout.at(level, BlockPos.containing(center));
		if (layout == null) {
			return original.call(level, context);
		}
		Vec3 origin = context.getFrom();
		Vec3 shownCenter = SeamInteraction.intoRegionOf(layout, center, entity.getX(), entity.getZ());
		return SeamInteraction.clip(level, layout, new ClipContext(origin, shownCenter, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, entity));
	}

	// Rotate before NeoForge fires its knockback event and stores the network packet's velocity.
	@WrapOperation(method = "explode", at = @At(value = "INVOKE",
		target = "Lnet/neoforged/neoforge/event/EventHooks;getExplosionKnockback(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/level/Explosion;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;)Lnet/minecraft/world/phys/Vec3;"))
	private Vec3 cubism$pushInEntityRegion(Level level, Explosion explosion, Entity entity, Vec3 direction, Operation<Vec3> original) {
		Vec3 center = explosion.center();
		SeamLayout layout = SeamLayout.at(level, BlockPos.containing(center));
		Vec3 knockback = layout == null ? direction
			: SeamInteraction.turnIntoRegionOf(layout, direction, center.x, center.z, entity.getX(), entity.getZ());
		return original.call(level, explosion, entity, knockback);
	}
}
