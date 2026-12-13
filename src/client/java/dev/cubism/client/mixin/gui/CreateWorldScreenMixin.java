package dev.cubism.client.mixin.gui;

import dev.cubism.client.debug.LoadTraceClient;
import dev.cubism.client.gui.PlanetEditorScreen;
import com.mojang.datafixers.util.Pair;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.function.Consumer;
import net.minecraft.server.packs.repository.PackRepository;
import net.minecraft.world.level.WorldDataConfiguration;
import org.spongepowered.asm.mixin.Shadow;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(CreateWorldScreen.class)
public abstract class CreateWorldScreenMixin implements PlanetEditorScreen.Host {
	@Shadow private Pair<Path, PackRepository> getDataPackSelectionSettings(WorldDataConfiguration configuration) { throw new AssertionError(); }
	@Shadow private void tryApplyNewDataPacks(PackRepository repository, boolean fromExperiments, Consumer<WorldDataConfiguration> done) { throw new AssertionError(); }

	@Override
	public Path cubism$editorPack() throws IOException {
		var screen = (CreateWorldScreen) (Object) this;
		var settings = this.getDataPackSelectionSettings(screen.getUiState().getSettings().dataConfiguration());
		if (settings == null) throw new IOException("The world data-pack directory is unavailable.");
		return settings.getFirst().resolve(PlanetEditorScreen.PACK);
	}

	@Override
	public void cubism$enableEditorPack(Runnable applyCubeSettings) throws IOException {
		var screen = (CreateWorldScreen) (Object) this;
		var settings = this.getDataPackSelectionSettings(screen.getUiState().getSettings().dataConfiguration());
		if (settings == null) throw new IOException("The world data-pack directory is unavailable.");
		var repository = settings.getSecond();
		repository.reload();
		String pack = "file/" + PlanetEditorScreen.PACK;
		if (!repository.getAvailableIds().contains(pack)) throw new IOException("Minecraft could not read the generated planet pack.");
		var selected = new ArrayList<>(repository.getSelectedIds());
		selected.remove(pack);
		selected.add(pack);
		repository.setSelected(selected);
		applyCubeSettings.run();
		this.tryApplyNewDataPacks(repository, true, config -> net.minecraft.client.Minecraft.getInstance().gui.setScreen(screen));
	}

	@Inject(method = "onCreate", at = @At("HEAD"))
	private void cubism$beginTrace(CallbackInfo ci) {
		LoadTraceClient.begin("Create World clicked");
	}
}
