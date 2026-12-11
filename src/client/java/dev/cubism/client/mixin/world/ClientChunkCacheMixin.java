package dev.cubism.client.mixin.world;

import dev.cubism.client.debug.LoadTraceClient;
import dev.cubism.client.SeamChunkStorageAccess;
import dev.cubism.client.SeamClient;
import dev.cubism.client.render.SeamTerrainRenderer;
import dev.cubism.cube.SeamLayout;
import net.minecraft.client.multiplayer.ClientChunkCache;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.lang.invoke.MethodHandles;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Keeps the chunks of neighbor faces that the server sends across seams. They lie outside the square around the
 * player that vanilla stores, so vanilla would ignore them.
 */
@Mixin(ClientChunkCache.class)
public abstract class ClientChunkCacheMixin {
	@Shadow @Final ClientLevel level;

	// Section compile workers read chunks while the client thread adds and drops them. Keyed by cubism$key.
	@Unique private final Map<Long, LevelChunk> seamChunks = new ConcurrentHashMap<>();
	// A copy of the range of the private vanilla storage: its center, and its radius from calculateStorageRange.
	@Unique private volatile int centerX;
	@Unique private volatile int centerZ;
	@Unique private volatile int storageRadius;

	/**
	 * The map key of a packed chunk position. Long.hashCode of a packed position is x ^ z: chunks in a 64 by 64 area
	 * share 64 hash values. The map bins turned into trees, and each lookup used reflection (#19). The mix is bijective.
	 */
	@Unique
	private static Long cubism$key(long pos) {
		return it.unimi.dsi.fastutil.HashCommon.mix(pos);
	}

	@Inject(method = "<init>", at = @At("TAIL"))
	private void cubism$initRange(ClientLevel level, int serverChunkRadius, CallbackInfo ci) {
		this.storageRadius = Math.max(2, serverChunkRadius) + 3;
		SeamClient.serverViewRadius = serverChunkRadius;
	}

	@Inject(method = "updateViewRadius", at = @At("HEAD"))
	private void cubism$detachOnResize(int viewRange, CallbackInfo ci) {
		int radius = Math.max(2, viewRange) + 3;
		if (radius < this.storageRadius && SeamClient.layout != null) {
			this.cubism$detach(this.cubism$storage(), this.centerX, this.centerZ, radius);
		}
	}

	@Inject(method = "updateViewRadius", at = @At("TAIL"))
	private void cubism$updateRadius(int viewRange, CallbackInfo ci) {
		this.storageRadius = Math.max(2, viewRange) + 3;
		SeamClient.serverViewRadius = viewRange;
		if (SeamClient.layout != null && !this.seamChunks.isEmpty()) {
			this.cubism$attach(this.cubism$storage());
		}
	}

	/**
	 * Moves chunks between the two stores when the center moves, as on a teleport or a walk across a region. The
	 * server sends each chunk once, so a chunk that stayed in the wrong store would be lost until it is sent again.
	 */
	@Inject(method = "updateViewCenter", at = @At("HEAD"))
	private void cubism$moveChunksOnRecenter(int x, int z, CallbackInfo ci) {
		this.centerX = x;
		this.centerZ = z;
		SeamClient.viewCenterX = x;
		SeamClient.viewCenterZ = z;
		var grid = SeamLayout.at(this.level, (x << 4) + 8, (z << 4) + 8);
		if (grid != SeamClient.layout) {
			SeamTerrainRenderer.clear();
			SeamClient.layout = grid;
			this.seamChunks.values().forEach(chunk -> SeamTerrainRenderer.loaded(chunk.getPos()));
		}
		if (grid == null) {
			return;
		}
		SeamChunkStorageAccess access = this.cubism$storage();
		this.cubism$detach(access, x, z, this.storageRadius);
		this.cubism$attach(access);
	}

	@Unique
	private void cubism$detach(SeamChunkStorageAccess access, int x, int z, int radius) {
		for (int index = 0; index < access.cubism$slotCount(); index++) {
			LevelChunk chunk = access.cubism$detachIfSeam(index, x, z, radius);
			if (chunk != null) {
				LoadTraceClient.count("chunk.toSeam");
				this.seamChunks.put(cubism$key(chunk.getPos().toLong()), chunk);
				SeamTerrainRenderer.loaded(chunk.getPos());
			}
		}
	}

	@Unique
	private void cubism$attach(SeamChunkStorageAccess access) {
		var iterator = this.seamChunks.values().iterator();
		while (iterator.hasNext()) {
			LevelChunk chunk = iterator.next();
			ChunkPos pos = chunk.getPos();
			if (!this.cubism$isSeamChunk(pos.x, pos.z)) {
				iterator.remove();
				LoadTraceClient.count("chunk.toVanilla");
				SeamTerrainRenderer.unloaded(pos);
				access.cubism$attach(chunk);
				this.level.onChunkLoaded(pos);
			}
		}
	}

	/**
	 * The storage class is private, so neither a shadow nor a MixinExtras handler can name its type. This code runs
	 * in ClientChunkCache after the merge, so its lookup has private access.
	 */
	@Unique
	private SeamChunkStorageAccess cubism$storage() {
		try {
			Class<?> type = Class.forName("net.minecraft.client.multiplayer.ClientChunkCache$Storage");
			return (SeamChunkStorageAccess) MethodHandles.lookup().findGetter(ClientChunkCache.class, "storage", type).invoke((ClientChunkCache) (Object) this);
		} catch (Throwable e) {
			throw new IllegalStateException("Could not read the client chunk storage", e);
		}
	}

	@Unique
	private boolean cubism$isSeamChunk(int chunkX, int chunkZ) {
		return SeamClient.isSeamChunk(chunkX, chunkZ, this.centerX, this.centerZ, this.storageRadius);
	}

	@Inject(method = "replaceWithPacketData", at = @At("HEAD"), cancellable = true)
	private void cubism$storeSeamChunk(int chunkX, int chunkZ, FriendlyByteBuf buffer, CompoundTag heightmaps,
		Consumer<ClientboundLevelChunkPacketData.BlockEntityTagOutput> blockEntities, CallbackInfoReturnable<LevelChunk> cir) {
		if (!this.cubism$isSeamChunk(chunkX, chunkZ)) {
			return;
		}
		ChunkPos pos = new ChunkPos(chunkX, chunkZ);
		LoadTraceClient.count("packet.seamStore");
		LevelChunk chunk = this.seamChunks.get(cubism$key(pos.toLong()));
		if (chunk == null) {
			chunk = new LevelChunk(this.level, pos);
		}
		chunk.replaceWithPacketData(buffer, heightmaps, blockEntities);
		this.seamChunks.put(cubism$key(pos.toLong()), chunk);
		this.level.onChunkLoaded(pos);
		NeoForge.EVENT_BUS.post(new ChunkEvent.Load(chunk, false));
		if (SeamClient.SODIUM) {
			dev.cubism.client.compat.sodium.SodiumLink.blockData(this.level, chunkX, chunkZ);
		}
		SeamTerrainRenderer.loaded(pos);
		SeamTerrainRenderer.markAcrossSeamsDirty(this.level, pos);
		cir.setReturnValue(chunk);
	}

	@Inject(method = "replaceWithPacketData", at = @At("RETURN"))
	private void cubism$remeshAcrossSeams(int chunkX, int chunkZ, FriendlyByteBuf buffer, CompoundTag heightmaps,
		Consumer<ClientboundLevelChunkPacketData.BlockEntityTagOutput> blockEntities, CallbackInfoReturnable<LevelChunk> cir) {
		SeamTerrainRenderer.markAcrossSeamsDirty(this.level, new ChunkPos(chunkX, chunkZ));
	}

	@Inject(method = "replaceBiomes", at = @At("HEAD"), cancellable = true)
	private void cubism$replaceSeamBiomes(int x, int z, FriendlyByteBuf buffer, CallbackInfo ci) {
		if (this.cubism$isSeamChunk(x, z)) {
			LevelChunk chunk = this.seamChunks.get(cubism$key(ChunkPos.asLong(x, z)));
			if (chunk != null) {
				chunk.replaceBiomes(buffer);
			}
			ci.cancel();
		}
	}

	@Inject(method = "getChunk(IILnet/minecraft/world/level/chunk/status/ChunkStatus;Z)Lnet/minecraft/world/level/chunk/LevelChunk;", at = @At("HEAD"), cancellable = true)
	private void cubism$getSeamChunk(int chunkX, int chunkZ, ChunkStatus status, boolean loadOrGenerate, CallbackInfoReturnable<LevelChunk> cir) {
		// Not seamChunks.isEmpty() first: on a ConcurrentHashMap it sums the counters, which cost more than the test.
		if (this.cubism$isSeamChunk(chunkX, chunkZ)) {
			LevelChunk chunk = this.seamChunks.get(cubism$key(ChunkPos.asLong(chunkX, chunkZ)));
			if (chunk != null) {
				cir.setReturnValue(chunk);
			}
		}
	}

	@Inject(method = "drop", at = @At("HEAD"))
	private void cubism$dropSeamChunk(ChunkPos pos, CallbackInfo ci) {
		LevelChunk chunk = this.seamChunks.remove(cubism$key(pos.toLong()));
		LoadTraceClient.count(chunk != null ? "drop.seamStore" : "drop.vanillaStore");
		if (chunk != null) {
			NeoForge.EVENT_BUS.post(new ChunkEvent.Unload(chunk));
			this.level.unload(chunk);
			SeamTerrainRenderer.unloaded(pos);
		}
	}
}
