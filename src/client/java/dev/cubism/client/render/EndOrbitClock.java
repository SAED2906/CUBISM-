package dev.cubism.client.render;

import dev.cubism.cube.SeamLayout;
import dev.cubism.end.EndPillarGrids;
import dev.cubism.end.EndPlanet;
import dev.cubism.end.OrbitalCrystal;
import dev.cubism.end.OrbitalPillars;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.phys.Vec3;

/** One simulation phase for the pillar mesh, crystal models, and beams in a rendered frame. */
public final class EndOrbitClock {
	private static long frame;

	private EndOrbitClock() {}

	public static void capture(ClientLevel level) {
		frame = level == null ? 0 : level.getGameTime();
	}

	public static long frame() {
		return frame;
	}

	public static int crystalSlot(EndCrystal crystal) {
		int slot = ((OrbitalCrystal) crystal).cubism$orbitalSlot();
		if (slot < 0 || slot >= EndPillarGrids.COUNT) return -1;
		var grid = SeamLayout.of(crystal);
		return grid != null && grid.gridId().equals(EndPlanet.ID) ? slot : -1;
	}

	public static Vec3 crystalPosition(EndCrystal crystal, float partialTick) {
		int slot = crystalSlot(crystal);
		return slot < 0 ? crystal.getPosition(partialTick) : OrbitalPillars.position(SeamLayout.of(crystal), slot, frame);
	}
}
