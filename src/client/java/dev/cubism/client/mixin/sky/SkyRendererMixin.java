package dev.cubism.client.mixin.sky;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexBuffer;
import dev.cubism.client.CubeFlight;
import dev.cubism.client.render.CubeSky;
import dev.cubism.client.render.CubeClouds;
import dev.cubism.client.render.EndOrbitClock;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.cubism.cube.SeamLayout;
import dev.cubism.time.CubeTime;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.DimensionSpecialEffects;
import net.minecraft.client.renderer.FogRenderer;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.material.FogType;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(LevelRenderer.class)
public abstract class SkyRendererMixin {
	@Shadow private ClientLevel level;
	@Shadow private VertexBuffer starBuffer;
	@Shadow private boolean doesMobEffectBlockSky(Camera camera) { throw new AssertionError(); }

	@Inject(method = "renderClouds", at = @At("HEAD"), cancellable = true)
	private void cubism$foldClouds(PoseStack pose, Matrix4f modelView, Matrix4f projection, float partialTick,
		double x, double y, double z, CallbackInfo ci) {
		SeamLayout layout = SeamLayout.at(this.level, Mth.floor(x), Mth.floor(z));
		if (layout != null) {
			CubeClouds.render(this.level, layout, new Vec3(x, y, z), modelView, projection, partialTick);
			ci.cancel();
		}
	}

	@Inject(method = "close", at = @At("TAIL"))
	private void cubism$releaseClouds(CallbackInfo ci) {
		CubeClouds.close();
	}

	@Inject(method = "renderLevel", at = @At("HEAD"))
	private void cubism$sampleSky(DeltaTracker time, boolean outline, Camera camera, GameRenderer renderer,
		LightTexture light, Matrix4f modelView, Matrix4f projection, CallbackInfo ci) {
		EndOrbitClock.capture(this.level);
		float partialTick = time.getGameTimeDeltaPartialTick(false);
		Vec3 eye = camera.getPosition();
		SeamLayout layout = SeamLayout.at(this.level, Mth.floor(eye.x), Mth.floor(eye.z));
		double orbitTicks = this.level.getGameTime() + (double) partialTick;
		CubeSky.setCelestial(layout == null ? null : CubeTime.celestial(layout, layout.regionOfX(Mth.floor(eye.x)), orbitTicks));
		if (CubeSky.shadersReady()) {
			var body = camera.getEntity();
			double dayTicks = this.level.getLevelData().getDayTime() + (double) partialTick;
			CubeSky.extract(this.level, eye, body == null ? eye : CubeFlight.timeFocus(body, partialTick), dayTicks, orbitTicks);
		}
	}

	@Inject(method = "renderSky", at = @At(value = "INVOKE", target = "Ljava/lang/Runnable;run()V", shift = At.Shift.AFTER), cancellable = true)
	private void cubism$drawSky(Matrix4f modelView, Matrix4f projection, float partialTick, Camera camera,
		boolean foggy, Runnable setupFog, CallbackInfo ci) {
		Vec3 eye = camera.getPosition();
		SeamLayout layout = SeamLayout.at(this.level, Mth.floor(eye.x), Mth.floor(eye.z));
		if (layout == null || this.level.effects().skyType() != DimensionSpecialEffects.SkyType.NORMAL || !CubeSky.shadersReady()) {
			return;
		}
		var celestial = CubeTime.celestial(layout, layout.regionOfX(Mth.floor(eye.x)), CubeSky.orbitTicks());
		FogType fog = camera.getFluidInCamera();
		if (celestial == null || !CubeSky.active() || !CubeSky.customSky() || foggy || fog == FogType.LAVA
			|| fog == FogType.POWDER_SNOW || this.doesMobEffectBlockSky(camera)) {
			return;
		}
		CubeSky.setMatrices(modelView, projection);
		CubeSky.prepareRender();
		FogRenderer.levelFogColor();
		RenderSystem.depthMask(false);
		RenderSystem.disableCull();
		RenderSystem.enableBlend();
		CubeSky.premultipliedBlend();
		try {
			CubeSky.renderSpace();
			float stars = CubeSky.starMax() * (1.0F - this.level.getRainLevel(partialTick));
			if (stars > 0.0F) {
				RenderSystem.setShaderColor(stars, stars, stars, stars);
				FogRenderer.setupNoFog();
				this.starBuffer.bind();
				this.starBuffer.drawWithShader(new Matrix4f(modelView).rotate(new Quaternionf().setFromNormalized(celestial)),
					projection, GameRenderer.getPositionShader());
				VertexBuffer.unbind();
				setupFog.run();
				RenderSystem.setShaderColor(1, 1, 1, 1);
			}
			CubeSky.renderAir();
			CubeSky.renderCelestialBodies(1.0F - this.level.getRainLevel(partialTick));
		} finally {
			RenderSystem.setShaderColor(1, 1, 1, 1);
			RenderSystem.depthMask(true);
			RenderSystem.enableCull();
			RenderSystem.disableBlend();
			RenderSystem.defaultBlendFunc();
		}
		ci.cancel();
	}
}
