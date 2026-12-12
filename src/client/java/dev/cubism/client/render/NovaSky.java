package dev.cubism.client.render;

import dev.cubism.cube.Stargate;
import dev.cubism.network.CubeNetworking;
import java.util.Locale;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.world.level.Level;

public final class NovaSky {
	private static final CubeNetworking.NovaPayload EMPTY = new CubeNetworking.NovaPayload(-1, -1, 0);
	private static CubeNetworking.NovaPayload state = EMPTY;

	private NovaSky() {}

	public static void set(CubeNetworking.NovaPayload payload) {
		state = payload;
	}

	public static void clear() {
		state = EMPTY;
	}

	public static boolean expedition() {
		var level = Minecraft.getInstance().level;
		return level != null && Stargate.destination(level.dimension().identifier());
	}

	private static double time() {
		Minecraft client = Minecraft.getInstance();
		return client.level == null ? 0.0 : client.level.getGameTime() + client.getDeltaTracker().getGameTimeDeltaPartialTick(false);
	}

	/** Successive unit intervals encode swelling, collapse, the held core and the outgoing wave. */
	public static float stellarPhase() {
		if (state.blast() < 0) return state.lastBlast() >= 0 ? 4.0F : 0.0F;
		double remaining = state.blast() - time();
		if (remaining > Stargate.COLLAPSE_TICKS) return phase(0, remaining, Stargate.SWELL_TICKS, Stargate.COLLAPSE_TICKS);
		if (remaining > Stargate.CORE_HOLD_TICKS) return phase(1, remaining, Stargate.COLLAPSE_TICKS, Stargate.CORE_HOLD_TICKS);
		if (remaining > Stargate.SHOCKWAVE_TICKS) return phase(2, remaining, Stargate.CORE_HOLD_TICKS, Stargate.SHOCKWAVE_TICKS);
		return phase(3, remaining, Stargate.SHOCKWAVE_TICKS, 0);
	}

	private static float phase(int start, double remaining, int from, int to) {
		return start + (float) Math.clamp((from - remaining) / (from - to), 0.0, 1.0);
	}

	public static float flash() {
		var level = Minecraft.getInstance().level;
		if (level == null || level.dimension() != Level.OVERWORLD || state.lastBlast() < 0) return 0;
		return (float) Math.clamp(1.0 - (time() - state.lastBlast()) / 44.0, 0, 1);
	}

	public static float remnant() {
		var level = Minecraft.getInstance().level;
		return level != null && level.dimension() == Level.OVERWORLD && state.lastBlast() >= 0
			? 1 + (state.remnantSeed() & 4095) : 0;
	}

	public static int expeditionSeed() {
		return Minecraft.getInstance().level.dimension().identifier().toString().hashCode() & 4095;
	}

	public static void hud(GuiGraphicsExtractor graphics, DeltaTracker delta) {
		boolean away = expedition();
		float phase = away ? stellarPhase() : 0.0F;
		float progress = away ? Math.clamp(phase - 3.0F, 0.0F, 1.0F) : flash();
		float veil = away ? (float) Math.pow(progress, 4) * 0.96F : progress * progress * 0.44F;
		if (away && phase >= 3.0F) veil = Math.max(veil, 0.66F * (float) Math.exp(-14.0F * progress));
		if (veil > 0.0F) {
			int alpha = Math.round(255 * veil);
			graphics.fill(0, 0, graphics.guiWidth(), graphics.guiHeight(), alpha << 24 | (away ? 0xDBE7FF : 0xE4ECFF));
		}
		if (away && state.blast() >= 0) {
			int seconds = Math.max(0, (int) Math.ceil((state.blast() - time()) / 20.0));
			String countdown = String.format(Locale.ROOT, "%02d:%02d", seconds / 60, seconds % 60);
			String label = phase >= 3.0F ? "Shock front incoming  " + countdown
				: phase >= 1.0F ? "Core collapse  " + countdown : "Stellar collapse  " + countdown;
			graphics.centeredText(Minecraft.getInstance().font, label, graphics.guiWidth() / 2, 17,
				progress > 0.0F ? 0xFFFFBCB9 : 0xFFF0E9FF);
		}
	}
}
