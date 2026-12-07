package dev.cubism.client.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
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
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.phys.AABB;
import net.minecraft.core.BlockPos;
import org.jspecify.annotations.Nullable;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector4f;

public final class EndPillarRenderer {
	private static final ResourceLocation SHADER = ResourceLocation.fromNamespaceAndPath("cubism", "core/end_pillar");
	private static final RenderPipeline PIPELINE = RenderPipelines.register(
		RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
			.withLocation(ResourceLocation.fromNamespaceAndPath("cubism", "pipeline/end_pillar"))
			.withVertexShader(SHADER).withFragmentShader(SHADER)
			.withBindGroupLayout(BindGroupLayouts.SAMPLER0)
			.withVertexBinding(0, DefaultVertexFormat.POSITION_TEX_COLOR)
			.withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
			.withDepthStencilState(DepthStencilState.DEFAULT)
			.withColorTargetState(ColorTargetState.DEFAULT)
			.withCull(false)
			.build()
	);
	private static final int[][] FACES = {
		{0, 4, 6, 2}, {1, 3, 7, 5}, {0, 1, 5, 4},
		{2, 6, 7, 3}, {0, 2, 3, 1}, {4, 5, 7, 6}
	};
	private static final int[] TRIANGLES = {0, 1, 2, 0, 2, 3};
	private static final int[] SHADES = {165, 191, 128, 255, 178, 204};
	private static final Map<Material, Mesh> MESHES = new EnumMap<>(Material.class);

	private EndPillarRenderer() {}
	public static void init() {}

	public static void prepare(Vec3 camera) {
		SeamLayout layout = cameraLayout(camera);
		if (layout != null && layout.gridId().equals(EndPlanet.ID)) {
			for (Material material : Material.values()) {
				MESHES.computeIfAbsent(material, EndPillarRenderer::build);
			}
		}
	}

	public static void draw(RenderPass pass, Matrix4fc modelView, Vec3 camera) {
		SeamLayout layout = cameraLayout(camera);
		if (layout == null || modelView == null || MESHES.isEmpty()) {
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
		var transforms = RenderSystem.getDynamicUniforms().writeTransform(frame, new Vector4f(1, 1, 1, visibility), new Vector3f(), new Matrix4f());
		pass.setPipeline(RenderSystem.getCompiledPipeline(PIPELINE));
		RenderSystem.bindDefaultUniforms(pass);
		pass.setUniform("DynamicTransforms", transforms);
		for (Mesh mesh : MESHES.values()) {
			pass.setUniform("Sampler0", mesh.texture.getTextureView(), mesh.texture.getSampler());
			pass.setVertexBuffer(0, mesh.vertices.slice());
			pass.draw(mesh.count, 1, 0, 0);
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

	private record Mesh(AbstractTexture texture, GpuBuffer vertices, int count) {}

	private static Mesh build(Material material) {
		try (var allocation = new ByteBufferBuilder(1024 * 1024)) {
			var vertices = new BufferBuilder(allocation, PrimitiveTopology.TRIANGLES, DefaultVertexFormat.POSITION_TEX_COLOR);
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
				return new Mesh(texture, RenderSystem.getDevice().createBuffer(() -> "End pillars " + name, GpuBuffer.USAGE_VERTEX, mesh.vertexBuffer()),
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
