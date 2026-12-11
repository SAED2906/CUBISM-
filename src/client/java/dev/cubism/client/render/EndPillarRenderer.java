package dev.cubism.client.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import dev.cubism.cube.SeamLayout;
import dev.cubism.end.EndPillarGrids;
import dev.cubism.end.EndPillarGrids.Material;
import dev.cubism.end.EndPlanet;
import dev.cubism.seam.SeamInteraction;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.Set;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.minecraft.core.BlockPos;
import org.jspecify.annotations.Nullable;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector4f;

public final class EndPillarRenderer {
	private static final int[][] FACES = {
		{0, 4, 6, 2}, {1, 3, 7, 5}, {0, 1, 5, 4},
		{2, 6, 7, 3}, {0, 2, 3, 1}, {4, 5, 7, 6}
	};
	private static final int[] TRIANGLES = {0, 1, 2, 0, 2, 3};
	private static final int[] SHADES = {165, 191, 128, 255, 178, 204};
	private static final Map<Material, Mesh> MESHES = new EnumMap<>(Material.class);

	private EndPillarRenderer() {}

	public static void prepare(Vec3 camera) {
		SeamLayout layout = cameraLayout(camera);
		if (layout != null && layout.gridId().equals(EndPlanet.ID)) {
			for (Material material : Material.values()) {
				MESHES.computeIfAbsent(material, EndPillarRenderer::build);
			}
		}
	}

	public static void draw(Matrix4fc modelView, Matrix4f projection, Vec3 camera) {
		SeamLayout layout = cameraLayout(camera);
		if (layout == null || modelView == null || MESHES.isEmpty() || !CelestialShaders.PILLARS.ready()) {
			return;
		}
		int face = SeamInteraction.regionFace(layout, camera.x, camera.z);
		if (face < 0) {
			return;
		}
		Vec3 offset = EndPillarGrids.storage(layout, face, Vec3.ZERO).subtract(camera);
		float visibility = EndCloak.visibility(offset.length());
		if (visibility <= 0) {
			return;
		}
		int[] r = layout.rotation(face);
		double time = EndOrbitClock.frame();
		Matrix4f frame = new Matrix4f(modelView)
			.translate((float) offset.x, (float) offset.y, (float) offset.z)
			.mul(new Matrix4f(
				r[0], r[1], r[2], 0,
				r[3], r[4], r[5], 0,
				r[6], r[7], r[8], 0,
				0, 0, 0, 1))
			.rotateY((float) EndPillarGrids.angle(time));
		RenderSystem.enableDepthTest();
		RenderSystem.depthMask(true);
		RenderSystem.disableCull();
		try {
			for (Mesh mesh : MESHES.values()) {
				var program = CelestialShaders.PILLARS.bind(frame, projection, new Matrix4f(),
					new Vector4f(1, 1, 1, visibility), null, mesh.texture);
				try {
					mesh.vertices.bind();
					mesh.vertices.draw(0, mesh.count);
				} finally {
					CelestialMesh.unbind();
					program.clear();
				}
			}
		} finally {
			RenderSystem.enableCull();
		}
	}

	private static @Nullable SeamLayout cameraLayout(Vec3 camera) {
		var level = Minecraft.getInstance().level;
		if (level == null || camera == null) {
			return null;
		}
		var layout = SeamLayout.at(level, BlockPos.containing(camera));
		return layout != null && layout.gridId().equals(EndPlanet.ID) ? layout : null;
	}

	public static void close() {
		MESHES.values().forEach(mesh -> mesh.vertices.close());
		MESHES.clear();
	}

	private record Mesh(AbstractTexture texture, CelestialMesh vertices, int count) {}

	private static Mesh build(Material material) {
		try (var allocation = new ByteBufferBuilder(1024 * 1024)) {
			var vertices = new BufferBuilder(allocation, VertexFormat.Mode.TRIANGLES, DefaultVertexFormat.POSITION_TEX_COLOR);
			for (var grid : EndPillarGrids.GRIDS) {
				for (var pillar : grid.pillars()) {
					Set<BlockPos> columns = new HashSet<>();
					if (material == Material.OBSIDIAN) {
						for (var piece : pillar.pieces()) {
							if (piece.material() == Material.OBSIDIAN) {
								columns.add(BlockPos.containing(piece.bounds().getCenter()));
							}
						}
					}
					for (var piece : pillar.pieces()) {
						if (piece.material() != material) {
							continue;
						}
						int hidden = 0;
						if (material == Material.OBSIDIAN) {
							BlockPos column = BlockPos.containing(piece.bounds().getCenter());
							if (columns.contains(column.west())) hidden |= 1;
							if (columns.contains(column.east())) hidden |= 1 << 1;
							if (columns.contains(column.north())) hidden |= 1 << 4;
							if (columns.contains(column.south())) hidden |= 1 << 5;
						}
						box(vertices, piece.bounds().move(pillar.centre()), hidden);
					}
				}
			}
			try (var mesh = vertices.buildOrThrow()) {
				String name = material.name().toLowerCase(java.util.Locale.ROOT);
				var texture = Minecraft.getInstance().getTextureManager().getTexture(
					ResourceLocation.withDefaultNamespace("textures/block/" + name + ".png"));
				return new Mesh(texture, CelestialMesh.upload(DefaultVertexFormat.POSITION_TEX_COLOR, mesh.vertexBuffer()),
					mesh.drawState().vertexCount());
			}
		}
	}

	private static void box(BufferBuilder vertices, AABB box, int hidden) {
		for (int face = 0; face < FACES.length; face++) {
			if ((hidden & 1 << face) != 0) {
				continue;
			}
			for (int corner : TRIANGLES) {
				int i = FACES[face][corner];
				float x = (float) ((i & 1) == 0 ? box.minX : box.maxX);
				float y = (float) ((i & 2) == 0 ? box.minY : box.maxY);
				float z = (float) ((i & 4) == 0 ? box.minZ : box.maxZ);
				float u = face < 2 ? z : x;
				float v = face == 2 || face == 3 ? z : -y;
				int shade = SHADES[face];
				vertices.addVertex(x, y, z).setUv(u, v).setColor(shade, shade, shade, 255);
			}
		}
	}
}
