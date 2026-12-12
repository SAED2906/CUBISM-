package dev.cubism.extended;

import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;

/** Checks the classpath before Cubism's entrypoints resolve the Extended classes. */
public final class UpstreamCompatibility implements PreLaunchEntrypoint {
	@Override
	public void onPreLaunch() {
		var addon = FabricLoader.getInstance().getModContainer("celestial_cubism").orElseThrow();
		// Fabric 0.20 loads released mods in ID order, so celestial_cubism precedes cubism.
		for (String name : new String[] {"dev/cubism/CubismMod.class", "cubism.mixins.json"}) {
			try (var selected = getClass().getClassLoader().getResourceAsStream(name)) {
				var expected = addon.findPath(name);
				if (expected.isEmpty() || selected == null
					|| !Arrays.equals(selected.readAllBytes(), Files.readAllBytes(expected.get()))) {
					throw new IllegalStateException("Celestial Cubism could not load its changes. Use the packaged Celestial Cubism JAR "
						+ "with the original Cubism release shown in the add-on's dependencies.");
				}
			} catch (IOException error) {
				throw new IllegalStateException("Celestial Cubism could not verify " + name, error);
			}
		}
	}
}
