package dev.cubism.worldgen;

import com.mojang.serialization.Codec;
import dev.cubism.cube.SeamLayout;
import dev.cubism.cube.IceShelfTerrain;
import dev.cubism.cube.HollowTerrain;
import dev.cubism.cube.TerminusTerrain;
import dev.cubism.cube.MarsTerrain;
import net.minecraft.core.registries.BuiltInRegistries;
import dev.cubism.network.CubeNetworking;
import java.nio.ByteBuffer;
import java.util.BitSet;
import java.util.HashMap;
import java.util.Map;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/** Surface samples from real chunks, in the same body-local lattice as the generator's planet map. */
public final class PlanetSurvey extends SavedData {
	private static final Codec<Map<Identifier, ByteBuffer>> CODEC = Codec.unboundedMap(Identifier.CODEC, Codec.BYTE_BUFFER);
	private static final SavedDataType<PlanetSurvey> TYPE = new SavedDataType<>(
		Identifier.fromNamespaceAndPath("cubism", "planet_survey"), PlanetSurvey::new,
		CODEC.xmap(PlanetSurvey::new, PlanetSurvey::encode), DataFixTypes.SAVED_DATA_COMMAND_STORAGE
	);
	private final Map<Identifier, byte[]> maps = new HashMap<>();
	private final Map<Identifier, BitSet> dirty = new HashMap<>();

	private PlanetSurvey() {}

	private PlanetSurvey(Map<Identifier, ByteBuffer> saved) {
		saved.forEach((id, samples) -> {
			ByteBuffer input = samples.duplicate();
			if (input.remaining() == PlanetMap.MAP_BYTES) {
				byte[] map = new byte[PlanetMap.MAP_BYTES];
				input.get(map);
				this.maps.put(id, map);
			}
		});
	}

	private Map<Identifier, ByteBuffer> encode() {
		Map<Identifier, ByteBuffer> saved = new HashMap<>();
		this.maps.forEach((id, samples) -> saved.put(id, ByteBuffer.wrap(samples.clone())));
		return saved;
	}

	private static PlanetSurvey get(ServerLevel level) {
		return level.getDataStorage().computeIfAbsent(TYPE);
	}

	public static byte[] snapshot(ServerLevel level, Identifier id, byte[] baseline) {
		byte[] override = get(level).maps.get(id);
		if (override == null) {
			return baseline;
		}
		byte[] snapshot = baseline.clone();
		boolean moon = MoonDust.MOON.equals(id);
		for (int offset = 0; offset < override.length; offset += PlanetMap.BYTES_PER_NODE) {
			if ((override[offset + 5] & PlanetMap.SURVEYED) != 0 && (baseline[offset + 5] & PlanetMap.OPEN) == 0) {
				System.arraycopy(override, offset, snapshot, offset, PlanetMap.BYTES_PER_NODE);
				if (moon && legacyLunarColor(override, offset)) {
					System.arraycopy(baseline, offset + 2, snapshot, offset + 2, 3);
				}
			}
		}
		return snapshot;
	}

	private static boolean legacyLunarColor(byte[] survey, int offset) {
		int color = (survey[offset + 2] & 255) << 16 | (survey[offset + 3] & 255) << 8 | (survey[offset + 4] & 255);
		// Older surveys store the End Stone map colour or one of two fixed dust shades.
		return color == Blocks.END_STONE.defaultMapColor().col || color == 0xB5B0A8 || color == 0x73716F;
	}

	public static void blockChanged(ServerLevel level, LevelChunk chunk, BlockPos pos) {
		SeamLayout grid = SeamLayout.at(level, pos);
		if (level.dimension() != Level.OVERWORLD || grid == null || !grid.inRegion(pos.getX(), pos.getZ())) {
			return;
		}
		int face = grid.faceIndexAt(pos.getX());
		int localX = pos.getX() - grid.offsetX(face);
		int u = node(grid.radius, localX);
		int v = node(grid.radius, pos.getZ());
		if (u >= 0 && v >= 0) {
			get(level).sample(level, chunk, grid, face, u, v, pos.getX(), pos.getZ());
		}
	}

	/** Imports terrain and older player builds when their saved chunks load. */
	public static void chunkLoaded(ServerLevel level, LevelChunk chunk) {
		if (level.dimension() != Level.OVERWORLD) {
			return;
		}
		int minX = chunk.getPos().getMinBlockX();
		int minZ = chunk.getPos().getMinBlockZ();
		SeamLayout grid = SeamLayout.at(level, minX + 8, minZ + 8);
		if (grid == null || !grid.inRegion(minX + 8, minZ + 8)) {
			return;
		}
		int face = grid.faceIndexAt(minX + 8);
		int origin = grid.offsetX(face);
		if (minX + 15 < origin - grid.radius || minX > origin + grid.radius
			|| minZ + 15 < -grid.radius || minZ > grid.radius) {
			return;
		}
		PlanetSurvey survey = get(level);
		for (int u = lowerNode(grid.radius, minX - origin); u < PlanetMap.NODES; u++) {
			int x = origin + PlanetMap.sampleCoordinate(grid.radius, u);
			if (x > minX + 15) {
				break;
			}
			for (int v = lowerNode(grid.radius, minZ); v < PlanetMap.NODES; v++) {
				int z = PlanetMap.sampleCoordinate(grid.radius, v);
				if (z > minZ + 15) {
					break;
				}
				survey.sample(level, chunk, grid, face, u, v, x, z);
			}
		}
	}

	private static int lowerNode(int radius, int coordinate) {
		return Math.max(0, (int) Math.ceil((coordinate - 0.5 + radius) * PlanetMap.CELLS / (2.0 * radius)));
	}

	private static int node(int radius, int coordinate) {
		int index = lowerNode(radius, coordinate);
		return index < PlanetMap.NODES && coordinate == PlanetMap.sampleCoordinate(radius, index) ? index : -1;
	}

	private void sample(ServerLevel level, LevelChunk chunk, SeamLayout grid, int face, int u, int v, int x, int z) {
		int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15);
		BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(x, y, z);
		MapColor color = MapColor.NONE;
		while (pos.getY() >= level.getMinY()) {
			color = chunk.getBlockState(pos).getMapColor(level, pos);
			if (color != MapColor.NONE) {
				break;
			}
			pos.setY(pos.getY() - 1);
		}
		int height = y + 1 - grid.surfaceY;
		Biome biome = chunk.getNoiseBiome(x >> 2, pos.getY() >> 2, z >> 2).value();
		var terrain = grid.planetTerrain();
		boolean iceShelf = terrain != null && terrain.iceShelf().isPresent();
		// The orbital mesh projects the rounded edges into the corners of each face. A storage column
		// there can miss the entire body, even if its projected mesh node is over solid ice or water.
		if (color == MapColor.NONE && (HollowTerrain.hasMass(grid)
			|| (iceShelf || TerminusTerrain.isTerminus(grid)) && grid.inRoundedEdgeBand(x, z))) {
			return;
		}
		boolean cold = !iceShelf && grid.hasAtmosphere() && biome.getPrecipitationAt(pos, level.getSeaLevel()) == Biome.Precipitation.SNOW;
		var surface = chunk.getBlockState(pos);
		boolean lunarSurface = MoonDust.MOON.equals(grid.gridId()) && (MoonDust.isDust(surface) || surface.is(Blocks.END_STONE));
		boolean martianSand = MarsTerrain.isMars(grid)
			&& BuiltInRegistries.BLOCK.getKey(surface.getBlock()).equals(Identifier.fromNamespaceAndPath("cubism", "martian_sand"));
		int rgb = martianSand ? MarsTerrain.color(face, x - grid.offsetX(face), z, grid.radius)
			: lunarSurface ? LunarSurface.orbitalColor(LunarSurface.light(grid, x, z))
			: MoonDust.isDust(surface) ? MoonDust.mapColor(biome, x, z)
			: color == MapColor.NONE ? 0x292929
			: color == MapColor.WATER ? (iceShelf ? IceShelfTerrain.OCEAN_COLOR : PlanetMap.waterTint(biome))
			: iceShelf && surface.is(Blocks.BLUE_ICE) ? IceShelfTerrain.RIDGE_COLOR
			: iceShelf && surface.is(Blocks.PACKED_ICE) ? IceShelfTerrain.ICE_COLOR
			: iceShelf && color == MapColor.SNOW ? IceShelfTerrain.SNOW_COLOR
			: color == MapColor.SNOW ? PlanetMap.snowTint()
			: color == MapColor.GRASS ? biome.getGrassColor(x, z) & 0xFFFFFF
			: color.col;
		byte flags = (byte) (PlanetMap.SURVEYED | (cold ? 1 : 0));
		int index = (face * PlanetMap.NODES + u) * PlanetMap.NODES + v;
		Identifier id = grid.gridId();
		byte[] map = this.maps.computeIfAbsent(id, key -> new byte[PlanetMap.MAP_BYTES]);
		int offset = index * PlanetMap.BYTES_PER_NODE;
		if (map[offset] == (byte) (height >> 8) && map[offset + 1] == (byte) height && map[offset + 2] == (byte) (rgb >> 16)
			&& map[offset + 3] == (byte) (rgb >> 8) && map[offset + 4] == (byte) rgb && map[offset + 5] == flags) {
			return;
		}
		map[offset] = (byte) (height >> 8);
		map[offset + 1] = (byte) height;
		map[offset + 2] = (byte) (rgb >> 16);
		map[offset + 3] = (byte) (rgb >> 8);
		map[offset + 4] = (byte) rgb;
		map[offset + 5] = flags;
		this.dirty.computeIfAbsent(id, key -> new BitSet(PlanetMap.NODE_COUNT)).set(index);
		this.setDirty();
	}

	/** Coalesces changes in the same column and sends them to observers anywhere in the Overworld. */
	public static void flush(ServerLevel level) {
		if (level.dimension() != Level.OVERWORLD || level.getGameTime() % 10 != 0 || SeamLayout.of(level) == null) {
			return;
		}
		PlanetSurvey survey = get(level);
		survey.dirty.forEach((id, indices) -> {
			ByteBuffer changes = ByteBuffer.allocate(indices.cardinality() * PlanetMap.PATCH_BYTES);
			byte[] map = survey.maps.get(id);
			for (int i = indices.nextSetBit(0); i >= 0; i = indices.nextSetBit(i + 1)) {
				changes.putInt(i).put(map, i * PlanetMap.BYTES_PER_NODE, PlanetMap.BYTES_PER_NODE);
			}
			CubeNetworking.PlanetPatchPayload payload = new CubeNetworking.PlanetPatchPayload(id, changes.array());
			// All connected clients hold the Overworld map, including players returning from the Nether.
			for (var player : level.getServer().getPlayerList().getPlayers()) {
				if (ServerPlayNetworking.canSend(player, CubeNetworking.PlanetPatchPayload.TYPE)) {
					ServerPlayNetworking.send(player, payload);
				}
			}
		});
		survey.dirty.clear();
	}
}
