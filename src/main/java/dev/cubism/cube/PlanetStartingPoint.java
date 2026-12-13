package dev.cubism.cube;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import org.jspecify.annotations.Nullable;
import org.slf4j.LoggerFactory;

/** Chooses a safe shared spawn when the Workshop assigns a starting body. */
public final class PlanetStartingPoint {
	private PlanetStartingPoint() {}

	public static @Nullable BlockPos choose(ServerLevel level) {
		SeamLayout root = SeamLayout.of(level);
		if (root == null) return null;
		for (SeamLayout grid : root.grids()) {
			var definition = grid.celestialDefinition();
			if (definition == null || definition.custom() == null || !definition.custom().startingWorld()) continue;
			var landing = PlanetTeleport.findLanding(level, grid, null);
			if (landing != null) return BlockPos.containing(landing);
			var platform = oceanPlatform(level, grid);
			if (platform != null) return platform;
			LoggerFactory.getLogger(PlanetStartingPoint.class).warn("No safe spawn on {}; using the Earth spawn", grid.gridId());
		}
		return null;
	}

	private static @Nullable BlockPos oceanPlatform(ServerLevel level, SeamLayout grid) {
		int x = grid.offsetX(0);
		int y = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, 0);
		BlockPos centre = new BlockPos(x, y, 0);
		if (!level.getFluidState(centre.below()).is(FluidTags.WATER) || !level.isInWorldBounds(centre.above(2))) return null;
		for (BlockPos pos : BlockPos.betweenClosed(centre.offset(-2, 0, -2), centre.offset(2, 2, 2))) {
			level.getChunkAt(pos);
			if (!level.isEmptyBlock(pos)) return null;
		}
		for (BlockPos pos : BlockPos.betweenClosed(centre.offset(-2, 0, -2), centre.offset(2, 0, 2))) {
			level.setBlock(pos, Blocks.OAK_PLANKS.defaultBlockState(), Block.UPDATE_ALL);
		}
		return centre.above();
	}
}
