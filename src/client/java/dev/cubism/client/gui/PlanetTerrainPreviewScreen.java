package dev.cubism.client.gui;

import com.mojang.serialization.JsonOps;
import dev.cubism.cube.CelestialWorlds;
import dev.cubism.cube.SeamLayout;
import dev.cubism.worldgen.CubeBiomeMap;
import dev.cubism.worldgen.CubeClimate;
import dev.cubism.worldgen.CubeSettings;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.RegistryOps;
import net.minecraft.resources.ResourceKey;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;

import java.util.concurrent.CompletableFuture;

/** Samples the body's surface climate on a rotating cube without generating chunks. */
final class PlanetTerrainPreviewScreen extends Screen {
	private static final int MAP_CELLS = 24;
	private final PlanetEditorScreen back;
	private final CompletableFuture<CubeBiomeMap> map;
	private volatile boolean closed;
	private CubePreviewWidget preview;

	PlanetTerrainPreviewScreen(PlanetEditorScreen back, HolderLookup.Provider registries, CelestialWorlds.Definition body,
		CubeSettings earth, long worldSeed) {
		super(Component.literal(body.name() + " · Surface biomes"));
		this.back = back;
		this.map = CompletableFuture.supplyAsync(() -> {
			var definition = java.util.Objects.requireNonNull(body.custom());
			var layout = SeamLayout.companion(body, SeamLayout.of(earth));
			var noise = registries.lookupOrThrow(Registries.NOISE_SETTINGS)
				.getOrThrow(ResourceKey.create(Registries.NOISE_SETTINGS, definition.noiseSettings())).value();
			var biomes = (MultiNoiseBiomeSource) BiomeSource.CODEC
				.parse(RegistryOps.create(JsonOps.INSTANCE, registries), definition.biomeSource()).getOrThrow();
			var settings = definition.climate().map(climate -> climate.settings((CubeClimate.Source) biomes)).orElse(CubeSettings.DEFAULT);
			var sampler = new CubeBiomeMap.Sampler(registries.lookupOrThrow(Registries.NOISE), noise, biomes, settings,
				definition.seed().orElse(worldSeed), layout);
			return sampler.sample(MAP_CELLS, null, () -> this.closed);
		}, net.minecraft.util.Util.backgroundExecutor());
	}

	@Override
	protected void init() {
		this.preview = new CubePreviewWidget();
		int size = Math.min(this.width - 16, this.height - 68);
		this.preview.setRectangle(size, size, (this.width - size) / 2, 25 + (this.height - 68 - size) / 2);
		this.preview.setShowDirections(false);
		this.preview.setPlaceholder(Component.literal("Sampling surface biomes…"));
		this.addRenderableWidget(this.preview);
		this.addRenderableWidget(Button.builder(Component.literal("Back to Workshop"), button -> this.onClose())
			.bounds(this.width / 2 - 67, this.height - 32, 134, 20).build());
		this.tick();
	}

	@Override
	public void tick() {
		if (this.map.isCompletedExceptionally()) {
			this.preview.setPlaceholder(Component.literal("Could not sample this biome source"));
		} else if (this.map.isDone()) {
			this.preview.setMap(this.map.getNow(null));
		}
	}

	@Override
	public void extractRenderState(net.minecraft.client.gui.GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
		super.extractRenderState(graphics, mouseX, mouseY, partialTick);
		graphics.centeredText(this.font, this.title, this.width / 2, 12, 0xFFFFF3BE);
	}

	@Override
	public void onClose() {
		this.closed = true;
		minecraft.gui.setScreen(this.back);
	}
}
