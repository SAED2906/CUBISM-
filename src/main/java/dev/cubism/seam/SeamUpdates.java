package dev.cubism.seam;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.cubism.cube.SeamLayout;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Neighbor updates that reach a position outside its wedge go to the block of the face that owns it, in the frame
 * of that face. The block there reacts as it does in vanilla, and reads its neighbors across the seam through the
 * turned states of {@link SeamStates}.
 */
public final class SeamUpdates {
	private SeamUpdates() {}

	public static void neighborChanged(
		Level level, BlockState state, BlockPos pos, Block changed, BlockPos sourcePos, boolean movedByPiston,
		Operation<Void> original
	) {
		SeamLayout layout = level instanceof ServerLevel serverLevel ? SeamLayout.at(serverLevel, pos) : null;
		BlockPos owner = layout == null ? pos : SeamInteraction.owner(layout, pos);
		if (owner == pos) {
			original.call(level, state, pos, changed, sourcePos, movedByPiston);
			return;
		}
		if (SeamInteraction.loadedOwner((ServerLevel) level, layout, pos) != null) {
			int from = layout.faceIndexAt(pos.getX());
			int to = layout.faceIndexAt(owner.getX());
			var offset = SeamInteraction.rotate(layout.motion(from, to),
				new net.minecraft.world.phys.Vec3(sourcePos.getX() - pos.getX(), sourcePos.getY() - pos.getY(), sourcePos.getZ() - pos.getZ()));
			BlockPos source = owner.offset((int) offset.x, (int) offset.y, (int) offset.z);
			original.call(level, level.getBlockState(owner), owner, changed, source, movedByPiston);
		}
	}

	public static void shapeUpdate(
		LevelAccessor level, Direction direction, BlockState neighborState, BlockPos pos, BlockPos neighborPos, int flags, int limit,
		Operation<Void> original
	) {
		SeamLayout layout = level instanceof ServerLevel serverLevel ? SeamLayout.at(serverLevel, pos) : null;
		BlockPos owner = layout == null ? pos : SeamInteraction.owner(layout, pos);
		if (owner == pos) {
			original.call(level, direction, neighborState, pos, neighborPos, flags, limit);
			return;
		}
		if (SeamInteraction.loadedOwner((ServerLevel) level, layout, pos) == null) {
			return;
		}
		int from = layout.faceIndexAt(pos.getX());
		int to = layout.faceIndexAt(owner.getX());
		Direction turned = SeamInteraction.rotate(layout.motion(from, to), direction);
		original.call(level, turned, SeamStates.turn(layout, neighborState, from, to), owner, owner.relative(turned), flags, limit);
	}
}
