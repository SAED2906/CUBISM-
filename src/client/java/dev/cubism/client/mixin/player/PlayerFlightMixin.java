package dev.cubism.client.mixin.player;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.cubism.client.CubeFlight;
import dev.cubism.cube.CelestialTravel;
import dev.cubism.cube.CelestialPose;
import dev.cubism.cube.SeamLayout;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.Unique;

/** The local player flies with the physics of vanilla in the air frame of {@link CubeFlight}. */
@Mixin(Player.class)
public abstract class PlayerFlightMixin {
	@ModifyConstant(method = "travel", constant = @Constant(doubleValue = 0.6D))
	private double cubism$keepVerticalMomentum(double drag) {
		return drag + (1.0 - drag) * CelestialTravel.coastingWeight((Player) (Object) this);
	}

	@WrapMethod(method = "travel")
	private void cubism$travelInAirFrame(Vec3 input, Operation<Void> original) {
		if (!((Object) this instanceof LocalPlayer player)) {
			original.call(input);
			return;
		}
		SeamLayout layout = CelestialTravel.coasts(player) ? SeamLayout.of(player) : null;
		if (layout == null) {
			cubism$vanillaTravel(player, input, original);
			return;
		}

		long tick = player.level().getGameTime();
		CelestialPose before = layout.pose(tick);
		CelestialPose after = layout.pose(tick + 1);
		Vec3 start = layout.cubeOffset(SeamLayout.SPACE, player.getX(), player.getY(), player.getZ());
		Vec3 velocity = player.getDeltaMovement();
		// The body moves and rotates during this tick. Calculate the storage-space displacement of an inertial step.
		Vec3 worldEnd = before.toSpace(start).add(before.toSpaceVelocity(start, velocity));
		Vec3 correction = after.toLocal(worldEnd).subtract(start).subtract(velocity);
		player.setDeltaMovement(velocity.add(correction));
		cubism$vanillaTravel(player, input, original);
		if (!player.horizontalCollision && !player.verticalCollision) {
			// Keep the velocity after any thrust or gravity, expressed in the frame the next tick will use.
			Vec3 end = layout.cubeOffset(SeamLayout.SPACE, player.getX(), player.getY(), player.getZ());
			Vec3 adjusted = player.getDeltaMovement().subtract(correction);
			player.setDeltaMovement(after.toLocalVelocity(end, before.toSpaceVelocity(start, adjusted)));
		}
	}

	@Unique
	private static void cubism$vanillaTravel(LocalPlayer player, Vec3 input, Operation<Void> original) {
		if (!CubeFlight.enterFrame(player)) {
			original.call(input);
			return;
		}
		try {
			original.call(input);
		} finally {
			CubeFlight.leaveFrame(player);
		}
	}
}
