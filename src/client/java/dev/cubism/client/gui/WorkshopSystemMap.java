package dev.cubism.client.gui;

import dev.cubism.cube.PlanetDefinition;
import dev.cubism.cube.SeamLayout;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Animated map of the actual orbital model, using the Workshop's unsaved edits. */
final class WorkshopSystemMap extends Screen {
	private static final int STEPS = 56;
	private final PlanetEditorScreen back;
	private final SeamLayout home;
	private final List<SeamLayout> bodies;
	private final Consumer<Identifier> editBody;
	private int selected;
	private boolean focused;
	private boolean paused;
	private double time;

	WorkshopSystemMap(PlanetEditorScreen back, SeamLayout home, Identifier current, Consumer<Identifier> editBody) {
		super(Component.literal("System map"));
		this.back = back;
		this.home = home;
		this.editBody = editBody;
		var all = new ArrayList<SeamLayout>();
		all.add(home);
		all.addAll(home.grids());
		this.bodies = List.copyOf(all);
		for (int i = 1; i < this.bodies.size(); i++) {
			if (this.bodies.get(i).gridId().equals(current)) this.selected = i;
		}
	}

	@Override
	protected void init() {
		int center = this.width / 2;
		int y = this.height - 49;
		this.addButton("‹", center - 140, y, 22, button -> this.select(-1));
		this.addButton("›", center + 118, y, 22, button -> this.select(1));
		this.addButton(this.paused ? "Play" : "Pause", center - 116, y, 57, button -> {
			this.paused = !this.paused;
			button.setMessage(Component.literal(this.paused ? "Play" : "Pause"));
		});
		this.addButton(this.focused ? "Full system" : "Follow orbit", center - 57, y, 114, button -> {
			this.focused = !this.focused;
			button.setMessage(Component.literal(this.focused ? "Full system" : "Follow orbit"));
		});
		this.addButton("Edit body", center + 59, y, 57, button -> {
			this.editBody.accept(this.bodies.get(this.selected).gridId());
			this.onClose();
		});
		this.addButton("Back to Workshop", center - 65, this.height - 25, 130, button -> this.onClose());
	}

	private void addButton(String text, int x, int y, int width, Button.OnPress press) {
		this.addRenderableWidget(Button.builder(Component.literal(text), press).bounds(x, y, width, 20).build());
	}

	private void select(int direction) {
		this.selected = Math.floorMod(this.selected + direction, this.bodies.size());
	}

	@Override
	public void tick() {
		if (!this.paused) this.time += 1200.0;
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		super.extractRenderState(graphics, mouseX, mouseY, partialTick);
		var body = this.bodies.get(this.selected);
		var parent = this.parent(body);
		double now = this.time + (this.paused ? 0.0 : partialTick * 1200.0);
		Vec3 anchor = parent == null ? Vec3.ZERO : parent.pose(now).center();
		Vec3 origin = this.focused ? anchor : Vec3.ZERO;
		Vec3 position = body.pose(now).center();
		double range = this.focused ? Math.max(1.0, this.orbitExtent(body, Math.max(1.0, position.distanceTo(anchor))))
			: this.bodies.stream().mapToDouble(grid -> grid.pose(now).center().length()).max().orElse(1.0);
		int centerX = this.width / 2, centerY = (this.height - 19) / 2;
		int size = Math.max(12, Math.min(this.width / 2 - 22, this.height / 2 - 53));
		graphics.fill(8, 40, this.width - 8, this.height - 54, 0xDE0A1422);
		graphics.centeredText(this.font, this.title, centerX, 9, 0xFFFFF3BE);
		var definition = body.celestialDefinition();
		String name = definition == null ? "Earth" : definition.custom() == null ? definition.name()
			: definition.custom().displayName().orElse(definition.name());
		String details = name + "  ·  r " + body.radius + " blocks  ·  " + Math.round(position.distanceTo(anchor)) + " blocks from parent";
		graphics.centeredText(this.font, this.font.plainSubstrByWidth(details, this.width - 18), centerX, 25, 0xFFD1E4F6);

		double period = this.period(body);
		for (int i = 0; i < STEPS; i++) {
			double at = now + i * period / STEPS;
			Vec3 relative = body.pose(at).center().subtract(parent == null ? Vec3.ZERO : parent.pose(at).center());
			this.dot(graphics, relative.add(anchor).subtract(origin), range, size, centerX, centerY, 1, 0xFF47718F);
		}
		this.dot(graphics, origin.scale(-1.0), range, size, centerX, centerY, 4, 0xFFFFCE74);
		for (SeamLayout grid : this.bodies) {
			Vec3 relative = grid.pose(now).center().subtract(origin);
			int color = grid == body ? 0xFFFFFFFF : grid == parent ? 0xFF7FE2B0 : 0xFF7EB6F3;
			var gridDefinition = grid.celestialDefinition();
			if (grid != body && grid != parent && gridDefinition != null && gridDefinition.custom() != null) {
				color = gridDefinition.custom().atmosphere().map(a -> 0xFF000000 | a.color()).orElse(0xFFA5ABB5);
			}
			this.dot(graphics, relative, range, size, centerX, centerY, grid == body ? 4 : 2, color);
		}
	}

	private void dot(GuiGraphicsExtractor graphics, Vec3 v, double range, int size, int cx, int cy, int half, int color) {
		int x = cx + (int) Math.round(v.x * size / range);
		int y = cy + (int) Math.round((v.z * 0.8 - v.y * 0.6) * size / range);
		if (x - half < 8 || x + half >= this.width - 8 || y - half < 40 || y + half >= this.height - 54) return;
		graphics.fill(x - half, y - half, x + half + 1, y + half + 1, color);
	}

	private SeamLayout parent(SeamLayout body) {
		var definition = body.celestialDefinition();
		if (definition == null) return null;
		if (definition.custom() == null) return this.home;
		var parent = definition.custom().orbit().parent();
		return parent.equals(PlanetDefinition.Orbit.SUN) ? null : this.home.orbitParent(parent);
	}

	private double period(SeamLayout grid) {
		var def = grid.celestialDefinition();
		if (def != null) return def.orbitalPeriod();
		// One full circle of the home orbit at the speed supplied by the extension.
		Vec3 start = grid.pose(0).center();
		double step = Math.atan2(start.cross(grid.pose(1200).center()).length(), start.dot(grid.pose(1200).center()));
		return step > 0 ? (2.0 * Math.PI * 1200.0) / step : 1.0;
	}

	private double orbitExtent(SeamLayout grid, double currentDistance) {
		var def = grid.celestialDefinition();
		if (def == null || def.custom() == null) return currentDistance;
		var orbit = def.custom().orbit();
		return (orbit.radius() + orbit.earthOrbitScale() * this.home.pose(0).center().length()) * (1.0 + orbit.eccentricity());
	}

	@Override
	public void onClose() {
		minecraft.gui.setScreen(this.back);
	}
}
