package dev.cubism.client.mixin.render;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.cubism.cube.SeamLayout;
import dev.cubism.client.render.EndOrbitClock;
import dev.cubism.end.EndPillarGrids;
import dev.cubism.end.EndPlanet;
import dev.cubism.end.OrbitalCrystal;
import dev.cubism.end.OrbitalPillars;
import net.minecraft.client.renderer.entity.EndCrystalRenderer;
import net.minecraft.client.renderer.entity.state.EndCrystalRenderState;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EndCrystalRenderer.class)
public abstract class EndCrystalRendererMixin {
	@Inject(method = "extractRenderState(Lnet/minecraft/world/entity/boss/enderdragon/EndCrystal;Lnet/minecraft/client/renderer/entity/state/EndCrystalRenderState;F)V", at = @At("TAIL"))
	private void cubism$keepOnCap(EndCrystal crystal, EndCrystalRenderState state, float partialTick, CallbackInfo ci) {
		int slot = ((OrbitalCrystal) crystal).cubism$orbitalSlot();
		SeamLayout layout = SeamLayout.of(crystal);
		boolean orbital = slot >= 0 && slot < EndPillarGrids.COUNT && layout != null && layout.gridId().equals(EndPlanet.ID);
		((OrbitalCrystal) state).cubism$orbitalSlot(orbital ? slot : -1);
		if (orbital) {
			Vec3 position = OrbitalPillars.position(layout, slot, EndOrbitClock.frame());
			if (state.beamOffset != null) {
				state.beamOffset = state.beamOffset.add(crystal.getPosition(partialTick).subtract(position));
			}
			state.x = position.x;
			state.y = position.y;
			state.z = position.z;
		}
	}

	@WrapOperation(method = "submit(Lnet/minecraft/client/renderer/entity/state/EndCrystalRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V",
		at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;pushPose()V"))
	private void cubism$flipSouthernCrystal(PoseStack pose, Operation<Void> original, @Local(argsOnly = true) EndCrystalRenderState state) {
		original.call(pose);
		int slot = ((OrbitalCrystal) state).cubism$orbitalSlot();
		if (slot >= 0 && EndPillarGrids.pillar(slot).direction() < 0) {
			pose.translate(0, 2, 0);
			pose.rotateDegrees(Axis.XP, 180);
		}
	}
}
