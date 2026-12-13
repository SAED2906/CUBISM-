package dev.cubism.client.render;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.UniformType;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.HashMap;
import java.util.Map;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BlendFunction;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import dev.cubism.cube.PlanetDefinition;
import dev.cubism.cube.SeamLayout;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ARGB;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;

/** A shared annulus mesh. Each planet supplies its radii, tilt and color through the sky uniforms. */
final class PlanetRings {
	private static final int SIDES = 128;
	private static final int VERTICES = SIDES * 6;
	private static final Identifier SHADER = Identifier.fromNamespaceAndPath("cubism", "core/planet_rings");
	private static final RenderPipeline PIPELINE = RenderPipelines.register(
		RenderPipeline.builder(RenderPipelines.MATRICES_FOG_SNIPPET)
			.withLocation(Identifier.fromNamespaceAndPath("cubism", "pipeline/planet_rings"))
			.withBindGroupLayout(BindGroupLayout.builder().withUniform("RingStyle", UniformType.UNIFORM_BUFFER).build())
			.withVertexShader(SHADER)
			.withFragmentShader(SHADER)
			.withVertexBinding(0, DefaultVertexFormat.POSITION)
			.withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
			.withCull(false)
			.withColorTargetState(new ColorTargetState(BlendFunction.TRANSLUCENT_PREMULTIPLIED_ALPHA))
			.build()
	);
	private static @Nullable GpuBuffer mesh;
	private static final Map<PlanetDefinition.Rings, GpuBuffer> STYLES = new HashMap<>();

	private PlanetRings() {}

	static void prepare(PlanetDefinition.Rings rings) {
		STYLES.computeIfAbsent(rings, style -> {
			ByteBuffer data = ByteBuffer.allocateDirect(48).order(ByteOrder.nativeOrder());
			putColor(data, style.innerColor().orElse(style.color()), style.innerColor().isPresent());
			putColor(data, style.outerColor().orElse(style.color()), style.outerColor().isPresent());
			data.putFloat(style.opacity()).putFloat(style.fill()).putFloat(0.0F).putFloat(0.0F).flip();
			return RenderSystem.getDevice().createBuffer(() -> "Ring appearance", GpuBuffer.USAGE_UNIFORM, data);
		});
		if (mesh != null && !mesh.isClosed()) {
			return;
		}
		try (var bytes = ByteBufferBuilder.exactlySized(VERTICES * DefaultVertexFormat.POSITION.getVertexSize())) {
			var builder = new BufferBuilder(bytes, PrimitiveTopology.TRIANGLES, DefaultVertexFormat.POSITION);
			float x = 1.0F, z = 0.0F;
			for (int i = 1; i <= SIDES; i++) {
				double angle = 2.0 * Math.PI * i / SIDES;
				float nextX = (float) Math.cos(angle), nextZ = (float) Math.sin(angle);
				builder.addVertex(x, 0, z);
				builder.addVertex(x, 1, z);
				builder.addVertex(nextX, 1, nextZ);
				builder.addVertex(x, 0, z);
				builder.addVertex(nextX, 1, nextZ);
				builder.addVertex(nextX, 0, nextZ);
				x = nextX;
				z = nextZ;
			}
			try (var vertices = builder.buildOrThrow()) {
				mesh = RenderSystem.getDevice().createBuffer(() -> "Planet rings", GpuBuffer.USAGE_VERTEX, vertices.vertexBuffer());
			}
		}
	}

	static void closeStyles() {
		STYLES.values().forEach(GpuBuffer::close);
		STYLES.clear();
	}

	private static void putColor(ByteBuffer data, int color, boolean specified) {
		data.putFloat(ARGB.redFloat(color)).putFloat(ARGB.greenFloat(color)).putFloat(ARGB.blueFloat(color))
			.putFloat(specified ? 1.0F : 0.0F);
	}

	static void draw(RenderPass pass, Matrix4f frame, Vector3f sun, SeamLayout layout, PlanetDefinition.Rings rings, boolean foreground) {
		GpuBuffer vertices = mesh;
		var style = STYLES.get(rings);
		if (style == null || vertices == null || vertices.isClosed()) {
			return;
		}
		var ringFrame = new Matrix4f(frame).m03(rings.innerRadius() * layout.radius).m13(rings.outerRadius() * layout.radius)
			.m23((float) Math.toRadians(rings.tiltDegrees())).m33((float) (layout.radius * layout.polarScale()));
		int color = rings.color();
		var tint = new Vector4f(ARGB.redFloat(color), ARGB.greenFloat(color), ARGB.blueFloat(color), foreground ? 1.0F : -1.0F);
		var transforms = RenderSystem.getDynamicUniforms().writeTransform(RenderSystem.getModelViewMatrixCopy(), tint, sun, ringFrame);
		pass.pushDebugGroup(() -> "Planet rings");
		pass.setPipeline(RenderSystem.getCompiledPipeline(PIPELINE));
		RenderSystem.bindDefaultUniforms(pass);
		pass.setUniform("DynamicTransforms", transforms);
		pass.setUniform("RingStyle", style);
		pass.setVertexBuffer(0, vertices.slice());
		pass.draw(VERTICES, 1, 0, 0);
		pass.popDebugGroup();
	}
}
