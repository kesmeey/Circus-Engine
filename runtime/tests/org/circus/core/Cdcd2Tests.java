package org.circus.core;
import java.io.*;
import java.util.*;

/** Native-derived vectors for CDCD2 41C090/41BBF0/420730, not PC2 opcode shifts. */
public final class Cdcd2Tests {
    private static int checks;
    private static void check(boolean ok,String label){checks++;if(!ok)throw new AssertionError(label);}
    private interface Attempt {void run()throws Exception;}
    private static void fails(Attempt work,String needle)throws Exception{try{work.run();throw new AssertionError("Expected CDCD2 rejection "+needle);}catch(IOException expected){check(expected.getMessage().contains(needle),expected.getMessage());}}
    private static CircusResources resources(String profile)throws IOException {
        final byte[] names=new byte[20];
        GameResources files=new GameResources(new GameResources.Storage(){
            public Set<String> paths(){return Collections.singleton("AdvData/DAT/NAMES.DAT");}
            public byte[] read(String path,int limit){return names.clone();}
            public Archive.Source source(String path){return new Archive.Source(){public long size(){return names.length;}public byte[] read(long at,int count)throws IOException{Binary.range(at,count,names.length);return Arrays.copyOfRange(names,(int)at,(int)at+count);}};}
        });
        return new CircusResources(files,Profiles.get(profile));
    }
    private static Cdcd2Host host()throws Exception {
        CircusResources data=resources("cdcd2-4d69");Cdcd2Host h=new Cdcd2Host(data,TextCodec.identity(),1);h.attach(new Variables(h,data.profile.variableModel));
        h.loadedInitial(new MesScript("START",new byte[]{0,0,0,0,0x69,0x4d,0,0,0},data.profile),6);return h;
    }
    private static void command(Cdcd2Host h,String op,int... words)throws IOException{h.command(op,words,new byte[0]);}
    private static void load(Cdcd2Host h,int slot,String name)throws IOException{h.command("pc.character",new int[]{slot},name.getBytes(Binary.SJIS));}
    private static byte[] save(Cdcd2Host h)throws IOException{ByteArrayOutputStream bytes=new ByteArrayOutputStream();h.save(new DataOutputStream(bytes));return bytes.toByteArray();}
    public static int run()throws Exception {
        checks=0;Cdcd2Host h=host();Profile p=Profiles.get("cdcd2-4d69");
        check(h.second&&h.pc1==null,"CDCD2 owns PC-byte family without PC1 native runtime");
        check(p.variableModel==Variables.Model.PC_BYTE,"41A430 has no PC2 wide view");
        h.variables.write(0,1,999);check(h.variables.read(0,1)==255,"ordinary clamps high");h.variables.write(0,1,-5);check(h.variables.read(0,1)==0,"ordinary clamps low");
        h.variables.write(200,1,0x11223344);check(h.variables.read(200,1)==0&&h.variables.read(0,1)==0,"unmapped wide bank never aliases ordinary bytes");
        h.write(99,25,1);check(h.read(99,25)==0,"native missing preference25 is not PC2 rapid gate");
        for(int[] bank:new int[][]{{100,100},{97,512},{98,1024},{95,100},{90,1024}}){h.write(bank[0],bank[1]-1,255);check(h.read(bank[0],bank[1]-1)==255,"native byte bank tail "+bank[0]);fails(()->h.read(bank[0],bank[1]),"span");}
        command(h,"cdcd2.actor_position",10,20,2,0);command(h,"cdcd2.actor_transform",75,441,322,18);load(h,2,"actor");command(h,"dm.ui.commit");
        check(Arrays.equals(h.scene.shown.actors[2],new int[]{10,20,75,441,322,0}),"41BBF0 commits staged XYZ separately from pivot");
        command(h,"cdcd2.actor_position",100,120,2,0);command(h,"dm.ui.commit");check(h.scene.shown.actors[2][0]==10,"64 staging does not move live actor");
        command(h,"cdcd2.actor_transform",26,36,999,2);h.write(99,12,0);h.elapse(0);check(h.scene.shown.actors[2][0]==18&&h.scene.shown.actors[2][1]==28,"420730 moves8 both axes");
        h.elapse(10);check(h.scene.shown.actors[2][0]==26&&h.actorMotionActive(),"arrival draw remains waiting");
        byte[] bytes=save(h);Cdcd2Host cold=host();cold.load(new DataInputStream(new ByteArrayInputStream(bytes)));check(Arrays.equals(bytes,save(cold)),"cold snapshot preserves live and staged actors");cold.elapse(10);check(!cold.actorMotionActive(),"next poll releases actor wait");
        command(h,"cdcd2.actor_transform",80,90,123,255);check(h.scene.character(0,2)==80&&h.scene.character(1,2)==90,"CDCD2 FF scales words0+1 unlikePC2");
        fails(()->command(h,"pc.actor_transform",1,2,3,0),"own native operation");
        fails(()->command(h,"cdcd2.command",99,0),"native system service");
        h.grid.clear();for(int n=0;n<10;n++)h.grid.add(new Dc2Ui.Button());h.write(99,0,3);command(h,"cdcd2.command",6,0);
        check(h.grid.get(0).binding==1&&h.grid.get(1).binding==2&&h.grid.get(2).binding==27&&h.grid.get(9).binding==34,"407470 fixed first slots1/2 plus8-per-page");
        check(h.grid.get(0).action.isEmpty()&&h.grid.get(1).action.isEmpty()&&h.grid.get(2).action.equals("selsave"),"native save excludes first two protected slots");
        h.availableSaves.add(2);h.availableSaves.add(29);command(h,"cdcd2.command",6,1);check(h.grid.get(1).action.equals("selsave")&&h.grid.get(4).action.equals("selsave")&&h.grid.get(0).action.isEmpty(),"native load binds existing slots and shared selsave label");
        h.title.start(h);check(h.waiting()&&h.ui.waiting&&h.ui.buttons.size()==5,"native title owns modal wait and five controls");
        check(h.ui.buttons.get(0).action.equals("start")&&h.ui.buttons.get(1).action.equals("load")&&h.ui.buttons.get(2).action.equals("omake"),"native title branches original MAIN labels");
        check(h.ui.buttons.get(0).left==344&&h.ui.buttons.get(0).top==216&&h.ui.buttons.get(4).right==480,"native44DE98 title hit rectangles");
        check(h.scene.slots[1].endsWith("title_back00")&&h.scene.slots[26].endsWith("title_chip"),"native title atlas and first background");
        h.elapse(1000);check(h.scene.slots[1].endsWith("title_back00"),"native strict elapsed greater than1000");h.elapse(1);check(h.scene.slots[1].endsWith("title_back01"),"native background cycles after elapsed threshold");
        h.elapse(99999);check(h.scene.slots[1].endsWith("title_back02"),"missed native title polls coalesce to one change");
        h.title.confirmation=true;h.title.publish(h);check(h.ui.buttons.size()==2&&h.ui.buttons.get(0).action.equals("yes_end")&&h.ui.buttons.get(1).action.equals("@cdcd2title:cancel"),"native yes_end/cancel confirmation actions");
        bytes=save(h);cold=host();cold.load(new DataInputStream(new ByteArrayInputStream(bytes)));check(Arrays.equals(bytes,save(cold)),"cold title snapshot includes confirmation and cycle state");
        for(int variant=0;variant<4;variant++){
            Cdcd2Host roll=host();roll.variables.write(0,7,variant);command(roll,"cdcd2.command",10,0);check(roll.ending.prepared&&!roll.ending.active,"ending prepare owns variant without starting");command(roll,"cdcd2.command",11,0);
            check(roll.ending.active&&roll.waiting()&&roll.ending.count()==(variant==1?13:11),"native ending modal and count");
            check(roll.ending.image().equals(variant==1?"bg\\black":"system\\"+(variant==0?"dc":variant==2?"hm":"ef")+"_end01"),"native first ending image");
            if(variant==1){roll.elapse(5200);check(roll.ending.page==0,"D2 black lead includes5200ms");roll.elapse(1);check(roll.ending.page==1,"D2 begins first original strip after5200ms");}
            byte[] state=save(roll);Cdcd2Host copy=host();copy.load(new DataInputStream(new ByteArrayInputStream(state)));check(Arrays.equals(state,save(copy)),"ending cold snapshot");
            check(roll.read(100,5)==0,"ending clear flag waits for completion");roll.elapse(600000);check(!roll.ending.active&&roll.read(100,5)==1,"real clock completes native page sequence and clear flag");
        }
        Cdcd2Host pan=host();command(pan,"cdcd2.scroll",-20,-30,1,0);command(pan,"cdcd2.scroll",0,0,2,0);command(pan,"pc.effect",6,3);pan.elapse(39);check(pan.scene.backgroundX()==-20,"async pan waits40ms");pan.elapse(1);check(pan.scene.backgroundX()==-17&&pan.scene.backgroundY()==-27,"native pan step3 bothaxes");pan.elapse(1000);check(pan.scene.backgroundX()==-14,"coalesced timer produces one native callback");
        bytes=save(pan);cold=host();cold.load(new DataInputStream(new ByteArrayInputStream(bytes)));check(Arrays.equals(bytes,save(cold)),"pan target and poll divider cold persistence");command(pan,"pc.effect",0,0);check(!pan.pan.active,"effect0 cancels native pan");
        command(pan,"pc.effect",6,3);pan.command("pc.background",new int[0],"other".getBytes(Binary.SJIS));check(!pan.pan.active,"native30 background load cancels pan6");
        Cdcd2Host selected=host();fails(()->command(selected,"cdcd2.command",16,0),"metadata is unbound");selected.saveFields=slot->{check(slot==3,"native selected slot metadata resolver");return new int[]{1,4};};selected.write(99,254,3);command(selected,"cdcd2.command",16,0);check(selected.variables.read(0,7)==1&&selected.variables.read(0,6)==4,"native16 copies only selected game and icon fields");
        return checks;
    }
    public static void main(String[] args)throws Exception {System.out.println("PASS CDCD2 "+run());}
}
