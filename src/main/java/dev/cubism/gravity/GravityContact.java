package dev.cubism.gravity;

import dev.cubism.cube.SeamLayout;
import dev.cubism.seam.SeamInteraction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

public record GravityContact(int face, BlockPos block) {
	private static final double REACH = 0.065;
	private static final Direction[] PROBE = {Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.WEST, Direction.EAST};

	/** Checks the soles and the bottom of the shoes, never the player's torso, and never loads a chunk. */
	public static @Nullable GravityContact touching(SeamLayout layout, Player player) {
		if (layout == null || !layout.hasSpace() || player.isSpectator() || player.isPassenger()
			|| player.isFallFlying()) {
			return null;
		}
		Vec3 feet = player.position();
		int region = SeamInteraction.regionFace(layout, feet.x, feet.z);
		if (region < 0) {
			return null;
		}
		double width = player.getBbWidth() * 0.5 - 0.015;
		AABB shoes = new AABB(feet.x - width, feet.y, feet.z - width, feet.x + width, feet.y + 0.19, feet.z + width);
		for (Direction down : PROBE) {
			AABB probe = shoes.expandTowards(down.getStepX() * REACH, down.getStepY() * REACH, down.getStepZ() * REACH);
			for (BlockPos candidate : BlockPos.betweenClosed(BlockPos.containing(probe.minX, probe.minY, probe.minZ),
				BlockPos.containing(probe.maxX, probe.maxY, probe.maxZ))) {
				AABB blockBox = new AABB(candidate);
				if (!probe.intersects(blockBox) || shoes.intersects(blockBox)) {
					continue;
				}
				BlockPos owner = SeamInteraction.owner(layout, candidate);
				var chunk = player.level().getChunkSource().getChunkNow(SectionPos.blockToSectionCoord(owner.getX()),
					SectionPos.blockToSectionCoord(owner.getZ()));
				if (chunk == null || !GravityStone.isStone(chunk.getBlockState(owner))) {
					continue;
				}
				int[] m = layout.rotation(region);
				Vec3 worldUp = SeamInteraction.rotate(m, new Vec3(-down.getStepX(), -down.getStepY(), -down.getStepZ()));
				int face = SeamLayout.indexOf(Direction.getApproximateNearest(worldUp));
				var contact = new GravityContact(face, candidate.immutable());
				if (face == region || player.level().noBlockCollision(player, player.getBoundingBox()
					.move(contact.feet(layout, region, player).subtract(feet)))) {
					return contact;
				}
			}
		}
		return null;
	}

	/** Pivot about the shoes and seat them on the contacted surface after changing storage frames. */
	public Vec3 feet(SeamLayout layout, int from, Player player) {
		int[] motion = layout.motion(from, face);
		Vec3 anchor = SeamInteraction.move(motion, Vec3.atCenterOf(block));
		Vec3 foot = SeamInteraction.move(motion, player.position());
		return new Vec3(Math.clamp(foot.x, anchor.x - 0.35, anchor.x + 0.35), anchor.y + 0.50001,
			Math.clamp(foot.z, anchor.z - 0.35, anchor.z + 0.35));
	}
}
