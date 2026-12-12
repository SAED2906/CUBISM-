package dev.cubism.client.render;

import net.minecraft.client.multiplayer.ClientLevel;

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
}
