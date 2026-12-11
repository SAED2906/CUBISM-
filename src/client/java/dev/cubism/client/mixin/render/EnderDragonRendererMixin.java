package dev.cubism.client.mixin.render;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.cubism.client.render.EndOrbitClock;
import dev.cubism.end.EndDragonOrientation;
import dev.cubism.end.EndPillarGrids;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.EndCrystalRenderer;
import net.minecraft.client.renderer.entity.EnderDragonRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import org.joml.Quaternionf;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(EnderDragonRenderer.class)
public abstract class EnderDragonRendererMixin {
	@WrapOperation(method = "render(Lnet/minecraft/world/entity/boss/enderdragon/EnderDragon;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
		at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;mulPose(Lorg/joml/Quaternionf;)V", ordinal = 1))
	private void cubism$rollModel(PoseStack pose, Quaternionf rotation, Operation<Void> original,
		@Local(argsOnly = true) EnderDragon dragon, @Local(argsOnly = true, ordinal = 1) float partialTick) {
		original.call(pose, rotation);
		var layout = EndDragonOrientation.planet(dragon);
		if (layout != null) {
			var attitude = EndDragonOrientation.attitude((float) dragon.getLatencyPos(7, partialTick)[0],
				(float) (dragon.getLatencyPos(5, partialTick)[1] - dragon.getLatencyPos(10, partialTick)[1]) * 10.0F);
			pose.mulPose(Axis.ZP.rotation(EndDragonOrientation.roll(layout, dragon.getPosition(partialTick), attitude)));
		}
	}

	@WrapOperation(method = "render(Lnet/minecraft/world/entity/boss/enderdragon/EnderDragon;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
		at = @At(value = "INVOKE", target =
			"Lnet/minecraft/client/renderer/entity/EnderDragonRenderer;renderCrystalBeams(FFFFILcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V"))
	private void cubism$beamToOrbitingCrystal(float x, float y, float z, float partialTick, int age, PoseStack pose,
		MultiBufferSource buffer, int light, Operation<Void> original, @Local(argsOnly = true) EnderDragon dragon) {
		var crystal = dragon.nearestCrystal;
		int slot = crystal == null ? -1 : EndOrbitClock.crystalSlot(crystal);
		if (slot < 0) {
			original.call(x, y, z, partialTick, age, pose, buffer, light);
			return;
		}
		var sample = EndOrbitClock.crystalPosition(crystal, partialTick);
		float bob = EndCrystalRenderer.getY(crystal, partialTick);
		// The 1.21.1 beam starts two blocks above its origin. The mirrored model's center is at -bob.
		if (EndPillarGrids.pillar(slot).direction() < 0) bob = -2.0F - bob;
		original.call((float) (sample.x - Mth.lerp(partialTick, dragon.xOld, dragon.getX())),
			(float) (sample.y - Mth.lerp(partialTick, dragon.yOld, dragon.getY())) + bob,
			(float) (sample.z - Mth.lerp(partialTick, dragon.zOld, dragon.getZ())),
			partialTick, age, pose, buffer, light);
	}
}
