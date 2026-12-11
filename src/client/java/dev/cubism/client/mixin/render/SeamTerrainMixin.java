package dev.cubism.client.mixin.render;

import dev.cubism.client.render.EndCloak;
import dev.cubism.client.render.SeamTerrainRenderer;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
public abstract class SeamTerrainMixin {
	@Shadow private ClientLevel level;

	@Inject(method = "renderLevel", at = @At(value = "INVOKE", target =
		"Lnet/minecraft/client/renderer/LevelRenderer;renderSectionLayer(Lnet/minecraft/client/renderer/RenderType;DDDLorg/joml/Matrix4f;Lorg/joml/Matrix4f;)V", ordinal = 0))
	private void cubism$prepareTerrain(DeltaTracker time, boolean outline, Camera camera, GameRenderer gameRenderer,
		LightTexture lightTexture, Matrix4f modelView, Matrix4f projection, CallbackInfo ci) {
		SeamTerrainRenderer.prepare((LevelRenderer) (Object) this, this.level, camera.getPosition());
	}

	@Inject(method = "renderSectionLayer", at = @At("HEAD"), cancellable = true)
	private void cubism$hideEndTerrain(RenderType layer, double x, double y, double z,
		Matrix4f modelView, Matrix4f projection, CallbackInfo ci) {
		if (EndCloak.useSkyMesh(new Vec3(x, y, z))) {
			ci.cancel();
		}
	}

	@Inject(method = "renderSectionLayer", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/ShaderInstance;clear()V"))
	private void cubism$drawTerrain(RenderType layer, double x, double y, double z,
		Matrix4f modelView, Matrix4f projection, CallbackInfo ci) {
		SeamTerrainRenderer.draw(layer, new Vec3(x, y, z), modelView);
	}

	@Inject(method = "setSectionDirty(IIIZ)V", at = @At("TAIL"))
	private void cubism$dirtyTerrain(int x, int y, int z, boolean playerChanged, CallbackInfo ci) {
		SeamTerrainRenderer.dirty(x, y, z, playerChanged);
		SeamTerrainRenderer.markAcrossSeamDirty((LevelRenderer) (Object) this, x, y, z);
	}

	@Inject(method = "allChanged", at = @At("HEAD"))
	private void cubism$reloadTerrain(CallbackInfo ci) {
		SeamTerrainRenderer.reset();
	}

	@Inject(method = "setLevel", at = @At("HEAD"))
	private void cubism$unloadTerrain(ClientLevel next, CallbackInfo ci) {
		if (this.level != next) {
			SeamTerrainRenderer.clear();
		}
	}
}
