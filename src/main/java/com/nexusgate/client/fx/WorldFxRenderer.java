package com.nexusgate.client.fx;

import com.intra.lib.math.Colors;
import com.intra.lib.math.Ease;
import com.intra.lib.fx.CollapseField;
import com.intra.lib.fx.QuantumFx;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.intra.lib.render.LensRenderer;
import com.intra.lib.render.IntraRenderTypes;
import static com.intra.lib.render.RibbonGeometry.*;
import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * World-space relocation VFX drawn with the custom shaders: the space-time lenses (real refraction of the frame),
 * the connection beam from the core to the traveller, the orbital uplink from the crown, the sky beam coming down
 * at the destination, the reconstruction beam, the spatial rifts at the cores and the quantum fluctuations.
 * Timing comes from {@link RelocationTimeline}.
 */
public final class WorldFxRenderer {
    private static final int CYAN = TeleportFxController.CYAN;
    private static final int RED = TeleportFxController.RED;

    private WorldFxRenderer() {}

    public static void onRenderLevel(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        if (!TeleportFxController.anyActive()) return;

        Camera camera = event.getCamera();
        Vec3 cam = camera.getPosition();
        float partial = event.getPartialTick().getGameTimeDeltaPartialTick(true);
        float seconds = (TeleportFxController.ticks() + partial) / 20f;
        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        pose.translate(-cam.x, -cam.y, -cam.z);
        Matrix4f m = pose.last().pose();
        MultiBufferSource.BufferSource buffers = mc.renderBuffers().bufferSource();
        Vector3f right = new Vector3f(1, 0, 0).rotate(camera.rotation());
        Vector3f up = new Vector3f(0, 1, 0).rotate(camera.rotation());

        // Space-time distortion first: it refracts the finished frame, then the energy is drawn on top.
        buffers.endBatch();
        collectLenses(mc, cam, partial);
        LensRenderer.flush(m, right, up);

        VertexConsumer field = buffers.getBuffer(IntraRenderTypes.FIELD);
        // Origin: core → traveller connection, then the crown fires the orbital uplink.
        for (TeleportFxController.Charge c : TeleportFxController.charges()) {
            float t = c.progress(partial);
            Vec3 core = TeleportFxController.core(c.station);
            // The beam always ends on the focal point, which slides back along it into the core in phase D.
            Vec3 focal = TeleportFxController.focal(c.entityId, partial);
            float reach = RelocationTimeline.beamReach(t);
            float glow = RelocationTimeline.beamIntensity(t);
            if (reach > 0f && glow > 0f) {
                float d = RelocationTimeline.dissolve(t);
                beam(field, m, cam, core, core.lerp(focal, reach), 0.06f + 0.08f * d, argb(glow * (0.55f + 0.45f * d), CYAN), seconds);
            }
            float u = RelocationTimeline.uplink(t);
            if (u > 0f) uplink(field, m, TeleportFxController.crown(c.station), u, seconds, CYAN);
        }
        for (TeleportFxController.Burst b : TeleportFxController.bursts()) {
            float age = b.age(partial);
            if (age > 1f) continue;
            switch (b.kind()) {
                case DEPART -> {
                    // The transmission leaves: the orbital beam flares and dies away.
                    float k = RelocationTimeline.release(b.ticksSince(partial));
                    Vec3 crown = TeleportFxController.crown(b.station());
                    columnFade(field, m, crown, 0.08f + 0.3f * k, TeleportFxController.SKY_HEIGHT, argb(k, 0xCFFBFF), argb(0f, CYAN));
                    flatRing(field, m, crown, 0.3f + age * 2.5f, 0.18f, argb(k, CYAN), seconds * 4f, 32);
                }
                case CANCEL -> {
                    float k = 1f - age;
                    for (int i = 0; i < 3; i++) {
                        flatRing(field, m, b.pos().add(0, 0.2 + i * 0.75 - age * 0.3, 0), 0.9f * k, 0.1f, argb(k, RED), seconds * 6f, 32);
                    }
                }
            }
        }
        // Destination: the sky beam comes down, the core wakes, the core reaches the arrival spot.
        for (TeleportFxController.Reception r : TeleportFxController.receptions()) {
            float a = r.age(partial);
            Vec3 crown = TeleportFxController.crown(r.station());
            float reach = RelocationTimeline.skyReach(a);
            float sky = RelocationTimeline.skyIntensity(a);
            if (sky > 0f && reach > 0f) {
                float h = TeleportFxController.SKY_HEIGHT * reach;
                Vec3 front = crown.add(0, TeleportFxController.SKY_HEIGHT - h, 0);
                columnFade(field, m, front, 0.1f + 0.1f * sky, h, argb(sky, 0xCFFBFF), argb(sky * 0.15f, CYAN));
                if (reach >= 1f) uplink(field, m, crown, sky * 0.8f, seconds, CYAN);
            }
            float rebuild = RelocationTimeline.rebuildIntensity(a);
            float rr = RelocationTimeline.rebuildReach(a);
            if (rebuild > 0f && rr > 0f) {
                Vec3 core = TeleportFxController.core(r.station());
                Vec3 focal = TeleportFxController.focal(r.entityId(), partial);
                float built = 1f - RelocationTimeline.reconstruct(a);
                beam(field, m, cam, core, core.lerp(focal, rr), 0.14f - 0.08f * built, argb(rebuild, CYAN), seconds);
            }
        }
        buffers.endBatch(IntraRenderTypes.FIELD);

        // Spatial distortion: the core folds space as matter is sent off, and again as it is received.
        VertexConsumer rift = buffers.getBuffer(IntraRenderTypes.RIFT);
        for (TeleportFxController.Burst b : TeleportFxController.bursts()) {
            float age = b.age(partial);
            if (age > 1f || b.kind() != TeleportFxController.BurstKind.DEPART) continue;
            float size = 0.9f * (1f - age) * (1f - age) + 0.05f;
            billboard(rift, m, TeleportFxController.core(b.station()), right, up, size, argb(1f - age * age, CYAN));
        }
        for (TeleportFxController.Reception r : TeleportFxController.receptions()) {
            float a = r.age(partial);
            float k = smooth(6f, 12f, a) * (1f - smooth(16f, 26f, a));
            if (k > 0f) billboard(rift, m, TeleportFxController.core(r.station()), right, up, 0.8f * k, argb(k, CYAN));
        }
        buffers.endBatch(IntraRenderTypes.RIFT);

        // Quantum fluctuations, over everything else.
        if (QuantumFx.any()) {
            QuantumFx.render(buffers.getBuffer(IntraRenderTypes.FRAGMENT), m, partial);
            buffers.endBatch(IntraRenderTypes.FRAGMENT);
        }
        pose.popPose();
    }

    /**
     * Where space bends this frame: around each body (growing with its instability and conversion), in the cores
     * while they absorb or emit matter, along the beams, and around the larger fragments.
     */
    private static void collectLenses(Minecraft mc, Vec3 cam, float partial) {
        boolean firstPerson = mc.options.getCameraType().isFirstPerson();
        int self = mc.player != null ? mc.player.getId() : -1;
        for (TeleportFxController.Charge c : TeleportFxController.charges()) {
            float t = c.progress(partial);
            Vec3 core = TeleportFxController.core(c.station);
            Vec3 focal = TeleportFxController.focal(c.entityId, partial);
            float seed = (c.entityId * 0.618f) % 1f;
            // Your own body lens would fill the whole first-person view.
            if (!(firstPerson && c.entityId == self)) {
                focalLens(focal, cam, RelocationTimeline.dissolve(t), RelocationTimeline.bodyLens(t), seed);
            }
            LensRenderer.big(core, 0.9f, RelocationTimeline.coreLens(t), seed + 0.3f);
            beamLenses(core, core.lerp(focal, RelocationTimeline.beamReach(t)), RelocationTimeline.beamIntensity(t), seed);
        }
        for (TeleportFxController.Burst b : TeleportFxController.bursts()) {
            if (b.kind() != TeleportFxController.BurstKind.DEPART) continue;
            LensRenderer.big(TeleportFxController.core(b.station()), 0.9f,
                    RelocationTimeline.coreLensAfterDepart(b.ticksSince(partial)), 0.7f);
        }
        for (TeleportFxController.Reception r : TeleportFxController.receptions()) {
            float a = r.age(partial);
            Vec3 core = TeleportFxController.core(r.station());
            Vec3 focal = TeleportFxController.focal(r.entityId(), partial);
            float seed = (r.entityId() * 0.618f) % 1f;
            if (!(firstPerson && r.entityId() == self)) {
                focalLens(focal, cam, RelocationTimeline.reconstruct(a), RelocationTimeline.arrivalLens(a), seed);
            }
            LensRenderer.big(core, 0.9f, RelocationTimeline.receptionCoreLens(a), seed + 0.3f);
            beamLenses(core, core.lerp(focal, RelocationTimeline.rebuildReach(a)), RelocationTimeline.rebuildIntensity(a), seed);
        }
        QuantumFx.forEachLens(48, partial, f -> LensRenderer.small(f.position(partial), f.size() * 3.5f, 0.45f, (f.size() * 37f) % 1f));
    }

    /**
     * The convergent lens on the focal point. It tightens with the body: the more compressed the matter, the
     * smaller the region space is pulled into (radius 1.35 → 0.55 blocks), while its strength keeps rising.
     */
    private static void focalLens(Vec3 focal, Vec3 cam, float compression, float strength, float seed) {
        float radius = 0.55f + 0.8f * CollapseField.remainingSize(compression * 0.85f);
        LensRenderer.big(towardCamera(focal, cam, 0.35 * radius), radius, strength, seed);
    }

    /** Weak lenses spaced along a beam: the energy being transferred bends the light around it. */
    private static void beamLenses(Vec3 from, Vec3 to, float intensity, float seed) {
        if (intensity <= 0.05f || from.distanceToSqr(to) < 0.25) return;
        for (int i = 0; i < 5; i++) {
            float k = 0.25f + i * 0.13f;
            LensRenderer.small(from.lerp(to, k), 0.32f, 0.35f * intensity, (seed + i * 0.17f) % 1f);
        }
    }


    /** The crown lights up and the orbital beam climbs from it toward the sky. */
    private static void uplink(VertexConsumer vc, Matrix4f m, Vec3 crown, float k, float seconds, int rgb) {
        for (int i = 0; i < 2; i++) {
            float dir = i == 0 ? 1f : -1f;
            flatRing(vc, m, crown.add(0, 0.05 + i * 0.25, 0), 0.42f - i * 0.12f, 0.08f, argb(k, rgb), seconds * dir * (2f + 4f * k), 24);
        }
        columnFade(vc, m, crown, 0.06f + 0.1f * k, TeleportFxController.SKY_HEIGHT * smooth(0f, 0.6f, k), argb(k, rgb), argb(0f, rgb));
    }


    private static float smooth(float e0, float e1, float x) {
        return Ease.smooth(e0, e1, x);
    }

    private static int argb(float a, int rgb) {
        return Colors.argb(a, rgb);
    }
}
