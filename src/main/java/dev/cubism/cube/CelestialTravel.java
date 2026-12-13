package dev.cubism.cube;

import java.util.ArrayList;
import java.util.List;
import dev.cubism.network.CubeNetworking;
import dev.cubism.seam.SeamInteraction;
import net.neoforged.neoforge.network.PacketDistributor;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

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
				var ring = source.physicalRings();
				if (boxLevel(local) >= source.radius + DEPARTURE_ALTITUDE && (ring == null || !ring.near(local, 96))) {
					ServerLevel destination = level.getServer().overworld();
					if (entity.canChangeDimensions(level, destination)) {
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
				var ring = grid.physicalRings();
				boolean nearRing = ring != null && ring.near(destination, 72);
				if (distance < nearest && (nearRing || boxLevel(destination) <= grid.radius + ARRIVAL_ALTITUDE)) {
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

	/** The space chart needs inertial velocity integration as its block grid moves. */
	public static boolean coasts(Entity entity) {
		SeamLayout layout = airborneLayout(entity);
		return layout != null && SeamInteraction.regionFace(layout, entity.getX(), entity.getZ()) == SeamLayout.SPACE;
	}

	/** Fade air drag over distance, independent of the storage chart used at the current position. */
	public static double coastingWeight(Entity entity) {
		SeamLayout layout = airborneLayout(entity);
		if (layout == null) {
			return 0.0;
		}
		int region = SeamInteraction.regionFace(layout, entity.getX(), entity.getZ());
		if (region < 0) {
			return 0.0;
		}
		Vec3 center = entity.getBoundingBox().getCenter();
		Vec3 local = layout.cubeOffset(region, center.x, center.y, center.z);
		double boxLevel = boxLevel(local);
		if (HollowTerrain.isHollow(layout)) {
			double depth = layout.radius - local.length();
			double chamber = CelestialBody.smoothstep((depth - 18.0) / 20.0);
			if (chamber > 0.0) {
				return chamber;
			}
		}
		double dragTop = layout.hasAtmosphere() ? layout.stratosphereTop() + 8.0 : layout.radius + 48.0;
		return CelestialBody.smoothstep((boxLevel - dragTop + 32.0) / 32.0);
	}

	private static @Nullable SeamLayout airborneLayout(Entity entity) {
		if (!(entity instanceof Player player) || player.onGround() || player.isPassenger() || player.isFallFlying()
			|| player.isInWater() || player.isInLava()) {
			return null;
		}
		SeamLayout layout = SeamLayout.of(entity);
		return layout != null && layout.hasSpace() ? layout : null;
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
			if (this.entity instanceof ServerPlayer player && CubeNetworking.canSend(player, CubeNetworking.BodyTransferPayload.TYPE)) {
				PacketDistributor.sendToPlayer(player, new CubeNetworking.BodyTransferPayload((long) ticks, destination));
			}
			this.entity.changeDimension(new DimensionTransition(this.level, destination, velocity, yaw, pitch, moved -> {
				// The 1.21.1 player transition sends the destination but does not apply the transition velocity.
				moved.setDeltaMovement(velocity);
				moved.setXRot(pitch);
				if (moved instanceof ServerPlayer player) {
					player.setKnownMovement(velocity);
				}
				DimensionTransition.PLACE_PORTAL_TICKET.onTransition(moved);
			}));
		}
	}
}
