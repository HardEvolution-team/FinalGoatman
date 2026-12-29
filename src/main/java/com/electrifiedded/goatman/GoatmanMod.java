package com.electrifiedded.goatman;

import com.electrifiedded.archaiclib.modern.potion.ModernEffects;
import net.minecraft.block.*;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.*;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.entity.*;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.*;
import net.minecraft.potion.PotionEffect;
import net.minecraft.util.*;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.*;
import net.minecraft.world.biome.Biome;
import net.minecraftforge.common.*;
import net.minecraftforge.common.util.EnumHelper;
import net.minecraftforge.event.RegistryEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.*;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.registry.EntityRegistry;
import net.minecraftforge.fml.relauncher.Side;
import java.util.*;

@Mod(modid="goatman", name="The Final Goatman", version="4.4.0", dependencies="required-after:archaiclib@[2.15.64,)")
@Mod.EventBusSubscriber(modid="goatman")
public class GoatmanMod {
    static final Map<String,SoundEvent> sounds = new HashMap<>();
    static final Item horn = new Item(), ward = new Item().setMaxStackSize(1);
    static final Block skull = new Skull();
    static final CreativeTabs tab = new CreativeTabs("goatman") {
        public ItemStack createIcon() { return new ItemStack(horn); }
    };
    static ResourceLocation id(String key) { return new ResourceLocation("goatman",key); }

    @Mod.EventHandler public void pre(FMLPreInitializationEvent e) {
        EntityRegistry.registerModEntity(id("goatman"),Goatman.class,"goatman.goatman",0,this,160,2,true,0x211d19,0xcac1ab);
        EntityRegistry.registerModEntity(id("ram"),Ram.class,"goatman.ram",1,this,160,2,true,0x39322a,0x942020);
        if(e.getSide()==Side.CLIENT){ net.minecraftforge.client.model.obj.OBJLoader.INSTANCE.addDomain("goatman"); Client.renderers(); }
    }
    @Mod.EventHandler public void init(FMLInitializationEvent e) {
        BiomeManager.addBiome(BiomeManager.BiomeType.COOL,new BiomeManager.BiomeEntry(land,1));
        BiomeDictionary.addTypes(land,BiomeDictionary.Type.MOUNTAIN,BiomeDictionary.Type.FOREST);
        for(Biome b: BiomeDictionary.getBiomes(BiomeDictionary.Type.MOUNTAIN))
            EntityRegistry.addSpawn(Ram.class,2,1,1,EnumCreatureType.MONSTER,b);
        MinecraftForge.EVENT_BUS.register(new Encounters());
        com.electrifiedded.archaiclib.modern.horror.Hearing.enable();
    }
    @Mod.EventHandler public void server(FMLServerStartingEvent e) { e.registerServerCommand(new net.minecraft.command.CommandBase() {
        public String getName(){return "goatman";}
        public String getUsage(net.minecraft.command.ICommandSender s){return "/goatman <spawn [sentinel|warning|lure|disguise|hunt]|cooldown n|ram>";}
        public int getRequiredPermissionLevel(){return 2;}
        public void execute(net.minecraft.server.MinecraftServer srv,net.minecraft.command.ICommandSender s,String[] a) throws net.minecraft.command.CommandException {
            EntityPlayer p=getCommandSenderAsPlayer(s); WorldServer w=(WorldServer)p.world;
            String c=a.length>0?a[0]:"spawn";
            if(c.equals("cooldown")){ Encounters.cooldown=a.length>1?parseInt(a[1]):0; return; }
            if(c.equals("ram")){ Ram r=new Ram(w); r.setPosition(p.posX+6,p.posY,p.posZ); w.spawnEntity(r); return; }
            String[] modes={"sentinel","warning","lure","disguise","hunt"};
            int f=4; if(a.length>1) for(int i=0;i<5;i++) if(modes[i].equals(a[1])) f=i;
            BlockPos pos=new BlockPos(p.posX+Math.cos(Math.toRadians(p.rotationYaw+90))*20,p.posY,p.posZ+Math.sin(Math.toRadians(p.rotationYaw+90))*20);
            pos=w.getHeight(pos);
            Goatman g=Encounters.spawn(w,p,pos,f);
            if(g!=null&&g.isDisguised()) g.testDisguise=a.length>2;
        }
    }); }
    static Biome land;
    @SubscribeEvent public static void biomes(RegistryEvent.Register<Biome> e) {
        land=new Biome(new Biome.BiomeProperties("Goat's Land").setBaseHeight(1).setHeightVariation(.5f).setTemperature(.4f)) {
            { decorator.treesPerChunk=6; decorator.grassPerChunk=4; }
            @Override public void decorate(World w,Random random,BlockPos origin) {
                super.decorate(w,random,origin);
                if(random.nextInt(24)!=0) return;
                BlockPos pos=w.getHeight(origin.add(8+random.nextInt(16),0,8+random.nextInt(16)));
                if(w.getBlockState(pos.down()).isFullCube()) w.setBlockState(pos,skull.getStateFromMeta(random.nextInt(4)),2);
            }
        };
        e.getRegistry().register(land.setRegistryName(id("goats_land")));
    }
    @SubscribeEvent public static void blocks(RegistryEvent.Register<Block> e) {
        e.getRegistry().register(skull.setRegistryName(id("ram_skull")).setTranslationKey("goatman.ram_skull").setCreativeTab(tab));
    }
    static final String[] items={"goatman_horn","goatman_ward","horned_cleaver","ram_skull"};
    @SubscribeEvent public static void items(RegistryEvent.Register<Item> e) {
        Item.ToolMaterial tier=EnumHelper.addToolMaterial("GOATMAN_HORN",2,780,6,5,14);
        Item cleaver=new ItemSword(tier) {
            @Override public boolean hitEntity(ItemStack s,EntityLivingBase victim,EntityLivingBase user) {
                victim.addPotionEffect(new PotionEffect(ModernEffects.DARKNESS,80));
                return super.hitEntity(s,victim,user);
            }
            @Override public boolean getIsRepairable(ItemStack s,ItemStack material) { return material.getItem()==horn; }
        };
        int i=0;
        for(Item item:new Item[]{horn,ward,cleaver,new ItemBlock(skull)}) {
            String name=items[i++];
            e.getRegistry().register(item.setRegistryName(id(name)).setTranslationKey("goatman."+name).setCreativeTab(tab));
        }
    }
    @SubscribeEvent public static void sounds(RegistryEvent.Register<SoundEvent> e) {
        List<String> names=new ArrayList<>(Arrays.asList("goatman_death","knock","ram_crash","ram_stomp","scratch","spotted","vanish","voice_line","flee_1","flee_2"));
        for(String stem:new String[]{"trot_","scream_","distant_voice_","goatman_hurt_"})
            for(int i=1;i<=4;i++) names.add(stem+i);
        for(String name:names) {
            SoundEvent sound=new SoundEvent(id(name)).setRegistryName(id(name));
            sounds.put(name,sound); e.getRegistry().register(sound);
        }
    }
    static class Skull extends BlockHorizontal {
        Skull(){ super(Material.ROCK); setHardness(1); }
        protected BlockStateContainer createBlockState(){return new BlockStateContainer(this,FACING);}
        public int getMetaFromState(IBlockState state){return state.getValue(FACING).getHorizontalIndex();}
        public IBlockState getStateFromMeta(int meta){return getDefaultState().withProperty(FACING,EnumFacing.byHorizontalIndex(meta));}
        public IBlockState getStateForPlacement(World w,BlockPos pos,EnumFacing side,float x,float y,float z,int meta,EntityLivingBase user){return getDefaultState().withProperty(FACING,user.getHorizontalFacing().getOpposite());}
        public boolean isOpaqueCube(IBlockState s){return false;}
        public boolean isFullCube(IBlockState s){return false;}
        public BlockRenderLayer getRenderLayer(){return BlockRenderLayer.CUTOUT;}
    }
}
