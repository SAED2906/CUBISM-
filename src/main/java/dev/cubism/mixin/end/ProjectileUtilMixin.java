package dev.cubism.mixin.end;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.cubism.end.EndCrystalTargeting;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(ProjectileUtil.class)
public abstract class ProjectileUtilMixin {
	@ModifyReturnValue(method = "getEntityHitResult(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;F)Lnet/minecraft/world/phys/EntityHitResult;",
		at = @At("RETURN"))
	private static @Nullable EntityHitResult cubism$hitOrbitalCrystal(@Nullable EntityHitResult normal,
		@Local(argsOnly = true) Level level, @Local(argsOnly = true) Entity source, @Local(argsOnly = true, ordinal = 0) Vec3 from,
		@Local(argsOnly = true, ordinal = 1) Vec3 to, @Local(argsOnly = true) Predicate<Entity> accepts, @Local(argsOnly = true) float margin) {
		List<EntityHitResult> hits = EndCrystalTargeting.hits(level, source, from, to, accepts, margin, false, ClipContext.Block.COLLIDER);
		if (hits.isEmpty()) {
			return normal;
		}
		EntityHitResult hit = hits.getFirst();
		if (normal == null || EndCrystalTargeting.isOrbital(normal.getEntity()) && hit.getEntity() == normal.getEntity()) {
			return hit;
		}
		// This overload returns the entity centre in 1.21.1. Compare against the vanilla box intersection.
		double normalDistance = normal.getEntity().getBoundingBox().inflate(margin).clip(from, to)
			.map(from::distanceToSqr).orElse(Double.POSITIVE_INFINITY);
		return hit.getLocation().distanceToSqr(from) < normalDistance ? hit : normal;
	}

	@ModifyReturnValue(method = "getEntityHitResult(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;D)Lnet/minecraft/world/phys/EntityHitResult;",
		at = @At("RETURN"))
	private static @Nullable EntityHitResult cubism$pickOrbitalCrystal(@Nullable EntityHitResult normal,
		@Local(argsOnly = true) Entity source, @Local(argsOnly = true, ordinal = 0) Vec3 from,
		@Local(argsOnly = true, ordinal = 1) Vec3 to, @Local(argsOnly = true) Predicate<Entity> accepts, @Local(argsOnly = true) double limit) {
		List<EntityHitResult> hits = EndCrystalTargeting.hits(source.level(), source, from, to, accepts, 0.0, true, ClipContext.Block.OUTLINE);
		if (hits.isEmpty()) {
			return normal;
		}
		EntityHitResult hit = hits.getFirst();
		double distance = hit.getLocation().distanceToSqr(from);
		if (distance < limit && (normal == null || distance < normal.getLocation().distanceToSqr(from)
			|| hit.getEntity() == normal.getEntity())) {
			return hit;
		}
		return normal;
	}
}
