package dev.cubism.client.mixin.render;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cubism.client.SeamClient;
import dev.cubism.seam.SeamInteraction;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

@Mixin(BlockEntityRenderDispatcher.class)
public abstract class SeamObjectDispatcherMixin {
	@WrapOperation(method = "render", at = @At(value = "INVOKE", target =
		"Lnet/minecraft/client/renderer/blockentity/BlockEntityRenderer;shouldRender(Lnet/minecraft/world/level/block/entity/BlockEntity;Lnet/minecraft/world/phys/Vec3;)Z"))
	private boolean cubism$measureDistanceInBlockFace(BlockEntityRenderer<?> renderer, BlockEntity entity,
		Vec3 camera, Operation<Boolean> original) {
		var layout = SeamClient.layout;
		if (layout == null) return original.call(renderer, entity, camera);
		var pos = entity.getBlockPos();
		return original.call(renderer, entity, SeamInteraction.intoRegionOf(layout, camera, pos.getX() + 0.5, pos.getZ() + 0.5));
	}
}
