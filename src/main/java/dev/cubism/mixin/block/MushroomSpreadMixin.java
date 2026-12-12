package dev.cubism.mixin.block;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.sugar.Local;
import dev.cubism.seam.SeamContact;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.MushroomBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Slice;

@Mixin(MushroomBlock.class)
public abstract class MushroomSpreadMixin {
	/** The density check uses a box in the current face. Only the candidate positions need the next face's up. */
	@ModifyExpressionValue(method = "randomTick",
		slice = @Slice(from = @At(value = "INVOKE", target = "Lnet/minecraft/core/BlockPos;betweenClosed(Lnet/minecraft/core/BlockPos;Lnet/minecraft/core/BlockPos;)Ljava/lang/Iterable;")),
		at = @At(value = "INVOKE", target = "Lnet/minecraft/core/BlockPos;offset(III)Lnet/minecraft/core/BlockPos;"))
	private BlockPos cubism$spreadOnOwnerFace(BlockPos target, @Local(argsOnly = true) ServerLevel level) {
		return SeamContact.real(level, target);
	}
}
