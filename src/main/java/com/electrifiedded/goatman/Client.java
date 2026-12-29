package com.electrifiedded.goatman;

import com.electrifiedded.archaiclib.modern.geo.GeoAnimator;
import com.electrifiedded.archaiclib.modern.geo.GeoAnimator.Request;
import com.electrifiedded.archaiclib.modern.geo.client.RenderGeoEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.ModelPlayer;
import net.minecraft.client.network.NetworkPlayerInfo;
import net.minecraft.client.renderer.entity.RenderLiving;
import net.minecraft.client.renderer.entity.RenderManager;
import net.minecraft.client.resources.DefaultPlayerSkin;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.MathHelper;
import net.minecraftforge.fml.client.registry.RenderingRegistry;

public class Client {
    static ResourceLocation rl(String p) { return new ResourceLocation("goatman", p); }

    @net.minecraftforge.fml.common.eventhandler.SubscribeEvent
    public static void models(net.minecraftforge.client.event.ModelRegistryEvent ev) {
        for (String n : GoatmanMod.items) {
            net.minecraft.item.Item i = net.minecraftforge.fml.common.registry.ForgeRegistries.ITEMS.getValue(rl(n));
            if (i != null) net.minecraftforge.client.model.ModelLoader.setCustomModelResourceLocation(i, 0,
                    new net.minecraft.client.renderer.block.model.ModelResourceLocation(rl(n), "inventory"));
        }
    }

    static void renderers() {
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.register(Client.class);
        ResourceLocation geo = rl("geo/goatman.geo.json"), anim = rl("animations/goatman.animation.json");
        GeoAnimator<Goatman> a = new GeoAnimator<Goatman>().controller("controller", 5, (e, c) -> {
            String p = e.isNightmare() ? "animation.nightmare." : "animation.goatman.";
            if (e.state() == Goatman.CROUCH) return Request.loop(p + "crouch_idle");
            if (e.state() == Goatman.CRAWL) return Request.loop("animation.goatman.crawl");
            if (e.limbSwingAmount > .15f) return Request.loop(p + (e.motionX * e.motionX + e.motionZ * e.motionZ > .04 ? "new_run" : "calm_move"));
            return Request.loop(p + "calm_idle");
        }).hook((e, model, pose, pt) -> {
            int head = model.boneIndex("head");
            if (head < 0 || pose.v.length == 0) return;
            float yh = e.prevRotationYawHead + (e.rotationYawHead - e.prevRotationYawHead) * pt;
            float yb = e.prevRenderYawOffset + (e.renderYawOffset - e.prevRenderYawOffset) * pt;
            pose.v[head * 9] = (e.prevRotationPitch + (e.rotationPitch - e.prevRotationPitch) * pt) * (float) (Math.PI / 180);
            pose.v[head * 9 + 1] = MathHelper.wrapDegrees(yh - yb) * (float) (Math.PI / 180);
        });
        RenderingRegistry.registerEntityRenderingHandler(Goatman.class, rm -> new Disguisable(rm, geo, anim, a));

        GeoAnimator<Ram> r = new GeoAnimator<Ram>().controller("controller", 5, (e, c) -> {
            switch (e.phase()) {
                case 1: return Request.loop("animation.ram.ram_attack");
                case 2: return Request.loop("animation.ram.charge");
                case 3: return Request.loop("animation.ram.stun");
                default: return Request.loop(e.limbSwingAmount > .15f ? "animation.ram.walk" : "animation.ram.idle");
            }
        });
        RenderingRegistry.registerEntityRenderingHandler(Ram.class, rm ->
                new RenderGeoEntity<Ram>(rm, rl("geo/ram.geo.json"), rl("animations/ram.animation.json"), r, e -> rl("textures/entity/ram.png"), 1f)
                        .glow(rl("textures/entity/ram_glowmask.png")));
    }

    /** GoatmanRenderer: geo model (x1.5) or, while disguised, a player model with the named player's skin */
    static class Disguisable extends RenderGeoEntity<Goatman> {
        final RenderLiving<Goatman> player;
        Disguisable(RenderManager rm, ResourceLocation geo, ResourceLocation anim, GeoAnimator<Goatman> a) {
            super(rm, geo, anim, a, e -> rl("textures/entity/goatman_texture.png"), .7f);
            scale(1.5f);
            glow(rl("textures/entity/goatman_eyes_texture.png"));
            player = new RenderLiving<Goatman>(rm, new ModelPlayer(0, false), .5f) {
                @Override protected ResourceLocation getEntityTexture(Goatman g) {
                    NetworkPlayerInfo i = Minecraft.getMinecraft().getConnection() == null ? null : Minecraft.getMinecraft().getConnection().getPlayerInfo(g.disguiseName());
                    return i != null ? i.getLocationSkin() : DefaultPlayerSkin.getDefaultSkinLegacy();
                }
            };
        }
        @Override public void doRender(Goatman e, double x, double y, double z, float yaw, float pt) {
            if (e.isDisguised()) player.doRender(e, x, y, z, yaw, pt); else super.doRender(e, x, y, z, yaw, pt);
        }
    }
}
