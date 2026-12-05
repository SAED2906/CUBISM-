package dev.cubism.mixin.end;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.cubism.end.EndCrystalTargeting;
import java.util.ArrayList;
import java.util.Collection;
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
		return normal == null || hit.getLocation().distanceToSqr(from) < normal.getLocation().distanceToSqr(from) ? hit : normal;
	}

	@ModifyReturnValue(method = "getManyEntityHitResult(Lnet/minecraft/world/level/Level;Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;FLnet/minecraft/world/level/ClipContext$Block;ZZ)Ljava/util/Collection;",
		at = @At("RETURN"))
	private static Collection<EntityHitResult> cubism$hitOrbitalCrystals(Collection<EntityHitResult> normal,
		@Local(argsOnly = true) Level level, @Local(argsOnly = true) Entity source, @Local(argsOnly = true, ordinal = 0) Vec3 from,
		@Local(argsOnly = true, ordinal = 1) Vec3 to, @Local(argsOnly = true) Predicate<Entity> accepts, @Local(argsOnly = true) float margin,
		@Local(argsOnly = true) ClipContext.Block blocks, @Local(argsOnly = true, ordinal = 0) boolean allowInside) {
		List<EntityHitResult> hits = EndCrystalTargeting.hits(level, source, from, to, accepts, margin, allowInside, blocks);
		if (hits.isEmpty()) {
			return normal;
		}
		List<EntityHitResult> combined = new ArrayList<>(normal);
		combined.removeIf(hit -> hits.stream().anyMatch(other -> other.getEntity() == hit.getEntity()));
		combined.addAll(hits);
		return combined;
	}
}
