package dev.cubism.client.mixin.render;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cubism.client.SeamClient;
import dev.cubism.seam.SeamInteraction;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(EntityRenderDispatcher.class)
public abstract class SeamEntityDistancesMixin {
	@WrapOperation(method = "distanceToSqr(DDD)D", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/phys/Vec3;distanceToSqr(DDD)D"))
	private double cubism$shadowDistance(Vec3 camera, double x, double y, double z, Operation<Double> original) {
		var layout = SeamClient.layout;
		return original.call(layout == null ? camera : SeamInteraction.intoRegionOf(layout, camera, x, z), x, y, z);
	}

	@WrapOperation(method = "distanceToSqr(Lnet/minecraft/world/entity/Entity;)D", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/phys/Vec3;distanceToSqr(Lnet/minecraft/world/phys/Vec3;)D"))
	private double cubism$nameTagDistance(Vec3 camera, Vec3 entity, Operation<Double> original) {
		var layout = SeamClient.layout;
		return original.call(layout == null ? camera : SeamInteraction.intoRegionOf(layout, camera, entity.x, entity.z), entity);
	}
}
