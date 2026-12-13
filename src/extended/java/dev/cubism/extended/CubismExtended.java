package dev.cubism.extended;

import dev.cubism.cube.CelestialExtension;
import dev.cubism.cube.CelestialPose;
import dev.cubism.cube.CelestialWorlds;
import dev.cubism.cube.MoonOrbit;
import dev.cubism.cube.PlanetTeleport;
import dev.cubism.cube.SeamLayout;
import dev.cubism.cube.SolarPrimary;
import dev.cubism.end.EndPlanet;
import java.util.List;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.RegisterEvent;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.phys.Vec3;

public final class CubismExtended implements CelestialExtension {
	private static final int EARTH_YEAR = 2_400_000;
	private static final CelestialWorlds.Definition MOON = new CelestialWorlds.Definition(
		"moon", 96, 8, 1_048_576, "lunar_highlands", false, new Vec3(1.0, 0.75, 0.5), 1.0, 48_000);
	private static final SolarPrimary SUN = new SolarPrimary(384, 2048.0, 96.0, dev.cubism.cube.CelestialBody.gravityForRadius(384));

	public static void register(IEventBus bus) {
		PlanetMaterials.register(bus);
		dev.cubism.cube.TerminusTerrain.register(bus);
		bus.addListener((RegisterEvent event) ->
			event.register(Registries.BIOME_SOURCE, helper ->
				helper.register(ResourceLocation.fromNamespaceAndPath("cubism", "lunar_surface"), LunarBiomeSource.CODEC)));
		net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.entity.player.PlayerInteractEvent.RightClickBlock event) -> {
			if (event.getHand() == net.minecraft.world.InteractionHand.MAIN_HAND
				&& event.getEntity() instanceof net.minecraft.server.level.ServerPlayer player
				&& !player.isSpectator() && event.getLevel() instanceof net.minecraft.server.level.ServerLevel level
				&& dev.cubism.cube.Stargate.activate(level, player, event.getPos(), event.getItemStack())) {
				event.setCancellationResult(net.minecraft.world.InteractionResult.SUCCESS);
				event.setCanceled(true);
			}
		});
		MoonOrbit.register();
		PlanetTeleport.register();
		EndPlanet.register();
	}

	@Override
	public List<CelestialWorlds.Definition> companions() {
		return List.of(MOON);
	}

	@Override
	public BiomeSource companionBiomes(SeamLayout grid, HolderLookup.Provider registries) {
		var biomes = registries.lookupOrThrow(Registries.BIOME);
		var highlands = biomes.getOrThrow(MOON.biome());
		var maria = biomes.getOrThrow(ResourceKey.create(Registries.BIOME,
			ResourceLocation.fromNamespaceAndPath("cubism", "lunar_maria")));
		return new LunarBiomeSource(highlands, maria, grid.offsetX(0), grid.spacing, grid.radius);
	}

	@Override
	public CelestialPose homePose(SeamLayout home, double ticks, double solarTicks, double solarRate) {
		return CelestialPose.orbitingEarth(8192.0 + 2.0 * home.stratosphereTop(), ticks, solarTicks, solarRate, EARTH_YEAR);
	}

	@Override
	public SolarPrimary sun() {
		return SUN;
	}
}
