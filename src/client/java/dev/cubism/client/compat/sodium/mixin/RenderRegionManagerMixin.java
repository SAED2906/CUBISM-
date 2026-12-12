package dev.cubism.client.compat.sodium.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cubism.client.compat.sodium.SeamFaces;
import net.caffeinemc.mods.sodium.client.gpu.arena.staging.StagingBuffer;
import net.caffeinemc.mods.sodium.client.render.chunk.region.RenderRegionManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(value = RenderRegionManager.class, remap = false)
public abstract class RenderRegionManagerMixin {
	@Unique private boolean cubism$sharedStaging;

	@WrapOperation(method = "<init>", at = @At(value = "INVOKE",
		target = "Lnet/caffeinemc/mods/sodium/client/render/chunk/region/RenderRegionManager;createStagingBuffer()Lnet/caffeinemc/mods/sodium/client/gpu/arena/staging/StagingBuffer;"))
	private StagingBuffer cubism$shareStaging(Operation<StagingBuffer> original) {
		this.cubism$sharedStaging = SeamFaces.creatingManager();
		return this.cubism$sharedStaging ? SeamFaces.stagingBuffer(original::call) : original.call();
	}

	@WrapOperation(method = "delete", at = @At(value = "INVOKE",
		target = "Lnet/caffeinemc/mods/sodium/client/gpu/arena/staging/StagingBuffer;delete()V"))
	private void cubism$deletePrivateStaging(StagingBuffer staging, Operation<Void> original) {
		if (!this.cubism$sharedStaging) {
			original.call(staging);
		}
	}
}
