package dev.cubism.client.mixin.sky;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.platform.NativeImage;
import dev.cubism.client.FaceLightmapAccess;
import dev.cubism.client.SeamClient;
import dev.cubism.client.render.CubeSky;
import dev.cubism.cube.SeamLayout;
import dev.cubism.time.CubeTime;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.util.Mth;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LightTexture.class)
public abstract class LightmapMixin implements FaceLightmapAccess {
	@Shadow @Final private Minecraft minecraft;
	@Shadow private boolean updateLightTexture;

	@Unique private final DynamicTexture[] cubism$faces = new DynamicTexture[SeamLayout.FACES.length];
	@Unique private @Nullable DynamicTexture cubism$target;
	@Unique private @Nullable SeamLayout cubism$layout;
	@Unique private float cubism$cameraSky;
	@Unique private float cubism$orbit;

	@WrapMethod(method = "updateLightTexture")
	private void cubism$updateLightmaps(float partialTick, Operation<Void> vanilla) {
		if (!this.updateLightTexture) {
			vanilla.call(partialTick);
			return;
		}
		this.cubism$layout = null;
		ClientLevel level = this.minecraft.level;
		if (level == null || this.minecraft.player == null || SeamClient.layout == null) {
			vanilla.call(partialTick);
			return;
		}
		var camera = this.minecraft.gameRenderer.getMainCamera();
		var eye = camera.isInitialized() ? camera.getPosition() : this.minecraft.player.getEyePosition(partialTick);
		var layout = SeamLayout.at(level, Mth.floor(eye.x), Mth.floor(eye.z));
		if (layout == null) {
			vanilla.call(partialTick);
			return;
		}
		CubeTime.at(level, eye.x, eye.y, eye.z, () -> {
			this.cubism$cameraSky = level.getSkyDarken(1.0F);
			vanilla.call(partialTick);
		});

		this.cubism$orbit = CubeSky.orbit();
		if (this.cubism$orbit <= 0.0F || !layout.hasSpace()) return;
		try {
			for (int face = 0; face < this.cubism$faces.length; face++) {
				DynamicTexture texture = this.cubism$faces[face];
				if (texture == null) {
					texture = new DynamicTexture(16, 16, false);
					this.cubism$faces[face] = texture;
				}
				this.cubism$target = texture;
				this.updateLightTexture = true;
				CubeTime.at(level, layout.offsetX(face) + 0.5, layout.surfaceY, 0.5, () -> vanilla.call(partialTick));
			}
			this.cubism$layout = layout;
		} finally {
			this.cubism$target = null;
			this.updateLightTexture = false;
		}
	}

	@WrapOperation(method = "updateLightTexture", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/multiplayer/ClientLevel;getSkyDarken(F)F"))
	private float cubism$blendFaceSky(ClientLevel level, float partialTick, Operation<Float> vanilla) {
		float sky = vanilla.call(level, partialTick);
		return this.cubism$target == null ? sky : Mth.lerp(this.cubism$orbit, this.cubism$cameraSky, sky);
	}

	@WrapOperation(method = "updateLightTexture", at = @At(value = "INVOKE",
		target = "Lcom/mojang/blaze3d/platform/NativeImage;setPixelRGBA(III)V"))
	private void cubism$writeFacePixels(NativeImage vanillaPixels, int x, int y, int color, Operation<Void> vanilla) {
		var target = this.cubism$target;
		vanilla.call(target == null ? vanillaPixels : target.getPixels(), x, y, color);
	}

	@WrapOperation(method = "updateLightTexture", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/renderer/texture/DynamicTexture;upload()V"))
	private void cubism$uploadFacePixels(DynamicTexture texture, Operation<Void> vanilla) {
		var target = this.cubism$target;
		vanilla.call(target == null ? texture : target);
		if (target != null) target.setFilter(true, false);
	}

	@Override
	public int cubism$terrainLightmap(SeamLayout layout, int face) {
		if (this.cubism$layout != layout || face < 0 || face >= this.cubism$faces.length) return -1;
		var texture = this.cubism$faces[face];
		return texture == null ? -1 : texture.getId();
	}

	@Inject(method = "close", at = @At("TAIL"))
	private void cubism$closeFaceTextures(CallbackInfo ci) {
		for (DynamicTexture texture : this.cubism$faces) {
			if (texture != null) texture.close();
		}
	}
}
