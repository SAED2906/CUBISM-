package dev.cubism.client.mixin.player;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Entity.class)
public interface EntityMovementAccessor {
	@Invoker("getInputVector")
	static Vec3 cubism$getInputVector(Vec3 input, float speed, float yaw) {
		throw new AssertionError();
	}
}
