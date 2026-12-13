package dev.cubism.cube;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.Locale;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.portal.DimensionTransition;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/** Teleports operators to the terrain grid, independently of the body's current position in space. */
public final class PlanetTeleport {
	private static final ResourceLocation EARTH = ResourceLocation.withDefaultNamespace("earth");
	private static final int[] LANDING_OFFSETS = {0, 4, -4, 8, -8};

	private PlanetTeleport() {}

	public static void register() {
		NeoForge.EVENT_BUS.addListener((RegisterCommandsEvent event) -> event.getDispatcher().register(
			Commands.literal("planet").executes(context -> list(context.getSource()))
				.then(Commands.literal("tp").requires(source -> source.hasPermission(2)).then(destinationArgument()))
				.then(destinationArgument().requires(source -> source.hasPermission(2)))));
	}

	private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, ResourceLocation> destinationArgument() {
		return Commands.argument("destination", ResourceLocationArgument.id())
			.suggests((context, builder) -> {
				SeamLayout root = SeamLayout.of(context.getSource().getServer().overworld());
				if (root == null) return builder.buildFuture();
				var names = Stream.concat(Stream.of("earth"), root.grids().stream().map(PlanetTeleport::commandName));
				var numbers = IntStream.rangeClosed(1, root.grids().size() + 1).mapToObj(Integer::toString);
				return SharedSuggestionProvider.suggest(Stream.concat(names, numbers), builder);
			})
			.executes(context -> teleport(context.getSource(), ResourceLocationArgument.getId(context, "destination")));
	}

	private static int list(CommandSourceStack source) {
		ServerLevel home = source.getServer().overworld();
		SeamLayout root = SeamLayout.of(home);
		if (root == null) {
			source.sendFailure(Component.literal("The planet directory requires a Cubism overworld."));
			return 0;
		}
		var bodies = Stream.concat(Stream.of(root), root.grids().stream()).toList();
		Vec3 origin = null;
		double tick = home.getGameTime();
		if (source.getLevel() == home) {
			Vec3 position = source.getPosition();
			SeamLayout current = root.gridAt(net.minecraft.util.Mth.floor(position.x), net.minecraft.util.Mth.floor(position.z));
			int region = current.regionAt(net.minecraft.util.Mth.floor(position.x), net.minecraft.util.Mth.floor(position.z));
			if (region >= 0) origin = current.pose(tick).toSpace(current.cubeOffset(region, position.x, position.y, position.z));
		}
		for (int i = 0; i < bodies.size(); i++) {
			SeamLayout grid = bodies.get(i);
			String distance = origin == null ? "" : String.format(Locale.ROOT, " • %,.0f blocks to centre", origin.distanceTo(grid.pose(tick).center()));
			String id = grid == root ? "earth" : commandName(grid);
			String line = String.format(Locale.ROOT, "%d. %s [%s] • %.2f g%s", i + 1, displayName(root, grid), id,
				grid.gravity.surfaceGravity(), distance);
			source.sendSuccess(() -> Component.literal(line), false);
		}
		return bodies.size();
	}

	private static String displayName(SeamLayout root, SeamLayout grid) {
		if (grid == root) return "Earth";
		var definition = grid.celestialDefinition();
		return definition != null && definition.custom() != null
			? definition.custom().displayName().orElseGet(() -> commandName(grid)) : commandName(grid);
	}

	private static String commandName(SeamLayout grid) {
		ResourceLocation id = grid.gridId();
		return id.getNamespace().equals("cubism") && !id.getPath().equals("earth") ? id.getPath() : id.toString();
	}

	private static @Nullable SeamLayout body(SeamLayout root, ResourceLocation id) {
		if (id.equals(EARTH) || id.equals(root.gridId())) {
			return root;
		}
		if (id.getNamespace().equals(ResourceLocation.DEFAULT_NAMESPACE)) {
			try {
				int number = Integer.parseInt(id.getPath());
				if (number == 1) return root;
				if (number > 1 && number <= root.grids().size() + 1) return root.grids().get(number - 2);
			} catch (NumberFormatException ignored) {
				// A resource ID is also accepted.
			}
		}
		ResourceLocation cubismId = id.getNamespace().equals(ResourceLocation.DEFAULT_NAMESPACE)
			? ResourceLocation.fromNamespaceAndPath("cubism", id.getPath()) : id;
		for (SeamLayout grid : root.grids()) {
			if (grid.gridId().equals(id)) {
				return grid;
			}
		}
		return root.grids().stream().filter(grid -> grid.gridId().equals(cubismId)).findFirst().orElse(null);
	}

	private static int teleport(CommandSourceStack source, ResourceLocation id) throws CommandSyntaxException {
		ServerPlayer player = source.getPlayerOrException();
		ServerLevel level = source.getServer().overworld();
		SeamLayout root = SeamLayout.of(level);
		if (root == null) {
			source.sendFailure(Component.literal("Planet teleport is available in a Cubism overworld."));
			return 0;
		}
		SeamLayout destination = body(root, id);
		if (destination == null) {
			source.sendFailure(Component.literal("Unknown planet: " + id));
			return 0;
		}
		Vec3 landing = findLanding(level, destination, player);
		if (landing == null) {
			source.sendFailure(Component.literal("No clear landing spot near the top-face centre of " + destination.gridId()));
			return 0;
		}
		if (player.changeDimension(new DimensionTransition(level, landing, Vec3.ZERO, player.getYRot(), 0.0F,
			moved -> {
				moved.setDeltaMovement(Vec3.ZERO);
				player.setKnownMovement(Vec3.ZERO);
				DimensionTransition.PLACE_PORTAL_TICKET.onTransition(moved);
			})) == null) {
			source.sendFailure(Component.literal("Could not teleport to " + destination.gridId()));
			return 0;
		}
		source.sendSuccess(() -> Component.literal("Arrived on " + displayName(root, destination)), false);
		return 1;
	}

	static @Nullable Vec3 findLanding(ServerLevel level, SeamLayout grid, @Nullable ServerPlayer player) {
		for (int dx : LANDING_OFFSETS) {
			for (int dz : LANDING_OFFSETS) {
				Vec3 landing = landingAt(level, grid, player, dx, dz);
				if (landing != null) {
					return landing;
				}
			}
		}
		// A planet's oceans can cover the entire centre. Sample dry ground farther out on the same face.
		for (int radius = 16; radius <= Math.min(96, grid.radius / 2); radius += 16) {
			for (int dx = -radius; dx <= radius; dx += radius) {
				for (int dz = -radius; dz <= radius; dz += radius) {
					if (dx == 0 && dz == 0) {
						continue;
					}
					Vec3 landing = landingAt(level, grid, player, dx, dz);
					if (landing != null) {
						return landing;
					}
				}
			}
		}
		return null;
	}

	private static @Nullable Vec3 landingAt(ServerLevel level, SeamLayout grid, @Nullable ServerPlayer player, int dx, int dz) {
		int x = grid.offsetX(0) + dx;
		// Explicitly load the chunk before querying the heightmap.
		level.getChunkAt(new BlockPos(x, grid.surfaceY, dz));
		int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, dz);
		if (y <= level.getMinBuildHeight() || y + 2 >= level.getMaxBuildHeight()) {
			return null;
		}
		BlockPos feet = new BlockPos(x, y, dz);
		BlockPos floor = feet.below();
		BlockState support = level.getBlockState(floor);
		var dimensions = player == null ? EntityType.PLAYER.getDimensions() : player.getDimensions(Pose.STANDING);
		Vec3 centre = Vec3.atBottomCenterOf(feet);
		if (support.getFluidState().isEmpty() && support.isFaceSturdy(level, floor, Direction.UP)
			&& level.getFluidState(feet).isEmpty() && level.getFluidState(feet.above()).isEmpty()
			&& level.noCollision(player, dimensions.makeBoundingBox(centre))) {
			return centre;
		}
		return null;
	}
}
