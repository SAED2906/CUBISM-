package dev.cubism.mixin.block;

import dev.cubism.worldgen.PlanetSurvey;
import dev.cubism.gravity.HollowGravity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LevelChunk.class)
public abstract class LevelChunkMixin {
	@Inject(method = "setBlockState", at = @At("RETURN"))
	private void cubism$surveyChange(BlockPos pos, BlockState state, boolean moved, CallbackInfoReturnable<BlockState> cir) {
		LevelChunk chunk = (LevelChunk) (Object) this;
		if (cir.getReturnValue() != null && chunk.getLevel() instanceof ServerLevel level && level.getServer().isSameThread()) {
			PlanetSurvey.blockChanged(level, chunk, pos);
			HollowGravity.blockChanged(level, pos, cir.getReturnValue(), chunk.getBlockState(pos));
		}
	}
}
