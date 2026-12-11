package dev.cubism.client.mixin.player;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cubism.client.CubeFlight;
import dev.cubism.client.SeamClient;
import dev.cubism.cube.SeamLayout;
import dev.cubism.end.EndCrystalTargeting;
import dev.cubism.seam.SeamInteraction;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

import java.util.function.Predicate;

@Mixin(GameRenderer.class)
public abstract class GameRendererPickMixin {
	// Find the nearest hit in the shown frame before converting it to the position used by interaction.
	@ModifyExpressionValue(method = "pick(F)V", at = @At(value = "INVOKE", target =
		"Lnet/minecraft/client/renderer/GameRenderer;pick(Lnet/minecraft/world/entity/Entity;DDF)Lnet/minecraft/world/phys/HitResult;"))
	private HitResult cubism$targetOwner(HitResult hit) {
		return SeamClient.layout == null ? hit : SeamInteraction.toOwner(SeamClient.layout, hit);
	}

	// The pick starts at the eye that the camera shows, which stands along the air frame in flight.
	@WrapOperation(
		method = "pick(Lnet/minecraft/world/entity/Entity;DDF)Lnet/minecraft/world/phys/HitResult;",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getEyePosition(F)Lnet/minecraft/world/phys/Vec3;")
	)
	private Vec3 cubism$pickFromShownEye(Entity camera, float partialTicks, Operation<Vec3> original) {
		return CubeFlight.eyePosition(camera, partialTicks, original.call(camera, partialTicks));
	}

	@WrapOperation(
		method = "pick(Lnet/minecraft/world/entity/Entity;DDF)Lnet/minecraft/world/phys/HitResult;",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;pick(DFZ)Lnet/minecraft/world/phys/HitResult;")
	)
	private HitResult cubism$pickBlockFromShownEye(Entity camera, double reach, float partialTicks, boolean hitFluids, Operation<HitResult> original) {
		SeamLayout layout = SeamLayout.of(camera);
		if (layout == null) {
			return original.call(camera, reach, partialTicks, hitFluids);
		}
		Vec3 eye = camera.getEyePosition(partialTicks);
		Vec3 shown = CubeFlight.eyePosition(camera, partialTicks, eye);
		if (shown.equals(eye)) {
			return original.call(camera, reach, partialTicks, hitFluids);
		}
		Vec3 end = shown.add(camera.getViewVector(partialTicks).scale(reach));
		ClipContext.Fluid fluid = hitFluids ? ClipContext.Fluid.ANY : ClipContext.Fluid.NONE;
		return SeamInteraction.clip(camera.level(), layout, new ClipContext(shown, end, ClipContext.Block.OUTLINE, fluid, camera));
	}

	/**
	 * The crosshair also finds entities stored in a neighbor face region where the seam shows them. The ray moves into
	 * each neighbor region, and a hit there moves back to where it shows.
	 */
	@WrapOperation(
		method = "pick(Lnet/minecraft/world/entity/Entity;DDF)Lnet/minecraft/world/phys/HitResult;",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/projectile/ProjectileUtil;getEntityHitResult(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/Vec3;Lnet/minecraft/world/phys/AABB;Ljava/util/function/Predicate;D)Lnet/minecraft/world/phys/EntityHitResult;")
	)
	private @Nullable EntityHitResult cubism$pickAcrossSeams(
		Entity camera, Vec3 from, Vec3 to, AABB box, Predicate<Entity> matching, double maxDistanceSq, Operation<EntityHitResult> original
	) {
		Predicate<Entity> ordinary = matching.and(entity -> !EndCrystalTargeting.isOrbital(entity));
		EntityHitResult nearest = original.call(camera, from, to, box, ordinary, maxDistanceSq);
		SeamLayout layout = SeamLayout.of(camera);
		int face = layout == null ? -1 : SeamInteraction.regionFace(layout, from.x, from.z);
		if (face < 0) {
			return nearest;
		}
		double nearestSq = nearest == null ? maxDistanceSq : nearest.getLocation().distanceToSqr(from);
		var crystals = EndCrystalTargeting.hits(camera.level(), camera, from, to, matching, 0, true, ClipContext.Block.OUTLINE);
		if (!crystals.isEmpty()) {
			EntityHitResult crystal = crystals.getFirst();
			double distance = from.distanceToSqr(crystal.getLocation());
			if (distance < nearestSq) {
				nearest = crystal;
				nearestSq = distance;
			}
		}
		int regions = layout.hasSpace() ? SeamLayout.SPACE + 1 : SeamLayout.FACES.length;
		for (int other = 0; other < regions; other++) {
			int[] there = layout.motion(face, other);
			// The End's dragon and orbital crystals keep their entity positions in the north chart.
			boolean endFight = other == 0 && layout.gridId().equals(dev.cubism.end.EndPlanet.ID);
			if (other == face || there[4] == -1 && face != SeamLayout.SPACE && other != SeamLayout.SPACE && !endFight) {
				continue;
			}
			Vec3 movedFrom = SeamInteraction.move(there, from);
			Vec3 movedTo = SeamInteraction.move(there, to);
			EntityHitResult hit = original.call(camera, movedFrom, movedTo, new AABB(movedFrom, movedTo).inflate(1.0), ordinary, nearestSq);
			if (hit != null) {
				Vec3 shown = SeamInteraction.move(layout.motion(other, face), hit.getLocation());
				double distanceSq = shown.distanceToSqr(from);
				if (distanceSq < nearestSq) {
					nearest = new EntityHitResult(hit.getEntity(), shown);
					nearestSq = distanceSq;
				}
			}
		}
		return nearest;
	}
}
