package com.electrifiedded.goatman;

import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.passive.EntityPig;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.init.MobEffects;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.potion.PotionEffect;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.Style;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.util.text.TextFormatting;
import net.minecraft.world.EnumDifficulty;
import net.minecraft.world.World;
import net.minecraft.world.WorldServer;
import net.minecraft.world.biome.Biome;
import net.minecraftforge.common.BiomeDictionary;
import net.minecraftforge.event.world.BlockEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

import java.io.File;
import java.nio.file.Files;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** GoatmanSpawner + GoatmanMemory + GoatmanNoiseEvents: encounter director, per-player memory (persisted player NBT), noise. */
public class Encounters {
    static int cooldown = 1200;
    static final class Noise { final BlockPos pos; final long time; Noise(BlockPos p, long t) { pos = p; time = t; } }
    static final Map<Integer, Noise> noise = new HashMap<>();
    static final List<Object[]> relocations = new ArrayList<>();
    static final Map<UUID, Long> sentinels = new HashMap<>();

    static NBTTagCompound mem(EntityPlayer p) {
        NBTTagCompound persisted = p.getEntityData().getCompoundTag(EntityPlayer.PERSISTED_NBT_TAG);
        p.getEntityData().setTag(EntityPlayer.PERSISTED_NBT_TAG, persisted);
        NBTTagCompound m = persisted.getCompoundTag("goatman_memory");
        persisted.setTag("goatman_memory", m);
        return m;
    }
    static void record(EntityPlayer p, String key) { NBTTagCompound m = mem(p); m.setInteger(key, m.getInteger(key) + 1); }
    static double stareChance(EntityPlayer p) { return Math.max(0, 1 - .12 * mem(p).getInteger("survived")); }
    static double wardFear(EntityPlayer p) { return Math.max(.15, .5 - .05 * mem(p).getInteger("ward")); }
    static Noise lastNoise(World w) { return noise.get(w.provider.getDimension()); }
    static void clearNoise(World w) { noise.remove(w.provider.getDimension()); }
    static void falseDeath() { cooldown = Math.min(cooldown, 400 + (int) (Math.random() * 400)); }
    static void scheduleRelocation(World w, BlockPos p) { relocations.add(new Object[]{p, w.getTotalWorldTime() + 60}); }

    @SubscribeEvent public void onBreak(BlockEvent.BreakEvent e) {
        if (!e.getWorld().isRemote && !e.getPlayer().capabilities.isCreativeMode)
            noise.put(e.getWorld().provider.getDimension(), new Noise(e.getPos(), e.getWorld().getTotalWorldTime()));
    }

    @SubscribeEvent public void tick(TickEvent.WorldTickEvent e) {
        if (e.phase != TickEvent.Phase.END || e.world.isRemote || e.world.provider.getDimension() != 0) return;
        WorldServer w = (WorldServer) e.world;
        if (w.getTotalWorldTime() % 100 != 0 || w.getDifficulty() == EnumDifficulty.PEACEFUL || w.playerEntities.isEmpty()) return;
        EntityPlayer target = w.playerEntities.get(w.rand.nextInt(w.playerEntities.size()));
        if (target.isSpectator() || !w.getEntities(Goatman.class, g -> true).isEmpty()) return;
        processRelocations(w); tickSentinels(w);
        if (cooldown > 0) {
            int drain = 100;
            if (w.getBiome(target.getPosition()) == GoatmanMod.land) drain *= 3;
            cooldown -= drain; return;
        }
        BlockPos pos = findSpawn(w, target);
        if (pos != null) spawn(w, target, pos, -1);
    }

    /** force: -1 random roll, else 0 sentinel, 1 warning, 2 lure, 3 disguise, 4 hunt */
    static Goatman spawn(WorldServer w, EntityPlayer target, BlockPos pos, int force) {
        Goatman g = new Goatman(w);
        g.setLocationAndAngles(pos.getX() + .5, pos.getY(), pos.getZ() + .5, w.rand.nextFloat() * 360, 0);
        g.fearsWard = w.rand.nextFloat() < wardFear(target);
        float r = force < 0 ? w.rand.nextFloat() : new float[]{.03f, .1f, .2f, .4f, .9f}[force];
        if (r < .06f) { spawnSentinel(w, pos); cooldown = 2400 + w.rand.nextInt(3600); return null; }
        w.spawnEntity(g);
        if (r < .16f) g.warning = true;
        else if (r < .24f) g.injuredLure = true;
        else if (r < .54f) {
            String name = pickName(w);
            g.disguise(name);
            if (w.rand.nextFloat() < .25f) {
                g.distressed = true;
                w.getMinecraftServer().getPlayerList().sendMessage(new TextComponentString(name + " joined the game").setStyle(new Style().setColor(TextFormatting.YELLOW)));
            }
            g.setAttackTarget(target); g.commandTarget = true;
        } else { g.setAttackTarget(target); g.commandTarget = true; }
        cooldown = 2400 + w.rand.nextInt(3600);
        return g;
    }

    static void spawnSentinel(WorldServer w, BlockPos pos) {
        EntityPig goat = new EntityPig(w); // 1.12 has no goats: a pig stand-in that bolts when approached
        goat.setLocationAndAngles(pos.getX() + .5, pos.getY(), pos.getZ() + .5, 0, 0);
        goat.setNoAI(true); goat.setSilent(true); goat.addTag("goatman_sentinel");
        w.spawnEntity(goat);
    }
    static void tickSentinels(WorldServer w) {
        for (EntityPig goat : w.getEntities(EntityPig.class, g -> g.getTags().contains("goatman_sentinel"))) {
            Long at = sentinels.get(goat.getUniqueID());
            if (at == null) {
                EntityPlayer p = w.getNearestPlayerNotCreative(goat, 5);
                if (p != null && !p.isSpectator()) {
                    goat.setNoAI(false); goat.setSilent(false);
                    goat.addPotionEffect(new PotionEffect(MobEffects.SPEED, 140, 5, false, false));
                    sentinels.put(goat.getUniqueID(), w.getTotalWorldTime());
                }
            } else if (w.getTotalWorldTime() - at > 120) {
                goat.setDead(); sentinels.remove(goat.getUniqueID());
                cooldown = Math.min(cooldown, 1200 + w.rand.nextInt(1200));
            }
        }
    }
    static void processRelocations(WorldServer w) {
        relocations.removeIf(o -> {
            if (w.getTotalWorldTime() < (Long) o[1]) return false;
            BlockPos d = (BlockPos) o[0];
            List<EntityItem> items = w.getEntitiesWithinAABB(EntityItem.class, new AxisAlignedBB(d).grow(6));
            if (!items.isEmpty()) {
                double a = w.rand.nextDouble() * Math.PI * 2;
                BlockPos pile = w.getHeight(new BlockPos(d.getX() + Math.round(Math.cos(a) * 12), 0, d.getZ() + Math.round(Math.sin(a) * 12)));
                for (EntityItem i : items) {
                    i.setPosition(pile.getX() + .5 + w.rand.nextDouble() - .5, pile.getY() + .25, pile.getZ() + .5 + w.rand.nextDouble() - .5);
                    i.motionX = i.motionY = i.motionZ = 0;
                }
            }
            return true;
        });
    }
    static String pickName(WorldServer w) {
        List<String> names = new ArrayList<>();
        try {
            File f = new File(w.getMinecraftServer().getDataDirectory(), "usercache.json");
            if (f.exists()) {
                Matcher m = Pattern.compile("\"name\"\\s*:\\s*\"([^\"]+)\"").matcher(new String(Files.readAllBytes(f.toPath()), "UTF-8"));
                while (m.find()) names.add(m.group(1));
            }
        } catch (Exception ignored) {}
        Set<String> online = new HashSet<>();
        for (EntityPlayerMP p : w.getMinecraftServer().getPlayerList().getPlayers()) online.add(p.getName().toLowerCase());
        List<String> off = new ArrayList<>();
        for (String n : names) if (!online.contains(n.toLowerCase())) off.add(n);
        List<String> pool = !off.isEmpty() ? off : names.isEmpty() ? Arrays.asList("Steve", "Alex") : names;
        return pool.get(w.rand.nextInt(pool.size()));
    }
    static boolean goatBiome(Biome b) {
        return b == GoatmanMod.land || BiomeDictionary.hasType(b, BiomeDictionary.Type.FOREST) || BiomeDictionary.hasType(b, BiomeDictionary.Type.MOUNTAIN)
                || BiomeDictionary.hasType(b, BiomeDictionary.Type.PLAINS) || BiomeDictionary.hasType(b, BiomeDictionary.Type.CONIFEROUS);
    }
    static BlockPos findSpawn(WorldServer w, EntityPlayer p) {
        for (int i = 0; i < 16; i++) {
            double a = w.rand.nextDouble() * Math.PI * 2, d = 40 + w.rand.nextDouble() * 24;
            BlockPos c = w.getHeight(new BlockPos(p.posX + Math.cos(a) * d, 0, p.posZ + Math.sin(a) * d));
            if (goatBiome(w.getBiome(c)) && w.canSeeSky(c) && w.getBlockState(c.down()).isFullCube()) return c;
        }
        return null;
    }
}
