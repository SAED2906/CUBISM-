package dev.cubism.cube;

import java.util.ArrayList;
import java.util.List;
import dev.cubism.network.CubeNetworking;
import dev.cubism.seam.SeamInteraction;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;

/** Transfers moving entities between inertial space and a body's rotating near-space grid. */
public final class CelestialTravel {
	private static final double ARRIVAL_ALTITUDE = 240.0;
	private static final double DEPARTURE_ALTITUDE = 288.0;

	private CelestialTravel() {}

	public static void tick(ServerLevel level) {
		SeamLayout root = SeamLayout.of(level);
		if (root == null || !root.hasSpace()) {
			return;
		}
		SeamLayout home = root.systemRoot();
		double ticks = level.getServer().overworld().getGameTime();
		List<Transfer> transfers = new ArrayList<>();
		for (Entity entity : level.getAllEntities()) {
			if (entity.isPassenger() || !entity.isAlive() || entity instanceof Player player && player.isSleeping()) {
				continue;
			}
			SeamLayout source = root.gridAt(entity.getBlockX(), entity.getBlockZ());
			if (source.regionAt(entity.getBlockX(), entity.getBlockZ()) != SeamLayout.SPACE) {
				continue;
			}
			Vec3 pos = entity.position();
			Vec3 local = source.cubeOffset(SeamLayout.SPACE, pos.x, pos.y, pos.z);
			if (source != home) {
				if (boxLevel(local) >= source.radius + DEPARTURE_ALTITUDE) {
					ServerLevel destination = level.getServer().overworld();
					if (entity.canTeleport(level, destination)) {
						transfers.add(new Transfer(entity, destination, source, home, local));
					}
				}
				continue;
			}
			Vec3 shared = home.pose(ticks).toSpace(local);
			SeamLayout arrival = null;
			double nearest = Double.POSITIVE_INFINITY;
			for (SeamLayout grid : home.grids()) {
				Vec3 destination = grid.pose(ticks).toLocal(shared);
				double distance = destination.lengthSqr();
				if (distance < nearest && boxLevel(destination) <= grid.radius + ARRIVAL_ALTITUDE) {
					arrival = grid;
					nearest = distance;
				}
			}
			if (arrival != null) {
				transfers.add(new Transfer(entity, level, source, arrival, local));
			}
		}
		for (Transfer transfer : transfers) {
			transfer.apply(ticks);
		}
	}

	private static double boxLevel(Vec3 position) {
		return Math.max(Math.abs(position.x), Math.max(Math.abs(position.y), Math.abs(position.z)));
	}

	/** Vanilla air braking applies on faces and on contact with terrain. In open space it would erase thrust. */
	public static boolean coasts(Entity entity) {
		if (!(entity instanceof Player player) || player.onGround() || player.isPassenger() || player.isFallFlying()
			|| player.isInWater() || player.isInLava()) {
			return false;
		}
		SeamLayout layout = SeamLayout.of(entity);
		return layout != null && SeamInteraction.regionFace(layout, entity.getX(), entity.getZ()) == SeamLayout.SPACE;
	}

	private record Transfer(Entity entity, ServerLevel level, SeamLayout source, SeamLayout target, Vec3 local) {
		void apply(double ticks) {
			CelestialPose from = this.source.pose(ticks);
			CelestialPose to = this.target.pose(ticks);
			Vec3 position = to.toLocal(from.toSpace(this.local));
			Vec3 movement = this.entity instanceof ServerPlayer player ? player.getKnownMovement() : this.entity.getDeltaMovement();
			Vec3 velocity = to.toLocalVelocity(position, from.toSpaceVelocity(this.local, movement));
			Vec3 direction = to.toLocalDirection(from.toSpaceDirection(this.entity.getLookAngle()));
			float yaw = (float) Math.toDegrees(Math.atan2(-direction.x, direction.z));
			float pitch = (float) Math.toDegrees(Math.asin(Mth.clamp(-direction.y, -1.0, 1.0)));
			Vec3 destination = this.target.spaceStorage(position);
			if (this.entity instanceof ServerPlayer player && ServerPlayNetworking.canSend(player, CubeNetworking.BodyTransferPayload.TYPE)) {
				ServerPlayNetworking.send(player, new CubeNetworking.BodyTransferPayload((long) ticks, destination));
			}
			this.entity.teleport(new TeleportTransition(this.level, destination, velocity, yaw, pitch,
				TeleportTransition.PLACE_PORTAL_TICKET));
		}
	}
}
