package dev.cubism.client.mixin.render;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.mojang.blaze3d.vertex.VertexConsumer;
import dev.cubism.client.SeamClient;
import dev.cubism.seam.SeamInteraction;
import net.minecraft.client.Camera;
import net.minecraft.client.particle.ItemPickupParticle;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ItemPickupParticle.class)
public abstract class ItemPickupParticleMixin {
	@Shadow @Final private Entity itemEntity;
	@Shadow @Final private Entity target;
	@Unique private Vec3 cubism$start = Vec3.ZERO;

	@Inject(method = "render", at = @At("HEAD"))
	private void cubism$samplePickupStart(VertexConsumer vertices, Camera camera, float partialTick, CallbackInfo ci) {
		var layout = SeamClient.layout;
		var position = this.itemEntity.position();
		// The pickup trail ends in the target's face. Its source can be on the next face.
		this.cubism$start = layout == null ? position : SeamInteraction.intoRegionOf(layout, position, this.target.getX(), this.target.getZ());
	}

	@ModifyExpressionValue(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getX()D"))
	private double cubism$startX(double vanilla) { return this.cubism$start.x; }

	@ModifyExpressionValue(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getY()D"))
	private double cubism$startY(double vanilla) { return this.cubism$start.y; }

	@ModifyExpressionValue(method = "render", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/Entity;getZ()D"))
	private double cubism$startZ(double vanilla) { return this.cubism$start.z; }
}
