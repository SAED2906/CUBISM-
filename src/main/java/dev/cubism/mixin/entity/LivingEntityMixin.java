package dev.cubism.mixin.entity;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cubism.gravity.GravityLock;
import dev.cubism.seam.SeamContact;
import dev.cubism.seam.SeamCrossing;
import dev.cubism.seam.SeamInteraction;
import dev.cubism.cube.SeamLayout;
import dev.cubism.cube.CelestialTravel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Constant;
import org.spongepowered.asm.mixin.injection.ModifyConstant;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(LivingEntity.class)
public abstract class LivingEntityMixin extends Entity {
	/** Edge gravity starts only this far from the ground along the pull, in blocks. */
	@Unique private static final double EDGE_GRAVITY_GROUND_GAP = 3.0;
	/** Vertical push per tick of jump or sneak in zero pull, as in water. */
	@Unique private static final double SPACE_SWIM_RISE = 0.04;
	/** The face region where the entity last stood or flew, or -1 before the first air tick. */
	@Unique private int cubism$fallStartFace = -1;

	@Shadow protected boolean jumping;

	public LivingEntityMixin(EntityType<?> type, Level level) {
		super(type, level);
	}

	// The friction of the ground past the wedge is the friction of the block across the seam (see SeamContact).
	@WrapOperation(method = "travel", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;getBlockState(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"))
	private BlockState cubism$frictionAcrossSeam(Level level, BlockPos pos, Operation<BlockState> original) {
		return SeamContact.acting(level, pos, original.call(level, pos));
	}

	@Unique private double cubism$coastingWeight;
	@Unique private double cubism$surfaceGravity = 1.0;
	@Unique private boolean cubism$travelsInAir;

	@Inject(method = "travel", at = @At("HEAD"))
	private void cubism$resetAirDrag(Vec3 input, CallbackInfo ci) {
		this.cubism$travelsInAir = false;
		this.cubism$coastingWeight = 0.0;
	}

	@Inject(method = "travel", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/entity/LivingEntity;getBlockPosBelowThatAffectsMyMovement()Lnet/minecraft/core/BlockPos;", ordinal = 0))
	private void cubism$sampleAirDrag(Vec3 input, CallbackInfo ci) {
		this.cubism$travelsInAir = true;
		this.cubism$coastingWeight = CelestialTravel.coastingWeight(this);
	}

	@Unique private double cubism$baseGravity;
	@Unique private double cubism$vanillaDownGravity;

	@WrapOperation(method = "travel", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/entity/LivingEntity;getGravity()D"))
	private double cubism$sizeGravity(LivingEntity entity, Operation<Double> original) {
		SeamLayout layout = SeamLayout.of(entity);
		this.cubism$surfaceGravity = layout == null ? 1.0 : layout.gravity.surfaceGravity();
		double base = original.call(entity);
		double scaled = base * this.cubism$surfaceGravity;
		boolean slowFall = entity.getDeltaMovement().y <= 0.0 && entity.hasEffect(MobEffects.SLOW_FALLING);
		// Use the same cap as travel when replacing its vertical pull at the end of the tick.
		this.cubism$baseGravity = slowFall ? Math.min(base, 0.01) : base;
		this.cubism$vanillaDownGravity = slowFall ? Math.min(scaled, 0.01) : scaled;
		return scaled;
	}

	@ModifyConstant(method = "travel", constant = {@Constant(floatValue = 0.91F), @Constant(floatValue = 0.98F)})
	private float cubism$blendAirDrag(float drag) {
		return (float) this.cubism$airDrag(drag);
	}

	@Unique
	private double cubism$airDrag(double drag) {
		return drag + (1.0 - drag) * this.cubism$coastingWeight;
	}

	@ModifyExpressionValue(method = "travel", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/level/Level;hasChunkAt(Lnet/minecraft/core/BlockPos;)Z"))
	private boolean cubism$noFallbackFallInSpace(boolean loaded) {
		return loaded || this.cubism$coastingWeight > 0.0;
	}

	/** A mob sees a target across a seam along the ray that the seam rendering shows, through the blocks of both faces. */
	@Inject(
		method = "hasLineOfSight(Lnet/minecraft/world/entity/Entity;)Z",
		at = @At("HEAD"),
		cancellable = true
	)
	private void cubism$lineOfSightAcrossSeams(Entity target, CallbackInfoReturnable<Boolean> cir) {
		SeamLayout layout = target.level() == this.level() ? SeamLayout.of(this) : null;
		int[] m = layout == null ? null : SeamInteraction.regionMotion(layout, target.getX(), target.getZ(), this.getX(), this.getZ());
		if (m == null) {
			return;
		}
		Vec3 from = new Vec3(this.getX(), this.getEyeY(), this.getZ());
		Vec3 to = SeamInteraction.move(m, new Vec3(target.getX(), target.getEyeY(), target.getZ()));
		cir.setReturnValue(
			to.distanceTo(from) <= 128.0 && SeamInteraction.clip(this.level(), layout, new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this)).getType() == HitResult.Type.MISS
		);
	}

	// The knockback points away from where the attacker shows, also when it is stored in another face region.
	@ModifyExpressionValue(method = "hurt", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/damagesource/DamageSource;getSourcePosition()Lnet/minecraft/world/phys/Vec3;"))
	private @Nullable Vec3 cubism$sourceInOwnRegion(@Nullable Vec3 source) {
		SeamLayout layout = source == null ? null : SeamLayout.of(this);
		return layout == null ? source : SeamInteraction.intoRegionOf(layout, source, this.getX(), this.getZ());
	}

	/**
	 * Vanilla pulls straight down in the frame of the face. Over an edge the pull turns to {@code CubeGravity.airGravity},
	 * applied with the same drag as the vanilla pull. Only with no ground close along the pull: the rounded edge is a
	 * stair of blocks, and a pull during each short drop from one step to the next would slide the entity down the
	 * stair. Past the diagonal, the ground of the next face lies along the pull, not straight down. A fall that stays
	 * on the face it started from keeps the vanilla pull, also near an edge.
	 */
	@Inject(method = "travel", at = @At("TAIL"))
	private void cubism$edgeGravity(Vec3 input, CallbackInfo ci) {
		if (!this.cubism$travelsInAir) {
			return;
		}
		SeamLayout layout = SeamLayout.of(this);
		if (layout == null) {
			return;
		}
		// Replace the local downward pull with the shared field expressed in this storage frame.
		Vec3 space = SeamCrossing.spacePull(layout, this);
		if (space != null) {
			if (!this.isNoGravity() && !((LivingEntity) (Object) this).hasEffect(MobEffects.LEVITATION) && !((Object) this instanceof Player player && player.getAbilities().flying)) {
				double gravity = this.cubism$baseGravity;
				double xzDrag = this.cubism$airDrag(0.91F);
				double yDrag = this.cubism$airDrag(0.98F);
				Vec3 acceleration = new Vec3(gravity * space.x * xzDrag, (gravity * space.y + this.cubism$vanillaDownGravity) * yDrag,
					gravity * space.z * xzDrag);
				this.setDeltaMovement(this.getDeltaMovement().add(acceleration));
			}
			// With little pull left, jump rises and sneak sinks, as when swimming.
			double authority = 1.0 - Math.min(1.0, space.length());
			if (authority > 0.02 && (Object) this instanceof Player swimmer && !swimmer.getAbilities().flying
				&& this.jumping != swimmer.isShiftKeyDown()
				&& SeamInteraction.regionFace(layout, this.getX(), this.getZ()) == SeamLayout.SPACE) {
				Vec3 center = this.getBoundingBox().getCenter();
				Vec3 up = space.lengthSqr() > 1.0E-6 ? space.reverse()
					: layout.cubeOffset(SeamLayout.SPACE, center.x, center.y, center.z);
				if (up.lengthSqr() > 1.0E-6) {
					this.setDeltaMovement(this.getDeltaMovement().add(up.normalize().scale(authority * (this.jumping ? SPACE_SWIM_RISE : -SPACE_SWIM_RISE))));
				}
			}
			return;
		}
		int face = SeamInteraction.regionFace(layout, this.getX(), this.getZ());
		if (this.onGround() || ((LivingEntity) (Object) this).hasEffect(MobEffects.LEVITATION) || GravityLock.locked(this)
			|| (Object) this instanceof Player player && player.getAbilities().flying || this.cubism$fallStartFace < 0) {
			this.cubism$fallStartFace = face;
			return;
		}
		if (face == this.cubism$fallStartFace) {
			return;
		}
		Vec3 center = this.getBoundingBox().getCenter();
		Vec3 direction = layout.gravity.airGravity(center.x, center.y, center.z);
		if (direction == null || !this.level().noCollision(this, this.getBoundingBox().expandTowards(direction.scale(EDGE_GRAVITY_GROUND_GAP)))) {
			return;
		}
		double gravity = this.cubism$vanillaDownGravity;
		this.setDeltaMovement(this.getDeltaMovement().add(gravity * direction.x * 0.91, gravity * (direction.y + 1.0) * 0.98, gravity * direction.z * 0.91));
	}
}
