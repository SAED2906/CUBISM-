package dev.cubism.client.gui;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import dev.cubism.cube.PlanetDefinition;
import dev.cubism.cube.CelestialWorlds;
import dev.cubism.cube.PlanetCatalog;
import dev.cubism.worldgen.CubeClimate;
import dev.cubism.worldgen.CubeSettings;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.level.biome.BiomeSource;
import java.util.ArrayList;
import java.util.HashSet;
import net.minecraft.resources.Identifier;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.network.chat.Component;

/** Edits the shipped planet definitions as a data pack local to the world being created. */
public final class PlanetEditorScreen extends Screen {
	public static final String PACK = "celestial-cubism-editor.zip";
	private static final String DIRECTORY = "data/cubism/cubism/planets/";
	private static final List<String> BUILT_IN = List.of("mars", "lethe", "cinder", "brine", "hollow", "drift", "terminus", "aureole", "end");
	private static final List<List<Field>> PAGES = List.of(
		List.of(new Field("Display name", "", "display_name", Kind.TEXT), new Field("Seed", "", "seed", Kind.LONG),
			new Field("Gravity", "", "gravity", Kind.DECIMAL), new Field("Body radius", "", "radius", Kind.INTEGER)),
		List.of(new Field("Parent ID", "orbit", "parent", Kind.TEXT), new Field("Orbit radius", "orbit", "radius", Kind.DECIMAL),
			new Field("Earth orbit multiple", "orbit", "earth_orbit_scale", Kind.DECIMAL),
			new Field("Orbit period (ticks)", "orbit", "period_ticks", Kind.INTEGER)),
		List.of(new Field("Air color (hex)", "atmosphere", "color", Kind.COLOR), new Field("Air density", "atmosphere", "density", Kind.DECIMAL),
			new Field("Air height", "atmosphere", "height", Kind.INTEGER), new Field("Clouds (true/false)", "atmosphere", "clouds", Kind.BOOLEAN)),
		List.of(new Field("Inner radius", "rings", "inner_radius", Kind.DECIMAL), new Field("Outer radius", "rings", "outer_radius", Kind.DECIMAL),
			new Field("Tilt (degrees)", "rings", "tilt_degrees", Kind.DECIMAL), new Field("Ring color (hex)", "rings", "color", Kind.COLOR)),
		List.of(new Field("Temperature", "climate", "temperature", Kind.INTEGER),
			new Field("Humidity", "climate", "humidity", Kind.INTEGER),
			new Field("Land / ocean", "climate", "land", Kind.INTEGER),
			new Field("Surface biomes", "climate", "biomes", Kind.BIOMES)),
		List.of(new Field("Starting angle (°)", "orbit", "phase_degrees", Kind.DECIMAL),
			new Field("Inclination (°)", "orbit", "inclination_degrees", Kind.DECIMAL),
			new Field("Eccentricity", "orbit", "eccentricity", Kind.DECIMAL),
			new Field("Rotation (ticks)", "orbit", "rotation_ticks", Kind.INTEGER)),
		List.of(new Field("Inner color (hex)", "rings", "inner_color", Kind.COLOR),
			new Field("Outer color (hex)", "rings", "outer_color", Kind.COLOR),
			new Field("Band opacity", "rings", "opacity", Kind.DECIMAL),
			new Field("Band fill", "rings", "fill", Kind.DECIMAL))
	);
	private static final List<String> TABS = List.of("Body", "Orbit", "Atmosphere", "Rings", "Terrain");
	private static final int TERRAIN_PAGE = 4;
	private static final int ORBIT_SHAPE_PAGE = 5;
	private static final int RING_STYLE_PAGE = 6;

	public interface Host {
		Path cubism$editorPack() throws IOException;
		void cubism$enableEditorPack(Runnable applyCubeSettings) throws IOException;
	}

	private enum Kind { TEXT, INTEGER, LONG, DECIMAL, COLOR, BOOLEAN, BIOMES }
	private record Field(String label, String section, String key, Kind kind) {}

	private final CreateWorldScreen parent;
	private final Screen back;
	private final Runnable applyCubeSettings;
	private final CubeSettings earthSettings;
	private final long worldSeed;
	private final List<String> bodies = new ArrayList<>(BUILT_IN);
	private final Map<String, JsonObject> edits = new LinkedHashMap<>();
	private final Map<String, JsonObject> originals = new LinkedHashMap<>();
	private final Map<Field, EditBox> boxes = new LinkedHashMap<>();
	private int body;
	private int page;
	private int left;
	private int top;
	private String error = "";

	public PlanetEditorScreen(CreateWorldScreen parent, Screen back, Runnable applyCubeSettings, CubeSettings earthSettings, long worldSeed) {
		super(Component.literal("Celestial Cubism · Planet Workshop"));
		this.parent = parent;
		this.back = back;
		this.applyCubeSettings = applyCubeSettings;
		this.earthSettings = earthSettings;
		this.worldSeed = worldSeed;
		try {
			for (String id : BUILT_IN) {
				try (var stream = PlanetEditorScreen.class.getResourceAsStream("/" + path(id))) {
					if (stream == null) throw new IOException("Missing planet definition: " + id);
					try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
						originals.put(id, JsonParser.parseReader(reader).getAsJsonObject());
					}
				}
			}
			Path pack = host().cubism$editorPack();
			if (Files.isRegularFile(pack)) {
				try (var zip = new ZipFile(pack.toFile())) {
					var candidates = new ArrayList<>(BUILT_IN);
					for (int slot = 0; slot < PlanetDefinition.MAX_PLANETS; slot++) candidates.add(customId(slot));
					for (String id : candidates) {
						ZipEntry entry = zip.getEntry(path(id));
						if (entry == null) continue;
						try (var reader = new InputStreamReader(zip.getInputStream(entry), StandardCharsets.UTF_8)) {
							edits.put(id, JsonParser.parseReader(reader).getAsJsonObject());
							if (!BUILT_IN.contains(id)) bodies.add(id);
						}
					}
				}
			}
		} catch (IOException | RuntimeException failure) {
			error = "Could not open planet settings: " + failure.getMessage();
			originals.clear();
		}
	}

	@Override
	protected void init() {
		boxes.clear();
		left = Math.max(6, width / 2 - 149);
		top = Math.max(28, height / 2 - 101);
		button("Back", left, top + 178, 89, this::onClose);
		if (originals.isEmpty()) return;
		button("‹", left, top, 24, () -> switchTo(Math.floorMod(body - 1, bodies.size()), page));
		button("›", left + 274, top, 24, () -> switchTo((body + 1) % bodies.size(), page));
		for (int i = 0; i < TABS.size(); i++) {
			int next = i;
			button(TABS.get(i), left + i * 60, top + 25, 58, () -> switchTo(body, next)).active = i != (page == ORBIT_SHAPE_PAGE ? 1 : page) && (page != RING_STYLE_PAGE || i != 3);
		}
		JsonObject planet = selected();
		button("Add planet", left, top + 48, 73, () -> addBody(false));
		button("Add moon", left + 75, top + 48, 73, () -> addBody(true));
		button("Remove", left + 150, top + 48, 73, this::removeBody).active = !BUILT_IN.contains(bodies.get(body));
		button("3D terrain", left + 225, top + 48, 73, this::previewTerrain).active = supportsClimate(planet);
		boolean editableTerrain = supportsClimate(planet);
		int row = 0;
		for (Field field : PAGES.get(page)) {
			JsonObject section = field.section().isEmpty() ? planet : planet.getAsJsonObject(field.section());
			boolean hasPicker = field.kind() == Kind.COLOR && section != null;
			int y = top + 71 + row++ * 22;
			var box = new EditBox(font, left + 133, y, hasPicker ? 105 : 164, 20, Component.literal(field.label()));
			box.setMaxLength(field.kind() == Kind.BIOMES ? 2048 : 48);
			if (section != null && section.has(field.key())) {
				var value = section.get(field.key());
				box.setValue(switch (field.kind()) {
					case COLOR -> String.format(java.util.Locale.ROOT, "%06X", value.getAsInt());
					case BIOMES -> java.util.stream.StreamSupport.stream(value.getAsJsonArray().spliterator(), false)
						.map(com.google.gson.JsonElement::getAsString).collect(java.util.stream.Collectors.joining(", "));
					default -> value.getAsString();
				});
			}
			box.setEditable((page != TERRAIN_PAGE || editableTerrain)
				&& (!field.key().equals("radius") || !field.section().isEmpty() || !BUILT_IN.contains(bodies.get(body))));
			boxes.put(field, addRenderableWidget(box));
			if (hasPicker) {
				button("Color…", left + 243, y, 54, () -> pickColor(field));
			}
		}
		if (page == 2 || page == 3) {
			String section = page == 2 ? "atmosphere" : "rings";
			button(planet.has(section) ? "Remove " + TABS.get(page) : "Add " + TABS.get(page),
				left + 93, top + 178, 112, () -> toggle(section));
		}
		button("System map", left, top + 201, 89, this::openSystemMap);
		if (page == 3 && planet.has("rings")) {
			var ring = planet.getAsJsonObject("rings");
			boolean physical = ring.has("physical") && ring.get("physical").getAsBoolean();
			button(physical ? "Mineable rocks: on" : "Mineable rocks: off", left + 93, top + 201, 112, () -> {
				if (!capture()) return;
				var edited = selected().deepCopy();
				edited.getAsJsonObject("rings").addProperty("physical", !physical);
				edits.put(bodies.get(body), edited);
				rebuildWidgets();
			});
		}
		if (page == 3 && planet.has("rings") || page == RING_STYLE_PAGE) {
			boolean style = page == RING_STYLE_PAGE;
			button(style ? "Ring dimensions" : "Ring appearance", left + 209, top + 201, 102,
				() -> switchTo(body, style ? 3 : RING_STYLE_PAGE));
		}
		if (page == 1 || page == ORBIT_SHAPE_PAGE) {
			boolean shape = page == ORBIT_SHAPE_PAGE;
			button(shape ? "Distance and period" : "Orbit shape", left + 93, top + 178, 112,
				() -> switchTo(body, shape ? 1 : ORBIT_SHAPE_PAGE));
		}
		if (page == 0 && !planet.has("terrain")) {
			boolean starting = isStartingWorld(planet);
			button(starting ? "Restore Earth spawn" : "Start on this body", left + 93, top + 178, 112, () -> setStartingWorld(starting));
		}
		if (page == TERRAIN_PAGE) {
			if (editableTerrain) {
				var climate = planet.getAsJsonObject("climate");
				boolean poles = climate != null && climate.has("mode") && climate.get("mode").getAsString().equals("poles");
				button(poles ? "Climate: polar" : "Climate: even", left + 93, top + 178, 112, () -> togglePoles(poles));
			} else if (!BUILT_IN.contains(bodies.get(body))) {
				button("Use mixed terrain", left + 93, top + 178, 112, this::useMixedTerrain);
			}
		}
		button("Apply to world", left + 209, top + 178, 89, this::save);
	}

	private Button button(String label, int x, int y, int width, Runnable click) {
		return addRenderableWidget(Button.builder(Component.literal(label), ignored -> click.run()).bounds(x, y, width, 20).build());
	}

	private JsonObject selected() {
		String id = bodies.get(body);
		return edits.getOrDefault(id, originals.get(id));
	}

	private void switchTo(int nextBody, int nextPage) {
		if (!capture()) return;
		body = nextBody;
		page = nextPage;
		rebuildWidgets();
	}

	private static String customId(int slot) {
		return "workshop_" + slot;
	}

	private void addBody(boolean moon) {
		if (!capture()) return;
		var used = new HashSet<Integer>();
		for (String id : bodies) used.add(edits.getOrDefault(id, originals.get(id)).get("storage_slot").getAsInt());
		int slot = 0;
		while (slot < PlanetDefinition.MAX_PLANETS && used.contains(slot)) slot++;
		if (slot == PlanetDefinition.MAX_PLANETS) {
			error = "This system has no free body slots.";
			return;
		}
		String id = customId(slot);
		var planet = new JsonObject();
		planet.addProperty("storage_slot", slot);
		planet.addProperty("radius", moon ? 64 : 128);
		planet.addProperty("display_name", (moon ? "Moon " : "Planet ") + (slot + 1));
		planet.addProperty("gravity_range", 4096);
		planet.addProperty("noise_settings", "minecraft:overworld");
		var biomes = new JsonObject();
		biomes.addProperty("type", moon ? "minecraft:fixed" : "minecraft:multi_noise");
		biomes.addProperty(moon ? "biome" : "preset", moon ? "minecraft:stony_peaks" : "minecraft:overworld");
		planet.add("biome_source", biomes);
		var orbit = new JsonObject();
		orbit.addProperty("parent", moon ? "cubism:" + bodies.get(body) : "minecraft:sun");
		double distance = moon ? 1200.0 + 6.0 * selected().get("radius").getAsInt() + 400.0 * slot : 36000.0 + 3500.0 * slot;
		orbit.addProperty("radius", distance);
		orbit.addProperty("period_ticks", moon ? 72000 + 12000 * slot : 4800000 + 180000 * slot);
		planet.add("orbit", orbit);
		if (!moon) planet.add("atmosphere", new JsonObject());
		edits.put(id, planet);
		bodies.add(id);
		body = bodies.size() - 1;
		page = 0;
		rebuildWidgets();
	}

	private void removeBody() {
		String id = bodies.get(body);
		for (String child : bodies) {
			var orbit = edits.getOrDefault(child, originals.get(child)).getAsJsonObject("orbit");
			if (orbit.has("parent") && orbit.get("parent").getAsString().equals("cubism:" + id)) {
				error = "Move its orbiting moons to another parent before removing this body.";
				return;
			}
		}
		edits.remove(id);
		bodies.remove(body);
		body = Math.min(body, bodies.size() - 1);
		error = "";
		rebuildWidgets();
	}

	private List<CelestialWorlds.Definition> validateSystem() {
		var definitions = new ArrayList<CelestialWorlds.Definition>();
		for (String id : bodies) {
			var planet = edits.getOrDefault(id, originals.get(id));
			var definition = PlanetDefinition.CODEC.parse(JsonOps.INSTANCE, planet).getOrThrow();
			definitions.add(CelestialWorlds.Definition.custom(Identifier.fromNamespaceAndPath("cubism", id), definition));
		}
		return PlanetCatalog.validate(definitions);
	}

	private void openSystemMap() {
		if (!capture()) return;
		try {
			var layout = dev.cubism.cube.SeamLayout.of(earthSettings, validateSystem());
			var current = Identifier.fromNamespaceAndPath("cubism", bodies.get(body));
			minecraft.gui.setScreen(new WorkshopSystemMap(this, layout, current, id -> {
				int index = bodies.indexOf(id.getPath());
				if (id.getNamespace().equals("cubism") && index >= 0) body = index;
			}));
		} catch (RuntimeException failure) {
			error = failure.getMessage();
		}
	}

	private void pickColor(Field field) {
		if (!capture()) return;
		var section = selected().getAsJsonObject(field.section());
		int original = section.has(field.key()) ? section.get(field.key()).getAsInt()
			: field.section().equals("rings") ? section.has("color") ? section.get("color").getAsInt() : 0xDCC9A2 : 0xFFFFFF;
		minecraft.gui.setScreen(new PlanetColorPickerScreen(this, field.label(), original, color -> {
			var planet = selected().deepCopy();
			planet.getAsJsonObject(field.section()).addProperty(field.key(), color);
			edits.put(bodies.get(body), planet);
		}));
	}

	private void previewTerrain() {
		if (!capture()) return;
		var definition = PlanetDefinition.CODEC.parse(JsonOps.INSTANCE, selected()).getOrThrow();
		var id = Identifier.fromNamespaceAndPath("cubism", bodies.get(body));
		minecraft.gui.setScreen(new PlanetTerrainPreviewScreen(this, parent.getUiState().getSettings().worldgenLoadContext(),
			CelestialWorlds.Definition.custom(id, definition), earthSettings, worldSeed));
	}

	private static boolean isStartingWorld(JsonObject planet) {
		return planet.has("starting_world") && planet.get("starting_world").getAsBoolean();
	}

	private void setStartingWorld(boolean restoreEarth) {
		if (!capture()) return;
		String selectedId = bodies.get(body);
		for (String id : bodies) {
			var planet = edits.getOrDefault(id, originals.get(id));
			boolean starting = !restoreEarth && id.equals(selectedId);
			if (isStartingWorld(planet) == starting) continue;
			var edited = planet.deepCopy();
			if (starting) edited.addProperty("starting_world", true);
			else edited.remove("starting_world");
			if (edited.equals(originals.get(id))) edits.remove(id);
			else edits.put(id, edited);
		}
		rebuildWidgets();
	}

	private static boolean supportsClimate(JsonObject planet) {
		return !planet.has("terrain") && planet.getAsJsonObject("biome_source").get("type").getAsString().equals("minecraft:multi_noise");
	}

	private void togglePoles(boolean poles) {
		if (!capture()) return;
		var planet = selected().deepCopy();
		var climate = planet.getAsJsonObject("climate");
		if (climate == null) {
			climate = new JsonObject();
			planet.add("climate", climate);
		}
		climate.addProperty("mode", poles ? "even" : "poles");
		edits.put(bodies.get(body), planet);
		rebuildWidgets();
	}

	private void useMixedTerrain() {
		var planet = selected().deepCopy();
		var source = new JsonObject();
		source.addProperty("type", "minecraft:multi_noise");
		source.addProperty("preset", "minecraft:overworld");
		planet.add("biome_source", source);
		edits.put(bodies.get(body), planet);
		error = "";
		rebuildWidgets();
	}

	private void toggle(String key) {
		JsonObject planet = selected().deepCopy();
		if (planet.has(key)) {
			planet.remove(key);
		} else {
			var section = new JsonObject();
			if (key.equals("rings")) {
				section.addProperty("inner_radius", 2.0);
				section.addProperty("outer_radius", 3.2);
			}
			planet.add(key, section);
		}
		edits.put(bodies.get(body), planet);
		error = "";
		rebuildWidgets();
	}

	private boolean capture() {
		String id = bodies.get(body);
		JsonObject planet = selected().deepCopy();
		try {
			for (var entry : boxes.entrySet()) {
				Field field = entry.getKey();
				String text = entry.getValue().getValue().strip();
				JsonObject section = field.section().isEmpty() ? planet : planet.getAsJsonObject(field.section());
				if (section == null && !text.isEmpty() && field.section().equals("climate")) {
					section = new JsonObject();
					planet.add("climate", section);
				}
				if (section == null) {
					if (text.isEmpty()) continue;
					throw new IllegalArgumentException("Add " + field.section() + " before editing its values.");
				}
				if (text.isEmpty()) {
					section.remove(field.key());
					continue;
				}
				switch (field.kind()) {
					case TEXT -> section.addProperty(field.key(), text);
					case BIOMES -> {
						var biomes = new com.google.gson.JsonArray();
						for (String name : text.split(",", -1)) {
							var biome = Identifier.tryParse(name.strip());
							if (name.isBlank() || biome == null) throw new IllegalArgumentException("Enter comma-separated biome IDs.");
							biomes.add(biome.toString());
						}
						section.add(field.key(), biomes);
					}
					case INTEGER -> section.addProperty(field.key(), Integer.parseInt(text));
					case LONG -> section.addProperty(field.key(), Long.parseLong(text));
					case DECIMAL -> {
						double value = Double.parseDouble(text);
						if (!Double.isFinite(value)) throw new IllegalArgumentException("Enter a finite number.");
						section.addProperty(field.key(), value);
					}
					case COLOR -> {
						String hex = text.startsWith("#") ? text.substring(1) : text;
						if (!hex.matches("[0-9a-fA-F]{6}")) throw new IllegalArgumentException("Enter a six-digit hex color.");
						section.addProperty(field.key(), Integer.parseInt(hex, 16));
					}
					case BOOLEAN -> {
						if (!text.equalsIgnoreCase("true") && !text.equalsIgnoreCase("false"))
							throw new IllegalArgumentException("Clouds must be true or false.");
						section.addProperty(field.key(), Boolean.parseBoolean(text));
					}
				}
			}
			var climate = planet.getAsJsonObject("climate");
			if (climate != null && climate.isEmpty()) planet.remove("climate");
			var definition = PlanetDefinition.CODEC.parse(JsonOps.INSTANCE, planet).getOrThrow();
			if (definition.climate().isPresent()) {
				var registries = parent.getUiState().getSettings().worldgenLoadContext();
				var biomes = BiomeSource.CODEC.parse(RegistryOps.create(JsonOps.INSTANCE, registries), definition.biomeSource()).getOrThrow();
				if (!supportsClimate(planet) || !(biomes instanceof CubeClimate.Source source)) {
					throw new IllegalArgumentException("Terrain settings require a mixed biome source.");
				}
				definition.climate().orElseThrow().settings(source);
			}
			if (!planet.equals(originals.get(id))) edits.put(id, planet);
			else edits.remove(id);
			error = "";
			return true;
		} catch (RuntimeException failure) {
			error = failure.getMessage();
			return false;
		}
	}

	private void save() {
		if (!capture()) return;
		try {
			validateSystem();
			Path pack = host().cubism$editorPack();
			if (edits.isEmpty() && !Files.exists(pack)) {
				onClose();
				return;
			}
			Path temporary = Files.createTempFile(pack.getParent(), ".planet-editor-", ".tmp");
			try {
				try (var zip = new ZipOutputStream(Files.newOutputStream(temporary))) {
					write(zip, "pack.mcmeta", packMetadata());
					for (var entry : edits.entrySet()) write(zip, path(entry.getKey()), entry.getValue().toString());
				}
				Files.move(temporary, pack, java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
			} finally {
				Files.deleteIfExists(temporary);
			}
			host().cubism$enableEditorPack(applyCubeSettings);
		} catch (IOException | RuntimeException failure) {
			error = "Could not apply settings: " + failure.getMessage();
		}
	}

	private static String packMetadata() {
		var version = net.minecraft.SharedConstants.getCurrentVersion().packVersion(net.minecraft.server.packs.PackType.SERVER_DATA);
		var pack = new JsonObject();
		pack.addProperty("description", "Celestial Cubism Planet Workshop");
		var format = new com.google.gson.JsonArray();
		format.add(version.major());
		format.add(version.minor());
		pack.add("min_format", format);
		pack.add("max_format", format.deepCopy());
		var metadata = new JsonObject();
		metadata.add("pack", pack);
		return metadata.toString();
	}

	private Host host() {
		return (Host) parent;
	}

	private static String path(String id) {
		return DIRECTORY + id + ".json";
	}

	private static void write(ZipOutputStream zip, String name, String content) throws IOException {
		zip.putNextEntry(new ZipEntry(name));
		zip.write(content.getBytes(StandardCharsets.UTF_8));
		zip.closeEntry();
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int x, int y, float partialTick) {
		super.extractRenderState(graphics, x, y, partialTick);
		graphics.centeredText(font, title, width / 2, Math.max(8, top - 16), 0xFFFFF3BE);
		if (originals.isEmpty()) {
			graphics.centeredText(font, font.plainSubstrByWidth(error, Math.max(40, width - 14)), width / 2, top + 25, 0xFFFF8484);
			return;
		}
		graphics.centeredText(font, "cubism:" + bodies.get(body), width / 2, top + 6, 0xFFFFFFFF);
		int row = 0;
		for (Field field : boxes.keySet()) {
			graphics.text(font, field.label(), left, top + 77 + row++ * 22, 0xFFB6CEE5);
		}
		String hint = error;
		if (hint.isEmpty()) {
			hint = page == RING_STYLE_PAGE ? "Opacity and fill range from 0 to 1"
				: page != TERRAIN_PAGE ? "Blank optional fields use their defaults"
				: !supportsClimate(selected()) ? "This body uses a fixed terrain profile"
				: "Shifts: −100 to 100 · Separate biome IDs with commas";
		}
		graphics.centeredText(font, font.plainSubstrByWidth(hint, Math.max(40, width - 14)), width / 2, top + 162,
			error.isEmpty() ? 0xFF9DACC1 : 0xFFFF8484);
	}

	@Override
	public void onClose() {
		minecraft.gui.setScreen(back);
	}
}
