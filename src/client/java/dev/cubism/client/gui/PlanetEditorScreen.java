package dev.cubism.client.gui;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import dev.cubism.cube.PlanetDefinition;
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
	private static final List<String> BODIES = List.of("mars", "lethe", "cinder", "brine", "hollow", "drift", "terminus", "aureole", "end");
	private static final List<List<Field>> PAGES = List.of(
		List.of(new Field("Display name", "", "display_name", Kind.TEXT), new Field("Seed", "", "seed", Kind.LONG),
			new Field("Gravity", "", "gravity", Kind.DECIMAL), new Field("Orbit period (ticks)", "orbit", "period_ticks", Kind.INTEGER)),
		List.of(new Field("Air color (hex)", "atmosphere", "color", Kind.COLOR), new Field("Air density", "atmosphere", "density", Kind.DECIMAL),
			new Field("Air height", "atmosphere", "height", Kind.INTEGER), new Field("Clouds (true/false)", "atmosphere", "clouds", Kind.BOOLEAN)),
		List.of(new Field("Inner radius", "rings", "inner_radius", Kind.DECIMAL), new Field("Outer radius", "rings", "outer_radius", Kind.DECIMAL),
			new Field("Tilt (degrees)", "rings", "tilt_degrees", Kind.DECIMAL), new Field("Ring color (hex)", "rings", "color", Kind.COLOR))
	);
	private static final List<String> TABS = List.of("Body", "Atmosphere", "Rings");

	public interface Host {
		Path cubism$editorPack() throws IOException;
		void cubism$enableEditorPack(Runnable applyCubeSettings) throws IOException;
	}

	private enum Kind { TEXT, INTEGER, LONG, DECIMAL, COLOR, BOOLEAN }
	private record Field(String label, String section, String key, Kind kind) {}

	private final CreateWorldScreen parent;
	private final Screen back;
	private final Runnable applyCubeSettings;
	private final Map<String, JsonObject> edits = new LinkedHashMap<>();
	private final Map<String, JsonObject> originals = new LinkedHashMap<>();
	private final Map<Field, EditBox> boxes = new LinkedHashMap<>();
	private int body;
	private int page;
	private int left;
	private int top;
	private String error = "";

	public PlanetEditorScreen(CreateWorldScreen parent, Screen back, Runnable applyCubeSettings) {
		super(Component.literal("Celestial Cubism · Planet Workshop"));
		this.parent = parent;
		this.back = back;
		this.applyCubeSettings = applyCubeSettings;
		try {
			for (String id : BODIES) {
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
					for (String id : BODIES) {
						ZipEntry entry = zip.getEntry(path(id));
						if (entry == null) continue;
						try (var reader = new InputStreamReader(zip.getInputStream(entry), StandardCharsets.UTF_8)) {
							edits.put(id, JsonParser.parseReader(reader).getAsJsonObject());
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
		top = Math.max(28, height / 2 - 88);
		button("Back", left, top + 156, 89, this::onClose);
		if (originals.isEmpty()) return;
		button("‹", left, top, 24, () -> switchTo(Math.floorMod(body - 1, BODIES.size()), page));
		button("›", left + 274, top, 24, () -> switchTo((body + 1) % BODIES.size(), page));
		for (int i = 0; i < TABS.size(); i++) {
			int next = i;
			button(TABS.get(i), left + i * 100, top + 25, 98, () -> switchTo(body, next)).active = i != page;
		}
		JsonObject planet = selected();
		int row = 0;
		for (Field field : PAGES.get(page)) {
			JsonObject section = field.section().isEmpty() ? planet : planet.getAsJsonObject(field.section());
			var box = new EditBox(font, left + 133, top + 49 + row++ * 22, 164, 20, Component.literal(field.label()));
			box.setMaxLength(48);
			if (section != null && section.has(field.key())) {
				var value = section.get(field.key());
				box.setValue(field.kind() == Kind.COLOR ? String.format(java.util.Locale.ROOT, "%06X", value.getAsInt()) : value.getAsString());
			}
			boxes.put(field, addRenderableWidget(box));
		}
		if (page != 0) {
			String section = page == 1 ? "atmosphere" : "rings";
			button(planet.has(section) ? "Remove " + TABS.get(page) : "Add " + TABS.get(page),
				left + 93, top + 156, 112, () -> toggle(section));
		}
		button("Apply to world", left + 209, top + 156, 89, this::save);
	}

	private Button button(String label, int x, int y, int width, Runnable click) {
		return addRenderableWidget(Button.builder(Component.literal(label), ignored -> click.run()).bounds(x, y, width, 20).build());
	}

	private JsonObject selected() {
		String id = BODIES.get(body);
		return edits.getOrDefault(id, originals.get(id));
	}

	private void switchTo(int nextBody, int nextPage) {
		if (!capture()) return;
		body = nextBody;
		page = nextPage;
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
		edits.put(BODIES.get(body), planet);
		error = "";
		rebuildWidgets();
	}

	private boolean capture() {
		String id = BODIES.get(body);
		JsonObject planet = selected().deepCopy();
		try {
			for (var entry : boxes.entrySet()) {
				Field field = entry.getKey();
				String text = entry.getValue().getValue().strip();
				JsonObject section = field.section().isEmpty() ? planet : planet.getAsJsonObject(field.section());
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
					case INTEGER -> section.addProperty(field.key(), Integer.parseInt(text));
					case LONG -> section.addProperty(field.key(), Long.parseLong(text));
					case DECIMAL -> {
						double value = Double.parseDouble(text);
						if (!Double.isFinite(value)) throw new IllegalArgumentException("Enter a finite number.");
						section.addProperty(field.key(), value);
					}
					case COLOR -> section.addProperty(field.key(), Integer.parseInt(text.replaceFirst("^#", ""), 16));
					case BOOLEAN -> {
						if (!text.equalsIgnoreCase("true") && !text.equalsIgnoreCase("false"))
							throw new IllegalArgumentException("Clouds must be true or false.");
						section.addProperty(field.key(), Boolean.parseBoolean(text));
					}
				}
			}
			PlanetDefinition.CODEC.parse(JsonOps.INSTANCE, planet).getOrThrow();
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
		graphics.centeredText(font, BODIES.get(body).toUpperCase(java.util.Locale.ROOT), width / 2, top + 6, 0xFFFFFFFF);
		int row = 0;
		for (Field field : boxes.keySet()) {
			graphics.text(font, field.label(), left, top + 55 + row++ * 22, 0xFFB6CEE5);
		}
		String hint = error.isEmpty() ? "Blank optional fields use their defaults" : error;
		graphics.centeredText(font, font.plainSubstrByWidth(hint, Math.max(40, width - 14)), width / 2, top + 140,
			error.isEmpty() ? 0xFF9DACC1 : 0xFFFF8484);
	}

	@Override
	public void onClose() {
		minecraft.gui.setScreen(back);
	}
}
