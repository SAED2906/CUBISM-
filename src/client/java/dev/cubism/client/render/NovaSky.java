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

	public static float expansion() {
		if (state.blast() >= 0) {
			return (float) Math.clamp(1.0 - (state.blast() - time()) / Stargate.SHOCKWAVE_TICKS, 0, 1);
		}
		return state.lastBlast() >= 0 ? 1 : 0;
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
		float progress = away ? expansion() : flash();
		float veil = away ? (float) Math.pow(progress, 4) * 0.96F : progress * progress * 0.44F;
		if (veil > 0.0F) {
			int alpha = Math.round(255 * veil);
			graphics.fill(0, 0, graphics.guiWidth(), graphics.guiHeight(), alpha << 24 | (away ? 0xDBE7FF : 0xE4ECFF));
		}
		if (away && state.blast() >= 0) {
			int seconds = Math.max(0, (int) Math.ceil((state.blast() - time()) / 20.0));
			String label = progress > 0.0F ? "SHOCK FRONT INCOMING" :
				String.format(Locale.ROOT, "Stellar collapse  %02d:%02d", seconds / 60, seconds % 60);
			graphics.centeredText(Minecraft.getInstance().font, label, graphics.guiWidth() / 2, 17,
				progress > 0.0F ? 0xFFFFBCB9 : 0xFFF0E9FF);
		}
	}
}
