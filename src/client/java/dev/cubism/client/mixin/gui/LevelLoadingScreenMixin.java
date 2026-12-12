package dev.cubism.client.mixin.gui;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cubism.client.debug.LoadTraceClient;
import dev.cubism.client.gui.CubeLoadingView;
import dev.cubism.debug.LoadTrace;
import dev.cubism.worldgen.CubePregen;
import dev.cubism.worldgen.CubeSettings;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.progress.StoringChunkProgressListener;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Replaces the spawn map with the cube when the integrated server pre-generates a new world. */
@Mixin(LevelLoadingScreen.class)
public abstract class LevelLoadingScreenMixin {
	@Unique private int cubism$cubeHeight;
	@Unique private float cubism$progress;

	@WrapOperation(method = "render", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/gui/screens/LevelLoadingScreen;renderChunks(Lnet/minecraft/client/gui/GuiGraphics;Lnet/minecraft/server/level/progress/StoringChunkProgressListener;IIII)V"))
	private void cubism$drawCube(GuiGraphics graphics, StoringChunkProgressListener listener, int centerX, int centerY,
		int size, int margin, Operation<Void> original) {
		var server = Minecraft.getInstance().getSingleplayerServer();
		var progress = server == null ? null : CubePregen.progress();
		if (progress == null || progress.pregenTotal <= 0) {
			this.cubism$cubeHeight = 0;
			original.call(graphics, listener, centerX, centerY, size, margin);
			return;
		}
		progress.poll();
		int halfHeight = graphics.guiHeight() / 2 - 28;
		graphics.drawManaged(() -> this.cubism$cubeHeight = CubeLoadingView.draw(graphics, progress, centerX, centerY, halfHeight));
		this.cubism$progress = progress.pregenFinished ? 1.0F : progress.settings.pregen() == CubeSettings.Pregen.SPAWN_FACE
			? CubeLoadingView.fullShare(progress) : (float) progress.pregenDone / progress.pregenTotal;
		if (!"cube".equals(LoadTraceClient.view)) {
			LoadTrace.event("client: visualizer shows cube");
		}
		LoadTraceClient.view = "cube";
		LoadTraceClient.viewProgress = progress;
		LoadTraceClient.bar = this.cubism$progress;
	}

	@WrapOperation(method = "render", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/client/gui/GuiGraphics;drawCenteredString(Lnet/minecraft/client/gui/Font;Lnet/minecraft/network/chat/Component;III)V"))
	private void cubism$drawProgress(GuiGraphics graphics, Font font, Component text, int x, int y, int color, Operation<Void> original) {
		if (this.cubism$cubeHeight == 0) {
			original.call(graphics, font, text, x, y, color);
			return;
		}
		int top = graphics.guiHeight() / 2 - this.cubism$cubeHeight - 22;
		original.call(graphics, font, Component.translatable("loading.progress", Math.round(this.cubism$progress * 100.0F)), x, top, color);
		int width = 100;
		int left = x - width / 2;
		graphics.fill(left, top + 12, left + width, top + 14, 0xFF525252);
		graphics.fill(left, top + 12, left + Math.round(width * this.cubism$progress), top + 14, 0xFFFFFFFF);
	}

	@Inject(method = "removed", at = @At("TAIL"))
	private void cubism$traceClose(CallbackInfo ci) {
		LoadTraceClient.loadingScreenClosed();
	}
}
