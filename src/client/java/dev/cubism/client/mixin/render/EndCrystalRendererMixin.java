package dev.cubism.client.mixin.render;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.cubism.client.render.EndOrbitClock;
import dev.cubism.end.EndPillarGrids;
import net.minecraft.client.renderer.entity.EndCrystalRenderer;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(EndCrystalRenderer.class)
public abstract class EndCrystalRendererMixin {
	@WrapOperation(method = "render(Lnet/minecraft/world/entity/boss/enderdragon/EndCrystal;FFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V",
		at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;pushPose()V", ordinal = 0))
	private void cubism$flipSouthernCrystal(PoseStack pose, Operation<Void> original, @Local(argsOnly = true) EndCrystal crystal) {
		original.call(pose);
		int slot = EndOrbitClock.crystalSlot(crystal);
		if (slot >= 0 && EndPillarGrids.pillar(slot).direction() < 0) {
			pose.translate(0, 2, 0);
			pose.mulPose(Axis.XP.rotationDegrees(180.0F));
		}
	}
}
