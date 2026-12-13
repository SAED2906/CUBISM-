package dev.cubism.mixin.worldgen;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.cubism.cube.SeamLayout;
import dev.cubism.cube.TerminusTerrain;
import dev.cubism.worldgen.MoonDust;
import dev.cubism.worldgen.GridWorldgen;
import net.minecraft.core.RegistryAccess;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;


/**
 * The chunks of the space region, and the chunks past every face region, stay empty: the void biome, no structures,
 * no features. The terrain and the mobs of the noise generator are skipped in {@code NoiseBasedChunkGeneratorMixin}.
 */
@Mixin(ChunkGenerator.class)
public abstract class SpaceChunksMixin {

	@Inject(method = "applyBiomeDecoration", at = @At("HEAD"), cancellable = true)
	private void cubism$noFeaturesInSpace(WorldGenLevel level, ChunkAccess chunk, StructureManager structureManager, CallbackInfo ci) {
		if (!this.cubism$alternateGenerator(chunk.getPos())) {
			return;
		}
		SeamLayout root = SeamLayout.of((ChunkGenerator) (Object) this);
		var pos = chunk.getPos();
		SeamLayout grid = java.util.Objects.requireNonNull(root).gridAt(pos.getMiddleBlockX(), pos.getMiddleBlockZ());
		var definition = grid.celestialDefinition();
		var binding = GridWorldgen.of(grid);
		if (binding != null && !grid.emptyChunk(pos)
			&& definition != null && (MoonDust.MOON.equals(grid.gridId())
				|| definition.custom() != null && (grid.planetTerrain() == null || TerminusTerrain.isTerminus(grid)))) {
			binding.generator().applyBiomeDecoration(level, chunk, structureManager);
		}
		ci.cancel();
	}

	@ModifyExpressionValue(method = "applyBiomeDecoration", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/level/WorldGenLevel;getSeed()J"))
	private long cubism$decorationSeed(long original) {
		SeamLayout layout = SeamLayout.of((ChunkGenerator) (Object) this);
		if (layout == null || !layout.isCompanion()) return original;
		var binding = GridWorldgen.of(layout);
		return binding == null ? original : binding.seed();
	}

	@Inject(method = "createStructures", at = @At("HEAD"), cancellable = true)
	private void cubism$noStructuresInEmptyChunks(
		RegistryAccess registryAccess, ChunkGeneratorStructureState state, StructureManager structureManager, ChunkAccess chunk,
		StructureTemplateManager templates, CallbackInfo ci
	) {
		if (this.cubism$alternateGenerator(chunk.getPos())) {
			ci.cancel();
		}
	}

	@Inject(method = "createReferences", at = @At("HEAD"), cancellable = true)
	private void cubism$noReferencesInSpace(WorldGenLevel level, StructureManager structureManager, ChunkAccess chunk, CallbackInfo ci) {
		if (this.cubism$alternateGenerator(chunk.getPos())) {
			ci.cancel();
		}
	}

	private boolean cubism$alternateGenerator(ChunkPos pos) {
		SeamLayout layout = SeamLayout.of((ChunkGenerator) (Object) this);
		int x = pos.getMiddleBlockX();
		int z = pos.getMiddleBlockZ();
		return layout != null && (layout.gridAt(x, z) != layout || layout.emptyChunk(pos));
	}
}
