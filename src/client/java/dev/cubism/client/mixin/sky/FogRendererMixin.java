package dev.cubism.client.mixin.sky;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.cubism.client.render.CubeSky;
import dev.cubism.cube.SeamLayout;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.material.FogType;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(FogRenderer.class)
public abstract class FogRendererMixin {
	@WrapOperation(method = "setupColor", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/multiplayer/ClientLevel;getMinBuildHeight()I"))
	private static int cubism$noVoidDarkness(ClientLevel level, Operation<Integer> original) {
		return SeamLayout.of(level) == null ? original.call(level) : Integer.MIN_VALUE / 2;
	}

	@WrapOperation(method = "setupColor", at = @At(value = "INVOKE", target = "Lorg/joml/Vector3f;dot(Lorg/joml/Vector3fc;)F"))
	private static float cubism$horizonTowardSun(Vector3f look, Vector3fc vanillaSun, Operation<Float> original) {
		var frame = CubeSky.celestial();
		if (!CubeSky.active() || frame == null) return original.call(look, vanillaSun);
		float x = frame.m10(), z = frame.m12();
		float length = (float) Math.hypot(x, z);
		return length < 1.0e-5F ? 0.0F : (look.x * x + look.z * z) / length;
	}

	@Inject(method = "setupFog", at = @At("RETURN"))
	private static void cubism$noAirFogInOrbit(Camera camera, FogRenderer.FogMode mode, float distance,
		boolean foggy, float partialTick, CallbackInfo ci) {
		if (mode != FogRenderer.FogMode.FOG_TERRAIN || !CubeSky.active() || camera.getFluidInCamera() != FogType.NONE
			|| camera.getEntity() instanceof LivingEntity entity && (entity.hasEffect(MobEffects.BLINDNESS) || entity.hasEffect(MobEffects.DARKNESS))) {
			return;
		}
		CubeSky.clearTerrainFog();
	}
}
