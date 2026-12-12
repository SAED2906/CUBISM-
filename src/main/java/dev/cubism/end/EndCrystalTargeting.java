package dev.cubism.end;

import dev.cubism.cube.SeamLayout;
import dev.cubism.seam.SeamInteraction;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

public final class EndCrystalTargeting {
	private EndCrystalTargeting() {}

	public static boolean isOrbital(Entity entity) {
		return entity instanceof EndCrystal && ((OrbitalCrystal) entity).cubism$orbitalSlot() >= 0;
	}

	/** Clips in the common north chart, then returns the hit point in the attacker's chart. */
	public static List<EntityHitResult> hits(Level level, Entity source, Vec3 from, Vec3 to, Predicate<Entity> accepts,
		double margin, boolean allowInside, ClipContext.Block blocks) {
		SeamLayout layout = SeamLayout.of(source);
		int face = layout == null || !layout.gridId().equals(EndPlanet.ID) ? -1 : SeamInteraction.regionFace(layout, from.x, from.z);
		if (face < 0) {
			return List.of();
		}
		int[] north = layout.motion(face, 0);
		Vec3 start = SeamInteraction.move(north, from);
		Vec3 end = SeamInteraction.move(north, to);
		AABB search = new AABB(start, end).inflate(2.0 + margin);
		if (!search.intersects(new AABB(EndPlanet.origin(layout)).inflate(EndPillarGrids.ORBIT_RADIUS + 8, 128, EndPillarGrids.ORBIT_RADIUS + 8))) {
			return List.of();
		}
		List<EndCrystal> crystals = level.getEntitiesOfClass(EndCrystal.class, search,
			crystal -> crystal != source && isOrbital(crystal) && accepts.test(crystal));
		if (crystals.isEmpty()) {
			return List.of();
		}
		int[] back = layout.motion(0, face);
		List<EntityHitResult> hits = new ArrayList<>();
		for (EndCrystal crystal : crystals) {
			int slot = ((OrbitalCrystal) crystal).cubism$orbitalSlot();
			Vec3 centre = OrbitalPillars.position(layout, slot, level.getGameTime());
			AABB bounds = crystal.getBoundingBox().move(centre.subtract(crystal.position())).inflate(margin);
			Vec3 point = allowInside && bounds.contains(start) ? start : bounds.clip(start, end).orElse(null);
			if (point == null) {
				continue;
			}
			Vec3 shown = SeamInteraction.move(back, point);
			// The terrain lives across several charts as well. An intervening solid block still stops the attack.
			if (SeamInteraction.clip(level, layout, new ClipContext(from, shown, blocks, ClipContext.Fluid.NONE, source))
				.getType() == HitResult.Type.MISS) {
				hits.add(new EntityHitResult(crystal, shown));
			}
		}
		hits.sort(Comparator.comparingDouble(hit -> hit.getLocation().distanceToSqr(from)));
		return hits;
	}
}
