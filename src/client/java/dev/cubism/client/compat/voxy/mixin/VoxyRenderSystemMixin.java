package dev.cubism.client.compat.voxy.mixin;

import dev.cubism.client.compat.voxy.VoxyFaces;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import me.cortex.voxy.client.core.rendering.RenderDistanceTracker;
import me.cortex.voxy.client.core.rendering.hierachical.AsyncNodeManager;
import net.caffeinemc.mods.sodium.client.util.FogParameters;
import org.joml.Matrix4fc;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import me.cortex.voxy.client.core.VoxyRenderSystem;
import me.cortex.voxy.client.core.rendering.Viewport;
import me.cortex.voxy.client.core.rendering.bounding.IBoundStore;
import me.cortex.voxy.client.core.rendering.bounding.StreamedBoundStore;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Each face that Voxy draws masks out the sections that Sodium draws on that face, and the loaded area stays put. */
@Mixin(value = VoxyRenderSystem.class, remap = false)
public abstract class VoxyRenderSystemMixin {
	@ModifyArg(
		method = "renderOpaque",
		at = @At(
			value = "INVOKE",
			target = "Lme/cortex/voxy/client/core/rendering/bounding/BoundRenderer;render(Lme/cortex/voxy/client/core/rendering/Viewport;Lme/cortex/voxy/client/core/rendering/bounding/IBoundStore;)V"
		),
		index = 1
	)
	private IBoundStore cubism$faceStore(IBoundStore store) {
		return VoxyFaces.active() && store instanceof StreamedBoundStore ? VoxyFaces.store((VoxyRenderSystem) (Object) this) : store;
	}

	@Shadow @Final
	private AsyncNodeManager nodeManager;

	@WrapOperation(method = "renderOpaque",
		at = @At(value = "INVOKE", target = "Lme/cortex/voxy/client/core/rendering/RenderDistanceTracker;setCenterAndProcess(DD)Z"))
	private boolean cubism$trackBodyRoots(RenderDistanceTracker tracker, double x, double z, Operation<Boolean> original) {
		return !VoxyFaces.trackBodies(this.nodeManager) && original.call(tracker, VoxyFaces.centerX(x), VoxyFaces.centerZ(z));
	}

	@Inject(method = "setupViewport", at = @At("RETURN"))
	private void cubism$rememberView(Matrix4fc projection, Matrix4fc view, FogParameters fog, int width, int height,
		double x, double y, double z, CallbackInfoReturnable<Viewport<?>> cir) {
		VoxyFaces.rememberView(cir.getReturnValue(), projection, view, fog, width, height);
	}

	@Inject(method = "renderOpaque", at = @At("HEAD"), cancellable = true)
	private void cubism$deferFace(Viewport<?> viewport, int depth, int color, CallbackInfo ci) {
		if (VoxyFaces.defer((VoxyRenderSystem) (Object) this, viewport, depth, color)) {
			ci.cancel();
		}
	}

	@Inject(method = "shutdown", at = @At("TAIL"))
	private void cubism$freeStores(CallbackInfo ci) {
		VoxyFaces.free();
	}
}
