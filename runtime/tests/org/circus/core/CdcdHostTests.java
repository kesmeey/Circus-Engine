package org.circus.core;
import java.io.*;
import java.util.*;

/** Independent3963-specific contracts: cached scene-read is not the catalog index,
 * and page-zero quick slots are reversed before the eight-slot stride. */
public final class CdcdHostTests {
    private static int checks;
    private static void check(boolean value,String why){checks++;if(!value)throw new AssertionError(why);}
    private static byte[] names(){byte[] b=new byte[20+3*188];b[16]=3;for(int n=0;n<3;n++){byte[] text=("story"+n).getBytes(Binary.SJIS);System.arraycopy(text,0,b,20+n*188,text.length);}return b;}
    private static CdcdHost host()throws Exception{
        GameResources files=new GameResources(new GameResources.Storage(){
            public Set<String> paths(){return new HashSet<>(Arrays.asList("AdvData/DAT/NAMES.DAT","AdvData/SE/abcd/003.PCM"));}
            public byte[] read(String path,int limit)throws IOException{if(names().length>limit)throw new IOException("test bound");return names();}
            public Archive.Source source(String path){final byte[] data=path.replace('\\','/').equalsIgnoreCase("AdvData/SE/abcd/003.PCM")?new byte[0]:names();return new Archive.Source(){public long size(){return data.length;}public byte[] read(long at,int count)throws IOException{Binary.range(at,count,data.length);return Arrays.copyOfRange(data,(int)at,(int)at+count);}};}
        });
        CdcdHost h=new CdcdHost(new CircusResources(files,Profiles.get("cdcd-3963")),TextCodec.identity());h.attach(new Variables(h,Variables.Model.PC_BYTE));return h;
    }
    private static byte[] save(CdcdHost h)throws IOException{ByteArrayOutputStream b=new ByteArrayOutputStream();h.save(new DataOutputStream(b));return b.toByteArray();}
    private static void rows(CdcdHost h){h.grid.clear();for(int n=0;n<8;n++){Dc2Ui.Button b=new Dc2Ui.Button();b.top=n*50;b.bottom=b.top+40;b.right=100;h.grid.add(b);}}
    public static int run()throws Exception{
        checks=0;Profile p=Profiles.get("cdcd-3963");
        check(p.version==0x3963&&p.headerStride==4&&p.versionBytes==2,"Own exact loader stamp/header");
        check(p.signedFetchOpcode&&!p.extensionAtFetch&&p.ownsExtension(0x52)&&p.ownsStringPayload(0x4e),"Native signed fetch and owned payloads");
        check(p.operation(0x80).equals("native.no_effect")&&p.operation(0x1c).equals("cdcd.system.command"),"Version-owned dispatch defaults/service");
        CdcdHost h=host();check(h.pc1==null&&!h.second,"Independent legacy presentation has no PC1 memory owner");
        h.write(97,511,1);h.write(98,1023,1);h.write(100,99,1);check(h.read(97,511)==1&&h.read(98,1023)==1&&h.read(100,99)==1,"Native system table endpoints");h.write(90,1023,1);check(h.read(90,1023)==1,"Native scratch90 extends1024bytes to title-buffer boundary");
        check(h.read(99,7)==25&&h.read(99,9)==30&&h.read(99,11)==8&&h.read(99,12)==1,"Exact PE settings defaults");
        h.write(98,2,1);h.beforeTransfer(1,"story2");check(h.read(99,251)==1,"251 is the cached seen byte returned by41BD30, never catalog index2");
        h.beforeTransfer(2,"story1");check(h.read(99,251)==1,"Mode2 retains original cached seen state");
        h.beforeTransfer(3,"story0");check(h.read(99,251)==0,"Mode3 caches unread scene0");h.write(98,0,1);check(h.read(99,251)==0,"Marking scene seen cannot alter its already cached first-play state");
        h.write(99,251,77);h.write(95,0,1);check(h.read(99,251)==0&&h.read(95,0)==0,"Read-only cached seen and absent voice bank");
        CdcdHost firstPlay=host();MesScript initial=new MesScript("story1",new byte[]{0,0,0,0,0x63,0x39,0,0,0},p);firstPlay.loadedInitial(initial,6);firstPlay.command("text.body",new int[0],"first".getBytes(Binary.SJIS));check(firstPlay.read(98,1)==0&&firstPlay.read(99,251)==0,"Body does not mark scene or skip first-play cache");firstPlay.beforeTransfer(2,"story2");check(firstPlay.read(98,1)==0,"Mode2 never marks departing story");firstPlay.beforeTransfer(1,"story2");check(firstPlay.read(98,1)==1&&firstPlay.read(99,251)==0,"Mode1 marks departing story then caches unread destination");check(firstPlay.read(90,1)==1,"41BCB0 also marks its separate transient90bank");
        h.write(99,243,255);check(h.read(99,243)==-1,"Native selection255 becomes signedminus1");
        h.play(1,"SE/other",false);int soundGeneration=h.audioGeneration[1];h.play(1,"SE\\abcd\\003",false);check(!h.audioActive[1]&&h.audio[1].isEmpty()&&h.audioGeneration[1]==soundGeneration+1,"Native empty effect stops previous channel and never creates PCM");check(h.failedSoundCount==1&&h.failedSoundRequest.contains("empty"),"Failed optional sound remains diagnosable");h.play(1,"SE/another",false);check(h.audioActive[1]&&h.audio[1].equals("SE/another"),"Other sounds retain ordinary validation/playback");
        MesScript pair=new MesScript("story0",new byte[]{0,0,0,0,0x63,0x39,0x32,'a',0,0x45,'b',0,0,0,0},p);
        h.position(pair,6);h.command("pc.character",new int[0],new byte[]{'a'});check(h.scene.slots[2].equals("a")&&h.scene.slots[3].equals("b"),"32 optional45 loads both independent actors");
        MesScript quick=new MesScript("story0",new byte[]{0,0,0,0,0x63,0x39,0x41,'r',0,0,0,0,0x31,'r',0,0,0,0},p);
        check(h.interceptInstruction(quick,quick.instruction(6))==12,"Missing quicksave0 follows native failure label");h.availableSaves.add(0);check(h.interceptInstruction(quick,quick.instruction(6))==9,"Available quicksave0 falls through without requestingload");
        rows(h);h.write(99,0,0);h.command("cdcd.system.command",new int[]{6,0},new byte[0]);check(h.gridSlot(0)==1&&h.gridSlot(1)==0&&h.gridSlot(2)==2,"Native page0 reversed quick slots");
        check(h.grid.get(0).action.isEmpty()&&h.grid.get(1).action.isEmpty()&&h.grid.get(2).action.equals("selsave"),"SAVE disables both quick slots");
        h.write(99,0,2);h.availableSaves.add(19);h.command("cdcd.system.command",new int[]{6,1},new byte[0]);check(h.gridSlot(3)==19&&h.grid.get(3).action.equals("selsave"),"LOAD eight-row stride and same label");
        h.gridWaiting=h.ui.waiting=true;check(new String(h.menuActionForGrid(3),Binary.SJIS).equals("selsave")&&h.read(99,254)==19,"Grid returns native label and absolute slot");
        h.command("cdcd.actor_motion",new int[]{40,-20,0,0},new byte[0]);h.elapse(10);check(h.scene.character(0,0)==16&&h.scene.character(0,1)==-16&&h.waiting(),"Actor native speed1 is16 per10ms");
        CdcdHost next=host();next.load(new DataInputStream(new ByteArrayInputStream(save(h))));next.elapse(20);check(next.scene.character(0,0)==40&&next.scene.character(0,1)==-20,"Cold restore retains actor target and clock");next.elapse(10);check(!next.waiting(),"Arrival releases on following native poll");
        next.command("cdcd.scene_motion",new int[]{-8,8,0,0},new byte[0]);next.elapse(10);check(next.scene.backgroundX()==-4&&next.scene.backgroundY()==4,"Background native speed1 is4 per10ms");
        next.command("cdcd.scene_motion",new int[]{20,30,1,0},new byte[0]);check(next.scene.backgroundX()==20&&next.scene.backgroundY()==30,"Scene preload mode applies immediate coordinates");
        next.command("pc.effect",new int[]{5,1},new byte[0]);check(next.scene.slots[16].equals("abcd/system/SAKU_YUKI01")&&next.scene.particleKind==1,"Native5 retains original particle texture");next.command("pc.effect",new int[]{8,3},new byte[0]);check(next.scene.slots[16].equals("abcd/system/newsnow")&&next.scene.particleStrength==3,"Native8 retains original new-snow texture and density");
        byte[] unmatched=new byte[0xb00];unmatched[0xae2]=0x4b;unmatched[0xaf8]=7;check(CdcdChineseScriptRepair.normalize("KU_002_b",unmatched)==unmatched,"Unmatched whole source hash is never repaired");check(CdcdChineseScriptRepair.normalize("another",unmatched)==unmatched,"Other script is never repaired");
        byte[] literal={(byte)0xa1,(byte)0xb8,'y','o','u','$','a','r','e','$','f','i','n','i','s','h',(byte)0xa3,(byte)0xa1,(byte)0xa1,(byte)0xb9};byte[] repaired=CdcdChineseScriptRepair.display("KU_002_b",CdcdChineseScriptRepair.NORMALIZED_SHA256,0xae2,literal);check(repaired[5]==32&&repaired[9]==32&&literal[5]=='$',"Only trusted exact normalized body restores its two spaces without source mutation");check(CdcdChineseScriptRepair.display("KU_002_b","wrong",0xae2,literal)==literal,"Unmatched normalized source preserves literal dollars");check(CdcdChineseScriptRepair.display("KU_002_b",CdcdChineseScriptRepair.NORMALIZED_SHA256,0xae1,literal)==literal,"Another record offset preserves literal dollars");byte[] otherLiteral="price$5".getBytes(Binary.SJIS);check(CdcdChineseScriptRepair.display("KU_002_b",CdcdChineseScriptRepair.NORMALIZED_SHA256,0xae2,otherLiteral)==otherLiteral,"Other literal dollar text remains unchanged");
        CdcdCredits c=new CdcdCredits();Variables v=new Variables(host(),Variables.Model.PC_BYTE);for(int n=0;n<19;n++)v.write(3,50+n,1);c.prepare(2,v);c.begin(2);check(c.image().equals("abcd/ED/sukumizu2_ED01")&&c.count()==19,"Own ending2 has19realpages");c.elapse(1001);check(c.page==1&&c.active,"Per-page native script seconds");c.elapse(20000);check(!c.active&&c.complete(2),"Completion waits for all real page durations");
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();c.save(new DataOutputStream(bytes));CdcdCredits restore=new CdcdCredits();restore.load(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())));check(restore.complete(2)&&restore.variant==2,"Ending completion clock persists");
        return checks;
    }
    public static void main(String[] args)throws Exception{System.out.println("PASS CdcdHost "+run()+" checks");}
}
