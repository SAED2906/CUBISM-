package dev.cubism.cube;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import dev.cubism.network.CubeNetworking;
import java.util.Locale;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;

/** The Moon's persisted clock, shared with every observer. Changing speed reanchors the clock at its current phase. */
public final class MoonOrbit extends SavedData {
	public static final double MAX_SPEED = 16.0;
	public record Clock(long anchorTick, double phaseTicks, double speed) {
		public static final Clock DEFAULT = new Clock(0, 0.0, 1.0);

		public double phaseAt(double tick) {
			return (this.phaseTicks + (tick - this.anchorTick) * this.speed);
		}

		Clock withSpeed(long tick, double multiplier) {
			return new Clock(tick, this.phaseAt(tick), multiplier);
		}
	}

	private static final String DATA_NAME = "cubism_moon_orbit";
	private static final SavedData.Factory<MoonOrbit> FACTORY = new SavedData.Factory<>(
		() -> new MoonOrbit(Clock.DEFAULT), (tag, registries) ->
			new MoonOrbit(new Clock(tag.getLong("anchor_tick"), tag.getDouble("phase_ticks"),
				tag.contains("speed") ? Math.clamp(tag.getDouble("speed"), 0.0, MAX_SPEED) : 1.0)),
		DataFixTypes.SAVED_DATA_COMMAND_STORAGE
	);
	private Clock clock;

	private MoonOrbit(Clock clock) {
		this.clock = clock;
	}

	@Override
	public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
		tag.putLong("anchor_tick", clock.anchorTick());
		tag.putDouble("phase_ticks", clock.phaseTicks());
		tag.putDouble("speed", clock.speed());
		return tag;
	}

	public static void register() {
		NeoForge.EVENT_BUS.addListener((ServerStartedEvent event) -> {
			var server = event.getServer();
			ServerLevel overworld = server.overworld();
			SeamLayout root = SeamLayout.of(overworld);
			if (root != null) {
				root.setMoonClock(overworld.getDataStorage().computeIfAbsent(FACTORY, DATA_NAME).clock);
			}
		});
		NeoForge.EVENT_BUS.addListener((RegisterCommandsEvent event) -> event.getDispatcher().register(
			Commands.literal("moonorbit").then(Commands.literal("speed")
				.executes(context -> speed(context.getSource(), null))
				.then(Commands.argument("multiplier", DoubleArgumentType.doubleArg(0.0, MAX_SPEED))
					.requires(source -> source.hasPermission(2))
					.executes(context -> speed(context.getSource(), DoubleArgumentType.getDouble(context, "multiplier")))))));
	}

	private static int speed(CommandSourceStack source, @org.jspecify.annotations.Nullable Double multiplier) {
		ServerLevel overworld = source.getServer().overworld();
		SeamLayout root = SeamLayout.of(overworld);
		if (root == null || root.grids().isEmpty()) {
			source.sendFailure(Component.literal("Moon orbit is available in a Cubism overworld."));
			return 0;
		}
		MoonOrbit data = overworld.getDataStorage().computeIfAbsent(FACTORY, DATA_NAME);
		if (multiplier != null) {
			data.clock = data.clock.withSpeed(overworld.getGameTime(), multiplier);
			data.setDirty();
			root.setMoonClock(data.clock);
			CubeNetworking.broadcastMoonClock(source.getServer(), data.clock);
		}
		String text = data.clock.speed() == 0.0 ? "Moon orbit is paused"
			: String.format(Locale.ROOT, "Moon orbit speed is %sx", data.clock.speed());
		source.sendSuccess(() -> Component.literal(text), multiplier != null);
		return 1;
	}
}
