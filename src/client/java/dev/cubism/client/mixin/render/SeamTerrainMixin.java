package dev.cubism.client.mixin.render;

import com.llamalad7.mixinextras.expression.Expression;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.cubism.client.SeamClient;
import dev.cubism.client.FaceLightmapAccess;
import dev.cubism.client.render.EndCloak;
import dev.cubism.client.render.SeamTerrainRenderer;
import dev.cubism.seam.SeamInteraction;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.GameRenderer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Matrix4f;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Slice;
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

	@WrapOperation(method = "renderSectionLayer", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/renderer/ShaderInstance;apply()V"))
	private void cubism$lightCameraFace(ShaderInstance shader, Operation<Void> original,
		@Local(argsOnly = true, ordinal = 0) double x, @Local(argsOnly = true, ordinal = 2) double z) {
		var layout = SeamClient.layout;
		if (layout != null) {
			int face = SeamInteraction.regionFace(layout, x, z);
			var access = (FaceLightmapAccess) Minecraft.getInstance().gameRenderer.lightTexture();
			int id = access.cubism$terrainLightmap(layout, face);
			if (id >= 0) shader.setSampler("Sampler2", id);
		}
		original.call(shader);
	}

	@Inject(method = "renderSectionLayer", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/ShaderInstance;clear()V"))
	private void cubism$drawTerrain(RenderType layer, double x, double y, double z,
		Matrix4f modelView, Matrix4f projection, CallbackInfo ci) {
		SeamTerrainRenderer.draw(layer, new Vec3(x, y, z), modelView);
	}

	@ModifyExpressionValue(method = "renderLevel", at = @At(value = "INVOKE", target =
		"Lnet/minecraft/world/phys/BlockHitResult;getBlockPos()Lnet/minecraft/core/BlockPos;"))
	private BlockPos cubism$outlineOwner(BlockPos hit) {
		var layout = SeamClient.layout;
		if (layout == null) {
			return hit;
		}
		int[] owner = new int[3];
		return layout.spaceOwnerStorage(hit.getX(), hit.getY(), hit.getZ(), owner)
			? new BlockPos(owner[0], owner[1], owner[2]) : SeamInteraction.owner(layout, hit);
	}

	@WrapOperation(method = "renderHitOutline", at = @At(value = "INVOKE", target =
		"Lnet/minecraft/client/renderer/LevelRenderer;renderShape(Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;Lnet/minecraft/world/phys/shapes/VoxelShape;DDDFFFF)V"))
	private void cubism$foldOutline(PoseStack pose, VertexConsumer lines, VoxelShape shape, double x, double y,
		double z, float red, float green, float blue, float alpha, Operation<Void> original,
		@Local(argsOnly = true) BlockPos pos) {
		Vec3 camera = new Vec3(pos.getX() - x, pos.getY() - y, pos.getZ() - z);
		int[] motion = cubism$blockMotion(pos, camera);
		if (motion == null) {
			original.call(pose, lines, shape, x, y, z, red, green, blue, alpha);
			return;
		}
		pose.pushPose();
		try {
			cubism$applyBlockMotion(pose, motion, pos, camera);
			original.call(pose, lines, shape, 0.0, 0.0, 0.0, red, green, blue, alpha);
		} finally {
			pose.popPose();
		}
	}

	@Expression("? * ? + ? * ? + ? * ?")
	@ModifyExpressionValue(method = "renderLevel", at = @At("MIXINEXTRAS:EXPRESSION"), slice = @Slice(
		from = @At(value = "INVOKE", target = "Lnet/minecraft/core/BlockPos;of(J)Lnet/minecraft/core/BlockPos;"),
		to = @At(value = "INVOKE", target = "Lit/unimi/dsi/fastutil/longs/Long2ObjectMap$Entry;getValue()Ljava/lang/Object;")))
	private double cubism$crackDistance(double distance, @Local BlockPos pos, @Local(argsOnly = true) Camera camera) {
		Vec3 eye = camera.getPosition();
		int[] motion = cubism$blockMotion(pos, eye);
		return motion == null ? distance : SeamInteraction.move(motion, Vec3.atLowerCornerOf(pos)).distanceToSqr(eye);
	}

	@WrapOperation(method = "renderLevel", at = @At(value = "INVOKE", target =
		"Lcom/mojang/blaze3d/vertex/PoseStack;translate(DDD)V", ordinal = 0), slice = @Slice(
		from = @At(value = "INVOKE", target = "Lnet/minecraft/core/BlockPos;of(J)Lnet/minecraft/core/BlockPos;")))
	private void cubism$foldCrack(PoseStack pose, double x, double y, double z, Operation<Void> original,
		@Local BlockPos pos, @Local(argsOnly = true) Camera camera) {
		Vec3 eye = camera.getPosition();
		int[] motion = cubism$blockMotion(pos, eye);
		if (motion == null) {
			original.call(pose, x, y, z);
		} else {
			cubism$applyBlockMotion(pose, motion, pos, eye);
		}
	}

	@Unique
	private static int @Nullable [] cubism$blockMotion(BlockPos pos, Vec3 camera) {
		var layout = SeamClient.layout;
		if (layout == null) {
			return null;
		}
		int cameraFace = SeamInteraction.regionFace(layout, camera.x, camera.z);
		int blockFace = SeamInteraction.regionFace(layout, pos.getX(), pos.getZ());
		return cameraFace >= 0 && blockFace >= 0 && cameraFace != blockFace ? layout.motion(blockFace, cameraFace) : null;
	}

	@Unique
	private static void cubism$applyBlockMotion(PoseStack pose, int[] motion, BlockPos pos, Vec3 camera) {
		Vec3 offset = SeamInteraction.move(motion, Vec3.atLowerCornerOf(pos)).subtract(camera);
		pose.translate(offset.x, offset.y, offset.z);
		pose.mulPose(SeamInteraction.motionRotation(motion));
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
