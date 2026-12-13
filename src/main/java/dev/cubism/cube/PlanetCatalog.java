package dev.cubism.cube;

import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Properties;

public final class PlanetCatalog {
	private static final String DIRECTORY = "cubism/planets";
	private static final String ORBIT_SCALES = "cubism/orbit_scales";
	private static final Codec<Double> ORBIT_SCALE = Codec.doubleRange(0.25, 4.0);
	private static volatile List<CelestialWorlds.Definition> serverPlanets = List.of();

	private PlanetCatalog() {}

	public static List<CelestialWorlds.Definition> serverPlanets() {
		return serverPlanets;
	}

	public static void clear() {
		serverPlanets = List.of();
	}

	public static void load(MinecraftServer server) {
		clear();
		if (CelestialWorlds.EXTENSION == null) {
			return;
		}
		var resources = server.getResourceManager().listResources(DIRECTORY, id -> id.getPath().endsWith(".json"));
		if (resources.size() > PlanetDefinition.MAX_PLANETS) {
			throw new IllegalArgumentException("Cubism Extended supports up to " + PlanetDefinition.MAX_PLANETS + " custom planets per world");
		}
		var orbitScales = new HashMap<ResourceLocation, Double>();
		for (var entry : server.getResourceManager().listResources(ORBIT_SCALES, id -> id.getPath().endsWith(".json")).entrySet()) {
			var id = resourceId(entry.getKey(), ORBIT_SCALES);
			try (var reader = entry.getValue().openAsReader()) {
				orbitScales.put(id, ORBIT_SCALE.parse(JsonOps.INSTANCE, JsonParser.parseReader(reader)).getOrThrow());
			} catch (IOException | RuntimeException error) {
				throw new IllegalArgumentException("Invalid Cubism orbit scale for " + id + ": " + error.getMessage(), error);
			}
		}
		var definitions = new ArrayList<CelestialWorlds.Definition>();
		for (var entry : resources.entrySet().stream().sorted(java.util.Map.Entry.comparingByKey()).toList()) {
			var id = resourceId(entry.getKey(), DIRECTORY);
			try (var reader = entry.getValue().openAsReader()) {
				var settings = PlanetDefinition.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseReader(reader)).getOrThrow();
				Double scale = orbitScales.remove(id);
				if (scale != null) settings = settings.withOrbitScale(scale);
				definitions.add(CelestialWorlds.Definition.custom(id, settings));
			} catch (IOException | RuntimeException error) {
				throw new IllegalArgumentException("Invalid Cubism planet " + id + ": " + error.getMessage(), error);
			}
		}
		if (!orbitScales.isEmpty()) {
			throw new IllegalArgumentException("Cubism orbit scales refer to unknown or fixed-orbit planets: " + orbitScales.keySet());
		}
		List<CelestialWorlds.Definition> planets = validate(definitions);
		rememberStorage(server, planets);
		serverPlanets = planets;
	}

	private static ResourceLocation resourceId(ResourceLocation file, String directory) {
		return ResourceLocation.fromNamespaceAndPath(file.getNamespace(), file.getPath().substring(directory.length() + 1, file.getPath().length() - 5));
	}

	public static List<CelestialWorlds.Definition> validate(List<CelestialWorlds.Definition> custom) {
		var all = new ArrayList<>(CelestialWorlds.COMPANIONS);
		var byId = new HashMap<ResourceLocation, CelestialWorlds.Definition>();
		all.forEach(definition -> byId.put(definition.id(), definition));
		var slots = new HashSet<Integer>();
		boolean hasStartingWorld = false;
		for (var definition : custom) {
			ResourceLocation id = definition.id();
			var settings = java.util.Objects.requireNonNull(definition.custom());
			if (id.equals(PlanetDefinition.Orbit.SUN) || id.equals(PlanetDefinition.Orbit.EARTH)
				|| byId.putIfAbsent(id, definition) != null) {
				throw new IllegalArgumentException("Reserved or duplicate planet ID: " + id);
			}
			if (!slots.add(settings.slot())) {
				throw new IllegalArgumentException("Duplicate planet storage_slot: " + settings.slot());
			}
			if (settings.rounding() >= settings.radius() || settings.gravityRange() <= settings.radius() + 288
				|| (settings.orbit().radius() > 0.0) == (settings.orbit().earthOrbitScale() > 0.0)) {
				throw new IllegalArgumentException("Invalid rounding, gravity range, or orbit radius for planet " + id);
			}
			PhysicalRings.validate(definition);
			if (settings.startingWorld()) {
				if (hasStartingWorld || settings.terrain().isPresent()) {
					throw new IllegalArgumentException("Choose one noise-generated starting world: " + id);
				}
				hasStartingWorld = true;
			}
			settings.terrain().ifPresent(terrain -> {
				for (var crater : terrain.craters()) {
					int reach = (int) Math.ceil(crater.radius() * 1.22);
					if (Math.max(Math.abs(crater.x()), Math.abs(crater.z())) + reach > settings.radius() - settings.rounding()) {
						throw new IllegalArgumentException("Crater crosses the rounded edge of planet " + id);
					}
				}
			});
			all.add(definition);
		}
		for (var definition : custom) {
			var seen = new HashSet<ResourceLocation>();
			var next = definition;
			while (next != null && next.custom() != null) {
				if (!seen.add(next.id())) {
					throw new IllegalArgumentException("Planet orbit cycle involving " + next.id());
				}
				ResourceLocation parent = next.custom().orbit().parent();
				if (parent.equals(PlanetDefinition.Orbit.SUN) || parent.equals(PlanetDefinition.Orbit.EARTH)) {
					break;
				}
				next = byId.get(parent);
				if (next == null) {
					throw new IllegalArgumentException("Unknown orbit parent " + parent + " for " + definition.id());
				}
			}
		}
		return List.copyOf(all);
	}

	private static void rememberStorage(MinecraftServer server, List<CelestialWorlds.Definition> planets) {
		var file = server.getWorldPath(LevelResource.ROOT).resolve("cubism-planets.properties");
		var saved = new Properties();
		try {
			if (Files.exists(file)) {
				try (var input = Files.newInputStream(file)) {
					saved.load(input);
				}
			}
			boolean changed = false;
			for (var planet : planets) {
				if (planet.custom() == null) {
					continue;
				}
				String key = "slot." + planet.custom().slot();
				String value = planet.id() + "," + planet.radius();
				String old = saved.getProperty(key);
				if (old != null && !old.equals(value)) {
					throw new IllegalArgumentException("Planet storage " + key + " is already reserved for " + old);
				}
				for (String previous : saved.stringPropertyNames()) {
					if (!key.equals(previous) && saved.getProperty(previous).startsWith(planet.id() + ",")) {
						throw new IllegalArgumentException("Cannot move saved planet " + planet.id() + " to another storage_slot");
					}
				}
				if (old == null) {
					saved.setProperty(key, value);
					changed = true;
				}
			}
			if (changed) {
				var temp = Files.createTempFile(file.getParent(), "cubism-planets-", ".tmp");
				try {
					try (var output = Files.newOutputStream(temp)) {
						saved.store(output, "Reserved Cubism planet terrain storage");
					}
					Files.move(temp, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
				} finally {
					Files.deleteIfExists(temp);
				}
			}
		} catch (IOException error) {
			throw new IllegalStateException("Unable to store Cubism planet layout for this world", error);
		}
	}
}
