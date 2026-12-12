package dev.cubism.client.mixin.render;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.cubism.client.debug.LoadTraceClient;
import dev.cubism.client.CubeFlight;
import dev.cubism.client.SeamClient;
import dev.cubism.client.render.CubeSky;
import dev.cubism.client.render.SeamRenderer;
import dev.cubism.client.render.EndOrbitClock;
import dev.cubism.cube.SeamLayout;
import dev.cubism.seam.SeamInteraction;
import net.minecraft.client.Camera;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.SectionUpdateTracker;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.client.renderer.extract.LevelExtractor;
import net.minecraft.client.renderer.state.level.LevelRenderState;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelExtractor.class)
public abstract class LevelExtractorMixin {
	@Shadow @Final private LevelRenderer levelRenderer;
	@Shadow private ClientLevel level;

	@ModifyExpressionValue(method = "extract", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/SectionUpdateTracker$SectionDirtyState;isDirty()Z"))
	private boolean cubism$keepSeamMesh(boolean dirty, @Local SectionRenderDispatcher.RenderSection section, @Local SectionUpdateTracker.SectionDirtyState dirtyState) {
		if (dirty && SeamRenderer.keepsSeamMesh(section)) {
			dirtyState.setNotDirty();
			return false;
		}
		return dirty;
	}

	/**
	 * True while a block change marks sections dirty. Seam sections rebuild those first, because a light update can
	 * wait but a changed block shows at once. A piston block that moves onto the next face is a block entity there,
	 * and it showed only after the rebuild, when its move was over.
	 */
	@Unique private boolean cubism$blockChanging;

	@Inject(method = {"blockChanged", "setBlocksDirty"}, at = @At("HEAD"))
	private void cubism$startBlockChange(CallbackInfo ci) {
		this.cubism$blockChanging = true;
	}

	@Inject(method = {"blockChanged", "setBlocksDirty"}, at = @At("RETURN"))
	private void cubism$endBlockChange(CallbackInfo ci) {
		this.cubism$blockChanging = false;
	}

	// Sodium replaces the dirty methods themselves. Pass the priority through their shared caller.
	@ModifyArg(method = "blockChanged", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/renderer/extract/LevelExtractor;setBlockDirty(Lnet/minecraft/core/BlockPos;Z)V"), index = 1)
	private boolean cubism$prioritisePredictedPlacement(boolean playerChanged) {
		return playerChanged || SeamClient.layout != null && SeamInteraction.predicting();
	}

	/** Block and light changes in seam sections reach this method too, but vanilla only knows its own view area. */
	@Inject(method = "setSectionDirty(IIIZ)V", at = @At("HEAD"))
	private void cubism$markSeamDirty(int sectionX, int sectionY, int sectionZ, boolean playerChanged, CallbackInfo ci) {
		boolean urgent = playerChanged || this.cubism$blockChanging;
		LoadTraceClient.count("dirty.sections");
		boolean playerEdit = playerChanged || SeamInteraction.predicting();
		SeamRenderer.markDirty(sectionX, sectionY, sectionZ, urgent, playerEdit);
		SeamRenderer.markAcrossSeamDirty(sectionX, sectionY, sectionZ, playerEdit);
	}

	@ModifyExpressionValue(method = "extractBlockOutline", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/phys/BlockHitResult;getBlockPos()Lnet/minecraft/core/BlockPos;"))
	private BlockPos cubism$outlineOwner(BlockPos hit) {
		var layout = SeamClient.layout;
		if (layout == null) {
			return hit;
		}
		int[] owner = new int[3];
		return layout.spaceOwnerStorage(hit.getX(), hit.getY(), hit.getZ(), owner)
			? new BlockPos(owner[0], owner[1], owner[2]) : SeamInteraction.owner(layout, hit);
	}

	/**
	 * The frame of the cube that shader effects read, set before the sky. Vanilla makes no sky renderer in a level
	 * without a sky, such as a Nether that the game started in, so the sky extract cannot set it there.
	 */
	@Inject(method = "extract", at = @At("HEAD"))
	private void cubism$setCubeFrame(DeltaTracker deltaTracker, Camera camera, float worldPartialTicks, CallbackInfo ci) {
		if (this.level == null) {
			return;
		}
		SeamLayout layout = SeamLayout.at(this.level, Mth.floor(camera.position().x), Mth.floor(camera.position().z));
		Entity body = camera.entity();
		Vec3 focus = body == null ? camera.position() : CubeFlight.timeFocus(body, worldPartialTicks);
		CubeSky.setSurfaceUp(layout, focus);
		if (layout != null) {
			Vector3f viewUp = new Vector3f(0.0F, 1.0F, 0.0F);
			if (body != null) {
				CubeFlight.viewFrame(body, worldPartialTicks).transform(viewUp);
			}
			CubeSky.setCubeFrame(layout, camera.position(), viewUp);
		} else {
			CubeSky.setFlatScroll(camera.position());
		}
	}

	@Inject(method = "extractVisibleBlockEntities", at = @At("TAIL"))
	private void cubism$extractSeamBlockEntities(Camera camera, float deltaPartialTick, LevelRenderState levelRenderState, CallbackInfo ci) {
		SeamRenderer.extractPastCulling(() -> SeamRenderer.extractBlockEntities(
			this.levelRenderer.blockEntityRenderDispatcher(), camera.position(), deltaPartialTick, levelRenderState.blockEntityRenderStates
		));
	}

	@Inject(method = "isEntityVisible", at = @At("HEAD"), cancellable = true)
	private void cubism$skipOtherRegion(
		Entity entity, Frustum frustum, double camX, double camY, double camZ, float partialTicks, long chunkFadeDuration, CallbackInfoReturnable<Boolean> cir
	) {
		if (SeamRenderer.isOrbitalCrystal(entity) || SeamRenderer.isArenaDragon(entity) || SeamRenderer.inOtherRegion(entity, camX, camZ) || SeamRenderer.torn(entity)) {
			cir.setReturnValue(false);
		}
	}

	/**
	 * Vanilla hides an entity until the section it stands in is compiled. After a crossing, the section of the player
	 * waits for a compile in the new region, and the player would vanish for those frames.
	 */
	@WrapOperation(method = "isEntityVisible", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/renderer/LevelRenderer;isSectionCompiledAndVisible(Lnet/minecraft/core/BlockPos;J)Z"))
	private boolean cubism$showPlayerWhileCompiling(
		LevelRenderer renderer, BlockPos pos, long chunkFadeDuration, Operation<Boolean> original, @Local(argsOnly = true) Entity entity
	) {
		return original.call(renderer, pos, chunkFadeDuration) || SeamClient.layout != null && entity == Minecraft.getInstance().player;
	}

	@Inject(method = "extract", at = @At("HEAD"))
	private void cubism$sampleEndOrbit(DeltaTracker tracker, Camera camera, float partialTick, CallbackInfo ci) {
		EndOrbitClock.capture(this.level);
	}

	@Inject(method = "extractVisibleEntities", at = @At("TAIL"))
	private void cubism$extractSeamEntities(Camera camera, Frustum frustum, DeltaTracker deltaTracker, LevelRenderState output, CallbackInfo ci) {
		SeamRenderer.extractEntities(
			this.level, this.levelRenderer.entityRenderDispatcher(), camera.position(), deltaTracker, output.entityRenderStates
		);
		output.lastEntityRenderStateCount = output.entityRenderStates.size();
	}

	// The crack of a block across a seam shows next to the camera, not where the block is stored.
	@WrapOperation(method = "extractBlockDestroyAnimation", at = @At(value = "INVOKE", target = "Lnet/minecraft/core/BlockPos;distToCenterSqr(DDD)D"))
	private double cubism$crackDistanceAcrossSeam(BlockPos pos, double x, double y, double z, Operation<Double> original) {
		BlockPos shown = SeamClient.layout == null ? null : SeamInteraction.inRegionOf(SeamClient.layout, pos, (int) Math.floor(x));
		return original.call(shown == null ? pos : shown, x, y, z);
	}
}
