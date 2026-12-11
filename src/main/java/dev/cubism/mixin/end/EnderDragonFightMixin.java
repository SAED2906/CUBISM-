package dev.cubism.mixin.end;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.cubism.end.EndPlanet;
import dev.cubism.end.OrbitalPillars;
import java.util.List;
import java.util.function.Predicate;
import org.spongepowered.asm.mixin.Final;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.boss.enderdragon.EnderDragon;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.end.DragonRespawnAnimation;
import net.minecraft.world.level.dimension.end.EndDragonFight;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.ModifyArg;
import org.spongepowered.asm.mixin.injection.ModifyArgs;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import org.spongepowered.asm.mixin.injection.invoke.arg.Args;

@Mixin(EndDragonFight.class)
public abstract class EnderDragonFightMixin {
	@Shadow @Final private ServerLevel level;
	@Shadow @Final private BlockPos origin;
	@Shadow @Final private ServerBossEvent dragonEvent;
	@Shadow private int crystalsAlive;
	@Shadow private int ticksSinceCrystalsScanned;
	@Shadow protected abstract void setRespawnStage(DragonRespawnAnimation stage);

	@Unique
	private boolean cubism$planetFight() {
		return this.level.dimension() == Level.OVERWORLD && !this.origin.equals(BlockPos.ZERO);
	}

	@Inject(method = "<init>(Lnet/minecraft/server/level/ServerLevel;JLnet/minecraft/world/level/dimension/end/EndDragonFight$Data;Lnet/minecraft/core/BlockPos;)V", at = @At("RETURN"))
	private void cubism$keepSpaceSky(ServerLevel level, long seed, EndDragonFight.Data data, BlockPos origin, CallbackInfo ci) {
		if (this.cubism$planetFight()) {
			// Vanilla's dragon fog disables the entire sky pass, including Cubism's sky.
			this.dragonEvent.setCreateWorldFog(false);
		}
	}

	@ModifyArg(method = "tick", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/server/level/ServerChunkCache;addRegionTicket(Lnet/minecraft/server/level/TicketType;Lnet/minecraft/world/level/ChunkPos;ILjava/lang/Object;)V"), index = 1)
	private ChunkPos cubism$addArenaTicket(ChunkPos original) {
		return this.cubism$planetFight() ? new ChunkPos(this.origin) : original;
	}

	@ModifyArg(method = "tick", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/server/level/ServerChunkCache;removeRegionTicket(Lnet/minecraft/server/level/TicketType;Lnet/minecraft/world/level/ChunkPos;ILjava/lang/Object;)V"), index = 1)
	private ChunkPos cubism$removeArenaTicket(ChunkPos original) {
		return this.cubism$planetFight() ? new ChunkPos(this.origin) : original;
	}

	@ModifyArgs(method = "hasActiveExitPortal",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;getChunk(II)Lnet/minecraft/world/level/chunk/LevelChunk;"))
	private void cubism$scanArena(Args args) {
		if (this.cubism$planetFight()) {
			ChunkPos centre = new ChunkPos(this.origin);
			args.set(0, (int) args.get(0) + centre.x);
			args.set(1, (int) args.get(1) + centre.z);
		}
	}

	@WrapOperation(method = {"scanState", "findOrCreateDragon"},
		at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;getDragons()Ljava/util/List;"))
	private List<? extends EnderDragon> cubism$arenaDragons(ServerLevel level, Operation<List<? extends EnderDragon>> original) {
		List<? extends EnderDragon> dragons = original.call(level);
		if (!this.cubism$planetFight()) {
			return dragons;
		}
		var grid = EndPlanet.grid(level);
		return dragons.stream().filter(dragon -> grid != null && EndPlanet.isArena(grid, dragon.blockPosition())).toList();
	}

	@WrapOperation(method = "updatePlayers", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/server/level/ServerLevel;getPlayers(Ljava/util/function/Predicate;)Ljava/util/List;"))
	private List<ServerPlayer> cubism$playersInEveryHemisphere(ServerLevel level, Predicate<Entity> originalFilter,
		Operation<List<ServerPlayer>> original) {
		var grid = this.cubism$planetFight() ? EndPlanet.grid(level) : null;
		if (grid == null) {
			return original.call(level, originalFilter);
		}
		return original.call(level, (Predicate<Entity>) player -> {
			int face = grid.regionAt(player.getBlockX(), player.getBlockZ());
			return player.isAlive() && face >= 0
				&& grid.cubeOffset(face, player.getX(), player.getY(), player.getZ()).lengthSqr() <= 192.0 * 192.0;
		});
	}

	@Inject(method = "createNewDragon", at = @At("HEAD"))
	private void cubism$firstPillars(CallbackInfoReturnable<EnderDragon> cir) {
		if (this.cubism$planetFight()) {
			OrbitalPillars.initialize(this.level, this.origin);
		}
	}

	@Inject(method = "updateCrystalCount", at = @At("HEAD"), cancellable = true)
	private void cubism$countOrbitingCrystals(CallbackInfo ci) {
		if (this.cubism$planetFight()) {
			this.ticksSinceCrystalsScanned = 0;
			this.crystalsAlive = OrbitalPillars.crystals(this.level, this.origin).size();
			ci.cancel();
		}
	}

	@Inject(method = "onCrystalDestroyed", at = @At("HEAD"), cancellable = true)
	private void cubism$ignoreUnrelatedCrystals(EndCrystal crystal, DamageSource source, CallbackInfo ci) {
		if (this.cubism$planetFight()) {
			var grid = EndPlanet.grid(this.level);
			if (grid == null || !EndPlanet.isArena(grid, crystal.blockPosition())) {
				ci.cancel();
			}
		}
	}

	@Inject(method = "resetSpikeCrystals", at = @At("HEAD"), cancellable = true)
	private void cubism$resetOrbitingCrystals(CallbackInfo ci) {
		if (this.cubism$planetFight()) {
			for (EndCrystal crystal : OrbitalPillars.crystals(this.level, this.origin)) {
				crystal.setBeamTarget(null);
				crystal.setInvulnerable(false);
			}
			ci.cancel();
		}
	}

	@WrapOperation(method = "tick", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/level/dimension/end/DragonRespawnAnimation;tick(Lnet/minecraft/server/level/ServerLevel;Lnet/minecraft/world/level/dimension/end/EndDragonFight;Ljava/util/List;ILnet/minecraft/core/BlockPos;)V"))
	private void cubism$orbitalRespawn(DragonRespawnAnimation stage, ServerLevel level, EndDragonFight fight,
		List<EndCrystal> crystals, int ticks, BlockPos portal, Operation<Void> original) {
		if (!this.cubism$planetFight()) {
			original.call(stage, level, fight, crystals, ticks, portal);
			return;
		}
		BlockPos beam = this.origin.above(EndDragonFight.DRAGON_SPAWN_Y);
		if (stage == DragonRespawnAnimation.START) {
			crystals.forEach(crystal -> crystal.setBeamTarget(beam));
			this.setRespawnStage(DragonRespawnAnimation.PREPARING_TO_SUMMON_PILLARS);
		} else if (stage == DragonRespawnAnimation.PREPARING_TO_SUMMON_PILLARS) {
			if (ticks >= 100) {
				this.setRespawnStage(DragonRespawnAnimation.SUMMONING_PILLARS);
			} else if (ticks % 20 == 0) {
				level.levelEvent(3001, beam, 0);
			}
		} else if (stage == DragonRespawnAnimation.SUMMONING_PILLARS) {
			OrbitalPillars.rebuild(level, this.origin);
			this.setRespawnStage(DragonRespawnAnimation.SUMMONING_DRAGON);
		} else if (stage == DragonRespawnAnimation.SUMMONING_DRAGON && ticks < 100) {
			if (ticks % 20 == 0) {
				level.levelEvent(3001, beam, 0);
			}
		} else {
			original.call(stage, level, fight, crystals, ticks, portal);
		}
	}

	@ModifyArg(method = "spawnNewGateway()V",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/dimension/end/EndDragonFight;spawnNewGateway(Lnet/minecraft/core/BlockPos;)V"))
	private BlockPos cubism$gatewayOnPlanet(BlockPos pos) {
		var grid = this.cubism$planetFight() ? EndPlanet.grid(this.level) : null;
		if (grid == null) {
			return pos;
		}
		double scale = Math.max(16, grid.radius - 12) / 96.0;
		return this.origin.offset((int) Math.round(pos.getX() * scale), pos.getY(), (int) Math.round(pos.getZ() * scale));
	}
}
