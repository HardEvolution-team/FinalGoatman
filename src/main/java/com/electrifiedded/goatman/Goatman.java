package com.electrifiedded.goatman;

import net.minecraft.block.Block;
import net.minecraft.block.BlockDoor;
import net.minecraft.block.BlockLog;
import net.minecraft.block.BlockPane;
import net.minecraft.entity.*;
import net.minecraft.entity.ai.*;
import net.minecraft.entity.item.EntityItem;
import net.minecraft.entity.monster.EntityMob;
import net.minecraft.entity.passive.EntityVillager;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.init.Items;
import net.minecraft.init.MobEffects;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.network.datasync.*;
import net.minecraft.pathfinding.PathNavigate;
import net.minecraft.pathfinding.PathNavigateClimber;
import net.minecraft.pathfinding.PathNodeType;
import net.minecraft.potion.PotionEffect;
import net.minecraft.util.*;
import net.minecraft.util.math.*;
import net.minecraft.util.text.Style;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.util.text.TextFormatting;
import net.minecraft.world.*;

import java.util.ArrayDeque;
import java.util.UUID;

/** The Final Goatman (GoatmanEntity): stalking cryptid, nightmare form at night, player disguise, ward fear. */
public class Goatman extends EntityMob {
    public static final int IDLE = 0, CROUCH = 3, CRAWL = 6;
    static final DataParameter<Integer> STATE = EntityDataManager.createKey(Goatman.class, DataSerializers.VARINT);
    static final DataParameter<Boolean> NIGHTMARE = EntityDataManager.createKey(Goatman.class, DataSerializers.BOOLEAN);
    static final DataParameter<Boolean> CLIMBING = EntityDataManager.createKey(Goatman.class, DataSerializers.BOOLEAN);
    static final DataParameter<String> DISGUISE = EntityDataManager.createKey(Goatman.class, DataSerializers.STRING);

    boolean fearsWard = true, warning, injuredLure, distressed, commandTarget, testDisguise, hadTarget, stareRolled, stareWorks = true;
    int warningTicks, injuredTicks, disguiseAge, frozen, manualCd, glassCd, screamTimer, distantTimer, sting, unseen, flankCd, douseCd;
    UUID lastHunted;
    Vec3d lastTargetPos = Vec3d.ZERO;
    private final ArrayDeque<int[]> mirror = new ArrayDeque<>();
    private boolean mirrorCrouch, mirrorGround = true;

    public Goatman(World w) {
        super(w);
        setSize(1.0f, 2.4f);
        stepHeight = 1;
        setPathPriority(PathNodeType.WATER, 0);
        fearsWard = rand.nextBoolean();
    }

    @Override protected void entityInit() {
        super.entityInit();
        dataManager.register(STATE, 0);
        dataManager.register(NIGHTMARE, false);
        dataManager.register(CLIMBING, false);
        dataManager.register(DISGUISE, "");
    }
    @Override protected void applyEntityAttributes() {
        super.applyEntityAttributes();
        getEntityAttribute(SharedMonsterAttributes.MAX_HEALTH).setBaseValue(500);
        getEntityAttribute(SharedMonsterAttributes.MOVEMENT_SPEED).setBaseValue(.35);
        getEntityAttribute(SharedMonsterAttributes.ATTACK_DAMAGE).setBaseValue(5);
        getEntityAttribute(SharedMonsterAttributes.FOLLOW_RANGE).setBaseValue(64);
        getEntityAttribute(SharedMonsterAttributes.KNOCKBACK_RESISTANCE).setBaseValue(.5);
        getEntityAttribute(SharedMonsterAttributes.ARMOR).setBaseValue(2);
    }

    public int state() { return dataManager.get(STATE); }
    public void state(int s) { dataManager.set(STATE, s); }
    public boolean isNightmare() { return dataManager.get(NIGHTMARE); }
    public boolean climbing() { return dataManager.get(CLIMBING); }
    public boolean isDisguised() { return !dataManager.get(DISGUISE).isEmpty(); }
    public String disguiseName() { return dataManager.get(DISGUISE); }
    @Override public boolean isOnLadder() { return climbing(); }
    @Override protected PathNavigate createNavigator(World w) { return new PathNavigateClimber(this, w); }
    @Override public boolean canBeLeashedTo(EntityPlayer p) { return false; }

    public void disguise(String name) {
        dataManager.set(DISGUISE, name);
        setCustomNameTag(name);
        setAlwaysRenderNameTag(true);
    }
    public void reveal() {
        if (!isDisguised() || world.isRemote) return;
        String name = disguiseName();
        dataManager.set(DISGUISE, "");
        setCustomNameTag("");
        setAlwaysRenderNameTag(false);
        testDisguise = false;
        playSound(GoatmanMod.sounds.get("scream_" + (1 + rand.nextInt(4))), .9f, 1);
        world.getMinecraftServer().getPlayerList().sendMessage(new TextComponentString(name + " left the game").setStyle(new Style().setColor(TextFormatting.YELLOW)));
        net.minecraft.item.Item[] pool = {Items.IRON_INGOT, Items.GOLD_INGOT, Items.DIAMOND, Items.BREAD, Items.COAL, Items.ARROW};
        int[] max = {12, 6, 3, 8, 16, 2};
        for (int i = 0, n = 2 + rand.nextInt(2); i < n; i++) {
            int k = rand.nextInt(pool.length);
            entityDropItem(new ItemStack(pool[k], 1 + rand.nextInt(max[k])), 0);
        }
    }
    void sayAsDisguise(String msg) {
        if (!world.isRemote && isDisguised())
            world.getMinecraftServer().getPlayerList().sendMessage(new TextComponentString("<" + disguiseName() + "> " + msg));
    }

    public boolean beingStaredAtBy(EntityPlayer p) {
        Vec3d view = p.getLook(1).normalize();
        Vec3d to = new Vec3d(posX - p.posX, posY + 1.5 - (p.posY + p.getEyeHeight()), posZ - p.posZ);
        double d = to.length();
        return view.dotProduct(to.normalize()) > 1 - .025 / d && p.canEntityBeSeen(this);
    }
    public static boolean hasWard(EntityPlayer p) {
        for (ItemStack s : p.inventory.mainInventory) if (s.getItem() == GoatmanMod.ward) return true;
        return p.getHeldItemOffhand().getItem() == GoatmanMod.ward;
    }
    private boolean tightSpace() {
        AxisAlignedBB standing = new AxisAlignedBB(posX - .45, posY, posZ - .45, posX + .45, posY + 2.2, posZ + .45);
        return !world.getCollisionBoxes(this, standing).isEmpty();
    }

    @Override protected void initEntityAI() {
        tasks.addTask(1, new EntityAISwimming(this));
        tasks.addTask(1, new EntityAIAvoidEntity<>(this, Ram.class, 20, 1.4, 1.6));
        tasks.addTask(2, new EntityAIOpenDoor(this, true));
        tasks.addTask(2, new EntityAIAvoidEntity<EntityPlayer>(this, EntityPlayer.class, p -> p != null && fearsWard && hasWard(p), 24, 1.2, 1.4));
        tasks.addTask(3, new Stalk());
        tasks.addTask(4, new EntityAIAttackMelee(this, 1.3, false));
        tasks.addTask(5, new Investigate());
        tasks.addTask(7, new EntityAIWanderAvoidWater(this, .8));
        tasks.addTask(8, new EntityAIWatchClosest(this, EntityPlayer.class, 8));
        tasks.addTask(9, new EntityAILookIdle(this));
        targetTasks.addTask(1, new EntityAINearestAttackableTarget<EntityPlayer>(this, EntityPlayer.class, 10, false, false, p -> {
            if (p != null && fearsWard && hasWard(p)) { Encounters.record(p, "ward"); return false; }
            return true;
        }));
        targetTasks.addTask(2, new EntityAINearestAttackableTarget<>(this, EntityVillager.class, true));
    }

    @Override public void onLivingUpdate() {
        super.onLivingUpdate();
        if (world.isRemote) return;
        EntityLivingBase target = getAttackTarget();
        if (target == null) commandTarget = false;
        else if (!commandTarget && target instanceof EntityPlayer && (((EntityPlayer) target).capabilities.isCreativeMode || ((EntityPlayer) target).isSpectator())) setAttackTarget(null);

        if (warning) {
            setAttackTarget(null); getNavigator().clearPath(); motionX = motionZ = 0;
            EntityPlayer w = world.getNearestPlayerNotCreative(this, 80);
            if (w != null) getLookHelper().setLookPositionWithEntity(w, 10, 10);
            if (++warningTicks >= 200) { leaveWarningSigns(w); setDead(); }
            return;
        }
        if (injuredLure) { tickLure(); return; }

        dataManager.set(CLIMBING, collidedHorizontally && !isDisguised());
        if (manualCd > 0) manualCd--;
        target = getAttackTarget();
        if (target != null && target.isEntityAlive() && !isDisguised() && manualCd <= 0 && getDistance(target) < 2.6f && canEntityBeSeen(target)) {
            swingArm(EnumHand.MAIN_HAND); attackEntityAsMob(target); manualCd = 22;
        }
        if (glassCd > 0) glassCd--;
        if (target != null && !isDisguised() && collidedHorizontally) breakObstacle();

        boolean night = !world.isDaytime() && !isDisguised();
        if (night != isNightmare()) {
            dataManager.set(NIGHTMARE, night);
            getEntityAttribute(SharedMonsterAttributes.MOVEMENT_SPEED).setBaseValue(night ? .5 : .35);
            getEntityAttribute(SharedMonsterAttributes.ATTACK_DAMAGE).setBaseValue(night ? 8 : 5);
        }
        double hv = motionX * motionX + motionZ * motionZ;
        if (climbing()) { if (state() != CRAWL) state(CRAWL); }
        else if (state() != CROUCH) {
            if (tightSpace() && hv > .003) { if (state() != CRAWL) state(CRAWL); }
            else if (hv > .005) { if (state() != 2) state(2); }
            else if (state() != IDLE) state(IDLE);
        }
        if (isDisguised()) tickDisguise(); else tickHunt();
        tickSounds();
    }

    private void breakObstacle() {
        if (glassCd > 0 || !net.minecraftforge.event.ForgeEventFactory.getMobGriefingEvent(world, this)) return;
        BlockPos front = new BlockPos(this).offset(getHorizontalFacing());
        for (BlockPos p : new BlockPos[]{front, front.up()}) {
            Block b = world.getBlockState(p).getBlock();
            if (b == Blocks.GLASS || b == Blocks.STAINED_GLASS || b instanceof BlockPane
                    || b instanceof BlockDoor && world.getBlockState(p).getMaterial() == net.minecraft.block.material.Material.WOOD) {
                world.destroyBlock(p, false); glassCd = 10;
                if (b instanceof BlockDoor) playSound(GoatmanMod.sounds.get("knock"), 1, 1);
            }
        }
    }

    private void tickDisguise() {
        disguiseAge++;
        if (distressed) {
            if (disguiseAge == 60) sayAsDisguise("help");
            else if (disguiseAge == 260) sayAsDisguise("i think something is following me");
            EntityLivingBase lure = getAttackTarget();
            if (lure != null && getDistance(lure) > 10) getNavigator().clearPath();
        }
        EntityPlayer m = world.getNearestPlayerNotCreative(this, 24);
        if (m != null && !m.isSpectator()) {
            if (m.isSneaking() != mirrorCrouch) { mirrorCrouch = m.isSneaking(); mirror.add(new int[]{ticksExisted + 50, mirrorCrouch ? 1 : 0}); }
            if (mirrorGround && !m.onGround && m.motionY > .1) mirror.add(new int[]{ticksExisted + 50, 2});
            mirrorGround = m.onGround;
        }
        while (!mirror.isEmpty() && mirror.peek()[0] <= ticksExisted) {
            int[] a = mirror.poll();
            if (a[1] == 0) setSneaking(false); else if (a[1] == 1) setSneaking(true); else getJumpHelper().setJumping();
        }
        EntityLivingBase t = getAttackTarget();
        if (!testDisguise && t != null && t.isEntityAlive() && getDistance(t) < 6 && canEntityBeSeen(t)) reveal();
    }

    private void tickHunt() {
        if (!mirror.isEmpty()) { mirror.clear(); setSneaking(false); }
        if (getAttackTarget() == null)
            for (EntityPlayer w : world.playerEntities)
                if (!w.isSpectator() && !w.capabilities.isCreativeMode && getDistance(w) <= 48 && (!fearsWard || !hasWard(w)) && beingStaredAtBy(w)) { setAttackTarget(w); break; }
        if (getAttackTarget() instanceof EntityPlayer && getAttackTarget().isEntityAlive()) {
            EntityPlayer p = (EntityPlayer) getAttackTarget();
            boolean moved = p.getPositionVector().squareDistanceTo(lastTargetPos) > 1e-4;
            lastTargetPos = p.getPositionVector();
            if (!moved && beingStaredAtBy(p)) {
                if (!stareRolled) { stareRolled = true; stareWorks = rand.nextDouble() < Encounters.stareChance(p); }
                if (stareWorks) { getNavigator().clearPath(); motionX = motionZ = 0; frozen++; }
            } else {
                stareRolled = false;
                if (frozen > 10) addPotionEffect(new PotionEffect(MobEffects.SPEED, 60, 1));
                frozen = 0;
            }
            flank(p);
        }
    }

    /**
     * Lost sight of its prey for 5 s at 20+ blocks: it does not trail behind, it is already waiting out of sight
     * ahead of them (every 30 s at most), with a distant voice from where it went.
     */
    private void flank(EntityPlayer p) {
        unseen = canEntityBeSeen(p) ? 0 : unseen + 1;
        if (flankCd > 0) { flankCd--; return; }
        if (unseen < 100 || getDistance(p) < 20) return;
        flankCd = 600;
        BlockPos g = com.electrifiedded.archaiclib.modern.horror.StalkerSense.hiddenSpot(world, p,
                com.electrifiedded.archaiclib.modern.horror.StalkerSense.intercept(p, 60), height, 10, 18, false, 16);
        if (g == null) return;
        getNavigator().clearPath();
        setPositionAndUpdate(g.getX() + .5, g.getY(), g.getZ() + .5);
        unseen = 0;
        playSound(GoatmanMod.sounds.get("distant_voice_" + (1 + rand.nextInt(4))), .6f, 1);
    }

    private void tickSounds() {
        EntityLivingBase t = getAttackTarget();
        boolean has = t != null && t.isEntityAlive() && !isDisguised();
        if (sting > 0) sting--;
        if (has && !hadTarget && sting <= 0) { playSound(GoatmanMod.sounds.get("spotted"), .8f, 1); screamTimer = 60 + rand.nextInt(60); sting = 300; }
        if (has) {
            if (--screamTimer <= 0) { screamTimer = 300 + rand.nextInt(300); playSound(GoatmanMod.sounds.get("scream_" + (1 + rand.nextInt(4))), .7f, 1); }
            if (t instanceof EntityPlayer) lastHunted = t.getUniqueID();
        } else if (!isDisguised() && --distantTimer <= 0) {
            distantTimer = 400 + rand.nextInt(800);
            if (world.getNearestPlayerNotCreative(this, 80) != null) playSound(GoatmanMod.sounds.get("distant_voice_" + (1 + rand.nextInt(4))), .8f, 1);
        }
        if (!has && hadTarget && lastHunted != null) {
            EntityPlayer p = world.getPlayerEntityByUUID(lastHunted);
            if (p != null) Encounters.record(p, "survived");
            lastHunted = null;
        }
        hadTarget = has;
    }

    private void tickLure() {
        setAttackTarget(null); injuredTicks++;
        EntityPlayer f = world.getNearestPlayerNotCreative(this, 48);
        if (injuredTicks % 8 == 0)
            ((WorldServer) world).spawnParticle(EnumParticleTypes.REDSTONE, posX, posY + .2, posZ, 2, .15, .02, .15, 0);
        if (f != null) {
            if (injuredTicks % 20 == 0 && getDistance(f) < 40) {
                Vec3d away = new Vec3d(posX - f.posX, 0, posZ - f.posZ).normalize().scale(8);
                getNavigator().tryMoveToXYZ(posX + away.x, posY, posZ + away.z, .45);
            }
            boolean close = getDistance(f) < 6;
            if (close || injuredTicks > 700) {
                injuredLure = false;
                playSound(GoatmanMod.sounds.get("scream_" + (1 + rand.nextInt(4))), 1, 1);
                if (close) { setAttackTarget(f); commandTarget = false; }
            }
        } else if (injuredTicks > 700) injuredLure = false;
    }

    void leaveWarningSigns(EntityPlayer near) {
        if (near == null || !(world instanceof WorldServer)) return;
        placeSkull(world, new BlockPos(near), 8 + rand.nextInt(6));
        if (rand.nextFloat() < .4f)
            world.spawnEntity(new EntityItem(world, near.posX + rand.nextInt(9) - 4, near.posY + .5, near.posZ + rand.nextInt(9) - 4, new ItemStack(GoatmanMod.horn)));
    }
    public static void placeSkull(World w, BlockPos c, int r) {
        for (int i = 0; i < 16; i++) {
            BlockPos g = w.getHeight(new BlockPos(c.getX() + w.rand.nextInt(r * 2 + 1) - r, 0, c.getZ() + w.rand.nextInt(r * 2 + 1) - r));
            if (w.isAirBlock(g) && w.getBlockState(g.down()).isFullCube()) {
                w.setBlockState(g, GoatmanMod.skull.getStateFromMeta(w.rand.nextInt(4)), 3);
                return;
            }
        }
    }

    @Override public boolean attackEntityAsMob(Entity e) { reveal(); return super.attackEntityAsMob(e); }
    @Override public boolean attackEntityFrom(DamageSource s, float a) {
        boolean r = super.attackEntityFrom(s, a);
        if (r) reveal();
        return r;
    }
    @Override public void onKillEntity(EntityLivingBase killed) {
        super.onKillEntity(killed);
        if (killed instanceof EntityPlayer && !world.isRemote) {
            EntityPlayer p = (EntityPlayer) killed;
            Encounters.record(p, "deaths");
            if (rand.nextFloat() < .35f) Encounters.scheduleRelocation(world, p.getPosition());
            if (rand.nextFloat() < .5f) placeSkull(world, p.getPosition(), 3 + rand.nextInt(6));
            playSound(GoatmanMod.sounds.get("vanish"), .9f, 1);
            setDead();
        }
    }
    @Override public void onDeath(DamageSource s) {
        super.onDeath(s);
        if (!world.isRemote && rand.nextFloat() < .2f) Encounters.falseDeath();
    }

    @Override protected void playStepSound(BlockPos pos, Block b) {
        EntityLivingBase t = getAttackTarget();
        if (!isDisguised() && t != null && t.isEntityAlive()) playSound(GoatmanMod.sounds.get("trot_" + (1 + rand.nextInt(4))), .7f, 1);
        else super.playStepSound(pos, b);
    }
    @Override protected SoundEvent getHurtSound(DamageSource s) { return GoatmanMod.sounds.get("goatman_hurt_" + (1 + rand.nextInt(4))); }
    @Override protected SoundEvent getDeathSound() { return GoatmanMod.sounds.get("goatman_death"); }
    @Override protected SoundEvent getAmbientSound() { return null; }
    @Override public boolean getCanSpawnHere() { return false; }

    @Override public void writeEntityToNBT(NBTTagCompound t) {
        super.writeEntityToNBT(t);
        t.setBoolean("FearsWard", fearsWard); t.setString("DisguiseName", disguiseName());
        t.setBoolean("DisguiseTestMode", testDisguise); t.setBoolean("WarningMode", warning);
        t.setBoolean("InjuredLure", injuredLure); t.setBoolean("DistressedDisguise", distressed);
    }
    @Override public void readEntityFromNBT(NBTTagCompound t) {
        super.readEntityFromNBT(t);
        if (t.hasKey("FearsWard")) fearsWard = t.getBoolean("FearsWard");
        if (!t.getString("DisguiseName").isEmpty()) disguise(t.getString("DisguiseName"));
        testDisguise = t.getBoolean("DisguiseTestMode"); warning = t.getBoolean("WarningMode");
        injuredLure = t.getBoolean("InjuredLure"); distressed = t.getBoolean("DistressedDisguise");
    }

    /** GoatmanStalkGoal: approach tree cover, hide crouched while watched, flank decoy */
    class Stalk extends EntityAIBase {
        BlockPos cover; boolean hiding, decoy; int hideTicks, hideDur, total, cooldown;
        Stalk() { setMutexBits(3); }
        @Override public boolean shouldExecute() {
            if (cooldown > 0) { cooldown--; return false; }
            EntityLivingBase t = getAttackTarget();
            if (isDisguised() || t == null || !t.isEntityAlive() || getDistance(t) < 10) return false;
            cover = findCover(t, false);
            return cover != null;
        }
        @Override public boolean shouldContinueExecuting() {
            EntityLivingBase t = getAttackTarget();
            return t != null && t.isEntityAlive() && getDistance(t) >= 9 && total < 600;
        }
        @Override public void startExecuting() { total = 0; decoy = false; approach(); }
        void approach() { hiding = false; getNavigator().tryMoveToXYZ(cover.getX() + .5, cover.getY(), cover.getZ() + .5, 1.15); }
        @Override public void updateTask() {
            EntityLivingBase t = getAttackTarget();
            if (t == null || cover == null) return;
            total++;
            if (hiding) {
                if (!decoy && getDistance(t) < 8 && t instanceof EntityPlayer && !beingStaredAtBy((EntityPlayer) t) && rand.nextFloat() < .5f) {
                    decoy = true;
                    double yaw = Math.toRadians(t.rotationYaw + 135 + rand.nextInt(91));
                    BlockPos g = new BlockPos(t.posX + Math.sin(yaw) * -14, t.posY + 2, t.posZ + Math.cos(yaw) * 14);
                    for (int d = 0; d++ < 8 && world.isAirBlock(g.down());) g = g.down();
                    if (world.isAirBlock(g) && world.isAirBlock(g.up())) { setPositionAndUpdate(g.getX() + .5, g.getY(), g.getZ() + .5); total = 600; return; }
                }
                getNavigator().clearPath();
                if (state() != CROUCH) state(CROUCH);
                // at night the lights near its prey go out one by one while it waits
                if (isNightmare() && --douseCd <= 0) {
                    douseCd = 160 + rand.nextInt(200);
                    com.electrifiedded.archaiclib.modern.horror.StalkerSense.snuffLights(world, Goatman.this, new BlockPos(t), 6, 1);
                }
                getLookHelper().setLookPositionWithEntity(t, 30, 30);
                if (++hideTicks >= hideDur) {
                    BlockPos n = findCover(t, true);
                    if (n == null) total = 600;
                    else { cover = n; if (state() == CROUCH) state(IDLE); approach(); }
                }
            } else if (getNavigator().noPath() || new BlockPos(Goatman.this).distanceSq(cover) < 4) {
                hiding = true; hideTicks = 0; hideDur = 60 + rand.nextInt(80);
            }
        }
        @Override public void resetTask() { if (state() == CROUCH) state(IDLE); cooldown = 80; cover = null; }
        BlockPos findCover(EntityLivingBase t, boolean progress) {
            double cur = new BlockPos(Goatman.this).distanceSq(new BlockPos(t));
            for (int a = 0; a < 32; a++) {
                int x = (int) posX + rand.nextInt(25) - 12, z = (int) posZ + rand.nextInt(25) - 12;
                for (int dy = -4; dy <= 4; dy++) {
                    BlockPos c = new BlockPos(x, (int) posY + dy, z);
                    // tree trunks, or any wall at least two blocks high (rocks, houses) out of the forest
                    if (!(world.getBlockState(c).getBlock() instanceof BlockLog)
                            && !(world.getBlockState(c).isOpaqueCube() && world.getBlockState(c.up()).isOpaqueCube())) continue;
                    Vec3d away = new Vec3d(c.getX() + .5 - t.posX, 0, c.getZ() + .5 - t.posZ).normalize();
                    BlockPos g = new BlockPos(c.getX() + .5 + away.x * 1.6, c.getY(), c.getZ() + .5 + away.z * 1.6);
                    for (int d = 0; d++ < 6 && world.isAirBlock(g.down());) g = g.down();
                    if (world.isAirBlock(g) && world.isAirBlock(g.up()) && (!progress || g.distanceSq(new BlockPos(t)) <= cur - 9)) return g;
                }
            }
            return null;
        }
    }

    /**
     * GoatmanInvestigateNoiseGoal, by ear: mining, building, fighting, doors and sprinting (sneaking is half as
     * loud) draw it to the spot; there it crouches and listens, then searches around before giving up.
     */
    class Investigate extends EntityAIBase {
        BlockPos spot; int giveUp, listen, searches;
        Investigate() { setMutexBits(1); }
        @Override public boolean shouldExecute() {
            if (getAttackTarget() != null || isDisguised()) return false;
            com.electrifiedded.archaiclib.modern.horror.Hearing.Noise h = com.electrifiedded.archaiclib.modern.horror.Hearing.heard(world, getPositionVector(), 56, 600);
            if (h != null) { spot = h.pos; return true; }
            Encounters.Noise n = Encounters.lastNoise(world);
            if (n == null || world.getTotalWorldTime() - n.time > 600 || n.pos.distanceSq(new BlockPos(Goatman.this)) > 48 * 48) return false;
            spot = n.pos; return true;
        }
        @Override public boolean shouldContinueExecuting() { return spot != null && giveUp < 500 && getAttackTarget() == null; }
        @Override public void startExecuting() { giveUp = 0; listen = 0; searches = 0; getNavigator().tryMoveToXYZ(spot.getX() + .5, spot.getY(), spot.getZ() + .5, 1); }
        @Override public void updateTask() {
            giveUp++;
            if (!getNavigator().noPath() && getDistanceSq(spot) > 6) return;
            // arrived: crouch and listen, head turning
            if (listen++ < 60) {
                if (state() != CROUCH) state(CROUCH);
                if (listen % 20 == 0) getLookHelper().setLookPosition(posX + rand.nextInt(17) - 8, posY + 1, posZ + rand.nextInt(17) - 8, 30, 30);
                return;
            }
            if (state() == CROUCH) state(IDLE);
            com.electrifiedded.archaiclib.modern.horror.Hearing.Noise h = com.electrifiedded.archaiclib.modern.horror.Hearing.heard(world, getPositionVector(), 56, 100);
            if (h != null && !h.pos.equals(spot)) { spot = h.pos; listen = 0; getNavigator().tryMoveToXYZ(spot.getX() + .5, spot.getY(), spot.getZ() + .5, 1.1); return; }
            if (searches++ >= 3) { spot = null; return; }
            Vec3d v = RandomPositionGenerator.findRandomTarget(Goatman.this, 10, 4);
            if (v != null) getNavigator().tryMoveToXYZ(v.x, v.y, v.z, .9);
            listen = 30;
        }
        @Override public void resetTask() { Encounters.clearNoise(world); spot = null; if (state() == CROUCH) state(IDLE); }
    }
}
