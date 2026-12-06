package dev.cubism.client.render;

import dev.cubism.cube.SeamLayout;
import dev.cubism.cube.MarsTerrain;
import dev.cubism.worldgen.LunarSurface;
import dev.cubism.worldgen.MoonDust;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.Minecraft;
import net.minecraft.world.level.Level;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

public final class MoonDustTint implements BlockTintSource {
	private final boolean martian;

	public MoonDustTint(boolean martian) {
		this.martian = martian;
	}
	@Override
	public int color(BlockState state) {
		return this.martian ? 0xFFAA6345 : 0xFFFFFFFF;
	}

	@Override
	public int colorInWorld(BlockState state, BlockAndTintGetter level, BlockPos pos) {
		var client = Minecraft.getInstance();
		Level world = level instanceof Level real ? real : client == null ? null : client.level;
		SeamLayout root = world == null ? SeamLayout.clientOverworld() : SeamLayout.of(world);
		if (root != null) {
			SeamLayout grid = root.gridAt(pos.getX(), pos.getZ());
			if (grid.inRegion(pos.getX(), pos.getZ())) {
				if (this.martian && MarsTerrain.isMars(grid)) {
					int face = grid.faceIndexAt(pos.getX());
					return 0xFF000000 | MarsTerrain.color(face, pos.getX() - grid.offsetX(face), pos.getZ(), grid.radius);
				}
				if (!this.martian && MoonDust.MOON.equals(grid.gridId())) {
					return LunarSurface.dustTint(LunarSurface.light(grid, pos.getX(), pos.getZ()));
				}
			}
		}
		return color(state);
	}

	@Override
	public int colorAsTerrainParticle(BlockState state, BlockAndTintGetter level, BlockPos pos) {
		return colorInWorld(state, level, pos);
	}
}
