package dev.cubism.client.mixin.render;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.cubism.client.CrossingCarts;
import net.minecraft.client.renderer.entity.MinecartRenderer;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(MinecartRenderer.class)
public abstract class AbstractMinecartRendererMixin {
	@WrapOperation(method = "render(Lnet/minecraft/world/entity/vehicle/AbstractMinecart;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/vehicle/AbstractMinecart;getPos(DDD)Lnet/minecraft/world/phys/Vec3;"))
	private Vec3 cubism$findRail(AbstractMinecart cart, double x, double y, double z, Operation<Vec3> original) {
		Vec3 rail = original.call(cart, x, y, z);
		CrossingCarts.updatePose(cart, rail != null);
		return rail;
	}

	@ModifyExpressionValue(method = "render(Lnet/minecraft/world/entity/vehicle/AbstractMinecart;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/util/Mth;lerp(FFF)F", ordinal = 0))
	private float cubism$pitchBetweenRails(float vanilla, @Local(argsOnly = true) AbstractMinecart cart) {
		return CrossingCarts.pitch(cart, vanilla);
	}

	@WrapOperation(method = "render(Lnet/minecraft/world/entity/vehicle/AbstractMinecart;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
		at = @At(value = "INVOKE", target = "Lcom/mojang/math/Axis;rotationDegrees(F)Lorg/joml/Quaternionf;", ordinal = 0))
	private org.joml.Quaternionf cubism$yawBetweenRails(com.mojang.math.Axis axis, float degrees,
		Operation<org.joml.Quaternionf> original, @Local(argsOnly = true) AbstractMinecart cart) {
		return original.call(axis, 180.0F - CrossingCarts.yaw(cart, 180.0F - degrees));
	}
}
