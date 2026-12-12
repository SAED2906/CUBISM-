package dev.cubism.client.render;

import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import dev.cubism.client.FaceLightmapAccess;
import dev.cubism.client.SeamClient;
import dev.cubism.cube.SeamLayout;
import dev.cubism.seam.SeamInteraction;
import dev.cubism.time.CubeTime;
import java.io.IOException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.ShaderInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.event.RegisterShadersEvent;
import org.jspecify.annotations.Nullable;

/** Draws each section with the light of its own face and a transition to the four neighboring faces. */
public final class TerrainLightBlend {
	private static final String[] NEIGHBORS = {"LightPositiveX", "LightNegativeX", "LightPositiveZ", "LightNegativeZ"};
	private static final int[][] ADJACENT = adjacentFaces();
	private static @Nullable ShaderInstance program;

	private final SeamLayout layout;
	private final FaceLightmapAccess maps;
	private final int vanillaLight;
	private final ShaderInstance shader;
	private final @Nullable Uniform sectionOrigin;
	private int boundFace = Integer.MIN_VALUE;
	private int cameraOriginFace = Integer.MIN_VALUE;

	private TerrainLightBlend(SeamLayout layout, FaceLightmapAccess maps, ShaderInstance shader) {
		this.layout = layout;
		this.maps = maps;
		this.shader = shader;
		this.vanillaLight = RenderSystem.getShaderTexture(2);
		this.sectionOrigin = shader.getUniform("FaceSectionOrigin");
	}

	public static void register(RegisterShadersEvent event) throws IOException {
		var id = ResourceLocation.fromNamespaceAndPath("cubism", "terrain_light_blend");
		event.registerShader(new ShaderInstance(event.getResourceProvider(), id, DefaultVertexFormat.BLOCK), shader -> program = shader);
	}

	public static ShaderInstance selectShader(ShaderInstance vanilla) {
		var layout = SeamClient.layout;
		var shader = program;
		if (layout == null || shader == null || access().cubism$terrainLightmap(layout, 0) < 0) {
			return vanilla;
		}
		float cutoff = switch (vanilla.getName()) {
			case "rendertype_solid", "rendertype_translucent" -> 0.0F;
			case "rendertype_cutout", "rendertype_tripwire" -> 0.1F;
			case "rendertype_cutout_mipped" -> 0.5F;
			default -> -1.0F;
		};
		if (cutoff < 0.0F) {
			return vanilla;
		}
		shader.safeGetUniform("AlphaCutoff").set(cutoff);
		shader.safeGetUniform("BlendWidth").set(layout.hasAtmosphere() ? (float) CubeTime.EDGE_BLEND : Math.max(4.0F, layout.edgeRounding()));
		return shader;
	}

	public static @Nullable TerrainLightBlend begin(ShaderInstance shader) {
		var layout = SeamClient.layout;
		if (layout == null) {
			return null;
		}
		var maps = access();
		return maps.cubism$terrainLightmap(layout, 0) < 0 ? null : new TerrainLightBlend(layout, maps, shader);
	}

	/** Ordinary sections already supply their position relative to the camera in ChunkOffset. */
	public void nativeSection(BlockPos origin, double cameraX, double cameraY, double cameraZ) {
		int face = this.bindFace(origin);
		if (face != this.cameraOriginFace) {
			this.cameraOriginFace = face;
			this.setOrigin(face, cameraX, cameraY, cameraZ);
		}
	}

	/** A folded section has no ChunkOffset, so it supplies the unfurled section origin directly. */
	public void section(BlockPos origin) {
		int face = this.bindFace(origin);
		this.setOrigin(face, origin.getX(), origin.getY(), origin.getZ());
		this.cameraOriginFace = Integer.MIN_VALUE;
	}

	private int bindFace(BlockPos section) {
		int face = SeamInteraction.regionFace(this.layout, section.getX() + 8.0, section.getZ() + 8.0);
		if (face == this.boundFace) {
			return face;
		}
		this.boundFace = face;
		int own = this.maps.cubism$terrainLightmap(this.layout, face);
		this.shader.setSampler("Sampler2", own < 0 ? this.vanillaLight : own);
		if (this.sectionOrigin != null) {
			for (int i = 0; i < NEIGHBORS.length; i++) {
				int neighbor = own < 0 ? this.vanillaLight : this.maps.cubism$terrainLightmap(this.layout, ADJACENT[face][i]);
				this.shader.setSampler(NEIGHBORS[i], neighbor < 0 ? own : neighbor);
			}
		}
		this.shader.apply();
		return face;
	}

	private void setOrigin(int face, double x, double y, double z) {
		if (this.sectionOrigin != null && face >= 0 && face < SeamLayout.FACES.length) {
			this.sectionOrigin.set((float) (x - this.layout.offsetX(face) - 0.5),
				(float) (y - this.layout.offsetY(face) - 0.5), (float) (z - this.layout.offsetZ(face) - 0.5));
			this.sectionOrigin.upload();
		}
	}

	public void restore() {
		this.shader.setSampler("Sampler2", this.vanillaLight);
		this.shader.apply();
	}

	private static FaceLightmapAccess access() {
		return (FaceLightmapAccess) Minecraft.getInstance().gameRenderer.lightTexture();
	}

	private static int[][] adjacentFaces() {
		var faces = SeamLayout.FACES;
		int[][] result = new int[faces.length][NEIGHBORS.length];
		for (int face = 0; face < faces.length; face++) {
			int[] rotation = SeamLayout.rotation(faces[face]);
			for (int side = 0; side < NEIGHBORS.length; side++) {
				int axis = side < 2 ? 0 : 2;
				int sign = (side & 1) == 0 ? 1 : -1;
				for (int other = 0; other < faces.length; other++) {
					var normal = faces[other].getNormal();
					if (normal.getX() == sign * rotation[axis] && normal.getY() == sign * rotation[axis + 3]
						&& normal.getZ() == sign * rotation[axis + 6]) {
						result[face][side] = other;
						break;
					}
				}
			}
		}
		return result;
	}
}
