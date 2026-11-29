package org.circus.core;

import java.io.*;
import java.util.*;

/** C.D.C.D.3963: independently reviewed413080/4123D0/4125D0/4050F0.
 * Uses portable earlier800x600 drawing; it never instantiates PC1 addressed RAM. */
public final class CdcdHost extends PcHost {
    private boolean gridBound;
    private int motion=-1,targetX,targetY,motionAlpha,motionTick;
    private long motionClock;
    public final CdcdCredits cdcdCredits=new CdcdCredits();
    /** Last failed optional effect remains observable without manufacturing PCM. */
    public String failedSoundRequest="";
    public long failedSoundCount;

    public CdcdHost(CircusResources r,TextCodec c){
        super(r,c);
        if(!r.profile.id.equals("cdcd-3963")||pc1!=null||second)throw new IllegalArgumentException("CDCD3963 host binding");
        int[] keys={5,6,7,8,9,10,11,12,13,14,15,16,17,18,20};
        int[] values={1,1,25,25,30,1,8,1,0,1,1,8,1,1,1};
        for(int n=0;n<keys.length;n++)registers.put(keys[n],values[n]);
        registers.put(243,-1);ui.quadLimit=60;
    }
    @Override protected void play(int channel,String name,boolean loop){
        if(channel==1&&knownEmptyEffect(name)){
            //41D6B0 stops the previous effect before41CC70/41DE40. A header
            //read shorter than12 returnsfailure; the caller simply returns.
            failedSoundRequest="AdvData/SE/abcd/003.PCM: empty native sound file";failedSoundCount++;
            super.play(channel,"",false);return;
        }
        super.play(channel,name,loop);
    }
    private boolean knownEmptyEffect(String name){
        String normalized=name.replace('\\','/');if(normalized.toLowerCase(Locale.ROOT).endsWith(".pcm"))normalized=normalized.substring(0,normalized.length()-4);
        if(!normalized.equalsIgnoreCase("SE/abcd/003"))return false;
        try{return resources.files.source("AdvData/SE/abcd/003.PCM").size()==0;}catch(IOException unavailable){return false;}
    }
    @Override public int read(int b,int i)throws IOException{
        if(b==95||b==96)return 0;
        if(b==99){
            if(i==251)return registers.getOrDefault(251,0);
            if(i==243)return registers.getOrDefault(243,-1);
            if(i==1||i==19||i==244||i==245||i==246||i==255)return 0;
        }
        return super.read(b,i);
    }
    @Override public void write(int b,int i,int value)throws IOException{
        if(b==95||b==96)return;
        if(b==99){
            if(i==0||i>=5&&i<=20||i==243||i==254){super.write(b,i,i==243&&value==255?-1:value);}
            return;
        }
        super.write(b,i,value);
    }
    @Override public int interceptInstruction(MesScript s,MesScript.Instruction instruction)throws IOException{
        if(instruction.record.opcode!=0x41)return super.interceptInstruction(s,instruction);
        //41B8B0 returns0 on a valid quick-save0 and-1 otherwise;41 jumps to
        //its raw label only on failure. It does not perform the load itself.
        if(availableSaves.contains(0))return instruction.next;
        Integer target=s.label(instruction.record.bytes);if(target==null)throw new IOException("CDCD quick-save failure label missing");return target;
    }
    @Override public boolean beforeTransfer(int mode,String name)throws IOException{
        //413080 case35 calls41BCB0 on the departing scenario; body4B itself
        //does not mark seen. Mode2/case36 bypasses both mark and cache refresh.
        if((mode==1||mode==3)&&script!=null){super.unlock("scenario_scripts",script.name,98);int index=catalogIndex("scenario_scripts",script.name);if(index>=0)super.write(90,index,1);}
        boolean result=super.beforeTransfer(mode,name);
        motion=-1;return result;
    }
    @Override protected void unlock(String table,String name,int bank)throws IOException{if(!table.equals("scenario_scripts"))super.unlock(table,name,bank);}
    private void page(int mode)throws IOException{
        int page=read(99,0);if(page<0||page>255||grid.size()!=8)throw new IOException("CDCD native save page requires eight rows");
        saveGrid=mode==0;list.clear();
        for(int row=0;row<grid.size();row++){
            int slot=page==0&&row<2?1-row:page*8+row;Dc2Ui.Button entry=grid.get(row);entry.binding=slot;
            entry.action=(saveGrid?slot>=2:availableSaves.contains(slot))?"selsave":"";
        }
        gridBound=true;
    }
    @Override public int gridSlot(int n)throws IOException{if(!gridBound)return super.gridSlot(n);if(n<0||n>=grid.size())throw new IOException("CDCD grid row");return grid.get(n).binding;}
    @Override public byte[] menuActionForGrid(int n)throws IOException{
        if(!gridBound)return super.menuActionForGrid(n);
        if(!gridWaiting||n<0||n>=grid.size())throw new IOException("CDCD grid selection");
        Dc2Ui.Button row=grid.get(n);if(row.action.isEmpty())return null;
        registers.put(253,n);registers.put(254,row.binding);gridWaiting=ui.waiting=false;
        super.command("ui.music_end_action",new int[0],new byte[0]);
        if(gridClickSound!=255)play(1,resources.named("sound",gridClickSound),false);
        return row.action.getBytes(Binary.SJIS);
    }
    private void service(int[] a)throws IOException{
        switch(a[0]){
        case 6:page(a[1]);return;
        case 10:cdcdCredits.prepare(a[1],variables);if(a[1]==0)play(5,"voice/sgn/dc_1224_05_sgn01.wav",false);return;
        case 11:cdcdCredits.begin(a[1]);scene.publish(ui,0,0);nextTicket();return;
        case 12: // Native404950 restores the slot's route-summary field before
            // requesting its full state. Runtime snapshots retain that field
            // in the actual slot, so the load request restores it atomically.
            return;
        case 1:case 2:super.command("pc.command",a,new byte[0]);return;
        case 8:case 13:throw new IOException("Unimplemented CDCD native system service "+Arrays.toString(a));
        default:return; //4050F0 switch default is a real no-effect return (including5).
        }
    }
    @Override public boolean command(String op,int[] a,byte[] raw)throws IOException{
        switch(op){
        case "text.body":if(script!=null)raw=CdcdChineseScriptRepair.display(script.name,script.sha256,pc,raw);return super.command(op,a,raw);
        case "pc.effect":{
            String image=a[0]==1?"SACRA01":a[0]==3?"YUKI01":a[0]==4?"SACRA02":a[0]==5?"SAKU_YUKI01":a[0]==6?"SAKU_YUKI02":a[0]==7?"BUBBLE2":a[0]==8?"newsnow":null;
            if(image!=null){scene.slots[16]="abcd/system/"+image;scene.effect(1,a[1]);return true;}
            return super.command(op,a,raw);
        }
        case "pc.character":case "pc.character_overlay":{
            //413080 cases32/33 own two filenames: the ordinary record and an
            //optional following45 record for the second actor.45 itself is a
            //native default, so consuming it in the host does not execute it.
            boolean overlay=op.equals("pc.character_overlay");
            super.command(op,new int[]{0},raw);
            if(script!=null){int after=script.instruction(pc).next;if(after<script.length()&&script.rawOpcode(after)==0x45)super.command(op,new int[]{1},script.fetchRecord(after).bytes);}
            return true;
        }
        case "cdcd.system.command":service(a);return true;
        case "cdcd.ui.button_voice":case "cdcd.ui.button_hover_voice":
            if(!ui.buttons.isEmpty()){Dc2Ui.Button b=ui.buttons.get(ui.buttons.size()-1);String text=TextCodec.cp932(raw);if(op.endsWith("hover_voice")){b.hoverVoice=text;b.hoverSound=255;}else{b.voice=text;b.clickSound=255;}}return true;
        case "cdcd.device_jump":throw new IOException("CDCD quick-save check requires instruction context");
        case "cdcd.scene_motion":
            if(a[2]!=0){scene.backgroundX(a[0]);scene.backgroundY(a[1]);return true;}
            beginMotion(2,a);return true;
        case "cdcd.actor_motion":
            if(a[2]==-1){for(int base:new int[]{2,6}){String t=scene.slots[base];scene.slots[base]=scene.slots[base+1];scene.slots[base+1]=t;}int[] first=scene.character(0),second=scene.character(1);scene.character(0,second);scene.character(1,first);scene.publish(ui,0,0);return true;}
            beginMotion(a[2]==0?0:1,a);return true;
        default:return super.command(op,a,raw);
        }
    }
    private void beginMotion(int kind,int[] a)throws IOException{motion=kind;targetX=a[0];targetY=a[1];motionAlpha=kind==2?a[3]:0;motionTick=0;motionClock=0;nextTicket();}
    private static int approach(int from,int to,int amount){return from<to?Math.min(to,from+amount):Math.max(to,from-amount);}
    @Override public boolean waiting(){return motion>=0||cdcdCredits.active||super.waiting();}
    @Override public void elapse(long ms){
        super.elapse(ms);cdcdCredits.elapse(ms);
        if(motion<0)return;motionClock+=Math.max(0,ms);long ticks=motionClock/10;motionClock%=10;
        try{while(ticks-->0&&motion>=0){int x=motion==2?scene.backgroundX():scene.character(motion,0),y=motion==2?scene.backgroundY():scene.character(motion,1);
            if(x==targetX&&y==targetY){if(motionAlpha==0||++motionTick+motionAlpha>16){motion=-1;continue;}}
            int speed=read(99,12),step=(motion==2?2:8)<<Math.max(0,Math.min(3,speed));if(motionSkipPressed)step=motion==2?16:64;
            x=approach(x,targetX,step);y=approach(y,targetY,step);
            if(motion==2){scene.backgroundX(x);scene.backgroundY(y);}else{scene.character(motion,0,x);scene.character(motion,1,y);}scene.publish(ui,0,0);
        }}catch(IOException e){throw new IllegalStateException(e);}
    }
    @Override public void save(DataOutput out)throws IOException{super.save(out);out.writeInt(0x43444332);out.writeBoolean(gridBound);out.writeInt(motion);out.writeInt(targetX);out.writeInt(targetY);out.writeInt(motionAlpha);out.writeInt(motionTick);out.writeLong(motionClock);cdcdCredits.save(out);out.writeUTF(failedSoundRequest);out.writeLong(failedSoundCount);}
    @Override public void load(DataInput in)throws IOException{super.load(in);if(in.readInt()!=0x43444332)throw new IOException("CDCD host state");gridBound=in.readBoolean();motion=in.readInt();targetX=in.readInt();targetY=in.readInt();motionAlpha=in.readInt();motionTick=in.readInt();motionClock=in.readLong();if(motion< -1||motion>2||motionClock<0||motionClock>=10)throw new IOException("CDCD motion state");cdcdCredits.load(in);failedSoundRequest=in.readUTF();failedSoundCount=in.readLong();if(failedSoundCount<0)throw new IOException("CDCD failed sound count");}
}
