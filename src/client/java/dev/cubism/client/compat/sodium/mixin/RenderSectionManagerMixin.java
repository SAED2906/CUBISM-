package dev.cubism.client.compat.sodium.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cubism.client.SeamClient;
import dev.cubism.client.compat.sodium.SeamFaces;
import net.caffeinemc.mods.sodium.client.util.FogParameters;
import net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager;
import net.caffeinemc.mods.sodium.client.render.chunk.compile.executor.ChunkBuilder;
import net.caffeinemc.mods.sodium.client.render.chunk.vertex.format.ChunkVertexType;
import net.caffeinemc.mods.sodium.client.render.chunk.occlusion.AsyncCameraTimingControl;
import net.minecraft.client.Camera;
import net.minecraft.client.multiplayer.ClientLevel;
import org.joml.Vector3d;
import org.joml.Vector3dc;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/**
 * Sodium draws a frame without occlusion culling when the camera moves more than 32 blocks in one frame, and returns to
 * culling below 20. It reads the step from the camera, whose storage position jumps from one face region to the next at
 * an edge. Each manager measures the step from the camera position in the frame of its own face, which moves
 * continuously across an edge. Thresholds are those of {@link AsyncCameraTimingControl}.
 */
@Mixin(RenderSectionManager.class)
public abstract class RenderSectionManagerMixin {
	@Shadow private Vector3dc cameraPosition;
	@Unique private Vector3d cubism$previous;
	@Unique private boolean cubism$sync;
	@Unique private boolean cubism$sharedBuilder;

	@WrapOperation(method = "<init>", remap = false, at = @At(value = "NEW",
		target = "(Lnet/minecraft/client/multiplayer/ClientLevel;Lnet/caffeinemc/mods/sodium/client/render/chunk/vertex/format/ChunkVertexType;)Lnet/caffeinemc/mods/sodium/client/render/chunk/compile/executor/ChunkBuilder;"))
	private ChunkBuilder cubism$shareMeshWorkers(ClientLevel level, ChunkVertexType vertices, Operation<ChunkBuilder> original) {
		this.cubism$sharedBuilder = SeamFaces.creatingManager();
		return this.cubism$sharedBuilder ? SeamFaces.meshBuilder(() -> original.call(level, vertices)) : original.call(level, vertices);
	}

	@WrapOperation(method = "destroy", remap = false, at = @At(value = "INVOKE",
		target = "Lnet/caffeinemc/mods/sodium/client/render/chunk/compile/executor/ChunkBuilder;shutdown()V"))
	private void cubism$stopPrivateWorkers(ChunkBuilder builder, Operation<Void> original) {
		if (!this.cubism$sharedBuilder) {
			original.call(builder);
		}
	}


	@WrapOperation(method = "finalizeRenderLists", at = @At(value = "INVOKE",
		target = "Lnet/caffeinemc/mods/sodium/client/render/chunk/occlusion/AsyncCameraTimingControl;getShouldRenderSync(Lnet/minecraft/client/Camera;)Z"))
	private boolean cubism$stepInFaceFrame(AsyncCameraTimingControl control, Camera camera, Operation<Boolean> original) {
		if (SeamClient.layout == null || this.cameraPosition == null) {
			return original.call(control, camera);
		}
		Vector3d now = new Vector3d(this.cameraPosition);
		if (this.cubism$previous == null) {
			this.cubism$previous = now;
		}
		double step = Math.max(Math.abs(now.x - this.cubism$previous.x),
			Math.max(Math.abs(now.y - this.cubism$previous.y), Math.abs(now.z - this.cubism$previous.z)));
		if (this.cubism$sync && step <= 20.0) {
			this.cubism$sync = false;
		}
		if (!this.cubism$sync && step >= 32.0) {
			this.cubism$sync = true;
		}
		this.cubism$previous = now;
		return this.cubism$sync;
	}

	/** The render lists follow right after this call. {@link VisibleChunkCollectorMixin} measures them with this distance. */
	@WrapOperation(method = {"readRenderListFromTree", "renderOutOfGraph"}, at = @At(value = "INVOKE",
		target = "Lnet/caffeinemc/mods/sodium/client/render/chunk/RenderSectionManager;getSearchDistance(Lnet/caffeinemc/mods/sodium/client/util/FogParameters;)F"))
	private float cubism$keepSearchDistance(RenderSectionManager manager, FogParameters fog, Operation<Float> original) {
		float distance = original.call(manager, fog);
		SeamFaces.setSearchDistance(distance);
		return distance;
	}
}
