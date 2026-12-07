package dev.cubism.client.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.textures.FilterMode;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.ResourceLocation;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;

final class SolarView {
	private static final ResourceLocation TEXTURE = ResourceLocation.withDefaultNamespace("textures/environment/celestial/sun.png");
	private static final RenderPipeline PIPELINE = RenderPipelines.register(
		RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
			.withLocation(ResourceLocation.fromNamespaceAndPath("cubism", "pipeline/solar_cube"))
			.withVertexShader(ResourceLocation.fromNamespaceAndPath("cubism", "core/solar_cube"))
			.withFragmentShader(ResourceLocation.fromNamespaceAndPath("cubism", "core/solar_cube"))
			.withBindGroupLayout(BindGroupLayouts.SAMPLER0)
			.withVertexBinding(0, DefaultVertexFormat.POSITION_TEX)
			.withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
			.withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA))
			.build()
	);
	private static @Nullable GpuBuffer mesh;
	private static @Nullable AbstractTexture texture;

	private SolarView() {}

	static void prepare(int radius) {
		texture = Minecraft.getInstance().getTextureManager().getTexture(TEXTURE);
		if (mesh == null || mesh.isClosed()) {
			mesh = build(radius);
		}
	}

	static void draw(RenderPass pass, Matrix4f frame, float exposure, float visibility) {
		GpuBuffer vertices = mesh;
		AbstractTexture sunTexture = texture;
		if (vertices == null || sunTexture == null) {
			return;
		}
		var transforms = RenderSystem.getDynamicUniforms().writeTransform(
			RenderSystem.getModelViewMatrixCopy(), new Vector4f(exposure, visibility, 0, 0), new Vector3f(), frame);
		pass.pushDebugGroup(() -> "Solar cube");
		pass.setPipeline(RenderSystem.getCompiledPipeline(PIPELINE));
		RenderSystem.bindDefaultUniforms(pass);
		pass.setUniform("DynamicTransforms", transforms);
		pass.setUniform("Sampler0", sunTexture.getTextureView(), RenderSystem.getSamplerCache().getRepeat(FilterMode.NEAREST));
		pass.setVertexBuffer(0, vertices.slice());
		pass.draw(36, 1, 0, 0);
		pass.popDebugGroup();
	}

	private static GpuBuffer build(float radius) {
		try (var bytes = ByteBufferBuilder.exactlySized(36 * DefaultVertexFormat.POSITION_TEX.getVertexSize())) {
			var buffer = new BufferBuilder(bytes, PrimitiveTopology.TRIANGLES, DefaultVertexFormat.POSITION_TEX);
			for (int axis = 0; axis < 3; axis++) {
				for (int sign : new int[] {-1, 1}) {
					int[] order = sign > 0 ? new int[] {0, 1, 3, 3, 2, 0} : new int[] {0, 2, 3, 3, 1, 0};
					for (int corner : order) {
						float u = corner & 1;
						float v = corner >> 1;
						var point = new Vector3f().setComponent(axis, sign * radius)
							.setComponent((axis + 1) % 3, (2.0F * u - 1.0F) * radius)
							.setComponent((axis + 2) % 3, (2.0F * v - 1.0F) * radius);
						buffer.addVertex(point.x, point.y, point.z).setUv(u, 1.0F - v);
					}
				}
			}
			try (var data = buffer.buildOrThrow()) {
				return RenderSystem.getDevice().createBuffer(() -> "Solar cube", 32, data.vertexBuffer());
			}
		}
	}
}
