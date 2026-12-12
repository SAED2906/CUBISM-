package dev.cubism.client.render;

import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.VertexFormat;
import java.io.IOException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.client.renderer.texture.AbstractTexture;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.joml.Vector4f;
import org.jspecify.annotations.Nullable;

public enum CelestialShaders {
	AIR("extended_air", DefaultVertexFormat.POSITION),
	PLANET("extended_planet", DefaultVertexFormat.POSITION_COLOR),
	RINGS("planet_rings", DefaultVertexFormat.POSITION),
	SUN("solar_cube", DefaultVertexFormat.POSITION_TEX),
	PILLARS("end_pillar", DefaultVertexFormat.POSITION_TEX_COLOR),
	CLOUD("folded_cloud", DefaultVertexFormat.POSITION_COLOR);

	private final String name;
	private final VertexFormat format;
	private @Nullable ShaderInstance shader;

	CelestialShaders(String name, VertexFormat format) {
		this.name = name;
		this.format = format;
	}

	public static void register(RegisterShadersEvent event) throws IOException {
		TerrainLightBlend.register(event);
		for (CelestialShaders program : values()) {
			var id = ResourceLocation.fromNamespaceAndPath("cubism", program.name);
			event.registerShader(new ShaderInstance(event.getResourceProvider(), id, program.format), shader -> program.shader = shader);
		}
	}

	boolean ready() {
		return this.shader != null;
	}

	ShaderInstance bind(Matrix4f modelView, Matrix4f projection, Matrix4f frame, Vector4f parameters,
		@Nullable Vector3f sun, @Nullable AbstractTexture texture) {
		ShaderInstance program = java.util.Objects.requireNonNull(this.shader);
		program.setDefaultUniforms(VertexFormat.Mode.TRIANGLES, modelView, projection, Minecraft.getInstance().getWindow());
		program.safeGetUniform("CubismFrame").set(frame);
		program.safeGetUniform("CubismParameters").set(parameters);
		if (sun != null) {
			program.safeGetUniform("CubismSun").set(sun);
		}
		if (texture != null) {
			program.setSampler("Sampler0", texture);
		}
		program.apply();
		return program;
	}
}
