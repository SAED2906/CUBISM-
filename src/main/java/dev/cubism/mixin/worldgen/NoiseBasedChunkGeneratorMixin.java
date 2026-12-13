package dev.cubism.mixin.worldgen;

import com.google.common.base.Suppliers;
import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.cubism.CubismMod;
import dev.cubism.core.CoreCavern;
import dev.cubism.worldgen.CubeSettings;
import dev.cubism.worldgen.GridWorldgen;
import dev.cubism.worldgen.FlatLayers;
import dev.cubism.worldgen.structure.SeamFold;
import dev.cubism.cube.CubePlanetMath;
import dev.cubism.cube.PlanetTerrain;
import dev.cubism.cube.MarsTerrain;
import dev.cubism.worldgen.MoonDust;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import dev.cubism.cube.HollowTerrain;
import dev.cubism.cube.TerminusTerrain;
import dev.cubism.cube.SeamLayout;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Aquifer;
import net.minecraft.world.level.levelgen.DensityFunction;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseChunk;
import net.minecraft.world.level.levelgen.NoiseSettings;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;
import net.minecraft.util.RandomSource;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;
import net.minecraft.server.level.WorldGenRegion;
import org.apache.commons.lang3.mutable.MutableObject;
import org.jspecify.annotations.Nullable;

import java.util.EnumSet;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.levelgen.blending.Blender;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Outside its wedge, a face region is first filled with the real cube terrain, so that surface rules, aquifers and
 * carvers near the wedge wall see the same neighbors as in the cube. When the terrain step is done, that space is
 * cleared, because it belongs to other faces.
 */
@Mixin(NoiseBasedChunkGenerator.class)
public abstract class NoiseBasedChunkGeneratorMixin implements CubeSettings.Holder {
	@Shadow
	@Final
	@Mutable
	public static MapCodec<NoiseBasedChunkGenerator> CODEC;

	@Unique
	private @Nullable CubeSettings cubism$settings;

	@Unique
	private volatile @Nullable SeamLayout cubism$layout;

	/** The noise column of the overworld cube, lowered under a deep core, or null to compute it again. */
	@Unique
	private volatile @Nullable NoiseSettings cubism$column;

	@Unique
	private static final int SEA_BARRIER_RANGE = 24;

	@Unique
	private static final int SEA_SURFACE_DEPTH = 8;

	/** The width of an aquifer cell along the face. */
	@Unique
	private static final int AQUIFER_CELL_WIDTH = 16;

	/**
	 * The vanilla codec, with the cube settings as an optional field. The chunk generator registry takes the codec
	 * from this field after the class is initialized, so the registry gets this one.
	 */
	@Inject(method = "<clinit>", at = @At("TAIL"))
	private static void cubism$codecWithSettings(CallbackInfo ci) {
		CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
			BiomeSource.CODEC.fieldOf("biome_source").forGetter(ChunkGenerator::getBiomeSource),
			NoiseGeneratorSettings.CODEC.fieldOf("settings").forGetter(NoiseBasedChunkGenerator::generatorSettings),
			CubeSettings.CODEC.optionalFieldOf("cubism").forGetter(g -> Optional.ofNullable(((CubeSettings.Holder) (Object) g).cubism$settings()))
		).apply(i, i.stable((biomes, settings, cube) -> {
			NoiseBasedChunkGenerator generator = new NoiseBasedChunkGenerator(biomes, settings);
			((CubeSettings.Holder) (Object) generator).cubism$setSettings(cube.orElse(null));
			return generator;
		})));
	}

	@Override
	public @Nullable CubeSettings cubism$settings() {
		return this.cubism$settings;
	}

	@Override
	public void cubism$setSettings(@Nullable CubeSettings settings) {
		this.cubism$settings = settings;
		this.cubism$column = null;
	}

	/**
	 * Under a core deeper than the default column, terrain noise starts as low as the column of the world, which the
	 * dimension type of its layers sets. The cube keeps its noise settings, by which the mod finds the cube.
	 */
	@ModifyExpressionValue(
		method = {"iterateNoiseColumn", "fillFromNoise", "getGenDepth", "getMinY"},
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/NoiseGeneratorSettings;noiseSettings()Lnet/minecraft/world/level/levelgen/NoiseSettings;")
	)
	private NoiseSettings cubism$deepColumn(NoiseSettings original) {
		NoiseSettings column = this.cubism$column;
		if (column == null) {
			CubeSettings settings = this.cubism$settings;
			int minY = settings == null || !((NoiseBasedChunkGenerator) (Object) this).generatorSettings().is(CubismMod.SEAM_SETTINGS)
				? original.minY()
				: Math.min(original.minY(), settings.columnMinY());
			column = minY == original.minY() ? original : NoiseSettings.create(minY, original.height() + original.minY() - minY, original.noiseSizeHorizontal(), original.noiseSizeVertical());
			this.cubism$column = column;
		}
		return column;
	}

	@Override
	public @Nullable SeamLayout cubism$layout() {
		return this.cubism$layout;
	}

	@Override
	public void cubism$setLayout(@Nullable SeamLayout layout) {
		this.cubism$layout = layout;
	}

	@Shadow
	@Final
	@Mutable
	private Supplier<Aquifer.FluidPicker> globalFluidPicker;

	/**
	 * The vanilla sea is flat in each face frame. Next to an edge the rounded ground sinks under it, and the flat sea
	 * stops at the diagonal as a wall of water. In a seam world, the sea level of a column follows the rounded cube.
	 * The settings and the layout are known only when the first chunk generates, so the choice is made then.
	 * <p>
	 * Vanilla floods everything under storage Y -54 with lava, but the cube has its whole crust over the bedrock, so
	 * that would be the whole deep. In the overworld, lava lies only as a sea over the bedrock cube, away from its edges.
	 * Elsewhere the deep has the water rule of the sea, like the caves above -54 in vanilla. The rule reads the cube
	 * position, so a position that two faces can see gets the same answer from both.
	 */
	@Inject(method = "<init>", at = @At("TAIL"))
	private void cubism$roundedSea(CallbackInfo ci) {
		Supplier<Aquifer.FluidPicker> vanilla = this.globalFluidPicker;
		this.globalFluidPicker = Suppliers.memoize(() -> {
			Aquifer.FluidPicker picker = vanilla.get();
			NoiseBasedChunkGenerator generator = (NoiseBasedChunkGenerator) (Object) this;
			SeamLayout layout = SeamLayout.of(generator);
			if (layout == null) {
				return picker;
			}
			int seaLevel = generator.generatorSettings().value().seaLevel();
			BlockState fluid = generator.generatorSettings().value().defaultFluid();
			return (x, y, z) -> {
				Aquifer.FluidStatus status = picker.computeFluid(x, y, z);
				if (status.fluidType.is(Blocks.LAVA)) {
					if (layout.nether) {
						return status;
					}
					if (cubism$inLavaSea(layout, x, y, z)) {
						return new Aquifer.FluidStatus(layout.centerY + layout.innerBedrockRadius + CoreCavern.BEDROCK_TOP + CoreCavern.LAVA_SEA_HEIGHT + 1, status.fluidType);
					}
				}
				return new Aquifer.FluidStatus(layout.seaLevelAt(x, z, seaLevel), fluid);
			};
		});
	}

	/** The edge of the lava sea wanders this far in and out along the face. */
	@Unique
	private static final float LAVA_SHORE_WOBBLE = 12.0F;

	/** Blocks along the face per turn of the shore wobble. */
	@Unique
	private static final float LAVA_SHORE_WAVELENGTH = 96.0F;

	/** The bank under the lava climbs from the floor to over the lava over this many blocks. */
	@Unique
	private static final float LAVA_SHORE_RAMP_IN = 16.0F;

	/** Past the shore, the bank goes down to the floor again over this many blocks, short of the edge of the cube. */
	@Unique
	private static final float LAVA_SHORE_RAMP_OUT = 20.0F;

	@Unique
	private static final SimplexNoise LAVA_SHORE_NOISE = new SimplexNoise(RandomSource.create(0x1A7A5EAL));

	/**
	 * True for the cube position of a storage position that lies over the face of the bedrock cube up to
	 * {@link CoreCavern#LAVA_SEA_HEIGHT}, inside the shore, see {@link #cubism$pastShore}.
	 */
	@Unique
	private static boolean cubism$inLavaSea(SeamLayout layout, int x, int y, int z) {
		int[] cube = new int[3];
		layout.toCube(layout.faceIndexAt(x), x, y, z, cube);
		int half = layout.innerBedrockRadius + CoreCavern.BEDROCK_TOP;
		return cubism$top(cube, layout.centerY) - half <= CoreCavern.LAVA_SEA_HEIGHT && cubism$pastShore(cube, layout.centerY, half) <= 0.0F;
	}

	/** The distance of a cube position from the center along its largest axis. */
	@Unique
	private static int cubism$top(int[] cube, int centerY) {
		return Math.max(Math.abs(cube[0]), Math.max(Math.abs(cube[1] - centerY), Math.abs(cube[2])));
	}

	/**
	 * How far a cube position lies past the shore of the lava sea, toward the nearest edge of the face of the bedrock
	 * cube. The nearest edge is across the larger of the two cube axes that are not the face axis. The shore lies about
	 * {@link CoreCavern#LAVA_SEA_EDGE_MARGIN} in from the edges and wanders, so that it does not run as a straight line across an
	 * open cave of a large cube. The wobble reads the position on the bedrock cube, so two faces that see one position
	 * agree, and the height above the floor does not tilt the shore.
	 */
	@Unique
	private static float cubism$pastShore(int[] cube, int centerY, int half) {
		int a = Math.abs(cube[0]);
		int b = Math.abs(cube[1] - centerY);
		int c = Math.abs(cube[2]);
		int top = Math.max(a, Math.max(b, c));
		int across = a + b + c - top - Math.min(a, Math.min(b, c));
		double k = (double) half / Math.max(1, top) / LAVA_SHORE_WAVELENGTH;
		float wobble = (float) LAVA_SHORE_NOISE.getValue(cube[0] * k, (cube[1] - centerY) * k, cube[2] * k) * LAVA_SHORE_WOBBLE;
		return across - (half - CoreCavern.LAVA_SEA_EDGE_MARGIN) + wobble;
	}

	/**
	 * The lava sea is decided once per aquifer cell, so it stopped on the cell lines near its edge, as straight walls of
	 * lava with no bank in front of them. A bank of stone now rises under the lava to over its surface at the shore and
	 * goes down again behind it, where open caves reach the floor of the core. Lava of a cell that reaches past the
	 * shore turns to air. Returns null for the bank, air for cut lava, or the state of the aquifer.
	 */
	@Unique
	private static @Nullable BlockState cubism$lavaShore(SeamLayout layout, int x, int y, int z, @Nullable BlockState state) {
		int half = layout.innerBedrockRadius + CoreCavern.BEDROCK_TOP;
		// The face axis of the storage frame is Y, so a block higher than this lies over the band in every frame.
		if (y - layout.centerY > half + CoreCavern.LAVA_SEA_HEIGHT + 1 || half <= CoreCavern.LAVA_SEA_EDGE_MARGIN) {
			return state;
		}
		int[] cube = new int[3];
		layout.toCube(layout.faceIndexAt(x), x, y, z, cube);
		int height = cubism$top(cube, layout.centerY) - half;
		if (height < 1 || height > CoreCavern.LAVA_SEA_HEIGHT + 1) {
			return state;
		}
		float past = cubism$pastShore(cube, layout.centerY, half);
		float crest = CoreCavern.LAVA_SEA_HEIGHT + 1;
		float bank = past <= 0.0F ? crest * (1.0F + past / LAVA_SHORE_RAMP_IN) : crest * (1.0F - past / LAVA_SHORE_RAMP_OUT);
		if (height <= bank) {
			return null;
		}
		return past > 0.0F && state != null && state.is(Blocks.LAVA) ? Blocks.AIR.defaultBlockState() : state;
	}

	/**
	 * Where the sea bends over a rounded edge, its level drops from column to column, but the aquifer takes the level
	 * once per aquifer cell. The sea was then flat over each cell, with cliffs of water and pockets of air between
	 * cells, and the ice of a cold sea showed them as broken shelves. It also built a stone barrier between the water
	 * of one cell and the air of the next, which stood as a ridge in the open sea. In the rounded band, the open space
	 * near the sea surface takes the sea of its own column. A barrier near the sea also turns to sea up to one aquifer
	 * cell in from the band: a cell centered past the edge has no sea, and with a small rounding its barrier stood on
	 * the face, short of the band, as strips of land along the diagonal.
	 */
	@WrapOperation(
		method = "doFill",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/NoiseChunk;getInterpolatedState()Lnet/minecraft/world/level/block/state/BlockState;")
	)
	private @Nullable BlockState cubism$seaInsteadOfBarrier(NoiseChunk sample, Operation<BlockState> original) {
		BlockState state = original.call(sample);
		if (state == null || (!state.isAir() && state.getFluidState().isEmpty())) return state;
		int x = sample.blockX(), y = sample.blockY(), z = sample.blockZ();
		NoiseBasedChunkGenerator generator = (NoiseBasedChunkGenerator) (Object) this;
		SeamLayout layout = SeamLayout.of(generator);
		if (layout == null) {
			return state;
		}
		if (!layout.nether) {
			BlockState shore = cubism$lavaShore(layout, x, y, z, state);
			if (shore != state) {
				return shore;
			}
		}
		if (state != null && state.is(Blocks.LAVA)) {
			return state;
		}

		return this.cubism$seaAtCarvedPosition(generator, layout, x, y, z, state);
	}

	/** The carvers need the sea of the current column rather than the fluid level of an aquifer cell across the edge. */
	@ModifyExpressionValue(method = "applyCarvers", at = @At(value = "INVOKE",
		target = "Lnet/minecraft/world/level/levelgen/NoiseChunk;aquifer()Lnet/minecraft/world/level/levelgen/Aquifer;"))
	private Aquifer cubism$seaInCarvedCells(Aquifer aquifer) {
		var generator = (NoiseBasedChunkGenerator) (Object) this;
		var layout = SeamLayout.of(generator);
		if (layout == null || layout.isCompanion() || layout.nether) {
			return aquifer;
		}
		return new Aquifer() {
			@Override
			public @Nullable BlockState computeSubstance(DensityFunction.FunctionContext point, double density) {
				BlockState state = aquifer.computeSubstance(point, density);
				if (density <= 0.0 && state != null && state.isAir()) {
					return cubism$seaAtCarvedPosition(generator, layout, point.blockX(), point.blockY(), point.blockZ(), state);
				}
				return state;
			}

			@Override
			public boolean shouldScheduleFluidUpdate() {
				return aquifer.shouldScheduleFluidUpdate();
			}
		};
	}

	@Unique
	private @Nullable BlockState cubism$seaAtCarvedPosition(NoiseBasedChunkGenerator generator, SeamLayout layout,
		int x, int y, int z, @Nullable BlockState state) {
		if (!layout.nearEdge(x, z, layout.edgeRounding() + AQUIFER_CELL_WIDTH)) {
			return state;
		}
		Aquifer.FluidStatus sea = this.globalFluidPicker.get().computeFluid(x, y, z);
		return y >= sea.fluidLevel - SEA_SURFACE_DEPTH && y < generator.generatorSettings().value().seaLevel() ? sea.at(y) : state;
	}

	/**
	 * Structures take their height from this column of the terrain density, before the space outside the wedge is
	 * cleared. Past an edge that space holds the next face, which stands as a wall up to the top of the cube, and a
	 * village placed on it floats in the sky of that face. The column reads air there, as the generated chunk does.
	 */
	@WrapOperation(
		method = "iterateNoiseColumn",
		at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/levelgen/NoiseChunk;getInterpolatedState()Lnet/minecraft/world/level/block/state/BlockState;")
	)
	private @Nullable BlockState cubism$airOutsideWedge(NoiseChunk sample, Operation<BlockState> original) {
		SeamLayout layout = SeamLayout.of((NoiseBasedChunkGenerator) (Object) this);
		if (layout != null && !layout.insideWedge(sample.blockX(), sample.blockY(), sample.blockZ())) {
			return Blocks.AIR.defaultBlockState();
		}
		return original.call(sample);
	}

	/**
	 * A structure is laid out on the flat plane of its face, and the plane past an edge is folded onto the neighbor
	 * face (see {@link SeamFold}). The ground of that part is the ground of the neighbor face at the folded column.
	 */
	@WrapMethod(method = "iterateNoiseColumn")
	private OptionalInt cubism$foldedColumn(
		LevelHeightAccessor heights, RandomState randomState, int x, int z, @Nullable MutableObject<NoiseColumn> column,
		@Nullable Predicate<BlockState> tester, Operation<OptionalInt> original
	) {
		SeamLayout layout = SeamLayout.of((NoiseBasedChunkGenerator) (Object) this);
		if (layout != null) {
			SeamFold.Fold fold = layout.foldOfColumn(x, z);
			if (fold != null) {
				return original.call(heights, randomState, fold.x(x, z), fold.z(x, z), column, tester);
			}
		}
		return original.call(heights, randomState, x, z, column, tester);
	}

	@Inject(method = "createBiomes", at = @At("HEAD"), cancellable = true)
	private void cubism$voidInEmptyChunks(
		RandomState randomState, Blender blender, StructureManager structureManager, ChunkAccess chunk, CallbackInfoReturnable<CompletableFuture<ChunkAccess>> cir
	) {
		SeamLayout root = SeamLayout.of((ChunkGenerator) (Object) this);
		if (root == null) {
			return;
		}
		int x = chunk.getPos().getMiddleBlockX();
		int z = chunk.getPos().getMiddleBlockZ();
		SeamLayout grid = root.gridAt(x, z);
		if (grid.emptyChunk(chunk.getPos())) {
			Holder<Biome> nothing = structureManager.registryAccess().lookupOrThrow(Registries.BIOME).getOrThrow(Biomes.THE_VOID);
			chunk.fillBiomesFromNoise((bx, by, bz, sampler) -> nothing, randomState.sampler());
			cir.setReturnValue(CompletableFuture.completedFuture(chunk));
		} else {
			GridWorldgen binding = grid == root ? null : GridWorldgen.of(grid);
			if (binding != null) {
				cir.setReturnValue(binding.generator().createBiomes(binding.randomState(), blender, structureManager, chunk));
			}
		}
	}

	/** Space and the chunks past every face region have no terrain, see {@code SpaceChunksMixin}. */
	@Inject(method = "fillFromNoise", at = @At("HEAD"), cancellable = true)
	private void cubism$noTerrainInEmptyChunks(
		Blender blender, RandomState randomState, StructureManager structureManager, ChunkAccess chunk,
		CallbackInfoReturnable<CompletableFuture<ChunkAccess>> cir
	) {
		SeamLayout layout = SeamLayout.of((NoiseBasedChunkGenerator) (Object) this);
		if (layout == null) {
			return;
		}
		int x = chunk.getPos().getMiddleBlockX();
		int z = chunk.getPos().getMiddleBlockZ();
		SeamLayout grid = layout.gridAt(x, z);
		if (grid.emptyChunk(chunk.getPos())) {
			var ring = grid.physicalRings();
			if (ring != null && grid.inSpace(x, z)) ring.generate(chunk, grid);
			cir.setReturnValue(CompletableFuture.completedFuture(chunk));
			return;
		}
		PlanetTerrain terrain = grid.planetTerrain();
		if (terrain != null && grid.inRegion(x, z)) {
			GridWorldgen binding = GridWorldgen.of(grid);
			long seed = binding == null ? 0 : binding.seed();
			var shelf = terrain.iceShelf().orElse(null);
			if (HollowTerrain.hasMass(grid)) {
				HollowTerrain.fill(chunk, grid);
			} else if (TerminusTerrain.isTerminus(grid)) {
				TerminusTerrain.fill(chunk, grid, seed);
			} else if (shelf == null) {
				cubism$fillPlanet(chunk, grid, terrain, seed);
			} else {
				shelf.fill(chunk, grid, seed, terrain.foundation().defaultBlockState());
			}
			cir.setReturnValue(CompletableFuture.completedFuture(chunk));
			return;
		}
		GridWorldgen binding = grid == layout ? null : GridWorldgen.of(grid);
		if (binding != null) {
			cir.setReturnValue(binding.generator().fillFromNoise(blender, binding.randomState(), structureManager, chunk));
		}
	}

	@Inject(method = "spawnOriginalMobs", at = @At("HEAD"), cancellable = true)
	private void cubism$noMobsInEmptyChunks(WorldGenRegion region, CallbackInfo ci) {
		SeamLayout layout = SeamLayout.of((NoiseBasedChunkGenerator) (Object) this);
		if (layout != null && (layout.emptyChunk(region.getCenter())
			|| layout.gridAt(region.getCenter().getMiddleBlockX(), region.getCenter().getMiddleBlockZ()) != layout)) {
			ci.cancel();
		}
	}

	@ModifyReturnValue(method = "fillFromNoise", at = @At("RETURN"))
	private CompletableFuture<ChunkAccess> cubism$clearOutsideWedge(CompletableFuture<ChunkAccess> future) {
		SeamLayout layout = SeamLayout.of((NoiseBasedChunkGenerator) (Object) this);
		if (layout == null) {
			return future;
		}
		return future.thenApply(chunk -> {
			SeamLayout grid = layout.gridAt(chunk.getPos().getMiddleBlockX(), chunk.getPos().getMiddleBlockZ());
			if (grid.flat() != null) {
				fillFlat(chunk, grid, grid.flat());
			}
			if (grid == layout && MoonDust.MOON.equals(grid.gridId()) && grid.inRegion(chunk.getPos().getMiddleBlockX(), chunk.getPos().getMiddleBlockZ())) {
				GridWorldgen binding = GridWorldgen.of(grid);
				if (binding != null) cubism$carveLunarTubes(chunk, grid, binding.seed());
			}
			if (!grid.inSpace(chunk.getPos().getMiddleBlockX(), chunk.getPos().getMiddleBlockZ())) {
				clearOutsideWedge(chunk, grid);
			}
			return chunk;
		});
	}

	@Inject(method = "buildSurface(Lnet/minecraft/server/level/WorldGenRegion;Lnet/minecraft/world/level/StructureManager;Lnet/minecraft/world/level/levelgen/RandomState;Lnet/minecraft/world/level/chunk/ChunkAccess;)V",
		at = @At("HEAD"), cancellable = true)
	private void cubism$surfaceForGrid(WorldGenRegion region, StructureManager structures, RandomState random,
		ChunkAccess chunk, CallbackInfo ci) {
		SeamLayout root = SeamLayout.of((NoiseBasedChunkGenerator) (Object) this);
		if (root == null) return;
		var pos = chunk.getPos();
		SeamLayout grid = root.gridAt(pos.getMiddleBlockX(), pos.getMiddleBlockZ());
		if (grid.emptyChunk(pos) || grid.flat() != null || grid.planetTerrain() != null) {
			ci.cancel();
		} else if (grid != root) {
			GridWorldgen binding = GridWorldgen.of(grid);
			if (binding != null) {
				binding.generator().buildSurface(region, structures, binding.randomState(), chunk);
				ci.cancel();
			}
		}
	}

	@Inject(method = "applyCarvers", at = @At("HEAD"), cancellable = true)
	private void cubism$carversForGrid(WorldGenRegion region, long seed, RandomState random,
		net.minecraft.world.level.biome.BiomeManager biomes, StructureManager structures, ChunkAccess chunk,
		net.minecraft.world.level.levelgen.GenerationStep.Carving step, CallbackInfo ci) {
		SeamLayout root = SeamLayout.of((NoiseBasedChunkGenerator) (Object) this);
		if (root == null) return;
		var pos = chunk.getPos();
		SeamLayout grid = root.gridAt(pos.getMiddleBlockX(), pos.getMiddleBlockZ());
		if (grid.emptyChunk(pos) || grid.flat() != null || grid.planetTerrain() != null || MoonDust.MOON.equals(grid.gridId())) {
			ci.cancel();
		} else if (grid != root) {
			GridWorldgen binding = GridWorldgen.of(grid);
			if (binding != null) {
				binding.generator().applyCarvers(region, seed, binding.randomState(),
					biomes.withDifferentSource((x, y, z) -> binding.generator().getBiomeSource()
						.getNoiseBiome(x, y, z, binding.randomState().sampler())), structures, chunk, step);
				ci.cancel();
			}
		}
	}

	@Unique
	private static void cubism$carveLunarTubes(ChunkAccess chunk, SeamLayout grid, long seed) {
		var pos = new BlockPos.MutableBlockPos();
		var cube = new int[3];
		int startX = chunk.getPos().getMinBlockX(), startZ = chunk.getPos().getMinBlockZ();
		for (int x = startX; x < startX + 16; x++) {
			for (int z = startZ; z < startZ + 16; z++) {
				if (!grid.inRegion(x, z)) continue;
				int face = grid.faceIndexAt(x);
				int top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE_WG, x & 15, z & 15);
				for (int y = top; y >= Math.max(grid.centerY, top - 63); y--) {
					grid.toCube(face, x, y, z, cube);
					if (grid.ownerFace(cube[0], cube[1], cube[2]) == face
						&& MarsTerrain.cave(seed + 529, cube[0], cube[1] - grid.centerY, cube[2], top - y + 1, false)) {
						chunk.setBlockState(pos.set(x, y, z), Blocks.AIR.defaultBlockState(), false);
					}
				}
			}
		}
	}

	@Unique
	private static void cubism$fillPlanet(ChunkAccess chunk, SeamLayout layout, PlanetTerrain terrain, long seed) {
		int minX = chunk.getPos().getMinBlockX();
		int minZ = chunk.getPos().getMinBlockZ();
		var position = new BlockPos.MutableBlockPos();
		var noise = terrain.noise().orElse(null);
		boolean mars = MarsTerrain.isMars(layout);
		var basalt = mars ? BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("cubism", "martian_basalt")) : terrain.foundation();
		var hematite = mars ? BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("cubism", "hematite_ore")) : null;
		double relief = mars ? 25 : noise == null ? 0 : noise.amplitude();
		int[] body = new int[3];
		double polarScale = layout.polarScale();
		int rounding = layout.edgeRounding();
		int centreY = layout.offsetY(0);
		double[] surface = new double[3];
		for (int x = 0; x < 16; x++) {
			for (int z = 0; z < 16; z++) {
				int sx = minX + x, sz = minZ + z;
				if (!layout.inRegion(sx, sz)) {
					continue;
				}
				int face = layout.faceIndexAt(sx);
				int u = sx - layout.offsetX(face);
				int elevation = terrain.elevation(face, u, sz);
				boolean basaltPlain = mars && MarsTerrain.region(MarsTerrain.color(face, u, sz, layout.radius)) == MarsTerrain.Region.BASALT;
				layout.toCube(face, sx, centreY, sz, body);
				if (layout.terrainDistance(body[0], body[1] - centreY, body[2]) >= elevation + relief) {
					continue;
				}
				boolean flatMars = mars && Math.max(Math.abs(u), Math.abs(sz)) <= layout.radius - rounding;
				double columnRelief = 0;
				if (flatMars) {
					layout.toCube(face, sx, layout.surfaceY, sz, body);
					CubePlanetMath.roundedCubeSurfacePoint(body[0], body[1] - centreY, body[2], layout.radius, rounding, surface);
					columnRelief = MarsTerrain.relief(seed, surface);
				}
				int top = Math.min(chunk.getMaxBuildHeight() - 1, layout.surfaceY + elevation + (int) Math.ceil(flatMars ? columnRelief : relief));
				for (int y = Math.max(chunk.getMinBuildHeight(), centreY); y <= top; y++) {
					layout.toCube(face, sx, y, sz, body);
					if (layout.ownerFace(body[0], body[1], body[2]) != face) {
						continue;
					}
					double bodyY = (body[1] - centreY) / polarScale;
					double depth = -CubePlanetMath.roundedCubeDistance(body[0], bodyY, body[2], layout.radius, rounding) + elevation;
					if (flatMars) {
						depth += columnRelief;
					} else if ((mars || noise != null) && depth > -relief && depth <= relief + (mars ? 85 : 5)) {
						CubePlanetMath.roundedCubeSurfacePoint(body[0], bodyY, body[2], layout.radius, rounding, surface);
						depth += mars ? MarsTerrain.relief(seed, surface) : noise.height(seed, surface[0], surface[1], surface[2]);
					}
					if (depth <= 0 || mars && MarsTerrain.cave(seed, body[0], body[1] - centreY, body[2], depth, true)) continue;
					var block = depth <= (basaltPlain ? 1.0 : mars ? 3.0 : 1.0) ? terrain.surface()
						: basaltPlain && depth < 18 ? basalt : depth <= 5.0 ? terrain.subsurface() : terrain.foundation();
					if (hematite != null && MarsTerrain.hematite(seed, body[0], body[1] - centreY, body[2], depth)) {
						block = hematite;
					}
					chunk.setBlockState(position.set(sx, y, sz), block.defaultBlockState(), false);
				}
			}
		}
		Heightmap.primeHeightmaps(chunk, EnumSet.of(Heightmap.Types.WORLD_SURFACE_WG, Heightmap.Types.OCEAN_FLOOR_WG));
	}

	/** Sets every block of a flat cube by its depth, which also removes the water that the aquifer put above the ground. */
	private static void fillFlat(ChunkAccess chunk, SeamLayout layout, FlatLayers flat) {
		int minX = chunk.getPos().getMinBlockX();
		int minZ = chunk.getPos().getMinBlockZ();
		for (int x = 0; x < 16; x++) {
			for (int z = 0; z < 16; z++) {
				if (!layout.inRegion(minX + x, minZ + z)) {
					continue;
				}
				for (int y = chunk.getMinBuildHeight(); y < chunk.getMaxBuildHeight(); y++) {
					BlockState state = flat.at(layout.depthAt(minX + x, y, minZ + z), layout.deepslateDepth, layout.coreDepth - CoreCavern.BEDROCK_TOP);
					LevelChunkSection section = chunk.getSection(chunk.getSectionIndex(y));
					if (section.getBlockState(x, y & 15, z) != state) {
						section.setBlockState(x, y & 15, z, state, false);
					}
				}
			}
		}
		EnumSet<Heightmap.Types> types = EnumSet.noneOf(Heightmap.Types.class);
		for (var entry : chunk.getHeightmaps()) {
			types.add(entry.getKey());
			chunk.setHeightmap(entry.getKey(), new long[entry.getValue().getRawData().length]);
		}
		Heightmap.primeHeightmaps(chunk, types);
	}

	private static void clearOutsideWedge(ChunkAccess chunk, SeamLayout layout) {
		BlockState air = Blocks.AIR.defaultBlockState();
		int minX = chunk.getPos().getMinBlockX();
		int minZ = chunk.getPos().getMinBlockZ();
		boolean changed = false;
		for (int x = 0; x < 16; x++) {
			for (int z = 0; z < 16; z++) {
				int end = Math.min(chunk.getMaxBuildHeight(), layout.wedgeFloor(minX + x, minZ + z));
				for (int y = chunk.getMinBuildHeight(); y < end;) {
					LevelChunkSection section = chunk.getSection(chunk.getSectionIndex(y));
					int next = Math.min(end, (y & ~15) + 16);
					if (!section.hasOnlyAir()) {
						for (; y < next; y++) {
							if (!section.getBlockState(x, y & 15, z).isAir()) {
								section.setBlockState(x, y & 15, z, air, false);
								changed = true;
							}
						}
					}
					y = next;
				}
			}
		}
		if (changed) {
			EnumSet<Heightmap.Types> types = EnumSet.noneOf(Heightmap.Types.class);
			for (var entry : chunk.getHeightmaps()) {
				types.add(entry.getKey());
				chunk.setHeightmap(entry.getKey(), new long[entry.getValue().getRawData().length]);
			}
			Heightmap.primeHeightmaps(chunk, types);
		}
	}
}
