package probe;
import io.github.sefiraat.networks.slimefun.network.NetworkQuantumStorage;
import io.github.sefiraat.networks.network.NetworkRoot;
import io.github.sefiraat.networks.network.stackcaches.*;
import io.github.thebusybiscuit.slimefun4.api.items.SlimefunItem;
import io.github.thebusybiscuit.slimefun4.implementation.Slimefun;
import me.mrCookieSlime.Slimefun.api.inventory.BlockMenu;
import me.mrCookieSlime.CSCoreLibPlugin.general.Inventory.ClickAction;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.*;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

public class Probe extends JavaPlugin {
    String phase=System.getProperty("probe");
    String id="NTW_QUANTUM_STORAGE_1";
    World world;
    Location loc(int i){return new Location(world,2+i,104,7);}
    BlockMenu menu(int i){return Slimefun.getDatabaseManager().getBlockDataController().getBlockDataFromCache(loc(i)).getBlockMenu();}
    QuantumCache cache(int i){return NetworkQuantumStorage.getCaches().get(loc(i));}
    void check(boolean ok,String msg){if(!ok) throw new AssertionError(msg);}
    void later(Runnable r){Bukkit.getScheduler().runTaskLater(this,()->{
        try{r.run();}catch(Throwable t){getLogger().severe("FAIL "+t);t.printStackTrace();Bukkit.shutdown();}
    },45);}
    public void onEnable(){
        world=Bukkit.getWorlds().getFirst();
        check("quantum-disposable".equals(world.getName()) && "127.0.0.1".equals(Bukkit.getIp()) && Bukkit.getOnlinePlayers().isEmpty() && phase!=null,"isolated test only");
        later(()->{
            loc(0).getChunk().addPluginChunkTicket(this);
            Slimefun.getDatabaseManager().getBlockDataController().getChunkData(loc(0).getChunk());
            later(this::start);
        });
    }
    void click(int i,int slot,boolean shift){
        var m=menu(i);
        check(!m.getMenuClickHandler(slot).onClick(null,slot,m.getItemInSlot(slot),new ClickAction(false,shift)),"movable button");
    }
    int count(int i,int slot){
        ItemStack s=menu(i).getItemInSlot(slot);
        return s==null||s.getType().isAir()?0:s.getAmount();
    }
    void total(int i,int n){
        var m=menu(i);
        var c=cache(i);
        long reserve=c.getAmountLong();
        int out=count(i,7);
        String lore=m.getItemInSlot(4).lore().stream().map(x->PlainTextComponentSerializer.plainText().serialize(x)).filter(x->x.startsWith("Stored: ")).findFirst().orElse("");
        getLogger().info(phase+" unit="+i+" reserve="+reserve+" output="+out+" input="+count(i,1)+" void="+c.isVoidExcess()+" "+lore);
        check(reserve+out==n && NetworkRoot.getNetworkStorage(m).getAmount()==n,"stock "+i);
        if(!phase.equals("seed")){
            check(lore.startsWith("Stored: "+String.format(java.util.Locale.US,"%,d",n)+" "),"display "+i);
            check(m.getItemInSlot(14).getType()==(c.isVoidExcess()?Material.LIME_DYE:Material.RED_DYE),"button "+i);
        }
    }
    void put(int i,Material mat,int n){
        check(count(i,1)==0,"occupied input");
        menu(i).replaceExistingItem(1,new ItemStack(mat,n));
    }
    void done(){getLogger().info("PASS "+phase);Bukkit.shutdown();}
    void start(){
        if(phase.equals("seed")){
            for(int i=0;i<9;i++){
                check(loc(i).getBlock().isEmpty(),"occupied");
                loc(i).getBlock().setType(SlimefunItem.getById(id).getItem().getType(),false);
                Slimefun.getDatabaseManager().getBlockDataController().createBlock(loc(i),id);
            }
            later(()->{
                for(int i=0;i<2;i++) NetworkQuantumStorage.setItem(menu(i),new ItemStack(Material.DIAMOND),64);
                click(1,13,true);
                later(()->{put(1,Material.DIAMOND,17);later(()->{total(0,64);total(1,81);check(cache(1).isVoidExcess(),"old void");done();});});
            });
            return;
        }
        total(0,64);total(1,81);
        check(!cache(0).isVoidExcess() && cache(1).isVoidExcess(),"legacy flags");
        if(phase.equals("stress")){
            var net=NetworkRoot.getNetworkStorage(menu(2));
            var ref=new ItemStack(Material.DIAMOND);
            for(int j=0;j<1000;j++){
                int n=j%64+1;
                var fetched=net.requestItem(new ItemRequest(ref,n));
                check(fetched!=null && fetched.getAmount()==n && fetched.isSimilar(ref),"withdraw "+j);
                check(NetworkRoot.getNetworkStorage(menu(2)).getAmount()==65-n,"debit "+j);
                net.depositItemStack(new ItemStack[]{fetched});
                check(fetched.getAmount()==0 && NetworkRoot.getNetworkStorage(menu(2)).getAmount()==65,"credit "+j);
            }
            getLogger().info("PASS 1000 balanced network transfers");
            later(()->{total(2,65);done();});return;
        }
        if(phase.equals("verify")){
            total(2,65);total(3,32);total(4,64);total(5,16);total(6,4160);
            check(cache(6).isVoidExcess() && cache(7).isVoidExcess(),"saved toggles");
            check(count(8,1)==1 && cache(8).getItemStack()==null,"nested restart");
            done();return;
        }
        put(2,Material.DIAMOND,1);put(3,Material.STONE,32);put(4,Material.STONE,64);
        put(5,Material.ENDER_PEARL,16);put(6,Material.STONE,64);
        click(7,14,false);
        menu(8).replaceExistingItem(1,SlimefunItem.getById(id).getItem().clone().asOne());
        later(()->{
            total(2,1);total(3,32);total(4,64);total(5,16);total(6,64);
            check(count(8,1)==1 && cache(8).getItemStack()==null,"nested");
            NetworkQuantumStorage.setItem(menu(2),new ItemStack(Material.GOLD_INGOT),0);
            check(cache(2).getItemStack().getType()==Material.DIAMOND,"reassignment");
            var net=NetworkRoot.getNetworkStorage(menu(2));
            var one=net.requestItem(new ItemRequest(new ItemStack(Material.DIAMOND),1));
            check(one!=null && one.getAmount()==1 && net.requestItem(new ItemRequest(one,1))==null,"withdraw once");
            put(2,Material.DIAMOND,64);put(6,Material.STONE,64);
            for(int j=0;j<63;j++){var stack=new ItemStack(Material.STONE,64);NetworkRoot.getNetworkStorage(menu(6)).depositItemStack(new ItemStack[]{stack});check(stack.getAmount()==0,"network fill");}
            later(()->{
                total(2,64);total(6,4160);
                put(2,Material.DIAMOND,1);put(6,Material.STONE,7);
                later(()->{
                    total(2,65);total(6,4160);
                    check(count(6,1)==7,"overflow lost");
                    click(6,14,false);
                    later(()->{
                        total(6,4160);check(count(6,1)==0,"void");
                        put(6,Material.DIRT,2);
                        later(()->{check(count(6,1)==2,"wrong item void");done();});
                    });
                });
            });
        });
    }
}
