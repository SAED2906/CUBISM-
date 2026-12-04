package dev.cubism.client.render;

import net.minecraft.client.multiplayer.ClientLevel;
import org.jspecify.annotations.Nullable;

/** Gives the meshes and entities one frame timestamp, with gradual server clock corrections. */
public final class EndOrbitClock {
	private static @Nullable ClientLevel level;
	private static double tick;
	private static double step = 1;
	private static double frame;

	private EndOrbitClock() {}

	public static void tick(@Nullable ClientLevel current, boolean paused) {
		if (level != current) {
			reset(current);
		} else if (current != null && !paused) {
			tick += step;
			step = 1 + Math.clamp((current.getGameTime() - tick) * 0.125, -0.25, 0.25);
		}
	}

	public static void capture(ClientLevel current, float partialTick) {
		if (level != current) {
			reset(current);
		}
		frame = tick + partialTick * step;
	}

	public static double frame() {
		return frame;
	}

	private static void reset(@Nullable ClientLevel current) {
		level = current;
		tick = current == null ? 0 : current.getGameTime();
		step = 1;
		frame = tick;
	}
}
