package dev.cubism.client.mixin.render;
import dev.cubism.client.render.EndDragonRoll;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import dev.cubism.client.render.EndOrbitClock;
import dev.cubism.end.EndDragonOrientation;
import dev.cubism.end.EndPillarGrids;
import dev.cubism.end.OrbitalCrystal;
import dev.cubism.end.OrbitalPillars;
import net.minecraft.client.renderer.entity.EndCrystalRenderer;
import net.minecraft.client.renderer.entity.EnderDragonRenderer;
import net.minecraft.client.renderer.entity.state.EnderDragonRenderState;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(EnderDragonRenderer.class)
public abstract class EnderDragonRendererMixin {
	@Inject(method = "extractRenderState(Lnet/minecraft/world/entity/boss/enderdragon/EnderDragon;Lnet/minecraft/client/renderer/entity/state/EnderDragonRenderState;F)V", at = @At("TAIL"))
	private void cubism$extractPlanetOrientation(EnderDragon dragon, EnderDragonRenderState state, float partialTick, CallbackInfo ci) {
		var layout = EndDragonOrientation.planet(dragon);
		float roll = 0;
		if (layout != null) {
			var attitude = EndDragonOrientation.attitude(state.getHistoricalPos(7).yRot(),
				(float) (state.getHistoricalPos(5).y() - state.getHistoricalPos(10).y()) * 10);
			Vec3 position = new Vec3(state.x, state.y, state.z);
			roll = EndDragonOrientation.roll(layout, position, attitude);

			if (dragon.nearestCrystal != null) {
				int slot = ((OrbitalCrystal) dragon.nearestCrystal).cubism$orbitalSlot();
				if (slot >= 0 && slot < EndPillarGrids.COUNT) {
					float bob = EndCrystalRenderer.getY(dragon.nearestCrystal.time + partialTick);
					if (EndPillarGrids.pillar(slot).direction() < 0) {
						bob = 2 - bob;
					}
					state.beamOffset = OrbitalPillars.position(layout, slot, EndOrbitClock.frame()).add(0, bob, 0).subtract(position);
				}
			}
		}
		((EndDragonRoll) state).cubism$setRoll(roll);
	}

	@WrapOperation(method = "submit(Lnet/minecraft/client/renderer/entity/state/EnderDragonRenderState;Lcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/SubmitNodeCollector;Lnet/minecraft/client/renderer/state/level/CameraRenderState;)V",
		at = @At(value = "INVOKE", target = "Lcom/mojang/blaze3d/vertex/PoseStack;rotateDegrees(Lcom/mojang/math/Axis;F)V", ordinal = 1))
	private void cubism$rollModel(PoseStack pose, Axis axis, float degrees, Operation<Void> original,
		@Local(argsOnly = true) EnderDragonRenderState state) {
		original.call(pose, axis, degrees);
		pose.rotate(Axis.ZP.rotation(((EndDragonRoll) state).cubism$getRoll()));
	}
}
