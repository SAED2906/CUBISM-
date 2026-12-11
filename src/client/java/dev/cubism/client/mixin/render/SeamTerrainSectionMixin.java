package dev.cubism.client.mixin.render;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.mojang.blaze3d.vertex.VertexSorting;
import dev.cubism.client.render.SeamTerrainRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.world.level.block.entity.BlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(SectionRenderDispatcher.RenderSection.class)
public abstract class SeamTerrainSectionMixin {
	@Inject(method = "createVertexSorting", at = @At("HEAD"), cancellable = true)
	private void cubism$sortFromFaceCamera(CallbackInfoReturnable<VertexSorting> cir) {
		if ((Object) this instanceof SeamTerrainRenderer.Section seam) {
			cir.setReturnValue(seam.seamSorting());
		}
	}

	@Inject(method = "updateGlobalBlockEntities", at = @At("TAIL"))
	private void cubism$keepGlobalEntitiesWithSection(java.util.Collection<BlockEntity> entities,
		org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
		if ((Object) this instanceof SeamTerrainRenderer.Section seam) {
			seam.setGlobalBlockEntities(entities);
		}
	}

	@WrapOperation(method = "updateGlobalBlockEntities", at = @At(value = "INVOKE", target =
		"Lnet/minecraft/client/renderer/LevelRenderer;updateGlobalBlockEntities(Ljava/util/Collection;Ljava/util/Collection;)V"))
	private void cubism$keepDetachedEntitiesOutOfVanilla(LevelRenderer renderer, java.util.Collection<BlockEntity> removed,
		java.util.Collection<BlockEntity> added, Operation<Void> original) {
		if (!((Object) this instanceof SeamTerrainRenderer.Section)) {
			original.call(renderer, removed, added);
		}
	}
	@WrapOperation(method = "setCompiled", at = @At(value = "INVOKE", target =
		"Lnet/minecraft/client/renderer/LevelRenderer;addRecentlyCompiledSection(Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$RenderSection;)V"))
	private void cubism$skipVanillaOcclusionGraph(LevelRenderer renderer, SectionRenderDispatcher.RenderSection section,
		Operation<Void> original) {
		if (!(section instanceof SeamTerrainRenderer.Section)) {
			original.call(renderer, section);
		}
	}

}
