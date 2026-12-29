package com.electrifiedded.goatman;

import net.minecraft.block.*;
import net.minecraft.block.material.Material;
import net.minecraft.entity.*;
import net.minecraft.entity.ai.*;
import net.minecraft.entity.monster.EntityMob;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.MobEffects;
import net.minecraft.network.datasync.*;
import net.minecraft.potion.PotionEffect;
import net.minecraft.util.*;
import net.minecraft.util.math.*;
import net.minecraft.world.*;
import net.minecraftforge.event.ForgeEventFactory;

public class Ram extends EntityMob {
    static final DataParameter<Integer> PHASE=EntityDataManager.createKey(Ram.class,DataSerializers.VARINT);
    private int watch, stomp=200, thud=600;
    public Ram(World world){super(world); setSize(1.3f,2.4f); stepHeight=2;}
    protected void entityInit(){super.entityInit(); dataManager.register(PHASE,0);}
    int phase(){return dataManager.get(PHASE);}
    protected void applyEntityAttributes(){
        super.applyEntityAttributes();
        getEntityAttribute(SharedMonsterAttributes.MAX_HEALTH).setBaseValue(300);
        getEntityAttribute(SharedMonsterAttributes.MOVEMENT_SPEED).setBaseValue(.3);
        getEntityAttribute(SharedMonsterAttributes.ATTACK_DAMAGE).setBaseValue(12);
        getEntityAttribute(SharedMonsterAttributes.KNOCKBACK_RESISTANCE).setBaseValue(1);
        getEntityAttribute(SharedMonsterAttributes.FOLLOW_RANGE).setBaseValue(64);
        getEntityAttribute(SharedMonsterAttributes.ARMOR).setBaseValue(8);
    }
    protected void initEntityAI(){
        tasks.addTask(1,new EntityAISwimming(this));
        tasks.addTask(2,new Charge());
        tasks.addTask(3,new EntityAIAttackMelee(this,1.2,true));
        tasks.addTask(5,new EntityAIWanderAvoidWater(this,.7));
        tasks.addTask(6,new EntityAIWatchClosest(this,EntityPlayer.class,16));
        tasks.addTask(7,new EntityAILookIdle(this));
        targetTasks.addTask(1,new EntityAIHurtByTarget(this,false));
        targetTasks.addTask(2,new EntityAINearestAttackableTarget<>(this,Goatman.class,false));
    }
    protected void dropFewItems(boolean hit,int looting){dropItem(GoatmanMod.horn,2+rand.nextInt(3));}
    protected void updateAITasks(){
        super.updateAITasks();
        stomp--; thud--;
        if(getAttackTarget()==null){
            EntityPlayer p=world.getNearestPlayerNotCreative(this,90);
            if(p!=null && getDistance(p)>30 && thud<=0){
                playSound(GoatmanMod.sounds.get("ram_stomp"),2,.85f); thud=1200+rand.nextInt(1200);
            }
            if(p==null || getDistance(p)>7) watch=0;
            else {
                getLookHelper().setLookPositionWithEntity(p,30,30);
                if(++watch>100) setAttackTarget(p);
            }
        } else if(phase()==0 && stomp<=0 && getDistance(getAttackTarget())<6){
            stomp=400+rand.nextInt(300);
            playSound(GoatmanMod.sounds.get("ram_stomp"),2,1);
            dust(30,2.5);
            for(EntityLivingBase e: world.getEntitiesWithinAABB(EntityLivingBase.class,getEntityBoundingBox().grow(5),v->v!=this)){
                Vec3d dir=new Vec3d(e.posX-posX,0,e.posZ-posZ).normalize();
                e.addVelocity(dir.x*1.5,.5,dir.z*1.5); e.velocityChanged=true;
                if(e instanceof EntityPlayer) e.addPotionEffect(new PotionEffect(MobEffects.SLOWNESS,80,2));
            }
            smash(getEntityBoundingBox().grow(3,0,3),0);
        }
    }
    private void dust(int count,double spread){
        ((WorldServer)world).spawnParticle(EnumParticleTypes.CLOUD,posX,posY+.15,posZ,count,spread,.1,spread,.02);
    }
    private void smash(AxisAlignedBB box,int charge){
        if(!ForgeEventFactory.getMobGriefingEvent(world,this)) return;
        for(BlockPos p:BlockPos.getAllInBox(new BlockPos(box.minX,box.minY,box.minZ),new BlockPos(box.maxX,box.maxY,box.maxZ))){
            Block b=world.getBlockState(p).getBlock();
            if(b instanceof BlockLeaves || world.getBlockState(p).getMaterial()==Material.GLASS ||
                    charge>0 && (b instanceof BlockFence || b instanceof BlockDoor || b instanceof BlockFenceGate || charge>10 && b instanceof BlockLog))
                world.destroyBlock(p,true);
        }
    }
    private class Charge extends EntityAIBase {
        int elapsed,next;
        double speed;
        Vec3d direction;
        Charge(){setMutexBits(3);}
        public boolean shouldExecute(){
            EntityLivingBase t=getAttackTarget();
            return ticksExisted>=next && t!=null && t.isEntityAlive() && getDistance(t)>8 && getDistance(t)<40 && canEntityBeSeen(t);
        }
        public boolean shouldContinueExecuting(){return phase()!=0 && getAttackTarget()!=null && getAttackTarget().isEntityAlive();}
        private void enter(int state){dataManager.set(PHASE,state); elapsed=0;}
        public void startExecuting(){enter(1); speed=Math.min(.85,.45+getDistance(getAttackTarget())*.012);}
        public void resetTask(){enter(0); next=ticksExisted+300;}
        public void updateTask(){
            EntityLivingBase target=getAttackTarget();
            navigator.clearPath(); elapsed++;
            Vec3d delta=new Vec3d(target.posX-posX,0,target.posZ-posZ);
            if(phase()!=2) motionX=motionZ=0;
            switch(phase()){
                case 1:
                    getLookHelper().setLookPositionWithEntity(target,30,30);
                    if(elapsed>=40){direction=delta.normalize(); enter(2);}
                    break;
                case 2:
                    if(elapsed%6==1) playSound(GoatmanMod.sounds.get("ram_stomp"),.7f,1.7f);
                    if(elapsed%3==0) dust(3,.5);
                    motionX=direction.x*speed; motionZ=direction.z*speed;
                    rotationYaw=renderYawOffset=(float)Math.toDegrees(Math.atan2(direction.z,direction.x))-90;
                    smash(getEntityBoundingBox().grow(.4,0,.4).offset(direction.scale(.8)),elapsed);
                    for(EntityLivingBase e:world.getEntitiesWithinAABB(EntityLivingBase.class,getEntityBoundingBox().grow(1.2),v->v!=Ram.this)){
                        e.attackEntityFrom(DamageSource.causeMobDamage(Ram.this),14);
                        e.addVelocity(direction.x*2.2,.6,direction.z*2.2); e.velocityChanged=true;
                    }
                    if(collidedHorizontally){
                        playSound(GoatmanMod.sounds.get("ram_crash"),2,1);
                        if(rand.nextFloat()<.15f) dropItem(GoatmanMod.horn,1);
                        enter(3);
                    } else if(elapsed>35 || delta.dotProduct(direction)<-1) enter(0);
                    break;
                case 3:
                    if(getDistance(target)<2.8){attackEntityAsMob(target); enter(0);}
                    else if(elapsed>=80) enter(0);
            }
        }
    }
}
