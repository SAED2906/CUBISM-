package dev.cubism.client.mixin.world;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cubism.client.CrossingCarts;
import dev.cubism.client.CubeFlight;
import dev.cubism.client.SpaceHandoffReceiver;
import dev.cubism.client.debug.LoadTraceClient;
import dev.cubism.cube.SeamLayout;
import dev.cubism.debug.LoadTrace;
import dev.cubism.network.CubeNetworking;
import dev.cubism.seam.SeamCrossing;
import dev.cubism.seam.SeamInteraction;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.level.block.BaseRailBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ClientPacketListener.class)
public abstract class ClientPacketListenerMixin implements SpaceHandoffReceiver {
	@Unique private static final double MAX_CROSSING_JUMP_SQR = 64.0;
	@Unique private CubeNetworking.@Nullable BodyTransferPayload cubism$bodyTransfer;
	@Unique private @Nullable Arrival cubism$arrival;

	private record Arrival(@Nullable SeamLayout source, Vec3 position, Vec3 velocity, @Nullable Quaternionf view, float yaw, float pitch) {}

	@Override
	public void cubism$receiveBodyTransfer(CubeNetworking.BodyTransferPayload payload) {
		this.cubism$bodyTransfer = payload;
	}

	@Inject(method = "handleMovePlayer", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;setPos(DDD)V"))
	private void cubism$captureBeforePosition(ClientboundPlayerPositionPacket packet, CallbackInfo ci) {
		LocalPlayer player = Minecraft.getInstance().player;
		if (player == null) {
			return;
		}
		this.cubism$arrival = new Arrival(SeamLayout.of(player), player.position(), player.getDeltaMovement(),
			this.cubism$bodyTransfer == null ? null : CubeFlight.viewFrame(player, 1.0F), player.getYRot(), player.getXRot());
		if (LoadTrace.active()) {
			LoadTrace.event("client: player position packet " + packet.getX() + ", " + packet.getY() + ", " + packet.getZ());
		}
	}

	@Inject(method = "handleMovePlayer", at = @At(value = "INVOKE", target = "Lnet/minecraft/network/Connection;send(Lnet/minecraft/network/protocol/Packet;)V", ordinal = 0))
	private void cubism$finishPosition(ClientboundPlayerPositionPacket packet, CallbackInfo ci) {
		Arrival before = this.cubism$arrival;
		var transfer = this.cubism$bodyTransfer;
		this.cubism$arrival = null;
		this.cubism$bodyTransfer = null;
		LocalPlayer player = Minecraft.getInstance().player;
		if (player == null || before == null) {
			return;
		}
		SeamLayout source = before.source();
		SeamLayout destination = SeamLayout.of(player);
		if (destination == source || destination == null) {
			return;
		}
		if (source != null && transfer != null && before.view() != null && player.position().distanceToSqr(transfer.destination()) < 1.0E-6
			&& SeamInteraction.regionFace(source, before.position().x, before.position().z) == SeamLayout.SPACE
			&& SeamInteraction.regionFace(destination, player.getX(), player.getZ()) == SeamLayout.SPACE) {
			Vec3 from = source.cubeOffset(SeamLayout.SPACE, before.position().x, before.position().y, before.position().z);
			Vec3 to = destination.cubeOffset(SeamLayout.SPACE, player.getX(), player.getY(), player.getZ());
			CubeFlight.carrySpaceHandoff(player, source.pose(transfer.tick()), destination.pose(transfer.tick()),
				from, to, before.velocity(), before.view(), before.yaw(), before.pitch());
		}
		ClientLevel level = (ClientLevel) player.level();
		level.getChunkSource().updateViewCenter(SectionPos.blockToSectionCoord(player.getX()), SectionPos.blockToSectionCoord(player.getZ()));
	}

	@Inject(method = "handleLogin", at = @At("TAIL"))
	private void cubism$traceLogin(CallbackInfo ci) {
		LoadTrace.event("client: login packet handled");
	}

	@Inject(method = "handleLevelChunkWithLight", at = @At("TAIL"))
	private void cubism$countChunk(CallbackInfo ci) {
		LoadTraceClient.CHUNK_PACKETS.incrementAndGet();
	}

	@WrapOperation(method = "handleTeleportEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;lerpTo(DDDFFI)V"))
	private void cubism$interpolateAcrossFace(Entity entity, double x, double y, double z, float yaw, float pitch, int steps,
		Operation<Void> original) {
		SeamLayout layout = SeamLayout.of(entity);
		Vec3 before = entity.position();
		int[] motion = layout == null ? null : SeamInteraction.regionMotion(layout, before.x, before.z, x, z);
		if (motion != null) {
			Vec3 carried = SeamCrossing.turnedFeet(motion, entity, before);
			if (carried.distanceToSqr(x, y, z) <= MAX_CROSSING_JUMP_SQR) {
				LocalPlayer player = Minecraft.getInstance().player;
				if (player != null && entity.hasIndirectPassenger(player)) {
					CubeFlight.carriedAcross(player, SeamInteraction.regionFace(layout, before.x, before.z),
						SeamInteraction.regionFace(layout, x, z), before.y + entity.getBbHeight() / 2.0);
				}
				if (entity instanceof AbstractMinecart cart) {
					BlockPos pos = BlockPos.containing(before);
					BlockState state = cart.level().getBlockState(pos.below());
					if (!BaseRailBlock.isRail(state)) {
						state = cart.level().getBlockState(pos);
					}
					Vec3 rail = state.is(BlockTags.RAILS)
						? SeamInteraction.rotate(motion, SeamCrossing.railWay(SeamCrossing.railShape(state))) : null;
					CrossingCarts.easing(cart, rail);
				}
				entity.absMoveTo(carried.x, carried.y, carried.z, yaw, pitch);
				entity.setOldPosAndRot();
			} else {
				entity.absMoveTo(x, y, z, yaw, pitch);
				entity.setOldPosAndRot();
			}
		}
		original.call(entity, x, y, z, yaw, pitch, steps);
	}
}
