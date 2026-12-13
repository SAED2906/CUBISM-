package dev.cubism.extended;

import dev.cubism.cube.CelestialExtension;
import dev.cubism.cube.CelestialPose;
import dev.cubism.cube.CelestialWorlds;
import dev.cubism.cube.MoonOrbit;
import dev.cubism.cube.PlanetTeleport;
import dev.cubism.cube.SeamLayout;
import dev.cubism.cube.SolarPrimary;
import dev.cubism.end.EndPlanet;
import dev.cubism.worldgen.MoonDust;
import dev.cubism.gravity.GravityStone;
import java.util.List;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.creativetab.v1.FabricCreativeModeTab;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.phys.Vec3;

public final class CubismExtended implements CelestialExtension, ModInitializer {
	private static final int EARTH_YEAR = 2_400_000;
	private static final CelestialWorlds.Definition MOON = new CelestialWorlds.Definition(
		"moon", 96, 8, 1_048_576, "lunar_highlands", false, new Vec3(1.0, 0.75, 0.5), 1.0, 48_000);
	private static final SolarPrimary SUN = new SolarPrimary(384, 2048.0, 96.0, dev.cubism.cube.CelestialBody.gravityForRadius(384));

	@Override
	public void onInitialize() {
		var dust = MoonDust.register();
		var gravityStone = GravityStone.register();
		var materials = PlanetMaterials.register();
		Registry.register(BuiltInRegistries.BIOME_SOURCE, Identifier.fromNamespaceAndPath("cubism", "lunar_surface"), LunarBiomeSource.CODEC);
		Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, Identifier.fromNamespaceAndPath("cubism", "celestial"),
			FabricCreativeModeTab.builder().title(Component.translatable("itemGroup.cubism.celestial"))
				.icon(() -> new ItemStack(dust)).displayItems((parameters, output) -> {
					output.accept(dust);
					materials.forEach(output::accept);
					gravityStone.forEach(output::accept);
				}).build());
		net.fabricmc.fabric.api.event.player.UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
			if (hand == net.minecraft.world.InteractionHand.MAIN_HAND && player instanceof net.minecraft.server.level.ServerPlayer serverPlayer
				&& !player.isSpectator() && level instanceof net.minecraft.server.level.ServerLevel serverLevel
				&& dev.cubism.cube.Stargate.activate(serverLevel, serverPlayer, hit.getBlockPos(), player.getItemInHand(hand))) {
				return net.minecraft.world.InteractionResult.SUCCESS;
			}
			return net.minecraft.world.InteractionResult.PASS;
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
			Identifier.fromNamespaceAndPath("cubism", "lunar_maria")));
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
