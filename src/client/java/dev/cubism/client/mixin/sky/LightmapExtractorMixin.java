package dev.cubism.client.mixin.sky;

import dev.cubism.client.render.FaceLightmaps;
import net.minecraft.client.Minecraft;
import dev.cubism.cube.SeamLayout;
import dev.cubism.cube.CelestialWorlds;
import net.minecraft.util.Mth;
import org.joml.Vector3f;
import net.minecraft.client.renderer.LightmapRenderStateExtractor;
import net.minecraft.client.renderer.state.LightmapRenderState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** After the lightmap state of the camera, reads the lightmap state of each face of the cube from the probe of that face. */
@Mixin(LightmapRenderStateExtractor.class)
public abstract class LightmapExtractorMixin {
	@Shadow private boolean needsUpdate;
	@Shadow @Final private Minecraft minecraft;

	@Shadow
	public abstract void extract(LightmapRenderState state, float partialTicks);

	@Inject(method = "extract", at = @At("RETURN"))
	private void cubism$faces(LightmapRenderState state, float partialTicks, CallbackInfo ci) {
		if (!state.needsUpdate || FaceLightmaps.extracting() || this.minecraft.level == null) {
			return;
		}
		var camera = this.minecraft.gameRenderer.mainCamera().position();
		SeamLayout layout = SeamLayout.at(this.minecraft.level, Mth.floor(camera.x), Mth.floor(camera.z));
		if (CelestialWorlds.SUN != null && layout != null && layout.hasSpace()) {
			int region = layout.regionAt(Mth.floor(camera.x), Mth.floor(camera.z));
			if (region == SeamLayout.SPACE) {
				double ticks = this.minecraft.level.getGameTime() + partialTicks;
				float exposure = CelestialWorlds.SUN.exposure(layout.pose(ticks).toSpace(layout.cubeOffset(region, camera.x, camera.y, camera.z)));
				if (exposure > 0.0F) {
					state.ambientColor = new Vector3f(state.ambientColor).add(exposure, 0.68F * exposure, 0.33F * exposure);
				}
			}
		}
		FaceLightmaps.extract(this.minecraft.level, state, (face, probe) -> {
			this.needsUpdate = true;
			this.extract(face, partialTicks);
		});
	}
}
