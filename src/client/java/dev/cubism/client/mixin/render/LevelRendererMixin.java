package dev.cubism.client.mixin.render;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import dev.cubism.client.SeamClient;
import dev.cubism.client.render.SeamTerrainRenderer;
import dev.cubism.client.render.EndOrbitClock;
import dev.cubism.client.render.SeamRenderFrustum;
import dev.cubism.cube.SeamLayout;
import dev.cubism.seam.SeamInteraction;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectListIterator;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderDispatcher;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.entity.EntityRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Slice;

@Mixin(LevelRenderer.class)
public abstract class LevelRendererMixin {
	@WrapOperation(method = "renderLevel", at = @At(value = "INVOKE", target =
		"Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;shouldRender(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/client/renderer/culling/Frustum;DDD)Z"))
	private boolean cubism$testEntityInShownFrame(EntityRenderDispatcher dispatcher, Entity entity, Frustum frustum,
		double x, double y, double z, Operation<Boolean> original) {
		SeamLayout layout = SeamClient.layout;
		if (layout == null) return original.call(dispatcher, entity, frustum, x, y, z);
		int face = SeamInteraction.regionFace(layout, entity.getX(), entity.getZ());
		int here = SeamInteraction.regionFace(layout, x, z);
		if (face < 0 || here < 0 || face == here) return original.call(dispatcher, entity, frustum, x, y, z);
		Vec3 camera = new Vec3(x, y, z);
		if (SeamClient.faceHidden(layout, camera, face) || SeamClient.motionToCamera(entity.getX(), entity.getZ()) == null) return false;
		Vec3 eye = SeamInteraction.move(layout.motion(here, face), camera);
		return original.call(dispatcher, entity, new SeamRenderFrustum(frustum, layout.motion(face, here)), eye.x, eye.y, eye.z);
	}

	@WrapOperation(method = "renderLevel", at = @At(value = "INVOKE", target =
		"Lnet/minecraft/client/renderer/LevelRenderer;isSectionCompiled(Lnet/minecraft/core/BlockPos;)Z"))
	private boolean cubism$allowDetachedEntity(LevelRenderer renderer, BlockPos pos, Operation<Boolean> original) {
		return original.call(renderer, pos) || SeamClient.motionToCamera(pos.getX() + 0.5, pos.getZ() + 0.5) != null;
	}

	@WrapOperation(method = "renderEntity", at = @At(value = "INVOKE", target =
		"Lnet/minecraft/client/renderer/entity/EntityRenderDispatcher;render(Lnet/minecraft/world/entity/Entity;DDDFFLcom/mojang/blaze3d/vertex/PoseStack;Lnet/minecraft/client/renderer/MultiBufferSource;I)V"))
	private void cubism$drawEntityInShownFrame(EntityRenderDispatcher dispatcher, Entity entity, double x, double y, double z,
		float yaw, float partialTick, PoseStack pose, MultiBufferSource buffer, int light, Operation<Void> original,
		@Local(argsOnly = true, ordinal = 0) double cameraX, @Local(argsOnly = true, ordinal = 1) double cameraY,
		@Local(argsOnly = true, ordinal = 2) double cameraZ) {
		Vec3 camera = new Vec3(cameraX, cameraY, cameraZ);
		Vec3 storage = camera.add(x, y, z);
		boolean orbital = entity instanceof EndCrystal crystal && EndOrbitClock.crystalSlot(crystal) >= 0;
		if (orbital) storage = EndOrbitClock.crystalPosition((EndCrystal) entity, partialTick);
		int[] motion = SeamClient.motionToCamera(orbital ? storage.x : entity.getX(), orbital ? storage.z : entity.getZ());
		if (motion == null) {
			Vec3 offset = orbital ? storage.subtract(camera) : new Vec3(x, y, z);
			original.call(dispatcher, entity, offset.x, offset.y, offset.z, yaw, partialTick, pose, buffer, light);
			return;
		}
		if (!orbital && storage.distanceToSqr(entity.position()) > 64.0 * 64.0) storage = entity.position();
		Vec3 offset = SeamInteraction.move(motion, storage).subtract(camera);
		Quaternionf rotation = SeamInteraction.motionRotation(motion);
		Quaternionf orientation = dispatcher.cameraOrientation();
		pose.pushPose();
		try {
			pose.translate(offset.x, offset.y, offset.z);
			pose.mulPose(rotation);
			Quaternionf inverse = new Quaternionf(rotation).conjugate();
			pose.last().normal().rotate(inverse);
			dispatcher.overrideCameraOrientation(inverse.mul(orientation));
			original.call(dispatcher, entity, 0.0, 0.0, 0.0, yaw, partialTick, pose, buffer, light);
		} finally {
			dispatcher.overrideCameraOrientation(orientation);
			pose.popPose();
		}
	}

	@WrapOperation(method = "renderLevel", at = @At(value = "INVOKE", target =
		"Lit/unimi/dsi/fastutil/objects/ObjectArrayList;iterator()Lit/unimi/dsi/fastutil/objects/ObjectListIterator;"))
	private ObjectListIterator<SectionRenderDispatcher.RenderSection> cubism$includeDetachedBlockEntitySections(
		ObjectArrayList<SectionRenderDispatcher.RenderSection> vanilla,
		Operation<ObjectListIterator<SectionRenderDispatcher.RenderSection>> original) {
		var detached = SeamTerrainRenderer.blockEntitySections();
		if (detached.isEmpty()) return original.call(vanilla);
		var sections = new ObjectArrayList<SectionRenderDispatcher.RenderSection>(vanilla);
		sections.addAll(detached);
		return sections.iterator();
	}

	@WrapOperation(method = "renderLevel", at = @At(value = "INVOKE", target =
		"Lnet/minecraft/client/renderer/chunk/SectionRenderDispatcher$CompiledSection;getRenderableBlockEntities()Ljava/util/List;"))
	private List<BlockEntity> cubism$includeDetachedGlobalBlockEntities(SectionRenderDispatcher.CompiledSection compiled,
		Operation<List<BlockEntity>> original, @Local SectionRenderDispatcher.RenderSection section) {
		var regular = original.call(compiled);
		if (!(section instanceof SeamTerrainRenderer.Section detached) || detached.globalBlockEntities().isEmpty()) return regular;
		var entities = new ArrayList<>(regular);
		entities.addAll(detached.globalBlockEntities());
		return entities;
	}

	@WrapOperation(method = "renderLevel", at = @At(value = "INVOKE", target =
		"Lnet/neoforged/neoforge/client/ClientHooks;isBlockEntityRendererVisible(Lnet/minecraft/client/renderer/blockentity/BlockEntityRenderDispatcher;Lnet/minecraft/world/level/block/entity/BlockEntity;Lnet/minecraft/client/renderer/culling/Frustum;)Z"))
	private boolean cubism$testBlockEntityInShownFrame(BlockEntityRenderDispatcher dispatcher, BlockEntity entity,
		Frustum frustum, Operation<Boolean> original) {
		BlockPos pos = entity.getBlockPos();
		int[] motion = SeamClient.motionToCamera(pos.getX() + 0.5, pos.getZ() + 0.5);
		return original.call(dispatcher, entity, motion == null ? frustum : new SeamRenderFrustum(frustum, motion));
	}

	@WrapOperation(method = "renderLevel", at = @At(value = "INVOKE",
		target = "Lcom/mojang/blaze3d/vertex/PoseStack;translate(DDD)V"), slice = @Slice(
		from = @At(value = "FIELD", target = "Lnet/neoforged/neoforge/client/event/RenderLevelStageEvent$Stage;AFTER_ENTITIES:Lnet/neoforged/neoforge/client/event/RenderLevelStageEvent$Stage;"),
		to = @At(value = "FIELD", target = "Lnet/neoforged/neoforge/client/event/RenderLevelStageEvent$Stage;AFTER_BLOCK_ENTITIES:Lnet/neoforged/neoforge/client/event/RenderLevelStageEvent$Stage;")))
	private void cubism$drawBlockEntityInShownFrame(PoseStack pose, double x, double y, double z, Operation<Void> original,
		@Local(argsOnly = true) Camera camera) {
		Vec3 eye = camera.getPosition();
		Vec3 storage = eye.add(x, y, z);
		int[] motion = SeamClient.motionToCamera(storage.x + 0.5, storage.z + 0.5);
		if (motion == null) {
			original.call(pose, x, y, z);
		} else {
			Vec3 offset = SeamInteraction.move(motion, storage).subtract(eye);
			pose.translate(offset.x, offset.y, offset.z);
			Quaternionf rotation = SeamInteraction.motionRotation(motion);
			pose.mulPose(rotation);
			pose.last().normal().rotate(rotation.conjugate());
		}
	}

}
