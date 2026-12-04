package dev.cubism.cube;

import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.cubism.CubismMod;
import dev.cubism.network.CubeNetworking;
import java.util.Locale;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/** The Moon's persisted clock, shared with every observer. Changing speed reanchors the clock at its current phase. */
public final class MoonOrbit extends SavedData {
	public static final double MAX_SPEED = 16.0;
	public record Clock(long anchorTick, double phaseTicks, double speed) {
		public static final Clock DEFAULT = new Clock(0, 0.0, 1.0);

		public double phaseAt(double tick) {
			return (this.phaseTicks + (tick - this.anchorTick) * this.speed) % CelestialWorlds.MOON.orbitalPeriod();
		}

		Clock withSpeed(long tick, double multiplier) {
			return new Clock(tick, this.phaseAt(tick), multiplier);
		}
	}

	private static final Codec<Clock> CODEC = RecordCodecBuilder.create(instance -> instance.group(
		Codec.LONG.fieldOf("anchor_tick").forGetter(Clock::anchorTick),
		Codec.DOUBLE.fieldOf("phase_ticks").forGetter(Clock::phaseTicks),
		Codec.doubleRange(0.0, MAX_SPEED).fieldOf("speed").forGetter(Clock::speed)
	).apply(instance, Clock::new));

	private static final SavedDataType<MoonOrbit> TYPE = new SavedDataType<>(
		Identifier.fromNamespaceAndPath(CubismMod.MOD_ID, "moon_orbit"),
		() -> new MoonOrbit(Clock.DEFAULT), CODEC.xmap(MoonOrbit::new, data -> data.clock), DataFixTypes.SAVED_DATA_COMMAND_STORAGE
	);
	private Clock clock;

	private MoonOrbit(Clock clock) {
		this.clock = clock;
	}

	public static void register() {
		ServerLifecycleEvents.SERVER_STARTED.register(server -> {
			ServerLevel overworld = server.overworld();
			SeamLayout root = SeamLayout.of(overworld);
			if (root != null) {
				root.setMoonClock(overworld.getDataStorage().computeIfAbsent(TYPE).clock);
			}
		});
		CommandRegistrationCallback.EVENT.register((dispatcher, registry, environment) -> dispatcher.register(
			Commands.literal("moonorbit").then(Commands.literal("speed")
				.executes(context -> speed(context.getSource(), null))
				.then(Commands.argument("multiplier", DoubleArgumentType.doubleArg(0.0, MAX_SPEED))
					.requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
					.executes(context -> speed(context.getSource(), DoubleArgumentType.getDouble(context, "multiplier")))))));
	}

	private static int speed(CommandSourceStack source, @org.jspecify.annotations.Nullable Double multiplier) {
		ServerLevel overworld = source.getServer().overworld();
		SeamLayout root = SeamLayout.of(overworld);
		if (root == null || root.grids().isEmpty()) {
			source.sendFailure(Component.literal("Moon orbit is available in a Cubism overworld."));
			return 0;
		}
		MoonOrbit data = overworld.getDataStorage().computeIfAbsent(TYPE);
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
