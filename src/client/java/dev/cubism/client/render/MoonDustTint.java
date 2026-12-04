package dev.cubism.client.render;

import dev.cubism.cube.SeamLayout;
import dev.cubism.worldgen.LunarSurface;
import dev.cubism.worldgen.MoonDust;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.color.block.BlockTintSources;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

public final class MoonDustTint implements BlockTintSource {
	private static final BlockTintSource BIOME_TINT = BlockTintSources.grassBlock();

	@Override
	public int color(BlockState state) {
		return 0xFFFFFFFF;
	}

	@Override
	public int colorInWorld(BlockState state, BlockAndTintGetter level, BlockPos pos) {
		SeamLayout root = SeamLayout.clientOverworld();
		if (root != null) {
			SeamLayout grid = root.gridAt(pos.getX(), pos.getZ());
			if (MoonDust.MOON.equals(grid.gridId()) && grid.inRegion(pos.getX(), pos.getZ())) {
				return LunarSurface.dustTint(LunarSurface.light(grid, pos.getX(), pos.getZ()));
			}
		}
		return BIOME_TINT.colorInWorld(state, level, pos);
	}

	@Override
	public int colorAsTerrainParticle(BlockState state, BlockAndTintGetter level, BlockPos pos) {
		return colorInWorld(state, level, pos);
	}
}
