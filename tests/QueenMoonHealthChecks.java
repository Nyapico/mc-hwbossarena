package jp.chiikawa.hwbossarena.queen;

import static jp.chiikawa.hwbossarena.queen.QueenGimmickChecks.*;
import java.lang.reflect.*;
import java.nio.file.*;
import java.util.concurrent.atomic.AtomicReference;
import jp.chiikawa.hwbossarena.*;
import org.bukkit.entity.*;

final class QueenMoonHealthChecks {
    private static int checks;
    private static void check(boolean ok,String why){checks++;if(!ok)throw new AssertionError("moon HP: "+why);}
    @SuppressWarnings("unchecked")
    static void run(HwBossArena owner,Mob boss,Person a,Person b)throws Exception {
        reset(boss);set("moonMagicAt",Integer.MAX_VALUE);set("moonDeadline",Integer.MAX_VALUE);
        QueenMoonHealth moon=run.moon;
        check(moon.up()&&moon.max()==150&&moon.health()==150,"scaled boss max HP 1000 x15 percent at start");
        double before=owner.fight().damage().getOrDefault(a.id,0d);
        check(moon.credit(a.p,10)==10&&moon.health()==140,"player damage uses 1.0");
        check(owner.fight().damage().get(a.id)==before+5,"FightTracker adds actual HP in existing heart units");
        check(moon.credit(a.p,Double.NaN)==0&&moon.credit(a.p,-1)==0,"invalid damage ignored");
        run.command("moon",boss);check(moon.credit(a.p,10)==10&&moon.health()==130,"new moon also uses 1.0");
        var darkness=a.potions.get(org.bukkit.potion.PotionEffectType.DARKNESS);
        check(darkness!=null&&darkness.getAmplifier()==0&&!darkness.hasParticles()&&darkness.hasIcon(),"new moon darkness with icon and no particles");
        check(moon.credit(a.p,999999)==130,"overkill capped to remaining moon health");
        rawAdvance(1);int broken=now();
        check(!moon.up()&&live("hwq_moon_sphere_new")==0&&vars.get("hw_moon_up")==0,"shatter hides display and disables moon selection");
        check(vars.get("hw_stun")==1,"shatter starts queen stun");
        check(!a.potions.containsKey(org.bukkit.potion.PotionEffectType.DARKNESS),"shatter clears darkness");
        check(run.multiplier(false)==1&&run.multiplier(true)==1,"both damage multipliers 1.0 while moon absent");
        run.command("moon",boss);check(!(boolean)get("full"),"phase change blocked while absent");
        run.command("rain",boss);run.command("dark",boss);run.command("sand",boss);run.command("clock",boss);
        check(((java.util.List<?>)get("moonRains")).isEmpty()&&((java.util.List<?>)get("darkOrbs")).isEmpty()
                &&(int)get("sandEnd")==0&&(int)get("clockEnd")==0,"moon skills suppressed including debug");
        check(!run.moonFire.orb(),"orb launch blocked");
        rawAdvance(59);check(vars.get("hw_stun")==1,"stun through tick 59");rawAdvance(1);check(vars.get("hw_stun")==0,"stun ends at 60 ticks");
        run.command("star",boss);check((int)get("starEnd")!=0,"non-moon star remains available");
        // 途中reloadでも既に予約した75秒は保持、次の復活で体力比を読む。
        Field f=HwBossArena.class.getDeclaredField("tuning");f.setAccessible(true);var ref=(AtomicReference<Tuning>)f.get(owner);Tuning saved=ref.get();
        String defaults=Files.readString(Path.of("src/main/resources/config.yml"));
        try {
            ref.set(Tuning.parse("bosses:\n  queen:\n    gimmicks:\n      moon:\n        hp-ratio: 0.3\n        respawn-seconds: 10\n",defaults).retainBosses(saved));
            rawAdvance(1339);check(!moon.up()&&now()==broken+1399,"absent through tick 1399");
            rawAdvance(1);Field w=QueenMoonHealth.class.getDeclaredField("warned");w.setAccessible(true);check(w.getBoolean(moon),"warning starts five seconds before respawn");
            rawAdvance(99);check(!moon.up(),"absent through tick 1499");rawAdvance(1);
            check(moon.up()&&moon.health()==325&&moon.max()==325,"full health respawn at exactly 1500 ticks with reloaded ratio plus one break");
            check((boolean)get("full")&&vars.get("hw_moon_up")==1,"respawn resets full moon and reopens selection");
            run.command("moonbreak",boss);rawAdvance(1);rawAdvance(199);check(!moon.up(),"next break uses new ten-second delay");rawAdvance(1);check(moon.up(),"new delay expires exactly");
        } finally {ref.set(saved);run.cleanup();}
        check(!moon.up()&&moon.health()==0,"cleanup resets all moon health state");
        for(String text:new String[]{"hp-ratio: 0","hp-ratio: 1.1","respawn-seconds: 4"}) {
            boolean rejected=false;try{Tuning.parse("bosses:\n  queen:\n    gimmicks:\n      moon:\n        "+text+"\n",defaults);}catch(Exception e){rejected=true;}check(rejected,"reject invalid "+text);
        }
        reset(boss);set("moonMagicAt",Integer.MAX_VALUE);
        moon=run.moon;moon.breakNow();rawAdvance(1);double fullHP=boss.getHealth();
        rawAdvance(60);check(boss.getHealth()==fullHP,"full-moon healing also stops while absent");
        set("phase",2);set("sandAt",now());set("clockAt",now());set("returnAt",Integer.MAX_VALUE);vars.put("hw_auto",1);
        rawAdvance(1);check((int)get("sandEnd")==0&&(int)get("clockEnd")==0,"automatic major selection excludes sand and clock");
        vars.put("hw_auto",0);run.cleanup();reset(boss);
        run.command("shard",boss);run.moon.breakNow();rawAdvance(61);
        check(run.shielded()&&!boss.hasAI(),"moon stun expiry preserves active shard root");
        run.cleanup();reset(boss);run.command("color",boss);run.moon.breakNow();rawAdvance(61);
        check((int)get("colorEnd")!=0&&!boss.hasAI(),"moon stun expiry preserves active color root");
        run.cleanup();reset(boss);
        // HIGHESTで非プレイヤーを取消し、MONITORで取消済みイベントを集計しない。
        moon=run.moon;
        LivingEntity fake=(LivingEntity)java.lang.reflect.Proxy.newProxyInstance(LivingEntity.class.getClassLoader(),new Class<?>[]{LivingEntity.class},(obj,method,args)->method.getName().equals("getUniqueId")?java.util.UUID.fromString("00000000-0000-0000-0000-000000000001"):null);
        Field h=QueenMoonHealth.class.getDeclaredField("hitbox");h.setAccessible(true);h.set(moon,fake);
        var other=new org.bukkit.event.entity.EntityDamageByEntityEvent(boss,fake,org.bukkit.event.entity.EntityDamageEvent.DamageCause.ENTITY_ATTACK,10);
        moon.protect(other);check(other.isCancelled(),"queen and non-player attacks cancelled");
        h.set(moon,null);run.cleanup();reset(boss);
        bossBarChecks(boss,a);
        System.out.println("PASS: moon HP/shatter/stun/disabled skills/multipliers/1500-tick respawn/reload/score "+checks+" checks");
    }
    /** クライアントと同じ追加順のリストを持ち、再表示・復活・終了を検査する。 */
    private static void bossBarChecks(Mob boss,Person a)throws Exception {
        reset(boss); a.at=bossAt.clone();
        QueenMoonHealth moon=run.moon;
        java.util.List<String> visible=new java.util.ArrayList<>();
        class Bar implements InvocationHandler {
            final String name; final java.util.List<Player> viewers=new java.util.ArrayList<>();
            String title="";
            Bar(String name){this.name=name;}
            org.bukkit.boss.BossBar proxy(){return (org.bukkit.boss.BossBar)Proxy.newProxyInstance(
                    org.bukkit.boss.BossBar.class.getClassLoader(),new Class<?>[]{org.bukkit.boss.BossBar.class},this);}
            public Object invoke(Object p,Method m,Object[] args){
                switch(m.getName()) {
                    case "getPlayers": return java.util.List.copyOf(viewers);
                    case "addPlayer": if(!viewers.contains(args[0])){viewers.add((Player)args[0]);if(args[0]==a.p)visible.add(name);}break;
                    case "removePlayer": viewers.remove(args[0]);if(args[0]==a.p)visible.remove(name);break;
                    case "removeAll": viewers.clear();visible.remove(name);break;
                    case "setTitle": title=(String)args[0];break;
                    case "getTitle": return title;
                }
                return null;
            }
        }
        Bar queen=new Bar("queen"), moonBar=new Bar("moon");
        for(var entry:java.util.Map.of("queenBar",queen.proxy(),"bar",moonBar.proxy()).entrySet()) {
            Field f=QueenMoonHealth.class.getDeclaredField(entry.getKey());f.setAccessible(true);f.set(moon,entry.getValue());
        }
        run.command("dawn",boss);
        moon.updateBars();check(visible.equals(java.util.List.of("queen","moon")),"initial order queen before moon");
        check(!run.dawnLabel().isEmpty()&&moonBar.title.equals("☾ 月"+run.dawnLabel()),"dawn label appears on moon bar");
        check(queen.title.equals("§5§l宵闇の女王 ☾満月"),"queen title preserved");
        // 既に逆順になっている場合にも、両方を外してから正順で追加する。
        visible.clear();visible.add("moon");visible.add("queen");
        moon.showBars(a.p,true,"test");check(visible.equals(java.util.List.of("queen","moon")),"re-add repairs inverse order");
        moon.respawn(new org.bukkit.event.player.PlayerRespawnEvent(a.p,a.at,false));moon.updateBars();
        check(visible.equals(java.util.List.of("queen","moon")),"respawn order");
        moon.world(new org.bukkit.event.player.PlayerChangedWorldEvent(a.p,world));moon.updateBars();
        check(visible.equals(java.util.List.of("queen","moon")),"world transition order");
        moon.quit(new org.bukkit.event.player.PlayerQuitEvent(a.p,(String)null));
        check(visible.isEmpty(),"quit removes both bars");
        moon.join(new org.bukkit.event.player.PlayerJoinEvent(a.p,(String)null));moon.updateBars();
        check(visible.equals(java.util.List.of("queen","moon")),"rejoin order");
        moon.breakNow();rawAdvance(1);
        check(visible.equals(java.util.List.of("queen"))&&queen.title.contains("砕けた月"),"shatter keeps queen only and updates title");
        rawAdvance(1500);
        check(visible.equals(java.util.List.of("queen","moon")),"moon respawn keeps queen first");
        moon.restoreForMoonfall();moon.updateBars();
        check(visible.equals(java.util.List.of("queen","moon")),"moonfall restoration order");
        run.cleanup();check(visible.isEmpty()&&queen.viewers.isEmpty()&&moonBar.viewers.isEmpty(),"fight cleanup removes both bars");
    }

}
