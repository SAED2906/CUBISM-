package dev.cubism.client.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexSorting;
import dev.cubism.client.SeamClient;
import dev.cubism.client.FaceLightmapAccess;
import dev.cubism.cube.SeamLayout;
import dev.cubism.seam.SeamInteraction;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.chunk.RenderRegionCache;
import net.minecraft.client.renderer.chunk.SectionRenderDispatcher;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.jspecify.annotations.Nullable;

/** The detached chunks use vanilla's compiler, with a rotated model-view matrix per face. */
public final class SeamTerrainRenderer {
	private static final int BUILDS_PER_FRAME = 12;
	private static final int SORTS_PER_FRAME = 6;
	private static final LongOpenHashSet chunks = new LongOpenHashSet();
	private static final LongLinkedOpenHashSet pending = new LongLinkedOpenHashSet();
	private static final Long2ObjectOpenHashMap<Section> sections = new Long2ObjectOpenHashMap<>();
	private static final List<Visible> visible = new ArrayList<>();
	private static final Long2ObjectOpenHashMap<int[][]> seamRanges = new Long2ObjectOpenHashMap<>();
	private static final int[][] NO_RANGES = new int[0][];
	private static boolean markingAcross;
	private static @Nullable SectionRenderDispatcher dispatcher;
	private static @Nullable Vec3 lastSortCamera;
	private static int lastSortFace = -1;

	private SeamTerrainRenderer() {}

	public static void loaded(ChunkPos pos) {
		long key = pos.toLong();
		chunks.add(key);
		pending.add(key);
		queueNeighbours(pos);
	}

	public static void unloaded(ChunkPos pos) {
		long key = pos.toLong();
		chunks.remove(key);
		pending.remove(key);
		var iterator = sections.values().iterator();
		while (iterator.hasNext()) {
			Section section = iterator.next();
			if (section.column == key) {
				section.releaseBuffers();
				iterator.remove();
			}
		}
		queueNeighbours(pos);
	}

	private static void queueNeighbours(ChunkPos pos) {
		for (int dx = -1; dx <= 1; dx++) {
			for (int dz = -1; dz <= 1; dz++) {
				long key = ChunkPos.asLong(pos.x + dx, pos.z + dz);
				if (chunks.contains(key)) {
					pending.add(key);
				}
			}
		}
	}

	public static void dirty(int x, int y, int z, boolean playerChanged) {
		Section section = sections.get(SectionPos.asLong(x, y, z));
		if (section != null) {
			section.setDirty(playerChanged);
		} else {
			long key = ChunkPos.asLong(x, z);
			if (chunks.contains(key)) {
				pending.add(key);
			}
		}
	}

	public static void markAcrossSeamDirty(LevelRenderer renderer, int x, int y, int z) {
		var layout = SeamClient.layout;
		if (markingAcross || layout == null) {
			return;
		}
		int[][] ranges = seamRanges.computeIfAbsent(SectionPos.asLong(x, y, z), key -> rangesAcross(layout, x, y, z));
		markingAcross = true;
		try {
			for (int[] range : ranges) {
				if (range == null) {
					continue;
				}
				for (int rx = range[0]; rx <= range[3]; rx++) {
					for (int ry = range[1]; ry <= range[4]; ry++) {
						for (int rz = range[2]; rz <= range[5]; rz++) {
							renderer.setSectionDirty(rx, ry, rz);
						}
					}
				}
			}
		} finally {
			markingAcross = false;
		}
	}

	/** Marks the wedge on the other side after either chunk store receives a column. */
	public static void markAcrossSeamsDirty(ClientLevel level, ChunkPos pos) {
		var layout = SeamClient.layout;
		if (layout == null || !layout.inRegion(pos.getMiddleBlockX(), pos.getMiddleBlockZ())) {
			return;
		}
		int offset = layout.offsetX(layout.regionOfX(pos.getMiddleBlockX()));
		int[] owner = new int[3];
		LongOpenHashSet targets = new LongOpenHashSet();
		for (int x = pos.getMinBlockX(); x <= pos.getMaxBlockX(); x++) {
			for (int z = pos.getMinBlockZ(); z <= pos.getMaxBlockZ(); z++) {
				int y = layout.centerY + Math.max(Math.abs(x - offset), Math.abs(z)) - 1;
				if (!level.isOutsideBuildHeight(y) && layout.ownerStorage(x, y, z, owner)) {
					targets.add(SectionPos.asLong(SectionPos.blockToSectionCoord(owner[0]),
						SectionPos.blockToSectionCoord(owner[1]), SectionPos.blockToSectionCoord(owner[2])));
				}
			}
		}
		var renderer = Minecraft.getInstance().levelRenderer;
		for (long node : targets) {
			renderer.setSectionDirty(SectionPos.x(node), SectionPos.y(node), SectionPos.z(node));
		}
	}

	/** Per owner face, the min and max section coordinates on each axis, or no ranges for a section with none. */
	private static int[][] rangesAcross(SeamLayout layout, int sectionX, int sectionY, int sectionZ) {
		int minX = SectionPos.sectionToBlockCoord(sectionX) - 1;
		int minY = SectionPos.sectionToBlockCoord(sectionY) - 1;
		int minZ = SectionPos.sectionToBlockCoord(sectionZ) - 1;
		int[] owner = new int[3];
		int outsideCorners = 0;
		for (int corner = 0; corner < 8; corner++) {
			if (outside(layout, minX + ((corner & 1) != 0 ? 17 : 0), minY + ((corner & 2) != 0 ? 17 : 0), minZ + ((corner & 4) != 0 ? 17 : 0), owner)) {
				outsideCorners++;
			}
		}
		// The wedge and the box are convex, so with all corners inside the wedge the whole box is. With all corners
		// and the center outside, the whole section is outside its wedge and draws nothing.
		if (outsideCorners == 0 || outsideCorners == 8 && outside(layout, minX + 9, minY + 9, minZ + 9, owner)) {
			return NO_RANGES;
		}
		int[][] ranges = new int[SeamLayout.FACES.length][];
		for (int dx = 0; dx <= 17; dx++) {
			for (int dy = 0; dy <= 17; dy++) {
				boolean side = dx == 0 || dx == 17 || dy == 0 || dy == 17;
				for (int dz = 0; dz <= 17; dz += side ? 1 : 17) {
					if (!outside(layout, minX + dx, minY + dy, minZ + dz, owner)) {
						continue;
					}
					int face = layout.regionOfX(owner[0]);
					int[] range = ranges[face];
					if (range == null) {
						range = ranges[face] = new int[] {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
					}
					for (int axis = 0; axis < 3; axis++) {
						int section = SectionPos.blockToSectionCoord(owner[axis]);
						range[axis] = Math.min(range[axis], section);
						range[axis + 3] = Math.max(range[axis + 3], section);
					}
				}
			}
		}
		return ranges;
	}

	/** True when a storage position is outside its wedge, with the position of the real block in {@code owner}. */
	private static boolean outside(SeamLayout layout, int x, int y, int z, int[] owner) {
		return layout.ownerStorage(x, y, z, owner) && (owner[0] != x || owner[1] != y || owner[2] != z);
	}

	public static void reset() {
		sections.values().forEach(Section::releaseBuffers);
		sections.clear();
		visible.clear();
		pending.clear();
		pending.addAll(chunks);
		dispatcher = null;
		lastSortCamera = null;
		lastSortFace = -1;
	}

	public static void clear() {
		seamRanges.clear();
		chunks.clear();
		reset();
	}

	public static void prepare(LevelRenderer renderer, ClientLevel level, Vec3 camera) {
		visible.clear();
		var layout = SeamClient.layout;
		var current = renderer.getSectionRenderDispatcher();
		int face = layout == null ? -1 : SeamInteraction.regionFace(layout, camera.x, camera.z);
		if (face < 0 || current == null || SeamClient.SODIUM) {
			return;
		}
		if (dispatcher != current) {
			reset();
			dispatcher = current;
		}
		scanPending(level, current);
		var frustum = renderer.getFrustum();
		for (Section section : sections.values()) {
			int other = SeamInteraction.regionFace(layout, section.getOrigin().getX() + 8.0, section.getOrigin().getZ() + 8.0);
			if (other < 0 || SeamClient.faceHidden(layout, camera, other)) {
				continue;
			}
			int[] motion = layout.motion(other, face);
			if (motion[4] == -1 && !SeamClient.seesOpposite(layout, camera, Minecraft.getInstance().options.getEffectiveRenderDistance() * 16.0)) {
				continue;
			}
			AABB bounds = section.shownBox(motion);
			if (frustum == null || frustum.isVisible(bounds)) {
				Vec3 origin = SeamInteraction.move(motion, Vec3.atLowerCornerOf(section.getOrigin()));
				double distance = bounds.getCenter().distanceToSqr(camera);
				section.camera = SeamInteraction.move(layout.motion(face, other), camera);
				section.distance = distance;
				visible.add(new Visible(section, motion, origin, distance));
			}
		}
		visible.sort(Comparator.comparingDouble(Visible::distance));
		RenderRegionCache cache = new RenderRegionCache();
		int built = 0;
		boolean sync = false;
		for (Visible draw : visible) {
			Section section = draw.section();
			if (!section.isDirty()) {
				continue;
			}
			if (!sync && section.isDirtyFromPlayer()) {
				current.rebuildSectionSync(section, cache);
				sync = true;
			} else {
				section.rebuildSectionAsync(current, cache);
			}
			section.setNotDirty();
			if (++built == BUILDS_PER_FRAME) {
				break;
			}
		}
		if (lastSortFace != face || lastSortCamera == null || lastSortCamera.distanceToSqr(camera) > 1.0) {
			lastSortFace = face;
			lastSortCamera = camera;
			int sorted = 0;
			for (Visible draw : visible) {
				if (draw.section().resortTransparency(RenderType.translucent(), current) && ++sorted == SORTS_PER_FRAME) {
					break;
				}
			}
		}
	}

	private static void scanPending(ClientLevel level, SectionRenderDispatcher current) {
		while (!pending.isEmpty()) {
			long column = pending.removeFirstLong();
			int x = ChunkPos.getX(column);
			int z = ChunkPos.getZ(column);
			var chunk = level.getChunkSource().getChunk(x, z, ChunkStatus.FULL, false);
			if (chunk == null) {
				continue;
			}
			var blocks = chunk.getSections();
			for (int index = 0; index < blocks.length; index++) {
				int y = chunk.getSectionYFromSectionIndex(index);
				long node = SectionPos.asLong(x, y, z);
				Section section = sections.get(node);
				if (blocks[index].hasOnlyAir()) {
					if (section != null) {
						section.releaseBuffers();
						sections.remove(node);
					}
				} else if (section == null) {
					sections.put(node, new Section(current, SectionPos.of(x, y, z).origin(), column));
				} else {
					section.setDirty(false);
				}
			}
		}
	}

	public static List<Section> blockEntitySections() {
		var result = new ArrayList<Section>();
		for (Visible draw : visible) {
			var section = draw.section();
			if (!section.getCompiled().getRenderableBlockEntities().isEmpty() || !section.globalBlockEntities().isEmpty()) {
				result.add(section);
			}
		}
		// Beacons and other globally visible renderers can extend outside the bounds of their section.
		for (Section section : sections.values()) {
			if (!section.globalBlockEntities().isEmpty() && !result.contains(section)) {
				result.add(section);
			}
		}
		return result;
	}

	public static void draw(RenderType layer, Vec3 camera, Matrix4f modelView) {
		if (visible.isEmpty()) {
			return;
		}
		var shader = RenderSystem.getShader();
		if (shader == null) {
			return;
		}
		boolean reverse = layer == RenderType.translucent();
		var position = shader.CHUNK_OFFSET;
		var transform = shader.MODEL_VIEW_MATRIX;
		if (transform == null) {
			return;
		}
		Matrix4f matrix = new Matrix4f();
		Matrix4f rotation = new Matrix4f();
		if (position != null) {
			position.set(0.0F, 0.0F, 0.0F);
			position.upload();
		}
		var layout = SeamClient.layout;
		var lightmaps = (FaceLightmapAccess) Minecraft.getInstance().gameRenderer.lightTexture();
		int vanillaLight = RenderSystem.getShaderTexture(2);
		int currentFace = layout == null ? -1 : SeamInteraction.regionFace(layout, camera.x, camera.z);
		int boundLight = layout == null ? -1 : lightmaps.cubism$terrainLightmap(layout, currentFace);
		if (boundLight < 0) boundLight = vanillaLight;
		try {
			for (int i = 0; i < visible.size(); i++) {
				Visible draw = visible.get(reverse ? visible.size() - i - 1 : i);
				Section section = draw.section();
				if (section.getCompiled().isEmpty(layer)) {
					continue;
				}
				var storage = section.getOrigin();
				int face = layout == null ? -1 : SeamInteraction.regionFace(layout, storage.getX() + 8.0, storage.getZ() + 8.0);
				int faceLight = layout == null ? -1 : lightmaps.cubism$terrainLightmap(layout, face);
				if (faceLight < 0) faceLight = vanillaLight;
				if (faceLight != boundLight) {
					shader.setSampler("Sampler2", faceLight);
					shader.apply();
					boundLight = faceLight;
				}
				Vec3 origin = draw.origin();
				int[] r = draw.motion();
				rotation.set(r[0], r[3], r[6], 0, r[1], r[4], r[7], 0, r[2], r[5], r[8], 0, 0, 0, 0, 1);
				matrix.set(modelView).translate((float) (origin.x - camera.x), (float) (origin.y - camera.y), (float) (origin.z - camera.z))
					.mul(rotation);
				transform.set(matrix);
				transform.upload();
				VertexBuffer buffer = section.getBuffer(layer);
				buffer.bind();
				buffer.draw();
			}
		} finally {
			if (boundLight != vanillaLight) {
				shader.setSampler("Sampler2", vanillaLight);
				shader.apply();
			}
			transform.set(modelView);
			transform.upload();
		}
	}

	private record Visible(Section section, int[] motion, Vec3 origin, double distance) {}

	public static final class Section extends SectionRenderDispatcher.RenderSection {
		private final long column;
		private volatile Vec3 camera = Vec3.ZERO;
		private volatile List<BlockEntity> globalBlockEntities = List.of();
		private double distance;
		private int @Nullable [] cachedMotion;
		private @Nullable AABB cachedBox;

		private Section(SectionRenderDispatcher owner, BlockPos origin, long column) {
			owner.super(-1, origin.getX(), origin.getY(), origin.getZ());
			this.column = column;
		}

		public List<BlockEntity> globalBlockEntities() {
			return this.globalBlockEntities;
		}

		public void setGlobalBlockEntities(java.util.Collection<BlockEntity> entities) {
			this.globalBlockEntities = List.copyOf(entities);
		}

		private AABB shownBox(int[] motion) {
			AABB shown = this.cachedBox;
			if (shown == null || this.cachedMotion != motion) {
				Vec3 p = Vec3.atLowerCornerOf(this.getOrigin());
				this.cachedBox = shown = new AABB(SeamInteraction.move(motion, p), SeamInteraction.move(motion, p.add(16, 16, 16)));
				this.cachedMotion = motion;
			}
			return shown;
		}

		@Override
		public boolean hasAllNeighbors() {
			// Missing border chunks are rebuilt when they arrive, as they may live on a different face.
			return true;
		}

		@Override
		protected double getDistToPlayerSqr() {
			return this.distance;
		}

		public VertexSorting seamSorting() {
			Vec3 offset = this.camera.subtract(Vec3.atLowerCornerOf(this.getOrigin()));
			return VertexSorting.byDistance((float) offset.x, (float) offset.y, (float) offset.z);
		}
	}
}
