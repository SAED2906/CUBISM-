package dev.cubism.worldgen;

import com.mojang.serialization.JsonOps;
import dev.cubism.cube.PlanetDefinition;
import dev.cubism.cube.SeamLayout;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Objects;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;
import org.jspecify.annotations.Nullable;
import org.slf4j.LoggerFactory;

/** Keeps the seed-only orbital map across restarts. Player surveys are stored and applied separately. */
record PlanetMapCache(Path file, String identity) {
	private static final int FORMAT = 1;

	static @Nullable PlanetMapCache forWorld(ServerLevel level, SeamLayout layout) {
		var server = level.getServer();
		// Editable packs need a full registry dependency fingerprint. Let them continue to use the live sampler.
		Path packs = server.getWorldPath(LevelResource.DATAPACK_DIR);
		if (Files.isDirectory(packs)) {
			try (var entries = Files.list(packs)) {
				if (entries.findAny().isPresent()) return null;
			} catch (IOException error) {
				return null;
			}
		}
		String mods = FabricLoader.getInstance().getAllMods().stream()
			.map(mod -> mod.getMetadata().getId() + '=' + mod.getMetadata().getVersion().getFriendlyString())
			.sorted().collect(java.util.stream.Collectors.joining(","));
		String activePacks = String.join(",", server.getPackRepository().getSelectedIds());
		var definition = layout.celestialDefinition();
		var cube = CubeSettings.of(level.getChunkSource().getGenerator());
		String settings = cube == null ? "" : CubeSettings.CODEC.encodeStart(JsonOps.INSTANCE, cube).getOrThrow().toString();
		if (definition != null && definition.custom() != null) {
			settings += PlanetDefinition.CODEC.encodeStart(JsonOps.INSTANCE, definition.custom()).getOrThrow().toString();
		}
		String identity = server.getServerVersion() + "|" + mods + "|" + activePacks + "|" + level.getSeed() + "|"
			+ layout.gridId() + "|" + layout.offsetX(0) + "|" + layout.radius + "|" + layout.edgeRounding() + "|" + settings;
		// The file name uses the registered storage address. No path comes from a datapack identifier.
		Path file = server.getWorldPath(LevelResource.ROOT).resolve("cubism-planet-maps").resolve(layout.offsetX(0) + ".bin");
		return new PlanetMapCache(file, identity);
	}

	byte @Nullable [] read() {
		if (!Files.isRegularFile(file)) return null;
		try (var input = new DataInputStream(Files.newInputStream(file))) {
			if (input.readInt() != FORMAT || !Objects.equals(input.readUTF(), identity)) return null;
			byte[] map = input.readNBytes(PlanetMap.MAP_BYTES);
			return map.length == PlanetMap.MAP_BYTES && input.read() == -1 ? map : null;
		} catch (IOException error) {
			return null;
		}
	}

	void save(byte[] map) {
		Path pending = null;
		try {
			Files.createDirectories(file.getParent());
			pending = Files.createTempFile(file.getParent(), "planet-", ".tmp");
			try (var output = new DataOutputStream(Files.newOutputStream(pending))) {
				output.writeInt(FORMAT);
				output.writeUTF(identity);
				output.write(map);
			}
			try {
				Files.move(pending, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
			} catch (AtomicMoveNotSupportedException ignored) {
				Files.move(pending, file, StandardCopyOption.REPLACE_EXISTING);
			}
		} catch (IOException error) {
			LoggerFactory.getLogger("cubism").debug("Could not cache orbital map {}", file, error);
		} finally {
			if (pending != null) {
				try {
					Files.deleteIfExists(pending);
				} catch (IOException ignored) {}
			}
		}
	}
}
